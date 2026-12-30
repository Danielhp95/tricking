package dev.dani.tricking

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLContext
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.blue
import androidx.core.graphics.green
import androidx.core.graphics.red
import androidx.test.platform.app.InstrumentationRegistry
import dev.dani.tricking.ui.Look
import dev.dani.tricking.ui.Scene
import dev.dani.tricking.ui.Stage
import dev.dani.tricking.ui.dyes
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.measureNanoTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What may happen where figures are drawn, without any page: whatever it is, the next picture is there, and looks as ever. */
class StageTest {
    private val device = InstrumentationRegistry.getInstrumentation()
    private val app = device.targetContext.applicationContext as App

    @After fun giveTheGraphicsBack() { have(EGL14.EGL_NO_CONTEXT) }

    /** As in an app that was just opened, but for the graphics, which stay from one to the next. */
    private fun figures() = Figures(app.assets, app.getSharedPreferences("figures-test", Context.MODE_PRIVATE), device.context.assets)
    private fun Figures.twist() = runBlocking { load("butterfly-twist") }!!
    private fun Figures.prepared() = also { runBlocking { it.prepare() } }

    /** A view of a figure, which can be asked what is drawn there. */
    private class View(private val figure: Figure, private var width: Int = 300, private var height: Int = 400) {
        private val texture = SurfaceTexture(false)
        val came = LinkedBlockingQueue<Boolean>()
        private val screen = Stage.Screen(texture, width, height) { _, drawn -> came.add(drawn) }

        fun show() = apply { screen.show(Scene(figure, figure.body.outfits[0], 20f, Look(), lightColorScheme().dyes, Color.Gray, Color.White)) }
        fun size(width: Int, height: Int) = apply {
            this.width = width
            this.height = height
            screen.size(width, height)
        }
        fun end() = screen.end()

        fun picture(): Bitmap {
            onStage {} // after all that waited
            val copied = LinkedBlockingQueue<Int>()
            val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(Surface(texture), picture, copied::add, Handler(Looper.getMainLooper()))
            assertEquals(PixelCopy.SUCCESS, copied.poll(5, TimeUnit.SECONDS))
            return picture
        }
    }

    /** The first picture in a view of its own. */
    private fun picture(figure: Figure, width: Int = 300, height: Int = 400): Bitmap {
        val view = View(figure, width, height).show()
        assertEquals("no picture", true, view.came.poll(10, TimeUnit.SECONDS))
        return view.picture().also { view.end() }
    }

    private fun assertSame(expected: Bitmap, now: Bitmap) = assertTrue("it looks different", now.sameAs(expected))

    @Test fun thereIsABodyInThePictureAlsoWithoutItsPrint() {
        fun read(from: AssetManager, name: String) = from.open(name).use { it.readBytes() }
        for (figure in listOf(figures().twist(), Figure(Body(read(app.assets, "body.bin")), read(device.context.assets, "figures/butterfly-twist.bin")))) {
            val points = IntArray(300 * 400).also { picture(figure).getPixels(it, 0, 300, 0, 0, 300, 400) }
            val colored = points.count { it.red != it.green || it.green != it.blue } // the floor and the shadow are grey
            assertTrue("$colored", colored in 4_000..9_000)
        }
    }

    @Test fun theGraphicsMayBeTakenAway() {
        val figure = figures().twist()
        val view = View(figure).show()
        val before = view.picture()
        takeTheGraphicsAway()
        assertSame(before, view.show().picture())
        takeTheGraphicsAway()
        assertSame(before, picture(figure))
        assertEquals(listOf(true), view.came.toList())
        view.end()
    }

    @Test fun whatIsPreparedIsNotDoneAgain() {
        val expected = picture(figures().twist())
        val figures = figures().prepared()
        val figure = figures.twist()
        for (k in 0 until figure.body.places.capacity()) figure.body.places.put(k, 0) // the graphics have their own by now
        assertSame(expected, picture(figure))
        figures.prepared()
        assertSame(expected, picture(figure))
    }

    @Test fun aViewMayAskWhileItIsBeingPrepared() {
        val expected = picture(figures().twist())
        repeat(12) { k ->
            val figures = figures()
            View(figures().twist()).show().run { picture(); takeTheGraphicsAway(); end() }
            val preparing = thread { figures.prepared() }
            Thread.sleep(k * 8L)
            assertSame(expected, picture(figures.twist()))
            preparing.join()
            assertSame(expected, picture(figures.twist()))
        }
    }

    @Test fun whatCannotBePreparedHarmsNothing() {
        val expected = picture(figures().twist())
        val gone = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { recycle() }
        runBlocking { Stage.prepare(Body(app.assets.open("body.bin").use { it.readBytes() }, gone)) }
        assertSame(expected, picture(figures().twist()))
    }

    @Test fun aViewMayGoAtAnyTime() {
        val figure = figures().twist()
        val expected = picture(figure)
        repeat(20) { k ->
            if (k % 3 == 0) View(figure).show().run { picture(); takeTheGraphicsAway(); end() } // so that the next first picture takes long
            val view = View(figure).show()
            Thread.sleep(k * 3L)
            view.end()
        }
        assertSame(expected, picture(figure))
    }

    @Test fun aViewWithoutASizeWaitsForOne() {
        val figure = figures().twist()
        val view = View(figure, 0, 400).show()
        onStage {}
        assertNull(view.came.poll())
        view.size(300, 400)
        assertEquals(true, view.came.poll(10, TimeUnit.SECONDS))
        assertSame(picture(figure), view.picture())
        view.end()
    }

    @Test fun aViewIsFilledAtOnceWhenItsSizeChanges() {
        val figure = figures().twist()
        val view = View(figure).show()
        view.picture()
        assertSame(picture(figure, 500, 280), view.size(500, 280).picture())
        assertSame(picture(figure, 200, 350), view.size(200, 350).picture())
        view.end()
    }

    @Test fun whatCannotBeReadIsNotShown() {
        val figures = figures()
        assertNull(runBlocking { figures.load("raiz") }) // some text in its place
        assertNull(runBlocking { figures.load("corkscrew") }) // nothing in its place
        assertNotNull(figures.twist())
        val bodiless = Figures(device.context.assets, app.getSharedPreferences("figures-test", Context.MODE_PRIVATE)).prepared()
        assertNull(runBlocking { bodiless.load("butterfly-twist") })
    }

    @Test fun whetherATrickIsThereIsKnownAtOnce() { // the first page waits for it, and there may be hundreds of them
        val least = (1..5).minOf {
            val figures = Figures(app.assets, app.getSharedPreferences("figures-test", Context.MODE_PRIVATE))
            measureNanoTime { app.catalogue.tricks.first() in figures } / 1e6
        }
        assertTrue("$least ms", least < 5)
    }

    private companion object {
        /** Does this where figures are drawn, after all that waits there. */
        fun <T : Any> onStage(work: () -> T): T {
            val done = LinkedBlockingQueue<T>()
            val stage = Thread.getAllStackTraces().keys.single { it.name == "3D" } as HandlerThread
            Handler(stage.looper).post { done.add(work()) }
            return checkNotNull(done.poll(10, TimeUnit.SECONDS))
        }

        /** The graphics can't be used from now on, as at times when the app was away: this thread has them instead. Some view must have been the last to draw. */
        fun takeTheGraphicsAway() {
            val context = onStage { EGL14.eglGetCurrentContext().also { have(EGL14.EGL_NO_CONTEXT) } }
            assertTrue(context != EGL14.EGL_NO_CONTEXT && have(context))
        }

        fun have(context: EGLContext) = EGL14.eglMakeCurrent(EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY), EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, context)
    }
}
