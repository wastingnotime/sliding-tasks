package org.wastingnotime.slidingtasks

import android.os.Bundle
import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import org.wastingnotime.slidingtasks.data.LocalTaskStore
import org.wastingnotime.slidingtasks.data.BackupStatus
import org.wastingnotime.slidingtasks.data.ScheduledBackup
import org.wastingnotime.slidingtasks.data.DailyReminder
import org.wastingnotime.slidingtasks.model.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_SlidingTasks)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SlidingTasksApp() }
    }

    override fun onResume() {
        super.onResume()
        runCatching { DailyReminder(applicationContext).reschedule() }
    }
}

private val LightColors = lightColorScheme(
    primary = Color(0xFFB63820),
    onPrimary = Color.White,
    secondary = Color(0xFF377A45),
    secondaryContainer = Color(0xFFDDE9D7),
    onSecondaryContainer = Color(0xFF263528),
    background = Color(0xFFFFF8F3),
    onBackground = Color(0xFF231F20),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF231F20),
    surfaceVariant = Color(0xFFDDE9D7),
    onSurfaceVariant = Color(0xFF263528),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB4A2),
    onPrimary = Color(0xFF5F1607),
    secondary = Color(0xFFA2D5AA),
    secondaryContainer = Color(0xFF243127),
    onSecondaryContainer = Color(0xFFD4E8D6),
    background = Color(0xFF181211),
    onBackground = Color(0xFFF1DFDB),
    surface = Color(0xFF241C1A),
    onSurface = Color(0xFFF1DFDB),
    surfaceVariant = Color(0xFF243127),
    onSurfaceVariant = Color(0xFFD4E8D6),
)
private enum class AppSection(val label: Int, val icon: Int) {
    TODAY(R.string.today, R.drawable.ic_nav_today),
    PLAN(R.string.plan, R.drawable.ic_nav_plan),
    REVIEW(R.string.review, R.drawable.ic_nav_review),
}
private enum class MoreScreen { ABOUT, BACKUP, REMINDER }

private enum class PlanMode(val label: Int) {
    ROUTINE(R.string.routine), UNTIL_DECIDED(R.string.until_decided), ONE_TIME(R.string.one_time),
}

private sealed interface PendingUndo {
    data class TaskRemoval(val task: PlannedTask, val position: Int) : PendingUndo
    data class CardResolution(val card: TaskCard, val taskBefore: PlannedTask?, val outcome: CardStatus) : PendingUndo
}
private data class UndoMessage(
    val undo: PendingUndo,
    override val message: String,
    override val actionLabel: String,
) : SnackbarVisuals {
    override val duration = SnackbarDuration.Indefinite
    override val withDismissAction = false
}

@Composable
fun SlidingTasksApp() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val store = remember { LocalTaskStore(context.applicationContext) }
    val scheduledBackup = remember { ScheduledBackup(context.applicationContext) }
    val engine = remember { SlidingTasksEngine() }
    val today = remember { LocalDate.now() }
    val initialState = remember { runCatching { engine.openDay(store.load(), today) } }
    if (initialState.isFailure) {
        MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors) {
            Column(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 24.dp, vertical = 48.dp)
                    .testTag("storage-load-error"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.storage_error_title),
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.storage_error_message),
                    color = MaterialTheme.colorScheme.onBackground)
            }
        }
        return
    }
    var state by remember { mutableStateOf(initialState.getOrThrow()) }
    val guidePreferences = remember { context.getSharedPreferences("first_use", Context.MODE_PRIVATE) }
    var guideStep by remember {
        mutableIntStateOf(guidePreferences.getInt("step", -1).takeIf { it >= 0 }
            ?: if (guidePreferences.getBoolean("completed", false) || state.hasUserData()) -1 else 0)
    }
    fun changeGuideStep(step: Int) {
        guidePreferences.edit().putInt("step", step).apply()
        guideStep = step
    }
    fun finishGuide() {
        guidePreferences.edit().putBoolean("completed", true).remove("step").remove("decisions").remove("day_passed").remove("date").remove("practice_plan").remove("plan_editing").remove("plan_exercise").apply()
        guideStep = -1
    }
    var section by remember { mutableStateOf(AppSection.TODAY) }
    var planEditorOpen by remember { mutableStateOf(false) }
    var planEditorTask by remember { mutableStateOf<PlannedTask?>(null) }
    var moreScreen by remember { mutableStateOf<MoreScreen?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingUndo by remember { mutableStateOf<PendingUndo?>(null) }
    val accessibilityManager = LocalAccessibilityManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var saveError by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    var exportResult by remember { mutableStateOf<String?>(null) }
    var backupStatus by remember { mutableStateOf(scheduledBackup.status()) }
    val manualBackupError = stringResource(R.string.backup_manual_error)
    var backupRunning by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(scheduledBackup, lifecycleOwner) {
        val workStatus = scheduledBackup.immediateWorkStatus()
        val observer = androidx.lifecycle.Observer<List<androidx.work.WorkInfo>> { jobs ->
            backupRunning = jobs.any { !it.state.isFinished }
        }
        workStatus.observe(lifecycleOwner, observer)
        onDispose { workStatus.removeObserver(observer) }
    }

    DisposableEffect(scheduledBackup) {
        val preferences = context.getSharedPreferences(ScheduledBackup.PREFERENCES_NAME, Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            backupStatus = scheduledBackup.status()
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun commit(next: SlidingTasksState): Boolean {
        return runCatching { store.save(next) }
            .onSuccess { state = next; saveError = null }
            .onFailure { saveError = context.getString(R.string.save_error) }
            .isSuccess
    }
    fun removeTask(id: String) {
        val position = state.tasks.indexOfFirst { it.id == id }
        if (position < 0) return
        val removal = PendingUndo.TaskRemoval(state.tasks[position], position)
        if (commit(engine.removeTask(state, id))) {
            snackbarHostState.currentSnackbarData?.dismiss()
            pendingUndo = removal
        }
    }
    fun applyCardCommand(command: CardCommand) {
        val card = state.cards.firstOrNull { it.id == command.cardId } ?: return
        val next = engine.apply(state, command)
        if (next == state) return
        val taskBefore = state.tasks.firstOrNull { it.id == card.taskId }
        if (commit(next) && command !is CardCommand.Touch) {
            snackbarHostState.currentSnackbarData?.dismiss()
            pendingUndo = PendingUndo.CardResolution(card, taskBefore,
                if (command is CardCommand.Complete) CardStatus.DONE else CardStatus.DISMISSED)
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                pendingUndo = null
                snackbarHostState.currentSnackbarData?.dismiss()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(pendingUndo) {
        val undo = pendingUndo ?: return@LaunchedEffect
        val message = when (undo) {
            is PendingUndo.TaskRemoval -> context.getString(R.string.task_removed, undo.task.title)
            is PendingUndo.CardResolution -> context.getString(
                if (undo.outcome == CardStatus.DONE) R.string.card_done_notice else R.string.card_not_today_notice,
                undo.card.title)
        }
        val timeout = accessibilityManager?.calculateRecommendedTimeoutMillis(
            originalTimeoutMillis = 5_000L,
            containsIcons = false, containsText = true, containsControls = true,
        ) ?: 5_000L
        val expiry = launch {
            delay(timeout)
            snackbarHostState.currentSnackbarData?.dismiss()
        }
        try {
            snackbarHostState.showSnackbar(
                UndoMessage(undo, message, context.getString(R.string.undo)),
            )
            if (pendingUndo == undo) pendingUndo = null
        } finally {
            expiry.cancel()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            importError = context.getString(R.string.import_cancelled)
        } else if (state.tasks.isNotEmpty() || state.cards.isNotEmpty() || state.events.isNotEmpty()) {
            importError = context.getString(R.string.import_requires_empty)
        } else {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Could not open selected file")
                engine.openDay(store.readImport(raw), today)
            }.onSuccess { imported ->
                if (commit(imported)) {
                    importError = null
                    finishGuide()
                    backupStatus = scheduledBackup.status()
                    moreScreen = if (backupStatus.enabled) null else MoreScreen.BACKUP
                    backupMessage = if (backupStatus.enabled) null else
                        context.getString(R.string.import_backup_setup_required)
                    section = AppSection.TODAY
                }
            }.onFailure { importError = context.getString(R.string.import_error) }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) {
            exportResult = context.getString(R.string.export_cancelled)
        } else {
            exportResult = context.getString(R.string.export_in_progress)
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val raw = store.export(store.load())
                        context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                            it.write(raw)
                        } ?: error("Could not open selected file")
                    }
                }
                exportResult = result.fold(
                    onSuccess = { context.getString(R.string.export_success) },
                    onFailure = { context.getString(R.string.export_error) },
                )
            }
        }
    }
    val backupFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) {
            backupMessage = context.getString(R.string.backup_setup_cancelled)
        } else {
            backupMessage = context.getString(R.string.backup_setup_in_progress)
            coroutineScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { scheduledBackup.configure(uri) }
                }
                backupMessage = result.fold(
                    onSuccess = { context.getString(R.string.backup_setup_success) },
                    onFailure = { context.getString(R.string.backup_setup_error) },
                )
                backupStatus = scheduledBackup.status()
            }
        }
    }
    LaunchedEffect(Unit) {
        commit(state)
        if (state.hasUserData()) guidePreferences.edit().putBoolean("completed", true).apply()
        runCatching { scheduledBackup.ensureScheduled() }
    }
    BackHandler(enabled = moreScreen != null || (guideStep < 0 && planEditorOpen)) {
        if (moreScreen != null) moreScreen = null else planEditorOpen = false
    }

    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors) {
        Scaffold(
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        action = {
                            TextButton(onClick = {
                                val undo = (data.visuals as UndoMessage).undo
                                if (pendingUndo == undo) {
                                    val restored = when (undo) {
                                        is PendingUndo.TaskRemoval -> engine.restoreTask(state, undo.task, undo.position)
                                        is PendingUndo.CardResolution -> engine.undoCardResolution(
                                            state, undo.card.id, undo.outcome, undo.taskBefore)
                                    }
                                    if (commit(restored)) data.performAction()
                                }
                            }, modifier = Modifier.testTag("undo-last-action")) {
                                Text(stringResource(R.string.undo))
                            }
                        },
                    ) { Text(data.visuals.message) }
                }
            },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!planEditorOpen && moreScreen == null && guideStep < 0) NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    AppSection.entries.forEach { item ->
                        NavigationBarItem(
                            selected = section == item,
                            onClick = { section = item },
                            icon = { Icon(painterResource(item.icon), contentDescription = null) },
                            label = { Text(stringResource(item.label)) },
                            modifier = Modifier.testTag("nav-${item.name.lowercase()}"),
                        )
                    }
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
                saveError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
                if (moreScreen == MoreScreen.REMINDER) DailyReminderScreen(
                    onBack = { moreScreen = null },
                ) else if (moreScreen != null) AboutScreen(
                    backupOnly = moreScreen == MoreScreen.BACKUP,
                    onBack = { moreScreen = null },
                    onExport = { exportResult = null; exportLauncher.launch("sliding-tasks-backup.json") },
                    exportResult = exportResult,
                    backupStatus = backupStatus,
                    backupMessage = backupMessage,
                    backupRunning = backupRunning,
                    onBackupNow = {
                        backupMessage = runCatching { scheduledBackup.backupNow() }.fold(
                            onSuccess = { null },
                            onFailure = { manualBackupError },
                        )
                    },
                    onChooseBackupFolder = { backupMessage = null; backupFolderLauncher.launch(null) },
                    onDisableScheduledBackup = {
                        backupMessage = runCatching { scheduledBackup.disable() }.fold(
                            onSuccess = { context.getString(R.string.backup_disabled) },
                            onFailure = { context.getString(R.string.backup_disable_error) },
                        )
                        backupStatus = scheduledBackup.status()
                    },
                    onImport = if (state.tasks.isEmpty() && state.cards.isEmpty() && state.events.isEmpty())
                        ({ importError = null; importLauncher.launch(arrayOf("application/json", "text/plain")) }) else null,
                    importError = importError,
                    onPractice = {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        pendingUndo = null
                        moreScreen = null
                        guidePreferences.edit().remove("decisions").remove("day_passed").remove("date").remove("practice_plan").remove("plan_editing").remove("plan_exercise").apply()
                        changeGuideStep(1)
                    },
                ) else if (guideStep >= 0) PracticeGuide(
                    step = guideStep,
                    date = today,
                    importError = importError,
                    hasUserData = state.hasUserData(),
                    onStep = { changeGuideStep(it) },
                    preferences = guidePreferences,
                    onSkip = { finishGuide() },
                    onRestore = { importError = null; importLauncher.launch(arrayOf("application/json", "text/plain")) },
                    onFinish = {
                        val hasUserData = state.hasUserData()
                        finishGuide()
                        if (hasUserData) {
                            planEditorOpen = false
                        } else {
                            section = AppSection.PLAN
                            planEditorTask = null
                            planEditorOpen = true
                        }
                    },
                    onGoToToday = {
                        finishGuide()
                        section = AppSection.TODAY
                        planEditorOpen = false
                    },
                ) else when (section) {
                    AppSection.TODAY -> TodayScreen(
                        date = today,
                        cards = engine.pendingCards(state),
                        onAbout = { moreScreen = it },
                        pausedOneTimeTasks = state.tasks.filter { task ->
                            task.type == TaskType.ONE_TIME && !task.active && !task.resolved &&
                                state.cards.none { it.taskId == task.id && it.boardDate == today && it.status == CardStatus.PENDING }
                        },
                        onCommand = { applyCardCommand(it) },
                        onCreateOneTime = { title ->
                            commit(engine.createTask(state, title, TaskType.ONE_TIME,
                                TaskSchedule(ScheduleKind.ONCE, startsOn = today), today))
                        },
                        onResumeOneTime = { id -> commit(engine.openDay(engine.setTaskActive(state, id, true), today)) },
                        onRemoveOneTime = { id -> removeTask(id) },
                    )
                    AppSection.PLAN -> if (planEditorOpen) {
                        PlanEditor(
                            task = planEditorTask,
                            currentDate = today,
                            onCancel = { planEditorOpen = false },
                            onSave = { title, schedule ->
                                val task = planEditorTask
                                val type = if (schedule.kind == ScheduleKind.ONCE) TaskType.ONE_TIME else TaskType.ROUTINE
                                val saved = if (task == null) {
                                    commit(engine.createTask(state, title, type, schedule, today))
                                } else {
                                    commit(engine.updateTask(state, task.id, title, type, schedule))
                                }
                                if (saved) planEditorOpen = false
                            },
                        )
                    } else {
                        PlanScreen(
                            tasks = state.tasks.filter { it.type == TaskType.ROUTINE || !it.resolved },
                            onAbout = { moreScreen = it },
                            onAdd = { planEditorTask = null; planEditorOpen = true },
                            onEdit = { planEditorTask = it; planEditorOpen = true },
                            onSetActive = { id, active -> commit(engine.setTaskActive(state, id, active)) },
                            onMove = { id, offset ->
                                val planned = state.tasks.filter { it.type == TaskType.ROUTINE || !it.resolved }
                                val from = planned.indexOfFirst { it.id == id }
                                if (from >= 0) {
                                    val to = (from + offset).coerceIn(planned.indices)
                                    val absoluteFrom = state.tasks.indexOfFirst { it.id == id }
                                    val absoluteTo = state.tasks.indexOfFirst { it.id == planned[to].id }
                                    commit(engine.moveTask(state, id, absoluteTo - absoluteFrom))
                                }
                            },
                            onRemove = { id -> removeTask(id) },
                        )
                    }
                    AppSection.REVIEW -> ReviewScreen(state, today, onAbout = { moreScreen = it })
                }
            }
        }
    }
}

@Composable
private fun AboutScreen(
    backupOnly: Boolean,
    onBack: () -> Unit,
    onExport: () -> Unit,
    exportResult: String?,
    backupStatus: BackupStatus,
    backupMessage: String?,
    backupRunning: Boolean,
    onBackupNow: () -> Unit,
    onChooseBackupFolder: () -> Unit,
    onDisableScheduledBackup: () -> Unit,
    onImport: (() -> Unit)?,
    importError: String?,
    onPractice: () -> Unit,
) {
    val context = LocalContext.current
    val walkthroughUrl = stringResource(R.string.walkthrough_url)
    val walkthroughOpenError = stringResource(R.string.walkthrough_open_error)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PageHeader(stringResource(R.string.sliding_tasks), stringResource(if (backupOnly) R.string.backup_restore else R.string.about),
            stringResource(if (backupOnly) R.string.backup_restore_hint else R.string.about_tagline), onBack = onBack)
        if (!backupOnly) {
            Text(stringResource(R.string.version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), color = MaterialTheme.colorScheme.onBackground.copy(alpha = .68f))
            HorizontalDivider()
            Text(stringResource(R.string.quick_guide), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.guide_plan))
            Text(stringResource(R.string.guide_today))
            Text(stringResource(R.string.guide_review))
            OutlinedButton(onClick = onPractice, modifier = Modifier.testTag("reopen-guide")) {
                Text(stringResource(R.string.guide_try))
            }
            OutlinedButton(onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(walkthroughUrl))
                        .addCategory(Intent.CATEGORY_BROWSABLE))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, walkthroughOpenError, Toast.LENGTH_SHORT).show()
                }
            }, modifier = Modifier.testTag("watch-walkthrough")) {
                Text(stringResource(R.string.watch_walkthrough))
            }
            Text(stringResource(R.string.walkthrough_internet), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = .68f))
            HorizontalDivider()
        }
        if (backupOnly) {
            Text(stringResource(R.string.backup_heading), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.backup_description))
            if (backupStatus.enabled) {
                Text(stringResource(R.string.backup_enabled))
                if (backupStatus.lastSuccessMillis == null) {
                    Text(stringResource(R.string.backup_never), modifier = Modifier.testTag("last-backup"))
                }
                backupStatus.lastSuccessMillis?.let { millis ->
                    val date = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                        .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis))
                    Text(stringResource(R.string.backup_last_success, date), modifier = Modifier.testTag("last-backup"))
                }
                if (backupStatus.lastAttemptFailed) {
                    Text(stringResource(R.string.backup_last_failed), color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = onBackupNow, enabled = !backupRunning, modifier = Modifier.testTag("backup-now")) {
                    Text(stringResource(if (backupRunning) R.string.backup_running else R.string.backup_now))
                }
                Button(onClick = onChooseBackupFolder, enabled = !backupRunning, modifier = Modifier.testTag("change-backup-folder")) {
                    Text(stringResource(R.string.backup_change_folder))
                }
                TextButton(onClick = onDisableScheduledBackup, enabled = !backupRunning, modifier = Modifier.testTag("disable-backup")) {
                    Text(stringResource(R.string.backup_turn_off))
                }
            } else {
                Button(onClick = onChooseBackupFolder, modifier = Modifier.testTag("choose-backup-folder")) {
                    Text(stringResource(R.string.backup_choose_folder))
                }
            }
            backupMessage?.let { Text(it) }
            HorizontalDivider()
            Text(stringResource(R.string.export_heading), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.export_description))
            Button(onClick = onExport, modifier = Modifier.testTag("export-tasks")) {
                Text(stringResource(R.string.export_tasks))
            }
            exportResult?.let { Text(it) }
            HorizontalDivider()
            Text(stringResource(R.string.restore_heading), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.restore_description))
            if (onImport != null) {
                Button(onClick = onImport, modifier = Modifier.testTag("import-saved-tasks")) {
                    Text(stringResource(R.string.import_saved_tasks))
                }
            } else {
                Text(stringResource(R.string.import_requires_empty))
            }
            importError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            HorizontalDivider()
        }
        if (!backupOnly) {
            Text(stringResource(R.string.wasting_no_time), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.about_wnt))
            HorizontalDivider()
            Text(stringResource(R.string.privacy), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.privacy_effective_date))
            Text(stringResource(R.string.privacy_intro))
            Text(stringResource(R.string.privacy_storage))
            if (BuildConfig.DEBUG) {
                Text(stringResource(R.string.privacy_alpha_diagnostics))
            } else {
                Text(stringResource(R.string.privacy_play_diagnostics))
            }
            Text(stringResource(R.string.privacy_erasure))
            if (BuildConfig.DEBUG) {
                Text(stringResource(R.string.privacy_firebase_retention))
            }
            Text(stringResource(R.string.privacy_changes))
            Text(stringResource(R.string.privacy_contact))
            Text(stringResource(R.string.privacy_public_link), color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun PageHeader(
    kicker: String,
    title: String,
    subtitle: String,
    subtitleTag: String? = null,
    onAbout: ((MoreScreen) -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) {
    var moreMenuOpen by remember { mutableStateOf(false) }
    val moreOptionsLabel = stringResource(R.string.more_options)
    Box(Modifier.fillMaxWidth()) {
        Column {
            if (kicker.isNotEmpty()) Text(kicker, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text(
                title,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 30.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.Black,
                modifier = if (onAbout == null && onBack == null) Modifier else Modifier.padding(end = 48.dp),
            )
            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = .68f),
                fontSize = 16.sp,
                modifier = if (subtitleTag == null) Modifier else Modifier.testTag(subtitleTag),
            )
        }
        if (onBack != null) {
            TextButton(onClick = onBack, modifier = Modifier.align(Alignment.TopEnd)) { Text(stringResource(R.string.back)) }
        }
        if (onAbout != null) Box(Modifier.align(Alignment.TopEnd)) {
            Box(
                Modifier.size(48.dp)
                    .testTag("more-options")
                    .semantics { contentDescription = moreOptionsLabel }
                    .clickable(role = Role.Button) { moreMenuOpen = true },
            ) {
                Text("⋮", modifier = Modifier.align(Alignment.TopCenter), fontSize = 22.sp)
            }
            DropdownMenu(expanded = moreMenuOpen, onDismissRequest = { moreMenuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.daily_reminder)) },
                    onClick = { moreMenuOpen = false; onAbout(MoreScreen.REMINDER) },
                    modifier = Modifier.testTag("reminder-menu-item"),
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.backup_restore)) },
                    onClick = { moreMenuOpen = false; onAbout(MoreScreen.BACKUP) },
                    modifier = Modifier.testTag("backup-menu-item"),
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.about)) },
                    onClick = { moreMenuOpen = false; onAbout(MoreScreen.ABOUT) },
                    modifier = Modifier.testTag("about-menu-item"),
                )
            }
        }
    }
}

@Composable
private fun TodayScreen(
    date: LocalDate,
    cards: List<TaskCard>,
    onAbout: (MoreScreen) -> Unit,
    pausedOneTimeTasks: List<PlannedTask>,
    onCommand: (CardCommand) -> Unit,
    onCreateOneTime: (String) -> Boolean,
    onResumeOneTime: (String) -> Unit,
    onRemoveOneTime: (String) -> Unit,
) {
    val count = stringResource(if (cards.size == 1) R.string.card_left else R.string.cards_left, cards.size)
    var addingOneTime by remember { mutableStateOf(false) }
    var oneTimeTitle by remember { mutableStateOf("") }
    var pendingRemoval by remember { mutableStateOf<PlannedTask?>(null) }

    if (addingOneTime) {
        AlertDialog(
            onDismissRequest = { addingOneTime = false },
            title = { Text(stringResource(R.string.add_for_today)) },
            text = {
                OutlinedTextField(
                    value = oneTimeTitle,
                    onValueChange = { oneTimeTitle = it },
                    label = { Text(stringResource(R.string.what_needs_doing)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("one-time-title"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (onCreateOneTime(oneTimeTitle)) {
                            addingOneTime = false
                            oneTimeTitle = ""
                        }
                    },
                    enabled = oneTimeTitle.isNotBlank(),
                    modifier = Modifier.testTag("save-one-time"),
                ) { Text(stringResource(R.string.add)) }
            },
            dismissButton = { TextButton(onClick = { addingOneTime = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    pendingRemoval?.let { task ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text(stringResource(R.string.remove_one_time_entry)) },
            text = { Text(stringResource(R.string.remove_one_time_message, task.title)) },
            confirmButton = {
                TextButton(onClick = { onRemoveOneTime(task.id); pendingRemoval = null }) {
                    Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { PageHeader("", stringResource(R.string.today), stringResource(R.string.summary_join, localizedDate(date, FormatStyle.MEDIUM), count), "remaining-count", onAbout) }
        item {
            OutlinedButton(
                onClick = { oneTimeTitle = ""; addingOneTime = true },
                modifier = Modifier.fillMaxWidth().testTag("add-one-time"),
            ) { Text(stringResource(R.string.add_one_time_task)) }
        }
        if (pausedOneTimeTasks.isNotEmpty()) {
            item {
                Text(stringResource(R.string.paused_one_time_entries), color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            items(pausedOneTimeTasks, key = { "paused-" + it.id }) { task ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(task.title, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { onResumeOneTime(task.id) }) { Text(stringResource(R.string.resume)) }
                        TextButton(onClick = { pendingRemoval = task }) {
                            Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        if (cards.isEmpty()) {
            item { EmptyBoard() }
        } else {
            item {
                Text(stringResource(R.string.slide_left_to_skip_right_for_done),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = .68f), fontSize = 14.sp)
            }
            items(cards, key = { it.id }) { card -> SwipeableTaskCard(card, onCommand) }
        }
    }
}

@Composable
private fun PlanScreen(
    tasks: List<PlannedTask>,
    onAbout: (MoreScreen) -> Unit,
    onAdd: () -> Unit,
    onEdit: (PlannedTask) -> Unit,
    onSetActive: (String, Boolean) -> Unit,
    onMove: (String, Int) -> Unit,
    onRemove: (String) -> Unit,
) {
    val moveUpLabel = stringResource(R.string.move_up)
    val moveDownLabel = stringResource(R.string.move_down)
    var pendingRemoval by remember { mutableStateOf<PlannedTask?>(null) }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val currentOnMove by rememberUpdatedState(onMove)
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragPointerY by remember { mutableFloatStateOf(0f) }
    var dragGrabOffset by remember { mutableFloatStateOf(0f) }
    var draggedItemHeight by remember { mutableIntStateOf(0) }
    var dragTargetIndex by remember { mutableIntStateOf(-1) }

    fun targetIndexAt(y: Float): Int {
        val visible = listState.layoutInfo.visibleItemsInfo
        return visible.firstOrNull { y < it.offset + it.size / 2f }?.index
            ?: visible.lastOrNull()?.index ?: -1
    }

    fun finishDrag(save: Boolean) {
        val id = draggingId
        if (save && id != null && dragTargetIndex >= 0) {
            val from = tasks.indexOfFirst { it.id == id }
            if (from >= 0 && from != dragTargetIndex) currentOnMove(id, dragTargetIndex - from)
        }
        draggingId = null
        dragTargetIndex = -1
    }

    LaunchedEffect(draggingId) {
        while (draggingId != null) {
            val edge = with(density) { 64.dp.toPx() }
            val end = listState.layoutInfo.viewportEndOffset.toFloat()
            val scroll = when {
                dragPointerY < edge && listState.canScrollBackward -> -24f
                dragPointerY > end - edge && listState.canScrollForward -> 24f
                else -> 0f
            }
            if (scroll != 0f) {
                listState.scrollBy(scroll)
                dragTargetIndex = targetIndexAt(dragPointerY)
            }
            delay(16)
        }
    }

    pendingRemoval?.let { task ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text(stringResource(R.string.remove_from_plan)) },
            text = { Text(stringResource(R.string.remove_plan_message, task.title)) },
            confirmButton = {
                TextButton(onClick = { onRemove(task.id); pendingRemoval = null },
                    modifier = Modifier.testTag("confirm-remove")) {
                    Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp)) {
        PageHeader(stringResource(R.string.plan_text), stringResource(R.string.your_plans), quantity(R.plurals.planned_entries, tasks.size), onAbout = onAbout)
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().testTag("add-entry")) {
            Text(stringResource(R.string.add_task))
        }
        Spacer(Modifier.height(12.dp))
        if (tasks.isEmpty()) {
            Text(stringResource(R.string.no_plans_yet), color = MaterialTheme.colorScheme.onBackground.copy(alpha = .68f))
        } else {
            Text(stringResource(R.string.reorder_hint), color = MaterialTheme.colorScheme.onBackground.copy(alpha = .68f), fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().pointerInput(tasks) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { position ->
                            val item = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                position.y >= it.offset && position.y < it.offset + it.size
                            }
                            if (item != null && item.index in tasks.indices) {
                                draggingId = tasks[item.index].id
                                dragPointerY = position.y
                                dragGrabOffset = position.y - item.offset
                                draggedItemHeight = item.size
                                dragTargetIndex = item.index
                            }
                        },
                        onDrag = { change, _ ->
                            if (draggingId != null) {
                                change.consume()
                                dragPointerY = change.position.y
                                dragTargetIndex = targetIndexAt(dragPointerY)
                            }
                        },
                        onDragEnd = { finishDrag(true) },
                        onDragCancel = { finishDrag(false) },
                    )
                },
                state = listState,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(tasks, key = { _, task -> task.id }) { index, task ->
                    var taskMenuOpen by remember(task.id) { mutableStateOf(false) }
                    val editLabel = stringResource(R.string.edit)
                    val optionsLabel = stringResource(R.string.task_options, task.title)
                    val activeLabel = stringResource(R.string.task_active_accessibility, task.title)
                    Card(
                        modifier = Modifier
                            .alpha(if (draggingId == task.id) .25f else 1f)
                            .testTag("plan-" + task.id)
                            .clickable(onClickLabel = editLabel) { onEdit(task) }
                            .semantics {
                                customActions = buildList {
                                    if (index > 0) add(CustomAccessibilityAction(moveUpLabel) {
                                        onMove(task.id, -1)
                                        true
                                    })
                                    if (index < tasks.lastIndex) add(CustomAccessibilityAction(moveDownLabel) {
                                        onMove(task.id, 1)
                                        true
                                    })
                                }
                            },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = if (draggingId != null && dragTargetIndex == index && draggingId != task.id)
                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Icon(painterResource(R.drawable.ic_drag_handle), contentDescription = null,
                                    modifier = Modifier.padding(end = 8.dp).size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Column(Modifier.weight(1f)) {
                                    Text(task.title, color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                                    Text(task.scheduleSummary(), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .68f))
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Switch(checked = task.active, enabled = !task.resolved,
                                        modifier = Modifier.semantics { contentDescription = activeLabel },
                                        onCheckedChange = { onSetActive(task.id, it) })
                                    Text(stringResource(if (task.active) R.string.active else R.string.paused),
                                        style = MaterialTheme.typography.labelSmall)
                                }
                                Box {
                                    IconButton(onClick = { taskMenuOpen = true }, modifier = Modifier.testTag("task-options-" + task.id)) {
                                        Text("⋮", fontSize = 22.sp, modifier = Modifier.semantics {
                                            contentDescription = optionsLabel
                                        })
                                    }
                                    DropdownMenu(expanded = taskMenuOpen, onDismissRequest = { taskMenuOpen = false }) {
                                        DropdownMenuItem(text = { Text(stringResource(R.string.edit)) },
                                            onClick = { taskMenuOpen = false; onEdit(task) },
                                            modifier = Modifier.testTag("edit-" + task.id))
                                        DropdownMenuItem(text = { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) },
                                            onClick = { taskMenuOpen = false; pendingRemoval = task },
                                            modifier = Modifier.testTag("remove-" + task.id))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            tasks.firstOrNull { it.id == draggingId }?.let { dragged ->
                Card(
                    modifier = Modifier.fillMaxWidth()
                        .offset { IntOffset(0, (dragPointerY - dragGrabOffset).roundToInt()) }
                        .height(with(density) { draggedItemHeight.toDp() }),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                ) {
                    Column(Modifier.fillMaxSize().padding(16.dp)) {
                        Text(dragged.title, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        Text(dragged.scheduleSummary(), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .68f))
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun PlannedTask.scheduleSummary(): String {
    val cadence = when (schedule.kind) {
        ScheduleKind.ONCE -> stringResource(R.string.one_time)
        ScheduleKind.DAILY -> stringResource(R.string.routine_cadence,
            if (schedule.interval == 1) stringResource(R.string.daily) else stringResource(R.string.every_days, schedule.interval))
        ScheduleKind.WEEKLY_DAYS -> stringResource(R.string.routine_cadence,
            if (schedule.interval == 1) stringResource(R.string.weekly) else stringResource(R.string.every_weeks, schedule.interval))
        ScheduleKind.ONCE_PER_WEEK -> stringResource(R.string.until_decided_cadence,
            if (schedule.interval == 1) stringResource(R.string.every_week) else stringResource(R.string.every_weeks, schedule.interval))
    }
    val withDays = if (schedule.kind == ScheduleKind.WEEKLY_DAYS || schedule.kind == ScheduleKind.ONCE_PER_WEEK)
        stringResource(R.string.summary_join, cadence, schedule.days.daySelectionLabel()) else cadence
    return if (resolved) stringResource(R.string.summary_join, withDays, stringResource(R.string.resolved)) else withDays
}

@Composable
private fun Set<DayOfWeek>.daySelectionLabel(): String = when (this) {
    allWeekDays -> stringResource(R.string.any_day)
    weekdays -> stringResource(R.string.weekdays)
    setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) -> stringResource(R.string.weekend)
    else -> {
        val locale = LocalConfiguration.current.locales[0]
        DayOfWeek.entries.filter { it in this }.joinToString(", ") { it.getDisplayName(java.time.format.TextStyle.SHORT, locale) }
    }
}

@Composable
private fun localizedDate(date: LocalDate, style: FormatStyle): String =
    date.format(DateTimeFormatter.ofLocalizedDate(style).withLocale(LocalConfiguration.current.locales[0]))

@Composable
private fun quantity(id: Int, count: Int): String = LocalContext.current.resources.getQuantityString(id, count, count)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanEditor(
    task: PlannedTask?,
    currentDate: LocalDate,
    onCancel: () -> Unit,
    onSave: (String, TaskSchedule) -> Unit,
    introduction: (@Composable () -> Unit)? = null,
    saveLabel: String? = null,
    requiredMode: PlanMode? = null,
) {
    var title by rememberSaveable(task?.id) { mutableStateOf(task?.title ?: "") }
    var mode by rememberSaveable(task?.id) {
        mutableStateOf(when (task?.schedule?.kind) {
            ScheduleKind.ONCE -> PlanMode.ONE_TIME
            ScheduleKind.ONCE_PER_WEEK -> PlanMode.UNTIL_DECIDED
            else -> PlanMode.ROUTINE
        })
    }
    var routineCadence by rememberSaveable(task?.id) {
        mutableStateOf(
            if (task?.schedule?.kind == ScheduleKind.WEEKLY_DAYS) ScheduleKind.WEEKLY_DAYS else ScheduleKind.DAILY
        )
    }
    var interval by rememberSaveable(task?.id) { mutableIntStateOf(task?.schedule?.interval ?: 1) }
    var days by rememberSaveable(task?.id) { mutableStateOf(task?.schedule?.days ?: weekdays) }
    var startsOn by rememberSaveable(task?.id) { mutableStateOf(task?.schedule?.startsOn ?: currentDate) }
    val kind = when (mode) {
        PlanMode.ROUTINE -> routineCadence
        PlanMode.UNTIL_DECIDED -> ScheduleKind.ONCE_PER_WEEK
        PlanMode.ONE_TIME -> ScheduleKind.ONCE
    }
    val scheduleValid = kind == ScheduleKind.ONCE || kind == ScheduleKind.DAILY || days.isNotEmpty()
    val intervalOptions = if (kind == ScheduleKind.DAILY) 1..7 else 1..4
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val cancelButton: @Composable () -> Unit = {
        TextButton(onClick = onCancel, modifier = Modifier.testTag("cancel-edit")) {
            Text(stringResource(R.string.cancel))
        }
    }
    val titleField: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text(stringResource(R.string.what_do_you_want_to_do)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                focusManager.clearFocus()
                keyboardController?.hide()
            }),
            singleLine = true,
            modifier = modifier.testTag("task-title"),
        )
    }
    val saveButton: @Composable (Modifier) -> Unit = { modifier ->
        Button(
            onClick = {
                focusManager.clearFocus()
                keyboardController?.hide()
                onSave(title.trim(), TaskSchedule(kind, interval, days, startsOn))
            },
            enabled = title.isNotBlank() && scheduleValid && (requiredMode == null || mode == requiredMode),
            modifier = modifier.testTag(if (task == null) "add-task" else "save-task"),
        ) { Text(saveLabel ?: if (task == null) stringResource(R.string.add_task) else stringResource(R.string.save_changes)) }
    }
    val requiredTypeHint: @Composable () -> Unit = {
        if (requiredMode != null && mode != requiredMode) {
            Text(stringResource(R.string.guide_choose_type, stringResource(requiredMode.label)),
                modifier = Modifier.testTag("guide-required-type"))
        }
    }

    Column(
        Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp, vertical = if (landscape) 8.dp else 16.dp),
    ) {
        if (landscape) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                cancelButton()
                titleField(Modifier.weight(1f))
                saveButton(Modifier)
            }
        } else {
            cancelButton()
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (landscape) {
                Spacer(Modifier.height(16.dp))
                requiredTypeHint()
            }
            introduction?.invoke()
            PageHeader(stringResource(R.string.plan_text), if (task == null) stringResource(R.string.new_task) else stringResource(R.string.edit_task), stringResource(R.string.plan_editor_hint))
            if (!landscape) {
                Spacer(Modifier.height(16.dp))
                titleField(Modifier.fillMaxWidth())
            }
            Text(stringResource(R.string.type), modifier = Modifier.padding(top = 14.dp), fontWeight = FontWeight.Bold)
            FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlanMode.entries.forEach { candidate ->
                    FilterChip(
                        selected = mode == candidate,
                        onClick = {
                            if (mode != candidate) {
                                mode = candidate
                                interval = 1
                                days = weekdays
                                startsOn = currentDate
                            }
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        },
                        label = { Text(stringResource(candidate.label)) },
                        modifier = Modifier.testTag("mode-" + candidate.name.lowercase()),
                    )
                }
            }
            Text(
                when (mode) {
                    PlanMode.ROUTINE -> stringResource(R.string.routine_explanation)
                    PlanMode.UNTIL_DECIDED -> stringResource(R.string.until_decided_explanation)
                    PlanMode.ONE_TIME -> stringResource(R.string.one_time_explanation)
                },
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = .68f),
            )
            if (mode == PlanMode.ROUTINE) {
                Text(stringResource(R.string.schedule), modifier = Modifier.padding(top = 12.dp), fontWeight = FontWeight.Bold)
                FlowRow(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(ScheduleKind.DAILY, ScheduleKind.WEEKLY_DAYS).forEach { candidate ->
                        FilterChip(
                            selected = routineCadence == candidate,
                            onClick = {
                                if (routineCadence != candidate) {
                                    routineCadence = candidate
                                    interval = 1
                                    days = weekdays
                                    startsOn = currentDate
                                }
                            },
                            label = { Text(stringResource(if (candidate == ScheduleKind.DAILY) R.string.daily else R.string.weekly)) },
                            modifier = Modifier.testTag("repeat-" + candidate.name.lowercase()),
                        )
                    }
                }
            }
            if (mode != PlanMode.ONE_TIME) {
                Text(if (kind == ScheduleKind.DAILY) stringResource(R.string.every_how_many_days) else stringResource(R.string.every_how_many_weeks),
                    modifier = Modifier.padding(top = 12.dp), fontWeight = FontWeight.Bold)
                FlowRow(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    intervalOptions.forEach { candidate ->
                        FilterChip(
                            selected = interval == candidate,
                            onClick = {
                                if (interval != candidate && candidate == 1) startsOn = currentDate
                                interval = candidate
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            },
                            label = { Text(candidate.toString()) },
                            modifier = Modifier
                                .testTag("repeat-interval-$candidate")
                                .semantics {
                                    contentDescription = context.getString(
                                        if (kind == ScheduleKind.DAILY) R.string.every_days else R.string.every_weeks, candidate)
                                },
                        )
                    }
                }
                if (interval !in intervalOptions) {
                    Text(if (kind == ScheduleKind.DAILY) stringResource(R.string.long_days_interval, interval)
                        else stringResource(R.string.long_weeks_interval, interval),
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = .68f))
                }
                if (kind != ScheduleKind.DAILY) {
                    Text(stringResource(R.string.days), modifier = Modifier.padding(top = 12.dp), fontWeight = FontWeight.Bold)
                    Text(
                        stringResource(if (kind == ScheduleKind.WEEKLY_DAYS) R.string.weekly_days_hint else R.string.until_decided_days_hint),
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = .68f),
                    )
                    FlowRow(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(stringResource(R.string.any_day) to allWeekDays, stringResource(R.string.weekdays) to weekdays,
                            stringResource(R.string.weekend) to setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)).forEach { (label, selection) ->
                            FilterChip(
                                selected = days == selection,
                                onClick = { days = selection },
                                label = { Text(label) },
                            )
                        }
                    }
                    FlowRow(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DayOfWeek.entries.forEach { day ->
                            FilterChip(
                                selected = day in days,
                                onClick = { days = if (day in days) days - day else days + day },
                                label = { Text(day.getDisplayName(java.time.format.TextStyle.SHORT, LocalConfiguration.current.locales[0])) },
                                modifier = Modifier.testTag("day-" + day.name.lowercase()),
                            )
                        }
                    }
                    if (days.isEmpty()) Text(stringResource(R.string.select_at_least_one_day), color = MaterialTheme.colorScheme.error)
                }
                if (interval > 1) {
                    TextButton(onClick = {
                        DatePickerDialog(context, { _, year, month, day ->
                            startsOn = LocalDate.of(year, month + 1, day)
                        }, startsOn.year, startsOn.monthValue - 1, startsOn.dayOfMonth).show()
                    }, modifier = Modifier.testTag("repeat-start")) {
                        Text(stringResource(if (kind == ScheduleKind.DAILY) R.string.first_active_day else R.string.first_active_week,
                            localizedDate(startsOn, FormatStyle.MEDIUM)))
                    }
                }
            }
            if (scheduleValid) Text(schedulePreview(TaskSchedule(kind, interval, days, startsOn)),
                modifier = Modifier.padding(top = 12.dp).testTag("schedule-preview"),
                style = MaterialTheme.typography.bodySmall)
        }
        if (!landscape) {
            Spacer(Modifier.height(12.dp))
            requiredTypeHint()
            saveButton(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun schedulePreview(schedule: TaskSchedule): String {
    if (schedule.kind == ScheduleKind.ONCE) return stringResource(R.string.one_time_explanation)
    val cadence = if (schedule.kind == ScheduleKind.DAILY) {
        if (schedule.interval == 1) stringResource(R.string.daily) else stringResource(R.string.every_days, schedule.interval)
    } else stringResource(R.string.summary_join,
        if (schedule.interval == 1) stringResource(R.string.every_week) else stringResource(R.string.every_weeks, schedule.interval),
        if (schedule.days.isEmpty()) stringResource(R.string.select_at_least_one_day) else schedule.days.daySelectionLabel())
    val outcome = stringResource(if (schedule.kind == ScheduleKind.ONCE_PER_WEEK) R.string.preview_week else R.string.preview_each_day, cadence)
    return if (schedule.interval > 1) stringResource(R.string.summary_join, outcome,
        stringResource(if (schedule.kind == ScheduleKind.DAILY) R.string.first_active_day else R.string.first_active_week,
            localizedDate(schedule.startsOn, FormatStyle.MEDIUM))) else outcome
}

@Composable
private fun ReviewScreen(
    state: SlidingTasksState,
    today: LocalDate,
    onAbout: ((MoreScreen) -> Unit)? = null,
    introduction: (@Composable () -> Unit)? = null,
    conclusion: (@Composable () -> Unit)? = null,
) {
    val review = remember(state.cards, state.tasks, today) { reviewInsights(state, today) }
    var expandedDay by remember { mutableStateOf<LocalDate?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("review-list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        introduction?.let { item { it() } }
        item {
            PageHeader(stringResource(R.string.review_text), stringResource(R.string.your_recent_patterns), stringResource(R.string.review_intro), onAbout = onAbout)
        }
        item {
            ReviewMetricCard(
                title = stringResource(R.string.this_week),
                headline = if (review.week.closed + review.week.open == 0) stringResource(R.string.no_cards_yet) else
                    quantity(R.plurals.done_count, review.week.done),
                detail = listOf(quantity(R.plurals.skipped_count, review.week.skipped),
                    quantity(R.plurals.missed_count, review.week.missed),
                    quantity(R.plurals.still_open_count, review.week.open)).joinToString(" · "),
                tag = "review-week",
            )
        }
        if (review.mostMissed == null && review.mostSkipped == null && review.mostDone == null && review.trend == null) {
            item { Text(stringResource(R.string.review_learning), style = MaterialTheme.typography.bodyMedium) }
        } else {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("review-patterns"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.last_14_full_days), color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold, letterSpacing = 1.sp, fontSize = 12.sp)
                        ReviewPatternRow(stringResource(R.string.missed_most), review.mostMissed, stringResource(R.string.no_clear_pattern_yet), R.string.pattern_missed)
                        HorizontalDivider()
                        ReviewPatternRow(stringResource(R.string.most_often_skipped), review.mostSkipped, stringResource(R.string.none_recently), R.string.pattern_skipped)
                        HorizontalDivider()
                        ReviewPatternRow(stringResource(R.string.kept_up_with), review.mostDone, stringResource(R.string.not_enough_days), R.string.pattern_done)
                    }
                }
            }
            item {
                val trend = review.trend
                ReviewMetricCard(
                    title = stringResource(R.string.recent_direction),
                    headline = if (trend == null) stringResource(R.string.not_enough_history_yet) else
                        stringResource(R.string.trend_compare, trend.recent.donePercent, trend.previous.donePercent),
                    detail = if (trend == null) stringResource(R.string.trend_insufficient_cards) else
                        stringResource(R.string.trend_description),
                    tag = "review-trend",
                )
            }
        }
        if (review.days.isNotEmpty()) item {
            Text(stringResource(R.string.recent_days), color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
        if (review.days.isNotEmpty()) {
            items(review.days, key = { it.first.toString() }) { (date, cards) ->
                val expanded = expandedDay == date
                Card(
                    onClick = { expandedDay = if (expanded) null else date },
                    modifier = Modifier.fillMaxWidth().testTag("review-day-" + date),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(localizedDate(date, FormatStyle.MEDIUM),
                                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(if (expanded) stringResource(R.string.hide) else stringResource(R.string.show),
                                color = MaterialTheme.colorScheme.primary)
                        }
                        val counts = cards.groupingBy { it.status }.eachCount()
                        Text(
                            (listOf(quantity(R.plurals.done_count, counts[CardStatus.DONE] ?: 0),
                                quantity(R.plurals.skipped_count, counts[CardStatus.DISMISSED] ?: 0),
                                quantity(R.plurals.missed_count, counts[CardStatus.MISSED] ?: 0)) +
                                if ((counts[CardStatus.PENDING] ?: 0) > 0) listOf(quantity(R.plurals.open_count, counts[CardStatus.PENDING] ?: 0)) else emptyList()).joinToString(" · "),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .68f),
                        )
                        if (expanded) {
                            HorizontalDivider()
                            cards.forEach { card ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(card.title, modifier = Modifier.weight(1f),
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(card.status.reviewLabel(), color = MaterialTheme.colorScheme.primary,
                                        fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        conclusion?.let { item { it() } }
    }
}

@Composable
private fun ReviewMetricCard(title: String, headline: String, detail: String, tag: String) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag(tag),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold, letterSpacing = 1.sp, fontSize = 12.sp)
            Text(headline, color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
            Text(detail, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .68f))
        }
    }
}

@Composable
private fun ReviewPatternRow(label: String, pattern: ReviewPattern?, empty: String, measure: Int) {
    Column {
        Text(label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .68f), fontSize = 13.sp)
        Text(pattern?.title ?: empty, color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold)
        if (pattern != null) Text(
            stringResource(R.string.pattern_count, pattern.matching, pattern.total, stringResource(measure)),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .68f), fontSize = 13.sp,
        )
    }
}

@Composable
private fun CardStatus.reviewLabel() = when (this) {
    CardStatus.PENDING -> stringResource(R.string.open)
    CardStatus.DONE -> stringResource(R.string.done)
    CardStatus.DISMISSED -> stringResource(R.string.skipped)
    CardStatus.MISSED -> stringResource(R.string.missed)
}

@Composable
private fun SkipScope.localizedLabel(): String = stringResource(when (this) {
    SkipScope.TODAY -> R.string.skip_today
    SkipScope.WEEK -> R.string.skip_this_week
    SkipScope.TASK -> R.string.skip_task
})

@Composable
private fun SwipeableTaskCard(card: TaskCard, onCommand: (CardCommand) -> Unit) {
    val skipLabel = card.skipScope.localizedLabel()
    val markDoneLabel = stringResource(R.string.mark_done)
    var offsetX by remember(card.id) { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val currentOnCommand by rememberUpdatedState(onCommand)
    var cardWidth by remember(card.id) { mutableFloatStateOf(0f) }
    val progress = if (cardWidth == 0f) 0f else (offsetX / (cardWidth * .28f)).coerceIn(-1f, 1f)
    Box(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 24.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.done), color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Black, modifier = Modifier.alpha(progress.coerceAtLeast(0f)))
            Text(skipLabel.uppercase(LocalConfiguration.current.locales[0]), color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Black, modifier = Modifier.alpha((-progress).coerceAtLeast(0f)))
        }
        TaskCardView(
            card,
            Modifier.testTag("card-${card.id}")
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(markDoneLabel) { currentOnCommand(CardCommand.Complete(card.id)); true },
                        CustomAccessibilityAction(skipLabel) { currentOnCommand(CardCommand.Dismiss(card.id)); true },
                    )
                }
                .onSizeChanged { cardWidth = it.width.toFloat() }
                .graphicsLayer { translationX = offsetX }
                .pointerInput(card.id, cardWidth) {
                    detectHorizontalDragGestures(
                        onDragStart = { currentOnCommand(CardCommand.Touch(card.id)) },
                        onHorizontalDrag = { change, amount -> change.consume(); offsetX += amount },
                        onDragCancel = { scope.launch { animate(offsetX, 0f, animationSpec = tween(180)) { value, _ -> offsetX = value } } },
                        onDragEnd = {
                            scope.launch {
                                val decision = slideDecision(offsetX, cardWidth)
                                if (decision == null) animate(offsetX, 0f, animationSpec = tween(180)) { value, _ -> offsetX = value }
                                else {
                                    val target = if (decision == SlideDecision.COMPLETE) cardWidth * 1.25f else -cardWidth * 1.25f
                                    animate(offsetX, target, animationSpec = tween(180)) { value, _ -> offsetX = value }
                                    currentOnCommand(if (decision == SlideDecision.COMPLETE) CardCommand.Complete(card.id) else CardCommand.Dismiss(card.id))
                                }
                            }
                        },
                    )
                },
        )
    }
}

@Composable
private fun TaskCardView(card: TaskCard, modifier: Modifier = Modifier) {
    val skipLabel = card.skipScope.localizedLabel()
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(card.title, color = MaterialTheme.colorScheme.onSurface, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.summary_join, card.planLabel(), skipLabel),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .68f), fontSize = 14.sp)
        }
    }
}

@Composable
private fun TaskCard.planLabel(): String = when {
    type == TaskType.ONE_TIME -> stringResource(R.string.one_time)
    skipScope == SkipScope.WEEK -> stringResource(R.string.until_decided)
    else -> stringResource(R.string.routine)
}

@Composable
private fun EmptyBoard() {
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(24.dp)).padding(28.dp)) {
        Column {
            Text(stringResource(R.string.all_clear), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.the_present_is_handled), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .72f), fontSize = 17.sp)
        }
    }
}


@Composable
private fun PracticeGuide(
    step: Int,
    date: LocalDate,
    importError: String?,
    hasUserData: Boolean,
    onStep: (Int) -> Unit,
    preferences: SharedPreferences,
    onSkip: () -> Unit,
    onRestore: () -> Unit,
    onFinish: () -> Unit,
    onGoToToday: () -> Unit,
) {
    val context = LocalContext.current
    val codec = remember { LocalTaskStore(context.applicationContext) }
    var planExercise by remember { mutableIntStateOf(preferences.getInt("plan_exercise", 0).coerceIn(0, 2)) }
    val requiredMode = PlanMode.entries[planExercise]
    var practicePlan by remember {
        mutableStateOf(preferences.getString("practice_plan", null)?.let { raw ->
            runCatching { codec.readImport(raw).tasks.single().takeIf { it.id == "practice-plan-$planExercise" } }.getOrNull()
        })
    }
    var planEditing by remember { mutableStateOf(preferences.getBoolean("plan_editing", false)) }
    fun editPlan(editing: Boolean) {
        preferences.edit().putBoolean("plan_editing", editing).apply()
        planEditing = editing
    }
    fun changePlanExercise(index: Int) {
        preferences.edit().putInt("plan_exercise", index).remove("practice_plan").remove("plan_editing").apply()
        planExercise = index
        practicePlan = null
        planEditing = false
    }
    // Guide progress has its own preferences; no demo data enters LocalTaskStore or its backups.
    var decisions by remember {
        mutableStateOf(preferences.getString("decisions", "").orEmpty().split(",").filter { it.isNotEmpty() })
    }
    fun decide(next: List<String>) {
        preferences.edit().putString("decisions", next.joinToString(",")).apply()
        decisions = next
    }
    var dayPassed by remember { mutableStateOf(preferences.getBoolean("day_passed", false)) }
    fun changeDayPassed(passed: Boolean) {
        preferences.edit().putBoolean("day_passed", passed).apply()
        dayPassed = passed
    }
    fun startSliding() {
        decide(emptyList())
        changeDayPassed(false)
        onStep(2)
    }
    fun goBack() {
        when {
            step == 1 && planEditing -> editPlan(false)
            step == 1 && planExercise > 0 -> changePlanExercise(planExercise - 1)
            step == 1 && hasUserData -> onSkip()
            step == 3 -> startSliding()
            else -> onStep(step - 1)
        }
    }
    BackHandler(enabled = step > 0) { goBack() }

    val practiceDate = remember {
        LocalDate.parse(preferences.getString("date", null) ?: date.toString().also {
            preferences.edit().putString("date", it).apply()
        })
    }
    val titles = listOf(stringResource(R.string.guide_example_routine),
        stringResource(R.string.guide_example_week), stringResource(R.string.guide_example_once))
    val demo = remember(titles, decisions, practiceDate, dayPassed) { practiceGuideState(practiceDate, titles, decisions, dayPassed) }
    fun resolvePractice(cardId: String, outcome: CardStatus) {
        if (demo.cards.getOrNull(decisions.size)?.id == cardId) decide(decisions + outcome.name)
    }
    val explanations = listOf(R.string.routine_explanation, R.string.until_decided_explanation, R.string.one_time_explanation)
    val planInstructions = listOf(R.string.guide_plan_routine, R.string.guide_plan_week, R.string.guide_plan_once)
    val actionHints = listOf(R.string.guide_slide_done, R.string.guide_slide_skip, R.string.guide_slide_choice)

    Column(Modifier.fillMaxSize().testTag("practice-guide")) {
        if (step > 0) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.guide_progress, step), modifier = Modifier.weight(1f))
                TextButton(onClick = { goBack() }, modifier = Modifier.testTag("guide-back")) {
                    Text(stringResource(R.string.back))
                }
                TextButton(onClick = onSkip, modifier = Modifier.testTag("skip-guide")) {
                    Text(stringResource(R.string.guide_skip))
                }
            }
        }
        if (step == 3) {
            ReviewScreen(demo, demo.activeDate ?: practiceDate, introduction = {
                Text(stringResource(R.string.guide_review_practice))
            }, conclusion = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.guide_complete))
                    Button(onClick = onFinish, modifier = Modifier.fillMaxWidth().testTag("finish-guide")) {
                        Text(stringResource(if (hasUserData) R.string.guide_back_to_tasks else R.string.guide_create_first))
                    }
                    TextButton(onClick = onGoToToday, modifier = Modifier.fillMaxWidth().testTag("guide-go-to-today")) {
                        Text(stringResource(R.string.guide_go_to_today))
                    }
                }
            })
        } else if (step == 1 && planEditing) {
            PlanEditor(
                task = practicePlan,
                currentDate = practiceDate,
                introduction = {
                    Text(stringResource(R.string.guide_exercise, planExercise + 1, stringResource(requiredMode.label)),
                        style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(planInstructions[planExercise]), modifier = Modifier.padding(vertical = 16.dp))
                },
                saveLabel = stringResource(R.string.guide_save_plan),
                requiredMode = requiredMode,
                onCancel = { editPlan(false) },
                onSave = { title, schedule ->
                    val planned = PlannedTask("practice-plan-$planExercise", title,
                        if (schedule.kind == ScheduleKind.ONCE) TaskType.ONE_TIME else TaskType.ROUTINE,
                        schedule, active = true, createdOn = practiceDate)
                    preferences.edit().putInt("plan_exercise", planExercise).putString("practice_plan",
                        codec.export(SlidingTasksState(tasks = listOf(planned)))).apply()
                    practicePlan = planned
                    editPlan(false)
                },
            )
        } else {
            val guideScrollState = key(step, planExercise) { rememberScrollState() }
            Column(
                Modifier.fillMaxSize().verticalScroll(guideScrollState).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(when (step) {
                    0 -> R.string.guide_welcome
                    1 -> R.string.guide_types_title
                    else -> R.string.guide_practice_title
                }), style = MaterialTheme.typography.headlineMedium)
                if (step > 0) Text(stringResource(R.string.guide_practice_safe))
                when (step) {
                    0 -> {
                        Text(stringResource(R.string.guide_welcome_hint))
                        Button(onClick = { onStep(1) }, modifier = Modifier.fillMaxWidth().testTag("learn-guide")) {
                            Text(stringResource(R.string.guide_learn))
                        }
                        OutlinedButton(onClick = onSkip, modifier = Modifier.fillMaxWidth().testTag("start-without-guide")) {
                            Text(stringResource(R.string.guide_start))
                        }
                        OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth().testTag("guide-restore")) {
                            Text(stringResource(R.string.guide_restore))
                        }
                        importError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("guide-restore-error")) }
                    }
                    1 -> {
                        Text(stringResource(R.string.guide_exercise, planExercise + 1, stringResource(requiredMode.label)),
                            style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("plan-exercise"))
                        Text(stringResource(explanations[planExercise]))
                        if (practicePlan == null) Text(stringResource(planInstructions[planExercise]))
                        practicePlan?.let { planned ->
                            Card(modifier = Modifier.fillMaxWidth().testTag("practice-plan-result")) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(planned.title, style = MaterialTheme.typography.titleLarge)
                                    Text(planned.scheduleSummary())
                                    Text(schedulePreview(planned.schedule))
                                }
                            }
                            Text(stringResource(if (planExercise == 2) R.string.guide_plan_next else R.string.guide_plan_accomplished))
                        }
                        Button(onClick = { editPlan(true) }, modifier = Modifier.fillMaxWidth().testTag("guide-plan")) {
                            Text(stringResource(if (practicePlan == null) R.string.guide_try_plan else R.string.guide_edit_plan))
                        }
                        if (practicePlan != null) {
                            Button(onClick = {
                                if (planExercise < 2) changePlanExercise(planExercise + 1) else startSliding()
                            }, modifier = Modifier.fillMaxWidth().testTag(if (planExercise < 2) "guide-next-plan" else "guide-practice")) {
                                Text(stringResource(if (planExercise < 2) R.string.guide_next_exercise else R.string.guide_try_sliding))
                            }
                        }
                    }
                    2 -> {
                        val card = if (dayPassed) null else demo.cards.getOrNull(decisions.size)
                        if (card != null) {
                            Text(stringResource(actionHints[decisions.size]))
                            Text(stringResource(explanations[decisions.size]))
                            SwipeableTaskCard(card) { command ->
                                if (command !is CardCommand.Touch) {
                                    resolvePractice(command.cardId, if (command is CardCommand.Complete) CardStatus.DONE else CardStatus.DISMISSED)
                                }
                            }
                            Text(stringResource(R.string.guide_miss_hint))
                            OutlinedButton(onClick = { changeDayPassed(true) },
                                modifier = Modifier.fillMaxWidth().testTag("practice-let-day-pass")) {
                                Text(stringResource(R.string.guide_let_day_pass))
                            }
                        } else {
                            Text(stringResource(if (dayPassed) R.string.guide_day_passed else R.string.guide_practice_complete))
                        }
                        if (decisions.isNotEmpty()) {
                            val last = demo.cards[decisions.lastIndex]
                            Text(stringResource(R.string.summary_join, last.title, if (last.status == CardStatus.DONE) stringResource(R.string.done) else last.skipScope.localizedLabel()),
                                modifier = Modifier.testTag("practice-result"))
                        }
                        if (dayPassed || decisions.isNotEmpty()) {
                            TextButton(onClick = {
                                if (dayPassed) changeDayPassed(false) else decide(decisions.dropLast(1))
                            }, modifier = Modifier.testTag("practice-undo")) {
                                Text(stringResource(R.string.undo))
                            }
                        }
                        Button(onClick = { onStep(3) }, enabled = dayPassed || decisions.size == 3,
                            modifier = Modifier.fillMaxWidth().testTag("guide-review")) { Text(stringResource(R.string.guide_see_review)) }
                    }
                }
            }
        }
    }
}
