package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.SqlExecutor
import com.sovereign.storyweaver.data.SqlScriptSplitter
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Types

/** Locates the repository root from the unit-test working directory (app/). */
object RepoPaths {
    val root: File by lazy {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(8) {
            val candidate = dir ?: return@repeat
            if (File(candidate, "schema/book_content_v1.sql").exists() &&
                File(candidate, "settings.gradle.kts").exists()
            ) {
                return@lazy candidate
            }
            dir = candidate.parentFile
        }
        error("Repository root not found upward from ${System.getProperty("user.dir")}")
    }

    fun repoFile(relative: String): File = root.resolve(relative)
    fun assetFile(relative: String): File = root.resolve("app/src/main/assets/$relative")
}

object TestDb {
    fun openInMemory(): Pair<Connection, JdbcSqlExecutor> {
        Class.forName("org.sqlite.JDBC")
        val conn = DriverManager.getConnection("jdbc:sqlite::memory:")
        conn.createStatement().use { st ->
            st.execute("PRAGMA foreign_keys = ON")
            st.execute("PRAGMA journal_mode = WAL")
            st.execute("PRAGMA busy_timeout = 5000")
        }
        return conn to JdbcSqlExecutor(conn)
    }

    fun schemaStatements(fileName: String): List<String> =
        SqlScriptSplitter.split(RepoPaths.repoFile("schema/$fileName").readText())
}

/** JVM [SqlExecutor] over sqlite-jdbc — same SQL statements as on device. */
class JdbcSqlExecutor(private val conn: Connection) : SqlExecutor {

    override fun execute(sql: String, args: List<Any?>): Int =
        conn.prepareStatement(sql).use { ps ->
            bind(ps, args)
            ps.executeUpdate()
        }

    override fun query(sql: String, args: List<Any?>): List<Map<String, Any?>> =
        conn.prepareStatement(sql).use { ps ->
            bind(ps, args)
            ps.executeQuery().use { rs ->
                val meta = rs.metaData
                val rows = mutableListOf<Map<String, Any?>>()
                while (rs.next()) {
                    val row = HashMap<String, Any?>()
                    for (i in 1..meta.columnCount) {
                        val name = meta.getColumnLabel(i).lowercase()
                        row[name] = when (val v = rs.getObject(i)) {
                            is Int -> v.toLong()
                            is Float -> v.toDouble()
                            else -> v
                        }
                    }
                    rows += row
                }
                rows
            }
        }

    override fun <T> inTransaction(block: () -> T): T {
        val previous = conn.autoCommit
        conn.autoCommit = false
        try {
            val result = block()
            conn.commit()
            return result
        } catch (t: Throwable) {
            conn.rollback()
            throw t
        } finally {
            conn.autoCommit = previous
        }
    }

    private fun bind(ps: java.sql.PreparedStatement, args: List<Any?>) {
        args.forEachIndexed { index, arg ->
            if (arg == null) ps.setNull(index + 1, Types.VARCHAR) else ps.setObject(index + 1, arg)
        }
    }
}
