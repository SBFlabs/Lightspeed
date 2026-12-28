package com.sbf.lightspeed.system

/**
 * Pure-Kotlin classifier identifying floating chat bubbles, Android 11+ conversation Bubbles,
 * Messenger Chat Heads, and OEM floating quick-reply / Smart Pop-up chat overlays so Airlock
 * and Screen Time can optionally ignore quick floating replies while still gating the full app.
 */
object ChatBubbleSurfaceClassifier {

    private val CHAT_BUBBLE_CLASS_TOKENS = listOf(
        "bubbleactivity",
        "bubblesactivity",
        "conversationbubble",
        "chatbubble",
        "chathead",
        "floatingchat",
        "popoutchat",
        "quickreply",
        "popupreply",
        "smartpopup",
        "freestylebubble",
        "edgechat"
    )

    private val KNOWN_CHAT_PACKAGES = setOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.telegram.plus",
        "org.thunderdog.challegram",
        "tw.nekomimi.nekogram",
        "nekox.messenger",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.facebook.orca",
        "com.facebook.mlite",
        "org.thoughtcrime.securesms",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.discord",
        "com.viber.voip",
        "jp.naver.line.android",
        "com.snapchat.android",
        "com.instagram.android",
        "com.Slack"
    )

    fun isChatBubbleClass(className: String?): Boolean {
        val raw = className?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val cls = raw.lowercase(java.util.Locale.ROOT)
        return CHAT_BUBBLE_CLASS_TOKENS.any { cls.contains(it) }
    }

    fun isChatBubbleSurface(
        packageName: String,
        className: String?,
        isFullScreen: Boolean
    ): Boolean {
        if (packageName.isBlank()) return false
        if (isChatBubbleClass(className)) return true
        if (!isFullScreen && packageName in KNOWN_CHAT_PACKAGES) {
            val raw = className?.trim().orEmpty()
            val cls = raw.lowercase(java.util.Locale.ROOT)
            if (cls.contains("bubble") || cls.contains("floating") || cls.contains("popup")) {
                return true
            }
        }
        return false
    }

    fun shouldBypassAirlock(
        packageName: String,
        className: String?,
        isFullScreen: Boolean,
        bypassChatBubbles: Boolean
    ): Boolean {
        if (!bypassChatBubbles) return false
        return isChatBubbleSurface(packageName, className, isFullScreen)
    }

    fun shouldExcludeFromScreenTime(
        packageName: String,
        className: String?,
        excludeChatBubbles: Boolean
    ): Boolean {
        if (!excludeChatBubbles) return false
        return isChatBubbleClass(className)
    }
}
