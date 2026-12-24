package com.gwaje.app.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.gwaje.app.domain.*
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** 사용자에게 그대로 보여줄 수 있는 규칙 위반. */
class RuleException(message: String) : Exception(message)

/**
 * 모든 저장은 이 클래스를 거친다. 데이터 변경과 이력 기록을 한 트랜잭션으로 묶어
 * 둘 중 하나만 남는 일이 없게 한다.
 */
class Repo(
    private val open: () -> SQLiteDatabase,
    private val backupDir: File,
    private val appVersion: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    // ---------- 읽기 ----------
    @Synchronized
    fun snapshot(): Snapshot {
        val db = open()
        return Snapshot(
            projects = db.list("SELECT id,name,purpose,start_date,created_at,deleted_at,closed_at,closed_as FROM project ORDER BY id") {
                Project(it.getLong(0), it.getString(1), it.getString(2), LocalDate.parse(it.getString(3)), it.getLong(4), it.longOrNull(5),
                    it.longOrNull(6), it.getString(7)?.let(CloseKind::valueOf))
            },
            goals = db.list("SELECT id,project_id,text,created_at,canceled_at FROM goal ORDER BY id") {
                Goal(it.getLong(0), it.getLong(1), it.getString(2), it.getLong(3), it.longOrNull(4))
            },
            jobs = db.list("SELECT id,project_id,goal_id,what,due_date,created_at,completed_at,completed_log_id,canceled_at FROM job ORDER BY id") {
                Job(it.getLong(0), it.getLong(1), it.getLong(2), it.getString(3), LocalDate.parse(it.getString(4)), it.getLong(5), it.longOrNull(6), it.longOrNull(7), it.longOrNull(8))
            },
            links = db.list("SELECT pred_id,succ_id FROM job_link WHERE removed_at IS NULL ORDER BY id") {
                JobLink(it.getLong(0), it.getLong(1))
            },
            issues = db.list("SELECT id,job_id,problem,created_at,action_text,action_done_at,check_text,check_done_at,canceled_at FROM issue ORDER BY id") {
                Issue(it.getLong(0), it.getLong(1), it.getString(2), it.getLong(3), it.getString(4), it.longOrNull(5), it.getString(6), it.longOrNull(7), it.longOrNull(8))
            },
            logs = db.list("SELECT id,text,log_date,created_at,job_id,issue_id,canceled_at FROM log ORDER BY log_date DESC, id DESC") {
                LogEntry(it.getLong(0), it.getString(1), LocalDate.parse(it.getString(2)), it.getLong(3), it.longOrNull(4), it.longOrNull(5), it.longOrNull(6))
            },
        )
    }

    @Synchronized
    fun events(): List<Event> = open().list(
        "SELECT id,at,app_version,kind,entity_id,action,field,old_value,new_value,reason FROM event ORDER BY id DESC"
    ) {
        Event(it.getLong(0), it.getLong(1), it.getString(2), it.getString(3), it.getLong(4), it.getString(5),
            it.getString(6), it.getString(7), it.getString(8), it.getString(9))
    }

    // ---------- 과제 ----------
    fun createProject(name: String, purpose: String, start: LocalDate, goals: List<String>): Long = tx { db ->
        val n = required(name, "과제명"); val p = required(purpose, "진행 목적")
        val id = db.add("project", "name" to n, "purpose" to p, "start_date" to start.toString(), "created_at" to now())
        log(db, Kind.PROJECT, id, "등록", new = "$n / $p / $start")
        goals.map { it.trim() }.filter { it.isNotEmpty() }.forEach { insertGoal(db, id, it) }
        id
    }

    fun addGoal(projectId: Long, text: String): Long = tx { db ->
        writable(db, projectId)
        insertGoal(db, projectId, required(text, "달성목표"))
    }

    fun deleteProject(id: Long, reason: String) = tx { db ->
        writable(db, id)
        db.set("project", id, "deleted_at" to now())
        log(db, Kind.PROJECT, id, "삭제", reason = reason.trim().ifEmpty { null })
    }

    // ---------- Job ----------
    fun createJob(goalId: Long, what: String, due: LocalDate, preds: List<Long>): Long = tx { db ->
        val projectId = db.long("SELECT project_id FROM goal WHERE id=?", goalId) ?: throw RuleException("달성목표를 선택하세요.")
        writable(db, projectId)
        val w = required(what, "무엇을")
        val id = db.add("job", "project_id" to projectId, "goal_id" to goalId, "what" to w, "due_date" to due.toString(), "created_at" to now())
        log(db, Kind.JOB, id, "등록", new = "$w / ~$due / ${Kind.GOAL.code(goalId)}")
        preds.distinct().forEach { insertLink(db, it, id) }
        id
    }

    fun changeDue(jobId: Long, due: LocalDate, reason: String) = tx { db ->
        val r = required(reason, "변경 사유")
        val projectId = jobProject(db, jobId)
        writable(db, projectId)
        if (jobDone(db, jobId)) throw RuleException("완료된 Job의 기한은 바꿀 수 없습니다.")
        val old = db.text("SELECT due_date FROM job WHERE id=?", jobId)
        if (old == due.toString()) throw RuleException("기존 기한과 같습니다.")
        db.set("job", jobId, "due_date" to due.toString())
        log(db, Kind.JOB, jobId, "기한 변경", "기한", old, due.toString(), r)
    }

    fun link(pred: Long, succ: Long) = tx { db -> writable(db, jobProject(db, succ)); insertLink(db, pred, succ) }

    fun unlink(pred: Long, succ: Long) = tx { db ->
        writable(db, jobProject(db, succ))
        val id = db.long("SELECT id FROM job_link WHERE pred_id=? AND succ_id=? AND removed_at IS NULL", pred, succ)
            ?: throw RuleException("이미 해제된 관계입니다.")
        db.set("job_link", id, "removed_at" to now())
        log(db, Kind.JOB, succ, "선후 관계 해제", "이전 Job", Kind.JOB.code(pred), null)
    }

    // ---------- 이슈 ----------
    fun createIssue(jobId: Long, problem: String): Long = tx { db ->
        writable(db, jobProject(db, jobId))
        val p = required(problem, "문제점")
        val id = db.add("issue", "job_id" to jobId, "problem" to p, "created_at" to now())
        log(db, Kind.ISSUE, id, "등록", new = "$p / ${Kind.JOB.code(jobId)}")
        id
    }

    fun saveAction(issueId: Long, text: String, done: Boolean) = saveStage(issueId, "action", "조치", text, done)
    fun saveCheck(issueId: Long, text: String, done: Boolean) = saveStage(issueId, "check", "확인", text, done)

    private fun saveStage(issueId: Long, col: String, label: String, text: String, done: Boolean) = tx { db ->
        val jobId = db.long("SELECT job_id FROM issue WHERE id=?", issueId) ?: throw RuleException("이슈를 찾을 수 없습니다.")
        writable(db, jobProject(db, jobId))
        val t = text.trim()
        if (done && t.isEmpty()) throw RuleException("$label 내용을 입력해야 완료할 수 있습니다.")
        val oldText = db.text("SELECT ${col}_text FROM issue WHERE id=?", issueId).orEmpty()
        val oldDone = db.long("SELECT ${col}_done_at FROM issue WHERE id=?", issueId)
        if (col == "check" && done && db.long("SELECT action_done_at FROM issue WHERE id=?", issueId) == null)
            throw RuleException("조치를 먼저 완료하세요.")
        if (col == "action" && !done && db.long("SELECT check_done_at FROM issue WHERE id=?", issueId) != null)
            throw RuleException("확인 완료를 먼저 해제하세요.")
        if (t != oldText) {
            db.set("issue", issueId, "${col}_text" to t)
            log(db, Kind.ISSUE, issueId, "편집", label, oldText.ifEmpty { null }, t)
        }
        if (done && oldDone == null) {
            db.set("issue", issueId, "${col}_done_at" to now())
            log(db, Kind.ISSUE, issueId, "$label 완료")
        } else if (!done && oldDone != null) {
            db.set("issue", issueId, "${col}_done_at" to null)
            log(db, Kind.ISSUE, issueId, "$label 완료 해제", "$label 완료일", oldDone.toLocalDate().toString(), null)
        }
    }

    // ---------- 로그 ----------
    /** [completeJob] 이면 로그 등록과 Job 완료를 함께 처리한다. Job 완료는 이 경로뿐이다. */
    fun addLog(text: String, date: LocalDate, jobId: Long?, issueId: Long?, completeJob: Boolean): Long = tx { db ->
        val t = required(text, "로그 내용")
        checkTarget(db, jobId, issueId)
        if (completeJob && jobId == null) throw RuleException("완료할 Job을 선택하세요.")
        val id = db.add("log", "text" to t, "log_date" to date.toString(), "created_at" to now(), "job_id" to jobId, "issue_id" to issueId)
        log(db, Kind.LOG, id, "등록", new = t + (target(jobId, issueId)?.let { " / $it" } ?: " / 미연결"))
        if (completeJob && jobId != null) {
            if (jobDone(db, jobId)) throw RuleException("이미 완료된 Job입니다.")
            db.set("job", jobId, "completed_at" to now(), "completed_log_id" to id)
            log(db, Kind.JOB, jobId, "완료", "완료 로그", null, Kind.LOG.code(id))
        }
        id
    }

    fun linkLog(logId: Long, jobId: Long?, issueId: Long?) = tx { db ->
        if (jobId == null && issueId == null) throw RuleException("연결할 Job 또는 이슈를 선택하세요.")
        checkTarget(db, jobId, issueId)
        val oldJob = db.long("SELECT job_id FROM log WHERE id=?", logId)
        val oldIssue = db.long("SELECT issue_id FROM log WHERE id=?", logId)
        if (oldJob != null || oldIssue != null) checkTarget(db, oldJob, oldIssue)
        if (oldJob == jobId && oldIssue == issueId) throw RuleException("이미 연결되어 있습니다.")
        if (db.long("SELECT id FROM job WHERE completed_log_id=?", logId) != null)
            throw RuleException("Job을 완료 처리한 로그는 연결을 바꿀 수 없습니다.")
        db.set("log", logId, "job_id" to jobId, "issue_id" to issueId)
        log(db, Kind.LOG, logId, "연결", "연결 대상", target(oldJob, oldIssue), target(jobId, issueId))
    }

    // ---------- 백업 ----------
    @Synchronized
    fun exportJson(): String = Backup.dump(open(), Schema.version, appVersion).toString()

    fun restore(text: String) {
        val json = try { JSONObject(text) } catch (e: Exception) { throw RuleException("백업 파일을 읽을 수 없습니다.") }
        tx { db ->
            Db.writeBackup(backupDir, "복원전", Backup.dump(db, Schema.version, appVersion))
            Backup.restore(db, json)
            log(db, Kind.SYSTEM, 0, "백업에서 복원", new = "백업 시각 " + json.optLong("exportedAt").toLocalDate())
        }
    }

    fun autoBackups(): List<File> = backupDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()

    // ---------- 내부 ----------
    @Synchronized
    private fun <T> tx(block: (SQLiteDatabase) -> T): T {
        val db = open()
        db.beginTransaction()
        try {
            val r = block(db)
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
        }
    }

    private fun insertGoal(db: SQLiteDatabase, projectId: Long, text: String): Long {
        val id = db.add("goal", "project_id" to projectId, "text" to text, "created_at" to now())
        log(db, Kind.GOAL, id, "등록", new = "$text / ${Kind.PROJECT.code(projectId)}")
        return id
    }

    private fun insertLink(db: SQLiteDatabase, pred: Long, succ: Long) {
        if (jobProject(db, pred) != jobProject(db, succ)) throw RuleException("같은 과제의 Job끼리만 연결할 수 있습니다.")
        val links = db.list("SELECT pred_id,succ_id FROM job_link WHERE removed_at IS NULL") { JobLink(it.getLong(0), it.getLong(1)) }
        if (JobLink(pred, succ) in links) throw RuleException("이미 연결된 관계입니다.")
        if (Rules.wouldCycle(links, pred, succ)) throw RuleException("선후 관계가 서로 맞물려 순환합니다.")
        db.add("job_link", "pred_id" to pred, "succ_id" to succ, "created_at" to now())
        log(db, Kind.JOB, succ, "선후 관계 설정", "이전 Job", null, Kind.JOB.code(pred))
    }

    private fun writable(db: SQLiteDatabase, projectId: Long) {
        db.long("SELECT id FROM project WHERE id=?", projectId) ?: throw RuleException("과제를 찾을 수 없습니다.")
        if (db.long("SELECT deleted_at FROM project WHERE id=?", projectId) != null)
            throw RuleException("삭제된 과제는 조회만 할 수 있습니다.")
    }

    private fun jobProject(db: SQLiteDatabase, jobId: Long): Long =
        db.long("SELECT project_id FROM job WHERE id=?", jobId) ?: throw RuleException("Job을 선택하세요.")

    private fun jobDone(db: SQLiteDatabase, jobId: Long) = db.long("SELECT completed_at FROM job WHERE id=?", jobId) != null

    private fun checkTarget(db: SQLiteDatabase, jobId: Long?, issueId: Long?) {
        if (jobId != null && issueId != null) throw RuleException("Job과 이슈 중 하나만 연결할 수 있습니다.")
        val job = jobId ?: issueId?.let {
            db.long("SELECT job_id FROM issue WHERE id=?", it) ?: throw RuleException("이슈를 찾을 수 없습니다.")
        }
        if (job != null) writable(db, jobProject(db, job))
    }

    private fun target(jobId: Long?, issueId: Long?) = jobId?.let { Kind.JOB.code(it) } ?: issueId?.let { Kind.ISSUE.code(it) }

    private fun required(v: String, name: String) = v.trim().ifEmpty { throw RuleException("$name 입력이 필요합니다.") }

    private fun log(
        db: SQLiteDatabase, kind: Kind, id: Long, action: String, field: String? = null,
        old: String? = null, new: String? = null, reason: String? = null,
    ) {
        db.add("event", "at" to now(), "app_version" to appVersion, "kind" to kind.name, "entity_id" to id,
            "action" to action, "field" to field, "old_value" to old, "new_value" to new, "reason" to reason)
    }
}

private fun Cursor.longOrNull(i: Int): Long? = if (isNull(i)) null else getLong(i)

private fun <T> SQLiteDatabase.list(sql: String, map: (Cursor) -> T): List<T> =
    rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(map(c)) } }

private fun SQLiteDatabase.long(sql: String, vararg args: Long): Long? =
    rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { if (it.moveToFirst()) it.longOrNull(0) else null }

private fun SQLiteDatabase.text(sql: String, vararg args: Long): String? =
    rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { if (it.moveToFirst()) it.getString(0) else null }

private fun values(pairs: Array<out Pair<String, Any?>>) = ContentValues().apply {
    for ((k, v) in pairs) when (v) {
        null -> putNull(k)
        is Long -> put(k, v)
        is String -> put(k, v)
        else -> error("unsupported value for $k")
    }
}

private fun SQLiteDatabase.add(table: String, vararg pairs: Pair<String, Any?>): Long = insertOrThrow(table, null, values(pairs))

private fun SQLiteDatabase.set(table: String, id: Long, vararg pairs: Pair<String, Any?>) {
    check(update(table, values(pairs), "id=?", arrayOf(id.toString())) == 1) { "record not found: $table $id" }
}
