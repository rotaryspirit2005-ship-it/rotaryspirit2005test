package com.example.schedulelink.ui.edit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.schedulelink.ui.common.PickerField
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** くり返しの種類。保存のときに、2回目以降の予定をまとめて作る(作った後はふつうの予定として1件ずつ直せる)。 */
enum class RepeatKind(val label: String) {
    None("くり返さない"),
    Weekly("毎週"),
    Biweekly("2週間ごと"),
    Monthly("毎月(同じ日)")
}

/** くり返しの設定。[count]は1回目を含む回数。 */
data class Repeat(val kind: RepeatKind = RepeatKind.None, val count: Int = 8) {
    /** 2回目以降の日付。毎月で31日などがない月は、その月の末日にする。 */
    fun followingDates(start: LocalDate): List<LocalDate> {
        if (kind == RepeatKind.None) return emptyList()
        return (1 until count).map { i ->
            when (kind) {
                RepeatKind.Weekly -> start.plusWeeks(i.toLong())
                RepeatKind.Biweekly -> start.plusWeeks(2L * i)
                RepeatKind.Monthly -> start.plusMonths(i.toLong())
                RepeatKind.None -> start
            }
        }
    }
}

private val repeatDateFormatter = DateTimeFormatter.ofPattern("M月d日(E)", Locale.JAPAN)

/** 新しい予定の入力画面に出す「くり返し」の欄。 */
@Composable
fun RepeatField(repeat: Repeat, date: LocalDate, onChange: (Repeat) -> Unit) {
    var showDialog by remember { mutableStateOf(false) }
    val last = repeat.followingDates(date).lastOrNull()
    PickerField(
        label = "くり返し",
        value = if (repeat.kind == RepeatKind.None || last == null) {
            RepeatKind.None.label
        } else {
            "${repeat.kind.label} ${repeat.count}回(〜${last.format(repeatDateFormatter)})"
        },
        icon = Icons.Outlined.Repeat,
        onClick = { showDialog = true }
    )
    if (showDialog) {
        var kind by remember { mutableStateOf(repeat.kind) }
        var count by remember { mutableStateOf(repeat.count) }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("くり返し") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    RepeatKind.entries.forEach { option ->
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { kind = option },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = kind == option, onClick = null)
                            Text(option.label, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                    if (kind != RepeatKind.None) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("回数(1回目を含む)", modifier = Modifier.weight(1f))
                            IconButton(onClick = { count = (count - 1).coerceAtLeast(2) }) {
                                Icon(Icons.Default.Remove, contentDescription = "1回へらす")
                            }
                            Text("${count}回", style = MaterialTheme.typography.titleMedium)
                            IconButton(onClick = { count = (count + 1).coerceAtMost(60) }) {
                                Icon(Icons.Default.Add, contentDescription = "1回ふやす")
                            }
                        }
                        Repeat(kind, count).followingDates(date).lastOrNull()?.let { lastDate ->
                            Text(
                                "${date.format(repeatDateFormatter)}から${lastDate.format(repeatDateFormatter)}まで、保存のときにまとめて作ります。あとから1件ずつ直したり消したりできます。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onChange(Repeat(kind, count))
                    showDialog = false
                }) { Text("決定") }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("キャンセル") } }
        )
    }
}
