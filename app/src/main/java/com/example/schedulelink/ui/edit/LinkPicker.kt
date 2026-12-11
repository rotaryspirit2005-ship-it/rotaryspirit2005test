package com.example.schedulelink.ui.edit

import com.example.schedulelink.data.timeRangeText
import com.example.schedulelink.data.startText
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.schedulelink.data.GoalEntity
import com.example.schedulelink.data.MilestoneEntity
import com.example.schedulelink.data.ScheduleEntity
import com.example.schedulelink.ui.common.EmptyState
import com.example.schedulelink.ui.common.commonTimeFormatter
import com.example.schedulelink.ui.common.shortDateFormatter
import com.example.schedulelink.ui.tag.TagDots
import com.example.schedulelink.ui.theme.Dimens
import kotlinx.coroutines.launch
import java.time.LocalDate

// 予定の編集画面の「つながる予定」。フォームにはリンク中の予定だけを短く出し、
// 選ぶのは下から出るシートで行う(中日程ごとにまとめ、検索でも探せる)。

private const val NO_MILESTONE_KEY = "__none__"

/** シートに並べる1グループ(中日程ごと。[milestoneId]がnullなら「中日程なし」)。 */
private class LinkGroup(
    val key: String,
    val title: String,
    val subtitle: String?,
    val isCurrent: Boolean,
    /** 常に見せる予定(今日以降と、開いた時点でリンク中だった過去の予定)。日付順。 */
    val shown: List<ScheduleEntity>,
    /** 「過去の予定」としてたたむ予定。日付順。 */
    val past: List<ScheduleEntity>
) {
    val all: List<ScheduleEntity> get() = shown + past
}

private fun ScheduleEntity.sortKey() = date.toEpochDay() * 24 * 60 + startTime.toSecondOfDay() / 60

/** 予定の日付と時刻の短い表示(「11月2日(月) 9:00〜10:00」)。 */
private fun ScheduleEntity.whenText(): String =
    "${date.format(shortDateFormatter)} ${timeRangeText(commonTimeFormatter)}"

/**
 * 候補を中日程ごとにまとめる。並びは「この予定の中日程」→ 大目的の順・中日程の順 → 「中日程なし」。
 * [query]が空でないときは、空白で区切ったすべての語を(タイトル・場所・メモ・中日程名・大目的名のどこかに)含む予定だけ残す。
 */
private fun buildLinkGroups(
    candidates: List<ScheduleEntity>,
    goals: List<GoalEntity>,
    milestones: List<MilestoneEntity>,
    currentMilestoneId: String?,
    initialLinked: Set<String>,
    query: String,
    today: LocalDate
): List<LinkGroup> {
    val milestoneById = milestones.associateBy { it.id }
    val goalById = goals.associateBy { it.id }
    val goalOrder = goals.withIndex().associate { (index, goal) -> goal.id to index }
    val words = query.trim().lowercase().split(Regex("[\\s　]+")).filter { it.isNotEmpty() }

    fun matches(schedule: ScheduleEntity, milestone: MilestoneEntity?): Boolean {
        if (words.isEmpty()) return true
        val text = listOf(
            schedule.title, schedule.location, schedule.memo,
            milestone?.title.orEmpty(), milestone?.let { goalById[it.goalId]?.title }.orEmpty()
        ).joinToString("\n").lowercase()
        return words.all { it in text }
    }

    val byMilestone = candidates
        .groupBy { schedule -> schedule.milestoneId?.takeIf { it in milestoneById } ?: NO_MILESTONE_KEY }
    val orderedKeys = byMilestone.keys.sortedWith(
        compareBy<String> { key ->
            when {
                key != NO_MILESTONE_KEY && key == currentMilestoneId -> 0
                key == NO_MILESTONE_KEY -> 2
                else -> 1
            }
        }.thenBy { key -> milestoneById[key]?.let { goalOrder[it.goalId] } ?: Int.MAX_VALUE }
            .thenBy { key -> milestoneById[key]?.orderIndex ?: 0 }
            .thenBy { key -> milestoneById[key]?.startDate ?: LocalDate.MAX }
    )
    return orderedKeys.mapNotNull { key ->
        val milestone = milestoneById[key]
        val items = byMilestone.getValue(key).filter { matches(it, milestone) }.sortedBy { it.sortKey() }
        if (items.isEmpty()) return@mapNotNull null
        // 検索中は過去の予定もたたまずに出す。
        val (shown, past) = if (words.isNotEmpty()) {
            items to emptyList()
        } else {
            items.partition { !it.date.isBefore(today) || it.id in initialLinked }
        }
        LinkGroup(
            key = key,
            title = milestone?.title ?: "中日程なし",
            subtitle = milestone?.let { goalById[it.goalId]?.title },
            isCurrent = milestone != null && key == currentMilestoneId,
            shown = shown,
            past = past
        )
    }
}

/**
 * フォームに出す「つながる予定」のまとめ。リンク中の予定を日付順に並べ、×で外せる。
 * 下のボタンで、選ぶためのシートを開く。
 */
@Composable
fun LinkedSchedulesSummary(
    linked: List<ScheduleEntity>,
    hasCandidates: Boolean,
    onRemove: (String) -> Unit,
    onOpenPicker: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!hasCandidates) {
            Text(
                text = "リンクできる予定がありません",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }
        if (linked.isEmpty()) {
            Text(
                text = "まだリンクしていません。日付を変えたときに一緒にずらしたい予定などをつなげます",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        linked.sortedBy { it.sortKey() }.forEach { schedule ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Outlined.Link,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 12.dp).size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(schedule.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = schedule.whenText(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { onRemove(schedule.id) }) {
                    Icon(Icons.Default.Close, contentDescription = "「${schedule.title}」とのリンクを外す")
                }
            }
        }
        OutlinedButton(onClick = onOpenPicker, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(if (linked.isEmpty()) "つなげる予定を選ぶ" else "予定を選ぶ(${linked.size}件リンク中)")
        }
    }
}

/**
 * つなげる予定を選ぶシート。中日程ごとにたたんで並べ、上の欄で探せる。
 * チェックはその場で[onToggle]に反映する(「完了」は閉じるだけ)。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkPickerSheet(
    candidates: List<ScheduleEntity>,
    goals: List<GoalEntity>,
    milestones: List<MilestoneEntity>,
    currentMilestoneId: String?,
    linkedIds: Set<String>,
    onToggle: (id: String, checked: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val today = remember { LocalDate.now() }
    // 開いた時点でリンク中だったもの。チェックを外しても行が消えたりグループが閉じたりしないよう、これで判断する。
    val initialLinked = remember { linkedIds }
    var query by remember { mutableStateOf("") }
    // 利用者が開閉したグループ(キー → 開いているか)。触っていないグループは既定の開き方に従う。
    val expandedOverride = remember { mutableStateMapOf<String, Boolean>() }
    val pastOpened = remember { mutableStateMapOf<String, Boolean>() }
    val searching = query.isNotBlank()

    val groups = remember(candidates, goals, milestones, currentMilestoneId, query) {
        buildLinkGroups(candidates, goals, milestones, currentMilestoneId, initialLinked, query, today)
    }

    fun close() {
        focusManager.clearFocus()
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight().imePadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = Dimens.ScreenPadding, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "つなげる予定を選ぶ",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() }
                )
                TextButton(onClick = { close() }) { Text("完了") }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("予定・中日程・大目的の名前で探す") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "入力を消す")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.ScreenPadding, vertical = 8.dp)
            )
            if (groups.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Search,
                    message = if (searching) "「${query.trim()}」に当てはまる予定はありません" else "リンクできる予定がありません",
                    showIcon = false,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    groups.forEach { group ->
                        // 既定では「この予定の中日程」と、開いた時点でリンク中の予定があるグループだけ開く。
                        val defaultOpen = group.isCurrent || group.all.any { it.id in initialLinked }
                        val expanded = searching || (expandedOverride[group.key] ?: defaultOpen)
                        item(key = "h_" + group.key) {
                            LinkGroupHeader(
                                group = group,
                                checkedCount = group.all.count { it.id in linkedIds },
                                expanded = expanded,
                                enabled = !searching,
                                onToggle = { expandedOverride[group.key] = !expanded }
                            )
                        }
                        if (expanded) {
                            items(group.shown, key = { "s_" + it.id }) { schedule ->
                                LinkCandidateRow(schedule, schedule.id in linkedIds, onToggle)
                            }
                            if (group.past.isNotEmpty()) {
                                val pastOpen = pastOpened[group.key] == true
                                item(key = "p_" + group.key) {
                                    TextButton(
                                        onClick = { pastOpened[group.key] = !pastOpen },
                                        modifier = Modifier.padding(start = 8.dp)
                                    ) {
                                        Text(if (pastOpen) "過去の予定をたたむ" else "過去の予定(${group.past.size}件)を表示")
                                    }
                                }
                                if (pastOpen) {
                                    items(group.past, key = { "o_" + it.id }) { schedule ->
                                        LinkCandidateRow(schedule, schedule.id in linkedIds, onToggle, past = true)
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.heightIn(min = 24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun LinkGroupHeader(
    group: LinkGroup,
    checkedCount: Int,
    expanded: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    val count = group.all.size
    Row(
        modifier = Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = if (expanded) "閉じる" else "開く",
                onClick = onToggle
            )
            .semantics {
                heading()
                stateDescription = if (expanded) "開いています" else "閉じています"
            }
            .padding(start = Dimens.ScreenPadding, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            if (group.subtitle != null || group.isCurrent) {
                Text(
                    text = listOfNotNull(group.subtitle, "この予定の中日程".takeIf { group.isCurrent }).joinToString(" ・ "),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (group.isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = group.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = if (checkedCount > 0) "$checkedCount/$count" else "$count",
            modifier = Modifier.semantics {
                contentDescription = if (checkedCount > 0) "${count}件中${checkedCount}件リンク中" else "${count}件"
            },
            style = MaterialTheme.typography.labelLarge,
            color = if (checkedCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (enabled) {
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = null,
                modifier = Modifier.padding(start = 8.dp).rotate(if (expanded) 180f else 0f)
            )
        }
    }
}

@Composable
private fun LinkCandidateRow(
    schedule: ScheduleEntity,
    checked: Boolean,
    onToggle: (String, Boolean) -> Unit,
    past: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle(schedule.id, it) })
            .padding(start = 4.dp, end = Dimens.ScreenPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Checkbox自身は行全体のtoggleableに任せる(タップ領域は行の高さで確保)。
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = schedule.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (past) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                TagDots(schedule.tagIds, modifier = Modifier.padding(start = 6.dp))
            }
            Text(
                text = schedule.whenText(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
