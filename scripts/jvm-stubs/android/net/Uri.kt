package android.net

/** Minimal JVM stub for android.net.Uri (test-compile only; never shipped). */
class Uri private constructor(private val value: String) {
    override fun toString(): String = value
    companion object {
        fun parse(uriString: String): Uri = Uri(uriString)
    }
}
