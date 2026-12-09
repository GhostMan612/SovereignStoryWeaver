package com.sovereign.storyweaver.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import org.json.JSONObject

/** Identity returned by Credential Manager (the token is never logged). */
data class SignedInUser(
    val idToken: String,
    val email: String?,
    val displayName: String?
)

/**
 * WO-010 (m-15): optional Google Sign-In through Credential Manager.
 *
 * The 100% free onscreen reader never calls this: no prompt blocks reading,
 * imports, bookmarks, notes or the static room. It is invoked only when the
 * user starts the 10-day trial or enables cloud voice/Q&A. When no OAuth
 * client id is configured ([isConfigured] false) the UI entry point is hidden.
 */
class GoogleSignIn(
    private val context: Context,
    private val serverClientId: String
) {
    val isConfigured: Boolean get() = serverClientId.isNotBlank()

    suspend fun signIn(): Result<SignedInUser> = runCatching {
        require(isConfigured) { "Google sign-in is not configured" }
        val credentialManager = CredentialManager.create(context)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(serverClientId)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        val response = credentialManager.getCredential(context = context, request = request)
        val credential = response.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleId = GoogleIdTokenCredential.createFrom(credential.data)
            SignedInUser(
                idToken = googleId.idToken,
                email = googleId.id,
                displayName = googleId.displayName
            )
        } else {
            error("Unexpected credential type: ${credential.type}")
        }
    }
}

/**
 * App-private session persistence. The ID token never leaves private storage
 * and is never written to logs; the UI only ever shows the email.
 */
class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("storyweaver_session", Context.MODE_PRIVATE)

    fun idToken(): String? = prefs.getString(KEY_TOKEN, null)
    fun signedInEmail(): String? = prefs.getString(KEY_EMAIL, null)

    /** Google `sub` - the durable uid the proxy keys entitlements by. */
    fun subject(): String? = prefs.getString(KEY_SUB, null)

    fun save(user: SignedInUser) {
        prefs.edit()
            .putString(KEY_TOKEN, user.idToken)
            .putString(KEY_EMAIL, user.email)
            .putString(KEY_SUB, subjectFromIdToken(user.idToken))
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val KEY_TOKEN = "id_token"
        private const val KEY_EMAIL = "email"
        private const val KEY_SUB = "sub"

        /**
         * Reads `sub` from the ID-token payload (no signature check here: the
         * token is only trusted after the proxy verifies it server-side; the
         * client uses `sub` for local state keying).
         */
        internal fun subjectFromIdToken(idToken: String): String? = runCatching {
            val payload = idToken.split('.').getOrNull(1) ?: return@runCatching null
            // java.util.Base64 is API 26+ (minSdk 26) and works in JVM tests,
            // unlike android.util.Base64 which is stubbed off-device.
            val json = String(java.util.Base64.getUrlDecoder().decode(payload))
            JSONObject(json).optString("sub").takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}

/**
 * Sign-in is only ever prompted by an explicit trial or cloud-feature action -
 * never by reading itself (free reader = zero prompts).
 */
object SignInPolicy {
    fun shouldPrompt(startTrialRequested: Boolean, cloudFeaturesRequested: Boolean): Boolean =
        startTrialRequested || cloudFeaturesRequested
}
