package com.sbf.lightspeed.system

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.util.Log
import com.sbf.lightspeed.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Lightspeed Infinity Offline License Manager.
 * Validates cryptographically signed offline activation keys using asymmetric RSA-2048 with SHA256withRSA.
 *
 * Kept in isolated SharedPreferences (lightspeed_infinity_vault) to prevent
 * license leakage during standard backup export operations.
 *
 * ONLY the public key is stored in this open-source client. Unlock codes can only be
 * generated with the private key (held exclusively by SBF Labs).
 */
object LightspeedInfinityManager {

    private const val TAG = "InfinityManager"
    private const val PREFS_VAULT = "lightspeed_infinity_vault"
    private const val KEY_UNLOCKED = "pref_is_infinity_unlocked"
    private const val KEY_ACTIVE_CODE = "pref_active_infinity_code"
    private const val KEY_FAILED_ATTEMPTS = "pref_infinity_failed_attempts"
    private const val KEY_LOCKOUT_TIMESTAMP = "pref_infinity_lockout_timestamp"
    private const val KEY_LAST_VERSION_CODE = "pref_infinity_last_version_code"
    private const val KEY_TRIAL_START_MS = "pref_infinity_trial_start_ms"
    private const val KEY_TRIAL_LAST_SEEN_MS = "pref_infinity_trial_last_seen_ms"
    private const val KEY_TRIAL_USED = "pref_infinity_trial_used"
    private const val KEY_TRIAL_EXPIRY_DISMISSED = "pref_infinity_trial_expiry_dismissed"

    const val TRIAL_DURATION_MS = 7L * 24L * 60L * 60L * 1000L
    private const val CLOCK_ROLLBACK_TOLERANCE_MS = 60_000L

    data class TrialStatus(
        val isActive: Boolean,
        val isExpired: Boolean,
        val hasStarted: Boolean,
        val remainingMs: Long,
        val remainingDaysCeil: Int,
        val clockRollbackDetected: Boolean
    )

    private const val LOCKOUT_DURATION_MS = 30_000L
    private const val MAX_LOCKOUT_DURATION_MS = 45_000L
    private const val MAX_FAILED_ATTEMPTS = 3

    private const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val UNICODE_DASH_REGEX = Regex("[\u2010-\u2015\u2212]")
    private val BASE32_PATTERN = Regex("^[A-Za-z2-7]+=*$")
    private val ISSUED_SHORT_CODE_SHA256 = setOf(
        "7c0eccabe6e9a117c8433b5f3409b9a1270437801861a665b8e1b876a590903f"
    )

    @Volatile
    private var cachedUnlocked: Boolean? = null

    /** Debug-only in-memory toggle to preview the Non-Infinity user experience without altering stored keys. */
    @Volatile
    var debugSimulateFreeTier: Boolean = false
        private set

    fun toggleDebugSimulateFreeTier(): Boolean {
        if (!BuildConfig.DEBUG) return false
        debugSimulateFreeTier = !debugSimulateFreeTier
        _unlockEpoch.value = _unlockEpoch.value + 1
        return debugSimulateFreeTier
    }

    private val _unlockEpoch = MutableStateFlow(0)
    val unlockEpoch: StateFlow<Int> = _unlockEpoch.asStateFlow()

    /**
     * RSA-2048 Public Key (X.509 DER SubjectPublicKeyInfo encoded in Base64).
     * Publicly verifiable by anyone; mathematically impossible to forge without the private key.
     */
    private const val PUBLIC_KEY_BASE64 =
        "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAt2TlFH1DRFntELmfCPwNWwyoTqACIuRslCyyEXbYdfEnyF639uh0sOVYXNgohbOPK4PQnKcYZOY4eCIA3gI5snqXSFE4S5P6+WkYyScuU/3CSK3I1agK5KPv7cRXLSUsoCmAaw0+IGqRiVmsPDMcAqVPruRpNr5zrGtTU9v+eYetFk0Nb8aEU8141ZCgHfnHt7fQk47fVUl1+a8k4unZ1SJA1GiCMZKkIeuaWOl+jQ5vbmloB1EiC4jEwL88ly0v444sa9te4YlB6eKmWis/8jxuyW1So9OyUqoE7gGHG2R5cmokN89HC/DL0R3UeUmyXWJq8XTQTVpGjT4ZtzrEbwIDAQAB"

    private val publicKey: PublicKey? by lazy {
        try {
            val keyBytes = Base64.decode(PUBLIC_KEY_BASE64, Base64.DEFAULT)
            val spec = X509EncodedKeySpec(keyBytes)
            KeyFactory.getInstance("RSA").generatePublic(spec)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode Infinity public key", e)
            null
        }
    }

    fun isPermanentlyUnlocked(context: Context): Boolean {
        if (BuildConfig.DEBUG && debugSimulateFreeTier) return false
        cachedUnlocked?.let { if (it) return true }
        val unlocked = getVault(context).getBoolean(KEY_UNLOCKED, false)
        cachedUnlocked = unlocked
        return unlocked
    }

    fun isUnlocked(context: Context): Boolean {
        if (isPermanentlyUnlocked(context)) return true
        return getTrialStatus(context).isActive
    }

    /**
     * Pure deterministic evaluator for the offline 7-day Infinity trial with clock-rollback protection.
     */
    fun evaluateTrialState(
        nowMs: Long,
        startMs: Long,
        lastSeenMs: Long,
        permanentlyUnlocked: Boolean,
        trialUsed: Boolean = startMs > 0L
    ): TrialStatus {
        if (permanentlyUnlocked) {
            return TrialStatus(
                isActive = false,
                isExpired = false,
                hasStarted = trialUsed,
                remainingMs = 0L,
                remainingDaysCeil = 0,
                clockRollbackDetected = false
            )
        }
        if (!trialUsed || startMs <= 0L) {
            return TrialStatus(
                isActive = false,
                isExpired = false,
                hasStarted = false,
                remainingMs = 0L,
                remainingDaysCeil = 0,
                clockRollbackDetected = false
            )
        }
        if (lastSeenMs > 0L && nowMs + CLOCK_ROLLBACK_TOLERANCE_MS < lastSeenMs) {
            return TrialStatus(
                isActive = false,
                isExpired = true,
                hasStarted = true,
                remainingMs = 0L,
                remainingDaysCeil = 0,
                clockRollbackDetected = true
            )
        }
        if (nowMs < startMs) {
            return TrialStatus(
                isActive = false,
                isExpired = true,
                hasStarted = true,
                remainingMs = 0L,
                remainingDaysCeil = 0,
                clockRollbackDetected = true
            )
        }
        val elapsed = nowMs - startMs
        val remaining = (TRIAL_DURATION_MS - elapsed).coerceAtLeast(0L)
        val active = remaining > 0L
        val daysCeil = if (active) ((remaining + 86_399_999L) / 86_400_000L).toInt().coerceIn(1, 7) else 0
        return TrialStatus(
            isActive = active,
            isExpired = !active,
            hasStarted = true,
            remainingMs = remaining,
            remainingDaysCeil = daysCeil,
            clockRollbackDetected = false
        )
    }

    fun getTrialStatus(context: Context, nowMs: Long = System.currentTimeMillis()): TrialStatus {
        if (BuildConfig.DEBUG && debugSimulateFreeTier) {
            return TrialStatus(
                isActive = false,
                isExpired = false,
                hasStarted = false,
                remainingMs = 0L,
                remainingDaysCeil = 0,
                clockRollbackDetected = false
            )
        }
        val vault = getVault(context)
        val perm = isPermanentlyUnlocked(context)
        val startMs = vault.getLong(KEY_TRIAL_START_MS, 0L)
        val lastSeenMs = vault.getLong(KEY_TRIAL_LAST_SEEN_MS, 0L)
        val trialUsed = vault.getBoolean(KEY_TRIAL_USED, false)
        val status = evaluateTrialState(nowMs, startMs, lastSeenMs, perm, trialUsed)
        if (!perm && status.hasStarted) {
            if (status.clockRollbackDetected) {
                // Lock expired on rollback by advancing startMs past expiration if needed
                if (nowMs < startMs) {
                    vault.edit().putLong(KEY_TRIAL_LAST_SEEN_MS, maxOf(lastSeenMs, startMs)).apply()
                }
            } else if (nowMs > lastSeenMs) {
                vault.edit().putLong(KEY_TRIAL_LAST_SEEN_MS, nowMs).apply()
            }
        }
        return status
    }

    fun canStartTrial(context: Context): Boolean {
        if (BuildConfig.DEBUG && debugSimulateFreeTier) return true
        if (isPermanentlyUnlocked(context)) return false
        val vault = getVault(context)
        return !vault.getBoolean(KEY_TRIAL_USED, false)
    }

    fun startTrial(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!canStartTrial(context)) return false
        getVault(context).edit()
            .putBoolean(KEY_TRIAL_USED, true)
            .putBoolean(KEY_TRIAL_EXPIRY_DISMISSED, false)
            .putLong(KEY_TRIAL_START_MS, nowMs)
            .putLong(KEY_TRIAL_LAST_SEEN_MS, nowMs)
            .apply()
        _unlockEpoch.value = _unlockEpoch.value + 1
        LightspeedHapticEngine.triggerConfirmation(context)
        try {
            com.sbf.lightspeed.LightspeedAccessibilityService.instance?.reloadPreferences()
        } catch (_: Exception) { }
        try {
            com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.reload(context)
        } catch (_: Exception) { }
        return true
    }

    fun evaluateShouldShowTrialExpiredNotice(
        trialStatus: TrialStatus,
        permanentlyUnlocked: Boolean,
        expiryDismissed: Boolean
    ): Boolean = !permanentlyUnlocked && trialStatus.isExpired && !expiryDismissed

    fun shouldShowTrialExpiredNotice(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val perm = isPermanentlyUnlocked(context)
        if (perm) return false
        val vault = getVault(context)
        if (vault.getBoolean(KEY_TRIAL_EXPIRY_DISMISSED, false)) return false
        return getTrialStatus(context, nowMs).isExpired
    }

    fun dismissTrialExpiredNotice(context: Context) {
        getVault(context).edit()
            .putBoolean(KEY_TRIAL_EXPIRY_DISMISSED, true)
            .apply()
        _unlockEpoch.value = _unlockEpoch.value + 1
    }

    fun getActiveCode(context: Context): String? {
        val vault = getVault(context)
        return vault.getString(KEY_ACTIVE_CODE, null)
    }

    /**
     * Synchronizes failed-attempt / lockout state against version upgrades and clock anomalies:
     * - Resets failed attempts and lockout whenever [BuildConfig.VERSION_CODE] increases.
     * - Caps every offline key lockout strictly at 30–45 seconds (never > 60s), clearing
     *   stale or future-skewed timestamps (e.g. legacy `elapsedRealtime` values across reboots).
     */
    private fun syncVaultState(vault: SharedPreferences): Long {
        val lastVer = vault.getInt(KEY_LAST_VERSION_CODE, -1)
        val curVer = BuildConfig.VERSION_CODE
        if (curVer > lastVer) {
            vault.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_TIMESTAMP, 0L)
                .putInt(KEY_LAST_VERSION_CODE, curVer)
                .apply()
            return 0L
        }

        val attempts = vault.getInt(KEY_FAILED_ATTEMPTS, 0)
        if (attempts < MAX_FAILED_ATTEMPTS) return 0L

        val now = System.currentTimeMillis()
        var lockoutStart = vault.getLong(KEY_LOCKOUT_TIMESTAMP, 0L)
        if (lockoutStart <= 0L) {
            vault.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_TIMESTAMP, 0L)
                .apply()
            return 0L
        }
        if (lockoutStart > now) {
            lockoutStart = now
            vault.edit().putLong(KEY_LOCKOUT_TIMESTAMP, now).apply()
        }

        val durationMs = if (attempts > MAX_FAILED_ATTEMPTS) MAX_LOCKOUT_DURATION_MS else LOCKOUT_DURATION_MS
        val remaining = ((lockoutStart + durationMs) - now).coerceAtMost(MAX_LOCKOUT_DURATION_MS)
        if (remaining <= 0L) {
            vault.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_TIMESTAMP, 0L)
                .apply()
            return 0L
        }
        return remaining
    }

    fun isLockedOut(context: Context): Boolean {
        val vault = getVault(context)
        return syncVaultState(vault) > 0L
    }

    fun isLockedOut(): Boolean {
        // Fallback for UI if context is not passed directly
        return false
    }

    fun getRemainingLockoutSeconds(context: Context): Int {
        val vault = getVault(context)
        val remaining = syncVaultState(vault)
        if (remaining <= 0L) return 0
        return ((remaining + 999L) / 1000L).coerceIn(1L, 45L).toInt()
    }

    fun getRemainingLockoutSeconds(): Int = 0

    /**
     * Validates and activates an entered code.
     * Supports:
     * - RSA-2048 Base32 keys: LSINF-<8-CHAR-SERIAL>-<BASE32_SIGNATURE>
     * - RSA-2048 Base64URL keys: LSINF-<8-CHAR-SERIAL>-<BASE64URL_SIGNATURE>
     * - Issued v1.0.0 supporter keys verified by SHA-256 hash: LSINF-<4-CHAR>-<4-CHAR>
     * Returns true if activation succeeded, false otherwise.
     */
    fun validateAndUnlock(context: Context, rawCode: String): Boolean {
        if (isLockedOut(context)) return false

        val clean = rawCode.trim()
            .trim('"', '\'', '`')
            .replace(WHITESPACE_REGEX, "")
            .replace(UNICODE_DASH_REGEX, "-")
        // Split with limit 3 to preserve signature which may contain dashes
        val parts = clean.split("-", limit = 3)
        if (parts.size != 3 || !parts[0].equals("LSINF", ignoreCase = true)) {
            registerFailure(context)
            return false
        }

        // Handle issued v1.0.0 4+4 supporter batch codes safely without exposing legacy signing secrets
        if (parts[1].length == 4 && parts[2].length == 4) {
            val canonicalShort = "LSINF-${parts[1].uppercase()}-${parts[2].uppercase()}"
            val digest = sha256Hex("LIGHTSPEED_INF_V2:$canonicalShort")
            return if (digest in ISSUED_SHORT_CODE_SHA256) {
                unlockSuccess(context, canonicalShort)
                true
            } else {
                registerFailure(context)
                false
            }
        }

        val serial = parts[1].uppercase()
        val signaturePart = parts[2]

        if (serial.length != 8 || serial.any { !ALPHABET.contains(it) }) {
            registerFailure(context)
            return false
        }

        val isValid = if (signaturePart.length in 400..420 && BASE32_PATTERN.matches(signaturePart)) {
            verifyBase32Signature(serial, signaturePart)
        } else {
            verifySignature(serial, signaturePart)
        }
        return if (isValid) {
            unlockSuccess(context, "LSINF-$serial-$signaturePart")
            true
        } else {
            registerFailure(context)
            false
        }
    }

    private fun unlockSuccess(context: Context, storedCode: String) {
        cachedUnlocked = true
        getVault(context).edit()
            .putBoolean(KEY_UNLOCKED, true)
            .putString(KEY_ACTIVE_CODE, storedCode)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_TIMESTAMP, 0L)
            .apply()
        CockpitGimbalConfigCache.previewGearShape?.let { shape ->
            CockpitGearRepository.setGearShape(context, shape)
        }
        CockpitGimbalConfigCache.previewReticleStyle?.let { reticle ->
            context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_GEAR_RETICLE_STYLE, reticle).apply()
        }
        CockpitGimbalConfigCache.clearPreview()
        CockpitGimbalConfigCache.flush()
        _unlockEpoch.value = _unlockEpoch.value + 1
        LightspeedHapticEngine.triggerConfirmation(context)
        try {
            com.sbf.lightspeed.LightspeedAccessibilityService.instance?.reloadPreferences()
        } catch (_: Exception) { }
        try {
            com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.reload(context)
        } catch (_: Exception) { }
    }

    private fun registerFailure(context: Context) {
        val vault = getVault(context)
        syncVaultState(vault)
        val current = vault.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        val editor = vault.edit()
            .putInt(KEY_FAILED_ATTEMPTS, current)
            .putInt(KEY_LAST_VERSION_CODE, BuildConfig.VERSION_CODE)
        if (current >= MAX_FAILED_ATTEMPTS) {
            editor.putLong(KEY_LOCKOUT_TIMESTAMP, System.currentTimeMillis())
        }
        editor.apply()
    }

    private fun verifyBase32Signature(serial: String, signatureB32: String): Boolean {
        val signatureBytes = decodeBase32(signatureB32) ?: return false
        return verifySignatureBytes(serial, signatureBytes)
    }

    private fun verifySignature(serial: String, signatureB64: String): Boolean {
        return try {
            // Normalize URL-safe base64 padding
            var safeB64 = signatureB64
            val rem = safeB64.length % 4
            if (rem != 0) {
                safeB64 += "=".repeat(4 - rem)
            }
            val signatureBytes = Base64.decode(safeB64, Base64.URL_SAFE or Base64.NO_WRAP)
            verifySignatureBytes(serial, signatureBytes)
        } catch (e: Exception) {
            Log.w(TAG, "Signature verification failed", e)
            false
        }
    }

    private fun verifySignatureBytes(serial: String, signatureBytes: ByteArray): Boolean {
        val key = publicKey ?: return false
        return try {
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(key)
            verifier.update(serial.toByteArray(StandardCharsets.UTF_8))
            verifier.verify(signatureBytes)
        } catch (e: Exception) {
            Log.w(TAG, "Signature verification failed", e)
            false
        }
    }

    private fun decodeBase32(input: String): ByteArray? {
        val clean = input.trim().trimEnd('=').uppercase()
        if (clean.isEmpty()) return null
        val out = ByteArray((clean.length * 5) / 8)
        var buffer = 0
        var bitsLeft = 0
        var outIndex = 0
        for (c in clean) {
            val valBits = BASE32_ALPHABET.indexOf(c)
            if (valBits < 0) return null
            buffer = (buffer shl 5) or valBits
            bitsLeft += 5
            if (bitsLeft >= 8) {
                out[outIndex++] = ((buffer shr (bitsLeft - 8)) and 0xFF).toByte()
                bitsLeft -= 8
            }
        }
        return if (outIndex == out.size) out else out.copyOf(outIndex)
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(StandardCharsets.UTF_8))
        val hex = StringBuilder(digest.size * 2)
        for (b in digest) {
            hex.append(String.format("%02x", b.toInt() and 0xFF))
        }
        return hex.toString()
    }

    private fun getVault(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_VAULT, Context.MODE_PRIVATE)
    }
}
