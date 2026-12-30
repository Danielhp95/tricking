package dev.dani.tricking.ui

import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Process
import android.util.Log
import java.lang.Thread.sleep
import java.nio.ByteBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A frame of a clip as a picture in the graphics' memory. */
class Shot(val n: Int, private val image: Image) {
    val picture = image.picture()

    fun end() {
        picture.recycle()
        image.close()
    }
}

private fun Image.picture(): Bitmap = hardwareBuffer!!.use { Bitmap.wrapHardwareBuffer(it, null)!! }

/** The next picture that has come here, once it is all there. */
private fun ImageReader.next(): Image {
    repeat(2_000) {
        acquireNextImage()?.let { image ->
            if (Build.VERSION.SDK_INT >= 33) image.fence.use { if (it.isValid) it.awaitForever() }
            return image
        }
        sleep(1)
    }
    error("no picture")
}

/** Copies pictures: a decoder stops when more than a few of its own are not given back. */
private class Copier(private val w: Int, private val h: Int) : AutoCloseable {
    private val copies = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, KEPT, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
    private val sheet = RenderNode("clip").apply { setPosition(0, 0, w, h) }
    private val press = HardwareRenderer().apply {
        isOpaque = true
        setContentRoot(sheet)
        setSurface(copies.surface)
        start()
    }
    private var last = 0L

    fun copy(image: Image): Image {
        val picture = image.picture()
        sheet.beginRecording().drawBitmap(picture, image.cropRect, Rect(0, 0, w, h), null)
        sheet.endRecording()
        while (System.nanoTime() - last < 2_100_000) sleep(1) // what comes within 2 ms, Android leaves for the screen's next picture
        last = System.nanoTime()
        press.createRenderRequest().setVsyncTime(last).setWaitForPresent(true).syncAndDraw()
        return copies.next().also { picture.recycle() }
    }

    override fun close() {
        press.destroy()
        copies.close()
    }
}

/**
 * Has the pictures of a clip ready before they are wanted: the next ones, so that it plays without a gap, and those before, so that going
 * back is as quick as going on. A decoder only goes on, and can only start from a whole picture, which comes once in many frames. So those
 * before are fetched some at a time.
 *
 * @param at the frame that is wanted first
 * @param told is called, on this thread, when there is a new picture or when it [failed]
 */
internal class Reel(private val open: () -> AssetFileDescriptor, private var at: Int, private var still: Boolean, private val told: () -> Unit) : Thread("clip") {
    /** How many there are, and 0 until that is known. */
    @Volatile var frames = 0
        private set
    @Volatile var fps = 0f
        private set
    @Volatile var failed = false
        private set

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val shots = HashMap<Int, Shot>()
    private var latest: Shot? = null // where the decoder was going when something else was wanted
    private val seen = ArrayDeque<Shot>() // the last ones on the screen, where they may still be drawn
    private var ended = false

    /** Frame [n] is wanted now, [still] or to play on from there. Its picture, or as long as that is not there the latest one, if any. */
    fun look(n: Int, still: Boolean): Shot? = lock.withLock {
        if (n != at || still != this.still) {
            at = n
            this.still = still
            changed.signal()
        }
        (shots[n] ?: latest)?.also {
            if (it !== seen.lastOrNull()) seen += it
            if (seen.size > SEEN) seen.removeFirst()
        }
    }

    operator fun contains(n: Int) = lock.withLock { n in shots }

    /** Lets go of the decoder and of all pictures but the one on the screen. */
    fun end() = lock.withLock {
        ended = true
        changed.signal()
    }

    override fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        try {
            val film = open().use(::Film)
            fps = film.fps
            frames = film.samples.size
            told()
            val able = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { !it.isEncoder && film.kind in it.supportedTypes && it.getCapabilitiesForType(film.kind).isFormatSupported(film.format) }
            check(able.any { played(film, it) }) { "nothing here can play it" }
        } catch (e: Exception) {
            Log.w("Reel", e)
            failed = true
            told()
        }
    }

    /** False if this decoder can't do it. */
    private fun played(film: Film, codec: MediaCodecInfo): Boolean = try {
        Lab(film, codec).use { develop(film, it) }
        true
    } catch (e: Exception) {
        Log.w("Reel", codec.name, e)
        false
    } finally {
        lock.withLock {
            shots.values.forEach { if (it !== seen.lastOrNull()) it.end() }
            shots.clear()
            latest = null
        }
    }

    private fun develop(film: Film, lab: Lab) {
        var way: IntRange? = null
        var asked = false // whether the way leads to what was wanted on the screen, and not only to what may be wanted next
        while (true) {
            val (want, now) = lock.withLock {
                while (!ended && toFetch() == null) changed.await()
                if (ended) return
                toFetch()!!.let { it to (it.first == at.mod(frames)) }
            }
            val start = film.start(want.first)
            val further = want.first >= lab.next && start <= lab.next + 8
            // What was asked for it brings first, or a finger that moves on and on would never see a picture. Only what comes even before that on the same way goes first.
            if (way == null || !asked || lab.next > way.last || further && want.first < way.first) {
                if (!further) lab.restart(start)
                way = want
                asked = now
            }
            val goal = way.last
            lab.go { n -> lock.withLock { (n !in shots && (near(n) || n == goal)).also { if (it) tidy() } } }?.let { shot ->
                lock.withLock {
                    shots[shot.n] = shot
                    latest = shot.takeIf { asked && it.n == goal && at !in shots }
                }
                told()
            }
        }
    }

    private fun toFetch() = toFetch(at, still, frames, shots::containsKey)
    private fun near(n: Int) = (at - n).mod(frames) <= BEHIND || (n - at).mod(frames) <= AHEAD
    private fun tidy() = shots.values.removeAll { shot -> (!near(shot.n) && shot !in seen && shot !== latest).also { if (it) shot.end() } }
}

/** What to fetch next to have what will soon be wanted at frame [at], from the first of these to the last. Null if it is all [there]. */
internal fun toFetch(at: Int, still: Boolean, frames: Int, there: (Int) -> Boolean): IntRange? {
    fun missing(by: Int) = (at + by).mod(frames).takeUnless(there)
    (0..min(if (still) 2 else AHEAD, frames - 1)).firstNotNullOfOrNull(::missing)?.let { return it..it }
    if (!still) return null
    val last = (1..min(NEAR, frames - 1)).firstNotNullOfOrNull { missing(-it) } ?: return null
    return (max(0, last - STRETCH + 1)..last).first { !there(it) }..last
}

/** The file of a clip, read at once: it is small. */
private class Film(file: AssetFileDescriptor) {
    class Sample(val from: Int, val size: Int, val us: Long, val whole: Boolean)

    val data: ByteBuffer = ByteBuffer.allocateDirect(file.length.toInt())
    val samples = mutableListOf<Sample>()
    val format: MediaFormat
    val kind get() = format.getString(MediaFormat.KEY_MIME)!!
    val fps: Float

    init {
        val from = MediaExtractor()
        try {
            from.setDataSource(file)
            format = from.getTrackFormat(0)
            from.selectTrack(0)
            var at = 0
            while (true) {
                val size = from.readSampleData(data, at)
                if (size < 0) break
                samples += Sample(at, size, from.sampleTime, from.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                at += size
                from.advance()
            }
        } finally {
            from.release()
        }
        fps = (samples.size - 1) * 1e6f / samples.last().us
    }

    fun frame(us: Long) = (us * fps / 1e6f).roundToInt()

    /** The last whole picture up to frame [n]. */
    fun start(n: Int) = (n downTo 0).first { samples[it].whole }
}

/** A decoder at work on a [film]. */
private class Lab(private val film: Film, codec: MediaCodecInfo) : AutoCloseable {
    private val decoder = MediaCodec.createByCodecName(codec.name)
    private val w = film.format.getInteger(MediaFormat.KEY_WIDTH)
    private val h = film.format.getInteger(MediaFormat.KEY_HEIGHT)
    private val prints = ImageReader.newInstance(w, h, ImageFormat.PRIVATE, 2, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE)
    private val copier = Copier(w, h)
    private val info = MediaCodec.BufferInfo()
    private var fed = 0
    private var waited = 0

    /** The frame that comes out next. */
    var next = 0
        private set

    init {
        try {
            film.format.setInteger("allow-frame-drop", 0) // MediaFormat.KEY_ALLOW_FRAME_DROP, from Android 12 on
            val most = codec.getCapabilitiesForType(film.kind).videoCapabilities!!.getSupportedFrameRatesFor(w, h).upper
            film.format.setInteger(MediaFormat.KEY_OPERATING_RATE, most.toInt()) // as fast as it can, for one frame back leads through many. Asked for more, some refuse
            decoder.configure(film.format, prints.surface, null, 0)
            decoder.start()
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    fun restart(from: Int) {
        decoder.flush()
        fed = from
        next = from
    }

    /** Goes on by one frame, if one is ready, and gives its picture if it is [wanted]. */
    fun go(wanted: (Int) -> Boolean): Shot? {
        feed()
        val i = decoder.dequeueOutputBuffer(info, 10_000)
        if (i < 0) {
            check(++waited < 500) { "the decoder stands still at $next" }
            return null
        }
        waited = 0
        if (info.size == 0 && info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
            decoder.releaseOutputBuffer(i, false)
            check(next == film.samples.size) { "it ends at $next" }
            return null
        }
        val n = film.frame(info.presentationTimeUs)
        check(n == next) { "frame $n came, not $next" }
        next++
        val shown = wanted(n)
        decoder.releaseOutputBuffer(i, shown)
        return if (shown) prints.next().use { Shot(n, copier.copy(it)) } else null
    }

    private fun feed() {
        while (fed <= film.samples.size) {
            val i = decoder.dequeueInputBuffer(0)
            if (i < 0) return
            val sample = film.samples.getOrNull(fed++)
            if (sample == null) decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            else {
                film.data.limit(sample.from + sample.size).position(sample.from)
                decoder.getInputBuffer(i)!!.put(film.data)
                decoder.queueInputBuffer(i, 0, sample.size, sample.us, 0)
            }
        }
    }

    override fun close() {
        decoder.release()
        prints.close()
        copier.close()
    }
}

private const val AHEAD = 5
private const val BEHIND = 13
private const val NEAR = 5 // with fewer than so many left behind it, the next
private const val STRETCH = 9 // are fetched
private const val SEEN = 2
private const val KEPT = BEHIND + 1 + AHEAD + SEEN + 1 // the last for where the decoder was going
