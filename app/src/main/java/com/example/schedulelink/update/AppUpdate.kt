package com.example.schedulelink.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.schedulelink.BuildConfig
import com.example.schedulelink.R
import com.example.schedulelink.reminder.canPostNotifications
import com.example.schedulelink.ui.navigation.DeepLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

// アプリの更新。配布しているAPKと同じ場所(GitHubのリリース)に、CIが版の番号と更新内容(version.json)を置く。
// アプリはそれを読んで新しい版があれば知らせ、アプリの中でAPKを取ってきて、Androidのインストール画面を開く。

private const val RELEASE_BASE = "https://github.com/rotaryspirit2005-ship-it/rotaryspirit2005test/releases/download/debug-build"
private const val VERSION_URL = "$RELEASE_BASE/version.json"
private const val APK_URL = "$RELEASE_BASE/schedule-link-debug.apk"
const val UPDATE_CHANNEL_ID = "app_updates"
private const val UPDATE_WORK_NAME = "app_update_check"
private const val UPDATE_NOTIFICATION_ID = 7_001

/** 更新内容の1行(コミットの題名)。 */
data class UpdateNote(val time: Long, val sha: String, val text: String)

/** 配布されている最新の版。 */
data class UpdateInfo(val versionCode: Int, val versionName: String, val sha: String, val notes: List<UpdateNote>) {
    val isNewer: Boolean get() = versionCode > BuildConfig.VERSION_CODE

    /** 今入っている版より後の更新内容(新しい順)。今の版が見つからなければ、ビルド日時より後のもの。 */
    fun notesSinceInstalled(): List<UpdateNote> {
        val index = notes.indexOfFirst { it.sha == BuildConfig.GIT_SHA }
        return if (index >= 0) notes.take(index) else notes.filter { it.time > BuildConfig.BUILD_TIME }
    }
}

private fun parseUpdateInfo(json: String): UpdateInfo {
    val obj = JSONObject(json)
    val notesJson = obj.optJSONArray("notes")
    val notes = (0 until (notesJson?.length() ?: 0)).mapNotNull { i ->
        val note = notesJson?.optJSONObject(i) ?: return@mapNotNull null
        UpdateNote(note.optLong("time"), note.optString("sha"), note.optString("text"))
    }
    return UpdateInfo(
        versionCode = obj.getInt("versionCode"),
        versionName = obj.optString("versionName"),
        sha = obj.optString("sha"),
        notes = notes
    )
}

private fun openConnection(url: String): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        // 置き場所の途中で古い内容が返らないよう、毎回取り直す
        useCaches = false
        setRequestProperty("Cache-Control", "no-cache")
    }

/** 最新の版を調べる。通信できないなどで分からなければ例外。 */
suspend fun fetchLatestUpdate(): UpdateInfo = withContext(Dispatchers.IO) {
    val connection = openConnection("$VERSION_URL?t=${System.currentTimeMillis()}")
    try {
        if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
        parseUpdateInfo(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    } finally {
        connection.disconnect()
    }
}

/** 更新を調べた時刻・「あとで」・通知済みの版を端末に覚えておく。 */
class UpdatePreferences(context: Context) {
    private val prefs = context.getSharedPreferences("app_update_prefs", Context.MODE_PRIVATE)

    var lastCheckedAt: Long
        get() = prefs.getLong("last_checked_at", 0L)
        set(value) = prefs.edit().putLong("last_checked_at", value).apply()

    /**
     * 月画面の案内を出さないでおく版か。「あとで」を押すとその版は24時間出さず、
     * 同じ版で3回押したら次の新しい版が出るまで出さない。
     */
    fun isSnoozed(versionCode: Int): Boolean {
        if (prefs.getInt("snoozed_version", -1) != versionCode) return false
        return prefs.getInt("snooze_count", 0) >= 3 || System.currentTimeMillis() < prefs.getLong("snoozed_until", 0L)
    }

    fun snooze(versionCode: Int) {
        val count = if (prefs.getInt("snoozed_version", -1) == versionCode) prefs.getInt("snooze_count", 0) + 1 else 1
        prefs.edit()
            .putInt("snoozed_version", versionCode)
            .putInt("snooze_count", count)
            .putLong("snoozed_until", System.currentTimeMillis() + TimeUnit.DAYS.toMillis(1))
            .apply()
    }

    var notifiedVersion: Int
        get() = prefs.getInt("notified_version", -1)
        set(value) = prefs.edit().putInt("notified_version", value).apply()
}

/** 更新内容の1行を、利用者向けに整える(「fix:」などの頭の印を取る)。 */
fun displayNote(text: String): String =
    text.replace(Regex("^(fix|feat|chore|refactor|docs|style|perf|test|build|ci)(\\([^)]*\\))?!?:\\s*", RegexOption.IGNORE_CASE), "").trim()

/** 「この提供元のアプリを許可」がされているか(Android 8以降は、アプリごとに許可が要る)。 */
fun canInstallUpdates(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

/** 「この提供元のアプリを許可」の設定画面。 */
fun unknownSourcesSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

private fun updateFile(context: Context): File = File(File(context.cacheDir, "updates").apply { mkdirs() }, "slatch-update.apk")

/** APKを取ってくる。[onProgress]は0〜1(全体の大きさが分からないときは-1)。 */
suspend fun downloadUpdate(context: Context, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
    val target = updateFile(context)
    // 途中のファイルは毎回別の名前にする(中止の直後にやり直しても、前の分と混ざらない)。
    val partial = File(target.parentFile, "${System.nanoTime()}.part")
    val connection = openConnection("$APK_URL?t=${System.currentTimeMillis()}")
    try {
        if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
        val total = connection.contentLengthLong
        var done = 0L
        var lastReported = -1
        connection.inputStream.use { input ->
            partial.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    // 「中止」を押したら、ここで止める。
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    if (total > 0) {
                        val percent = (done * 100 / total).toInt()
                        if (percent != lastReported) {
                            lastReported = percent
                            onProgress(percent / 100f)
                        }
                    } else {
                        onProgress(-1f)
                    }
                }
            }
        }
        if (total > 0 && done != total) error("途中で切れました")
        // 配布の入れ替えの途中で、まだ古いAPKが返ってきたときは入れ直さない(少し待てば新しくなる)。
        val archive = context.packageManager.getPackageArchiveInfo(partial.path, 0)
            ?: error("APKを読み取れませんでした")
        @Suppress("DEPRECATION")
        val downloadedCode = if (android.os.Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
        if (downloadedCode <= BuildConfig.VERSION_CODE) {
            partial.delete()
            throw NotReadyException()
        }
        if (!partial.renameTo(target)) {
            partial.copyTo(target, overwrite = true)
            partial.delete()
        }
        target
    } finally {
        connection.disconnect()
        if (partial.exists()) partial.delete()
    }
}

/** 配布の入れ替えが終わっていない(新しいAPKがまだ置かれていない)。 */
class NotReadyException : Exception()

/** 取ってきたAPKで、Androidのインストール画面を開く。データ(予定など)はそのまま残る。 */
fun launchInstaller(context: Context, apk: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

fun createUpdateChannel(context: Context) {
    // 音は鳴らさない(急ぎではないお知らせなので)。
    val channel = NotificationChannel(UPDATE_CHANNEL_ID, "アップデートのお知らせ", NotificationManager.IMPORTANCE_LOW).apply {
        description = "Slatchの新しい版が出たときにお知らせします"
    }
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}

/** 1日1回、新しい版が出ていないか調べる(通信できるときだけ)。 */
fun scheduleUpdateChecks(context: Context) {
    val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(UPDATE_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
}

/** 新しい版があれば、その版について1度だけ通知する。押すとアプリの更新画面が開く。 */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val info = runCatching { fetchLatestUpdate() }.getOrElse { return Result.success() }
        val prefs = UpdatePreferences(applicationContext)
        prefs.lastCheckedAt = System.currentTimeMillis()
        // アプリを開いたままでも、通知を押したときに最新の情報で案内できるようにする。
        AppUpdateState.latest.value = info
        if (!info.isNewer || prefs.notifiedVersion >= info.versionCode) return Result.success()
        if (!canPostNotifications(applicationContext)) return Result.success()
        val pending = PendingIntent.getActivity(
            applicationContext,
            UPDATE_NOTIFICATION_ID,
            DeepLinks.updateIntent(applicationContext),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val first = info.notesSinceInstalled().firstOrNull()?.let { displayNote(it.text) }
        val notification = NotificationCompat.Builder(applicationContext, UPDATE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Slatchの新しいバージョンがあります")
            .setContentText(first?.let { "「$it」など。押すと更新できます" } ?: "押すと更新できます")
            .setStyle(NotificationCompat.BigTextStyle().bigText(first?.let { "「$it」など。押すと更新できます(予定などのデータはそのまま残ります)" } ?: "押すと更新できます"))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(UPDATE_NOTIFICATION_ID, notification) }
        prefs.notifiedVersion = info.versionCode
        return Result.success()
    }
}
