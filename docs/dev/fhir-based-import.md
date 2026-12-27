# FHIR-based Import

This document describes the FHIR-based import feature of Health Journal (`add-fhir-based-import`).

## Overview

Health Journal offers an import option in the History import dialog: **"Import (based on FHIR)"** ("Importeren (op FHIR gebaseerd)").
It reads weight, blood pressure, and pulse readings from a JSON FHIR `Bundle` file, previews the counts before writing, and merges new entries into the active profile without overwriting existing data.

> **Notice:** The file is read as it is. The person is responsible for the data they import; the makers of the app are not responsible for the data or for how the file was made. The feature is not intended for clinical use and makes no claim of interoperability.

## Supported Readings and Limits

The reader (`FhirBasedBundleReader` in `:data`, sharing `FhirConstants` with the export writer) enforces strict bounds and validation:
- **Size and entry limits:** files larger than 20 MB or containing more than 100,000 entries are refused before parsing all entries.
- **Bundle structure:** must be a JSON object with `resourceType: "Bundle"`. Invalid or truncated JSON refuses the file.
- **Accepted `Observation` readings:** category `vital-signs`, status `final`, and a valid `effectiveDateTime`:
  - **Weight** (LOINC `29463-7`): UCUM `kg` or `g` (converted to `kg`).
  - **Blood pressure** (LOINC `85354-9`): systolic (`8480-6`) and diastolic (`8462-4`) components in `mm[Hg]`.
  - **Pulse** (LOINC `8867-4`): UCUM `/min`. Joined to a blood pressure reading at the same `effectiveDateTime`; an unmatched pulse `Observation` is skipped.
- **Ignored resources:** `Patient` and any other resource types or fields not listed above are not written to the database. References, URLs, and `contained` resources are never followed or resolved.

## Own Files vs. Other Bundles

1. **The app's own file:** recognised by the source marker (`Health Journal`) and a known package version, with `Observation` entries carrying an identifier in `urn:health-journal:entry`. Duplicates are detected by that identifier. An unknown package version in the app's own marker is refused.
2. **Any other Bundle:** no source marker (or another marker) and no entry identifier. Duplicates are detected by comparing the reading kind, timestamp (to the minute, as UTC instants), value, and unit against existing entries and earlier entries in the same file.

## Preview and Merge

1. **Preview:** `PreviewFhirImportUseCase` returns counts per reading (new, already in the app, skipped) and counts per skip reason, shown in a confirmation dialog alongside the notice. Nothing is written during preview.
2. **Merge:** On confirmation, `ApplyFhirImportUseCase` writes only new entries in a single database transaction through the existing add-entry validation rules. Existing entries are never overwritten. The result is shown as *"N added, M skipped"*.
