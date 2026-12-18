package com.serigalan.kompendium.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.serigalan.kompendium.data.NewsItem
import com.serigalan.kompendium.data.SearchHit
import com.serigalan.kompendium.data.Store

sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Tabs : Screen
    data object Menu : Screen
    data class MenuPage(val section: MenuSection) : Screen
    data object Languages : Screen
    data object Downloads : Screen
    data object About : Screen
    data class News(val index: Int) : Screen
    data class Read(val tabId: Long) : Screen
}

private fun Place.root(): Screen = when (this) {
    Place.HOME -> Screen.Home
    Place.SEARCH -> Screen.Search
    Place.TABS -> Screen.Tabs
    Place.MENU -> Screen.Menu
}

/** Screen stack. Choosing a tab clears it; opening pushes; back pops. */
class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val top: Screen get() = stack.last()

    val place: Place?
        get() = when (stack.first()) {
            Screen.Home -> Place.HOME
            Screen.Search -> Place.SEARCH
            Screen.Tabs -> Place.TABS
            Screen.Menu -> Place.MENU
            else -> null
        }

    fun tab(place: Place) {
        stack.clear()
        stack.add(place.root())
    }

    fun open(screen: Screen) {
        if (top != screen) stack.add(screen)
    }

    /** Replaces the top screen (used to swap one article tab for another). */
    fun replace(screen: Screen) {
        stack[stack.lastIndex] = screen
    }

    fun back(): Boolean {
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            return true
        }
        if (top != Screen.Home) {
            tab(Place.HOME)
            return true
        }
        return false
    }

    /** Opens an article tab on top of the current place. */
    fun read(tabId: Long) {
        if (top is Screen.Read) replace(Screen.Read(tabId)) else open(Screen.Read(tabId))
    }
}

/** State that outlives a screen: search results and the news of the home screen. */
class Session {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<SearchHit>?>(null)
    var searchError by mutableStateOf<Int?>(null)
    var news by mutableStateOf<List<NewsItem>?>(null)
    var newsLang by mutableStateOf<String?>(null)
    var newsError by mutableStateOf<Int?>(null)
    var newsAt = 0L
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun App(store: Store, nav: Nav, session: Session = remember { Session() }, onScreen: (Screen) -> Unit = {}) {
    CompositionLocalProvider(LocalStore provides store) {
        val top = nav.top
        LaunchedEffect(top) { onScreen(top) }
        BackHandler(enabled = nav.stack.size > 1 || top != Screen.Home) { nav.back() }
        Column(
            Modifier
                .fillMaxSize()
                .background(Paper)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Box(Modifier.weight(1f)) {
                when (top) {
                    Screen.Home -> HomeScreen(nav, session)
                    Screen.Search -> SearchScreen(nav, session)
                    Screen.Tabs -> TabsScreen(nav)
                    Screen.Menu -> MenuScreen(nav)
                    is Screen.MenuPage -> MenuPageScreen(nav, top.section)
                    Screen.Languages -> LanguagesScreen(nav)
                    Screen.Downloads -> DownloadsScreen(nav)
                    Screen.About -> AboutScreen(nav)
                    is Screen.News -> NewsScreen(nav, session, top.index)
                    is Screen.Read -> ReadScreen(nav, top.tabId)
                }
            }
            val showTabs = !WindowInsets.isImeVisible &&
                (store.settings.tabBar || nav.stack.size == 1)
            if (showTabs) MainTabs(nav.place) { nav.tab(it) }
        }
    }
}

/** A paged list screen body: pages with the arrow bar on the right, volume keys turn pages. */
@Composable
fun PagedList(
    state: PagedState,
    modifier: Modifier = Modifier,
    /** False for lists of rows that reach the edges, like the menu; rows then pad their text. */
    inset: Boolean = true,
    content: @Composable () -> Unit,
) {
    KeyTurnTarget { state.turn(it) }
    // The page bar only shows when there is more than one page; until then the list has the
    // whole width. A wider list never needs more pages, so this cannot flip back and forth.
    val pages = state.count > 1
    Row(modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(
                    if (inset) Modifier.padding(start = 16.dp, top = 14.dp, bottom = 10.dp, end = if (pages) 4.dp else 16.dp)
                    else Modifier,
                ),
        ) {
            CompositionLocalProvider(LocalPageSize provides DpSize(maxWidth, maxHeight)) {
                Paged(state, Modifier.fillMaxSize(), content = content)
            }
        }
        if (pages) PageBar(state)
    }
}
