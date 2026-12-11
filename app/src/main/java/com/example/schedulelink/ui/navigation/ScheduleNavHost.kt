package com.example.schedulelink.ui.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.schedulelink.data.DeletedSchedule
import com.example.schedulelink.reminder.ReminderScheduler
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.schedulelink.data.ChecklistRepository
import com.example.schedulelink.data.FamilyRepository
import com.example.schedulelink.ui.checklist.ChecklistListScreen
import com.example.schedulelink.ui.checklist.ChecklistScreen
import com.example.schedulelink.data.GoalRepository
import com.example.schedulelink.data.MilestoneRepository
import com.example.schedulelink.data.PhotoStorageRepository
import com.example.schedulelink.data.ScheduleRepository
import com.example.schedulelink.data.TagRepository
import com.example.schedulelink.data.TodoRepository
import com.example.schedulelink.ui.AppViewModelFactory
import com.example.schedulelink.ui.plan.PlanTableScreen
import com.example.schedulelink.ui.search.ScheduleSearchScreen
import com.example.schedulelink.ui.search.ScheduleSearchViewModel
import com.example.schedulelink.ui.plan.PlanTableViewModel
import com.example.schedulelink.ui.auth.FamilySettingsScreen
import com.example.schedulelink.ui.detail.ScheduleDetailScreen
import com.example.schedulelink.ui.detail.ScheduleDetailViewModel
import com.example.schedulelink.ui.edit.ScheduleEditScreen
import com.example.schedulelink.ui.edit.ScheduleEditViewModel
import com.example.schedulelink.ui.flow.WholeTreeFlowScreen
import com.example.schedulelink.ui.flow.WholeTreeViewModel
import com.example.schedulelink.ui.goal.GoalDetailScreen
import com.example.schedulelink.ui.goal.GoalDetailViewModel
import com.example.schedulelink.ui.goal.GoalEditScreen
import com.example.schedulelink.ui.goal.GoalEditViewModel
import com.example.schedulelink.ui.goal.GoalListScreen
import com.example.schedulelink.ui.goal.GoalListViewModel
import com.example.schedulelink.ui.importing.ImportCalendarScreen
import com.example.schedulelink.ui.importing.ImportIcsScreen
import com.example.schedulelink.ui.list.ScheduleListScreen
import com.example.schedulelink.ui.list.ScheduleListViewModel
import com.example.schedulelink.ui.milestone.MilestoneDetailScreen
import com.example.schedulelink.ui.milestone.MilestoneDetailViewModel
import com.example.schedulelink.ui.milestone.MilestoneEditScreen
import com.example.schedulelink.ui.milestone.MilestoneEditViewModel
import com.example.schedulelink.ui.month.MonthScreen
import com.example.schedulelink.ui.month.MonthViewModel
import com.example.schedulelink.ui.tag.LocalTagController
import com.example.schedulelink.ui.tag.TagController
import com.example.schedulelink.ui.tag.TagManageScreen
import com.example.schedulelink.ui.theme.Motion
import com.example.schedulelink.ui.todo.TodoListScreen
import com.example.schedulelink.ui.todo.TodoListViewModel
import com.example.schedulelink.ui.week.WeekScreen
import com.example.schedulelink.ui.week.WeekViewModel
import java.time.LocalDate

private const val ROUTE_MONTH = "month"
private const val ROUTE_WEEK = "week/{date}"
private const val ROUTE_LIST = "list?date={date}"
private const val ROUTE_DETAIL = "detail/{id}"
private const val ROUTE_EDIT = "edit?id={id}&milestoneId={milestoneId}&date={date}&copyFrom={copyFrom}"
private const val ROUTE_GOALS = "goals"
private const val ROUTE_WHOLE_TREE = "wholeTree"
/** 全体マップをタイムライン表示で開く(ウィジェットのタイムラインから)。 */
private const val ROUTE_WHOLE_TREE_TIMELINE = "wholeTreeTimeline"
private const val ROUTE_GOAL_EDIT = "goalEdit?id={id}"
private const val ROUTE_GOAL_DETAIL = "goalDetail/{id}"
private const val ROUTE_MILESTONE_EDIT = "milestoneEdit/{goalId}?id={id}"
private const val ROUTE_MILESTONE_DETAIL = "milestoneDetail/{id}"
private const val ROUTE_FAMILY_SETTINGS = "familySettings"
private const val ROUTE_IMPORT_ICS = "importIcs"
private const val ROUTE_IMPORT_CALENDAR = "importCalendar"
private const val ROUTE_TODOS = "todos"
private const val ROUTE_TAGS = "tags"
private const val ROUTE_SEARCH = "search"
private const val ROUTE_CHECKLISTS = "checklists"
private const val ROUTE_CHECKLIST = "checklist/{id}"
private const val ROUTE_PLAN_TABLE = "planTable?goalId={goalId}"

// 画面遷移(Material 3の「Z軸」モーション)。階層を深く進むときは新しい画面が少し小さい所から
// 手前に出てきて、前の画面は少し拡大しながら消える。戻るときはその逆向きに動かす。
private val forwardEnter = fadeIn(tween(210, delayMillis = 90)) +
    scaleIn(initialScale = 0.94f, animationSpec = tween(Motion.DurationLong, easing = Motion.EmphasizedDecelerate))
private val forwardExit = fadeOut(tween(90)) +
    scaleOut(targetScale = 1.06f, animationSpec = tween(Motion.DurationLong, easing = Motion.EmphasizedAccelerate))
private val backEnter = fadeIn(tween(210, delayMillis = 90)) +
    scaleIn(initialScale = 1.06f, animationSpec = tween(Motion.DurationLong, easing = Motion.EmphasizedDecelerate))
private val backExit = fadeOut(tween(90)) +
    scaleOut(targetScale = 0.94f, animationSpec = tween(Motion.DurationLong, easing = Motion.EmphasizedAccelerate))

// 追加・編集画面は、全画面のダイアログのように下から少しせり上がって開き、閉じるときは下へ沈む。
private val sheetEnter = fadeIn(tween(Motion.DurationMedium)) +
    slideInVertically(tween(Motion.DurationLong, easing = Motion.EmphasizedDecelerate)) { it / 10 }
private val sheetExit = fadeOut(tween(Motion.DurationMedium)) +
    slideOutVertically(tween(Motion.DurationMedium, easing = Motion.EmphasizedAccelerate)) { it / 10 }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ScheduleNavHost(
    repository: ScheduleRepository,
    goalRepository: GoalRepository,
    milestoneRepository: MilestoneRepository,
    photoStorageRepository: PhotoStorageRepository,
    todoRepository: TodoRepository,
    tagRepository: TagRepository,
    checklistRepository: ChecklistRepository,
    uid: String,
    familyId: String,
    familyRepository: FamilyRepository,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    isPhotoFeatureEnabled: Boolean,
    onTogglePhotoFeature: (Boolean) -> Unit,
    onSignOut: () -> Unit
) {
    val navController = rememberNavController()
    // ウィジェットなどから開く画面の指定があれば、1度だけ遷移する。
    val pendingDestination by DeepLinks.pending.collectAsState()
    LaunchedEffect(pendingDestination) {
        if (pendingDestination == DeepLinks.TODOS) {
            DeepLinks.pending.value = null
            navController.navigate(ROUTE_TODOS) { launchSingleTop = true }
        } else if (pendingDestination == DeepLinks.WHOLE_MAP) {
            DeepLinks.pending.value = null
            navController.navigate(ROUTE_WHOLE_TREE_TIMELINE) { launchSingleTop = true }
        } else if (pendingDestination?.startsWith("${DeepLinks.ADD}/") == true) {
            // ウィジェットの「＋」から: その日の予定を追加する画面を開く
            val date = pendingDestination!!.substringAfter("/")
            DeepLinks.pending.value = null
            navController.navigate("edit?date=$date")
        } else if (pendingDestination == DeepLinks.SHARE) {
            // 他のアプリの「共有」から: 受け取った文章を入れた、予定の追加画面を開く
            DeepLinks.pending.value = null
            navController.navigate("edit")
        } else if (pendingDestination == DeepLinks.UPDATE) {
            // 「新しいバージョンがあります」の通知から: 月画面に戻って更新のお知らせを開く
            DeepLinks.pending.value = null
            navController.popBackStack(ROUTE_MONTH, inclusive = false)
            com.example.schedulelink.update.AppUpdateState.openDialog.value = true
        } else if (pendingDestination?.startsWith("${DeepLinks.DETAIL}/") == true) {
            // 通知から、その予定の詳細を開く
            val target = pendingDestination
            DeepLinks.pending.value = null
            navController.navigate(target!!) { launchSingleTop = true }
        }
    }
    val factory = remember { AppViewModelFactory(repository, goalRepository, milestoneRepository, photoStorageRepository, todoRepository, checklistRepository) }

    // タグは一度だけ購読して、どの画面からも引けるようにする。
    val tags by remember(tagRepository) { tagRepository.allTags() }.collectAsState(initial = emptyList())
    val tagController = remember(tags, tagRepository) { TagController(tags, tagRepository) }

    // 画面をまたいで出すお知らせ(予定を削除したあと、戻った先の画面で「元に戻す」を出すため)
    val appSnackbar = remember { SnackbarHostState() }
    val appScope = rememberCoroutineScope()
    val appContext = LocalContext.current
    fun offerUndo(deleted: DeletedSchedule?) {
        if (deleted == null) return
        appScope.launch {
            appSnackbar.currentSnackbarData?.dismiss()
            val result = appSnackbar.showSnackbar(
                "「${deleted.schedule.title}」を削除しました",
                actionLabel = "元に戻す",
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) repository.restoreSchedule(deleted)
        }
    }

    CompositionLocalProvider(LocalTagController provides tagController) {
    Box(modifier = Modifier.fillMaxSize()) {
    SharedTransitionLayout {
        NavHost(
            navController = navController,
            startDestination = ROUTE_MONTH,
            enterTransition = { forwardEnter },
            exitTransition = { forwardExit },
            popEnterTransition = { backEnter },
            popExitTransition = { backExit }
        ) {
            composable(ROUTE_MONTH) {
                val vm: MonthViewModel = viewModel(factory = factory)
                MonthScreen(
                    viewModel = vm,
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@composable,
                    onDayClick = { date -> navController.navigate("week/$date") },
                    onScheduleClick = { id -> navController.navigate("detail/$id") },
                    onAddScheduleClick = { date -> navController.navigate("edit?date=$date") },
                    onGoalMapClick = { navController.navigate(ROUTE_WHOLE_TREE) },
                    onTodoListClick = { navController.navigate(ROUTE_TODOS) },
                    onChecklistClick = { navController.navigate(ROUTE_CHECKLISTS) },
                    onOpenChecklist = { id -> navController.navigate("checklist/$id") },
                    onPlanTableClick = { navController.navigate("planTable") },
                    onSearchClick = { navController.navigate(ROUTE_SEARCH) },
                    onFamilySettingsClick = { navController.navigate(ROUTE_FAMILY_SETTINGS) },
                    onTagManageClick = { navController.navigate(ROUTE_TAGS) },
                    onImportIcsClick = { navController.navigate(ROUTE_IMPORT_ICS) },
                    onImportCalendarClick = { navController.navigate(ROUTE_IMPORT_CALENDAR) },
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = onToggleTheme,
                    isPhotoFeatureEnabled = isPhotoFeatureEnabled,
                    onTogglePhotoFeature = onTogglePhotoFeature
                )
            }

            composable(
                ROUTE_WEEK,
                arguments = listOf(navArgument("date") { type = NavType.StringType })
            ) { backStackEntry ->
                val date = LocalDate.parse(backStackEntry.arguments!!.getString("date")!!)
                val vm: WeekViewModel = viewModel(factory = factory)
                WeekScreen(
                    viewModel = vm,
                    initialDate = date,
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@composable,
                    onDayClick = { d -> navController.navigate("list?date=$d") },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                ROUTE_LIST,
                arguments = listOf(navArgument("date") { type = NavType.StringType; nullable = true; defaultValue = null })
            ) { backStackEntry ->
                val dateArg = backStackEntry.arguments?.getString("date")?.let { LocalDate.parse(it) }
                val vm: ScheduleListViewModel = viewModel(factory = factory)
                LaunchedEffect(dateArg) {
                    dateArg?.let { vm.selectDate(it) }
                }
                ScheduleListScreen(
                    viewModel = vm,
                    initialDate = dateArg ?: LocalDate.now(),
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = this@composable,
                    onAddClick = { date -> navController.navigate("edit?date=$date") },
                    onItemClick = { id -> navController.navigate("detail/$id") },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                ROUTE_DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { backStackEntry ->
            val id = backStackEntry.arguments!!.getString("id")!!
            val vm: ScheduleDetailViewModel = viewModel(factory = factory)
            ScheduleDetailScreen(
                scheduleId = id,
                viewModel = vm,
                onEdit = { editId -> navController.navigate("edit?id=$editId") },
                onBack = { navController.popBackStack() },
                onLinkedClick = { linkedId -> navController.navigate("detail/$linkedId") },
                onCopy = { sourceId -> navController.navigate("edit?copyFrom=$sourceId") },
                onChecklistClick = { checklistId -> navController.navigate("checklist/$checklistId") },
                onDelete = {
                    // 通知の予約は取り消す(選択は残すので、「元に戻す」とまた予約される)
                    ReminderScheduler(appContext).cancel(id)
                    navController.popBackStack()
                    // 画面を離れても途中で止まらないよう、アプリ全体の側で削除して「元に戻す」を出す
                    appScope.launch { offerUndo(repository.deleteSchedule(id)) }
                },
                isPhotoFeatureEnabled = isPhotoFeatureEnabled
            )
        }

        composable(
            ROUTE_EDIT,
            enterTransition = { sheetEnter },
            popExitTransition = { sheetExit },
            arguments = listOf(
                navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("milestoneId") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("date") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("copyFrom") { type = NavType.StringType; nullable = true; defaultValue = null }
            )
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id")
            val milestoneId = backStackEntry.arguments?.getString("milestoneId")
            val initialDate = backStackEntry.arguments?.getString("date")?.let { LocalDate.parse(it) }
            val copyFrom = backStackEntry.arguments?.getString("copyFrom")
            val vm: ScheduleEditViewModel = viewModel(factory = factory)
            ScheduleEditScreen(
                scheduleId = id,
                initialMilestoneId = milestoneId,
                initialDate = initialDate,
                viewModel = vm,
                onSaved = { savedId ->
                    navController.popBackStack()
                    // コピーして作ったときは、元の予定と取り違えないよう新しい予定の詳細を開く
                    if (copyFrom != null) navController.navigate("detail/$savedId")
                },
                onBack = { navController.popBackStack() },
                isPhotoFeatureEnabled = isPhotoFeatureEnabled,
                copyFromId = copyFrom
            )
        }

        composable(ROUTE_TODOS) {
            val vm: TodoListViewModel = viewModel(factory = factory)
            TodoListScreen(
                viewModel = vm,
                onScheduleClick = { id -> navController.navigate("detail/$id") },
                onBack = { navController.popBackStack() }
            )
        }

        composable(ROUTE_WHOLE_TREE_TIMELINE) {
            val vm: WholeTreeViewModel = viewModel(factory = factory)
            WholeTreeFlowScreen(
                viewModel = vm,
                initialMode = 1,
                onGoalClick = { id -> navController.navigate("goalDetail/$id") },
                onMilestoneClick = { id -> navController.navigate("milestoneDetail/$id") },
                onScheduleClick = { id -> navController.navigate("detail/$id") },
                onAddGoalClick = { navController.navigate("goalEdit") },
                onPlanTableClick = { navController.navigate("planTable") },
                onGoalListClick = { navController.navigate(ROUTE_GOALS) },
                onBack = { navController.popBackStack() }
            )
        }

        composable(ROUTE_WHOLE_TREE) {
            val vm: WholeTreeViewModel = viewModel(factory = factory)
            WholeTreeFlowScreen(
                viewModel = vm,
                onGoalClick = { id -> navController.navigate("goalDetail/$id") },
                onMilestoneClick = { id -> navController.navigate("milestoneDetail/$id") },
                onScheduleClick = { id -> navController.navigate("detail/$id") },
                onAddGoalClick = { navController.navigate("goalEdit") },
                onPlanTableClick = { navController.navigate("planTable") },
                onGoalListClick = { navController.navigate(ROUTE_GOALS) },
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            ROUTE_PLAN_TABLE,
            arguments = listOf(navArgument("goalId") { type = NavType.StringType; nullable = true; defaultValue = null })
        ) { backStackEntry ->
            val planGoalId = backStackEntry.arguments?.getString("goalId")
            val vm: PlanTableViewModel = viewModel(factory = factory)
            PlanTableScreen(
                goalId = planGoalId,
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onFinished = { goalIds ->
                    navController.popBackStack()
                    // 1つの大目的に登録したらその詳細へ、複数なら全体マップで見渡す
                    if (goalIds.size == 1) {
                        if (goalIds.single() != planGoalId) navController.navigate("goalDetail/${goalIds.single()}")
                    } else {
                        navController.navigate(ROUTE_WHOLE_TREE)
                    }
                }
            )
        }

        composable(ROUTE_CHECKLISTS) {
            ChecklistListScreen(
                repository = checklistRepository,
                scheduleRepository = repository,
                onOpen = { id -> navController.navigate("checklist/$id") },
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            ROUTE_CHECKLIST,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { entry ->
            ChecklistScreen(
                repository = checklistRepository,
                scheduleRepository = repository,
                todoRepository = todoRepository,
                photoStorageRepository = photoStorageRepository,
                isPhotoFeatureEnabled = isPhotoFeatureEnabled,
                checklistId = entry.arguments?.getString("id").orEmpty(),
                onScheduleClick = { scheduleId -> navController.navigate("detail/$scheduleId") },
                onBack = { navController.popBackStack() }
            )
        }

        composable(ROUTE_SEARCH) {
            val vm: ScheduleSearchViewModel = viewModel(factory = factory)
            ScheduleSearchScreen(
                viewModel = vm,
                onScheduleClick = { id -> navController.navigate("detail/$id") },
                onBack = { navController.popBackStack() }
            )
        }

        composable(ROUTE_GOALS) {
            val vm: GoalListViewModel = viewModel(factory = factory)
            GoalListScreen(
                viewModel = vm,
                onAddClick = { navController.navigate("goalEdit") },
                onItemClick = { id -> navController.navigate("goalDetail/$id") },
                onPlanTable = { navController.navigate("planTable") },
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            ROUTE_GOAL_EDIT,
            enterTransition = { sheetEnter },
            popExitTransition = { sheetExit },
            arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null })
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id")
            val vm: GoalEditViewModel = viewModel(factory = factory)
            GoalEditScreen(
                goalId = id,
                viewModel = vm,
                onSaved = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
                isPhotoFeatureEnabled = isPhotoFeatureEnabled
            )
        }

        composable(
            ROUTE_GOAL_DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { backStackEntry ->
            val id = backStackEntry.arguments!!.getString("id")!!
            val vm: GoalDetailViewModel = viewModel(factory = factory)
            GoalDetailScreen(
                goalId = id,
                viewModel = vm,
                onEdit = { editId -> navController.navigate("goalEdit?id=$editId") },
                onPlanTable = { planGoalId -> navController.navigate("planTable?goalId=$planGoalId") },
                onBack = { navController.popBackStack() },
                onAddMilestone = { goalId -> navController.navigate("milestoneEdit/$goalId") },
                onMilestoneClick = { milestoneId -> navController.navigate("milestoneDetail/$milestoneId") },
                isPhotoFeatureEnabled = isPhotoFeatureEnabled
            )
        }

        composable(
            ROUTE_MILESTONE_EDIT,
            enterTransition = { sheetEnter },
            popExitTransition = { sheetExit },
            arguments = listOf(
                navArgument("goalId") { type = NavType.StringType },
                navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }
            )
        ) { backStackEntry ->
            val goalId = backStackEntry.arguments!!.getString("goalId")!!
            val id = backStackEntry.arguments?.getString("id")
            val vm: MilestoneEditViewModel = viewModel(factory = factory)
            MilestoneEditScreen(
                goalId = goalId,
                milestoneId = id,
                viewModel = vm,
                onSaved = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
                isPhotoFeatureEnabled = isPhotoFeatureEnabled
            )
        }

        composable(
            ROUTE_MILESTONE_DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { backStackEntry ->
            val id = backStackEntry.arguments!!.getString("id")!!
            val vm: MilestoneDetailViewModel = viewModel(factory = factory)
            MilestoneDetailScreen(
                milestoneId = id,
                viewModel = vm,
                onEdit = { goalId, editId -> navController.navigate("milestoneEdit/$goalId?id=$editId") },
                onBack = { navController.popBackStack() },
                onAddSchedule = { milestoneId -> navController.navigate("edit?milestoneId=$milestoneId") },
                onScheduleClick = { scheduleId -> navController.navigate("detail/$scheduleId") },
                isPhotoFeatureEnabled = isPhotoFeatureEnabled
            )
        }

        composable(ROUTE_FAMILY_SETTINGS) {
            FamilySettingsScreen(
                uid = uid,
                familyId = familyId,
                familyRepository = familyRepository,
                onBack = { navController.popBackStack() },
                onTagManageClick = { navController.navigate(ROUTE_TAGS) },
                onLeft = {},
                onSignOut = onSignOut
            )
        }

        composable(ROUTE_TAGS) {
            TagManageScreen(onBack = { navController.popBackStack() })
        }

        composable(ROUTE_IMPORT_ICS) {
            ImportIcsScreen(
                repository = repository,
                onBack = { navController.popBackStack() }
            )
        }

        composable(ROUTE_IMPORT_CALENDAR) {
            ImportCalendarScreen(
                repository = repository,
                onBack = { navController.popBackStack() }
            )
        }
        }
    }
    SnackbarHost(
        appSnackbar,
        // 右下の＋ボタンや下の保存バーと重ならない高さに出す
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp)
    )
    }
    }
}
