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
fun IssueListScreen(vm: AppViewModel) {
    val s = vm.data
    var filter by rememberSaveable { mutableStateOf(0) }
    val all = s.activeIssues
    val lists = listOf(
        all.filter { it.stage == IssueStage.PROBLEM }, all.filter { it.stage == IssueStage.ACTION }, all.filter { it.stage == IssueStage.CLOSED },
    )
    Page {
        Choice(listOf("조치 대기", "확인 대기", "완료").mapIndexed { i, l -> "$l ${lists[i].size}" }, filter) { filter = it }
        val list = if (filter == 2) lists[2].sortedByDescending { it.checkDoneAt } else lists[filter].sortedBy { it.createdAt }
        if (list.isEmpty()) Hint("해당하는 이슈가 없습니다.")
        list.forEach { i -> IssueRow(s, i, vm.today) { vm.push(Screen.IssueDetail(i.id)) } }
    }
}

@Composable
fun IssueDetailScreen(vm: AppViewModel, id: Long) {
    val s = vm.data
    val issue = s.issue(id) ?: return
    val job = s.job(issue.jobId) ?: return
    val readOnly = s.locked(issue)
    var changing by rememberSaveable { mutableStateOf(false) }
    val w = if (readOnly) null else Rules.warning(issue, vm.today)

    Page {
        Hint("${s.project(job.projectId)?.name.orEmpty()} > ${job.code} ${job.what}")
        if (issue.canceled) CanceledBadge()
        LockHint(s, job)
        if (w != null) Badge("경고: ${w.type.label} ${w.days}일째", MaterialTheme.colorScheme.error)

        issue.due?.let { due ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${if (issue.stage == IssueStage.PROBLEM) "조치" else "확인"} 기한 $due")
                if (!issue.canceled) Hint(dDay(due, vm.today))
                Spacer(Modifier.weight(1f))
                if (!readOnly) TextButton(onClick = { changing = true }) { Text("기한 변경") }
            }
        }
        TargetButton(vm, Kind.ISSUE, id)

        SectionTitle("1. 문제점")
        Panel {
            Text(issue.problem)
            Hint("등록 ${issue.createdAt.formatTime()}")
        }
        StageEditor(vm, "2. 조치", issue.actionText, issue.actionDoneAt, "조치 완료", !readOnly, "기한 ${issue.actionDueDate}") { t, d ->
            vm.save<Unit>("조치를 저장했습니다.") { it.saveAction(id, t, d) }
        }
        StageEditor(vm, "3. 확인", issue.checkText, issue.checkDoneAt, "확인 완료", !readOnly, issue.checkDueDate?.let { "기한 $it" } ?: "조치 완료 후 ${CHECK_LIMIT_DAYS}일 이내") { t, d ->
            vm.save<Unit>("확인을 저장했습니다.") { it.saveCheck(id, t, d) }
        }

        val logs = s.logs.filter { it.issueId == id && !it.canceled }
        SectionTitle("로그 ${logs.size}") {
            if (!readOnly) TextButton(onClick = { vm.push(Screen.NewLog(job.projectId, null, id, false)) }) { Text("로그 쓰기") }
        }
        logs.forEach { l -> LogRow(s, l) { vm.push(Screen.LogDetail(l.id)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!s.locked(job)) CancelButton(vm, Kind.ISSUE, id, issue.canceled)
        }
    }
    issue.due?.let { due -> if (changing) DueDialog(vm, due, { changing = false }) { r, d, reason -> r.changeIssueDue(id, d, reason) } }
}

@Composable
private fun StageEditor(vm: AppViewModel, title: String, saved: String, doneAt: Long?, doneLabel: String, editable: Boolean, limit: String, onSave: (String, Boolean) -> Unit) {
    // 저장된 값이 바뀌면 입력칸도 새 값에서 다시 시작한다.
    var text by rememberSaveable(saved) { mutableStateOf(saved) }
    var done by rememberSaveable(doneAt) { mutableStateOf(doneAt != null) }
    SectionTitle(title) { Hint(if (doneAt != null) "완료 ${doneAt.formatTime()}" else limit) }
    if (!editable) { Panel { Text(saved.ifEmpty { "내용 없음" }) }; return }
    Field("내용", text, { text = it }, lines = 2)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Switch(checked = done, onCheckedChange = { done = it })
        Text(doneLabel, modifier = Modifier.weight(1f))
        Button(onClick = { onSave(text, done) }, enabled = !vm.busy && (text.trim() != saved || done != (doneAt != null)), shape = RoundedCornerShape(8.dp)) { Text("저장") }
    }
}

@Composable
fun NewIssueScreen(vm: AppViewModel, initialProject: Long?, initialJob: Long?) {
    val s = vm.data
    var projectId by rememberSaveable { mutableStateOf(initialProject) }
    var jobId by rememberSaveable { mutableStateOf(initialJob) }
    var problem by rememberSaveable { mutableStateOf("") }
    Page {
        Picker("과제", s.project(projectId), s.activeProjects, { "${it.code} ${it.name}" }, "먼저 과제를 등록하세요") {
            if (projectId != it.id) { projectId = it.id; jobId = null }
        }
        Picker("Job", s.job(jobId), projectId?.let { s.jobsOf(it) }.orEmpty(), { "${it.code} ${it.what}" }, if (projectId == null) "과제를 먼저 선택하세요" else "과제에 Job을 먼저 등록하세요") { jobId = it.id }
        Field("문제점", problem, { problem = it }, lines = 4)
        Hint("문제점은 등록 후 고칠 수 없습니다. 조치와 확인은 언제든지 편집할 수 있습니다.")
        SaveButton("이슈 등록", jobId != null && problem.isNotBlank() && !vm.busy) {
            val j = jobId
            if (j != null) vm.save<Long>("이슈를 등록했습니다.", { vm.pop() }) { it.createIssue(j, problem) }
        }
    }
}
