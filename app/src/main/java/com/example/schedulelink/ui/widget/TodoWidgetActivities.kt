package com.example.schedulelink.ui.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import com.example.schedulelink.ScheduleLinkApplication
import com.example.schedulelink.data.DEFAULT_TODO_LIST_NAME
import com.example.schedulelink.data.TodoListEntity
import com.example.schedulelink.data.TodoRepository
import com.example.schedulelink.data.WidgetErrorLog
import com.example.schedulelink.data.WidgetPreferences
import com.example.schedulelink.ui.theme.ScheduleLinkTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// やることウィジェットの「▾」「＋」で開く、ホーム画面の上に重ねるダイアログ。アプリ本体は開かない。

private fun Activity.todoRepositoryOrNull(): TodoRepository? {
    val familyId = WidgetPreferences(this).familyId ?: return null
    return TodoRepository((application as ScheduleLinkApplication).firestore, familyId)
}

/** このIntentが指すやることウィジェット。自分のウィジェットでなければnull。 */
private suspend fun Context.todoWidgetOf(intent: Intent): GlanceId? {
    val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
    if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return null
    // 置いた直後で一覧に載る前でも引けるよう、IDから直接引く
    return runCatching { GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId) }.getOrNull()
}

/** リストを選ぶ。ウィジェットを置いたとき(設定画面)と、「▾」を押したときに開く。 */
class TodoWidgetListActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        // 選ばずに閉じたら、置く操作は取り消し(Androidの決まり)
        setResult(Activity.RESULT_CANCELED, result)
        val repo = todoRepositoryOrNull()
        val app = application as ScheduleLinkApplication

        fun select(listId: String) {
            lifecycleScope.launch {
                try {
                    // 置いた直後はまだ一覧にないことがあるので、IDから直接引く
                    val glanceId = GlanceAppWidgetManager(this@TodoWidgetListActivity).getGlanceIdBy(appWidgetId)
                    updateAppWidgetState(this@TodoWidgetListActivity, glanceId) { prefs ->
                        prefs[TODO_WIDGET_LIST_KEY] = listId
                    }
                    requestTodoWidgetRefresh(this@TodoWidgetListActivity, glanceId)
                    setResult(Activity.RESULT_OK, result)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    WidgetErrorLog.record(this@TodoWidgetListActivity, "TodoWidgetListActivity", e)
                }
                finish()
            }
        }

        setContent {
            ScheduleLinkTheme(darkTheme = app.themePreferences.isDarkTheme.value) {
                var lists by remember { mutableStateOf<List<TodoListEntity>?>(null) }
                var selected by remember { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    runCatching {
                        todoWidgetOf(intent)?.let { id ->
                            selected = getAppWidgetState(this@TodoWidgetListActivity, PreferencesGlanceStateDefinition, id)[TODO_WIDGET_LIST_KEY].orEmpty()
                        }
                    }
                    lists = runCatching { withTimeoutOrNull(5_000) { repo?.listsOnce() } }.getOrNull().orEmpty()
                }
                ListPickerDialog(
                    signedIn = repo != null,
                    lists = lists,
                    selected = selected,
                    onSelect = ::select,
                    onCreate = { name ->
                        repo?.let {
                            select(it.addList(name))
                            schedulePendingSync(this@TodoWidgetListActivity)
                        }
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }
}

@Composable
private fun ListPickerDialog(
    signedIn: Boolean,
    lists: List<TodoListEntity>?,
    selected: String,
    onSelect: (String) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (creating) "新しいリスト" else "リストを選択") },
        text = {
            when {
                !signedIn -> Text("先にSlatchを開いてサインインしてください。")
                lists == null -> Text("読み込み中…")
                creating -> OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("リストの名前") },
                    placeholder = { Text("例: 買い物") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                else -> Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    val current = if (lists.any { it.id == selected }) selected else ""
                    (listOf(TodoListEntity(id = "", name = DEFAULT_TODO_LIST_NAME)) + lists).forEach { list ->
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onSelect(list.id) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = list.id == current, onClick = null)
                            Text(list.name, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                    TextButton(onClick = { creating = true }) { Text("＋ 新しいリスト") }
                }
            }
        },
        confirmButton = {
            if (creating) {
                TextButton(onClick = { onCreate(name.trim()) }, enabled = name.isNotBlank()) { Text("作成") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } }
    )
}

/** ウィジェットの「＋」: 表示中のリストにやることを1件足す。 */
class TodoQuickAddActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ScheduleLinkApplication
        val repo = todoRepositoryOrNull()
        if (repo == null) {
            Toast.makeText(this, "先にSlatchを開いてサインインしてください", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        setContent {
            ScheduleLinkTheme(darkTheme = app.themePreferences.isDarkTheme.value) {
                var listId by remember { mutableStateOf("") }
                var listName by remember { mutableStateOf<String?>(null) }
                var title by rememberSaveable { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    runCatching {
                        todoWidgetOf(intent)?.let { id ->
                            listId = getAppWidgetState(this@TodoQuickAddActivity, PreferencesGlanceStateDefinition, id)[TODO_WIDGET_LIST_KEY].orEmpty()
                        }
                    }
                    listName = if (listId.isEmpty()) {
                        DEFAULT_TODO_LIST_NAME
                    } else {
                        val lists = runCatching { withTimeoutOrNull(3_000) { repo.listsOnce() } }.getOrNull()
                        // 名前を読めないとき(オフラインなど)は、違うリスト名を出さない(""は名前なし)
                        if (lists == null) "" else lists.firstOrNull { it.id == listId }?.name ?: DEFAULT_TODO_LIST_NAME
                    }
                }
                val focusRequester = remember { FocusRequester() }
                var added by remember { mutableStateOf(false) }
                fun add() {
                    val text = title.trim()
                    // リストが分かる前と、二度押しは受け付けない
                    if (text.isEmpty() || listName == null || added) return
                    added = true
                    repo.addTodoNow(text, listId.ifEmpty { null })
                    schedulePendingSync(this@TodoQuickAddActivity)
                    lifecycleScope.launch {
                        runCatching {
                            todoWidgetOf(intent)?.let { requestTodoWidgetRefresh(this@TodoQuickAddActivity, it) }
                            refreshMonthMiniWidgets(this@TodoQuickAddActivity)
                        }
                        finish()
                    }
                }
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(listName?.takeIf { it.isNotEmpty() }?.let { "「$it」に追加" } ?: "リストへ追加") },
                    text = {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            placeholder = { Text("リストへ追加") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { add() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
                        )
                        LaunchedEffect(Unit) { focusRequester.requestFocus() }
                    },
                    confirmButton = {
                        TextButton(onClick = { add() }, enabled = title.isNotBlank() && listName != null) { Text("追加") }
                    },
                    dismissButton = { TextButton(onClick = { finish() }) { Text("キャンセル") } }
                )
            }
        }
    }
}
