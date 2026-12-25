package com.gwaje.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
fun JobDetailScreen(vm: AppViewModel, id: Long) {
    val s = vm.data
    val job = s.job(id) ?: return
    val project = s.project(job.projectId) ?: return
    val readOnly = s.locked(job)
    var changing by rememberSaveable { mutableStateOf(false) }
    var undoing by rememberSaveable { mutableStateOf(false) }

    Page {
        Hint("${project.code} ${project.name} > ${s.goal(job.goalId)?.text.orEmpty()}")
        Text(job.what, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (job.canceled) CanceledBadge() else StatusBadge(Rules.status(s, job, vm.today))
            Text("기한 ${job.due}")
            if (!job.done && !job.canceled) Hint(dDay(job.due, vm.today))
            Spacer(Modifier.weight(1f))
            if (!job.done && !readOnly) TextButton(onClick = { changing = true }) { Text("기한 변경") }
        }
        LockHint(s, job, self = true)
        if (job.done) Hint("${job.completedAt?.formatTime().orEmpty()} 완료, 완료 로그 ${job.completedLogId?.let { Kind.LOG.code(it) }.orEmpty()}")
        if (!job.canceled && Rules.dueConflict(s, job)) Text("이전 Job의 기한이 이 Job보다 늦습니다.", color = MaterialTheme.colorScheme.error)

        if (!readOnly) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!job.done) Button(onClick = { vm.push(Screen.NewLog(project.id, id, null, true)) }, shape = RoundedCornerShape(8.dp)) { Text("로그 쓰고 완료") }
                OutlinedButton(onClick = { vm.push(Screen.NewLog(project.id, id, null, false)) }, shape = RoundedCornerShape(8.dp)) { Text("로그 쓰기") }
            }
        }

        val preds = s.predsOf(id); val succs = s.succsOf(id)
        SectionTitle("선후 관계")
        if (preds.isEmpty() && succs.isEmpty()) Hint("설정된 관계가 없습니다. 다른 Job과 병행할 수 있습니다.")
        if (preds.isNotEmpty()) Hint("이전 Job")
        preds.forEach { j -> JobRow(s, j, vm.today) { vm.push(Screen.JobDetail(j.id)) } }
        if (succs.isNotEmpty()) Hint("이후 Job")
        succs.forEach { j -> JobRow(s, j, vm.today) { vm.push(Screen.JobDetail(j.id)) } }

        val issues = s.issuesOfJob(id)
        SectionTitle("이슈 ${issues.size}") { if (!readOnly) TextButton(onClick = { vm.push(Screen.NewIssue(project.id, id)) }) { Text("이슈 등록") } }
        issues.asReversed().forEach { i -> IssueRow(s, i, vm.today) { vm.push(Screen.IssueDetail(i.id)) } }

        val logs = s.logs.filter { it.jobId == id && !it.canceled }
        SectionTitle("로그 ${logs.size}")
        logs.forEach { l -> LogRow(s, l) { vm.push(Screen.LogDetail(l.id)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 과제나 달성목표 때문에 잠겼으면 여기서 바꿀 수 있는 것이 없다.
            if (!s.isReadOnly(project.id) && s.goal(job.goalId)?.canceled != true) {
                if (job.done) TextButton(onClick = { undoing = true }) { Text("완료 되돌리기", color = MaterialTheme.colorScheme.error) }
                else CancelButton(vm, Kind.JOB, id, job.canceled, listOfNotNull(
                    "목록과 계산에서 빠지고 기록은 남습니다. 나중에 되돌릴 수 있습니다.",
                    "이 Job의 이슈 ${issues.size}개도 목록과 경고에서 빠집니다.".takeIf { issues.isNotEmpty() },
                    "더 이상 이 Job을 기다리지 않는 Job: ${succs.joinToString { it.code }}".takeIf { succs.isNotEmpty() },
                    "앞뒤 Job은 자동으로 연결하지 않습니다. 필요하면 과제의 일정에서 연결하세요.".takeIf { preds.isNotEmpty() && succs.isNotEmpty() },
                ).joinToString("\n"))
            }
        }
    }

    if (undoing) {
        val finished = s.succsOf(id).filter { it.done }
        ReasonDialog(
            "${job.code} 완료를 되돌릴까요?", "완료 되돌리기",
            "완료 로그는 그대로 남습니다. 다시 완료하려면 새 로그를 써야 합니다." +
                if (finished.isEmpty()) "" else "\n이미 완료된 이후 Job: ${finished.joinToString { it.code }}",
            true, vm.busy, { undoing = false },
        ) { r -> vm.save<Unit>("완료를 되돌렸습니다.", { undoing = false }) { it.undoComplete(id, r) } }
    }

    if (changing) {
        var due by rememberSaveable { mutableStateOf(job.due) }
        var reason by rememberSaveable { mutableStateOf("") }
        Confirm("기한 변경", "변경", { changing = false }, enabled = reason.isNotBlank() && due != job.due && !vm.busy, onConfirm = {
            vm.save<Unit>("기한을 변경했습니다.", { changing = false }) { it.changeDue(id, due, reason) }
        }) {
            Hint("현재 기한 ${job.due}")
            DateField("새 기한", due) { due = it }
            Field("변경 사유 (필수)", reason, { reason = it }, lines = 2)
        }
    }
}

@Composable
fun NewJobScreen(vm: AppViewModel, initialProject: Long?) {
    val s = vm.data
    var projectId by rememberSaveable { mutableStateOf(initialProject) }
    var goalId by rememberSaveable { mutableStateOf<Long?>(null) }
    var what by rememberSaveable { mutableStateOf("") }
    var due by rememberSaveable { mutableStateOf(vm.today.plusDays(7)) }
    // null 이면 아직 고르지 않은 상태로, 가장 최근에 등록한 Job 을 쓴다.
    var predIds by rememberSaveable { mutableStateOf<List<Long>?>(null) }

    val goals = projectId?.let { s.goalsOf(it) }.orEmpty()
    val goal = goals.firstOrNull { it.id == goalId } ?: goals.singleOrNull()
    val jobs = projectId?.let { s.jobsOf(it) }.orEmpty()
    val preds = predIds?.let { ids -> jobs.filter { it.id in ids } } ?: jobs.takeLast(1)
    // 이전 Job 이 모두 같으면 같은 때에 시작할 수 있다.
    val together = jobs.filter { j -> !j.done && s.predsOf(j.id).map { it.id }.toSet() == preds.map { it.id }.toSet() }

    Page {
        Picker("과제", s.project(projectId), s.activeProjects, { "${it.code} ${it.name}" }, "먼저 과제를 등록하세요") {
            if (projectId != it.id) { projectId = it.id; goalId = null; predIds = null }
        }
        Picker("달성목표", goal, goals, { "${it.code} ${it.text}" }, if (projectId == null) "과제를 먼저 선택하세요" else "과제에 달성목표를 먼저 추가하세요") { goalId = it.id }
        Field("무엇을", what, { what = it }, lines = 2)
        DateField("언제까지", due) { due = it }
        if (jobs.isNotEmpty()) {
            MultiPicker("이전 Job (여러 개 선택 가능)", preds, jobs.asReversed(), { it.code }, { "${it.code} ${it.what}" }, "없음") { j ->
                val now = preds.map { it.id }
                predIds = if (j.id in now) now - j.id else now + j.id
            }
            Hint(
                (if (preds.isEmpty()) "다른 Job을 기다리지 않고 시작합니다." else "${preds.joinToString { it.code }} 완료 후 시작합니다.") +
                    (if (together.isEmpty()) "" else " ${together.joinToString { it.code }}도 같은 때에 시작할 수 있습니다.") +
                    " 나중에 과제의 일정에서 바꿀 수 있습니다."
            )
            preds.filter { !it.done && it.due.isAfter(due) }.forEach { Text("${it.code}의 기한(${it.due})이 이 Job보다 늦습니다.", color = MaterialTheme.colorScheme.error) }
        }
        Hint("등록 후 내용은 고칠 수 없고, 기한은 사유를 남기고 바꿀 수 있습니다.")
        SaveButton("Job 등록", goal != null && what.isNotBlank() && !vm.busy) {
            val g = goal?.id
            val ids = preds.map { it.id }
            if (g != null) vm.save<Long>("Job을 등록했습니다.", { vm.pop() }) { it.createJob(g, what, due, ids) }
        }
    }
}
