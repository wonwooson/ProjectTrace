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
        Hint("Job")
        Text(job.what, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (job.canceled) CanceledBadge() else StatusBadge(Rules.status(s, job, vm.today))
            Text("기한 ${job.due}")
            if (!job.done && !job.canceled) DueText(job.due, vm.today)
            Spacer(Modifier.weight(1f))
            if (!job.done && !readOnly) PillButton(onClick = { changing = true }) { Text("기한 변경") }
        }
        LockHint(s, job, self = true)
        if (job.done) Hint("${job.completedAt?.formatTime().orEmpty()} 완료")
        if (!job.canceled && Rules.dueConflict(s, job)) WarnText("이전 Job의 기한이 이 Job보다 늦습니다")

        // 이슈, To do, 완료하지 않는 로그는 ＋ 버튼으로 등록한다.
        if (!readOnly && !job.done) Button(onClick = { vm.push(Screen.NewLog(false, id, complete = true)) }, shape = RoundedCornerShape(8.dp)) { Text("로그 쓰고 완료") }

        TargetButton(vm, Kind.JOB, id)

        val preds = s.predsOf(id); val succs = s.succsOf(id)
        SectionTitle("선후 관계")
        Hint(if (preds.isEmpty() && succs.isEmpty()) "설정된 관계가 없습니다. 목표 화면의 흐름도에서 연결합니다." else "목표 화면의 흐름도에서 바꿉니다.")
        if (preds.isNotEmpty()) Hint("이전 Job")
        preds.forEach { j -> LinkRow(vm, job, j, JobLink(j.id, id)) }
        if (succs.isNotEmpty()) Hint("이후 Job")
        succs.forEach { j -> LinkRow(vm, job, j, JobLink(id, j.id)) }

        val issues = s.issuesOfJob(id)
        SectionTitle("이슈 ${issues.size}")
        issues.asReversed().forEach { i -> IssueRow(s, i, vm.today) { vm.push(Screen.IssueDetail(i.id)) } }

        NoteSections(vm, s.logs.filter { it.jobId == id && !it.canceled })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 과제나 달성목표 때문에 잠겼으면 여기서 바꿀 수 있는 것이 없다.
            if (!s.isReadOnly(project.id) && s.goal(job.goalId)?.canceled != true) {
                if (job.done) PillButton(onClick = { undoing = true }) { Text("완료 되돌리기") }
                else CancelButton(vm, Kind.JOB, id, job.canceled, listOfNotNull(
                    "목록과 계산에서 빠지고 기록은 남습니다. 나중에 되돌릴 수 있습니다.",
                    "이 Job의 이슈 ${issues.size}개도 목록과 경고에서 빠집니다.".takeIf { issues.isNotEmpty() },
                    "더 이상 이 Job을 기다리지 않는 Job: ${jobNames(succs)}".takeIf { succs.isNotEmpty() },
                    "앞뒤 Job은 자동으로 연결하지 않습니다. 필요하면 목표 화면의 흐름도에서 연결하세요.".takeIf { preds.isNotEmpty() && succs.isNotEmpty() },
                ).joinToString("\n"))
            }
        }
    }

    if (undoing) {
        val finished = s.succsOf(id).filter { it.done }
        ReasonDialog(
            "Job 완료를 되돌릴까요?", "완료 되돌리기",
            "완료 로그는 그대로 남습니다. 다시 완료하려면 새 로그를 써야 합니다." +
                if (finished.isEmpty()) "" else "\n이미 완료된 이후 Job: ${jobNames(finished)}",
            true, vm.busy, { undoing = false },
        ) { r -> vm.save<Unit>("완료를 되돌렸습니다.", { undoing = false }) { it.undoComplete(id, r) } }
    }

    if (changing) DueDialog(vm, job.due, { changing = false }) { r, due, reason -> r.changeDue(id, due, reason) }
}

/** 같은 목표의 관계는 흐름도에서 바꾼다. 예전에 만든 다른 목표와의 관계는 흐름도에 없으므로 여기서 해제한다. */
@Composable
private fun LinkRow(vm: AppViewModel, job: Job, other: Job, link: JobLink) = Panel({ vm.push(Screen.JobDetail(other.id)) }) {
    val s = vm.data
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusBadge(Rules.status(s, other, vm.today))
                other.completedAt?.let { Hint("${it.toLocalDate()}") } ?: DueText(other.due, vm.today)
            }
            Text(other.what)
            if (other.goalId != job.goalId) Hint("다른 목표: ${s.goal(other.goalId)?.text.orEmpty()}")
        }
        if (other.goalId != job.goalId && !s.locked(job)) PillButton(onClick = { vm.save<Unit>("관계를 해제했습니다.") { it.unlink(link.pred, link.succ) } }, enabled = !vm.busy) { Text("해제") }
    }
}

@Composable
fun NewJobScreen(vm: AppViewModel, goalId: Long) {
    val s = vm.data
    val goal = s.goal(goalId) ?: return
    val jobs = s.jobsOfGoal(goalId)
    var what by rememberSaveable { mutableStateOf("") }
    var due by rememberSaveable { mutableStateOf(vm.today.plusDays(7)) }
    // null 이면 아직 고르지 않은 상태로, 같은 목표에서 가장 최근에 등록한 Job 을 쓴다.
    var predIds by rememberSaveable { mutableStateOf<List<Long>?>(null) }
    val preds = predIds?.let { ids -> jobs.filter { it.id in ids } } ?: jobs.takeLast(1)
    // 이전 Job 이 모두 같으면 같은 때에 시작할 수 있다.
    val together = jobs.filter { j -> !j.done && s.predsOf(j.id).map { it.id }.toSet() == preds.map { it.id }.toSet() }

    Page {
        Hint("${s.project(goal.projectId)?.name.orEmpty()} > ${goal.text}")
        Field("무엇을", what, { what = it }, lines = 2)
        DateField("언제까지", due) { due = it }
        if (jobs.isNotEmpty()) {
            MultiPicker("이전 Job (여러 개 선택 가능)", preds, jobs.asReversed(), { it.what.brief() }, { it.what }, "없음") { j ->
                val now = preds.map { it.id }
                predIds = if (j.id in now) now - j.id else now + j.id
            }
            Hint(
                (if (preds.isEmpty()) "다른 Job을 기다리지 않고 시작합니다." else "${jobNames(preds)} 완료 후 시작합니다.") +
                    (if (together.isEmpty()) "" else " ${jobNames(together)}도 같은 때에 시작할 수 있습니다.") +
                    " 나중에 흐름도에서 바꿀 수 있습니다."
            )
            preds.filter { !it.done && it.due.isAfter(due) }.forEach { WarnText("'${it.what.brief()}'의 기한(${it.due})이 이 Job보다 늦습니다") }
        }
        Hint("등록 후 내용은 고칠 수 없고, 기한은 사유를 남기고 바꿀 수 있습니다.")
        SaveButton("Job 등록", what.isNotBlank() && !vm.busy) {
            val ids = preds.map { it.id }
            vm.save<Long>("Job을 등록했습니다.", { vm.pop() }) { it.createJob(goalId, what, due, ids) }
        }
    }
}
