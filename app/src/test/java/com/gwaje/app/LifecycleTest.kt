package com.gwaje.app

import com.gwaje.app.data.Db
import com.gwaje.app.data.Repo
import com.gwaje.app.domain.CloseKind
import com.gwaje.app.domain.Kind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/** 과제 마치기, 등록 취소, 완료 되돌리기의 저장 규칙. 시험마다 새 데이터베이스를 쓴다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LifecycleTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var h: Db
    private lateinit var r: Repo
    private var t = 1_790_000_000_000L
    private val d = LocalDate.of(2026, 12, 24)
    private var p = 0L; private var g = 0L; private var a = 0L; private var b = 0L

    /** 과제 하나, 목표 하나, a → b 두 Job. */
    @Before fun setUp() {
        h = Db(RuntimeEnvironment.getApplication(), temp.root)
        r = Repo({ h.writableDatabase }, temp.root, "test") { t++ }
        p = r.createProject("과제", "목적", d, listOf("목표"))
        g = r.snapshot().goalsOf(p).single().id
        a = r.createJob(g, "A", d, emptyList()); b = r.createJob(g, "B", d, listOf(a))
    }

    @After fun tearDown() = h.close()

    /** 거부될 뿐 아니라 데이터와 이력도 그대로여야 한다. */
    private fun rejects(part: String, f: () -> Unit) {
        val s = r.snapshot(); val e = r.events().size
        val m = try { f(); null } catch (x: Exception) { x.message }
        assertTrue("기대: $part, 실제: $m", m?.contains(part) == true)
        assertEquals(s, r.snapshot()); assertEquals(e, r.events().size)
    }

    private fun complete(job: Long) = r.addLog("끝", d, job, null, true)

    @Test fun closeDone() {
        complete(a); complete(b)
        assertEquals(CloseKind.DONE, r.closeProject(p, ""))
        assertEquals(CloseKind.DONE, r.snapshot().project(p)!!.closedAs)
        assertEquals("완료", r.events().first().let { assertEquals("P-001", it.code); it.action })
    }

    @Test fun closeStoppedNeedsReason() {
        complete(a)
        rejects("중단 사유") { r.closeProject(p, " ") }
        assertEquals(CloseKind.STOPPED, r.closeProject(p, "예산 축소"))
        r.events().first().let { assertEquals("중단", it.action); assertEquals("예산 축소", it.reason) }
    }

    @Test fun closedIsReadOnlyUntilReopened() {
        complete(a); r.closeProject(p, "보류")
        rejects("마친 과제") { r.createJob(g, "x", d, emptyList()) }
        rejects("마친 과제") { r.addLog("x", d, b, null, false) }
        rejects("마친 과제") { r.deleteProject(p, "") }
        rejects("마친 과제") { r.closeProject(p, "x") }
        rejects("마친 과제") { r.undoComplete(a, "x") }
        rejects("마친 과제") { r.cancel(Kind.JOB, b, "x") }
        r.reopenProject(p, "재개")
        r.snapshot().project(p)!!.let { assertNull(it.closedAt); assertNull(it.closedAs) }
        r.events().first().let { assertEquals("다시 진행", it.action); assertEquals("중단", it.oldValue); assertEquals("재개", it.reason) }
        r.addLog("이어서", d, b, null, false)
        rejects("마친 과제가 아닙니다") { r.reopenProject(p, "x") }
    }

    @Test fun deletedCannotBeReopened() {
        r.deleteProject(p, "")
        rejects("삭제된 과제") { r.reopenProject(p, "x") }
    }

    @Test fun deleteOnlyWithoutRecords() {
        r.addLog("기록", d, a, null, false)
        rejects("과제 마치기") { r.deleteProject(p, "") }
        val p2 = r.createProject("잘못", "목적", d, listOf("x"))
        r.createJob(r.snapshot().goalsOf(p2).single().id, "y", d, emptyList())
        r.deleteProject(p2, "")
        assertTrue(r.snapshot().project(p2)!!.deletedAt != null)
    }

    @Test fun cancelJobRules() {
        val i = r.createIssue(b, "문제")
        r.cancel(Kind.JOB, b, "중복")
        r.events().first().let { assertEquals("등록 취소", it.action); assertEquals("J-002", it.code); assertEquals("중복", it.reason) }
        assertTrue(r.snapshot().activeIssues.isEmpty())
        rejects("취소한 항목") { r.changeDue(b, d.plusDays(1), "x") }
        rejects("취소한 항목") { r.link(b, a) }
        rejects("취소한 항목") { r.unlink(a, b) }
        rejects("취소한 항목") { r.createIssue(b, "x") }
        rejects("취소한 항목") { r.addLog("x", d, b, null, true) }
        rejects("취소한 항목") { r.addLog("x", d, null, i, false) }
        rejects("취소한 항목") { r.saveAction(i, "x", false) }
        rejects("취소한 항목") { r.cancel(Kind.JOB, b, "x") }
        rejects("취소한 항목") { r.createJob(g, "C", d, listOf(b)) }
        r.uncancel(Kind.JOB, b, "필요함")
        assertEquals("취소 되돌리기", r.events().first().action)
        assertEquals(listOf(i), r.snapshot().activeIssues.map { it.id })
        assertEquals(listOf(a), r.snapshot().predsOf(b).map { it.id })
        rejects("취소한 항목이 아닙니다") { r.uncancel(Kind.JOB, b, "x") }
        complete(a)
        rejects("완료를 먼저") { r.cancel(Kind.JOB, a, "x") }
    }

    @Test fun cancelGoalRules() {
        rejects("Job을 먼저 취소") { r.cancel(Kind.GOAL, g, "x") }
        r.cancel(Kind.JOB, a, "x"); r.cancel(Kind.JOB, b, "x"); r.cancel(Kind.GOAL, g, "오타")
        assertTrue(r.snapshot().goalsOf(p).isEmpty())
        rejects("취소한 항목") { r.createJob(g, "x", d, emptyList()) }
        rejects("달성목표의 취소를 먼저") { r.uncancel(Kind.JOB, a, "x") }
        r.uncancel(Kind.GOAL, g, "x"); r.uncancel(Kind.JOB, a, "x")
        assertEquals(listOf(a), r.snapshot().jobsOf(p).map { it.id })
    }

    @Test fun cancelIssueAndLog() {
        val i = r.createIssue(a, "문제")
        val onIssue = r.addLog("이슈 로그", d, null, i, false)
        r.cancel(Kind.ISSUE, i, "오해")
        rejects("취소한 항목") { r.saveAction(i, "x", false) }
        rejects("취소한 항목") { r.addLog("x", d, null, i, false) }
        rejects("취소한 항목") { r.cancel(Kind.LOG, onIssue, "x") }
        val free = r.addLog("혼자", d, null, null, false)
        r.cancel(Kind.LOG, free, "오타")
        assertFalse(r.snapshot().activeLogs.any { it.id == free })
        rejects("취소한 항목") { r.linkLog(free, a, null) }
        r.uncancel(Kind.LOG, free, "x"); r.linkLog(free, a, null)
        val done = complete(a)
        rejects("완료를 먼저") { r.cancel(Kind.LOG, done, "x") }
    }

    @Test fun cycleThroughCanceledJob() {
        val c = r.createJob(g, "C", d, listOf(b))
        r.cancel(Kind.JOB, b, "x")
        rejects("순환") { r.link(c, a) }
    }

    @Test fun undoCompleteKeepsHistory() {
        val l = complete(a); complete(b)
        r.undoComplete(a, "잘못 누름")
        r.snapshot().job(a)!!.let { assertNull(it.completedAt); assertNull(it.completedLogId) }
        assertEquals("끝", r.snapshot().log(l)!!.text)
        assertTrue("이후 Job의 완료는 그대로", r.snapshot().job(b)!!.done)
        r.events().first().let {
            assertEquals("완료 되돌리기", it.action); assertEquals("잘못 누름", it.reason)
            assertTrue(it.oldValue, it.oldValue!!.startsWith("L-001") && it.oldValue!!.contains("2026-"))
        }
        assertTrue(r.events().any { it.action == "완료" && it.entityId == a })
        rejects("완료된 Job이 아닙니다") { r.undoComplete(a, "x") }
        r.cancel(Kind.LOG, l, "이제 취소 가능")
        val again = complete(a)
        assertEquals(again, r.snapshot().job(a)!!.completedLogId)
    }

    @Test fun reasonsRequired() {
        complete(a)
        rejects("되돌리는 사유") { r.undoComplete(a, " ") }
        rejects("취소 사유") { r.cancel(Kind.JOB, b, "") }
        r.cancel(Kind.JOB, b, "x")
        rejects("되돌리는 사유") { r.uncancel(Kind.JOB, b, " ") }
        r.closeProject(p, "")
        rejects("다시 진행 사유") { r.reopenProject(p, "") }
    }

    @Test fun newStateSurvivesBackup() {
        complete(a); r.cancel(Kind.JOB, b, "x"); r.closeProject(p, "")
        val s = r.snapshot(); val json = r.exportJson()
        r.reopenProject(p, "x"); r.restore(json)
        assertEquals(s, r.snapshot())
    }
}
