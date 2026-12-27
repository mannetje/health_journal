package nl.healthjournal.domain.metrics.command

import nl.healthjournal.domain.metrics.model.FhirImportPlan
import nl.healthjournal.domain.metrics.model.FhirImportPreviewOutcome
import nl.healthjournal.domain.metrics.model.FhirImportResult
import nl.healthjournal.domain.metrics.usecase.ApplyFhirImportUseCase
import nl.healthjournal.domain.metrics.usecase.PreviewFhirImportUseCase
import nl.healthjournal.domain.shared.command.Command
import nl.healthjournal.domain.shared.command.CommandHandler
import nl.healthjournal.domain.shared.command.DomainResult
import nl.healthjournal.domain.shared.command.Query
import nl.healthjournal.domain.shared.command.QueryHandler
import nl.healthjournal.domain.shared.command.domainCatching
import nl.healthjournal.domain.shared.model.ProfileId

data class PreviewFhirImportQuery(
    val profileId: ProfileId,
    val jsonText: String
) : Query<FhirImportPreviewOutcome>

class PreviewFhirImportHandler(
    private val useCase: PreviewFhirImportUseCase
) : QueryHandler<PreviewFhirImportQuery, FhirImportPreviewOutcome> {
    override suspend fun handle(query: PreviewFhirImportQuery): DomainResult<FhirImportPreviewOutcome> = domainCatching {
        useCase(query.profileId, query.jsonText)
    }
}

data class ApplyFhirImportCommand(
    val profileId: ProfileId,
    val plan: FhirImportPlan
) : Command<FhirImportResult>

class ApplyFhirImportHandler(
    private val useCase: ApplyFhirImportUseCase
) : CommandHandler<ApplyFhirImportCommand, FhirImportResult> {
    override suspend fun handle(command: ApplyFhirImportCommand): DomainResult<FhirImportResult> = domainCatching {
        useCase(command.profileId, command.plan)
    }
}
