package com.sbf.lightspeed.search

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.ui.theme.DeckTheme
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTheme

/** Standalone Search Hub configuration: overscroll slots, history, target browser, engine catalog. */
class SearchHubSettingsActivity : ComponentActivity() {
    companion object {
        @Volatile var isActive: Boolean = false
        const val EXTRA_RETURN_TO_OVERLAY = "extra_return_to_overlay"
        const val EXTRA_FROM_LEFT = "extra_from_left"
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
        const val EXTRA_MODE = "extra_mode"
    }

    private var returnToOverlayOnFinish = false
    private var returnFromLeft = false
    private var returnInitialTab = 0
    private var returnMode: String? = null
    private var shouldReopenOnDestroy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        returnToOverlayOnFinish = intent?.getBooleanExtra(EXTRA_RETURN_TO_OVERLAY, false) == true
        returnFromLeft = intent?.getBooleanExtra(EXTRA_FROM_LEFT, false) == true
        returnInitialTab = intent?.getIntExtra(EXTRA_INITIAL_TAB, 0) ?: 0
        returnMode = intent?.getStringExtra(EXTRA_MODE)
        LightspeedLocaleEngine.init(this)
        enableEdgeToEdge()
        setContent {
            LightspeedTheme(forceDark = true) {
                DeckTheme {
                    val lsColors = LightspeedStyle.colors
                    CompositionLocalProvider(LocalContentColor provides lsColors.textPrimary) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(androidx.compose.ui.graphics.Color.Black)
                                .background(lsColors.dialogSurface.copy(alpha = 0.24f))
                                .navigationBarsPadding()
                                .imePadding()
                        ) {
                            SearchHubSettingsScreen(onBack = {
                                shouldReopenOnDestroy = returnToOverlayOnFinish
                                finish()
                            })
                        }
                    }
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        shouldReopenOnDestroy = returnToOverlayOnFinish
        super.onBackPressed()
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

    override fun onDestroy() {
        super.onDestroy()
        if (shouldReopenOnDestroy && isFinishing) {
            val svc = LightspeedAccessibilityService.instance ?: return
            val mode = SearchHubMode.entries.firstOrNull { it.name == returnMode } ?: SearchHubMode.entries.first()
            SearchHubOverlayHost.show(
                service = svc,
                mode = mode,
                fromLeftFlank = returnFromLeft,
                initialTab = returnInitialTab
            )
        }
    }
}
