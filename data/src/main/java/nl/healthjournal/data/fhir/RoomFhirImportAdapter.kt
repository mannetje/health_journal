package nl.healthjournal.data.fhir

import androidx.room.withTransaction
import nl.healthjournal.data.local.HealthJournalDatabase
import nl.healthjournal.domain.metrics.model.BloodPressureEntry
import nl.healthjournal.domain.metrics.model.WeightEntry
import nl.healthjournal.domain.metrics.port.BloodPressureRepositoryPort
import nl.healthjournal.domain.metrics.port.FhirImportPort
import nl.healthjournal.domain.metrics.port.WeightRepositoryPort
import nl.healthjournal.domain.shared.model.ProfileId

/**
 * Room-backed implementation of [FhirImportPort] that executes all inserts in a single transaction.
 */
class RoomFhirImportAdapter(
    private val db: HealthJournalDatabase,
    private val weightRepository: WeightRepositoryPort,
    private val bloodPressureRepository: BloodPressureRepositoryPort
) : FhirImportPort {

    override suspend fun getExistingWeights(profileId: ProfileId): List<WeightEntry> =
        weightRepository.getWeightHistory(profileId)

    override suspend fun getExistingBloodPressures(profileId: ProfileId): List<BloodPressureEntry> =
        bloodPressureRepository.getBloodPressureHistory(profileId)

    override suspend fun importEntries(
        profileId: ProfileId,
        weights: List<WeightEntry>,
        bloodPressures: List<BloodPressureEntry>
    ) {
        db.withTransaction {
            for (weight in weights) {
                weightRepository.saveWeight(weight)
            }
            for (bp in bloodPressures) {
                bloodPressureRepository.saveBloodPressure(bp)
            }
        }
    }
}
