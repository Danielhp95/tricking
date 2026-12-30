package dev.dani.tricking

import android.content.Context
import android.content.res.AssetManager
import androidx.test.platform.app.InstrumentationRegistry
import dev.dani.tricking.ui.Reel
import org.junit.rules.ExternalResource

/** Pages open with the clip, as after installing, whatever was looked at last on this phone. The tricks in 3D may move as in other files. */
class FirstStart(private val moves: AssetManager? = null) : ExternalResource() {
    private val device = InstrumentationRegistry.getInstrumentation()
    private val app = device.targetContext.applicationContext as App
    private val settings = device.targetContext.getSharedPreferences("figures-test", Context.MODE_PRIVATE)
    private lateinit var real: Figures

    override fun before() {
        real = app.figures
        settings.edit().clear().commit()
        app.figures = again()
    }

    /** What the app finds when it is opened anew. */
    fun again() = Figures(app.assets, settings, moves ?: app.assets)

    override fun after() { app.figures = real }
}

/** How many clips are at work, on a page or for one. */
fun reels() = Thread.getAllStackTraces().keys.count { it is Reel }
