package nl.healthjournal.domain.metrics.usecase

import nl.healthjournal.domain.metrics.model.FhirImportPlan
import nl.healthjournal.domain.metrics.model.FhirImportResult
import nl.healthjournal.domain.metrics.port.FhirImportPort
import nl.healthjournal.domain.shared.model.ProfileId

/**
 * Persists a previewed FHIR-based import plan in a single transaction.
 */
class ApplyFhirImportUseCase(
    private val importPort: FhirImportPort
) {
    suspend operator fun invoke(profileId: ProfileId, plan: FhirImportPlan): FhirImportResult {
        if (plan.newWeights.isNotEmpty() || plan.newBloodPressures.isNotEmpty()) {
            importPort.importEntries(profileId, plan.newWeights, plan.newBloodPressures)
        }
        return FhirImportResult(
            added = plan.newWeights.size + plan.newBloodPressures.size,
            skipped = plan.totalSkipped
        )
    }
}
