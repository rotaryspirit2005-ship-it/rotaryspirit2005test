package com.example.schedulelink.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.schedulelink.data.ChecklistRepository
import com.example.schedulelink.data.GoalRepository
import com.example.schedulelink.data.MilestoneRepository
import com.example.schedulelink.data.PhotoStorageRepository
import com.example.schedulelink.data.ScheduleRepository
import com.example.schedulelink.data.TodoRepository
import com.example.schedulelink.ui.detail.ScheduleDetailViewModel
import com.example.schedulelink.ui.edit.ScheduleEditViewModel
import com.example.schedulelink.ui.flow.WholeTreeViewModel
import com.example.schedulelink.ui.goal.GoalDetailViewModel
import com.example.schedulelink.ui.goal.GoalEditViewModel
import com.example.schedulelink.ui.goal.GoalListViewModel
import com.example.schedulelink.ui.list.ScheduleListViewModel
import com.example.schedulelink.ui.milestone.MilestoneDetailViewModel
import com.example.schedulelink.ui.milestone.MilestoneEditViewModel
import com.example.schedulelink.ui.month.MonthViewModel
import com.example.schedulelink.ui.plan.PlanTableViewModel
import com.example.schedulelink.ui.search.ScheduleSearchViewModel
import com.example.schedulelink.ui.todo.TodoListViewModel
import com.example.schedulelink.ui.week.WeekViewModel

class AppViewModelFactory(
    private val repository: ScheduleRepository,
    private val goalRepository: GoalRepository,
    private val milestoneRepository: MilestoneRepository,
    private val photoStorageRepository: PhotoStorageRepository,
    private val todoRepository: TodoRepository,
    private val checklistRepository: ChecklistRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(ScheduleListViewModel::class.java) ->
                ScheduleListViewModel(repository) as T
            modelClass.isAssignableFrom(ScheduleDetailViewModel::class.java) ->
                ScheduleDetailViewModel(repository, todoRepository, checklistRepository) as T
            modelClass.isAssignableFrom(ScheduleEditViewModel::class.java) ->
                ScheduleEditViewModel(repository, milestoneRepository, photoStorageRepository, goalRepository) as T
            modelClass.isAssignableFrom(GoalListViewModel::class.java) ->
                GoalListViewModel(goalRepository, milestoneRepository) as T
            modelClass.isAssignableFrom(GoalEditViewModel::class.java) ->
                GoalEditViewModel(goalRepository, milestoneRepository, repository, photoStorageRepository) as T
            modelClass.isAssignableFrom(GoalDetailViewModel::class.java) ->
                GoalDetailViewModel(goalRepository, milestoneRepository) as T
            modelClass.isAssignableFrom(MilestoneEditViewModel::class.java) ->
                MilestoneEditViewModel(milestoneRepository, repository, photoStorageRepository) as T
            modelClass.isAssignableFrom(MilestoneDetailViewModel::class.java) ->
                MilestoneDetailViewModel(milestoneRepository, repository) as T
            modelClass.isAssignableFrom(MonthViewModel::class.java) ->
                MonthViewModel(repository, todoRepository, checklistRepository) as T
            modelClass.isAssignableFrom(WeekViewModel::class.java) ->
                WeekViewModel(repository) as T
            modelClass.isAssignableFrom(TodoListViewModel::class.java) ->
                TodoListViewModel(todoRepository, repository) as T
            modelClass.isAssignableFrom(WholeTreeViewModel::class.java) ->
                WholeTreeViewModel(goalRepository, milestoneRepository, repository) as T
            modelClass.isAssignableFrom(PlanTableViewModel::class.java) ->
                PlanTableViewModel(goalRepository, milestoneRepository, repository) as T
            modelClass.isAssignableFrom(ScheduleSearchViewModel::class.java) ->
                ScheduleSearchViewModel(repository) as T
            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
