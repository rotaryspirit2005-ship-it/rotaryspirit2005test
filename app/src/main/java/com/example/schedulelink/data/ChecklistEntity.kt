package com.example.schedulelink.data

/** チェックリストの1項目。[text]の中の`**…**`は太字で表示する。 */
data class ChecklistItem(val id: String, val text: String)

/** チェックリストの区分(「1. 玄関・ポーチ」など)。[important]は「★ 特に確認」のような強調する区分。 */
data class ChecklistSection(
    val id: String,
    val title: String,
    val important: Boolean = false,
    /** 区分の説明文(任意)。 */
    val note: String = "",
    val items: List<ChecklistItem> = emptyList()
)

/** 表の上の見出し欄(物件・検査日時など)。 */
data class ChecklistHeader(
    val property: String = "",
    val dateTime: String = "",
    val weather: String = "",
    val owner: String = "",
    val builder: String = ""
)

/** 「指摘事項まとめ」の1行。 */
data class ChecklistFinding(
    val id: String,
    val no: Int,
    val place: String = "",
    val content: String = "",
    val action: String = "",
    val rechecked: Boolean = false,
    /** 指摘の写真(Firebase Storageのダウンロード用URL)。写真添付機能がオンのときだけ付けられる。 */
    val photoUrls: List<String> = emptyList()
)

/**
 * 施主検査などの、紙のチェックリストを再現したもの(families/{id}/checklists)。
 * 項目の構成([sections])は取り込んだときに決まり、チェック・メモ・指摘事項は
 * 項目ごとに別のフィールドで持つ(家族が同時にチェックしても互いに上書きしない)。
 */
data class ChecklistEntity(
    val id: String = "",
    val title: String = "",
    val header: ChecklistHeader = ChecklistHeader(),
    val sections: List<ChecklistSection> = emptyList(),
    /** 項目ID → チェック済みか。 */
    val checks: Map<String, Boolean> = emptyMap(),
    /** 区分ID → メモ。 */
    val memos: Map<String, String> = emptyMap(),
    val findings: List<ChecklistFinding> = emptyList(),
    /** 「指摘事項まとめ」の説明文。 */
    val findingsNote: String = "",
    /** いちばん下の注記(「作成：…」など)。 */
    val footnote: String = "",
    /** つなげた予定(任意・1件まで。施主検査の予定など)。リンクはチェックリスト側だけに持つ。 */
    val scheduleId: String? = null,
    val createdAt: Long = 0L
) {
    val totalCount: Int get() = sections.sumOf { it.items.size }
    val checkedCount: Int get() = sections.sumOf { section -> section.items.count { checks[it.id] == true } }
}
