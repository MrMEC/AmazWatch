package dev.faceforge.core

import java.time.LocalDate
import java.time.temporal.IsoFields
import kotlin.math.abs

/**
 * How a date is written, such as "EEEE, MMMM d" for "Monday, October 17". The letters are those of Java's own patterns:
 * EEEE and EEE for the weekday, MMMM and MMM for the month, d and dd for the day, yyyy for the year. A "^" in front stands for capitals.
 */
class DatePattern(val text: String) {
    /** One part of the date, along with what stands behind it. */
    class Part(val token: String, val behind: String, private val capitals: Boolean) {
        /** Everything it can say, in the order of [index]. */
        val words: List<String> = when (token) {
            "EEEE" -> WEEKDAYS
            "EEE" -> WEEKDAYS.map { it.take(3) }
            "MMMM" -> MONTHS
            "MMM" -> MONTHS.map { it.take(3) }
            "yyyy" -> (FIRST_YEAR..LAST_YEAR).map { "$it" }
            else -> (1..31).map { if (token == "dd") "$it".padStart(2, '0') else "$it" }
        }.map { (if (capitals) it.uppercase() else it) + behind }

        fun index(date: LocalDate): Int = when (token[0]) {
            'E' -> date.dayOfWeek.value - 1
            'M' -> date.monthValue - 1
            'y' -> date.year.coerceIn(FIRST_YEAR, LAST_YEAR) - FIRST_YEAR
            else -> date.dayOfMonth - 1
        }
    }

    val capitals: Boolean = text.startsWith("^")
    val parts: List<Part> = PARTS.findAll(text.removePrefix("^")).map { Part(it.groupValues[1], it.groupValues[2], capitals) }.toList()

    fun write(date: LocalDate): String = parts.joinToString("") { it.words[it.index(date)] }
    fun inCapitals(on: Boolean) = DatePattern((if (on) "^" else "") + text.removePrefix("^"))

    /** What a picture says, and the date itself as far as it is known. */
    class Read(val pattern: DatePattern, val weekday: Int?, val month: Int?, val day: Int?, val year: Int?) {
        /** Written in small letters, in full or with a comma. "FRI 25 DEC" in three places is something else. */
        val isWritten: Boolean get() = !pattern.capitals || pattern.parts.any { it.token.length == 4 || ',' in it.behind }

        /** The weeks that this date can be in: those that start on a Sunday, and those that start on a Monday. */
        fun weeks(): Pair<Set<Int>, Set<Int>> {
            if (month == null || day == null) return emptySet<Int>() to emptySet()
            val years = if (year != null) year..year else 2012..2040
            val dates = years.filter { java.time.YearMonth.of(it, month).isValidDay(day) }.map { LocalDate.of(it, month, day) }.filter { weekday == null || it.dayOfWeek.value == weekday }
            // Without a weekday or a year it can be any of several, which proves little.
            if (weekday == null && year == null) return emptySet<Int>() to emptySet()
            return dates.map { week(it, true) }.toSet() to dates.map { week(it, false) }.toSet()
        }
    }

    companion object {
        const val DEFAULT = "EEEE, MMMM d"
        val CHOICES = listOf(DEFAULT, "EEE, MMM d", "EEEE d MMMM", "EEE d MMM", "MMMM d", "d MMMM", "MMM d", "MMMM d, yyyy", "EEEE", "MMMM")
        const val FIRST_YEAR = 2024
        const val LAST_YEAR = 2050
        private val PARTS = Regex("(E+|M+|d+|y+)([^EMdy]*)")
        private val WEEKDAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        private val TOKENS = Regex("""\p{L}+|\d+|[^\p{L}\d]+""")

        /** The number of the week. Weeks from Sunday start counting on January 1, the others on the first Thursday of the year. */
        fun week(date: LocalDate, fromSunday: Boolean): Int =
            if (fromSunday) (date.dayOfYear - 1 + date.withDayOfYear(1).dayOfWeek.value % 7) / 7 + 1 else date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)

        /** Null when [line] says anything other than a date with at least a weekday or a month in it. */
        fun read(line: String): Read? {
            val text = line.trim(' ', '.', ',', '|', '-', '•', '·', '/')
            var weekday: Int? = null; var month: Int? = null; var day: Int? = null; var year: Int? = null
            var fullMay = false
            val out = StringBuilder()
            val tokens = TOKENS.findAll(text).map { it.value }.toList()
            for (token in tokens) {
                val number = token.toIntOrNull()
                when {
                    number != null && token.length <= 2 && number in 1..31 && day == null -> { day = number; out.append(if (token.startsWith("0")) "dd" else "d") }
                    number != null && token.length == 4 && number in 2000..2099 && year == null -> { year = number; out.append("yyyy") }
                    number != null -> return null
                    token[0].isLetter() -> {
                        val (name, full) = named(token, WEEKDAYS) ?: (null to false)
                        val (other, whole) = if (name == null) named(token, MONTHS) ?: return null else null to false
                        if (name != null) {
                            if (weekday != null) return null
                            weekday = name + 1; out.append(if (full) "EEEE" else "EEE")
                        } else {
                            if (month != null) return null
                            month = other!! + 1; out.append(if (whole) "MMMM" else "MMM")
                            fullMay = month == 5
                        }
                    }
                    token.length > 4 || token.any { it !in " .,/|-–•·" } -> return null
                    // An abbreviation has its point, but nothing else does.
                    else -> out.append(token.replace(Regex(" +"), " "))
                }
            }
            if (weekday == null && month == null) return null
            // "May" is short and long at once. It is as long as the weekday.
            var pattern = out.toString()
            if (fullMay && Regex("(?<!E)EEE(?!E)").containsMatchIn(pattern)) pattern = pattern.replace("MMMM", "MMM")
            val letters = text.filter { it.isLetter() }
            // Parts without a space between them, as text recognition returns them.
            pattern = pattern.replace(Regex("(?<=[EMdy,.])(?=(?:EEE|MMM|d|yyyy))(?<!E(?=E))(?<!M(?=M))(?<!d(?=d))(?<!y(?=y))"), " ")
            return Read(DatePattern((if (letters.all { it.isUpperCase() }) "^" else "") + pattern), weekday, month, day, year)
        }

        /** Its place in [names], and whether it is written in full. A long name may have a letter wrong. */
        private fun named(token: String, names: List<String>): Pair<Int, Boolean>? {
            val word = token.lowercase()
            names.indexOfFirst { it.lowercase() == word }.takeIf { it >= 0 }?.let { return it to true }
            names.indexOfFirst { word.length in 3..5 && word.length < it.length && it.lowercase().startsWith(word) }.takeIf { it >= 0 }?.let { return it to false }
            return names.indices.filter { names[it].length >= 6 && apart(names[it].lowercase(), word) <= names[it].length / 3 }.minByOrNull { apart(names[it].lowercase(), word) }?.let { it to true }
        }

        private fun apart(a: String, b: String): Int {
            if (abs(a.length - b.length) > 2) return 9
            var row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val next = IntArray(b.length + 1)
                next[0] = i + 1
                for (j in b.indices) next[j + 1] = minOf(next[j] + 1, row[j + 1] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
                row = next
            }
            return row[b.length]
        }
    }
}
