package com.example.schedulelink.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.schedulelink.data.ChecklistEntity
import com.example.schedulelink.data.ChecklistRepository
import com.example.schedulelink.data.ScheduleEntity
import com.example.schedulelink.data.DeletedSchedule
import com.example.schedulelink.data.ScheduleRepository
import com.example.schedulelink.data.TodoEntity
import com.example.schedulelink.data.TodoRepository
import com.example.schedulelink.data.doneTodoOrder
import com.example.schedulelink.data.openTodoOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class ScheduleDetailViewModel(
    private val repository: ScheduleRepository,
    private val todoRepository: TodoRepository,
    private val checklistRepository: ChecklistRepository
) : ViewModel() {

    /** この予定につながったチェックリスト(施主検査の表など)。 */
    fun checklists(scheduleId: String): Flow<List<ChecklistEntity>> = checklistRepository.checklistsForSchedule(scheduleId)

    /** つなげる候補にする、家族のチェックリストすべて。 */
    fun allChecklists(): Flow<List<ChecklistEntity>> = checklistRepository.allChecklists()

    fun linkChecklist(checklistId: String, scheduleId: String) = launchWrite {
        checklistRepository.setScheduleId(checklistId, scheduleId)
    }

    fun schedule(id: String): Flow<ScheduleEntity?> = repository.scheduleById(id)

    fun linkedSchedules(id: String): Flow<List<ScheduleEntity>> = repository.linkedSchedules(id)

    /** この予定にリンクされたやること(未完了→完了済みの順)。 */
    fun todos(scheduleId: String): Flow<List<TodoEntity>> = todoRepository.todosForSchedule(scheduleId).map { todos ->
        todos.filter { !it.done }.sortedWith(openTodoOrder) + todos.filter { it.done }.sortedWith(doneTodoOrder)
    }

    /** やることの編集シートでリンク先を選び直すための候補(シートを開いている間だけ購読する)。 */
    fun allSchedules(): Flow<List<ScheduleEntity>> = repository.allSchedules()

    /** 削除して、「元に戻す」用の控えを返す(読めなかったときはnull)。 */
    fun deleteSchedule(id: String, onDone: (DeletedSchedule?) -> Unit) {
        viewModelScope.launch {
            // リンクしていたやることは、リンクだけ外れて残る(ScheduleRepository側で処理)。
            onDone(repository.deleteSchedule(id))
        }
    }

    // やることの書き込みは画面を待たせない。失敗しても落ちないよう例外は捕まえる。
    fun addTodo(title: String, scheduleId: String) = launchWrite {
        todoRepository.saveTodo(TodoEntity(title = title, scheduleId = scheduleId))
    }

    fun saveTodo(todo: TodoEntity) = launchWrite { todoRepository.saveTodo(todo) }

    fun setTodoDone(todo: TodoEntity, done: Boolean) = launchWrite { todoRepository.setDone(todo.id, done) }

    fun deleteTodo(id: String) = launchWrite { todoRepository.deleteTodo(id) }

    private fun launchWrite(block: suspend () -> Unit) {
        viewModelScope.launch { runCatching { block() } }
    }
}
