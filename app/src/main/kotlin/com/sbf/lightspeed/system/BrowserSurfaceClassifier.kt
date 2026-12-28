package com.sbf.lightspeed.system

/**
 * Pure-Kotlin classifier separating main Browser tabs from In-App Custom Tabs and installed
 * PWAs / WebAPKs across Chromium (Chrome, Brave, Cromite, Edge, Vivaldi, Kiwi, Vanadium, Opera),
 * Gecko/Fenix (Firefox, Fennec, Mull, Iceraven, Waterfox), Samsung Internet, and DuckDuckGo.
 */
object BrowserSurfaceClassifier {

    enum class SurfaceKind {
        MAIN_APP_OR_BROWSER,
        CUSTOM_TAB,
        PWA_WEBAPP
    }

    private val WEBAPK_PACKAGE_PREFIXES = listOf(
        "org.chromium.webapk.",
        "com.sec.android.app.sbrowser.webapk."
    )

    private val CUSTOM_TAB_CLASS_TOKENS = listOf(
        "customtab",
        "authtabactivity",
        "externalappbrowseractivity"
    )

    private val PWA_CLASS_TOKENS = listOf(
        ".webapps.webapp",
        ".webapps.sametaskwebapp",
        "webapplauncheractivity",
        "webappactivity",
        "pwaactivity",
        "trustedwebactivity"
    )

    fun isStandaloneWebApkPackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val lower = packageName.lowercase(java.util.Locale.ROOT)
        return WEBAPK_PACKAGE_PREFIXES.any { lower.startsWith(it) }
    }

    fun classify(packageName: String, className: String?): SurfaceKind {
        if (isStandaloneWebApkPackage(packageName)) {
            return SurfaceKind.PWA_WEBAPP
        }
        val rawCls = className?.trim().orEmpty()
        if (rawCls.isEmpty()) return SurfaceKind.MAIN_APP_OR_BROWSER
        val cls = rawCls.lowercase(java.util.Locale.ROOT)

        if (PWA_CLASS_TOKENS.any { cls.contains(it) }) {
            return SurfaceKind.PWA_WEBAPP
        }
        if (CUSTOM_TAB_CLASS_TOKENS.any { cls.contains(it) }) {
            return SurfaceKind.CUSTOM_TAB
        }
        return SurfaceKind.MAIN_APP_OR_BROWSER
    }

    fun shouldBypassAirlock(
        packageName: String,
        className: String?,
        bypassCustomTabs: Boolean,
        bypassPwas: Boolean
    ): Boolean {
        if (!bypassCustomTabs && !bypassPwas) return false
        return when (classify(packageName, className)) {
            SurfaceKind.CUSTOM_TAB -> bypassCustomTabs
            SurfaceKind.PWA_WEBAPP -> bypassPwas
            SurfaceKind.MAIN_APP_OR_BROWSER -> false
        }
    }

    fun shouldExcludeFromScreenTime(
        packageName: String,
        className: String?,
        excludeCustomTabs: Boolean,
        excludePwas: Boolean
    ): Boolean {
        if (!excludeCustomTabs && !excludePwas) return false
        return when (classify(packageName, className)) {
            SurfaceKind.CUSTOM_TAB -> excludeCustomTabs
            SurfaceKind.PWA_WEBAPP -> excludePwas
            SurfaceKind.MAIN_APP_OR_BROWSER -> false
        }
    }
}
