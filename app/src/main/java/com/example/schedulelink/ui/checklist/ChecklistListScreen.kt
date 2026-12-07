package com.example.schedulelink.ui.checklist

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.schedulelink.data.ChecklistEntity
import com.example.schedulelink.data.ChecklistRepository
import com.example.schedulelink.ui.common.AppProgressBar
import com.example.schedulelink.ui.common.EmptyState
import com.example.schedulelink.ui.common.LoadingState
import com.example.schedulelink.ui.common.SaveBottomBar
import com.example.schedulelink.ui.help.HelpAction
import com.example.schedulelink.ui.help.HelpTopic
import com.example.schedulelink.ui.theme.Dimens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader

/** チェックリストの一覧。ファイルや貼り付けた文章から取り込み、確かめてから作る。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChecklistListScreen(
    repository: ChecklistRepository,
    onOpen: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val checklists by remember(repository) {
        repository.allChecklists().map<List<ChecklistEntity>, List<ChecklistEntity>?> { it }
    }.collectAsState(initial = null)

    // 取り込んで確認中の内容(nullなら一覧を出す)。
    var pending by remember { mutableStateOf<ParsedChecklist?>(null) }
    var reading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showPaste by remember { mutableStateOf(false) }

    fun accept(text: String?) {
        if (text == null) {
            errorMessage = "ファイルを読み込めませんでした"
            return
        }
        val parsed = parseChecklistText(text)
        if (parsed.checklist.totalCount == 0) {
            errorMessage = "チェック項目が見つかりませんでした。「##」で区分、「-」で項目を書いた文章か確かめてください(書き方は右上の？にあります)"
        } else {
            errorMessage = null
            pending = parsed
        }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        reading = true
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readText()
                    }
                }.getOrNull()
            }
            accept(text)
            reading = false
        }
    }
    fun openFile() = pickFile.launch(arrayOf("text/*", "application/octet-stream"))

    BackHandler(enabled = pending != null) { pending = null }

    val preview = pending
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (preview != null) "取り込む内容の確認" else "チェックリスト") },
                navigationIcon = {
                    IconButton(onClick = { if (preview != null) pending = null else onBack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "戻る")
                    }
                },
                actions = { HelpAction(HelpTopic.Checklist) }
            )
        },
        bottomBar = {
            if (preview != null) {
                SaveBottomBar(
                    onSave = {
                        if (saving) return@SaveBottomBar
                        saving = true
                        scope.launch {
                            try {
                                val id = repository.create(preview.checklist)
                                pending = null
                                onOpen(id)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                errorMessage = "作成できませんでした。通信状態を確かめてください"
                            } finally {
                                saving = false
                            }
                        }
                    },
                    enabled = !saving,
                    errorMessage = errorMessage,
                    label = "この内容で作成"
                )
            }
        }
    ) { padding ->
        when {
            preview != null -> ImportPreview(preview, Modifier.fillMaxSize().padding(padding))
            checklists == null || reading -> LoadingState(Modifier.fillMaxSize().padding(padding))
            checklists!!.isEmpty() -> Column(Modifier.fillMaxSize().padding(padding)) {
                ErrorText(errorMessage)
                EmptyState(
                    icon = Icons.Default.Checklist,
                    message = "施主検査などのチェックリストを、ファイルや文章から取り込めます",
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    actionLabel = "ファイルから取り込む",
                    onAction = { openFile() },
                    secondaryActionLabel = "文章を貼り付ける",
                    onSecondaryAction = { showPaste = true }
                )
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(Dimens.ScreenPadding),
                verticalArrangement = Arrangement.spacedBy(Dimens.ListGap)
            ) {
                item { ErrorText(errorMessage) }
                items(checklists!!, key = { it.id }) { checklist ->
                    ChecklistCard(checklist, onClick = { onOpen(checklist.id) })
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = { openFile() }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("ファイルから")
                        }
                        OutlinedButton(onClick = { showPaste = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("貼り付けて")
                        }
                    }
                }
            }
        }
    }

    if (showPaste) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPaste = false },
            title = { Text("文章を貼り付けて取り込む") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("チェックリストの文章") },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth().imePadding()
                )
            },
            confirmButton = {
                TextButton(onClick = { showPaste = false; accept(text) }, enabled = text.isNotBlank()) { Text("読み取る") }
            },
            dismissButton = { TextButton(onClick = { showPaste = false }) { Text("キャンセル") } }
        )
    }
}

@Composable
private fun ErrorText(message: String?) {
    if (message == null) return
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(Dimens.ScreenPadding)
    )
}

@Composable
private fun ChecklistCard(checklist: ChecklistEntity, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(Dimens.PanelPadding), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(checklist.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val sub = listOf(checklist.header.dateTime, checklist.header.property).filter { it.isNotBlank() }.joinToString(" ・ ")
            if (sub.isNotEmpty()) {
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppProgressBar(
                    ratio = if (checklist.totalCount == 0) 0f else checklist.checkedCount.toFloat() / checklist.totalCount,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    checklist.progressText(),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }
        }
    }
}

/** 取り込む前の確認。数をまとめて見せ、その下に区分と項目をそのまま並べる。 */
@Composable
private fun ImportPreview(parsed: ParsedChecklist, modifier: Modifier) {
    val checklist = parsed.checklist
    LazyColumn(modifier = modifier, contentPadding = PaddingValues(Dimens.ScreenPadding)) {
        item {
            Text(checklist.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            val important = checklist.sections.count { it.important }
            val normal = checklist.sections.size - important
            Text(
                text = listOfNotNull(
                    if (important > 0) "★ ${important}区分" else null,
                    "${normal}区分",
                    "計${checklist.totalCount}項目",
                    if (checklist.findingsNote.isNotBlank()) "指摘事項の表あり" else null
                ).joinToString(" ・ "),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp)
            )
            if (parsed.skipped.isNotEmpty()) {
                Text(
                    text = "${parsed.skipped.take(10).joinToString("・")}行目を読み取れませんでした(そのまま作成もできます)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Text(
                text = "家族グループのみんなで同じチェックリストを見て、チェックできます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
            )
        }
        checklist.sections.forEach { section ->
            item(key = section.id) {
                Text(
                    text = "${section.title}(${section.items.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (section.important) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                )
            }
            items(section.items, key = { it.id }) { item ->
                Text(
                    text = checklistMarkup("・" + item.text),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.heightIn(min = 20.dp).padding(vertical = 2.dp)
                )
            }
        }
    }
}
