package com.example.schedulelink.ui.todo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import com.example.schedulelink.data.DEFAULT_TODO_LIST_NAME
import com.example.schedulelink.data.inList
import com.example.schedulelink.ui.common.DestructiveTextButton
import com.example.schedulelink.ui.navigation.DeepLinks
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import com.example.schedulelink.data.TodoEntity
import com.example.schedulelink.ui.help.HelpAction
import com.example.schedulelink.ui.help.HelpTopic
import com.example.schedulelink.ui.common.EmptyState
import com.example.schedulelink.ui.theme.Dimens
import com.example.schedulelink.ui.theme.Motion
import kotlinx.coroutines.launch

private val todoAppearSpec = tween<Float>(Motion.DurationMedium)
private val todoDisappearSpec = tween<Float>(Motion.DurationShort)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodoListScreen(
    viewModel: TodoListViewModel,
    onScheduleClick: (String) -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    var showDone by rememberSaveable { mutableStateOf(false) }
    // 編集中のやることのID(新規作成はここでは行わない。追加は上の入力欄から)。
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    // 表示中のリスト(""は「マイタスク」)。
    var selectedList by rememberSaveable { mutableStateOf("") }
    // 名前を入れるダイアログ(""は新規作成、IDは名前の変更、nullは閉じている)
    var nameDialogFor by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingList by rememberSaveable { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    // タスクリストのウィジェットから開いたときは、そのリストを表示する
    val requestedList by DeepLinks.requestedTodoList.collectAsState()
    LaunchedEffect(requestedList) {
        requestedList?.let {
            selectedList = it
            DeepLinks.requestedTodoList.value = null
        }
    }
    // 消されたリストを選んでいたら「マイタスク」にする
    val currentList = state?.lists?.firstOrNull { it.id == selectedList }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // 完了・削除は「元に戻す」で取り消せるようにする(完了済みは折りたたまれていて、
    // 押し間違えても見つけにくいため)。
    fun offerUndo(message: String, undo: () -> Unit) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            // 操作ボタン付きのスナックバーは既定では自動で消えないため、表示時間を指定する。
            val result = snackbarHostState.showSnackbar(message, actionLabel = "元に戻す", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
    val onToggle: (TodoEntity, Boolean) -> Unit = { todo, done ->
        viewModel.setDone(todo, done)
        if (done) offerUndo("「${todo.title}」を完了にしました") { viewModel.setDone(todo, false) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                actions = {
                    HelpAction(HelpTopic.Todo)
                    // 「マイタスク」は名前の変更も削除もできない
                    if (currentList != null) {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "このリストの操作")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("リストの名前を変える") },
                                onClick = { showMenu = false; nameDialogFor = currentList.id }
                            )
                            DropdownMenuItem(
                                text = { Text("リストを削除") },
                                onClick = { showMenu = false; deletingList = true }
                            )
                        }
                    }
                },
                title = { Text("やること") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "戻る")
                    }
                }
            )
        }
    ) { padding ->
        val current = state
        if (current == null) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        val knownListIds = current.lists.map { it.id }.toSet()
        val open = current.open.inList(currentList?.id, knownListIds)
        val done = current.done.inList(currentList?.id, knownListIds)
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = Dimens.ScreenPadding)
        ) {
            item(key = "lists") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Dimens.ScreenPadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "default") {
                        FilterChip(
                            selected = currentList == null,
                            onClick = { selectedList = ""; deletingList = false },
                            label = { Text(DEFAULT_TODO_LIST_NAME) }
                        )
                    }
                    items(current.lists, key = { it.id }) { list ->
                        FilterChip(
                            selected = list.id == currentList?.id,
                            onClick = { selectedList = list.id; deletingList = false },
                            label = { Text(list.name) }
                        )
                    }
                    item(key = "new") {
                        AssistChip(
                            onClick = { nameDialogFor = "" },
                            label = { Text("新しいリスト") },
                            leadingIcon = {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize))
                            }
                        )
                    }
                }
            }
            item(key = "add") {
                TodoQuickAddField(
                    onAdd = { viewModel.add(it, currentList?.id) },
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)
                )
            }
            if (open.isEmpty() && done.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Default.TaskAlt,
                        message = "このリストにやることはありません\n上の欄から追加できます",
                        modifier = Modifier.fillMaxWidth().padding(top = 48.dp)
                    )
                }
            }
            items(open, key = { it.id }) { todo ->
                TodoListRow(todo, current, onToggle, onScheduleClick, onEdit = { editingId = todo.id })
            }
            if (done.isNotEmpty()) {
                item(key = "doneHeader") {
                    DoneHeader(
                        count = done.size,
                        expanded = showDone,
                        onToggle = { showDone = !showDone },
                        modifier = Modifier.animateItem(
                            fadeInSpec = todoAppearSpec,
                            placementSpec = tween(Motion.DurationLong, easing = Motion.Emphasized),
                            fadeOutSpec = todoDisappearSpec
                        )
                    )
                }
                if (showDone) {
                    items(done, key = { it.id }) { todo ->
                        TodoListRow(todo, current, onToggle, onScheduleClick, onEdit = { editingId = todo.id })
                    }
                }
            }
        }

        val editing = editingId?.let { id -> (current.open + current.done).firstOrNull { it.id == id } }
        if (editing != null) {
            TodoEditSheet(
                lists = current.lists,
                initial = editing,
                schedules = current.schedulesById.values.toList(),
                onDismiss = { editingId = null },
                onSave = { viewModel.save(it); editingId = null },
                onDelete = {
                    viewModel.delete(editing.id)
                    editingId = null
                    offerUndo("やることを削除しました") { viewModel.save(editing) }
                }
            )
        }

        nameDialogFor?.let { target ->
            ListNameDialog(
                title = if (target.isEmpty()) "新しいリスト" else "リストの名前を変える",
                initial = current.lists.firstOrNull { it.id == target }?.name.orEmpty(),
                onDismiss = { nameDialogFor = null },
                onConfirm = { name ->
                    if (target.isEmpty()) selectedList = viewModel.addList(name) else viewModel.renameList(target, name)
                    nameDialogFor = null
                }
            )
        }
        if (deletingList && currentList != null) {
            val count = open.size + done.size
            AlertDialog(
                onDismissRequest = { deletingList = false },
                title = { Text("「${currentList.name}」を削除しますか？") },
                text = {
                    Text(
                        if (count > 0) "中の${count}件(完了済みを含む)は消えずに「$DEFAULT_TODO_LIST_NAME」に移ります。家族の画面からもこのリストは消えます。"
                        else "家族の画面からもこのリストは消えます。"
                    )
                },
                confirmButton = {
                    DestructiveTextButton("削除") {
                        viewModel.deleteList(currentList.id)
                        deletingList = false
                        selectedList = ""
                    }
                },
                dismissButton = { TextButton(onClick = { deletingList = false }) { Text("キャンセル") } }
            )
        }
    }
}

@Composable
private fun ListNameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("リストの名前") },
                placeholder = { Text("例: 買い物") },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text("決定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } }
    )
}

@Composable
private fun LazyItemScope.TodoListRow(
    todo: TodoEntity,
    state: TodoListState,
    onToggle: (TodoEntity, Boolean) -> Unit,
    onScheduleClick: (String) -> Unit,
    onEdit: () -> Unit
) {
    TodoRow(
        todo = todo,
        // リンク先の予定が削除済みなら(別の端末で消された場合など)リンクなしとして表示する。
        linkedSchedule = todo.scheduleId?.let { state.schedulesById[it] },
        onToggle = { onToggle(todo, it) },
        onClick = onEdit,
        onScheduleClick = onScheduleClick,
        // 完了にすると、取り消し線のまま下の「完了済み」へ滑らかに移る。
        modifier = Modifier.animateItem(
            fadeInSpec = todoAppearSpec,
            placementSpec = tween(Motion.DurationLong, easing = Motion.Emphasized),
            fadeOutSpec = todoDisappearSpec
        )
    )
}

@Composable
private fun DoneHeader(count: Int, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        animationSpec = tween(Motion.DurationMedium, easing = Motion.Standard),
        label = "doneChevron"
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClickLabel = if (expanded) "完了済みを閉じる" else "完了済みを開く", onClick = onToggle)
            .padding(horizontal = Dimens.ScreenPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "完了済み ($count)",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Icon(
            Icons.Default.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.rotate(rotation)
        )
    }
}
