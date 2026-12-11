package com.example.schedulelink.ui.edit

import com.example.schedulelink.ui.plan.parseDateWord
import java.time.LocalDate
import java.time.LocalTime

/** 共有された文章から読み取った、予定のタイトル・日付・開始時刻(読めなければnull)。 */
data class SharedGuess(val title: String, val date: LocalDate?, val start: LocalTime?)

private val DATE_PATTERN = Regex("(\\d{4}[/年.-])?\\d{1,2}[/月]\\d{1,2}日?|明日|明後日|今日|来週[月火水木金土日]曜")
private val TIME_PATTERN = Regex("(\\d{1,2})(?::|時)(\\d{2})?")

/** LINEやメールの文面から、最初に出てくる日付と時刻を拾う(端末の中だけで処理する)。 */
fun guessFromSharedText(text: String, today: LocalDate = LocalDate.now()): SharedGuess {
    val normalized = text.map { ch -> if (ch in '０'..'９') '0' + (ch - '０') else if (ch == '：') ':' else if (ch == '／') '/' else ch }.joinToString("")
    val title = normalized.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().take(40)
    val date = DATE_PATTERN.findAll(normalized).firstNotNullOfOrNull { parseDateWord(it.value, today) }
    val start = TIME_PATTERN.findAll(normalized).firstNotNullOfOrNull { m ->
        val hour = m.groupValues[1].toIntOrNull() ?: return@firstNotNullOfOrNull null
        val minute = m.groupValues[2].toIntOrNull() ?: 0
        if (hour in 0..23 && minute in 0..59) LocalTime.of(hour, minute) else null
    }
    return SharedGuess(title = title, date = date, start = start)
}
