package app.orchard.tv.system

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class DecoderKind { Hardware, Software, Unknown }

enum class CodecState { Loading, Ready, Failed }

/** One profile/level checked against 4K frame rates, without ever starting a codec. */
data class CodecCombo(
    val label: String,
    val uhd30: Boolean,
    val uhd60: Boolean,
)

data class CodecEntry(
    val name: String,
    val kind: DecoderKind,
    val combos: List<CodecCombo>,
)

data class CodecReport(
    val state: CodecState = CodecState.Loading,
    val byMime: Map<String, List<CodecEntry>> = emptyMap(),
    val error: String? = null,
)

/**
 * Video decoders the TV declares, grouped by MIME, queried once per process in the background.
 * Never instantiates a codec: only MediaCodecList and its declared capabilities. Hardware and
 * software are what the system declares from Android 10; older platforms report "unknown".
 */
object CodecCapabilities {
    val MIMES = listOf(
        "video/avc" to "H.264",
        "video/hevc" to "HEVC",
        "video/vp9" to "VP9",
        "video/av01" to "AV1",
    )

    private val mutex = Mutex()
    @Volatile private var cached: CodecReport? = null

    suspend fun report(): CodecReport {
        cached?.let { return it }
        return mutex.withLock {
            cached?.let { return@withLock it }
            val result = withContext(Dispatchers.Default) {
                runCatching { read() }.getOrElse { CodecReport(CodecState.Failed, error = it.javaClass.simpleName) }
            }
            cached = result
            result
        }
    }

    private fun read(): CodecReport {
        val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            ?.filter { !it.isEncoder } ?: emptyList()
        val byMime = LinkedHashMap<String, List<CodecEntry>>()
        for ((mime, _) in MIMES) {
            val entries = ArrayList<CodecEntry>()
            for (codec in infos) {
                val types = runCatching { codec.supportedTypes }.getOrNull() ?: continue
                if (mime !in types) continue
                val kind = if (Build.VERSION.SDK_INT >= 29) {
                    when {
                        codec.isHardwareAccelerated -> DecoderKind.Hardware
                        codec.isSoftwareOnly -> DecoderKind.Software
                        else -> DecoderKind.Unknown
                    }
                } else DecoderKind.Unknown
                val combos = runCatching {
                    val caps = codec.getCapabilitiesForType(mime)
                    val video = caps.videoCapabilities ?: return@runCatching emptyList()
                    val seen = HashSet<String>()
                    caps.profileLevels.mapNotNull { pl ->
                        val label = profileLevelLabel(mime, pl.profile, pl.level)
                        if (!seen.add(label)) return@mapNotNull null
                        val uhd30 = supports(video, 3840, 2160, 30.0)
                        val uhd60 = supports(video, 3840, 2160, 60.0)
                        CodecCombo(label, uhd30, uhd60)
                    }
                }.getOrDefault(emptyList())
                entries += CodecEntry(codec.name ?: "?", kind, combos)
            }
            byMime[mime] = entries
        }
        return CodecReport(CodecState.Ready, byMime)
    }

    private fun supports(video: MediaCodecInfo.VideoCapabilities, width: Int, height: Int, fps: Double): Boolean =
        runCatching { video.areSizeAndRateSupported(width, height, fps) }.getOrDefault(false)

    internal fun profileLevelLabel(mime: String, profile: Int, level: Int): String {
        val profileName = when (mime) {
            "video/avc" -> when (profile) {
                66 -> "Baseline"; 77 -> "Main"; 88 -> "Extended"; 100 -> "High"; 110 -> "High 10"
                122 -> "High 4:2:2"; 244 -> "High 4:4:4"; else -> "Profile $profile"
            }
            "video/hevc" -> when (profile) {
                1 -> "Main"; 2 -> "Main 10"; 3 -> "Main Still"; 4 -> "RExt"; else -> "Profile $profile"
            }
            "video/vp9" -> when (profile) {
                1 -> "Profile 0"; 2 -> "Profile 1"; 4 -> "Profile 2"; 8 -> "Profile 3"; else -> "Profile $profile"
            }
            "video/av01" -> when (profile) {
                1 -> "Main 8-bit"; 2 -> "Main 10-bit"; 4096 -> "Main 10-bit HDR10"
                8192 -> "Main 10-bit HDR10+"; 4 -> "Main Still"; else -> "Profile $profile"
            }
            else -> "Profile $profile"
        }
        val levelName = when (mime) {
            "video/avc" -> when (level) {
                1 -> "L1"; 2 -> "L1b"; 4 -> "L1.1"; 8 -> "L1.2"; 16 -> "L1.3"; 32 -> "L2"
                64 -> "L2.1"; 128 -> "L2.2"; 256 -> "L3"; 512 -> "L3.1"; 1024 -> "L3.2"
                2048 -> "L4"; 4096 -> "L4.1"; 8192 -> "L4.2"; 16384 -> "L5"; 32768 -> "L5.1"
                65536 -> "L5.2"; 131072 -> "L6"; 262144 -> "L6.1"; 524288 -> "L6.2"; else -> ""
            }
            "video/hevc" -> when (level) {
                1 -> "L1"; 2 -> "L2"; 4 -> "L2.1"; 8 -> "L2.2"; 16 -> "L3"; 32 -> "L3.1"
                64 -> "L3.2"; 128 -> "L4"; 256 -> "L4.1"; 512 -> "L4.2"; 1024 -> "L5"
                2048 -> "L5.1"; 4096 -> "L5.2"; 8192 -> "L6"; 16384 -> "L6.1"; 32768 -> "L6.2"; else -> ""
            }
            else -> ""
        }
        return if (levelName.isEmpty()) profileName else "$profileName $levelName"
    }
}
