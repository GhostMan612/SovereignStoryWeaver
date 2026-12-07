package com.sovereign.storyweaver.data

/**
 * Numeric-aware string ordering ("page2" < "page10", "p1" < "p02"):
 * digit runs compare by value, everything else case-insensitively.
 * Used for CBZ page order and EPUB fallback document order.
 */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var iEnd = i
                while (iEnd < a.length && a[iEnd].isDigit()) iEnd++
                var jEnd = j
                while (jEnd < b.length && b[jEnd].isDigit()) jEnd++
                val runA = a.substring(i, iEnd).trimStart('0')
                val runB = b.substring(j, jEnd).trimStart('0')
                if (runA.length != runB.length) return runA.length - runB.length
                val byValue = runA.compareTo(runB)
                if (byValue != 0) return byValue
                i = iEnd
                j = jEnd
            } else {
                val byChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (byChar != 0) return byChar
                i++
                j++
            }
        }
        val byLength = (a.length - i) - (b.length - j)
        if (byLength != 0) return byLength
        return a.compareTo(b)
    }
}
