package com.serigalan.kompendium

import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mudita.mmd.ThemeMMD
import com.serigalan.kompendium.data.PageKeys
import com.serigalan.kompendium.data.Parser
import com.serigalan.kompendium.ui.App
import com.serigalan.kompendium.ui.AppLanguage
import com.serigalan.kompendium.ui.KeyTurns
import com.serigalan.kompendium.ui.Nav
import com.serigalan.kompendium.ui.Place
import com.serigalan.kompendium.ui.Screen

class MainActivity : ComponentActivity() {

    internal val nav = Nav()
    private lateinit var keyHolder: View
    internal val store get() = (application as KompendiumApp).store

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.WHITE, Color.BLACK),
            navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.BLACK),
        )
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        setContent {
            AppLanguage(store.settings.appLang) {
                ThemeMMD {
                    App(store, nav, onScreen = { if (it != Screen.Search) holdKeys() })
                }
            }
        }
        // Like the Bible app: an invisible focusable view keeps key events away from the
        // Compose focus system, so the volume and page keys always reach dispatchKeyEvent.
        keyHolder = View(this).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            defaultFocusHighlightEnabled = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addContentView(keyHolder, ViewGroup.LayoutParams(1, 1))
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        holdKeys()
    }

    private fun editing(): Boolean = currentFocus?.onCheckIsTextEditor() == true

    fun holdKeys() {
        if (::keyHolder.isInitialized && !editing()) keyHolder.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val target = KeyTurns.target
        if (target != null && !editing()) {
            val keys = store.settings.pageKeys
            val forward: Boolean? = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_DOWN -> true
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_PAGE_UP -> false
                KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_UP -> {
                    val audio = getSystemService(AudioManager::class.java)
                    if (keys == PageKeys.OFF || audio?.isMusicActive == true) null
                    else (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) == (keys == PageKeys.DOWN_FORWARD)
                }
                else -> null
            }
            if (forward != null) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) target(forward)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Opens wikipedia.org article links in a tab. */
    internal fun handle(intent: Intent?) {
        val uri: Uri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return
        val host = uri.host ?: return
        val lang = host.substringBefore('.').takeIf { host.endsWith("wikipedia.org") && it != "www" && it != "m" } ?: return
        val path = uri.encodedPath ?: return
        if (!path.startsWith("/wiki/")) return
        val title = Parser.decode(path.removePrefix("/wiki/")).replace('_', ' ')
        val fragment = uri.fragment?.let { "#$it" } ?: ""
        if (title.isBlank()) return
        val id = store.open(lang, title + fragment)
        nav.tab(Place.TABS)
        nav.open(Screen.Read(id))
    }
}
