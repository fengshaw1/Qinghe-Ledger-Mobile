package cn.qinghe.ledger

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale

internal const val OUT = "expense"
internal const val IN = "income"
internal fun kindName(k: String) = when (k) { OUT -> "支出"; IN -> "收入"; else -> "结余" }
internal fun decimal(cents: Long) = BigDecimal.valueOf(cents, 2).toPlainString()
internal fun money(cents: Long, hidden: Boolean = false) =
    if (hidden) "••••" else String.format(Locale.US, "%,.2f", BigDecimal.valueOf(cents, 2))

internal fun calendarAmount(cents: Long, income: Boolean, hidden: Boolean): String {
    if (cents == 0L) return ""
    if (hidden) return "•"
    val (scale, unit) = when {
        cents >= 100_000_000_000_000 -> 14 to "万亿"
        cents >= 10_000_000_000 -> 10 to "亿"
        cents >= 1_000_000 -> 6 to "万"
        cents >= 100_000 -> 5 to "千"
        else -> 2 to ""
    }
    val value = BigDecimal.valueOf(cents, scale)
    val places = if (unit.isEmpty()) 2 else if (value < BigDecimal.TEN) 1 else 0
    return (if (income) "+" else "−") +
        value.setScale(places, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + unit
}

private const val MAX_AMOUNT_EXPRESSION = 40
private fun isAmountOperator(c: Char) = c == '+' || c == '−' || c == '-'
private fun isAmountOperator(s: String) = s == "+" || s == "−" || s == "-"
internal fun hasAmountOperator(s: String) = s.any(::isAmountOperator)

internal fun keypad(old: String, key: String): String {
    if (key == "清空") return ""
    if (key == "⌫") return old.dropLast(1)
    if (isAmountOperator(key)) {
        val op = if (key == "+") "+" else "−"
        if (old.isEmpty()) return old
        val last = old.last()
        return when {
            isAmountOperator(last) -> old.dropLast(1) + op
            last == '.' -> {
                val trimmed = old.dropLast(1)
                if (trimmed.isEmpty() || isAmountOperator(trimmed.last()) || trimmed.length >= MAX_AMOUNT_EXPRESSION) old
                else trimmed + op
            }
            old.length >= MAX_AMOUNT_EXPRESSION -> old
            else -> old + op
        }
    }
    val start = old.indexOfLast(::isAmountOperator) + 1
    val prefix = old.substring(0, start)
    val operand = old.substring(start)
    val next = when {
        key == "." -> if (operand.contains('.')) return old
            else if (operand.isEmpty()) "0." else operand + "."
        else -> (operand + key).replace(Regex("^0+(?=\\d)"), "")
    }
    if (prefix.length + next.length > MAX_AMOUNT_EXPRESSION ||
        !next.matches(Regex("[0-9]{1,10}(\\.[0-9]{0,2})?"))) return old
    return prefix + next
}

internal fun evaluateAmountCents(expression: String): Long? {
    if (expression.isEmpty()) return null
    var total = BigDecimal.ZERO
    var sign = 1
    var start = 0
    var i = 0
    fun operand(raw: String): BigDecimal? {
        val value = raw.removeSuffix(".")
        if (!value.matches(Regex("[0-9]{1,10}(\\.[0-9]{1,2})?"))) return null
        return BigDecimal(value)
    }
    while (i <= expression.length) {
        if (i == expression.length || isAmountOperator(expression[i])) {
            val number = operand(expression.substring(start, i)) ?: return null
            total = total.add(if (sign > 0) number else number.negate())
            if (i == expression.length) break
            sign = if (expression[i] == '+') 1 else -1
            start = i + 1
            if (start == expression.length) return null
        }
        i++
    }
    return runCatching { total.movePointRight(2).longValueExact() }.getOrNull()
}

internal data class Period(val start: LocalDate, val end: LocalDate = start) {
    val days get() = ChronoUnit.DAYS.between(start, end) + 1
    val isMonth get() = this == month(start)
    val isYear get() = this == year(start)
    val name get() = when {
        days == 1L -> start.toString()
        isMonth -> start.monthText()
        isYear -> "${start.year}年"
        else -> "$start 至 $end"
    }
    fun shift(n: Long): Period? {
        val p = when {
            isMonth -> month(start.plusMonths(n))
            isYear -> year(start.plusYears(n))
            else -> Period(start.plusDays(days * n), end.plusDays(days * n))
        }
        return p.takeIf { it.start.year >= 1 && it.end.year <= 9999 }
    }
}
internal fun LocalDate.monthText() = "${year}年${monthValue}月"
internal fun LocalDate.dayText() = "${monthValue}月${dayOfMonth}日"
internal fun month(d: LocalDate) = Period(d.withDayOfMonth(1), d.withDayOfMonth(d.lengthOfMonth()))
internal fun year(d: LocalDate) = Period(d.withDayOfYear(1), d.withDayOfYear(d.lengthOfYear()))
internal fun presets(today: LocalDate): Map<String, Period> {
    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    return linkedMapOf(
        "今天" to Period(today), "昨天" to Period(today.minusDays(1)), "本周" to Period(monday, monday.plusDays(6)),
        "本月" to month(today), "上月" to month(today.minusMonths(1)), "今年" to year(today),
        "近 7 天" to Period(today.minusDays(6), today), "近 30 天" to Period(today.minusDays(29), today),
        "近一年" to Period(today.minusYears(1).plusDays(1), today)
    )
}

internal data class Filter(
    val start: LocalDate? = null, val end: LocalDate? = null, val kind: String = "",
    val category: String = "", val tag: String = "", val q: String = "", val photo: String = ""
) {
    fun range(p: Period?) = copy(start = p?.start, end = p?.end)
    fun params(offset: Int = 0): JSONObject = Ledger.obj(
        "start", start?.toString() ?: "0001-01-01", "end", end?.toString() ?: "9999-12-31",
        "kind", kind, "category", category, "tag", tag, "q", q, "photo", photo, "offset", offset
    )
}
internal data class Label(val id: String, val name: String, val emoji: String, val kind: String, val old: Boolean) {
    val title get() = if (kind != "" && name == "其他") kindName(kind) + name else name
    val display get() = "$emoji $title".trim()
    fun filterText(type: String) = if (type.isEmpty()) "${kindName(kind)} · $emoji $name" else display
}
internal data class Meta(
    val categories: Map<String, Label> = emptyMap(), val tags: Map<String, Label> = emptyMap(),
    val count: Long = 0, val last: Long = 0, val range: Period? = null
) {
    fun choices(kind: String, keep: String = "") = categories.values.filter { it.kind == kind && (!it.old || it.id == keep) }
}

internal data class Draft(
    val day: LocalDate, val kind: String, val category: String, val amount: String = "",
    val note: String = "", val tags: List<String> = emptyList(), val photos: List<String> = emptyList(),
    val id: String = "", val draftId: String = if (id.isEmpty()) Ledger.id() else "",
    val revision: Long = 0
) {
    fun json(): JSONObject = Ledger.obj("id", id, "draftId", draftId, "updated_at", revision,
        "kind", kind, "category", category, "day", day.toString(),
        "note", note, "amount", amount, "tags", JSONArray(tags), "photos", JSONArray(photos))
    companion object {
        fun read(o: JSONObject) = Draft(
            LocalDate.parse(o.getString("day")), o.getString("kind"), o.getString("category"),
            if (o.has("amount")) o.getString("amount") else decimal(o.getLong("cents")),
            o.getString("note"), o.getJSONArray("tags").strings(), o.getJSONArray("photos").strings(), o.optString("id"),
            o.optString("draftId").ifEmpty { if (o.optString("id").isEmpty()) Ledger.id() else "" }, o.optLong("updated_at")
        )
    }
}
// A new draft owns its future primary key, so a crash after commit cannot resurrect it.
internal fun Ledger.pendingDraft(saved: String, meta: Meta): Draft? {
    if (saved.isBlank()) return null
    val d = runCatching { Draft.read(JSONObject(saved)) }.getOrNull() ?: return null
    val row = one("SELECT updated_at,deleted_at FROM bills WHERE id=?", d.id.ifEmpty { d.draftId })
    if (d.id.isEmpty() && row != null) return null
    if (d.id.isNotEmpty() && (row == null || !row.isNull("deleted_at") || row.optLong("updated_at") != d.revision)) return null
    val choices = meta.choices(d.kind, d.category)
    return d.copy(category = choices.firstOrNull { it.id == d.category }?.id ?: choices.firstOrNull()?.id ?: return null,
        tags = d.tags.filter { it in meta.tags })
}

internal data class Totals(val expense: Long = 0, val income: Long = 0, val n: Int = 0, val expenses: Int = 0) {
    operator fun plus(b: Totals) = Totals(Math.addExact(expense, b.expense), Math.addExact(income, b.income),
        n + b.n, expenses + b.expenses)
    operator fun get(k: String) = when (k) { OUT -> expense; IN -> income; else -> income - expense }
}
internal data class Page(
    val query: Filter, val rows: List<Draft>, val days: Map<LocalDate, Totals>,
    val total: Totals, val count: Int
)
internal data class Stats(
    val total: Totals, val days: Map<LocalDate, Totals>,
    val categories: Map<String, Totals>, val tags: Map<String, Totals>
)
internal data class Bucket(val period: Period, val total: Totals)

// At most 45 columns even for a multi-decade range. Empty intervals are real zeroes.
internal fun buckets(range: Period, rows: Map<LocalDate, Totals>): List<Bucket> {
    val step = when { range.days <= 45 -> 1; range.days <= 124 -> 7; else -> 0 }
    val first = YearMonth.from(range.start)
    val months = ChronoUnit.MONTHS.between(first, YearMonth.from(range.end)) + 1
    val width = (months + 35) / 36
    val count = if (step > 0) (range.days + step - 1) / step else (months + width - 1) / width
    fun at(i: Int) = if (step > 0) range.start.plusDays(i.toLong() * step) else first.plusMonths(i * width).atDay(1)
    val sums = Array(count.toInt()) { Totals() }
    rows.forEach { (d, t) ->
        val i = if (step > 0) ChronoUnit.DAYS.between(range.start, d) / step
            else ChronoUnit.MONTHS.between(first, YearMonth.from(d)) / width
        sums[i.toInt()] += t
    }
    return sums.mapIndexed { i, t -> Bucket(Period(maxOf(range.start, at(i)), minOf(range.end, at(i+1).minusDays(1))), t) }
}

internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }
private fun JSONArray.strings() = List(length()) { getString(it) }
private fun JSONObject.totals() = Totals(getLong("expense"), getLong("income"), getInt("n"), optInt("expenseCount"))
private fun JSONObject.days(key: String) = getJSONArray(key).objects().associate { LocalDate.parse(it.getString("day")) to it.totals() }
internal fun JSONObject.metaData(): Meta {
    fun labels(k: String) = getJSONArray(k).objects().map {
        Label(it.getString("id"), it.getString("name"), it.optString("emoji"), it.optString("kind"), it.optInt("historical") != 0)
    }.associateBy(Label::id)
    val r = getJSONObject("range")
    return Meta(labels("categories"), labels("tags"), getLong("count"), getLong("last"),
        if (r.isNull("start")) null else Period(LocalDate.parse(r.getString("start")), LocalDate.parse(r.getString("end"))))
}
internal fun JSONObject.rows() = getJSONArray("rows").objects().map(Draft::read)
internal fun Ledger.page(query: Filter, calendar: LocalDate?): Page {
    val result = list(query.params())
    val days = result.days("days")
    val total = days.values.fold(Totals(), Totals::plus)
    if (calendar == null) return Page(query, result.rows(), days, total, total.n)
    val one = Filter().range(Period(calendar))
    val n = days[calendar]?.n ?: 0
    return Page(one, if (n == 0) emptyList() else list(one.params()).rows(), days, total, n)
}
internal fun Ledger.summary(range: Period): Stats {
    val result = stats(Filter().range(range).params())
    fun byId(k: String) = result.getJSONArray(k).objects().associate { it.getString("id") to it.totals() }
    return Stats(result.getJSONObject("overall").totals(), result.days("daily"), byId("categories"), byId("tags"))
}
