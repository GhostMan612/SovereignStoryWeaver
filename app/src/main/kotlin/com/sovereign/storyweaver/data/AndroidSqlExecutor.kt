package com.sovereign.storyweaver.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement

/**
 * [SqlExecutor] over the AndroidX bundled SQLite driver
 * (`BundledSQLiteDriver` connection). Bundled is required, not optional:
 * framework SQLite on the WO-001 gate device lacks FTS5
 * ("no such module: fts5", verified on-device), while the bundled driver
 * guarantees FTS5 + STRICT tables on every API 26+ device.
 *
 * A single connection is shared and every operation is serialized on
 * [lock] (reentrant, so transaction blocks may execute statements).
 * The 2.5 driver connection exposes no transaction API, so transactions
 * are driven with BEGIN IMMEDIATE / COMMIT / ROLLBACK statements
 * (the same approach Room's bundled connection uses), with a per-thread
 * depth counter so nested calls join the outer transaction.
 */
class AndroidSqlExecutor(private val connection: SQLiteConnection) : SqlExecutor {

    private val lock = Any()
    private val txDepth = ThreadLocal.withInitial { 0 }

    override fun execute(sql: String, args: List<Any?>): Int = synchronized(lock) {
        connection.prepare(sql).use { stmt ->
            bindAll(stmt, args)
            stmt.step()
            0
        }
    }

    override fun query(sql: String, args: List<Any?>): List<Map<String, Any?>> = synchronized(lock) {
        connection.prepare(sql).use { stmt ->
            bindAll(stmt, args)
            val columnNames = (0 until stmt.getColumnCount()).map { stmt.getColumnName(it).lowercase() }
            val rows = mutableListOf<Map<String, Any?>>()
            while (stmt.step()) {
                val row = HashMap<String, Any?>(columnNames.size)
                columnNames.forEachIndexed { index, name ->
                    // sqlite3_column_type codes (SQLite C API, stable).
                    row[name] = when (stmt.getColumnType(index)) {
                        COLUMN_TYPE_INTEGER -> stmt.getLong(index)
                        COLUMN_TYPE_FLOAT -> stmt.getDouble(index)
                        COLUMN_TYPE_TEXT -> stmt.getText(index)
                        COLUMN_TYPE_BLOB -> stmt.getBlob(index)
                        else -> null
                    }
                }
                rows += row
            }
            rows
        }
    }

    override fun <T> inTransaction(block: () -> T): T = synchronized(lock) {
        val depth = txDepth.get() ?: 0
        if (depth == 0) execRaw("BEGIN IMMEDIATE")
        txDepth.set(depth + 1)
        try {
            val result = block()
            txDepth.set(depth)
            if (depth == 0) execRaw("COMMIT")
            result
        } catch (t: Throwable) {
            txDepth.set(depth)
            if (depth == 0) runCatching { execRaw("ROLLBACK") }
            throw t
        }
    }

    private fun bindAll(stmt: SQLiteStatement, args: List<Any?>) {
        args.forEachIndexed { index, arg ->
            val position = index + 1
            when (arg) {
                null -> stmt.bindNull(position)
                is Int -> stmt.bindLong(position, arg.toLong())
                is Long -> stmt.bindLong(position, arg)
                is Double -> stmt.bindDouble(position, arg)
                is Float -> stmt.bindDouble(position, arg.toDouble())
                is Boolean -> stmt.bindLong(position, if (arg) 1L else 0L)
                is ByteArray -> stmt.bindBlob(position, arg)
                is String -> stmt.bindText(position, arg)
                else -> stmt.bindText(position, arg.toString())
            }
        }
    }

    private fun execRaw(sql: String) {
        connection.prepare(sql).use { it.step() }
    }

    private companion object {
        const val COLUMN_TYPE_INTEGER = 1
        const val COLUMN_TYPE_FLOAT = 2
        const val COLUMN_TYPE_TEXT = 3
        const val COLUMN_TYPE_BLOB = 4
        const val COLUMN_TYPE_NULL = 5
    }
}
