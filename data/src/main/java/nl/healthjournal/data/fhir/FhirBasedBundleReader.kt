package nl.healthjournal.data.fhir

import nl.healthjournal.domain.metrics.model.BloodPressureReading
import nl.healthjournal.domain.metrics.model.FhirConstants
import nl.healthjournal.domain.metrics.model.FhirImportError
import nl.healthjournal.domain.metrics.model.FhirImportParseResult
import nl.healthjournal.domain.metrics.model.FhirImportSkipReason
import nl.healthjournal.domain.metrics.model.ParsedFhirBloodPressure
import nl.healthjournal.domain.metrics.model.ParsedFhirBundle
import nl.healthjournal.domain.metrics.model.ParsedFhirWeight
import nl.healthjournal.domain.metrics.port.FhirBundleParserPort
import nl.healthjournal.domain.shared.command.DomainResult
import nl.healthjournal.domain.shared.model.EntryComment
import nl.healthjournal.domain.shared.model.MeasurementId
import nl.healthjournal.domain.shared.model.WeightKg
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Parses a FHIR-based JSON Bundle into validated domain candidates for weight, blood pressure, and pulse.
 *
 * Untrusted input is bounded by size and entry count; references, URLs, Patient demographics,
 * clinical interpretations, and unknown resources are ignored.
 */
object FhirBasedBundleReader : FhirBundleParserPort {

    private val gramsPerKg = BigDecimal("1000")

    override fun parse(jsonText: String): FhirImportParseResult {
        if (jsonText.toByteArray(Charsets.UTF_8).size > FhirConstants.MAX_IMPORT_BYTES) {
            return FhirImportParseResult.Failure(FhirImportError.TOO_LARGE)
        }

        val root = try {
            JSONObject(jsonText)
        } catch (_: Exception) {
            return FhirImportParseResult.Failure(FhirImportError.CANNOT_BE_READ)
        }

        if (root.optString("resourceType") != "Bundle") {
            return FhirImportParseResult.Failure(FhirImportError.NO_READINGS_FOUND)
        }

        val isOwnFile = when (val sourceCheck = classifySource(root.optJSONObject("meta")?.optString("source"))) {
            SourceCheck.OwnKnown -> true
            SourceCheck.Foreign -> false
            SourceCheck.OwnUnknownVersion -> return FhirImportParseResult.Failure(FhirImportError.UNKNOWN_OWN_VERSION)
        }

        val entries = root.optJSONArray("entry")
            ?: return FhirImportParseResult.Failure(FhirImportError.NO_READINGS_FOUND)

        if (entries.length() > FhirConstants.MAX_IMPORT_ENTRIES) {
            return FhirImportParseResult.Failure(FhirImportError.TOO_MANY_ENTRIES)
        }

        val weights = mutableListOf<ParsedFhirWeight>()
        val rawBloodPressures = mutableListOf<RawBp>()
        val rawPulses = mutableListOf<RawPulse>()

        var skippedWeights = 0
        var skippedBloodPressures = 0
        var skippedPulses = 0
        var skippedOther = 0
        val skipReasons = mutableMapOf<FhirImportSkipReason, Int>()

        fun addReason(reason: FhirImportSkipReason) {
            skipReasons[reason] = (skipReasons[reason] ?: 0) + 1
        }

        for (i in 0 until entries.length()) {
            val resource = entries.optJSONObject(i)?.optJSONObject("resource") ?: continue
            if (resource.optString("resourceType") != "Observation") continue

            val code = findLoincCode(resource.optJSONObject("code"))
            val isUsableMeta = resource.optString("status") == FhirConstants.STATUS_FINAL &&
                hasVitalSignsCategory(resource.optJSONArray("category"))

            if (!isUsableMeta || code !in KNOWN_LOINC_CODES) {
                when (code) {
                    FhirConstants.LOINC_BODY_WEIGHT -> skippedWeights++
                    FhirConstants.LOINC_BLOOD_PRESSURE -> skippedBloodPressures++
                    FhirConstants.LOINC_HEART_RATE -> skippedPulses++
                    else -> skippedOther++
                }
                addReason(FhirImportSkipReason.UNUSABLE_OBSERVATION)
                continue
            }

            val timestamp = parseEffectiveInstant(resource.optString("effectiveDateTime"))
            if (timestamp == null) {
                when (code) {
                    FhirConstants.LOINC_BODY_WEIGHT -> skippedWeights++
                    FhirConstants.LOINC_BLOOD_PRESSURE -> skippedBloodPressures++
                    FhirConstants.LOINC_HEART_RATE -> skippedPulses++
                }
                addReason(FhirImportSkipReason.MISSING_INFORMATION)
                continue
            }

            val entryId = if (isOwnFile) parseEntryId(resource.optJSONArray("identifier")) else null
            val comment = parseNote(resource.optJSONArray("note"))

            when (code) {
                FhirConstants.LOINC_BODY_WEIGHT -> {
                    when (val w = parseWeight(resource.optJSONObject("valueQuantity"))) {
                        is WeightParse.Ok -> weights += ParsedFhirWeight(entryId, timestamp, w.weight, comment)
                        is WeightParse.Skip -> {
                            skippedWeights++
                            addReason(w.reason)
                        }
                    }
                }
                FhirConstants.LOINC_BLOOD_PRESSURE -> {
                    when (val bp = parseBloodPressure(resource.optJSONArray("component"))) {
                        is BpParse.Ok -> rawBloodPressures += RawBp(entryId, timestamp, bp.systolic, bp.diastolic, comment)
                        is BpParse.Skip -> {
                            skippedBloodPressures++
                            addReason(bp.reason)
                        }
                    }
                }
                FhirConstants.LOINC_HEART_RATE -> {
                    when (val p = parsePulse(resource.optJSONObject("valueQuantity"))) {
                        is PulseParse.Ok -> rawPulses += RawPulse(entryId, timestamp, p.bpm)
                        is PulseParse.Skip -> {
                            skippedPulses++
                            addReason(p.reason)
                        }
                    }
                }
            }
        }

        // Pair pulse Observations with BloodPressure Observations at the same effective instant
        val pulsesByInstant = rawPulses.groupByTo(mutableMapOf()) { it.timestamp }
        val bloodPressures = mutableListOf<ParsedFhirBloodPressure>()

        for (bp in rawBloodPressures) {
            val matchingPulses = pulsesByInstant[bp.timestamp]
            val pairedPulse = if (!matchingPulses.isNullOrEmpty()) matchingPulses.removeAt(0) else null
            when (val readingResult = BloodPressureReading.of(bp.systolic, bp.diastolic, pairedPulse?.bpm)) {
                is DomainResult.Success -> bloodPressures += ParsedFhirBloodPressure(
                    entryId = bp.entryId,
                    pulseEntryId = pairedPulse?.entryId,
                    timestamp = bp.timestamp,
                    reading = readingResult.value,
                    comment = bp.comment
                )
                is DomainResult.Failure -> {
                    skippedBloodPressures++
                    addReason(FhirImportSkipReason.VALUE_OUT_OF_RANGE)
                }
            }
        }

        // Any remaining unpaired pulse Observations are skipped
        val unpairedPulseCount = pulsesByInstant.values.sumOf { it.size }
        if (unpairedPulseCount > 0) {
            skippedPulses += unpairedPulseCount
            skipReasons[FhirImportSkipReason.PULSE_WITHOUT_BLOOD_PRESSURE] =
                (skipReasons[FhirImportSkipReason.PULSE_WITHOUT_BLOOD_PRESSURE] ?: 0) + unpairedPulseCount
        }

        return FhirImportParseResult.Success(
            ParsedFhirBundle(
                isOwnFile = isOwnFile,
                weights = weights,
                bloodPressures = bloodPressures,
                skippedWeights = skippedWeights,
                skippedBloodPressures = skippedBloodPressures,
                skippedPulses = skippedPulses,
                skippedOther = skippedOther,
                skipReasons = skipReasons
            )
        )
    }

    private sealed interface SourceCheck {
        data object OwnKnown : SourceCheck
        data object OwnUnknownVersion : SourceCheck
        data object Foreign : SourceCheck
    }

    private fun classifySource(source: String?): SourceCheck {
        if (source.isNullOrBlank()) return SourceCheck.Foreign
        if (source.startsWith(FhirConstants.SOURCE_APP_PREFIX)) {
            val pkgVersion = source.substringAfterLast(':', "")
            return if (pkgVersion in FhirConstants.KNOWN_PACKAGE_VERSIONS) {
                SourceCheck.OwnKnown
            } else {
                SourceCheck.OwnUnknownVersion
            }
        }
        return SourceCheck.Foreign
    }

    private fun hasVitalSignsCategory(categories: JSONArray?): Boolean {
        if (categories == null) return false
        for (i in 0 until categories.length()) {
            val codings = categories.optJSONObject(i)?.optJSONArray("coding") ?: continue
            for (j in 0 until codings.length()) {
                val c = codings.optJSONObject(j) ?: continue
                if (c.optString("code") == FhirConstants.CATEGORY_VITAL_SIGNS) return true
            }
        }
        return false
    }

    private fun findLoincCode(codeObj: JSONObject?): String? {
        val codings = codeObj?.optJSONArray("coding") ?: return null
        for (i in 0 until codings.length()) {
            val c = codings.optJSONObject(i) ?: continue
            val sys = c.optString("system")
            if (sys.isEmpty() || sys == FhirConstants.SYSTEM_LOINC) {
                val code = c.optString("code")
                if (code.isNotEmpty()) return code
            }
        }
        return null
    }

    private fun parseEffectiveInstant(raw: String?): Instant? {
        if (raw.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(raw).toInstant()
        } catch (_: Exception) {
            try {
                Instant.parse(raw)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun parseEntryId(identifiers: JSONArray?): MeasurementId? {
        if (identifiers == null) return null
        for (i in 0 until identifiers.length()) {
            val ident = identifiers.optJSONObject(i) ?: continue
            if (ident.optString("system") == FhirConstants.SYSTEM_ENTRY_ID) {
                val rawVal = ident.optString("value")
                if (rawVal.isNotEmpty()) {
                    return try {
                        MeasurementId.fromString(rawVal)
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                }
            }
        }
        return null
    }

    private fun parseNote(notes: JSONArray?): EntryComment? {
        val raw = notes?.optJSONObject(0)?.optString("text") ?: return null
        val normalized = EntryComment.normalize(raw).take(EntryComment.MAX_LENGTH).trimEnd()
        return if (normalized.isEmpty()) null else EntryComment(normalized)
    }

    private fun parseDecimal(obj: JSONObject, key: String): BigDecimal? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val raw = obj.opt(key)?.toString() ?: return null
        return raw.toBigDecimalOrNull()
    }

    private sealed interface WeightParse {
        data class Ok(val weight: WeightKg) : WeightParse
        data class Skip(val reason: FhirImportSkipReason) : WeightParse
    }

    private fun parseWeight(vq: JSONObject?): WeightParse {
        if (vq == null) return WeightParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)
        val rawVal = parseDecimal(vq, "value")
            ?: return WeightParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)
        val unit = vq.optString("code").ifEmpty { vq.optString("unit") }
        if (unit.isEmpty()) return WeightParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)

        val kg = when (unit) {
            FhirConstants.UNIT_KG -> rawVal
            FhirConstants.UNIT_G -> rawVal.divide(gramsPerKg, 3, RoundingMode.HALF_UP).stripTrailingZeros()
            else -> return WeightParse.Skip(FhirImportSkipReason.UNKNOWN_UNIT)
        }
        return when (val validated = WeightKg.of(kg)) {
            is DomainResult.Success -> WeightParse.Ok(validated.value)
            is DomainResult.Failure -> WeightParse.Skip(FhirImportSkipReason.VALUE_OUT_OF_RANGE)
        }
    }

    private sealed interface BpParse {
        data class Ok(val systolic: Int, val diastolic: Int) : BpParse
        data class Skip(val reason: FhirImportSkipReason) : BpParse
    }

    private fun parseBloodPressure(components: JSONArray?): BpParse {
        if (components == null) return BpParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)
        var systolic: Int? = null
        var diastolic: Int? = null

        for (i in 0 until components.length()) {
            val comp = components.optJSONObject(i) ?: continue
            val code = findLoincCode(comp.optJSONObject("code")) ?: continue
            if (code != FhirConstants.LOINC_SYSTOLIC && code != FhirConstants.LOINC_DIASTOLIC) continue

            val vq = comp.optJSONObject("valueQuantity")
                ?: return BpParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)
            val rawVal = parseDecimal(vq, "value")
                ?: return BpParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)
            val unit = vq.optString("code").ifEmpty { vq.optString("unit") }
            if (unit.isEmpty()) return BpParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)
            if (unit != FhirConstants.UNIT_MMHG) return BpParse.Skip(FhirImportSkipReason.UNKNOWN_UNIT)

            val intVal = try {
                rawVal.intValueExact()
            } catch (_: ArithmeticException) {
                return BpParse.Skip(FhirImportSkipReason.VALUE_OUT_OF_RANGE)
            }
            if (code == FhirConstants.LOINC_SYSTOLIC) systolic = intVal
            if (code == FhirConstants.LOINC_DIASTOLIC) diastolic = intVal
        }

        if (systolic == null || diastolic == null) {
            return BpParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)
        }
        return BpParse.Ok(systolic, diastolic)
    }

    private sealed interface PulseParse {
        data class Ok(val bpm: Int) : PulseParse
        data class Skip(val reason: FhirImportSkipReason) : PulseParse
    }

    private fun parsePulse(vq: JSONObject?): PulseParse {
        if (vq == null) return PulseParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)
        val rawVal = parseDecimal(vq, "value")
            ?: return PulseParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)
        val unit = vq.optString("code").ifEmpty { vq.optString("unit") }
        if (unit.isEmpty()) return PulseParse.Skip(FhirImportSkipReason.MISSING_INFORMATION)
        if (unit != FhirConstants.UNIT_PER_MIN) return PulseParse.Skip(FhirImportSkipReason.UNKNOWN_UNIT)

        val bpm = try {
            rawVal.intValueExact()
        } catch (_: ArithmeticException) {
            return PulseParse.Skip(FhirImportSkipReason.VALUE_OUT_OF_RANGE)
        }
        return if (BloodPressureReading.pulseError(bpm) == null) {
            PulseParse.Ok(bpm)
        } else {
            PulseParse.Skip(FhirImportSkipReason.VALUE_OUT_OF_RANGE)
        }
    }

    private data class RawBp(
        val entryId: MeasurementId?,
        val timestamp: Instant,
        val systolic: Int,
        val diastolic: Int,
        val comment: EntryComment?
    )

    private data class RawPulse(
        val entryId: MeasurementId?,
        val timestamp: Instant,
        val bpm: Int
    )

    private val KNOWN_LOINC_CODES = setOf(
        FhirConstants.LOINC_BODY_WEIGHT,
        FhirConstants.LOINC_BLOOD_PRESSURE,
        FhirConstants.LOINC_HEART_RATE
    )
}
