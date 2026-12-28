package com.sbf.lightspeed.system

import com.sbf.lightspeed.system.defaultPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.Display
import android.util.Base64
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

data class ParsedShortcut(
    val type: String, // "pinned", "activity", "intent", "app_shortcut", "app", "system", "unknown"
    val packageName: String,
    val id: String = "",
    val activityName: String = "",
    val label: String = "",
    val intentUri: String = ""
)

object LightspeedShortcutManager {
    private var managerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private const val TAG = "LightspeedShortcut"
    val temporaryPickerCache = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    private val drawableCache = android.util.LruCache<String, Drawable>(50)
    private val labelCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun clearMemoryCache() {
        managerScope.cancel()
        managerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        drawableCache.evictAll()
        temporaryPickerCache.clear()
        labelCache.clear()
    }

    private fun safeTokenKey(token: String): String {
        return token.hashCode().toString()
    }

    private fun encode(str: String): String = Uri.encode(str)
    private fun decode(str: String): String = try { Uri.decode(str) } catch (_: Exception) { str }

    fun createPinnedShortcutToken(pkg: String, id: String, label: String): String {
        return "shortcut:type=pinned;pkg=$pkg;id=${encode(id)};label=${encode(label)};"
    }

    fun queryAppDeepShortcuts(context: Context, packageName: String): List<DeepShortcutEntry> {
        return LightspeedDeepShortcutHelper.queryAppDeepShortcuts(context, packageName)
    }

    fun createCustomShortcutToken(
        context: Context,
        pkg: String,
        label: String,
        intent: Intent,
        bitmap: Bitmap?
    ): String {
        val rawUri = intent.toUri(Intent.URI_INTENT_SCHEME)
        val base64Uri = Base64.encodeToString(rawUri.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
        val cleanLabel = if (label.isNotBlank()) label else "Shortcut"
        val token = "shortcut:type=intent;pkg=$pkg;label=${encode(cleanLabel)};b64uri=$base64Uri;"

        if (bitmap != null) {
            saveShortcutBitmap(context, token, bitmap)
        }
        return token
    }

    fun saveShortcutBitmap(context: Context, token: String, bitmap: Bitmap) {
        if (token.isBlank()) return
        LightspeedIconManager.putCachedBitmap(token, bitmap)
        drawableCache.put(token, BitmapDrawable(context.resources, bitmap))

        managerScope.launch {
            try {
                val dir = File(context.filesDir, "shortcut_icons")
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, "${safeTokenKey(token)}.png")
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error caching shortcut bitmap to disk", e)
            }
        }
    }

    fun isCorruptBitmap(bmp: Bitmap): Boolean {
        if (bmp.width <= 0 || bmp.height <= 0) return true
        val w = bmp.width
        val h = bmp.height
        val first = bmp.getPixel(0, 0)
        // If whole image is solid single color (e.g. solid unbroken black/transparent), check samples across center
        val center = bmp.getPixel(w / 2, h / 2)
        if (first != center) return false
        val stepX = (w / 8).coerceAtLeast(1)
        val stepY = (h / 8).coerceAtLeast(1)
        for (x in stepX until w step stepX) {
            for (y in stepY until h step stepY) {
                if (bmp.getPixel(x, y) != first) {
                    return false
                }
            }
        }
        return true
    }

    fun purgeCorruptedIcons(context: Context) {
        managerScope.launch {
            try {
                val prefs = context.defaultPrefs()
                val allShortcutHashes = mutableSetOf<String>()
                LightspeedIconManager.getManuallyOverriddenTokens(context).forEach { token ->
                    allShortcutHashes.add(token.hashCode().toString())
                }
                prefs.all.forEach { (k, v) ->
                    val str = v?.toString() ?: ""
                    if (str.startsWith("shortcut:") || str.startsWith("custom:") || str.startsWith("caller;") || str.contains(";b64uri=")) {
                        allShortcutHashes.add(str.hashCode().toString())
                    }
                    if (k.startsWith("gear_set_") && k.contains("_packages")) {
                        str.split(",").map { it.trim() }.filter {
                            it.startsWith("shortcut:") || it.startsWith("custom:") || it.startsWith("caller;") || it.contains(";b64uri=")
                        }.forEach {
                            allShortcutHashes.add(it.hashCode().toString())
                        }
                    }
                }

                val dir = File(context.filesDir, "shortcut_icons")
                if (dir.exists() && dir.isDirectory) {
                    dir.listFiles()?.forEach { file ->
                        if (file.isFile && file.name.endsWith(".png")) {
                            val key = file.nameWithoutExtension
                            val isSpecialSlotIcon = key.startsWith("space_pod_") || key.startsWith("custom_list_")
                            // Delete if not an active shortcut or if bitmap is corrupted
                            if (!isSpecialSlotIcon && !allShortcutHashes.contains(key)) {
                                file.delete()
                            } else {
                                val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                                if (bmp == null || isCorruptBitmap(bmp)) {
                                    file.delete()
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) { logSwallowed(TAG, "purgeCorruptedIcons:155", e) }
        }
    }

    fun loadCachedBitmap(context: Context, token: String): Bitmap? {
        if (!token.startsWith("shortcut:") && !token.startsWith("custom:")) return null
        LightspeedIconManager.getCachedBitmap(token)?.let {
            if (!isCorruptBitmap(it)) return it
            LightspeedIconManager.removeCachedBitmap(token)
        }
        try {
            val file = File(context.filesDir, "shortcut_icons/${safeTokenKey(token)}.png")
            if (file.exists()) {
                val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    if (isCorruptBitmap(bmp)) {
                        file.delete()
                        return null
                    }
                    LightspeedIconManager.putCachedBitmap(token, bmp)
                    return bmp
                }
            }
        } catch (e: Exception) { logSwallowed(TAG, "loadCachedBitmap:178", e) }
        return null
    }

    fun parseToken(token: String): ParsedShortcut {
        if (token.isBlank()) return ParsedShortcut("unknown", "")

        if (token.startsWith("system:")) {
            return ParsedShortcut("system", "", label = token.removePrefix("system:").replace("_", " ").uppercase())
        }

        if (token.startsWith("app:")) {
            return ParsedShortcut("app", token.removePrefix("app:"))
        }

        val isStructured = token.startsWith("shortcut:") ||
            token.startsWith("caller;") ||
            token.contains(";label=") ||
            token.contains(";b64uri=") ||
            token.contains("type=") ||
            token.contains("b64uri=")

        if (!isStructured) {
            return ParsedShortcut("app", token)
        }

        val body = token.removePrefix("shortcut:")

        // 0. Contact / Caller / Intent Token with Base64 URI (e.g. "caller;label=Dr Mom;b64uri=..." or "shortcut:type=intent;...")
        if (body.contains("b64uri=") || body.startsWith("caller;")) {
            val label = when {
                body.contains("label=") -> decode(body.substringAfter("label=").substringBefore(";"))
                body.contains(";label=") -> decode(body.substringAfter(";label=").substringBefore(";"))
                else -> ""
            }
            var intentUri = ""
            if (body.contains("b64uri=")) {
                try {
                    val b64 = body.substringAfter("b64uri=").substringBefore(";")
                    val bytes = Base64.decode(b64, Base64.NO_WRAP or Base64.URL_SAFE)
                    intentUri = String(bytes, Charsets.UTF_8)
                } catch (e: Exception) { logSwallowed(TAG, "parseToken:b64", e) }
            } else if (body.contains("uri=")) {
                intentUri = decode(body.substringAfter("uri=").substringBefore(";"))
            }

            var pkg = when {
                body.contains("pkg=") -> body.substringAfter("pkg=").substringBefore(";")
                body.contains(";pkg=") -> body.substringAfter(";pkg=").substringBefore(";")
                else -> ""
            }
            if (pkg.isBlank() && intentUri.isNotBlank()) {
                try {
                    val parsedIntent = Intent.parseUri(intentUri, Intent.URI_INTENT_SCHEME)
                    pkg = parsedIntent.`package` ?: parsedIntent.component?.packageName ?: ""
                } catch (_: Exception) {}
            }

            return ParsedShortcut("intent", pkg, label = label, intentUri = intentUri)
        }

        // 1. Handle malformed tokens without proper structure (e.g., "shortcut:knstead")
        if (!body.contains("=") && !body.contains(";")) {
            // Case 1: Token is just a label without pkg (e.g., "shortcut:knstead")
            val label = decode(body)
            return ParsedShortcut("generic", "", label = label)
        }

        // 2. Structured Token Format: type=...;pkg=...;
        if (body.contains("type=") && body.contains("pkg=")) {
            val type = body.substringAfter("type=").substringBefore(";")
            val pkg = body.substringAfter("pkg=").substringBefore(";")
            val id = if (body.contains("id=")) decode(body.substringAfter("id=").substringBefore(";")) else ""
            val act = if (body.contains("act=")) body.substringAfter("act=").substringBefore(";")
                      else if (body.contains("activity=")) body.substringAfter("activity=").substringBefore(";") else ""
            val label = if (body.contains("label=")) decode(body.substringAfter("label=").substringBefore(";")) else ""
            
            var intentUri = ""
            if (body.contains("b64uri=")) {
                try {
                    val b64 = body.substringAfter("b64uri=").substringBefore(";")
                    val bytes = Base64.decode(b64, Base64.NO_WRAP or Base64.URL_SAFE)
                    intentUri = String(bytes, Charsets.UTF_8)
                } catch (e: Exception) { logSwallowed(TAG, "parseToken:221", e) }
            } else if (body.contains("uri=")) {
                intentUri = decode(body.substringAfter("uri=").substringBefore(";"))
            }

            return ParsedShortcut(type, pkg, id, act, label, intentUri)
        }

        // 2. Legacy LauncherApps dynamic shortcut: ;id=...;pkg=...;label=...;
        if (body.contains(";id=") && body.contains(";pkg=")) {
            val id = body.substringAfter(";id=").substringBefore(";")
            val pkg = body.substringAfter(";pkg=").substringBefore(";")
            val label = if (body.contains(";label=")) decode(body.substringAfter(";label=").substringBefore(";")) else ""
            return ParsedShortcut("pinned", pkg, id = id, label = label)
        }

        // 3. Home shortcut format: ;pkg=...;label=...;type=home_shortcut;id=...;
        if (body.contains("type=home_shortcut")) {
            val type = "home_shortcut"
            val pkg = if (body.contains("pkg=")) decode(body.substringAfter("pkg=").substringBefore(";")) else ""
            val id = if (body.contains("id=")) decode(body.substringAfter("id=").substringBefore(";")) else ""
            val label = if (body.contains("label=")) decode(body.substringAfter("label=").substringBefore(";")) else ""
            return ParsedShortcut(type, pkg, id = id, label = label)
        }

        // 4. Legacy Intent shortcut: intent:#Intent;...;custom_label=...;
        if (body.contains("#Intent;")) {
            val customLabel = if (body.contains("custom_label=")) decode(body.substringAfter("custom_label=").substringBefore(";"))
                              else if (body.contains("label=")) decode(body.substringAfter("label=").substringBefore(";")) else ""
            
            var cleanUri = body
            if (cleanUri.contains(";custom_label=")) cleanUri = cleanUri.substringBefore(";custom_label=")
            if (cleanUri.contains(";label=")) cleanUri = cleanUri.substringBefore(";label=")
            while (cleanUri.startsWith("intent:intent:")) {
                cleanUri = cleanUri.removePrefix("intent:")
            }
            if (!cleanUri.startsWith("intent:") && cleanUri.startsWith("#Intent;")) {
                cleanUri = "intent:$cleanUri"
            }

            var pkg = ""
            try {
                val parsed = Intent.parseUri(cleanUri, Intent.URI_INTENT_SCHEME)
                pkg = parsed.`package` ?: parsed.component?.packageName ?: ""
                if (pkg.isBlank()) {
                    pkg = when {
                        cleanUri.contains(";package=") -> cleanUri.substringAfter(";package=").substringBefore(";")
                        cleanUri.contains("package=") -> cleanUri.substringAfter("package=").substringBefore(";")
                        cleanUri.contains(";pkg=") -> cleanUri.substringAfter(";pkg=").substringBefore(";")
                        cleanUri.contains("pkg=") -> cleanUri.substringAfter("pkg=").substringBefore(";")
                        else -> ""
                    }
                }
            } catch (e: Exception) { logSwallowed(TAG, "parseToken:274", e) }

            return ParsedShortcut("intent", pkg, label = customLabel, intentUri = cleanUri)
        }

        // 5. Fallback legacy tokens
        val pkg = when {
            body.contains(";pkg=") -> body.substringAfter(";pkg=").substringBefore(";")
            body.contains("pkg=") -> body.substringAfter("pkg=").substringBefore(";")
            body.contains("package=") -> body.substringAfter("package=").substringBefore(";")
            else -> ""
        }
        val label = when {
            body.contains(";label=") -> decode(body.substringAfter(";label=").substringBefore(";"))
            body.contains("label=") -> decode(body.substringAfter("label=").substringBefore(";"))
            else -> ""
        }
        return ParsedShortcut("generic", pkg, label = label)
    }

    fun resolveLabel(context: Context, token: String): String {
        if (token.isBlank() || token == "none") return ""
        labelCache[token]?.let { return it }

        val resolved = resolveLabelInternal(context, token)
        if (resolved.isNotBlank()) {
            labelCache[token] = resolved
        }
        return resolved
    }

    private fun resolveLabelInternal(context: Context, token: String): String {
        try {
            val custom = context.defaultPrefs()
                .getString("custom_label_${safeTokenKey(token)}", null)
            if (!custom.isNullOrBlank()) return custom
        } catch (e: Exception) { logSwallowed(TAG, "resolveLabelInternal:310", e) }

        val parsed = parseToken(token)

        when (parsed.type) {
            "system" -> return parsed.label
            "app" -> {
                if (parsed.packageName.isNotBlank()) {
                    return try {
                        val pm = context.packageManager
                        pm.getApplicationLabel(pm.getApplicationInfo(parsed.packageName, 0)).toString()
                    } catch (_: Exception) { parsed.packageName }
                }
                return token
            }
            "activity", "home_shortcut", "pinned" -> {
                val appLabel = if (parsed.packageName.isNotBlank()) {
                    try {
                        val pm = context.packageManager
                        pm.getApplicationLabel(pm.getApplicationInfo(parsed.packageName, 0)).toString()
                    } catch (_: Exception) { "" }
                } else ""

                val cleanLabel = decode(parsed.label)
                if (cleanLabel.isNotBlank() && !cleanLabel.contains("#Intent;")) {
                    if (cleanLabel.contains("(") && cleanLabel.contains(")")) {
                        return cleanLabel
                    }
                    if (appLabel.isNotBlank() && !cleanLabel.equals(appLabel, ignoreCase = true)) {
                        return "$appLabel ($cleanLabel)"
                    }
                    return cleanLabel
                }
                if (appLabel.isNotBlank()) return appLabel
                return "Shortcut"
            }
            else -> {
                val cleanLabel = decode(parsed.label)
                if (cleanLabel.isNotBlank() && !cleanLabel.contains("#Intent;") && !cleanLabel.startsWith("shortcut:")) {
                    return cleanLabel
                }
                if (parsed.packageName.isNotBlank()) {
                    return try {
                        val pm = context.packageManager
                        pm.getApplicationLabel(pm.getApplicationInfo(parsed.packageName, 0)).toString()
                    } catch (_: Exception) { parsed.packageName }
                }
                if (parsed.intentUri.isNotBlank()) {
                    runCatching { Intent.parseUri(parsed.intentUri, Intent.URI_INTENT_SCHEME) }.getOrNull()?.let { intent ->
                        intent.data?.host?.takeIf { it.isNotBlank() }?.let { return it }
                        intent.component?.shortClassName?.substringAfterLast('.')?.takeIf { it.isNotBlank() }?.let { return it }
                    }
                }
                return "Shortcut"
            }
        }
    }

    fun resolveIconDrawable(context: Context, token: String, useCache: Boolean = true): Drawable? {
        if (token.isBlank() || token == "none") return null
        if (useCache) drawableCache.get(token)?.let { return it }

        // 1. Check custom cached bitmap on disk/memory
        val cachedBmp = loadCachedBitmap(context, token)
        if (cachedBmp != null) {
            val d = BitmapDrawable(context.resources, cachedBmp)
            if (useCache) drawableCache.put(token, d)
            return d
        }

        val parsed = parseToken(token)

        // 2. Dynamic / Pinned / Home Shortcut via LauncherApps (Android 7.1+)
        if ((parsed.type == "pinned" || parsed.type == "home_shortcut") && parsed.packageName.isNotBlank() && parsed.id.isNotBlank()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                try {
                    val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
                    val query = LauncherApps.ShortcutQuery().apply {
                        setPackage(parsed.packageName)
                        setShortcutIds(listOf(parsed.id))
                        setQueryFlags(
                            LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or
                            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                        )
                    }
                    val shortcuts = launcherApps.getShortcuts(query, Process.myUserHandle())
                    val shortcut = shortcuts?.firstOrNull()
                    if (shortcut != null) {
                        val d = launcherApps.getShortcutBadgedIconDrawable(shortcut, context.resources.displayMetrics.densityDpi)
                            ?: launcherApps.getShortcutIconDrawable(shortcut, context.resources.displayMetrics.densityDpi)
                        if (d != null) {
                            if (useCache) drawableCache.put(token, d)
                            return d
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed loading launcher shortcut icon", e)
                }
            }
        }

        // 3. Activity Shortcut via PackageManager
        if (parsed.type == "activity" && parsed.packageName.isNotBlank() && parsed.activityName.isNotBlank()) {
            try {
                val pm = context.packageManager
                val comp = android.content.ComponentName(parsed.packageName, parsed.activityName)
                val d = pm.getActivityIcon(comp)
                if (useCache) drawableCache.put(token, d)
                return d
            } catch (e: Exception) { logSwallowed(TAG, "resolveIconDrawable:414", e) }
        }

        // 4. Host App / Icon Pack Fallback via LightspeedIconManager
        if (parsed.packageName.isNotBlank()) {
            val hostDrawable = LightspeedIconManager.getIconDrawable(context, parsed.packageName)
            if (hostDrawable != null) {
                if (useCache) drawableCache.put(token, hostDrawable)
                return hostDrawable
            }
        }

        // 4b. Direct Call Intent Icon Fallback
        if (parsed.type == "intent" && (parsed.intentUri.contains(Intent.ACTION_CALL) || parsed.intentUri.startsWith("tel:"))) {
            androidx.core.content.ContextCompat.getDrawable(context, com.sbf.lightspeed.R.drawable.ic_direct_call)?.let { d ->
                val mutated = d.constantState?.newDrawable()?.mutate() ?: d.mutate()
                mutated.alpha = 255
                if (useCache) drawableCache.put(token, mutated)
                return mutated.constantState?.newDrawable()?.mutate() ?: mutated
            }
        }

        // 5. Monogram Glyph Fallback (Clean Material 3 badge, NEVER an empty white circle)
        val label = resolveLabel(context, token)
        val fallbackBmp = createMonogramBitmap(context, label)
        if (fallbackBmp != null) {
            val d = BitmapDrawable(context.resources, fallbackBmp)
            if (useCache) drawableCache.put(token, d)
            return d
        }

        return null
    }

    fun resolveIconBitmap(context: Context, token: String, useCache: Boolean = true): Bitmap? {
        if (token.isBlank() || token == "none") return null
        if (useCache) LightspeedIconManager.getCachedBitmap(token)?.let { return it }
        if (!useCache) temporaryPickerCache[token]?.let { return it }

        val d = resolveIconDrawable(context, token) ?: return null
        if (d is BitmapDrawable && d.bitmap != null) {
            val bmp = d.bitmap
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
                val softwareBmp = bmp.copy(Bitmap.Config.ARGB_8888, false)
                if (useCache) LightspeedIconManager.putCachedBitmap(token, softwareBmp) else temporaryPickerCache[token] = softwareBmp
                return softwareBmp
            }
            if (useCache) LightspeedIconManager.putCachedBitmap(token, bmp) else temporaryPickerCache[token] = bmp
            return bmp
        }

        val w = d.intrinsicWidth.coerceIn(48, 144)
        val h = d.intrinsicHeight.coerceIn(48, 144)
        return try {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            d.setBounds(0, 0, w, h)
            d.draw(canvas)
            if (useCache) LightspeedIconManager.putCachedBitmap(token, bmp) else temporaryPickerCache[token] = bmp
            bmp
        } catch (_: Exception) { null }
    }

    private fun createMonogramBitmap(context: Context, label: String): Bitmap? {
        return try {
            val size = (48 * context.resources.displayMetrics.density).toInt().coerceAtLeast(48)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)

            // Dark subtle round tile
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(220, 28, 36, 54)
            val r = size / 2f
            canvas.drawCircle(r, r, r - 2f, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f * context.resources.displayMetrics.density
            paint.color = Color.argb(140, 100, 180, 255)
            canvas.drawCircle(r, r, r - 2f, paint)

            // Letter
            val letter = label.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "S"
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textSize = size * 0.48f
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = android.graphics.Typeface.DEFAULT_BOLD

            val fontMetrics = paint.fontMetrics
            val baseline = (size / 2f) - (fontMetrics.ascent + fontMetrics.descent) / 2f
            canvas.drawText(letter, r, baseline, paint)

            bmp
        } catch (_: Exception) { null }
    }

    fun createLaunchBundle(context: Context): Bundle {
        return ActivityOptions.makeBasic().apply {
            setLaunchDisplayId(Display.DEFAULT_DISPLAY)
            if (Build.VERSION.SDK_INT >= 34) {
                setPendingIntentCreatorBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
            }
        }.toBundle()
    }

    fun launchApp(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        if (km?.isKeyguardLocked == true && ElevatedTaskCloser.isShizukuActive) {
            ElevatedTaskCloser.execShizuku("input keyevent 82")
        }

        // 1. Privileged Shizuku Launch (Direct Immunity against OEM/Vulkan BAL restrictions)
        if (ShizukuGate.isShizukuUsable(context)) {
            val shizukuSuccess = ShizukuShortcutLauncher.launchAppPrivileged(context, packageName)
            if (shizukuSuccess) return true
        }

        // 2. Standard Launch with BAL-Immune ActivityOptions
        val options = createLaunchBundle(context)
        val pm = context.packageManager
        val launchIntent = pm.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }

        if (launchIntent != null) {
            try {
                context.startActivity(launchIntent, options)
                return true
            } catch (e: Exception) {
                Log.w(TAG, "Standard startActivity failed for $packageName", e)
            }
        }

        // 3. Fallback to Shizuku if standard launch threw
        if (ShizukuGate.isShizukuUsable(context)) {
            return ShizukuShortcutLauncher.launchAppPrivileged(context, packageName)
        }

        return false
    }

    fun launchToken(context: Context, token: String): Boolean = launch(context, token)

    fun launch(context: Context, token: String): Boolean {
        if (token.isBlank() || token == "none") return false
        val parsed = parseToken(token)
        Log.i(TAG, "launch: token='$token' type='${parsed.type}' pkg='${parsed.packageName}' id='${parsed.id}' label='${parsed.label}' shizukuActive=${ElevatedTaskCloser.isShizukuActive}")

        when (parsed.type) {
            "pinned", "home_shortcut" -> {
                var launched = false

                // 1. Primary: LauncherApps.startShortcut (works if default launcher or privileged)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                    try {
                        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
                        launcherApps.startShortcut(parsed.packageName, parsed.id, null, null, Process.myUserHandle())
                        launched = true
                    } catch (e: Exception) {
                        Log.w(TAG, "LauncherApps startShortcut rejected: ${e.message}")
                    }
                }

                // 2. Secondary: Elevated Shizuku Home Shortcut Resolver (Contacts, WhatsApp, MacroDroid, Deep Links)
                if (!launched) {
                    launched = ShizukuShortcutLauncher.launchElevatedHomeShortcut(context, parsed)
                }

                // 3. Fallback: Standard package launcher intent with BAL immunity and Shizuku fallback
                if (!launched) {
                    launched = launchApp(context, parsed.packageName)
                }
                return launched
            }

            "activity", "app_shortcut" -> {
                if (parsed.packageName.isNotBlank() && parsed.activityName.isNotBlank()) {
                    val intent = Intent().apply {
                        setClassName(parsed.packageName, parsed.activityName)
                        if (context !is android.app.Activity) {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    }
                    val options = createLaunchBundle(context)
                    try {
                        context.startActivity(intent, options)
                        return true
                    } catch (_: Exception) {
                        var launchedFallback = false
                        if (parsed.type != "activity") {
                            try {
                                val shortcutIntent = Intent(Intent.ACTION_CREATE_SHORTCUT).apply {
                                    setClassName(parsed.packageName, parsed.activityName)
                                    if (context !is android.app.Activity) {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                }
                                context.startActivity(shortcutIntent, options)
                                launchedFallback = true
                            } catch (_: Exception) {}
                        }
                        if (launchedFallback) return true
                        if (ElevatedTaskCloser.isShizukuActive) {
                            val pkg = parsed.packageName
                            val activity = parsed.activityName
                            if (ShellArgGuard.isPackage(pkg) && ShellArgGuard.isClassName(activity)) {
                                ElevatedTaskCloser.execShizukuArgv("/system/bin/am", "start", "-n", "$pkg/$activity")
                                return true
                            } else {
                                Log.w(TAG, "Activity launch via Shizuku aborted: invalid package ($pkg) or activity ($activity)")
                            }
                        }
                    }
                }
                return false
            }

            "intent" -> {
                var uri = parsed.intentUri.trim()
                if (uri.isNotBlank()) {
                    while (uri.startsWith("intent:intent:")) {
                        uri = uri.removePrefix("intent:")
                    }
                    if (!uri.startsWith("intent:") && uri.startsWith("#Intent;")) {
                        uri = "intent:$uri"
                    }

                    val launchIntent = try {
                        Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Intent URI parse failed: $uri", e)
                        null
                    }

                    if (launchIntent != null) {
                        // 0. Unpack OEM Dialer / Hidden Intents
                        if (launchIntent.hasExtra("shortcut_action")) {
                            launchIntent.action = launchIntent.getStringExtra("shortcut_action")
                            launchIntent.component = null
                            launchIntent.setPackage(null)
                        }

                        // Unpack nested ShortcutMaker intent if present
                        val extraIntent = launchIntent.getStringExtra("extra_intent")
                        if (!extraIntent.isNullOrBlank()) {
                            try {
                                val decodedInner = Uri.decode(extraIntent)
                                val innerIntent = Intent.parseUri(decodedInner, Intent.URI_INTENT_SCHEME).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(innerIntent, createLaunchBundle(context))
                                return true
                            } catch (e: Exception) { logSwallowed(TAG, "launch:601", e) }
                        }

                        // 1. Try starting as Activity with BAL immunity (or dialer fallback for CALL without permission)
                        if (launchIntent.action == Intent.ACTION_CALL) {
                            val hasCallPerm = androidx.core.content.ContextCompat.checkSelfPermission(
                                context,
                                android.Manifest.permission.CALL_PHONE
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                            if (!hasCallPerm && !ElevatedTaskCloser.isShizukuActive) {
                                try {
                                    val dialIntent = Intent(Intent.ACTION_DIAL, launchIntent.data).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(dialIntent, createLaunchBundle(context))
                                    return true
                                } catch (e: Exception) {
                                    Log.d(TAG, "Dial fallback failed: ${e.message}")
                                }
                            }
                        }
                        try {
                            context.startActivity(launchIntent, createLaunchBundle(context))
                            return true
                        } catch (e: Exception) {
                            Log.d(TAG, "Activity launch failed: ${e.message}, trying broadcast/service")
                        }

                        // 2. Try sending as Broadcast ONLY if a matching receiver is actually registered
                        // (unconditional sendBroadcast never throws and previously dead-ended before Shizuku fallback).
                        val hasBroadcastReceiver = try {
                            context.packageManager.queryBroadcastReceivers(launchIntent, 0).isNotEmpty()
                        } catch (_: Exception) {
                            false
                        }
                        if (hasBroadcastReceiver) {
                            try {
                                context.sendBroadcast(launchIntent)
                                return true
                            } catch (e: Exception) {
                                Log.d(TAG, "Broadcast launch failed: ${e.message}")
                            }
                        }

                        // 3. Try starting as Service ONLY if a matching service is actually registered
                        val hasServiceTarget = try {
                            context.packageManager.queryIntentServices(launchIntent, 0).isNotEmpty()
                        } catch (_: Exception) {
                            false
                        }
                        if (hasServiceTarget) {
                            try {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    context.startForegroundService(launchIntent)
                                } else {
                                    context.startService(launchIntent)
                                }
                                return true
                            } catch (e: Exception) {
                                Log.d(TAG, "Service launch failed: ${e.message}")
                            }
                        }

                        // 4. Elevated Shizuku fallback (can launch non-exported OEM shortcut activities via am start)
                        if (ElevatedTaskCloser.isShizukuActive) {
                            try {
                                val args = ShizukuShortcutLauncher.intentToAmStartArgs(launchIntent)
                                val proc = ElevatedTaskCloser.execShizukuArgv(*args.toTypedArray())
                                if (proc?.waitForOrKill(3000L) == 0) {
                                    return true
                                }
                            } catch (e: Exception) { logSwallowed(TAG, "launch:637", e) }
                        }
                    }
                }
                return false
            }

            else -> {
                // Try standard package launch with BAL immunity and Shizuku fallback
                if (parsed.packageName.isNotBlank()) {
                    return launchApp(context, parsed.packageName)
                }
                return false
            }
        }
    }
}
