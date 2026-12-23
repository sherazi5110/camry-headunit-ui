package com.camryhu.companion

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/** Exposes the running companion to any screen. Starts the service if needed. */
@OptIn(ExperimentalCoroutinesApi::class)
class CompanionViewModel(app: Application) : AndroidViewModel(app) {
    init { CompanionService.start(app) }

    private val hub = CompanionHub.brain

    val ui: StateFlow<CompanionUi> = hub.flatMapLatest { it?.ui ?: flowOf(CompanionUi(voice = "loading")) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CompanionUi())
    val mouth: StateFlow<Float> = hub.flatMapLatest { it?.mouth ?: flowOf(0f) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0f)
    val cues = hub.flatMapLatest { it?.cues ?: emptyFlow() }
    val llmStatus = hub.flatMapLatest { it?.models?.llmStatus ?: flowOf(ModelManager.Status.Missing) }
    val voiceStatus = hub.flatMapLatest { it?.models?.voiceStatus ?: flowOf(ModelManager.Status.Missing) }

    fun command(cmd: String) = hub.value?.command(cmd)
    fun touch(kind: String) = hub.value?.touch(kind)
    fun downloadModels() = CompanionService.send(getApplication(), CompanionService.ACTION_DOWNLOAD)
    fun stopCompanion() = CompanionService.send(getApplication(), CompanionService.ACTION_STOP)
}
