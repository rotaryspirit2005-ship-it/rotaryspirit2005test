package com.example.schedulelink.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.time.LocalDate

private fun DocumentSnapshot.toTodo(): TodoEntity = TodoEntity(
    id = id,
    title = getString("title").orEmpty(),
    memo = getString("memo").orEmpty(),
    done = getBoolean("done") ?: false,
    dueDate = getString("dueDate")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
    scheduleId = getString("scheduleId"),
    createdAt = getLong("createdAt") ?: 0L,
    completedAt = getLong("completedAt"),
    tagIds = (get("tagIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
    listId = getString("listId")
)

private fun DocumentSnapshot.toTodoList() = TodoListEntity(
    id = id,
    name = getString("name").orEmpty(),
    createdAt = getLong("createdAt") ?: 0L
)

private fun TodoEntity.toMap(): Map<String, Any?> = mapOf(
    "title" to title,
    "memo" to memo,
    "done" to done,
    "dueDate" to dueDate?.toString(),
    "scheduleId" to scheduleId,
    "createdAt" to createdAt,
    "completedAt" to completedAt,
    "tagIds" to tagIds,
    "listId" to listId
)

/**
 * やること(families/{familyId}/todos)。家族のメンバー用のFirestoreルール(サブコレクションは
 * メンバーなら読み書き可)にそのまま含まれるため、ルールの変更は不要。
 */
class TodoRepository(
    private val firestore: FirebaseFirestore,
    private val familyId: String
) {
    private val collection get() = firestore.collection("families").document(familyId).collection("todos")

    private val listCollection get() = firestore.collection("families").document(familyId).collection("todoLists")

    fun allLists(): Flow<List<TodoListEntity>> =
        listCollection.observeAsFlow().endOnPermissionDenied()
            .map { snap -> snap.documents.map { it.toTodoList() }.sortedBy { it.createdAt } }

    /** ウィジェット用の単発取得。 */
    suspend fun listsOnce(): List<TodoListEntity> =
        listCollection.getPreferServer().documents.map { it.toTodoList() }.sortedBy { it.createdAt }

    // 以下の書き込みは応答を待たない(オフラインでも端末に保留され、ウィジェットの操作も止まらない)。
    /** リストを作り、そのIDを返す。 */
    fun addList(name: String): String {
        val ref = listCollection.document()
        ref.set(mapOf("name" to name, "createdAt" to System.currentTimeMillis()))
        return ref.id
    }

    fun renameList(id: String, name: String) {
        listCollection.document(id).update("name", name)
    }

    /** リストを消す。中のやることは消さず「マイタスク」に移る([inList]がそう扱う)。 */
    fun deleteList(id: String) {
        listCollection.document(id).delete()
    }

    /** 新しいやることを足す(応答を待たない版。ウィジェットからの追加用)。 */
    fun addTodoNow(title: String, listId: String?) {
        collection.document().set(TodoEntity(title = title, listId = listId, createdAt = System.currentTimeMillis()).toMap())
    }

    /**
     * まとめてリストを移す(nullは「マイタスク」)。listIdの項目だけを書き換え、家族の編集を上書きしない。
     * 1件ずつ書くので、途中で家族が消した項目があっても残りは移る。
     */
    fun moveTodos(ids: Collection<String>, listId: String?) {
        ids.forEach { collection.document(it).update("listId", listId) }
    }

    /** 完了の切り替え(応答を待たない版。ウィジェット用)。 */
    fun setDoneNow(id: String, done: Boolean) {
        collection.document(id).update(
            mapOf("done" to done, "completedAt" to if (done) System.currentTimeMillis() else FieldValue.delete())
        )
    }

    fun allTodos(): Flow<List<TodoEntity>> =
        collection.observeAsFlow().endOnPermissionDenied().map { snap -> snap.documents.map { it.toTodo() } }

    /** 予定にリンクされたやること(並べ替えは画面側。複合インデックスを不要にするため)。 */
    fun todosForSchedule(scheduleId: String): Flow<List<TodoEntity>> =
        collection.whereEqualTo("scheduleId", scheduleId).observeAsFlow().endOnPermissionDenied()
            .map { snap -> snap.documents.map { it.toTodo() } }

    /**
     * 未完了のやることを単発で取得する(ウィジェット用)。CLAUDE.mdのとおり、購読+first()だと
     * サーバー同期前のキャッシュだけの結果を拾うことがあるため、get()で取りに行く。
     */
    suspend fun openTodosOnce(): List<TodoEntity> =
        collection.whereEqualTo("done", false).getPreferServer().documents.map { it.toTodo() }

    suspend fun saveTodo(todo: TodoEntity) {
        val docRef = if (todo.id.isBlank()) collection.document() else collection.document(todo.id)
        val toSave = if (todo.createdAt == 0L) todo.copy(createdAt = System.currentTimeMillis()) else todo
        docRef.set(toSave.toMap()).await()
    }

    /** 完了の切り替えは項目を絞って更新し、家族が同時に編集した他の項目を上書きしない。 */
    suspend fun setDone(id: String, done: Boolean) {
        collection.document(id).update(
            mapOf(
                "done" to done,
                "completedAt" to if (done) System.currentTimeMillis() else FieldValue.delete()
            )
        ).await()
    }

    suspend fun deleteTodo(id: String) {
        collection.document(id).delete().await()
    }
}
