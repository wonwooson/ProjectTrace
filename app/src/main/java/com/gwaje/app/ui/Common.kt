@file:OptIn(ExperimentalMaterial3Api::class)

package com.gwaje.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.Screen
import com.gwaje.app.data.Repo
import com.gwaje.app.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
fun Long.formatTime(): String = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).format(dateTime)

fun dDay(due: LocalDate, today: LocalDate): String {
    val d = ChronoUnit.DAYS.between(today, due)
    return when { d == 0L -> "오늘"; d > 0 -> "D-$d"; else -> "${-d}일 지남" }
}

/** 남은 날. 지났으면 빨강, 오늘이면 노랑으로 어느 화면에서나 똑같이 보여준다. */
@Composable
fun DueText(due: LocalDate, today: LocalDate) {
    val text = dDay(due, today)
    when {
        due.isBefore(today) -> Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalPalette.current.late)
        due == today -> WarnText(text)
        else -> Hint(text)
    }
}

/** 오늘 마감과 주의. 노란 바탕에 검은 글자. */
@Composable
fun WarnText(text: String) {
    val p = LocalPalette.current
    Text(text, color = p.onWarn, style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.background(p.warn, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp))
}

/** 글자만 있는 버튼. 색 대신 옅은 바탕으로 누를 수 있음을 나타낸다. */
@Composable
fun PillButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, content = content, contentPadding = PaddingValues(horizontal = 14.dp),
        colors = ButtonDefaults.textButtonColors(containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)))
}

/** 문장 안에 여러 이름을 넣을 때 쓰는 짧은 이름. */
fun String.brief(max: Int = 16): String = lineSequence().first().let { if (it.length > max) it.take(max) + "…" else it }

fun jobNames(jobs: List<Job>): String = jobs.joinToString { "'${it.what.brief()}'" }

@Composable
fun CodeText(code: String, color: Color = MaterialTheme.colorScheme.primary) {
    Text(code, color = color, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
        style = MaterialTheme.typography.labelLarge, softWrap = false)
}

@Composable
fun Badge(text: String, color: Color) {
    Text(
        text, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, softWrap = false,
        modifier = Modifier.background(color.copy(alpha = 0.13f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun StatusBadge(status: JobStatus) = Badge(status.label, statusColor(status))

@Composable
fun SectionTitle(text: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
fun Panel(onClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (onClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick) else Modifier)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

/** 세로 스크롤 화면의 공통 틀. 입력 화면에서는 키보드에 가리지 않게 한다. */
@Composable
fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
        Spacer(Modifier.height(88.dp))
    }
}

/** 여러 개를 고르는 목록. 바깥을 누를 때까지 열려 있다. */
@Composable
fun <T> MultiPicker(label: String, selected: List<T>, options: List<T>, short: (T) -> String, text: (T) -> String, none: String, onToggle: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Box {
            OutlinedButton(onClick = { open = true }, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(if (selected.isEmpty()) none else selected.singleOrNull()?.let(text) ?: selected.joinToString { short(it) },
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem(
                        text = { Text(text(o), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Checkbox(checked = o in selected, onCheckedChange = null) },
                        onClick = { onToggle(o) },
                    )
                }
            }
        }
    }
}

@Composable
fun <T> Picker(label: String, selected: T?, options: List<T>, text: (T) -> String, empty: String = "선택할 항목이 없습니다", placeholder: String = "선택", onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Box {
            OutlinedButton(
                onClick = { open = true }, enabled = options.isNotEmpty(), shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Text(selected?.let(text) ?: if (options.isEmpty()) empty else placeholder, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem(text = { Text(text(o), maxLines = 2, overflow = TextOverflow.Ellipsis) }, onClick = { open = false; onPick(o) })
                }
            }
        }
    }
}

@Composable
fun DateField(label: String, date: LocalDate, onPick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        OutlinedButton(onClick = { open = true }, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(date.toString(), modifier = Modifier.weight(1f))
            Icon(Icons.Filled.DateRange, contentDescription = null)
        }
    }
    if (open) {
        // 달력 위젯은 UTC 기준 밀리초를 쓴다.
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                PillButton(onClick = {
                    state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text("확인") }
            },
            dismissButton = { PillButton(onClick = { open = false }) { Text("취소") } },
        ) { DatePicker(state = state) }
    }
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, lines: Int = 1) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, minLines = lines,
        shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth())
}

@Composable
fun Choice(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, l -> FilterChip(selected = i == selected, onClick = { onSelect(i) }, label = { Text(l) }) }
    }
}

@Composable
fun SaveButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 52.dp)) { Text(text) }
}

@Composable
fun Confirm(title: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit, enabled: Boolean = true, body: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = body) },
        confirmButton = { PillButton(onClick = onConfirm, enabled = enabled) { Text(confirm) } },
        // '등록 취소'와 헷갈리지 않게 창을 닫는 버튼은 '닫기'로 쓴다.
        dismissButton = { PillButton(onClick = onDismiss) { Text("닫기") } },
    )
}

/** 상태를 바꾸는 창. [allowed] 가 false 면 안내만 보여준다. */
@Composable
fun ReasonDialog(
    title: String, confirm: String, message: String, required: Boolean, busy: Boolean,
    onDismiss: () -> Unit, allowed: Boolean = true, onConfirm: (String) -> Unit,
) {
    var reason by rememberSaveable { mutableStateOf("") }
    Confirm(title, confirm, onDismiss, enabled = allowed && !busy && (!required || reason.isNotBlank()), onConfirm = { onConfirm(reason) }) {
        if (message.isNotEmpty()) Text(message)
        if (allowed && required) Field("사유 (필수)", reason, { reason = it }, lines = 2)
    }
}

/** 화면 맨 아래의 '등록 취소' 또는 '취소 되돌리기' 버튼 하나와 그 확인 창. */
@Composable
fun CancelButton(vm: AppViewModel, kind: Kind, id: Long, canceled: Boolean, note: String = "") {
    var asking by rememberSaveable { mutableStateOf(false) }
    val label = if (canceled) "취소 되돌리기" else "등록 취소"
    PillButton(onClick = { asking = true }) { Text(label) }
    if (asking) CancelDialog(vm, kind, id, canceled, note) { asking = false }
}

@Composable
fun CancelDialog(vm: AppViewModel, kind: Kind, id: Long, canceled: Boolean, note: String = "", allowed: Boolean = true, onDismiss: () -> Unit) {
    val label = vm.data.log(id)?.label?.takeIf { kind == Kind.LOG } ?: kind.label
    if (canceled) ReasonDialog("이 ${label}의 취소를 되돌릴까요?", "취소 되돌리기", "다시 목록과 계산에 포함됩니다.", true, vm.busy, onDismiss) { r ->
        vm.save<Unit>("취소를 되돌렸습니다.", { onDismiss() }) { it.uncancel(kind, id, r) }
    }
    else ReasonDialog("이 $label 등록을 취소할까요?", "등록 취소", note.ifEmpty { "목록과 계산에서 빠지고 기록은 남습니다. 나중에 되돌릴 수 있습니다." }, true, vm.busy, onDismiss, allowed) { r ->
        vm.save<Unit>("등록을 취소했습니다.", { onDismiss() }) { it.cancel(kind, id, r) }
    }
}

/** 상위 항목 때문에 조회만 할 수 있을 때, 무엇을 먼저 해야 하는지 알려준다. */
@Composable
fun LockHint(s: Snapshot, job: Job, self: Boolean = false) {
    val project = s.project(job.projectId)
    val goal = s.goal(job.goalId)
    val text = when {
        project?.deletedAt != null -> "삭제한 과제라 조회만 할 수 있습니다."
        project?.closedAt != null -> "마친 과제라 조회만 할 수 있습니다. 설정의 '과제 관리'에서 다시 진행할 수 있습니다."
        !self && job.canceled -> "취소한 Job에 속해 조회만 할 수 있습니다. 먼저 되돌릴 항목: ${job.what}"
        self && goal?.canceled == true -> "달성목표도 취소되어 있습니다. 먼저 되돌릴 항목: ${goal.text}"
        else -> return
    }
    Hint(text)
}

/** 기한을 바꾸는 창. 로그에 기한을 넣어 To do 로 바꿀 때만 사유를 받지 않는다. */
@Composable
fun DueDialog(vm: AppViewModel, current: LocalDate?, onDismiss: () -> Unit, change: (Repo, LocalDate, String) -> Unit) {
    var due by rememberSaveable { mutableStateOf(current ?: vm.today) }
    var reason by rememberSaveable { mutableStateOf("") }
    val first = current == null
    Confirm(if (first) "To do로 바꾸기" else "기한 변경", if (first) "저장" else "변경", onDismiss,
        enabled = (first || reason.isNotBlank()) && due != current && !vm.busy,
        onConfirm = { vm.save<Unit>(if (first) "To do로 바꿨습니다." else "기한을 변경했습니다.", { onDismiss() }) { change(it, due, reason) } },
    ) {
        if (!first) Hint("현재 기한 $current")
        DateField(if (first) "언제까지" else "새 기한", due) { due = it }
        if (!first) Field("변경 사유 (필수)", reason, { reason = it }, lines = 2)
    }
}

/** 오늘 목표로 정하거나 빼는 버튼. 끝났거나 조회만 할 수 있는 항목에는 나오지 않는다. */
@Composable
fun TargetButton(vm: AppViewModel, kind: Kind, id: Long) {
    val task = Rules.openTasks(vm.data, vm.today).firstOrNull { it.kind == kind && it.id == id } ?: return
    when {
        task.due == vm.today -> Hint("오늘 마감이라 오늘 목표에 들어 있습니다.")
        task.chosen -> OutlinedButton(onClick = { vm.save<Unit>("오늘 목표에서 뺐습니다.") { it.clearTarget(kind, id) } }, enabled = !vm.busy, shape = RoundedCornerShape(8.dp)) { Text("오늘 목표에서 빼기") }
        else -> {
            if (task.missed) Text("이전 날의 목표를 끝내지 못해 지연에 있습니다.", color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { vm.save<Unit>("오늘 목표로 정했습니다.") { it.setTarget(kind, id) } }, enabled = !vm.busy, shape = RoundedCornerShape(8.dp)) { Text("오늘 목표로 설정") }
        }
    }
}

@Composable
fun CanceledBadge() = Badge("취소됨", LocalPalette.current.wait)

/** 완료한 비율만 채운다. 진행, 지연, 대기는 글자로 보여준다. */
@Composable
fun ProgressBar(p: Progress, height: Int = 10) {
    Box(Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (p.done > 0) Box(Modifier.fillMaxWidth(p.fraction).fillMaxHeight().background(statusColor(JobStatus.DONE)))
    }
}

@Composable
fun JobRow(s: Snapshot, job: Job, today: LocalDate, showProject: Boolean = false, onClick: () -> Unit) {
    Panel(onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (job.canceled) CanceledBadge() else StatusBadge(Rules.status(s, job, today))
            Spacer(Modifier.weight(1f))
            Hint("~${job.due}")
            if (!job.done && !job.canceled) DueText(job.due, today)
        }
        Text(job.what, style = MaterialTheme.typography.bodyLarge)
        if (showProject) s.project(job.projectId)?.let { Hint(it.name) }
        if (!job.canceled && Rules.dueConflict(s, job)) WarnText("이전 Job의 기한이 이 Job보다 늦습니다")
    }
}

@Composable
fun IssueRow(s: Snapshot, issue: Issue, today: LocalDate, onClick: () -> Unit) {
    val w = Rules.warning(issue, today)
    Panel(onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                issue.canceled -> CanceledBadge()
                w != null && !s.locked(issue) -> Badge("${w.type.label} ${w.late}일", LocalPalette.current.late)
                else -> Badge(issue.stage.label, statusColor(if (issue.stage == IssueStage.CLOSED) JobStatus.DONE else JobStatus.ACTIVE))
            }
        }
        Text(issue.problem, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
        s.job(issue.jobId)?.let { j -> Hint("${s.project(j.projectId)?.name.orEmpty()} > ${j.what}") }
    }
}

@Composable
fun LogRow(s: Snapshot, log: LogEntry, today: LocalDate, onClick: () -> Unit) {
    Panel(onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (log.canceled) CanceledBadge()
            if (!log.linked) Badge("미연결", LocalPalette.current.wait)
            if (s.job(log.jobId)?.completedLogId == log.id) Badge("Job 완료", statusColor(JobStatus.DONE))
            if (log.due != null && !log.canceled) Badge(if (log.done) "To do 완료" else "To do", statusColor(if (log.done) JobStatus.DONE else JobStatus.ACTIVE))
            Spacer(Modifier.weight(1f))
            if (log.due != null && !log.done && !s.locked(log)) DueText(log.due, today) else Hint(log.due?.let { "~$it" } ?: log.date.toString())
        }
        Text(log.text, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
        linkText(s, log)?.let { Hint(it) }
    }
}

/** 등록 화면과 상세 화면 위에 쓰는 위치. */
fun jobPath(s: Snapshot, job: Job): String = "${s.project(job.projectId)?.name.orEmpty()} > ${s.goal(job.goalId)?.text.orEmpty()} > ${jobLabel(s, job)}"

/** 상위 Job 까지 붙인 이름. 고르는 목록에서 같은 이름의 하위를 구분한다. */
fun jobLabel(s: Snapshot, job: Job): String = (s.ancestorsOf(job) + job).joinToString(" > ") { it.what }

/** Job 이나 이슈에 연결한 것을 To do 와 로그로 나눠 보여준다. To do 는 남은 것부터 기한 순서다. */
@Composable
fun NoteSections(vm: AppViewModel, notes: List<LogEntry>) {
    val (todos, logs) = notes.partition { it.todo }
    listOf("To do" to todos.sortedWith(compareBy({ it.done }, { it.due })), "로그" to logs).forEach { (name, list) ->
        SectionTitle("$name ${list.size}")
        list.forEach { l -> LogRow(vm.data, l, vm.today) { vm.push(Screen.LogDetail(l.id)) } }
    }
}

fun linkText(s: Snapshot, log: LogEntry): String? {
    val project = s.projectOf(log)?.name ?: return null
    val target = s.job(log.jobId)?.what ?: s.issue(log.issueId)?.problem
    return "$project > $target"
}
