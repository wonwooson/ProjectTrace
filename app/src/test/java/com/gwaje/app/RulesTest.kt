package com.gwaje.app

import com.gwaje.app.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RulesTest {
    private val today: LocalDate = LocalDate.of(2026, 12, 24)
    private fun ms(d: LocalDate) = d.atTime(23, 50).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun job(id: Long, due: LocalDate, done: LocalDate? = null) =
        Job(id, 1, 1, "job$id", due, ms(today.minusDays(30)), done?.let { ms(it) }, null)
    private fun issue(created: Long, action: Long? = null, check: Long? = null) = Issue(
        1, 1, "p", ms(today.minusDays(created)), "", action?.let { ms(today.minusDays(it)) }, "", check?.let { ms(today.minusDays(it)) })
    private fun snap(jobs: List<Job>, links: List<JobLink> = emptyList()) = Snapshot(
        projects = listOf(Project(1, "a", "b", today.minusDays(40), 0, null)), jobs = jobs, links = links)

    @Test fun actionWarningStartsAfterSevenDays() {
        assertNull(Rules.warning(issue(7), today))
        assertEquals(WarningType.ACTION, Rules.warning(issue(8), today)!!.type)
    }

    @Test fun checkWarningStartsFiveDaysAfterAction() {
        assertNull(Rules.warning(issue(30, 5), today))
        assertEquals(6L, Rules.warning(issue(30, 6), today)!!.days)
        assertNull(Rules.warning(issue(30, 20, 1), today))
    }

    @Test fun statusDependsOnPredecessorAndDueDate() {
        val a = job(1, today); val b = job(2, today.plusDays(3)); val c = job(3, today.plusDays(3)); val d = job(4, today.minusDays(1))
        val s = snap(listOf(a, b, c, d), listOf(JobLink(1, 2), JobLink(1, 4)))
        assertEquals(JobStatus.ACTIVE, Rules.status(s, a, today))
        assertEquals(JobStatus.WAITING, Rules.status(s, b, today))
        assertEquals("관계가 없으면 병행", JobStatus.ACTIVE, Rules.status(s, c, today))
        assertEquals(JobStatus.LATE, Rules.status(s, d, today))
    }

    @Test fun briefCountsJobsAndIssues() {
        val base = snap(listOf(job(1, today.minusDays(1)), job(2, today), job(3, today.plusDays(7)), job(4, today.plusDays(8)), job(5, today.minusDays(3), today)))
        val b = Rules.brief(base.copy(issues = listOf(issue(3), issue(8).copy(id = 2), issue(30, 20, 1).copy(id = 3))), 1, today)
        assertEquals("끝낸 Job 은 지연이 아니다", 1, b.progress.late)
        assertEquals("오늘부터 7일째까지", 2, b.weekDue)
        assertEquals("닫힌 이슈는 뺀다", 2, b.openIssues)
        assertEquals(1, b.lateIssues)
    }

    @Test fun urgentProjectsComeFirst() {
        fun p(id: Long) = Project(id, "p$id", "", today, 0, null)
        fun j(id: Long, project: Long, days: Long, done: Boolean = false) = job(id, today.plusDays(days), if (done) today else null).copy(projectId = project)
        val s = Snapshot(projects = (1L..5L).map { p(it) }, jobs = listOf(j(1, 2, 20), j(2, 3, 5), j(3, 4, -1), j(4, 5, 1, done = true)))
        assertEquals("지연, 가까운 기한, 남은 Job 없음 순서", listOf(4L, 3L, 2L, 1L, 5L), Rules.byUrgency(s, s.projects, today).map { it.id })
    }

    @Test fun flowSeparatesUnlinkedJobs() {
        val jobs = listOf(job(1, today), job(2, today), job(3, today))
        val (linked, free) = Rules.splitLinked(jobs, listOf(JobLink(1, 3), JobLink(2, 99)))
        assertEquals(listOf(1L, 3L), linked.map { it.id })
        assertEquals("다른 과제나 취소한 Job 과의 연결은 세지 않는다", listOf(2L), free.map { it.id })
    }

    @Test fun cycleIsDetected() {
        val links = listOf(JobLink(1, 2), JobLink(2, 3))
        assertTrue(Rules.wouldCycle(links, 3, 1))
        assertTrue(Rules.wouldCycle(links, 1, 1))
        assertFalse(Rules.wouldCycle(links, 1, 3))
    }

    @Test fun longLinksPassBelowMiddleSteps() {
        // 1 → (2, 3) → 4, 그리고 단계를 건너뛰는 1 → 4
        val layers = Rules.layers((1L..4L).map { job(it, today) }, listOf(JobLink(1, 2), JobLink(1, 3), JobLink(2, 4), JobLink(3, 4), JobLink(1, 4)))
        val links = listOf(JobLink(1, 2), JobLink(3, 4), JobLink(1, 4))
        assertEquals("중간 단계에 카드가 2개이므로 그 아래로", mapOf(JobLink(1, 4) to 2), Rules.detours(layers, links))
    }

    @Test fun layersPutParallelJobsTogether() {
        val jobs = (1L..4L).map { job(it, today) }
        val l = Rules.layers(jobs, listOf(JobLink(1, 2), JobLink(1, 3), JobLink(2, 4), JobLink(3, 4)))
        assertEquals(listOf(listOf(1L), listOf(2L, 3L), listOf(4L)), l.map { x -> x.map { it.id } })
    }

    @Test fun progressComparesPlanAndActual() {
        val p = Rules.progress(snap(emptyList()), listOf(job(1, today.minusDays(5), today.minusDays(5)), job(2, today.minusDays(1)), job(3, today.plusDays(9)), job(4, today.plusDays(9))), today)
        assertEquals(25, p.percent); assertEquals(1, p.late)
        assertEquals(0, Rules.progress(snap(emptyList()), emptyList(), today).percent)
    }

    @Test fun ganttStartsAfterPredecessorAndMarksConflict() {
        val s = snap(listOf(job(1, today.plusDays(5)), job(2, today.plusDays(2)), job(3, today.plusDays(9))), listOf(JobLink(1, 2), JobLink(1, 3)))
        val bars = Rules.gantt(s, s.jobsOf(1), today).associateBy { it.job.id }
        assertEquals(today.plusDays(6), bars.getValue(3).start)
        assertTrue(bars.getValue(2).conflict)
        assertFalse(bars.getValue(2).start.isAfter(bars.getValue(2).end))
        assertNotNull(bars[1])
    }

    private val gone = 1L
    private fun log(id: Long, job: Long?, canceled: Boolean = false) =
        LogEntry(id, "log$id", today, 0, job, null, if (canceled) gone else null)

    @Test fun openJobsComeByUrgencyAndDoneJobsAreSeparate() {
        val s = snap(
            listOf(
                job(1, today, today.minusDays(4)), job(2, today.plusDays(5)), job(3, today.plusDays(1)),
                job(4, today.minusDays(2)), job(5, today.plusDays(2)), job(6, today, today.minusDays(1)),
            ),
            listOf(JobLink(2, 3)),
        )
        val (open, done) = Rules.workOrder(s, s.jobsOf(1), today)
        assertEquals("지연, 진행(기한순), 대기 순서", listOf(4L, 5L, 2L, 3L), open.map { it.id })
        assertEquals("최근에 끝낸 것부터", listOf(6L, 1L), done.map { it.id })
    }

    @Test fun warningCountsDaysPastDue() {
        assertEquals("기한 7일을 3일 넘김", 3L, Rules.warning(issue(10), today)!!.late)
    }

    @Test fun canceledJobLeavesProgress() {
        val s = snap(listOf(job(1, today, today), job(2, today.minusDays(3)).copy(canceledAt = gone)))
        val p = Rules.progress(s, s.jobsOf(1), today)
        assertEquals(1, p.total); assertEquals(100, p.percent)
        assertEquals(listOf(2L), s.canceledJobsOfGoal(1).map { it.id })
    }

    @Test fun canceledPredDoesNotBlock() {
        val s = snap(listOf(job(1, today).copy(canceledAt = gone), job(2, today)), listOf(JobLink(1, 2)))
        assertEquals(JobStatus.ACTIVE, Rules.status(s, s.job(2)!!, today))
        assertTrue(s.predsOf(2).isEmpty()); assertTrue(s.succsOf(2).isEmpty())
        assertEquals("순환 검사를 위해 연결은 남긴다", 1, s.links.size)
    }

    @Test fun noWarningWhenCanceledOrClosed() {
        val base = snap(listOf(job(1, today))).copy(issues = listOf(issue(10)))
        assertEquals(1, Rules.warnings(base, today).size)
        assertEquals(0, Rules.warnings(base.copy(issues = listOf(issue(10).copy(canceledAt = gone))), today).size)
        assertEquals(0, Rules.warnings(base.copy(jobs = listOf(job(1, today).copy(canceledAt = gone))), today).size)
        assertEquals(0, Rules.warnings(base.copy(projects = listOf(base.projects[0].copy(closedAt = gone, closedAs = CloseKind.STOPPED))), today).size)
    }

    @Test fun closeKindFollowsWhatIsLeft() {
        val done = job(1, today, today); val open = job(2, today)
        fun kind(s: Snapshot) = Rules.closeCheck(s, 1).kind
        assertEquals(CloseKind.DONE, kind(snap(listOf(done))))
        assertEquals(CloseKind.STOPPED, kind(snap(listOf(done, open))))
        assertEquals(CloseKind.STOPPED, kind(snap(listOf(done)).copy(issues = listOf(issue(1)))))
        assertEquals("닫힌 이슈는 남은 일이 아니다", CloseKind.DONE, kind(snap(listOf(done)).copy(issues = listOf(issue(9, 5, 1)))))
        assertEquals(CloseKind.DONE, kind(snap(listOf(done, open.copy(canceledAt = gone)))))
        assertEquals("전부 취소한 과제는 완료가 아니다", CloseKind.STOPPED, kind(snap(listOf(open.copy(canceledAt = gone)))))
    }

    @Test fun projectWithoutRecordsCanBeDeleted() {
        val s = snap(listOf(job(1, today)))
        assertTrue(Rules.canDelete(s, 1))
        assertFalse(Rules.canDelete(s.copy(logs = listOf(log(1, 1))), 1))
        assertTrue(Rules.canDelete(s.copy(logs = listOf(log(1, 1, canceled = true))), 1))
        assertFalse(Rules.canDelete(snap(listOf(job(1, today, today))), 1))
    }

    @Test fun closedProjectLogsStayInLogTab() {
        val s = snap(listOf(job(1, today))).copy(logs = listOf(log(1, 1), log(2, null), log(3, null, canceled = true)))
        val closed = s.copy(projects = listOf(s.projects[0].copy(closedAt = gone, closedAs = CloseKind.DONE)))
        val deleted = s.copy(projects = listOf(s.projects[0].copy(deletedAt = gone)))
        assertEquals(listOf(1L, 2L), closed.activeLogs.map { it.id })
        assertEquals(listOf(2L), deleted.activeLogs.map { it.id })
        assertEquals(listOf(3L), s.canceledFreeLogs.map { it.id })
        assertTrue(closed.activeProjects.isEmpty()); assertEquals(1, closed.pastProjects.size)
    }

    @Test fun lockFollowsParents() {
        val s = snap(listOf(job(1, today).copy(canceledAt = gone), job(2, today))).copy(issues = listOf(issue(1)), logs = listOf(log(1, 1), log(2, 2), log(3, null)))
        assertTrue(s.locked(s.job(1)!!)); assertTrue(s.locked(s.issue(1)!!)); assertTrue(s.locked(s.log(1)!!))
        assertFalse(s.locked(s.job(2)!!)); assertFalse(s.locked(s.log(2)!!)); assertFalse(s.locked(s.log(3)!!))
        val closed = s.copy(projects = listOf(s.projects[0].copy(closedAt = gone, closedAs = CloseKind.DONE)))
        assertTrue(closed.locked(closed.job(2)!!)); assertTrue(closed.isReadOnly(1))
    }

    private fun twoGoals(): Snapshot {
        // 목표 1: Job 1, 2(취소 3), 목표 2: Job 4, 5. 다른 목표로 이어지는 4 → 2, 5 → 2
        val jobs = listOf(job(1, today), job(2, today.plusDays(3)), job(3, today).copy(canceledAt = gone), job(4, today.minusDays(1)).copy(goalId = 2), job(5, today, today).copy(goalId = 2))
        return snap(jobs, listOf(JobLink(1, 2), JobLink(4, 2), JobLink(5, 2))).copy(
            goals = listOf(Goal(1, 1, "g1", 0), Goal(2, 1, "g2", 0)),
            issues = listOf(issue(8), issue(8).copy(id = 2, jobId = 4), issue(1).copy(id = 3, canceledAt = gone), issue(1).copy(id = 4, jobId = 5, canceledAt = gone)),
            logs = listOf(log(1, 1, canceled = true), log(2, 4, canceled = true), log(3, null, canceled = true).copy(issueId = 1)),
        )
    }

    @Test fun goalScopeLeavesOutOtherGoals() {
        val s = twoGoals()
        assertEquals(listOf(1L, 2L), s.jobsOfGoal(1).map { it.id })
        assertEquals(listOf(4L, 5L), s.jobsOfGoal(2).map { it.id })
        assertEquals(listOf(3L), s.canceledJobsOfGoal(1).map { it.id })
        assertEquals(listOf(1L), s.issuesOfGoal(1).map { it.id })
        assertEquals(listOf(3L), s.canceledIssuesOfGoal(1).map { it.id })
        assertEquals("이슈에 연결한 로그도 포함", listOf(1L, 3L), s.canceledLogsOfGoal(1).map { it.id })
    }

    @Test fun briefOfGoalCountsOnlyItsJobs() {
        val s = twoGoals()
        val b = Rules.brief(s, s.jobsOfGoal(1), today)
        assertEquals(2, b.progress.total); assertEquals(0, b.progress.late)
        assertEquals(2, b.weekDue); assertEquals(1, b.openIssues); assertEquals(1, b.lateIssues)
        assertEquals("과제 전체는 두 목표를 합한 값", 2, Rules.brief(s, 1, today).openIssues)
    }

    @Test fun waitingForOtherGoalIsCounted() {
        val s = twoGoals()
        assertEquals("끝난 Job 은 기다리지 않는다", 1, Rules.outsideWait(s, s.job(2)!!))
        assertEquals("같은 목표의 이전 Job 은 세지 않는다", 0, Rules.outsideWait(s, s.job(1)!!))
        val done = s.copy(jobs = s.jobs.map { if (it.id == 2L) it.copy(completedAt = gone) else it })
        assertEquals("끝낸 Job 에는 표시하지 않는다", 0, Rules.outsideWait(done, done.job(2)!!))
    }

    @Test fun ganttOfGoalStillFollowsOutsidePredecessor() {
        val s = snap(listOf(job(1, today.plusDays(2)).copy(goalId = 2), job(2, today.plusDays(9))), listOf(JobLink(1, 2)))
        val bar = Rules.gantt(s, s.jobsOfGoal(1), today).single()
        assertEquals(2L, bar.job.id); assertEquals(today.plusDays(3), bar.start)
    }

    @Test fun tappingInFlowLinksOrUnlinks() {
        val links = listOf(JobLink(1, 2), JobLink(2, 3))
        assertEquals(LinkTap.SELF, Rules.linkTap(links, 1, 1))
        assertEquals(LinkTap.UNLINK, Rules.linkTap(links, 1, 2))
        assertEquals("건너뛰는 연결은 할 수 있다", LinkTap.LINK, Rules.linkTap(links, 1, 3))
        assertEquals("거꾸로 이으면 순환이다", LinkTap.BLOCKED, Rules.linkTap(links, 3, 1))
    }

    @Test fun logWithDueIsTodo() {
        assertFalse(log(1, null).todo); assertEquals("로그", log(1, null).label)
        assertTrue(log(1, null).copy(due = today).todo); assertEquals("To do", log(1, null).copy(due = today).label)
    }
}
