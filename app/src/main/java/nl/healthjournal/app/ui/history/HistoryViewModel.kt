package nl.healthjournal.app.ui.history

import android.net.Uri
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import nl.healthjournal.data.fhir.FhirBasedBundleWriter
import nl.healthjournal.domain.metrics.command.GetFhirExportDataQuery
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.healthjournal.app.R
import nl.healthjournal.app.settings.MetricDisplayOrderPreference
import nl.healthjournal.app.settings.MetricSlot
import nl.healthjournal.app.ui.common.UiText
import nl.healthjournal.app.ui.common.toUiText
import nl.healthjournal.app.ui.history.charts.TrendDateRange
import nl.healthjournal.domain.shared.command.DeleteEntryCommand
import nl.healthjournal.domain.shared.command.Dispatcher
import nl.healthjournal.domain.shared.command.DomainError
import nl.healthjournal.domain.shared.command.DomainResult
import nl.healthjournal.domain.shared.command.EntryKind
import nl.healthjournal.domain.shared.command.ExportCsvQuery
import nl.healthjournal.domain.shared.command.GetHistoryQuery
import nl.healthjournal.domain.shared.command.ImportCsvCommand
import nl.healthjournal.domain.shared.command.entryKindFromKey
import nl.healthjournal.domain.shared.command.isLibraKey
import nl.healthjournal.domain.metrics.command.UpdateActivityCommand
import nl.healthjournal.domain.metrics.command.UpdateBloodPressureCommand
import nl.healthjournal.domain.metrics.command.UpdateGlucoseCommand
import nl.healthjournal.domain.metrics.command.UpdateOxygenSaturationCommand
import nl.healthjournal.domain.metrics.command.UpdateWaistCircumferenceCommand
import nl.healthjournal.domain.metrics.command.UpdateWeightCommand
import nl.healthjournal.domain.migraine.command.EndMigraineCommand
import nl.healthjournal.domain.shared.model.MeasurementId
import nl.healthjournal.domain.shared.model.ProfileId
import nl.healthjournal.domain.metrics.model.ActivitySession
import nl.healthjournal.domain.metrics.model.BloodPressureEntry
import nl.healthjournal.domain.metrics.model.GlucoseContext
import nl.healthjournal.domain.metrics.model.GlucoseEntry
import nl.healthjournal.domain.metrics.model.OxygenContext
import nl.healthjournal.domain.metrics.model.OxygenSaturationEntry
import nl.healthjournal.domain.metrics.model.OxygenSite
import nl.healthjournal.domain.metrics.model.WaistCircumferenceEntry
import nl.healthjournal.domain.metrics.model.WeightEntry
import nl.healthjournal.domain.migraine.model.MigraineEntry
import nl.healthjournal.domain.profile.model.Profile
import nl.healthjournal.domain.shared.model.ImportResult
import nl.healthjournal.domain.profile.command.GetActiveProfileQuery
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import nl.healthjournal.domain.metrics.command.ApplyFhirImportCommand
import nl.healthjournal.domain.metrics.command.ObserveFluidLimitsQuery
import nl.healthjournal.domain.metrics.command.PreviewFhirImportQuery
import nl.healthjournal.domain.metrics.command.UpdateFluidIntakeCommand
import nl.healthjournal.domain.metrics.model.FhirConstants
import nl.healthjournal.domain.metrics.model.FhirImportError
import nl.healthjournal.domain.metrics.model.FhirImportPlan
import nl.healthjournal.domain.metrics.model.FhirImportPreviewOutcome
import nl.healthjournal.domain.metrics.model.FluidDrink
import nl.healthjournal.domain.metrics.model.FluidIntakeEntry
import nl.healthjournal.domain.metrics.model.FluidLimits
import javax.inject.Inject

enum class HistoryFilter {
    ALL,
    WEIGHT,
    BLOOD_PRESSURE,
    GLUCOSE,
    ACTIVITY,
    WAIST_CIRCUMFERENCE,
    MIGRAINE,
    OXYGEN_SATURATION,
    FLUID
}

/** A reference to one History entry, used to track which entry is being edited or deleted. */
sealed interface EntryRef {
    val id: MeasurementId
    data class Weight(val entry: WeightEntry) : DialogEntryRef { override val id get() = entry.id }
    data class BloodPressure(val entry: BloodPressureEntry) : DialogEntryRef { override val id get() = entry.id }
    data class Glucose(val entry: GlucoseEntry) : DialogEntryRef { override val id get() = entry.id }
    data class Activity(val session: ActivitySession) : DialogEntryRef { override val id get() = session.id }
    data class WaistCircumference(val entry: WaistCircumferenceEntry) : DialogEntryRef { override val id get() = entry.id }
    data class OxygenSaturation(val entry: OxygenSaturationEntry) : DialogEntryRef { override val id get() = entry.id }
    data class Fluid(val entry: FluidIntakeEntry) : DialogEntryRef { override val id get() = entry.id }
    data class Migraine(val entry: MigraineEntry) : EntryRef { override val id get() = entry.id }
}

/** The entries edited in the History edit dialog; a migraine is edited in its own step form instead. */
sealed interface DialogEntryRef : EntryRef

data class HistoryUiState(
    val activeProfile: Profile? = null,
    val selectedFilter: HistoryFilter = HistoryFilter.ALL,
    /** The metric filters in the order the person chose; "All" always comes first. */
    val orderedMetrics: List<MetricSlot> = MetricSlot.DEFAULT_ORDER,
    val selectedDateRange: TrendDateRange = TrendDateRange.THIRTY_DAYS,
    /** Set when the Migraine calendar opened a day: History then lists only that day's migraines. */
    val migraineDay: LocalDate? = null,
    /** Set when the Fluid calendar opened a day: History then lists only that day's entries. */
    val fluidDay: LocalDate? = null,
    val fluidIntakes: List<FluidIntakeEntry> = emptyList(),
    val fluidLimits: FluidLimits = FluidLimits.NONE,
    val weights: List<WeightEntry> = emptyList(),
    val bloodPressures: List<BloodPressureEntry> = emptyList(),
    val glucoses: List<GlucoseEntry> = emptyList(),
    val activities: List<ActivitySession> = emptyList(),
    val waistCircumferences: List<WaistCircumferenceEntry> = emptyList(),
    val oxygenSaturations: List<OxygenSaturationEntry> = emptyList(),
    val migraines: List<MigraineEntry> = emptyList(),
    val isLoading: Boolean = false,
    val exportedCsvContent: String? = null,
    val importResult: ImportResult? = null,
    val fhirImportPlan: FhirImportPlan? = null,
    val errorMessage: UiText? = null,
    val infoMessage: UiText? = null,
    val editing: DialogEntryRef? = null,
    val editError: UiText? = null,
    val pendingDelete: EntryRef? = null
)

@HiltViewModel
class HistoryViewModel(
    private val dispatcher: Dispatcher,
    private val metricOrder: StateFlow<List<MetricSlot>> = MutableStateFlow(MetricSlot.DEFAULT_ORDER)
) : ViewModel() {

    /** The constructor Hilt uses; tests pass the display order directly. */
    @Inject
    constructor(dispatcher: Dispatcher, metricDisplayOrder: MetricDisplayOrderPreference) :
        this(dispatcher, metricDisplayOrder.order)

    private val _uiState = MutableStateFlow(HistoryUiState(isLoading = true, orderedMetrics = metricOrder.value))
    val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

    private var limitsJob: Job? = null

    init {
        observeMetricOrder()
        loadHistory()
    }

    private fun observeMetricOrder() {
        viewModelScope.launch {
            metricOrder.collect { order -> _uiState.value = _uiState.value.copy(orderedMetrics = order) }
        }
    }

    fun setFilter(filter: HistoryFilter) {
        _uiState.value = _uiState.value.copy(selectedFilter = filter, migraineDay = null, fluidDay = null)
    }

    /** Opens one day of the Migraine calendar: the Migraine filter, all dates, only that day's entries. */
    fun showMigraineDay(day: LocalDate) {
        _uiState.value = _uiState.value.copy(
            selectedFilter = HistoryFilter.MIGRAINE,
            selectedDateRange = TrendDateRange.ALL,
            migraineDay = day
        )
    }

    /** Opens one day of the Fluid calendar: the Fluid filter, all dates, only that day's entries. */
    fun showFluidDay(day: LocalDate) {
        _uiState.value = _uiState.value.copy(
            selectedFilter = HistoryFilter.FLUID,
            selectedDateRange = TrendDateRange.ALL,
            fluidDay = day
        )
    }

    fun clearFluidDay() {
        _uiState.value = _uiState.value.copy(fluidDay = null)
    }

    fun updateFluid(entry: FluidIntakeEntry, drink: FluidDrink, ml: Int, timestamp: Instant, comment: String?) =
        runUpdate { dispatcher.dispatch(UpdateFluidIntakeCommand(entry.id, entry.profileId, drink, ml, timestamp, comment)) }

    fun clearMigraineDay() {
        _uiState.value = _uiState.value.copy(migraineDay = null)
    }

    fun setDateRange(range: TrendDateRange) {
        _uiState.value = _uiState.value.copy(selectedDateRange = range)
    }

    /** [clearError] is false when the caller has just set an error that the reload must not wipe. */
    fun loadHistory(clearError: Boolean = true) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                errorMessage = if (clearError) null else _uiState.value.errorMessage
            )
            val profile = when (val result = dispatcher.query(GetActiveProfileQuery)) {
                is DomainResult.Success -> result.value
                is DomainResult.Failure -> return@launch loadFailed(result.error)
            }
            if (profile == null) {
                _uiState.value = _uiState.value.copy(activeProfile = null, isLoading = false)
                return@launch
            }
            observeLimits(profile.id)
            when (val result = dispatcher.query(GetHistoryQuery(profile.id))) {
                is DomainResult.Success -> {
                    val history = result.value.health
                    _uiState.value = _uiState.value.copy(
                        activeProfile = profile,
                        weights = history.weights,
                        bloodPressures = history.bloodPressures,
                        glucoses = history.glucoses,
                        activities = history.activities,
                        waistCircumferences = history.waistCircumferences,
                        oxygenSaturations = history.oxygenSaturations,
                        fluidIntakes = history.fluidIntakes,
                        migraines = result.value.migraines,
                        isLoading = false
                    )
                }
                is DomainResult.Failure -> loadFailed(result.error)
            }
        }
    }

    /** The person's own limits follow every change, so a number set on the Fluid tab shows in History at once. */
    private fun observeLimits(profileId: ProfileId) {
        limitsJob?.cancel()
        limitsJob = viewModelScope.launch {
            dispatcher.observe(ObserveFluidLimitsQuery(profileId)).collect { result ->
                result.getOrNull()?.let { _uiState.value = _uiState.value.copy(fluidLimits = it) }
            }
        }
    }

    private fun loadFailed(error: DomainError) {
        _uiState.value = _uiState.value.copy(
            isLoading = false,
            errorMessage = error.text(R.string.history_err_load_failed)
        )
    }

    fun exportCsv(metric: String) {
        val profile = _uiState.value.activeProfile ?: return
        val kind = entryKindFromKey(metric)
        viewModelScope.launch {
            // An unknown key exports an empty file, as it always has.
            val result = if (kind == null) {
                DomainResult.success("")
            } else {
                dispatcher.query(ExportCsvQuery(profile.id, kind))
            }
            _uiState.value = when (result) {
                is DomainResult.Success -> _uiState.value.copy(
                    exportedCsvContent = result.value,
                    infoMessage = UiText.Res(R.string.history_msg_export_done, metric)
                )
                is DomainResult.Failure -> _uiState.value.copy(
                    errorMessage = UiText.Res(R.string.history_err_export, result.error.detail())
                )
            }
        }
    }

    fun exportFhir(
        uri: Uri,
        range: FhirExportRange,
        includeBirthDate: Boolean,
        includeSex: Boolean,
        appVersion: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
        openOutputStream: (Uri) -> OutputStream?
    ) {
        val profile = _uiState.value.activeProfile ?: return
        viewModelScope.launch {
            val (from, to) = when (range) {
                FhirExportRange.ALL -> null to null
                FhirExportRange.SELECTED_RANGE -> {
                    val days = _uiState.value.selectedDateRange.days
                    if (days != null) {
                        val newest = listOfNotNull(
                            _uiState.value.weights.maxOfOrNull { it.timestamp },
                            _uiState.value.bloodPressures.maxOfOrNull { it.timestamp }
                        ).maxOrNull()
                        if (newest != null) newest.minus(days, ChronoUnit.DAYS) to newest else null to null
                    } else {
                        null to null
                    }
                }
            }
            val query = GetFhirExportDataQuery(profileId = profile.id, from = from, to = to)
            when (val result = dispatcher.query(query)) {
                is DomainResult.Success -> {
                    val json = FhirBasedBundleWriter.write(
                        data = result.value,
                        appVersion = appVersion,
                        exportTime = Instant.now(),
                        zoneId = zoneId,
                        includeBirthDate = includeBirthDate,
                        includeSex = includeSex
                    )
                    try {
                        val stream = openOutputStream(uri)
                        if (stream != null) {
                            stream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                            _uiState.value = _uiState.value.copy(
                                infoMessage = UiText.Res(R.string.history_msg_export_fhir_done)
                            )
                        } else {
                            _uiState.value = _uiState.value.copy(
                                errorMessage = UiText.Res(R.string.history_err_export, "Cannot open destination file")
                            )
                        }
                    } catch (e: IOException) {
                        _uiState.value = _uiState.value.copy(
                            errorMessage = UiText.Res(R.string.history_err_export, e.message ?: "Failed to write file")
                        )
                    }
                }
                is DomainResult.Failure -> {
                    _uiState.value = _uiState.value.copy(
                        errorMessage = UiText.Res(R.string.history_err_export, result.error.detail())
                    )
                }
            }
        }
    }

    fun previewFhirImport(
        uri: Uri,
        openInputStream: (Uri) -> InputStream?,
        getFileSize: (Uri) -> Long?
    ) {
        val profile = _uiState.value.activeProfile ?: return
        viewModelScope.launch {
            val declaredSize = withContext(Dispatchers.IO) { getFileSize(uri) }
            if (declaredSize != null && declaredSize > FhirConstants.MAX_IMPORT_BYTES) {
                _uiState.value = _uiState.value.copy(
                    errorMessage = UiText.Res(R.string.history_import_fhir_err_too_large)
                )
                return@launch
            }

            val jsonText = withContext(Dispatchers.IO) {
                try {
                    openInputStream(uri)?.use { stream ->
                        readBoundedUtf8(stream, FhirConstants.MAX_IMPORT_BYTES)
                    }
                } catch (_: IOException) {
                    null
                }
            }

            if (jsonText == null) {
                _uiState.value = _uiState.value.copy(
                    errorMessage = UiText.Res(R.string.history_import_fhir_err_unreadable)
                )
                return@launch
            }
            if (jsonText === TOO_LARGE_SENTINEL) {
                _uiState.value = _uiState.value.copy(
                    errorMessage = UiText.Res(R.string.history_import_fhir_err_too_large)
                )
                return@launch
            }

            when (val result = dispatcher.query(PreviewFhirImportQuery(profile.id, jsonText))) {
                is DomainResult.Success -> when (val outcome = result.value) {
                    is FhirImportPreviewOutcome.Ready -> {
                        _uiState.value = _uiState.value.copy(fhirImportPlan = outcome.plan)
                    }
                    is FhirImportPreviewOutcome.Failure -> {
                        _uiState.value = _uiState.value.copy(errorMessage = outcome.error.toUiText())
                    }
                }
                is DomainResult.Failure -> {
                    _uiState.value = _uiState.value.copy(
                        errorMessage = UiText.Res(R.string.history_import_fhir_err_unreadable)
                    )
                }
            }
        }
    }

    fun confirmFhirImport() {
        val profile = _uiState.value.activeProfile ?: return
        val plan = _uiState.value.fhirImportPlan ?: return
        _uiState.value = _uiState.value.copy(fhirImportPlan = null)
        viewModelScope.launch {
            when (val result = dispatcher.dispatch(ApplyFhirImportCommand(profile.id, plan))) {
                is DomainResult.Success -> {
                    val res = result.value
                    _uiState.value = _uiState.value.copy(
                        infoMessage = UiText.Plural(
                            R.plurals.history_import_fhir_result,
                            res.added,
                            res.added,
                            res.skipped
                        )
                    )
                    loadHistory()
                }
                is DomainResult.Failure -> {
                    _uiState.value = _uiState.value.copy(
                        errorMessage = UiText.Res(R.string.history_import_fhir_err_unreadable)
                    )
                }
            }
        }
    }

    fun dismissFhirImportPreview() {
        _uiState.value = _uiState.value.copy(fhirImportPlan = null)
    }

    private fun readBoundedUtf8(stream: InputStream, maxBytes: Long): String {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return TOO_LARGE_SENTINEL
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun FhirImportError.toUiText(): UiText = when (this) {
        FhirImportError.NO_READINGS_FOUND -> UiText.Res(R.string.history_import_fhir_err_no_readings)
        FhirImportError.CANNOT_BE_READ -> UiText.Res(R.string.history_import_fhir_err_unreadable)
        FhirImportError.TOO_LARGE -> UiText.Res(R.string.history_import_fhir_err_too_large)
        FhirImportError.TOO_MANY_ENTRIES -> UiText.Res(R.string.history_import_fhir_err_too_many)
        FhirImportError.UNKNOWN_OWN_VERSION -> UiText.Res(R.string.history_import_fhir_err_unknown_version)
    }

    companion object {
        private val TOO_LARGE_SENTINEL = String()
    }

    fun importCsv(metricType: String, csvContent: String) {
        val profile = _uiState.value.activeProfile ?: return
        val kind = entryKindFromKey(metricType)
        viewModelScope.launch {
            if (kind == null) {
                _uiState.value = _uiState.value.copy(errorMessage = UiText.Res(R.string.history_err_import, metricType))
                return@launch
            }
            val libra = isLibraKey(metricType)
            when (val result = dispatcher.dispatch(ImportCsvCommand(profile.id, kind, csvContent, libra))) {
                is DomainResult.Success -> {
                    val imported = result.value
                    _uiState.value = _uiState.value.copy(
                        importResult = imported,
                        infoMessage = UiText.Res(
                            R.string.history_msg_import_done, imported.importedCount, imported.skippedRows.size
                        )
                    )
                    loadHistory()
                }
                is DomainResult.Failure -> {
                    val message = if (libra) {
                        UiText.Res(R.string.history_err_import_libra, result.error.text(R.string.history_err_unknown))
                    } else {
                        UiText.Res(R.string.history_err_import, result.error.detail())
                    }
                    _uiState.value = _uiState.value.copy(errorMessage = message)
                }
            }
        }
    }

    fun startEdit(entry: DialogEntryRef) {
        _uiState.value = _uiState.value.copy(editing = entry, editError = null)
    }

    fun cancelEdit() {
        _uiState.value = _uiState.value.copy(editing = null, editError = null)
    }

    fun requestDelete(entry: EntryRef) {
        _uiState.value = _uiState.value.copy(pendingDelete = entry)
    }

    fun cancelDelete() {
        _uiState.value = _uiState.value.copy(pendingDelete = null)
    }

    fun confirmDelete() {
        val target = _uiState.value.pendingDelete ?: return
        viewModelScope.launch {
            when (val result = dispatcher.dispatch(DeleteEntryCommand(target.kind(), target.id))) {
                is DomainResult.Success -> {
                    _uiState.value = _uiState.value.copy(pendingDelete = null, errorMessage = null)
                    loadHistory()
                }
                is DomainResult.Failure -> {
                    val error = result.error
                    val message = if (error is DomainError.Storage) {
                        UiText.Res(R.string.history_err_delete, error.detail())
                    } else {
                        error.toUiText()
                    }
                    _uiState.value = _uiState.value.copy(pendingDelete = null, errorMessage = message)
                    // The entry may be gone already: reload the list, but keep the message.
                    if (error is DomainError.NotFound) loadHistory(clearError = false)
                }
            }
        }
    }

    fun updateWeight(entry: WeightEntry, weightKg: BigDecimal, timestamp: Instant, comment: String?) =
        runUpdate { dispatcher.dispatch(UpdateWeightCommand(entry.id, entry.profileId, weightKg, timestamp, comment)) }

    /** [pulse] is the pulse after the edit; left out, the entry keeps the pulse it has (null clears it). */
    fun updateBloodPressure(
        entry: BloodPressureEntry,
        systolic: Int,
        diastolic: Int,
        timestamp: Instant,
        comment: String?,
        pulse: Int? = entry.reading.pulse
    ) =
        runUpdate {
            dispatcher.dispatch(
                UpdateBloodPressureCommand(entry.id, entry.profileId, systolic, diastolic, timestamp, pulse = pulse, comment = comment)
            )
        }

    fun updateGlucose(entry: GlucoseEntry, context: GlucoseContext, valueInMmolL: BigDecimal, timestamp: Instant, comment: String?) =
        runUpdate {
            dispatcher.dispatch(UpdateGlucoseCommand(entry.id, entry.profileId, context, valueInMmolL, timestamp, comment))
        }

    fun updateWaistCircumference(entry: WaistCircumferenceEntry, waistCm: Double, timestamp: Instant, comment: String?) =
        runUpdate {
            dispatcher.dispatch(UpdateWaistCircumferenceCommand(entry.id, entry.profileId, waistCm, timestamp, comment))
        }

    fun updateOxygenSaturation(
        entry: OxygenSaturationEntry,
        percent: Int,
        pulse: Int?,
        context: OxygenContext?,
        site: OxygenSite?,
        oxygenGiven: Boolean,
        timestamp: Instant,
        comment: String?
    ) = runUpdate {
        dispatcher.dispatch(
            UpdateOxygenSaturationCommand(
                entry.id, entry.profileId, percent, pulse, context, site, oxygenGiven, timestamp, comment
            )
        )
    }

    fun updateActivity(session: ActivitySession, durationSeconds: Long, distanceInMeters: Double, comment: String?) =
        runUpdate {
            dispatcher.dispatch(
                UpdateActivityCommand(
                    session.id,
                    session.profileId,
                    session.startTime,
                    session.startTime.plusSeconds(durationSeconds),
                    distanceInMeters,
                    comment
                )
            )
        }

    /** Ends an ongoing migraine now; the form's end field is the way to give another time. */
    fun endMigraine(entry: MigraineEntry) {
        viewModelScope.launch {
            when (val result = dispatcher.dispatch(EndMigraineCommand(entry.id))) {
                is DomainResult.Success -> loadHistory()
                is DomainResult.Failure -> _uiState.value =
                    _uiState.value.copy(errorMessage = result.error.text(R.string.history_err_update_failed))
            }
        }
    }

    /** Runs an update; on success closes the edit dialog and reloads so list and charts refresh. */
    private fun runUpdate(block: suspend () -> DomainResult<*>) {
        viewModelScope.launch {
            when (val result = block()) {
                is DomainResult.Success -> {
                    _uiState.value = _uiState.value.copy(editing = null, editError = null)
                    loadHistory()
                }
                is DomainResult.Failure -> _uiState.value =
                    _uiState.value.copy(editError = result.error.text(R.string.history_err_update_failed))
            }
        }
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(
            exportedCsvContent = null,
            importResult = null,
            errorMessage = null,
            infoMessage = null
        )
    }
}

private fun EntryRef.kind(): EntryKind = when (this) {
    is EntryRef.Weight -> EntryKind.WEIGHT
    is EntryRef.BloodPressure -> EntryKind.BLOOD_PRESSURE
    is EntryRef.Glucose -> EntryKind.GLUCOSE
    is EntryRef.Activity -> EntryKind.ACTIVITY
    is EntryRef.WaistCircumference -> EntryKind.WAIST_CIRCUMFERENCE
    is EntryRef.OxygenSaturation -> EntryKind.OXYGEN_SATURATION
    is EntryRef.Fluid -> EntryKind.FLUID_INTAKE
    is EntryRef.Migraine -> EntryKind.MIGRAINE
}

/** A storage failure keeps the exception's own message, else the screen's fallback; other errors have their own text. */
private fun DomainError.text(@StringRes fallback: Int): UiText =
    if (this is DomainError.Storage) cause?.toUiText(fallback) ?: UiText.Res(fallback) else toUiText()

private fun DomainError.detail(): String = (this as? DomainError.Storage)?.cause?.message.orEmpty()
