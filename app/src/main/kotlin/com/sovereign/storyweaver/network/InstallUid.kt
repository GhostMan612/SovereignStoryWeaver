package com.sovereign.storyweaver.network

import android.content.Context
import android.provider.Settings
import java.security.MessageDigest

/**
 * Stable per-install uid for proxy entitlement keying (WO-006).
 * Derived once from ANDROID_ID and hashed — the raw device id never
 * leaves the device; the proxy keys records by its own sha256 of this.
 */
object InstallUid {
    @Volatile
    private var cached: String? = null

    fun get(context: Context): String {
        cached?.let { return it }
        val androidId = runCatching {
            Settings.Secure.getString(
                context.applicationContext.contentResolver,
                Settings.Secure.ANDROID_ID
            )
        }.getOrNull().orEmpty()
        val material = if (androidId.isNotBlank()) androidId else "sovereign-storyweaver-install"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
            .also { cached = it }
    }
}
