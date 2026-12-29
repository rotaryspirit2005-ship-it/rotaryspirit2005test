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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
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
    // 選んで移動するモード
    var selecting by rememberSaveable { mutableStateOf(false) }
    var checkedIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    var choosingDestination by rememberSaveable { mutableStateOf(false) }
    var creatingDestination by rememberSaveable { mutableStateOf(false) }
    fun endSelection() {
        selecting = false
        checkedIds = emptyList()
        choosingDestination = false
        creatingDestination = false
    }
    fun startSelection(id: String? = null) {
        selecting = true
        checkedIds = listOfNotNull(id)
    }
    BackHandler(enabled = selecting) { endSelection() }
    // タスクリストのウィジェットから開いたときは、そのリストを表示する
    val requestedList by DeepLinks.requestedTodoList.collectAsState()
    LaunchedEffect(requestedList) {
        requestedList?.let {
            endSelection()
            selectedList = it
            DeepLinks.requestedTodoList.value = null
        }
    }
    // 消されたリストを選んでいたら「マイタスク」にする
    val currentList = state?.lists?.firstOrNull { it.id == selectedList }
    // 表示中のリストのやること(未完了 → 完了済み)
    val knownListIds = state?.lists?.map { it.id }?.toSet().orEmpty()
    val open = state?.open?.inList(currentList?.id, knownListIds).orEmpty()
    val done = state?.done?.inList(currentList?.id, knownListIds).orEmpty()
    val shown = open + done
    // 選んだ中で、まだここにあるもの(家族が消した・移したものは数えない)
    val checked = shown.filter { it.id in checkedIds }
    fun toggleChecked(id: String) {
        checkedIds = if (id in checkedIds) checkedIds - id else checkedIds + id
    }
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

    /** 選んだものを移す。[newListId]は移すために作ったリスト(元に戻すときに消す)。 */
    fun moveChecked(destination: String?, destinationName: String, newListId: String? = null) {
        val moving = checked
        val fromList = currentList?.id.orEmpty()
        endSelection()
        if (moving.isEmpty()) return
        viewModel.move(moving.map { it.id }, destination)
        offerUndo("${moving.size}件を「$destinationName」に移動しました") {
            moving.groupBy { it.listId }.forEach { (from, todos) -> viewModel.move(todos.map { it.id }, from) }
            newListId?.let {
                // 作ったリストを消して、移す前に見ていたリストへ戻る
                viewModel.deleteList(it)
                selectedList = fromList
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (selecting) {
                Button(
                    onClick = { choosingDestination = true },
                    enabled = checked.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)
                ) {
                    Text(if (checked.isEmpty()) "移す項目を選んでください" else "${checked.size}件を別のリストへ移動")
                }
            }
        },
        topBar = {
            if (selecting) TopAppBar(
                title = { Text("${checked.size}件選択") },
                navigationIcon = {
                    IconButton(onClick = { endSelection() }) {
                        Icon(Icons.Default.Close, contentDescription = "選ぶのをやめる")
                    }
                },
                actions = {
                    val all = shown.isNotEmpty() && checked.size == shown.size
                    TextButton(onClick = { checkedIds = if (all) emptyList() else shown.map { it.id } }) {
                        Text(if (all) "すべて解除" else "すべて選択")
                    }
                }
            ) else TopAppBar(
                actions = {
                    if (shown.isNotEmpty()) {
                        TextButton(onClick = { startSelection() }) { Text("選んで移動") }
                    }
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
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = Dimens.ScreenPadding)
        ) {
            // 選んでいる間は、リストの切り替えと追加欄を隠して、完了済みも開いて見せる
            if (!selecting) item(key = "lists") {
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
            if (!selecting) item(key = "add") {
                TodoQuickAddField(
                    onAdd = { viewModel.add(it, currentList?.id) },
                    placeholder = "リストへ追加",
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)
                )
            }
            if (open.isEmpty() && done.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Default.TaskAlt,
                        message = if (selecting) "このリストにやることはありません" else "このリストにやることはありません\n上の欄から追加できます",
                        modifier = Modifier.fillMaxWidth().padding(top = 48.dp)
                    )
                }
            }
            items(open, key = { it.id }) { todo ->
                if (selecting) {
                    SelectableTodoRow(todo, todo.id in checkedIds, onClick = { toggleChecked(todo.id) })
                } else {
                    TodoListRow(todo, current, onToggle, onScheduleClick, onEdit = { editingId = todo.id }, onLongClick = { startSelection(todo.id) })
                }
            }
            if (done.isNotEmpty()) {
                item(key = "doneHeader") {
                    DoneHeader(
                        count = done.size,
                        expanded = showDone || selecting,
                        onToggle = { showDone = !showDone },
                        modifier = Modifier.animateItem(
                            fadeInSpec = todoAppearSpec,
                            placementSpec = tween(Motion.DurationLong, easing = Motion.Emphasized),
                            fadeOutSpec = todoDisappearSpec
                        )
                    )
                }
                if (showDone || selecting) {
                    items(done, key = { it.id }) { todo ->
                        if (selecting) {
                            SelectableTodoRow(todo, todo.id in checkedIds, onClick = { toggleChecked(todo.id) })
                        } else {
                            TodoListRow(todo, current, onToggle, onScheduleClick, onEdit = { editingId = todo.id }, onLongClick = { startSelection(todo.id) })
                        }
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

        if (selecting && choosingDestination) {
            AlertDialog(
                onDismissRequest = { choosingDestination = false },
                title = { Text("${checked.size}件をどこへ移しますか？") },
                text = {
                    Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        val destinations = listOf<Pair<String?, String>>(null to DEFAULT_TODO_LIST_NAME) +
                            current.lists.map { it.id to it.name }
                        destinations.filter { it.first != currentList?.id }.forEach { (id, name) ->
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { moveChecked(id, name) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(name, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                        TextButton(onClick = { choosingDestination = false; creatingDestination = true }) {
                            Text("＋ 新しいリストを作って移動")
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { choosingDestination = false }) { Text("キャンセル") } }
            )
        }
        if (selecting && creatingDestination) {
            ListNameDialog(
                title = "新しいリストを作って移動",
                initial = "",
                onDismiss = { creatingDestination = false },
                onConfirm = { name ->
                    // 入力している間に家族が消したなどで、移すものがなければリストを作らない
                    if (checked.isEmpty()) {
                        endSelection()
                        return@ListNameDialog
                    }
                    val id = viewModel.addList(name)
                    moveChecked(id, name, newListId = id)
                    selectedList = id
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

/** 選んで移動するときの1行。行全体を押して選ぶ(丸ではなくチェックで、完了とは区別する)。 */
@Composable
private fun SelectableTodoRow(todo: TodoEntity, checked: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(if (checked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick() })
            .padding(horizontal = Dimens.ScreenPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
            Text(
                text = todo.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (todo.done) TextDecoration.LineThrough else null
            )
            if (todo.done) {
                Text("完了済み", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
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
    onEdit: () -> Unit,
    onLongClick: () -> Unit
) {
    TodoRow(
        onLongClick = onLongClick,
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
