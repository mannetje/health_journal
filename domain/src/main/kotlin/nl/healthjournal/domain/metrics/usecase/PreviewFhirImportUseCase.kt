package nl.healthjournal.domain.metrics.usecase

import nl.healthjournal.domain.metrics.model.BloodPressureEntry
import nl.healthjournal.domain.metrics.model.FhirImportError
import nl.healthjournal.domain.metrics.model.FhirImportParseResult
import nl.healthjournal.domain.metrics.model.FhirImportPlan
import nl.healthjournal.domain.metrics.model.FhirImportPreview
import nl.healthjournal.domain.metrics.model.FhirImportPreviewOutcome
import nl.healthjournal.domain.metrics.model.FhirMetricCounts
import nl.healthjournal.domain.metrics.model.NhgBloodPressureCategory
import nl.healthjournal.domain.metrics.model.WeightEntry
import nl.healthjournal.domain.metrics.port.FhirBundleParserPort
import nl.healthjournal.domain.metrics.port.FhirImportPort
import nl.healthjournal.domain.shared.model.MeasurementId
import nl.healthjournal.domain.shared.model.ProfileId
import java.time.temporal.ChronoUnit

/**
 * Parses a FHIR-based JSON Bundle and computes a non-destructive merge preview against existing entries.
 */
class PreviewFhirImportUseCase(
    private val parser: FhirBundleParserPort,
    private val importPort: FhirImportPort
) {
    suspend operator fun invoke(profileId: ProfileId, jsonText: String): FhirImportPreviewOutcome {
        val bundle = when (val parsed = parser.parse(jsonText)) {
            is FhirImportParseResult.Failure -> return FhirImportPreviewOutcome.Failure(parsed.error)
            is FhirImportParseResult.Success -> parsed.bundle
        }

        if (bundle.weights.isEmpty() && bundle.bloodPressures.isEmpty()) {
            return FhirImportPreviewOutcome.Failure(FhirImportError.NO_READINGS_FOUND)
        }

        val existingWeights = importPort.getExistingWeights(profileId)
        val existingBps = importPort.getExistingBloodPressures(profileId)

        val seenWeightIds = existingWeights.mapTo(HashSet()) { it.id }
        val newWeights = mutableListOf<WeightEntry>()
        var existingWeightCount = 0

        for (candidate in bundle.weights) {
            val isDuplicate = if (candidate.entryId != null) {
                !seenWeightIds.add(candidate.entryId)
            } else {
                val candidateMinute = candidate.timestamp.truncatedTo(ChronoUnit.MINUTES)
                val matchesExisting = existingWeights.any {
                    it.timestamp.truncatedTo(ChronoUnit.MINUTES) == candidateMinute &&
                        it.weight.value.compareTo(candidate.weight.value) == 0
                }
                val matchesBatch = newWeights.any {
                    it.timestamp.truncatedTo(ChronoUnit.MINUTES) == candidateMinute &&
                        it.weight.value.compareTo(candidate.weight.value) == 0
                }
                matchesExisting || matchesBatch
            }

            if (isDuplicate) {
                existingWeightCount++
            } else {
                newWeights += WeightEntry(
                    id = candidate.entryId ?: MeasurementId.generate(),
                    profileId = profileId,
                    timestamp = candidate.timestamp,
                    weight = candidate.weight,
                    comment = candidate.comment
                )
            }
        }

        val seenBpIds = existingBps.mapTo(HashSet()) { it.id }
        val newBps = mutableListOf<BloodPressureEntry>()
        var existingBpCount = 0
        var newPulseCount = 0
        var existingPulseCount = 0

        for (candidate in bundle.bloodPressures) {
            val isDuplicate = if (candidate.entryId != null) {
                !seenBpIds.add(candidate.entryId)
            } else {
                val candidateMinute = candidate.timestamp.truncatedTo(ChronoUnit.MINUTES)
                val matchesExisting = existingBps.any {
                    it.timestamp.truncatedTo(ChronoUnit.MINUTES) == candidateMinute &&
                        it.reading == candidate.reading
                }
                val matchesBatch = newBps.any {
                    it.timestamp.truncatedTo(ChronoUnit.MINUTES) == candidateMinute &&
                        it.reading == candidate.reading
                }
                matchesExisting || matchesBatch
            }

            if (isDuplicate) {
                existingBpCount++
                if (candidate.reading.pulse != null) existingPulseCount++
            } else {
                newBps += BloodPressureEntry(
                    id = candidate.entryId ?: MeasurementId.generate(),
                    profileId = profileId,
                    timestamp = candidate.timestamp,
                    reading = candidate.reading,
                    category = NhgBloodPressureCategory.classify(candidate.reading),
                    comment = candidate.comment
                )
                if (candidate.reading.pulse != null) newPulseCount++
            }
        }

        val preview = FhirImportPreview(
            weight = FhirMetricCounts(newWeights.size, existingWeightCount, bundle.skippedWeights),
            bloodPressure = FhirMetricCounts(newBps.size, existingBpCount, bundle.skippedBloodPressures),
            pulse = FhirMetricCounts(newPulseCount, existingPulseCount, bundle.skippedPulses),
            skippedOther = bundle.skippedOther,
            skipReasons = bundle.skipReasons
        )

        val totalSkipped = existingWeightCount +
            existingBpCount +
            bundle.skippedWeights +
            bundle.skippedBloodPressures +
            bundle.skippedPulses +
            bundle.skippedOther

        return FhirImportPreviewOutcome.Ready(
            FhirImportPlan(
                preview = preview,
                newWeights = newWeights,
                newBloodPressures = newBps,
                totalSkipped = totalSkipped
            )
        )
    }
}
