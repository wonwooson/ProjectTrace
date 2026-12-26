package com.gwaje.app

import android.database.sqlite.SQLiteDatabase
import com.gwaje.app.data.Backup
import com.gwaje.app.data.Db
import com.gwaje.app.data.Repo
import com.gwaje.app.data.Schema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** 버전 1로 쓰던 데이터와 백업이 최신 버전에서도 그대로인지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class UpgradeTest {
    @get:Rule val temp = TemporaryFolder()

    private fun fillV1(db: SQLiteDatabase) {
        Db.migrate(db, 0, 1)
        listOf(
            "INSERT INTO project(id,name,purpose,start_date,created_at) VALUES(1,'과제','목적','2026-12-01',1000)",
            "INSERT INTO goal(id,project_id,text,created_at) VALUES(1,1,'목표',1001)",
            "INSERT INTO job(id,project_id,goal_id,what,due_date,created_at,completed_at,completed_log_id) VALUES(1,1,1,'일','2026-12-20',1002,2000,1)",
            "INSERT INTO job(id,project_id,goal_id,what,due_date,created_at) VALUES(2,1,1,'다음 일','2026-12-30',1003)",
            "INSERT INTO job_link(id,pred_id,succ_id,created_at) VALUES(1,1,2,1004)",
            "INSERT INTO issue(id,job_id,problem,created_at,action_text) VALUES(1,2,'문제',1005,'조치 중')",
            "INSERT INTO log(id,text,log_date,created_at,job_id) VALUES(1,'끝냄','2026-12-19',2000,1)",
            "INSERT INTO event(id,at,app_version,kind,entity_id,action) VALUES(1,1000,'1.0.0','PROJECT',1,'등록')",
        ).forEach { db.execSQL(it) }
    }

    private fun checkContents(r: Repo) {
        val s = r.snapshot()
        assertEquals(listOf("과제"), s.projects.map { it.name })
        assertEquals(listOf("목표"), s.goals.map { it.text })
        assertEquals(listOf("일", "다음 일"), s.jobs.map { it.what })
        assertEquals(2000L, s.job(1)!!.completedAt)
        assertEquals(1L, s.job(1)!!.completedLogId)
        assertEquals(listOf(1L), s.predsOf(2).map { it.id })
        assertEquals("조치 중", s.issue(1)!!.actionText)
        assertEquals("끝냄", s.log(1)!!.text)
        assertTrue(r.events().any { it.action == "등록" && it.at == 1000L })
    }

    @Test fun upgradeKeepsV1Data() {
        val app = RuntimeEnvironment.getApplication()
        val file = app.getDatabasePath("gwaje.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { fillV1(it); it.version = 1 }
        val backups = File(temp.root, "backups")
        val h = Db(app, backups); val db = h.writableDatabase
        assertEquals(Schema.version, db.version)
        val r = Repo({ db }, backups, "test")
        checkContents(r)
        for ((table, col) in listOf("project" to "closed_at", "project" to "closed_as", "goal" to "canceled_at", "job" to "canceled_at", "issue" to "canceled_at", "log" to "canceled_at"))
            db.rawQuery("SELECT $col FROM $table", null).use { c -> while (c.moveToNext()) assertNull("$table.$col", c.getString(0)) }
        assertEquals(1, r.autoBackups().count { it.name.startsWith("업데이트전-v1") })
        h.close()
    }

    /** 안드로이드 14 이하는 구조가 바뀌어도 이전 SELECT * 의 열 이름을 다시 쓸 수 있다. */
    @Test fun backupRightAfterUpgradeKeepsNewState() {
        val app = RuntimeEnvironment.getApplication()
        val file = app.getDatabasePath("gwaje.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { fillV1(it); it.version = 1 }
        val h = Db(app, File(temp.root, "b")); val db = h.writableDatabase
        val r = Repo({ db }, File(temp.root, "b"), "test")
        r.cancel(com.gwaje.app.domain.Kind.ISSUE, 1, "x")
        val before = r.snapshot()
        r.restore(r.exportJson())
        assertEquals(before, r.snapshot())
        h.close()
    }

    @Test fun v1BackupRestores() {
        val old = SQLiteDatabase.create(null)
        fillV1(old)
        val json = Backup.dump(old, 1, "1.0.0").toString()
        old.close()
        val h = Db(RuntimeEnvironment.getApplication(), File(temp.root, "b")); val db = h.writableDatabase
        val r = Repo({ db }, File(temp.root, "b"), "test")
        r.restore(json)
        checkContents(r)
        db.execSQL("UPDATE job SET canceled_at=1 WHERE id=2")
        h.close()
    }

    /** 버전 2(과제 마치기, 등록 취소까지)로 쓰던 데이터. */
    @Test fun upgradeKeepsV2Data() {
        val app = RuntimeEnvironment.getApplication()
        val file = app.getDatabasePath("gwaje.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use {
            fillV1(it); Db.migrate(it, 1, 2)
            it.execSQL("UPDATE issue SET canceled_at=3000"); it.version = 2
        }
        val h = Db(app, File(temp.root, "b")); val db = h.writableDatabase
        val r = Repo({ db }, File(temp.root, "b"), "test")
        checkContents(r)
        val s = r.snapshot()
        assertEquals(3000L, s.issue(1)!!.canceledAt)
        assertNull(s.issue(1)!!.actionDue); assertNull(s.issue(1)!!.checkDue)
        assertNull(s.log(1)!!.due); assertNull(s.log(1)!!.doneAt)
        assertTrue(s.targets.isEmpty())
        assertEquals(1, r.autoBackups().count { it.name.startsWith("업데이트전-v2") })
        h.close()
    }

    /** 버전 4(하위 Job까지)로 쓰던 데이터. */
    @Test fun upgradeKeepsV4Data() {
        val app = RuntimeEnvironment.getApplication()
        val file = app.getDatabasePath("gwaje.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use {
            fillV1(it); Db.migrate(it, 1, 4)
            it.execSQL("INSERT INTO job(id,project_id,goal_id,what,due_date,created_at,parent_id) VALUES(3,1,1,'하위','2026-12-29',1006,2)"); it.version = 4
        }
        val h = Db(app, File(temp.root, "b")); val db = h.writableDatabase
        val r = Repo({ db }, File(temp.root, "b"), "test")
        val s = r.snapshot()
        assertEquals(2L, s.job(3)!!.parentId); assertEquals("일", s.job(1)!!.what)
        assertTrue(s.jobs.all { it.days == null && !it.fixed })
        assertEquals(1, r.autoBackups().count { it.name.startsWith("업데이트전-v4") })
        h.close()
    }

    @Test fun goalTextStillLocked() {
        val h = Db(RuntimeEnvironment.getApplication(), File(temp.root, "b")); val db = h.writableDatabase
        val r = Repo({ db }, File(temp.root, "b"), "test")
        r.createProject("a", "b", java.time.LocalDate.of(2026, 12, 1), listOf("g"))
        val blocked = try { db.execSQL("UPDATE goal SET text='x'"); null } catch (e: Exception) { e.message }
        assertTrue("$blocked", blocked?.contains("locked") == true)
        db.execSQL("UPDATE goal SET canceled_at=1")
        h.close()
    }
}
