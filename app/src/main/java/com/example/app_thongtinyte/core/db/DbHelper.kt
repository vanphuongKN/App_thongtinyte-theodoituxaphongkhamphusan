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
 * Cổng DUY NHẤT tới SQL Server (Fragment/ViewModel không chứa SQL).
 * Mọi hàm chạy trên Dispatchers.IO, dùng PreparedStatement (chống SQL injection).
 *
 *  - query(...)       : SELECT, trả về List
 *  - execute(...)     : INSERT/UPDATE, trả về số dòng ảnh hưởng
 *  - transaction {}   : nhiều lệnh ghi cùng thành công hoặc cùng hủy (đặt lịch, check-in, thanh toán...)
 */
object DbHelper {

    private const val MAX_TX_ATTEMPTS = 4

    @Volatile private var driverLoaded = false

    private fun open(): Connection {
        if (!driverLoaded) {
            Class.forName("net.sourceforge.jtds.jdbc.Driver")
            driverLoaded = true
        }
        return DriverManager.getConnection(DbConfig.url, DbConfig.USER, DbConfig.PASSWORD)
    }

    suspend fun <T> query(sql: String, vararg params: Any?, map: (ResultSet) -> T): List<T> =
        run { conn ->
            conn.prepareStatement(sql).use { st ->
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
        run { conn -> conn.prepareStatement(sql).use { st -> bind(st, params); st.executeUpdate() } }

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
            conn.prepareStatement(sql).use { st ->
                bind(st, params)
                st.executeQuery().use { rs ->
                    val out = ArrayList<T>()
                    while (rs.next()) out.add(map(rs))
                    out
                }
            }

        fun execute(sql: String, vararg params: Any?): Int =
            conn.prepareStatement(sql).use { st -> bind(st, params); st.executeUpdate() }
    }

    /** Kiểm tra nhanh kết nối (dùng cho màn lỗi / thử lại). */
    suspend fun ping(): Boolean = try { queryOne("SELECT 1") { it.getInt(1) } == 1 } catch (e: DbException) { false }

    // ---------- nội bộ ----------

    private suspend fun <T> run(block: (Connection) -> T): T = withContext(Dispatchers.IO) {
        try {
            open().use { conn -> block(conn) }
        } catch (e: DbException) {
            throw e
        } catch (e: Throwable) {
            throw translate(e)
        }
    }

    private fun bind(st: PreparedStatement, params: Array<out Any?>) {
        params.forEachIndexed { i, p ->
            val idx = i + 1
            when (p) {
                null -> st.setObject(idx, null)
                // QUAN TRỌNG: DB lưu UTC. Phải truyền lịch UTC, nếu không jTDS ghi theo múi giờ của máy (lệch giờ).
                is Timestamp -> st.setTimestamp(idx, p, java.util.Calendar.getInstance(com.example.app_thongtinyte.core.util.TimeUtil.UTC))
                is ByteArray -> st.setBytes(idx, p)
                is Boolean -> st.setBoolean(idx, p)
                is Int -> st.setInt(idx, p)
                is Long -> st.setLong(idx, p)
                is java.math.BigDecimal -> st.setBigDecimal(idx, p)
                else -> st.setString(idx, p.toString())
            }
        }
    }

    /** Dịch lỗi chung: mất kết nối, trùng UNIQUE (2601/2627), vi phạm ràng buộc, sai tài khoản DB. */
    internal fun translate(e: Throwable): DbException {
        Log.e("DbHelper", "Lỗi SQL: ${e.javaClass.name}: ${e.message}", e)
        var cur: Throwable? = e
        while (cur != null) {
            if (cur is SQLException) {
                when (cur.errorCode) {
                    2601, 2627 -> return DbException("Dữ liệu này đã tồn tại hoặc vừa có người khác thao tác. Vui lòng tải lại.", DbException.Kind.DUPLICATE, e)
                    1205 -> return DbException("Hệ thống đang bận, vui lòng thử lại.", DbException.Kind.DEADLOCK, e)
                    547 -> return DbException("Thao tác không hợp lệ với dữ liệu hiện có.", DbException.Kind.CONSTRAINT, e)
                    18456 -> return DbException("Sai tài khoản kết nối cơ sở dữ liệu.", DbException.Kind.CONNECTION, e)
                }
            }
            cur = cur.cause
        }
        return DbException("Không kết nối được máy chủ. Kiểm tra mạng và thử lại.", DbException.Kind.CONNECTION, e)
    }
}
