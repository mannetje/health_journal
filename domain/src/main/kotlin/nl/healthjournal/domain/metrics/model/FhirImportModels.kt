package nl.healthjournal.domain.metrics.model

import nl.healthjournal.domain.shared.model.EntryComment
import nl.healthjournal.domain.shared.model.MeasurementId
import nl.healthjournal.domain.shared.model.WeightKg
import java.time.Instant

enum class FhirImportSkipReason {
    UNKNOWN_UNIT,
    VALUE_OUT_OF_RANGE,
    UNUSABLE_OBSERVATION,
    PULSE_WITHOUT_BLOOD_PRESSURE,
    MISSING_INFORMATION
}

data class ParsedFhirWeight(
    val entryId: MeasurementId?,
    val timestamp: Instant,
    val weight: WeightKg,
    val comment: EntryComment? = null
)

data class ParsedFhirBloodPressure(
    val entryId: MeasurementId?,
    val pulseEntryId: MeasurementId? = null,
    val timestamp: Instant,
    val reading: BloodPressureReading,
    val comment: EntryComment? = null
)

data class ParsedFhirBundle(
    val isOwnFile: Boolean,
    val weights: List<ParsedFhirWeight>,
    val bloodPressures: List<ParsedFhirBloodPressure>,
    val skippedWeights: Int = 0,
    val skippedBloodPressures: Int = 0,
    val skippedPulses: Int = 0,
    val skippedOther: Int = 0,
    val skipReasons: Map<FhirImportSkipReason, Int> = emptyMap()
)

enum class FhirImportError {
    NO_READINGS_FOUND,
    CANNOT_BE_READ,
    TOO_LARGE,
    TOO_MANY_ENTRIES,
    UNKNOWN_OWN_VERSION
}

sealed interface FhirImportParseResult {
    data class Success(val bundle: ParsedFhirBundle) : FhirImportParseResult
    data class Failure(val error: FhirImportError) : FhirImportParseResult
}

data class FhirMetricCounts(
    val newCount: Int,
    val existingCount: Int,
    val skippedCount: Int
)

data class FhirImportPreview(
    val weight: FhirMetricCounts,
    val bloodPressure: FhirMetricCounts,
    val pulse: FhirMetricCounts,
    val skippedOther: Int,
    val skipReasons: Map<FhirImportSkipReason, Int>
) {
    val totalNew: Int get() = weight.newCount + bloodPressure.newCount
}

data class FhirImportPlan(
    val preview: FhirImportPreview,
    val newWeights: List<WeightEntry>,
    val newBloodPressures: List<BloodPressureEntry>,
    val totalSkipped: Int
)

sealed interface FhirImportPreviewOutcome {
    data class Ready(val plan: FhirImportPlan) : FhirImportPreviewOutcome
    data class Failure(val error: FhirImportError) : FhirImportPreviewOutcome
}

data class FhirImportResult(
    val added: Int,
    val skipped: Int
)
