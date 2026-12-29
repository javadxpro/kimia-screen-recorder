package com.kimia.recorder.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import com.kimia.recorder.core.model.RecordingProfile
import com.kimia.recorder.core.service.RecordingService
import com.kimia.recorder.core.service.RecordingStateBus
import com.kimia.recorder.core.settings.RecorderSettings
import com.kimia.recorder.core.settings.RecorderSettingsData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.lifecycle.viewModelScope
import com.kimia.recorder.R
import com.kimia.recorder.core.storage.RecordingStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Refuse to start a recording with less free space than this (MiB). */
private const val MIN_FREE_STORAGE_MB = 100L

/**
 * Thin bridge between Compose and the recording service. The ViewModel owns
 * no recording logic: it persists settings and forwards user intents to the
 * (already foreground) RecordingService. True state lives in
 * [RecordingStateBus] so it survives Activity recreation/rotation.
 */
class RecorderViewModel(application: Application) : AndroidViewModel(application) {

    private val _settings = MutableStateFlow(RecorderSettings.load(application))
    val settings: StateFlow<RecorderSettingsData> = _settings.asStateFlow()

    val recorderState = RecordingStateBus.state

    private val _recordings = MutableStateFlow<List<RecordingItem>>(emptyList())
    val recordings: StateFlow<List<RecordingItem>> = _recordings.asStateFlow()

    /** (Re)loads the recordings library from MediaStore (Movies/KIMIA). */
    fun refreshRecordings() {
        viewModelScope.launch(Dispatchers.IO) {
            _recordings.value = RecordingsRepository.load(getApplication())
        }
    }

    fun deleteRecording(item: RecordingItem) {
        viewModelScope.launch(Dispatchers.IO) {
            RecordingsRepository.delete(getApplication(), item)
            _recordings.value = RecordingsRepository.load(getApplication())
        }
    }

    fun updateSettings(transform: (RecorderSettingsData) -> RecorderSettingsData) {
        val updated = transform(_settings.value)
        _settings.value = updated
        RecorderSettings.save(getApplication(), updated)
    }

    fun applyProfile(profile: RecordingProfile) {
        updateSettings { it.withProfile(profile) }
    }

    /** Manual edits leave the named preset (see RecorderSettingsData.asCustom). */
    fun updateCustom(transform: (RecorderSettingsData) -> RecorderSettingsData) {
        updateSettings { transform(it).asCustom() }
    }

    fun startRecording(resultCode: Int, projectionData: Intent) {
        val context = getApplication<Application>()
        if (RecordingStorage.freeSpaceMb(context) < MIN_FREE_STORAGE_MB) {
            RecordingStateBus.update {
                it.copy(errorMessage = context.getString(R.string.error_low_storage))
            }
            return
        }
        val intent = RecordingService.startIntent(context, resultCode, projectionData)
        context.startForegroundService(intent)
    }

    fun stopRecording() {
        val context = getApplication<Application>()
        context.startService(
            RecordingService.actionIntent(context, RecordingService.ACTION_STOP),
        )
    }

    fun togglePause() {
        val context = getApplication<Application>()
        context.startService(
            RecordingService.actionIntent(context, RecordingService.ACTION_PAUSE_TOGGLE),
        )
    }
}
