package com.example.app_thongtinyte.core.db

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Timestamp

/** Lỗi đã dịch sang câu tiếng Việt để hiển thị bằng Snackbar / TextInputLayout. */
class DbException(val userMessage: String, val kind: Kind, cause: Throwable? = null) :
    Exception(userMessage, cause) {
    enum class Kind { CONNECTION, DUPLICATE, CONSTRAINT, DEADLOCK, OTHER }
}

/**
 * Cổng DUY NHẤT tới CSDL dùng chung (Supabase / PostgreSQL) (Fragment/ViewModel không chứa SQL).
 * Mọi hàm chạy trên Dispatchers.IO, dùng PreparedStatement (chống SQL injection).
 * Câu SQL viết theo cú pháp SQL Server được [SqlDialect] đổi sang PostgreSQL trước khi gửi.
 *
 *  - query(...)       : SELECT, trả về List
 *  - execute(...)     : INSERT/UPDATE, trả về số dòng ảnh hưởng
 *  - transaction {}   : nhiều lệnh ghi cùng thành công hoặc cùng hủy (đặt lịch, check-in, thanh toán...)
 *
 * Kết nối được giữ lại trong một hồ nhỏ ([MAX_IDLE]) để các màn tự tải lại mỗi vài giây không phải bắt tay SSL
 * lại mỗi lần; kết nối nhàn rỗi quá [IDLE_TTL_MS] hoặc đã đứt thì bỏ và mở mới.
 */
object DbHelper {

    private const val MAX_TX_ATTEMPTS = 4
    private const val MAX_IDLE = 3
    private const val IDLE_TTL_MS = 40_000L

    @Volatile private var driverLoaded = false

    private class Pooled(val conn: Connection, val lastUsed: Long)
    private val idle = java.util.ArrayDeque<Pooled>()

    private fun open(): Connection {
        if (!DbConfig.isConfigured) throw java.sql.SQLException("Chưa cấu hình CSDL (db.properties).", "08001")
        if (!driverLoaded) {
            Class.forName("org.postgresql.Driver")
            driverLoaded = true
        }
        return DriverManager.getConnection(DbConfig.url, DbConfig.USER, DbConfig.PASSWORD)
    }

    /** Lấy kết nối rảnh còn tốt, nếu không có thì mở mới. Trả về (kết nối, có phải kết nối tái sử dụng không). */
    private fun borrow(): Pair<Connection, Boolean> {
        while (true) {
            val p = synchronized(idle) { idle.pollFirst() } ?: break
            val stale = System.currentTimeMillis() - p.lastUsed > IDLE_TTL_MS
            if (stale || runCatching { p.conn.isClosed }.getOrDefault(true)) { closeQuietly(p.conn); continue }
            return p.conn to true
        }
        return open() to false
    }

    private fun release(conn: Connection, healthy: Boolean) {
        if (!healthy) { closeQuietly(conn); return }
        try {
            if (!conn.autoCommit) { conn.rollback(); conn.autoCommit = true }
        } catch (_: Throwable) { closeQuietly(conn); return }
        synchronized(idle) {
            if (idle.size < MAX_IDLE) { idle.addFirst(Pooled(conn, System.currentTimeMillis())); return }
        }
        closeQuietly(conn)
    }

    private fun closeQuietly(c: Connection) { runCatching { c.close() } }

    /** Đóng mọi kết nối đang giữ (dùng khi đăng xuất hoặc sau lỗi mạng). */
    fun closeAll() {
        val all = synchronized(idle) { val l = idle.toList(); idle.clear(); l }
        all.forEach { closeQuietly(it.conn) }
    }

    suspend fun <T> query(sql: String, vararg params: Any?, map: (ResultSet) -> T): List<T> =
        run { conn ->
            conn.prepareStatement(SqlDialect.toPostgres(sql)).use { st ->
                bind(st, params)
                st.executeQuery().use { rs ->
                    val out = ArrayList<T>()
                    while (rs.next()) out.add(map(rs))
                    out
                }
            }
        }

    suspend fun <T> queryOne(sql: String, vararg params: Any?, map: (ResultSet) -> T): T? =
        query(sql, *params, map = map).firstOrNull()

    suspend fun execute(sql: String, vararg params: Any?): Int =
        run { conn -> conn.prepareStatement(SqlDialect.toPostgres(sql)).use { st -> bind(st, params); st.executeUpdate() } }

    /**
     * Chạy [block] trong một transaction; lỗi ở bất kỳ bước nào sẽ rollback toàn bộ.
     * Nếu SQL Server chọn transaction này làm nạn nhân deadlock (mã 1205) thì tự chạy lại tối đa 3 lần
     * (an toàn vì lần trước đã rollback hoàn toàn).
     */
    suspend fun <T> transaction(block: (Tx) -> T): T {
        var attempt = 0
        while (true) {
            try {
                return run { conn ->
                    conn.autoCommit = false
                    try {
                        val result = block(Tx(conn))
                        conn.commit()
                        result
                    } catch (e: Throwable) {
                        runCatching { conn.rollback() }
                        throw e
                    }
                }
            } catch (e: DbException) {
                if (e.kind != DbException.Kind.DEADLOCK || ++attempt >= MAX_TX_ATTEMPTS) throw e
                kotlinx.coroutines.delay(40L * attempt + (0..40).random())
            }
        }
    }

    /** Bộ lệnh dùng bên trong transaction (đã ở luồng IO, đồng bộ). */
    class Tx internal constructor(private val conn: Connection) {
        fun <T> query(sql: String, vararg params: Any?, map: (ResultSet) -> T): List<T> =
            conn.prepareStatement(SqlDialect.toPostgres(sql)).use { st ->
                bind(st, params)
                st.executeQuery().use { rs ->
                    val out = ArrayList<T>()
                    while (rs.next()) out.add(map(rs))
                    out
                }
            }

        fun execute(sql: String, vararg params: Any?): Int =
            conn.prepareStatement(SqlDialect.toPostgres(sql)).use { st -> bind(st, params); st.executeUpdate() }

        /**
         * Khóa tư vấn theo [key] đến hết transaction: hai máy cùng xin khóa này sẽ xếp hàng lần lượt.
         * Dùng thay cho `WITH (UPDLOCK, HOLDLOCK)` ở những chỗ cần "đếm rồi mới ghi" (cấp số thứ tự hàng chờ,
         * giới hạn một thai kỳ đang theo dõi, kiểm tra trùng khung giờ làm việc) vì `FOR UPDATE` không dùng được với COUNT/MAX.
         */
        fun lock(key: String) {
            conn.prepareStatement("SELECT pg_advisory_xact_lock(hashtext(?))").use { st ->
                st.setString(1, key)
                st.executeQuery().use { it.next() }
            }
        }
    }

    /** Kiểm tra nhanh kết nối (dùng cho màn lỗi / thử lại). */
    suspend fun ping(): Boolean = try { queryOne("SELECT 1") { it.getInt(1) } == 1 } catch (e: DbException) { false }

    // ---------- nội bộ ----------

    private suspend fun <T> run(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        var retried = false
        while (true) {
            val conn: Connection
            val reused: Boolean
            try {
                val b = borrow(); conn = b.first; reused = b.second
            } catch (e: Throwable) {
                throw translate(e)
            }
            try {
                val result = block(conn)
                release(conn, healthy = true)
                return@withContext result
            } catch (e: Throwable) {
                val dead = isConnectionLost(e)
                release(conn, healthy = !dead)
                // kết nối nằm trong hồ có thể đã bị máy chủ đóng khi nhàn rỗi: thử lại đúng một lần bằng kết nối mới
                if (dead && reused && !retried) { retried = true; closeAll(); continue }
                if (e is DbException) throw e
                throw translate(e)
            }
        }
        error("unreachable")
    }

    private fun isConnectionLost(e: Throwable): Boolean {
        var cur: Throwable? = e
        while (cur != null) {
            if (cur is SQLException && cur.sqlState?.startsWith("08") == true) return true
            if (cur is java.io.IOException) return true
            if (cur.message?.contains("has been closed", ignoreCase = true) == true) return true
            cur = cur.cause
        }
        return false
    }

    private fun bind(st: PreparedStatement, params: Array<out Any?>) {
        params.forEachIndexed { i, p ->
            val idx = i + 1
            when (p) {
                null -> st.setNull(idx, java.sql.Types.NULL)
                // QUAN TRỌNG: DB lưu UTC (timestamp không múi giờ). Phải truyền lịch UTC, nếu không driver ghi theo múi giờ của máy (lệch giờ).
                is Timestamp -> st.setTimestamp(idx, p, java.util.Calendar.getInstance(com.example.app_thongtinyte.core.util.TimeUtil.UTC))
                is ByteArray -> st.setBytes(idx, p)
                is Boolean -> st.setInt(idx, if (p) 1 else 0)   // cột BIT lưu smallint 0/1
                is Int -> st.setInt(idx, p)
                is Long -> st.setLong(idx, p)
                is java.math.BigDecimal -> st.setBigDecimal(idx, p)
                else -> st.setString(idx, p.toString())
            }
        }
    }

    /** Dịch lỗi chung: mất kết nối, trùng khóa duy nhất (23505), vi phạm ràng buộc, deadlock, sai tài khoản DB. */
    internal fun translate(e: Throwable): DbException {
        Log.e("DbHelper", "Lỗi SQL: ${e.javaClass.name}: ${e.message}", e)
        var cur: Throwable? = e
        while (cur != null) {
            if (cur is DbException) return cur
            if (cur is SQLException) {
                val st = cur.sqlState.orEmpty()
                when {
                    st == "23505" -> return DbException("Dữ liệu này đã tồn tại hoặc vừa có người khác thao tác. Vui lòng tải lại.", DbException.Kind.DUPLICATE, e)
                    st == "40P01" || st == "40001" -> return DbException("Hệ thống đang bận, vui lòng thử lại.", DbException.Kind.DEADLOCK, e)
                    st.startsWith("23") || st == "22001" || st == "22003" -> return DbException("Thao tác không hợp lệ với dữ liệu hiện có.", DbException.Kind.CONSTRAINT, e)
                    st == "28P01" || st == "28000" -> return DbException("Sai tài khoản kết nối cơ sở dữ liệu.", DbException.Kind.CONNECTION, e)
                    st == "53300" || st == "53200" -> return DbException("Máy chủ dữ liệu đang quá tải kết nối. Vui lòng thử lại sau ít giây.", DbException.Kind.CONNECTION, e)
                    st.startsWith("08") -> return DbException("Không kết nối được máy chủ. Kiểm tra mạng và thử lại.", DbException.Kind.CONNECTION, e)
                    st.isNotEmpty() -> return DbException("Có lỗi khi xử lý dữ liệu (mã $st). Vui lòng thử lại.", DbException.Kind.OTHER, e)
                }
            }
            cur = cur.cause
        }
        return DbException("Không kết nối được máy chủ. Kiểm tra mạng và thử lại.", DbException.Kind.CONNECTION, e)
    }
}
