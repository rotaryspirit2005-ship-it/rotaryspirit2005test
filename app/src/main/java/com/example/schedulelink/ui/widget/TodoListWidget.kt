package com.example.schedulelink.ui.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.example.schedulelink.R
import com.example.schedulelink.ScheduleLinkApplication
import com.example.schedulelink.data.DEFAULT_TODO_LIST_NAME
import com.example.schedulelink.data.TodoEntity
import com.example.schedulelink.data.TodoRepository
import com.example.schedulelink.data.WidgetErrorLog
import com.example.schedulelink.data.WidgetPreferences
import com.example.schedulelink.data.inList
import com.example.schedulelink.data.openTodoOrder
import com.example.schedulelink.ui.navigation.DeepLinks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** ウィジェットごとに表示するリスト(""は「マイタスク」)。 */
internal val TODO_WIDGET_LIST_KEY = stringPreferencesKey("todo_list_id")
private val TODO_WIDGET_REFRESH_KEY = longPreferencesKey("todo_refresh_token")
/** 丸を押してすぐ消すためのID(取り直す前から隠す)。 */
private val TODO_WIDGET_HIDDEN_KEY = stringSetPreferencesKey("todo_hidden_ids")
/** 隠し始めた時刻。これより後に取り直した内容は完了を反映しているので、隠すのをやめる。 */
private val TODO_WIDGET_HIDDEN_AT_KEY = longPreferencesKey("todo_hidden_at")
/** 直前に完了にした1件(「元に戻す」用)。 */
private val TODO_WIDGET_UNDO_ID_KEY = stringPreferencesKey("todo_undo_id")
private val TODO_WIDGET_UNDO_TITLE_KEY = stringPreferencesKey("todo_undo_title")
private val TODO_ID_PARAM = ActionParameters.Key<String>("todo_id")
private val TODO_TITLE_PARAM = ActionParameters.Key<String>("todo_title")

private val todoWidgetDueFormatter = DateTimeFormatter.ofPattern("M/d(E)", Locale.JAPAN)

/** 1回分の表示内容。 */
private data class TodoWidgetData(
    val listId: String,
    val token: Long,
    val listName: String,
    /** 実際に表示しているリスト(消されたリストは「マイタスク」になる)。 */
    val shownListId: String?,
    val todos: List<TodoEntity>,
    val isSignedIn: Boolean,
    val failed: Boolean
)

private suspend fun loadTodoWidgetData(context: Context, listId: String, token: Long): TodoWidgetData {
    var name = DEFAULT_TODO_LIST_NAME
    var shown: String? = null
    var todos: List<TodoEntity> = emptyList()
    var isSignedIn = false
    var failed = false
    try {
        val app = context.applicationContext as ScheduleLinkApplication
        val familyId = WidgetPreferences(context).familyId
        isSignedIn = familyId != null
        if (familyId != null) {
            val done = withTimeoutOrNull(8_000) {
                val repo = TodoRepository(app.firestore, familyId)
                val lists = repo.listsOnce()
                val current = lists.firstOrNull { it.id == listId }
                name = current?.name ?: DEFAULT_TODO_LIST_NAME
                shown = current?.id
                todos = repo.openTodosOnce().inList(shown, lists.map { it.id }.toSet()).sortedWith(openTodoOrder)
                true
            }
            if (done == null) failed = true
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        failed = true
        WidgetErrorLog.record(context, "TodoListWidget.load", e)
    }
    return TodoWidgetData(listId, token, name, shown, todos, isSignedIn, failed)
}

/** ホーム画面ウィジェット: 選んだリストのやること。丸で完了、「＋」で追加、名前を押すとリストを切り替える。 */
class TodoListWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val initial = loadTodoWidgetData(context, prefs[TODO_WIDGET_LIST_KEY].orEmpty(), prefs[TODO_WIDGET_REFRESH_KEY] ?: 0L)
        provideContent {
            // 表示中のセッションではprovideGlanceがやり直されないので、状態が変わったらここで取り直す。
            val listId = currentState(TODO_WIDGET_LIST_KEY).orEmpty()
            val token = currentState(TODO_WIDGET_REFRESH_KEY) ?: 0L
            val data by produceState(initial, listId, token) {
                if (value.listId != listId || value.token != token) {
                    value = loadTodoWidgetData(context, listId, token)
                }
            }
            TodoWidgetContent(
                data = data,
                appWidgetId = appWidgetId,
                hidden = if (data.token < (currentState(TODO_WIDGET_HIDDEN_AT_KEY) ?: 0L)) {
                    currentState(TODO_WIDGET_HIDDEN_KEY).orEmpty()
                } else {
                    emptySet()
                },
                undoId = currentState(TODO_WIDGET_UNDO_ID_KEY),
                undoTitle = currentState(TODO_WIDGET_UNDO_TITLE_KEY)
            )
        }
    }
}

/** ダイアログ風の画面を開くIntent。ウィジェットごとに別々になるようdataを変える。 */
private fun todoWidgetIntent(context: Context, target: Class<*>, appWidgetId: Int): Intent =
    Intent(context, target)
        .setData(Uri.parse("schedulelink://todoWidget/${target.simpleName}/$appWidgetId"))
        .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

@Composable
private fun TodoWidgetContent(
    data: TodoWidgetData,
    appWidgetId: Int,
    hidden: Set<String>,
    undoId: String?,
    undoTitle: String?
) {
    val context = LocalContext.current
    val openList = actionStartActivity(DeepLinks.todoListIntent(context, data.shownListId))
    val todos = data.todos.filter { it.id !in hidden }
    val today = LocalDate.now()
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(WidgetBackground)
            .cornerRadius(16.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (data.isSignedIn) {
                Text(
                    text = "${data.listName} ▾",
                    style = TextStyle(color = WidgetOnBackground, fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight().padding(horizontal = 4.dp, vertical = 12.dp)
                        .clickable(actionStartActivity(todoWidgetIntent(context, TodoWidgetListActivity::class.java, appWidgetId)))
                )
                Text(
                    text = "↻",
                    style = TextStyle(color = WidgetSubText, fontSize = 18.sp),
                    modifier = GlanceModifier.padding(horizontal = 8.dp, vertical = 8.dp)
                        .clickable(actionRunCallback<TodoWidgetRefreshAction>())
                )
                Box(
                    modifier = GlanceModifier.width(48.dp).height(36.dp).cornerRadius(18.dp)
                        .background(WidgetSelectedContainer)
                        .clickable(actionStartActivity(todoWidgetIntent(context, TodoQuickAddActivity::class.java, appWidgetId))),
                    contentAlignment = Alignment.Center
                ) {
                    Text("＋", style = TextStyle(color = WidgetOnSelected, fontWeight = FontWeight.Bold, fontSize = 18.sp))
                }
            } else {
                Text(
                    text = "やること",
                    style = TextStyle(color = WidgetOnBackground, fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    modifier = GlanceModifier.padding(horizontal = 4.dp)
                )
            }
        }
        val message = when {
            !data.isSignedIn -> "タップしてサインイン"
            data.failed -> "読み込めません。タップして再試行"
            todos.isEmpty() -> "タスクはありません"
            else -> null
        }
        Box(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
            if (message != null) {
                val action: Action = if (data.failed) actionRunCallback<TodoWidgetRefreshAction>() else openList
                Text(
                    text = message,
                    style = TextStyle(color = WidgetSubText, fontSize = 13.sp),
                    modifier = GlanceModifier.fillMaxWidth().padding(8.dp).clickable(action)
                )
            } else {
                LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                    items(todos, itemId = { it.id.hashCode().toLong() }) { todo ->
                        TodoWidgetRow(todo, today, openList)
                    }
                }
            }
        }
        if (undoId != null) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().height(40.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "「${undoTitle.orEmpty()}」を完了",
                    style = TextStyle(color = WidgetSubText, fontSize = 12.sp),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight().padding(start = 4.dp)
                )
                Text(
                    text = "元に戻す",
                    style = TextStyle(color = WidgetAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp),
                    modifier = GlanceModifier.padding(horizontal = 8.dp, vertical = 10.dp)
                        .clickable(actionRunCallback<TodoWidgetUndoAction>(actionParametersOf(TODO_ID_PARAM to undoId)))
                )
            }
        }
    }
}

@Composable
private fun TodoWidgetRow(todo: TodoEntity, today: LocalDate, openList: Action) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = GlanceModifier.width(40.dp).height(44.dp).clickable(
                actionRunCallback<TodoWidgetCompleteAction>(
                    actionParametersOf(TODO_ID_PARAM to todo.id, TODO_TITLE_PARAM to todo.title)
                )
            ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_circle),
                contentDescription = "「${todo.title}」を完了にする",
                colorFilter = ColorFilter.tint(WidgetSubText),
                modifier = GlanceModifier.size(22.dp)
            )
        }
        Column(modifier = GlanceModifier.defaultWeight().padding(vertical = 4.dp).clickable(openList)) {
            Text(
                text = todo.title,
                style = TextStyle(color = WidgetOnBackground, fontSize = 14.sp),
                maxLines = 2
            )
            todo.dueDate?.let { due ->
                Text(
                    text = if (due == today) "今日まで" else "${due.format(todoWidgetDueFormatter)}まで",
                    style = TextStyle(color = if (due.isBefore(today)) WidgetError else WidgetSubText, fontSize = 11.sp),
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * 取り直させる。[clearUndo]なら「元に戻す」の行と隠していた分も消す(利用者の操作や定期更新のとき)。
 * アプリが裏で変更を受け取っただけのときは残す(完了した直後に「元に戻す」が消えないように)。
 */
internal suspend fun requestTodoWidgetRefresh(context: Context, glanceId: GlanceId, clearUndo: Boolean = true) {
    updateAppWidgetState(context, glanceId) { prefs ->
        prefs[TODO_WIDGET_REFRESH_KEY] = System.currentTimeMillis()
        if (clearUndo) {
            prefs.remove(TODO_WIDGET_HIDDEN_KEY)
            prefs.remove(TODO_WIDGET_HIDDEN_AT_KEY)
            prefs.remove(TODO_WIDGET_UNDO_ID_KEY)
            prefs.remove(TODO_WIDGET_UNDO_TITLE_KEY)
        }
    }
    TodoListWidget().update(context, glanceId)
}

private fun widgetTodoRepository(context: Context): TodoRepository? {
    val familyId = WidgetPreferences(context).familyId ?: return null
    val app = context.applicationContext as ScheduleLinkApplication
    return TodoRepository(app.firestore, familyId)
}

class TodoWidgetCompleteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        try {
            val id = parameters[TODO_ID_PARAM] ?: return
            val repo = widgetTodoRepository(context) ?: return
            repo.setDoneNow(id, true)
            schedulePendingSync(context)
            updateAppWidgetState(context, glanceId) { prefs ->
                // 前の分がすでに取り直し済みなら引き継がない(アプリで未完了に戻したものを、また隠さないように)
                val stillHidden = (prefs[TODO_WIDGET_HIDDEN_AT_KEY] ?: 0L) > (prefs[TODO_WIDGET_REFRESH_KEY] ?: 0L)
                prefs[TODO_WIDGET_HIDDEN_KEY] =
                    (if (stillHidden) prefs[TODO_WIDGET_HIDDEN_KEY].orEmpty() else emptySet()) + id
                prefs[TODO_WIDGET_HIDDEN_AT_KEY] = System.currentTimeMillis()
                prefs[TODO_WIDGET_UNDO_ID_KEY] = id
                prefs[TODO_WIDGET_UNDO_TITLE_KEY] = parameters[TODO_TITLE_PARAM].orEmpty()
            }
            TodoListWidget().update(context, glanceId)
            // 月間カレンダーのウィジェットにもやることが出ているので、合わせる
            refreshMonthMiniWidgets(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            WidgetErrorLog.record(context, "TodoWidgetCompleteAction", e)
        }
    }
}

class TodoWidgetUndoAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        try {
            val id = parameters[TODO_ID_PARAM] ?: return
            val repo = widgetTodoRepository(context) ?: return
            repo.setDoneNow(id, false)
            schedulePendingSync(context)
            requestTodoWidgetRefresh(context, glanceId)
            refreshMonthMiniWidgets(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            WidgetErrorLog.record(context, "TodoWidgetUndoAction", e)
        }
    }
}

class TodoWidgetRefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        try {
            requestTodoWidgetRefresh(context, glanceId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            WidgetErrorLog.record(context, "TodoWidgetRefreshAction", e)
        }
    }
}

class TodoListWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodoListWidget()
}
