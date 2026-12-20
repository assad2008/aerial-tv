package app.orchard.tv.system

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.view.Display
import android.view.WindowManager
import androidx.core.content.getSystemService
import app.orchard.tv.R
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToLong

/** Network state shown for the LAN address card. */
enum class LanState { Offline, Connecting, Ipv6Only, Connected }

/** One physical network interface, for the multi-interface network details. */
data class InterfaceInfo(
    val name: String,
    val transport: NetKind,
    val ipv4: List<String>,
    val ipv6Count: Int,
)

data class LanInfo(
    val state: LanState = LanState.Offline,
    val ipv4: String? = null,
    val prefixLength: Int? = null,
    val interfaceName: String? = null,
    val transport: NetKind? = null,
    val dns: List<String> = emptyList(),
    val gateways: List<String> = emptyList(),
    val ipv6: List<Pair<String, Int>> = emptyList(),
    val vpnActive: Boolean = false,
    /** null when the platform cannot tell (before Android 6). */
    val validated: Boolean? = null,
    val captivePortal: Boolean? = null,
    val interfaces: List<InterfaceInfo> = emptyList(),
    val networkName: String? = null,
    val rssiDbm: Int? = null,
    val signalPercent: Int? = null,
    val linkSpeedMbps: Int? = null,
    val frequencyMhz: Int? = null,
)

data class ProcessorInfo(
    val name: String?,
    val manufacturer: String?,
    /** True when [name] is only the hardware platform code (ro.board.platform), not a SoC name. */
    val platformOnly: Boolean,
)

data class ExternalVolume(
    val name: String,
    val totalBytes: Long,
    val usedBytes: Long,
    val availBytes: Long,
)

data class HardwareInfo(
    val manufacturer: String?,
    val brand: String?,
    val model: String?,
    val board: String?,
    val hardware: String?,
    val processor: ProcessorInfo,
    val cores: Int,
    val abis: List<String>,
    val androidRelease: String,
    val sdkInt: Int,
    val securityPatch: String?,
    val buildDisplay: String?,
    val buildId: String?,
    val glesVersion: String?,
    val cpuMaxFreqKhz: Long?,
)

data class MemoryReading(
    val totalBytes: Long,
    val availBytes: Long,
    val usedBytes: Long,
    val lowMemory: Boolean,
    val valid: Boolean,
)

data class StorageReading(
    val totalBytes: Long,
    val usedBytes: Long,
    val availBytes: Long,
    val tight: Boolean,
    val valid: Boolean,
)

data class DisplayModeInfo(val widthPx: Int, val heightPx: Int, val refreshHz: Float)

data class HdmiInputInfo(val label: String, val connected: Boolean)

data class DisplayReading(
    val windowWidthPx: Int,
    val windowHeightPx: Int,
    val modeWidthPx: Int?,
    val modeHeightPx: Int?,
    val refreshRateHz: Float?,
    val supportedModes: List<DisplayModeInfo>,
    /** Null before Android 7; empty when the display reports SDR only. */
    val hdrTypes: List<String>?,
    val audioOutputs: List<String> = emptyList(),
    val hdmiInputs: List<HdmiInputInfo> = emptyList(),
)

enum class SizeUnit { MB, GB }

/** A used/total pair in one unit, with the fraction already rounded only when drawn. */
data class CapacityValue(
    val used: String,
    val total: String,
    val unit: SizeUnit,
    val fraction: Float,
)

/**
 * Decimal capacity formatting for Device Information: GB above one billion bytes, MB below that,
 * one decimal at most, the same unit within one card. Invalid readings return null so a card never
 * shows 0 % or a full bar for a value the system could not read.
 */
object CapacityFormat {
    const val GB = 1_000_000_000.0
    const val MB = 1_000_000.0

    fun number(value: Double): String {
        if (!value.isFinite() || value < 0) return "0"
        val tenths = (value * 10.0).roundToLong()
        return if (tenths % 10L == 0L) (tenths / 10L).toString() else String.format(Locale.US, "%.1f", tenths / 10.0)
    }

    /** Used/total text and bar fraction, or null when the reading is unusable. */
    fun capacity(usedBytes: Long, totalBytes: Long): CapacityValue? {
        if (totalBytes <= 0L || usedBytes < 0L) return null
        val used = usedBytes.coerceAtMost(totalBytes)
        // Double avoids overflow near Long.MAX_VALUE.
        val fraction = (used.toDouble() / totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
        val unit = if (totalBytes < 1_000_000_000L) SizeUnit.MB else SizeUnit.GB
        val divisor = if (unit == SizeUnit.GB) GB else MB
        return CapacityValue(number(used / divisor), number(totalBytes / divisor), unit, fraction)
    }

    /** A single byte amount in its natural decimal unit (for cache usage, remaining space). */
    fun amount(bytes: Long): Pair<String, SizeUnit>? {
        if (bytes < 0L) return null
        return if (bytes >= 1_000_000_000L) number(bytes / GB) to SizeUnit.GB else number(bytes / MB) to SizeUnit.MB
    }
}

object DeviceInfoRepository {
    private const val UNKNOWN = "unknown"
    private const val UNSUPPORTED = "unsupported"

    @Volatile private var cachedHardware: HardwareInfo? = null
    @Volatile private var cachedName: String? = null
    @Volatile private var cachedModel: String? = null
    @Volatile private var gpuQueried = false
    @Volatile private var cachedGpu: String? = null

    private fun clean(value: String?): String? {
        val v = value?.trim().orEmpty()
        if (v.isEmpty()) return null
        if (v.equals(UNKNOWN, true) || v.equals(UNSUPPORTED, true)) return null
        return v
    }

    private fun manufacturers(value: String?): String? = clean(value)

    /** Brand and model with empty/unknown values dropped and a repeated brand not said twice. */
    fun brandModel(manufacturer: String?, brand: String?, model: String?): String? {
        val m = clean(model)
        val brandName = clean(brand) ?: manufacturers(manufacturer)
        if (m == null) return brandName
        if (brandName == null) return m
        val lowerModel = m.lowercase(Locale.ROOT)
        val lowerBrand = brandName.lowercase(Locale.ROOT)
        return if (lowerModel.startsWith(lowerBrand) || lowerModel.contains(" $lowerBrand")) m else "$brandName $m"
    }

    /** The name shown in the overview title: user device name, then brand and model. */
    fun deviceName(context: Context): String? {
        cachedName?.let { return it }
        val user = runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
            ?.trim()?.takeIf { it.isNotEmpty() && !it.equals(UNKNOWN, true) }
        val fallback = brandModel(Build.MANUFACTURER, Build.BRAND, Build.MODEL)
        val result = user ?: fallback
        if (result != null) cachedName = result
        return result
    }

    /** A short model for Control Center's Device Information row; never an address. */
    fun shortModel(): String? {
        cachedModel?.let { return it }
        val result = brandModel(Build.MANUFACTURER, Build.BRAND, Build.MODEL)
        if (result != null) cachedModel = result
        return result
    }

    fun hardware(context: Context): HardwareInfo {
        cachedHardware?.let { return it }
        val socModel = if (Build.VERSION.SDK_INT >= 31) clean(Build.SOC_MODEL) else null
        val socMaker = if (Build.VERSION.SDK_INT >= 31) clean(Build.SOC_MANUFACTURER) else null
        val platform = clean(prop("ro.board.platform")) ?: clean(prop("ro.hardware"))
        val processor = when {
            socModel != null -> ProcessorInfo(socModel, socMaker, false)
            platform != null -> ProcessorInfo(platform, null, true)
            else -> ProcessorInfo(null, null, false)
        }
        val gles = runCatching {
            (context.getSystemService<ActivityManager>()?.deviceConfigurationInfo?.glEsVersion)
        }.getOrNull()
        val info = HardwareInfo(
            manufacturer = clean(Build.MANUFACTURER),
            brand = clean(Build.BRAND),
            model = clean(Build.MODEL),
            board = clean(Build.BOARD),
            hardware = clean(Build.HARDWARE),
            processor = processor,
            cores = Runtime.getRuntime().availableProcessors(),
            abis = if (Build.VERSION.SDK_INT >= 21) Build.SUPPORTED_ABIS.toList() else emptyList(),
            androidRelease = Build.VERSION.RELEASE ?: "",
            sdkInt = Build.VERSION.SDK_INT,
            securityPatch = if (Build.VERSION.SDK_INT >= 23) clean(Build.VERSION.SECURITY_PATCH) else null,
            buildDisplay = clean(Build.DISPLAY),
            buildId = clean(Build.ID),
            glesVersion = clean(gles),
            cpuMaxFreqKhz = readCpuMaxKhz(),
        )
        cachedHardware = info
        return info
    }

    /** Called from the hardware page; returns the cached GL renderer, querying it once if needed. */
    fun gpuName(): String? {
        if (gpuQueried) return cachedGpu
        synchronized(this) {
            if (gpuQueried) return cachedGpu
            cachedGpu = runCatching { queryGlRenderer() }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            gpuQueried = true
        }
        return cachedGpu
    }

    private fun queryGlRenderer(): String? {
        val dpy = android.opengl.EGL14.eglGetDisplay(android.opengl.EGL14.EGL_DEFAULT_DISPLAY)
        if (dpy == android.opengl.EGL14.EGL_NO_DISPLAY) return null
        val major = IntArray(1); val minor = IntArray(1)
        if (!android.opengl.EGL14.eglInitialize(dpy, major, 0, minor, 0)) return null
        try {
            val attrs = intArrayOf(
                android.opengl.EGL14.EGL_RENDERABLE_TYPE, 0x0004, // EGL_OPENGL_ES2_BIT
                android.opengl.EGL14.EGL_SURFACE_TYPE, android.opengl.EGL14.EGL_PBUFFER_BIT,
                android.opengl.EGL14.EGL_RED_SIZE, 8,
                android.opengl.EGL14.EGL_GREEN_SIZE, 8,
                android.opengl.EGL14.EGL_BLUE_SIZE, 8,
                android.opengl.EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
            val count = IntArray(1)
            if (!android.opengl.EGL14.eglChooseConfig(dpy, attrs, 0, configs, 0, 1, count, 0) || count[0] == 0) return null
            val config = configs[0] ?: return null
            val ctx = android.opengl.EGL14.eglCreateContext(
                dpy, config, android.opengl.EGL14.EGL_NO_CONTEXT,
                intArrayOf(android.opengl.EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, android.opengl.EGL14.EGL_NONE), 0,
            )
            if (ctx == null || ctx == android.opengl.EGL14.EGL_NO_CONTEXT) return null
            val surf = android.opengl.EGL14.eglCreatePbufferSurface(
                dpy, config,
                intArrayOf(android.opengl.EGL14.EGL_WIDTH, 1, android.opengl.EGL14.EGL_HEIGHT, 1, android.opengl.EGL14.EGL_NONE), 0,
            )
            if (surf == null || surf == android.opengl.EGL14.EGL_NO_SURFACE) {
                android.opengl.EGL14.eglDestroyContext(dpy, ctx)
                return null
            }
            try {
                if (!android.opengl.EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) return null
                return android.opengl.GLES20.glGetString(android.opengl.GLES20.GL_RENDERER)
            } finally {
                android.opengl.EGL14.eglMakeCurrent(dpy, android.opengl.EGL14.EGL_NO_SURFACE, android.opengl.EGL14.EGL_NO_SURFACE, android.opengl.EGL14.EGL_NO_CONTEXT)
                android.opengl.EGL14.eglDestroySurface(dpy, surf)
                android.opengl.EGL14.eglDestroyContext(dpy, ctx)
            }
        } finally {
            android.opengl.EGL14.eglTerminate(dpy)
        }
    }

    private fun readCpuMaxKhz(): Long? {
        return runCatching {
            var max: Long? = null
            for (cpu in 0..7) {
                val base = "/sys/devices/system/cpu/cpu$cpu/cpufreq"
                val v = listOf("$base/cpuinfo_max_freq", "$base/scaling_max_freq").firstNotNullOfOrNull { path ->
                    File(path).takeIf { it.canRead() }?.readText()?.trim()?.toLongOrNull()?.takeIf { it > 0 }
                }
                if (v != null && (max == null || v > max)) max = v
            }
            max
        }.getOrNull()
    }

    /** Mounted external storage volumes, read when the Hardware page opens and on mount changes. */
    fun externalVolumes(context: Context): List<ExternalVolume>? = readExternalVolumes(context)

    private fun readExternalVolumes(context: Context): List<ExternalVolume>? {
        return runCatching {
            val primary = runCatching { Environment.getExternalStorageDirectory().absolutePath }.getOrNull()
            val dirs = context.getExternalFilesDirs(null).filterNotNull()
            val seen = HashSet<String>()
            dirs.mapNotNull { dir ->
                val path = dir.absolutePath
                val root = path.substringBefore("/Android/").ifEmpty { path }
                if (primary != null && (root == primary || path.startsWith(primary.orEmpty() + "/"))) return@mapNotNull null
                if (!seen.add(root)) return@mapNotNull null
                val st = runCatching { StatFs(root) }.getOrNull() ?: return@mapNotNull null
                val total = runCatching { st.totalBytes }.getOrDefault(0L)
                if (total <= 0L) return@mapNotNull null
                val free = runCatching { st.freeBytes }.getOrDefault(total)
                val avail = runCatching { st.availableBytes }.getOrDefault(free)
                ExternalVolume(
                    name = root.trimEnd('/').substringAfterLast('/').ifEmpty { root },
                    totalBytes = total,
                    usedBytes = (total - free).coerceIn(0L, total),
                    availBytes = avail.coerceAtLeast(0L),
                )
            }
        }.getOrNull()
    }

    fun memory(context: Context): MemoryReading {
        return runCatching {
            val am = context.getSystemService<ActivityManager>() ?: return MemoryReading(0, 0, 0, false, false)
            val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val total = info.totalMem
            val avail = info.availMem
            if (total <= 0L || avail < 0L) MemoryReading(0, 0, 0, info.lowMemory, false)
            else {
                val used = (total - avail).coerceIn(0L, total)
                MemoryReading(total, avail.coerceAtMost(total), used, info.lowMemory, true)
            }
        }.getOrElse { MemoryReading(0, 0, 0, false, false) }
    }

    fun storage(context: Context): StorageReading {
        return runCatching {
            val st = StatFs(context.filesDir.absolutePath)
            val total = st.totalBytes
            val free = st.freeBytes
            val avail = st.availableBytes
            if (total <= 0L || free < 0L || free > total || avail < 0L) {
                StorageReading(0, 0, 0, false, false)
            } else {
                // total - free gives used space; free and available differ by system-reserved space.
                val used = (total - free).coerceIn(0L, total)
                val tight = avail.toDouble() / total.toDouble() < 0.10 || avail < 1_000_000_000L
                StorageReading(total, used, avail.coerceAtMost(total), tight, true)
            }
        }.getOrElse { StorageReading(0, 0, 0, false, false) }
    }

    fun processMemoryMb(context: Context): Pair<Long, Long>? {
        return runCatching {
            val am = context.getSystemService<ActivityManager>() ?: return null
            val pid = android.os.Process.myPid()
            val infos = am.getProcessMemoryInfo(intArrayOf(pid))
            val total = infos.firstOrNull()?.totalPss?.toLong() ?: return null
            if (total <= 0L) null else total to total * 1024L
        }.getOrNull()
    }

    /** The LAN network details, from the same picker and address rules as the phone page. */
    fun lan(context: Context): LanInfo {
        return runCatching { readLan(context) }.getOrElse { LanInfo(LanState.Offline) }
    }

    private fun readLan(context: Context): LanInfo {
        val cm = context.getSystemService<ConnectivityManager>() ?: return LanInfo(LanState.Offline)
        val current = cm.currentNetwork()
        val networks = runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList())
        var vpnActive = false
        var physicalAny = false
        var ipv6Only = false
        val interfaces = ArrayList<InterfaceInfo>()
        val candidates = ArrayList<Triple<Network, NetworkCapabilities, LinkProperties>>()
        for (n in networks) {
            val caps = runCatching { cm.getNetworkCapabilities(n) }.getOrNull() ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) { vpnActive = true; continue }
            val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            val eth = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!wifi && !eth) continue
            physicalAny = true
            val link = runCatching { cm.getLinkProperties(n) }.getOrNull() ?: continue
            candidates += Triple(n, caps, link)
            val transport = if (eth) NetKind.Ethernet else NetKind.Wifi
            val v4 = link.linkAddresses.filter { LanNetwork.isUsableIpv4(it.address) }.mapNotNull { it.address.hostAddress }
            val v6 = link.linkAddresses.filter { LanNetwork.isUsableIpv6(it.address) }
            if (v6.isNotEmpty()) ipv6Only = ipv6Only || v4.isEmpty()
            interfaces += InterfaceInfo(
                name = link.interfaceName ?: "?",
                transport = transport,
                ipv4 = v4,
                ipv6Count = v6.size,
            )
        }
        // The default network might not be in allNetworks on some old firmwares.
        if (networks.none { it == current }) {
            val caps = runCatching { cm.getNetworkCapabilities(current) }.getOrNull()
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) vpnActive = true
            if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
            ) {
                physicalAny = true
                val link = runCatching { cm.getLinkProperties(current) }.getOrNull()
                if (link != null && current != null) {
                    candidates += Triple(current, caps, link)
                    val transport = if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) NetKind.Ethernet else NetKind.Wifi
                    val v4 = link.linkAddresses.filter { LanNetwork.isUsableIpv4(it.address) }.mapNotNull { it.address.hostAddress }
                    val v6 = link.linkAddresses.filter { LanNetwork.isUsableIpv6(it.address) }
                    if (v6.isNotEmpty()) ipv6Only = ipv6Only || v4.isEmpty()
                    interfaces += InterfaceInfo(link.interfaceName ?: "?", transport, v4, v6.size)
                }
            }
        }
        val pick = LanNetwork.pick(context)
        if (pick == null) {
            // A physical network with no IPv4 yet: an IPv6-only network still has addresses, DNS and
            // routes to show on the Network page; otherwise it is still obtaining an address.
            val v6Candidate = candidates.firstOrNull { c -> c.third.linkAddresses.any { LanNetwork.isUsableIpv6(it.address) } }
            if (v6Candidate != null) {
                val (_, caps, link) = v6Candidate
                val transport = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetKind.Ethernet
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetKind.Wifi
                    else -> null
                }
                val ipv6 = link.linkAddresses.filter { LanNetwork.isUsableIpv6(it.address) }.mapNotNull { la ->
                    la.address.hostAddress?.substringBefore('%')?.let { it to la.prefixLength }
                }
                val dns = link.dnsServers.mapNotNull { it?.hostAddress?.substringBefore('%') }.filter { it.isNotBlank() }
                val gateways = link.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway?.hostAddress }
                val validated = if (Build.VERSION.SDK_INT >= 23) caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) else null
                val captive = if (Build.VERSION.SDK_INT >= 23) caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) else null
                return LanInfo(
                    state = LanState.Ipv6Only,
                    interfaceName = link.interfaceName,
                    transport = transport,
                    dns = dns,
                    gateways = gateways.distinct(),
                    ipv6 = ipv6,
                    vpnActive = vpnActive,
                    validated = validated,
                    captivePortal = captive,
                    interfaces = interfaces.distinctBy { it.name + it.transport },
                )
            }
            return when {
                physicalAny -> LanInfo(state = LanState.Connecting, vpnActive = vpnActive, interfaces = interfaces.distinctBy { it.name + it.transport })
                else -> LanInfo(state = LanState.Offline, vpnActive = vpnActive)
            }
        }
        val link = pick.link
        val caps = pick.caps
        val prefix = pick.ipv4Link?.prefixLength
        val dns = link.dnsServers.mapNotNull { it?.hostAddress?.substringBefore('%') }.filter { it.isNotBlank() }
        val gateways = link.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway?.hostAddress }.filter { gw ->
            runCatching { !InetAddress.getByName(gw).isAnyLocalAddress }.getOrDefault(true)
        }.distinct()
        val ipv6 = link.linkAddresses.filter { LanNetwork.isUsableIpv6(it.address) }.mapNotNull { la ->
            la.address.hostAddress?.substringBefore('%')?.let { it to la.prefixLength }
        }
        val transport = when {
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> NetKind.Ethernet
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> NetKind.Wifi
            else -> null
        }
        val validated = if (Build.VERSION.SDK_INT >= 23 && caps != null) caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) else null
        val captive = if (Build.VERSION.SDK_INT >= 23 && caps != null) caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) else null
        var ssid: String? = null
        var rssi: Int? = null
        var signal: Int? = null
        var linkSpeed: Int? = null
        var frequency: Int? = null
        if (transport == NetKind.Wifi) {
            val wm = context.applicationContext.getSystemService<WifiManager>()
            @Suppress("DEPRECATION")
            val info = runCatching { wm?.connectionInfo }.getOrNull()
            if (info != null) {
                val name = info.ssid?.trim('"')?.trim()
                if (!name.isNullOrEmpty() && !name.contains("unknown", true) && name != "<unknown ssid>" && !name.startsWith("0x")) ssid = name
                val r = info.rssi
                if (r in -126..0) {
                    rssi = r
                    signal = runCatching {
                        if (Build.VERSION.SDK_INT >= 30) wm?.let { it.calculateSignalLevel(r) * 100 / it.maxSignalLevel.coerceAtLeast(1) }
                        else @Suppress("DEPRECATION") WifiManager.calculateSignalLevel(r, 100)
                    }.getOrNull()?.coerceIn(0, 100)
                }
                @Suppress("DEPRECATION")
                val speed = info.linkSpeed
                if (speed > 0) linkSpeed = speed
                @Suppress("DEPRECATION")
                val freq = info.frequency
                if (freq > 0) frequency = freq
            }
        }
        return LanInfo(
            state = LanState.Connected,
            ipv4 = pick.ipv4.hostAddress,
            prefixLength = prefix,
            interfaceName = link.interfaceName,
            transport = transport,
            dns = dns,
            gateways = gateways.distinct(),
            ipv6 = ipv6,
            vpnActive = vpnActive,
            validated = validated,
            captivePortal = captive,
            interfaces = interfaces.distinctBy { it.name + it.transport },
            networkName = ssid,
            rssiDbm = rssi,
            signalPercent = signal,
            linkSpeedMbps = linkSpeed,
            frequencyMhz = frequency,
        )
    }

    /** Wi-Fi frequency band as an abbreviated number ("2.4", "5", "6") for a localized unit string. */
    fun wifiBand(freqMhz: Int?): String? = when (freqMhz) {
        null -> null
        in 1..3000 -> "2.4"
        in 4900..5925 -> "5"
        in 5926..7125 -> "6"
        else -> null
    }

    @Suppress("DEPRECATION")
    fun display(context: Context): DisplayReading {
        return runCatching {
            val wm = context.getSystemService<WindowManager>()
            val display: Display? = wm?.defaultDisplay
            val appDm = context.resources.displayMetrics
            val refW = appDm.widthPixels
            val refH = appDm.heightPixels
            if (display == null) return DisplayReading(refW, refH, null, null, null, emptyList(), null)
            val real = android.util.DisplayMetrics().also { display.getRealMetrics(it) }
            val modeInfo: Triple<Int, Int, Float>? =
                if (Build.VERSION.SDK_INT >= 23) currentModeInfo(display) else null
            val modeW = modeInfo?.first ?: real.widthPixels
            val modeH = modeInfo?.second ?: real.heightPixels
            val refresh = modeInfo?.third ?: runCatching { display.refreshRate }.getOrNull()
            val modes = if (Build.VERSION.SDK_INT >= 23) supportedModes(display) else emptyList()
            val hdr = if (Build.VERSION.SDK_INT >= 24) supportedHdrTypes(display) else null
            DisplayReading(
                windowWidthPx = refW, windowHeightPx = refH,
                modeWidthPx = modeW, modeHeightPx = modeH,
                refreshRateHz = refresh,
                supportedModes = modes,
                hdrTypes = hdr,
                audioOutputs = readAudioOutputs(context),
                hdmiInputs = readHdmiInputs(context),
            )
        }.getOrElse { DisplayReading(0, 0, null, null, null, emptyList(), null) }
    }

    @androidx.annotation.RequiresApi(23)
    private fun currentModeInfo(display: Display): Triple<Int, Int, Float>? =
        runCatching { display.mode }.getOrNull()?.let { Triple(it.physicalWidth, it.physicalHeight, it.refreshRate) }

    @androidx.annotation.RequiresApi(23)
    private fun supportedModes(display: Display): List<DisplayModeInfo> = runCatching {
        display.supportedModes.map { DisplayModeInfo(it.physicalWidth, it.physicalHeight, it.refreshRate) }
    }.getOrDefault(emptyList())

    @androidx.annotation.RequiresApi(24)
    private fun supportedHdrTypes(display: Display): List<String> = runCatching {
        display.hdrCapabilities.supportedHdrTypes.map { type ->
            when (type) {
                1 -> "Dolby Vision"
                2 -> "HDR10"
                3 -> "HLG"
                4 -> "HDR10+"
                else -> "HDR ($type)"
            }
        }
    }.getOrDefault(emptyList())

    private fun readAudioOutputs(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < 23) return emptyList()
        return runCatching {
            val am = context.getSystemService<android.media.AudioManager>() ?: return emptyList()
            am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).map { d ->
                val type = when (d.type) {
                    android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> context.getString(R.string.audio_speaker)
                    android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> context.getString(R.string.audio_speaker)
                    android.media.AudioDeviceInfo.TYPE_HDMI -> context.getString(R.string.audio_hdmi)
                    android.media.AudioDeviceInfo.TYPE_HDMI_ARC -> context.getString(R.string.audio_hdmi_arc)
                    29 -> context.getString(R.string.audio_hdmi_earc)
                    android.media.AudioDeviceInfo.TYPE_LINE_ANALOG -> context.getString(R.string.audio_line_out)
                    android.media.AudioDeviceInfo.TYPE_LINE_DIGITAL -> context.getString(R.string.audio_digital_out)
                    android.media.AudioDeviceInfo.TYPE_USB_DEVICE, 22 -> context.getString(R.string.audio_usb)
                    android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> context.getString(R.string.audio_bluetooth)
                    else -> context.getString(R.string.audio_other, d.type)
                }
                val name = d.productName?.toString()?.trim().orEmpty()
                if (name.isNotEmpty() && !name.equals(type, true)) "$type · $name" else type
            }.distinct()
        }.getOrDefault(emptyList())
    }

    private fun readHdmiInputs(context: Context): List<HdmiInputInfo> {
        return runCatching {
            val tim = context.getSystemService<android.media.tv.TvInputManager>() ?: return emptyList()
            tim.tvInputList.filter { it.type == android.media.tv.TvInputInfo.TYPE_HDMI }.map { input ->
                val label = runCatching { input.loadLabel(context).toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: input.id
                val connected = runCatching { tim.getInputState(input.id) == android.media.tv.TvInputManager.INPUT_STATE_CONNECTED }.getOrDefault(false)
                HdmiInputInfo(label, connected)
            }
        }.getOrDefault(emptyList())
    }

    private fun prop(key: String): String? = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as String
    }.getOrNull()
}

/** Whether a foreground service-like page can still run its own light polling (not in standby/screensaver). */
internal fun looksConnected(info: LanInfo): Boolean = info.state == LanState.Connected
