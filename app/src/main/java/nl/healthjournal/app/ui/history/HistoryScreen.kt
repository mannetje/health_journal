package nl.healthjournal.app.ui.history

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import nl.healthjournal.app.ui.history.charts.OxygenStatisticsSection
import nl.healthjournal.app.ui.history.charts.FluidGraphSection
import nl.healthjournal.app.ui.history.charts.fluidPositionText
import nl.healthjournal.app.ui.fluid.DrinkIcon
import nl.healthjournal.app.ui.fluid.nameRes
import nl.healthjournal.domain.metrics.model.fluidPosition
import nl.healthjournal.app.ui.history.charts.OxygenTrendSection
import nl.healthjournal.app.ui.history.charts.WaistStatisticsSection
import nl.healthjournal.app.ui.history.charts.WaistTrendSection
import nl.healthjournal.app.ui.history.charts.WeightStatisticsSection
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import nl.healthjournal.app.R
import nl.healthjournal.app.settings.MetricSlot
import nl.healthjournal.domain.shared.model.EntryComment
import nl.healthjournal.domain.migraine.model.MigraineEntry
import nl.healthjournal.domain.migraine.model.MigraineTag
import androidx.compose.ui.text.style.TextOverflow
import nl.healthjournal.app.ui.common.LocalDisplayUnits
import nl.healthjournal.app.ui.common.asString
import nl.healthjournal.app.ui.common.formatDecimal
import nl.healthjournal.app.ui.common.formatDistance
import nl.healthjournal.app.ui.common.formatGlucose
import nl.healthjournal.app.ui.common.formatMinutes
import nl.healthjournal.app.ui.common.formatWeight
import nl.healthjournal.app.ui.logging.labelRes
import nl.healthjournal.app.ui.history.charts.BloodPressureStatisticsSection
import nl.healthjournal.app.ui.history.charts.BloodPressureTrendSection
import nl.healthjournal.app.ui.history.charts.DateRangeSelector
import nl.healthjournal.app.ui.history.charts.GlucoseStatisticsSection
import nl.healthjournal.app.ui.history.charts.GlucoseTrendSection
import nl.healthjournal.app.ui.history.charts.MigraineGraphSection
import nl.healthjournal.app.ui.history.charts.migraineDateRange
import nl.healthjournal.app.ui.history.charts.WeightTrendSection
import nl.healthjournal.app.ui.history.charts.filterByDateRange
import nl.healthjournal.app.ui.migraine.MigraineLogScreen
import nl.healthjournal.app.ui.migraine.MigraineLogViewModel
import nl.healthjournal.app.ui.common.AdaptiveLayout
import nl.healthjournal.app.ui.nhg.RangeSourceNote
import nl.healthjournal.app.ui.nhg.label
import nl.healthjournal.app.ui.theme.infoContainerColor
import nl.healthjournal.app.ui.theme.onInfoContainerColor

/**
 * The History tab. Editing a migraine opens the same step form as the Log tab in place of the list,
 * since [MigraineLogViewModel] owns the draft; the list reloads when the form closes.
 */
@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    migraineViewModel: MigraineLogViewModel,
    modifier: Modifier = Modifier,
    twoPane: Boolean = false
) {
    val migraineState by migraineViewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { migraineViewModel.loadProfile() }
    if (migraineState.open) {
        Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            MigraineLogScreen(viewModel = migraineViewModel)
        }
    } else {
        HistoryList(viewModel, migraineState.tags, migraineViewModel::startEdit, twoPane, modifier)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryList(
    viewModel: HistoryViewModel,
    migraineTags: List<MigraineTag>,
    onEditMigraine: (MigraineEntry) -> Unit,
    twoPane: Boolean,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val units = LocalDisplayUnits.current
    var showExportDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importMetricType by remember { mutableStateOf("weight") }
    var importCsvText by remember { mutableStateOf("") }
    val context = LocalContext.current
    val pickFileError = stringResource(R.string.history_pick_file_error)

    // FHIR export state (hoisted here so the launcher can read them when the callback fires)
    var fhirRange by remember { mutableStateOf(FhirExportRange.ALL) }
    var fhirIncludeBirthDate by remember { mutableStateOf(false) }
    var fhirIncludeSex by remember { mutableStateOf(false) }
    val fhirSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let {
            viewModel.exportFhir(
                uri = it,
                range = fhirRange,
                includeBirthDate = fhirIncludeBirthDate,
                includeSex = fhirIncludeSex,
                appVersion = runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
                }.getOrDefault("unknown"),
                openOutputStream = { u -> context.contentResolver.openOutputStream(u) }
            )
        }
    }
    val fhirOpenLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            showImportDialog = false
            viewModel.previewFhirImport(
                uri = uri,
                openInputStream = { u -> context.contentResolver.openInputStream(u) },
                getFileSize = { u ->
                    runCatching {
                        context.contentResolver.openAssetFileDescriptor(u, "r")?.use { it.length }
                    }.getOrNull()?.takeIf { it >= 0L }
                }
            )
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (text != null) importCsvText = text else Toast.makeText(context, pickFileError, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadHistory()
    }

    // Which chart filters show their graph instead of the entries; kept per filter while the app is open.
    var weightGraph by rememberSaveable { mutableStateOf(false) }
    var bpGraph by rememberSaveable { mutableStateOf(false) }
    var glucoseGraph by rememberSaveable { mutableStateOf(false) }
    var waistGraph by rememberSaveable { mutableStateOf(false) }
    var migraineGraph by rememberSaveable { mutableStateOf(false) }
    var oxygenGraph by rememberSaveable { mutableStateOf(false) }
    var fluidGraph by rememberSaveable { mutableStateOf(false) }
    val filterNow = state.selectedFilter
    val hasChart = filterNow == HistoryFilter.WEIGHT || filterNow == HistoryFilter.BLOOD_PRESSURE || filterNow == HistoryFilter.GLUCOSE ||
        filterNow == HistoryFilter.WAIST_CIRCUMFERENCE || filterNow == HistoryFilter.MIGRAINE || filterNow == HistoryFilter.OXYGEN_SATURATION ||
        filterNow == HistoryFilter.FLUID
    val graphViewNow = hasChart && when (filterNow) {
        HistoryFilter.FLUID -> fluidGraph
        HistoryFilter.WEIGHT -> weightGraph
        HistoryFilter.BLOOD_PRESSURE -> bpGraph
        HistoryFilter.WAIST_CIRCUMFERENCE -> waistGraph
        HistoryFilter.MIGRAINE -> migraineGraph
        HistoryFilter.OXYGEN_SATURATION -> oxygenGraph
        else -> glucoseGraph
    }
    val setGraphView: (HistoryFilter, Boolean) -> Unit = { f, on ->
        when (f) {
            HistoryFilter.WEIGHT -> weightGraph = on
            HistoryFilter.BLOOD_PRESSURE -> bpGraph = on
            HistoryFilter.WAIST_CIRCUMFERENCE -> waistGraph = on
            HistoryFilter.MIGRAINE -> migraineGraph = on
            HistoryFilter.OXYGEN_SATURATION -> oxygenGraph = on
            HistoryFilter.FLUID -> fluidGraph = on
            else -> glucoseGraph = on
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Unweighted children are measured first, so the title gets its full width before the
            // spacer shares out what is left: the (i) sits right after the title, the menu at the end.
            Text(
                text = stringResource(R.string.history_title),
                style = MaterialTheme.typography.titleLarge
            )
            if (state.selectedFilter != HistoryFilter.ACTIVITY && state.selectedFilter != HistoryFilter.MIGRAINE &&
                state.selectedFilter != HistoryFilter.FLUID
            ) {
                RangeSourceNote(compact = true)
            }
            Spacer(Modifier.weight(1f))
            // With room for two panes the entries and the chart are both visible, so there is nothing to toggle.
            if (hasChart && !twoPane) {
                IconButton(onClick = { setGraphView(filterNow, !graphViewNow) }) {
                    Icon(
                        imageVector = if (graphViewNow) ListViewIcon else GraphViewIcon,
                        contentDescription = stringResource(if (graphViewNow) R.string.history_show_entries else R.string.history_show_graph)
                    )
                }
            }
            var menuOpen by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.history_more_options))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history_import_button)) },
                        onClick = { menuOpen = false; showImportDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history_export_button)) },
                        onClick = { menuOpen = false; showExportDialog = true }
                    )
                }
            }
        }

        state.infoMessage?.let { info ->
            Card(colors = CardDefaults.cardColors(containerColor = infoContainerColor)) {
                Text(
                    text = info.asString(),
                    color = onInfoContainerColor,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        state.errorMessage?.let { error ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(
                    text = error.asString(),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Filter chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = state.selectedFilter == HistoryFilter.ALL,
                onClick = { viewModel.setFilter(HistoryFilter.ALL) },
                label = { Text(stringResource(R.string.history_filter_all)) }
            )
            state.orderedMetrics.forEach { slot ->
                FilterChip(
                    selected = state.selectedFilter == slot.historyFilter,
                    onClick = { viewModel.setFilter(slot.historyFilter) },
                    label = { Text(stringResource(slot.filterLabelRes)) }
                )
            }
        }

        // Under a single-metric filter the entries follow the selected date range, like the chart;
        // under "All" the full list is shown.
        val ranged = state.selectedFilter != HistoryFilter.ALL
        val weights = if (ranged) state.weights.filterByDateRange(state.selectedDateRange) { it.timestamp } else state.weights
        val bloodPressures = if (ranged) state.bloodPressures.filterByDateRange(state.selectedDateRange) { it.timestamp } else state.bloodPressures
        val glucoses = if (ranged) state.glucoses.filterByDateRange(state.selectedDateRange) { it.timestamp } else state.glucoses
        val waists = if (ranged) state.waistCircumferences.filterByDateRange(state.selectedDateRange) { it.timestamp } else state.waistCircumferences
        val oxygens = if (ranged) state.oxygenSaturations.filterByDateRange(state.selectedDateRange) { it.timestamp } else state.oxygenSaturations
        val fluids = when {
            state.fluidDay != null -> state.fluidIntakes.filter { it.timestamp.atZone(ZoneId.systemDefault()).toLocalDate() == state.fluidDay }
            ranged -> state.fluidIntakes.filterByDateRange(state.selectedDateRange) { it.timestamp }
            else -> state.fluidIntakes
        }
        val migraines = when {
            state.migraineDay != null -> state.migraines.filter { it.startDay(ZoneId.systemDefault()) == state.migraineDay }
            ranged -> {
                val period = migraineDateRange(state.migraines, state.selectedDateRange, ZoneId.systemDefault())
                state.migraines.filter { it.startDay(ZoneId.systemDefault()) in period }
            }
            else -> state.migraines
        }

        // One chronological list (newest first) so no metric hides below a long run of another.
        val filter = state.selectedFilter
        val rows = buildList<Pair<java.time.Instant, @Composable () -> Unit>> {
            if (filter == HistoryFilter.ALL || filter == HistoryFilter.WEIGHT) {
                weights.forEach { w ->
                    add(w.timestamp to {
                        EntryCard(
                            onEdit = { viewModel.startEdit(EntryRef.Weight(w)) },
                            onDelete = { viewModel.requestDelete(EntryRef.Weight(w)) }
                        ) {
                                Text(stringResource(R.string.history_weight_line, units.formatWeight(w.weight.value.toDouble())), style = MaterialTheme.typography.titleMedium)
                                w.bmi?.let { Text(stringResource(R.string.history_bmi_line, formatDecimal(it.toDouble(), 1))) }
                                Text(stringResource(R.string.history_time_line, w.timestamp.formatLocal()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                CommentLine(w.comment)
                        }
                    })
                }
            }
            if (filter == HistoryFilter.ALL || filter == HistoryFilter.BLOOD_PRESSURE) {
                bloodPressures.forEach { bp ->
                    add(bp.timestamp to {
                        EntryCard(
                            onEdit = { viewModel.startEdit(EntryRef.BloodPressure(bp)) },
                            onDelete = { viewModel.requestDelete(EntryRef.BloodPressure(bp)) }
                        ) {
                                Text(stringResource(R.string.history_bp_line, bp.reading.systolic.toString(), bp.reading.diastolic.toString()), style = MaterialTheme.typography.titleMedium)
                                Text(bp.category.label())
                                Text(stringResource(R.string.history_time_line, bp.timestamp.formatLocal()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                CommentLine(bp.comment)
                        }
                    })
                }
            }
            if (filter == HistoryFilter.ALL || filter == HistoryFilter.GLUCOSE) {
                glucoses.forEach { g ->
                    add(g.timestamp to {
                        EntryCard(
                            onEdit = { viewModel.startEdit(EntryRef.Glucose(g)) },
                            onDelete = { viewModel.requestDelete(EntryRef.Glucose(g)) }
                        ) {
                                Text(stringResource(R.string.history_glucose_line, units.formatGlucose(g.glucose.valueInMmolL.toDouble()), g.context.label()), style = MaterialTheme.typography.titleMedium)
                                Text(g.category.label(g.context))
                                Text(stringResource(R.string.history_time_line, g.timestamp.formatLocal()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                CommentLine(g.comment)
                        }
                    })
                }
            }
            if (filter == HistoryFilter.ALL || filter == HistoryFilter.ACTIVITY) {
                state.activities.forEach { a ->
                    add(a.startTime to {
                        EntryCard(
                            onEdit = { viewModel.startEdit(EntryRef.Activity(a)) },
                            onDelete = { viewModel.requestDelete(EntryRef.Activity(a)) }
                        ) {
                                Text(stringResource(R.string.history_activity_line, units.formatDistance(a.distanceInMeters), formatMinutes(a.durationInSeconds)), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.history_start_line, a.startTime.formatLocal()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                CommentLine(a.comment)
                        }
                    })
                }
            }
            if (filter == HistoryFilter.ALL || filter == HistoryFilter.WAIST_CIRCUMFERENCE) {
                waists.forEach { wc ->
                    add(wc.timestamp to {
                        EntryCard(
                            onEdit = { viewModel.startEdit(EntryRef.WaistCircumference(wc)) },
                            onDelete = { viewModel.requestDelete(EntryRef.WaistCircumference(wc)) }
                        ) {
                            Text(stringResource(R.string.history_waist_line, wc.waist.value.toString()), style = MaterialTheme.typography.titleMedium)
                            wc.category?.let { Text(it.label(state.activeProfile?.sex)) }
                            Text(stringResource(R.string.history_time_line, wc.timestamp.formatLocal()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            CommentLine(wc.comment)
                        }
                    })
                }
            }
            if (filter == HistoryFilter.ALL || filter == HistoryFilter.OXYGEN_SATURATION) {
                oxygens.forEach { o ->
                    add(o.timestamp to {
                        EntryCard(
                            onEdit = { viewModel.startEdit(EntryRef.OxygenSaturation(o)) },
                            onDelete = { viewModel.requestDelete(EntryRef.OxygenSaturation(o)) }
                        ) {
                            Text(stringResource(R.string.history_oxygen_line, o.saturation.value), style = MaterialTheme.typography.titleMedium)
                            val notes = listOfNotNull(
                                o.pulse?.let { stringResource(R.string.history_oxygen_pulse, it) },
                                o.context?.let { stringResource(it.labelRes) },
                                o.site?.let { stringResource(it.labelRes) },
                                if (o.oxygenGiven) stringResource(R.string.history_oxygen_given) else null
                            )
                            if (notes.isNotEmpty()) Text(notes.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(R.string.history_time_line, o.timestamp.formatLocal()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            CommentLine(o.comment)
                        }
                    })
                }
            }
            if (filter == HistoryFilter.ALL || filter == HistoryFilter.FLUID) {
                val zone = ZoneId.systemDefault()
                // The day total (with its neutral position) sits on the newest entry of each day.
                val newestOfDay = fluids.groupBy { it.timestamp.atZone(zone).toLocalDate() }
                    .mapValues { (_, list) -> list.maxBy { it.timestamp }.id }
                val dayTotals = fluids.groupBy { it.timestamp.atZone(zone).toLocalDate() }
                    .mapValues { (_, list) -> list.sumOf { it.amount.value } }
                fluids.forEach { f ->
                    add(f.timestamp to {
                        EntryCard(
                            onEdit = { viewModel.startEdit(EntryRef.Fluid(f)) },
                            onDelete = { viewModel.requestDelete(EntryRef.Fluid(f)) }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                DrinkIcon(f.drink, Modifier.size(36.dp))
                                Column {
                                    Text(
                                        stringResource(R.string.fluid_history_line, stringResource(f.drink.nameRes), f.amount.value),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(stringResource(R.string.history_time_line, f.timestamp.formatLocal()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (filter == HistoryFilter.FLUID && newestOfDay[f.timestamp.atZone(zone).toLocalDate()] == f.id) {
                                val total = dayTotals.getValue(f.timestamp.atZone(zone).toLocalDate())
                                val position = fluidPositionText(fluidPosition(total, state.fluidLimits), state.fluidLimits)
                                Text(
                                    listOfNotNull(stringResource(R.string.fluid_day_total, total), position).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            CommentLine(f.comment)
                        }
                    })
                }
            }
            if (filter == HistoryFilter.ALL || filter == HistoryFilter.MIGRAINE) {
                migraines.forEach { m ->
                    add(m.start to {
                        MigraineHistoryCard(
                            entry = m,
                            tags = migraineTags,
                            onEdit = { onEditMigraine(m) },
                            onDelete = { viewModel.requestDelete(EntryRef.Migraine(m)) },
                            onEnd = { viewModel.endMigraine(m) }
                        )
                    })
                }
            }
        }.sortedByDescending { it.first }
        val times = rows.map { it.first }
        val timeline = remember(times) { HistoryTimeline(times, ZoneId.systemDefault()) }
        val listState = rememberLazyListState()
        // The selected period is derived from the list position, so scrolling and the chips cannot disagree.
        val selectedMonth by remember(timeline) { derivedStateOf { timeline.monthAt(listState.firstVisibleItemIndex) } }
        val scope = rememberCoroutineScope()
        LaunchedEffect(state.selectedFilter, state.selectedDateRange, graphViewNow, twoPane) { listState.scrollToItem(0) }

        // The range chooses both the chart and the entries, so it stays visible in both views.
        if (hasChart) {
            DateRangeSelector(selected = state.selectedDateRange, onSelect = { viewModel.setDateRange(it) })
        }

        // The entries and the chart are two panes: shown one at a time behind the toggle, or side by side when there is room.
        val listPane: @Composable (Modifier) -> Unit = { paneModifier ->
            Column(modifier = paneModifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.fluidDay?.let { day ->
                    if (filterNow == HistoryFilter.FLUID) {
                        InputChip(
                            selected = true,
                            onClick = { viewModel.clearFluidDay() },
                            label = { Text(stringResource(R.string.migraine_day_filter, day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))) },
                            trailingIcon = {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.fluid_day_filter_clear), modifier = Modifier.size(18.dp))
                            }
                        )
                    }
                }
                state.migraineDay?.let { day ->
                    if (filterNow == HistoryFilter.MIGRAINE) {
                        InputChip(
                            selected = true,
                            onClick = { viewModel.clearMigraineDay() },
                            label = { Text(stringResource(R.string.migraine_day_filter, day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))) },
                            trailingIcon = {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.migraine_day_filter_clear), modifier = Modifier.size(18.dp))
                            }
                        )
                    }
                }

                if (timeline.navigable) {
                    selectedMonth?.let { month ->
                        TimelineRows(
                            timeline = timeline,
                            selected = month,
                            onMonth = { target -> timeline.indexOf(target)?.let { scope.launch { listState.animateScrollToItem(it) } } },
                            onYear = { year -> timeline.indexOfYear(year)?.let { scope.launch { listState.animateScrollToItem(it) } } }
                        )
                    }
                }

                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(timeline.items) { item ->
                        when (item) {
                            is TimelineItem.Header -> MonthHeader(item.month, item.count)
                            is TimelineItem.Entry -> rows[item.row].second()
                        }
                    }
                }
            }
        }
        val graphPane: @Composable (Modifier) -> Unit = { paneModifier ->
            // Keyed so a new metric or range starts at the top, like the list does.
            key(state.selectedFilter, state.selectedDateRange) {
                Column(
                    modifier = paneModifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (state.selectedFilter) {
                        HistoryFilter.WEIGHT -> {
                            WeightTrendSection(entries = weights)
                            WeightStatisticsSection(entries = state.weights)
                        }
                        HistoryFilter.BLOOD_PRESSURE -> {
                            BloodPressureTrendSection(entries = bloodPressures)
                            BloodPressureStatisticsSection(entries = state.bloodPressures, range = state.selectedDateRange)
                        }
                        HistoryFilter.GLUCOSE -> {
                            GlucoseTrendSection(entries = glucoses)
                            GlucoseStatisticsSection(glucoses = glucoses, allGlucoses = state.glucoses)
                        }
                        HistoryFilter.WAIST_CIRCUMFERENCE -> {
                            WaistTrendSection(entries = waists, profile = state.activeProfile)
                            WaistStatisticsSection(
                                waists = waists,
                                allWaists = state.waistCircumferences,
                                weights = state.weights,
                                profile = state.activeProfile
                            )
                        }
                        HistoryFilter.OXYGEN_SATURATION -> {
                            OxygenTrendSection(entries = oxygens)
                            OxygenStatisticsSection(entries = oxygens)
                        }
                        HistoryFilter.FLUID -> FluidGraphSection(
                            entries = fluids,
                            allEntries = state.fluidIntakes,
                            limits = state.fluidLimits,
                            onOpenDay = { day ->
                                viewModel.showFluidDay(day)
                                setGraphView(HistoryFilter.FLUID, false)
                            }
                        )
                        HistoryFilter.MIGRAINE -> MigraineGraphSection(
                            entries = state.migraines,
                            tags = migraineTags,
                            selectedRange = state.selectedDateRange,
                            onOpenDay = { day ->
                                viewModel.showMigraineDay(day)
                                setGraphView(HistoryFilter.MIGRAINE, false)
                            }
                        )
                        else -> Unit
                    }
                }
            }
        }

        when {
            state.isLoading -> CircularProgressIndicator(modifier = Modifier.padding(16.dp))
            twoPane && hasChart -> Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                listPane(Modifier.weight(1f).fillMaxHeight())
                graphPane(Modifier.weight(1f).fillMaxHeight())
            }
            graphViewNow -> graphPane(Modifier.fillMaxSize())
            // Wide window without a chart (All, Activity): one list at reading width.
            twoPane -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                listPane(Modifier.widthIn(max = AdaptiveLayout.CONTENT_MAX_WIDTH_DP.dp).fillMaxHeight())
            }
            else -> listPane(Modifier.fillMaxSize())
        }
    }

    EntryDialogs(state = state, viewModel = viewModel)

    // Export Dialog
    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text(stringResource(R.string.history_export_dialog_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        stringResource(R.string.history_export_comments_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        stringResource(R.string.history_export_plaintext_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Button(onClick = { viewModel.exportCsv("weight") }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.history_export_weight))
                    }
                    Button(onClick = { viewModel.exportCsv("blood_pressure") }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.history_export_bp))
                    }
                    Button(onClick = { viewModel.exportCsv("glucose") }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.history_export_glucose))
                    }
                    Button(onClick = { viewModel.exportCsv("waist_circumference") }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.history_export_waist))
                    }
                    Button(onClick = { viewModel.exportCsv("oxygen_saturation") }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.history_export_oxygen))
                    }
                    Button(onClick = { viewModel.exportCsv("fluid") }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.history_export_fluid))
                    }
                    Button(onClick = { viewModel.exportCsv("migraine") }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.history_export_migraine))
                    }

                    // FHIR export section
                    HorizontalDivider()
                    Text(
                        stringResource(R.string.history_export_fhir_short_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    var fhirNoticeExpanded by remember { mutableStateOf(false) }
                    TextButton(onClick = { fhirNoticeExpanded = !fhirNoticeExpanded }) {
                        Text(
                            stringResource(
                                if (fhirNoticeExpanded) R.string.history_export_fhir_notice_less
                                else R.string.history_export_fhir_notice_more
                            )
                        )
                    }
                    if (fhirNoticeExpanded) {
                        Text(
                            stringResource(R.string.history_export_fhir_full_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // Range selection
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RadioButton(
                            selected = fhirRange == FhirExportRange.ALL,
                            onClick = { fhirRange = FhirExportRange.ALL }
                        )
                        Text(
                            stringResource(R.string.history_export_fhir_range_all),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RadioButton(
                            selected = fhirRange == FhirExportRange.SELECTED_RANGE,
                            onClick = { fhirRange = FhirExportRange.SELECTED_RANGE }
                        )
                        Text(
                            stringResource(R.string.history_export_fhir_range_selected),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    // Opt-in checkboxes
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = fhirIncludeBirthDate,
                            onCheckedChange = { fhirIncludeBirthDate = it }
                        )
                        Text(
                            stringResource(R.string.history_export_fhir_opt_in_birth_date),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = fhirIncludeSex,
                            onCheckedChange = { fhirIncludeSex = it }
                        )
                        Text(
                            stringResource(R.string.history_export_fhir_opt_in_sex),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = {
                            fhirSaveLauncher.launch("healthjournal-${LocalDate.now()}.json")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.history_export_fhir_button))
                    }

                    state.exportedCsvContent?.let { content ->
                        HorizontalDivider()
                        Text(stringResource(R.string.history_preview_label), style = MaterialTheme.typography.labelMedium)
                        Text(content, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text(stringResource(R.string.common_close))
                }
            }
        )
    }

    // Import Dialog
    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(stringResource(R.string.history_import_dialog_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = importMetricType == "weight",
                            onClick = { importMetricType = "weight" },
                            label = { Text(stringResource(R.string.history_import_type_weight)) }
                        )
                        FilterChip(
                            selected = importMetricType == "blood_pressure",
                            onClick = { importMetricType = "blood_pressure" },
                            label = { Text(stringResource(R.string.history_import_type_bp)) }
                        )
                        FilterChip(
                            selected = importMetricType == "glucose",
                            onClick = { importMetricType = "glucose" },
                            label = { Text(stringResource(R.string.history_import_type_glucose)) }
                        )
                        FilterChip(
                            selected = importMetricType == "libra",
                            onClick = { importMetricType = "libra" },
                            label = { Text(stringResource(R.string.history_import_type_libra)) }
                        )
                        FilterChip(
                            selected = importMetricType == "waist_circumference",
                            onClick = { importMetricType = "waist_circumference" },
                            label = { Text(stringResource(R.string.history_import_type_waist)) }
                        )
                        FilterChip(
                            selected = importMetricType == "oxygen_saturation",
                            onClick = { importMetricType = "oxygen_saturation" },
                            label = { Text(stringResource(R.string.history_import_type_oxygen)) }
                        )
                        FilterChip(
                            selected = importMetricType == "fluid",
                            onClick = { importMetricType = "fluid" },
                            label = { Text(stringResource(R.string.history_import_type_fluid)) }
                        )
                        FilterChip(
                            selected = importMetricType == "migraine",
                            onClick = { importMetricType = "migraine" },
                            label = { Text(stringResource(R.string.history_import_type_migraine)) }
                        )
                    }
                    OutlinedButton(onClick = { filePicker.launch(arrayOf("text/*", "application/octet-stream")) }) {
                        Text(stringResource(R.string.history_pick_file_button))
                    }
                    OutlinedTextField(
                        value = importCsvText,
                        onValueChange = { importCsvText = it },
                        label = { Text(stringResource(R.string.history_paste_csv_label)) },
                        placeholder = {
                            when (importMetricType) {
                                "libra" -> Text(stringResource(R.string.history_libra_placeholder))
                                "waist_circumference" -> Text("timestamp,waist_cm\n...")
                                "oxygen_saturation" -> Text("timestamp,spo2_percent,pulse_bpm,context,site,oxygen_given,comment\n...")
                                "fluid" -> Text("timestamp,ml,drink,comment\n...")
                                "migraine" -> Text(stringResource(R.string.history_migraine_placeholder))
                                else -> Text(stringResource(R.string.history_csv_placeholder))
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                    )
                    HorizontalDivider()
                    Button(
                        onClick = { fhirOpenLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.history_import_fhir_button))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.importCsv(importMetricType, importCsvText)
                    showImportDialog = false
                    importCsvText = ""
                }) {
                    Text(stringResource(R.string.common_import))
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    // FHIR-based import preview dialog
    state.fhirImportPlan?.let { plan ->
        val preview = plan.preview
        AlertDialog(
            onDismissRequest = { viewModel.dismissFhirImportPreview() },
            title = { Text(stringResource(R.string.history_import_fhir_preview_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        stringResource(
                            R.string.history_import_fhir_counts,
                            stringResource(R.string.history_import_fhir_metric_weight),
                            preview.weight.newCount,
                            preview.weight.existingCount,
                            preview.weight.skippedCount
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        stringResource(
                            R.string.history_import_fhir_counts,
                            stringResource(R.string.history_import_fhir_metric_bp),
                            preview.bloodPressure.newCount,
                            preview.bloodPressure.existingCount,
                            preview.bloodPressure.skippedCount
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        stringResource(
                            R.string.history_import_fhir_counts,
                            stringResource(R.string.history_import_fhir_metric_pulse),
                            preview.pulse.newCount,
                            preview.pulse.existingCount,
                            preview.pulse.skippedCount
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (preview.skipReasons.isNotEmpty()) {
                        HorizontalDivider()
                        preview.skipReasons.forEach { (reason, count) ->
                            val label = when (reason) {
                                nl.healthjournal.domain.metrics.model.FhirImportSkipReason.UNKNOWN_UNIT ->
                                    stringResource(R.string.history_import_fhir_reason_unknown_unit)
                                nl.healthjournal.domain.metrics.model.FhirImportSkipReason.VALUE_OUT_OF_RANGE ->
                                    stringResource(R.string.history_import_fhir_reason_out_of_range)
                                nl.healthjournal.domain.metrics.model.FhirImportSkipReason.UNUSABLE_OBSERVATION ->
                                    stringResource(R.string.history_import_fhir_reason_unusable)
                                nl.healthjournal.domain.metrics.model.FhirImportSkipReason.PULSE_WITHOUT_BLOOD_PRESSURE ->
                                    stringResource(R.string.history_import_fhir_reason_pulse_without_bp)
                                nl.healthjournal.domain.metrics.model.FhirImportSkipReason.MISSING_INFORMATION ->
                                    stringResource(R.string.history_import_fhir_reason_missing)
                            }
                            Text(
                                text = "$label: $count",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (preview.totalNew == 0) {
                        Text(
                            text = stringResource(R.string.history_import_fhir_nothing_new),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    HorizontalDivider()
                    Text(
                        text = stringResource(R.string.history_import_fhir_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                if (preview.totalNew > 0) {
                    Button(onClick = { viewModel.confirmFhirImport() }) {
                        Text(
                            pluralStringResource(
                                R.plurals.history_import_fhir_confirm,
                                preview.totalNew,
                                preview.totalNew
                            )
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissFhirImportPreview() }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

/** The entry comment under a History row: at most two lines with an ellipsis, nothing when there is none. */
@Composable
internal fun CommentLine(comment: EntryComment?) {
    if (comment == null) return
    Text(
        text = comment.text,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

private val MetricSlot.filterLabelRes: Int
    @StringRes get() = when (this) {
        MetricSlot.WEIGHT -> R.string.history_filter_weight
        MetricSlot.BLOOD_PRESSURE -> R.string.history_filter_bp
        MetricSlot.GLUCOSE -> R.string.history_filter_glucose
        MetricSlot.MIGRAINE -> R.string.history_filter_migraine
        MetricSlot.WAIST_CIRCUMFERENCE -> R.string.history_filter_waist
        MetricSlot.ACTIVITY -> R.string.history_filter_activity
        MetricSlot.OXYGEN_SATURATION -> R.string.history_filter_oxygen
        MetricSlot.FLUID -> R.string.history_filter_fluid
    }
