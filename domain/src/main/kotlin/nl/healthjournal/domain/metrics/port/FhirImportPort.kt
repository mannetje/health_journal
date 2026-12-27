package nl.healthjournal.domain.metrics.port

import nl.healthjournal.domain.metrics.model.BloodPressureEntry
import nl.healthjournal.domain.metrics.model.FhirImportParseResult
import nl.healthjournal.domain.metrics.model.WeightEntry
import nl.healthjournal.domain.shared.model.ProfileId

/**
 * Pure parser port for reading a FHIR-based JSON Bundle into validated domain candidates.
 */
interface FhirBundleParserPort {
    fun parse(jsonText: String): FhirImportParseResult
}

/**
 * Port for querying existing entries and persisting imported entries in a single transaction.
 */
interface FhirImportPort {
    suspend fun getExistingWeights(profileId: ProfileId): List<WeightEntry>
    suspend fun getExistingBloodPressures(profileId: ProfileId): List<BloodPressureEntry>
    suspend fun importEntries(
        profileId: ProfileId,
        weights: List<WeightEntry>,
        bloodPressures: List<BloodPressureEntry>
    )
}
