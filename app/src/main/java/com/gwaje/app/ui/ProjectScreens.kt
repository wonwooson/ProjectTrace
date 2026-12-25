package com.gwaje.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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

@Composable
fun ProjectDetailScreen(vm: AppViewModel, id: Long) {
    val s = vm.data
    val p = s.project(id) ?: return
    val readOnly = p.ended
    var section by rememberSaveable { mutableStateOf(0) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var showCanceled by rememberSaveable { mutableStateOf(false) }

    // 과제명은 제목 줄에 있다.
    Page {
        if (readOnly) EndBadge(p, ", 조회만 가능")
        val g = Rules.progress(s, s.jobsOf(id), vm.today)
        Column(Modifier.fillMaxWidth().clickable { showInfo = !showInfo }.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (g.total == 0) "등록된 Job이 없습니다." else "${g.done}/${g.total} 완료", style = MaterialTheme.typography.titleMedium)
                if (g.late > 0) Text("지연 ${g.late}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp))
                Spacer(Modifier.weight(1f))
                Icon(if (showInfo) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = if (showInfo) "과제 정보 접기" else "과제 정보 펼치기")
            }
            ProgressBar(g, 10)
            if (showInfo) {
                Text(p.name, fontWeight = FontWeight.SemiBold)
                Text(p.purpose)
                Hint("시작일 ${p.startDate}")
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Choice(listOf("Job", "이슈", "로그", "선후 관계"), section) { section = it }
        }

        when (section) {
            0 -> {
                val goals = s.goalsOf(id)
                SectionTitle("달성목표 ${goals.size}") { TextButton(onClick = { vm.push(Screen.Goals(id)) }) { Text("목표 관리") } }
                if (goals.isEmpty()) Hint("Job을 등록하려면 달성목표가 먼저 필요합니다.")
                goals.forEach { goal -> key(goal.id) { GoalJobs(vm, goal) } }
            }
            1 -> {
                val issues = s.issuesOf(id).sortedByDescending { it.id }
                if (issues.isEmpty()) Hint("등록된 이슈가 없습니다.")
                issues.forEach { i -> IssueRow(s, i, vm.today) { vm.push(Screen.IssueDetail(i.id)) } }
            }
            2 -> {
                val logs = s.logsOf(id)
                if (logs.isEmpty()) Hint("연결된 로그가 없습니다.")
                logs.forEach { l -> LogRow(s, l) { vm.push(Screen.LogDetail(l.id)) } }
            }
            else -> LinkSection(vm, p, readOnly)
        }
        val jobs = s.canceledJobsOf(id); val issues = s.canceledIssuesOf(id); val logs = s.canceledLogsOf(id)
        val canceled = jobs.size + issues.size + logs.size
        if (canceled > 0) {
            TextButton(onClick = { showCanceled = !showCanceled }) { Text("취소한 항목 $canceled") }
            if (showCanceled) {
                jobs.forEach { j -> JobRow(s, j, vm.today) { vm.push(Screen.JobDetail(j.id)) } }
                issues.forEach { i -> IssueRow(s, i, vm.today) { vm.push(Screen.IssueDetail(i.id)) } }
                logs.forEach { l -> LogRow(s, l) { vm.push(Screen.LogDetail(l.id)) } }
            }
        }
    }
}

/** 달성목표 하나와 그 Job. 할 일이 먼저 보이고, 끝난 Job 은 접어 둔다. */
@Composable
private fun GoalJobs(vm: AppViewModel, goal: Goal) {
    val s = vm.data
    var showDone by rememberSaveable { mutableStateOf(false) }
    val jobs = s.jobsOf(goal.projectId).filter { it.goalId == goal.id }
    val (open, done) = Rules.workOrder(s, jobs, vm.today)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(goal.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Hint(if (jobs.isEmpty()) "Job 없음" else "${done.size}/${jobs.size}")
    }
    open.forEach { j -> CompactJobRow(vm, j, null, showConflict = true) }
    if (done.isNotEmpty()) {
        TextButton(onClick = { showDone = !showDone }) { Text(if (showDone) "완료 ${done.size} 접기" else "완료 ${done.size} 펼치기") }
        if (showDone) done.forEach { j -> CompactJobRow(vm, j, null) }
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
            TextButton(onClick = { asking = true }) { Text("다시 진행") }
            if (asking) ReasonDialog("과제를 다시 진행할까요?", "다시 진행", p.name, true, vm.busy, close) { r ->
                vm.save<Unit>("과제를 다시 진행합니다.", { close() }) { it.reopenProject(p.id, r) }
            }
        }
        Rules.canDelete(s, p.id) -> {
            TextButton(onClick = { asking = true }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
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
            TextButton(onClick = { asking = true }) { Text("마치기") }
            if (asking) {
                val check = Rules.closeCheck(s, p.id)
                val stopped = check.kind == CloseKind.STOPPED
                val left = listOfNotNull("Job ${check.openJobs}개".takeIf { check.openJobs > 0 }, "이슈 ${check.openIssues}개".takeIf { check.openIssues > 0 },
                    "할 일 로그 ${check.openLogs}개".takeIf { check.openLogs > 0 })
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

/** 달성목표의 추가, 취소, 되돌리기를 모은 화면. */
@Composable
fun GoalsScreen(vm: AppViewModel, projectId: Long) {
    val s = vm.data
    val p = s.project(projectId) ?: return
    val goals = s.goalsOf(projectId)
    val canceled = s.canceledGoalsOf(projectId)
    var adding by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf<Long?>(null) }
    Page {
        Hint(p.name)
        if (p.ended) EndBadge(p, ", 조회만 가능")
        SectionTitle("달성목표 ${goals.size}") { if (!p.ended) TextButton(onClick = { adding = true }) { Text("목표 추가") } }
        if (goals.isEmpty()) Hint("Job을 등록하려면 달성목표가 먼저 필요합니다.")
        goals.forEach { g ->
            val jobs = s.jobsOf(projectId).count { it.goalId == g.id }
            GoalRow(g, if (jobs == 0) "Job 없음" else "Job $jobs" + if (p.ended) "" else ", 취소하려면 Job을 먼저 취소하세요") {
                if (!p.ended && jobs == 0) TextButton(onClick = { target = g.id }) { Text("취소", color = MaterialTheme.colorScheme.error) }
            }
        }
        if (canceled.isNotEmpty()) {
            SectionTitle("취소한 목표 ${canceled.size}")
            canceled.forEach { g -> GoalRow(g, null) { if (!p.ended) TextButton(onClick = { target = g.id }) { Text("되돌리기") } } }
        }
    }
    s.goal(target)?.let { g ->
        CancelDialog(vm, Kind.GOAL, g.id, g.canceled, if (g.canceled) "" else "${g.text}\n목록에서 빠지고 기록은 남습니다. 나중에 되돌릴 수 있습니다.") { target = null }
    }
    if (adding) {
        var text by rememberSaveable { mutableStateOf("") }
        Confirm("달성목표 추가", "저장", { adding = false }, enabled = text.isNotBlank() && !vm.busy, onConfirm = {
            vm.save<Long>("달성목표를 추가했습니다.", { adding = false }) { it.addGoal(projectId, text) }
        }) {
            Field("달성목표", text, { text = it }, lines = 2)
            Hint("저장한 뒤에는 고칠 수 없습니다. 잘못 추가했으면 취소하고 다시 추가하세요.")
        }
    }
}

@Composable
private fun GoalRow(g: Goal, note: String?, action: @Composable () -> Unit) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(g.text)
            note?.let { Hint(it) }
        }
        action()
    }
}

/** 이전/이후 관계를 설정한다. 관계가 없는 Job 끼리는 병행이다. */
@Composable
private fun LinkSection(vm: AppViewModel, project: Project, readOnly: Boolean) {
    val s = vm.data
    val jobs = s.jobsOf(project.id)
    val ids = jobs.map { it.id }.toSet()
    val links = s.links.filter { l -> l.pred in ids && l.succ in ids }
    SectionTitle("설정된 관계 ${links.size}")
    Hint("관계가 없는 Job끼리는 병행할 수 있습니다.")
    links.forEach { l ->
        val a = s.job(l.pred); val b = s.job(l.succ)
        if (a != null && b != null) Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.what)
                    Hint("다음에")
                    Text(b.what)
                }
                if (!readOnly) TextButton(onClick = { vm.save<Unit>("관계를 해제했습니다.") { it.unlink(l.pred, l.succ) } }, enabled = !vm.busy) { Text("해제") }
            }
        }
    }
    if (!readOnly && jobs.size >= 2) {
        var pred by rememberSaveable { mutableStateOf<Long?>(null) }
        var succ by rememberSaveable { mutableStateOf<Long?>(null) }
        SectionTitle("선후 관계 추가")
        Picker("이전 Job", s.job(pred), jobs, { it.what }) { pred = it.id; if (succ == it.id) succ = null }
        // 순환이 되는 조합은 처음부터 고를 수 없게 한다.
        val candidates = jobs.filter { j -> pred == null || (!Rules.wouldCycle(s.links, pred!!, j.id) && JobLink(pred!!, j.id) !in s.links) }
        Picker("이후 Job", s.job(succ), candidates, { it.what }) { succ = it.id }
        SaveButton("이 순서로 연결", pred != null && succ != null && !vm.busy) {
            val a = pred; val b = succ
            if (a != null && b != null) vm.save<Unit>("선후 관계를 설정했습니다.", { succ = null }) { it.link(a, b) }
        }
    }
    // 마친 과제는 현황에 나오지 않으므로 여기서 보여준다.
    if (readOnly) {
        FlowView(vm, project)
        TimelineView(vm, listOf(project))
    }
}

@Composable
fun NewProjectScreen(vm: AppViewModel) {
    var name by rememberSaveable { mutableStateOf("") }
    var purpose by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf(vm.today) }
    var goals by rememberSaveable { mutableStateOf("") }
    var confirming by rememberSaveable { mutableStateOf(false) }
    Page {
        Field("과제명", name, { name = it })
        Field("진행 목적", purpose, { purpose = it }, lines = 3)
        DateField("과제 시작일", start) { start = it }
        Field("달성목표 (한 줄에 하나, 나중에 추가 가능)", goals, { goals = it }, lines = 3)
        SaveButton("내용 확인", name.isNotBlank() && purpose.isNotBlank()) { confirming = true }
    }
    if (confirming) {
        val list = goals.lines().map { it.trim() }.filter { it.isNotEmpty() }
        Confirm("이대로 등록할까요?", "등록", { confirming = false }, enabled = !vm.busy, onConfirm = {
            vm.save<Long>("과제를 등록했습니다.", { id -> vm.pop(); vm.push(Screen.ProjectDetail(id)) }) { it.createProject(name, purpose, start, list) }
        }) {
            Text(name.trim(), fontWeight = FontWeight.SemiBold)
            Text(purpose.trim())
            Text("시작일 $start")
            list.forEachIndexed { i, g -> Text("목표 ${i + 1}. $g") }
            Text("등록 후에는 수정할 수 없습니다. 달성목표만 추가할 수 있습니다.", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun EndBadge(p: Project, suffix: String = "") {
    val label = if (p.deletedAt != null) "삭제" else p.closedAs?.label.orEmpty()
    val color = when {
        p.deletedAt != null -> MaterialTheme.colorScheme.error
        p.closedAs == CloseKind.DONE -> statusColor(JobStatus.DONE)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Badge("$label ${(p.deletedAt ?: p.closedAt)?.formatTime().orEmpty()}$suffix", color)
}
