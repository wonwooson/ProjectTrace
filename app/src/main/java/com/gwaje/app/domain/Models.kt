package com.gwaje.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 번호 앞글자. 한 번 정한 값은 바꾸지 않는다(이력이 이 값으로 연결된다). */
enum class Kind(val prefix: String, val label: String) {
    PROJECT("P", "과제"),
    GOAL("G", "달성목표"),
    JOB("J", "Job"),
    ISSUE("I", "이슈"),
    LOG("L", "로그"),
    SYSTEM("S", "시스템");

    fun code(id: Long): String = prefix + "-" + id.toString().padStart(3, '0')
}

/** 과제를 마칠 때 남은 일이 있는지 보고 앱이 정한다. */
enum class CloseKind(val label: String) { DONE("완료"), STOPPED("중단") }

data class Project(
    val id: Long, val name: String, val purpose: String, val startDate: LocalDate,
    val createdAt: Long, val deletedAt: Long?,
    val closedAt: Long? = null, val closedAs: CloseKind? = null,
) {
    val code get() = Kind.PROJECT.code(id)
    /** 마쳤거나 삭제한 과제. 조회만 할 수 있다. */
    val ended get() = deletedAt != null || closedAt != null
}

data class Goal(val id: Long, val projectId: Long, val text: String, val createdAt: Long, val canceledAt: Long? = null) {
    val code get() = Kind.GOAL.code(id)
    val canceled get() = canceledAt != null
}

data class Job(
    val id: Long, val projectId: Long, val goalId: Long, val what: String, val due: LocalDate,
    val createdAt: Long, val completedAt: Long?, val completedLogId: Long?, val canceledAt: Long? = null,
    /** 상위 Job. 하위가 있는 Job 의 [due] 와 [completedAt] 은 하위에서 계산한 값이다. */
    val parentId: Long? = null,
    /** 소요일(토·일 제외). [fixed] 면 일정을 만들 때 기한을 바꾸지 않는다. */
    val days: Int? = null, val fixed: Boolean = false,
) {
    val canceled get() = canceledAt != null
    val code get() = Kind.JOB.code(id)
    val done get() = completedAt != null
}

/** pred 가 끝나야 succ 를 시작한다. 연결이 없으면 병행이다. */
data class JobLink(val pred: Long, val succ: Long)

enum class IssueStage(val label: String) { PROBLEM("조치 대기"), ACTION("확인 대기"), CLOSED("확인 완료") }

data class Issue(
    val id: Long, val jobId: Long, val problem: String, val createdAt: Long,
    val actionText: String, val actionDoneAt: Long?,
    val checkText: String, val checkDoneAt: Long?, val canceledAt: Long? = null,
    val actionDue: LocalDate? = null, val checkDue: LocalDate? = null,
) {
    /** 조치 기한. 따로 정하지 않았으면 등록일로 계산한다. */
    val actionDueDate: LocalDate get() = actionDue ?: createdAt.toLocalDate().plusDays(ACTION_LIMIT_DAYS)
    /** 확인 기한. 조치를 완료해야 정해진다. */
    val checkDueDate: LocalDate? get() = actionDoneAt?.let { checkDue ?: it.toLocalDate().plusDays(CHECK_LIMIT_DAYS) }
    /** 지금 해야 할 단계의 기한. 확인까지 끝났으면 없다. */
    val due: LocalDate? get() = when (stage) {
        IssueStage.PROBLEM -> actionDueDate
        IssueStage.ACTION -> checkDueDate
        IssueStage.CLOSED -> null
    }
    val canceled get() = canceledAt != null
    val code get() = Kind.ISSUE.code(id)
    val stage get() = when {
        checkDoneAt != null -> IssueStage.CLOSED
        actionDoneAt != null -> IssueStage.ACTION
        else -> IssueStage.PROBLEM
    }
}

data class LogEntry(
    val id: Long, val text: String, val date: LocalDate, val createdAt: Long,
    val jobId: Long?, val issueId: Long?, val canceledAt: Long? = null,
    /** 기한이 있으면 To do, 없으면 로그다. To do 만 업무로 센다. */
    val due: LocalDate? = null, val doneAt: Long? = null,
) {
    val todo get() = due != null
    val label get() = if (todo) "To do" else Kind.LOG.label
    val done get() = doneAt != null
    val canceled get() = canceledAt != null
    val code get() = Kind.LOG.code(id)
    val linked get() = jobId != null || issueId != null
}

/** 오늘 하기로 직접 고른 업무. 해제한 것은 읽지 않는다. */
data class Target(val kind: Kind, val refId: Long, val day: LocalDate, val createdAt: Long)

data class Event(
    val id: Long, val at: Long, val appVersion: String, val kind: String, val entityId: Long,
    val action: String, val field: String?, val oldValue: String?, val newValue: String?, val reason: String?,
) {
    val code: String get() = Kind.entries.firstOrNull { it.name == kind }
        ?.let { if (it == Kind.SYSTEM) it.label else it.code(entityId) } ?: "$kind-$entityId"
}

fun Long.toLocalDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

/** 화면은 항상 이 한 덩어리의 상태만 보고 그린다. */
data class Snapshot(
    val projects: List<Project> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val jobs: List<Job> = emptyList(),
    val links: List<JobLink> = emptyList(),
    val issues: List<Issue> = emptyList(),
    val logs: List<LogEntry> = emptyList(),
    val targets: List<Target> = emptyList(),
) {
    private val lastTarget = targets.groupBy { it.kind to it.refId }.mapValues { (_, l) -> l.maxBy { it.createdAt } }
    fun lastTarget(kind: Kind, id: Long): Target? = lastTarget[kind to id]
    private val projectById = projects.associateBy { it.id }
    private val goalById = goals.associateBy { it.id }
    private val jobById = jobs.associateBy { it.id }
    private val issueById = issues.associateBy { it.id }

    val activeProjects = projects.filter { !it.ended }
    /** 마쳤거나 삭제한 과제. 최근 것부터. */
    val pastProjects = projects.filter { it.ended }.sortedByDescending { it.deletedAt ?: it.closedAt }

    fun project(id: Long?) = projectById[id]
    fun goal(id: Long?) = goalById[id]
    fun job(id: Long?) = jobById[id]
    fun issue(id: Long?) = issueById[id]
    fun log(id: Long?) = logs.firstOrNull { it.id == id }

    // 아래 목록은 모두 취소한 항목을 뺀다. links 는 취소를 되돌릴 때 순환이 생기지 않도록 거르지 않는다.
    fun goalsOf(projectId: Long) = goals.filter { it.projectId == projectId && !it.canceled }
    fun jobsOf(projectId: Long) = jobs.filter { it.projectId == projectId && !it.canceled }
    fun issuesOfJob(jobId: Long) = issues.filter { it.jobId == jobId && !it.canceled }
    fun issuesOf(projectId: Long) = issues.filter { i -> !i.canceled && job(i.jobId)?.let { it.projectId == projectId && !it.canceled } == true }
    fun predsOf(jobId: Long) = links.filter { it.succ == jobId }.mapNotNull { job(it.pred) }.filter { !it.canceled }
    fun succsOf(jobId: Long) = links.filter { it.pred == jobId }.mapNotNull { job(it.succ) }.filter { !it.canceled }

    // ---------- 계층 ----------
    private val childrenByParent = jobs.filter { it.parentId != null && !it.canceled }.groupBy { it.parentId!! }
    fun childrenOf(jobId: Long): List<Job> = childrenByParent[jobId].orEmpty()
    /** 하위가 있는 Job. 직접 완료하거나 기한을 바꿀 수 없다. */
    fun isGroup(jobId: Long) = jobId in childrenByParent
    /** 가장 위부터 바로 위까지. */
    fun ancestorsOf(job: Job): List<Job> = generateSequence(job(job.parentId)) { job(it.parentId) }.toList().asReversed()
    /** 자신을 뺀 모든 하위. */
    fun descendantsOf(jobId: Long): List<Job> = childrenOf(jobId).flatMap { listOf(it) + descendantsOf(it.id) }
    /** 흐름도 한 장에 그리는 것. [parentId] 가 없으면 목표 바로 아래. */
    fun levelOf(goalId: Long, parentId: Long?): List<Job> = jobs.filter { it.goalId == goalId && it.parentId == parentId && !it.canceled }
    /** 시작하려면 끝나야 하는 Job. 상위가 기다리면 하위도 기다린다. */
    fun waitsFor(job: Job): List<Job> = (ancestorsOf(job) + job).flatMap { predsOf(it.id) }.distinct()

    fun canceledGoalsOf(projectId: Long) = goals.filter { it.projectId == projectId && it.canceled }

    // 목표 화면은 고른 목표의 것만 보여준다.
    fun jobsOfGoal(goalId: Long) = jobs.filter { it.goalId == goalId && !it.canceled }
    fun issuesOfGoal(goalId: Long) = jobsOfGoal(goalId).flatMap { issuesOfJob(it.id) }
    /** 상위와 함께 취소한 하위는 상위만 보여준다. */
    fun canceledJobsOfGoal(goalId: Long) = jobs.filter { it.goalId == goalId && it.canceled && job(it.parentId)?.canceled != true }
    fun canceledIssuesOfGoal(goalId: Long) = issues.filter { it.canceled && job(it.jobId)?.goalId == goalId }
    fun canceledLogsOfGoal(goalId: Long) = logs.filter { it.canceled && job(it.jobId ?: issue(it.issueId)?.jobId)?.goalId == goalId }
    /** 어느 과제에도 속하지 않은 취소한 로그. */
    val canceledFreeLogs get() = logs.filter { it.canceled && !it.linked }

    fun projectOf(issue: Issue): Project? = project(job(issue.jobId)?.projectId)
    fun projectOf(log: LogEntry): Project? = project(
        job(log.jobId)?.projectId ?: issue(log.issueId)?.let { job(it.jobId)?.projectId }
    )
    fun logsOf(projectId: Long) = logs.filter { !it.canceled && projectOf(it)?.id == projectId }
    fun isReadOnly(projectId: Long?) = project(projectId)?.ended == true

    /** 자신이나 상위 항목이 취소됐거나 과제가 끝나서 조회만 할 수 있는가. */
    fun locked(job: Job): Boolean = job.canceled || isReadOnly(job.projectId)
    fun locked(issue: Issue): Boolean = issue.canceled || job(issue.jobId)?.let { locked(it) } == true
    fun locked(log: LogEntry): Boolean =
        log.canceled || job(log.jobId)?.let { locked(it) } == true || issue(log.issueId)?.let { locked(it) } == true

    val activeIssues get() = issues.filter { !locked(it) }
    /** 마친 과제의 로그는 날짜별 업무 기록이므로 남기고, 삭제한 과제의 로그만 뺀다. 미연결 로그는 포함한다. */
    val activeLogs get() = logs.filter { !it.canceled && projectOf(it)?.deletedAt == null }
}
