@file:OptIn(ExperimentalMaterial3Api::class)

package com.gwaje.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.gwaje.app.AppViewModel
import com.gwaje.app.Screen
import com.gwaje.app.Tab

@Composable
fun AppRoot(vm: AppViewModel) {
    val top = vm.stack.lastOrNull()
    val screen = top?.screen
    val snackbar = remember { SnackbarHostState() }
    val holder = rememberSaveableStateHolder()
    var adding by remember { mutableStateOf(false) }
    val adds = if (vm.loaded) addsAt(vm, screen) else emptyList()

    NotificationPermission()
    LaunchedEffect(vm.message) {
        vm.message?.let {
            snackbar.showSnackbar(it)
            // 표시하는 동안 새 메시지가 왔으면 그대로 둔다.
            if (vm.message == it) vm.message = null
        }
    }
    BackHandler(enabled = top != null || vm.tab != Tab.HOME) { if (top != null) vm.pop() else vm.tab = Tab.HOME }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { BarTitle(vm, screen) },
                navigationIcon = {
                    if (top != null) IconButton(onClick = { vm.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로") }
                },
                actions = {
                    if (top == null) MoreMenu(vm)
                },
            )
        },
        bottomBar = {
            if (top == null) NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = vm.tab == t, onClick = { vm.tab = t },
                        icon = {
                            Icon(
                                when (t) {
                                    Tab.HOME -> Icons.Filled.Home
                                    Tab.STATUS -> Icons.Filled.DateRange
                                    Tab.ISSUES -> Icons.Filled.Warning
                                    Tab.LOGS -> Icons.Filled.Edit
                                }, contentDescription = null
                            )
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            // 등록할 것이 하나면 묻지 않고 바로 연다.
            if (adds.isNotEmpty()) FloatingActionButton(onClick = { adds.singleOrNull()?.let { vm.push(it.target) } ?: run { adding = true } }) {
                Icon(Icons.Filled.Add, contentDescription = adds.singleOrNull()?.let { "${it.name} 등록" } ?: "등록")
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
            if (!vm.loaded) return@Box
            holder.SaveableStateProvider(top?.key ?: "tab-${vm.tab.name}") {
                when (screen) {
                    null -> when (vm.tab) {
                        Tab.HOME -> HomeScreen(vm)
                        Tab.STATUS -> StatusScreen(vm)
                        Tab.ISSUES -> IssueListScreen(vm)
                        Tab.LOGS -> LogListScreen(vm)
                    }
                    is Screen.ProjectDetail -> ProjectDetailScreen(vm, screen.id)
                    is Screen.GoalDetail -> GoalDetailScreen(vm, screen.id)
                    is Screen.JobDetail -> JobDetailScreen(vm, screen.id, screen.view)
                    is Screen.IssueDetail -> IssueDetailScreen(vm, screen.id)
                    is Screen.LogDetail -> LogDetailScreen(vm, screen.id)
                    is Screen.NewProject -> NewProjectScreen(vm)
                    is Screen.NewGoals -> NewGoalsScreen(vm, screen.projectId)
                    is Screen.NewJob -> NewJobScreen(vm, screen)
                    is Screen.SplitJob -> SplitJobScreen(vm, screen.jobId)
                    is Screen.Schedule -> ScheduleScreen(vm, screen.goalId, screen.parentId)
                    is Screen.NewIssue -> NewIssueScreen(vm, screen.jobId)
                    is Screen.NewLog -> NewLogScreen(vm, screen)
                    is Screen.Goals -> GoalsScreen(vm, screen.projectId)
                    is Screen.Tasks -> TaskListScreen(vm, screen.bucket)
                    is Screen.ManageProjects -> ManageProjectsScreen(vm)
                    is Screen.History -> HistoryScreen(vm)
                    is Screen.BackupRestore -> BackupScreen(vm)
                    is Screen.Settings -> SettingsScreen(vm)
                    is Screen.Help -> HelpScreen()
                }
            }
        }
    }

    if (adding) {
        ModalBottomSheet(onDismissRequest = { adding = false }) {
            adds.forEach { (name, desc, target) ->
                Row(
                    Modifier.fillMaxWidth().clickable { adding = false; vm.push(target) }.padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(72.dp))
                    Hint(desc)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private data class Add(val name: String, val desc: String, val target: Screen)

/** ＋ 버튼으로 등록할 수 있는 것. 지금 있는 단계의 바로 아래 항목만 둔다. */
private fun addsAt(vm: AppViewModel, screen: Screen?): List<Add> {
    val s = vm.data
    fun notes(jobId: Long?, issueId: Long?) = listOf(
        Add("To do", "기한까지 할 일", Screen.NewLog(true, jobId, issueId)), Add("로그", "한 일의 기록", Screen.NewLog(false, jobId, issueId)),
    )
    return when (screen) {
        null -> when (vm.tab) {
            Tab.HOME, Tab.LOGS -> notes(null, null)
            Tab.STATUS -> listOf(Add("과제", "", Screen.NewProject))
            Tab.ISSUES -> listOf(Add("이슈", "", Screen.NewIssue(null)))
        }
        is Screen.ProjectDetail -> if (s.isReadOnly(screen.id)) emptyList() else listOf(Add("목표", "", Screen.NewGoals(screen.id)))
        is Screen.GoalDetail -> s.goal(screen.id)?.takeIf { !it.canceled && !s.isReadOnly(it.projectId) }?.let { listOf(Add("Job", "", Screen.NewJob(it.id))) }.orEmpty()
        is Screen.JobDetail -> s.job(screen.id)?.takeIf { !s.locked(it) }?.let {
            val sub = if (s.isGroup(it.id)) listOf(Add("Job", "하위 Job 하나", Screen.NewJob(it.goalId, it.id))) else emptyList()
            sub + Add("이슈", "해결할 문제점", Screen.NewIssue(it.id)) + notes(it.id, null)
        }.orEmpty()
        is Screen.IssueDetail -> s.issue(screen.id)?.takeIf { !s.locked(it) }?.let { notes(null, it.id) }.orEmpty()
        else -> emptyList()
    }
}

/** 목표와 Job 에서는 어디에 속하는지 위에 작게 보여준다. 목표 화면의 목표는 본문에 크게 있다. */
@Composable
private fun BarTitle(vm: AppViewModel, screen: Screen?) {
    val s = vm.data
    val job = s.job((screen as? Screen.JobDetail)?.id)
    val goal = s.goal((screen as? Screen.GoalDetail)?.id ?: job?.goalId)
    val parent = s.job(job?.parentId)
    if (goal == null) { Text(title(vm, screen), maxLines = 1, overflow = TextOverflow.Ellipsis); return }
    Column {
        Text("${s.project(goal.projectId)?.name.orEmpty()} >" + if (parent != null) " ${goal.text} >" else "", style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (screen is Screen.JobDetail) Text(parent?.what ?: goal.text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun title(vm: AppViewModel, screen: Screen?): String = when (screen) {
    null -> if (vm.tab == Tab.HOME) "과제관리" else vm.tab.label
    is Screen.ProjectDetail -> vm.data.project(screen.id)?.name ?: "과제"
    is Screen.GoalDetail -> "달성목표"
    is Screen.JobDetail -> "Job"
    is Screen.IssueDetail -> "이슈"
    is Screen.LogDetail -> vm.data.log(screen.id)?.label ?: "로그"
    is Screen.NewProject -> "과제 등록"
    is Screen.NewGoals -> "목표 등록"
    is Screen.NewJob -> "Job 등록"
    is Screen.SplitJob -> "하위 Job 등록"
    is Screen.Schedule -> "일정 만들기"
    is Screen.NewIssue -> "이슈 등록"
    is Screen.NewLog -> if (screen.todo) "To do 등록" else "로그 등록"
    is Screen.Goals -> "목표 관리"
    is Screen.Tasks -> screen.bucket?.label ?: "오늘 목표"
    is Screen.ManageProjects -> "과제 관리"
    is Screen.History -> "이력 관리"
    is Screen.BackupRestore -> "백업과 복원"
    is Screen.Settings -> "설정"
    is Screen.Help -> "도움말"
}

@Composable
private fun MoreMenu(vm: AppViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "더보기") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                "백업과 복원" to Screen.BackupRestore, "설정" to Screen.Settings, "도움말" to Screen.Help,
            ).forEach { (label, target) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; vm.push(target) })
            }
        }
    }
}

@Composable
private fun NotificationPermission() {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
