package com.example.schedulelink.ui.edit

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.Role
import com.example.schedulelink.ui.navigation.DeepLinks
import androidx.activity.compose.BackHandler
import com.example.schedulelink.ui.common.DestructiveTextButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.schedulelink.data.ScheduleEntity
import com.example.schedulelink.ui.help.HelpAction
import com.example.schedulelink.ui.help.HelpTopic
import com.example.schedulelink.ui.tag.TagPickerSection
import com.example.schedulelink.reminder.ReminderField
import com.example.schedulelink.reminder.ReminderPreferences
import com.example.schedulelink.reminder.ReminderScheduler
import com.example.schedulelink.ui.common.SaveBottomBar
import com.example.schedulelink.ui.common.PhotoAttachmentSection
import com.example.schedulelink.ui.common.PickerField
import com.example.schedulelink.ui.common.SectionHeader
import com.example.schedulelink.ui.common.ShiftDialogGroup
import com.example.schedulelink.ui.common.ShiftLinkedDialog
import com.example.schedulelink.ui.common.toShiftDialogItem
import com.example.schedulelink.ui.common.signedDays
import com.example.schedulelink.ui.common.commonTimeFormatter
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val dateFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日(E)", Locale.JAPAN)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScheduleEditScreen(
    scheduleId: String?,
    initialMilestoneId: String?,
    // MonthScreenで選択中の日付から直接この画面を開いたときに、日付欄をあらかじめ
    // その日にしておくための引数。新規作成時のみ使う(編集時は既存の日付を使う)。
    initialDate: LocalDate? = null,
    viewModel: ScheduleEditViewModel,
    onSaved: (String) -> Unit,
    onBack: () -> Unit,
    isPhotoFeatureEnabled: Boolean,
    // この予定をもとにコピーして作るとき、その予定のID(リンク・写真・やることはコピーしない)
    copyFromId: String? = null
) {
    var title by remember { mutableStateOf("") }
    var memo by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(initialDate ?: LocalDate.now()) }
    // 編集を始めた時点の日付。ここからの日数の差を、リンクした予定をずらす日数にする。
    var originalDate by remember { mutableStateOf<LocalDate?>(null) }
    // 保存時に「リンクした予定もずらすか」を聞くダイアログの中身(開いた時点の一覧で固定)。nullなら閉じている
    var shiftDialog by remember { mutableStateOf<List<ShiftDialogGroup>?>(null) }
    var saving by remember { mutableStateOf(false) }
    var startTime by remember { mutableStateOf(LocalTime.of(9, 0)) }
    var endTime by remember { mutableStateOf(LocalTime.of(10, 0)) }
    var linkedIds by remember { mutableStateOf(setOf<String>()) }
    var milestoneId by remember { mutableStateOf(initialMilestoneId) }
    var loaded by remember { mutableStateOf(scheduleId == null && copyFromId == null) }
    val context = LocalContext.current
    // 通知の選択はこの端末だけに保存する(家族には共有しない)
    val reminderPrefs = remember { ReminderPreferences(context) }
    // 新しい予定は、いつもの通知(設定していれば)から始める
    var reminder by remember {
        mutableStateOf((scheduleId ?: copyFromId)?.let { reminderPrefs.reminderOf(it) } ?: reminderPrefs.defaultReminder.takeIf { scheduleId == null })
    }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var showDatePicker by remember { mutableStateOf(false) }
    var showStartTimePicker by remember { mutableStateOf(false) }
    var showEndTimePicker by remember { mutableStateOf(false) }
    var showMilestonePicker by remember { mutableStateOf(false) }
    var existingPhotoUrls by remember { mutableStateOf<List<String>>(emptyList()) }
    var removedPhotoUrls by remember { mutableStateOf<List<String>>(emptyList()) }
    var tagIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingPhotoUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var repeat by remember { mutableStateOf(Repeat()) }
    var allDay by remember { mutableStateOf(false) }

    LaunchedEffect(copyFromId) {
        if (scheduleId == null && copyFromId != null) {
            viewModel.loadForEdit(copyFromId) { schedule, _ ->
                title = schedule.title
                memo = schedule.memo
                location = schedule.location
                date = schedule.date
                startTime = schedule.startTime
                allDay = schedule.allDay
                endTime = schedule.endTime
                milestoneId = schedule.milestoneId
                tagIds = schedule.tagIds
                loaded = true
            }
        }
    }

    // 他のアプリの「共有」から来たとき: 1行目をタイトル、全文をメモに入れ、日付・時刻が読めれば入れておく
    LaunchedEffect(Unit) {
        if (scheduleId != null || copyFromId != null) return@LaunchedEffect
        val shared = DeepLinks.sharedText.value ?: return@LaunchedEffect
        DeepLinks.sharedText.value = null
        val guess = guessFromSharedText(shared)
        title = guess.title
        memo = shared.trim()
        guess.date?.let { date = it }
        guess.start?.let { start ->
            startTime = start
            endTime = if (start.isAfter(LocalTime.of(22, 59))) LocalTime.of(23, 59) else start.plusHours(1)
        }
    }

    LaunchedEffect(scheduleId) {
        if (scheduleId != null) {
            viewModel.loadForEdit(scheduleId) { schedule, links ->
                title = schedule.title
                memo = schedule.memo
                location = schedule.location
                date = schedule.date
                originalDate = schedule.date
                startTime = schedule.startTime
                allDay = schedule.allDay
                endTime = schedule.endTime
                linkedIds = links
                milestoneId = schedule.milestoneId
                existingPhotoUrls = schedule.photoUrls
                tagIds = schedule.tagIds
                loaded = true
            }
        }
    }

    // 入力を変えたかどうか(戻るときに、捨ててよいか確かめるため)。読み込みが済んだ時点の内容と比べる。
    val formState = listOf(title, memo, location, date, startTime, endTime, linkedIds, milestoneId, tagIds, pendingPhotoUris, removedPhotoUrls, reminder, repeat, allDay)
    var baseline by remember { mutableStateOf<List<Any?>?>(null) }
    LaunchedEffect(loaded) { if (loaded && baseline == null) baseline = formState }
    val isDirty = baseline != null && formState != baseline
    var showDiscardConfirm by remember { mutableStateOf(false) }
    fun tryBack() {
        if (isDirty && !saving) showDiscardConfirm = true else onBack()
    }
    BackHandler(enabled = isDirty && !saving) { showDiscardConfirm = true }

    val allSchedules by viewModel.allSchedules.collectAsState()
    val candidateLinks = allSchedules.filter { it.id != scheduleId }
    val allMilestones by viewModel.allMilestones.collectAsState()
    val allGoals by viewModel.allGoals.collectAsState()
    var showLinkPicker by remember { mutableStateOf(false) }

    // 編集時に日付を変え、リンクした予定(いまチェックが入っている予定)があれば、保存時に
    // 同じ日数ずらすかをダイアログで聞く。
    val dayShift = originalDate?.let { ChronoUnit.DAYS.between(it, date) } ?: 0L
    val shiftTargets = candidateLinks.filter { it.id in linkedIds }
    val canShiftLinked = scheduleId != null && dayShift != 0L && shiftTargets.isNotEmpty()
    val selectedMilestoneTitle = allMilestones.firstOrNull { it.id == milestoneId }?.title ?: "なし"

    // 入力を直したら、固定バーに出ている検証エラーを消す(直したのに赤いまま残らないように)。
    LaunchedEffect(title, date, startTime, endTime, allDay) { errorMessage = null }

    // 保存の本体。ダイアログの各ボタンと、ダイアログを出さないときの両方から呼ぶ。
    fun save(shiftIds: Set<String>, shiftDays: Long) {
        saving = true
        val schedule = ScheduleEntity(
            id = scheduleId ?: "",
            title = title.trim(),
            memo = memo.trim(),
            location = location.trim(),
            date = date,
            // 終日は0:00〜23:59として保存する(並び順で一日の先頭に来る)
            startTime = if (allDay) LocalTime.MIDNIGHT else startTime,
            endTime = if (allDay) LocalTime.of(23, 59) else endTime,
            allDay = allDay,
            milestoneId = milestoneId,
            photoUrls = existingPhotoUrls,
            tagIds = tagIds
        )
        viewModel.save(schedule, linkedIds, pendingPhotoUris, removedPhotoUrls, shiftIds, shiftDays, onError = {
            saving = false
            errorMessage = "保存できませんでした。通信状態を確かめて、もう一度お試しください"
        }) {
            if (shiftDays != 0L && shiftIds.isNotEmpty()) {
                Toast.makeText(
                    context,
                    "リンクした予定 ${shiftIds.size}件の日付を${signedDays(shiftDays)}ずらしました",
                    Toast.LENGTH_SHORT
                ).show()
            }
            reminderPrefs.setReminder(it, reminder)
            ReminderScheduler(context).schedule(schedule.copy(id = it))
            // くり返し: 2回目以降をまとめて作る(通知も同じものを付ける)
            val repeatDates = if (scheduleId == null) repeat.followingDates(date) else emptyList()
            if (repeatDates.isNotEmpty()) {
                viewModel.createRepeats(schedule.copy(id = "", photoUrls = emptyList()), repeatDates).forEach { copy ->
                    reminderPrefs.setReminder(copy.id, reminder)
                    ReminderScheduler(context).schedule(copy)
                }
                Toast.makeText(context, "くり返しの予定をほかに${repeatDates.size}件作りました", Toast.LENGTH_SHORT).show()
            }
            onSaved(it)
        }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        bottomBar = {
            if (loaded) {
            SaveBottomBar(onSave = {
                        when {
                            title.isBlank() -> errorMessage = "タイトルを入力してください"
                            !allDay && !endTime.isAfter(startTime) -> errorMessage = "終了時刻は開始時刻より後にしてください"
                            canShiftLinked -> {
                                errorMessage = null
                                shiftDialog = listOf(ShiftDialogGroup(null, shiftTargets.map { it.toShiftDialogItem(dayShift) }))
                            }
                            else -> {
                                errorMessage = null
                                save(emptySet(), 0L)
                            }
                        }
        }, errorMessage = errorMessage, enabled = !saving)
        }
        },
        topBar = {
            TopAppBar(
                actions = { HelpAction(HelpTopic.ScheduleEdit) },
                title = {
                    Text(
                        when {
                            scheduleId != null -> "予定を編集"
                            copyFromId != null -> "予定をコピー"
                            else -> "予定を追加"
                        }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { tryBack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "戻る")
                    }
                }
            )
        }
    ) { padding ->
        if (!loaded) {
            Box(modifier = Modifier.fillMaxSize().padding(padding))
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("タイトル") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                PickerField(
                    label = "日付",
                    value = date.format(dateFormatter),
                    icon = Icons.Outlined.CalendarMonth,
                    onClick = { showDatePicker = true }
                )
                if (copyFromId != null && scheduleId == null) {
                    Text(
                        "コピー元と同じ日付です。必要なら変えてください(つながる予定・写真・やることはコピーしません)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // 終日: 引き渡し日や工事の期間など、時刻のない予定
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(value = allDay, role = Role.Switch, onValueChange = { on ->
                            allDay = on
                            // 終日の予定を時刻ありに戻したときは、0:00〜23:59のままにせず9:00〜10:00にする
                            if (!on && startTime == LocalTime.MIDNIGHT && endTime == LocalTime.of(23, 59)) {
                                startTime = LocalTime.of(9, 0)
                                endTime = LocalTime.of(10, 0)
                            }
                        }),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("終日(時刻を決めない)", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = allDay, onCheckedChange = null)
                }
                if (!allDay) Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PickerField(
                        label = "開始",
                        value = startTime.format(commonTimeFormatter),
                        icon = Icons.Outlined.Schedule,
                        onClick = { showStartTimePicker = true },
                        modifier = Modifier.weight(1f)
                    )
                    PickerField(
                        label = "終了",
                        value = endTime.format(commonTimeFormatter),
                        icon = Icons.Outlined.Schedule,
                        onClick = { showEndTimePicker = true },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (!allDay && !endTime.isAfter(startTime)) {
                    Text(
                        text = "終了時刻は開始時刻より後にしてください",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                ReminderField(reminder = reminder, date = date, startTime = startTime, onChange = { reminder = it }, allDay = allDay)
                // くり返しは新しく作るときだけ(作った後は1件ずつの予定になる)
                if (scheduleId == null) {
                    RepeatField(repeat = repeat, date = date, onChange = { repeat = it })
                }

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("場所(どこで)") },
                    leadingIcon = { Icon(Icons.Outlined.Place, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("メモ") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )

                TagPickerSection(selectedIds = tagIds, onChange = { tagIds = it })

                PickerField(
                    label = "所属する中日程",
                    value = selectedMilestoneTitle,
                    icon = Icons.Outlined.Flag,
                    onClick = { showMilestonePicker = true }
                )

                if (isPhotoFeatureEnabled) {
                    PhotoAttachmentSection(
                        existingUrls = existingPhotoUrls,
                        pendingUris = pendingPhotoUris,
                        onAdd = { uris -> pendingPhotoUris = pendingPhotoUris + uris },
                        onRemoveExisting = { url ->
                            existingPhotoUrls = existingPhotoUrls - url
                            removedPhotoUrls = removedPhotoUrls + url
                        },
                        onRemovePending = { uri -> pendingPhotoUris = pendingPhotoUris - uri }
                    )
                }

                SectionHeader("つながる予定")

                // フォームにはリンク中の予定だけを出し、選ぶのはシートで行う(中日程ごとにまとめて探せる)。
                // 日付を変えて保存するときは、ずらすかどうかを保存時のダイアログで選ぶ。
                LinkedSchedulesSummary(
                    linked = candidateLinks.filter { it.id in linkedIds },
                    hasCandidates = candidateLinks.isNotEmpty(),
                    onRemove = { id -> linkedIds = linkedIds - id },
                    onOpenPicker = { showLinkPicker = true }
                )

            }
        }
    }

    if (showLinkPicker) {
        LinkPickerSheet(
            candidates = candidateLinks,
            goals = allGoals,
            milestones = allMilestones,
            currentMilestoneId = milestoneId,
            linkedIds = linkedIds,
            onToggle = { id, checked -> linkedIds = if (checked) linkedIds + id else linkedIds - id },
            onDismiss = { showLinkPicker = false }
        )
    }

    shiftDialog?.let { groups ->
        ShiftLinkedDialog(
            title = "リンクした予定もずらしますか？",
            days = dayShift,
            groups = groups,
            onSave = { selected ->
                shiftDialog = null
                save(selected.first(), dayShift)
            },
            onCancel = { shiftDialog = null }
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("キャンセル") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("保存せずに戻りますか？") },
            text = { Text("入力した内容は保存されません。") },
            confirmButton = {
                DestructiveTextButton("保存せずに戻る") {
                    showDiscardConfirm = false
                    onBack()
                }
            },
            dismissButton = { TextButton(onClick = { showDiscardConfirm = false }) { Text("編集を続ける") } }
        )
    }

    if (showStartTimePicker) {
        val state = rememberTimePickerState(
            initialHour = startTime.hour,
            initialMinute = startTime.minute,
            is24Hour = true
        )
        TimePickerDialog(
            title = "開始時刻",
            state = state,
            onDismiss = { showStartTimePicker = false },
            onConfirm = {
                // 開始を動かしたら、予定の長さを保ったまま終了も一緒に動かす(日をまたぐときは23:59まで)。
                val newStart = LocalTime.of(state.hour, state.minute)
                val length = java.time.Duration.between(startTime, endTime)
                if (!length.isNegative && !length.isZero) {
                    val newEnd = newStart.plus(length)
                    endTime = if (newEnd.isBefore(newStart)) LocalTime.of(23, 59) else newEnd
                }
                startTime = newStart
                showStartTimePicker = false
            }
        )
    }

    if (showEndTimePicker) {
        val state = rememberTimePickerState(
            initialHour = endTime.hour,
            initialMinute = endTime.minute,
            is24Hour = true
        )
        TimePickerDialog(
            title = "終了時刻",
            state = state,
            onDismiss = { showEndTimePicker = false },
            onConfirm = {
                endTime = LocalTime.of(state.hour, state.minute)
                showEndTimePicker = false
            }
        )
    }

    if (showMilestonePicker) {
        AlertDialog(
            onDismissRequest = { showMilestonePicker = false },
            title = { Text("所属する中日程を選択") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                milestoneId = null
                                showMilestonePicker = false
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = milestoneId == null, onClick = {
                            milestoneId = null
                            showMilestonePicker = false
                        })
                        Text("なし")
                    }
                    allMilestones.forEach { milestone ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    milestoneId = milestone.id
                                    showMilestonePicker = false
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = milestoneId == milestone.id, onClick = {
                                milestoneId = milestone.id
                                showMilestonePicker = false
                            })
                            Text(milestone.title)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMilestonePicker = false }) { Text("閉じる") }
            }
        )
    }
}
