# compliance Specification

## Purpose
Keeps the app a personal logging and reminder tool. It states the intended purpose, the functions the app must not have, the wording rules and the review gate for new functions.

## Requirements

### Requirement: Intended purpose is a personal logging and reminder tool
The system SHALL be, and SHALL describe itself everywhere as, a personal tool for logging and reminders for private use. It SHALL NOT be intended for, claim, or behave as a medical device under the EU Medical Device Regulation (2017/745), and SHALL NOT be offered as a tool for healthcare professionals, as part of care, or as a substitute for professional advice.

#### Scenario: Intended purpose stated consistently
- **WHEN** the app, the README, the store listing or any documentation describes what the app is for
- **THEN** it SHALL use the same statement: a personal logging and reminder tool for private use, not a medical device

#### Scenario: Not-a-medical-device notice shown
- **WHEN** the user first opens the app, and from the settings or profile screen afterwards
- **THEN** the system SHALL show that the app is a personal logging and reminder tool, is not a medical device, gives no medical advice, and does not replace a doctor or pharmacist

### Requirement: No functions that would make the app a medical device
The system SHALL NOT diagnose, predict, screen for or monitor disease, SHALL NOT recommend or adjust doses or treatment, SHALL NOT check interactions or contraindications, SHALL NOT interpret measurements as a clinical finding, and SHALL NOT trigger alarms or advice based on health values.

#### Scenario: No clinical recommendations
- **WHEN** the system displays a measurement, a trend or a missed dose
- **THEN** it SHALL NOT say what the user should do medically, and SHALL point to the doctor, the pharmacist, Thuisarts or apotheek.nl for questions

#### Scenario: No health-value-driven alerts
- **WHEN** a recorded value is high or low
- **THEN** the system SHALL NOT raise an alert, warning or urgency indicator about its health meaning

### Requirement: No specific medicine names in the product or its documents
The system SHALL NOT contain, suggest, list or autocomplete specific medicine or brand names, and the specs, design, README, store listing, screenshots, test data and examples SHALL use neutral placeholders such as "Medication A". Medication names exist only as text the user types.

#### Scenario: No built-in names
- **WHEN** the user adds a medication
- **THEN** the name field SHALL be free text with no suggestions, list, lookup or autocomplete of medicine names

#### Scenario: Documents and tests use placeholders
- **WHEN** a spec, document, screenshot, string resource or test needs an example medication
- **THEN** it SHALL use a placeholder name and SHALL NOT use a real medicine or brand name

### Requirement: No advice of any kind
The system SHALL NOT give advice, instructions, recommendations, warnings, tips, coaching or encouragement about health, measurements, lifestyle or medication, in any screen, notification, message, error text, empty state, documentation or store listing. This applies most strictly to medication: the app SHALL NOT say whether, when, how much or how to take, skip, stop, change or catch up on any medicine. All text about a medication SHALL come from the user's own input or be a neutral status (for example Taken, Skipped, Missed, Pending).

#### Scenario: Validation messages are about input only
- **WHEN** an entered value is rejected
- **THEN** the message SHALL state only what the app accepts (for example the allowed range of the field), and SHALL NOT suggest what is medically right

#### Scenario: Empty states and onboarding
- **WHEN** a screen has no data
- **THEN** it SHALL describe how to use the app and SHALL NOT suggest health actions

#### Scenario: Wording review
- **WHEN** a new or changed user-visible string mentions health or medication
- **THEN** it SHALL be reviewed against this requirement before merge, and strings in English and Dutch SHALL both comply

### Requirement: Reference ranges are informational and neutral
The system SHALL present guideline ranges (BMI classes, blood pressure and glucose bands) as informational context, with the range and a named source, in neutral wording that does not name a medical condition and does not read as a diagnosis. The exact wording, source order (NHG first) and colours are defined by the `range-labels` capability (`openspec/specs/health-metrics/range-labels/spec.md`).

#### Scenario: Neutral wording with source
- **WHEN** a value is shown with a range label
- **THEN** the label SHALL name the band together with its range, SHALL NOT name a medical condition, and a not-a-diagnosis note with links to the named sources and Thuisarts SHALL be reachable from that screen

#### Scenario: No coloured warning verdicts
- **WHEN** a value falls outside the usual range
- **THEN** the system SHALL NOT present it with alarm wording, warning colours or imagery suggesting danger or a need for treatment

### Requirement: Claims and marketing stay within the intended purpose
The system and all material about it (README, store listing, screenshots, changelog, release notes) SHALL NOT claim to improve health outcomes, treat, cure, prevent or diagnose any condition, SHALL NOT claim certification, endorsement or approval by NHG, KNMP, Voedingscentrum, the IGJ or any other body, and SHALL NOT use those bodies' logos.

#### Scenario: Wording check
- **WHEN** documentation or a store listing is changed
- **THEN** it SHALL be checked against this requirement, and sources SHALL be named only as the origin of published guidelines

### Requirement: Personal use, no care context
The system SHALL be offered for personal use only, SHALL have no accounts, sharing, caregiver, clinician or practice features, and SHALL NOT integrate with care records, pharmacy systems or national health infrastructure.

#### Scenario: Data leaves the app only through the user
- **WHEN** the user wants to show data to a doctor or pharmacist
- **THEN** the system SHALL only offer the user's own CSV export, with no direct transmission to a care provider

### Requirement: Regulatory review gate for new functions
A change that adds drug information, interaction checks, dose advice, diagnosis or prediction, alerts based on health values, data transmission, or care-provider features SHALL NOT be implemented until a regulatory assessment (MDR intended purpose and AVG) has been recorded in an ADR.

#### Scenario: Gate applied to a proposal
- **WHEN** a proposal contains one of the listed functions
- **THEN** the proposal SHALL be marked blocked until the assessment ADR exists and states the outcome

### Requirement: Applicable rules are documented
The project SHALL document the rules it designs against, and where it relies on an exemption: the MDR (intended purpose, supervised by the IGJ), the AVG and UAVG (no data processed outside the device), Google Play health app and privacy requirements, consumer and product-liability rules if the app is ever sold, and the licence terms of anything it reuses.

#### Scenario: Compliance record exists
- **WHEN** the project is published beyond personal use
- **THEN** an ADR SHALL record the intended purpose, the rules above, the assessment outcome and the date of the last review

### Requirement: Migraine log is a personal log
The Migraine log SHALL only record what the person enters and show it back as counts, ranges and dates. It SHALL NOT diagnose or classify a migraine, SHALL NOT suggest a type, trigger or cause, SHALL NOT count or limit medication use days, SHALL NOT predict a next migraine, SHALL NOT warn or advise (including when to see a doctor), SHALL NOT raise alerts from entered values and SHALL NOT contain medicine names. It SHALL NOT evaluate or rank a medication or a relief method by effect: the intensity after 2 hours and the relief methods are notes shown back as entered, and the person's own subjective words (for example that something helped) are theirs to write and are never altered or acted on. Personal tags are the person's own words: they are shown as typed and counted plainly, and the app SHALL NOT suggest, rank or interpret them. The optional "This helped me" ticks are the person's own note: stored and shown as set, never counted, rated or prompted. Documents and store text SHALL describe it as a personal log that can be shared with a care provider as a CSV file.

#### Scenario: Many entries
- **WHEN** a range holds many migraines or many days with something taken
- **THEN** the view shows the numbers only, with no warning, colour change or advice

#### Scenario: Type is the person's own
- **WHEN** a migraine has symptoms that resemble aura but the type is "not sure"
- **THEN** the type stays "not sure"

#### Scenario: Document check
- **WHEN** the repository documents and string resources are scanned
- **THEN** the Migraine texts contain no medicine names, advice or the word "attack"

### Requirement: Oxygen saturation is a personal log with no assessment
The oxygen saturation metric SHALL only record what the person enters and show it back as numbers and dates. It SHALL NOT assess, classify or interpret a reading, SHALL NOT use a reference range or threshold of any source, SHALL NOT raise an alert or reminder from a value, SHALL NOT advise (including when to contact a care provider) and SHALL NOT claim to measure or monitor. The Profile notice SHALL say that the app records what is entered and does not assess it. Naming and value sets MAY follow the Dutch health information standard (zib) where this adds no function and no claim of conformance is made.

#### Scenario: Very low entered value
- **WHEN** a reading of 82 is saved
- **THEN** the app shows it like any other reading, with no warning, colour or advice

#### Scenario: Notice
- **WHEN** the Profile notice is opened
- **THEN** it states that the app records what is entered and does not assess it, in English and Dutch

#### Scenario: Document check
- **WHEN** the repository documents and string resources are scanned
- **THEN** the oxygen texts contain no threshold, advice or assessment word

### Requirement: Fluid intake is a personal log; the app sets no target
The fluid intake metric SHALL only record what the person enters and show it back as numbers, dates and, when the person has set their own minimum or maximum, a neutral position label. The app SHALL NOT set, suggest, prefill, default or recommend a target, minimum or maximum of any source (including Voedingscentrum, Thuisarts or a care team), SHALL NOT use a progress ring, progress bar, percentage or caption toward an amount (the glass gauge drawn from the person's own minimum or maximum, with the plain total printed beside it and no percentage, is the one allowed picture), SHALL NOT remind or alert, SHALL NOT advise (including how much to drink or when to contact a care provider) and SHALL NOT claim to monitor, and SHALL NOT attach caffeine, sugar, alcohol or nutrition framing, a judgement or a per-drink amount advice to any drink (a drink is a label; all drinks count equally). A person MAY enter their own minimum and maximum (for example a maximum from the huisarts for a condition, or a minimum intake); the position label ("Below your minimum", "Within your limits", "Above your maximum", always with the number) and the thin dashed lines are allowed because they compare the total with the person's own number, in the manner of the range labels permitted by "Reference ranges are informational and neutral", and the app SHALL NOT colour them as a warning or word anything about them as advice. The limit fields SHALL have no default, example or hint value. General amounts from Voedingscentrum MAY appear only in the "About these amounts" note, as that source's statements with the source named. The Profile notice SHALL say that the app records what is entered, gives no advice, and that a minimum or maximum shown is the person's own. Naming MAY follow the Dutch health information standard (zib) where this adds no function and no claim of conformance is made.

#### Scenario: Total above the person's maximum
- **WHEN** the person's maximum is 1500 and the total today is 1700 ml
- **THEN** the card shows "Above your maximum · 1500 ml" in the neutral ramp, with no warning colour, alert or advice

#### Scenario: Total below the person's minimum
- **WHEN** the person's minimum is 1400 and the total today is 900 ml
- **THEN** the card shows "Below your minimum · 1400 ml" in the neutral ramp, with no nudge, alert or advice

#### Scenario: No numbers set and a very high total
- **WHEN** no minimum or maximum is set and a day totals 6000 ml
- **THEN** the app shows it like any other day, with no label

#### Scenario: Glass gauge
- **WHEN** the person's maximum is 1500 and the total is 900 ml
- **THEN** the glass shows the fill against the person's own number with a tick, the total in ml, and no percentage, caption, ring or encouragement

#### Scenario: Limit fields
- **WHEN** the limits fields are shown for the first time
- **THEN** both are empty with no default, example or suggested number

#### Scenario: General amounts only in the note
- **WHEN** the screens of the metric are reviewed
- **THEN** the Voedingscentrum amounts appear only in the "About these amounts" note, with the source, and nowhere as a default, hint or target

#### Scenario: Notice
- **WHEN** the Profile notice is opened
- **THEN** it states that the app records what is entered, gives no advice or target, and that a shown minimum or maximum is the person's own, in English and Dutch

#### Scenario: Document check
- **WHEN** the repository documents and string resources are scanned
- **THEN** the fluid texts contain no target of the app, recommended amount, advice or verdict word; the position label words and the person's own numbers shown back are allowed

### Requirement: The FHIR-based export makes no claim of use in care
The FHIR-based export SHALL be described only as a copy of the person's own entries in a format based on the Dutch zib and FHIR specifications, for their own use at their own risk. The system and its documents SHALL NOT state or imply that the export is for healthcare professionals, is part of care, is accepted by, compatible with or interoperable with any care, EHR, GP or personal health environment system, or conforms to or is certified under any standard.

#### Scenario: Wording in the app and documents
- **WHEN** the export, the README, the store listing or the documentation describes the export
- **THEN** it uses "based on FHIR" and the own-risk notice and makes none of the claims above

#### Scenario: No interpretation travels with the data
- **WHEN** an entry is exported
- **THEN** the file contains no assessment, range or advice about the value


### Requirement: The FHIR-based import makes no claim of use in care
The FHIR-based import SHALL be described only as a way to read weight, blood pressure and pulse from a "based on FHIR" JSON file, for the person's own log at their own risk. The system and its documents SHALL NOT name any tool, vendor, care provider or system as a source of files, SHALL NOT state or imply that the import reads records from care providers, is for healthcare professionals, is part of care, is accepted by, compatible with or interoperable with any care, EHR, GP or personal health environment system, or conforms to or is certified under any standard.

#### Scenario: Wording in the app and documents
- **WHEN** the import, the README, the store listing or the documentation describes the import
- **THEN** it says the app reads three readings from a "based on FHIR" file and makes none of the claims above and names no source

#### Scenario: No interpretation is added
- **WHEN** an entry is imported
- **THEN** the app adds no assessment, range or advice to it
