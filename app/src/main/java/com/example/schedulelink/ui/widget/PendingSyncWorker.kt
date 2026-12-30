package com.example.schedulelink.ui.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.schedulelink.ScheduleLinkApplication
import com.example.schedulelink.data.WidgetErrorLog
import com.example.schedulelink.data.forgetOffline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

private const val PENDING_SYNC_WORK_NAME = "pending_sync"

/**
 * 通信できないときの変更は端末に保存される。アプリを閉じていても、通信が戻ったら
 * このワーカーがアプリを起こして送り、ウィジェットも最新にする。
 */
class PendingSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val firestore = (applicationContext as ScheduleLinkApplication).firestore
        // 送り終わったかどうか。送るものがなければすぐ終わる
        val sent = withTimeoutOrNull(60_000) {
            firestore.waitForPendingWrites().await()
            true
        }
        if (sent == null) {
            Result.retry()
        } else {
            forgetOffline()
            refreshTodoWidgets(applicationContext)
            refreshMonthMiniWidgets(applicationContext)
            refreshAgendaWidgets(applicationContext)
            Result.success()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        WidgetErrorLog.record(applicationContext, "PendingSyncWorker", e)
        Result.retry()
    }
}

/** 通信できる状態になったら、未送信の変更を送る(予約済みなら予約し直す)。 */
fun schedulePendingSync(context: Context) {
    val request = OneTimeWorkRequestBuilder<PendingSyncWorker>()
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(PENDING_SYNC_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
}
