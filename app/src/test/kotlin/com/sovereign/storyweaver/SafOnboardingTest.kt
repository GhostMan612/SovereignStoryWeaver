package com.sovereign.storyweaver

import com.sovereign.storyweaver.ui.StorageOnboardingState
import com.sovereign.storyweaver.ui.StoragePickStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafOnboardingTest {

    @Test
    fun `fresh state is incomplete and needs the library folder first`() {
        val state = StorageOnboardingState()
        assertFalse(state.isComplete)
        assertEquals(StoragePickStep.LIBRARY_FOLDER, state.nextIncompleteStep())
    }

    @Test
    fun `one folder picked is still incomplete`() {
        assertFalse(StorageOnboardingState(libraryFolderPicked = true).isComplete)
        assertEquals(
            StoragePickStep.GGUF_FOLDER,
            StorageOnboardingState(libraryFolderPicked = true).nextIncompleteStep(),
        )
        assertFalse(StorageOnboardingState(ggufFolderPicked = true).isComplete)
        assertEquals(
            StoragePickStep.LIBRARY_FOLDER,
            StorageOnboardingState(ggufFolderPicked = true).nextIncompleteStep(),
        )
    }

    @Test
    fun `both folders picked is complete with no next step`() {
        val state = StorageOnboardingState(libraryFolderPicked = true, ggufFolderPicked = true)
        assertTrue(state.isComplete)
        assertNull(state.nextIncompleteStep())
    }

    @Test
    fun `gguf store display path is the canonical Documents path`() {
        assertEquals(
            "Documents/.Sovereign_GGUFs",
            StorageOnboardingState.GGUF_STORE_DISPLAY_PATH,
        )
    }
}
