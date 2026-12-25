package com.gwaje.app.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

const val ACTION_LIMIT_DAYS = 7L
const val CHECK_LIMIT_DAYS = 5L

enum class JobStatus(val label: String) { WAITING("대기"), ACTIVE("진행"), LATE("지연"), DONE("완료") }

data class Progress(val total: Int, val done: Int, val late: Int, val active: Int, val waiting: Int, val planned: Int) {
    val percent get() = if (total == 0) 0 else done * 100 / total
    /** 오늘까지가 기한인 Job 의 비율. 실제 진행률과 비교하는 기준선. */
    val plannedPercent get() = if (total == 0) 0 else planned * 100 / total
    val fraction get() = if (total == 0) 0f else done.toFloat() / total
}

enum class WarningType(val label: String) { ACTION("조치 미완료"), CHECK("확인 미완료") }
data class IssueWarning(val issue: Issue, val type: WarningType, val days: Long)

/** 과제를 마칠 때 남은 일. 완료한 Job 이 하나도 없으면 남은 일이 없어도 중단이다. */
data class CloseCheck(val openJobs: Int, val openIssues: Int, val doneJobs: Int) {
    val kind get() = if (openJobs == 0 && openIssues == 0 && doneJobs > 0) CloseKind.DONE else CloseKind.STOPPED
}

data class GanttBar(val job: Job, val start: LocalDate, val end: LocalDate, val status: JobStatus, val conflict: Boolean)

object Rules {
    /** 기한 초과가 가장 급하므로, 이전 Job 이 남아 있어도 기한이 지났으면 지연으로 본다. */
    fun status(s: Snapshot, job: Job, today: LocalDate): JobStatus = when {
        job.done -> JobStatus.DONE
        today.isAfter(job.due) -> JobStatus.LATE
        s.predsOf(job.id).any { !it.done } -> JobStatus.WAITING
        else -> JobStatus.ACTIVE
    }

    fun progress(s: Snapshot, jobs: List<Job>, today: LocalDate): Progress {
        val by = jobs.groupingBy { status(s, it, today) }.eachCount()
        return Progress(
            total = jobs.size,
            done = by[JobStatus.DONE] ?: 0,
            late = by[JobStatus.LATE] ?: 0,
            active = by[JobStatus.ACTIVE] ?: 0,
            waiting = by[JobStatus.WAITING] ?: 0,
            planned = jobs.count { !it.due.isAfter(today) },
        )
    }

    /** "N일 이내"이므로 N일째까지는 정상, N+1일째부터 경고. */
    fun warning(issue: Issue, today: LocalDate): IssueWarning? {
        val (type, from, limit) = when (issue.stage) {
            IssueStage.PROBLEM -> Triple(WarningType.ACTION, issue.createdAt, ACTION_LIMIT_DAYS)
            IssueStage.ACTION -> Triple(WarningType.CHECK, issue.actionDoneAt!!, CHECK_LIMIT_DAYS)
            IssueStage.CLOSED -> return null
        }
        val days = ChronoUnit.DAYS.between(from.toLocalDate(), today)
        return if (days > limit) IssueWarning(issue, type, days) else null
    }

    fun warnings(s: Snapshot, today: LocalDate): List<IssueWarning> =
        s.activeIssues.mapNotNull { warning(it, today) }.sortedByDescending { it.days }

    fun closeCheck(s: Snapshot, projectId: Long): CloseCheck {
        val (done, open) = s.jobsOf(projectId).partition { it.done }
        return CloseCheck(open.size, s.issuesOf(projectId).count { it.stage != IssueStage.CLOSED }, done.size)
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

    /** 이전 Job 의 기한이 이후 Job 의 기한보다 늦은 경우. 표시만 하고 날짜는 바꾸지 않는다. */
    fun dueConflict(s: Snapshot, job: Job): Boolean =
        !job.done && s.predsOf(job.id).any { !it.done && it.due.isAfter(job.due) }

    /** 흐름도의 단계. 같은 단계의 Job 은 병행할 수 있다. */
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
     * 단계를 건너뛰는 연결이 돌아갈 위치. 값은 사이에 있는 단계의 카드 수 중 가장 큰 값이며, 선은 그 줄 아래로 지나간다.
     * 바로 다음 단계로 가는 연결은 돌아갈 필요가 없어 넣지 않는다.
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
     */
    fun gantt(s: Snapshot, projectId: Long, today: LocalDate): List<GanttBar> {
        val project = s.project(projectId) ?: return emptyList()
        val jobs = s.jobsOf(projectId)
        return layers(jobs, s.links).flatten().map { job ->
            val end = job.completedAt?.toLocalDate() ?: job.due
            val preds = s.predsOf(job.id)
            val start = if (preds.isEmpty()) maxOf(project.startDate, job.createdAt.toLocalDate())
            else preds.maxOf { it.completedAt?.toLocalDate() ?: it.due }.plusDays(1)
            GanttBar(job, if (start.isAfter(end)) end else start, end, status(s, job, today), dueConflict(s, job))
        }.sortedWith(compareBy({ it.start }, { it.end }, { it.job.id }))
    }
}
