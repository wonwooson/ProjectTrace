package com.gwaje.app.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

const val ACTION_LIMIT_DAYS = 7L
const val CHECK_LIMIT_DAYS = 5L

enum class JobStatus(val label: String) { WAITING("대기"), ACTIVE("진행"), LATE("지연"), DONE("완료") }

data class Progress(val total: Int, val done: Int, val late: Int, val active: Int, val waiting: Int) {
    val percent get() = if (total == 0) 0 else done * 100 / total
    val fraction get() = if (total == 0) 0f else done.toFloat() / total
}

enum class WarningType(val label: String) { ACTION("조치 지연"), CHECK("확인 지연") }
/** [days] 는 등록이나 조치부터 지난 날, [late] 는 기한을 넘긴 날. */
data class IssueWarning(val issue: Issue, val type: WarningType, val days: Long, val late: Long)

/** 과제나 목표 하나의 요약. [weekDue] 는 오늘부터 7일째까지가 기한인 남은 Job 의 수. */
data class Brief(val progress: Progress, val weekDue: Int, val openIssues: Int, val lateIssues: Int)

/** 홈에서 업무를 나누는 기준. 한 업무는 한 곳에만 센다. */
enum class Bucket(val label: String) { TODAY("오늘의 할 일"), LATE("지연"), WEEK("1주 이내"), MONTH("1달 이내") }

/** 기한이 있는 Job, 이슈, 로그. [missed] 는 이전 날의 목표였으나 끝내지 못한 것. */
data class Task(
    val kind: Kind, val id: Long, val text: String, val due: LocalDate,
    val done: Boolean = false, val chosen: Boolean = false, val missed: Boolean = false,
) {
    val code get() = kind.code(id)
}

/** [goals] 는 끝낸 것을 포함한 오늘 목표 전체. */
data class Home(private val buckets: Map<Bucket, List<Task>>, val goals: List<Task>) {
    fun open(b: Bucket): List<Task> = buckets[b].orEmpty()
}

/** 과제를 마칠 때 남은 일. 완료한 Job 이 하나도 없으면 남은 일이 없어도 중단이다. */
data class CloseCheck(val openJobs: Int, val openIssues: Int, val doneJobs: Int, val openLogs: Int = 0) {
    val kind get() = if (openJobs == 0 && openIssues == 0 && openLogs == 0 && doneJobs > 0) CloseKind.DONE else CloseKind.STOPPED
}

data class GanttBar(val job: Job, val start: LocalDate, val end: LocalDate, val status: JobStatus, val conflict: Boolean, val depth: Int = 0)

/**
 * 소요일로 계산한 Job 하나의 일정. [end] 는 새 기한이고, 소요일이 없거나 납기를 고정했으면 지금 기한 그대로다.
 * [earliest] 는 이전 Job 과 소요일로 볼 때 가장 빨리 끝나는 날. 소요일이 없으면 하루로 본다.
 */
data class Plan(val job: Job, val start: LocalDate, val end: LocalDate, val earliest: LocalDate) {
    val moved get() = end != job.due
    val late get() = earliest.isAfter(end)
}

/** 흐름도의 관계 편집에서, 먼저 할 Job 을 고른 뒤 다른 Job 을 누르면 일어나는 일. */
enum class LinkTap { SELF, LINK, UNLINK, BLOCKED }

object Rules {
    const val MAX_DAYS = 365

    // ---------- 일정 만들기 ----------
    private fun weekend(d: LocalDate) = d.dayOfWeek.value > 5
    /** [d] 나 그 뒤의 첫 평일. */
    fun workday(d: LocalDate): LocalDate = generateSequence(d) { it.plusDays(1) }.first { !weekend(it) }
    /** [start] 부터 평일로 [days] 일째 되는 날. */
    fun addWork(start: LocalDate, days: Int): LocalDate = generateSequence(workday(start)) { workday(it.plusDays(1)) }.elementAt(days - 1)
    /** [end] 에 끝나려면 시작해야 하는 날. */
    fun workStart(end: LocalDate, days: Int): LocalDate =
        generateSequence(end) { it.minusDays(1) }.filter { !weekend(it) }.elementAt(days - 1)

    /** 흐름도에 보이는 순서. 왼쪽 열부터 위에서 아래로, 선후 관계가 없는 Job 은 맨 뒤에 온다. */
    private fun arrange(jobs: List<Job>, links: List<JobLink>): List<Job> {
        val (linked, free) = splitLinked(jobs, links)
        return layers(linked, links).flatten() + free.sortedWith(FREE)
    }
    /** 선후 관계가 없는 Job 의 순서. 남은 것부터 기한순. */
    val FREE = compareBy<Job>({ it.done }, { it.due }, { it.id })

    /** 흐름도에 보이는 순서로 모든 하위까지. 하위는 상위 바로 다음에 온다. */
    fun inOrder(s: Snapshot, goalId: Long, parentId: Long?): List<Job> =
        arrange(s.levelOf(goalId, parentId), s.links).flatMap { listOf(it) + inOrder(s, goalId, it.id) }

    /**
     * [jobs] 가운데 남은 실행 Job 의 일정. 모두 [from] 이후에, 이전 Job 이 끝난 다음 평일에 시작한다.
     * 끝난 Job 은 실제 완료일을, [jobs] 밖의 Job 은 지금 기한을 쓴다.
     */
    fun plan(s: Snapshot, jobs: List<Job>, from: LocalDate): List<Plan> {
        val scope = jobs.filter { !it.done && !s.isGroup(it.id) }
        val ids = scope.map { it.id }.toSet()
        val made = HashMap<Long, Plan>()
        lateinit var make: (Job) -> Plan
        fun finish(j: Job): LocalDate = when {
            j.done -> j.completedAt!!.toLocalDate()
            s.isGroup(j.id) -> s.childrenOf(j.id).maxOf { finish(it) }
            // 고정한 납기를 지킬 수 없으면 뒤의 Job 은 실제로 가능한 날부터 잡는다.
            j.id in ids -> make(j).let { maxOf(it.end, it.earliest) }
            else -> j.due
        }
        make = { j ->
            made[j.id] ?: run {
                val start = workday(maxOf(from, s.waitsFor(j).maxOfOrNull { finish(it).plusDays(1) } ?: from))
                val earliest = addWork(start, j.days ?: 1)
                Plan(j, start, if (j.days == null || j.fixed) j.due else earliest, earliest).also { made[j.id] = it }
            }
        }
        return scope.map { make(it) }
    }

    /**
     * 하위가 있는 Job 의 기한과 완료를 하위에서 계산해 넣는다. 하위가 모두 끝나야 끝난 것이고,
     * 기한은 남은 하위 가운데 가장 늦은 것이다. 저장하지 않으므로 하위를 바꾸면 저절로 따라간다.
     */
    fun rollUp(jobs: List<Job>): List<Job> {
        val children = jobs.filter { it.parentId != null && !it.canceled }.groupBy { it.parentId }
        fun roll(j: Job): Job {
            val list = children[j.id]?.map { roll(it) } ?: return j
            val open = list.filter { !it.done }
            return j.copy(due = open.ifEmpty { list }.maxOf { it.due }, completedAt = if (open.isEmpty()) list.maxOf { it.completedAt!! } else null)
        }
        return jobs.map { roll(it) }
    }

    /** [target] 이 [job] 의 새 상위가 될 수 있는가. null 은 목표 바로 아래다. */
    fun canMove(s: Snapshot, job: Job, target: Job?): Boolean = when {
        target == null -> job.parentId != null
        target.id == job.id || target.id == job.parentId || target.goalId != job.goalId || target.canceled -> false
        target.done && !s.isGroup(target.id) -> false
        else -> s.ancestorsOf(target).none { it.id == job.id }
    }

    /** 기한 초과가 가장 급하므로, 이전 Job 이 남아 있어도 기한이 지났으면 지연으로 본다. */
    fun status(s: Snapshot, job: Job, today: LocalDate): JobStatus = when {
        job.done -> JobStatus.DONE
        today.isAfter(job.due) || s.childrenOf(job.id).any { status(s, it, today) == JobStatus.LATE } -> JobStatus.LATE
        s.waitsFor(job).any { !it.done } -> JobStatus.WAITING
        else -> JobStatus.ACTIVE
    }

    /** 하위가 있는 Job 은 세지 않는다. 같은 일을 두 번 세지 않기 위해서다. */
    fun progress(s: Snapshot, all: List<Job>, today: LocalDate): Progress {
        val jobs = all.filter { !s.isGroup(it.id) }
        val by = jobs.groupingBy { status(s, it, today) }.eachCount()
        return Progress(
            total = jobs.size,
            done = by[JobStatus.DONE] ?: 0,
            late = by[JobStatus.LATE] ?: 0,
            active = by[JobStatus.ACTIVE] ?: 0,
            waiting = by[JobStatus.WAITING] ?: 0,
        )
    }

    /** 기한 당일까지는 정상이고 다음 날부터 경고한다. 일수는 등록 또는 조치 완료부터 센다. */
    fun warning(issue: Issue, today: LocalDate): IssueWarning? {
        val (type, from) = when (issue.stage) {
            IssueStage.PROBLEM -> WarningType.ACTION to issue.createdAt
            IssueStage.ACTION -> WarningType.CHECK to issue.actionDoneAt!!
            IssueStage.CLOSED -> return null
        }
        val days = ChronoUnit.DAYS.between(from.toLocalDate(), today)
        return if (today.isAfter(issue.due)) IssueWarning(issue, type, days, ChronoUnit.DAYS.between(issue.due, today)) else null
    }

    fun warnings(s: Snapshot, today: LocalDate): List<IssueWarning> =
        s.activeIssues.mapNotNull { warning(it, today) }.sortedByDescending { it.days }

    /** 끝나지 않았고 바꿀 수 있는 업무 전부. */
    fun openTasks(s: Snapshot, today: LocalDate): List<Task> {
        val jobs = s.jobs.filter { !it.done && !s.locked(it) && !s.isGroup(it.id) }.map { Task(Kind.JOB, it.id, it.what, it.due) }
        val issues = s.activeIssues.mapNotNull { i -> i.due?.let { Task(Kind.ISSUE, i.id, i.problem, it) } }
        val logs = s.logs.filter { !it.done && !s.locked(it) }.mapNotNull { l -> l.due?.let { Task(Kind.LOG, l.id, l.text, it) } }
        return (jobs + issues + logs).map { t ->
            val goal = s.lastTarget(t.kind, t.id)
            // 이슈는 조치를 끝내면 확인 단계가 새 업무로 남으므로, 고른 뒤에 끝낸 단계가 있으면 그 목표는 이룬 것이다.
            val reached = goal != null && t.kind == Kind.ISSUE && s.issue(t.id)!!.let { maxOf(it.actionDoneAt ?: 0, it.checkDoneAt ?: 0) } >= goal.createdAt
            t.copy(chosen = goal?.day == today && !reached, missed = goal != null && goal.day.isBefore(today) && !reached)
        }.sortedWith(compareBy({ it.due }, { it.kind }, { it.id }))
    }

    /** 오늘 끝낸 업무 가운데 오늘 마감이었거나 오늘 목표로 골랐던 것. 과제를 마쳐도 오늘 한 일로 남긴다. */
    private fun reachedToday(s: Snapshot, today: LocalDate): List<Task> {
        fun reached(kind: Kind, id: Long, text: String, due: LocalDate?, doneAt: Long?): Task? {
            if (doneAt == null || due == null || doneAt.toLocalDate() != today) return null
            val chosen = s.lastTarget(kind, id)?.let { it.day == today && it.createdAt <= doneAt } == true
            return if (chosen || due == today) Task(kind, id, text, due, done = true, chosen = chosen) else null
        }
        fun kept(job: Job?) = job == null || (!job.canceled && s.project(job.projectId)?.deletedAt == null)
        val jobs = s.jobs.filter { kept(it) && !s.isGroup(it.id) }.mapNotNull { reached(Kind.JOB, it.id, it.what, it.due, it.completedAt) }
        val issues = s.issues.filter { !it.canceled && kept(s.job(it.jobId)) }.mapNotNull { i ->
            reached(Kind.ISSUE, i.id, i.problem, i.checkDueDate, i.checkDoneAt) ?: reached(Kind.ISSUE, i.id, i.problem, i.actionDueDate, i.actionDoneAt)
        }
        val logs = s.activeLogs.mapNotNull { reached(Kind.LOG, it.id, it.text, it.due, it.doneAt) }
        return jobs + issues + logs
    }

    fun home(s: Snapshot, today: LocalDate): Home {
        val buckets = openTasks(s, today).groupBy { t ->
            when {
                t.chosen || t.due == today -> Bucket.TODAY
                t.missed || t.due.isBefore(today) -> Bucket.LATE
                !t.due.isAfter(today.plusDays(7)) -> Bucket.WEEK
                !t.due.isAfter(today.plusDays(30)) -> Bucket.MONTH
                else -> null
            }
        }.mapNotNull { (b, l) -> b?.let { it to l } }.toMap()
        val left = buckets[Bucket.TODAY].orEmpty()
        val keys = left.map { it.kind to it.id }.toSet()
        // 이슈의 조치를 끝냈는데 확인도 오늘 마감이면 아직 남은 것으로 센다.
        return Home(buckets, left + reachedToday(s, today).filter { (it.kind to it.id) !in keys })
    }

    fun closeCheck(s: Snapshot, projectId: Long): CloseCheck {
        val (done, open) = s.jobsOf(projectId).filter { !s.isGroup(it.id) }.partition { it.done }
        return CloseCheck(open.size, s.issuesOf(projectId).count { it.stage != IssueStage.CLOSED }, done.size,
            s.logsOf(projectId).count { it.due != null && !it.done })
    }

    /** 기록이 있는 과제는 삭제하지 않고 마친다. 끝난 과제가 잘못 등록한 과제와 섞이지 않게 한다. */
    fun canDelete(s: Snapshot, projectId: Long): Boolean =
        s.jobsOf(projectId).none { it.done } && s.logsOf(projectId).isEmpty()

    /** pred -> succ 를 추가하면 순환이 생기는가. */
    fun wouldCycle(links: List<JobLink>, pred: Long, succ: Long): Boolean {
        if (pred == succ) return true
        val next = links.groupBy({ it.pred }, { it.succ })
        val seen = HashSet<Long>()
        val queue = ArrayDeque(listOf(succ))
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (cur == pred) return true
            if (seen.add(cur)) next[cur]?.let { queue.addAll(it) }
        }
        return false
    }

    fun linkTap(links: List<JobLink>, pred: Long, other: Long): LinkTap = when {
        pred == other -> LinkTap.SELF
        JobLink(pred, other) in links -> LinkTap.UNLINK
        wouldCycle(links, pred, other) -> LinkTap.BLOCKED
        else -> LinkTap.LINK
    }

    /** 이전 Job 의 기한이 이후 Job 의 기한보다 늦은 경우. 표시만 하고 날짜는 바꾸지 않는다. */
    fun dueConflict(s: Snapshot, job: Job): Boolean =
        !job.done && s.waitsFor(job).any { !it.done && it.due.isAfter(job.due) }

    /** 끝나기를 기다리는 다른 목표의 Job 수. 목표 화면에서 왜 대기인지 알려준다. */
    fun outsideWait(s: Snapshot, job: Job): Int =
        if (job.done) 0 else s.waitsFor(job).count { !it.done && it.goalId != job.goalId }

    fun brief(s: Snapshot, projectId: Long, today: LocalDate): Brief = brief(s, s.jobsOf(projectId), today)

    fun brief(s: Snapshot, jobs: List<Job>, today: LocalDate): Brief {
        val issues = jobs.flatMap { s.issuesOfJob(it.id) }.filter { it.stage != IssueStage.CLOSED }
        return Brief(
            progress(s, jobs, today),
            weekDue = jobs.count { !s.isGroup(it.id) && !it.done && it.due in today..today.plusDays(7) },
            openIssues = issues.size,
            lateIssues = issues.count { warning(it, today) != null },
        )
    }

    /** 지연된 Job 이나 이슈가 있는 과제부터, 그다음은 남은 Job 의 기한이 가까운 순서. */
    fun byUrgency(s: Snapshot, projects: List<Project>, today: LocalDate): List<Project> = projects.sortedWith(
        compareBy(
            { p -> brief(s, p.id, today).let { it.progress.late == 0 && it.lateIssues == 0 } },
            { p -> s.jobsOf(p.id).filter { !it.done }.minOfOrNull { it.due } ?: LocalDate.MAX },
            { it.id },
        )
    )

    /** 남은 Job 은 지연, 진행, 대기 순서로 기한이 빠른 것부터, 끝난 Job 은 최근에 끝낸 것부터. */
    fun workOrder(s: Snapshot, jobs: List<Job>, today: LocalDate): Pair<List<Job>, List<Job>> {
        val rank = listOf(JobStatus.LATE, JobStatus.ACTIVE, JobStatus.WAITING)
        val (done, open) = jobs.partition { it.done }
        return open.sortedWith(compareBy({ rank.indexOf(status(s, it, today)) }, { it.due }, { it.id })) to done.sortedByDescending { it.completedAt }
    }

    /** 흐름도에 그릴 Job 과, 이 목록 안에 선후 관계가 없는 Job. */
    fun splitLinked(jobs: List<Job>, links: List<JobLink>): Pair<List<Job>, List<Job>> {
        val ids = jobs.map { it.id }.toSet()
        val linked = links.filter { it.pred in ids && it.succ in ids }.flatMap { listOf(it.pred, it.succ) }.toSet()
        return jobs.partition { it.id in linked }
    }

    /** 흐름도의 열. 같은 열의 Job 은 병행할 수 있다. */
    fun layers(jobs: List<Job>, links: List<JobLink>): List<List<Job>> {
        val ids = jobs.map { it.id }.toSet()
        val preds = links.filter { it.pred in ids && it.succ in ids }.groupBy({ it.succ }, { it.pred })
        val depth = HashMap<Long, Int>()
        fun d(id: Long, path: Set<Long>): Int = depth[id] ?: run {
            val v = preds[id].orEmpty().filter { it !in path }.maxOfOrNull { d(it, path + id) + 1 } ?: 0
            depth[id] = v
            v
        }
        return jobs.groupBy { d(it.id, setOf(it.id)) }.toSortedMap().values.map { l -> l.sortedBy { it.id } }
    }

    /**
     * 열을 건너뛰는 연결이 돌아갈 위치. 값은 사이에 있는 열의 카드 수 중 가장 큰 값이며, 선은 그 줄 아래로 지나간다.
     * 바로 다음 열로 가는 연결은 돌아갈 필요가 없어 넣지 않는다.
     */
    fun detours(layers: List<List<Job>>, links: List<JobLink>): Map<JobLink, Int> {
        val step = layers.flatMapIndexed { i, l -> l.map { it.id to i } }.toMap()
        return links.mapNotNull { l ->
            val a = step[l.pred]; val b = step[l.succ]
            if (a == null || b == null || b - a < 2) null else l to layers.subList(a + 1, b).maxOf { it.size }
        }.toMap()
    }

    /**
     * Job 에는 시작일 입력이 없으므로 막대의 시작은 계산한 값이다.
     * 이전 Job 이 있으면 그 완료일(미완료면 기한) 다음 날, 없으면 과제 시작일과 등록일 중 늦은 날.
     * 소요일이 있으면 끝에서 소요일만큼 거슬러 간 날과 비교해 늦은 날을 쓴다.
     * 이전 Job 은 [jobs] 밖에 있어도 계산에 넣는다. 하위가 있는 Job 의 막대는 하위 전체의 기간이고, 하위는 바로 아래에 이어진다.
     * 줄의 순서는 흐름도와 같다.
     */
    fun gantt(s: Snapshot, jobs: List<Job>, today: LocalDate): List<GanttBar> {
        val ids = jobs.map { it.id }.toSet()
        fun leaf(job: Job, depth: Int): GanttBar {
            val end = job.completedAt?.toLocalDate() ?: job.due
            val preds = s.waitsFor(job)
            val registered = job.createdAt.toLocalDate()
            val free = if (preds.isEmpty()) s.project(job.projectId)?.let { maxOf(it.startDate, registered) } ?: registered
            else preds.maxOf { it.completedAt?.toLocalDate() ?: it.due }.plusDays(1)
            val start = job.days?.let { maxOf(free, workStart(end, it)) } ?: free
            return GanttBar(job, if (start.isAfter(end)) end else start, end, status(s, job, today), dueConflict(s, job), depth)
        }
        fun rows(job: Job, depth: Int): List<GanttBar> {
            val below = arrange(s.childrenOf(job.id), s.links).map { rows(it, depth + 1) }
            if (below.isEmpty()) return listOf(leaf(job, depth))
            return listOf(GanttBar(job, below.minOf { it.first().start }, below.maxOf { it.first().end }, status(s, job, today), dueConflict(s, job), depth)) + below.flatten()
        }
        return arrange(jobs.filter { it.parentId !in ids }, s.links).flatMap { rows(it, 0) }
    }

    /** [open] 에 넣은 상위의 하위만 남긴다. 상위가 접혀 있으면 펼친 하위도 감춘다. */
    fun unfolded(bars: List<GanttBar>, open: Set<Long>): List<GanttBar> {
        val shown = HashSet<Long>()
        return bars.filter { b -> (b.depth == 0 || (b.job.parentId in shown && b.job.parentId in open)).also { if (it) shown += b.job.id } }
    }
}
