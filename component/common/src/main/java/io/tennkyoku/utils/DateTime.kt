package io.tennkyoku.utils


import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun String.toDate(pattern: String,locale: Locale = Locale.getDefault() ): Date? {
   return SimpleDateFormat(pattern, locale).parse(this)
}

fun Date.formatToDate(pattern: String,locale: Locale = Locale.getDefault()): String {
   return SimpleDateFormat(pattern, locale).format(this)
}

fun String.reformatDate(patternFrom: String,patternTo: String,locale: Locale = Locale.getDefault()): String? {
   return this.toDate(pattern = patternFrom)?.formatToDate(pattern = patternTo)
}