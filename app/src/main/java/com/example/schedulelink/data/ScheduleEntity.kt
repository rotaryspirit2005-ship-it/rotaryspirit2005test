package com.example.schedulelink.data

import java.time.LocalDate
import java.time.LocalTime

data class ScheduleEntity(
    val id: String = "",
    val title: String = "",
    val memo: String = "",
    val date: LocalDate = LocalDate.now(),
    val startTime: LocalTime = LocalTime.MIDNIGHT,
    val endTime: LocalTime = LocalTime.MIDNIGHT,
    /** この小日程が紐づく中日程(任意)。 */
    val milestoneId: String? = null,
    /** 双方向にリンクされた他の小日程のID一覧。 */
    val linkedIds: List<String> = emptyList(),
    val photoUrls: List<String> = emptyList(),
    /** 付けたタグ(誰の予定か)のID。タグ自体は families/{id}/tags にある。未設定は空。 */
    val tagIds: List<String> = emptyList(),
    /** 場所(どこで)。未設定は空。 */
    val location: String = "",
    /** 終日の予定(時刻を出さない)。時刻は0:00〜23:59として持つ。 */
    val allDay: Boolean = false,
    /** 最後に変えた人(Firebaseのユーザーと表示名)と時刻。家族の変更に気づけるようにする。 */
    val updatedBy: String? = null,
    val updatedByName: String = "",
    val updatedAt: Long = 0L
)

/** 一覧画面での表示用。リンク数はlinkedIdsの件数からその場で求められる。 */
data class ScheduleWithLinkCount(val schedule: ScheduleEntity, val linkedCount: Int)

/** 日表示のフロー風レイアウトで使う、リンク先の詳細(時刻・タイトル)まで含めた表示用データ。 */
data class ScheduleWithLinks(val schedule: ScheduleEntity, val linkedSchedules: List<ScheduleEntity>)

/** 削除した予定の控え(「元に戻す」用)。[todoIds]は、ひもづいていたやること。 */
data class DeletedSchedule(val schedule: ScheduleEntity, val todoIds: List<String>)

/** 一覧などに出す時刻の範囲(終日なら「終日」)。 */
fun ScheduleEntity.timeRangeText(formatter: java.time.format.DateTimeFormatter, separator: String = "〜"): String =
    if (allDay) "終日" else "${startTime.format(formatter)}$separator${endTime.format(formatter)}"

/** 一覧などに出す開始時刻(終日なら「終日」)。 */
fun ScheduleEntity.startText(formatter: java.time.format.DateTimeFormatter): String =
    if (allDay) "終日" else startTime.format(formatter)
