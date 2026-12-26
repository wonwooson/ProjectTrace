package com.gwaje.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.GoalView
import com.gwaje.app.Screen
import com.gwaje.app.domain.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun GoalDetailScreen(vm: AppViewModel, id: Long) = vm.data.goal(id)?.let { WorkScreen(vm, it, null, null) } ?: Unit

/** 하위가 있는 Job 의 화면. 목표 화면과 같은 모양으로 그 안의 Job 만 보여준다. */
@Composable
fun GroupScreen(vm: AppViewModel, job: Job, view: GoalView?) = vm.data.goal(job.goalId)?.let { WorkScreen(vm, it, job, view) } ?: Unit

/** 목표나 상위 Job 하나의 화면. 네 가지 보기 모두 그 안의 Job 만 보여준다. 어디에 속하는지는 제목 줄에 있다. */
@Composable
private fun WorkScreen(vm: AppViewModel, goal: Goal, parent: Job?, start: GoalView?) {
    val s = vm.data
    val jobs = if (parent == null) s.jobsOfGoal(goal.id) else s.descendantsOf(parent.id)
    val b = Rules.brief(s, jobs, vm.today)
    val p = b.progress
    var view by rememberSaveable { mutableStateOf(start ?: GoalView.SUMMARY) }
    var whole by rememberSaveable { mutableStateOf(false) }
    // 타임라인에서 펼친 상위 Job. 다른 보기에 다녀와도 유지한다.
    var unfolded by rememberSaveable { mutableStateOf(emptyList<Long>()) }

    Column(Modifier.fillMaxSize()) {
        // 어느 목표를 보고 있는지 알 수 있게 이 부분은 스크롤하지 않는다.
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 아주 긴 목표가 화면을 채우지 않게 하고, 누르면 전체를 보여준다.
            Text(parent?.what ?: goal.text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                maxLines = if (whole) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().clickable { whole = !whole })
            if (goal.canceled) CanceledBadge()
            if (s.isReadOnly(goal.projectId)) Hint("끝난 과제라 조회만 할 수 있습니다.")
            if (parent != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusBadge(Rules.status(s, parent, vm.today))
                Text("기한 ${parent.due}")
                if (!parent.done) DueText(parent.due, vm.today)
            }
            ProgressLine(p)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Choice(GoalView.entries.map { it.label }, view.ordinal) { view = GoalView.entries[it] }
            }
        }
        // 보기를 바꾸면 맨 위부터 보여준다.
        key(view) {
            Page {
                if (jobs.isEmpty()) Hint(if (goal.canceled || s.isReadOnly(goal.projectId)) "등록된 Job이 없습니다." else "＋ 버튼으로 Job을 등록하세요.")
                else when (view) {
                    GoalView.SUMMARY -> GoalSummary(vm, jobs, b, parent)
                    GoalView.FLOW -> FlowView(vm, s.levelOf(goal.id, parent?.id))
                    GoalView.TIMELINE -> TimelineView(vm, jobs, goal.id, parent?.id, unfolded.toSet()) { unfolded = it.toList() }
                    GoalView.BOARD -> BoardView(vm, jobs, parent)
                }
                if (view == GoalView.SUMMARY) { if (parent == null) CanceledItems(vm, goal.id) else JobSections(vm, parent) }
            }
        }
    }
}

/** 완료 수, 지연 수, 완료율과 막대. 과제 화면과 목표 화면이 같이 쓴다. */
@Composable
fun ProgressLine(p: Progress, height: Int = 10) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val style = MaterialTheme.typography.titleMedium
            Text(if (p.total == 0) "Job 없음" else "${p.done}/${p.total} 완료", style = style)
            if (p.late > 0) Text("지연 ${p.late}", color = MaterialTheme.colorScheme.error, style = style)
            Spacer(Modifier.weight(1f))
            if (p.total > 0) Text("${p.percent}%", style = style)
        }
        ProgressBar(p, height)
    }
}

// ---------- 1. 요약 ----------
/** 급한 것의 수와 Job 목록. 할 일이 먼저 보이고, 끝난 Job 은 접어 둔다. */
@Composable
private fun GoalSummary(vm: AppViewModel, all: List<Job>, b: Brief, scope: Job?) {
    val jobs = all.filter { !vm.data.isGroup(it.id) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val (open, done) = Rules.workOrder(vm.data, jobs, vm.today)
    Hint("진행 ${b.progress.active}, 대기 ${b.progress.waiting}")
    BriefCounts(b)
    open.forEach { j -> CompactJobRow(vm, j, scope, showConflict = true) }
    if (done.isNotEmpty()) {
        PillButton(onClick = { showDone = !showDone }) { Text(if (showDone) "완료 ${done.size} 접기" else "완료 ${done.size} 펼치기") }
        if (showDone) done.forEach { j -> CompactJobRow(vm, j, scope) }
    }
}

@Composable
private fun CanceledItems(vm: AppViewModel, goalId: Long) {
    val s = vm.data
    var show by rememberSaveable { mutableStateOf(false) }
    val jobs = s.canceledJobsOfGoal(goalId); val issues = s.canceledIssuesOfGoal(goalId); val logs = s.canceledLogsOfGoal(goalId)
    val count = jobs.size + issues.size + logs.size
    if (count == 0) return
    PillButton(onClick = { show = !show }) { Text("취소한 항목 $count") }
    if (show) {
        jobs.forEach { j -> JobRow(s, j, vm.today) { vm.push(Screen.JobDetail(j.id)) } }
        issues.forEach { i -> IssueRow(s, i, vm.today) { vm.push(Screen.IssueDetail(i.id)) } }
        logs.forEach { l -> LogRow(s, l, vm.today) { vm.push(Screen.LogDetail(l.id)) } }
    }
}

// ---------- 2. 흐름도 ----------
/** 관계 편집에서 카드 하나의 모양. [tag] 는 기한 자리에 적는 말이다. */
private data class LinkLook(val tag: String?, val strong: Boolean = false, val faint: Boolean = false)

@Composable
private fun FlowView(vm: AppViewModel, all: List<Job>) {
    val s = vm.data
    val (jobs, free) = Rules.splitLinked(all, s.links)
    var editing by rememberSaveable { mutableStateOf(false) }
    var first by rememberSaveable { mutableStateOf<Long?>(null) }
    val pred = all.firstOrNull { it.id == first }
    var menu by rememberSaveable { mutableStateOf<Long?>(null) }
    // 편집을 누르지 않고 길게 눌러 시작했으면, 연결을 마칠 때 편집도 끝낸다.
    var quick by rememberSaveable { mutableStateOf(false) }
    // 누른 자리에 겹친 연결. 해제하면 목록에서 빠진다.
    var picked by remember { mutableStateOf<List<JobLink>>(emptyList()) }
    val shown = picked.filter { it in s.links }
    val stop = { editing = false; first = null; quick = false; picked = emptyList() }
    val finish = { if (quick) stop() else first = null }
    val editable = all.none { s.locked(it) }
    fun hold(j: Job) { if (!editing) { editing = true; quick = true }; first = j.id; picked = emptyList() }
    fun open(j: Job) = vm.push(Screen.JobDetail(j.id, GoalView.FLOW))
    BackHandler(enabled = editing) { stop() }

    if (editable) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint(when {
            !editing -> "Job을 누르면 열리고, 길게 누르면 연결을 시작합니다."
            pred == null -> "Job을 누르면 편집 메뉴, 길게 누르면 연결, 연결선을 누르면 해제입니다."
            else -> "'${pred.what.brief()}' 다음에 할 Job을 누르세요. '연결됨'은 누르면 해제됩니다. 빈 곳이나 '먼저'를 누르면 마칩니다."
        }, Modifier.weight(1f))
        PillButton(onClick = { if (editing) stop() else editing = true }) { Text(if (editing) "편집 끝" else "편집") }
    }

    fun look(j: Job): LinkLook? = if (!editing) null else when (pred?.let { Rules.linkTap(s.links, it.id, j.id) }) {
        null -> LinkLook(null)
        LinkTap.SELF -> LinkLook("먼저", strong = true)
        LinkTap.LINK -> LinkLook(null)
        LinkTap.UNLINK -> LinkLook("연결됨", strong = true)
        LinkTap.BLOCKED -> LinkLook("연결 불가", faint = true)
    }
    fun tap(j: Job) {
        if (!editing) { open(j); return }
        picked = emptyList()
        val a = pred ?: run { menu = j.id; return }
        when (Rules.linkTap(s.links, a.id, j.id)) {
            LinkTap.SELF -> finish()
            // 병행 Job 을 이어서 연결할 수 있게 먼저 할 Job 은 그대로 둔다.
            LinkTap.LINK -> vm.save<Unit>("연결했습니다.") { it.link(a.id, j.id) }
            LinkTap.UNLINK -> vm.save<Unit>("연결을 해제했습니다.") { it.unlink(a.id, j.id) }
            LinkTap.BLOCKED -> vm.message = "순서가 서로 맞물려 연결할 수 없습니다."
        }
    }

    if (jobs.isNotEmpty()) {
        FlowChart(vm, jobs, shown, ::look, ::tap, if (editable) ::hold else null, if (!editing) null else { lines ->
            // 선을 누르면 그 연결을 고르고, 빈 곳을 누르면 하던 연결을 마친다.
            if (lines.isEmpty() && first != null) finish() else first = null
            picked = lines
        })
        if (shown.isNotEmpty()) LinkPanel(vm, shown)
        OutsideHints(vm, jobs)
    }
    if (free.isNotEmpty()) {
        Hint("선후 관계가 없는 Job ${free.size}")
        val list = free.sortedWith(Rules.FREE)
        if (editing) list.chunked(2).forEach { two ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                two.forEach { j -> JobNode(vm, j, look(j), Modifier.weight(1f).height(76.dp), { hold(j) }) { tap(j) } }
                if (two.size == 1) Spacer(Modifier.weight(1f))
            }
        } else list.forEach { j -> CompactJobRow(vm, j, s.job(j.parentId), view = GoalView.FLOW, onLongClick = if (editable) ({ hold(j) }) else null) }
    }
    all.firstOrNull { it.id == menu }?.let { j -> JobEditSheet(vm, j, onLink = { first = j.id }) { menu = null } }
}

/** 고른 연결선과 해제 버튼. 선이 겹친 곳을 눌렀으면 여러 개가 나온다. */
@Composable
private fun LinkPanel(vm: AppViewModel, links: List<JobLink>) {
    val s = vm.data
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(links) { view.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(view), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        links.forEach { l ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("'${s.job(l.pred)?.what.orEmpty().brief()}' → '${s.job(l.succ)?.what.orEmpty().brief()}'", modifier = Modifier.weight(1f))
                    PillButton(onClick = { vm.save<Unit>("연결을 해제했습니다.") { it.unlink(l.pred, l.succ) } }, enabled = !vm.busy) { Text("연결 해제") }
                }
            }
        }
    }
}

/** 흐름도의 Job 카드 하나. */
@Composable
private fun JobNode(vm: AppViewModel, j: Job, look: LinkLook?, modifier: Modifier, onHold: (() -> Unit)?, onClick: () -> Unit) {
    val st = Rules.status(vm.data, j, vm.today)
    val shape = RoundedCornerShape(10.dp)
    val on = look?.strong == true
    Column(
        modifier.alpha(if (look?.faint == true) 0.4f else 1f).clip(shape)
            .background(if (on) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(if (on) 3.dp else 1.5.dp, if (on) MaterialTheme.colorScheme.onSurface else statusColor(st), shape)
            .combinedClickable(onClick = onClick, onLongClickLabel = "연결 시작", onLongClick = onHold).padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(st.label, color = statusColor(st), style = MaterialTheme.typography.labelMedium, softWrap = false)
            Spacer(Modifier.weight(1f))
            if (look?.tag != null) Text(look.tag, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, softWrap = false)
            else if (!j.done) Hint("${j.due.monthValue}/${j.due.dayOfMonth}")
        }
        val below = belowText(vm.data, j)
        Text(j.what, maxLines = if (below == null) 2 else 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        if (below != null) Text(below, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, softWrap = false)
    }
}

/** 카드가 아닌 곳을 누르면 [onLines] 에 그 자리의 연결선을 넘긴다. 없으면 빈 목록이다. */
@Composable
private fun FlowChart(
    vm: AppViewModel, jobs: List<Job>, picked: List<JobLink>, look: (Job) -> LinkLook?,
    onTap: (Job) -> Unit, onHold: ((Job) -> Unit)?, onLines: ((List<JobLink>) -> Unit)?,
) {
    val s = vm.data
    val layers = Rules.layers(jobs, s.links)
    val cellW = 148.dp; val cellH = 76.dp; val gapX = 36.dp; val gapY = 12.dp
    // 병행이 없어도 연결을 마칠 때 누를 빈 곳을 남긴다.
    val head = if (layers.any { it.size > 1 }) 26.dp else 14.dp
    val pos = HashMap<Long, Pair<Int, Int>>()
    layers.forEachIndexed { c, l -> l.forEachIndexed { r, j -> pos[j.id] = c to r } }
    val rows = layers.maxOf { it.size }
    // 열을 건너뛰는 선은 중간 카드에 가리지 않게 카드 아래로 돌린다. 선마다 높이를 달리해 겹치지 않게 한다.
    val detours = Rules.detours(layers, s.links)
    val lanes = detours.keys.withIndex().associate { it.value to it.index }
    val laneGap = 8.dp
    fun laneY(l: JobLink) = head + (cellH + gapY) * detours.getValue(l) + laneGap * lanes.getValue(l)
    val line = MaterialTheme.colorScheme.outline
    val strong = MaterialTheme.colorScheme.onSurface
    val drawn = s.links.filter { it.pred in pos && it.succ in pos }

    fun Density.end(l: JobLink): Offset {
        val b = pos.getValue(l.succ)
        return Offset(((cellW + gapX) * b.first).toPx(), (head + (cellH + gapY) * b.second + cellH / 2).toPx())
    }
    fun Density.path(l: JobLink) = Path().apply {
        val a = pos.getValue(l.pred)
        val x1 = ((cellW + gapX) * a.first + cellW).toPx()
        val y1 = (head + (cellH + gapY) * a.second + cellH / 2).toPx()
        val (x2, y2) = end(l)
        val bend = gapX.toPx() / 2
        moveTo(x1, y1)
        if (l in detours) {
            val y = laneY(l).toPx()
            cubicTo(x1 + bend, y1, x1 + bend, y, x1 + 2 * bend, y)
            lineTo(x2 - 2 * bend, y)
            cubicTo(x2 - bend, y, x2 - bend, y2, x2, y2)
        } else cubicTo(x1 + bend, y1, x2 - bend, y2, x2, y2)
    }
    /** 손끝이 닿는 범위의 선. 가장 가까운 선과 거의 같은 거리에 있는 선도 함께 고른다. */
    fun Density.linesAt(p: Offset): List<JobLink> {
        val near = drawn.map { l ->
            val m = PathMeasure().apply { setPath(path(l), false) }
            val step = 4.dp.toPx()
            l to (0..(m.length / step).toInt()).minOf { (m.getPosition(it * step) - p).getDistance() }
        }.filter { it.second <= 18.dp.toPx() }
        val best = near.minOfOrNull { it.second } ?: return emptyList()
        return near.filter { it.second <= best + 5.dp.toPx() }.sortedBy { it.second }.map { it.first }
    }
    val hit by rememberUpdatedState<(Density, Offset) -> Unit> { d, p -> onLines?.invoke(d.linesAt(p)) }

    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer).horizontalScroll(rememberScrollState()).padding(12.dp)) {
        Box(Modifier.width(cellW * layers.size + gapX * (layers.size - 1)).height(maxOf(head + cellH * rows + gapY * (rows - 1), (detours.keys.maxOfOrNull { laneY(it) } ?: 0.dp) + 2.dp))) {
            Canvas(Modifier.fillMaxSize().then(if (onLines == null) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { hit(this, it) } })) {
                // 고른 선이 다른 선에 가리지 않게 나중에 그린다.
                drawn.sortedBy { it in picked }.forEach { l ->
                    val on = l in picked
                    val color = if (on) strong else line
                    drawPath(path(l), color, style = Stroke(if (on) 4.dp.toPx() else 1.5.dp.toPx()))
                    val (x2, y2) = end(l)
                    val h = if (on) 8.dp.toPx() else 5.dp.toPx()
                    drawPath(Path().apply { moveTo(x2, y2); lineTo(x2 - h, y2 - h); lineTo(x2 - h, y2 + h); close() }, color)
                }
            }
            layers.forEachIndexed { c, l ->
                if (l.size > 1) Text("병행 ${l.size}", style = MaterialTheme.typography.labelMedium, softWrap = false,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.offset(x = (cellW + gapX) * c))
                l.forEachIndexed { r, j ->
                    JobNode(vm, j, look(j), Modifier.offset(x = (cellW + gapX) * c, y = head + (cellH + gapY) * r).width(cellW).height(cellH), onHold?.let { f -> { f(j) } }) { onTap(j) }
                }
            }
        }
    }
}

// ---------- 3. 타임라인 ----------
private val ROW = 48.dp
private val HEAD = 40.dp

@Composable
private fun TimelineView(vm: AppViewModel, jobs: List<Job>, goalId: Long, parentId: Long?, open: Set<Long>, onOpen: (Set<Long>) -> Unit) {
    var scale by rememberSaveable { mutableStateOf(1) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Choice(listOf("일", "주", "월"), scale) { scale = it }
        Spacer(Modifier.weight(1f))
        if (jobs.any { !it.done } && jobs.none { vm.data.locked(it) })
            PillButton(onClick = { vm.push(Screen.Schedule(goalId, parentId)) }) { Text("일정 만들기") }
    }
    // 막대에는 글자가 없으므로 색의 뜻을 적어 둔다.
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        listOf(JobStatus.LATE, JobStatus.ACTIVE, JobStatus.WAITING, JobStatus.DONE).forEach { Text("■ ${it.label}", color = statusColor(it), style = MaterialTheme.typography.labelLarge) }
    }
    Timeline(vm, jobs, scale, open, onOpen)
    OutsideHints(vm, jobs)
    Hint("막대의 시작은 계산한 값입니다. 이전 Job이 있으면 그 다음 날, 없으면 과제 시작일과 등록일 중 늦은 날입니다. 소요일이 있으면 그 길이로 그립니다. 막대 옆 날짜는 기한이고, 끝난 Job은 완료일입니다. 굵은 이름은 하위가 있는 Job이고 가는 막대는 하위 전체의 기간입니다. 이름을 누르면 펼치거나 접고, 막대를 누르면 엽니다. 세로선은 오늘입니다.")
}

@Composable
private fun Timeline(vm: AppViewModel, jobs: List<Job>, scale: Int, open: Set<Long>, onOpen: (Set<Long>) -> Unit) {
    val s = vm.data
    val today = vm.today
    val all = Rules.gantt(s, jobs, today)
    val bars = Rules.unfolded(all, open)
    val groups = all.map { it.job.id }.filter { s.isGroup(it) }.toSet()

    // 접어도 날짜의 위치가 바뀌지 않게 모든 막대로 폭을 정한다.
    val first = minOf(all.minOf { it.start }, today).minusDays(3)
    val last = maxOf(all.maxOf { maxOf(it.end, it.job.due) }, today).plusDays(10)
    val days = ChronoUnit.DAYS.between(first, last).toInt() + 1
    // 기간이 아주 길어도 그릴 수 있는 폭을 넘지 않게 한다.
    val dayW = minOf(listOf(18f, 8f, 3f)[scale], 8000f / days).dp
    val index = bars.withIndex().associate { it.value.job.id to it.index }
    fun x(d: LocalDate) = dayW * ChronoUnit.DAYS.between(first, d).toInt()

    val scroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(scale) {
        scroll.scrollTo(with(density) { (x(today) - 80.dp).coerceAtLeast(0.dp).roundToPx() })
    }
    val grid = MaterialTheme.colorScheme.outlineVariant
    val line = MaterialTheme.colorScheme.outline
    val now = MaterialTheme.colorScheme.onSurface
    val marks = (0 until days).map { first.plusDays(it.toLong()) }.filter {
        when (scale) { 0 -> it.dayOfWeek.value == 1; 1 -> it.dayOfMonth == 1 || it.dayOfMonth == 15; else -> it.dayOfMonth == 1 }
    }

    // 큰 Job 사이에 선을 그어 어디까지가 한 묶음인지 보인다.
    val edges = if (groups.isEmpty()) emptyList() else bars.indices.filter { it > 0 && bars[it].depth == 0 }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).drawBehind {
        edges.forEach { i -> (HEAD + ROW * i).toPx().let { y -> drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) } }
    }) {
        Column(Modifier.width(if (groups.isEmpty()) 116.dp else 148.dp).padding(start = if (groups.isEmpty()) 10.dp else 4.dp)) {
            Box(Modifier.height(HEAD).fillMaxWidth().then(if (groups.isEmpty()) Modifier else Modifier.clickable { onOpen(if (open.any { it in groups }) emptySet() else groups) }), contentAlignment = Alignment.CenterStart) {
                if (groups.isNotEmpty()) Text(if (open.any { it in groups }) "모두 접기" else "모두 펼치기", style = MaterialTheme.typography.labelLarge, softWrap = false, modifier = Modifier.padding(start = 6.dp))
            }
            bars.forEach { b ->
                val id = b.job.id
                val group = id in groups
                val shown = id in open
                Row(
                    Modifier.height(ROW).fillMaxWidth().clickable(onClickLabel = if (!group) "열기" else if (shown) "접기" else "펼치기") {
                        if (!group) vm.push(Screen.JobDetail(id)) else onOpen(if (shown) open - id else open + id)
                        // 깊이 나눠도 이름을 읽을 수 있게 들여쓰기는 세 번까지만 한다.
                    }.padding(start = 10.dp * minOf(b.depth, 3)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (group) Icon(if (shown) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(20.dp))
                    else if (groups.isNotEmpty()) Spacer(Modifier.width(20.dp))
                    Column {
                        Text(b.job.what, maxLines = if (group) 1 else 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, fontWeight = if (group) FontWeight.Bold else null)
                        if (group) s.descendantsOf(id).filter { !s.isGroup(it.id) }.let { l ->
                            Text("${l.count { it.done }}/${l.size} 완료", softWrap = false, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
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
                        modifier = Modifier.offset(x = x(m), y = 14.dp))
                }
                bars.forEachIndexed { i, b ->
                    val color = statusColor(b.status)
                    val group = s.isGroup(b.job.id)
                    val width = maxOf(dayW * (ChronoUnit.DAYS.between(b.start, b.end).toInt() + 1), 6.dp)
                    // 막대가 가늘거나 짧아도 누르기 쉽게 줄 높이 전체를 누를 수 있다.
                    Box(Modifier.offset(x = x(b.start), y = HEAD + ROW * i).width(maxOf(width, 40.dp)).height(ROW)
                        .clickable(onClickLabel = "열기") { vm.push(Screen.JobDetail(b.job.id, GoalView.TIMELINE)) })
                    val base = Modifier.offset(x = x(b.start), y = HEAD + ROW * i + if (group) 19.dp else 13.dp).width(width).height(if (group) 10.dp else 22.dp).clip(RoundedCornerShape(5.dp))
                    // 대기는 테두리, 나머지는 채움으로 색 외에도 구분된다.
                    Box(if (b.status == JobStatus.WAITING) base.background(color.copy(alpha = 0.15f)).border(1.5.dp, color, RoundedCornerShape(5.dp)) else base.background(color))
                    Text("${b.end.monthValue}/${b.end.dayOfMonth}", softWrap = false, style = MaterialTheme.typography.labelSmall,
                        color = if (b.status == JobStatus.LATE) color else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.offset(x = x(b.start) + width + 8.dp, y = HEAD + ROW * i + 16.dp).background(MaterialTheme.colorScheme.surfaceContainerLow))
                }
            }
        }
    }
    all.filter { it.conflict }.forEach {
        WarnText("'${it.job.what.brief()}': 이전 Job의 기한이 더 늦습니다")
    }
}

// ---------- 4. 보드 ----------
/** 급한 상태부터 위에서 아래로 쌓는다. 끝난 Job 은 많아지므로 접어 둔다. */
@Composable
private fun BoardView(vm: AppViewModel, all: List<Job>, scope: Job?) {
    val s = vm.data
    val jobs = all.filter { !s.isGroup(it.id) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val byStatus = jobs.groupBy { Rules.status(s, it, vm.today) }
    listOf(JobStatus.LATE, JobStatus.ACTIVE, JobStatus.WAITING, JobStatus.DONE).forEach { st ->
        val done = st == JobStatus.DONE
        val list = byStatus[st].orEmpty().let { l -> if (done) l.sortedByDescending { it.completedAt } else l.sortedBy { it.due } }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${st.label} ${list.size}", color = statusColor(st), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (done && list.isNotEmpty()) PillButton(onClick = { showDone = !showDone }) { Text(if (showDone) "접기" else "펼치기") }
        }
        if (!done || showDone) list.forEach { j -> CompactJobRow(vm, j, scope, showStatus = false) }
    }
}

@Composable
private fun CompactJobRow(vm: AppViewModel, j: Job, scope: Job?, showStatus: Boolean = true, showConflict: Boolean = false, view: GoalView? = null, onLongClick: (() -> Unit)? = null) {
    val st = Rules.status(vm.data, j, vm.today)
    Panel({ vm.push(Screen.JobDetail(j.id, view)) }, onLongClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showStatus) StatusBadge(st)
            Text(j.what, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            j.completedAt?.let { Hint("${it.toLocalDate()}") } ?: DueText(j.due, vm.today)
        }
        // 지금 보는 화면보다 아래에 있는 상위만 붙인다.
        val above = vm.data.ancestorsOf(j).let { l -> l.drop(l.indexOfFirst { it.id == scope?.id } + 1) }
        if (above.isNotEmpty()) Hint(above.joinToString(" > ") { it.what })
        belowText(vm.data, j)?.let { Hint(it) }
        outsideText(vm.data, j)?.let { Hint(it) }
        if (showConflict && Rules.dueConflict(vm.data, j)) WarnText("이전 Job의 기한이 이 Job보다 늦습니다")
    }
}

/** 하위가 있는 Job 에 붙이는 말. */
private fun belowText(s: Snapshot, j: Job): String? =
    s.descendantsOf(j.id).filter { !s.isGroup(it.id) }.takeIf { it.isNotEmpty() }?.let { l -> "하위 ${l.count { it.done }}/${l.size} 완료 >" }

/** 다른 목표의 Job 은 보여주지 않으므로, 대기하는 이유만 짧게 알린다. 이름은 Job 화면에 있다. */
private fun outsideText(s: Snapshot, j: Job): String? =
    Rules.outsideWait(s, j).takeIf { it > 0 }?.let { "다른 목표의 Job ${it}개를 기다림" }

@Composable
private fun OutsideHints(vm: AppViewModel, jobs: List<Job>) =
    jobs.forEach { j -> outsideText(vm.data, j)?.let { Hint("'${j.what.brief()}': $it") } }
