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
            logs.forEach { l -> LogRow(s, l) { vm.push(Screen.LogDetail(l.id)) } }
        }
        if (list.size > limit) TextButton(onClick = { limit += 100 }) { Text("이전 로그 더 보기") }
        // 과제에 속하지 않은 로그는 과제 화면에서 찾을 수 없으므로 여기서 보여준다.
        val canceled = s.canceledFreeLogs
        if (canceled.isNotEmpty()) {
            TextButton(onClick = { showCanceled = !showCanceled }) { Text("취소한 로그 ${canceled.size}") }
            if (showCanceled) canceled.forEach { l -> LogRow(s, l) { vm.push(Screen.LogDetail(l.id)) } }
        }
    }
}

/** 과제를 먼저 고르고, 그 안의 Job 또는 이슈를 고른다. */
@Composable
private fun TargetPicker(s: Snapshot, projectId: Long?, jobId: Long?, issueId: Long?, onChange: (Long?, Long?, Long?) -> Unit) {
    var byIssue by rememberSaveable { mutableStateOf(issueId != null) }
    Picker("과제", s.project(projectId), s.activeProjects, { "${it.code} ${it.name}" }, "등록된 과제가 없습니다") { if (it.id != projectId) onChange(it.id, null, null) }
    if (projectId == null) return
    Choice(listOf("Job", "이슈"), if (byIssue) 1 else 0) { byIssue = it == 1; onChange(projectId, null, null) }
    if (byIssue) Picker("이슈", s.issue(issueId), s.issuesOf(projectId), { "${it.code} ${it.problem}" }, "이 과제에 이슈가 없습니다") { onChange(projectId, null, it.id) }
    else Picker("Job", s.job(jobId), s.jobsOf(projectId), { "${it.code} ${it.what}" }, "이 과제에 Job이 없습니다") { onChange(projectId, it.id, null) }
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
    val job = s.job(jobId)
    val completing = complete && job != null && !job.done
    val save = {
        vm.save<Long>(if (completing) "로그를 등록하고 Job을 완료했습니다." else "로그를 등록했습니다.", { confirming = false; vm.pop() }) {
            it.addLog(text, date, jobId, issueId, completing)
        }
    }

    Page {
        Field("오늘 한 일", text, { text = it }, lines = 5)
        DateField("날짜", date) { date = it }
        SectionTitle("연결 (나중에 해도 됩니다)") {
            if (projectId != null) TextButton(onClick = { projectId = null; jobId = null; issueId = null; complete = false }) { Text("연결 안 함") }
        }
        // 연결을 비우면 선택 단계도 처음부터 다시 시작한다.
        key(projectId == null) {
            TargetPicker(s, projectId, jobId, issueId) { p, j, i -> projectId = p; jobId = j; issueId = i; if (j == null) complete = false }
        }
        if (projectId != null && jobId == null && issueId == null) Hint("Job이나 이슈를 고르지 않으면 미연결 로그로 저장됩니다.")
        if (job != null && !job.done) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("이 로그로 ${job.code} 완료", modifier = Modifier.weight(1f))
            Switch(checked = complete, onCheckedChange = { complete = it })
        }
        Hint("로그 내용은 등록 후 고칠 수 없습니다. 바로잡을 내용은 새 로그로 남기세요.")
        SaveButton(if (completing) "저장하고 Job 완료" else "로그 등록", text.isNotBlank() && !vm.busy) { if (completing) confirming = true else save() }
    }
    if (confirming && job != null) {
        Confirm("${job.code} Job을 완료할까요?", "완료", { confirming = false }, enabled = !vm.busy, onConfirm = { save() }) {
            Text(job.what)
            Text("되돌리려면 사유가 필요합니다.")
            val pending = s.predsOf(job.id).filter { !it.done }
            if (pending.isNotEmpty()) Text("아직 끝나지 않은 이전 Job: ${pending.joinToString { it.code }}")
            val open = s.issuesOfJob(job.id).filter { it.stage != IssueStage.CLOSED }
            if (open.isNotEmpty()) Text("아직 닫히지 않은 이슈: ${open.joinToString { it.code }}")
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
    Page {
        Hint("${log.date}, 등록 ${log.createdAt.formatTime()}")
        if (log.canceled) CanceledBadge()
        val logIssue = s.issue(log.issueId)
        if (logIssue?.canceled == true) Hint("취소한 이슈에 속해 조회만 할 수 있습니다. 먼저 되돌릴 항목: ${logIssue.code}")
        (s.job(log.jobId) ?: s.job(logIssue?.jobId))?.let { LockHint(s, it) }
        Text(log.text, style = MaterialTheme.typography.bodyLarge)
        SectionTitle("연결")
        Text(linkText(s, log) ?: "연결되지 않았습니다.")
        if (completedBy) Hint("이 로그로 Job을 완료했기 때문에 연결을 바꿀 수 없습니다.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            log.jobId?.let { j -> TextButton(onClick = { vm.push(Screen.JobDetail(j)) }) { Text("Job 열기") } }
            log.issueId?.let { i -> TextButton(onClick = { vm.push(Screen.IssueDetail(i)) }) { Text("이슈 열기") } }
        }
        if (!readOnly && !completedBy) {
            if (!linking) OutlinedButton(onClick = { linking = true }, shape = RoundedCornerShape(8.dp)) { Text(if (log.linked) "연결 바꾸기" else "Job 또는 이슈에 연결") }
            else {
                var p by rememberSaveable { mutableStateOf(s.projectOf(log)?.id) }
                var j by rememberSaveable { mutableStateOf(log.jobId) }
                var i by rememberSaveable { mutableStateOf(log.issueId) }
                TargetPicker(s, p, j, i) { a, b, c -> p = a; j = b; i = c }
                SaveButton("연결 저장", (j != null || i != null) && (j != log.jobId || i != log.issueId) && !vm.busy) {
                    val job = j; val issue = i
                    vm.save<Unit>("로그를 연결했습니다.", { linking = false }) { it.linkLog(id, job, issue) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { vm.push(Screen.History(Kind.LOG.name, id)) }) { Text("변경 이력") }
            if (!parentLocked && !completedBy) CancelButton(vm, Kind.LOG, id, log.canceled)
        }
    }
}
