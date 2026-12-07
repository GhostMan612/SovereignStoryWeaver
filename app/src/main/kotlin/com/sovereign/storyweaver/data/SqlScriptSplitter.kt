package com.sovereign.storyweaver.data

/**
 * Splits a .sql script into single statements for APIs that execute one
 * statement at a time (Android SQLiteDatabase.execSQL, JDBC).
 *
 * Handles the two constructs present in the schema SQL files:
 *  - `--` line comments (stripped; semicolons inside comments are ignored)
 *  - Trigger bodies: `CREATE TRIGGER ... BEGIN ...; ...; END;` — semicolons
 *    inside BEGIN...END do not terminate the statement.
 * Single-quoted strings (with '' escaping) are respected throughout.
 */
object SqlScriptSplitter {

    fun split(script: String): List<String> {
        val withoutComments = script.lineSequence()
            .filterNot { it.trimStart().startsWith("--") }
            .joinToString("\n")

        val statements = mutableListOf<String>()
        val current = StringBuilder()
        var inString = false
        var beginDepth = 0
        var i = 0
        while (i < withoutComments.length) {
            val ch = withoutComments[i]
            if (inString) {
                current.append(ch)
                if (ch == '\'') {
                    if (i + 1 < withoutComments.length && withoutComments[i + 1] == '\'') {
                        current.append('\'')
                        i++
                    } else {
                        inString = false
                    }
                }
            } else when {
                ch == '\'' -> {
                    inString = true
                    current.append(ch)
                }
                ch == ';' && beginDepth == 0 -> {
                    current.append(ch)
                    val statement = current.toString().trim()
                    if (statement.isNotEmpty()) statements += statement
                    current.clear()
                }
                isWordStart(withoutComments, i) -> {
                    val word = readWord(withoutComments, i)
                    when (word.uppercase()) {
                        "BEGIN" -> beginDepth++
                        "END" -> if (beginDepth > 0) beginDepth--
                    }
                    current.append(word)
                    i += word.length - 1
                }
                else -> current.append(ch)
            }
            i++
        }
        val tail = current.toString().trim()
        if (tail.isNotEmpty()) statements += tail
        return statements
    }

    private fun isWordStart(s: String, i: Int): Boolean =
        (s[i].isLetter() || s[i] == '_') && (i == 0 || !(s[i - 1].isLetterOrDigit() || s[i - 1] == '_'))

    private fun readWord(s: String, i: Int): String {
        var j = i
        while (j < s.length && (s[j].isLetterOrDigit() || s[j] == '_')) j++
        return s.substring(i, j)
    }
}
