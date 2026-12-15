package com.uoai.captions.feature.editor

import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.uoai.captions.core.caption.CaptionRefinementRetrier
import com.uoai.captions.core.caption.CaptionTimelineEditor
import com.uoai.captions.core.caption.CaptionTranslator
import com.uoai.captions.core.database.ProjectRepository
import com.uoai.captions.core.model.CaptionCue
import com.uoai.captions.core.model.CaptionProject
import com.uoai.captions.core.model.CaptionStyle
import com.uoai.captions.core.model.CaptionTemplate
import com.uoai.captions.core.model.TranslationLanguage
import com.uoai.captions.core.model.TranslationMode
import com.uoai.captions.core.uoai.UoaiControlClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class EditorTab {
    CAPTIONS,
    TIMING,
    STYLE,
}

data class EditorUiState(
    val projectId: String = "",
    val project: CaptionProject? = null,
    val cues: List<CaptionCue> = emptyList(),
    val style: CaptionStyle = CaptionStyle(),
    val selectedTab: EditorTab = EditorTab.CAPTIONS,
    val selectedCueId: String? = null,
    val editingCueId: String? = null,
    val captionsVisible: Boolean = true,
    val followPlayback: Boolean = true,
    val canUndo: Boolean = false,
    val isRetryingRefinement: Boolean = false,
    val showTranslateSheet: Boolean = false,
    val isTranslating: Boolean = false,
    val translationProgress: Pair<Int, Int>? = null,
    val translationError: String? = null,
    val bannerMessage: String? = null,
)

@HiltViewModel
class EditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val projectRepository: ProjectRepository,
    private val refinementRetrier: CaptionRefinementRetrier,
    private val captionTranslator: CaptionTranslator,
    private val controlClient: UoaiControlClient,
) : ViewModel() {

    private val projectId: String = checkNotNull(savedStateHandle["projectId"])

    private val localState = MutableStateFlow(LocalEditorState())
    private val undoStack = ArrayDeque<List<CaptionCue>>()
    private var translationJob: Job? = null

    private data class LocalEditorState(
        val selectedTab: EditorTab = EditorTab.CAPTIONS,
        val selectedCueId: String? = null,
        val editingCueId: String? = null,
        val captionsVisible: Boolean = true,
        val followPlayback: Boolean = true,
        val canUndo: Boolean = false,
        val isRetryingRefinement: Boolean = false,
        val showTranslateSheet: Boolean = false,
        val isTranslating: Boolean = false,
        val translationProgress: Pair<Int, Int>? = null,
        val translationError: String? = null,
        val bannerMessage: String? = null,
    )

    val uiState: StateFlow<EditorUiState> = combine(
        projectRepository.observeProject(projectId),
        projectRepository.observeCues(projectId),
        projectRepository.observeStyle(projectId),
        localState,
    ) { project, cues, style, local ->
        val effectiveSelected = local.selectedCueId?.takeIf { id -> cues.any { it.cueId == id } }
            ?: cues.firstOrNull()?.cueId
        EditorUiState(
            projectId = projectId,
            project = project,
            cues = cues,
            style = style,
            selectedTab = local.selectedTab,
            selectedCueId = effectiveSelected,
            editingCueId = local.editingCueId,
            captionsVisible = local.captionsVisible,
            followPlayback = local.followPlayback,
            canUndo = local.canUndo,
            isRetryingRefinement = local.isRetryingRefinement,
            showTranslateSheet = local.showTranslateSheet,
            isTranslating = local.isTranslating,
            translationProgress = local.translationProgress,
            translationError = local.translationError,
            bannerMessage = local.bannerMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = EditorUiState(projectId = projectId),
    )

    fun selectTab(tab: EditorTab) {
        localState.update { it.copy(selectedTab = tab, editingCueId = null) }
    }

    fun selectCue(cueId: String, openInlineEditor: Boolean = false) {
        localState.update {
            it.copy(
                selectedCueId = cueId,
                editingCueId = if (openInlineEditor) cueId else it.editingCueId,
            )
        }
    }

    fun openCueEditor(cueId: String) {
        localState.update { it.copy(selectedCueId = cueId, editingCueId = cueId) }
    }

    fun dismissInlineEditor() {
        localState.update { it.copy(editingCueId = null) }
    }

    fun toggleCaptionsVisible() {
        localState.update { it.copy(captionsVisible = !it.captionsVisible) }
    }

    fun toggleFollowPlayback() {
        localState.update { it.copy(followPlayback = !it.followPlayback) }
    }

    fun clearBanner() {
        localState.update { it.copy(bannerMessage = null) }
    }

    fun updateCueText(cueId: String, newText: String) {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) {
            localState.update { it.copy(bannerMessage = "Caption text cannot be empty. Use Delete in Timing tab to remove a cue.") }
            return
        }
        mutateCues { current ->
            CaptionTimelineEditor.updateCueText(current, cueId, trimmed)
        }
        localState.update { it.copy(editingCueId = null) }
    }

    fun updateCueTextAndHighlights(cueId: String, newText: String, highlightedIndices: List<Int>) {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) {
            localState.update { it.copy(bannerMessage = "Caption text cannot be empty.") }
            return
        }
        val tokenCount = CaptionTimelineEditor.tokenizeWords(trimmed).size
        val cleanIndices = highlightedIndices.filter { it in 0 until tokenCount }.distinct().sorted()
        mutateCues { current ->
            val withText = CaptionTimelineEditor.updateCueText(current, cueId, trimmed)
            withText.map { cue ->
                if (cue.cueId == cueId) cue.copy(highlightedWordIndices = cleanIndices) else cue
            }
        }
        localState.update { it.copy(editingCueId = null) }
    }

    fun toggleHighlightWord(cueId: String, wordIndex: Int) {
        mutateCues { current ->
            CaptionTimelineEditor.toggleHighlightWord(current, cueId, wordIndex)
        }
    }

    fun clearHighlightedWords(cueId: String) {
        mutateCues { current ->
            CaptionTimelineEditor.clearHighlightedWords(current, cueId)
        }
    }

    fun autoHighlightKeywords(cueId: String) {
        mutateCues { current ->
            CaptionTimelineEditor.autoHighlightKeywords(current, cueId)
        }
    }

    fun highlightWordAcrossAllCues(word: String) {
        mutateCues { current ->
            val updated = CaptionTimelineEditor.highlightWordAcrossAllCues(current, word)
            if (updated != current) {
                localState.update { it.copy(bannerMessage = "Highlighted \"$word\" across matching cues.") }
            }
            updated
        }
    }

    fun nudgeStart(cueId: String, deltaMs: Long) {
        val durationMs = uiState.value.project?.durationMs ?: return
        mutateCues { current ->
            CaptionTimelineEditor.nudgeStart(current, cueId, deltaMs, durationMs)
        }
    }

    fun nudgeEnd(cueId: String, deltaMs: Long) {
        val durationMs = uiState.value.project?.durationMs ?: return
        mutateCues { current ->
            CaptionTimelineEditor.nudgeEnd(current, cueId, deltaMs, durationMs)
        }
    }

    fun setCueBounds(cueId: String, startMs: Long, endMs: Long) {
        val durationMs = uiState.value.project?.durationMs ?: return
        mutateCues { current ->
            CaptionTimelineEditor.setBounds(current, cueId, startMs, endMs, durationMs)
        }
    }

    fun splitCue(cueId: String, splitAtMs: Long? = null) {
        mutateCues { current ->
            CaptionTimelineEditor.splitCue(current, cueId, splitAtMs)
        }
    }

    fun mergeWithNext(cueId: String) {
        mutateCues { current ->
            CaptionTimelineEditor.mergeWithNext(current, cueId)
        }
    }

    fun addCueAt(positionMs: Long) {
        val durationMs = uiState.value.project?.durationMs ?: return
        mutateCues { current ->
            val updated = CaptionTimelineEditor.addCue(current, positionMs, durationMs)
            val added = updated.firstOrNull { cand -> current.none { it.cueId == cand.cueId } }
            if (added != null) {
                localState.update { it.copy(selectedCueId = added.cueId, editingCueId = added.cueId) }
            }
            updated
        }
    }

    fun deleteCue(cueId: String) {
        mutateCues { current ->
            CaptionTimelineEditor.deleteCue(current, cueId)
        }
        localState.update { it.copy(editingCueId = null) }
    }

    fun findAndReplaceAll(query: String, replacement: String, ignoreCase: Boolean) {
        val current = uiState.value.cues
        val res = CaptionTimelineEditor.findAndReplaceAll(current, query, replacement, ignoreCase)
        if (res.replacementsCount > 0) {
            pushUndo(current)
            viewModelScope.launch {
                projectRepository.replaceCues(projectId, res.cues)
            }
            localState.update { it.copy(bannerMessage = "Replaced ${res.replacementsCount} occurrence(s).") }
        } else {
            localState.update { it.copy(bannerMessage = "No matching text found for \"$query\".") }
        }
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        localState.update {
            it.copy(
                canUndo = undoStack.isNotEmpty(),
                editingCueId = null,
                bannerMessage = "Undid last caption change.",
            )
        }
        viewModelScope.launch {
            projectRepository.replaceCues(projectId, previous)
        }
    }

    fun applyTemplate(template: CaptionTemplate) {
        val next = template.applyToStyle(uiState.value.style)
        viewModelScope.launch {
            projectRepository.saveStyle(projectId, next)
        }
    }

    fun resetStyle() {
        val next = CaptionStyle()
        viewModelScope.launch {
            projectRepository.saveStyle(projectId, next)
        }
        localState.update { it.copy(bannerMessage = "Reset caption style to Classic Studio.") }
    }

    fun updateStyle(transform: (CaptionStyle) -> CaptionStyle) {
        val next = transform(uiState.value.style)
        viewModelScope.launch {
            projectRepository.saveStyle(projectId, next)
        }
    }

    fun retryRefinement() {
        if (localState.value.isRetryingRefinement) return
        viewModelScope.launch {
            localState.update { it.copy(isRetryingRefinement = true, bannerMessage = null) }
            val result = refinementRetrier.retryRefinementFromCheckpoints(projectId)
            val msg = result.fold(
                onSuccess = { improved ->
                    if (improved) "Gemma 4 refinement applied while keeping your manual edits."
                    else "Refinement completed with raw ASR fallback."
                },
                onFailure = { err -> err.message ?: "Unable to retry Gemma 4 refinement." },
            )
            localState.update { it.copy(isRetryingRefinement = false, bannerMessage = msg) }
        }
    }

    fun buildOpenProviderIntent(): Intent? = controlClient.buildOpenProviderIntent()

    fun openTranslateSheet() {
        localState.update { it.copy(showTranslateSheet = true, translationError = null) }
    }

    fun dismissTranslateSheet() {
        if (localState.value.isTranslating) {
            cancelTranslation(closeSheet = true)
            return
        }
        localState.update { it.copy(showTranslateSheet = false, translationError = null) }
    }

    fun cancelTranslation(closeSheet: Boolean = false) {
        translationJob?.cancel()
        translationJob = null
        captionTranslator.cancelActiveTranslation()
        localState.update {
            it.copy(
                isTranslating = false,
                translationProgress = null,
                translationError = null,
                showTranslateSheet = if (closeSheet) false else it.showTranslateSheet,
                bannerMessage = "Translation cancelled.",
            )
        }
    }

    fun translateCaptions(targetLanguage: TranslationLanguage, mode: TranslationMode) {
        if (localState.value.isTranslating) return
        val beforeSnapshot = uiState.value.cues
        translationJob?.cancel()
        translationJob = viewModelScope.launch {
            localState.update {
                it.copy(
                    isTranslating = true,
                    translationProgress = 0 to 1,
                    translationError = null,
                    bannerMessage = null,
                )
            }
            try {
                val result = captionTranslator.translateProjectCaptions(
                    projectId = projectId,
                    targetLanguage = targetLanguage,
                    mode = mode,
                    onProgress = { completed, total ->
                        localState.update { it.copy(translationProgress = completed to maxOf(total, 1)) }
                    },
                )
                result.onSuccess { outcome ->
                    if (beforeSnapshot.isNotEmpty()) {
                        pushUndo(beforeSnapshot)
                    }
                    val banner = outcome.warning
                        ?: "Translated ${outcome.translatedCount} cue(s) to ${targetLanguage.displayName}."
                    localState.update {
                        it.copy(
                            isTranslating = false,
                            translationProgress = null,
                            showTranslateSheet = false,
                            translationError = null,
                            bannerMessage = banner,
                        )
                    }
                }.onFailure { err ->
                    localState.update {
                        it.copy(
                            isTranslating = false,
                            translationProgress = null,
                            translationError = err.message ?: "Translation failed. Verify Gemma 4 is loaded in UOAI.",
                        )
                    }
                }
            } catch (e: CancellationException) {
                captionTranslator.cancelActiveTranslation()
                localState.update {
                    it.copy(
                        isTranslating = false,
                        translationProgress = null,
                    )
                }
                throw e
            } finally {
                translationJob = null
            }
        }
    }

    private fun mutateCues(transform: (List<CaptionCue>) -> List<CaptionCue>) {
        val current = uiState.value.cues
        val updated = transform(current)
        if (updated == current) return
        pushUndo(current)
        viewModelScope.launch {
            projectRepository.replaceCues(projectId, updated)
        }
    }

    private fun pushUndo(snapshot: List<CaptionCue>) {
        if (undoStack.size >= 25) undoStack.removeFirst()
        undoStack.addLast(snapshot)
        localState.update { it.copy(canUndo = true) }
    }
}
