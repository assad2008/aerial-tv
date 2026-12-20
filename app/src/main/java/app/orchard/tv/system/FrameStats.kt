package app.orchard.tv.system

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.annotation.RequiresApi

/**
 * How long Home's last frames took, for the diagnostics report: a report that says "it stutters"
 * then comes with numbers from the reporter's own TV. Android 7+ (FrameMetrics); the system hands
 * over each frame's times after it is drawn, on a thread of its own. Nothing runs while nothing is
 * drawn, so it costs nothing when Home is still.
 */
object FrameStats {
    private const val KEEP = 600
    private const val SKIP_START_MS = 5_000L
    private const val BUDGET_NS = 16_700_000L
    private val total = LongArray(KEEP)
    /** The GPU's part of the same frames (Android 12+): says whether a slow TV waits on its GPU. */
    private val gpu = LongArray(KEEP)
    private var count = 0L
    private var over = 0L
    private var thread: HandlerThread? = null

    fun attach(window: Window) {
        if (Build.VERSION.SDK_INT < 24) return
        listen(window)
    }

    @RequiresApi(24)
    private fun listen(window: Window) {
        val t = thread ?: HandlerThread("AerialFrames").also { it.start(); thread = it }
        val from = SystemClock.uptimeMillis() + SKIP_START_MS
        window.addOnFrameMetricsAvailableListener({ _, metrics, _ ->
            // Home's first seconds are its start (up to a second a frame on TCL MT5879), not the
            // TV's pace while it is used; the start has its own lines in DiagLog.
            if (SystemClock.uptimeMillis() < from || metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) {
                return@addOnFrameMetricsAvailableListener
            }
            val ns = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            val gpuNs = if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.GPU_DURATION) else 0L
            synchronized(this) {
                total[(count % KEEP).toInt()] = ns
                gpu[(count % KEEP).toInt()] = gpuNs
                count++
                if (ns > BUDGET_NS) over++
            }
        }, Handler(t.looper))
    }

    /** A read-only snapshot for Device Information, or null before Android 7 or before any samples. */
    data class FrameSnapshot(
        val n: Int,
        val total: Long,
        val over: Long,
        val recentOver: Int,
        val medianMs: Double,
        val p90Ms: Double,
        val p99Ms: Double,
        val maxMs: Double,
        val gpuMedianMs: Double?,
        val gpuP90Ms: Double?,
    )

    fun snapshot(): FrameSnapshot? {
        if (Build.VERSION.SDK_INT < 24) return null
        val (n, all, slow, sorted, gpuSorted, recentOver) = synchronized(this) {
            val n = minOf(count, KEEP.toLong()).toInt()
            if (n == 0) return null
            val sorted = total.copyOf(n).also { it.sort() }
            val gpuSorted = gpu.copyOf(n).also { it.sort() }
            Data(n, count, over, sorted, gpuSorted, total.copyOf(n).count { it > BUDGET_NS })
        }
        fun ms(a: LongArray, p: Double) = a[((n - 1) * p).toInt()].toDouble() / 1e6
        val gpuOn = Build.VERSION.SDK_INT >= 31
        return FrameSnapshot(
            n = n, total = all, over = slow, recentOver = recentOver,
            medianMs = ms(sorted, 0.5), p90Ms = ms(sorted, 0.9), p99Ms = ms(sorted, 0.99), maxMs = ms(sorted, 1.0),
            gpuMedianMs = if (gpuOn) ms(gpuSorted, 0.5) else null,
            gpuP90Ms = if (gpuOn) ms(gpuSorted, 0.9) else null,
        )
    }

    private data class Data(val n: Int, val all: Long, val slow: Long, val sorted: LongArray, val gpuSorted: LongArray, val recentOver: Int)

    /** One line: how many frames, the median, 90th and 99th percentiles and the slowest of the last [KEEP]. */
    fun summary(): String {
        if (Build.VERSION.SDK_INT < 24) return "not measured before Android 7"
        val s = snapshot() ?: return "no frames yet"
        val (n, all, slow) = Triple(s.n, s.total, s.over)
        fun f(v: Double) = "%.1f".format(v)
        val gpuPart = if (s.gpuMedianMs != null && s.gpuP90Ms != null) "; GPU median ${f(s.gpuMedianMs)} ms, p90 ${f(s.gpuP90Ms)} ms" else ""
        return "last $n frames: median ${f(s.medianMs)} ms, p90 ${f(s.p90Ms)} ms, p99 ${f(s.p99Ms)} ms, slowest ${f(s.maxMs)} ms$gpuPart; " +
            "over 16.7 ms: $slow of $all since 5 s after start"
    }
}
