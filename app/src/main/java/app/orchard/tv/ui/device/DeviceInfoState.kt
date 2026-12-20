package app.orchard.tv.ui.device

import android.content.Context
import android.net.TrafficStats
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.orchard.tv.guard.HomeGuardService
import app.orchard.tv.settings.AerialSettings
import app.orchard.tv.settings.Effects
import app.orchard.tv.system.CodecCapabilities
import app.orchard.tv.system.CodecReport
import app.orchard.tv.system.DeviceInfoRepository
import app.orchard.tv.system.DisplayReading
import app.orchard.tv.system.FrameStats
import app.orchard.tv.system.HardwareInfo
import app.orchard.tv.system.HomeStatus
import app.orchard.tv.system.LanInfo
import app.orchard.tv.system.LanState
import app.orchard.tv.system.MemoryReading
import app.orchard.tv.system.ProcessorInfo
import app.orchard.tv.system.StorageReading
import app.orchard.tv.system.SystemProbe
import app.orchard.tv.wallpaper.AerialStream
import app.orchard.tv.wallpaper.PhoneServer
import app.orchard.tv.weather.Weather
import app.orchard.tv.weather.WeatherNow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToLong

/** The five read-only Device Information categories. */
enum class DeviceInfoCategory(val id: String) {
    Overview("overview"),
    Hardware("hardware"),
    Network("network"),
    Display("display"),
    Diagnostics("diagnostics"),
}

/** Device traffic counters at one instant; Device total, not one app or one interface. */
data class TrafficBaseline(val rx: Long, val tx: Long, val atMs: Long)

enum class RateUnit { KBps, MBps }

data class TrafficRate(val downBytesPerSec: Double, val upBytesPerSec: Double)

data class DiagnosticsReading(
    val homeStatus: HomeStatus,
    val guardRunning: Boolean,
    val effects: Effects,
    val lite: Boolean,
    val frames: FrameStats.FrameSnapshot?,
    val framesNeedAndroid7: Boolean,
    val cacheUsed: Long?,
    val cacheLimit: Long?,
    val phoneListening: Boolean,
    val processPssBytes: Long?,
    val weatherNow: WeatherNow?,
    val weatherPlace: String?,
    val weatherChosen: Boolean,
    val weatherAgeMs: Long?,
)

/**
 * Compose state for Device Information. Static fields are read once and cached; dynamic fields are
 * refreshed by the panel only while the page is visible and foregrounded, with their own timers.
 * No polling or collection starts on Home.
 */
class DeviceInfoState(private val context: Context) {
    var hardware by mutableStateOf<HardwareInfo?>(null)
        private set
    var gpuName by mutableStateOf<String?>(null)
        private set
    private var gpuLoaded = false
    var memory by mutableStateOf<MemoryReading?>(null)
        private set
    var storage by mutableStateOf<StorageReading?>(null)
        private set
    var externalVolumes by mutableStateOf<List<app.orchard.tv.system.ExternalVolume>>(emptyList())
        private set
    var uptimeMs by mutableStateOf(SystemClock.elapsedRealtime())
        private set
    var lan by mutableStateOf<LanInfo?>(null)
        private set
    var display by mutableStateOf<DisplayReading?>(null)
        private set
    var trafficBaseline by mutableStateOf<TrafficBaseline?>(null)
        private set
    var trafficRate by mutableStateOf<TrafficRate?>(null)
        private set
    var trafficUnsupported by mutableStateOf(false)
        private set
    var codecs by mutableStateOf(CodecReport())
        private set
    var diagnostics by mutableStateOf<DiagnosticsReading?>(null)
        private set

    var deviceName: String? = DeviceInfoRepository.deviceName(context)
        private set

    suspend fun loadStatic() {
        if (hardware == null) {
            hardware = withContext(Dispatchers.Default) { DeviceInfoRepository.hardware(context) }
        }
        refreshMemory()
        refreshStorage()
        refreshExternalVolumes()
        refreshUptime()
    }

    suspend fun refreshExternalVolumes() {
        val next = withContext(Dispatchers.Default) { DeviceInfoRepository.externalVolumes(context) }
        // A failed refresh keeps the volumes already shown; an empty list after a mount change is real.
        if (next != null) externalVolumes = next
    }

    /** The GL renderer query is made only when Hardware & System is first opened. */
    suspend fun loadGpu() {
        if (gpuLoaded) return
        gpuLoaded = true
        gpuName = withContext(Dispatchers.Default) { DeviceInfoRepository.gpuName() }
    }

    suspend fun refreshMemory() {
        memory = withContext(Dispatchers.Default) { DeviceInfoRepository.memory(context) }
    }

    suspend fun refreshStorage() {
        storage = withContext(Dispatchers.Default) { DeviceInfoRepository.storage(context) }
    }

    fun refreshUptime() {
        uptimeMs = SystemClock.elapsedRealtime()
    }

    suspend fun refreshLan() {
        val next = withContext(Dispatchers.Default) { DeviceInfoRepository.lan(context) }
        val previous = lan
        lan = next
        // A different network or IPv4 invalidates a traffic baseline built on the old one.
        val keyChanged = previous?.ipv4 != next.ipv4 || previous?.interfaceName != next.interfaceName ||
            previous?.state != next.state
        if (keyChanged) resetTraffic()
    }

    suspend fun refreshDisplay() {
        display = withContext(Dispatchers.Default) { DeviceInfoRepository.display(context) }
    }

    suspend fun loadCodecs() {
        codecs = CodecCapabilities.report()
    }

    fun resetTraffic() {
        trafficBaseline = null
        trafficRate = null
        trafficUnsupported = false
    }

    /** One traffic sample; the first sample only sets the baseline ("sampling"). */
    fun sampleTraffic() {
        val rx = runCatching { TrafficStats.getTotalRxBytes() }.getOrNull()
        val tx = runCatching { TrafficStats.getTotalTxBytes() }.getOrNull()
        if (rx == null || tx == null || rx < 0L || tx < 0L) {
            trafficUnsupported = true
            trafficBaseline = null
            trafficRate = null
            return
        }
        if (rx == TrafficStats.UNSUPPORTED.toLong() || tx == TrafficStats.UNSUPPORTED.toLong()) {
            trafficUnsupported = true
            trafficBaseline = null
            trafficRate = null
            return
        }
        trafficUnsupported = false
        val now = TrafficBaseline(rx, tx, SystemClock.elapsedRealtime())
        val prev = trafficBaseline
        if (prev == null) {
            trafficBaseline = now
            trafficRate = null
            return
        }
        val dt = now.atMs - prev.atMs
        val drx = now.rx - prev.rx
        val dtx = now.tx - prev.tx
        if (dt <= 0L || drx < 0L || dtx < 0L) {
            // Counter went backwards or time did not advance: start a new baseline.
            trafficBaseline = now
            trafficRate = null
            return
        }
        trafficBaseline = now
        trafficRate = TrafficRate(drx * 1000.0 / dt, dtx * 1000.0 / dt)
    }

    suspend fun refreshDiagnostics() {
        // Disk cache size, frame statistics and process memory are read off the main thread.
        val (homeStatus, guardRunning, frames, usage, pss) = withContext(Dispatchers.Default) {
            val frame = FrameStats.snapshot()
            val cache = runCatching { AerialStream.usage(context) }.getOrNull()
            val mem = DeviceInfoRepository.processMemoryMb(context)?.second
            DiagParts(SystemProbe.homeStatus(context), HomeGuardService.isRunning, frame, cache, mem)
        }
        val now = System.currentTimeMillis()
        val w = Weather.now?.takeIf { now - it.readAt < 12 * 60 * 60 * 1000L }
        diagnostics = DiagnosticsReading(
            homeStatus = homeStatus,
            guardRunning = guardRunning,
            effects = AerialSettings.effects,
            lite = AerialSettings.lite,
            frames = frames,
            framesNeedAndroid7 = Build.VERSION.SDK_INT < 24,
            cacheUsed = usage?.first,
            cacheLimit = usage?.second,
            phoneListening = PhoneServer.isListening,
            processPssBytes = pss,
            weatherNow = w,
            weatherPlace = Weather.place,
            weatherChosen = Weather.chosen,
            weatherAgeMs = w?.let { now - it.readAt },
        )
    }

    private data class DiagParts(
        val homeStatus: HomeStatus,
        val guardRunning: Boolean,
        val frames: FrameStats.FrameSnapshot?,
        val usage: Pair<Long, Long>?,
        val pss: Long?,
    )

    companion object {
        const val TRAFFIC_INTERVAL_MS = 2_000L
        const val MEMORY_INTERVAL_MS = 5_000L
        const val STORAGE_INTERVAL_MS = 60_000L
        const val UPTIME_INTERVAL_MS = 60_000L
        const val SIGNAL_INTERVAL_MS = 5_000L
        const val DIAGNOSTICS_INTERVAL_MS = 5_000L

        fun formatRate(bytesPerSec: Double): Pair<String, RateUnit>? {
            if (!bytesPerSec.isFinite() || bytesPerSec < 0) return null
            return if (bytesPerSec >= 1_000_000.0) {
                app.orchard.tv.system.CapacityFormat.number(bytesPerSec / 1_000_000.0) to RateUnit.MBps
            } else {
                app.orchard.tv.system.CapacityFormat.number(bytesPerSec / 1000.0) to RateUnit.KBps
            }
        }

        fun rateText(rate: TrafficRate): Pair<String, RateUnit>? = formatRate(rate.downBytesPerSec)
        fun rateTextUp(rate: TrafficRate): Pair<String, RateUnit>? = formatRate(rate.upBytesPerSec)

        fun uptimeParts(ms: Long): Triple<Long, Long, Long> {
            val totalMinutes = (ms.coerceAtLeast(0L) / 60_000L)
            val days = totalMinutes / (24 * 60)
            val hours = (totalMinutes / 60) % 24
            val minutes = totalMinutes % 60
            return Triple(days, hours, minutes)
        }

        /** Percent shown on the overview, clamped and never drawn when invalid. */
        fun percent(fraction: Float): Int = (fraction.coerceIn(0f, 1f) * 100f).roundToLong().toInt()
    }
}

/** Processor line: SoC name and vendor if known, or the hardware platform code marked as such. */
fun processorLabel(p: ProcessorInfo): String? {
    val name = p.name ?: return null
    return if (!p.platformOnly && p.manufacturer != null) "${p.manufacturer} $name" else name
}

/** Whether the overview should say the LAN is actually reachable. */
fun isLanConnected(info: LanInfo?): Boolean = info?.state == LanState.Connected
