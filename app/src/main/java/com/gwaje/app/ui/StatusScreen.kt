package com.gwaje.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
    val shown = if (filter == null) s.activeProjects else listOf(filter)

    Page {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Choice(StatusView.entries.map { it.label }, vm.statusView.ordinal) { vm.statusView = StatusView.entries[it] }
        }
        // null 은 "전체 과제"
        Picker("과제", filter, listOf<Project?>(null) + s.activeProjects, { it?.let { p -> "${p.code} ${p.name}" } ?: "전체 과제" }, placeholder = "전체 과제") {
            vm.statusProject = it?.id
        }
        if (shown.isEmpty()) Hint("등록된 과제가 없습니다. ＋ 버튼으로 과제를 등록하세요.")
        else when (vm.statusView) {
            StatusView.SUMMARY -> shown.forEach { SummaryCard(vm, it) }
            StatusView.TIMELINE -> TimelineView(vm, shown)
            StatusView.FLOW -> shown.forEach { FlowView(vm, it) }
            StatusView.BOARD -> BoardView(vm, shown)
        }
    }
}

// ---------- 1. 요약 ----------
@Composable
fun SummaryCard(vm: AppViewModel, project: Project, linkToDetail: Boolean = true) {
    val s = vm.data
    val jobs = s.jobsOf(project.id)
    val p = Rules.progress(s, jobs, vm.today)
    val issues = s.issuesOf(project.id)
    val open = issues.count { it.stage != IssueStage.CLOSED }
    val warned = issues.count { Rules.warning(it, vm.today) != null }

    Panel(if (linkToDetail) ({ vm.push(Screen.ProjectDetail(project.id)) }) else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CodeText(project.code)
                Text(project.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Text("${p.percent}%", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        }
        ProgressBar(p, 12)
        if (p.total == 0) Hint("등록된 Job이 없습니다.")
        else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(JobStatus.DONE to p.done, JobStatus.ACTIVE to p.active, JobStatus.LATE to p.late, JobStatus.WAITING to p.waiting).forEach { (st, n) ->
                    Text("${st.label} $n", color = statusColor(st), style = MaterialTheme.typography.labelLarge)
                }
            }
            Hint("오늘까지 기한인 Job 기준 계획 ${p.plannedPercent}%, 실제 완료 ${p.percent}%")
        }
        if (open > 0) Text(
            "열린 이슈 $open" + if (warned > 0) ", 경고 $warned" else "",
            color = if (warned > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        s.goalsOf(project.id).forEach { goal ->
            val g = Rules.progress(s, jobs.filter { it.goalId == goal.id }, vm.today)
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
    Hint("막대의 시작은 계산한 값입니다. 이전 Job이 있으면 그 다음 날, 없으면 과제 시작일과 등록일 중 늦은 날입니다. 세로선은 오늘입니다.")
}

@Composable
private fun Timeline(vm: AppViewModel, project: Project, scale: Int) {
    val s = vm.data
    val today = vm.today
    val bars = Rules.gantt(s, project.id, today)
    SectionTitle("${project.code} ${project.name}")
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
                    CodeText(b.job.code, statusColor(b.status))
                    Text(b.job.what, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Box(Modifier.horizontalScroll(scroll)) {
            Box(Modifier.width(dayW * days).height(HEAD + ROW * bars.size)) {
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
                }
            }
        }
    }
    bars.filter { it.conflict }.forEach {
        Text("${it.job.code}: 이전 Job의 기한이 더 늦습니다", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

// ---------- 3. 흐름도 ----------
@Composable
fun FlowView(vm: AppViewModel, project: Project) {
    val s = vm.data
    val jobs = s.jobsOf(project.id)
    SectionTitle("${project.code} ${project.name}")
    if (jobs.isEmpty()) { Hint("등록된 Job이 없습니다."); return }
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
                            CodeText(j.code); Spacer(Modifier.weight(1f))
                            Text(st.label, color = statusColor(st), style = MaterialTheme.typography.labelMedium, softWrap = false)
                        }
                        Text(j.what, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

// ---------- 4. 보드 ----------
@Composable
fun BoardView(vm: AppViewModel, projects: List<Project>) {
    val s = vm.data
    val byStatus = projects.flatMap { s.jobsOf(it.id) }.groupBy { Rules.status(s, it, vm.today) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(JobStatus.LATE, JobStatus.ACTIVE, JobStatus.WAITING, JobStatus.DONE).forEach { st ->
            val list = byStatus[st].orEmpty().let { l -> if (st == JobStatus.DONE) l.sortedByDescending { it.completedAt } else l.sortedBy { it.due } }
            Column(
                Modifier.width(232.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("${st.label} ${list.size}", color = statusColor(st), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (list.isEmpty()) Hint("없음")
                list.forEach { j ->
                    Panel({ vm.push(Screen.JobDetail(j.id)) }) {
                        Row { CodeText(j.code); Spacer(Modifier.weight(1f)); Hint(if (j.done) "완료" else dDay(j.due, vm.today)) }
                        Text(j.what, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (projects.size > 1) Hint(s.project(j.projectId)?.name.orEmpty())
                    }
                }
            }
        }
    }
}
