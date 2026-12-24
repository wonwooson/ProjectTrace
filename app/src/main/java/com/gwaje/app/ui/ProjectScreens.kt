package com.gwaje.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
fun ProjectListScreen(vm: AppViewModel) {
    val s = vm.data
    Page {
        if (s.activeProjects.isEmpty()) Hint("등록된 과제가 없습니다. ＋ 버튼으로 등록하세요.")
        s.activeProjects.asReversed().forEach { p ->
            val g = Rules.progress(s, s.jobsOf(p.id), vm.today)
            Panel({ vm.push(Screen.ProjectDetail(p.id)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CodeText(p.code); Spacer(Modifier.weight(1f)); Hint("시작 ${p.startDate}")
                }
                Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                ProgressBar(g, 8)
                Hint(if (g.total == 0) "Job 없음" else "${g.percent}% (${g.done}/${g.total})" + if (g.late > 0) ", 지연 ${g.late}" else "")
            }
        }
    }
}

@Composable
fun ProjectDetailScreen(vm: AppViewModel, id: Long) {
    val s = vm.data
    val p = s.project(id) ?: return
    val readOnly = p.ended
    var section by rememberSaveable { mutableStateOf(0) }
    var addingGoal by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var closing by rememberSaveable { mutableStateOf(false) }
    var reopening by rememberSaveable { mutableStateOf(false) }
    var showCanceled by rememberSaveable { mutableStateOf(false) }
    var goalDialog by rememberSaveable { mutableStateOf<Long?>(null) }

    Page {
        Text(p.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(p.purpose)
        Hint("시작일 ${p.startDate}")
        if (readOnly) EndBadge(p, ", 조회만 가능")
        val g = Rules.progress(s, s.jobsOf(id), vm.today)
        ProgressBar(g, 12)
        Hint(if (g.total == 0) "등록된 Job이 없습니다." else "${g.percent}% 완료, 계획 ${g.plannedPercent}% (${g.done}/${g.total})")
        Choice(listOf("Job", "이슈", "일정", "로그"), section) { section = it }

        when (section) {
            0 -> {
                val goals = s.goalsOf(id)
                SectionTitle("달성목표 ${goals.size}") { if (!readOnly) TextButton(onClick = { addingGoal = true }) { Text("목표 추가") } }
                if (goals.isEmpty()) Hint("Job을 등록하려면 달성목표가 먼저 필요합니다.")
                goals.forEach { goal ->
                    val jobs = s.jobsOf(id).filter { it.goalId == goal.id }
                    Row(
                        Modifier.fillMaxWidth().then(if (readOnly) Modifier else Modifier.clickable { goalDialog = goal.id }).padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CodeText(goal.code)
                        Text(goal.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    }
                    if (jobs.isEmpty()) Hint("Job 없음")
                    jobs.forEach { j -> JobRow(s, j, vm.today) { vm.push(Screen.JobDetail(j.id)) } }
                }
            }
            1 -> {
                val issues = s.issuesOf(id).sortedByDescending { it.id }
                if (issues.isEmpty()) Hint("등록된 이슈가 없습니다.")
                issues.forEach { i -> IssueRow(s, i, vm.today) { vm.push(Screen.IssueDetail(i.id)) } }
            }
            2 -> ScheduleSection(vm, p, readOnly)
            else -> {
                val logs = s.logsOf(id)
                if (logs.isEmpty()) Hint("연결된 로그가 없습니다.")
                logs.forEach { l -> LogRow(s, l) { vm.push(Screen.LogDetail(l.id)) } }
            }
        }
        val goals = s.canceledGoalsOf(id); val jobs = s.canceledJobsOf(id); val issues = s.canceledIssuesOf(id); val logs = s.canceledLogsOf(id)
        val canceled = goals.size + jobs.size + issues.size + logs.size
        if (canceled > 0) {
            TextButton(onClick = { showCanceled = !showCanceled }) { Text("취소한 항목 $canceled") }
            if (showCanceled) {
                goals.forEach { goal ->
                    Panel(if (readOnly) null else ({ goalDialog = goal.id })) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { CodeText(goal.code); CanceledBadge() }
                        Text(goal.text)
                    }
                }
                jobs.forEach { j -> JobRow(s, j, vm.today) { vm.push(Screen.JobDetail(j.id)) } }
                issues.forEach { i -> IssueRow(s, i, vm.today) { vm.push(Screen.IssueDetail(i.id)) } }
                logs.forEach { l -> LogRow(s, l) { vm.push(Screen.LogDetail(l.id)) } }
            }
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { vm.push(Screen.History(Kind.PROJECT.name, id)) }) { Text("변경 이력") }
            // 상태를 바꾸는 버튼은 지금 할 수 있는 것 하나만 보여준다.
            when {
                p.deletedAt != null -> {}
                p.closedAt != null -> TextButton(onClick = { reopening = true }) { Text("다시 진행") }
                Rules.canDelete(s, id) -> TextButton(onClick = { deleting = true }) { Text("과제 삭제", color = MaterialTheme.colorScheme.error) }
                else -> TextButton(onClick = { closing = true }) { Text("과제 마치기") }
            }
        }
    }

    if (closing) {
        val check = Rules.closeCheck(s, id)
        val stopped = check.kind == CloseKind.STOPPED
        val left = listOfNotNull("Job ${check.openJobs}개".takeIf { check.openJobs > 0 }, "이슈 ${check.openIssues}개".takeIf { check.openIssues > 0 })
        ReasonDialog(
            "${p.code} 과제를 마칠까요?", "마치기",
            when {
                !stopped -> "완료로 기록합니다."
                left.isEmpty() -> "완료한 Job이 없어 중단으로 기록합니다."
                else -> "${left.joinToString()}가 남아 중단으로 기록합니다."
            } + "\n'지난 과제'로 옮기며, 나중에 다시 진행할 수 있습니다.",
            stopped, vm.busy, { closing = false },
        ) { r -> vm.save<CloseKind>("과제를 마쳤습니다.", { closing = false; vm.pop() }) { it.closeProject(id, r) } }
    }
    if (reopening) ReasonDialog("${p.code} 과제를 다시 진행할까요?", "다시 진행", "", true, vm.busy, { reopening = false }) { r ->
        vm.save<Unit>("과제를 다시 진행합니다.", { reopening = false }) { it.reopenProject(id, r) }
    }
    s.goal(goalDialog)?.let { goal ->
        val blocked = !goal.canceled && s.jobsOf(id).any { it.goalId == goal.id }
        CancelDialog(vm, Kind.GOAL, goal.id, goal.canceled,
            goal.text + if (blocked) "\n이 목표의 Job을 먼저 취소해야 합니다." else "\n목록에서 빠지고 기록은 남습니다.", !blocked) { goalDialog = null }
    }

    if (addingGoal) {
        var text by rememberSaveable { mutableStateOf("") }
        Confirm("달성목표 추가", "저장", { addingGoal = false }, enabled = text.isNotBlank() && !vm.busy, onConfirm = {
            vm.save<Long>("달성목표를 추가했습니다.", { addingGoal = false }) { it.addGoal(id, text) }
        }) {
            Field("달성목표", text, { text = it }, lines = 2)
            Hint("저장한 뒤에는 고칠 수 없습니다. 잘못 추가했으면 목표를 눌러 취소하세요.")
        }
    }
    if (deleting) {
        var reason by rememberSaveable { mutableStateOf("") }
        Confirm("${p.code} 과제를 삭제할까요?", "삭제", { deleting = false }, enabled = !vm.busy, onConfirm = {
            vm.save<Unit>("과제를 삭제했습니다.", { deleting = false; vm.pop() }) { it.deleteProject(id, reason) }
        }) {
            Text("Job, 이슈, 로그와 함께 목록에서 사라집니다. 기록은 '지난 과제'에서 계속 볼 수 있지만 되살리거나 편집할 수 없습니다.")
            Field("삭제 사유 (선택)", reason, { reason = it })
        }
    }
}

/** 이전/이후 관계를 설정한다. 관계가 없는 Job 끼리는 병행이다. */
@Composable
private fun ScheduleSection(vm: AppViewModel, project: Project, readOnly: Boolean) {
    val s = vm.data
    val jobs = s.jobsOf(project.id)
    if (!readOnly && jobs.size >= 2) {
        var pred by rememberSaveable { mutableStateOf<Long?>(null) }
        var succ by rememberSaveable { mutableStateOf<Long?>(null) }
        SectionTitle("선후 관계 추가")
        Picker("이전 Job", s.job(pred), jobs, { "${it.code} ${it.what}" }) { pred = it.id; if (succ == it.id) succ = null }
        // 순환이 되는 조합은 처음부터 고를 수 없게 한다.
        val candidates = jobs.filter { j -> pred == null || (!Rules.wouldCycle(s.links, pred!!, j.id) && JobLink(pred!!, j.id) !in s.links) }
        Picker("이후 Job", s.job(succ), candidates, { "${it.code} ${it.what}" }) { succ = it.id }
        SaveButton("이 순서로 연결", pred != null && succ != null && !vm.busy) {
            val a = pred; val b = succ
            if (a != null && b != null) vm.save<Unit>("선후 관계를 설정했습니다.", { succ = null }) { it.link(a, b) }
        }
    }
    val ids = jobs.map { it.id }.toSet()
    val links = s.links.filter { l -> l.pred in ids && l.succ in ids }
    SectionTitle("설정된 관계 ${links.size}")
    Hint("관계가 없는 Job끼리는 병행할 수 있습니다.")
    links.forEach { l ->
        val a = s.job(l.pred); val b = s.job(l.succ)
        if (a != null && b != null) Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${a.code} ${a.what}")
                    Hint("다음에")
                    Text("${b.code} ${b.what}")
                }
                if (!readOnly) TextButton(onClick = { vm.save<Unit>("관계를 해제했습니다.") { it.unlink(l.pred, l.succ) } }, enabled = !vm.busy) { Text("해제") }
            }
        }
    }
    FlowView(vm, project)
    TimelineView(vm, listOf(project))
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

@Composable
fun DeletedScreen(vm: AppViewModel) = Page {
    val list = vm.data.pastProjects
    if (list.isEmpty()) Hint("마쳤거나 삭제한 과제가 없습니다.")
    list.forEach { p ->
        Panel({ vm.push(Screen.ProjectDetail(p.id)) }) {
            CodeText(p.code)
            Text(p.name, style = MaterialTheme.typography.titleMedium)
            EndBadge(p)
        }
    }
}
