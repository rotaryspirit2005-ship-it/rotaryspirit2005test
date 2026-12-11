package com.example.schedulelink.ui.widget

import com.example.schedulelink.data.timeRangeText
import com.example.schedulelink.data.startText
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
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
import androidx.glance.layout.ContentScale
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.example.schedulelink.MainActivity
import com.example.schedulelink.R
import com.example.schedulelink.ScheduleLinkApplication
import com.example.schedulelink.data.GoalRepository
import com.example.schedulelink.data.MilestoneRepository
import com.example.schedulelink.data.ScheduleEntity
import com.example.schedulelink.data.ScheduleRepository
import com.example.schedulelink.data.ScheduleWithLinks
import com.example.schedulelink.data.TodoEntity
import com.example.schedulelink.data.TodoRepository
import com.example.schedulelink.data.openTodoOrder
import com.example.schedulelink.ui.navigation.DeepLinks
import com.example.schedulelink.data.WidgetErrorLog
import com.example.schedulelink.data.WidgetPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil

private val monthWidgetFormatter = DateTimeFormatter.ofPattern("yyyy年M月", Locale.JAPAN)
private val selectedDateWidgetFormatter = DateTimeFormatter.ofPattern("M月d日(E)", Locale.JAPAN)
private val timeWidgetFormatter = DateTimeFormatter.ofPattern("H:mm")
private val linkedDateWidgetFormatter = DateTimeFormatter.ofPattern("M/d(E)", Locale.JAPAN)
private val weekdayLabels = listOf("日", "月", "火", "水", "木", "金", "土")

private val SELECTED_DATE_KEY = stringPreferencesKey("selected_date")
/** 選択した日(操作した日)。日付が変わったら選択を捨てて今日(=今月)の表示に戻すために使う。 */
private val SELECTED_ON_KEY = stringPreferencesKey("selected_on")
/** 「更新」やアプリ側からの再取得要求のたびに書き換え、表示中のセッションにも再取得させるための値。 */
private val REFRESH_TOKEN_KEY = longPreferencesKey("refresh_token")
private val DATE_PARAM = ActionParameters.Key<String>("date")
/** 下のタイムラインを隠しているか(ウィジェットごと)。 */
private val TIMELINE_HIDDEN_KEY = booleanPreferencesKey("timeline_hidden")

/** ウィジェット1回分の表示内容。どの選択日・どの再取得要求に対して取得したものかも持つ。 */
private data class MonthWidgetData(
    val month: YearMonth,
    val selectedDate: LocalDate,
    val refreshToken: Long,
    val scheduleCounts: Map<LocalDate, Int>,
    val selectedDaySchedules: List<ScheduleWithLinks>,
    val fetchError: String?,
    val isSignedIn: Boolean,
    /** 表示中の月の予定(やることのリンク先を出すため)。 */
    val monthSchedulesById: Map<String, ScheduleEntity>,
    /** 未完了のやること(アプリと同じ並び)。 */
    val openTodos: List<TodoEntity>,
    /** やることの取得に失敗した場合の理由(予定の取得とは別に扱う)。 */
    val todoError: String?,
    /** 下に出す縮小版のタイムライン(期間内に何もなければnull)。 */
    val timeline: WidgetTimeline?,
    val timelineError: String?
)

/**
 * 表示する月はこの選択日の月。月送りで他の月を見たまま放置しても、翌日には今日に戻す
 * (以前は常に今月を表示していたので、その振る舞いに近づける)。
 */
private fun resolveSelectedDate(rawDate: String?, rawSelectedOn: String?): LocalDate {
    val today = LocalDate.now()
    if (rawSelectedOn != today.toString()) return today
    return rawDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
}

private fun selectDateAction(date: LocalDate): Action =
    actionRunCallback<SelectDateAction>(actionParametersOf(DATE_PARAM to date.toString()))

/** 月送り先で選ぶ日。今月なら今日、それ以外は1日(アプリ本体の月送りと同じ)。 */
private fun monthNavigationTarget(month: YearMonth): LocalDate {
    val today = LocalDate.now()
    return if (YearMonth.from(today) == month) today else month.atDay(1)
}

/**
 * Firestoreから月の件数と選択日の予定を単発取得する。キャンセル(タイムアウト・選択日の変更)は
 * 握りつぶさずに伝播させる: 以前はrunCatchingがタイムアウトの例外まで捕まえてしまい、
 * タイムアウト時の表示が一度も出ない状態になっていた。
 */
private suspend fun loadMonthWidgetData(
    context: Context,
    selectedDate: LocalDate,
    refreshToken: Long,
    timeoutMillis: Long,
    /** タイムラインを描く幅(dp)。ウィジェットの中身の実際の幅。 */
    timelineWidthDp: Float,
    /**
     * タイムラインを取り直すか。選択日の変更では取り直さず[previousTimeline]を使う(選択日とは
     * 関係がなく、全件の取得は遅いので、日付のタップのたびに待たせない)。
     */
    fetchTimeline: Boolean,
    previousTimeline: WidgetTimeline?
): MonthWidgetData {
    val month = YearMonth.from(selectedDate)
    var scheduleCounts: Map<LocalDate, Int> = emptyMap()
    var selectedDaySchedules: List<ScheduleWithLinks> = emptyList()
    var fetchError: String? = null
    var isSignedIn = false
    var monthSchedulesById: Map<String, ScheduleEntity> = emptyMap()
    var openTodos: List<TodoEntity> = emptyList()
    var todoError: String? = null
    var timeline: WidgetTimeline? = previousTimeline
    var timelineError: String? = null
    var timelineLoaded = !fetchTimeline
    var schedulesLoaded = false
    var todosLoaded = false
    try {
        val app = context.applicationContext as ScheduleLinkApplication
        val familyId = WidgetPreferences(context).familyId
        isSignedIn = familyId != null
        if (familyId != null) {
            val completed = withTimeoutOrNull(timeoutMillis) {
                coroutineScope {
                    // やることは予定と並行して取得し、片方の失敗でもう片方まで消えないようにする
                    // (順番に取ると、表示中の短い制限時間の中で後の取得ほど打ち切られやすい)。
                    val todosJob = async {
                        try {
                            openTodos = TodoRepository(app.firestore, familyId).openTodosOnce().sortedWith(openTodoOrder)
                            todosLoaded = true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            todoError = "${e::class.simpleName}: ${e.message}"
                            WidgetErrorLog.record(context, "MonthMiniWidget.fetchTodos", e)
                        }
                    }
                    // 下の縮小版タイムライン(全大目的・中日程・予定を単発取得して画像に描く)。
                    val timelineJob = if (!fetchTimeline) null else async {
                        try {
                            // 3つの取得は並行して行う。
                            val goals = async { GoalRepository(app.firestore, familyId).allGoalsOnce() }
                            val milestones = async { MilestoneRepository(app.firestore, familyId).allMilestonesOnce() }
                            val allSchedules = async { ScheduleRepository(app.firestore, familyId).allSchedulesOnce() }
                            timeline = renderWidgetTimeline(
                                context, timelineWidthDp, goals.await(), milestones.await(), allSchedules.await()
                            )
                            timelineLoaded = true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            timelineError = "${e::class.simpleName}: ${e.message}"
                            WidgetErrorLog.record(context, "MonthMiniWidget.fetchTimeline", e)
                        }
                    }
                    try {
                        val repo = ScheduleRepository(app.firestore, familyId)
                        val monthSchedules = repo.schedulesInRangeOnce(month.atDay(1), month.atEndOfMonth())
                        scheduleCounts = monthSchedules.groupingBy { it.date }.eachCount()
                        monthSchedulesById = monthSchedules.associateBy { it.id }
                        selectedDaySchedules = repo.schedulesForDateWithLinksOnce(selectedDate)
                        schedulesLoaded = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        fetchError = "${e::class.simpleName}: ${e.message}"
                        WidgetErrorLog.record(context, "MonthMiniWidget.fetch", e)
                    }
                    todosJob.await()
                    timelineJob?.await()
                }
                true
            }
            if (completed == null) {
                // 時間切れでも、取り終えていた方(予定・やること)はそのまま表示する。
                val timeoutMessage = "データ取得がタイムアウトしました(通信状況をご確認ください)"
                if (!schedulesLoaded && fetchError == null) fetchError = timeoutMessage
                if (!todosLoaded && todoError == null) todoError = timeoutMessage
                if (!timelineLoaded && timelineError == null) timelineError = timeoutMessage
                WidgetErrorLog.recordInfo(context, "MonthMiniWidget", "データ取得タイムアウト")
            }
        }
        WidgetErrorLog.recordInfo(
            context,
            "MonthMiniWidget",
            "データ取得完了: $selectedDate schedules=${selectedDaySchedules.size}件, todos=${openTodos.size}件, error=$fetchError"
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        WidgetErrorLog.record(context, "MonthMiniWidget.load", e)
        fetchError = "致命的エラー: ${e::class.simpleName}: ${e.message}"
    }
    return MonthWidgetData(
        month, selectedDate, refreshToken, scheduleCounts, selectedDaySchedules, fetchError, isSignedIn,
        monthSchedulesById, openTodos, todoError, timeline, timelineError
    )
}

/** 表示中のウィジェットに再取得させる(「更新」ボタン・アプリ側での予定変更時・定期更新)。 */
internal suspend fun requestMonthMiniRefresh(context: Context, glanceId: GlanceId) {
    updateAppWidgetState(context, glanceId) { prefs ->
        prefs[REFRESH_TOKEN_KEY] = System.currentTimeMillis()
    }
    MonthMiniWidget().update(context, glanceId)
}

/** ホーム画面ウィジェット: 上に今月のミニカレンダー、下にタップした日の予定(簡易フロー風)。 */
class MonthMiniWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        WidgetErrorLog.recordInfo(context, "MonthMiniWidget", "provideGlance開始")

        // 最初の描画ですぐ中身が出るよう、表示前に一度取得しておく。
        val prefs = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
        val timelineWidthDp = widgetContentWidthDp(context, id)
        val initial = loadMonthWidgetData(
            context,
            resolveSelectedDate(prefs[SELECTED_DATE_KEY], prefs[SELECTED_ON_KEY]),
            prefs[REFRESH_TOKEN_KEY] ?: 0L,
            timeoutMillis = 8_000,
            timelineWidthDp = timelineWidthDp,
            fetchTimeline = !(prefs[TIMELINE_HIDDEN_KEY] ?: false),
            previousTimeline = null
        )

        provideContent {
            // Glanceは表示中のセッション(最大45秒)を使い回すため、provideGlanceは再実行されない
            // ことがある。選択日・再取得要求はここで毎回ウィジェットの状態から読み、変わったら
            // その場で取り直す(provideGlanceで取得した値だけに頼ると古い日の予定が残る)。
            val selectedDate = resolveSelectedDate(currentState(SELECTED_DATE_KEY), currentState(SELECTED_ON_KEY))
            val refreshToken = currentState(REFRESH_TOKEN_KEY) ?: 0L
            val hiddenState = currentState(TIMELINE_HIDDEN_KEY) ?: false
            fun timelineHiddenNow(): Boolean = hiddenState
            val data by produceState(initial, selectedDate, refreshToken) {
                if (value.selectedDate != selectedDate || value.refreshToken != refreshToken) {
                    // 表示中のセッションはタップ後しばらくで閉じられるため、ここでは短めに打ち切る
                    // (取得中にセッションが閉じて「読み込み中…」のまま残るのを避ける)。
                    // タイムラインは「更新」などの再取得要求のときだけ取り直す(選択日の変更では前のものを使う)。
                    val refetchTimeline = value.refreshToken != refreshToken && !(timelineHiddenNow())
                    value = loadMonthWidgetData(
                        context, selectedDate, refreshToken, timeoutMillis = 4_000,
                        timelineWidthDp = timelineWidthDp,
                        fetchTimeline = refetchTimeline,
                        previousTimeline = value.timeline
                    )
                }
            }
            val timelineHidden = currentState(TIMELINE_HIDDEN_KEY) ?: false
            MonthMiniWidgetContent(data = data, selectedDate = selectedDate, timelineHidden = timelineHidden)
        }
        WidgetErrorLog.recordInfo(context, "MonthMiniWidget", "provideGlance完了(provideContent呼び出し済み)")
    }
}

/** ウィジェットの中身の幅(dp)。ホーム画面での幅から左右の余白(12dp×2)を引く。取れなければ300dp。 */
private suspend fun widgetContentWidthDp(context: Context, id: GlanceId): Float = try {
    val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
    val minWidth = AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
    if (minWidth > 0) (minWidth - 24).toFloat() else 300f
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    300f
}

/** 下のタイムラインの「隠す/表示」。 */
class ToggleTimelineAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        try {
            updateAppWidgetState(context, glanceId) { prefs ->
                val hidden = !(prefs[TIMELINE_HIDDEN_KEY] ?: false)
                prefs[TIMELINE_HIDDEN_KEY] = hidden
                // 表示に戻したときは、隠している間は取っていなかったタイムラインを取り直す。
                if (!hidden) prefs[REFRESH_TOKEN_KEY] = System.currentTimeMillis()
            }
            MonthMiniWidget().update(context, glanceId)
        } catch (e: Throwable) {
            WidgetErrorLog.record(context, "ToggleTimelineAction", e)
        }
    }
}

class MonthMiniWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MonthMiniWidget()
}

class MonthMiniRefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetErrorLog.recordInfo(context, "MonthMiniRefreshAction", "onAction呼び出された")
        try {
            requestMonthMiniRefresh(context, glanceId)
            WidgetErrorLog.recordInfo(context, "MonthMiniRefreshAction", "update()完了")
        } catch (e: Throwable) {
            WidgetErrorLog.record(context, "MonthMiniRefreshAction", e)
        }
    }
}

class SelectDateAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetErrorLog.recordInfo(context, "SelectDateAction", "onAction呼び出された: date=${parameters[DATE_PARAM]}")
        try {
            val date = parameters[DATE_PARAM]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (date == null) {
                WidgetErrorLog.recordInfo(context, "SelectDateAction", "dateパラメータが不正または欠落")
                return
            }
            updateAppWidgetState(context, glanceId) { prefs ->
                prefs[SELECTED_DATE_KEY] = date.toString()
                prefs[SELECTED_ON_KEY] = LocalDate.now().toString()
            }
            WidgetErrorLog.recordInfo(context, "SelectDateAction", "状態書き込み完了: $date")
            MonthMiniWidget().update(context, glanceId)
            WidgetErrorLog.recordInfo(context, "SelectDateAction", "update()完了")
        } catch (e: Throwable) {
            WidgetErrorLog.record(context, "SelectDateAction", e)
        }
    }
}

/** MonthScreenのbuildMonthGridと同じロジック(前後月の空マスも含めた7列グリッド)。 */
private fun buildMonthGrid(month: YearMonth): List<List<LocalDate?>> {
    val firstOfMonth = month.atDay(1)
    val daysInMonth = month.lengthOfMonth()
    val firstDowIndex = firstOfMonth.dayOfWeek.value % 7
    val totalCells = firstDowIndex + daysInMonth
    val rowCount = ceil(totalCells / 7.0).toInt()
    val cells = MutableList<LocalDate?>(rowCount * 7) { null }
    for (d in 1..daysInMonth) {
        cells[firstDowIndex + d - 1] = month.atDay(d)
    }
    return cells.chunked(7)
}

// Glanceは1つのColumn/Row/Boxにつき子を10個までしか描画せず、11個目以降はエラーもなく捨てる。
// 以前はルート直下に「タイトル・曜日・週×5〜6・見出し・一覧…」を並べていたため、一覧が
// 11個目以降になって常に消えていた。直下の子は3つのまとまりにし、一覧はLazyColumnにする。
@Composable
private fun MonthMiniWidgetContent(data: MonthWidgetData, selectedDate: LocalDate, timelineHidden: Boolean) {
    // 表示する月は選択日の月。取得が追いつくまでは、別の月の件数を点として出さない。
    val displayedMonth = YearMonth.from(selectedDate)
    val weeks = buildMonthGrid(displayedMonth)
    val scheduleCounts = if (data.month == displayedMonth) data.scheduleCounts else emptyMap()
    val today = LocalDate.now()
    val context = LocalContext.current
    // LazyColumnの中身は@Composableではないので、状態はここで読んでおく。
    val currentRefreshToken = currentState(REFRESH_TOKEN_KEY) ?: 0L
    val timelineLoading = data.timeline == null && data.timelineError == null &&
        !timelineHidden && data.refreshToken != currentRefreshToken
    val openAppAction = actionStartActivity(Intent(context, MainActivity::class.java))
    // 選択日を変えた直後は、新しい日の予定を取り終えるまで前の日の予定を出さない。
    val isLoading = data.selectedDate != selectedDate

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(WidgetBackground)
            .cornerRadius(16.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        // 1. ヘッダー「‹ 2026年9月 › 今日 ＋ 更新」(子は最大6個)。アプリ本体の月表示と同じく
        //    矢印で年月を挟む。年月は残りの幅を取って中央寄せにし、文字幅で矢印が動かないようにする。
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (data.isSignedIn) {
                MonthNavIcon(
                    resId = R.drawable.ic_widget_chevron_left,
                    description = "前の月",
                    onClick = selectDateAction(monthNavigationTarget(displayedMonth.minusMonths(1)))
                )
            }
            Text(
                text = displayedMonth.format(monthWidgetFormatter),
                style = TextStyle(
                    color = WidgetOnBackground,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    textAlign = if (data.isSignedIn) TextAlign.Center else TextAlign.Start
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight().clickable(openAppAction)
            )
            if (data.isSignedIn) {
                MonthNavIcon(
                    resId = R.drawable.ic_widget_chevron_right,
                    description = "次の月",
                    onClick = selectDateAction(monthNavigationTarget(displayedMonth.plusMonths(1)))
                )
                if (selectedDate != today) {
                    Text(
                        text = "今日",
                        style = TextStyle(color = WidgetAccent, fontWeight = FontWeight.Medium),
                        modifier = GlanceModifier
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .clickable(selectDateAction(today))
                    )
                }
            }
            if (data.isSignedIn) {
                // 選んでいる日の予定をすぐ足せるように
                Text(
                    text = "＋",
                    style = TextStyle(color = WidgetAccent, fontWeight = FontWeight.Bold, fontSize = 18.sp),
                    modifier = GlanceModifier
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .clickable(actionStartActivity(DeepLinks.addScheduleIntent(context, selectedDate)))
                )
            }
            Text(
                text = "更新",
                style = TextStyle(color = WidgetAccent, fontWeight = FontWeight.Medium),
                // 文字そのものだけだとタップ判定が狭いため、周囲のpadding込みでタップ領域を広げる。
                modifier = GlanceModifier
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .clickable(actionRunCallback<MonthMiniRefreshAction>())
            )
        }

        if (!data.isSignedIn) {
            Text(
                text = "タップしてアプリでサインインしてください",
                style = TextStyle(color = WidgetSubText),
                modifier = GlanceModifier.clickable(openAppAction)
            )
        } else {
            // 2. ミニカレンダー(曜日行 + 最大6週 = 子は最大7個)。行の高さを固定して、
            //    6週の月でも下の予定欄の場所が必ず残るようにする。
            Column(modifier = GlanceModifier.fillMaxWidth()) {
                Row(modifier = GlanceModifier.fillMaxWidth().height(16.dp)) {
                    weekdayLabels.forEachIndexed { index, label ->
                        Text(
                            text = label,
                            style = TextStyle(
                                color = widgetWeekdayColor(index, WidgetSubText),
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center
                            ),
                            modifier = GlanceModifier.defaultWeight()
                        )
                    }
                }
                weeks.forEach { week ->
                    Row(modifier = GlanceModifier.fillMaxWidth().height(26.dp)) {
                        week.forEachIndexed { columnIndex, date ->
                            val cellModifier = if (date != null) {
                                GlanceModifier
                                    .defaultWeight()
                                    .fillMaxHeight()
                                    .padding(1.dp)
                                    .cornerRadius(6.dp)
                                    .background(if (date == selectedDate) WidgetSelectedContainer else WidgetBackground)
                                    .clickable(selectDateAction(date))
                            } else {
                                GlanceModifier.defaultWeight().fillMaxHeight()
                            }
                            Box(modifier = cellModifier, contentAlignment = Alignment.Center) {
                                if (date != null) {
                                    DayCellContent(
                                        date = date,
                                        columnIndex = columnIndex,
                                        isToday = date == today,
                                        isSelected = date == selectedDate,
                                        hasSchedules = (scheduleCounts[date] ?: 0) > 0
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. 選択日の予定(残りの高さをすべて使い、はみ出す分はスクロール)
            Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight().padding(top = 4.dp)) {
                Box(
                    modifier = GlanceModifier.fillMaxWidth().height(1.dp).background(WidgetOutlineVariant)
                ) {}
                val count = data.selectedDaySchedules.size
                Text(
                    text = selectedDate.format(selectedDateWidgetFormatter) + "の予定" +
                        if (!isLoading && count > 0) " · ${count}件" else "",
                    style = TextStyle(color = WidgetOnBackground, fontWeight = FontWeight.Bold, fontSize = 13.sp),
                    modifier = GlanceModifier.padding(top = 4.dp, bottom = 2.dp)
                )
                Box(
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                    contentAlignment = Alignment.TopStart
                ) {
                    val message = when {
                        isLoading -> "読み込み中…"
                        data.fetchError != null -> "取得エラー: ${data.fetchError}"
                        count == 0 -> "予定はありません"
                        else -> null
                    }
                    // 予定に続けて「やること」も同じ一覧に並べる。予定がない日・読み込み中でも
                    // やることは見えるよう、予定側のメッセージも一覧の1行として出す。
                    LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                        if (message != null) {
                            item {
                                Text(
                                    text = message,
                                    style = TextStyle(color = WidgetSubText, fontSize = 13.sp),
                                    maxLines = 2,
                                    modifier = GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(openAppAction)
                                )
                            }
                        } else {
                            items(data.selectedDaySchedules, itemId = { it.schedule.id.hashCode().toLong() }) { item ->
                                // 押した予定の詳細を開く
                                ScheduleFlowRowSimple(
                                    item = item,
                                    onClick = actionStartActivity(DeepLinks.scheduleDetailIntent(context, item.schedule.id))
                                )
                            }
                        }
                        todoSection(
                            data = data,
                            displayedMonth = displayedMonth,
                            selectedDate = selectedDate,
                            today = today,
                            onClick = actionStartActivity(DeepLinks.todosIntent(context))
                        )
                        timelineSection(
                            data = data,
                            isLoading = timelineLoading,
                            hidden = timelineHidden,
                            onToggle = actionRunCallback<ToggleTimelineAction>(),
                            onOpen = actionStartActivity(DeepLinks.wholeMapIntent(context))
                        )
                        item { Spacer(modifier = GlanceModifier.height(4.dp)) }
                    }
                }
            }
        }
    }
}

/** ヘッダーの月送り矢印。20dpのアイコンに周囲のpaddingを足して、32dp角をタップ領域にする。 */
@Composable
private fun MonthNavIcon(resId: Int, description: String, onClick: Action) {
    Image(
        provider = ImageProvider(resId),
        contentDescription = description,
        colorFilter = ColorFilter.tint(WidgetOnBackground),
        modifier = GlanceModifier.size(32.dp).padding(6.dp).clickable(onClick)
    )
}

/** ウィジェットに出すやることの最大件数(残りは「ほか N件」の1行にまとめる)。 */
private const val WIDGET_TODO_LIMIT = 8

private val todoDueWidgetFormatter = DateTimeFormatter.ofPattern("M/d", Locale.JAPAN)

/**
 * やることの下に続く、縮小版のタイムライン(先週の日曜から8週間)。見出しの右端で隠す/表示を切り替え、
 * 画像をタップするとアプリの全体マップを開く。
 */
private fun androidx.glance.appwidget.lazy.LazyListScope.timelineSection(
    data: MonthWidgetData,
    isLoading: Boolean,
    hidden: Boolean,
    onToggle: Action,
    onOpen: Action
) {
    item {
        Column(modifier = GlanceModifier.fillMaxWidth().padding(top = 8.dp)) {
            Box(modifier = GlanceModifier.fillMaxWidth().height(1.dp).background(WidgetOutlineVariant)) {}
            Row(
                modifier = GlanceModifier.fillMaxWidth().height(48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (hidden) "タイムライン(非表示)" else "タイムライン",
                    style = TextStyle(color = WidgetOnBackground, fontWeight = FontWeight.Bold, fontSize = 13.sp),
                    modifier = GlanceModifier.defaultWeight()
                )
                Text(
                    text = if (hidden) "表示" else "隠す",
                    style = TextStyle(color = WidgetAccent, fontWeight = FontWeight.Medium, fontSize = 12.sp),
                    modifier = GlanceModifier
                        .fillMaxHeight()
                        .padding(horizontal = 16.dp, vertical = 15.dp)
                        .clickable(onToggle)
                        .semantics { contentDescription = if (hidden) "タイムラインを表示" else "タイムラインを隠す" }
                )
            }
        }
    }
    if (hidden) return
    val timeline = data.timeline
    item {
        if (timeline != null) {
            Column(modifier = GlanceModifier.fillMaxWidth()) {
                Image(
                    provider = ImageProvider(timeline.bitmap),
                    contentDescription = timeline.description,
                    contentScale = ContentScale.Fit,
                    modifier = GlanceModifier.fillMaxWidth().height(timeline.heightDp.dp).clickable(onOpen)
                )
                val hiddenText = listOfNotNull(
                    if (timeline.hiddenBandCount > 0) "大目的 ${timeline.hiddenBandCount}件" else null,
                    if (timeline.hiddenMilestoneCount > 0) "中日程 ${timeline.hiddenMilestoneCount}件" else null
                ).joinToString("・")
                if (hiddenText.isNotEmpty()) {
                    Text(
                        text = "ほか $hiddenText — 全体マップで見る",
                        style = TextStyle(color = WidgetSubText, fontSize = 12.sp),
                        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onOpen)
                    )
                }
            }
        } else {
            Text(
                text = when {
                    isLoading -> "読み込み中…"
                    data.timelineError != null -> "取得エラー: ${data.timelineError}"
                    else -> "この8週間の中日程・予定はありません"
                },
                style = TextStyle(color = WidgetSubText, fontSize = 13.sp),
                maxLines = 2,
                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onOpen)
            )
        }
    }
}

/** 予定の下に続く「やること」欄(見出し・行・「ほか N件」)。どこをタップしてもやること一覧を開く。 */
private fun androidx.glance.appwidget.lazy.LazyListScope.todoSection(
    data: MonthWidgetData,
    displayedMonth: YearMonth,
    selectedDate: LocalDate,
    today: LocalDate,
    onClick: Action
) {
    val total = data.openTodos.size
    item {
        Column(modifier = GlanceModifier.fillMaxWidth().padding(top = 8.dp).clickable(onClick)) {
            Box(modifier = GlanceModifier.fillMaxWidth().height(1.dp).background(WidgetOutlineVariant)) {}
            Text(
                text = "やること" + if (total > 0) " · ${total}件" else "",
                style = TextStyle(color = WidgetOnBackground, fontWeight = FontWeight.Bold, fontSize = 13.sp),
                modifier = GlanceModifier.padding(top = 4.dp, bottom = 2.dp)
            )
        }
    }
    val message = when {
        data.todoError != null -> "取得エラー: ${data.todoError}"
        total == 0 -> "やることはありません"
        else -> null
    }
    if (message != null) {
        item {
            Text(
                text = message,
                style = TextStyle(color = WidgetSubText, fontSize = 13.sp),
                maxLines = 2,
                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onClick)
            )
        }
        return
    }
    // リンク先の予定は、表示中の月の予定から引く(月外の予定ならリンク行は省く)。
    val schedulesById = if (data.month == displayedMonth) data.monthSchedulesById else emptyMap()
    items(data.openTodos.take(WIDGET_TODO_LIMIT), itemId = { "todo:${it.id}".hashCode().toLong() }) { todo ->
        TodoRowSimple(
            todo = todo,
            linkedSchedule = todo.scheduleId?.let { schedulesById[it] },
            selectedDate = selectedDate,
            today = today,
            onClick = onClick
        )
    }
    if (total > WIDGET_TODO_LIMIT) {
        item {
            Text(
                text = "ほか ${total - WIDGET_TODO_LIMIT}件 — アプリで見る",
                style = TextStyle(color = WidgetAccent, fontSize = 12.sp),
                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(onClick)
            )
        }
    }
}

/** やること1件。左の列に期限(期限切れは赤・今日は「今日」)、リンクしていれば下の行に予定。 */
@Composable
private fun TodoRowSimple(
    todo: TodoEntity,
    linkedSchedule: ScheduleEntity?,
    selectedDate: LocalDate,
    today: LocalDate,
    onClick: Action
) {
    val due = todo.dueDate
    val (dueText, dueColor, dueBold) = when {
        due == null -> Triple("—", WidgetSubText, false)
        due.isBefore(today) -> Triple(due.format(todoDueWidgetFormatter), WidgetError, true)
        due == today -> Triple("今日", WidgetOnBackground, true)
        else -> Triple(due.format(todoDueWidgetFormatter), WidgetSubText, false)
    }
    Column(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp).clickable(onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = dueText,
                style = TextStyle(
                    color = dueColor,
                    fontWeight = if (dueBold) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 12.sp
                ),
                modifier = GlanceModifier.width(44.dp)
            )
            Text(
                text = todo.title,
                style = TextStyle(color = WidgetOnBackground, fontWeight = FontWeight.Bold, fontSize = 13.sp),
                maxLines = 1
            )
        }
        if (linkedSchedule != null) {
            Row {
                Spacer(modifier = GlanceModifier.width(44.dp))
                Text(
                    text = "↳ ${linkedSchedule.date.format(todoDueWidgetFormatter)} ${linkedSchedule.title}",
                    style = TextStyle(
                        color = if (linkedSchedule.date == selectedDate) WidgetAccent else WidgetSubText,
                        fontSize = 12.sp
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DayCellContent(date: LocalDate, columnIndex: Int, isToday: Boolean, isSelected: Boolean, hasSchedules: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (isToday) {
            // アプリ本体と同じく、今日は緑の丸に白抜き数字。
            // cornerRadiusはAndroid 12未満では効かず四角になるが、表示は崩れない。
            Box(
                modifier = GlanceModifier.size(20.dp).cornerRadius(10.dp).background(WidgetAccent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    style = TextStyle(color = WidgetOnAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                )
            }
        } else {
            Text(
                text = date.dayOfMonth.toString(),
                style = TextStyle(
                    color = widgetWeekdayColor(columnIndex, if (isSelected) WidgetOnSelected else WidgetOnBackground),
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 12.sp
                )
            )
        }
        if (hasSchedules) {
            Box(modifier = GlanceModifier.size(4.dp).cornerRadius(2.dp).background(WidgetAccent)) {}
        }
    }
}

/** 実際の分岐カーブ描画(Canvas)はGlanceでは使えないため、矢印記号で簡易的にフローを表現する。 */
@Composable
private fun ScheduleFlowRowSimple(item: ScheduleWithLinks, onClick: Action) {
    Column(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp).clickable(onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = item.schedule.startText(timeWidgetFormatter),
                style = TextStyle(color = WidgetSubText, fontSize = 12.sp),
                modifier = GlanceModifier.width(44.dp)
            )
            Text(
                text = item.schedule.title,
                style = TextStyle(color = WidgetOnBackground, fontWeight = FontWeight.Bold, fontSize = 13.sp),
                maxLines = 1
            )
        }
        // リンクは双方向に保存されているため、前の予定も含まれる。次につながる予定を「→」で、
        // 後の予定がなければ直前の予定を「←」で示す。時刻だけではどの日か分からないので日付も出す。
        val schedule = item.schedule
        val next = item.linkedSchedules.firstOrNull {
            // アプリ本体(ScheduleFlowComponentsのisLater)と同じ順序付け。同時刻はidで決める。
            when {
                it.date != schedule.date -> it.date > schedule.date
                it.startTime != schedule.startTime -> it.startTime > schedule.startTime
                else -> it.id > schedule.id
            }
        }
        val linked = next ?: item.linkedSchedules.lastOrNull()
        if (linked != null) {
            Row {
                Spacer(modifier = GlanceModifier.width(44.dp))
                Text(
                    text = (if (next != null) "→ " else "← ") +
                        "${linked.date.format(linkedDateWidgetFormatter)} " +
                        "${linked.startText(timeWidgetFormatter)} ${linked.title}",
                    style = TextStyle(color = WidgetSubText, fontSize = 12.sp),
                    maxLines = 1
                )
            }
        }
    }
}
