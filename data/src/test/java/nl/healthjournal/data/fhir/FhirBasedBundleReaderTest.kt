package nl.healthjournal.data.fhir

import kotlinx.coroutines.test.runTest
import nl.healthjournal.domain.metrics.model.BloodPressureEntry
import nl.healthjournal.domain.metrics.model.BloodPressureReading
import nl.healthjournal.domain.metrics.model.FhirConstants
import nl.healthjournal.domain.metrics.model.FhirExportData
import nl.healthjournal.domain.metrics.model.FhirImportError
import nl.healthjournal.domain.metrics.model.FhirImportParseResult
import nl.healthjournal.domain.metrics.model.FhirImportPreviewOutcome
import nl.healthjournal.domain.metrics.model.FhirImportSkipReason
import nl.healthjournal.domain.metrics.model.WeightEntry
import nl.healthjournal.domain.metrics.port.FhirImportPort
import nl.healthjournal.domain.metrics.usecase.ApplyFhirImportUseCase
import nl.healthjournal.domain.metrics.usecase.PreviewFhirImportUseCase
import nl.healthjournal.domain.profile.model.Profile
import nl.healthjournal.domain.profile.model.Sex
import nl.healthjournal.domain.shared.model.EntryComment
import nl.healthjournal.domain.shared.model.MeasurementId
import nl.healthjournal.domain.shared.model.ProfileId
import nl.healthjournal.domain.shared.model.WeightKg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FhirBasedBundleReaderTest {

    private val profileId = ProfileId.generate()
    private val t1 = Instant.parse("2026-11-10T08:30:00Z")
    private val t2 = Instant.parse("2026-11-15T09:00:00Z")
    private val exportTime = Instant.parse("2026-11-27T16:00:00Z")
    private val zoneAmsterdam = ZoneId.of("Europe/Amsterdam")

    private val profile = Profile.create(
        name = "Secret Patient Name",
        dateOfBirth = LocalDate.of(1990, 1, 15),
        sex = Sex.FEMALE,
        id = profileId
    )

    private val weightEntry = WeightEntry(
        id = MeasurementId.generate(),
        profileId = profileId,
        timestamp = t1,
        weight = WeightKg(BigDecimal("68.5")),
        comment = EntryComment("Morning weight")
    )

    private val bpEntry = BloodPressureEntry(
        id = MeasurementId.generate(),
        profileId = profileId,
        timestamp = t2,
        reading = BloodPressureReading(systolic = 125, diastolic = 82, pulse = 65),
        category = nl.healthjournal.domain.metrics.model.NhgBloodPressureCategory.NORMAL,
        comment = EntryComment("Rested 5 min")
    )

    private class InMemoryFhirImportPort : FhirImportPort {
        val weights = mutableListOf<WeightEntry>()
        val bps = mutableListOf<BloodPressureEntry>()

        override suspend fun getExistingWeights(profileId: ProfileId): List<WeightEntry> =
            weights.filter { it.profileId == profileId }

        override suspend fun getExistingBloodPressures(profileId: ProfileId): List<BloodPressureEntry> =
            bps.filter { it.profileId == profileId }

        override suspend fun importEntries(
            profileId: ProfileId,
            weights: List<WeightEntry>,
            bloodPressures: List<BloodPressureEntry>
        ) {
            this.weights += weights
            this.bps += bloodPressures
        }
    }

    @Test
    fun `round trip export and import restores equal entries and second import adds nothing`() = runTest {
        val json = FhirBasedBundleWriter.write(
            data = FhirExportData(profile, listOf(weightEntry), listOf(bpEntry)),
            appVersion = "1.7.7",
            exportTime = exportTime,
            zoneId = zoneAmsterdam,
            includeBirthDate = true,
            includeSex = true
        )

        val port = InMemoryFhirImportPort()
        val preview1 = PreviewFhirImportUseCase(FhirBasedBundleReader, port)(profileId, json) as FhirImportPreviewOutcome.Ready
        assertEquals(1, preview1.plan.preview.weight.newCount)
        assertEquals(1, preview1.plan.preview.bloodPressure.newCount)
        assertEquals(1, preview1.plan.preview.pulse.newCount)

        val result1 = ApplyFhirImportUseCase(port)(profileId, preview1.plan)
        assertEquals(2, result1.added)
        assertEquals(0, result1.skipped)
        assertEquals(1, port.weights.size)
        assertEquals(weightEntry.id, port.weights.first().id)
        assertEquals(0, weightEntry.weight.value.compareTo(port.weights.first().weight.value))
        assertEquals(weightEntry.comment, port.weights.first().comment)
        assertEquals(1, port.bps.size)
        assertEquals(bpEntry.id, port.bps.first().id)
        assertEquals(bpEntry.reading, port.bps.first().reading)

        // Second import adds nothing
        val preview2 = PreviewFhirImportUseCase(FhirBasedBundleReader, port)(profileId, json) as FhirImportPreviewOutcome.Ready
        assertEquals(0, preview2.plan.preview.totalNew)
        assertEquals(1, preview2.plan.preview.weight.existingCount)
        assertEquals(1, preview2.plan.preview.bloodPressure.existingCount)
        val result2 = ApplyFhirImportUseCase(port)(profileId, preview2.plan)
        assertEquals(0, result2.added)
        assertEquals(2, result2.skipped)
    }

    @Test
    fun `foreign file is read, converts grams to kg, skips bad units and unpaired pulse, and matches on time and value`() = runTest {
        val foreignJson = """
            {
              "resourceType": "Bundle",
              "type": "collection",
              "entry": [
                {
                  "resource": {
                    "resourceType": "Patient",
                    "name": [{"text": "Should Be Ignored"}],
                    "identifier": [{"system": "http://fhir.nl/fhir/NamingSystem/bsn", "value": "999999999"}]
                  }
                },
                {
                  "resource": {
                    "resourceType": "Observation",
                    "status": "final",
                    "category": [{"coding": [{"code": "vital-signs"}]}],
                    "code": {"coding": [{"system": "http://loinc.org", "code": "29463-7"}]},
                    "effectiveDateTime": "2026-11-10T09:30:00+01:00",
                    "valueQuantity": {"value": 68500, "code": "g"}
                  }
                },
                {
                  "resource": {
                    "resourceType": "Observation",
                    "status": "final",
                    "category": [{"coding": [{"code": "vital-signs"}]}],
                    "code": {"coding": [{"system": "http://loinc.org", "code": "29463-7"}]},
                    "effectiveDateTime": "2026-11-11T09:30:00+01:00",
                    "valueQuantity": {"value": 150, "code": "[lb_av]"}
                  }
                },
                {
                  "resource": {
                    "resourceType": "Observation",
                    "status": "final",
                    "category": [{"coding": [{"code": "vital-signs"}]}],
                    "code": {"coding": [{"system": "http://loinc.org", "code": "8867-4"}]},
                    "effectiveDateTime": "2026-11-12T10:00:00+01:00",
                    "valueQuantity": {"value": 72, "code": "/min"}
                  }
                }
              ]
            }
        """.trimIndent()

        val port = InMemoryFhirImportPort()
        val preview1 = PreviewFhirImportUseCase(FhirBasedBundleReader, port)(profileId, foreignJson) as FhirImportPreviewOutcome.Ready
        assertEquals(1, preview1.plan.preview.weight.newCount)
        assertEquals(1, preview1.plan.preview.weight.skippedCount)
        assertEquals(1, preview1.plan.preview.pulse.skippedCount)
        assertEquals(1, preview1.plan.preview.skipReasons[FhirImportSkipReason.UNKNOWN_UNIT])
        assertEquals(1, preview1.plan.preview.skipReasons[FhirImportSkipReason.PULSE_WITHOUT_BLOOD_PRESSURE])

        val result1 = ApplyFhirImportUseCase(port)(profileId, preview1.plan)
        assertEquals(1, result1.added)
        assertEquals(0, BigDecimal("68.5").compareTo(port.weights.first().weight.value))

        // Importing same foreign file twice adds nothing
        val preview2 = PreviewFhirImportUseCase(FhirBasedBundleReader, port)(profileId, foreignJson) as FhirImportPreviewOutcome.Ready
        assertEquals(0, preview2.plan.preview.weight.newCount)
        assertEquals(1, preview2.plan.preview.weight.existingCount)

        // Same time, different value is added
        val differentValueJson = foreignJson.replace("68500", "69000")
        val preview3 = PreviewFhirImportUseCase(FhirBasedBundleReader, port)(profileId, differentValueJson) as FhirImportPreviewOutcome.Ready
        assertEquals(1, preview3.plan.preview.weight.newCount)
    }

    @Test
    fun `refuses unknown own version, oversized file, non-bundle, and empty readings`() {
        val unknownVersionJson = """
            {
              "resourceType": "Bundle",
              "meta": {"source": "${FhirConstants.SOURCE_APP_PREFIX}1.7.7:${FhirConstants.PACKAGE_NAME}:9.9.9"},
              "entry": []
            }
        """.trimIndent()
        assertEquals(
            FhirImportParseResult.Failure(FhirImportError.UNKNOWN_OWN_VERSION),
            FhirBasedBundleReader.parse(unknownVersionJson)
        )

        val notBundle = """{"resourceType": "Patient"}"""
        assertEquals(
            FhirImportParseResult.Failure(FhirImportError.NO_READINGS_FOUND),
            FhirBasedBundleReader.parse(notBundle)
        )

        val oversized = " ".repeat(FhirConstants.MAX_IMPORT_BYTES.toInt() + 1)
        assertEquals(
            FhirImportParseResult.Failure(FhirImportError.TOO_LARGE),
            FhirBasedBundleReader.parse(oversized)
        )
    }

    @Test
    fun `malformed and truncated JSON never crashes and writes nothing`() = runTest {
        val validJson = FhirBasedBundleWriter.write(
            data = FhirExportData(profile, listOf(weightEntry), listOf(bpEntry)),
            appVersion = "1.7.7",
            exportTime = exportTime,
            zoneId = zoneAmsterdam
        )

        val port = InMemoryFhirImportPort()
        val previewUseCase = PreviewFhirImportUseCase(FhirBasedBundleReader, port)

        // Truncated prefixes at multiple offsets
        for (len in listOf(0, 1, 5, 20, validJson.length / 4, validJson.length / 2, validJson.length - 5)) {
            val truncated = validJson.take(len)
            val outcome = previewUseCase(profileId, truncated)
            assertTrue("Truncated length $len must fail cleanly", outcome is FhirImportPreviewOutcome.Failure)
        }

        // Malformed inputs
        for (bad in listOf("not json", "[]", "{broken", """{"resourceType":"Bundle","entry":"not-array"}""")) {
            val outcome = previewUseCase(profileId, bad)
            assertTrue("Malformed input must fail cleanly", outcome is FhirImportPreviewOutcome.Failure)
        }

        assertEquals(0, port.weights.size)
        assertEquals(0, port.bps.size)
    }
}
