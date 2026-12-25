package com.gwaje.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.Screen
import com.gwaje.app.domain.*

/** 과제 하나의 진행률과 목표 리스트. Job 은 목표를 눌러서 본다. */
@Composable
fun ProjectDetailScreen(vm: AppViewModel, id: Long) {
    val s = vm.data
    val p = s.project(id) ?: return
    var showInfo by rememberSaveable { mutableStateOf(false) }

    // 과제명은 제목 줄에 있다.
    Page {
        if (p.ended) EndBadge(p, ", 조회만 가능")
        ProgressLine(Rules.progress(s, s.jobsOf(id), vm.today))
        PillButton(onClick = { showInfo = !showInfo }) {
            Text("과제 정보")
            Icon(if (showInfo) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = if (showInfo) "접기" else "펼치기")
        }
        if (showInfo) {
            Text(p.name, fontWeight = FontWeight.SemiBold)
            Text(p.purpose)
            Hint("시작일 ${p.startDate}")
        }
        val goals = s.goalsOf(id)
        SectionTitle("달성목표 ${goals.size}") { PillButton(onClick = { vm.push(Screen.Goals(id)) }) { Text("목표 관리") } }
        if (goals.isEmpty()) Hint(if (p.ended) "등록한 달성목표가 없습니다." else "＋ 버튼으로 달성목표를 등록하세요. Job은 목표 안에서 등록합니다.")
        goals.forEach { goal ->
            Panel({ vm.push(Screen.GoalDetail(goal.id)) }) {
                Text(goal.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                ProgressLine(Rules.progress(s, s.jobsOfGoal(goal.id), vm.today), 6)
            }
        }
    }
}

/** 과제의 상태를 바꾸는 버튼. 지금 할 수 있는 것 하나만 보여준다. */
@Composable
private fun ProjectStateButton(vm: AppViewModel, p: Project) {
    val s = vm.data
    var asking by rememberSaveable { mutableStateOf(false) }
    val close = { asking = false }
    when {
        p.deletedAt != null -> {}
        p.closedAt != null -> {
            PillButton(onClick = { asking = true }) { Text("다시 진행") }
            if (asking) ReasonDialog("과제를 다시 진행할까요?", "다시 진행", p.name, true, vm.busy, close) { r ->
                vm.save<Unit>("과제를 다시 진행합니다.", { close() }) { it.reopenProject(p.id, r) }
            }
        }
        Rules.canDelete(s, p.id) -> {
            PillButton(onClick = { asking = true }) { Text("삭제") }
            if (asking) {
                var reason by rememberSaveable { mutableStateOf("") }
                Confirm("과제를 삭제할까요?", "삭제", close, enabled = !vm.busy, onConfirm = {
                    vm.save<Unit>("과제를 삭제했습니다.", { close() }) { it.deleteProject(p.id, reason) }
                }) {
                    Text(p.name)
                    Text("Job, 이슈, 로그와 함께 목록에서 사라집니다. 기록은 '지난 과제'에서 계속 볼 수 있지만 되살리거나 편집할 수 없습니다.")
                    Field("삭제 사유 (선택)", reason, { reason = it })
                }
            }
        }
        else -> {
            PillButton(onClick = { asking = true }) { Text("마치기") }
            if (asking) {
                val check = Rules.closeCheck(s, p.id)
                val stopped = check.kind == CloseKind.STOPPED
                val left = listOfNotNull("Job ${check.openJobs}개".takeIf { check.openJobs > 0 }, "이슈 ${check.openIssues}개".takeIf { check.openIssues > 0 },
                    "To do ${check.openLogs}개".takeIf { check.openLogs > 0 })
                ReasonDialog(
                    "과제를 마칠까요?", "마치기",
                    p.name + "\n" + when {
                        !stopped -> "완료로 기록합니다."
                        left.isEmpty() -> "완료한 Job이 없어 중단으로 기록합니다."
                        else -> "${left.joinToString()}가 남아 중단으로 기록합니다."
                    } + "\n'지난 과제'로 옮기며, 나중에 다시 진행할 수 있습니다.",
                    stopped, vm.busy, close,
                ) { r -> vm.save<CloseKind>("과제를 마쳤습니다.", { close() }) { it.closeProject(p.id, r) } }
            }
        }
    }
}

/** 설정의 과제 관리. */
@Composable
fun ManageProjectsScreen(vm: AppViewModel) = Page {
    val s = vm.data
    SectionTitle("진행 중 ${s.activeProjects.size}")
    if (s.activeProjects.isEmpty()) Hint("진행 중인 과제가 없습니다.")
    s.activeProjects.asReversed().forEach { p -> key(p.id) { ManageRow(vm, p) } }
    SectionTitle("지난 과제 ${s.pastProjects.size}")
    if (s.pastProjects.isEmpty()) Hint("마쳤거나 삭제한 과제가 없습니다.")
    s.pastProjects.forEach { p -> key(p.id) { ManageRow(vm, p) } }
}

@Composable
private fun ManageRow(vm: AppViewModel, p: Project) = Panel({ vm.push(Screen.ProjectDetail(p.id)) }) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium)
            if (p.ended) EndBadge(p)
        }
        ProjectStateButton(vm, p)
    }
}

/** 달성목표의 취소와 되돌리기. 등록은 과제 화면의 ＋ 버튼으로 한다. */
@Composable
fun GoalsScreen(vm: AppViewModel, projectId: Long) {
    val s = vm.data
    val p = s.project(projectId) ?: return
    val goals = s.goalsOf(projectId)
    val canceled = s.canceledGoalsOf(projectId)
    var target by rememberSaveable { mutableStateOf<Long?>(null) }
    Page {
        Hint(p.name)
        if (p.ended) EndBadge(p, ", 조회만 가능")
        SectionTitle("달성목표 ${goals.size}")
        goals.forEach { g ->
            val jobs = s.jobsOfGoal(g.id).size
            GoalRow(g, if (jobs == 0) "Job 없음" else "Job $jobs" + if (p.ended) "" else ", 취소하려면 Job을 먼저 취소하세요") {
                if (!p.ended && jobs == 0) PillButton(onClick = { target = g.id }) { Text("취소") }
            }
        }
        if (canceled.isNotEmpty()) {
            SectionTitle("취소한 목표 ${canceled.size}")
            canceled.forEach { g -> GoalRow(g, "누르면 취소한 Job과 기록을 봅니다", { vm.push(Screen.GoalDetail(g.id)) }) { if (!p.ended) PillButton(onClick = { target = g.id }) { Text("되돌리기") } } }
        }
    }
    s.goal(target)?.let { g ->
        CancelDialog(vm, Kind.GOAL, g.id, g.canceled, if (g.canceled) "" else "${g.text}\n목록에서 빠지고 기록은 남습니다. 나중에 되돌릴 수 있습니다.") { target = null }
    }
}

@Composable
private fun GoalRow(g: Goal, note: String, onClick: (() -> Unit)? = null, action: @Composable () -> Unit) = Panel(onClick) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(g.text)
            Hint(note)
        }
        action()
    }
}

@Composable
fun NewGoalsScreen(vm: AppViewModel, projectId: Long) {
    val p = vm.data.project(projectId) ?: return
    var text by rememberSaveable { mutableStateOf("") }
    Page {
        Hint(p.name)
        Field("달성목표 (한 줄에 하나)", text, { text = it }, lines = 4)
        Hint("등록한 뒤에는 고칠 수 없습니다. 잘못 등록했으면 '목표 관리'에서 취소하고 다시 등록하세요.")
        SaveButton("목표 등록", text.isNotBlank() && !vm.busy) {
            vm.save<Unit>("달성목표를 등록했습니다.", { vm.pop() }) { it.addGoals(projectId, text.lines()) }
        }
    }
}

@Composable
fun NewProjectScreen(vm: AppViewModel) {
    var name by rememberSaveable { mutableStateOf("") }
    var purpose by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf(vm.today) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    Page {
        Field("과제명", name, { name = it })
        Field("진행 목적", purpose, { purpose = it }, lines = 3)
        DateField("과제 시작일", start) { start = it }
        SaveButton("내용 확인", name.isNotBlank() && purpose.isNotBlank()) { confirming = true }
    }
    if (confirming) {
        Confirm("이대로 등록할까요?", "등록", { confirming = false }, enabled = !vm.busy, onConfirm = {
            vm.save<Long>("과제를 등록했습니다.", { id -> vm.pop(); vm.push(Screen.ProjectDetail(id)) }) { it.createProject(name, purpose, start, emptyList()) }
        }) {
            Text(name.trim(), fontWeight = FontWeight.SemiBold)
            Text(purpose.trim())
            Text("시작일 $start")
            WarnText("등록 후에는 수정할 수 없습니다. 달성목표는 등록한 뒤 과제 화면에서 추가합니다.")
        }
    }
}

@Composable
private fun EndBadge(p: Project, suffix: String = "") {
    val label = if (p.deletedAt != null) "삭제" else p.closedAs?.label.orEmpty()
    val color = statusColor(if (p.deletedAt == null && p.closedAs == CloseKind.DONE) JobStatus.DONE else JobStatus.WAITING)
    Badge("$label ${(p.deletedAt ?: p.closedAt)?.formatTime().orEmpty()}$suffix", color)
}
