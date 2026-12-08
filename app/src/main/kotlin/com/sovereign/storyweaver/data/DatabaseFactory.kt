package com.sovereign.storyweaver.data

import android.content.Context
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File

/**
 * Android wiring for the two WO-001 databases. Schema SQL is loaded from
 * the assets/schema directory (byte-identical copies of the repo-root
 * schema directory, guarded by SchemaInitTest) and applied via
 * ensureSchema() — all DDL uses IF NOT EXISTS, so re-applying on every
 * cold launch (MainActivity) is a safe no-op after first creation.
 * WAL mode + busy_timeout=5000 + foreign_keys per WO-001 §1.
 *
 * Connections use the AndroidX bundled SQLite driver: framework SQLite
 * cannot be trusted to provide FTS5 (WO-001 gate device B160V throws
 * "no such module: fts5" from android.database.sqlite). Opening is lazy;
 * repositories always call from Dispatchers.IO.
 */
class StoryWeaverDatabases(context: Context) {
    private val appContext = context.applicationContext

    private val bookContentStatements: List<String> by lazy { loadSchema("schema/book_content_v1.sql") }
    private val userStateStatements: List<String> by lazy { loadSchema("schema/user_state_v1.sql") }

    val bookContentExecutor: SqlExecutor by lazy { AndroidSqlExecutor(openDatabase("book_content.db")) }
    val userStateExecutor: SqlExecutor by lazy { AndroidSqlExecutor(openDatabase("user_state.db")) }

    val bookContentDatabase: BookContentDatabase by lazy {
        BookContentDatabase(bookContentExecutor, bookContentStatements)
    }
    /** Copy-C C1 round 3: bubble-index sidecar store over book_content.db. */
    val layoutStore: ComicLayoutStore by lazy { ComicLayoutStore(bookContentExecutor) }
    val userStateDatabase: UserStateDatabase by lazy {
        UserStateDatabase(userStateExecutor, userStateStatements)
    }
    val ragEngine: SqliteFts5RagEngine by lazy { SqliteFts5RagEngine(bookContentExecutor) }

    val bookContentRepository: BookContentRepository by lazy {
        BookContentRepository(bookContentDatabase, ragEngine)
    }
    val userStateRepository: UserStateRepository by lazy { UserStateRepository(userStateDatabase) }

    private fun openDatabase(name: String): androidx.sqlite.SQLiteConnection {
        val file: File = appContext.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val connection = BundledSQLiteDriver().open(file.absolutePath)
        listOf(
            "PRAGMA journal_mode = WAL",
            "PRAGMA busy_timeout = 5000",
            "PRAGMA foreign_keys = ON"
        ).forEach { pragma ->
            connection.prepare(pragma).use { it.step() }
        }
        return connection
    }

    private fun loadSchema(assetPath: String): List<String> {
        val script = appContext.assets.open(assetPath).bufferedReader().readText()
        return SqlScriptSplitter.split(script)
    }
}
