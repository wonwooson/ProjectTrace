package com.gwaje.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.Screen
import com.gwaje.app.domain.*

@Composable
fun LogListScreen(vm: AppViewModel) {
    val s = vm.data
    var filter by rememberSaveable { mutableStateOf(0) }
    val all = s.activeLogs
    val unlinked = all.filter { !it.linked }
    val list = if (filter == 1) unlinked else all
    var limit by rememberSaveable { mutableStateOf(100) }
    var showCanceled by rememberSaveable { mutableStateOf(false) }
    Page {
        Choice(listOf("전체 ${all.size}", "미연결 ${unlinked.size}"), filter) { filter = it }
        if (list.isEmpty()) Hint(if (filter == 1) "미연결 로그가 없습니다." else "로그가 없습니다. ＋ 버튼으로 바로 기록하세요.")
        list.take(limit).groupBy { it.date }.forEach { (date, logs) ->
            SectionTitle(if (date == vm.today) "$date 오늘" else date.toString())
            logs.forEach { l -> LogRow(s, l, vm.today) { vm.push(Screen.LogDetail(l.id)) } }
        }
        if (list.size > limit) PillButton(onClick = { limit += 100 }) { Text("이전 로그 더 보기") }
        // 과제에 속하지 않은 로그는 과제 화면에서 찾을 수 없으므로 여기서 보여준다.
        val canceled = s.canceledFreeLogs
        if (canceled.isNotEmpty()) {
            PillButton(onClick = { showCanceled = !showCanceled }) { Text("취소한 로그 ${canceled.size}") }
            if (showCanceled) canceled.forEach { l -> LogRow(s, l, vm.today) { vm.push(Screen.LogDetail(l.id)) } }
        }
    }
}

/** 과제를 먼저 고르고, 그 안의 Job 또는 이슈를 고른다. [goalId] 가 그 과제의 목표면 그 목표의 것만 보여준다. */
@Composable
private fun TargetPicker(s: Snapshot, goalId: Long?, projectId: Long?, jobId: Long?, issueId: Long?, onChange: (Long?, Long?, Long?) -> Unit) {
    var byIssue by rememberSaveable { mutableStateOf(issueId != null) }
    Picker("과제", s.project(projectId), s.activeProjects, { it.name }, "등록된 과제가 없습니다") { if (it.id != projectId) onChange(it.id, null, null) }
    if (projectId == null) return
    val goal = s.goal(goalId)?.takeIf { it.projectId == projectId }
    goal?.let { Hint("달성목표: ${it.text}") }
    Choice(listOf("Job", "이슈"), if (byIssue) 1 else 0) { byIssue = it == 1; onChange(projectId, null, null) }
    if (byIssue) Picker("이슈", s.issue(issueId), goal?.let { s.issuesOfGoal(it.id) } ?: s.issuesOf(projectId), { it.problem }, "등록된 이슈가 없습니다") { onChange(projectId, null, it.id) }
    else Picker("Job", s.job(jobId), goal?.let { s.jobsOfGoal(it.id) } ?: s.jobsOf(projectId), { it.what }, "등록된 Job이 없습니다") { onChange(projectId, it.id, null) }
}

@Composable
fun NewLogScreen(vm: AppViewModel, init: Screen.NewLog) {
    val s = vm.data
    var text by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(vm.today) }
    var projectId by rememberSaveable { mutableStateOf(init.projectId) }
    var jobId by rememberSaveable { mutableStateOf(init.jobId) }
    var issueId by rememberSaveable { mutableStateOf(init.issueId) }
    var complete by rememberSaveable { mutableStateOf(init.complete) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var hasDue by rememberSaveable { mutableStateOf(false) }
    var due by rememberSaveable { mutableStateOf(vm.today) }
    val job = s.job(jobId)
    val completing = complete && job != null && !job.done
    val save = {
        vm.save<Long>(if (completing) "로그를 등록하고 Job을 완료했습니다." else "로그를 등록했습니다.", { confirming = false; vm.pop() }) {
            it.addLog(text, date, jobId, issueId, completing, due.takeIf { hasDue && !completing })
        }
    }

    Page {
        Field("한 일 또는 할 일", text, { text = it }, lines = 5)
        DateField("날짜", date) { date = it }
        // Job 을 완료하는 로그는 이미 한 일이므로 기한을 받지 않는다.
        if (!completing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("기한이 있는 할 일", modifier = Modifier.weight(1f))
                Switch(checked = hasDue, onCheckedChange = { hasDue = it })
            }
            if (hasDue) DateField("기한", due) { due = it }
        }
        SectionTitle("연결 (나중에 해도 됩니다)") {
            if (projectId != null) PillButton(onClick = { projectId = null; jobId = null; issueId = null; complete = false }) { Text("연결 안 함") }
        }
        // 연결을 비우면 선택 단계도 처음부터 다시 시작한다.
        key(projectId == null) {
            TargetPicker(s, init.goalId, projectId, jobId, issueId) { p, j, i -> projectId = p; jobId = j; issueId = i; if (j == null) complete = false }
        }
        if (projectId != null && jobId == null && issueId == null) Hint("Job이나 이슈를 고르지 않으면 미연결 로그로 저장됩니다.")
        if (job != null && !job.done) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("이 로그로 Job 완료", modifier = Modifier.weight(1f))
            Switch(checked = complete, onCheckedChange = { complete = it })
        }
        Hint("로그 내용은 등록 후 고칠 수 없습니다. 바로잡을 내용은 새 로그로 남기세요.")
        SaveButton(if (completing) "저장하고 Job 완료" else "로그 등록", text.isNotBlank() && !vm.busy) { if (completing) confirming = true else save() }
    }
    if (confirming && job != null) {
        Confirm("Job을 완료할까요?", "완료", { confirming = false }, enabled = !vm.busy, onConfirm = { save() }) {
            Text(job.what)
            Text("되돌리려면 사유가 필요합니다.")
            val pending = s.predsOf(job.id).filter { !it.done }
            if (pending.isNotEmpty()) Text("아직 끝나지 않은 이전 Job: ${jobNames(pending)}")
            val open = s.issuesOfJob(job.id).filter { it.stage != IssueStage.CLOSED }
            if (open.isNotEmpty()) Text("아직 닫히지 않은 이슈: ${open.joinToString { "'${it.problem.brief()}'" }}")
        }
    }
}

@Composable
fun LogDetailScreen(vm: AppViewModel, id: Long) {
    val s = vm.data
    val log = s.log(id) ?: return
    val readOnly = s.locked(log)
    val parentLocked = s.job(log.jobId)?.let { s.locked(it) } == true || s.issue(log.issueId)?.let { s.locked(it) } == true
    val completedBy = s.job(log.jobId)?.completedLogId == id
    var linking by rememberSaveable { mutableStateOf(false) }
    var changing by rememberSaveable { mutableStateOf(false) }
    var undoing by rememberSaveable { mutableStateOf(false) }
    Page {
        Hint("${log.date}, 등록 ${log.createdAt.formatTime()}")
        if (log.canceled) CanceledBadge()
        val logIssue = s.issue(log.issueId)
        if (logIssue?.canceled == true) Hint("취소한 이슈에 속해 조회만 할 수 있습니다. 먼저 되돌릴 항목: ${logIssue.problem}")
        (s.job(log.jobId) ?: s.job(logIssue?.jobId))?.let { LockHint(s, it) }
        Text(log.text, style = MaterialTheme.typography.bodyLarge)
        if (log.due != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("기한 ${log.due}")
            log.doneAt?.let { Hint("${it.formatTime()} 완료") } ?: if (!log.canceled) DueText(log.due, vm.today) else Unit
            Spacer(Modifier.weight(1f))
            if (!readOnly && !log.done) PillButton(onClick = { changing = true }) { Text("기한 변경") }
        } else if (!readOnly && !completedBy) PillButton(onClick = { changing = true }) { Text("기한 넣기") }
        if (log.due != null && !log.done && !readOnly) {
            Button(onClick = { vm.save<Unit>("완료했습니다.") { it.completeLog(id) } }, enabled = !vm.busy, shape = RoundedCornerShape(8.dp)) { Text("완료") }
            TargetButton(vm, Kind.LOG, id)
        }
        SectionTitle("연결")
        Text(linkText(s, log) ?: "연결되지 않았습니다.")
        if (completedBy) Hint("이 로그로 Job을 완료했기 때문에 연결을 바꿀 수 없습니다.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            log.jobId?.let { j -> PillButton(onClick = { vm.push(Screen.JobDetail(j)) }) { Text("Job 열기") } }
            log.issueId?.let { i -> PillButton(onClick = { vm.push(Screen.IssueDetail(i)) }) { Text("이슈 열기") } }
        }
        if (!readOnly && !completedBy) {
            if (!linking) OutlinedButton(onClick = { linking = true }, shape = RoundedCornerShape(8.dp)) { Text(if (log.linked) "연결 바꾸기" else "Job 또는 이슈에 연결") }
            else {
                var p by rememberSaveable { mutableStateOf(s.projectOf(log)?.id) }
                var j by rememberSaveable { mutableStateOf(log.jobId) }
                var i by rememberSaveable { mutableStateOf(log.issueId) }
                TargetPicker(s, null, p, j, i) { a, b, c -> p = a; j = b; i = c }
                SaveButton("연결 저장", (j != null || i != null) && (j != log.jobId || i != log.issueId) && !vm.busy) {
                    val job = j; val issue = i
                    vm.save<Unit>("로그를 연결했습니다.", { linking = false }) { it.linkLog(id, job, issue) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!parentLocked && !completedBy) {
                if (log.done && !log.canceled) PillButton(onClick = { undoing = true }) { Text("완료 되돌리기") }
                else CancelButton(vm, Kind.LOG, id, log.canceled)
            }
        }
    }
    if (changing) DueDialog(vm, log.due, { changing = false }) { r, d, reason -> r.changeLogDue(id, d, reason) }
    if (undoing) ReasonDialog("로그 완료를 되돌릴까요?", "완료 되돌리기", "다시 할 일로 표시됩니다.", true, vm.busy, { undoing = false }) { r ->
        vm.save<Unit>("완료를 되돌렸습니다.", { undoing = false }) { it.undoLog(id, r) }
    }
}
