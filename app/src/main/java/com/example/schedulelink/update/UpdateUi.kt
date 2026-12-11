package com.example.schedulelink.update

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.schedulelink.BuildConfig
import com.example.schedulelink.ui.common.AppProgressBar
import com.example.schedulelink.ui.theme.Dimens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** アプリ全体で共有する、更新の状態(最新の版と、お知らせを開くかどうか)。 */
object AppUpdateState {
    val latest = MutableStateFlow<UpdateInfo?>(null)

    /** 通知を押したときなど、月画面で更新のお知らせを開く。 */
    val openDialog = MutableStateFlow(false)
}

/**
 * 月画面を開いたときに、前に調べてから6時間以上たっていれば最新の版を調べる(通信できなければ何もしない)。
 */
@Composable
fun CheckForUpdatesOnStart() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        val prefs = UpdatePreferences(context)
        val stale = System.currentTimeMillis() - prefs.lastCheckedAt > TimeUnit.HOURS.toMillis(6)
        if (AppUpdateState.latest.value == null || stale) {
            runCatching { fetchLatestUpdate() }.onSuccess {
                AppUpdateState.latest.value = it
                prefs.lastCheckedAt = System.currentTimeMillis()
            }
        }
    }
}

/** 月画面の上に出す、閉じられるお知らせ。 */
@Composable
fun UpdateBanner(info: UpdateInfo, onShow: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(start = Dimens.PanelPadding, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.SystemUpdate, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("新しいバージョンがあります", style = MaterialTheme.typography.titleSmall)
            }
            info.notesSinceInstalled().firstOrNull()?.let { note ->
                Text(
                    text = displayNote(note.text),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp, start = 28.dp)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onLater) { Text("あとで") }
                TextButton(onClick = onShow) { Text("更新内容を見る") }
            }
        }
    }
}

private sealed interface UpdateStep {
    data object Notes : UpdateStep
    data object NeedPermission : UpdateStep
    data object PermissionStillOff : UpdateStep
    data class Downloading(val progress: Float) : UpdateStep
    data object Failed : UpdateStep
    data object NotReady : UpdateStep
}

/**
 * 更新のお知らせ → (初回だけ「この提供元のアプリを許可」の説明) → ダウンロード → Androidのインストール画面、を進めるダイアログ。
 * ダウンロードは「今すぐ更新」を押したときだけ始める。
 */
@Composable
fun UpdateDialog(info: UpdateInfo, onLater: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<UpdateStep>(UpdateStep.Notes) }
    var job by remember { mutableStateOf<Job?>(null) }
    var waitingForPermission by remember { mutableStateOf(false) }

    fun startDownload() {
        step = UpdateStep.Downloading(0f)
        job = scope.launch {
            try {
                val apk = downloadUpdate(context) { progress -> step = UpdateStep.Downloading(progress) }
                launchInstaller(context, apk)
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: NotReadyException) {
                step = UpdateStep.NotReady
            } catch (e: Exception) {
                step = UpdateStep.Failed
            }
        }
    }

    fun proceed() {
        if (canInstallUpdates(context)) {
            startDownload()
        } else {
            step = UpdateStep.NeedPermission
        }
    }

    // 設定画面から戻ってきたら、許可されていればそのまま続ける。
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && waitingForPermission) {
                waitingForPermission = false
                if (canInstallUpdates(context)) startDownload() else step = UpdateStep.PermissionStillOff
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    when (val current = step) {
        UpdateStep.Notes -> {
            val notes = remember(info) { info.notesSinceInstalled().map { displayNote(it.text) }.filter { it.isNotBlank() } }
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = { Icon(Icons.Outlined.SystemUpdate, contentDescription = null) },
                title = { Text("アップデートのお知らせ") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("バージョン ${BuildConfig.VERSION_NAME} → ${info.versionName}", style = MaterialTheme.typography.bodyMedium)
                        if (notes.isNotEmpty()) {
                            Text("主な変更", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                            notes.take(5).forEach { Text("・$it", style = MaterialTheme.typography.bodyMedium) }
                            if (notes.size > 5) {
                                Text(
                                    "ほか${notes.size - 5}件",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            "予定や設定はそのまま残ります。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { proceed() }) { Text("今すぐ更新") } },
                dismissButton = { TextButton(onClick = onLater) { Text("あとで") } }
            )
        }
        UpdateStep.NeedPermission, UpdateStep.PermissionStillOff -> AlertDialog(
            onDismissRequest = onDismiss,
            title = {
                Text(if (current == UpdateStep.PermissionStillOff) "許可がまだオフのようです" else "最初の1回だけ設定が必要です")
            },
            text = {
                Text(
                    "このアプリは Google Play 以外から配布しているため、Androidの設定で「この提供元のアプリを許可」を" +
                        "オンにする必要があります。次の画面でスイッチをオンにしたら、戻るボタンでこのアプリに戻ってください。" +
                        "続きは自動で進みます。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    waitingForPermission = true
                    try {
                        context.startActivity(unknownSourcesSettingsIntent(context))
                    } catch (e: ActivityNotFoundException) {
                        waitingForPermission = false
                        step = UpdateStep.Failed
                    }
                }) { Text("設定を開く") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } }
        )
        is UpdateStep.Downloading -> AlertDialog(
            // ダウンロード中は外側を押しても閉じない(「中止」で止める)。
            onDismissRequest = {},
            title = { Text("ダウンロード中…") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (current.progress >= 0f) {
                        AppProgressBar(ratio = current.progress)
                        Text(
                            "${(current.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                        )
                    } else {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp))
                    }
                    Text(
                        "終わるとインストールの画面が開きます。「インストール」(または「更新」)を押してください。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    job?.cancel()
                    onDismiss()
                }) { Text("中止") }
            }
        )
        UpdateStep.Failed, UpdateStep.NotReady -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("アップデートのお知らせ") },
            text = {
                Text(
                    if (current == UpdateStep.NotReady) {
                        "新しいバージョンの準備がまだ終わっていませんでした。数分たってからもう一度お試しください。"
                    } else {
                        "ダウンロードできませんでした。通信状況を確認してもう一度お試しください。"
                    },
                    color = MaterialTheme.colorScheme.error
                )
            },
            confirmButton = { TextButton(onClick = { proceed() }) { Text("もう一度") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("閉じる") } }
        )
    }
}

private sealed interface ManualCheck {
    data object Checking : ManualCheck
    data object UpToDate : ManualCheck
    data class Available(val info: UpdateInfo) : ManualCheck
    data object Failed : ManualCheck
}

/** 「バージョン情報」の中に出す、手動での確認結果。開いたときに調べる。 */
@Composable
fun ManualUpdateCheck(onShowUpdate: (UpdateInfo) -> Unit) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<ManualCheck>(ManualCheck.Checking) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) {
        state = ManualCheck.Checking
        state = runCatching { fetchLatestUpdate() }.fold(
            onSuccess = { info ->
                AppUpdateState.latest.value = info
                UpdatePreferences(context).lastCheckedAt = System.currentTimeMillis()
                if (info.isNewer) ManualCheck.Available(info) else ManualCheck.UpToDate
            },
            onFailure = { ManualCheck.Failed }
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (val current = state) {
            ManualCheck.Checking -> {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("アップデートを確認しています…", style = MaterialTheme.typography.bodyMedium)
            }
            ManualCheck.UpToDate -> {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("最新のバージョンです", style = MaterialTheme.typography.bodyMedium)
            }
            is ManualCheck.Available -> {
                Text("新しいバージョンがあります", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { onShowUpdate(current.info) }) { Text("更新内容を見る") }
            }
            ManualCheck.Failed -> {
                Text(
                    "確認できませんでした",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { attempt++ }) { Text("再試行") }
            }
        }
    }
}
