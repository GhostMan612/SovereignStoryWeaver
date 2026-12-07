package com.sovereign.storyweaver

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-01 gate: the manifest must declare RECORD_AUDIO while SpeechCapturer is
 * referenced, or voice Q&A speech input can never work (the recognizer throws
 * SecurityException, swallowed into a silent typed fallback). This is the JVM
 * form of the CI grep gate — CI itself runs no JVM tests yet (see README/M-08).
 */
class ManifestPermissionsTest {
    @Test
    fun recordAudioDeclaredWhileSpeechCapturerExists() {
        val manifest = RepoPaths.repoFile("app/src/main/AndroidManifest.xml").readText()
        assertTrue(
            "AndroidManifest.xml must declare RECORD_AUDIO for SpeechCapturer",
            manifest.contains("android.permission.RECORD_AUDIO")
        )
        val capturer = RepoPaths.repoFile(
            "app/src/main/kotlin/com/sovereign/storyweaver/qa/SpeechCapturer.kt"
        ).readText()
        assertTrue(capturer.contains("SpeechRecognizer"))
    }
}
