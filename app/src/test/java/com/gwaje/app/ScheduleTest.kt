package com.gwaje.app

import com.gwaje.app.data.Db
import com.gwaje.app.data.Repo
import com.gwaje.app.data.Sample
import com.gwaje.app.domain.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 소요일로 기한을 계산하고 저장하는 규칙. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ScheduleTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var h: Db
    private lateinit var r: Repo
    /** 2026-12-24 는 목요일. */
    private val thu = LocalDate.of(2026, 12, 24)
    private var t = thu.atTime(LocalTime.NOON).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val far = LocalDate.of(2027, 3, 31)
    private var p = 0L; private var g = 0L; private var a = 0L; private var b = 0L; private var c = 0L

    /** a → b → c */
    @Before fun setUp() {
        h = Db(RuntimeEnvironment.getApplication(), temp.root)
        r = Repo({ h.writableDatabase }, temp.root, "test") { t++ }
        p = r.createProject("과제", "목적", thu, listOf("목표", "다른 목표"))
        g = s().goalsOf(p).first().id
        a = r.createJob(g, "A", far, emptyList())
        b = r.createJob(g, "B", far, listOf(a))
        c = r.createJob(g, "C", far, listOf(b))
    }

    @After fun tearDown() = h.close()

    private fun s() = r.snapshot()
    private fun day(m: Int, d: Int) = LocalDate.of(if (m == 12) 2026 else 2027, m, d)
    private fun id(name: String) = s().jobs.last { it.what == name }.id
    private fun due(job: Long) = s().job(job)!!.due
    private fun make(vararg days: Pair<Long, Int?>, start: LocalDate = thu, fixed: Map<Long, Boolean> = emptyMap(), parent: Long? = null) =
        r.schedule(g, parent, start, mapOf(*days), fixed, "일정 만들기")
    private fun plan(job: Long, start: LocalDate = thu) = s().let { x -> Rules.plan(x, x.jobsOfGoal(g), start).single { it.job.id == job } }

    private fun rejects(part: String, f: () -> Unit) {
        val before = s(); val e = r.events().size
        val m = try { f(); null } catch (x: Exception) { x.message }
        assertTrue("기대: $part, 실제: $m", m?.contains(part) == true)
        assertEquals(before, s()); assertEquals(e, r.events().size)
    }

    @Test fun countsOnlyWeekdays() {
        assertEquals("하루짜리는 그날 끝난다", thu, Rules.addWork(thu, 1))
        assertEquals("목, 금, 월", day(12, 28), Rules.addWork(thu, 3))
        assertEquals("토요일은 월요일부터", day(12, 28), Rules.workday(day(12, 26)))
        assertEquals(thu, Rules.workStart(day(12, 28), 3))
        assertEquals("주말이 기한이면 앞의 평일부터 센다", day(12, 25), Rules.workStart(day(12, 27), 1))
    }

    @Test fun chainsInOrder() {
        assertEquals(3, make(a to 2, b to 3, c to 1))
        assertEquals("목, 금", day(12, 25), due(a))
        assertEquals("주말을 건너 월, 화, 수", day(12, 30), due(b))
        assertEquals(day(12, 31), due(c))
        assertEquals(listOf(2, 3, 1), listOf(a, b, c).map { s().job(it)!!.days })
    }

    @Test fun waitsForTheLatestOfParallelJobs() {
        val x = r.createJob(g, "X", far, emptyList(), before = listOf(b))
        make(a to 1, x to 4, b to 1)
        assertEquals(day(12, 29), due(x)); assertEquals(day(12, 30), due(b))
    }

    @Test fun recordsEveryChangedDueWithReason() {
        make(a to 2, b to 3)
        val e = r.events().filter { it.action == "기한 변경" }
        assertEquals(setOf(a, b), e.map { it.entityId }.toSet())
        assertTrue(e.all { it.oldValue == far.toString() && it.reason == "일정 만들기" })
        assertEquals("2026-12-25", e.single { it.entityId == a }.newValue)
        rejects("바뀌는 기한이 없습니다") { make() }
        rejects("변경 사유") { r.schedule(g, null, day(1, 4), emptyMap(), emptyMap(), " ") }
    }

    @Test fun keepsFixedDueAndWarnsWhenImpossible() {
        r.changeDue(b, day(12, 31), "납기")
        make(a to 2, b to 3, c to 1, fixed = mapOf(b to true))
        assertEquals(day(12, 31), due(b)); assertFalse(plan(b).late)
        assertEquals("고정한 납기 다음 날", day(1, 1), due(c))
        make(a to 5)
        assertEquals("납기는 그대로", day(12, 31), due(b))
        assertTrue(plan(b).late); assertEquals(day(1, 4), plan(b).earliest)
        assertEquals("뒤의 Job은 실제로 가능한 날부터", day(1, 5), due(c))
        r.savePlan(emptyMap(), mapOf(b to false))
        assertEquals(1, make()); assertEquals(day(1, 4), due(b))
    }

    @Test fun keepsDueWithoutDays() {
        r.changeDue(b, day(1, 8), "정함")
        make(a to 1, c to 2)
        assertEquals(day(1, 8), due(b)); assertEquals("주말을 건너뛴다", day(1, 12), due(c))
    }

    @Test fun usesRealFinishOfDoneJobs() {
        make(a to 5, b to 1)
        assertEquals(day(12, 31), due(b))
        r.addLog("끝", thu, a, null, true)
        make()
        assertEquals("일찍 끝나면 당겨진다", day(12, 25), due(b))
        assertEquals("끝난 Job의 기한은 그대로", day(12, 30), due(a))
        rejects("완료된 Job") { r.savePlan(mapOf(a to 9), emptyMap()) }
        make(start = day(1, 4))
        assertEquals("시작일보다 앞설 수 없다", day(1, 4), due(b))
    }

    @Test fun schedulesThroughTheHierarchy() {
        r.splitJob(a, listOf("a1", "a2"), true); r.splitJob(b, listOf("b1", "b2"), false)
        make(id("a1") to 1, id("a2") to 1, id("b1") to 1, id("b2") to 3, c to 1)
        assertEquals(day(12, 25), due(a))
        assertEquals("상위가 기다리면 하위도 기다린다", day(12, 28), due(id("b1")))
        assertEquals(day(12, 30), due(b)); assertEquals(day(12, 31), due(c))
        // 한 상위 안에서만 만들면 밖은 지금 기한을 쓰고 바꾸지 않는다.
        make(id("b1") to 5, parent = b)
        assertEquals(day(1, 1), due(b)); assertEquals(day(12, 31), due(c)); assertEquals(day(12, 25), due(a))
        rejects("하위 Job이 있습니다") { r.savePlan(mapOf(a to 2), emptyMap()) }
    }

    @Test fun savesDaysWithoutMovingDues() {
        r.savePlan(mapOf(a to 3), mapOf(c to true))
        assertEquals(3, s().job(a)!!.days); assertTrue(s().job(c)!!.fixed); assertEquals(far, due(a))
        val n = r.events().size
        r.savePlan(mapOf(a to 3), mapOf(c to true))
        assertEquals("그대로면 이력을 남기지 않는다", n, r.events().size)
        r.savePlan(mapOf(a to null), emptyMap())
        assertNull(s().job(a)!!.days)
        assertEquals("3일", r.events().first().oldValue)
        rejects("소요일") { r.savePlan(mapOf(a to 0), emptyMap()) }
        rejects("소요일") { make(a to 1000) }
        r.cancel(Kind.JOB, c, "x"); rejects("취소") { r.savePlan(mapOf(c to 1), emptyMap()) }
    }

    @Test fun lateGoalOfTheDayIsClearedLikeADueChange() {
        r.setTarget(Kind.JOB, a); t += 86_400_000L
        assertTrue(Rules.openTasks(s(), thu.plusDays(1)).single { it.id == a }.missed)
        make(a to 2, start = thu.plusDays(1))
        assertFalse(Rules.openTasks(s(), thu.plusDays(1)).single { it.id == a }.missed)
    }

    @Test fun timelineBarFollowsDays() {
        make(a to 2, b to 3, start = day(12, 28))
        val bars = s().let { x -> Rules.gantt(x, x.jobsOfGoal(g), thu) }.associateBy { it.job.id }
        assertEquals(day(12, 28), bars.getValue(a).start); assertEquals(day(12, 29), bars.getValue(a).end)
        assertEquals(day(12, 30), bars.getValue(b).start); assertEquals(day(1, 1), bars.getValue(b).end)
    }

    @Test fun listsInFlowOrder() {
        r.splitJob(b, listOf("b1", "b2"), true)
        val first = r.createJob(g, "맨 앞", far, emptyList(), before = listOf(a))
        assertEquals(listOf(first, a, b, id("b1"), id("b2"), c), Rules.inOrder(s(), g, null).map { it.id })
        assertEquals(listOf(id("b1"), id("b2")), Rules.inOrder(s(), g, b).map { it.id })
    }

    @Test fun backupKeepsDays() {
        r.savePlan(mapOf(a to 4), mapOf(b to true))
        val before = s(); val json = r.exportJson()
        r.savePlan(mapOf(a to 1), mapOf(b to false)); r.restore(json)
        assertEquals(before, s())
    }

    @Test fun sampleCanBeScheduled() {
        val id = Sample.create(r, thu); val goal = s().goalsOf(id).first().id
        val n = r.schedule(goal, null, thu, emptyMap(), emptyMap(), "예제")
        assertTrue("$n", n > 0)
        val x = s(); val plans = Rules.plan(x, x.jobsOfGoal(goal), thu)
        assertTrue(plans.none { it.moved }); assertTrue(plans.any { it.job.fixed }); assertTrue(plans.any { it.job.days == null })
    }
}
