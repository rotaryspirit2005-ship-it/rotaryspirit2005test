package com.example.schedulelink.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalTime

private fun DocumentSnapshot.toSchedule(): ScheduleEntity = ScheduleEntity(
    id = id,
    title = getString("title").orEmpty(),
    memo = getString("memo").orEmpty(),
    date = getString("date")?.let { LocalDate.parse(it) } ?: LocalDate.now(),
    startTime = getString("startTime")?.let { LocalTime.parse(it) } ?: LocalTime.MIDNIGHT,
    endTime = getString("endTime")?.let { LocalTime.parse(it) } ?: LocalTime.MIDNIGHT,
    milestoneId = getString("milestoneId"),
    linkedIds = (get("linkedIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
    photoUrls = (get("photoUrls") as? List<*>)?.filterIsInstance<String>().orEmpty(),
    tagIds = (get("tagIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
    location = getString("location").orEmpty(),
    allDay = getBoolean("allDay") ?: false,
    updatedBy = getString("updatedBy"),
    updatedByName = getString("updatedByName").orEmpty(),
    updatedAt = getLong("updatedAt") ?: 0L
)

private fun ScheduleEntity.toMap(): Map<String, Any?> = mapOf(
    "title" to title,
    "memo" to memo,
    "date" to date.toString(),
    "startTime" to startTime.toString(),
    "endTime" to endTime.toString(),
    "milestoneId" to milestoneId,
    "photoUrls" to photoUrls,
    "tagIds" to tagIds,
    "location" to location,
    "allDay" to allDay
) + editorStamp()

/** 「誰がいつ変えたか」(保存・日付のずらしのたびに付ける)。 */
private fun editorStamp(): Map<String, Any?> {
    val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
    return mapOf(
        "updatedBy" to user?.uid,
        "updatedByName" to (user?.displayName?.takeIf { it.isNotBlank() } ?: user?.email?.substringBefore("@")).orEmpty(),
        "updatedAt" to System.currentTimeMillis()
    )
}

class ScheduleRepository(
    private val firestore: FirebaseFirestore,
    private val familyId: String
) {
    private val collection get() = firestore.collection("families").document(familyId).collection("schedules")

    // 並び替えはあえてFirestoreクエリではなくクライアント側で行う。
    // 複合インデックス(equalityフィルタ+複数orderBy)をFirebaseコンソールで
    // 事前に作らなくても動くようにするため。
    private val byDateTime = compareBy<ScheduleEntity>({ it.date }, { it.startTime })

    fun allSchedules(): Flow<List<ScheduleEntity>> =
        collection.observeAsFlow().endOnPermissionDenied()
            .map { snap -> snap.documents.map { it.toSchedule() }.sortedWith(byDateTime) }

    /** 月表示・週表示で使う、日付範囲(両端含む)の予定一覧。 */
    fun schedulesInRange(start: LocalDate, end: LocalDate): Flow<List<ScheduleEntity>> =
        collection.whereGreaterThanOrEqualTo("date", start.toString())
            .whereLessThanOrEqualTo("date", end.toString())
            .observeAsFlow().endOnPermissionDenied()
            .map { snap -> snap.documents.map { it.toSchedule() }.sortedWith(byDateTime) }

    fun schedulesForDate(date: LocalDate): Flow<List<ScheduleWithLinkCount>> =
        collection.whereEqualTo("date", date.toString()).observeAsFlow().endOnPermissionDenied()
            .map { snap ->
                snap.documents.map { it.toSchedule() }
                    .sortedWith(byDateTime)
                    .map { ScheduleWithLinkCount(it, it.linkedIds.size) }
            }

    /**
     * 日表示のフロー風レイアウト用に、その日の予定それぞれについて
     * リンク先の詳細(日付をまたぐこともある)まで解決したもの。
     */
    fun schedulesForDateWithLinks(date: LocalDate): Flow<List<ScheduleWithLinks>> =
        combine(schedulesForDate(date), allSchedules()) { dayList, all ->
            val byId = all.associateBy { it.id }
            dayList.map { item ->
                val linked = item.schedule.linkedIds.mapNotNull { byId[it] }.sortedWith(byDateTime)
                ScheduleWithLinks(item.schedule, linked)
            }
        }

    /**
     * ウィジェットのように「今だけ一度取得できればよい」用途向けの単発取得。
     * schedulesInRange/schedulesForDateWithLinksはリアルタイム購読(スナップショット
     * リスナー)の最初の1件をFlow.first()で拾う設計だが、その「最初の1件」は
     * サーバー同期が終わる前のキャッシュのみの不完全な結果であることがあり、
     * 直前に保存した予定が反映されないまま購読を終了してしまうことがあった。
     * ここでは購読せず、その都度サーバーへ問い合わせて確実に最新を取得する
     * (サーバーに届かないときだけ、端末に保存してある内容を返す。[getPreferServer])。
     */
    suspend fun schedulesInRangeOnce(start: LocalDate, end: LocalDate): List<ScheduleEntity> =
        collection.whereGreaterThanOrEqualTo("date", start.toString())
            .whereLessThanOrEqualTo("date", end.toString())
            .getPreferServer()
            .documents.map { it.toSchedule() }.sortedWith(byDateTime)

    /** すべての予定の単発取得(ウィジェットのタイムライン用)。 */
    /** 1件だけ、購読ではなくget()で読む(通知など、画面の外から使う)。無ければnull。 */
    suspend fun scheduleByIdOnce(id: String): ScheduleEntity? =
        collection.document(id).getPreferServer().takeIf { it.exists() }?.toSchedule()

    /** その予定がまだあるか(読めなければ例外)。 */
    suspend fun existsOnce(id: String): Boolean = collection.document(id).getPreferServer().exists()

    suspend fun allSchedulesOnce(): List<ScheduleEntity> =
        collection.getPreferServer().documents.map { it.toSchedule() }.sortedWith(byDateTime)

    suspend fun schedulesForDateWithLinksOnce(date: LocalDate): List<ScheduleWithLinks> {
        val dayList = collection.whereEqualTo("date", date.toString()).getPreferServer()
            .documents.map { it.toSchedule() }.sortedWith(byDateTime)
        val all = collection.getPreferServer().documents.map { it.toSchedule() }
        val byId = all.associateBy { it.id }
        return dayList.map { item ->
            ScheduleWithLinks(item, item.linkedIds.mapNotNull { byId[it] }.sortedWith(byDateTime))
        }
    }

    fun scheduleById(id: String): Flow<ScheduleEntity?> =
        collection.document(id).observeAsFlow().endOnPermissionDenied().map { snap -> if (snap.exists()) snap.toSchedule() else null }

    fun schedulesForMilestone(milestoneId: String): Flow<List<ScheduleEntity>> =
        collection.whereEqualTo("milestoneId", milestoneId).observeAsFlow().endOnPermissionDenied()
            .map { snap -> snap.documents.map { it.toSchedule() }.sortedWith(byDateTime) }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun linkedSchedules(id: String): Flow<List<ScheduleEntity>> =
        scheduleById(id).flatMapLatest { schedule ->
            val ids = schedule?.linkedIds.orEmpty()
            if (ids.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(ids.map { linkedId -> collection.document(linkedId).observeAsFlow().endOnPermissionDenied().map { it.toSchedule() } }) { list ->
                    list.sortedWith(byDateTime)
                }
            }
        }

    fun linkedIds(id: String): Flow<List<String>> = scheduleById(id).map { it?.linkedIds.orEmpty() }

    /**
     * 予定を保存する。[shiftDays]が0以外なら、[shiftIds]の予定(リンクした予定のうち利用者が
     * 選んだもの)の日付も同じ日数だけずらす(時刻はそのまま)。
     */
    suspend fun saveSchedule(
        schedule: ScheduleEntity,
        linkedIds: Set<String>,
        shiftIds: Set<String> = emptySet(),
        shiftDays: Long = 0
    ): String {
        val docRef = if (schedule.id.isBlank()) collection.document() else collection.document(schedule.id)
        val id = docRef.id
        // 本体の保存より先にずらす: 本体の保存はオフラインだと応答待ちになり、その間に画面を
        // 離れると後のずらし処理が実行されず、リンク先だけ元の日付に残ってしまうため。
        if (shiftDays != 0L && shiftIds.isNotEmpty()) shiftSchedulesByDays(shiftIds - id, shiftDays)
        // 上書きしてしまう前に、差分を取るための「変更前のリンク」を読んでおく。
        val previousLinkedIds = if (schedule.id.isBlank()) {
            emptySet()
        } else {
            docRef.get().await().toSchedule().linkedIds.toSet()
        }
        docRef.set(schedule.copy(id = id).toMap() + mapOf("linkedIds" to linkedIds.toList())).await()
        updateReciprocalLinks(id, previousLinkedIds, linkedIds)
        return id
    }

    /**
     * くり返しの予定(2回目以降)をまとめて作る。完了は待たない(画面を閉じても端末に保留され、
     * 通信が戻れば反映される)。リンクは付けない。作った予定(IDつき)を返す。
     */
    fun createCopies(base: ScheduleEntity, dates: List<java.time.LocalDate>): List<ScheduleEntity> = dates.map { date ->
        val ref = collection.document()
        val copy = base.copy(id = ref.id, date = date)
        ref.set(copy.toMap() + mapOf("linkedIds" to emptyList<String>()))
        copy
    }

    /**
     * 指定した予定の日付を[days]日ずらす(負なら前へ)。書き込みは完了を待たない(オフラインで
     * 応答待ちになり保存まで止まらないようにするため。端末に保留され、通信が戻れば反映される)。
     * 相手が見つからない・読めない場合は、その予定だけ飛ばす。予定ごとに独立して書くので、
     * 途中で1件が削除されても他の予定のずらしは失われない。
     */
    suspend fun shiftSchedulesByDays(ids: Set<String>, days: Long) {
        ids.forEach { otherId ->
            val ref = collection.document(otherId)
            val snap = try {
                ref.get().await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (snap != null && snap.exists()) {
                ref.update(mapOf("date" to snap.toSchedule().date.plusDays(days).toString()) + editorStamp())
            }
        }
    }

    /**
     * 予定を削除する。書き込みはサーバーの応答を待たない(オフラインだと応答待ちで止まり、
     * 画面が戻らなくなるため。書き込みは端末に保留され、通信が戻れば反映される)。
     */
    suspend fun deleteSchedule(id: String): DeletedSchedule? {
        // 端末のキャッシュからでも読めるので、オフラインでもリンク相手が分かる。
        val schedule = runCatching { collection.document(id).get().await() }.getOrNull()
            ?.takeIf { it.exists() }?.toSchedule()
        val linkedIds = schedule?.linkedIds.orEmpty()
        linkedIds.forEach { otherId ->
            collection.document(otherId).update("linkedIds", FieldValue.arrayRemove(id))
        }
        collection.document(id).delete()
        val todoIds = unlinkTodos(id)
        // 「元に戻す」で、リンクとやることのひもづきまで元どおりにするための控え
        return schedule?.let { DeletedSchedule(it, todoIds) }
    }

    /**
     * 削除した予定を、同じIDで元に戻す。リンクしていた相手の予定にもリンクを付け直し、
     * ひもづいていたやることも付け直す。完了は待たない(オフラインでも画面を止めないため)。
     * 相手の予定が同時に消されていた場合は、その相手だけ飛ばす。
     */
    fun restoreSchedule(deleted: DeletedSchedule) {
        val schedule = deleted.schedule
        collection.document(schedule.id).set(schedule.toMap() + mapOf("linkedIds" to schedule.linkedIds))
        schedule.linkedIds.forEach { otherId ->
            collection.document(otherId).update("linkedIds", FieldValue.arrayUnion(schedule.id))
        }
        if (deleted.todoIds.isNotEmpty()) {
            val todos = firestore.collection("families").document(familyId).collection("todos")
            // 1件ずつ書く(その間に消されたやることがあっても、ほかの付け直しは失われない)
            deleted.todoIds.forEach { todos.document(it).update("scheduleId", schedule.id) }
        }
    }

    /**
     * この予定にリンクしていたやることは残し、リンクだけ外す。外したやることのIDを返す。
     * 書き込みの完了は待たない(オフラインでサーバーの応答を待つと予定の削除まで止まってしまうため。
     * 書き込みは端末に保留され、通信が戻れば反映される)。一覧の読み取りは、つながらなければ
     * 3秒で諦めて端末のキャッシュから読む。
     */
    private suspend fun unlinkTodos(scheduleId: String): List<String> {
        val query = firestore.collection("families").document(familyId).collection("todos")
            .whereEqualTo("scheduleId", scheduleId)
        val linked = runCatching { withTimeoutOrNull(3_000) { query.get().await() } ?: query.get(Source.CACHE).await() }
            .getOrNull() ?: return emptyList()
        if (linked.isEmpty) return emptyList()
        val batch = firestore.batch()
        linked.documents.forEach { batch.update(it.reference, "scheduleId", null) }
        batch.commit()
        return linked.documents.map { it.id }
    }

    private suspend fun updateReciprocalLinks(scheduleId: String, previous: Set<String>, next: Set<String>) {
        val toAdd = next - previous
        val toRemove = previous - next

        // 相手側が家族の他のメンバーによって同時に削除されている可能性もあるため、
        // 1件の失敗で全体を止めないようにする。
        toAdd.forEach { otherId ->
            runCatching { collection.document(otherId).update("linkedIds", FieldValue.arrayUnion(scheduleId)).await() }
        }
        toRemove.forEach { otherId ->
            runCatching { collection.document(otherId).update("linkedIds", FieldValue.arrayRemove(scheduleId)).await() }
        }
    }
}
