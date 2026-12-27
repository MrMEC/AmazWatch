package dev.faceforge.core

import java.time.Instant
import java.time.ZoneId

/** A place whose time a face can show next to the local time. */
enum class City(val label: String, val zone: String, vararg val names: String) {
    UTC("UTC", "UTC", "GMT", "ZULU"),
    LONDON("London", "Europe/London", "LON", "LDN"),
    PARIS("Paris", "Europe/Paris", "PAR"),
    BERLIN("Berlin", "Europe/Berlin", "BER"),
    MOSCOW("Moscow", "Europe/Moscow", "MOS", "MOW"),
    DUBAI("Dubai", "Asia/Dubai", "DXB", "DUB"),
    MUMBAI("Mumbai", "Asia/Kolkata", "BOM", "DELHI", "DEL"),
    BANGKOK("Bangkok", "Asia/Bangkok", "BKK"),
    HONG_KONG("Hong Kong", "Asia/Hong_Kong", "HKG", "HK", "BEIJING", "BJS", "PEK", "SHANGHAI"),
    SINGAPORE("Singapore", "Asia/Singapore", "SIN", "SGP"),
    TOKYO("Tokyo", "Asia/Tokyo", "TYO", "TOK", "SEOUL"),
    SYDNEY("Sydney", "Australia/Sydney", "SYD"),
    AUCKLAND("Auckland", "Pacific/Auckland", "AKL"),
    NEW_YORK("New York", "America/New_York", "NYC", "NY", "NYK", "TORONTO"),
    CHICAGO("Chicago", "America/Chicago", "CHI"),
    DENVER("Denver", "America/Denver"),
    LOS_ANGELES("Los Angeles", "America/Los_Angeles", "LAX", "LA", "SFO"),
    HONOLULU("Honolulu", "Pacific/Honolulu", "HNL"),
    SAO_PAULO("São Paulo", "America/Sao_Paulo", "SAO", "RIO");

    companion object {
        val byName: Map<String, City> = entries.flatMap { city -> (city.names.toList() + city.name).map { it to city } }.toMap()

        /** Minutes ahead of UTC, each with the second since 1970 from which it holds, for some [years] from now. A watch knows no other zones. */
        fun offsets(zone: String, from: Instant = Instant.now(), years: Int = 10): List<Pair<Long, Int>> {
            val rules = ZoneId.of(zone).rules
            val end = from.epochSecond + years * 31_557_600L
            val out = mutableListOf(0L to rules.getOffset(from).totalSeconds / 60)
            var next = rules.nextTransition(from)
            while (next != null && next.instant.epochSecond < end) {
                out += next.instant.epochSecond to next.offsetAfter.totalSeconds / 60
                next = rules.nextTransition(next.instant)
            }
            return out
        }
    }
}
