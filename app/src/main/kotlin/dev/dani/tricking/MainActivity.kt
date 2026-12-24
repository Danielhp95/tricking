package dev.dani.tricking

import android.app.Application
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.dani.tricking.ui.EditScreen
import dev.dani.tricking.ui.GlossaryScreen
import dev.dani.tricking.ui.GraphData
import dev.dani.tricking.ui.GraphScreen
import dev.dani.tricking.ui.PrepareGraph
import dev.dani.tricking.ui.Tabs
import dev.dani.tricking.ui.TrickScreen
import dev.dani.tricking.ui.TrickingTheme
import dev.dani.tricking.ui.TricksScreen
import dev.dani.tricking.ui.rememberGraph
import java.io.File

class App : Application() {
    val catalogue by lazy { Catalogue.parse(assets.open("index.json").bufferedReader().use { it.readText() }) }
    val tricks by lazy { catalogue.trickSearch() }
    val terms by lazy { catalogue.termSearch() }
    val graph by lazy { GraphData(catalogue) }
    val greenlights by lazy { GreenlightStore(File(filesDir, "greenlights.json")) }
    val collections by lazy { CollectionStore(File(filesDir, "collections.json")) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { TrickingTheme { Pages(application as App) } }
    }

    @Composable
    private fun Pages(app: App) {
        val nav = rememberNavController()
        val edits by app.greenlights.edits.collectAsStateWithLifecycle()
        val collections by app.collections.all.collectAsStateWithLifecycle()
        PrepareGraph { app.graph }
        val quick = tween<Float>(140)
        val glide = tween<IntOffset>(220)
        fun NavBackStackEntry.isTab() = destination.route in setOf("tricks", "graph", "glossary")
        NavHost(
            nav, "tricks", Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            // A page comes in from the right and leaves to it. A tab only fades.
            enterTransition = { if (targetState.isTab()) fadeIn(quick) else fadeIn(quick) + slideInHorizontally(glide) { it / 12 } },
            exitTransition = { fadeOut(quick) },
            popEnterTransition = { fadeIn(quick) },
            popExitTransition = { if (initialState.isTab()) fadeOut(quick) else fadeOut(quick) + slideOutHorizontally(glide) { it / 12 } },
        ) {
            composable("tricks") { here ->
                val list = rememberLazyListState()
                Tabs("Tricks", { list.animateScrollToItem(0) }, { nav.tab(it) }) {
                    TricksScreen(app.catalogue, app.tricks, list, open = { nav.go(here, "trick/${it.id}") })
                }
            }
            composable("graph") { here ->
                val graph = rememberGraph(app.catalogue, app.graph)
                Tabs("Graph", { graph.start() }, { nav.tab(it) }) {
                    GraphScreen(graph, app.catalogue, app.tricks, collections, open = { nav.go(here, "trick/${it.id}") })
                }
            }
            composable("graph/{id}") { here ->
                val graph = rememberGraph(app.catalogue, app.graph, app.trick(here)?.id)
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    GraphScreen(graph, app.catalogue, app.tricks, collections, open = { nav.go(here, "trick/${it.id}") }, back = { nav.leave(here) })
                }
            }
            composable("glossary") { here ->
                val list = rememberLazyListState()
                Tabs("Glossary", { list.animateScrollToItem(0) }, { nav.tab(it) }) {
                    GlossaryScreen(app.catalogue, app.terms, list, open = { nav.go(here, "trick/${it.id}") })
                }
            }
            composable("trick/{id}") { here ->
                val trick = app.trick(here) ?: return@composable
                TrickScreen(
                    trick, app.catalogue, edits[trick.id] ?: trick.greenlights,
                    open = { nav.go(here, "trick/$it") },
                    inGraph = { nav.go(here, "graph/${trick.id}") },
                    edit = { nav.go(here, "edit/${trick.id}") },
                    back = { nav.leave(here) },
                )
            }
            composable("edit/{id}") { here ->
                val trick = app.trick(here) ?: return@composable
                EditScreen(
                    trick, app.catalogue.byId[trick.base], edits[trick.id] ?: trick.greenlights,
                    save = { lines ->
                        if (!app.greenlights.save(trick.id, lines, trick.greenlights)) {
                            Toast.makeText(this@MainActivity, "Not saved: the phone's storage may be full", Toast.LENGTH_LONG).show()
                        }
                    },
                    back = { nav.leave(here) },
                )
            }
        }
    }

    private fun App.trick(entry: NavBackStackEntry) = catalogue.byId[entry.arguments?.getString("id")]

    // Only the page on screen may move on, so a double tap opens one page and not two.
    private val NavBackStackEntry.onScreen get() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    private fun NavHostController.go(from: NavBackStackEntry, route: String) {
        if (from.onScreen) navigate(route)
    }

    private fun NavHostController.leave(page: NavBackStackEntry) {
        if (page.onScreen) popBackStack()
    }

    /** Opens a main screen by the name on its tab. */
    private fun NavHostController.tab(name: String) = navigate(name.lowercase()) {
        popUpTo("tricks") { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
