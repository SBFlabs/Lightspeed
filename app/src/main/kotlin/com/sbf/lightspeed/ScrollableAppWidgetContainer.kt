package com.sbf.lightspeed

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Bundle
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sbf.lightspeed.system.LightspeedHostedWidgetBackupHelper
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Custom FrameLayout host container for AppWidgetHostView.
 * Intercepts touch direction with smart X/Y axis discrimination:
 * - In Stack mode (HorizontalPager): allows horizontal swipes to pass through to the stack
 *   pager if the widget does not support X-axis scrolling, while reserving Y-axis gestures
 *   for vertical widget collection scrolling (e.g., Calendar events, email lists, tasks).
 * - In Grid mode: allows vertical scrolls to pass through to the dashboard column if the widget
 *   does not support Y-axis scrolling.
 */
class ScrollableAppWidgetContainer(
    context: Context,
    var isStackMode: Boolean = true,
    var onSwipeDelta: ((Float) -> Unit)? = null,
    var onSwipeEnd: ((Float, Float) -> Unit)? = null
) : FrameLayout(context) {
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var isDraggingStack = false
    private var isVerticalScroll = false
    private var gridAxisResolved = false
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var appliedCornerRadiusPx: Float = -1f
    private val reusableClipRect = android.graphics.Rect()
    private var appliedClipTop: Int = -1
    private var appliedClipBottom: Int = -1
    private var appliedClipWidth: Int = -1
    private var isClipApplied: Boolean = false

    private val roundRectOutlineProvider = object : android.view.ViewOutlineProvider() {
        override fun getOutline(view: View, outline: android.graphics.Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, appliedCornerRadiusPx.coerceAtLeast(0f))
        }
    }

    internal fun applyRoundedCornerOutline(radiusPx: Float) {
        val clamped = radiusPx.coerceAtLeast(0f)
        if (clamped > 0f) {
            val radiusChanged = abs(appliedCornerRadiusPx - clamped) > 0.25f
            appliedCornerRadiusPx = clamped
            if (outlineProvider !== roundRectOutlineProvider) {
                outlineProvider = roundRectOutlineProvider
            } else if (radiusChanged) {
                invalidateOutline()
            }
            if (!clipToOutline) {
                clipToOutline = true
            }
        } else {
            appliedCornerRadiusPx = 0f
            if (clipToOutline) {
                clipToOutline = false
            }
            if (outlineProvider != null) {
                outlineProvider = null
            }
        }
    }

    internal fun applyVerticalClipWindow(clipTop: Int, clipBottom: Int, targetW: Int, targetH: Int) {
        if (clipTop > 0 || clipBottom < targetH) {
            if (!isClipApplied ||
                appliedClipTop != clipTop ||
                appliedClipBottom != clipBottom ||
                appliedClipWidth != targetW
            ) {
                reusableClipRect.set(0, clipTop, targetW, clipBottom)
                clipBounds = reusableClipRect
                appliedClipTop = clipTop
                appliedClipBottom = clipBottom
                appliedClipWidth = targetW
                isClipApplied = true
            }
        } else if (isClipApplied) {
            clipBounds = null
            appliedClipTop = -1
            appliedClipBottom = -1
            appliedClipWidth = -1
            isClipApplied = false
        }
    }

    private fun hasHorizontalScrollableChild(v: View): Boolean {
        // Only consider scrollable if the view actually has horizontal overflow
        if (v.canScrollHorizontally(1) || v.canScrollHorizontally(-1)) return true
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                if (hasHorizontalScrollableChild(v.getChildAt(i))) return true
            }
        }
        return false
    }

    private fun hasVerticalScrollableChild(v: View, direction: Int = 0): Boolean {
        val canScroll = if (direction == 0) {
            v.canScrollVertically(1) || v.canScrollVertically(-1)
        } else {
            v.canScrollVertically(direction)
        }
        if (canScroll) return true
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                if (hasVerticalScrollableChild(v.getChildAt(i), direction)) return true
            }
        }
        return false
    }

    /** True when this widget can actually scroll vertically in [direction] (1=down, -1=up, 0=either). */
    fun canScrollVerticallyInDirection(direction: Int): Boolean =
        hasVerticalScrollableChild(this, direction)

    /** True when this widget has an inner collection/scroll view that can scroll vertically. */
    fun hasInnerVerticalScroll(): Boolean = hasVerticalScrollableChild(this, 0)

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!isStackMode || onSwipeDelta == null) {
            return handleGridModeDispatch(ev)
        }

        if (velocityTracker == null) {
            velocityTracker = VelocityTracker.obtain()
        }
        velocityTracker?.addMovement(ev)

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.x
                startY = ev.y
                lastX = ev.x
                isDraggingStack = false
                isVerticalScroll = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(ev.x - startX)
                val dy = abs(ev.y - startY)

                if (!isDraggingStack && !isVerticalScroll) {
                    if (dx > dy && dx > touchSlop) {
                        // Horizontal Drag Detected across widget
                        if (!hasHorizontalScrollableChild(this)) {
                            isDraggingStack = true
                            parent?.requestDisallowInterceptTouchEvent(true)

                            // Cancel touch in child views (like ListView) to release pressed states
                            val cancelEvent = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                            super.dispatchTouchEvent(cancelEvent)
                            cancelEvent.recycle()
                        }
                    } else if (dy > dx && dy > touchSlop) {
                        isVerticalScroll = true
                        if (hasVerticalScrollableChild(this)) {
                            parent?.requestDisallowInterceptTouchEvent(true)
                        }
                    }
                }

                if (isDraggingStack) {
                    val deltaX = ev.x - lastX
                    lastX = ev.x
                    onSwipeDelta?.invoke(deltaX)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (isDraggingStack) {
                    velocityTracker?.computeCurrentVelocity(1000)
                    val xVel = velocityTracker?.xVelocity ?: 0f
                    val totalDx = ev.x - startX
                    onSwipeEnd?.invoke(totalDx, xVel)
                    isDraggingStack = false
                    velocityTracker?.recycle()
                    velocityTracker = null
                    return true
                }
                velocityTracker?.recycle()
                velocityTracker = null
            }
            MotionEvent.ACTION_CANCEL -> {
                if (isDraggingStack) {
                    onSwipeEnd?.invoke(0f, 0f)
                    isDraggingStack = false
                }
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }

        return super.dispatchTouchEvent(ev)
    }

    private fun handleGridModeDispatch(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.x
                startY = ev.y
                isVerticalScroll = false
                gridAxisResolved = false
                // Only block parent intercept upfront if a child actually overflows right now;
                // non-scrollable widgets must allow Refueling Grid / Cruise HUD to scroll over them.
                val hasScrollableContent =
                    hasVerticalScrollableChild(this, 0) || hasHorizontalScrollableChild(this)
                parent?.requestDisallowInterceptTouchEvent(hasScrollableContent)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!gridAxisResolved) {
                    val rawDx = ev.x - startX
                    val rawDy = ev.y - startY
                    val dx = abs(rawDx)
                    val dy = abs(rawDy)
                    if (dy > dx && dy > touchSlop) {
                        gridAxisResolved = true
                        isVerticalScroll = true
                        val scrollDir = if (rawDy < 0f) 1 else -1
                        val canScrollY = hasVerticalScrollableChild(this, scrollDir)
                        parent?.requestDisallowInterceptTouchEvent(canScrollY)
                    } else if (dx > dy && dx > touchSlop) {
                        gridAxisResolved = true
                        val canScrollX = hasHorizontalScrollableChild(this)
                        parent?.requestDisallowInterceptTouchEvent(canScrollX)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isVerticalScroll = false
                gridAxisResolved = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}

internal object RefuelingWidgetHostViewCache {
    private val cache = java.util.WeakHashMap<AppWidgetHost, MutableMap<Int, AppWidgetHostView>>()

    fun getOrCreate(
        host: AppWidgetHost,
        context: Context,
        widgetId: Int,
        info: AppWidgetProviderInfo
    ): AppWidgetHostView {
        val hostMap = synchronized(cache) {
            cache.getOrPut(host) { mutableMapOf() }
        }
        val existing = synchronized(hostMap) { hostMap[widgetId] }
        if (existing != null) {
            (existing.parent as? ViewGroup)?.removeView(existing)
            return existing
        }
        val created = host.createView(context, widgetId, info)
        created.setAppWidget(widgetId, info)
        synchronized(hostMap) {
            hostMap[widgetId] = created
        }
        return created
    }

    fun evictWidget(host: AppWidgetHost?, widgetId: Int) {
        if (host == null) return
        val hostMap = synchronized(cache) { cache[host] } ?: return
        val removed = synchronized(hostMap) { hostMap.remove(widgetId) }
        (removed?.parent as? ViewGroup)?.removeView(removed)
    }

    fun clearHost(host: AppWidgetHost?) {
        if (host == null) return
        val removedMap = synchronized(cache) { cache.remove(host) } ?: return
        val views = synchronized(removedMap) {
            val copy = removedMap.values.toList()
            removedMap.clear()
            copy
        }
        views.forEach { v -> (v.parent as? ViewGroup)?.removeView(v) }
    }
}

@Composable
fun AppWidgetContainerView(
    activity: Activity,
    widgetId: Int,
    appWidgetHost: AppWidgetHost,
    appWidgetManager: AppWidgetManager,
    modifier: Modifier = Modifier,
    isEditMode: Boolean = false,
    isStackMode: Boolean = true,
    isActivePage: Boolean = true,
    onSwipeDelta: ((Float) -> Unit)? = null,
    onSwipeEnd: ((Float, Float) -> Unit)? = null
) {
    val restoreVer = LightspeedHostedWidgetBackupHelper.pendingVersion.intValue
    val pendingRestore = remember(widgetId, restoreVer) {
        LightspeedHostedWidgetBackupHelper.getPendingRestore(activity, widgetId)
    }
    val appWidgetInfo = remember(widgetId, restoreVer) {
        try {
            appWidgetManager.getAppWidgetInfo(widgetId)
        } catch (_: Exception) {
            null
        }
    }
    val isPendingRestore = pendingRestore != null && (appWidgetInfo == null || pendingRestore.needsConfigure)
    key(widgetId, isPendingRestore, appWidgetInfo?.provider) {
        if (isPendingRestore && pendingRestore != null) {
            val lsColors = LightspeedStyle.colors
            val cardShape = RoundedCornerShape(14.dp)
            Box(
                modifier = modifier
                    .clip(cardShape)
                    .background(lsColors.dialogSurface.copy(alpha = 0.55f))
                    .border(1.dp, lsColors.accent.copy(alpha = 0.55f), cardShape)
                    .clickable(enabled = !isEditMode) {
                        (activity as? LightspeedHostedWidgetBackupHelper.PendingWidgetRestoreHost)?.restorePendingWidget(pendingRestore)
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = pendingRestore.label,
                        color = lsColors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "TAP TO RESTORE WIDGET",
                        color = lsColors.accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else if (appWidgetInfo != null) {
            BoxWithConstraints(modifier = modifier) {
                val widthDp = maxWidth.value.roundToInt().coerceAtLeast(40)
                val heightDp = maxHeight.value.roundToInt().coerceAtLeast(40)
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        try {
                            val container = ScrollableAppWidgetContainer(
                                ctx,
                                isStackMode = isStackMode,
                                onSwipeDelta = onSwipeDelta,
                                onSwipeEnd = onSwipeEnd
                            )
                            val hostView = RefuelingWidgetHostViewCache.getOrCreate(
                                host = appWidgetHost,
                                context = ctx,
                                widgetId = widgetId,
                                info = appWidgetInfo
                            )
                            syncWidgetHostSize(hostView, widthDp, heightDp)
                            container.addView(
                                hostView,
                                FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT
                                )
                            )
                            container
                        } catch (e: Exception) {
                            android.widget.TextView(ctx).apply {
                                text = "Widget Error"
                                setTextColor(android.graphics.Color.WHITE)
                            }
                        }
                    },
                    update = { view ->
                        if (view is ScrollableAppWidgetContainer) {
                            view.isStackMode = isStackMode
                            view.onSwipeDelta = onSwipeDelta
                            view.onSwipeEnd = onSwipeEnd
                            var hostView = view.getChildAt(0) as? AppWidgetHostView
                            if (hostView == null && isActivePage) {
                                try {
                                    hostView = RefuelingWidgetHostViewCache.getOrCreate(
                                        host = appWidgetHost,
                                        context = view.context,
                                        widgetId = widgetId,
                                        info = appWidgetInfo
                                    )
                                    view.addView(
                                        hostView,
                                        FrameLayout.LayoutParams(
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                            FrameLayout.LayoutParams.MATCH_PARENT
                                        )
                                    )
                                } catch (_: Exception) {}
                            }
                            if (hostView != null) {
                                syncWidgetHostSize(hostView, widthDp, heightDp)
                            }
                        }
                    },
                    onRelease = { view ->
                        if (view is ViewGroup) {
                            view.removeAllViews()
                        }
                    }
                )

                if (isEditMode) {
                    // Transparent shield in edit mode so tapping near edit buttons doesn't trigger widget actions
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null
                            ) { /* Consume widget touch in edit mode */ }
                    )
                }
            }
        } else {
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                Text(
                    text = "Widget Unavailable (ID: $widgetId)",
                    color = LightspeedStyle.colors.textSecondary.copy(alpha = 0.6f),
                    fontSize = 11.5.sp
                )
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun syncWidgetHostSize(hostView: AppWidgetHostView, widthDp: Int, heightDp: Int) {
    val sizeKey = "${widthDp}x${heightDp}"
    if (hostView.tag == sizeKey) return
    hostView.tag = sizeKey
    try {
        hostView.updateAppWidgetSize(Bundle.EMPTY, widthDp, heightDp, widthDp, heightDp)
    } catch (_: Exception) {}
}
