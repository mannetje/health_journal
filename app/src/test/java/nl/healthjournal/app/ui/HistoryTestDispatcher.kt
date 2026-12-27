package nl.healthjournal.app.ui

import nl.healthjournal.app.command.DefaultDispatcher
import nl.healthjournal.domain.shared.command.CommandHandler
import nl.healthjournal.domain.shared.command.DeleteEntryCommand
import nl.healthjournal.domain.shared.command.DeleteEntryHandler
import nl.healthjournal.domain.shared.command.Dispatcher
import nl.healthjournal.domain.shared.command.ExportCsvHandler
import nl.healthjournal.domain.shared.command.ExportCsvQuery
import nl.healthjournal.domain.shared.command.GetHistoryHandler
import nl.healthjournal.domain.shared.command.GetHistoryQuery
import nl.healthjournal.domain.shared.command.ImportCsvCommand
import nl.healthjournal.domain.shared.command.ImportCsvHandler
import nl.healthjournal.domain.shared.command.PortEntryGateway
import nl.healthjournal.domain.shared.command.QueryHandler
import nl.healthjournal.domain.shared.command.ObserveQueryHandler
import nl.healthjournal.domain.metrics.command.ObserveFluidLimitsHandler
import nl.healthjournal.domain.metrics.command.ObserveFluidLimitsQuery
import nl.healthjournal.domain.metrics.command.UpdateFluidIntakeCommand
import nl.healthjournal.domain.metrics.command.UpdateFluidIntakeHandler
import nl.healthjournal.domain.metrics.command.RecordActivityCommand
import nl.healthjournal.domain.metrics.command.RecordActivityHandler
import nl.healthjournal.domain.metrics.command.RecordBloodPressureCommand
import nl.healthjournal.domain.metrics.command.RecordBloodPressureHandler
import nl.healthjournal.domain.metrics.command.RecordGlucoseCommand
import nl.healthjournal.domain.metrics.command.RecordGlucoseHandler
import nl.healthjournal.domain.metrics.command.RecordOxygenSaturationCommand
import nl.healthjournal.domain.metrics.command.RecordOxygenSaturationHandler
import nl.healthjournal.domain.metrics.command.RecordWaistCircumferenceCommand
import nl.healthjournal.domain.metrics.command.RecordWaistCircumferenceHandler
import nl.healthjournal.domain.metrics.command.RecordWeightCommand
import nl.healthjournal.domain.metrics.command.RecordWeightHandler
import nl.healthjournal.domain.metrics.command.UpdateActivityCommand
import nl.healthjournal.domain.metrics.command.UpdateActivityHandler
import nl.healthjournal.domain.metrics.command.UpdateBloodPressureCommand
import nl.healthjournal.domain.metrics.command.UpdateBloodPressureHandler
import nl.healthjournal.domain.metrics.command.UpdateGlucoseCommand
import nl.healthjournal.domain.metrics.command.UpdateGlucoseHandler
import nl.healthjournal.domain.metrics.command.UpdateOxygenSaturationCommand
import nl.healthjournal.domain.metrics.command.UpdateOxygenSaturationHandler
import nl.healthjournal.domain.metrics.command.UpdateWaistCircumferenceCommand
import nl.healthjournal.domain.metrics.command.UpdateWaistCircumferenceHandler
import nl.healthjournal.domain.metrics.command.UpdateWeightCommand
import nl.healthjournal.domain.metrics.command.UpdateWeightHandler
import nl.healthjournal.domain.migraine.command.EndMigraineCommand
import nl.healthjournal.domain.migraine.command.EndMigraineHandler
import nl.healthjournal.domain.metrics.port.DataExportPort
import nl.healthjournal.domain.metrics.port.DataImportPort
import nl.healthjournal.domain.migraine.port.MigraineExportPort
import nl.healthjournal.domain.migraine.port.MigraineImportPort
import nl.healthjournal.domain.migraine.port.MigraineRepositoryPort
import nl.healthjournal.domain.profile.port.ProfileRepositoryPort
import nl.healthjournal.domain.profile.command.GetActiveProfileHandler
import nl.healthjournal.domain.profile.command.GetActiveProfileQuery
import nl.healthjournal.domain.metrics.command.GetFhirExportDataHandler
import nl.healthjournal.domain.metrics.command.GetFhirExportDataQuery
import nl.healthjournal.domain.metrics.usecase.GetFhirExportDataUseCase
import nl.healthjournal.data.fhir.RoomFhirExportSourceAdapter
import nl.healthjournal.domain.testing.FakeHealthLogRepository
import nl.healthjournal.domain.testing.healthHistoryUseCase
import java.time.Clock

/** The real record, update, delete and history handlers wired over fakes, behind the real [DefaultDispatcher], for ViewModel tests. */
internal fun historyDispatcher(
    profiles: ProfileRepositoryPort,
    health: FakeHealthLogRepository,
    migraines: MigraineRepositoryPort,
    export: DataExportPort,
    import: DataImportPort,
    migraineExport: MigraineExportPort,
    migraineImport: MigraineImportPort,
    clock: Clock = Clock.systemUTC()
): Dispatcher = DefaultDispatcher(
    commands = mapOf<Class<*>, CommandHandler<*, *>>(
        RecordActivityCommand::class.java to RecordActivityHandler(health),
        RecordBloodPressureCommand::class.java to RecordBloodPressureHandler(health, clock),
        RecordGlucoseCommand::class.java to RecordGlucoseHandler(health, clock),
        RecordOxygenSaturationCommand::class.java to RecordOxygenSaturationHandler(health, clock),
        RecordWaistCircumferenceCommand::class.java to RecordWaistCircumferenceHandler(health, profiles, clock),
        RecordWeightCommand::class.java to RecordWeightHandler(health, profiles, clock),
        UpdateWeightCommand::class.java to UpdateWeightHandler(health, profiles),
        UpdateBloodPressureCommand::class.java to UpdateBloodPressureHandler(health),
        UpdateGlucoseCommand::class.java to UpdateGlucoseHandler(health),
        UpdateActivityCommand::class.java to UpdateActivityHandler(health),
        UpdateWaistCircumferenceCommand::class.java to UpdateWaistCircumferenceHandler(health, profiles),
        UpdateOxygenSaturationCommand::class.java to UpdateOxygenSaturationHandler(health),
        UpdateFluidIntakeCommand::class.java to UpdateFluidIntakeHandler(health),
        DeleteEntryCommand::class.java to DeleteEntryHandler(PortEntryGateway(health, health, health, health, health, health, migraines, health)),
        EndMigraineCommand::class.java to EndMigraineHandler(migraines, clock),
        ImportCsvCommand::class.java to ImportCsvHandler(import, migraineImport),
        nl.healthjournal.domain.metrics.command.ApplyFhirImportCommand::class.java to
            nl.healthjournal.domain.metrics.command.ApplyFhirImportHandler(
                nl.healthjournal.domain.metrics.usecase.ApplyFhirImportUseCase(testFhirImportPort(health))
            )
    ),
    queries = mapOf<Class<*>, QueryHandler<*, *>>(
        GetActiveProfileQuery::class.java to GetActiveProfileHandler(profiles),
        GetHistoryQuery::class.java to GetHistoryHandler(health.healthHistoryUseCase(), migraines),
        ExportCsvQuery::class.java to ExportCsvHandler(export, migraineExport),
        GetFhirExportDataQuery::class.java to GetFhirExportDataHandler(GetFhirExportDataUseCase(RoomFhirExportSourceAdapter(health, health, profiles))),
        nl.healthjournal.domain.metrics.command.PreviewFhirImportQuery::class.java to
            nl.healthjournal.domain.metrics.command.PreviewFhirImportHandler(
                nl.healthjournal.domain.metrics.usecase.PreviewFhirImportUseCase(
                    nl.healthjournal.data.fhir.FhirBasedBundleReader,
                    testFhirImportPort(health)
                )
            )
    ),
    observers = mapOf<Class<*>, ObserveQueryHandler<*, *>>(
        ObserveFluidLimitsQuery::class.java to ObserveFluidLimitsHandler(health)
    )
)

private fun testFhirImportPort(
    health: FakeHealthLogRepository
): nl.healthjournal.domain.metrics.port.FhirImportPort = object : nl.healthjournal.domain.metrics.port.FhirImportPort {
    override suspend fun getExistingWeights(profileId: nl.healthjournal.domain.shared.model.ProfileId) =
        health.getWeightHistory(profileId)

    override suspend fun getExistingBloodPressures(profileId: nl.healthjournal.domain.shared.model.ProfileId) =
        health.getBloodPressureHistory(profileId)

    override suspend fun importEntries(
        profileId: nl.healthjournal.domain.shared.model.ProfileId,
        weights: List<nl.healthjournal.domain.metrics.model.WeightEntry>,
        bloodPressures: List<nl.healthjournal.domain.metrics.model.BloodPressureEntry>
    ) {
        weights.forEach { health.saveWeight(it) }
        bloodPressures.forEach { health.saveBloodPressure(it) }
    }
}
