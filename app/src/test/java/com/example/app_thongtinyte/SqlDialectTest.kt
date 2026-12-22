package com.example.app_thongtinyte

import com.example.app_thongtinyte.core.db.SqlDialect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kiểm thử bộ chuyển cú pháp T-SQL → PostgreSQL (không cần CSDL). */
class SqlDialectTest {
    private fun pg(s: String) = SqlDialect.toPostgres(s).replace(Regex("\\s+"), " ").replace("( ", "(").replace(" )", ")").trim()

    @Test fun top_becomes_limit() {
        assertEquals("SELECT x FROM t ORDER BY y LIMIT 5", pg("SELECT TOP 5 x FROM t ORDER BY y"))
        assertEquals("SELECT * FROM (SELECT a FROM t) x ORDER BY a LIMIT 30", pg("SELECT TOP (30) * FROM (SELECT a FROM t) x ORDER BY a"))
    }

    @Test fun top_in_subquery_limits_only_the_subquery() {
        val out = pg("SELECT l.a, (SELECT TOP 1 b.id FROM b WHERE b.k = l.k ORDER BY b.v DESC) AS x FROM l WHERE l.z = ?")
        assertEquals("SELECT l.a, (SELECT b.id FROM b WHERE b.k = l.k ORDER BY b.v DESC LIMIT 1) AS x FROM l WHERE l.z = ?", out)
    }

    @Test fun updlock_becomes_for_update_of_alias() {
        assertEquals(
            "SELECT TrangThai FROM dbo.LichKham l JOIN dbo.X x ON x.a = l.a WHERE l.id = ? FOR UPDATE OF l",
            pg("SELECT TrangThai FROM dbo.LichKham l WITH (UPDLOCK) JOIN dbo.X x ON x.a = l.a WHERE l.id = ?")
        )
        assertEquals(
            "SELECT 1 FROM dbo.HoaDon WHERE MaHoaDon = ? FOR UPDATE OF HoaDon",
            pg("SELECT 1 FROM dbo.HoaDon WITH (UPDLOCK, HOLDLOCK) WHERE MaHoaDon = ?")
        )
    }

    @Test fun lock_hint_is_dropped_for_aggregates() {
        val out = pg("SELECT COUNT(*) FROM dbo.T WITH (UPDLOCK, HOLDLOCK) WHERE a = ?")
        assertEquals("SELECT COUNT(*) FROM dbo.T WHERE a = ?", out)
    }

    @Test fun dateadd_and_utc_now() {
        assertEquals("UPDATE t SET d = date_trunc('second', timezone('utc', clock_timestamp())) WHERE id = ?", pg("UPDATE t SET d = SYSUTCDATETIME() WHERE id = ?"))
        assertEquals(
            "SELECT 1 WHERE x >= ((date_trunc('second', timezone('utc', clock_timestamp()))) + (-?) * interval '1 day')",
            pg("SELECT 1 WHERE x >= DATEADD(DAY, -?, SYSUTCDATETIME())")
        )
        assertEquals("SELECT ((a) + (24) * interval '1 hour')", pg("SELECT DATEADD(HOUR,24,a)"))
        assertEquals("SELECT ((((a) + (7) * interval '1 hour')) + (1) * interval '1 day')", pg("SELECT DATEADD(DAY, 1, DATEADD(HOUR, 7, a))"))
    }

    @Test fun small_function_and_insert_rewrites() {
        assertEquals("INSERT INTO dbo.T (a) VALUES (?)", pg("INSERT dbo.T (a) VALUES (?)"))
        assertEquals("INSERT INTO dbo.T (a) VALUES (?)", pg("INSERT INTO dbo.T (a) VALUES (?)"))
        assertEquals("SELECT COALESCE(MAX(a),0)+1, LENGTH(?)", pg("SELECT ISNULL(MAX(a),0)+1, LEN(?)"))
        assertEquals("SELECT CAST(x AS timestamp(0))", pg("SELECT CAST(x AS DATETIME2(0))"))
    }

    @Test fun untyped_null_check_gets_a_cast() {
        assertEquals("SELECT 1 WHERE (CAST(? AS VARCHAR) IS NULL OR a <> ?)", pg("SELECT 1 WHERE (? IS NULL OR a <> ?)"))
        assertEquals("SELECT 1 WHERE CAST(? AS VARCHAR) IS NOT NULL", pg("SELECT 1 WHERE ? IS NOT NULL"))
    }

    @Test fun like_is_case_insensitive_and_n_prefix_removed() {
        assertEquals("SELECT 1 WHERE a ILIKE ? AND b NOT ILIKE 'KG-%'", pg("SELECT 1 WHERE a LIKE ? AND b NOT LIKE N'KG-%'"))
        assertEquals("SELECT '' AS MoTa", pg("SELECT N'' AS MoTa"))
    }

    @Test fun string_literals_are_never_modified() {
        val sql = "SELECT 'TOP 1 LIKE SYSUTCDATETIME() INSERT x' AS s, 'it''s N''x' AS t"
        assertEquals(sql, SqlDialect.toPostgres(sql))
    }

    @Test fun already_postgres_sql_is_stable() {
        val sql = "SELECT a FROM dbo.T WHERE b = ? ORDER BY a LIMIT 3"
        assertEquals(sql, SqlDialect.toPostgres(sql))
        assertTrue(SqlDialect.toPostgres("SELECT 1") == "SELECT 1")
        assertFalse(SqlDialect.toPostgres("SELECT TOP 1 a FROM t").contains("TOP"))
    }
}
