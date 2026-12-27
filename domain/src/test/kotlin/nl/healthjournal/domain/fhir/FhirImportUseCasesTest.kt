package nl.healthjournal.domain.fhir

import kotlinx.coroutines.test.runTest
import nl.healthjournal.domain.metrics.model.BloodPressureEntry
import nl.healthjournal.domain.metrics.model.BloodPressureReading
import nl.healthjournal.domain.metrics.model.FhirImportError
import nl.healthjournal.domain.metrics.model.FhirImportParseResult
import nl.healthjournal.domain.metrics.model.FhirImportPreviewOutcome
import nl.healthjournal.domain.metrics.model.FhirImportSkipReason
import nl.healthjournal.domain.metrics.model.NhgBloodPressureCategory
import nl.healthjournal.domain.metrics.model.ParsedFhirBloodPressure
import nl.healthjournal.domain.metrics.model.ParsedFhirBundle
import nl.healthjournal.domain.metrics.model.ParsedFhirWeight
import nl.healthjournal.domain.metrics.model.WeightEntry
import nl.healthjournal.domain.metrics.port.FhirBundleParserPort
import nl.healthjournal.domain.metrics.port.FhirImportPort
import nl.healthjournal.domain.metrics.usecase.ApplyFhirImportUseCase
import nl.healthjournal.domain.metrics.usecase.PreviewFhirImportUseCase
import nl.healthjournal.domain.shared.model.MeasurementId
import nl.healthjournal.domain.shared.model.ProfileId
import nl.healthjournal.domain.shared.model.WeightKg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant

class FhirImportUseCasesTest {

    private val profileId = ProfileId.generate()
    private val t1 = Instant.parse("2026-11-10T08:30:12Z")
    private val t1SameMinute = Instant.parse("2026-11-10T08:30:45Z")
    private val t2 = Instant.parse("2026-11-11T09:00:00Z")

    private class FakeFhirImportPort(
        private val existingWeights: MutableList<WeightEntry> = mutableListOf(),
        private val existingBps: MutableList<BloodPressureEntry> = mutableListOf()
    ) : FhirImportPort {
        var importCalls = 0

        override suspend fun getExistingWeights(profileId: ProfileId): List<WeightEntry> =
            existingWeights.filter { it.profileId == profileId }

        override suspend fun getExistingBloodPressures(profileId: ProfileId): List<BloodPressureEntry> =
            existingBps.filter { it.profileId == profileId }

        override suspend fun importEntries(
            profileId: ProfileId,
            weights: List<WeightEntry>,
            bloodPressures: List<BloodPressureEntry>
        ) {
            importCalls++
            existingWeights += weights
            existingBps += bloodPressures
        }
    }

    @Test
    fun `own file skips matching entryId even when value differs`() = runTest {
        val existingId = MeasurementId.generate()
        val newId = MeasurementId.generate()
        val port = FakeFhirImportPort(
            existingWeights = mutableListOf(
                WeightEntry(existingId, profileId, t1, WeightKg(BigDecimal("70.0")))
            )
        )
        val parser = object : FhirBundleParserPort {
            override fun parse(jsonText: String): FhirImportParseResult = FhirImportParseResult.Success(
                ParsedFhirBundle(
                    isOwnFile = true,
                    weights = listOf(
                        ParsedFhirWeight(existingId, t1, WeightKg(BigDecimal("72.5"))),
                        ParsedFhirWeight(newId, t2, WeightKg(BigDecimal("71.0")))
                    ),
                    bloodPressures = emptyList()
                )
            )
        }

        val previewOutcome = PreviewFhirImportUseCase(parser, port)(profileId, "{}")
        assertTrue(previewOutcome is FhirImportPreviewOutcome.Ready)
        val plan = (previewOutcome as FhirImportPreviewOutcome.Ready).plan

        assertEquals(1, plan.preview.weight.newCount)
        assertEquals(1, plan.preview.weight.existingCount)
        assertEquals(0, plan.preview.weight.skippedCount)

        val result = ApplyFhirImportUseCase(port)(profileId, plan)
        assertEquals(1, result.added)
        assertEquals(1, result.skipped)
        assertEquals(1, port.importCalls)
        // Existing entry kept as 70.0
        val kept = port.getExistingWeights(profileId).first { it.id == existingId }
        assertEquals(BigDecimal("70.0"), kept.weight.value)
    }

    @Test
    fun `foreign file matches by minute and value, adds different value at same time, deduplicates batch`() = runTest {
        val existingReading = BloodPressureReading(120, 80, 65)
        val port = FakeFhirImportPort(
            existingWeights = mutableListOf(
                WeightEntry(MeasurementId.generate(), profileId, t1, WeightKg(BigDecimal("75.0")))
            ),
            existingBps = mutableListOf(
                BloodPressureEntry(MeasurementId.generate(), profileId, t1, existingReading, NhgBloodPressureCategory.NORMAL)
            )
        )
        val parser = object : FhirBundleParserPort {
            override fun parse(jsonText: String): FhirImportParseResult = FhirImportParseResult.Success(
                ParsedFhirBundle(
                    isOwnFile = false,
                    weights = listOf(
                        // Same minute, same value -> existing
                        ParsedFhirWeight(null, t1SameMinute, WeightKg(BigDecimal("75.00"))),
                        // Same minute, different value -> new
                        ParsedFhirWeight(null, t1SameMinute, WeightKg(BigDecimal("75.5"))),
                        // Duplicate of previous in same batch -> existing/duplicate
                        ParsedFhirWeight(null, t1, WeightKg(BigDecimal("75.5")))
                    ),
                    bloodPressures = listOf(
                        ParsedFhirBloodPressure(null, null, t1SameMinute, BloodPressureReading(120, 80, 65)),
                        ParsedFhirBloodPressure(null, null, t2, BloodPressureReading(130, 85, 70))
                    ),
                    skippedPulses = 1,
                    skipReasons = mapOf(FhirImportSkipReason.PULSE_WITHOUT_BLOOD_PRESSURE to 1)
                )
            )
        }

        val outcome = PreviewFhirImportUseCase(parser, port)(profileId, "{}") as FhirImportPreviewOutcome.Ready
        val preview = outcome.plan.preview
        assertEquals(1, preview.weight.newCount)
        assertEquals(2, preview.weight.existingCount)
        assertEquals(1, preview.bloodPressure.newCount)
        assertEquals(1, preview.bloodPressure.existingCount)
        assertEquals(1, preview.pulse.newCount)
        assertEquals(1, preview.pulse.existingCount)
        assertEquals(1, preview.pulse.skippedCount)

        val result = ApplyFhirImportUseCase(port)(profileId, outcome.plan)
        assertEquals(2, result.added)
        assertEquals(4, result.skipped)
    }

    @Test
    fun `bundle with zero usable readings returns NO_READINGS_FOUND`() = runTest {
        val port = FakeFhirImportPort()
        val parser = object : FhirBundleParserPort {
            override fun parse(jsonText: String): FhirImportParseResult = FhirImportParseResult.Success(
                ParsedFhirBundle(isOwnFile = false, weights = emptyList(), bloodPressures = emptyList(), skippedOther = 2)
            )
        }

        val outcome = PreviewFhirImportUseCase(parser, port)(profileId, "{}")
        assertEquals(FhirImportPreviewOutcome.Failure(FhirImportError.NO_READINGS_FOUND), outcome)
    }
}
