package com.gwaje.app

import android.database.sqlite.SQLiteDatabase
import com.gwaje.app.data.Backup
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

/** Job 의 계층과 흐름도 편집의 저장 규칙. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HierarchyTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var h: Db
    private lateinit var r: Repo
    private var t = 1_790_000_000_000L
    private val d = LocalDate.of(2026, 12, 24)
    private var p = 0L; private var g = 0L; private var a = 0L; private var b = 0L; private var c = 0L

    /** a → b → c, 그리고 a 의 하위 a1 → a2. */
    @Before fun setUp() {
        h = Db(RuntimeEnvironment.getApplication(), temp.root)
        r = Repo({ h.writableDatabase }, temp.root, "test") { t++ }
        p = r.createProject("과제", "목적", d, listOf("목표", "다른 목표"))
        g = s().goalsOf(p).first().id
        a = r.createJob(g, "A", d.plusDays(5), emptyList())
        b = r.createJob(g, "B", d.plusDays(9), listOf(a))
        c = r.createJob(g, "C", d.plusDays(12), listOf(b))
        r.splitJob(a, listOf("a1", " ", "a2"), true)
    }

    @After fun tearDown() = h.close()

    private fun s() = r.snapshot()
    private fun id(name: String) = s().jobs.last { it.what == name }.id
    private fun complete(job: Long) = r.addLog("끝", d, job, null, true)
    private fun status(job: Long, day: LocalDate = d) = s().let { Rules.status(it, it.job(job)!!, day) }
    private fun preds(job: Long) = s().predsOf(job).map { it.what }

    private fun rejects(part: String, f: () -> Unit) {
        val before = s(); val e = r.events().size
        val m = try { f(); null } catch (x: Exception) { x.message }
        assertTrue("기대: $part, 실제: $m", m?.contains(part) == true)
        assertEquals(before, s()); assertEquals(e, r.events().size)
    }

    @Test fun splitMakesChainedChildren() {
        assertEquals(listOf("a1", "a2"), s().childrenOf(a).map { it.what })
        assertEquals(listOf("a1"), preds(id("a2")))
        assertEquals("상위의 기한을 물려받는다", d.plusDays(5), s().job(id("a1"))!!.due)
        assertTrue(s().isGroup(a)); assertFalse(s().isGroup(b))
        assertEquals(listOf(a, b, c), s().levelOf(g, null).map { it.id })
        r.splitJob(a, listOf("a3"), true)
        assertEquals("맨 끝에 잇는다", listOf("a2"), preds(id("a3")))
        r.splitJob(b, listOf("b1", "b2"), false)
        assertTrue(preds(id("b2")).isEmpty())
        rejects("하위 Job") { r.splitJob(c, listOf(" "), true) }
    }

    @Test fun parentFinishesWithItsChildren() {
        complete(id("a1"))
        assertFalse(s().job(a)!!.done); assertEquals(JobStatus.WAITING, status(b))
        complete(id("a2"))
        assertTrue(s().job(a)!!.done); assertEquals(JobStatus.ACTIVE, status(b))
        assertNull("상위에는 완료 로그가 없다", s().job(a)!!.completedLogId)
        r.undoComplete(id("a2"), "x")
        assertFalse(s().job(a)!!.done); assertEquals(JobStatus.WAITING, status(b))
    }

    @Test fun parentCannotBeCompletedOrDatedDirectly() {
        rejects("하위 Job") { complete(a) }
        rejects("하위 Job") { r.changeDue(a, d, "x") }
        rejects("하위 Job") { r.setTarget(Kind.JOB, a) }
        r.changeDue(id("a2"), d.plusDays(20), "늦어짐")
        assertEquals("기한은 하위에서 나온다", d.plusDays(20), s().job(a)!!.due)
        assertTrue("이전 Job 의 기한이 더 늦다", Rules.dueConflict(s(), s().job(b)!!))
    }

    @Test fun onlyLeavesAreCounted() {
        assertEquals(4, Rules.progress(s(), s().jobsOf(p), d).total)
        assertFalse(Rules.openTasks(s(), d).any { it.id == a && it.kind == Kind.JOB })
        listOf(id("a1"), id("a2"), b, c).forEach { complete(it) }
        assertEquals(CloseKind.DONE, r.closeProject(p, ""))
        assertEquals(4, Rules.closeCheck(s(), p).doneJobs)
    }

    @Test fun childrenWaitWithTheirParentAndLateGoesUp() {
        r.splitJob(b, listOf("b1"), true)
        assertEquals(JobStatus.WAITING, status(id("b1")))
        r.changeDue(id("a1"), d.minusDays(1), "x")
        assertEquals(JobStatus.LATE, status(a))
        complete(id("a1")); complete(id("a2"))
        assertEquals(JobStatus.ACTIVE, status(id("b1")))
    }

    @Test fun finishedJobIsNotSplit() {
        complete(id("a1")); complete(id("a2")); complete(b)
        rejects("완료된 Job은 나눌 수 없습니다") { r.splitJob(b, listOf("x"), true) }
        rejects("완료된 Job의 이름") { r.renameJob(b, "x") }
        rejects("옮길 수 없습니다") { r.moveJob(c, b) }
    }

    @Test fun renameKeepsOldName() {
        r.renameJob(b, " 새 이름 ")
        assertEquals("새 이름", s().job(b)!!.what)
        r.events().first().let { assertEquals("이름 변경", it.action); assertEquals("B", it.oldValue); assertEquals("새 이름", it.newValue) }
        rejects("입력이 필요") { r.renameJob(b, " ") }
        rejects("기존 이름") { r.renameJob(b, "새 이름") }
    }

    @Test fun linksStayInsideOneParent() {
        rejects("상위가 같은") { r.link(id("a1"), c) }
        rejects("상위가 같은") { r.createJob(g, "x", d, listOf(b), a) }
        rejects("목표가 다릅니다") { r.createJob(s().goalsOf(p)[1].id, "x", d, emptyList(), a) }
    }

    @Test fun moveReleasesLinks() {
        r.moveJob(b, a)
        assertEquals(a, s().job(b)!!.parentId)
        assertTrue(preds(b).isEmpty()); assertTrue(preds(c).isEmpty())
        r.events().first().let { assertEquals("상위 변경", it.action); assertEquals("J-001", it.newValue) }
        rejects("옮길 수 없습니다") { r.moveJob(a, a) }
        r.splitJob(b, listOf("b1"), true)
        rejects("옮길 수 없습니다") { r.moveJob(a, id("b1")) }
        r.moveJob(b, null)
        assertNull(s().job(b)!!.parentId)
        assertEquals("하위도 따라온다", listOf("b1"), s().childrenOf(b).map { it.what })
    }

    @Test fun insertBetween() {
        val x = r.createJob(g, "X", d.plusDays(10), listOf(b), before = listOf(c))
        assertEquals(listOf("B"), preds(x)); assertEquals(listOf("X"), preds(c))
        rejects("순환") { r.createJob(g, "Y", d, listOf(c), before = listOf(b)) }
    }

    /** '이전 Job 추가'가 저장하는 세 가지 경우. */
    @Test fun addBefore() {
        val z = r.createJob(g, "Z", d.plusDays(11), emptyList(), before = listOf(c))
        assertTrue("따로 추가", preds(z).isEmpty()); assertEquals(setOf("B", "Z"), preds(c).toSet())
        val m = r.createJob(g, "M", d.plusDays(12), listOf(b, z), before = listOf(c))
        assertEquals("이전 Job 이 여럿이면 모두 새 Job 을 거친다", listOf("M"), preds(c)); assertEquals(setOf("B", "Z"), preds(m).toSet())
        val first = r.createJob(g, "맨 앞", d, emptyList(), before = listOf(a))
        assertEquals(listOf(first), s().predsOf(a).map { it.id })
        assertEquals("상위의 하위도 함께 기다린다", JobStatus.WAITING, status(id("a1")))
    }

    @Test fun cancelCanJoinNeighbours() {
        r.cancel(Kind.JOB, b, "필요 없음", bridge = true)
        assertEquals(listOf("A"), preds(c))
        r.uncancel(Kind.JOB, b, "필요함")
        assertEquals(setOf("A", "B"), preds(c).toSet())
        r.unlink(a, c)
        r.cancel(Kind.JOB, b, "필요 없음")
        assertTrue(preds(c).isEmpty())
    }

    @Test fun cancelTakesChildrenAndBringsThemBack() {
        r.splitJob(a, listOf("a3"), true); r.cancel(Kind.JOB, id("a3"), "먼저 취소")
        r.cancel(Kind.JOB, a, "x")
        assertEquals(listOf(b, c), s().jobsOf(p).map { it.id })
        assertEquals("상위만 보여준다", listOf(a), s().canceledJobsOfGoal(g).map { it.id })
        rejects("상위 Job의 취소") { r.uncancel(Kind.JOB, id("a1"), "x") }
        r.uncancel(Kind.JOB, a, "x")
        assertEquals("따로 취소한 것은 그대로", listOf("a1", "a2"), s().childrenOf(a).map { it.what })
        complete(id("a1"))
        rejects("완료한 하위 Job") { r.cancel(Kind.JOB, a, "x") }
    }

    @Test fun jobWithoutChildrenIsNormalAgain() {
        r.cancel(Kind.JOB, id("a1"), "x"); r.cancel(Kind.JOB, id("a2"), "x")
        assertFalse(s().isGroup(a))
        complete(a)
        rejects("상위 Job의 완료") { r.uncancel(Kind.JOB, id("a1"), "x") }
    }

    @Test fun ganttUnfoldsOneLevelAtATime() {
        r.splitJob(id("a2"), listOf("x", "y"), true)
        val all = Rules.gantt(s(), s().jobsOfGoal(g), d)
        fun names(vararg open: Long) = Rules.unfolded(all, open.toSet()).map { it.job.what }
        assertEquals("처음에는 큰 Job만", listOf("A", "B", "C"), names())
        assertEquals(listOf("A", "a1", "a2", "B", "C"), names(a))
        assertEquals("상위가 접혀 있으면 펼친 하위도 감춘다", listOf("A", "B", "C"), names(id("a2")))
        assertEquals(listOf("A", "a1", "a2", "x", "y", "B", "C"), names(a, id("a2")))
        val inside = Rules.gantt(s(), s().descendantsOf(a), d)
        assertEquals("상위 안에서 열면 그 안의 큰 Job만", listOf("a1", "a2"), Rules.unfolded(inside, emptySet()).map { it.job.what })
    }

    @Test fun ganttFollowsFlowOrder() {
        // 기한이 가장 빨라도 선후 관계가 없으면 맨 뒤에 온다.
        r.createJob(g, "따로", d, emptyList())
        val first = r.createJob(g, "맨 앞", d.plusDays(30), emptyList(), before = listOf(a))
        val all = Rules.gantt(s(), s().jobsOfGoal(g), d)
        assertEquals(listOf("맨 앞", "A", "B", "C", "따로"), Rules.unfolded(all, emptySet()).map { it.job.what })
        assertEquals("일정 만들기와 같은 순서", Rules.inOrder(s(), g, null).map { it.id }, all.map { it.job.id })
        assertEquals(first, all.first().job.id)
    }

    @Test fun ganttFollowsTree() {
        val bars = Rules.gantt(s(), s().jobsOfGoal(g), d)
        assertEquals(listOf("A", "a1", "a2", "B", "C"), bars.map { it.job.what })
        assertEquals(listOf(0, 1, 1, 0, 0), bars.map { it.depth })
        assertEquals(bars[1].start, bars[0].start); assertEquals(bars[2].end, bars[0].end)
        val inside = Rules.gantt(s(), s().descendantsOf(a), d)
        assertEquals(listOf(0, 0), inside.map { it.depth })
    }

    /** 상위의 번호가 하위보다 큰 데이터도 백업에서 복원되어야 한다. */
    @Test fun backupRestoresMovedJobs() {
        r.moveJob(b, c)
        assertTrue(c > b)
        val before = s(); val json = r.exportJson()
        r.renameJob(c, "바뀜"); r.restore(json); assertEquals(before, s())
        r.restore(json); assertEquals(before, s())
    }

    @Test fun v3DataHasNoParents() {
        val old = SQLiteDatabase.create(null)
        Db.migrate(old, 0, 3)
        old.execSQL("INSERT INTO project(id,name,purpose,start_date,created_at) VALUES(1,'옛 과제','목적','2026-12-01',1)")
        old.execSQL("INSERT INTO goal(id,project_id,text,created_at) VALUES(1,1,'목표',1)")
        old.execSQL("INSERT INTO job(id,project_id,goal_id,what,due_date,created_at) VALUES(1,1,1,'일','2026-12-20',1)")
        r.restore(Backup.dump(old, 3, "1.0.0").toString()); old.close()
        assertNull(s().job(1)!!.parentId)
        r.renameJob(1, "새 이름"); r.splitJob(1, listOf("하위"), true)
        assertEquals(listOf("하위"), s().childrenOf(1).map { it.what })
    }

    @Test fun sampleShowsEveryCase() {
        val id = Sample.create(r, d)
        val s = s(); val jobs = s.jobsOf(id)
        fun one(part: String) = jobs.single { it.what.startsWith(part) }
        assertEquals("세 단계", 2, s.ancestorsOf(one("강사 후보")).size)
        assertEquals(5, jobs.count { it.what.endsWith(")") })
        // 적힌 대로 모두 고칠 수 있어야 한다.
        r.cancel(Kind.JOB, one("지난해").id, "필요 없음", bridge = true)
        r.link(one("참가 안내").id, one("다과").id)
        r.moveJob(one("참가자 명단").id, one("참가 안내").id)
        r.renameJob(one("참가 신청").id, "참가 신청 받기")
        r.splitJob(one("결과 보고서").id, listOf("설문 정리", "보고서 작성"), true)
        assertEquals(listOf("장소 확정"), s().predsOf(one("프로그램").id).map { it.what })
        assertEquals(3, s().childrenOf(one("참가 안내").id).size)
    }
}
