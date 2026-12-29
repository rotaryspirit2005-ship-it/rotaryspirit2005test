package com.example.schedulelink.data

import java.time.LocalDate

/** やること(家族で共有するTo-Do)。 */
data class TodoEntity(
    val id: String = "",
    val title: String = "",
    val memo: String = "",
    val done: Boolean = false,
    val dueDate: LocalDate? = null,
    /** リンクした小日程(任意・1件まで)。リンクはやること側だけに持つ(予定側には書かない)。 */
    val scheduleId: String? = null,
    /** 並び順用の作成時刻(端末時刻)。サーバー時刻だとオフライン中にnullになり並びが跳ねるため。 */
    val createdAt: Long = 0L,
    val completedAt: Long? = null,
    /** 付けたタグ(誰の予定か)のID。タグ自体は families/{id}/tags にある。未設定は空。 */
    val tagIds: List<String> = emptyList(),
    /** 入っているリスト(「買い物」など)。nullは最初からある「マイタスク」。 */
    val listId: String? = null
)

/** やることのリスト(families/{id}/todoLists)。「マイタスク」は保存せず、常にあるものとして扱う。 */
data class TodoListEntity(val id: String = "", val name: String = "", val createdAt: Long = 0L)

/** 最初からあるリストの名前。 */
const val DEFAULT_TODO_LIST_NAME = "マイタスク"

/**
 * [listId](nullは「マイタスク」)のリストに入るやること。[knownListIds]にないリスト
 * (消されたリスト)のものは「マイタスク」に出し、どこにも出ないやることがないようにする。
 */
fun List<TodoEntity>.inList(listId: String?, knownListIds: Set<String>): List<TodoEntity> =
    filter { todo -> todo.listId?.takeIf { it in knownListIds } == listId }

/** 未完了の並び: 期限の近い順(期限なしは後ろ)→作成順。アプリとウィジェットで共通。 */
val openTodoOrder: Comparator<TodoEntity> = compareBy({ it.dueDate ?: LocalDate.MAX }, { it.createdAt })

/** 完了済みの並び: 新しく完了したものから。 */
val doneTodoOrder: Comparator<TodoEntity> = compareByDescending { it.completedAt ?: 0L }
