package com.example.schedulelink.ui.flow

import com.example.schedulelink.data.timeRangeText
import com.example.schedulelink.data.startText
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.schedulelink.data.GoalEntity
import com.example.schedulelink.data.GoalType
import com.example.schedulelink.data.MilestoneEntity
import com.example.schedulelink.data.MilestoneStatus
import com.example.schedulelink.data.ScheduleEntity
import com.example.schedulelink.ui.common.AppProgressBar
import com.example.schedulelink.ui.common.EmptyState
import com.example.schedulelink.ui.common.TodayBadge
import com.example.schedulelink.ui.tag.TagLabels
import com.example.schedulelink.ui.tag.matchesTagFilter
import com.example.schedulelink.ui.theme.Dimens
import com.example.schedulelink.ui.theme.LocalIsDarkTheme
import com.example.schedulelink.ui.theme.Motion
import com.example.schedulelink.ui.theme.PeerLinkColorDark
import com.example.schedulelink.ui.theme.PeerLinkColorLight
import com.example.schedulelink.ui.theme.TodayLineColorDark
import com.example.schedulelink.ui.theme.TodayLineColorLight
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.example.schedulelink.ui.theme.connectorColor
import com.example.schedulelink.ui.theme.SaturdayColorDark
import com.example.schedulelink.ui.theme.SaturdayColorLight
import com.example.schedulelink.ui.theme.SundayColorDark
import com.example.schedulelink.ui.theme.SundayColorLight
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---------------------------------------------------------------------------
// データ: 大目的 → 中日程 → 小日程 の入れ子。表示用の行への展開は開閉状態に応じて画面側で行う。
// ---------------------------------------------------------------------------

/** 小日程からつながる別の小日程。[isLater]なら「→」、そうでなければ「←」で示す。 */
data class OutlineLink(val schedule: ScheduleEntity, val milestoneTitle: String?, val isLater: Boolean)

data class OutlineSchedule(val schedule: ScheduleEntity, val links: List<OutlineLink>)

data class OutlineMilestone(
    val milestone: MilestoneEntity,
    val status: NodeStatus,
    val schedules: List<OutlineSchedule>,
    /** タグで絞り込む前の小日程の数(絞り込み中も、件数の表示は変えない)。 */
    val totalScheduleCount: Int = schedules.size
)

data class OutlineGoal(
    val goal: GoalEntity,
    val status: NodeStatus,
    val milestones: List<OutlineMilestone>,
    val doneMilestoneCount: Int,
    /** タグで絞り込む前の中日程の数(進み具合の分母)。 */
    val totalMilestoneCount: Int = milestones.size,
    /** 大目的の色の番号(タイムラインの帯の色と同じ。goalColorSlots)。 */
    val colorSlot: Int = 0
)

data class TreeOutline(val goals: List<OutlineGoal>, val unassigned: List<OutlineSchedule>) {
    val isEmpty: Boolean get() = goals.isEmpty() && unassigned.isEmpty()
}

/** アプリ本体(ScheduleFlowComponentsのisLater)と同じ順序付け。同じ日時ならidで決める。 */
private fun isLater(candidate: ScheduleEntity, reference: ScheduleEntity): Boolean = when {
    candidate.date != reference.date -> candidate.date > reference.date
    candidate.startTime != reference.startTime -> candidate.startTime > reference.startTime
    else -> candidate.id > reference.id
}

private val scheduleOrder = compareBy<ScheduleEntity>({ it.date }, { it.startTime }, { it.id })

fun buildTreeOutline(
    goals: List<GoalEntity>,
    milestones: List<MilestoneEntity>,
    schedules: List<ScheduleEntity>,
    today: LocalDate = LocalDate.now()
): TreeOutline {
    val scheduleById = schedules.associateBy { it.id }
    val milestoneTitleById = milestones.associate { it.id to it.title }

    fun outlineOf(schedule: ScheduleEntity) = OutlineSchedule(
        schedule = schedule,
        links = schedule.linkedIds
            .distinct()
            .mapNotNull { scheduleById[it] }
            .sortedWith(scheduleOrder)
            .map { linked ->
                OutlineLink(linked, linked.milestoneId?.let { milestoneTitleById[it] }, isLater(linked, schedule))
            }
    )

    val schedulesByMilestone = schedules.filter { it.milestoneId != null }.groupBy { it.milestoneId!! }
    val milestonesByGoal = milestones.groupBy { it.goalId }
    // 色はタイムラインと同じ割り当てにする(絞り込みや並べ替えで変わらないよう、全大目的から決める)。
    val colorSlots = goalColorSlots(goals)

    val outlineGoals = goals.map { goal ->
        val goalMilestones = milestonesByGoal[goal.id].orEmpty().map { milestone ->
            OutlineMilestone(
                milestone = milestone,
                status = milestone.status.toNodeStatus(),
                schedules = schedulesByMilestone[milestone.id].orEmpty().sortedWith(scheduleOrder).map(::outlineOf)
            )
        }
        OutlineGoal(
            goal = goal,
            status = goalNodeStatus(goal, goalMilestones.map { it.status }, today),
            milestones = goalMilestones,
            doneMilestoneCount = goalMilestones.count { it.milestone.status == MilestoneStatus.DONE },
            colorSlot = colorSlots[goal.id] ?: 0
        )
    }
        // 済んだ大目的は下へ。それ以外は始まりの早い順(開始日のない目的は後ろ)。
        .sortedWith(compareBy({ it.status == NodeStatus.DONE }, { it.goal.startDate ?: LocalDate.MAX }))

    // 中日程(またはその大目的)が削除済みなどでツリーに出ない小日程も「中日程なし」にまとめる。
    val goalIds = goals.map { it.id }.toSet()
    val knownMilestoneIds = milestones.filter { it.goalId in goalIds }.map { it.id }.toSet()
    val unassigned = schedules
        .filter { it.milestoneId == null || it.milestoneId !in knownMilestoneIds }
        .sortedWith(scheduleOrder)
        .map(::outlineOf)

    return TreeOutline(outlineGoals, unassigned)
}

/**
 * タグで絞り込む。何も選んでいなければそのまま返す。項目自身にタグが合えばその下は全部残し、
 * 合わない大目的・中日程は、合う項目を下に持つときだけ(経路として)残す。
 */
fun filterOutlineByTags(outline: TreeOutline, filter: Set<String>, knownTagIds: Set<String>): TreeOutline {
    if (filter.isEmpty()) return outline
    fun matches(tagIds: List<String>) = matchesTagFilter(tagIds, filter, knownTagIds)

    val goals = outline.goals.mapNotNull { goal ->
        if (matches(goal.goal.tagIds)) return@mapNotNull goal
        val milestones = goal.milestones.mapNotNull { milestone ->
            if (matches(milestone.milestone.tagIds)) {
                milestone
            } else {
                val schedules = milestone.schedules.filter { matches(it.schedule.tagIds) }
                if (schedules.isEmpty()) null else milestone.copy(schedules = schedules)
            }
        }
        if (milestones.isEmpty()) null else goal.copy(milestones = milestones)
    }
    return TreeOutline(goals, outline.unassigned.filter { matches(it.schedule.tagIds) })
}

/**
 * タグの順(タグを作った順)に並べ替える。大目的・中日程・小日程それぞれの階層の中で、
 * 項目に付いたタグのうち一番前のタグの順に並べ、タグのない項目は後ろにする。同じタグの中では
 * 元の並び(日付順など)を保つ。済んだ大目的が後ろに来る並びは変えない。
 */
fun sortOutlineByTags(outline: TreeOutline, tagOrder: Map<String, Int>): TreeOutline {
    fun rank(tagIds: List<String>): Int = tagIds.mapNotNull { tagOrder[it] }.minOrNull() ?: Int.MAX_VALUE
    val goals = outline.goals
        .map { goal ->
            goal.copy(
                milestones = goal.milestones
                    .map { milestone ->
                        milestone.copy(schedules = milestone.schedules.sortedBy { rank(it.schedule.tagIds) })
                    }
                    .sortedBy { rank(it.milestone.tagIds) }
            )
        }
        .sortedWith(compareBy({ it.status == NodeStatus.DONE }, { rank(it.goal.tagIds) }))
    return TreeOutline(goals, outline.unassigned.sortedBy { rank(it.schedule.tagIds) })
}

// ---------------------------------------------------------------------------
// 表示用の行(開閉状態を反映して平らに並べる。LazyColumnの1行 = 1要素)
// ---------------------------------------------------------------------------

private sealed interface OutlineRow {
    val key: String
    val level: Int
    /** 左端に引く大目的の色のレールの色番号。[NO_RAIL]ならレールなし、-1は「中日程なし」(primary)。 */
    val railSlot: Int

    data class Goal(val item: OutlineGoal, val expanded: Boolean) : OutlineRow {
        override val key = "g:${item.goal.id}"
        override val level = 0
        override val railSlot = NO_RAIL
    }

    data class Milestone(val item: OutlineMilestone, val expanded: Boolean, override val railSlot: Int) : OutlineRow {
        override val key = "m:${item.milestone.id}"
        override val level = 1
    }

    data class Unassigned(val count: Int, val expanded: Boolean) : OutlineRow {
        override val key = KEY_UNASSIGNED
        override val level = 0
        override val railSlot = NO_RAIL
    }

    data class Schedule(
        val item: OutlineSchedule,
        override val level: Int,
        val linksExpanded: Boolean,
        override val railSlot: Int
    ) : OutlineRow {
        override val key = "s:${item.schedule.id}"
    }

    data class Link(val scheduleId: String, val link: OutlineLink, override val level: Int, override val railSlot: Int) : OutlineRow {
        override val key = "l:$scheduleId:${link.schedule.id}"
    }

    data class PastCollapsed(
        val groupId: String,
        val count: Int,
        override val level: Int,
        val expanded: Boolean,
        override val railSlot: Int
    ) : OutlineRow {
        override val key = "p:$groupId"
    }

    /** [showLabel]: 直後の予定が今日なら、その行の「今日」と重ならないよう線だけにする。 */
    data class TodayDivider(val groupId: String, override val level: Int, val showLabel: Boolean, override val railSlot: Int) : OutlineRow {
        override val key = "t:$groupId"
    }
}

private const val KEY_UNASSIGNED = "u"
private const val NO_RAIL = Int.MIN_VALUE
/** 過去の小日程がこれより多いと「過去の予定 N件」の1行にたたむ。 */
private const val PAST_COLLAPSE_THRESHOLD = 3

private fun expansionKeyOfLinks(scheduleId: String) = "l:$scheduleId"

/** 済んでいない大目的・中日程は開いておく(開閉を変えたものだけ[isExpanded]側で覚える)。 */
private fun flattenOutline(
    outline: TreeOutline,
    today: LocalDate,
    isExpanded: (key: String, default: Boolean) -> Boolean
): List<OutlineRow> {
    val rows = mutableListOf<OutlineRow>()

    fun addSchedule(item: OutlineSchedule, level: Int, slot: Int) {
        val linksExpanded = item.links.isNotEmpty() && isExpanded(expansionKeyOfLinks(item.schedule.id), false)
        rows += OutlineRow.Schedule(item, level, linksExpanded, slot)
        if (linksExpanded) {
            item.links.forEach { rows += OutlineRow.Link(item.schedule.id, it, level, slot) }
        }
    }

    fun addSchedules(groupId: String, schedules: List<OutlineSchedule>, level: Int, slot: Int) {
        val past = schedules.filter { it.schedule.date < today }
        val upcoming = schedules.filter { it.schedule.date >= today }
        if (past.size > PAST_COLLAPSE_THRESHOLD) {
            val expanded = isExpanded("p:$groupId", false)
            rows += OutlineRow.PastCollapsed(groupId, past.size, level, expanded, slot)
            if (expanded) past.forEach { addSchedule(it, level, slot) }
        } else {
            past.forEach { addSchedule(it, level, slot) }
        }
        // 過去と今後の境目に「今日」の線を引き、今どこにいるかを一目で分かるようにする。
        if (past.isNotEmpty() && upcoming.isNotEmpty()) {
            rows += OutlineRow.TodayDivider(groupId, level, showLabel = upcoming.first().schedule.date != today, railSlot = slot)
        }
        upcoming.forEach { addSchedule(it, level, slot) }
    }

    for (goal in outline.goals) {
        val goalRow = OutlineRow.Goal(goal, isExpanded("g:${goal.goal.id}", goal.status != NodeStatus.DONE))
        rows += goalRow
        if (!goalRow.expanded) continue
        for (milestone in goal.milestones) {
            // 小日程のない中日程は開閉できない1行にする(「小日程なし」は要約に出す)。
            val expanded = milestone.schedules.isNotEmpty() &&
                isExpanded("m:${milestone.milestone.id}", milestone.status != NodeStatus.DONE)
            rows += OutlineRow.Milestone(milestone, expanded, goal.colorSlot)
            if (expanded) addSchedules(milestone.milestone.id, milestone.schedules, 2, goal.colorSlot)
        }
    }

    if (outline.unassigned.isNotEmpty()) {
        val header = OutlineRow.Unassigned(outline.unassigned.size, isExpanded(KEY_UNASSIGNED, false))
        rows += header
        if (header.expanded) addSchedules(KEY_UNASSIGNED, outline.unassigned, 1, -1)
    }
    return rows
}

// ---------------------------------------------------------------------------
// 画面
// ---------------------------------------------------------------------------

// 横の位置。開閉の矢印は行の右端に置き、本文は 大目的 < 中日程 < 小日程 の順に必ず右へ下がる。
/** 大目的の左のアクセント(4dp)と、本文の開始位置。 */
private val GOAL_START = 16.dp
/** 中日程の本文の開始位置。 */
private val MILESTONE_START = 36.dp
/** 小日程の日付の列の開始位置と幅(本文はその右から)。 */
private val SCHEDULE_START = 52.dp
private val DATE_COLUMN = 48.dp
/** 大目的の色のレールの横位置(中日程の本文の少し左)。 */
private val RAIL_X = 22.dp

private val outlineDateFormatter = DateTimeFormatter.ofPattern("M/d", Locale.JAPAN)
private val outlineWeekdayFormatter = DateTimeFormatter.ofPattern("E", Locale.JAPAN)
private val outlineLinkDateFormatter = DateTimeFormatter.ofPattern("M/d(E)", Locale.JAPAN)
private val outlineTimeFormatter = DateTimeFormatter.ofPattern("H:mm")

/** 開閉状態(ユーザーが変えたものだけ)。画面回転やプロセス再生成でも保つ。 */
private val ExpansionSaver = Saver<SnapshotStateMap<String, Boolean>, ArrayList<String>>(
    save = { map -> ArrayList(map.map { (key, expanded) -> (if (expanded) "1" else "0") + key }) },
    restore = { saved ->
        mutableStateMapOf<String, Boolean>().apply { saved.forEach { put(it.substring(1), it.first() == '1') } }
    }
)

/** ツリーの開閉状態(ユーザーが変えたものだけ)。画面回転やプロセス再生成でも保つ。 */
@Composable
fun rememberOutlineExpansion(): SnapshotStateMap<String, Boolean> =
    rememberSaveable(saver = ExpansionSaver) { mutableStateMapOf<String, Boolean>() }

/** 開閉の既定値。タグで絞り込み中は、大目的・中日程・中日程なしの予定を既定で開く。 */
private fun defaultExpanded(key: String, default: Boolean, expandMatches: Boolean): Boolean =
    default || (expandMatches && (key.startsWith("g:") || key.startsWith("m:") || key == KEY_UNASSIGNED))

/**
 * まとめて開閉する対象のキーと、その既定値。大目的・小日程のある中日程・中日程なしの予定。
 * 過去の予定のたたみ(p:)とつながる予定(l:)は個別の操作に任せ、対象にしない。
 */
private fun bulkExpandKeys(outline: TreeOutline): List<Pair<String, Boolean>> = buildList {
    outline.goals.forEach { goal ->
        add("g:${goal.goal.id}" to (goal.status != NodeStatus.DONE))
        goal.milestones.filter { it.schedules.isNotEmpty() }.forEach { m ->
            add("m:${m.milestone.id}" to (m.status != NodeStatus.DONE))
        }
    }
    if (outline.unassigned.isNotEmpty()) add(KEY_UNASSIGNED to false)
}

/** 対象がすべて開いているか(ボタンを「すべて閉じる」にするか「すべて開く」にするかの判定)。 */
fun isOutlineFullyExpanded(outline: TreeOutline, expansion: Map<String, Boolean>, expandMatches: Boolean): Boolean =
    bulkExpandKeys(outline).all { (key, default) -> expansion[key] ?: defaultExpanded(key, default, expandMatches) }

/**
 * 対象をまとめて開く/閉じる。既定値と違うものだけを書き込み、既定値と同じになるものは記憶を消す
 * (ユーザーが変えたものだけを覚える方針のまま。完了した中日程が既定で閉じる動きも残る)。
 */
fun setOutlineExpanded(
    outline: TreeOutline,
    expansion: SnapshotStateMap<String, Boolean>,
    expanded: Boolean,
    expandMatches: Boolean
) {
    Snapshot.withMutableSnapshot {
        bulkExpandKeys(outline).forEach { (key, default) ->
            if (defaultExpanded(key, default, expandMatches) == expanded) expansion.remove(key) else expansion[key] = expanded
        }
    }
}

private val rowAppearSpec = tween<Float>(Motion.DurationMedium)
private val rowDisappearSpec = tween<Float>(Motion.DurationShort)

/**
 * 全体マップの「ツリー」表示。大目的→中日程→小日程を字下げで並べ、開閉できる一覧にする。
 * タイムライン表示と違って線が交差せず、題名も省略されずに読める。色は「どの大目的か」を表し、
 * タイムラインの帯の色と同じ。
 */
@Composable
fun WholeTreeOutlineView(
    outline: TreeOutline,
    onGoalClick: (String) -> Unit,
    onMilestoneClick: (String) -> Unit,
    onScheduleClick: (String) -> Unit,
    onAddGoalClick: () -> Unit,
    /** 開閉状態。画面側で[rememberOutlineExpansion]で持つ(まとめて開閉するボタンと共有するため)。 */
    expansion: SnapshotStateMap<String, Boolean>,
    modifier: Modifier = Modifier,
    /** タグで絞り込み中は、合う項目が閉じた大目的・中日程の中に隠れないよう、既定で開く。 */
    expandMatches: Boolean = false
) {
    if (outline.isEmpty) {
        EmptyState(
            icon = Icons.Outlined.Flag,
            message = "まだ大目的がありません",
            modifier = modifier.fillMaxSize(),
            actionLabel = "大目的を追加",
            onAction = onAddGoalClick
        )
        return
    }

    val today = remember { LocalDate.now() }
    fun defaultOf(key: String, default: Boolean): Boolean = defaultExpanded(key, default, expandMatches)
    val rows = flattenOutline(outline, today) { key, default -> expansion[key] ?: defaultOf(key, default) }
    fun toggle(key: String, default: Boolean) {
        expansion[key] = !(expansion[key] ?: defaultOf(key, default))
    }

    // 初めて開いたときは、進行中の大目的が画面の先頭に来るようにする。
    val listState = rememberLazyListState()
    var initialScrollDone by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!initialScrollDone) {
            val index = rows.indexOfFirst { it is OutlineRow.Goal && it.item.status == NodeStatus.ACTIVE }
            if (index > 0) listState.scrollToItem(index)
            initialScrollDone = true
        }
    }

    val isDark = LocalIsDarkTheme.current
    val primary = MaterialTheme.colorScheme.primary
    fun colorOf(slot: Int): Color = if (slot >= 0) connectorColor(slot, isDark) else primary
    val linkColor = if (isDark) PeerLinkColorDark else PeerLinkColorLight
    val todayColor = if (isDark) TodayLineColorDark else TodayLineColorLight

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = Dimens.FabClearance)
    ) {
        items(rows, key = { it.key }, contentType = { it::class.simpleName }) { row ->
            val itemModifier = Modifier
                .animateItem(
                    fadeInSpec = rowAppearSpec,
                    placementSpec = tween(Motion.DurationLong, easing = Motion.Emphasized),
                    fadeOutSpec = rowDisappearSpec
                )
                .rail(if (row.railSlot == NO_RAIL) null else colorOf(row.railSlot))
            when (row) {
                is OutlineRow.Goal -> GoalOutlineRow(
                    row = row,
                    color = colorOf(row.item.colorSlot),
                    onClick = { onGoalClick(row.item.goal.id) },
                    onToggle = { toggle(row.key, row.item.status != NodeStatus.DONE) },
                    modifier = itemModifier
                )
                is OutlineRow.Milestone -> MilestoneOutlineRow(
                    row = row,
                    color = colorOf(row.railSlot),
                    onClick = { onMilestoneClick(row.item.milestone.id) },
                    onToggle = { toggle(row.key, row.item.status != NodeStatus.DONE) },
                    modifier = itemModifier
                )
                is OutlineRow.Unassigned -> UnassignedOutlineRow(
                    row = row,
                    color = primary,
                    onToggle = { toggle(row.key, false) },
                    modifier = itemModifier
                )
                is OutlineRow.Schedule -> ScheduleOutlineRow(
                    row = row,
                    today = today,
                    linkColor = linkColor,
                    onClick = { onScheduleClick(row.item.schedule.id) },
                    onToggleLinks = { toggle(expansionKeyOfLinks(row.item.schedule.id), false) },
                    modifier = itemModifier
                )
                is OutlineRow.Link -> LinkOutlineRow(
                    row = row,
                    linkColor = linkColor,
                    onClick = { onScheduleClick(row.link.schedule.id) },
                    modifier = itemModifier
                )
                is OutlineRow.PastCollapsed -> Row(
                    modifier = itemModifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(onClickLabel = if (row.expanded) "過去の予定をたたむ" else "過去の予定を表示") { toggle(row.key, false) }
                        .padding(start = SCHEDULE_START, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (row.expanded) "過去の予定 ${row.count}件をたたむ" else "過去の予定 ${row.count}件",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    ExpandChevron(expanded = row.expanded, label = "過去の予定", onToggle = { toggle(row.key, false) })
                }
                is OutlineRow.TodayDivider -> TodayDividerRow(
                    showLabel = row.showLabel,
                    lineColor = todayColor,
                    modifier = itemModifier
                )
            }
        }
    }
}

/** 大目的の配下の行の左端に、その大目的の色の縦のレールを1本引く(どの大目的の中かが色で分かる)。 */
private fun Modifier.rail(color: Color?): Modifier =
    if (color == null) this else drawBehind {
        val x = RAIL_X.toPx()
        drawLine(color.copy(alpha = 0.75f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 3.dp.toPx())
    }

@Composable
private fun ExpandChevron(expanded: Boolean, label: String, onToggle: () -> Unit) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 0f else -90f,
        animationSpec = tween(Motion.DurationMedium, easing = Motion.Standard),
        label = "chevron"
    )
    IconButton(onClick = onToggle) {
        Icon(
            Icons.Default.ExpandMore,
            contentDescription = if (expanded) "${label}を閉じる" else "${label}を開く",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.rotate(rotation)
        )
    }
}

/** 進み具合の小さな丸。済んだら塗りつぶし、進行中は半分、未着手は輪郭だけ。 */
@Composable
private fun StatusDot(status: NodeStatus, color: Color) {
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .border(1.5.dp, color, CircleShape)
            .drawBehind {
                when (status) {
                    NodeStatus.DONE -> drawCircle(color)
                    NodeStatus.ACTIVE -> drawRect(color, size = size.copy(width = size.width / 2f))
                    NodeStatus.UPCOMING -> Unit
                }
            }
    )
}

private fun statusLabelOf(status: NodeStatus): String = when (status) {
    NodeStatus.DONE -> "完了"
    NodeStatus.ACTIVE -> "進行中"
    NodeStatus.UPCOMING -> "未着手"
}

@Composable
private fun GoalOutlineRow(
    row: OutlineRow.Goal,
    color: Color,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier
) {
    val goal = row.item.goal
    val total = row.item.totalMilestoneCount
    val done = row.item.doneMilestoneCount
    val isDone = row.item.status == NodeStatus.DONE
    val summary = listOfNotNull(
        formatRangeSubtitle(goal.startDate, goal.endDate).ifBlank { null },
        when {
            goal.type == GoalType.HABIT -> "継続する習慣"
            total > 0 -> "中日程 $total"
            else -> "中日程なし"
        },
        if (isDone) "完了" else null
    ).joinToString(" · ")

    // 大目的どうしの区切りが分かるよう、上に間を空けて一段明るい面に載せ、左に大目的の色の印を付ける。
    Row(
        modifier = modifier
            .padding(top = 16.dp)
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClickLabel = "大目的の詳細を開く", onClick = onClick)
            .drawBehind { drawRect(color, size = size.copy(width = 4.dp.toPx())) }
            .padding(start = GOAL_START, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(vertical = 12.dp)) {
            Text(
                text = goal.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false)
                )
                // 中日程の進み具合は、行末の小さなバーと数で示す(全幅のバーは使わない)。
                if (goal.type == GoalType.PHASED && total > 0) {
                    Spacer(modifier = Modifier.width(12.dp))
                    LinearProgressIndicator(
                        progress = { done.toFloat() / total },
                        modifier = Modifier.width(56.dp).height(4.dp),
                        color = color,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        strokeCap = StrokeCap.Round,
                        gapSize = 0.dp,
                        drawStopIndicator = {}
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "$done/$total",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TagLabels(goal.tagIds, modifier = Modifier.padding(top = 2.dp))
        }
        ExpandChevron(expanded = row.expanded, label = goal.title, onToggle = onToggle)
    }
}

@Composable
private fun MilestoneOutlineRow(
    row: OutlineRow.Milestone,
    color: Color,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier
) {
    val milestone = row.item.milestone
    val count = row.item.totalScheduleCount
    val isDone = row.item.status == NodeStatus.DONE
    val summary = listOfNotNull(
        statusLabelOf(row.item.status),
        formatRangeSubtitle(milestone.startDate, milestone.endDate).ifBlank { null },
        if (count > 0) "小日程 $count" else "小日程なし"
    ).joinToString(" · ")
    val canExpand = row.item.schedules.isNotEmpty()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClickLabel = "中日程の詳細を開く", onClick = onClick)
            .padding(start = MILESTONE_START, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                text = milestone.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(row.item.status, color)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TagLabels(milestone.tagIds, modifier = Modifier.padding(top = 2.dp))
        }
        if (canExpand) {
            ExpandChevron(expanded = row.expanded, label = milestone.title, onToggle = onToggle)
        } else {
            // 開くものがないときも、行の高さと右端の揃いを保つ。
            Spacer(modifier = Modifier.size(48.dp))
        }
    }
}

@Composable
private fun UnassignedOutlineRow(row: OutlineRow.Unassigned, color: Color, onToggle: () -> Unit, modifier: Modifier) {
    Row(
        modifier = modifier
            .padding(top = 16.dp)
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onToggle)
            .drawBehind { drawRect(color, size = size.copy(width = 4.dp.toPx())) }
            .padding(start = GOAL_START, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(vertical = 12.dp)) {
            Text("中日程なしの予定", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                text = "小日程 ${row.count}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        ExpandChevron(expanded = row.expanded, label = "中日程なしの予定", onToggle = onToggle)
    }
}

@Composable
private fun ScheduleOutlineRow(
    row: OutlineRow.Schedule,
    today: LocalDate,
    linkColor: Color,
    onClick: () -> Unit,
    onToggleLinks: () -> Unit,
    modifier: Modifier
) {
    val schedule = row.item.schedule
    val isPast = schedule.date < today
    val isDark = LocalIsDarkTheme.current
    // 過ぎた予定は全体を一段薄い文字色にする(小日程には完了の印がないので「✓」は付けない)。
    val textColor = if (isPast) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    val weekdayColor = if (isPast) MaterialTheme.colorScheme.onSurfaceVariant else when (schedule.date.dayOfWeek) {
        java.time.DayOfWeek.SATURDAY -> if (isDark) SaturdayColorDark else SaturdayColorLight
        java.time.DayOfWeek.SUNDAY -> if (isDark) SundayColorDark else SundayColorLight
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .semantics { if (isPast) stateDescription = "過去の予定" }
            .padding(start = SCHEDULE_START, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 日付の列。
        Column(modifier = Modifier.width(DATE_COLUMN), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = schedule.date.format(outlineDateFormatter),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = textColor
            )
            Text(
                text = schedule.date.format(outlineWeekdayFormatter),
                style = MaterialTheme.typography.labelSmall,
                color = weekdayColor
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = schedule.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = textColor,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (schedule.date == today) {
                    Spacer(modifier = Modifier.width(8.dp))
                    TodayBadge()
                }
            }
            // 時刻とタグは1行にまとめる。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = schedule.timeRangeText(outlineTimeFormatter),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (schedule.tagIds.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    TagLabels(schedule.tagIds)
                }
            }
        }
        val linkCount = row.item.links.size
        if (linkCount > 0) {
            // 線を引く代わりに件数だけ示し、タップでつながる予定を行の下に開く。
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .clickable(
                        onClickLabel = if (row.linksExpanded) "つながる予定を閉じる" else "つながる予定を表示"
                    ) { onToggleLinks() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Link, contentDescription = "つながる予定", tint = linkColor, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = linkCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = linkColor
                )
            }
        } else {
            Spacer(modifier = Modifier.width(8.dp))
        }
    }
}

@Composable
private fun LinkOutlineRow(row: OutlineRow.Link, linkColor: Color, onClick: () -> Unit, modifier: Modifier) {
    val link = row.link
    val shape = MaterialTheme.shapes.medium
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = SCHEDULE_START + DATE_COLUMN + 8.dp, end = 12.dp, bottom = 6.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(linkColor.copy(alpha = 0.08f))
                .border(1.dp, linkColor.copy(alpha = 0.6f), shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = (if (link.isLater) "→ " else "← ") +
                    "${link.schedule.date.format(outlineLinkDateFormatter)} ${link.schedule.startText(outlineTimeFormatter)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = linkColor
            )
            Text(
                text = (link.milestoneTitle?.let { "$it › " } ?: "") + link.schedule.title,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/** 過去と今後の境目。タイムラインの今日の線と同じ色の破線と「今日」の文字。 */
@Composable
private fun TodayDividerRow(showLabel: Boolean, lineColor: Color, modifier: Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .padding(start = SCHEDULE_START, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showLabel) {
            Text("今日", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = lineColor)
            Spacer(modifier = Modifier.width(8.dp))
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(2.dp)
                .drawBehind {
                    drawLine(
                        lineColor,
                        Offset(0f, size.height / 2f),
                        Offset(size.width, size.height / 2f),
                        strokeWidth = size.height,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                    )
                }
        )
    }
}
