package com.branchphotovault.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.branchphotovault.data.local.BranchEntity
import com.branchphotovault.data.local.PhotoEntity
import com.branchphotovault.data.model.ExportProgress
import com.branchphotovault.data.repository.BranchRepository
import com.branchphotovault.data.repository.PhotoRepository
import com.branchphotovault.data.repository.GalleryLayout
import com.branchphotovault.data.repository.GalleryPhotoSort
import com.branchphotovault.data.repository.GalleryViewConfig
import com.branchphotovault.data.repository.GalleryViewPreferences
import com.branchphotovault.integration.GhostShiftSender
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

data class BranchPreviewUiState(
    val branch: BranchEntity? = null,
    val photos: List<PhotoEntity> = emptyList(),
    val selectedPhotoIds: List<String> = emptyList(),
    val isProcessing: Boolean = false,
    val exportProgress: ExportProgress? = null,
    val message: String? = null
)

class BranchPreviewViewModel(
    private val branchRepository: BranchRepository,
    private val photoRepository: PhotoRepository,
    workManagerContext: Context,
    private val account: String,
    private val branchCode: String
) : ViewModel() {

    private data class ContentState(
        val branch: BranchEntity?,
        val photos: List<PhotoEntity>,
        val selectedPhotoIds: List<String>
    )

    private data class StatusState(
        val isProcessing: Boolean,
        val exportProgress: ExportProgress?,
        val message: String?
    )

    private val captureController = (workManagerContext.applicationContext as? com.branchphotovault.BranchPhotoVaultApplication)?.container?.captureController
    private val galleryViewPreferences = GalleryViewPreferences(workManagerContext)
    private val _galleryViewConfig = MutableStateFlow(
        galleryViewPreferences.load(account, branchCode)
    )
    val galleryViewConfig: StateFlow<GalleryViewConfig> = _galleryViewConfig

    fun setGalleryLayout(layout: GalleryLayout) = saveGalleryConfig(
        _galleryViewConfig.value.copy(layout = layout)
    )

    fun setGalleryColumns(columns: Int) = saveGalleryConfig(
        _galleryViewConfig.value.copy(columns = columns.coerceIn(3, 6), layout = GalleryLayout.GRID)
    )

    fun setGallerySort(sort: GalleryPhotoSort) = saveGalleryConfig(
        _galleryViewConfig.value.copy(sort = sort)
    )

    private fun saveGalleryConfig(config: GalleryViewConfig) {
        if (config == _galleryViewConfig.value) return
        _galleryViewConfig.value = config
        galleryViewPreferences.save(account, branchCode, config)
    }

    // A list intentionally preserves the order in which the user selected photos.
    private val selectedPhotoIds = MutableStateFlow<List<String>>(emptyList())
    private val activeOperations = MutableStateFlow(0)
    private fun beginOperation() { activeOperations.update { it + 1 } }
    private fun endOperation() { activeOperations.update { (it - 1).coerceAtLeast(0) } }
    private val exportProgress = MutableStateFlow<ExportProgress?>(null)
    private val message = MutableStateFlow<String?>(null)

    private val branchFlow = branchRepository.observeBranch(account, branchCode)
    private val photosFlow = photoRepository.observePhotosForBranch(account, branchCode)

    private val contentFlow = combine(
        branchFlow,
        photosFlow,
        selectedPhotoIds
    ) { branch, photos, selectedIds ->
        val validIds = selectedIds.filter { selectedId ->
            photos.any { it.id == selectedId }
        }
        ContentState(
            branch = branch,
            photos = photos,
            selectedPhotoIds = validIds
        )
    }

    private val statusFlow = combine(
        activeOperations,
        exportProgress,
        message
    ) { operations, exportProgress, userMessage ->
        StatusState(
            isProcessing = operations > 0,
            exportProgress = exportProgress,
            message = userMessage
        )
    }

    val uiState: StateFlow<BranchPreviewUiState> = combine(
        contentFlow,
        statusFlow
    ) { content, status ->
        BranchPreviewUiState(
            branch = content.branch,
            photos = content.photos,
            selectedPhotoIds = content.selectedPhotoIds,
            isProcessing = status.isProcessing,
            exportProgress = status.exportProgress,
            message = status.message
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BranchPreviewUiState()
    )

    fun toggleSelection(photoId: String) {
        selectedPhotoIds.update { selected ->
            if (photoId in selected) selected - photoId else selected + photoId
        }
    }

    fun clearSelection() {
        selectedPhotoIds.value = emptyList()
    }

    fun importPhotos(sourceUris: List<Uri>, note: String? = null) {
        if (activeOperations.value > 0 || sourceUris.isEmpty()) return
        val branch = uiState.value.branch ?: return
        val sources = sourceUris.distinct().toList()
        beginOperation()
        viewModelScope.launch {
            try {
                var imported = 0
                var failed = 0
                for (uri in sources) {
                    try {
                        photoRepository.importPhoto(branch, uri, routeAtCapture = null, note = note)
                        imported++
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { failed++ }
                }
                message.value = "นำเข้า $imported รูป" + if (failed > 0) " · ไม่สำเร็จ $failed รูป" else "สำเร็จ"
            } finally {
                endOperation()
            }
        }
    }

    fun saveCapturedPhoto(
        tempFilePath: String,
        routeAtCapture: Int?,
        note: String?,
        mirrorHorizontally: Boolean
    ) {
        val branch = uiState.value.branch
        val controller = captureController
        if (controller != null) {
            controller.submit(java.io.File(tempFilePath), account, branchCode, routeAtCapture, note, branch)
            return
        }
        if (branch == null) return
        viewModelScope.launch {
            beginOperation()
            try {
                photoRepository.saveCapturedPhoto(
                    branch = branch,
                    tempFilePath = tempFilePath,
                    routeAtCapture = routeAtCapture,
                    note = note,
                    mirrorHorizontally = mirrorHorizontally
                )
                message.value = "Photo saved."
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                android.util.Log.e("PhantomCameraCore", "Capture save failed", error)
                message.value = "เธเธฑเธเธ—เธถเธเธ เธฒเธเนเธกเนเธชเธณเน€เธฃเนเธ เธ•เนเธเธเธเธฑเธเธ—เธตเนเธ–เนเธฒเธขเนเธ”เนเธเธฐเธขเธฑเธเธ–เธนเธเน€เธเนเธเนเธงเน"
            } finally {
                endOperation()
            }
        }
    }

    fun updateRoute(newRoute: Int?) {
        val branch = uiState.value.branch ?: return

        viewModelScope.launch {
            beginOperation()
            try {
                branchRepository.updateRoute(branch = branch, newRoute = newRoute)
                message.value = "Route updated."
            } catch (error: Exception) {
                message.value = error.message ?: "Route update failed."
            } finally {
                endOperation()
            }
        }
    }

    fun saveSelectedToGallery() {
        val selectedIds = uiState.value.selectedPhotoIds
        if (selectedIds.isEmpty()) return

        exportToGallery(
            photos = photosInSelectionOrder(selectedIds)
        )
    }

    fun sendSelectedToGhostShift(context: Context, toTimestamp: Boolean = false) {
        val photos = photosInSelectionOrder(uiState.value.selectedPhotoIds)
        if (photos.isEmpty()) return
        val sent = GhostShiftSender.send(context, photos, toTimestamp)
        val destination = if (toTimestamp) "Timestamp" else "GhostShift"
        message.value = if (sent) {
            "Sent ${photos.size} photo(s) to $destination."
        } else {
            "$destination is not installed or a selected image is unavailable."
        }
    }

    fun deleteSelected() {
        val selected = uiState.value.selectedPhotoIds.toList()
        if (selected.isEmpty()) return

        viewModelScope.launch {
            beginOperation()
            try {
                val removed = photoRepository.deletePhotos(selected)
                selectedPhotoIds.value = emptyList()
                message.value = "Deleted $removed photo(s)."
            } catch (error: Exception) {
                message.value = error.message ?: "Delete failed."
            } finally {
                endOperation()
            }
        }
    }

    fun clearMessage() {
        message.value = null
    }

    private fun exportToGallery(photos: List<PhotoEntity>) {
        if (photos.isEmpty()) {
            message.value = "No photos selected."
            return
        }

        viewModelScope.launch {
            beginOperation()
            exportProgress.value = ExportProgress(
                state = WorkInfo.State.RUNNING,
                exported = 0,
                total = photos.size,
                message = "Saving to gallery..."
            )
            try {
                val summary = photoRepository.exportPhotoEntities(
                    photos = photos
                ) { exported, total ->
                    exportProgress.value = ExportProgress(
                        state = WorkInfo.State.RUNNING,
                        exported = exported,
                        total = total,
                        message = "Saving to gallery..."
                    )
                }
                val total = summary.exportedCount + summary.failedCount
                exportProgress.value = ExportProgress(
                    state = if (summary.failedCount == 0) {
                        WorkInfo.State.SUCCEEDED
                    } else {
                        WorkInfo.State.FAILED
                    },
                    exported = summary.exportedCount,
                    total = total,
                    message = "${summary.exportedCount} saved, ${summary.failedCount} failed"
                )
                message.value = if (summary.failedCount == 0) {
                    "${summary.exportedCount} photo(s) saved to gallery."
                } else {
                    "${summary.exportedCount} saved, ${summary.failedCount} failed."
                }
            } catch (error: Exception) {
                exportProgress.value = ExportProgress(
                    state = WorkInfo.State.FAILED,
                    exported = 0,
                    total = photos.size,
                    message = error.message ?: "Save to gallery failed."
                )
                message.value = error.message ?: "Save to gallery failed."
            } finally {
                endOperation()
            }
        }
    }

    private fun photosInSelectionOrder(selectedIds: List<String>): List<PhotoEntity> {
        val photosById = uiState.value.photos.associateBy { it.id }
        return selectedIds.mapNotNull(photosById::get)
    }

    companion object {
        fun provideFactory(
            branchRepository: BranchRepository,
            photoRepository: PhotoRepository,
            workManagerContext: Context,
            account: String,
            branchCode: String
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return BranchPreviewViewModel(
                        branchRepository = branchRepository,
                        photoRepository = photoRepository,
                        workManagerContext = workManagerContext,
                        account = account,
                        branchCode = branchCode
                    ) as T
                }
            }
        }
    }
}
