package com.sovereign.storyweaver.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GGUF hosting wiring (item 1): the onboarding/settings picker stores the
 * picked folder URI in user-state prefs, but only the grant store makes
 * the folder visible to the Models screen. [SharedGgufStoreLogic
 * .shouldBridgePrefFolder] is the pure decision — bridge the pref exactly
 * when a grant is not already stored and the pref is a real tree URI.
 */
class GgufPrefBridgeTest {

    private val pref = "content://com.android.externalstorage.documents/tree/" +
        "primary%3ADocuments%2F.Sovereign_GGUFs"

    @Test
    fun `bridges when no grant is stored and the pref is a tree URI`() {
        assertTrue(SharedGgufStoreLogic.shouldBridgePrefFolder(null, pref))
        assertTrue(SharedGgufStoreLogic.shouldBridgePrefFolder("", pref))
        assertTrue(SharedGgufStoreLogic.shouldBridgePrefFolder("   ", pref))
    }

    @Test
    fun `never bridges when a grant is already stored`() {
        assertFalse(SharedGgufStoreLogic.shouldBridgePrefFolder(pref, pref))
        assertFalse(
            SharedGgufStoreLogic.shouldBridgePrefFolder(
                "content://com.android.externalstorage.documents/tree/primary%3ADocuments",
                pref
            )
        )
    }

    @Test
    fun `never bridges a blank or non-content pref`() {
        assertFalse(SharedGgufStoreLogic.shouldBridgePrefFolder(null, null))
        assertFalse(SharedGgufStoreLogic.shouldBridgePrefFolder(null, ""))
        assertFalse(SharedGgufStoreLogic.shouldBridgePrefFolder(null, "   "))
        assertFalse(
            SharedGgufStoreLogic.shouldBridgePrefFolder(
                null, "/storage/emulated/0/Documents/.Sovereign_GGUFs"
            )
        )
        assertFalse(
            SharedGgufStoreLogic.shouldBridgePrefFolder(null, "file:///Documents/.Sovereign_GGUFs")
        )
    }

    @Test
    fun `blank stored grant plus blank pref does not bridge`() {
        assertFalse(SharedGgufStoreLogic.shouldBridgePrefFolder("", ""))
    }
}
