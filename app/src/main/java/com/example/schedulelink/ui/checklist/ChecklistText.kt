package com.example.schedulelink.ui.checklist

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.example.schedulelink.data.ChecklistEntity
import com.example.schedulelink.data.ChecklistFinding
import com.example.schedulelink.data.ChecklistHeader
import com.example.schedulelink.data.ChecklistItem
import com.example.schedulelink.data.ChecklistSection

// チェックリストを文章から読み取る。書き方(見出しは「##」、項目は「-」など)は使い方ガイドに載せる。
//
//   # 施主検査チェックリスト          ← 題名
//   物件: ○○邸                        ← 見出し欄(物件・検査日時・天候・施主・施工者)
//   ## ★ 特に確認                      ← 区分(「★」で始まると赤い帯で強調)
//   > 説明文                            ← 区分の説明(任意)
//   - **太字**にしたい所：本文          ← 項目(「- [x]」で始めると確認済みで取り込む)
//   ## 指摘事項まとめ                   ← 指摘事項の表(この区分の「>」は表の説明になる)
//   注記: 作成：…                       ← いちばん下の注記

/** 読み取った結果。[skipped]は読み取れずに飛ばした行の番号(1始まり)。 */
data class ParsedChecklist(val checklist: ChecklistEntity, val skipped: List<Int>)

private val HEADER_KEYS = mapOf(
    "物件" to "property",
    "検査日時" to "dateTime", "日時" to "dateTime",
    "天候" to "weather",
    "施主" to "owner", "立会者（施主）" to "owner", "立会者(施主)" to "owner",
    "施工者" to "builder", "立会者（施工者）" to "builder", "立会者(施工者)" to "builder"
)
private val ITEM_MARK = Regex("^(?:[-・•☐□]|\\*(?!\\*)|\\d+[.)．](?=\\s))\\s*(\\[[ xX✓]\\])?\\s*")

fun parseChecklistText(raw: String): ParsedChecklist {
    var title = ""
    var header = ChecklistHeader()
    var footnote = ""
    var findingsNote = ""
    val sections = mutableListOf<ChecklistSection>()
    val checks = mutableMapOf<String, Boolean>()
    val memos = mutableMapOf<String, String>()
    val findings = mutableListOf<ChecklistFinding>()
    val skipped = mutableListOf<Int>()
    var inFindings = false
    var current: ChecklistSection? = null

    fun flush() {
        current?.let { sections += it }
        current = null
    }

    fun splitKeyValue(line: String): Pair<String, String>? {
        val index = line.indexOfFirst { it == ':' || it == '：' }
        if (index <= 0) return null
        return line.substring(0, index).trim() to line.substring(index + 1).trim()
    }

    raw.replace("\r\n", "\n").lines().forEachIndexed { index, rawLine ->
        val line = rawLine.trim()
        if (line.isEmpty()) return@forEachIndexed
        when {
            // 書き出したメモ(「### メモ: …」)は、その区分のメモに戻す。
            line.startsWith("###") && current != null && line.removePrefix("###").trim().startsWith("メモ") -> {
                val section = current!!
                val text = line.removePrefix("###").trim().removePrefix("メモ").trimStart(':', '：', ' ')
                memos[section.id] = listOfNotNull(memos[section.id], text).joinToString("\n")
            }
            // 書き出した指摘(「### No.1 | 場所 | 内容 | 対応・期限 | 済」)は、指摘事項に戻す。
            line.startsWith("###") && inFindings && line.removePrefix("###").trim().startsWith("No.") -> {
                val parts = line.removePrefix("###").trim().split("|").map { it.trim() }
                val no = parts[0].removePrefix("No.").trim().toIntOrNull() ?: (findings.size + 1)
                findings += ChecklistFinding(
                    id = "f${findings.size}",
                    no = no,
                    place = parts.getOrElse(1) { "" },
                    content = parts.getOrElse(2) { "" },
                    action = parts.getOrElse(3) { "" },
                    rechecked = parts.getOrElse(4) { "" } == "済"
                )
            }
            line.startsWith("###") -> skipped += index + 1
            line.startsWith("##") -> {
                flush()
                val name = line.removePrefix("##").trim()
                if ("指摘事項" in name) {
                    inFindings = true
                } else {
                    inFindings = false
                    val important = name.startsWith("★") || name.startsWith("☆")
                    current = ChecklistSection(id = "s${sections.size}", title = name, important = important)
                }
            }
            line.startsWith("# ") -> title = line.removePrefix("# ").trim()
            line.startsWith("注記") && splitKeyValue(line) != null -> footnote = splitKeyValue(line)!!.second
            line.startsWith(">") -> {
                val text = line.removePrefix(">").trim()
                val section = current
                when {
                    inFindings -> findingsNote = listOf(findingsNote, text).filter { it.isNotEmpty() }.joinToString("\n")
                    section != null -> current = section.copy(note = listOf(section.note, text).filter { it.isNotEmpty() }.joinToString("\n"))
                    else -> skipped += index + 1
                }
            }
            current == null && !inFindings -> {
                // 最初の区分より前は、題名と見出し欄だけ。
                val kv = splitKeyValue(line)
                val key = kv?.let { HEADER_KEYS[it.first] }
                if (kv != null && key != null) {
                    val value = kv.second
                    header = when (key) {
                        "property" -> header.copy(property = value)
                        "dateTime" -> header.copy(dateTime = value)
                        "weather" -> header.copy(weather = value)
                        "owner" -> header.copy(owner = value)
                        else -> header.copy(builder = value)
                    }
                } else if (title.isEmpty() && kv == null) {
                    title = line
                } else {
                    skipped += index + 1
                }
            }
            inFindings -> skipped += index + 1
            else -> {
                val section = current!!
                val mark = ITEM_MARK.find(line)
                if (mark != null) {
                    val text = line.substring(mark.range.last + 1).trim()
                    if (text.isEmpty()) return@forEachIndexed
                    val item = ChecklistItem(id = "${section.id}i${section.items.size}", text = text)
                    if (mark.groupValues[1].any { it == 'x' || it == 'X' || it == '✓' }) checks[item.id] = true
                    current = section.copy(items = section.items + item)
                } else if (section.items.isNotEmpty()) {
                    // 記号のない行は、前の項目の続き(紙から写したときの折り返し)とみなす。
                    val last = section.items.last()
                    // 英数字どうしがつながるときだけ空白をはさむ(日本語の折り返しには入れない)。
                    val joiner = if (last.text.lastOrNull()?.isAsciiWord() == true && line.first().isAsciiWord()) " " else ""
                    current = section.copy(items = section.items.dropLast(1) + last.copy(text = last.text + joiner + line))
                } else {
                    skipped += index + 1
                }
            }
        }
    }
    flush()
    return ParsedChecklist(
        checklist = ChecklistEntity(
            title = title.ifBlank { "チェックリスト" },
            header = header,
            sections = sections,
            checks = checks,
            memos = memos,
            findings = findings,
            findingsNote = findingsNote,
            footnote = footnote
        ),
        skipped = skipped
    )
}

private fun String.oneLine(): String = replace("\n", " ").replace("|", "／").trim()

private fun Char.isAsciiWord(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

/**
 * 指摘事項を、LINEやメールでそのまま送れる文章にする(工務店などアプリを使わない人向け)。
 */
fun findingsShareText(checklist: ChecklistEntity, today: java.time.LocalDate = java.time.LocalDate.now()): String = buildString {
    append(checklist.title).append(" 指摘事項(")
    append(today.format(java.time.format.DateTimeFormatter.ofPattern("M/d", java.util.Locale.JAPAN))).append("時点)\n")
    if (checklist.header.property.isNotBlank()) append("物件: ").append(checklist.header.property).append("\n")
    if (checklist.header.dateTime.isNotBlank()) append("検査日時: ").append(checklist.header.dateTime).append("\n")
    if (checklist.findings.isEmpty()) {
        append("\n指摘事項はありません。\n")
        return@buildString
    }
    checklist.findings.forEach { f ->
        append("\nNo.").append(f.no)
        if (f.place.isNotBlank()) append(" 【").append(f.place).append("】")
        append("\n")
        if (f.content.isNotBlank()) append(f.content).append("\n")
        if (f.action.isNotBlank()) append("対応・期限: ").append(f.action).append("\n")
        append("再確認: ").append(if (f.rechecked) "済" else "未").append("\n")
        if (f.photoUrls.isNotEmpty()) append("(写真").append(f.photoUrls.size).append("枚あり)\n")
    }
}

/**
 * チェックリスト全体を、取り込みと同じ書き方の文章にする(確認済みは「- [x]」)。
 * 別の端末や家族への受け渡し、控えとして使う。メモは区分の説明「>」として書き出す。
 */
fun checklistExportText(checklist: ChecklistEntity): String = buildString {
    append("# ").append(checklist.title).append("\n")
    val h = checklist.header
    append("物件: ").append(h.property).append("\n")
    append("検査日時: ").append(h.dateTime).append("\n")
    append("天候: ").append(h.weather).append("\n")
    append("施主: ").append(h.owner).append("\n")
    append("施工者: ").append(h.builder).append("\n")
    checklist.sections.forEach { section ->
        append("\n## ").append(section.title).append("\n")
        if (section.note.isNotBlank()) section.note.lines().forEach { append("> ").append(it).append("\n") }
        section.items.forEach { item ->
            append(if (checklist.checks[item.id] == true) "- [x] " else "- [ ] ").append(item.text).append("\n")
        }
        checklist.memos[section.id]?.takeIf { it.isNotBlank() }?.lines()?.forEach { append("### メモ: ").append(it).append("\n") }
    }
    append("\n## 指摘事項まとめ\n")
    if (checklist.findingsNote.isNotBlank()) checklist.findingsNote.lines().forEach { append("> ").append(it).append("\n") }
    // 指摘は「### No.1 | 場所 | 内容 | 対応・期限 | 済」の形(取り込むと指摘事項に戻る。写真は含めない)
    checklist.findings.forEach { f ->
        append("### No.").append(f.no)
            .append(" | ").append(f.place.oneLine())
            .append(" | ").append(f.content.oneLine())
            .append(" | ").append(f.action.oneLine())
            .append(" | ").append(if (f.rechecked) "済" else "未")
            .append("\n")
    }
    if (checklist.footnote.isNotBlank()) append("注記: ").append(checklist.footnote).append("\n")
}

/** 「**…**」で囲んだ所を太字にする。対になっていない「**」はそのまま表示する。 */
fun checklistMarkup(text: String, boldWeight: FontWeight = FontWeight.Bold): AnnotatedString = buildAnnotatedString {
    var rest = text
    while (true) {
        val start = rest.indexOf("**")
        val end = if (start >= 0) rest.indexOf("**", start + 2) else -1
        if (start < 0 || end < 0) {
            append(rest)
            break
        }
        append(rest.substring(0, start))
        withStyle(SpanStyle(fontWeight = boldWeight)) { append(rest.substring(start + 2, end)) }
        rest = rest.substring(end + 2)
    }
}

/** 読み上げ・検索用に、太字の印を取り除いた文。 */
fun checklistPlain(text: String): String = text.replace("**", "")
