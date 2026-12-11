package com.example.schedulelink.ui.edit

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.schedulelink.data.GoalEntity
import com.example.schedulelink.data.GoalRepository
import com.example.schedulelink.data.MilestoneEntity
import com.example.schedulelink.data.MilestoneRepository
import com.example.schedulelink.data.PhotoStorageRepository
import com.example.schedulelink.data.ScheduleEntity
import com.example.schedulelink.data.ScheduleRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

class ScheduleEditViewModel(
    private val repository: ScheduleRepository,
    private val milestoneRepository: MilestoneRepository,
    private val photoStorageRepository: PhotoStorageRepository,
    goalRepository: GoalRepository
) : ViewModel() {

    val allSchedules: StateFlow<List<ScheduleEntity>> = repository.allSchedules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allMilestones: StateFlow<List<MilestoneEntity>> = milestoneRepository.allMilestones()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // 「つながる予定」を選ぶシートで、中日程の見出しに大目的の名前を添えるため。
    val allGoals: StateFlow<List<GoalEntity>> = goalRepository.allGoals()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** くり返しの2回目以降を作る(完了は待たない)。作った予定を返す。 */
    fun createRepeats(base: ScheduleEntity, dates: List<java.time.LocalDate>): List<ScheduleEntity> =
        repository.createCopies(base, dates)

    fun loadForEdit(id: String, onLoaded: (ScheduleEntity, Set<String>) -> Unit) {
        viewModelScope.launch {
            val schedule = repository.scheduleById(id).first()
            val links = repository.linkedIds(id).first().toSet()
            if (schedule != null) {
                onLoaded(schedule, links)
            }
        }
    }

    fun save(
        schedule: ScheduleEntity,
        linkedIds: Set<String>,
        newPhotoUris: List<Uri>,
        removedPhotoUrls: List<String>,
        // 日付の変更に合わせて、同じ日数だけ日付をずらす予定(0日なら何もしない)。
        shiftIds: Set<String> = emptySet(),
        shiftDays: Long = 0,
        // 写真のアップロードや保存に失敗したとき(画面側で保存ボタンを戻し、知らせる)
        onError: () -> Unit = {},
        onSaved: (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val idForPath = schedule.id.ifBlank { UUID.randomUUID().toString() }
                val uploadedUrls = newPhotoUris.map { uri -> photoStorageRepository.upload("schedules", idForPath, uri) }
                val id = repository.saveSchedule(schedule.copy(photoUrls = schedule.photoUrls + uploadedUrls), linkedIds, shiftIds, shiftDays)
                removedPhotoUrls.forEach { photoStorageRepository.delete(it) }
                onSaved(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError()
            }
        }
    }
}
