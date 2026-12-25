package com.gwaje.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.Screen
import com.gwaje.app.StatusView
import com.gwaje.app.domain.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun StatusScreen(vm: AppViewModel) {
    val s = vm.data
    val filter = s.activeProjects.firstOrNull { it.id == vm.statusProject }
    val shown = if (filter == null) Rules.byUrgency(s, s.activeProjects, vm.today) else listOf(filter)

    Page {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Choice(StatusView.entries.map { it.label }, vm.statusView.ordinal) { vm.statusView = StatusView.entries[it] }
        }
        if (shown.isEmpty()) Hint("등록된 과제가 없습니다. 홈의 ＋ 버튼으로 등록하세요.")
        else when (vm.statusView) {
            StatusView.SUMMARY -> shown.forEach { SummaryCard(vm, it, showGoals = shown.size == 1) }
            StatusView.TIMELINE -> TimelineView(vm, shown)
            StatusView.FLOW -> shown.forEach { FlowView(vm, it) }
            StatusView.BOARD -> BoardView(vm, shown)
        }
    }
}

/** 제목 줄의 과제 선택. 네 가지 보기에 모두 적용된다. */
@Composable
fun StatusProjectPicker(vm: AppViewModel) {
    val s = vm.data
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(s.activeProjects.firstOrNull { it.id == vm.statusProject }?.name ?: "전체 과제", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "과제 선택")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // null 은 전체 과제다.
            (listOf<Project?>(null) + s.activeProjects).forEach { p ->
                DropdownMenuItem(text = { Text(p?.name ?: "전체 과제", maxLines = 2, overflow = TextOverflow.Ellipsis) }, onClick = { open = false; vm.statusProject = p?.id })
            }
        }
    }
}

// ---------- 1. 요약 ----------
@Composable
private fun SummaryCard(vm: AppViewModel, project: Project, showGoals: Boolean) {
    val s = vm.data
    val b = Rules.brief(s, project.id, vm.today)
    val p = b.progress
    val alert = MaterialTheme.colorScheme.error
    val normal = MaterialTheme.colorScheme.onSurfaceVariant
    Panel({ vm.push(Screen.ProjectDetail(project.id)) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(project.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (p.total > 0) Text("${p.percent}%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        ProgressBar(p, 10)
        if (p.total == 0) Hint("등록된 Job이 없습니다.")
        else Hint("${p.done}/${p.total} 완료, 진행 ${p.active}, 대기 ${p.waiting}")
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val style = MaterialTheme.typography.labelLarge
            Text("지연 ${p.late}", color = if (p.late > 0) alert else normal, style = style)
            Text("1주 이내 마감 ${b.weekDue}", color = normal, style = style)
            Text("이슈 ${b.openIssues}" + if (b.lateIssues > 0) " (지연 ${b.lateIssues})" else "", color = if (b.lateIssues > 0) alert else normal, style = style)
        }
        if (showGoals) s.goalsOf(project.id).forEach { goal ->
            val g = Rules.progress(s, s.jobsOf(project.id).filter { it.goalId == goal.id }, vm.today)
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(goal.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Hint(if (g.total == 0) "Job 없음" else "${g.done}/${g.total}")
            }
            ProgressBar(g, 6)
        }
    }
}

// ---------- 2. 타임라인 ----------
private val ROW = 48.dp
private val HEAD = 28.dp

@Composable
fun TimelineView(vm: AppViewModel, projects: List<Project>) {
    var scale by rememberSaveable { mutableStateOf(1) }
    Choice(listOf("일", "주", "월"), scale) { scale = it }
    projects.forEach { Timeline(vm, it, scale) }
    Hint("막대의 시작은 계산한 값입니다. 이전 Job이 있으면 그 다음 날, 없으면 과제 시작일과 등록일 중 늦은 날입니다. 막대 옆 날짜는 기한이고, 끝난 Job은 완료일입니다. 세로선은 오늘입니다.")
}

@Composable
private fun Timeline(vm: AppViewModel, project: Project, scale: Int) {
    val s = vm.data
    val today = vm.today
    val bars = Rules.gantt(s, project.id, today)
    SectionTitle(project.name)
    if (bars.isEmpty()) { Hint("등록된 Job이 없습니다."); return }

    val first = minOf(bars.minOf { it.start }, today).minusDays(3)
    val last = maxOf(bars.maxOf { maxOf(it.end, it.job.due) }, today).plusDays(10)
    val days = ChronoUnit.DAYS.between(first, last).toInt() + 1
    // 기간이 아주 길어도 그릴 수 있는 폭을 넘지 않게 한다.
    val dayW = minOf(listOf(18f, 8f, 3f)[scale], 8000f / days).dp
    val index = bars.withIndex().associate { it.value.job.id to it.index }
    fun x(d: LocalDate) = dayW * ChronoUnit.DAYS.between(first, d).toInt()

    val scroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(project.id, scale) {
        scroll.scrollTo(with(density) { (x(today) - 80.dp).coerceAtLeast(0.dp).roundToPx() })
    }
    val grid = MaterialTheme.colorScheme.outlineVariant
    val line = MaterialTheme.colorScheme.outline
    val now = MaterialTheme.colorScheme.error
    val marks = (0 until days).map { first.plusDays(it.toLong()) }.filter {
        when (scale) { 0 -> it.dayOfWeek.value == 1; 1 -> it.dayOfMonth == 1 || it.dayOfMonth == 15; else -> it.dayOfMonth == 1 }
    }

    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.width(116.dp).padding(start = 10.dp)) {
            Spacer(Modifier.height(HEAD))
            bars.forEach { b ->
                Column(Modifier.height(ROW).fillMaxWidth().clickable { vm.push(Screen.JobDetail(b.job.id)) }, verticalArrangement = Arrangement.Center) {
                    Text(b.job.what, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Box(Modifier.horizontalScroll(scroll)) {
            // 마지막 막대의 날짜가 잘리지 않게 오른쪽을 비운다.
            Box(Modifier.width(dayW * days + 40.dp).height(HEAD + ROW * bars.size)) {
                Canvas(Modifier.fillMaxSize()) {
                    marks.forEach { m -> drawLine(grid, Offset(x(m).toPx(), HEAD.toPx()), Offset(x(m).toPx(), size.height)) }
                    bars.forEachIndexed { i, b ->
                        s.predsOf(b.job.id).forEach { pred ->
                            val pi = index[pred.id] ?: return@forEach
                            val x1 = x(bars[pi].end.plusDays(1)).toPx()
                            val y1 = (HEAD + ROW * pi + ROW / 2).toPx()
                            val x2 = x(b.start).toPx()
                            val y2 = (HEAD + ROW * i + ROW / 2).toPx()
                            val mid = x1 + 4.dp.toPx()
                            drawPath(Path().apply { moveTo(x1, y1); lineTo(mid, y1); lineTo(mid, y2); lineTo(x2, y2) }, line, style = Stroke(1.5.dp.toPx()))
                        }
                    }
                    val t = x(today).toPx()
                    drawLine(now, Offset(t, HEAD.toPx()), Offset(t, size.height), strokeWidth = 2.dp.toPx())
                }
                marks.forEach { m ->
                    Text(if (scale == 2) "${m.year % 100}.${m.monthValue}" else "${m.monthValue}/${m.dayOfMonth}", softWrap = false,
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.offset(x = x(m), y = 8.dp))
                }
                bars.forEachIndexed { i, b ->
                    val color = statusColor(b.status)
                    val width = maxOf(dayW * (ChronoUnit.DAYS.between(b.start, b.end).toInt() + 1), 6.dp)
                    val base = Modifier.offset(x = x(b.start), y = HEAD + ROW * i + 13.dp).width(width).height(22.dp).clip(RoundedCornerShape(5.dp))
                    // 대기는 테두리, 나머지는 채움으로 색 외에도 구분된다.
                    Box((if (b.status == JobStatus.WAITING) base.background(color.copy(alpha = 0.15f)).border(1.5.dp, color, RoundedCornerShape(5.dp)) else base.background(color))
                        .clickable { vm.push(Screen.JobDetail(b.job.id)) })
                    Text("${b.end.monthValue}/${b.end.dayOfMonth}", softWrap = false, style = MaterialTheme.typography.labelSmall,
                        color = if (b.status == JobStatus.LATE) color else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.offset(x = x(b.start) + width + 8.dp, y = HEAD + ROW * i + 16.dp).background(MaterialTheme.colorScheme.surfaceContainerLow))
                }
            }
        }
    }
    bars.filter { it.conflict }.forEach {
        Text("'${it.job.what.brief()}': 이전 Job의 기한이 더 늦습니다", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

// ---------- 3. 흐름도 ----------
@Composable
fun FlowView(vm: AppViewModel, project: Project) {
    val s = vm.data
    val all = s.jobsOf(project.id)
    SectionTitle(project.name)
    if (all.isEmpty()) { Hint("등록된 Job이 없습니다."); return }
    val (jobs, free) = Rules.splitLinked(all, s.links)
    if (jobs.isNotEmpty()) FlowChart(vm, jobs)
    if (free.isNotEmpty()) {
        Hint(if (jobs.isEmpty()) "선후 관계가 없어 모두 병행할 수 있습니다." else "선후 관계 없이 병행 가능 ${free.size}")
        free.sortedWith(compareBy({ it.done }, { it.due })).forEach { j -> CompactJobRow(vm, j, null) }
    }
}

@Composable
private fun FlowChart(vm: AppViewModel, jobs: List<Job>) {
    val s = vm.data
    val layers = Rules.layers(jobs, s.links)
    val cellW = 148.dp; val cellH = 76.dp; val gapX = 36.dp; val gapY = 12.dp; val head = 26.dp
    val pos = HashMap<Long, Pair<Int, Int>>()
    layers.forEachIndexed { c, l -> l.forEachIndexed { r, j -> pos[j.id] = c to r } }
    val rows = layers.maxOf { it.size }
    // 단계를 건너뛰는 선은 중간 카드에 가리지 않게 카드 아래로 돌린다. 선마다 높이를 달리해 겹치지 않게 한다.
    val detours = Rules.detours(layers, s.links)
    val lanes = detours.keys.withIndex().associate { it.value to it.index }
    val laneGap = 8.dp
    fun laneY(l: JobLink) = head + (cellH + gapY) * detours.getValue(l) + laneGap * lanes.getValue(l)
    val line = MaterialTheme.colorScheme.outline

    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer).horizontalScroll(rememberScrollState()).padding(12.dp)) {
        Box(Modifier.width(cellW * layers.size + gapX * (layers.size - 1)).height(maxOf(head + cellH * rows + gapY * (rows - 1), (detours.keys.maxOfOrNull { laneY(it) } ?: 0.dp) + 2.dp))) {
            Canvas(Modifier.fillMaxSize()) {
                s.links.forEach { l ->
                    val a = pos[l.pred] ?: return@forEach
                    val b = pos[l.succ] ?: return@forEach
                    val x1 = ((cellW + gapX) * a.first + cellW).toPx()
                    val y1 = (head + (cellH + gapY) * a.second + cellH / 2).toPx()
                    val x2 = ((cellW + gapX) * b.first).toPx()
                    val y2 = (head + (cellH + gapY) * b.second + cellH / 2).toPx()
                    val bend = gapX.toPx() / 2
                    drawPath(Path().apply {
                        moveTo(x1, y1)
                        if (l in detours) {
                            val y = laneY(l).toPx()
                            cubicTo(x1 + bend, y1, x1 + bend, y, x1 + 2 * bend, y)
                            lineTo(x2 - 2 * bend, y)
                            cubicTo(x2 - bend, y, x2 - bend, y2, x2, y2)
                        } else cubicTo(x1 + bend, y1, x2 - bend, y2, x2, y2)
                    }, line, style = Stroke(1.5.dp.toPx()))
                    val h = 5.dp.toPx()
                    drawPath(Path().apply { moveTo(x2, y2); lineTo(x2 - h, y2 - h); lineTo(x2 - h, y2 + h); close() }, line)
                }
            }
            layers.forEachIndexed { c, l ->
                Text(if (l.size > 1) "${c + 1}단계, 병행 ${l.size}" else "${c + 1}단계", style = MaterialTheme.typography.labelMedium, softWrap = false,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.offset(x = (cellW + gapX) * c))
                l.forEachIndexed { r, j ->
                    val st = Rules.status(s, j, vm.today)
                    Column(
                        Modifier.offset(x = (cellW + gapX) * c, y = head + (cellH + gapY) * r).width(cellW).height(cellH)
                            .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .border(1.5.dp, statusColor(st), RoundedCornerShape(10.dp))
                            .clickable { vm.push(Screen.JobDetail(j.id)) }.padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(st.label, color = statusColor(st), style = MaterialTheme.typography.labelMedium, softWrap = false)
                            Spacer(Modifier.weight(1f))
                            if (!j.done) Hint("${j.due.monthValue}/${j.due.dayOfMonth}")
                        }
                        Text(j.what, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

// ---------- 4. 보드 ----------
/** 급한 상태부터 위에서 아래로 쌓는다. 끝난 Job 은 많아지므로 접어 둔다. */
@Composable
fun BoardView(vm: AppViewModel, projects: List<Project>) {
    val s = vm.data
    var showDone by rememberSaveable { mutableStateOf(false) }
    val byStatus = projects.flatMap { s.jobsOf(it.id) }.groupBy { Rules.status(s, it, vm.today) }
    listOf(JobStatus.LATE, JobStatus.ACTIVE, JobStatus.WAITING, JobStatus.DONE).forEach { st ->
        val done = st == JobStatus.DONE
        val list = byStatus[st].orEmpty().let { l -> if (done) l.sortedByDescending { it.completedAt } else l.sortedBy { it.due } }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${st.label} ${list.size}", color = statusColor(st), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (done && list.isNotEmpty()) TextButton(onClick = { showDone = !showDone }) { Text(if (showDone) "접기" else "펼치기") }
        }
        if (!done || showDone) list.forEach { j -> CompactJobRow(vm, j, if (projects.size > 1) s.project(j.projectId)?.name else null, showStatus = false) }
    }
}

@Composable
fun CompactJobRow(vm: AppViewModel, j: Job, project: String?, showStatus: Boolean = true, showConflict: Boolean = false) {
    val st = Rules.status(vm.data, j, vm.today)
    Panel({ vm.push(Screen.JobDetail(j.id)) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showStatus) StatusBadge(st)
            Text(j.what, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(j.completedAt?.let { "${it.toLocalDate()}" } ?: dDay(j.due, vm.today), style = MaterialTheme.typography.bodySmall,
                color = if (st == JobStatus.LATE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        project?.let { Hint(it) }
        if (showConflict && Rules.dueConflict(vm.data, j)) Text("이전 Job의 기한이 이 Job보다 늦습니다", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}
