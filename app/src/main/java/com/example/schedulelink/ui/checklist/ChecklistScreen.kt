package com.example.schedulelink.ui.checklist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.schedulelink.data.ChecklistEntity
import com.example.schedulelink.data.ChecklistFinding
import com.example.schedulelink.data.ChecklistHeader
import com.example.schedulelink.data.ChecklistItem
import com.example.schedulelink.data.ChecklistRepository
import com.example.schedulelink.data.ChecklistSection
import com.example.schedulelink.data.newChecklistId
import com.example.schedulelink.data.PhotoStorageRepository
import com.example.schedulelink.data.TodoEntity
import com.example.schedulelink.data.TodoRepository
import com.example.schedulelink.ui.common.PhotoAttachmentSection
import com.example.schedulelink.ui.common.PhotoGallery
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import com.example.schedulelink.data.ScheduleEntity
import com.example.schedulelink.data.ScheduleRepository
import com.example.schedulelink.ui.todo.SchedulePickerDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material.icons.filled.Link
import androidx.compose.ui.text.style.TextOverflow
import com.example.schedulelink.ui.common.AppProgressBar
import com.example.schedulelink.ui.common.DestructiveTextButton
import com.example.schedulelink.ui.common.EmptyState
import com.example.schedulelink.ui.common.InfoPanel
import com.example.schedulelink.ui.common.LoadingState
import com.example.schedulelink.ui.common.SelectableChip
import com.example.schedulelink.ui.help.HelpAction
import com.example.schedulelink.ui.help.HelpTopic
import com.example.schedulelink.ui.theme.Dimens
import com.example.schedulelink.ui.theme.LocalIsDarkTheme
import com.example.schedulelink.ui.theme.tabularNums
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CancellationException

/** 項目の編集シートで扱う対象(区分ID・項目。項目がnullなら新しく追加)。 */
private data class ItemEdit(val sectionId: String, val item: ChecklistItem?)

/**
 * 紙のチェックリスト(施主検査など)をそのまま再現した画面。
 * 見出し欄 → 「★ 特に確認」の赤い帯 → 番号つきの区分(帯・チェック項目・メモ欄) → 指摘事項まとめ → 注記、の順に並べる。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChecklistScreen(
    repository: ChecklistRepository,
    scheduleRepository: ScheduleRepository,
    todoRepository: TodoRepository,
    photoStorageRepository: PhotoStorageRepository,
    isPhotoFeatureEnabled: Boolean,
    checklistId: String,
    onScheduleClick: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    fun share(subject: String, text: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, subject))
    }
    // 読み込み前(false to null)と、削除済み(true to null)を分ける。
    val state by remember(checklistId) {
        repository.checklist(checklistId).map<ChecklistEntity?, Pair<Boolean, ChecklistEntity?>> { true to it }
    }.collectAsState(initial = false to null)
    val (loaded, checklist) = state
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    // 上に貼りつく行の高さ。ジャンプしたとき、帯がその下に隠れないようにずらす。
    var navHeight by remember { mutableIntStateOf(0) }

    var showMenu by remember { mutableStateOf(false) }
    var editHeader by remember { mutableStateOf(false) }
    var itemEdit by remember { mutableStateOf<ItemEdit?>(null) }
    var findingEdit by remember { mutableStateOf<ChecklistFinding?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showSchedulePicker by remember { mutableStateOf(false) }
    // つなげた予定(題名の下に出す)。削除済みならnullになり、何も出さない。
    val linkedScheduleId = checklist?.scheduleId
    val linkedSchedule by remember(linkedScheduleId) {
        linkedScheduleId?.let { scheduleRepository.scheduleById(it) } ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = null)
    // 「未確認だけ」: 切り替えた時点で確認済みだった項目だけを隠す(押した直後に行が消えて押し間違えないように)。
    var hiddenIds by rememberSaveable { mutableStateOf<List<String>?>(null) }

    fun failed() {
        scope.launch { snackbar.showSnackbar("保存できませんでした。通信状態を確かめてください") }
    }
    fun launchSafely(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(checklist?.title ?: "チェックリスト", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "戻る") }
                },
                actions = {
                    HelpAction(HelpTopic.Checklist)
                    if (checklist != null) {
                        IconButton(onClick = { showMenu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "その他") }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (linkedSchedule == null) "予定とつなげる" else "つなげる予定を変える") },
                                onClick = { showMenu = false; showSchedulePicker = true }
                            )
                            DropdownMenuItem(
                                text = { Text("指摘事項を文章で送る(LINE・メールなど)") },
                                onClick = { showMenu = false; share("${checklist.title} 指摘事項", findingsShareText(checklist)) }
                            )
                            DropdownMenuItem(
                                text = { Text("チェックリスト全体を文章で送る") },
                                onClick = { showMenu = false; share(checklist.title, checklistExportText(checklist)) }
                            )
                            DropdownMenuItem(
                                text = { Text("題名・見出しを編集") },
                                onClick = { showMenu = false; editHeader = true }
                            )
                            DropdownMenuItem(
                                text = { Text("このチェックリストを削除", color = MaterialTheme.colorScheme.error) },
                                onClick = { showMenu = false; confirmDelete = true }
                            )
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        when {
            !loaded -> LoadingState(Modifier.fillMaxSize().padding(padding))
            checklist == null -> EmptyState(
                icon = Icons.Default.Checklist,
                message = "このチェックリストは削除されました",
                modifier = Modifier.fillMaxSize().padding(padding)
            )
            else -> {
                // 隠すのは、切り替えた時点で確認済みで、今も確認済みのものだけ(家族が外したら出す)。
                val hidden = hiddenIds?.filter { checklist.checks[it] == true }?.toSet()
                // ジャンプ用に、各区分の帯がリストの何番目かを数えながら並べる。
                val sectionIndex = mutableMapOf<String, Int>()
                var count = 2 // 見出し欄、ジャンプ・進み具合の行
                checklist.sections.forEach { section ->
                    sectionIndex[section.id] = count
                    val visible = section.items.count { hidden == null || it.id !in hidden }
                    count += 1 + (if (section.note.isNotBlank()) 1 else 0) + visible.coerceAtLeast(1) + 2
                }
                val findingsIndex = count

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    item(key = "header") {
                        HeaderBlock(
                            checklist,
                            linkedSchedule = linkedSchedule,
                            onScheduleClick = onScheduleClick,
                            onEdit = { editHeader = true }
                        )
                    }
                    stickyHeader(key = "nav") {
                        NavBar(
                            checklist = checklist,
                            filterOn = hiddenIds != null,
                            onFilterChange = { on ->
                                hiddenIds = if (on) checklist.checks.filterValues { it }.keys.toList() else null
                            },
                            onJump = { target ->
                                val index = if (target == null) findingsIndex else sectionIndex[target]
                                if (index != null) scope.launch { listState.animateScrollToItem(index, -navHeight) }
                            },
                            modifier = Modifier.onSizeChanged { navHeight = it.height }
                        )
                    }
                    checklist.sections.forEach { section ->
                        item(key = "band_" + section.id) {
                            SectionBand(section, checked = section.items.count { checklist.checks[it.id] == true })
                        }
                        if (section.note.isNotBlank()) {
                            item(key = "note_" + section.id) {
                                Text(
                                    text = section.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp)
                                )
                            }
                        }
                        val visibleItems = section.items.filter { hidden == null || it.id !in hidden }
                        if (visibleItems.isEmpty()) {
                            item(key = "empty_" + section.id) {
                                Text(
                                    text = if (section.items.isEmpty()) "項目がありません" else "すべて確認済みです",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 12.dp)
                                )
                            }
                        }
                        items(visibleItems, key = { "item_" + it.id }) { item ->
                            CheckRow(
                                item = item,
                                checked = checklist.checks[item.id] == true,
                                onCheckedChange = { checked ->
                                    launchSafely { repository.setChecked(checklist.id, item.id, checked) }
                                },
                                onLongClick = { itemEdit = ItemEdit(section.id, item) }
                            )
                        }
                        item(key = "add_" + section.id) {
                            TextButton(
                                onClick = { itemEdit = ItemEdit(section.id, null) },
                                modifier = Modifier.padding(start = 8.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("項目を追加")
                            }
                        }
                        item(key = "memo_" + section.id) {
                            MemoBox(
                                remote = checklist.memos[section.id].orEmpty(),
                                label = "${section.title}のメモ",
                                onSave = { text -> repository.setMemo(checklist.id, section.id, text) }
                            )
                        }
                    }
                    item(key = "findings_band") {
                        FindingsBand(count = checklist.findings.size)
                    }
                    if (checklist.findingsNote.isNotBlank()) {
                        item(key = "findings_note") {
                            Text(
                                text = checklist.findingsNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp)
                            )
                        }
                    }
                    if (checklist.findings.isEmpty()) {
                        item(key = "findings_empty") {
                            Text(
                                text = "まだ指摘はありません。気づいたことがあれば下のボタンで記録します",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)
                            )
                        }
                    }
                    items(checklist.findings, key = { "finding_" + it.id }) { finding ->
                        FindingCard(
                            finding = finding,
                            onClick = { findingEdit = finding },
                            onRecheckedChange = { checked ->
                                launchSafely { repository.setFindingRechecked(checklist.id, finding.id, checked) }
                            }
                        )
                    }
                    item(key = "findings_add") {
                        OutlinedButton(
                            onClick = {
                                val nextNo = (checklist.findings.maxOfOrNull { it.no } ?: 0) + 1
                                findingEdit = ChecklistFinding(id = "", no = nextNo)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("指摘を追加")
                        }
                    }
                    if (checklist.footnote.isNotBlank()) {
                        item(key = "footnote") {
                            Text(
                                text = checklist.footnote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    val current = checklist
    if (current != null) {
        if (editHeader) {
            HeaderEditSheet(
                title = current.title,
                header = current.header,
                onDismiss = { editHeader = false },
                onSave = { title, header ->
                    editHeader = false
                    launchSafely { repository.setTitleAndHeader(current.id, title, header) }
                }
            )
        }
        itemEdit?.let { edit ->
            ItemEditSheet(
                initial = edit.item?.text.orEmpty(),
                isNew = edit.item == null,
                onDismiss = { itemEdit = null },
                onSave = { text ->
                    itemEdit = null
                    launchSafely {
                        repository.updateSections(current.id) { sections ->
                            sections.map { section ->
                                if (section.id != edit.sectionId) {
                                    section
                                } else if (edit.item == null) {
                                    section.copy(items = section.items + ChecklistItem(id = newChecklistId(), text = text))
                                } else {
                                    section.copy(items = section.items.map { if (it.id == edit.item.id) it.copy(text = text) else it })
                                }
                            }
                        }
                    }
                },
                onDelete = edit.item?.let { item ->
                    {
                        itemEdit = null
                        launchSafely {
                            repository.updateSections(current.id) { sections ->
                                sections.map { section -> section.copy(items = section.items.filter { it.id != item.id }) }
                            }
                        }
                    }
                }
            )
        }
        findingEdit?.let { finding ->
            FindingEditSheet(
                initial = finding,
                isPhotoFeatureEnabled = isPhotoFeatureEnabled,
                onDismiss = { findingEdit = null },
                onSave = { updated, newPhotos, removedPhotos ->
                    findingEdit = null
                    launchSafely {
                        val isNew = updated.id.isBlank()
                        val withId = if (isNew) updated.copy(id = newChecklistId(), photoUrls = emptyList()) else updated
                        // 先に文字だけ保存し(写真の送信に時間がかかっても内容が残るように)、写真はあとから足す。
                        // 既存の指摘は文字の欄だけ、写真は写真の欄だけを書き換え、家族の変更を消さない。
                        if (isNew) repository.saveFinding(current.id, withId) else repository.updateFindingText(current.id, withId)
                        if (newPhotos.isNotEmpty() || removedPhotos.isNotEmpty()) {
                            if (newPhotos.isNotEmpty()) scope.launch { snackbar.showSnackbar("写真を送っています…") }
                            val uploaded = newPhotos.map { uri -> photoStorageRepository.upload("checklists", current.id, uri) }
                            repository.updateFindingPhotos(current.id, withId.id, add = uploaded, remove = removedPhotos)
                            removedPhotos.forEach { photoStorageRepository.delete(it) }
                            if (newPhotos.isNotEmpty()) {
                                snackbar.currentSnackbarData?.dismiss()
                                scope.launch { snackbar.showSnackbar("写真を保存しました") }
                            }
                        }
                    }
                },
                onMakeTodo = if (finding.id.isBlank()) null else {
                    { target ->
                        findingEdit = null
                        launchSafely {
                            // 編集中の内容も指摘として残す(写真は追加前のまま)
                            repository.updateFindingText(current.id, target)
                            todoRepository.saveTodo(
                                TodoEntity(
                                    title = "指摘No.${target.no} " + listOf(target.place, target.content).filter { it.isNotBlank() }.joinToString("："),
                                    memo = listOfNotNull(
                                        target.action.takeIf { it.isNotBlank() }?.let { "対応・期限: $it" },
                                        "(${current.title}の指摘事項から作成)"
                                    ).joinToString("\n"),
                                    scheduleId = current.scheduleId
                                )
                            )
                            scope.launch { snackbar.showSnackbar("やることに追加しました") }
                        }
                    }
                },
                onDelete = if (finding.id.isBlank()) null else {
                    {
                        findingEdit = null
                        launchSafely { repository.deleteFinding(current.id, finding.id) }
                    }
                }
            )
        }
        if (showSchedulePicker) {
            val schedules by remember { scheduleRepository.allSchedules() }.collectAsState(initial = emptyList())
            SchedulePickerDialog(
                schedules = schedules,
                selectedId = current.scheduleId,
                title = "つなげる予定",
                onSelect = { id ->
                    showSchedulePicker = false
                    launchSafely { repository.setScheduleId(current.id, id) }
                },
                onDismiss = { showSchedulePicker = false }
            )
        }
        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("チェックリストを削除しますか？") },
                text = { Text("「${current.title}」のチェック・メモ・指摘事項もすべて消えます。家族の端末からも消え、元に戻せません。") },
                confirmButton = {
                    DestructiveTextButton("削除") {
                        confirmDelete = false
                        onBack()
                        repository.delete(current.id)
                    }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("キャンセル") } }
            )
        }
    }
}

/** 題名と、物件・検査日時などの見出し欄。 */
@Composable
private fun HeaderBlock(
    checklist: ChecklistEntity,
    linkedSchedule: ScheduleEntity?,
    onScheduleClick: (String) -> Unit,
    onEdit: () -> Unit
) {
    Column(
        modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = checklist.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() }
        )
        if (linkedSchedule != null) {
            AssistChip(
                onClick = { onScheduleClick(linkedSchedule.id) },
                label = {
                    Text(
                        "${linkedSchedule.date.format(chipDateFormatter)} ${linkedSchedule.title}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = { Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.semantics { contentDescription = "つなげた予定「${linkedSchedule.title}」を開く" }
            )
        }
        InfoPanel {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HeaderRow("物件", checklist.header.property)
                    HeaderRow("検査日時", checklist.header.dateTime)
                    HeaderRow("天候", checklist.header.weather)
                    HeaderRow("施主", checklist.header.owner)
                    HeaderRow("施工者", checklist.header.builder)
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = "見出しを編集")
                }
            }
        }
    }
}

@Composable
private fun HeaderRow(label: String, value: String) {
    Row {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp).padding(top = 2.dp)
        )
        Text(
            text = value.ifBlank { "未入力" },
            style = MaterialTheme.typography.bodyLarge,
            color = if (value.isBlank()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
        )
    }
}

/** 画面の上に貼りつく行: 全体の進み具合・「未確認だけ」・区分へのジャンプ。 */
@Composable
private fun NavBar(
    checklist: ChecklistEntity,
    filterOn: Boolean,
    onFilterChange: (Boolean) -> Unit,
    onJump: (sectionId: String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val total = checklist.totalCount
    val checked = checklist.checkedCount
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Dimens.ScreenPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$checked / $total 確認済み",
                style = MaterialTheme.typography.labelLarge.tabularNums(),
                modifier = Modifier.weight(1f)
            )
            SelectableChip(selected = filterOn, onClick = { onFilterChange(!filterOn) }, label = "未確認だけ")
        }
        AppProgressBar(
            ratio = if (total == 0) 0f else checked.toFloat() / total,
            modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(checklist.sections, key = { it.id }) { section ->
                val done = section.items.isNotEmpty() && section.items.all { checklist.checks[it.id] == true }
                SelectableChip(selected = done, onClick = { onJump(section.id) }, label = shortLabel(section.title))
            }
            item(key = "findings") {
                SelectableChip(selected = false, onClick = { onJump(null) }, label = "指摘")
            }
        }
    }
}

/** ジャンプ用の短い名前(「1. 玄関・ポーチ」→「1 玄関」、「★ 特に確認…」→「★」)。 */
private fun shortLabel(title: String): String {
    if (title.startsWith("★") || title.startsWith("☆")) return "★ 特に確認"
    val number = Regex("^(\\d+)[.．、]?\\s*").find(title)
    val rest = number?.let { title.substring(it.range.last + 1) } ?: title
    val name = rest.split('・', '（', '(', ' ', '　').firstOrNull { it.isNotBlank() } ?: rest
    return listOfNotNull(number?.groupValues?.get(1), name.take(6)).joinToString(" ")
}

/** 帯の色。★は赤、番号つきは濃いグレー(PDFの見た目に合わせる。暗い画面では明るすぎない色にする)。 */
@Composable
private fun bandColors(important: Boolean): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalIsDarkTheme.current
    return when {
        important && !dark -> scheme.error to scheme.onError
        important -> scheme.errorContainer to scheme.onErrorContainer
        !dark -> scheme.inverseSurface to scheme.inverseOnSurface
        else -> scheme.surfaceContainerHighest to scheme.onSurface
    }
}

@Composable
private fun Band(text: String, important: Boolean, trailing: String?, trailingDescription: String?) {
    val (container, content) = bandColors(important)
    Row(
        modifier = Modifier
            .padding(start = Dimens.ScreenPadding, end = Dimens.ScreenPadding, top = 24.dp, bottom = 4.dp)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(container)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = content,
            modifier = Modifier.weight(1f).semantics { heading() }
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelLarge.tabularNums(),
                color = content,
                modifier = Modifier.padding(start = 8.dp).semantics { contentDescription = trailingDescription ?: trailing }
            )
        }
    }
}

@Composable
private fun SectionBand(section: ChecklistSection, checked: Int) {
    val total = section.items.size
    Band(
        text = section.title,
        important = section.important,
        trailing = if (total > 0) "$checked/$total" else null,
        trailingDescription = "${total}項目中${checked}項目確認済み"
    )
}

@Composable
private fun FindingsBand(count: Int) {
    Band(text = "指摘事項まとめ", important = false, trailing = if (count > 0) "${count}件" else null, trailingDescription = null)
}

/** チェック項目の1行。行のどこを押してもチェックでき、長押しで編集する。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CheckRow(
    item: ChecklistItem,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onLongClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .combinedClickable(
                role = Role.Checkbox,
                onClickLabel = if (checked) "確認済みを外す" else "確認済みにする",
                onLongClickLabel = "この項目を編集",
                onLongClick = onLongClick,
                onClick = { onCheckedChange(!checked) }
            )
            .semantics { contentDescription = checklistPlain(item.text) + if (checked) "、確認済み" else "、未確認" }
            .padding(start = 4.dp, end = Dimens.ScreenPadding),
        verticalAlignment = Alignment.Top
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp).size(24.dp))
        Text(
            text = checklistMarkup(item.text),
            style = MaterialTheme.typography.bodyLarge,
            // 確認済みでも型番を読み返せるよう、取り消し線は引かず色だけ薄くする。
            color = if (checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(vertical = 12.dp)
        )
    }
}

/**
 * 区分ごとのメモ欄(PDFの点線の枠)。その場で書け、打ち終えて少したつか欄を離れたときに保存する。
 * 書いている間は、家族の端末からの変更で文字が書き換わらないようにする。
 */
@Composable
private fun MemoBox(remote: String, label: String, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(remote) }
    var focused by remember { mutableStateOf(false) }
    var lastSaved by remember { mutableStateOf(remote) }
    LaunchedEffect(remote) {
        if (!focused) {
            text = remote
            lastSaved = remote
        }
    }
    LaunchedEffect(text) {
        if (text == lastSaved) return@LaunchedEffect
        delay(800)
        lastSaved = text
        onSave(text)
    }
    // 打ち終えてすぐ画面を離れた(またはスクロールで見えなくなった)ときも、書いた分を残す。
    val currentOnSave by rememberUpdatedState(onSave)
    DisposableEffect(Unit) {
        onDispose {
            if (text != lastSaved) {
                lastSaved = text
                currentOnSave(text)
            }
        }
    }
    val outline = MaterialTheme.colorScheme.outlineVariant
    val background = MaterialTheme.colorScheme.surfaceContainerLow
    Column(
        modifier = Modifier
            .padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp)
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .drawBehind {
                val radius = CornerRadius(4.dp.toPx())
                drawRoundRect(background, cornerRadius = radius)
                drawRoundRect(
                    color = outline,
                    cornerRadius = radius,
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                    )
                )
            }
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text("メモ：", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 24.dp)
                .semantics { contentDescription = label }
                .onFocusChanged { state ->
                    val wasFocused = focused
                    focused = state.isFocused
                    if (wasFocused && !state.isFocused && text != lastSaved) {
                        lastSaved = text
                        onSave(text)
                    }
                }
        )
    }
}

/** 指摘事項の1件。表の列(No.・場所・内容・対応・期限・再確認)を1枚のカードにまとめる。 */
@Composable
private fun FindingCard(finding: ChecklistFinding, onClick: () -> Unit, onRecheckedChange: (Boolean) -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.ScreenPadding, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "No.${finding.no}",
                        style = MaterialTheme.typography.labelLarge.tabularNums(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(finding.place.ifBlank { "場所未入力" }, style = MaterialTheme.typography.titleSmall)
                }
                if (finding.content.isNotBlank()) {
                    Text(finding.content, style = MaterialTheme.typography.bodyLarge)
                }
                if (finding.action.isNotBlank()) {
                    Text(
                        "対応・期限：${finding.action}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (finding.photoUrls.isNotEmpty()) {
                    PhotoGallery(urls = finding.photoUrls, modifier = Modifier.padding(top = 4.dp))
                }
            }
            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .toggleable(value = finding.rechecked, role = Role.Checkbox, onValueChange = onRecheckedChange)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = finding.rechecked, onCheckedChange = null)
                Text("再確認 済", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

/** シートの共通の形(題名・入力欄・削除/キャンセル/保存)。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditSheet(
    title: String,
    canSave: Boolean,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    fun closeThen(action: () -> Unit) {
        if (closing) return
        closing = true
        scope.launch { sheetState.hide() }.invokeOnCompletion { cause -> if (cause == null) action() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding)
                .padding(bottom = Dimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.FormGap)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) DestructiveTextButton("削除") { closeThen(onDelete) }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = { closeThen(onDismiss) }) { Text("キャンセル") }
                Spacer(modifier = Modifier.width(8.dp))
                Button(onClick = { closeThen(onSave) }, enabled = canSave) { Text("保存") }
            }
        }
    }
}

@Composable
private fun HeaderEditSheet(
    title: String,
    header: ChecklistHeader,
    onDismiss: () -> Unit,
    onSave: (String, ChecklistHeader) -> Unit
) {
    var newTitle by remember { mutableStateOf(title) }
    var property by remember { mutableStateOf(header.property) }
    var dateTime by remember { mutableStateOf(header.dateTime) }
    var weather by remember { mutableStateOf(header.weather) }
    var owner by remember { mutableStateOf(header.owner) }
    var builder by remember { mutableStateOf(header.builder) }
    EditSheet(
        title = "題名・見出しを編集",
        canSave = newTitle.isNotBlank(),
        onDismiss = onDismiss,
        onSave = {
            onSave(
                newTitle.trim(),
                ChecklistHeader(property.trim(), dateTime.trim(), weather.trim(), owner.trim(), builder.trim())
            )
        },
        onDelete = null
    ) {
        OutlinedTextField(newTitle, { newTitle = it }, label = { Text("題名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(property, { property = it }, label = { Text("物件") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(dateTime, { dateTime = it }, label = { Text("検査日時") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(weather, { weather = it }, label = { Text("天候") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(owner, { owner = it }, label = { Text("立会者(施主)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(builder, { builder = it }, label = { Text("立会者(施工者)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ItemEditSheet(
    initial: String,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onDelete: (() -> Unit)?
) {
    var text by remember { mutableStateOf(initial) }
    EditSheet(
        title = if (isNew) "項目を追加" else "項目を編集",
        canSave = text.isNotBlank(),
        onDismiss = onDismiss,
        onSave = { onSave(text.trim()) },
        onDelete = onDelete
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("確認すること") },
            supportingText = { Text("「**」で囲んだ所は太字になります") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun FindingEditSheet(
    initial: ChecklistFinding,
    isPhotoFeatureEnabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (finding: ChecklistFinding, newPhotos: List<Uri>, removedPhotos: List<String>) -> Unit,
    onMakeTodo: ((ChecklistFinding) -> Unit)?,
    onDelete: (() -> Unit)?
) {
    var existingPhotos by remember { mutableStateOf(initial.photoUrls) }
    var removedPhotos by remember { mutableStateOf(listOf<String>()) }
    var pendingPhotos by remember { mutableStateOf(listOf<Uri>()) }
    var place by remember { mutableStateOf(initial.place) }
    var content by remember { mutableStateOf(initial.content) }
    var action by remember { mutableStateOf(initial.action) }
    var rechecked by remember { mutableStateOf(initial.rechecked) }
    EditSheet(
        title = if (initial.id.isBlank()) "指摘を追加(No.${initial.no})" else "指摘 No.${initial.no}",
        canSave = place.isNotBlank() || content.isNotBlank(),
        onDismiss = onDismiss,
        onSave = {
            onSave(
                initial.copy(place = place.trim(), content = content.trim(), action = action.trim(), rechecked = rechecked, photoUrls = existingPhotos),
                pendingPhotos,
                removedPhotos
            )
        },
        onDelete = onDelete
    ) {
        OutlinedTextField(place, { place = it }, label = { Text("場所") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(content, { content = it }, label = { Text("内容") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(action, { action = it }, label = { Text("対応・期限") }, modifier = Modifier.fillMaxWidth())
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = rechecked, role = Role.Checkbox, onValueChange = { rechecked = it }),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = rechecked, onCheckedChange = null)
            Text("是正後の再確認が済んだ", modifier = Modifier.padding(start = 12.dp))
        }
        if (isPhotoFeatureEnabled) {
            PhotoAttachmentSection(
                existingUrls = existingPhotos,
                pendingUris = pendingPhotos,
                onAdd = { pendingPhotos = pendingPhotos + it },
                onRemoveExisting = { url -> existingPhotos = existingPhotos - url; removedPhotos = removedPhotos + url },
                onRemovePending = { uri -> pendingPhotos = pendingPhotos - uri }
            )
        } else {
            Text(
                "写真を付けるには、月画面の︙メニューで「写真添付機能をオンにする」を選んでください。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (onMakeTodo != null) {
            OutlinedButton(
                onClick = {
                    onMakeTodo(
                        initial.copy(
                            place = place.trim(),
                            content = content.trim(),
                            action = action.trim(),
                            rechecked = rechecked,
                            photoUrls = existingPhotos
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("やることに追加して、直るまで追いかける") }
        }
    }
}

private val chipDateFormatter = java.time.format.DateTimeFormatter.ofPattern("M/d(E)", java.util.Locale.JAPAN)

/** 一覧などで使う、進み具合の短い表示。 */
fun ChecklistEntity.progressText(): String = "$checkedCount / $totalCount 確認済み"
