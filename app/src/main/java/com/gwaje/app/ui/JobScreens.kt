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
import com.gwaje.app.GoalView
import com.gwaje.app.Screen
import com.gwaje.app.domain.*

@Composable
fun JobDetailScreen(vm: AppViewModel, id: Long, view: GoalView? = null) {
    val s = vm.data
    val job = s.job(id) ?: return
    val project = s.project(job.projectId) ?: return
    if (s.isGroup(id)) { GroupScreen(vm, job, view); return }
    val readOnly = s.locked(job)
    var changing by rememberSaveable { mutableStateOf(false) }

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
        listOfNotNull(job.days?.let { "소요일 ${it}일" }, if (job.fixed) "납기 고정" else null).takeIf { it.isNotEmpty() }?.let { Hint(it.joinToString(", ")) }
        LockHint(s, job, self = true)
        if (job.done) Hint("${job.completedAt?.formatTime().orEmpty()} 완료")
        if (!job.canceled && Rules.dueConflict(s, job)) WarnText("이전 Job의 기한이 이 Job보다 늦습니다")

        // 이슈, To do, 완료하지 않는 로그는 ＋ 버튼으로 등록한다.
        if (!readOnly && !job.done) Button(onClick = { vm.push(Screen.NewLog(false, id, complete = true)) }, shape = RoundedCornerShape(8.dp)) { Text("로그 쓰고 완료") }

        TargetButton(vm, Kind.JOB, id)

        JobSections(vm, job)
    }

    if (changing) DueDialog(vm, job.due, { changing = false }) { r, due, reason -> r.changeDue(id, due, reason) }
}

/** 선후 관계, 이슈, To do, 로그와 맨 아래 버튼. 하위가 있는 Job 은 요약 아래에 보여준다. */
@Composable
fun JobSections(vm: AppViewModel, job: Job) {
    val s = vm.data
    val id = job.id
    var undoing by rememberSaveable { mutableStateOf(false) }
    var canceling by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }

    val preds = s.predsOf(id); val succs = s.succsOf(id)
    SectionTitle("선후 관계")
    Hint(if (preds.isEmpty() && succs.isEmpty()) "설정된 관계가 없습니다. 흐름도의 '편집'에서 연결합니다." else "흐름도의 '편집'에서 바꿉니다.")
    val above = s.waitsFor(job).filter { !it.done && it !in preds }
    if (above.isNotEmpty()) Hint("상위 Job이 기다리는 Job: ${jobNames(above)}")
    if (preds.isNotEmpty()) Hint("이전 Job")
    preds.forEach { j -> LinkRow(vm, job, j, JobLink(j.id, id)) }
    if (succs.isNotEmpty()) Hint("이후 Job")
    succs.forEach { j -> LinkRow(vm, job, j, JobLink(id, j.id)) }

    val issues = s.issuesOfJob(id)
    SectionTitle("이슈 ${issues.size}")
    issues.asReversed().forEach { i -> IssueRow(s, i, vm.today) { vm.push(Screen.IssueDetail(i.id)) } }

    NoteSections(vm, s.logs.filter { it.jobId == id && !it.canceled })
    // 과제나 달성목표 때문에 잠겼으면 여기서 바꿀 수 있는 것이 없다.
    if (!s.isReadOnly(job.projectId) && s.goal(job.goalId)?.canceled != true) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (job.canceled) CancelButton(vm, Kind.JOB, id, true)
        else {
            PillButton(onClick = { editing = true }) { Text("Job 편집") }
            if (job.done && !s.isGroup(id)) PillButton(onClick = { undoing = true }) { Text("완료 되돌리기") }
            else PillButton(onClick = { canceling = true }) { Text("삭제") }
        }
    }

    if (editing) JobEditSheet(vm, job) { editing = false }
    if (canceling) JobCancelDialog(vm, job) { canceling = false }
    if (undoing) {
        val finished = succs.filter { it.done }
        ReasonDialog(
            "Job 완료를 되돌릴까요?", "완료 되돌리기",
            "완료 로그는 그대로 남습니다. 다시 완료하려면 새 로그를 써야 합니다." +
                if (finished.isEmpty()) "" else "\n이미 완료된 이후 Job: ${jobNames(finished)}",
            true, vm.busy, { undoing = false },
        ) { r -> vm.save<Unit>("완료를 되돌렸습니다.", { undoing = false }) { it.undoComplete(id, r) } }
    }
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
fun NewJobScreen(vm: AppViewModel, init: Screen.NewJob) {
    val goalId = init.goalId
    val s = vm.data
    val goal = s.goal(goalId) ?: return
    val parent = s.job(init.parentId)
    val jobs = s.levelOf(goalId, init.parentId)
    var what by rememberSaveable { mutableStateOf("") }
    val succ = s.job(init.succId)
    // 이전 Job 으로 넣을 때는 뒤의 Job 이 이미 기다리던 것 다음에 두거나, 나란히 둔다.
    val succPreds = succ?.let { j -> s.predsOf(j.id).filter { it in jobs } }.orEmpty()
    var aside by rememberSaveable { mutableStateOf(false) }
    var due by rememberSaveable {
        mutableStateOf(if (succ != null) maxOf(vm.today, succ.due) else maxOf(vm.today.plusDays(7), s.job(init.predId)?.takeIf { !it.done }?.due ?: vm.today))
    }
    var insert by rememberSaveable { mutableStateOf(false) }
    // null 이면 아직 고르지 않은 상태로, 같은 상위에서 가장 최근에 등록한 Job 을 쓴다.
    var predIds by rememberSaveable { mutableStateOf(init.predId?.let { listOf(it) }) }
    val preds = if (succ != null) (if (aside) emptyList() else succPreds) else predIds?.let { ids -> jobs.filter { it.id in ids } } ?: jobs.takeLast(1)
    // 흐름도에서 '다음 Job 추가'로 열었을 때만 사이에 끼워 넣을 수 있다.
    val nexts = if (init.predId == null) emptyList() else preds.flatMap { s.succsOf(it.id) }.distinct().filter { it in jobs }
    // 이전 Job 이 모두 같으면 같은 때에 시작할 수 있다.
    val together = jobs.filter { j -> !j.done && s.predsOf(j.id).map { it.id }.toSet() == preds.map { it.id }.toSet() }

    Page {
        Hint("${s.project(goal.projectId)?.name.orEmpty()} > ${goal.text}" + (parent?.let { " > ${jobLabel(s, it)}" } ?: ""))
        Field("무엇을", what, { what = it }, lines = 2)
        DateField("언제까지", due) { due = it }
        if (succ != null) {
            if (succPreds.isNotEmpty()) {
                Choice(listOf("사이에 끼워 넣기", "따로 추가"), if (aside) 1 else 0) { aside = it == 1 }
                Hint(if (aside) "${jobNames(succPreds)}도, 이 Job도 끝나야 '${succ.what.brief()}'을(를) 시작합니다."
                    else "${jobNames(succPreds)} 다음에 하고, 이 Job이 끝나야 '${succ.what.brief()}'을(를) 시작합니다.")
            } else Hint("이 Job이 끝나야 '${succ.what.brief()}'을(를) 시작합니다.")
            if (due.isAfter(succ.due)) WarnText("'${succ.what.brief()}'의 기한(${succ.due})보다 늦습니다")
        } else if (jobs.isNotEmpty()) {
            MultiPicker("이전 Job (여러 개 선택 가능)", preds, jobs.asReversed(), { it.what.brief() }, { it.what }, "없음") { j ->
                val now = preds.map { it.id }
                predIds = if (j.id in now) now - j.id else now + j.id
            }
            Hint(
                (if (preds.isEmpty()) "다른 Job을 기다리지 않고 시작합니다." else "${jobNames(preds)} 완료 후 시작합니다.") +
                    (if (together.isEmpty()) "" else " ${jobNames(together)}도 같은 때에 시작할 수 있습니다.") +
                    " 나중에 흐름도에서 바꿀 수 있습니다."
            )
            if (nexts.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${jobNames(nexts)} 앞에 끼워 넣기", modifier = Modifier.weight(1f).padding(end = 12.dp))
                Switch(checked = insert, onCheckedChange = { insert = it })
            }
        }
        preds.filter { !it.done && it.due.isAfter(due) }.forEach { WarnText("'${it.what.brief()}'의 기한(${it.due})이 이 Job보다 늦습니다") }
        Hint("이름과 기한은 등록한 뒤에도 바꿀 수 있고 이력에 남습니다.")
        SaveButton("Job 등록", what.isNotBlank() && !vm.busy) {
            val ids = preds.map { it.id }
            val before = if (succ != null) listOf(succ.id) else if (insert) nexts.map { it.id } else emptyList()
            vm.save<Long>("Job을 등록했습니다.", { vm.pop() }) { it.createJob(goalId, what, due, ids, init.parentId, before) }
        }
    }
}
