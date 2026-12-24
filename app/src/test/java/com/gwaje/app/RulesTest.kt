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

    @Test fun cycleIsDetected() {
        val links = listOf(JobLink(1, 2), JobLink(2, 3))
        assertTrue(Rules.wouldCycle(links, 3, 1))
        assertTrue(Rules.wouldCycle(links, 1, 1))
        assertFalse(Rules.wouldCycle(links, 1, 3))
    }

    @Test fun layersPutParallelJobsTogether() {
        val jobs = (1L..4L).map { job(it, today) }
        val l = Rules.layers(jobs, listOf(JobLink(1, 2), JobLink(1, 3), JobLink(2, 4), JobLink(3, 4)))
        assertEquals(listOf(listOf(1L), listOf(2L, 3L), listOf(4L)), l.map { x -> x.map { it.id } })
    }

    @Test fun progressComparesPlanAndActual() {
        val p = Rules.progress(snap(emptyList()), listOf(job(1, today.minusDays(5), today.minusDays(5)), job(2, today.minusDays(1)), job(3, today.plusDays(9)), job(4, today.plusDays(9))), today)
        assertEquals(25, p.percent); assertEquals(50, p.plannedPercent); assertEquals(1, p.late)
        assertEquals(0, Rules.progress(snap(emptyList()), emptyList(), today).percent)
    }

    @Test fun ganttStartsAfterPredecessorAndMarksConflict() {
        val s = snap(listOf(job(1, today.plusDays(5)), job(2, today.plusDays(2)), job(3, today.plusDays(9))), listOf(JobLink(1, 2), JobLink(1, 3)))
        val bars = Rules.gantt(s, 1, today).associateBy { it.job.id }
        assertEquals(today.plusDays(6), bars.getValue(3).start)
        assertTrue(bars.getValue(2).conflict)
        assertFalse(bars.getValue(2).start.isAfter(bars.getValue(2).end))
        assertNotNull(bars[1])
    }
}
