package com.gwaje.app

import com.gwaje.app.data.Db
import com.gwaje.app.data.Repo
import com.gwaje.app.domain.Bucket
import com.gwaje.app.domain.CloseKind
import com.gwaje.app.domain.Home
import com.gwaje.app.domain.Kind
import com.gwaje.app.domain.Rules
import com.gwaje.app.domain.toLocalDate
import org.junit.After
import org.junit.Assert.assertEquals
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

/** 홈의 오늘의 할 일, 마감 임박, 오늘 목표 진행률과 그 저장 규칙. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HomeTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var h: Db
    private lateinit var r: Repo
    private var t = 1_790_000_000_000L
    private val today: LocalDate get() = t.toLocalDate()
    private var p = 0L; private var g = 0L

    @Before fun setUp() {
        h = Db(RuntimeEnvironment.getApplication(), temp.root)
        r = Repo({ h.writableDatabase }, temp.root, "test") { t++ }
        p = r.createProject("과제", "목적", today, listOf("목표"))
        g = r.snapshot().goalsOf(p).single().id
    }

    @After fun tearDown() = h.close()

    private fun home(): Home = Rules.home(r.snapshot(), today)
    private fun Home.codes(b: Bucket) = open(b).map { it.code }
    private fun Home.score() = "${goals.count { it.done }}/${goals.size}"
    private fun job(days: Long) = r.createJob(g, "일", today.plusDays(days), emptyList())
    private fun finish(job: Long) = r.addLog("끝", today, job, null, true)
    private fun nextDay() { t += 86_400_000 }

    private fun rejects(part: String, f: () -> Unit) {
        val s = r.snapshot(); val e = r.events().size
        val m = try { f(); null } catch (x: Exception) { x.message }
        assertTrue("기대: $part, 실제: $m", m?.contains(part) == true)
        assertEquals(s, r.snapshot()); assertEquals(e, r.events().size)
    }

    @Test fun eachTaskIsInOneBucket() {
        listOf(-1L, 0, 1, 7, 8, 30, 31).forEach { job(it) }
        val x = home()
        assertEquals(listOf("J-001"), x.codes(Bucket.LATE))
        assertEquals(listOf("J-002"), x.codes(Bucket.TODAY))
        assertEquals(listOf("J-003", "J-004"), x.codes(Bucket.WEEK))
        assertEquals(listOf("J-005", "J-006"), x.codes(Bucket.MONTH))
    }

    @Test fun dueTodayIsGoalWithoutChoosing() {
        val a = job(0); job(0); val later = job(5)
        assertEquals("0/2", home().score())
        finish(a); finish(later)
        assertEquals("목표가 아닌 일을 끝낸 것은 세지 않는다", "1/2", home().score())
        assertEquals(listOf("J-002"), home().codes(Bucket.TODAY))
    }

    @Test fun chosenGoalCountsAndCanBeRemoved() {
        val a = job(10); val late = job(-3)
        r.setTarget(Kind.JOB, a); r.setTarget(Kind.JOB, late)
        assertEquals(listOf("J-002", "J-001"), home().codes(Bucket.TODAY))
        assertEquals(emptyList<String>(), home().codes(Bucket.LATE))
        rejects("이미") { r.setTarget(Kind.JOB, a) }
        finish(a)
        assertEquals("1/2", home().score())
        r.clearTarget(Kind.JOB, late)
        assertEquals("1/1", home().score())
        assertEquals(listOf("J-002"), home().codes(Bucket.LATE))
        assertEquals("오늘 목표 해제", r.events().first().action)
        rejects("완료된") { r.setTarget(Kind.JOB, a) }
    }

    @Test fun unfinishedGoalBecomesLateNextDay() {
        val a = job(10); val b = job(20); val c = job(20); val d = job(20)
        listOf(a, b, c, d).forEach { r.setTarget(Kind.JOB, it) }
        nextDay()
        assertEquals("0/0", home().score())
        assertEquals(listOf("J-001", "J-002", "J-003", "J-004"), home().codes(Bucket.LATE))
        assertTrue(home().open(Bucket.LATE).all { it.missed })
        r.setTarget(Kind.JOB, a)
        r.changeDue(b, today.plusDays(3), "조정")
        finish(c)
        assertEquals(listOf("J-001"), home().codes(Bucket.TODAY))
        assertEquals(listOf("J-002"), home().codes(Bucket.WEEK))
        assertEquals(listOf("J-004"), home().codes(Bucket.LATE))
    }

    @Test fun issueStageIsTheTask() {
        val i = r.createIssue(job(40), "문제")
        assertEquals(today.plusDays(7), r.snapshot().issue(i)!!.due)
        rejects("사유") { r.changeIssueDue(i, today.plusDays(20), " ") }
        r.changeIssueDue(i, today.plusDays(20), "부품 대기")
        assertEquals(listOf("I-001"), home().codes(Bucket.MONTH))
        assertNull("바뀐 기한까지는 경고하지 않는다", Rules.warning(r.snapshot().issue(i)!!, today.plusDays(20)))
        assertEquals(21L, Rules.warning(r.snapshot().issue(i)!!, today.plusDays(21))!!.days)

        r.setTarget(Kind.ISSUE, i)
        r.saveAction(i, "조치함", true)
        assertEquals("1/1", home().score())
        assertEquals("확인 단계는 5일 뒤", listOf("I-001"), home().codes(Bucket.WEEK))
        nextDay()
        assertEquals("끝낸 목표는 지연이 아니다", emptyList<String>(), home().codes(Bucket.LATE))
        r.changeIssueDue(i, today, "오늘 확인")
        assertEquals("0/1", home().score())
        r.saveCheck(i, "확인함", true)
        assertEquals("1/1", home().score())
        rejects("완료된") { r.changeIssueDue(i, today.plusDays(1), "x") }
    }

    @Test fun reopeningActionResetsCheckDue() {
        val i = r.createIssue(job(40), "문제")
        r.saveAction(i, "a", true); r.changeIssueDue(i, today.plusDays(25), "x")
        r.saveAction(i, "a", false)
        assertNull(r.snapshot().issue(i)!!.checkDue)
        r.saveAction(i, "a", true)
        assertEquals(today.plusDays(5), r.snapshot().issue(i)!!.due)
    }

    @Test fun onlyLogWithDueIsTask() {
        val note = r.addLog("기록", today, null, null, false)
        val todo = r.addLog("할 일", today, null, null, false, today)
        assertEquals(listOf("L-002"), home().codes(Bucket.TODAY))
        rejects("기한") { r.setTarget(Kind.LOG, note) }
        rejects("기한") { r.completeLog(note) }
        r.completeLog(todo)
        assertEquals("1/1", home().score())
        rejects("이미") { r.completeLog(todo) }
        rejects("완료된") { r.changeLogDue(todo, today.plusDays(1), "x") }
        rejects("완료를 먼저") { r.cancel(Kind.LOG, todo, "x") }
        rejects("사유") { r.undoLog(todo, "") }
        r.undoLog(todo, "실수")
        assertEquals("0/1", home().score())
        rejects("사유") { r.changeLogDue(todo, today.plusDays(3), "") }
        r.changeLogDue(todo, today.plusDays(3), "미룸")
        r.changeLogDue(note, today.plusDays(2), "")
        assertEquals(listOf("L-001", "L-002"), home().codes(Bucket.WEEK))
    }

    @Test fun jobCompletingLogHasNoDue() {
        val a = job(3)
        rejects("기한") { r.addLog("끝", today, a, null, true, today) }
        val l = finish(a)
        rejects("완료 처리한") { r.changeLogDue(l, today, "") }
    }

    @Test fun openLogTaskMakesProjectStopped() {
        val a = job(3); finish(a)
        val l = r.addLog("할 일", today, a, null, false, today.plusDays(1))
        rejects("중단 사유") { r.closeProject(p, "") }
        r.completeLog(l)
        assertEquals(CloseKind.DONE, r.closeProject(p, ""))
    }

    @Test fun lockedItemsAreNotTasks() {
        val a = job(0); val b = job(0); r.createIssue(b, "문제")
        r.addLog("할 일", today, b, null, false, today)
        r.cancel(Kind.JOB, b, "중복")
        assertEquals(listOf("J-001"), home().codes(Bucket.TODAY))
        assertEquals("0/1", home().score())
        rejects("취소") { r.setTarget(Kind.JOB, b) }
        r.closeProject(p, "중단")
        assertEquals("0/0", home().score())
        rejects("마친") { r.setTarget(Kind.JOB, a) }
    }

    @Test fun backupKeepsTargets() {
        r.setTarget(Kind.JOB, job(10)); r.changeIssueDue(r.createIssue(1, "문제"), today, "x"); r.addLog("할 일", today, null, null, false, today)
        val before = r.snapshot()
        r.restore(r.exportJson())
        assertEquals(before, r.snapshot())
        assertEquals("0/3", home().score())
    }
}
