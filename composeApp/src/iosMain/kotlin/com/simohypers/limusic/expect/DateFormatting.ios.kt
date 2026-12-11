@file:OptIn(ExperimentalForeignApi::class)

package com.simohypers.limusic.expect

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSMakeRange
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.NSString
import platform.Foundation.NSStringEnumerationByComposedCharacterSequences
import platform.Foundation.NSComparisonResult
import platform.Foundation.NSCalendar
import platform.Foundation.NSTimeZone
import platform.Foundation.NSCaseInsensitiveSearch
import platform.Foundation.NSDiacriticInsensitiveSearch
import platform.Foundation.compare
import platform.Foundation.currentCalendar
import platform.Foundation.currentLocale
import platform.Foundation.enumerateSubstringsInRange
import platform.Foundation.localTimeZone

/**
 * iOS formatting, through the same Foundation formatters the system Settings app uses, so the
 * app follows the phone's region and language without shipping a CLDR table of its own.
 */

private fun formatterFor(
    template: String,
    options: ULong = 0u,
): NSDateFormatter =
    NSDateFormatter().apply {
        locale = NSLocale.currentLocale
        dateFormat =
            NSDateFormatter.dateFormatFromTemplate(
                template = template,
                options = options,
                locale = NSLocale.currentLocale,
            ) ?: template
        timeZone = NSTimeZone.localTimeZone
    }

private fun dateOf(
    year: Int,
    month: Int,
    day: Int,
): NSDate? {
    val components =
        NSDateComponents().apply {
            this.year = year.toLong()
            this.month = month.toLong()
            this.day = day.toLong()
        }
    return NSCalendar.currentCalendar.dateFromComponents(components)
}

actual fun monthName(month: Int): String {
    val formatter = formatterFor("LLLL")
    val date = dateOf(2001, month, 1) ?: NSDate()
    return formatter.stringFromDate(date).replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}

actual fun monthYearName(month: Int, year: Int): String {
    val date = dateOf(year, month, 1) ?: return monthName(month)
    return formatterFor("LLLL yyyy").stringFromDate(date)
}

actual fun mediumDateName(year: Int, month: Int, day: Int): String =
    dateOf(year, month, day)?.let { formatterFor("yMMMd").stringFromDate(it) } ?: "$day/$month/$year"

actual fun longDateName(year: Int, month: Int, day: Int): String =
    dateOf(year, month, day)?.let { formatterFor("yMMMMd").stringFromDate(it) } ?: "$day/$month/$year"

actual fun fullDateName(year: Int, month: Int, day: Int): String =
    dateOf(year, month, day)?.let { formatterFor("yMMMMEEEEd").stringFromDate(it) } ?: "$day/$month/$year"

actual fun localizedHour(hour: Int): String {
    val date = dateOf(2001, 1, 1)?.let { NSDate(timeIntervalSinceReferenceDate = it.timeIntervalSinceReferenceDate + (hour % 24) * 3600.0) }
    return date?.let { formatterFor("j").stringFromDate(it) } ?: "$hour:00"
}

actual fun weekdayName(day: Int, full: Boolean): String {
    // 2001-01-07 was a Sunday; walk forward from it so day 0 is Sunday like java.time's DayOfWeek.
    val date = NSDate(timeIntervalSinceReferenceDate = 6 * 86_400.0 + day * 86_400.0)
    return formatterFor(if (full) "EEEE" else "EEE").stringFromDate(date)
}

actual fun groupedNumber(value: Long): String =
    NSNumberFormatter().apply {
        numberStyle = NSNumberFormatterDecimalStyle
        maximumFractionDigits = 0u
    }.stringFromNumber(NSNumber(long = value)) ?: value.toString()

actual fun decimalNumber(value: Double, decimals: Int): String =
    NSNumberFormatter().apply {
        numberStyle = NSNumberFormatterDecimalStyle
        minimumFractionDigits = decimals.toULong()
        maximumFractionDigits = decimals.toULong()
    }.stringFromNumber(NSNumber(double = value)) ?: value.toString()

actual fun timestampWithSeconds(epochMillis: Long): String {
    val formatter = formatterFor("yyyy-MM-dd HH:mm:ss")
    return formatter.stringFromDate(NSDate(timeIntervalSince1970 = epochMillis / 1000.0))
}

actual fun graphemeClusters(text: String): List<String> {
    val out = mutableListOf<String>()
    val ns = text as NSString
    ns.enumerateSubstringsInRange(
        range = NSMakeRange(0u, ns.length),
        options = NSStringEnumerationByComposedCharacterSequences,
    ) { substring, _, _, _ ->
        substring?.let { out += it }
    }
    return out
}

actual fun compareLocalized(a: String, b: String): Int {
    val left = a as NSString
    val result: NSComparisonResult =
        left.compare(
            string = b,
            options = NSCaseInsensitiveSearch or NSDiacriticInsensitiveSearch,
            range = NSMakeRange(0u, left.length),
            locale = NSLocale.currentLocale,
        )
    return result.toInt()
}
