package org.herbarium.fieldid.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.herbarium.fieldid.data.FieldLogEntry
import org.herbarium.fieldid.data.FieldLogStore
import org.herbarium.fieldid.data.GpsFix
import org.herbarium.fieldid.data.LocationHelper
import org.herbarium.fieldid.ml.HerbariumClassifier
import org.herbarium.fieldid.ml.IdentificationResult
import org.herbarium.fieldid.ml.InstalledPack
import org.herbarium.fieldid.ml.NoveltyTier
import org.herbarium.fieldid.ml.PackRepository
import org.herbarium.fieldid.ml.RankedPrediction
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

enum class AppTab { IDENTIFY, LOGBOOK, PACKS }
enum class IdentifySubmode { CAMERA, RESULT }
enum class LogFilter { ALL, POSSIBLE_NEW, SILICA }

data class FieldUiState(
    val activeTab: AppTab = AppTab.IDENTIFY,
    val submode: IdentifySubmode = IdentifySubmode.CAMERA,
    val installedPacks: List<InstalledPack> = emptyList(),
    val activePack: InstalledPack? = null,
    val isLoadingModel: Boolean = false,
    val isInferring: Boolean = false,
    val progressMessage: String? = null,
    val downloadProgress: Float? = null,
    val manifestUrl: String = PackRepository.DEFAULT_HF_MANIFEST_URL,
    val latestResult: IdentificationResult? = null,
    val latestGps: GpsFix? = null,
    val collectorInput: String = "",
    val localityInput: String = "",
    val notesInput: String = "",
    val flagNewChecked: Boolean = false,
    val silicaChecked: Boolean = false,
    val logEntries: List<FieldLogEntry> = emptyList(),
    val logFilter: LogFilter = LogFilter.ALL,
    val statusBanner: String? = null,
    val errorMessage: String? = null
)

class FieldViewModel(application: Application) : AndroidViewModel(application) {

    val packRepo = PackRepository(application)
    val logStore = FieldLogStore(application)

    private var classifier: HerbariumClassifier? = null
    private var pendingIncomingUri: Uri? = null

    private val _uiState = MutableStateFlow(FieldUiState())
    val uiState: StateFlow<FieldUiState> = _uiState.asStateFlow()

    init {
        refreshAll()
    }

    fun refreshAll() {
        val packs = packRepo.listInstalledPacks()
        val logs = logStore.loadAll()
        val activeId = packRepo.getActivePackId()
        val chosen = packs.firstOrNull { it.packId == activeId } ?: packs.firstOrNull()
        _uiState.update {
            it.copy(
                installedPacks = packs,
                activePack = chosen,
                logEntries = logs,
                manifestUrl = packRepo.getManifestUrl(),
                latestGps = LocationHelper.getBestLastKnownFix(getApplication())
            )
        }
        if (chosen != null && classifier?.pack?.packId != chosen.packId) {
            loadPackAsync(chosen)
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(activeTab = tab, errorMessage = null) }
    }

    fun setSubmode(mode: IdentifySubmode) {
        _uiState.update { it.copy(submode = mode) }
    }

    fun setLogFilter(filter: LogFilter) {
        _uiState.update { it.copy(logFilter = filter) }
    }

    fun updateCollector(v: String) = _uiState.update { it.copy(collectorInput = v) }
    fun updateLocality(v: String) = _uiState.update { it.copy(localityInput = v) }
    fun updateNotes(v: String) = _uiState.update { it.copy(notesInput = v) }
    fun updateFlagNew(v: Boolean) = _uiState.update { it.copy(flagNewChecked = v) }
    fun updateSilica(v: Boolean) = _uiState.update { it.copy(silicaChecked = v) }
    fun updateManifestUrl(v: String) {
        packRepo.setManifestUrl(v)
        _uiState.update { it.copy(manifestUrl = v) }
    }
    fun clearMessages() = _uiState.update { it.copy(statusBanner = null, errorMessage = null) }

    fun loadPackAsync(pack: InstalledPack) {
        packRepo.setActivePackId(pack.packId)
        _uiState.update {
            it.copy(
                activePack = pack,
                isLoadingModel = true,
                progressMessage = "Loading ${pack.shortName} (INT4-W4 + RMD)…",
                errorMessage = null
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                classifier?.close()
                classifier = null
                val loaded = HerbariumClassifier.load(pack)
                classifier = loaded
                _uiState.update {
                    it.copy(
                        isLoadingModel = false,
                        progressMessage = null,
                        statusBanner = "Ready offline: ${pack.shortName} (${pack.numSpecies} spp)"
                    )
                }
                val queued = pendingIncomingUri
                if (queued != null) {
                    pendingIncomingUri = null
                    classifyGalleryUri(queued)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingModel = false,
                        progressMessage = null,
                        errorMessage = "Failed to load pack: ${e.message}"
                    )
                }
            }
        }
    }

    fun classifyCapturedFile(photoFile: File, cropToGuide: Boolean = false) {
        val gps = LocationHelper.getBestLastKnownFix(getApplication())
        val activeClassifier = classifier
        if (activeClassifier == null) {
            _uiState.update {
                it.copy(
                    errorMessage = "No offline model pack loaded yet. Open Model Packs tab to import or download MegaFlora INT4."
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                isInferring = true,
                progressMessage = "Running 640 px ViT-L INT4 + RMD novelty…",
                latestGps = gps,
                errorMessage = null
            )
        }
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val res = activeClassifier.classifyFile(
                    photoFile = photoFile,
                    sourceFilename = photoFile.name,
                    cropToViewfinderSheetGuide = cropToGuide
                )
                val autoFlag = res.tier == NoveltyTier.POSSIBLE_NEW_SPECIES
                _uiState.update {
                    it.copy(
                        isInferring = false,
                        progressMessage = null,
                        latestResult = res,
                        submode = IdentifySubmode.RESULT,
                        flagNewChecked = autoFlag,
                        silicaChecked = autoFlag,
                        notesInput = ""
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isInferring = false,
                        progressMessage = null,
                        errorMessage = "Inference error: ${e.message}"
                    )
                }
            }
        }
    }

    fun handleSharedOrDroppedUri(uri: Uri) {
        selectTab(AppTab.IDENTIFY)
        if (classifier != null) {
            classifyGalleryUri(uri)
        } else if (_uiState.value.isLoadingModel || _uiState.value.activePack != null) {
            pendingIncomingUri = uri
            _uiState.update { it.copy(statusBanner = "Image received — classifying once model loads…") }
        } else {
            _uiState.update {
                it.copy(errorMessage = "Download or import a model pack in Model Packs first to classify shared/dropped images.")
            }
        }
    }

    fun classifyGalleryUri(uri: Uri) {
        val gps = LocationHelper.getBestLastKnownFix(getApplication())
        val activeClassifier = classifier
        if (activeClassifier == null) {
            _uiState.update {
                it.copy(
                    errorMessage = "No offline model pack loaded yet. Open Model Packs tab to import or download MegaFlora INT4."
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                isInferring = true,
                progressMessage = "Running 640 px ViT-L INT4 + RMD novelty…",
                latestGps = gps,
                errorMessage = null
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val app = getApplication<Application>()
                val displayName = queryDisplayName(app, uri) ?: uri.lastPathSegment?.substringAfterLast('/')
                // Save a local copy so logbook entries always keep their photo offline
                val copyFile = File(logStore.photosDir, "gallery_${System.currentTimeMillis()}.jpg")
                app.contentResolver.openInputStream(uri)?.use { inp ->
                    FileOutputStream(copyFile).use { out -> inp.copyTo(out) }
                }
                val res = withContext(Dispatchers.Default) {
                    activeClassifier.classifyFile(copyFile, sourceFilename = displayName)
                }
                val autoFlag = res.tier == NoveltyTier.POSSIBLE_NEW_SPECIES
                _uiState.update {
                    it.copy(
                        isInferring = false,
                        progressMessage = null,
                        latestResult = res,
                        submode = IdentifySubmode.RESULT,
                        flagNewChecked = autoFlag,
                        silicaChecked = autoFlag,
                        notesInput = ""
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isInferring = false,
                        progressMessage = null,
                        errorMessage = "Gallery error: ${e.message}"
                    )
                }
            }
        }
    }

    private fun queryDisplayName(app: Application, uri: Uri): String? {
        return try {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun loadDemoPossibleNewPreview() {
        val demo = IdentificationResult(
            tier = NoveltyTier.POSSIBLE_NEW_SPECIES,
            headline = "Possible New Species in Diospyros",
            explanation = "DEMO PREVIEW (no pack loaded yet): Genus confidence is very high (98%), yet this specimen sits far outside trained Diospyros species in embedding space (97.4th percentile RMD). Import MegaFlora INT4 in Model Packs for live inference!",
            reasonChips = listOf("Genus: Diospyros 98% ✓", "Top Species: 38% ↓", "RMD Novelty: 97.4% ↑"),
            rmdScore = 8.4f,
            rmdPercentile = 97.4f,
            hasRmd = true,
            topFamilies = listOf(
                RankedPrediction("Ebenaceae", 0.994f, 0),
                RankedPrediction("Sapotaceae", 0.004f, 1),
                RankedPrediction("Rubiaceae", 0.001f, 2)
            ),
            topGenera = listOf(
                RankedPrediction("Diospyros", 0.982f, 0),
                RankedPrediction("Euclea", 0.011f, 1),
                RankedPrediction("Synsepalum", 0.003f, 2),
                RankedPrediction("Drypetes", 0.002f, 3),
                RankedPrediction("Englerophytum", 0.001f, 4)
            ),
            topSpecies = listOf(
                RankedPrediction("Diospyros dendo", 0.384f, 0),
                RankedPrediction("Diospyros sanza-minika", 0.216f, 1),
                RankedPrediction("Diospyros iturensis", 0.142f, 2),
                RankedPrediction("Diospyros zenkeri", 0.087f, 3),
                RankedPrediction("Diospyros gabunensis", 0.053f, 4)
            ),
            excludedInPredictedGenus = listOf(
                "Diospyros korupensis",
                "Diospyros kupensis",
                "Diospyros onanae (untrained)"
            ),
            inferenceMs = 4400L,
            packDisplayName = "Demo Preview (Install MegaFlora INT4)",
            photoPath = null
        )
        _uiState.update {
            it.copy(
                latestResult = demo,
                submode = IdentifySubmode.RESULT,
                flagNewChecked = true,
                silicaChecked = true,
                collectorInput = it.collectorInput.ifBlank { "Gosline 412" },
                localityInput = it.localityInput.ifBlank { "Ebo Forest, Cameroon" }
            )
        }
    }

    fun saveLatestToLogbook() {
        val st = _uiState.value
        val res = st.latestResult ?: return
        val topFam = res.topFamilies.firstOrNull()
        val topGen = res.topGenera.firstOrNull()
        val topSp = res.topSpecies.firstOrNull()
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

        val entry = FieldLogEntry(
            id = UUID.randomUUID().toString(),
            timestampIso = iso,
            collectorNumber = st.collectorInput.trim().ifBlank { "Unnumbered" },
            locality = st.localityInput.trim().ifBlank { "Field capture" },
            latitude = st.latestGps?.latitude,
            longitude = st.latestGps?.longitude,
            altitudeM = st.latestGps?.altitudeM,
            gpsAccuracyM = st.latestGps?.accuracyM,
            family = topFam?.name ?: "Unknown",
            familyProb = topFam?.probability ?: 0f,
            genus = topGen?.name ?: "Unknown",
            genusProb = topGen?.probability ?: 0f,
            topSpecies = topSp?.name ?: "Unknown",
            speciesProb = topSp?.probability ?: 0f,
            tierLevel = res.tier.level,
            tierLabel = res.tier.label,
            rmdPercentile = res.rmdPercentile,
            hasRmd = res.hasRmd,
            flagPossibleNew = st.flagNewChecked,
            silicaCollected = st.silicaChecked,
            notes = st.notesInput.trim(),
            packName = res.packDisplayName,
            photoPath = res.photoPath
        )
        val updated = logStore.append(entry)
        _uiState.update {
            it.copy(
                logEntries = updated,
                statusBanner = if (entry.flagPossibleNew) {
                    "🌟 Saved & Flagged Possible New Species to offline logbook!"
                } else {
                    "Saved specimen to offline logbook"
                }
            )
        }
    }

    fun deleteLogEntry(id: String) {
        val updated = logStore.delete(id)
        _uiState.update { it.copy(logEntries = updated) }
    }

    fun importPackFolder(treeUri: Uri) {
        _uiState.update {
            it.copy(isLoadingModel = true, progressMessage = "Importing offline pack…", errorMessage = null)
        }
        viewModelScope.launch {
            try {
                val installed = packRepo.importPackFromFolder(treeUri) { msg ->
                    _uiState.update { it.copy(progressMessage = msg) }
                }
                val packs = packRepo.listInstalledPacks()
                _uiState.update { it.copy(installedPacks = packs, activePack = installed) }
                loadPackAsync(installed)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingModel = false,
                        progressMessage = null,
                        errorMessage = "Import failed: ${e.message}"
                    )
                }
            }
        }
    }

    fun downloadPackFromUrl(url: String) {
        packRepo.setManifestUrl(url)
        _uiState.update {
            it.copy(
                isLoadingModel = true,
                progressMessage = "Connecting to manifest…",
                downloadProgress = 0.01f,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            try {
                val installed = packRepo.downloadPackFromManifest(url) { msg, frac ->
                    _uiState.update { it.copy(progressMessage = msg, downloadProgress = frac) }
                }
                val packs = packRepo.listInstalledPacks()
                _uiState.update {
                    it.copy(installedPacks = packs, activePack = installed, downloadProgress = null)
                }
                loadPackAsync(installed)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoadingModel = false,
                        progressMessage = null,
                        downloadProgress = null,
                        errorMessage = "Download failed: ${e.message}"
                    )
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        classifier?.close()
    }
}
