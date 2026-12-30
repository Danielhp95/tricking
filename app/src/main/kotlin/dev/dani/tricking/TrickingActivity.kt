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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.dani.tricking.ui.AddScreen
import dev.dani.tricking.ui.Bookmark
import dev.dani.tricking.ui.ClipPlayer
import dev.dani.tricking.ui.CollectionScreen
import dev.dani.tricking.ui.CollectionsScreen
import dev.dani.tricking.ui.Deleted
import dev.dani.tricking.ui.EditScreen
import dev.dani.tricking.ui.GlossaryScreen
import dev.dani.tricking.ui.GraphData
import dev.dani.tricking.ui.GraphScreen
import dev.dani.tricking.ui.GraphState
import dev.dani.tricking.ui.PrepareGraph
import dev.dani.tricking.ui.SettingsScreen
import dev.dani.tricking.ui.Tabs
import dev.dani.tricking.ui.TrickScreen
import dev.dani.tricking.ui.TrickingTheme
import dev.dani.tricking.ui.TricksScreen
import dev.dani.tricking.ui.rememberGraph
import java.io.File
import kotlin.concurrent.thread
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json

class App : Application() {
    val catalogue by lazy { Catalogue.parse(assets.open("index.json").bufferedReader().use { it.readText() }) }
    val tricks by lazy { catalogue.trickSearch() }
    val terms by lazy { catalogue.termSearch() }
    val graph by lazy { GraphData(catalogue) }
    lateinit var figures: Figures
    val greenlights by lazy { GreenlightStore(File(filesDir, "greenlights.json")) }
    val collections by lazy { CollectionStore(File(filesDir, "collections.json")) }

    override fun onCreate() {
        super.onCreate()
        figures = Figures(assets, getSharedPreferences("figures", MODE_PRIVATE))
        thread { // read while Android still makes the window
            tricks.find("b")
            collections
            greenlights
        }
    }
}

class TrickingActivity : ComponentActivity() {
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
        var deleted by rememberSaveable(stateSaver = Saver({ it?.let(Json::encodeToString) }, { Json.decodeFromString<Deleted>(it) })) { mutableStateOf<Deleted?>(null) }
        PrepareGraph { app.graph }
        LaunchedEffect(Unit) {
            delay(1_000)
            if (app.figures.any(app.catalogue)) app.figures.prepare() // so that the first trick in 3D is there at once
        }
        val quick = tween<Float>(90)
        val glide = tween<IntOffset>(160)
        @Composable fun GraphPage(here: NavBackStackEntry, graph: GraphState) = Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            GraphScreen(graph, app.catalogue, app.tricks, collections, open = { nav.open(here, it) }, back = { nav.leave(here) })
        }
        /** A page whose collection is gone, because it could not be stored before Android ended the app. */
        @Composable fun Gone() = LaunchedEffect(Unit) { nav.popBackStack() }
        fun NavBackStackEntry.isTab() = destination.route in setOf("tricks", "graph", "glossary", "collections")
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
                    TricksScreen(app.catalogue, app.tricks, list, settings = { nav.go(here, "settings") }, open = { nav.open(here, it) })
                }
            }
            composable("graph") { here ->
                val graph = rememberGraph(app.catalogue, app.graph)
                Tabs("Graph", { graph.start() }, { nav.tab(it) }) {
                    GraphScreen(graph, app.catalogue, app.tricks, collections, open = { nav.open(here, it) })
                }
            }
            composable("graph/{id}") { here -> GraphPage(here, rememberGraph(app.catalogue, app.graph, app.trick(here)?.id)) }
            composable("graph/collection/{id}") { here -> GraphPage(here, rememberGraph(app.catalogue, app.graph, marked = listOfNotNull(here.arguments?.getString("id")))) }
            composable("settings") { here -> SettingsScreen(app.figures, back = { nav.leave(here) }) }
            composable("glossary") { here ->
                val list = rememberLazyListState()
                Tabs("Glossary", { list.animateScrollToItem(0) }, { nav.tab(it) }) {
                    GlossaryScreen(app.catalogue, app.terms, list, open = { nav.open(here, it) })
                }
            }
            composable("collections") { here ->
                val list = rememberLazyListState()
                Tabs("Collections", { list.animateScrollToItem(0) }, { nav.tab(it) }) {
                    CollectionsScreen(
                        collections, app.catalogue, list, deleted,
                        open = { nav.go(here, "collection/${it.id}") },
                        make = { name, color -> written(app.collections.add(name, color)) },
                        undo = {
                            written(app.collections.restore(it.collection, it.at))
                            deleted = null
                        },
                        forget = { deleted = null },
                    )
                }
            }
            composable("collection/{id}") { here ->
                val now = collections.find { it.id == here.arguments?.getString("id") }
                val last = remember { mutableStateOf(now) }
                if (now != null) last.value = now
                val collection = last.value ?: return@composable Gone() // still there while a deleted one's page goes away
                CollectionScreen(
                    collection, app.catalogue,
                    open = { nav.open(here, it) },
                    add = { nav.go(here, "collection/${collection.id}/add") },
                    showAhead = { written(app.collections.showAhead(collection.id, it)) },
                    inGraph = { nav.go(here, "graph/collection/${collection.id}") },
                    change = { name, color -> written(app.collections.change(collection.id, name, color)) },
                    delete = {
                        deleted = Deleted(collection, collections.indexOf(collection))
                        written(app.collections.remove(collection.id))
                        nav.leave(here)
                    },
                    back = { nav.leave(here) },
                )
            }
            composable("collection/{id}/add") { here ->
                val collection = collections.find { it.id == here.arguments?.getString("id") } ?: return@composable Gone()
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    AddScreen(collection, app.catalogue, app.tricks, toggle = { written(app.collections.toggle(collection.id, it.id)) }, back = { nav.leave(here) })
                }
            }
            composable("trick/{id}") { here ->
                val trick = app.trick(here) ?: return@composable
                TrickScreen(
                    trick, app.catalogue, edits[trick.id] ?: trick.greenlights,
                    open = { app.catalogue.byId[it]?.let { next -> nav.open(here, next) } },
                    inGraph = { nav.go(here, "graph/${trick.id}") },
                    edit = { nav.go(here, "edit/${trick.id}") },
                    back = { nav.leave(here) },
                    bookmark = {
                        Bookmark(
                            trick.id, collections,
                            toggle = { written(app.collections.toggle(it.id, trick.id)) },
                            make = { name, color -> written(app.collections.add(name, color, trick.id)) },
                        )
                    },
                )
            }
            composable("edit/{id}") { here ->
                val trick = app.trick(here) ?: return@composable
                EditScreen(
                    trick, app.catalogue.byId[trick.base], edits[trick.id] ?: trick.greenlights,
                    save = { lines -> written(app.greenlights.save(trick.id, lines, trick.greenlights)) },
                    back = { nav.leave(here) },
                )
            }
        }
    }

    /** Says so if something could not be [saved]. */
    private fun written(saved: Boolean) {
        if (!saved) Toast.makeText(this, "Not saved: the phone's storage may be full", Toast.LENGTH_LONG).show()
    }

    private fun App.trick(entry: NavBackStackEntry) = catalogue.byId[entry.arguments?.getString("id")]

    // Only the page on screen may move on, so a double tap opens one page and not two.
    private val NavBackStackEntry.onScreen get() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    private fun NavHostController.go(from: NavBackStackEntry, route: String) {
        if (from.onScreen) navigate(route)
    }

    /** Opens the page of a [trick]. The clip it starts with, if it doesn't start in 3D, is fetched while it is being put together. */
    private fun NavHostController.open(from: NavBackStackEntry, trick: Trick) {
        if (!from.onScreen) return
        val app = application as App
        trick.clip?.takeUnless { app.figures.first && trick in app.figures }?.let { ClipPlayer.prepare(app.assets, it) }
        navigate("trick/${trick.id}")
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
