package com.example.schedulelink.ui.common

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

// 日本の祝日を計算で求める(通信不要)。「国民の祝日に関する法律」の2020年以降の決まりに合わせる。
// 春分・秋分の日は天文計算の近似式(1980〜2099年で使われる式)で求める。

private fun nthMonday(year: Int, month: Int, n: Int): LocalDate =
    LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(n, DayOfWeek.MONDAY))

private fun vernalEquinoxDay(year: Int): Int =
    (20.8431 + 0.242194 * (year - 1980) - ((year - 1980) / 4)).toInt()

private fun autumnalEquinoxDay(year: Int): Int =
    (23.2488 + 0.242194 * (year - 1980) - ((year - 1980) / 4)).toInt()

/** その年の祝日(振替休日・国民の休日を含む)。日付 → 名前。 */
private fun holidaysOf(year: Int): Map<LocalDate, String> {
    val base = sortedMapOf<LocalDate, String>()
    fun add(date: LocalDate, name: String) { base[date] = name }
    add(LocalDate.of(year, 1, 1), "元日")
    add(nthMonday(year, 1, 2), "成人の日")
    add(LocalDate.of(year, 2, 11), "建国記念の日")
    add(LocalDate.of(year, 2, 23), "天皇誕生日")
    add(LocalDate.of(year, 3, vernalEquinoxDay(year)), "春分の日")
    add(LocalDate.of(year, 4, 29), "昭和の日")
    add(LocalDate.of(year, 5, 3), "憲法記念日")
    add(LocalDate.of(year, 5, 4), "みどりの日")
    add(LocalDate.of(year, 5, 5), "こどもの日")
    add(nthMonday(year, 7, 3), "海の日")
    add(LocalDate.of(year, 8, 11), "山の日")
    add(nthMonday(year, 9, 3), "敬老の日")
    add(LocalDate.of(year, 9, autumnalEquinoxDay(year)), "秋分の日")
    add(nthMonday(year, 10, 2), "スポーツの日")
    add(LocalDate.of(year, 11, 3), "文化の日")
    add(LocalDate.of(year, 11, 23), "勤労感謝の日")

    val result = base.toMutableMap()
    // 国民の休日: 祝日にはさまれた平日
    base.keys.forEach { day ->
        val next = day.plusDays(2)
        val between = day.plusDays(1)
        if (next in base && between !in base && between.dayOfWeek != DayOfWeek.SUNDAY) result[between] = "国民の休日"
    }
    // 振替休日: 祝日が日曜なら、その後の最初の祝日でない日
    base.keys.filter { it.dayOfWeek == DayOfWeek.SUNDAY }.forEach { sunday ->
        var substitute = sunday.plusDays(1)
        while (substitute in result) substitute = substitute.plusDays(1)
        result[substitute] = "振替休日"
    }
    return result
}

private val cache = mutableMapOf<Int, Map<LocalDate, String>>()

/** [date]が祝日なら名前、そうでなければnull。 */
fun japaneseHolidayName(date: LocalDate): String? =
    synchronized(cache) { cache.getOrPut(date.year) { holidaysOf(date.year) } }[date]
