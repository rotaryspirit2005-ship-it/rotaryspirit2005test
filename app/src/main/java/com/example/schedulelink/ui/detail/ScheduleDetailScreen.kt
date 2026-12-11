package com.example.schedulelink.ui.detail

import com.example.schedulelink.data.timeRangeText
import com.example.schedulelink.data.startText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import com.example.schedulelink.ui.checklist.ChecklistCard
import com.example.schedulelink.ui.checklist.progressText
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.schedulelink.data.DeletedSchedule
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.ui.platform.LocalContext
import com.example.schedulelink.reminder.ReminderChooser
import com.example.schedulelink.reminder.ReminderPreferences
import com.example.schedulelink.reminder.ReminderScheduler
import com.example.schedulelink.reminder.canPostNotifications
import com.example.schedulelink.reminder.reminderLabel
import com.example.schedulelink.reminder.reminderWarning
import com.example.schedulelink.ui.common.EmptyState
import com.example.schedulelink.ui.common.LoadingState
import kotlinx.coroutines.flow.map
import com.example.schedulelink.data.ScheduleEntity
import com.example.schedulelink.ui.help.HelpAction
import com.example.schedulelink.ui.help.HelpTopic
import com.example.schedulelink.ui.common.CollapsibleMemo
import com.example.schedulelink.ui.common.DestructiveTextButton
import com.example.schedulelink.ui.common.InfoPanel
import com.example.schedulelink.ui.common.PhotoGallery
import com.example.schedulelink.ui.common.SectionHeader
import com.example.schedulelink.ui.common.commonTimeFormatter
import com.example.schedulelink.ui.theme.Dimens
import com.example.schedulelink.ui.theme.tabularNums
import com.example.schedulelink.ui.todo.TodoEditSheet
import com.example.schedulelink.ui.todo.TodoQuickAddField
import com.example.schedulelink.ui.todo.TodoRow
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日(E)", Locale.JAPAN)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScheduleDetailScreen(
    scheduleId: String,
    viewModel: ScheduleDetailViewModel,
    onEdit: (String) -> Unit,
    onBack: () -> Unit,
    onLinkedClick: (String) -> Unit,
    onCopy: (String) -> Unit,
    onChecklistClick: (String) -> Unit,
    onDelete: () -> Unit,
    isPhotoFeatureEnabled: Boolean
) {
    // 再描画のたびに購読し直さないよう、Flowは予定ごとに1度だけ作る。
    // 「読み込み中」と「削除された(家族が消したなど)」を見分けるため、届いたかどうかも持つ
    val scheduleFlow = remember(scheduleId) { viewModel.schedule(scheduleId).map { true to it } }
    val linkedFlow = remember(scheduleId) { viewModel.linkedSchedules(scheduleId) }
    val scheduleState by scheduleFlow.collectAsState(initial = false to null)
    val schedule = scheduleState.second
    val linked by linkedFlow.collectAsState(initial = emptyList())
    val todosFlow = remember(scheduleId) { viewModel.todos(scheduleId) }
    val todos by todosFlow.collectAsState(initial = emptyList())
    val checklistsFlow = remember(scheduleId) { viewModel.checklists(scheduleId) }
    val checklists by checklistsFlow.collectAsState(initial = emptyList())
    // 「チェックリストをつなげる」を出すかどうか(家族のチェックリストが1件でもあるときだけ)。
    val allChecklistsFlow = remember { viewModel.allChecklists() }
    val allChecklists by allChecklistsFlow.collectAsState(initial = emptyList())
    var showChecklistPicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val reminderPrefs = remember { ReminderPreferences(context) }
    var reminder by remember(scheduleId) { mutableStateOf(reminderPrefs.reminderOf(scheduleId)) }
    var showReminderPicker by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var editingTodoId by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("予定の詳細") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "戻る")
                    }
                },
                actions = {
                    IconButton(onClick = { onEdit(scheduleId) }) {
                        Icon(Icons.Default.Edit, contentDescription = "編集")
                    }
                    IconButton(onClick = { onCopy(scheduleId) }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "コピーして追加")
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "削除")
                    }
                    HelpAction(HelpTopic.ScheduleDetail)
                }
            )
        }
    ) { padding ->
        val current = schedule
        if (current == null && !scheduleState.first) {
            LoadingState(modifier = Modifier.fillMaxSize().padding(padding))
        } else if (current == null) {
            EmptyState(
                icon = Icons.Default.Delete,
                message = "この予定は削除されました",
                modifier = Modifier.fillMaxSize().padding(padding),
                secondaryActionLabel = "戻る",
                onSecondaryAction = onBack
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    // やることの追加欄に入力するとき、キーボードで隠れないようにする。
                    .consumeWindowInsets(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(Dimens.ScreenPadding),
                verticalArrangement = Arrangement.spacedBy(Dimens.ListGap)
            ) {
                InfoPanel {
                    Text(current.title, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "${current.date.format(dateFormatter)}  " +
                            current.timeRangeText(commonTimeFormatter, " 〜 "),
                        style = MaterialTheme.typography.bodyLarge.tabularNums(),
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (current.location.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.Place,
                                contentDescription = "場所",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                current.location,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                    // 通知(この端末だけ)。押すとその場で変えられる(保存はいらない)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(onClickLabel = "通知を変える") { showReminderPicker = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.Notifications,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            "通知: ${reminderLabel(reminder, current.date, current.startTime)}" +
                                (if (reminderPrefs.followsDefault(current.id)) "(いつもの通知・この端末)" else "(この端末)"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                    reminderWarning(reminder, current.date, current.startTime, current.allDay)?.let { warning ->
                        Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    // 最後に変えた人と時刻(家族が変えたことに気づけるように)
                    if (current.updatedAt > 0L) {
                        Text(
                            text = "最終更新: " + listOfNotNull(
                                current.updatedByName.takeIf { it.isNotBlank() }?.let { "${it}さん" },
                                java.time.format.DateTimeFormatter.ofPattern("M/d H:mm", Locale.JAPAN)
                                    .withZone(java.time.ZoneId.systemDefault())
                                    .format(java.time.Instant.ofEpochMilli(current.updatedAt))
                            ).joinToString(" "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // 工務店や祖父母など、アプリを使っていない人にLINEやメールで送る
                    TextButton(onClick = {
                        val text = buildString {
                            append(current.title).append("\n")
                            append(current.date.format(dateFormatter)).append(" ")
                            append(current.timeRangeText(commonTimeFormatter))
                            if (current.location.isNotBlank()) append("\n場所: ").append(current.location)
                            if (current.memo.isNotBlank()) append("\n").append(current.memo)
                        }
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_SUBJECT, current.title)
                            .putExtra(android.content.Intent.EXTRA_TEXT, text)
                        context.startActivity(android.content.Intent.createChooser(send, "予定を送る"))
                    }) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("文章で送る(LINE・メールなど)")
                    }
                    if (showReminderPicker) {
                        ReminderChooser(
                            current = reminder,
                            date = current.date,
                            startTime = current.startTime,
                            onDismiss = { showReminderPicker = false },
                            onPick = { picked ->
                                showReminderPicker = false
                                reminder = picked
                                reminderPrefs.setReminder(current.id, picked)
                                ReminderScheduler(context).schedule(current)
                                if (picked != null && !canPostNotifications(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        )
                    }
                    if (current.memo.isNotBlank()) {
                        CollapsibleMemo(current.memo)
                    }
                    if (isPhotoFeatureEnabled) {
                        PhotoGallery(urls = current.photoUrls)
                    }
                }

                // チェックリスト: 施主検査の表など、当日に見るもの。つながっていなければ見出しごと出さない。
                if (checklists.isNotEmpty()) {
                    SectionHeader("チェックリスト")
                    checklists.forEach { checklist ->
                        ChecklistCard(checklist, onClick = { onChecklistClick(checklist.id) })
                    }
                }
                if (allChecklists.any { it.scheduleId != scheduleId }) {
                    TextButton(onClick = { showChecklistPicker = true }) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("チェックリストをつなげる")
                    }
                }

                // やること: この予定に向けて準備すること。チェックはその場で切り替えられる。
                val openCount = todos.count { !it.done }
                SectionHeader(if (todos.isEmpty()) "やること" else "やること (未完了 $openCount / ${todos.size})")
                if (todos.isEmpty()) {
                    Text(
                        text = "やることはありません",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                } else {
                    Column {
                        todos.forEach { todo ->
                            key(todo.id) {
                                TodoRow(
                                    todo = todo,
                                    linkedSchedule = null,
                                    onToggle = { viewModel.setTodoDone(todo, it) },
                                    onClick = { editingTodoId = todo.id },
                                    onScheduleClick = null
                                )
                            }
                        }
                    }
                }
                TodoQuickAddField(
                    onAdd = { viewModel.addTodo(it, scheduleId) },
                    placeholder = "この予定のやることを追加"
                )

                SectionHeader("つながる予定 (${linked.size})")

                if (linked.isEmpty()) {
                    Text(
                        text = "リンクされた予定はありません",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    linked.forEach { l ->
                        LinkedScheduleRow(l, onClick = { onLinkedClick(l.id) })
                    }
                }
            }
        }
    }

    val editingTodo = editingTodoId?.let { id -> todos.firstOrNull { it.id == id } }
    if (editingTodo != null) {
        // リンク先の候補(予定一覧)は、シートを開いている間だけ購読する。
        val schedulesFlow = remember { viewModel.allSchedules() }
        val schedules by schedulesFlow.collectAsState(initial = emptyList())
        TodoEditSheet(
            initial = editingTodo,
            // 読み込み前でも「なし」と表示されないよう、今の予定を候補に含めておく。
            schedules = schedules.ifEmpty { listOfNotNull(schedule) },
            onDismiss = { editingTodoId = null },
            onSave = { viewModel.saveTodo(it); editingTodoId = null },
            onDelete = {
                val deleted = editingTodo
                viewModel.deleteTodo(deleted.id)
                editingTodoId = null
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    // 操作ボタン付きのスナックバーは既定では自動で消えないため、表示時間を指定する。
                    val result = snackbarHostState.showSnackbar(
                        "やることを削除しました",
                        actionLabel = "元に戻す",
                        duration = SnackbarDuration.Long
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.saveTodo(deleted)
                }
            }
        )
    }

    if (showChecklistPicker) {
        AlertDialog(
            onDismissRequest = { showChecklistPicker = false },
            title = { Text("つなげるチェックリスト") },
            text = {
                Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    allChecklists.filter { it.scheduleId != scheduleId }.forEach { checklist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable {
                                    showChecklistPicker = false
                                    viewModel.linkChecklist(checklist.id, scheduleId)
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Link,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 12.dp)
                            )
                            Column {
                                Text(checklist.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = if (checklist.scheduleId != null) "ほかの予定からこの予定へつなぎ替えます" else checklist.progressText(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showChecklistPicker = false }) { Text("閉じる") } }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("予定を削除しますか?") },
            text = { Text("つながる予定とのリンクも外れます(やること・チェックリストは残ります)。削除した直後なら、画面下の「元に戻す」で元どおりにできます。") },
            confirmButton = {
                DestructiveTextButton("削除") {
                    showDeleteConfirm = false
                    // 削除はアプリ全体の側で行う(すぐ前の画面に戻り、削除の完了を待たせない)
                    onDelete()
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("キャンセル")
                }
            }
        )
    }
}

@Composable
private fun LinkedScheduleRow(schedule: ScheduleEntity, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = Dimens.ListItemPaddingH, vertical = Dimens.ListItemPaddingV),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                Icons.Default.Link,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Column {
                Text(schedule.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "${schedule.date.format(dateFormatter)}  " +
                        schedule.timeRangeText(commonTimeFormatter, " 〜 "),
                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
