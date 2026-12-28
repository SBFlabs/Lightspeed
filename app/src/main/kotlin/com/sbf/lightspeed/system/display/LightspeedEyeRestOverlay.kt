package com.sbf.lightspeed.system.display

import android.annotation.TargetApi
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.R
import com.sbf.lightspeed.settings.DeckThemeManager
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.OverlayLifecycleOwner
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTheme
import com.sbf.lightspeed.ui.theme.LightspeedTokens

object LightspeedEyeRestOverlay {

    private const val CHANNEL_ID = "lightspeed_wellness_channel"
    private val mainHandler = Handler(Looper.getMainLooper())
    private var composeView: ComposeView? = null
    private var windowManager: WindowManager? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var keyguardManager: KeyguardManager? = null
    private var keyguardListener: Any? = null

    fun isShowing(): Boolean = composeView != null

    private fun isKeyguardLocked(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return km?.isKeyguardLocked == true
    }

    fun showFullscreen(context: Context, onDismiss: () -> Unit, onSnooze: () -> Unit) {
        mainHandler.post {
            dismiss()
            val service = (context as? LightspeedAccessibilityService)
                ?: LightspeedAccessibilityService.instance ?: return@post
            if (isKeyguardLocked(service)) return@post
            val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            windowManager = wm

            val lifecycle = OverlayLifecycleOwner().apply { onCreate() }
            lifecycleOwner = lifecycle

            val view = ComposeView(service).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    LightspeedTheme {
                        EyeRestFullscreenContent(
                            context = service,
                            onDismiss = { dismiss(); onDismiss() },
                            onSnooze = { dismiss(); onSnooze() }
                        )
                    }
                }
            }

            lifecycle.attachToView(view)
            lifecycle.onStart()
            lifecycle.onResume()

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setFitInsetsTypes(0)
                    setFitInsetsSides(0)
                    setFitInsetsIgnoringVisibility(true)
                }
            }

            try {
                wm.addView(view, params)
                composeView = view
                registerKeyguardListener(service)
                if (isKeyguardLocked(service)) {
                    dismissInternal()
                    return@post
                }
            } catch (_: Exception) {
                dismissInternal()
            }
        }
    }

    fun showFloating(context: Context, onDismiss: () -> Unit) {
        mainHandler.post {
            dismiss()
            val service = (context as? LightspeedAccessibilityService)
                ?: LightspeedAccessibilityService.instance ?: return@post
            if (isKeyguardLocked(service)) return@post
            val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
            windowManager = wm

            val lifecycle = OverlayLifecycleOwner().apply { onCreate() }
            lifecycleOwner = lifecycle

            val view = ComposeView(service).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    LightspeedTheme {
                        EyeRestFloatingContent(
                            context = service,
                            onDismiss = { dismiss(); onDismiss() }
                        )
                    }
                }
            }

            lifecycle.attachToView(view)
            lifecycle.onStart()
            lifecycle.onResume()

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = (48 * service.resources.displayMetrics.density).toInt()
            }

            try {
                wm.addView(view, params)
                composeView = view
                registerKeyguardListener(service)
                if (isKeyguardLocked(service)) {
                    dismissInternal()
                    return@post
                }
            } catch (_: Exception) {
                dismissInternal()
            }
        }
    }

    fun dispatchNotification(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    lsString(R.string.eyerest_notif_channel),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = lsString(R.string.eyerest_notif_desc)
                }
                nm.createNotificationChannel(channel)
            }

            val defaultTitle = lsString(R.string.eyerest_default_title)
            val defaultSub = lsString(R.string.eyerest_default_sub)
            val title = context.defaultPrefs().getString(LightspeedPreferences.KEY_EYE_REST_TITLE, defaultTitle) ?: defaultTitle
            val sub = context.defaultPrefs().getString(LightspeedPreferences.KEY_EYE_REST_SUBTITLE, defaultSub) ?: defaultSub

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(sub)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()

            nm.notify(202020, notification)
        } catch (_: Exception) {}
    }

    fun dismiss() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dismissInternal()
        } else {
            mainHandler.post { dismissInternal() }
        }
    }

    private fun dismissInternal() {
        unregisterKeyguardListener()
        val v = composeView
        if (v != null) {
            val wm = (v.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) ?: windowManager
            try { wm?.removeView(v) } catch (_: Exception) {}
            composeView = null
        }
        lifecycleOwner?.onDestroy()
        lifecycleOwner = null
        windowManager = null
    }

    private fun registerKeyguardListener(context: Context) {
        unregisterKeyguardListener()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return
        keyguardManager = km
        try {
            val listener = createKeyguardListener(context)
            addKeyguardListenerApi33(km, context.mainExecutor, listener)
            keyguardListener = listener
        } catch (_: Exception) {
            keyguardListener = null
            keyguardManager = null
        }
    }

    private fun unregisterKeyguardListener() {
        val km = keyguardManager
        val listener = keyguardListener
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && km != null && listener != null) {
            try {
                removeKeyguardListenerApi33(km, listener)
            } catch (_: Exception) {}
        }
        keyguardListener = null
        keyguardManager = null
    }

    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    private fun createKeyguardListener(context: Context): Any =
        KeyguardManager.KeyguardLockedStateListener { locked ->
            if (locked) {
                mainHandler.post {
                    LightspeedEyeRestMonitor.onKeyguardLocked(context.applicationContext ?: context)
                    dismissInternal()
                }
            }
        }

    @android.annotation.SuppressLint("MissingPermission")
    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    private fun addKeyguardListenerApi33(
        km: KeyguardManager,
        executor: java.util.concurrent.Executor,
        listener: Any
    ) {
        km.addKeyguardLockedStateListener(
            executor,
            listener as KeyguardManager.KeyguardLockedStateListener
        )
    }

    @android.annotation.SuppressLint("MissingPermission")
    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    private fun removeKeyguardListenerApi33(km: KeyguardManager, listener: Any) {
        km.removeKeyguardLockedStateListener(
            listener as KeyguardManager.KeyguardLockedStateListener
        )
    }

    @Composable
    private fun EyeRestFullscreenContent(context: Context, onDismiss: () -> Unit, onSnooze: () -> Unit) {
        val lsColors = LightspeedStyle.colors
        val prefs = remember { context.defaultPrefs() }
        val defaultTitle = lsString(R.string.eyerest_default_title)
        val defaultSub = lsString(R.string.eyerest_default_sub)
        val title = remember(defaultTitle) { prefs.getString(LightspeedPreferences.KEY_EYE_REST_TITLE, defaultTitle) ?: defaultTitle }
        val subtitle = remember(defaultSub) { prefs.getString(LightspeedPreferences.KEY_EYE_REST_SUBTITLE, defaultSub) ?: defaultSub }
        var secondsLeft by remember { mutableIntStateOf(20) }

        LaunchedEffect(Unit) {
            while (secondsLeft > 0) {
                kotlinx.coroutines.delay(1000L)
                secondsLeft -= 1
            }
            onDismiss()
        }

        val themeSnapshot = remember { DeckThemeManager.getSnapshot(context) }
        val tint = Color(themeSnapshot.tintArgb.toInt())

        Box(
            modifier = Modifier.fillMaxSize().background(LightspeedTokens.TacticalSurfaceDark.copy(alpha = 0.94f)).padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(LightspeedTokens.TacticalSurfaceModal.copy(alpha = 0.94f))
                    .border(1.5.dp, tint.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                    .padding(24.dp)
            ) {
                Icon(Icons.Default.Visibility, contentDescription = null, tint = tint, modifier = Modifier.size(36.dp))
                Text(title, color = lsColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 2.sp)
                Text(subtitle, color = lsColors.textSecondary, fontSize = 11.5.sp)

                Box(
                    modifier = Modifier.size(110.dp).clip(CircleShape).background(tint.copy(alpha = 0.15f)).border(2.dp, tint.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (secondsLeft > 0) "$secondsLeft" else "✓", color = tint, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                }

                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onSnooze, colors = ButtonDefaults.buttonColors(containerColor = LightspeedTokens.StatusWarningOrange.copy(alpha = 0.20f)), modifier = Modifier.weight(1f)) {
                        Text(lsString(R.string.eyerest_snooze_5m), color = LightspeedTokens.StatusWarningOrange, fontSize = 11.5.sp)
                    }
                    Button(onClick = onDismiss, colors = ButtonDefaults.buttonColors(containerColor = tint), modifier = Modifier.weight(1f)) {
                        Text(lsString(R.string.eyerest_dismiss), color = Color.Black, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    @Composable
    private fun EyeRestFloatingContent(context: Context, onDismiss: () -> Unit) {
        val lsColors = LightspeedStyle.colors
        val prefs = remember { context.defaultPrefs() }
        val defaultTitle = lsString(R.string.eyerest_default_title)
        val title = remember(defaultTitle) { prefs.getString(LightspeedPreferences.KEY_EYE_REST_TITLE, defaultTitle) ?: defaultTitle }
        var secondsLeft by remember { mutableIntStateOf(20) }

        LaunchedEffect(Unit) {
            while (secondsLeft > 0) {
                kotlinx.coroutines.delay(1000L)
                secondsLeft -= 1
            }
            onDismiss()
        }

        val themeSnapshot = remember { DeckThemeManager.getSnapshot(context) }
        val tint = Color(themeSnapshot.tintArgb.toInt())

        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LightspeedTokens.TacticalSurfaceModal.copy(alpha = 0.94f))
                    .border(1.5.dp, tint.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Visibility, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(title, color = lsColors.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        Text(lsString(R.string.eyerest_floating_fmt, secondsLeft), color = lsColors.textSecondary, fontSize = 9.5.sp)
                    }
                }
                Text(lsString(R.string.eyerest_dismiss), color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
