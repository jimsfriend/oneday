package com.oneday.app.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oneday.app.domain.BoundaryDrag
import com.oneday.app.domain.ClipSaveEntry
import com.oneday.app.domain.ClipSaveRequest
import com.oneday.app.domain.MIN_ADD_DURATION_MS
import com.oneday.app.domain.MIN_SEGMENT_DURATION_MS
import com.oneday.app.domain.EventType
import com.oneday.app.domain.TimeSegment
import com.oneday.app.domain.TimelineData
import com.oneday.app.domain.TimelineStore
import com.oneday.app.domain.clampBoundary
import com.oneday.app.domain.formatHm
import com.oneday.app.domain.isBlankSlot
import com.oneday.app.domain.isPendingPlaceholder
import com.oneday.app.domain.isVirtualFuture
import com.oneday.app.domain.isVirtualGap
import com.oneday.app.domain.parseVirtualGap
import com.oneday.app.domain.validateRecordedContent
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class PendingCut(
    val liveId: String,
    val newLiveId: String,
    val cutAt: Long,
    val rangeStart: Long,
)

/** Long-press multi-select mode: merge or delete selected clips. */
data class TimeEditMode(
    val selectedIds: Set<String>,
    val frozenAt: Long,
)

/**
 * A clip whose edit sheet is open. [openedAt] freezes "now" for a live clip while editing.
 * [segmentIds] contains a whole run of adjacent undefined clips merged into one big chip.
 * [synthetic] is set when editing a virtual gap on a blank day; it is not yet in the store.
 */
data class ClipEditor(
    val segmentId: String,
    val openedAt: Long,
    val segmentIds: List<String> = listOf(segmentId),
    val synthetic: TimeSegment? = null,
    val draftStartMillis: Long? = null,
    val draftEndMillis: Long? = null,
)

/** Draft for the unified "add clip" sheet; start/end come from the tapped slot or live tail. */
data class AddClipDraft(
    val startMillis: Long,
    val endMillis: Long,
    val openedAt: Long,
    /** True when opened from the bottom add button: scroll back to now after a successful save. */
    val scrollToNowOnSave: Boolean = false,
    /** True when the range being edited is the live recording tail (styled like the live chip). */
    val isLiveRange: Boolean = false,
)

class TodayViewModel(
    private val store: TimelineStore,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    val timeline: StateFlow<TimelineData> = store.timeline.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = TimelineData(),
    )

    private val _pendingCut = MutableStateFlow<PendingCut?>(null)
    val pendingCut: StateFlow<PendingCut?> = _pendingCut.asStateFlow()

    private val _cutSaving = MutableStateFlow(false)
    val cutSaving: StateFlow<Boolean> = _cutSaving.asStateFlow()

    private val _editor = MutableStateFlow<ClipEditor?>(null)
    val editor: StateFlow<ClipEditor?> = _editor.asStateFlow()

    private val _editorSaving = MutableStateFlow(false)
    val editorSaving: StateFlow<Boolean> = _editorSaving.asStateFlow()

    /** Start millis of a freshly added instant clip, flashed on the timeline before the editor opens. */
    private val _flashStartMillis = MutableStateFlow<Long?>(null)
    val flashStartMillis: StateFlow<Long?> = _flashStartMillis.asStateFlow()

    private val _editorError = MutableStateFlow<String?>(null)
    val editorError: StateFlow<String?> = _editorError.asStateFlow()

    /** Long-press multi-select mode: merge adjacent clips or delete selected ones. */
    private val _timeEditMode = MutableStateFlow<TimeEditMode?>(null)
    val timeEditMode: StateFlow<TimeEditMode?> = _timeEditMode.asStateFlow()

    /** Ids of the clips whose data source is being chosen for a pending merge. */
    private val _mergeChoice = MutableStateFlow<List<String>?>(null)
    val mergeChoice: StateFlow<List<String>?> = _mergeChoice.asStateFlow()

    /** True while the confirmation dialog for deleting selected clips is open. */
    private val _deleteChoice = MutableStateFlow(false)
    val deleteChoice: StateFlow<Boolean> = _deleteChoice.asStateFlow()

    /** The date currently open in the Today screen; used to label shared screenshots. */
    private val _viewingDate = MutableStateFlow<LocalDate?>(null)
    val viewingDate: StateFlow<LocalDate?> = _viewingDate.asStateFlow()

    /** True momentarily while a clean (button-free) screenshot is being captured. */
    private val _shareCapture = MutableStateFlow(false)
    val shareCapture: StateFlow<Boolean> = _shareCapture.asStateFlow()

    /** True while a PDF export is being generated; drives the export button's loading state. */
    private val _exporting = MutableStateFlow(false)
    val exporting: StateFlow<Boolean> = _exporting.asStateFlow()

    fun setExporting(value: Boolean) {
        _exporting.value = value
    }

    /** True while the home-screen export sheet is open. */
    private val _exportSheetOpen = MutableStateFlow(false)
    val exportSheetOpen: StateFlow<Boolean> = _exportSheetOpen.asStateFlow()

    fun setExportSheetOpen(value: Boolean) {
        _exportSheetOpen.value = value
    }

    /** Unified add sheet: start/end default to live start → now, adjusted on the timeline. */
    private val _addDraft = MutableStateFlow<AddClipDraft?>(null)
    val addDraft: StateFlow<AddClipDraft?> = _addDraft.asStateFlow()
    private val _addError = MutableStateFlow<String?>(null)
    val addError: StateFlow<String?> = _addError.asStateFlow()
    /** Emitted once when a bottom-button add succeeds, so the UI glides back to "now". */
    private val _addSavedScrollToNow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val addSavedScrollToNow: SharedFlow<Unit> = _addSavedScrollToNow.asSharedFlow()

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
            store.ensureInitialized(clock(), zone)
        }
    }

    private fun emit(message: String) {
        messageChannel.trySend(message)
    }

    fun showMessage(message: String) = emit(message)

    fun setViewingDate(date: LocalDate) {
        _viewingDate.value = date
    }

    fun setShareCapture(active: Boolean) {
        _shareCapture.value = active
    }

    /** Shared time source: real wall clock on Android, a demo clock on the desktop preview. */
    fun now(): Long = clock()

    // ---------------------------------------------------------------------
    // Unified add: the bottom button opens one sheet with start = live start,
    // end = now; tapping a blank slot pre-fills that slot's exact range here.
    // Time is adjusted on the timeline, never in the sheet.
    // ---------------------------------------------------------------------

    fun openAddClip(
        startMillis: Long? = null,
        endMillis: Long? = null,
        scrollToNowOnSave: Boolean = false,
        beforeOpen: suspend () -> Unit = {},
    ) {
        if (_editor.value != null || _timeEditMode.value != null || _addDraft.value != null ||
            _editorSaving.value || _exportSheetOpen.value || _pendingCut.value != null ||
            _mergeChoice.value != null || _deleteChoice.value
        ) return
        _editorSaving.value = true
        viewModelScope.launch {
            val live = timeline.value.segments.firstOrNull { it.isLive }
            val now = clock()
            val start = startMillis ?: (live?.startMillis ?: now)
            val end = endMillis ?: now
            beforeOpen()
            _addError.value = null
            _editorSaving.value = false
            _addDraft.value = AddClipDraft(
                startMillis = start,
                endMillis = end,
                openedAt = now,
                scrollToNowOnSave = scrollToNowOnSave,
                isLiveRange = startMillis == null && endMillis == null && live != null,
            )
        }
    }

    fun cancelAddClip() {
        _addDraft.value = null
        _addError.value = null
    }

    /** Atomically saves the complementary run of clips drafted in the bulk add sheet. */
    fun saveBulkClips(entries: List<ClipSaveEntry>) {
        if (_addDraft.value == null || _editorSaving.value) return
        if (entries.isEmpty()) {
            _addError.value = "请至少保留一段"
            return
        }
        val ordered = entries.sortedBy { it.startMillis }
        val total = ordered.last().endMillis - ordered.first().startMillis
        if (total < MIN_ADD_DURATION_MS) {
            _addError.value = "时间段不能为空"
            return
        }
        if (ordered.any { it.endMillis - it.startMillis < MIN_SEGMENT_DURATION_MS }) {
            _addError.value = "每段不能为空"
            return
        }
        for (i in 1 until ordered.size) {
            if (ordered[i].startMillis < ordered[i - 1].endMillis) {
                _addError.value = "各段时间不能重叠"
                return
            }
        }
        for ((index, entry) in ordered.withIndex()) {
            val contentError = validateRecordedContent(entry.eventIds, entry.note)
            if (contentError != null) {
                _addError.value = "第 ${index + 1} 段：$contentError"
                return
            }
        }
        _editorSaving.value = true
        _addError.value = null
        viewModelScope.launch {
            val error = store.createClips(ordered, clock())
            _editorSaving.value = false
            if (error != null) {
                _addError.value = error
            } else {
                val scrollToNow = _addDraft.value?.scrollToNowOnSave == true
                _addDraft.value = null
                if (scrollToNow) _addSavedScrollToNow.tryEmit(Unit)
                emit("已记录")
            }
        }
    }

    /**
     * Saves the single chip edited in the edit sheet. The chip keeps only its own chosen range:
     * shrinking it leaves the freed time uncovered on the timeline (rendered as "未记录" ghosts
     * to backfill later) and neighbouring clips are never moved. A live tail whose end was not
     * dragged stays live and keeps counting.
     */
    fun saveEditedClips(entries: List<ClipSaveEntry>) {
        val editor = _editor.value ?: return
        if (_editorSaving.value) return
        val entry = entries.firstOrNull()
        if (entry == null) {
            _editorError.value = "请至少保留一段"
            return
        }
        if (entry.endMillis - entry.startMillis < MIN_SEGMENT_DURATION_MS) {
            _editorError.value = "每个时间段不能为空"
            return
        }
        val contentError = validateRecordedContent(entry.eventIds, entry.note)
        if (contentError != null) {
            _editorError.value = contentError
            return
        }
        val segment = timeline.value.segments.firstOrNull { it.id == editor.segmentId }
        val synthetic = editor.synthetic
        _editorSaving.value = true
        _editorError.value = null
        viewModelScope.launch {
            val now = clock()
            val error = when {
                synthetic != null -> store.insertDaySegment(
                    startMillis = entry.startMillis,
                    endMillis = entry.endMillis,
                    eventIds = entry.eventIds,
                    note = entry.note.trim(),
                    nowMillis = editor.openedAt,
                )
                segment == null -> "时间段不存在，请刷新后再试"
                else -> {
                    // An untouched end on the live tail keeps the chip live.
                    val keepLive = segment.endMillis == null && entry.endMillis >= editor.openedAt
                    store.editClipRange(
                        segmentId = segment.id,
                        eventIds = entry.eventIds,
                        note = entry.note.trim(),
                        newStart = entry.startMillis,
                        newEnd = if (keepLive) null else entry.endMillis,
                        nowMillis = now,
                    )
                }
            }
            _editorSaving.value = false
            if (error == null) {
                _editor.value = null
                _editorError.value = null
                emit("已保存")
            } else {
                _editorError.value = error
            }
        }
    }

    // ---------------------------------------------------------------------
    // Scissor (archive flow): retired from the UI — kept only for older callers.
    // ---------------------------------------------------------------------

    /**
     * Registers a pending cut at [cutAt] (the red line) and returns that instant for the pulse
     * animation. Nothing is written until the user confirms in the archive sheet; cancelling
     * simply drops it. Only the live tail can be closed this way.
     */
    fun requestCut(cutAt: Long): Long? {
        if (_editor.value != null || _pendingCut.value != null || _timeEditMode.value != null) return null
        val live = timeline.value.segments.firstOrNull { it.endMillis == null }
        if (live == null) {
            emit("时间轴还在初始化，请稍候")
            return null
        }
        val now = clock()
        if (cutAt <= live.startMillis || cutAt > now) {
            emit("红线要落在“记录中”这一段内才能切分")
            return null
        }
        if (cutAt - live.startMillis < MIN_SEGMENT_DURATION_MS) {
            emit("至少记录一点后再切分")
            return null
        }
        _pendingCut.value = PendingCut(
            liveId = live.id,
            newLiveId = UUID.randomUUID().toString(),
            cutAt = cutAt,
            rangeStart = live.startMillis,
        )
        return cutAt
    }

    fun confirmCut(eventIds: List<String>, note: String) {
        val pending = _pendingCut.value ?: return
        if (_cutSaving.value) return
        _cutSaving.value = true
        viewModelScope.launch {
            val ok = store.confirmCut(
                liveId = pending.liveId,
                newLiveId = pending.newLiveId,
                cutAt = pending.cutAt,
                eventIds = eventIds,
                note = note.trim(),
                nowMillis = clock(),
            )
            _cutSaving.value = false
            _pendingCut.value = null
            if (!ok) emit("切分没有保存成功，时间线可能已变化，请再试一次")
        }
    }

    fun cancelCut() {
        if (_cutSaving.value) return
        _pendingCut.value = null
    }

    // ---------------------------------------------------------------------
    // Clip editor: tap a clip, edit events / note only. Time changes happen via cuts.
    // ---------------------------------------------------------------------

    // ---------------------------------------------------------------------
    // Long-press multi-select mode: merge adjacent clips or delete selected ones.
    // ---------------------------------------------------------------------

    /** Enters time-edit mode and returns the selected clip's centre instant for the red line. */
    fun enterTimeEditMode(segmentId: String): Boolean {
        if (_pendingCut.value != null || _editor.value != null || _timeEditMode.value != null) return false
        if (isVirtualFuture(segmentId)) return false
        val segments = timeline.value.segments
        val seg = segments.firstOrNull { it.id == segmentId }
        // Virtual gaps are selectable too — they share the "待编辑" state with blank clips.
        if (seg == null && !isVirtualGap(segmentId)) return false
        if (seg?.endMillis == null && seg != null) {
            emit("持续中的时间段不能编辑，请先记下一段")
            return false
        }
        _timeEditMode.value = TimeEditMode(selectedIds = setOf(segmentId), frozenAt = clock())
        return true
    }

    fun toggleTimeEditSelected(segmentId: String) {
        if (isVirtualFuture(segmentId)) return
        val mode = _timeEditMode.value ?: return
        val ids = mode.selectedIds
        // Any recorded clip or blank slot can be selected; merging across unselected clips overwrites them.
        val next = if (segmentId in ids) ids - segmentId else ids + segmentId
        _timeEditMode.value = mode.copy(selectedIds = next)
    }

    fun exitTimeEditMode() {
        _timeEditMode.value = null
    }

    /** Virtual "未记录" slots cannot be selected in time-edit mode; they must be filled first. */
    fun notifyUnrecordedInEditMode() {
        emit("未记录的时间请先补录分类或备注，再调整时间")
    }
    /**
     * Merge the selected clips. They no longer need to be adjacent: the merged clip spans from
     * the earliest selected start to the latest selected end and every clip in between is
     * overwritten (its data is dropped). Same category on every selected clip means there is
     * nothing to choose, so we merge straight away (notes combined); different categories open
     * the data-source picker.
     */
    fun openMergeChoice() {
        val mode = _timeEditMode.value ?: return
        val ids = mode.selectedIds.toList()
        if (ids.size < 2) {
            emit("请至少选择两个时间段")
            return
        }
        val all = timeline.value.segments
        // Resolve selection: stored clips by id, virtual gaps by their encoded range.
        data class Sel(val id: String, val start: Long, val end: Long?, val stored: TimeSegment?)
        val resolved = ids.mapNotNull { id ->
            all.firstOrNull { it.id == id }?.let { Sel(it.id, it.startMillis, it.endMillis, it) }
                ?: parseVirtualGap(id)?.let { Sel(id, it.first, it.second, null) }
        }
        if (resolved.size != ids.size) {
            emit("选中的时间段已变化，请重新选择")
            return
        }
        if (resolved.any { it.end == null }) {
            emit("持续中的时间段不能合并")
            return
        }
        val firstStart = resolved.minOf { it.start }
        val lastEnd = resolved.maxOf { it.end!! }
        // A live clip anywhere inside the merged span cannot be overwritten.
        if (all.any { it.startMillis < lastEnd && it.endOr(clock()) > firstStart && it.endMillis == null }) {
            emit("持续中的时间段不能合并")
            return
        }
        // Unrecorded clips (including "待补充" placeholders and virtual gaps) have no category
        // yet, so they never create a type conflict. Clips between selected ones are overwritten.
        val recorded = resolved.filter { it.stored != null && !it.stored.isBlankSlot() }
        val primary = recorded.firstOrNull()?.stored?.eventIds?.toSet()
        if (primary == null || recorded.all { it.stored!!.eventIds.toSet() == primary }) {
            performMerge(ids, null)
        } else {
            _mergeChoice.value = ids
        }
    }

    fun cancelMergeChoice() {
        _mergeChoice.value = null
    }

    /** [sourceId] is one of the merged clips, whose category and note the result inherits. */
    fun confirmMerge(sourceId: String) {
        val ids = _mergeChoice.value ?: return
        performMerge(ids, sourceId)
    }

    /** [sourceId] null means same-type auto merge: combine all categories and notes. */
    private fun performMerge(ids: List<String>, sourceId: String?) {
        val mode = _timeEditMode.value ?: return
        val all = timeline.value.segments
        val storedSelected = all.filter { it.id in ids }
        val virtualSelected = ids.filter { id -> all.none { it.id == id } }
            .mapNotNull { id -> parseVirtualGap(id)?.let { id to it } }
        if (storedSelected.isEmpty() && virtualSelected.isEmpty()) return
        if (sourceId != null && storedSelected.none { it.id == sourceId }) {
            emit("请选择要保留数据的时间段")
            return
        }
        // A merge of only "待编辑" chips is valid: the result is one bigger "待编辑" chip.
        val hasResultContent = if (sourceId != null) {
            val source = storedSelected.firstOrNull { it.id == sourceId }
            source != null && ((source.eventIds.isNotEmpty() && !source.isPendingPlaceholder()) || source.note.isNotBlank())
        } else {
            storedSelected.any {
                (it.eventIds.isNotEmpty() && !it.isPendingPlaceholder()) || it.note.isNotBlank()
            }
        }
        // Survivor = earliest selected interval; a virtual gap can be earliest and becomes real.
        val earliestStored = storedSelected.minByOrNull { it.startMillis }
        val earliestVirtual = virtualSelected.minByOrNull { it.second.first }
        val survivor = when {
            earliestStored == null -> earliestVirtual!!.first
            earliestVirtual == null -> earliestStored.id
            earliestVirtual.second.first < earliestStored.startMillis -> earliestVirtual.first
            else -> earliestStored.id
        }
        if (_editorSaving.value) return
        _editorSaving.value = true
        viewModelScope.launch {
            val ok = store.mergeSegments(ids, sourceId, clock())
            _editorSaving.value = false
            if (ok) {
                _mergeChoice.value = null
                _timeEditMode.value = mode.copy(selectedIds = setOf(survivor))
                emit(if (!hasResultContent) {
                    "已合并 ${ids.size} 段待编辑"
                } else if (sourceId == null) {
                    "已合并 ${ids.size} 段，分类与说明已合并"
                } else {
                    "已把 ${ids.size} 段合并，沿用所选分类与说明"
                })
            } else {
                emit("合并失败，请再试一次")
            }
        }
    }

    fun openClipEditor(segmentId: String) {
        if (_pendingCut.value != null || _editor.value != null || _timeEditMode.value != null) return
        _editorError.value = null
        val gap = parseVirtualGap(segmentId)
        if (gap != null) {
            // Virtual clip on a blank day: edit a synthetic snapshot, materialize on save.
            val (start, end) = gap
            val openedAt = clock()
            val synthetic = TimeSegment(
                id = segmentId,
                startMillis = start,
                endMillis = end,
                eventIds = emptyList(),
                note = "",
                createdAt = openedAt,
                updatedAt = openedAt,
            )
            _editor.value = ClipEditor(
                segmentId = segmentId,
                openedAt = openedAt,
                segmentIds = listOf(segmentId),
                synthetic = synthetic,
            )
            return
        }
        val exists = timeline.value.segments.any { it.id == segmentId }
        if (!exists) return
        // Each clip edits on its own — never pull neighbouring "未设置" clips into this editor.
        // A "待编辑" clip has no saved category/note: open it as a fresh preset with its range.
        _editor.value = ClipEditor(
            segmentId = segmentId,
            openedAt = clock(),
            segmentIds = listOf(segmentId),
        )
    }

    fun closeClipEditor() {
        if (_editorSaving.value) return
        _editor.value = null
        _editorError.value = null
    }

    /** Information-only commit for the edit sheet: category and note. */
    fun saveClipAll(request: ClipSaveRequest) {
        val editor = _editor.value ?: return
        if (_editorSaving.value) return
        val cleanNote = request.note.trim()
        val contentError = validateRecordedContent(request.eventIds, cleanNote)
        if (contentError != null) {
            _editorError.value = contentError
            return
        }
        val synthetic = editor.synthetic
        _editorSaving.value = true
        _editorError.value = null
        viewModelScope.launch {
            var error: String? = null
            if (synthetic != null) {
                error = store.insertDaySegment(
                    startMillis = synthetic.startMillis,
                    endMillis = synthetic.endMillis!!,
                    eventIds = request.eventIds,
                    note = cleanNote,
                    nowMillis = editor.openedAt,
                )
            } else {
                val segments = timeline.value.segments.filter { it.id in editor.segmentIds }
                if (segments.isEmpty()) {
                    _editorSaving.value = false
                    return@launch
                }
                for (segment in segments) {
                    error = store.editSegment(
                        segmentId = segment.id,
                        eventIds = request.eventIds,
                        note = cleanNote,
                        newStart = request.trimStart ?: segment.startMillis,
                        newEnd = request.trimEnd ?: segment.endMillis,
                        nowMillis = editor.openedAt,
                        zone = zone,
                    )
                    if (error != null) break
                }
            }
            _editorSaving.value = false
            if (error == null) {
                _editor.value = null
                _editorError.value = null
                emit("已保存")
            } else {
                _editorError.value = error
            }
        }
    }

    // ---------------------------------------------------------------------
    // Categories & their quick tags
    // ---------------------------------------------------------------------

    fun saveCategory(event: EventType) {
        viewModelScope.launch {
            val error = store.upsertEventType(event)
            if (error == null) emit("已保存分类「${event.name.trim()}」") else emit(error)
        }
    }

    fun deleteCategory(id: String) {
        viewModelScope.launch {
            if (store.hideEventType(id)) emit("已删除分类") else emit("分类不存在，可能已被删除")
        }
    }

    // ---------------------------------------------------------------------
    // Delete selected clips from time-edit mode
    // ---------------------------------------------------------------------

    fun openDeleteChoice() {
        val mode = _timeEditMode.value ?: return
        val hasReal = timeline.value.segments.any { it.id in mode.selectedIds && it.endMillis != null }
        if (!hasReal) {
            // Selected blank slots (virtual) have nothing to clear.
            if (mode.selectedIds.isNotEmpty()) {
                _timeEditMode.value = mode.copy(selectedIds = emptySet())
            }
            emit("空白时间段无需清空")
            return
        }
        _deleteChoice.value = true
    }

    fun cancelDeleteChoice() {
        _deleteChoice.value = false
    }

    /** Clears all selected real clips and stays in time-edit mode focused on a neighbour. */
    fun confirmDeleteSelected() {
        val mode = _timeEditMode.value ?: return
        if (_editorSaving.value) return
        val all = timeline.value.segments
        val ids = all.filter { it.id in mode.selectedIds && it.endMillis != null }.map { it.id }
        if (ids.isEmpty()) {
            _deleteChoice.value = false
            // Clearing only virtual gaps is a no-op: they are already blank.
            if (mode.selectedIds.isNotEmpty()) {
                _timeEditMode.value = mode.copy(selectedIds = emptySet())
            }
            emit("空白时间段无需清空")
            return
        }
        val removed = all.filter { it.id in ids }
        val removedEnd = removed.maxOf { it.endMillis ?: clock() }
        val remaining = all.filterNot { it.id in ids }
        val focus = remaining.firstOrNull { it.startMillis >= removedEnd }
            ?: remaining.lastOrNull { it.endMillis != null }
        _editorSaving.value = true
        viewModelScope.launch {
            val count = store.deleteSegments(ids)
            _editorSaving.value = false
            _deleteChoice.value = false
            if (count > 0) {
                if (focus == null) {
                    _timeEditMode.value = null
                } else {
                    _timeEditMode.value = mode.copy(selectedIds = setOf(focus.id))
                }
                emit("已清空 $count 段，恢复为空白")
            } else {
                emit("清空失败，请再试一次")
            }
        }
    }

}
