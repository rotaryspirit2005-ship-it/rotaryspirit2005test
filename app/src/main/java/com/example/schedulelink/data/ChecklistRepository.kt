package com.example.schedulelink.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

private fun Any?.asMap(): Map<*, *> = this as? Map<*, *> ?: emptyMap<Any, Any>()
private fun Map<*, *>.str(key: String): String = this[key] as? String ?: ""

private fun DocumentSnapshot.toChecklist(): ChecklistEntity {
    val header = get("header").asMap()
    val sections = (get("sections") as? List<*>).orEmpty().mapNotNull { raw ->
        val s = raw as? Map<*, *> ?: return@mapNotNull null
        ChecklistSection(
            id = s.str("id"),
            title = s.str("title"),
            important = s["important"] as? Boolean ?: false,
            note = s.str("note"),
            items = (s["items"] as? List<*>).orEmpty().mapNotNull { rawItem ->
                val i = rawItem as? Map<*, *> ?: return@mapNotNull null
                ChecklistItem(id = i.str("id"), text = i.str("text"))
            }
        )
    }
    val findings = get("findings").asMap().mapNotNull { (key, raw) ->
        val f = raw as? Map<*, *> ?: return@mapNotNull null
        ChecklistFinding(
            id = key as? String ?: return@mapNotNull null,
            no = (f["no"] as? Number)?.toInt() ?: 0,
            place = f.str("place"),
            content = f.str("content"),
            action = f.str("action"),
            rechecked = f["rechecked"] as? Boolean ?: false,
            photoUrls = (f["photoUrls"] as? List<*>).orEmpty().filterIsInstance<String>()
        )
    }.sortedBy { it.no }
    return ChecklistEntity(
        id = id,
        title = getString("title").orEmpty(),
        header = ChecklistHeader(
            property = header.str("property"),
            dateTime = header.str("dateTime"),
            weather = header.str("weather"),
            owner = header.str("owner"),
            builder = header.str("builder")
        ),
        sections = sections,
        checks = get("checks").asMap().mapNotNull { (k, v) -> (k as? String)?.let { it to (v as? Boolean ?: false) } }.toMap(),
        memos = get("memos").asMap().mapNotNull { (k, v) -> (k as? String)?.let { it to (v as? String).orEmpty() } }.toMap(),
        findings = findings,
        findingsNote = getString("findingsNote").orEmpty(),
        footnote = getString("footnote").orEmpty(),
        scheduleId = getString("scheduleId"),
        createdAt = getLong("createdAt") ?: 0L
    )
}

private fun ChecklistHeader.toMap(): Map<String, Any> = mapOf(
    "property" to property,
    "dateTime" to dateTime,
    "weather" to weather,
    "owner" to owner,
    "builder" to builder
)

private fun ChecklistSection.toMap(): Map<String, Any> = mapOf(
    "id" to id,
    "title" to title,
    "important" to important,
    "note" to note,
    "items" to items.map { mapOf("id" to it.id, "text" to it.text) }
)

private fun ChecklistFinding.toMap(): Map<String, Any> = mapOf(
    "no" to no,
    "place" to place,
    "content" to content,
    "action" to action,
    "rechecked" to rechecked,
    "photoUrls" to photoUrls
)

/** 新しい項目・指摘事項のID(短い英数字。フィールド名に使うため記号を含めない)。 */
fun newChecklistId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

/**
 * チェックリスト(families/{familyId}/checklists)。家族のメンバー用のFirestoreルール
 * (サブコレクションはメンバーなら読み書き可)に含まれるため、ルールの変更は不要。
 */
class ChecklistRepository(
    private val firestore: FirebaseFirestore,
    private val familyId: String
) {
    private val collection get() = firestore.collection("families").document(familyId).collection("checklists")

    fun allChecklists(): Flow<List<ChecklistEntity>> =
        collection.observeAsFlow().endOnPermissionDenied()
            .map { snap -> snap.documents.map { it.toChecklist() }.sortedByDescending { it.createdAt } }

    /** 1件を購読する。削除済みならnull。 */
    fun checklist(id: String): Flow<ChecklistEntity?> =
        collection.document(id).observeAsFlow().endOnPermissionDenied()
            .map { snap -> if (snap.exists()) snap.toChecklist() else null }

    suspend fun create(checklist: ChecklistEntity): String {
        val doc = collection.document()
        doc.set(
            mapOf(
                "title" to checklist.title,
                "header" to checklist.header.toMap(),
                "sections" to checklist.sections.map { it.toMap() },
                "checks" to checklist.checks,
                "memos" to checklist.memos,
                "findings" to checklist.findings.associate { it.id to it.toMap() },
                "findingsNote" to checklist.findingsNote,
                "footnote" to checklist.footnote,
                "scheduleId" to checklist.scheduleId,
                "createdAt" to System.currentTimeMillis()
            )
        ).await()
        return doc.id
    }

    /** 予定につながったチェックリスト(施主検査の予定の詳細画面に出す)。 */
    fun checklistsForSchedule(scheduleId: String): Flow<List<ChecklistEntity>> =
        collection.whereEqualTo("scheduleId", scheduleId).observeAsFlow().endOnPermissionDenied()
            .map { snap -> snap.documents.map { it.toChecklist() }.sortedByDescending { it.createdAt } }

    /** 予定とつなげる(nullで外す)。 */
    suspend fun setScheduleId(id: String, scheduleId: String?) {
        collection.document(id).update("scheduleId", scheduleId).await()
    }

    suspend fun setChecked(id: String, itemId: String, checked: Boolean) {
        collection.document(id).update(FieldPath.of("checks", itemId), checked).await()
    }

    /**
     * メモの保存。画面を離れる瞬間にも呼ぶので、完了を待たない(呼んだ時点で端末に記録され、
     * つながったときに送られる)。
     */
    fun setMemo(id: String, sectionId: String, memo: String) {
        collection.document(id).update(FieldPath.of("memos", sectionId), memo)
    }

    suspend fun setTitleAndHeader(id: String, title: String, header: ChecklistHeader) {
        collection.document(id).update(mapOf("title" to title, "header" to header.toMap())).await()
    }

    suspend fun saveFinding(id: String, finding: ChecklistFinding) {
        collection.document(id).update(FieldPath.of("findings", finding.id), finding.toMap()).await()
    }

    /**
     * 指摘の写真だけを足し引きする(送っている間に家族が本文や再確認を直しても消さない)。
     * その間に指摘が削除されていたら何もしない。
     */
    suspend fun updateFindingPhotos(id: String, findingId: String, add: List<String>, remove: List<String>) {
        val ref = collection.document(id)
        firestore.runTransaction { tx ->
            val current = tx.get(ref).toChecklist().findings.firstOrNull { it.id == findingId }
            if (current != null) {
                val photos = (current.photoUrls - remove.toSet()) + add.filter { it !in current.photoUrls }
                tx.update(ref, FieldPath.of("findings", findingId, "photoUrls"), photos)
            }
            null
        }.await()
    }

    /** 既存の指摘の文字の欄だけを書き換える(写真の欄は触らない)。 */
    suspend fun updateFindingText(id: String, finding: ChecklistFinding) {
        collection.document(id).update(
            FieldPath.of("findings", finding.id, "place"), finding.place,
            FieldPath.of("findings", finding.id, "content"), finding.content,
            FieldPath.of("findings", finding.id, "action"), finding.action,
            FieldPath.of("findings", finding.id, "rechecked"), finding.rechecked
        ).await()
    }

    suspend fun setFindingRechecked(id: String, findingId: String, rechecked: Boolean) {
        collection.document(id).update(FieldPath.of("findings", findingId, "rechecked"), rechecked).await()
    }

    suspend fun deleteFinding(id: String, findingId: String) {
        collection.document(id).update(FieldPath.of("findings", findingId), FieldValue.delete()).await()
    }

    /**
     * 項目の追加・変更・削除。構成(sections)は1つのフィールドなので、読み直してから書き換える
     * (家族が同時に別の項目を足しても消えないよう、トランザクションで行う)。
     */
    suspend fun updateSections(id: String, transform: (List<ChecklistSection>) -> List<ChecklistSection>) {
        val ref = collection.document(id)
        firestore.runTransaction { tx ->
            val current = tx.get(ref).toChecklist().sections
            tx.update(ref, "sections", transform(current).map { it.toMap() })
        }.await()
    }

    /** 削除。画面を閉じてから呼ぶので完了は待たない(通信が遅くても、オフラインでも戻れるように)。 */
    fun delete(id: String) {
        collection.document(id).delete()
    }
}
