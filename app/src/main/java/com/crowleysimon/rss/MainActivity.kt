package com.crowleysimon.rss

import android.app.UiModeManager
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.crowleysimon.family.ui.components.LocalFamilyHintBarStyle
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.settings.HintBarStyle
import com.crowleysimon.rss.settings.ThemeMode
import com.crowleysimon.rss.settings.toFamily
import com.crowleysimon.rss.ui.RssRoot
import com.crowleysimon.rss.ui.nav.AppController
import com.crowleysimon.rss.ui.nav.HardwareKey
import com.crowleysimon.rss.ui.nav.IncomingIntent
import com.crowleysimon.rss.ui.nav.IncomingIntentParser
import com.crowleysimon.rss.ui.nav.Navigator
import com.crowleysimon.rss.ui.theme.RssTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val navigator = Navigator()
    private val controller = AppController(navigator)

    @Inject
    lateinit var settings: SettingsStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        navigator.restoreState(savedInstanceState)
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val themeMode by settings.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val hintBarStyle by settings.hintBarStyle
                .collectAsStateWithLifecycle(initialValue = HintBarStyle.DEFAULT)
            val darkTheme = isSystemInDarkTheme()
            LaunchedEffect(themeMode) {
                context.getSystemService(UiModeManager::class.java)
                    .setApplicationNightMode(themeMode.toUiNightMode())
            }
            LaunchedEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                        )
                    },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                        )
                    },
                )
            }
            RssTheme(darkTheme = darkTheme) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalFamilyHintBarStyle provides hintBarStyle.toFamily()) {
                        RssRoot(navigator = navigator, controller = controller)
                    }
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_CALL) {
            if (event.repeatCount == 0 && controller.hardwareShortcutsEnabled) {
                controller.handleKey(HardwareKey.Call)
            }
            // Call is never an editor action. Consume it even while a text field owns
            // the IME so the platform dialer cannot open over the draft.
            return true
        }
        if (event.repeatCount == 0 && controller.hardwareShortcutsEnabled) {
            when (keyCode) {
                KeyEvent.KEYCODE_STAR -> {
                    controller.handleKey(HardwareKey.Star)
                    return true
                }

                KeyEvent.KEYCODE_POUND -> {
                    controller.handleKey(HardwareKey.Pound)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        navigator.saveState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    internal fun handleIncomingIntent(intent: Intent?) {
        when (val incoming = IncomingIntentParser.parse(intent)) {
            is IncomingIntent.SharedFeedText -> controller.receiveSharedFeedText(incoming.text)
            is IncomingIntent.FeedUrl -> controller.receiveSharedFeedText(incoming.url)
            is IncomingIntent.OpmlUri -> controller.receiveOpmlUri(incoming.uri)
            null -> Unit
        }
    }

    internal fun receiveSharedFeedIntent(intent: Intent?) {
        handleIncomingIntent(intent)
    }
}
