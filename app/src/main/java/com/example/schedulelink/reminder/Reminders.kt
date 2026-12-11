package com.example.schedulelink.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.schedulelink.R
import com.example.schedulelink.data.ScheduleEntity
import com.example.schedulelink.data.ScheduleRepository
import com.example.schedulelink.data.WidgetPreferences
import com.example.schedulelink.ui.navigation.DeepLinks
import com.google.firebase.firestore.FirebaseFirestore
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

// 予定の通知。この端末だけで鳴らす(家族には届かない・サーバーも料金も使わない)。
// 時刻ちょうどの通知には特別な許可が要るため、WorkManagerで「その頃」に出す(数分遅れることがある)。

const val REMINDER_CHANNEL_ID = "schedule_reminders"

/** 通知のタイミングの選択肢。[Custom]は利用者が選んだ日時(予定の開始の何分前かで持つ)。 */
enum class ReminderOption(val label: String) {
    Min30("30分前"),
    Hour1("1時間前"),
    Morning("当日の朝 8:00"),
    EveningBefore("前日の夜 20:00"),
    Custom("日時を指定")
}

/**
 * 1つの予定の通知の設定。日時を指定したときも「開始の何分前か」で持つので、
 * 予定の日時が後から変わっても、通知は同じだけ前にずれて付いていく。
 */
data class Reminder(val option: ReminderOption, val minutesBefore: Long = 0) {
    fun triggerAt(date: java.time.LocalDate, startTime: LocalTime, allDay: Boolean = false): LocalDateTime {
        val start = LocalDateTime.of(date, startTime)
        // 終日の予定は0:00始まりで持つので、「30分前」「1時間前」は前日の深夜にならないよう当日の朝8:00にする
        if (allDay && (option == ReminderOption.Min30 || option == ReminderOption.Hour1)) {
            return LocalDateTime.of(date, LocalTime.of(8, 0))
        }
        return when (option) {
            ReminderOption.Min30 -> start.minusMinutes(30)
            ReminderOption.Hour1 -> start.minusHours(1)
            ReminderOption.Morning -> LocalDateTime.of(date, LocalTime.of(8, 0))
            ReminderOption.EveningBefore -> LocalDateTime.of(date.minusDays(1), LocalTime.of(20, 0))
            ReminderOption.Custom -> start.minusMinutes(minutesBefore)
        }
    }

    fun triggerAt(schedule: ScheduleEntity): LocalDateTime = triggerAt(schedule.date, schedule.startTime, schedule.allDay)
}

/** 予定ごとの通知の選択(この端末だけに保存。Firestoreには書かない)。 */
class ReminderPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("reminder_prefs", Context.MODE_PRIVATE)

    /**
     * いつもの通知(この端末の、すべての予定に付ける通知)。家族が入れた予定にも付く。
     * 予定ごとに選んだ通知(「なし」も含む)があれば、そちらが優先される。
     */
    var defaultReminder: Reminder?
        get() = prefs.getString("default_opt", null)
            ?.let { name -> ReminderOption.entries.firstOrNull { it.name == name } }
            ?.let { Reminder(it) }
        set(value) {
            prefs.edit().apply {
                if (value == null) remove("default_opt") else putString("default_opt", value.option.name)
            }.apply()
        }

    /** 予定ごとに選んだ通知。選んでいなければ、いつもの通知。 */
    fun reminderOf(scheduleId: String): Reminder? {
        val name = prefs.getString("opt_$scheduleId", null) ?: return defaultReminder
        if (name == NONE) return null
        val option = ReminderOption.entries.firstOrNull { it.name == name } ?: return defaultReminder
        return Reminder(option, prefs.getLong("min_$scheduleId", 0L))
    }

    /** この予定の通知が、いつもの通知に従っているか(予定ごとに選んでいないか)。 */
    fun followsDefault(scheduleId: String): Boolean = !prefs.contains("opt_$scheduleId") && defaultReminder != null

    /** 予定ごとの通知を保存する。いつもの通知と同じなら、いつもの通知に従う(あとで変えたら一緒に変わる)。 */
    fun setReminder(scheduleId: String, reminder: Reminder?) {
        val default = defaultReminder
        prefs.edit().apply {
            when {
                reminder == default -> {
                    remove("opt_$scheduleId")
                    remove("min_$scheduleId")
                }
                reminder == null -> {
                    // いつもの通知があるときに「なし」を選んだら、この予定だけ通知しない
                    putString("opt_$scheduleId", NONE)
                    remove("min_$scheduleId")
                }
                else -> {
                    putString("opt_$scheduleId", reminder.option.name)
                    putLong("min_$scheduleId", reminder.minutesBefore)
                }
            }
        }.apply()
    }

    /** 最後に予約した通知の時刻(同じなら予約し直さない)。 */
    fun scheduledAt(scheduleId: String): Long = prefs.getLong("at_$scheduleId", 0L)

    fun setScheduledAt(scheduleId: String, epochMillis: Long) {
        prefs.edit().putLong("at_$scheduleId", epochMillis).apply()
    }

    fun clearScheduledAt(scheduleId: String) {
        prefs.edit().remove("at_$scheduleId").apply()
    }

    fun scheduleIdsWithReminder(): List<String> =
        prefs.all.keys.filter { it.startsWith("opt_") }.map { it.removePrefix("opt_") }

    /** 通知を予約したことのある予定(いつもの通知で予約したものも含む)。 */
    fun scheduleIdsWithScheduledAt(): List<String> =
        prefs.all.keys.filter { it.startsWith("at_") }.map { it.removePrefix("at_") }

    private companion object {
        const val NONE = "NONE"
    }
}

/** 通知の予約・取り消し。予定が変わったら、[reconcile]で時刻を合わせ直す。 */
class ReminderScheduler(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = ReminderPreferences(appContext)
    private val workManager get() = WorkManager.getInstance(appContext)

    private fun workName(id: String) = "reminder_$id"

    /** この予定の通知を、いまの日時と選択に合わせて予約する(選択なし・過去なら取り消す)。 */
    fun schedule(schedule: ScheduleEntity) {
        val reminder = prefs.reminderOf(schedule.id)
        if (reminder == null) {
            // 予約していなければ何もしない(いつもの通知のために全部の予定を見るので、無駄な取り消しを省く)
            if (prefs.scheduledAt(schedule.id) != 0L) cancel(schedule.id)
            return
        }
        val at = reminder.triggerAt(schedule).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val delay = at - System.currentTimeMillis()
        // 時刻を過ぎていても取り消さない(省電力中は少し遅れて動くことがあり、その通知を消してしまうため)
        if (delay <= 0) return
        if (prefs.scheduledAt(schedule.id) == at) return
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ReminderWorker.KEY_ID to schedule.id, ReminderWorker.KEY_TITLE to schedule.title))
            .build()
        workManager.enqueueUniqueWork(workName(schedule.id), ExistingWorkPolicy.REPLACE, request)
        prefs.setScheduledAt(schedule.id, at)
    }

    /** 予約だけ取り消す(選択は残す。削除を「元に戻す」と、また予約される)。 */
    fun cancel(scheduleId: String) {
        workManager.cancelUniqueWork(workName(scheduleId))
        prefs.clearScheduledAt(scheduleId)
    }

    /** 家族の変更や日付のずらしも反映するため、通知を選んだ予定の時刻を合わせ直す。 */
    fun reconcile(schedules: List<ScheduleEntity>) {
        val byId = schedules.associateBy { it.id }
        val ids = if (prefs.defaultReminder != null) {
            // いつもの通知があるときは、これからの予定すべてが対象(家族が入れた予定にも付ける)
            val today = java.time.LocalDate.now()
            schedules.filter { !it.date.isBefore(today.minusDays(1)) }.map { it.id }
        } else {
            emptyList()
        } + prefs.scheduleIdsWithReminder() + prefs.scheduleIdsWithScheduledAt()
        ids.toSet().forEach { id ->
            val schedule = byId[id]
            if (schedule == null) cancel(id) else schedule(schedule)
        }
    }
}

/** 通知を出すかどうかを、いまのアプリの許可で確かめる。 */
fun canPostNotifications(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        return false
    }
    return NotificationManagerCompat.from(context).areNotificationsEnabled()
}

fun createReminderChannel(context: Context) {
    val channel = NotificationChannel(REMINDER_CHANNEL_ID, "予定の通知", NotificationManager.IMPORTANCE_DEFAULT).apply {
        description = "予定ごとに選んだ時刻の頃にお知らせします"
    }
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}

private val bodyDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日(E) H:mm", Locale.JAPAN)

/** 予約した頃に動き、予定を読み直してから通知する(消された・時刻が変わった予定では出さない)。 */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ID) ?: return Result.success()
        val prefs = ReminderPreferences(applicationContext)
        prefs.clearScheduledAt(id)
        val reminder = prefs.reminderOf(id) ?: return Result.success()
        val familyId = WidgetPreferences(applicationContext).familyId
        // ウィジェットと同じく、1度きりの取得(collection.get系)で最新を読む
        val schedule = familyId?.let {
            runCatching { ScheduleRepository(FirebaseFirestore.getInstance(), it).scheduleByIdOnce(id) }.getOrNull()
        }
        if (familyId != null && schedule == null) {
            // 予定が消されていたら通知しない(読めなかっただけのときは、予約していた題名で出す)
            val readable = runCatching { ScheduleRepository(FirebaseFirestore.getInstance(), familyId).existsOnce(id) }.getOrNull()
            if (readable == false) return Result.success()
        }
        if (schedule != null) {
            val trigger = reminder.triggerAt(schedule)
            // 家族が日時を変えていたら、新しい時刻に予約し直す
            if (Duration.between(LocalDateTime.now(), trigger).toMinutes() > 10) {
                ReminderScheduler(applicationContext).schedule(schedule)
                return Result.success()
            }
        }
        if (!canPostNotifications(applicationContext)) return Result.success()
        val title = schedule?.title ?: inputData.getString(KEY_TITLE) ?: "予定"
        val body = schedule?.let { s ->
            buildString {
                if (s.allDay) {
                    append(s.date.format(DateTimeFormatter.ofPattern("M月d日(E)", Locale.JAPAN))).append(" 終日")
                } else {
                    append(LocalDateTime.of(s.date, s.startTime).format(bodyDateFormatter))
                    append("〜")
                    append(s.endTime.format(DateTimeFormatter.ofPattern("H:mm")))
                }
                if (s.location.isNotBlank()) append("・").append(s.location)
            }
        } ?: "まもなく予定があります"
        val intent = DeepLinks.scheduleDetailIntent(applicationContext, id)
        val pending = PendingIntent.getActivity(
            applicationContext, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, REMINDER_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(applicationContext).notify(id.hashCode(), notification)
        } catch (e: SecurityException) {
            // 許可が途中で外されたときは出さない
        }
        return Result.success()
    }

    companion object {
        const val KEY_ID = "scheduleId"
        const val KEY_TITLE = "title"
    }
}
