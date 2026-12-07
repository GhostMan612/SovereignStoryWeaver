package com.sovereign.storyweaver.ai

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith

/**
 * WO-005 device tests — Moto G leg (ZT4222BMWN), NOT runnable in CI.
 *
 * Both tests are [Ignore]d on purpose: they need a human to pick the
 * `.Sovereign_GGUFs` folder inside Documents through the system picker
 * first (SAF grants cannot be fabricated in a test), and the fd-load test
 * additionally needs a verified model file in that folder plus the native
 * `storyweaver_llama` library built for arm64-v8a. Run them on the Moto G
 * after: Settings → Models → Choose model folder → pick
 * `.Sovereign_GGUFs` inside Documents → download or copy in LFM3-1.7B →
 * remove the [Ignore] and run `./gradlew connectedDebugAndroidTest`.
 * Re-add the [Ignore] before committing any change that touches this file.
 */
@RunWith(AndroidJUnit4::class)
class Wo005DeviceTest {

    private fun appContext(): Context =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

    @Test
    @Ignore("Moto G leg: needs a picked folder + a verified model in the shared folder. See file header.")
    fun fdLoadLoadsModelAndGenerates() = runBlocking {
        val context = appContext()
        val store = SharedGgufStore(context)
        assertTrue("Shared folder grant must be set up first (Models screen)", store.hasGrant())
        val models = store.scan()
        val verified = models.firstOrNull { it.verified && it.recognized }
        assertNotNull("A verified model must be present in the shared folder", verified)
        val runtime = NativeLlamaRuntime()
        assertTrue("Native llama.cpp library must be present", runtime.available)
        val loader = SharedGgufLoader.create(context, store, runtime)
        val loaded = loader.loadSharedModel(verified!!, 1024) { _, _ -> false }
        try {
            assertTrue(loaded.fdPath.startsWith("/proc/self/fd/"))
            assertTrue(loader.loaded)
            // The fd path loads; generation proves the model actually runs.
            val reply = runtime.complete("The ember burned low.", 16)
            assertTrue(reply.text.isNotBlank())
            // No copy of the .gguf exists in app-private storage afterwards.
            val privateCopies = context.filesDir.walkTopDown()
                .filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) }
                .toList()
            assertTrue("Model must never be copied to app-private storage", privateCopies.isEmpty())
        } finally {
            loader.unload()
            assertFalse(loader.loaded)
        }
    }

    @Test
    @Ignore("Moto G leg: needs a picked folder first (manual SAF pick). See file header.")
    fun grantLossRepromptsInsteadOfPrivateFallback() {
        val context = appContext()
        val store = SharedGgufStore(context)
        assertTrue("Shared folder grant must be set up first (Models screen)", store.hasGrant())
        val stored = store.storedTreeUri
        assertNotNull(stored)
        // Simulate the user revoking the grant: release it, then the store
        // must report the grant lost — and the scan must come back empty
        // (re-prompt), never silently download privately.
        context.contentResolver.releasePersistableUriPermission(
            android.net.Uri.parse(stored),
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        try {
            assertTrue(store.grantLost())
            assertFalse(store.hasGrant())
            assertTrue(store.scan().isEmpty())
            assertTrue(store.enumerate().isEmpty())
        } finally {
            // The test revoked the grant: re-adoption is a manual pick, so
            // leave the store grant-less and let the Models screen re-prompt.
            store.clearGrant()
            assertEquals(GrantState.NONE, grantStateOf(store))
        }
    }

    private fun grantStateOf(store: SharedGgufStore): GrantState = when {
        store.grantLost() -> GrantState.LOST
        store.hasGrant() -> GrantState.OK
        else -> GrantState.NONE
    }
}
