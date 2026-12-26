package com.gwaje.app

import com.gwaje.app.data.Backup
import com.gwaje.app.data.Db
import com.gwaje.app.data.Repo
import com.gwaje.app.data.Schema
import com.gwaje.app.domain.IssueStage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/**
 * 저장 로직 시험 51개 항목. 앞 항목이 만든 데이터를 뒤 항목이 이어서 쓰므로 순서를 바꾸지 않는다.
 * 실패해도 멈추지 않고 끝까지 확인한 뒤 실패한 항목 이름을 모두 보여준다.
 * Robolectric 이 제공하는 실제 안드로이드 SQLite 로 실행한다(첫 실행 때 안드로이드 이미지를 내려받는다).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RepoTest {
    @get:Rule val temp = TemporaryFolder()

    private var checked = 0
    private val failed = mutableListOf<String>()

    private fun ok(name: String, c: Boolean) {
        checked++
        if (!c) failed += name
    }

    private fun rejects(name: String, part: String, f: () -> Unit) {
        val m = try { f(); null } catch (e: Exception) { e.message }
        ok("$name [$m]", m?.contains(part) == true)
    }

    @Test fun storageRules() {
        val backups = File(temp.root, "backups")
        val h = Db(RuntimeEnvironment.getApplication(), backups); val db by lazy { h.writableDatabase }
        var t = 1_790_000_000_000L
        val r = Repo({ db }, backups, "1.0.0") { t++ }
        val d = LocalDate.of(2026, 12, 24)
        val p = r.createProject(" 과제 ", "목적", d, listOf("g1", " ", "g2"))
        val p2 = r.createProject("둘째", "목적", d, listOf("x"))
        ok("project+goals", r.snapshot().let { it.projects.size == 2 && it.goalsOf(p).size == 2 && it.project(p)!!.name == "과제" })
        rejects("blank purpose", "진행 목적") { r.createProject("a", " ", d, emptyList()) }
        ok("rollback leaves nothing", r.snapshot().projects.size == 2)
        val a = r.createJob(1, "A", d, emptyList()); val b = r.createJob(1, "B", d.plusDays(3), listOf(a)); val c = r.createJob(2, "C", d.plusDays(3), emptyList())
        val o = r.createJob(3, "other", d, emptyList())
        ok("preds", r.snapshot().predsOf(b).map { it.id } == listOf(a))
        rejects("cycle", "순환") { r.link(b, a) }; rejects("cross project", "같은 목표") { r.link(a, o) }; rejects("cross goal", "같은 목표") { r.link(a, c) }; rejects("cross goal on create", "같은 목표") { r.createJob(2, "D", d, listOf(a)) }; rejects("dup link", "이미 연결") { r.link(a, b) }
        r.unlink(a, b); ok("unlink", r.snapshot().predsOf(b).isEmpty()); r.link(a, b); ok("relink", r.snapshot().predsOf(b).size == 1)
        db.execSQL("INSERT INTO job_link(pred_id,succ_id,created_at) VALUES($a,$c,1)")
        ok("old cross goal link stays", r.snapshot().predsOf(c).map { it.id } == listOf(a)); r.unlink(a, c); ok("old cross goal link can be removed", r.snapshot().predsOf(c).isEmpty())
        r.addGoals(p, listOf(" g3 ", "", "g4")); ok("several goals", r.snapshot().goalsOf(p).map { it.text } == listOf("g1", "g2", "g3", "g4"))
        rejects("no goal text", "달성목표") { r.addGoals(p, listOf(" ", "")) }
        rejects("due without reason", "사유") { r.changeDue(a, d.plusDays(1), " ") }
        r.changeDue(a, d.plusDays(1), "부품 지연")
        ok("due history", r.events().first().let { it.oldValue == "2026-12-24" && it.newValue == "2026-12-25" && it.reason == "부품 지연" && it.code == "J-001" })
        val i = r.createIssue(a, "문제")
        rejects("check before action", "조치를 먼저") { r.saveCheck(i, "x", true) }
        rejects("empty action", "조치 내용") { r.saveAction(i, "", true) }
        r.saveAction(i, "조치함", true); r.saveCheck(i, "확인함", true)
        ok("closed", r.snapshot().issue(i)!!.stage == IssueStage.CLOSED)
        rejects("undo action while checked", "확인 완료") { r.saveAction(i, "조치함", false) }
        r.saveAction(i, "조치 수정", true); ok("edit after close", r.snapshot().issue(i)!!.actionText == "조치 수정")
        r.saveCheck(i, "확인함", false); ok("reopen", r.snapshot().issue(i)!!.stage == IssueStage.ACTION)
        val l1 = r.addLog("단독", d, null, null, false); ok("unlinked", !r.snapshot().log(l1)!!.linked)
        r.linkLog(l1, null, i); ok("linked issue", r.snapshot().log(l1)!!.issueId == i); r.linkLog(l1, b, null)
        val l2 = r.addLog("끝", d, a, null, true)
        ok("complete by log", r.snapshot().job(a)!!.let { it.done && it.completedLogId == l2 })
        val before = r.snapshot().logs.size
        rejects("complete twice", "이미 완료") { r.addLog("또", d, a, null, true) }; ok("no stray log", r.snapshot().logs.size == before)
        rejects("due after done", "완료된") { r.changeDue(a, d, "x") }; rejects("move completing log", "완료 처리한") { r.linkLog(l2, b, null) }
        for ((q, sql) in listOf("event update" to "UPDATE event SET action='x'", "event delete" to "DELETE FROM event", "name" to "UPDATE project SET name='x'", "goal" to "UPDATE goal SET text='x'", "goal del" to "DELETE FROM goal", "job goal" to "UPDATE job SET goal_id=1", "problem" to "UPDATE issue SET problem='x'", "log text" to "UPDATE log SET text='x'"))
            rejects("db blocks $q", "locked") { db.execSQL(sql) }
        r.deleteProject(p2, ""); rejects("deleted is read only", "조회만") { r.createIssue(o, "x") }; rejects("log on deleted", "조회만") { r.addLog("x", d, o, null, false) }
        val s1 = r.snapshot(); val e1 = r.events(); val json = r.exportJson()
        r.addLog("백업 이후", d, null, null, false)
        r.restore(json); ok("restore data", r.snapshot() == s1); ok("restore events +1", r.events().drop(1) == e1 && r.events()[0].code == "시스템")
        val s2 = r.snapshot(); val e2 = r.events()
        rejects("bad file", "읽을 수 없습니다") { r.restore("zzz") }; rejects("foreign json", "백업 파일이 아닙니다") { r.restore("{}") }
        rejects("newer", "더 새로운") { r.restore(json.replace("\"schema\":${Schema.version}", "\"schema\":9")) }
        rejects("corrupt mid restore", "") { r.restore(json.replace("\"what\":", "\"wat\":")) }
        ok("failed restore keeps everything", r.snapshot() == s2 && r.events() == e2)
        ok("ids not reused", r.addLog("새", d, null, null, false) > s1.logs.maxOf { it.id })
        rejects("triggers after restore", "locked") { db.execSQL("DELETE FROM event") }
        // 업데이트 경로: 이전 버전 파일에 가상의 다음 버전을 적용
        val s3 = r.snapshot()
        val steps = Schema.steps + listOf(listOf("ALTER TABLE job ADD COLUMN memo TEXT", "CREATE TABLE tag(id INTEGER PRIMARY KEY, t TEXT)"))
        Db.writeBackup(backups, "업데이트전-v${Schema.version}", Backup.dump(db, Schema.version, "upgrade")); steps.last().forEach { db.execSQL(it) }
        ok("data intact after added column", r.snapshot() == s3); ok("backup files", r.autoBackups().size >= 2)
        h.close()
        assertEquals("실패한 항목", emptyList<String>(), failed)
        assertEquals("확인한 항목 수", 51, checked)
    }
}
