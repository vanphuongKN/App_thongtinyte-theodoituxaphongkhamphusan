package com.example.app_thongtinyte.core.db

import java.util.concurrent.ConcurrentHashMap

/**
 * Chuyển các câu SQL viết theo cú pháp SQL Server (T-SQL) sang PostgreSQL ngay trước khi gửi lên CSDL,
 * để hàng trăm câu truy vấn trong repository giữ nguyên. Chỉ xử lý những cấu trúc mà dự án thực sự dùng:
 *
 *  - `SELECT TOP n ...`                 → `SELECT ... LIMIT n` (kể cả truy vấn con)
 *  - `FROM bảng a WITH (UPDLOCK, ...)`  → `... FOR UPDATE OF a` (bỏ qua nếu truy vấn có hàm tổng hợp; chỗ đó dùng [DbHelper.Tx.lock])
 *  - `SYSUTCDATETIME()`                 → giờ UTC cắt về giây (đúng độ chính xác DATETIME2(0), không làm tròn lên)
 *  - `DATEADD(DAY|HOUR|MINUTE..., n, x)` → `(x + (n) * interval '1 day')`
 *  - `ISNULL`, `LEN`, `NEWID()`, `DATETIME2(n)`, `INSERT bảng` (thiếu INTO), tiền tố `N'...'`
 *  - `LIKE` → `ILIKE` (SQL Server so sánh không phân biệt hoa/thường, PostgreSQL thì có)
 *
 * Chuỗi nằm trong dấu nháy đơn được che đi trước khi biến đổi nên không bao giờ bị sửa nhầm.
 */
object SqlDialect {
    private val cache = ConcurrentHashMap<String, String>()

    fun toPostgres(sql: String): String = cache.getOrPut(sql) { convert(sql) }

    private val LITERAL = Regex("(?:(?<![A-Za-z0-9_])N)?'(?:[^']|'')*'")
    private val MASK = Regex("\uE000(\\d+)\uE001")
    private val I = RegexOption.IGNORE_CASE

    private val SIMPLE: List<Pair<Regex, String>> = listOf(
        Regex("\\bSYSUTCDATETIME\\s*\\(\\s*\\)", I) to "date_trunc('second', timezone('utc', clock_timestamp()))",
        Regex("\\bISNULL\\s*\\(", I) to "COALESCE(",
        Regex("\\bLEN\\s*\\(", I) to "LENGTH(",
        Regex("\\bNEWID\\s*\\(\\s*\\)", I) to "gen_random_uuid()",
        Regex("\\bDATETIME2\\s*\\(\\s*(\\d+)\\s*\\)", I) to "timestamp($1)",
        Regex("\\bINSERT\\s+(?!INTO\\b)", I) to "INSERT INTO ",
        Regex("\\bLIKE\\b", I) to "ILIKE",
        // tham số không rõ kiểu trong "? IS [NOT] NULL": PostgreSQL cần biết kiểu
        Regex("\\?\\s+IS\\s+(NOT\\s+)?NULL", I) to "CAST(? AS VARCHAR) IS $1NULL",
    )

    private val TOP = Regex("\\bSELECT\\s+(DISTINCT\\s+)?TOP\\s*(?:\\(\\s*(\\d+|\\?)\\s*\\)|(\\d+|\\?))", I)
    private val HINT = Regex(
        "(\\b(?:FROM|JOIN)\\s+((?:\\w+\\.)?\\w+)(?:\\s+(?:AS\\s+)?(?!WITH\\b)(\\w+))?)\\s+WITH\\s*\\(([^)]*)\\)", I
    )
    private val AGGREGATE = Regex("\\b(COUNT|MAX|MIN|SUM|AVG)\\s*\\(", I)
    private val DATEADD = Regex("\\bDATEADD\\s*\\(", I)

    private fun convert(sql: String): String {
        val literals = ArrayList<String>()
        var s = LITERAL.replace(sql) { m ->
            literals.add(if (m.value[0] == 'N') m.value.substring(1) else m.value)
            "\uE000${literals.size - 1}\uE001"
        }
        s = SIMPLE.fold(s) { acc, (re, to) -> re.replace(acc, to) }
        s = rewriteDateAdd(s)
        s = rewriteTop(s)
        s = rewriteLockHints(s)
        return MASK.replace(s) { literals[it.groupValues[1].toInt()] }
    }

    // ---------------------------------------------------------------- TOP

    private fun rewriteTop(src: String): String {
        var s = src
        while (true) {
            val m = TOP.find(s) ?: return s
            val n = m.groups[2]?.value ?: m.groups[3]!!.value
            val head = "SELECT " + (m.groups[1]?.value ?: "")
            val bodyStart = m.range.last + 1
            val end = endOfSelect(s, bodyStart)
            s = s.substring(0, m.range.first) + head + s.substring(bodyStart, end).trimEnd() + " LIMIT " + n + " " + s.substring(end)
        }
    }

    // ---------------------------------------------------------------- WITH (UPDLOCK ...)

    private fun rewriteLockHints(src: String): String {
        var s = src
        while (true) {
            val m = HINT.find(s) ?: return s
            val prefix = m.groups[1]!!.value
            val alias = m.groups[3]?.value ?: m.groups[2]!!.value.substringAfterLast('.')
            val hints = m.groups[4]!!.value.uppercase()
            val locks = "UPDLOCK" in hints || "XLOCK" in hints
            var rest = s.substring(m.range.last + 1)
            var head = s.substring(0, m.range.first) + prefix
            if (locks) {
                val selectStart = startOfSelect(head)
                val selectHead = head.substring(selectStart)
                if (!AGGREGATE.containsMatchIn(selectHead)) {
                    val fromPos = head.length
                    val end = endOfSelect(head + rest, fromPos)
                    val whole = head + rest
                    s = whole.substring(0, end).trimEnd() + " FOR UPDATE OF $alias " + whole.substring(end)
                    continue
                }
            }
            s = head + rest
        }
    }

    // ---------------------------------------------------------------- DATEADD

    private fun rewriteDateAdd(src: String): String {
        var s = src
        while (true) {
            val m = DATEADD.find(s) ?: return s
            val open = m.range.last
            val close = matchingParen(s, open)
            val args = splitTopLevel(s.substring(open + 1, close))
            require(args.size == 3) { "DATEADD cần 3 đối số: $src" }
            val unit = when (args[0].trim().lowercase()) {
                "day", "dd", "d" -> "day"
                "hour", "hh" -> "hour"
                "minute", "mi", "n" -> "minute"
                "second", "ss", "s" -> "second"
                "week", "wk", "ww" -> "week"
                "month", "mm", "m" -> "month"
                "year", "yy", "yyyy" -> "year"
                else -> error("Đơn vị DATEADD chưa hỗ trợ: ${args[0]}")
            }
            val repl = "((${rewriteDateAdd(args[2])}) + (${rewriteDateAdd(args[1])}) * interval '1 $unit')"
            s = s.substring(0, m.range.first) + repl + s.substring(close + 1)
        }
    }

    // ---------------------------------------------------------------- tiện ích

    /** Vị trí kết thúc của câu SELECT chứa vị trí [from]: dấu ')' đóng truy vấn con bao ngoài hoặc hết chuỗi. */
    private fun endOfSelect(s: String, from: Int): Int {
        var depth = 0
        for (i in from until s.length) {
            when (s[i]) {
                '(' -> depth++
                ')' -> if (depth == 0) return i else depth--
            }
        }
        return s.length
    }

    /** Vị trí bắt đầu của câu SELECT chứa phần cuối của [head]: sau dấu '(' chưa đóng gần nhất hoặc đầu chuỗi. */
    private fun startOfSelect(head: String): Int {
        var depth = 0
        for (i in head.length - 1 downTo 0) {
            when (head[i]) {
                ')' -> depth++
                '(' -> if (depth == 0) return i + 1 else depth--
            }
        }
        return 0
    }

    private fun matchingParen(s: String, open: Int): Int {
        var depth = 0
        for (i in open until s.length) {
            when (s[i]) {
                '(' -> depth++
                ')' -> { depth--; if (depth == 0) return i }
            }
        }
        error("Thiếu dấu ')' trong: $s")
    }

    private fun splitTopLevel(s: String): List<String> {
        val out = ArrayList<String>()
        var depth = 0
        var start = 0
        for (i in s.indices) {
            when (s[i]) {
                '(' -> depth++
                ')' -> depth--
                ',' -> if (depth == 0) { out.add(s.substring(start, i)); start = i + 1 }
            }
        }
        out.add(s.substring(start))
        return out
    }
}
