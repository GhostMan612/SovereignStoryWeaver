package android.util

/** Minimal JVM stub for android.util.Log (test-compile only; never shipped). */
object Log {
    fun v(tag: String, msg: String): Int = println("V/$tag: $msg").let { 0 }
    fun d(tag: String, msg: String): Int = println("D/$tag: $msg").let { 0 }
    fun i(tag: String, msg: String): Int = println("I/$tag: $msg").let { 0 }
    fun w(tag: String, msg: String): Int = println("W/$tag: $msg").let { 0 }
    fun e(tag: String, msg: String): Int = println("E/$tag: $msg").let { 0 }
    fun e(tag: String, msg: String, tr: Throwable?): Int = println("E/$tag: $msg $tr").let { 0 }
    fun w(tag: String, msg: String, tr: Throwable?): Int = println("W/$tag: $msg $tr").let { 0 }
}
