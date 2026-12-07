package com.sovereign.storyweaver.data

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * B-01 guard: content sniffing for the non-ZIP import path.
 *
 * A PDF, CBR (RAR), MOBI, or any other binary file is not a ZIP, so the old
 * importer fell through to the TXT branch and `readText()` silently turned
 * undecodable bytes into U+FFFD "paragraphs" that were persisted as garbage
 * sentences — and the idempotency early-return then made the book_id
 * unfixable. [requirePlainText] accepts bytes only when they decode as clean
 * UTF-8 text with no NUL byte; anything else throws [IllegalArgumentException]
 * before a single row is written, so a rejected import never poisons the
 * book_id and the same file (or a converted copy) can be re-imported later.
 *
 * Pure Kotlin (no Android dependency) so the gate is JVM-testable.
 */
object TextSniffer {

    /**
     * Returns the decoded text for [bytes], or throws [IllegalArgumentException]
     * ("Unsupported file: ...") when the bytes are not clean UTF-8 plain text.
     * A leading UTF-8 BOM is stripped. Non-UTF-8 legacy text (e.g. Windows-1252)
     * is rejected with a message telling the user to re-save as UTF-8 — that is
     * a deliberate safe failure, not a silent mojibake import.
     */
    fun requirePlainText(bytes: ByteArray): String {
        if (bytes.contains(0.toByte())) {
            throw IllegalArgumentException(
                "Unsupported file: binary content (PDF/CBR support not built yet) — " +
                    "not a plain-text (UTF-8) book"
            )
        }
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val text = try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            throw IllegalArgumentException(
                "Unsupported file: not decodable as UTF-8 plain text " +
                    "(PDF/CBR support not built yet) — re-save the book as UTF-8 text",
                e
            )
        }
        return text.removePrefix("\uFEFF")
    }

    /** True when [bytes] would be accepted by [requirePlainText]. */
    fun isPlainText(bytes: ByteArray): Boolean =
        runCatching { requirePlainText(bytes) }.isSuccess
}
