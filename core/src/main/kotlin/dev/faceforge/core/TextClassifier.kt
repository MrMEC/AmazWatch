package dev.faceforge.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One line of recognised text. [words] holds the exact place of each word when the reader knows it. */
data class TextHit(
    val text: String, val box: Box, val words: List<TextHit> = emptyList(),
    /** Found by [ShapeReader], so [box] is exact. */
    val byShape: Boolean = false,
    /** Text recognition saw something here too. */
    val alsoRead: Boolean = false,
    /** Those of a time such as 10:09:30. */
    val isSeconds: Boolean = false,
) {
    companion object {
        private val PERCENT = Regex("""(\d{1,3}?)\s?[oO0]\s?/\s?[oO0]""")
        private val DEGREES = Regex("""(-?\d{1,3})\s?[oO]\s?([CcFf])""")

        /** Signs in wide fonts come out as letters: 9o/o for 9%, 84oF for 84°F. */
        fun signs(text: String): String = PERCENT.replace(DEGREES.replace(HOT.replace(text) { it.groupValues[1] + "°" + it.groupValues[2] }) { it.groupValues[1] + "°" + it.groupValues[2].uppercase() }) { it.groupValues[1] + "%" }

        /** It is never 846 degrees: the last digit is the degree sign. */
        private val HOT = Regex("""\b([2-9]\d)[06]([CF])\b""")

        private val DASHES = setOf("-", "–", "—", "_", "~")

        /** Readers run separate values on one line together, such as "60" and "49%" into "6049%". Splits [letters] at the wide gaps. */
        fun words(letters: List<TextHit>): List<TextHit> {
            val height = letters.maxOf { it.box.h }
            val groups = mutableListOf(mutableListOf<TextHit>())
            // A dash beside a value, as in "WED - 28 - FEB", is decoration. In "-5" it stands right before the digit.
            val row = letters.sortedBy { it.box.x }
            val text = row.filterIndexed { i, dash ->
                val next = row.getOrNull(i + 1)
                dash.text !in DASHES || next != null && next.text.first().isDigit() && next.box.x - dash.box.x - dash.box.w < height * 0.25 && (i == 0 || dash.box.x - row[i - 1].box.x - row[i - 1].box.w > height * 0.25)
            }
            for (letter in text) {
                val last = groups.last().lastOrNull()?.box
                val gap = if (last == null) 0 else letter.box.x - last.x - last.w
                // "60" and a small "BPM" stand closer together than two values.
                val unit = groups.last().lastOrNull()?.text?.last()?.isDigit() == true && letter.text.first().isLetter() &&
                    (gap > height * 0.2 || letter.box.h < height * 0.75)
                if (gap > height * 0.6 || unit) groups += mutableListOf<TextHit>()
                groups.last() += letter
            }
            return groups.filter { it.isNotEmpty() }.map { group ->
                val x = group.minOf { it.box.x }
                val y = group.minOf { it.box.y }
                val box = Box(x, y, group.maxOf { it.box.x + it.box.w } - x, group.maxOf { it.box.y + it.box.h } - y)
                TextHit(group.joinToString("") { it.text }, box)
            }
        }
    }
}

/** Decides what a piece of recognised text means on a watch face. */
object TextClassifier {
    private val WEEKDAYS = setOf(
        "MON", "TUE", "TUES", "WED", "THU", "THUR", "THURS", "FRI", "SAT", "SUN",
        "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY",
    )
    private val MONTHS = setOf(
        "JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "SEPT", "OCT", "NOV", "DEC",
        "JANUARY", "FEBRUARY", "MARCH", "APRIL", "JUNE", "JULY", "AUGUST", "SEPTEMBER", "OCTOBER", "NOVEMBER", "DECEMBER",
    )
    private val TIME = Regex("""(\d{1,2})\s?[:.;·]\s?(\d{2})""")
    private val LOOKALIKES = mapOf('O' to '0', 'Q' to '0', 'D' to '0', 'I' to '1', 'L' to '1', '|' to '1', 'Z' to '2', 'S' to '5', 'G' to '6', 'B' to '8')

    /** Words that change with the time, not captions. */
    val VALUES: Set<String> = WEEKDAYS + MONTHS + listOf("AM", "PM")

    /** Every word that means something on a face. */
    val WORDS: Set<String> by lazy { (WEEKDAYS + MONTHS + LABELS.keys + City.byName.keys + listOf("AM", "PM", "SUNRISE", "SUNSET")).filter { w -> w.all { it in 'A'..'Z' } }.toSet() }

    data class Guess(val kind: ComplicationKind?, val box: Box, val confidence: Float, val text: String = "", /** The box needs no correction. */ val exact: Boolean = false, val zone: String? = null,
        /** The icon that says what it is. */
        val icon: IconFinder.Icon? = null,
        /** For a temperature: the picture has a C or F behind the degree sign. */
        val letter: Boolean = false,
        /** For a date, as in [DatePattern]. */
        val pattern: String = DatePattern.DEFAULT,
        /** For the number of the week. Null when either way of counting would do. */
        val fromSunday: Boolean? = null,
    ) {
        /** The text for this, with everything but its place and look. */
        fun fill(text: TextElement): TextElement = text.copy(
            zone = zone, unitLetter = letter, pattern = pattern, weekFromSunday = fromSunday ?: text.weekFromSunday,
            percent = kind != ComplicationKind.BATTERY || icon == null || '%' in this.text,
            // A longer value must not grow over its icon.
            align = if (icon?.aside != true) text.align else if (icon.box.x > box.x) Align.RIGHT else Align.LEFT,
        )
    }

    /** Numbers that leave no doubt about what they are, wherever they stand: by their sign, their caption, their icon or their size. */
    fun numbers(hits: List<TextHit>, icon: (Box) -> IconFinder.Icon?): List<Guess> {
        val parts = hits.flatMap { hit -> hit.words.ifEmpty { listOf(hit) } }.flatMap { words(it.text.trim().uppercase(), it.box) }
        val labels = parts.mapNotNull { (word, box) -> LABELS[word.trim(':', '.')]?.let { it to box } }
        return (parts + hits.map { it.text.trim().uppercase() to it.box }).filter { (word, _) -> word.any { it.isDigit() } && !isTime(word) }.mapNotNull { (word, box) ->
            unit(word)?.let { (kind, digits) -> return@mapNotNull Guess(kind, box, 0.85f, digits + if (kind == ComplicationKind.BATTERY) "%" else "°", letter = LETTER.containsMatchIn(word)) }
            if (word.any { !it.isDigit() && it !in ",." }) return@mapNotNull null
            labelled(box, word, labels)?.let { return@mapNotNull Guess(it, box, 0.85f, word) }
            val own = if (word.length > 1) icon(box) else null
            own?.let { shown(it.kind, word) }?.let { return@mapNotNull Guess(it, box, 0.8f, word, icon = own) }
            Guess(ComplicationKind.STEPS, box, 0.75f, word).takeIf { word.replace(",", "").toIntOrNull() in 1000..99999 }
        }
    }

    /** [found] is the clock as seen by [ClockFinder], which counts even when nobody could read its digits. */
    fun classify(read: List<TextHit>, spec: DeviceSpec, found: ClockFinder.Found? = null, /** The icon beside a value. */ icon: (Box) -> IconFinder.Icon? = { null }): List<Guess> {
        val guesses = mutableListOf<Guess>()
        val whole = read.flatMap { it.withoutSeconds(found) }
        // Behind a second colon stand the seconds, whatever else the number could be.
        val seconds = found?.seconds?.let { at -> Guess(ComplicationKind.SECONDS, at, 0.95f, whole.firstOrNull { at.holds(it.box) }?.text.orEmpty(), exact = true) }
            ?: whole.firstOrNull { it.isSeconds }?.let { Guess(ComplicationKind.SECONDS, it.box, 0.9f, it.text) }
        val hits = if (seconds == null) whole else whole.filter { !seconds.box.holds(it.box) }
        if (seconds != null) guesses += seconds
        val parts = hits.flatMap { hit -> hit.words.ifEmpty { listOf(hit) } }.flatMap { words(it.text.trim().uppercase(), it.box) }
        val labels = parts.mapNotNull { (word, box) -> LABELS[word.trim(':', '.')]?.let { it to box } }
        val date = date(hits)
        val split = if (found == null || found.confidence < 0.6f) split(hits, spec)?.takeIf { (hours, minutes) -> found == null || !found.box.holds(hours.box) || !found.box.holds(minutes.box) } else null
        val clockBox = split?.let { (hours, minutes) -> around(hours.box, minutes.box) } ?: found?.box ?: hits.filter { isTime(it.text.trim().uppercase()) }.maxByOrNull { it.box.h }?.box
        val numerals = hits.filter { isDialNumeral(it.text.trim(), it.box, spec) }.distinctBy { it.text.trim() }.size
        for (hit in hits) {
            val text = hit.text.trim().uppercase()
            if (split != null && (split.first.box.holds(hit.box) || split.second.box.holds(hit.box))) continue
            if (isTime(text)) { guesses += Guess(null, hit.box, 0.95f, clean(text), hit.byShape); continue }
            // A minute track has many numbers. One on its own is a value.
            val mark = if (text.all { it.isDigit() || it in ",.% " } && text.any { it.isDigit() }) icon(hit.box) else null
            if (mark == null && isDialNumeral(text, hit.box, spec) && (numerals > 2 || text.toInt() <= 12) && labelled(hit.box, text, labels) == null) continue
            // The reader often breaks up a percent or degree sign.
            val whole = unit(text)
            if (whole != null) { if (mark?.kind != IconKind.PHONE) guesses += Guess(whole.first, hit.box, 0.85f, whole.second, letter = LETTER.containsMatchIn(text)); continue }
            guesses += hit.words.ifEmpty { listOf(hit) }.flatMap { words(it.text.trim().uppercase(), it.box) }.mapNotNull { (word, box) ->
                if (isTime(word)) return@mapNotNull Guess(null, box, 0.9f, clean(word), hit.byShape)
                unit(word)?.let { (kind, digits) -> return@mapNotNull Guess(kind, box, 0.85f, digits, letter = LETTER.containsMatchIn(word)) }
                labelled(box, word, labels)?.let { return@mapNotNull Guess(it, box, 0.8f, word, hit.byShape) }
                val own = if (word.any { it.isDigit() }) mark ?: icon(box) else null
                if (own != null) when (val kind = shown(own.kind, word)) {
                    null -> if (own.kind == IconKind.PHONE) return@mapNotNull null // the watch does not know the phone's battery
                    // Specks can pass for tiny digits and icons. Those need text recognition to agree.
                    else -> return@mapNotNull Guess(kind, box, if (word.length == 1 || box.h < 16) 0.7f else 0.8f, word, hit.byShape, icon = own)
                }
                if (isSeconds(word, box, clockBox)) return@mapNotNull Guess(ComplicationKind.SECONDS, box, 0.8f, word, hit.byShape)
                if (isDialNumeral(word, box, spec) && word.toInt() <= 12) return@mapNotNull null // read together with something beside it
                if (word.length == 1) return@mapNotNull null // a lone digit without a caption can be anything
                kindOf(word)?.let { (kind, confidence) -> Guess(kind, box, confidence, word, hit.byShape) }
            }
        }
        for ((i, guess) in guesses.withIndex()) if (guess.kind == ComplicationKind.TEMPERATURE) {
            highOrLow(guess.box, labels)?.let { guesses[i] = guess.copy(kind = it) }
        }
        // Everything on the line of a written date is part of it.
        val dayLine = guesses.filter { it.kind == ComplicationKind.WEEKDAY || it.kind == ComplicationKind.MONTH }
        for ((i, guess) in guesses.withIndex()) {
            if ((guess.kind == ComplicationKind.SECONDS && labelled(guess.box, guess.text, labels) != ComplicationKind.SECONDS || guess.icon?.aside == false) && guess.text.toIntOrNull() in 1..31 && dayLine.any { abs(it.box.centerY - guess.box.centerY) <= it.box.h / 2 }) guesses[i] = guess.copy(kind = ComplicationKind.DAY, icon = null)
        }
        if (date != null && date.first.isWritten) {
            guesses.removeAll { it.kind != null && date.second.holds(it.box) }
            guesses += Guess(ComplicationKind.DATE, date.second, 0.95f, date.third, pattern = date.first.pattern.text)
        }
        // The date tells the number of the week, so a number that is just that is no accident.
        val (sundays, mondays) = date?.first?.weeks() ?: (emptySet<Int>() to emptySet())
        for ((i, guess) in guesses.withIndex()) {
            val number = guess.text.toIntOrNull() ?: continue
            if (guess.kind == null || guess.confidence > 0.6f && guess.icon?.kind != IconKind.CALENDAR || date?.second?.holds(guess.box) == true) continue
            if (number in sundays || number in mondays) guesses[i] = guess.copy(kind = ComplicationKind.WEEK, confidence = 0.8f, fromSunday = if (number in sundays && number in mondays) null else number in sundays)
        }
        // A number on the line of the weekday or month is the day.
        val words = guesses.filter { it.kind == ComplicationKind.WEEKDAY || it.kind == ComplicationKind.MONTH }
        for ((i, guess) in guesses.withIndex()) {
            if (guess.kind == ComplicationKind.DAY && guess.box.h < 2 * (words.maxOfOrNull { it.box.h } ?: 0) && words.any { abs(it.box.centerY - guess.box.centerY) <= it.box.h / 2 }) guesses[i] = guess.copy(confidence = 0.8f)
        }
        // So is one right below or above it, as on a leaf of a calendar.
        for ((i, guess) in guesses.withIndex()) {
            if (guess.kind == ComplicationKind.DAY && words.any { abs(it.box.centerX - guess.box.centerX) <= max(it.box.w, guess.box.w) / 4 && max(it.box.y - guess.box.y - guess.box.h, guess.box.y - it.box.y - it.box.h) <= max(it.box.h, guess.box.h) }) guesses[i] = guess.copy(confidence = max(0.8f, guess.confidence))
        }
        // A number that takes the place of an hour on a dial with numerals, most often that of the 3, is the day.
        if (clockBox == null && numerals >= 2) for ((i, guess) in guesses.withIndex()) {
            if (guess.kind == ComplicationKind.DAY && inPlaceOfHour(guess.text, guess.box, spec)) guesses[i] = guess.copy(confidence = 0.8f)
        }
        if (split != null && guesses.none { it.kind == ComplicationKind.SECONDS }) {
            // Beside hours and minutes that stand apart, a small number without any sign of its own counts the seconds.
            val at = guesses.indices.filter { i -> guesses[i].let { it.kind == ComplicationKind.DAY && it.confidence < 0.6f || it.kind == ComplicationKind.HEART_RATE && it.confidence < 0.5f } && isSecondsNear(guesses[i].text, guesses[i].box, split) }
                .minByOrNull { apart(guesses[it].box, split.second.box) }
            if (at != null) guesses[at] = guesses[at].copy(kind = ComplicationKind.SECONDS, confidence = 0.8f)
            // Numbers from 32 to 39 mean nothing else, and those on the edge of the dial were left out as its numerals.
            else if (numerals <= 2) hits.firstOrNull { hit -> isSecondsNear(hit.text.trim(), hit.box, split) && guesses.none { it.box.holds(hit.box) } && !split.first.box.holds(hit.box) && !split.second.box.holds(hit.box) }
                ?.let { guesses += Guess(ComplicationKind.SECONDS, it.box, 0.8f, it.text.trim(), it.byShape) }
        }
        // What only the shapes suggest needs a second sign: a caption, or the weekday or month beside it.
        val doubtful = hits.filter { it.byShape && !it.alsoRead }.map { it.box }
        guesses.removeAll { it.kind != null && it.confidence < 0.75f && it.box in doubtful }
        // Keep the tallest clock and the most confident guess for each complication.
        val clock = if (split != null) null else clock(guesses.filter { it.kind == null }.maxByOrNull { it.box.h }, found)
        // Digits of the clock itself are not a day or a heart rate.
        val others = times(guesses.filter { it.kind == null }, clock, parts)
        // Without a clock on the face, "AM" can be anything.
        val rest = (guesses.filter { clock != null || split != null || it.kind != ComplicationKind.AM_PM } + others).filter { it.kind != null && (clock == null || it.kind == ComplicationKind.AM_PM || !clock.box.holds(it.box)) }.groupBy { it.kind }.values.map { g -> g.maxBy { it.confidence } }
        // The same text can be read twice, with and without its sign.
        val kept = rest.sortedByDescending { it.confidence }.fold(emptyList<Guess>()) { kept, guess ->
            if (kept.any { it.box.holds(guess.box) || guess.box.holds(it.box) }) kept else kept + guess
        }
        val halves = split?.let { (hours, minutes) -> listOf(ComplicationKind.HOUR to hours, ComplicationKind.MINUTE to minutes) }.orEmpty().map { (kind, half) -> Guess(kind, half.box, 0.95f, half.text.trim(), half.byShape) }
        return listOfNotNull(clock) + halves + kept
    }

    /** Hours and minutes above or beside each other as two large numbers, often in another size or colour. */
    private fun split(hits: List<TextHit>, spec: DeviceSpec): Pair<TextHit, TextHit>? {
        val large = hits.flatMap { hit -> hit.words.ifEmpty { listOf(hit) }.map { it.copy(byShape = hit.byShape) } }
            .filter { hit -> hit.text.trim().let { it.length == 2 && it.all(Char::isDigit) } && hit.box.h >= spec.screenSize * 0.11 }
        // A time on one line is larger than any number around it.
        val line = hits.filter { isTime(it.text.trim().uppercase()) }.maxOfOrNull { it.box.h } ?: 0
        return large.flatMap { a -> large.map { b -> a to b } }.filter { (hours, minutes) ->
            val a = hours.box
            val b = minutes.box
            if (hours === minutes || hours.text.trim().toInt() > 24 || minutes.text.trim().toInt() > 59 || max(a.h, b.h) > min(a.h, b.h) * 5 / 2 || line > max(a.h, b.h)) return@filter false
            val below = b.y - a.y - a.h
            val aside = b.x - a.x - a.w
            val near = max(a.h, b.h) * 3 / 5
            below in -a.h / 8..near && abs(a.centerX - b.centerX) < max(a.w, b.w) * 3 / 4 ||
                aside in -a.h / 8..near && min(a.y + a.h, b.y + b.h) - max(a.y, b.y) > min(a.h, b.h) / 2
        }.maxByOrNull { (hours, minutes) -> hours.box.h + minutes.box.h }
    }

    private val LONG_TIME = Regex("""(\d{1,2}[:.;·]\d{2})\s?[:.;·]\s?([0-5]\d)""")

    /** 10:09:30 as the time and its seconds. Text recognition gives one box for all of it, so without [found] the two are shared out by their length. */
    private fun TextHit.withoutSeconds(found: ClockFinder.Found?): List<TextHit> {
        val (time, seconds) = LONG_TIME.matchEntire(text.trim())?.destructured
            ?: return listOf(if (words.none { LONG_TIME.matches(it.text.trim()) }) this else copy(words = words.flatMap { it.withoutSeconds(found) }))
        if (!isTime(time)) return listOf(this)
        found?.seconds?.takeIf { box.holds(it) }?.let { return listOf(TextHit(time, found.box), TextHit(seconds, it)) }
        val digit = box.w / (time.length + 2.0)
        val start = (digit * 2).toInt()
        return listOf(TextHit(time, box.copy(w = (box.w - digit * 2.4).toInt())), TextHit(seconds, box.copy(x = box.x + box.w - start, w = start), isSeconds = true))
    }

    /**
     * Adds what a second look saw where hands were wiped out, see [Inpainter.withoutHands]. Elsewhere the first look counts,
     * because wiping can also harm a letter.
     */
    fun <T> merged(first: List<T>, second: List<T>, hands: AnalogHands, spec: DeviceSpec, kind: (T) -> ComplicationKind?, box: (T) -> Box, confidence: (T) -> Float): List<T> {
        val mask = Mask(spec.screenSize, spec.screenSize).also { m -> hands.all.filter { it.cut == null }.forEach { m.addHand(hands.centerX, hands.centerY, it, grow = 2) } }
        fun crossed(b: Box) = (b.y until b.y + b.h).any { y -> (b.x until b.x + b.w).any { mask[it, y] } }
        fun meet(a: Box, b: Box) = a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h
        val better = second.filter { new ->
            kind(new) != null && confidence(new) >= 0.75f && crossed(box(new)) &&
                first.none { old -> if (kind(old) == kind(new)) confidence(old) >= confidence(new) else meet(box(old), box(new)) && confidence(old) >= 0.75f }
        }
        return first.filter { old -> better.none { kind(it) == kind(old) || meet(box(it), box(old)) } } + better
    }

    private fun around(a: Box, b: Box): Box {
        val x = min(a.x, b.x)
        val y = min(a.y, b.y)
        return Box(x, y, max(a.x + a.w, b.x + b.w) - x, max(a.y + a.h, b.y + b.h) - y)
    }

    private fun apart(a: Box, b: Box) = max(0, max(b.x - a.x - a.w, a.x - b.x - b.w)) + max(0, max(b.y - a.y - a.h, a.y - b.y - b.h))

    private fun isSecondsNear(word: String, box: Box, clock: Pair<TextHit, TextHit>): Boolean {
        val half = clock.second.box
        return word.length == 2 && word.all { it.isDigit() } && word.toInt() < 60 && box.h < half.h * 3 / 4 && min(apart(box, half), apart(box, clock.first.box)) < half.h * 3 / 5
    }

    /** Whether the caption beside a temperature says that it is the highest or the lowest of the day. */
    private fun highOrLow(box: Box, labels: List<Pair<ComplicationKind, Box>>): ComplicationKind? =
        labels.filter { it.first == ComplicationKind.HIGH || it.first == ComplicationKind.LOW }.mapNotNull { (kind, at) -> near(box, at)?.let { kind to it } }.minByOrNull { it.second }?.first

    private val LETTER = Regex("""[°º˚]\s?[CF]""")

    /** The line that reads as a date, its place and its words. */
    private fun date(hits: List<TextHit>): Triple<DatePattern.Read, Box, String>? {
        val pieces = hits.flatMap { hit -> hit.words.ifEmpty { listOf(hit) } }
        // Whole lines as they were read, and what stands beside each other but was read in pieces.
        val rows = pieces.map { first ->
            pieces.filter { abs(it.box.centerY - first.box.centerY) <= first.box.h / 3 && it.box.h in first.box.h * 6 / 10..first.box.h * 17 / 10 }.sortedBy { it.box.x }
                .fold(emptyList<TextHit>()) { row, next -> if (row.isEmpty() || next.box.x >= row.last().box.x + row.last().box.w - 2 && next.box.x - row.last().box.x - row.last().box.w < first.box.h * 3 / 2) row + next else row }
        }.filter { it.size > 1 }.map { row ->
            val x = row.minOf { it.box.x }; val y = row.minOf { it.box.y }
            TextHit(row.joinToString(" ") { it.text }, Box(x, y, row.maxOf { it.box.x + it.box.w } - x, row.maxOf { it.box.y + it.box.h } - y))
        }
        return (hits + rows).mapNotNull { line -> DatePattern.read(line.text)?.let { Triple(it, line.box, line.text.trim()) } }
            .maxWithOrNull(compareBy({ it.first.pattern.parts.size }, { if (it.first.isWritten) 1 else 0 }, { it.first.pattern.text.count { c -> c == ',' } }))
    }

    /** What the icon beside a number says it is, when the number fits that. */
    private fun shown(icon: IconKind, word: String): ComplicationKind? {
        val value = word.replace(",", "").trim('%').toDoubleOrNull() ?: return null
        val whole = value % 1 == 0.0 && '.' !in word
        return when (icon) {
            IconKind.WATCH, IconKind.BATTERY -> ComplicationKind.BATTERY.takeIf { whole && value <= 100 }
            IconKind.HEART -> ComplicationKind.HEART_RATE.takeIf { whole && value in 25.0..230.0 }
            IconKind.STEPS -> ComplicationKind.STEPS.takeIf { whole }
            IconKind.FLAME -> ComplicationKind.CALORIES.takeIf { whole }
            IconKind.CALENDAR -> ComplicationKind.DAY.takeIf { whole && value in 1.0..31.0 }
            IconKind.WEATHER -> ComplicationKind.TEMPERATURE.takeIf { whole && value <= 130 }
            IconKind.PLACE -> ComplicationKind.DISTANCE.takeIf { value < 100 }
            IconKind.PHONE, IconKind.OTHER -> null
        }
    }

    /** Two small digits right behind the time. */
    private fun isSeconds(word: String, box: Box, clock: Box?): Boolean =
        clock != null && word.length == 2 && word.all { it.isDigit() } && word.toInt() < 60 && box.h < clock.h * 3 / 4 &&
            box.x - clock.x - clock.w in -clock.h / 8..clock.h * 3 / 5 && box.centerY in clock.y..clock.y + clock.h

    /** The smaller times on a face with a [clock]: those of another place, or of the sun. */
    private fun times(read: List<Guess>, clock: Guess?, parts: List<Pair<String, Box>>): List<Guess> {
        if (clock == null) return emptyList()
        val minute = clock.text.substringAfter(':', "").toIntOrNull()
        val small = read.filter { it.box.h < clock.box.h * 0.8 && !clock.box.holds(it.box) && !it.box.holds(clock.box) }
            .sortedByDescending { if (it.exact) 1 else 0 }.fold(emptyList<Guess>()) { kept, one -> if (kept.any { it.box.holds(one.box) || one.box.holds(it.box) }) kept else kept + one }
        // Sunrise and sunset are often shown side by side.
        val evening = small.filter { it.text.substringBefore(':').toIntOrNull() in 1..11 }.takeIf { it.size == 2 }?.maxByOrNull { it.box.x }
        return small.mapNotNull { time ->
            fun caption(words: Set<String>) = parts.filter { it.first.trim(':', '.') in words && near(time.box, it.second) != null }.minByOrNull { near(time.box, it.second)!! }?.first?.trim(':', '.')
            val hour = time.text.substringBefore(':').toIntOrNull() ?: 0
            val apart = if (minute == null) null else (time.text.substringAfter(':').toIntOrNull() ?: 0) - minute
            val city = caption(City.byName.keys)?.let { City.byName.getValue(it) }
            when {
                caption(setOf("SLEEP", "ALARM", "TIMER")) != null -> null
                city != null -> time.copy(kind = ComplicationKind.SECOND_TIME, confidence = 0.9f, zone = city.zone)
                caption(setOf("SUNRISE", "RISE")) != null -> time.copy(kind = ComplicationKind.SUNRISE, confidence = 0.9f)
                caption(setOf("SUNSET", "SET")) != null -> time.copy(kind = ComplicationKind.SUNSET, confidence = 0.9f)
                // Time zones differ by whole hours, or by quarters of one.
                apart != null && apart % 15 == 0 -> time.copy(kind = ComplicationKind.SECOND_TIME, confidence = 0.55f, zone = City.UTC.zone)
                else -> time.copy(kind = if (hour < 12 && time !== evening) ComplicationKind.SUNRISE else ComplicationKind.SUNSET, confidence = 0.55f)
            }
        }
    }

    /** "1O;09" as "10:09". */
    private fun clean(text: String): String =
        TIME.matchEntire(text.map { LOOKALIKES[it] ?: it }.joinToString(""))?.destructured?.let { (hours, minutes) -> "$hours:$minutes" } ?: text

    private fun clock(read: Guess?, found: ClockFinder.Found?): Guess? {
        if (found == null) return read
        val seen = Guess(null, found.box, found.confidence, exact = true)
        if (read == null) return seen
        if (!read.box.holds(found.box) && !found.box.holds(read.box)) {
            // Two different places: a real clock is the larger one, but a guess never beats text that was read.
            // One that is far larger is no guess any more: small times beside the clock show the sun or another place.
            return if (found.box.h > read.box.h * (if (found.confidence > 0.6f) 1.0 else 1.6)) seen else read
        }
        // Same place. The shape has the exact edges, unless something such as a hand cut a digit off.
        return if (read.box.w > found.box.w * 1.2) read else seen.copy(confidence = 0.95f, text = read.text)
    }

    private fun Box.holds(other: Box) = other.centerX in x until x + w && other.centerY in y until y + h

    /** Text recognition often mixes up digits with letters of the same shape, and the colon with other marks. */
    private fun isTime(text: String): Boolean {
        val digits = text.map { LOOKALIKES[it] ?: it }.joinToString("")
        if (text.count { it.isDigit() } < 2) return false
        val (hours, minutes) = TIME.matchEntire(digits)?.destructured ?: return false
        return hours.toInt() <= 24 && minutes.toInt() <= 59
    }

    /** Splits text such as "FRI|25". Without exact places, the box is shared out by character count. */
    private fun words(text: String, box: Box): List<Pair<String, Box>> {
        if (text.isEmpty()) return emptyList()
        val perChar = box.w.toDouble() / text.length
        return Regex("""\d+(?=(?:BPM|K?CAL|STEPS?)$)|[\d.]+(?=(?:KM|MI)$)|(?:[^\s,|/·•]|(?<=\d),(?=\d{3}))+""").findAll(text).map {
            it.value to Box((box.x + it.range.first * perChar).toInt(), box.y, (it.value.length * perChar).toInt().coerceAtLeast(1), box.h)
        }.toList()
    }

    private val LABELS = mapOf(
        "BPM" to ComplicationKind.HEART_RATE, "HEART" to ComplicationKind.HEART_RATE, "HR" to ComplicationKind.HEART_RATE, "PULSE" to ComplicationKind.HEART_RATE,
        "STEPS" to ComplicationKind.STEPS, "STEP" to ComplicationKind.STEPS,
        "KCAL" to ComplicationKind.CALORIES, "CAL" to ComplicationKind.CALORIES, "CALORIES" to ComplicationKind.CALORIES, "CALS" to ComplicationKind.CALORIES,
        "BATTERY" to ComplicationKind.BATTERY, "BATT" to ComplicationKind.BATTERY, "BAT" to ComplicationKind.BATTERY, "POWER" to ComplicationKind.BATTERY,
        "KM" to ComplicationKind.DISTANCE, "KMS" to ComplicationKind.DISTANCE, "KILOMETERS" to ComplicationKind.DISTANCE, "DISTANCE" to ComplicationKind.DISTANCE, "DIST" to ComplicationKind.DISTANCE,
        "MI" to ComplicationKind.MILES, "MILE" to ComplicationKind.MILES, "MILES" to ComplicationKind.MILES,
        "WEATHER" to ComplicationKind.TEMPERATURE, "TEMP" to ComplicationKind.TEMPERATURE, "TEMPERATURE" to ComplicationKind.TEMPERATURE,
        "HIGH" to ComplicationKind.HIGH, "MAX" to ComplicationKind.HIGH, "LOW" to ComplicationKind.LOW, "MIN" to ComplicationKind.LOW,
        "SEC" to ComplicationKind.SECONDS, "SECS" to ComplicationKind.SECONDS, "SECONDS" to ComplicationKind.SECONDS,
    )

    /** The caption right behind the value in [box], on the same line and just as large, as in "86% BATTERY". */
    fun captionBehind(kind: ComplicationKind?, box: Box, hits: List<TextHit>): Pair<String, Box>? =
        hits.flatMap { hit -> hit.words.ifEmpty { listOf(hit) } }.flatMap { words(it.text.trim().uppercase(), it.box) }.filter { (word, at) ->
            kind != null && kind != ComplicationKind.SECONDS && LABELS[word.trim(':', '.')] == kind && abs(at.centerY - box.centerY) <= box.h / 4 &&
                at.h in box.h * 7 / 10..box.h * 14 / 10 && at.x - box.x - box.w in -2..box.h * 6 / 5
        }.minByOrNull { it.second.x }

    /** What the caption beside, under or above a number says it is. */
    private fun labelled(box: Box, word: String, labels: List<Pair<ComplicationKind, Box>>): ComplicationKind? {
        val number = word.replace(",", "").replace(".", "").toIntOrNull() ?: return null
        return labels.filter { (kind, _) ->
            when (kind) {
                ComplicationKind.DISTANCE, ComplicationKind.MILES -> word.replace(',', '.').toDoubleOrNull().let { it != null && it < 100 }
                ComplicationKind.BATTERY -> number <= 100
                ComplicationKind.HEART_RATE -> number in 25..230
                ComplicationKind.TEMPERATURE, ComplicationKind.HIGH, ComplicationKind.LOW -> number <= 130
                ComplicationKind.SECONDS -> number < 60 && word.length == 2
                else -> true
            }
        }.mapNotNull { (kind, label) -> near(box, label)?.let { kind to it } }.minByOrNull { it.second }?.first
    }

    /** How far a [label] is from the value in [box], when it is close enough to belong to it. */
    private fun near(box: Box, label: Box): Int? {
        val aside = max(label.x - box.x - box.w, box.x - label.x - label.w)
        val apart = max(label.y - box.y - box.h, box.y - label.y - label.h)
        return when {
            apart < 0 && aside in -box.h..max(box.h * 3 / 2, 24) -> aside
            aside < 0 && apart in -box.h / 2..box.h * 3 / 2 -> apart
            else -> null
        }
    }

    /** "49%" and "20°", also when the sign was read as something like it. */
    private fun unit(text: String): Pair<ComplicationKind, String>? {
        Regex("""(100|\d{1,2})\s?(%|[°º]?[O0]?/[O0o]|%[O0])""").matchEntire(text)?.let { return ComplicationKind.BATTERY to it.groupValues[1] }
        Regex("""(-?\d{1,3})\s?[°º˚][CF]?""").matchEntire(text)?.let { return ComplicationKind.TEMPERATURE to it.groupValues[1] }
        return null
    }

    private fun isDialNumeral(text: String, box: Box, spec: DeviceSpec): Boolean {
        val n = text.toIntOrNull() ?: return false
        if (n !in 1..12 && n % 5 != 0) return false
        val distance = hypot((box.centerX - spec.center).toDouble(), (box.centerY - spec.center).toDouble())
        return distance > spec.center * 0.62
    }

    private fun inPlaceOfHour(text: String, box: Box, spec: DeviceSpec): Boolean {
        val x = (box.centerX - spec.center).toDouble()
        val y = (spec.center - box.centerY).toDouble()
        val hour = Math.toDegrees(kotlin.math.atan2(x, y)).mod(360.0) / 30
        return hypot(x, y) > spec.center * 0.5 && abs(hour - hour.roundToInt()) * 30 < 5 && text.toIntOrNull() != (hour.roundToInt() + 11) % 12 + 1
    }

    private fun kindOf(word: String): Pair<ComplicationKind, Float>? {
        val bare = word.trimEnd('.')
        if (bare in WEEKDAYS) return ComplicationKind.WEEKDAY to 0.95f
        if (bare == "AM" || bare == "PM") return ComplicationKind.AM_PM to 0.9f
        if (bare in MONTHS) return ComplicationKind.MONTH to 0.9f
        if (Regex("""\d{1,3}%""").matches(word)) return ComplicationKind.BATTERY to 0.85f
        if (Regex("""-?\d{1,3}[°º][CF]?""").matches(word)) return ComplicationKind.TEMPERATURE to 0.9f
        if (Regex("""\d{1,2}\.\d{1,2}""").matches(word)) return ComplicationKind.DISTANCE to 0.6f
        val number = word.replace(",", "").toIntOrNull() ?: return null
        // Bare numbers are ambiguous: these are starting guesses for the editor, not facts.
        return when {
            word.contains(',') || number in 1000..99999 -> ComplicationKind.STEPS to 0.7f
            number in 1..31 -> ComplicationKind.DAY to 0.55f
            number in 40..220 -> ComplicationKind.HEART_RATE to 0.45f
            number in 221..999 -> ComplicationKind.CALORIES to 0.35f
            else -> null
        }
    }
}

/** Weekday, month and day on one line are one piece of text, so two thin digits get the font and colour of the words beside them. */
fun sameDateLine(texts: List<TextElement>): List<TextElement> {
    val words = texts.filter { it.kind == ComplicationKind.WEEKDAY || it.kind == ComplicationKind.MONTH }
    return texts.map { day ->
        val like = words.filter { abs(it.box.centerY - day.box.centerY) <= 3 && abs(it.box.h - day.box.h) <= max(2, day.box.h / 5) }.maxByOrNull { it.box.w }
        if (day.kind != ComplicationKind.DAY || like == null || colorDistance(like.color, day.color) > 60) day
        else day.copy(color = like.color, font = like.font, typeface = like.typeface, typefaces = like.typefaces)
    }
}

/**
 * In "FRI 18 DEC" the outer words keep to the side of the day, so that a longer one grows away from it.
 * On its own, a text keeps its place.
 */
fun alignedDate(texts: List<TextElement>): List<TextElement> {
    val date = texts.filter { it.kind == ComplicationKind.WEEKDAY || it.kind == ComplicationKind.MONTH || it.kind == ComplicationKind.DAY }
    return texts.map { text ->
        if (text !in date || text.align != Align.CENTER) return@map text
        val line = date.filter { it !== text && abs(it.box.centerY - text.box.centerY) <= text.box.h / 3 }
        val before = line.any { text.box.x - it.box.x - it.box.w in -2..text.box.h * 3 / 2 }
        val behind = line.any { it.box.x - text.box.x - text.box.w in -2..text.box.h * 3 / 2 }
        if (before == behind) text else text.copy(align = if (behind) Align.RIGHT else Align.LEFT)
    }
}

object ColorPicker {
    /** The colour of each row of the letters in [box], from top to bottom. Empty when they are in one colour, or too small to tell. */
    fun shades(image: RgbaImage, box: Box): List<Int> {
        if (box.h < 24) return emptyList()
        val paper = background(image, box)
        val rows = (box.y until box.y + box.h).map { y ->
            if (y !in 0 until image.height) return@map null
            val pixels = columns(image, box).map { image[it, y] }.sortedByDescending { colorDistance(it, paper) }
            // The strongest pixels, without the few of something else in between, such as a small "AM" beside the colon.
            val ink = pixels.filter { colorDistance(it, paper) > max(40, colorDistance(pixels[pixels.size / 25], paper) * 6 / 10) }
            if (ink.size < box.w / 20) null else ink.take(max(1, ink.size * 2 / 3)).let { top ->
                fun mid(channel: (Int) -> Int) = top.map(channel).sorted()[top.size / 2]
                argbOf(255, mid { it.r }, mid { it.g }, mid { it.b })
            }
        }
        // The outermost rows are blurred into the background.
        val edge = 1 + box.h / 25
        val known = rows.indices.filter { it in edge until rows.size - edge && rows[it] != null }
        if (known.size < rows.size / 2) return emptyList()
        val all = rows.indices.map { row -> rows[known.minBy { abs(it - row) }]!! }
        val strongest = all.maxBy { colorDistance(it, paper) }
        return if (all.count { colorDistance(it, strongest) > 40 } > all.size / 8) all else emptyList()
    }

    /** Text colour inside a box: the average of the pixels furthest from the colour just above and below it. */
    fun textColor(image: RgbaImage, box: Box): Int {
        val xs = columns(image, box)
        val background = background(image, box)
        val inside = rows(image, box).flatMap { y -> xs.map { x -> image[x, y] } }.sortedByDescending { colorDistance(it, background) }
        val top = inside.take((inside.size / 12).coerceAtLeast(1))
        return argbOf(255, top.sumOf { it.r } / top.size, top.sumOf { it.g } / top.size, top.sumOf { it.b } / top.size)
    }

    /** Never empty, though a reader can return a box without any width. */
    private fun columns(image: RgbaImage, box: Box): IntRange {
        val first = box.x.coerceIn(0, image.width - 1)
        return first..(box.x + box.w - 1).coerceIn(first, image.width - 1)
    }

    private fun rows(image: RgbaImage, box: Box): IntRange {
        val first = box.y.coerceIn(0, image.height - 1)
        return first..(box.y + box.h - 1).coerceIn(first, image.height - 1)
    }

    /** The usual colour around a box. */
    fun background(image: RgbaImage, box: Box): Int {
        // Just outside, because a box that fits tightly has more letters than background along its edge.
        val above = (box.y - 2).coerceIn(0, image.height - 1)
        val below = (box.y + box.h + 1).coerceIn(0, image.height - 1)
        val border = columns(image, box).flatMap { listOf(image[it, above], image[it, below]) }
        fun middle(colors: List<Int>): Int {
            fun mid(channel: (Int) -> Int) = colors.map(channel).sorted()[colors.size / 2]
            return argbOf(255, mid { it.r }, mid { it.g }, mid { it.b })
        }
        val paper = middle(border)
        // A tight panel ends right above and below its text, and another one may have the colour of the letters. Beside them the panel goes on.
        fun like(color: Int, inside: List<Int>) = inside.count { colorDistance(it, color) < 60 }
        val inside = rows(image, box).flatMap { y -> columns(image, box).map { image[it, y] } }
        val sides = listOf(box.x - 3, box.x + box.w + 2).filter { it in 0 until image.width }.map { x -> middle(rows(image, box).map { image[x, it] }) }
        val own = like(paper, inside)
        sides.filter { colorDistance(it, paper) > 90 }.maxByOrNull { like(it, inside) }?.let { if (like(it, inside) > max(own, inside.size / 3)) return it }
        // A loose box can end on a line. That colour is then missing between the letters.
        if (own >= inside.size / 12) return paper
        val usual = inside.groupBy { (it.r / 32) * 64 + (it.g / 32) * 8 + it.b / 32 }.values.maxByOrNull { it.size } ?: return paper
        return if (usual.size > inside.size / 3) middle(usual) else paper
    }
}
