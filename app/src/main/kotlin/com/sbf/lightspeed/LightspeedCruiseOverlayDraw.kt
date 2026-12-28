package com.sbf.lightspeed
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.LightspeedPreferences
import android.accessibilityservice.AccessibilityService
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.AttributeSet
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import com.sbf.lightspeed.settings.LightspeedActionRegistry
import com.sbf.lightspeed.system.ActionDispatcher
import com.sbf.lightspeed.system.ElevatedTaskCloser
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedHudRenderer
import com.sbf.lightspeed.system.LightspeedTimeoutEngine
import com.sbf.lightspeed.system.defaultPrefs
import java.net.URISyntaxException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import com.sbf.lightspeed.settings.resolveCanvasPalette

private val cachedHudHeaderRect = RectF()

internal val CATEGORY_CRUISE_TIP_RES_IDS = intArrayOf(
    R.string.cc_tip_1,
    R.string.cc_tip_2,
    R.string.cc_tip_3,
    R.string.cc_tip_4,
    R.string.cc_tip_5,
    R.string.cc_tip_6,
    R.string.cc_tip_7,
    R.string.cc_tip_8,
    R.string.cc_tip_9
)
internal const val CATEGORY_CRUISE_TIP_COUNT: Int = 9

internal fun LightspeedCruiseOverlay.getHangarBottomInsetPx(): Float {
    val insets = rootWindowInsets ?: return 0f
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        insets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars()).bottom.toFloat()
    } else {
        @Suppress("DEPRECATION")
        insets.systemWindowInsetBottom.toFloat()
    }
}

internal fun LightspeedCruiseOverlay.handleDraw(canvas: Canvas, superCall: () -> Unit) {
        if (activeGearSetIndex >= totalGearSetsCount) { activeGearSetIndex = 0 }
        // No per-frame prefs I/O — use render cache updated by prefChangeListener

        val snapshot = com.sbf.lightspeed.settings.DeckThemeManager.getSnapshot(context)
        val palette = if (currentLayer == CruiseLayer.COCKPIT_HANGAR || currentLayer == CruiseLayer.FAVORITES_GEARS) {
            com.sbf.lightspeed.system.CockpitGimbalConfigCache.resolveCockpitPalette(context)
        } else {
            snapshot.resolveCanvasPalette(context)
        }
        val m3Primary = palette.primaryAccentArgb
        val m3Secondary = palette.secondaryAccentArgb

        superCall()
        if (isVitalsModalOpen && isVitalsModalStandalone) {
            return
        }
        if (currentLayer == CruiseLayer.COCKPIT_HANGAR) {
            val setsList = getGearSetsOrder(isOpenedFromLeftFlank)
            deepSpaceRenderer.drawDeepSpace(
                HangarRenderState(
                    canvas = canvas,
                    context = context,
                    screenW = width.toFloat(),
                    screenH = height.toFloat(),
                    density = resources.displayMetrics.density,
                    bottomInsetPx = getHangarBottomInsetPx(),
                    m3Primary = m3Primary,
                    m3Secondary = m3Secondary,
                    isOpenedFromLeftFlank = isOpenedFromLeftFlank,
                    activeGearSetIndex = activeGearSetIndex,
                    activeHangarRing = activeHangarRing,
                    isHangarEjectArmed = isHangarEjectArmed,
                    gearRingRotations = gearRingRotations,
                    hangarBayScrollOffset = hangarBayScrollOffset,
                    setsList = setsList,
                    resolveCleanAppLabel = ::resolveCleanAppLabel,
                    getAppsForActiveGear = ::getAppsForActiveGear,
                    getFlankLaunchBehavior = ::getFlankLaunchBehavior,
                    onIconResolved = ::postInvalidate,
                    hangarTipIndex = hangarTipIndex.coerceAtLeast(0)
                )
            )
            drawCruiseCentralPill(canvas, m3Primary)
            drawGearSetUndoBar(canvas, m3Primary)
            return
        }
        val w = width.toFloat(); val h = height.toFloat()
        if (currentLayer == CruiseLayer.HIDDEN || currentLayer == CruiseLayer.NEUTRAL) {
            val d = resources.displayMetrics.density

            val isRightFlankUnified = renderCacheRightFlankUnified
            val isRightUnifiedExpanded = renderCacheRightUnifiedExpanded
            val isTopExpanded = renderCacheTopExpanded
            val isCenterExpanded = renderCacheCenterExpanded
            val isBottomExpanded = renderCacheBottomExpanded
            val isSidebarPreview = renderCacheSidebarPreview

            val centerTransparency = renderCacheCenterTransparency
            val topTransparency = renderCacheTopTransparency
            val bottomTransparency = renderCacheBottomTransparency

            val glowStyle = renderCacheGlowStyle

            com.sbf.lightspeed.system.LightspeedDeflectorRenderer.drawDeflectorWing(
                canvas = canvas,
                isLeft = false,
                density = d,
                w = w,
                h = h,
                topTouchBounds = topTouchBounds,
                centerTouchBounds = centerTouchBounds,
                bottomTouchBounds = bottomTouchBounds,
                isCurrentlyTouched = isCurrentlyTouched,
                activeZoneIsCenter = currentActiveZone == TouchZone.CENTER_CRUISE,
                activeZoneIsTop = currentActiveZone == TouchZone.TOP_EDGE,
                activeZoneIsBottom = currentActiveZone == TouchZone.BOTTOM_EDGE,
                glowFraction = glowFraction,
                centerTransparency = centerTransparency,
                topTransparency = topTransparency,
                bottomTransparency = bottomTransparency,
                isReview = isSidebarPreview,
                m3Primary = m3Primary,
                glowStyle = glowStyle,
                isGlowEnabled = renderCacheGlowEnabled,
                useM3Color = renderCacheUseM3Color,
                pillStyle = com.sbf.lightspeed.system.LightspeedPreferences.getDeflectorPillStyle(context, false),
                touchY = null,
                visualWidthPx = centerVisualWidthPx
            )
            if (currentLayer == CruiseLayer.NEUTRAL) return
            return
        }

        if (currentLayer == CruiseLayer.FAVORITES_GEARS) {
            drawFavoritesGearsLayer(canvas, m3Primary, m3Secondary)
            return
        }

        if (currentLayer == CruiseLayer.CATEGORY) {
            val density = resources.displayMetrics.density
            val catAccent = categoryFocusAccentColor(m3Primary)
            val decelerationFactor = sin(((android.os.SystemClock.uptimeMillis() - entranceStartTime) / 220f).coerceIn(0f, 1f) * PI / 2.0).toFloat()
            
            // 1. Deep Space Astrogation Void Backdrop (synced with Grid layer's theme panel & alpha)
            val themePanel = snapshot.panelColorArgb.toInt()
            val targetBgAlpha = (snapshot.panelAlpha * 210f).coerceIn(160f, 230f)
            canvas.drawColor(
                Color.argb(
                    (targetBgAlpha * decelerationFactor).toInt().coerceIn(0, 235),
                    Color.red(themePanel),
                    Color.green(themePanel),
                    Color.blue(themePanel)
                )
            )
            
            // 2. Cosmic Stardust Particle Field
            drawCosmicStarfield(canvas, w, h, density, decelerationFactor)

            // 3. Top Flight Telemetry Header (Per-Category Configurable HUD Strip / Pods; filtered per-widget by scope)
            drawCategoryTopHudStrip(canvas, w, density, decelerationFactor)

            // 4. Galactic Horizon: Cruising Through Nebulae & Star Systems (with in-place Search Hub tab morph)
            if (cachedCategories.isNotEmpty()) {
                val startYArea = h * 0.25f; val endYArea = h * 0.75f
                val baseCatCount = cachedCategories.count { it.id != "launcher_settings_virtual_id" }.coerceAtLeast(1)
                val catLineH = ((endYArea - startYArea) / baseCatCount) * categorySpacingScale()
                val boldTypeface = overlayTypeface(isBold = true)
                val regularTypeface = overlayTypeface(isBold = false)

                // Virtual top-slot row (-1) glides in above the first category once armed (mirroring bottom reveal).
                val drawRows = ArrayList<Pair<Int, LightspeedDataBridge.CategoryNode>>(cachedCategories.size + 1)
                if (topSlotArmed) {
                    drawRows.add(-1 to LightspeedDataBridge.CategoryNode("launcher_settings_virtual_id", overscrollSlotLabel(overscrollTopSlot)))
                }
                cachedCategories.forEachIndexed { i, c -> drawRows.add(i to c) }
                drawRows.forEach { (idx, cat) ->
                    val isFocusedCat = if (idx == -1) topSlotArmed else (idx == activeCatIndex && !topSlotArmed)
                    val centerY = startYArea + (idx * catLineH) + (catLineH / 2f) + categoryVisualOffset
                    val relativeDistanceFromCenter = centerY - (h / 2f)
                    val sweepAngleRad = (relativeDistanceFromCenter / ((endYArea - startYArea) / 2f)).coerceIn(-1.2f, 1.2f) * (PI / 2.6f)
                    
                    // Symmetrical anchor based on flank origin (closer to thumb while preserving 3D arc)
                    val targetTextX = if (isOpenedFromLeftFlank) {
                        (20f * density) + (cos(sweepAngleRad).toFloat() * 58f * density)
                    } else {
                        w - (20f * density) - (cos(sweepAngleRad).toFloat() * 58f * density)
                    }
                    val distanceRatio = (abs(relativeDistanceFromCenter) / ((endYArea - startYArea) / 2f)).coerceIn(0f, 1f)
                    val zoom = 0.70f + Math.pow(1.0 - distanceRatio, 2.5).toFloat() * 1.35f

                    // If active category, draw its luminous chromatic Nebula Cloud behind it
                    if (isFocusedCat) {
                        drawGalacticNebula(
                            canvas = canvas,
                            cx = if (isOpenedFromLeftFlank) targetTextX + (100f * density) else targetTextX - (100f * density),
                            cy = centerY,
                            radius = 185f * density,
                            m3Primary = catAccent,
                            alphaFactor = decelerationFactor
                        )
                    }

                    val isCcQuickHop = isFocusedCat && com.sbf.lightspeed.settings.CentralCommandQuickHopSession.isScrubbing
                    if ((isFocusedCat && isSearchHubTabScrubbing) || isCcQuickHop) {
                        // In-place horizontal quick-hop strip anchored right on the focused slot row
                        val tabLabels = if (isCcQuickHop) {
                            com.sbf.lightspeed.settings.CentralCommandQuickHopSession.stops.map { it.stripLabel }
                        } else {
                            listOf(
                                com.sbf.lightspeed.system.lsString(R.string.search_tab_agenda),
                                com.sbf.lightspeed.system.lsString(R.string.search_tab_tasks),
                                com.sbf.lightspeed.system.lsString(R.string.search_tab_notes),
                                com.sbf.lightspeed.system.lsString(R.string.search_target_quick_note)
                            )
                        }
                        val activeQuickHopIdx = if (isCcQuickHop) {
                            com.sbf.lightspeed.settings.CentralCommandQuickHopSession.activeIndex
                        } else {
                            activeSearchHubTabIndex
                        }
                        var tabGap = 11f * density
                        var selSize = 15.5f * density
                        var unselSize = 12.8f * density
                        val tabWidths = FloatArray(tabLabels.size)
                        fun measureAll(): Float {
                            tabLabels.forEachIndexed { tIdx, label ->
                                val selected = tIdx == activeQuickHopIdx
                                catTextPaint.textSize = if (selected) selSize else unselSize
                                catTextPaint.typeface = if (selected) boldTypeface else regularTypeface
                                tabWidths[tIdx] = catTextPaint.measureText(label)
                            }
                            return tabWidths.sum() + tabGap * (tabLabels.size - 1)
                        }
                        var totalW = measureAll()
                        val maxAvailW = (w - 32f * density).coerceAtLeast(120f * density)
                        if (totalW > maxAvailW && totalW > 0f) {
                            val scale = (maxAvailW / totalW).coerceIn(0.72f, 1f)
                            selSize *= scale
                            unselSize *= scale
                            tabGap *= scale
                            totalW = measureAll()
                        }
                        val maxStart = (w - 16f * density - totalW).coerceAtLeast(16f * density)
                        var cursorX = if (isOpenedFromLeftFlank) {
                            targetTextX.coerceIn(16f * density, maxStart)
                        } else {
                            (targetTextX - totalW).coerceIn(16f * density, maxStart)
                        }
                        catTextPaint.textAlign = Paint.Align.LEFT
                        tabLabels.forEachIndexed { tIdx, label ->
                            val selected = tIdx == activeQuickHopIdx
                            val tw = tabWidths[tIdx]
                            catTextPaint.textSize = if (selected) selSize else unselSize
                            catTextPaint.typeface = if (selected) boldTypeface else regularTypeface
                            catTextPaint.color = if (selected) catAccent else Color.argb((140 * decelerationFactor).toInt(), 180, 190, 208)
                            val baselineY = centerY + 5f * density
                            canvas.drawText(label, cursorX, baselineY, catTextPaint)
                            if (selected) {
                                highlightPaint.style = Paint.Style.FILL
                                highlightPaint.color = catAccent
                                canvas.drawRect(
                                    cursorX,
                                    baselineY + 4f * density,
                                    cursorX + tw,
                                    baselineY + 6f * density,
                                    highlightPaint
                                )
                            }
                            cursorX += tw + tabGap
                        }
                        return@forEach
                    }

                    canvas.save()
                    projectionCamera3D.save()
                    projectionCamera3D.setLocation(0f, 0f, -8f); projectionCamera3D.translate(0f, 0f, cylinderRadius)
                    projectionCamera3D.rotateX(-Math.toDegrees(sweepAngleRad.toDouble()).toFloat()); projectionCamera3D.translate(0f, 0f, -cylinderRadius)
                    projectionCamera3D.getMatrix(transformMatrixPipeline); projectionCamera3D.restore()
                    transformMatrixPipeline.preTranslate(-targetTextX, -centerY)
                    transformMatrixPipeline.postScale(zoom, zoom); transformMatrixPipeline.postTranslate(targetTextX, centerY)
                    canvas.concat(transformMatrixPipeline)

                    val labelText = cat.label.uppercase()
                    val focusFactor = Math.pow((1.0 - distanceRatio).coerceIn(0.0, 1.0), 3.0).toFloat() * decelerationFactor
                    val scrubDim = if (isSearchHubTabScrubbing || com.sbf.lightspeed.settings.CentralCommandQuickHopSession.isScrubbing) 0.25f else 1f
                    
                    // 1. Stable, constant category font size based on text length (Zero per-frame shivering)
                    val baseTargetSize = when {
                        labelText.length <= 8 -> 18.5f * density
                        labelText.length <= 13 -> 14.5f * density
                        labelText.length <= 18 -> 12f * density
                        else -> 10.5f * density
                    }

                    // 2. Smoothly interpolate font size, alpha, and color with distance from center
                    val currentTextSize = 13f * density + (baseTargetSize - 13f * density) * focusFactor
                    catTextPaint.textSize = currentTextSize
                    catTextPaint.textAlign = if (isOpenedFromLeftFlank) Paint.Align.LEFT else Paint.Align.RIGHT
                    catTextPaint.typeface = if (focusFactor > 0.6f) boldTypeface else regularTypeface

                    // Color interpolation: Dim starlight (#9EA7B8) to white for unselected categories,
                    // or shared chromatic accent on the focused category across all color engines.
                    val alpha = ((35 + 220 * focusFactor) * decelerationFactor * scrubDim).toInt().coerceIn(0, 255)
                    if (isFocusedCat) {
                        val m3R = Color.red(catAccent); val m3G = Color.green(catAccent); val m3B = Color.blue(catAccent)
                        val rCol = (158 + (m3R - 158) * focusFactor).toInt()
                        val gCol = (167 + (m3G - 167) * focusFactor).toInt()
                        val bCol = (184 + (m3B - 184) * focusFactor).toInt()
                        catTextPaint.color = Color.argb(alpha, rCol, gCol, bCol)
                    } else {
                        val rCol = (158 + (255 - 158) * focusFactor).toInt()
                        val gCol = (167 + (255 - 167) * focusFactor).toInt()
                        val bCol = (184 + (255 - 184) * focusFactor).toInt()
                        catTextPaint.color = Color.argb(alpha, rCol, gCol, bCol)
                    }

                    // Draw smoothly gliding Category Star System Typography
                    canvas.drawText(labelText, targetTextX, centerY + (5f + 1f * focusFactor) * density, catTextPaint)

                    // 3. Glowing Celestial Star Beacon (Fades in smoothly as category enters focus)
                    if (focusFactor > 0.25f) {
                        val measuredLabelW = catTextPaint.measureText(labelText)
                        val beaconAlpha = ((focusFactor - 0.25f) / 0.75f).coerceIn(0f, 1f) * scrubDim
                        textPaint.textAlign = if (isOpenedFromLeftFlank) Paint.Align.LEFT else Paint.Align.RIGHT
                        textPaint.typeface = boldTypeface
                        textPaint.textSize = (currentTextSize * 0.75f).coerceAtLeast(8.5f * density)
                        // In Hybrid or M3 mode: Only the focused category's star receives the accent color.
                        // Non-focused stars keep standard 12-theme white.
                        textPaint.color = if (isFocusedCat) catAccent else Color.WHITE
                        textPaint.alpha = (255 * beaconAlpha * decelerationFactor).toInt()
                        val beaconX = if (isOpenedFromLeftFlank) targetTextX + measuredLabelW + 10f * density else targetTextX - measuredLabelW - 10f * density
                        val beaconColor = if (isFocusedCat) catAccent else Color.WHITE
                        val beaconA = (255 * beaconAlpha * decelerationFactor).toInt().coerceIn(0, 255)
                        LightspeedHudVectorIcons.drawCategoryVectorIcon(
                            canvas = canvas,
                            categoryId = cat.id,
                            cx = beaconX,
                            cy = centerY + 1f * density,
                            r = (currentTextSize * 0.36f).coerceAtLeast(4.5f * density),
                            color = beaconColor,
                            alpha = beaconA
                        )
                    }
                    canvas.restore()
                }
            }
            if (decelerationFactor < 1f) postInvalidateOnAnimation()
        } else if (currentLayer == CruiseLayer.GRID || isStickyPinned || currentLayer == CruiseLayer.STICKY_PIN) {
            drawCruiseGridLayer(canvas, w, h)
        }

        if (!isEditModeOpen) {
            drawHyperdriveWarpSurge(canvas, m3Primary, resources.displayMetrics.density)
        }
        drawCruiseCentralPill(canvas, m3Primary)
        if (deepSpaceRenderer.isWarpLaunching) {
            postInvalidateOnAnimation()
        }
}

