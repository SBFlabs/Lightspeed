package com.sbf.lightspeed.search

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.overrideZeroTransition
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedTheme

/**
 * Lightspeed Search Hub host. A regular activity (not an accessibility overlay window) so IME insets and
 * focus behave identically on Android 15/16; the Cruise overlay is dismissed before this opens.
 */
class SearchHubActivity : ComponentActivity() {
    companion object {
        @Volatile var isActive: Boolean = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LightspeedLocaleEngine.init(this)
        enableEdgeToEdge()
        overrideZeroTransition()
        window.setBackgroundDrawable(ColorDrawable(Color.argb(214, 11, 14, 20)))
        val mode = runCatching { SearchHubMode.valueOf(intent.getStringExtra(SearchHubSession.EXTRA_MODE) ?: "") }
            .getOrDefault(SearchHubMode.SEARCH)
        val fromLeft = intent.getBooleanExtra(SearchHubSession.EXTRA_FROM_LEFT, false)
        val initialTab = intent.getIntExtra(SearchHubSession.EXTRA_INITIAL_TAB, 0)
        val openQuickNote = intent.getBooleanExtra(SearchHubSession.EXTRA_OPEN_QUICK_NOTE, false)
        setContent {
            LightspeedTheme(forceDark = true) {
                DeckTheme {
                    SearchHubScreen(
                        mode = mode,
                        invokedFromLeft = fromLeft,
                        initialTab = initialTab,
                        openQuickNote = openQuickNote,
                        onExit = { finish() },
                        onOpenSettings = {
                            startActivity(
                                Intent(this, SearchHubSettingsActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            )
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isActive = true
        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
    }

    override fun onPause() {
        super.onPause()
        isActive = false
        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
    }

    override fun finish() {
        finishAndRemoveTask()
        super.finish()
        overrideZeroTransition()
    }

    override fun onDestroy() {
        isActive = false
        LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
        super.onDestroy()
    }
}
