package com.sovereign.storyweaver.data

/**
 * Minimal synchronous SQL surface shared by the Android implementation
 * ([AndroidSqlExecutor], framework SQLite) and the JVM test implementation
 * (sqlite-jdbc). Keeping repositories/engine logic behind this interface
 * lets WO-001 gate tests execute the real schema, FTS5 index and
 * spoiler-barrier SQL on the JVM — identical statements to on-device.
 *
 * All implementations are blocking; callers MUST use Dispatchers.IO.
 * Row values are normalized to Long / Double / String / ByteArray / null.
 */
interface SqlExecutor {
    /** Executes a single INSERT/UPDATE/DDL statement. Returns rows affected (0 if unknown). */
    fun execute(sql: String, args: List<Any?> = emptyList()): Int

    /** Executes a query and returns rows as column-name -> value maps (names lower-cased). */
    fun query(sql: String, args: List<Any?> = emptyList()): List<Map<String, Any?>>

    /** Runs [block] inside a transaction; rolls back on any throwable. */
    fun <T> inTransaction(block: () -> T): T
}

internal fun Map<String, Any?>.longAt(key: String): Long =
    (this[key] as? Number)?.toLong() ?: throw IllegalStateException("Missing/invalid numeric column: $key")

internal fun Map<String, Any?>.intAt(key: String): Int = longAt(key).toInt()

internal fun Map<String, Any?>.stringAt(key: String): String =
    this[key]?.toString() ?: throw IllegalStateException("Missing/invalid text column: $key")

internal fun Map<String, Any?>.stringOrNull(key: String): String? = this[key]?.toString()
