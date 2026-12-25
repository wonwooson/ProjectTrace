package com.gwaje.app.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.gwaje.app.domain.*
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
            issues = db.list("SELECT id,job_id,problem,created_at,action_text,action_done_at,check_text,check_done_at,canceled_at,action_due,check_due FROM issue ORDER BY id") {
                Issue(it.getLong(0), it.getLong(1), it.getString(2), it.getLong(3), it.getString(4), it.longOrNull(5), it.getString(6), it.longOrNull(7), it.longOrNull(8), it.dateOrNull(9), it.dateOrNull(10))
            },
            logs = db.list("SELECT id,text,log_date,created_at,job_id,issue_id,canceled_at,due_date,done_at FROM log ORDER BY log_date DESC, id DESC") {
                LogEntry(it.getLong(0), it.getString(1), LocalDate.parse(it.getString(2)), it.getLong(3), it.longOrNull(4), it.longOrNull(5), it.longOrNull(6), it.dateOrNull(7), it.longOrNull(8))
            },
            targets = db.list("SELECT kind,ref_id,day,created_at FROM target WHERE removed_at IS NULL ORDER BY id") {
                Target(Kind.valueOf(it.getString(0)), it.getLong(1), LocalDate.parse(it.getString(2)), it.getLong(3))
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

    fun addGoals(projectId: Long, texts: List<String>) = tx { db ->
        writable(db, projectId)
        val list = texts.map { it.trim() }.filter { it.isNotEmpty() }
        if (list.isEmpty()) required("", "달성목표")
        list.forEach { insertGoal(db, projectId, it) }
    }

    fun deleteProject(id: Long, reason: String) = tx { db ->
        writable(db, id)
        if (!Rules.canDelete(snapshot(), id)) throw RuleException("기록이 있는 과제는 삭제할 수 없습니다. '과제 마치기'를 사용하세요.")
        db.set("project", id, "deleted_at" to now())
        log(db, Kind.PROJECT, id, "삭제", reason = reason.trim().ifEmpty { null })
    }

    /** 완료인지 중단인지는 저장하는 시점에 남은 일을 보고 정한다. 중단이면 사유가 필요하다. */
    fun closeProject(id: Long, reason: String): CloseKind = tx { db ->
        writable(db, id)
        val kind = Rules.closeCheck(snapshot(), id).kind
        val r = if (kind == CloseKind.STOPPED) required(reason, "중단 사유") else reason.trim().ifEmpty { null }
        db.set("project", id, "closed_at" to now(), "closed_as" to kind.name)
        log(db, Kind.PROJECT, id, kind.label, reason = r)
        kind
    }

    fun reopenProject(id: Long, reason: String) = tx { db ->
        val r = required(reason, "다시 진행 사유")
        val p = snapshot().project(id) ?: throw RuleException("과제를 찾을 수 없습니다.")
        if (p.deletedAt != null) throw RuleException("삭제된 과제는 조회만 할 수 있습니다.")
        if (p.closedAt == null) throw RuleException("마친 과제가 아닙니다.")
        db.set("project", id, "closed_at" to null, "closed_as" to null)
        log(db, Kind.PROJECT, id, "다시 진행", "상태", p.closedAs?.label, "진행", r)
    }

    // ---------- 등록 취소 ----------
    /** 행은 지우지 않고 계산과 목록에서만 뺀다. 되돌릴 수 있다. */
    fun cancel(kind: Kind, id: Long, reason: String) = tx { db ->
        val r = required(reason, "취소 사유")
        val s = snapshot()
        when (kind) {
            Kind.GOAL -> {
                val goal = s.goal(id) ?: notFound()
                writable(db, goal.projectId)
                if (goal.canceled) throw RuleException(CANCELED)
                if (s.jobsOf(goal.projectId).any { it.goalId == id }) throw RuleException("이 목표의 Job을 먼저 취소하세요.")
            }
            Kind.JOB -> {
                writableJob(db, id)
                if (jobDone(db, id)) throw RuleException("완료를 먼저 되돌리세요.")
            }
            Kind.ISSUE -> writableIssue(db, id)
            Kind.LOG -> {
                val entry = s.log(id) ?: notFound()
                if (entry.canceled) throw RuleException(CANCELED)
                checkTarget(db, entry.jobId, entry.issueId)
                if (completesJob(db, id)) throw RuleException("Job 완료를 먼저 되돌리세요.")
                if (entry.done) throw RuleException("완료를 먼저 되돌리세요.")
            }
            else -> error("cannot cancel $kind")
        }
        db.set(kind.name.lowercase(Locale.ROOT), id, "canceled_at" to now())
        log(db, kind, id, "등록 취소", reason = r)
    }

    fun uncancel(kind: Kind, id: Long, reason: String) = tx { db ->
        val r = required(reason, "되돌리는 사유")
        val s = snapshot()
        val canceled = when (kind) {
            Kind.GOAL -> (s.goal(id) ?: notFound()).also { writable(db, it.projectId) }.canceled
            Kind.JOB -> (s.job(id) ?: notFound()).also {
                writable(db, it.projectId)
                if (s.goal(it.goalId)?.canceled == true) throw RuleException("달성목표의 취소를 먼저 되돌리세요.")
            }.canceled
            Kind.ISSUE -> (s.issue(id) ?: notFound()).also { writableJob(db, it.jobId) }.canceled
            Kind.LOG -> (s.log(id) ?: notFound()).also { checkTarget(db, it.jobId, it.issueId) }.canceled
            else -> error("cannot uncancel $kind")
        }
        if (!canceled) throw RuleException("취소한 항목이 아닙니다.")
        db.set(kind.name.lowercase(Locale.ROOT), id, "canceled_at" to null)
        log(db, kind, id, "취소 되돌리기", reason = r)
    }

    // ---------- Job ----------
    fun createJob(goalId: Long, what: String, due: LocalDate, preds: List<Long>): Long = tx { db ->
        val projectId = db.long("SELECT project_id FROM goal WHERE id=?", goalId) ?: throw RuleException("달성목표를 선택하세요.")
        writable(db, projectId)
        if (db.long("SELECT canceled_at FROM goal WHERE id=?", goalId) != null) throw RuleException(CANCELED)
        val w = required(what, "무엇을")
        val id = db.add("job", "project_id" to projectId, "goal_id" to goalId, "what" to w, "due_date" to due.toString(), "created_at" to now())
        log(db, Kind.JOB, id, "등록", new = "$w / ~$due / ${Kind.GOAL.code(goalId)}")
        preds.distinct().forEach { insertLink(db, it, id) }
        id
    }

    fun changeDue(jobId: Long, due: LocalDate, reason: String) = tx { db ->
        val r = required(reason, "변경 사유")
        writableJob(db, jobId)
        if (jobDone(db, jobId)) throw RuleException("완료된 Job의 기한은 바꿀 수 없습니다.")
        val old = db.text("SELECT due_date FROM job WHERE id=?", jobId)
        if (old == due.toString()) throw RuleException("기존 기한과 같습니다.")
        db.set("job", jobId, "due_date" to due.toString())
        dropMissed(db, Kind.JOB, jobId)
        log(db, Kind.JOB, jobId, "기한 변경", "기한", old, due.toString(), r)
    }

    /** 로그와 이전 완료 이력은 그대로 둔다. 다시 완료하려면 새 로그를 등록해야 한다. */
    fun undoComplete(jobId: Long, reason: String) = tx { db ->
        val r = required(reason, "되돌리는 사유")
        writableJob(db, jobId)
        val at = db.long("SELECT completed_at FROM job WHERE id=?", jobId) ?: throw RuleException("완료된 Job이 아닙니다.")
        val logCode = db.long("SELECT completed_log_id FROM job WHERE id=?", jobId)?.let { Kind.LOG.code(it) }
        val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(MINUTES)
        db.set("job", jobId, "completed_at" to null, "completed_log_id" to null)
        log(db, Kind.JOB, jobId, "완료 되돌리기", "완료 로그", listOfNotNull(logCode, "$time 완료").joinToString(", "), null, r)
    }

    fun link(pred: Long, succ: Long) = tx { db -> writableJob(db, succ); insertLink(db, pred, succ) }

    fun unlink(pred: Long, succ: Long) = tx { db ->
        writableJob(db, succ)
        val id = db.long("SELECT id FROM job_link WHERE pred_id=? AND succ_id=? AND removed_at IS NULL", pred, succ)
            ?: throw RuleException("이미 해제된 관계입니다.")
        db.set("job_link", id, "removed_at" to now())
        log(db, Kind.JOB, succ, "선후 관계 해제", "이전 Job", Kind.JOB.code(pred), null)
    }

    // ---------- 이슈 ----------
    fun createIssue(jobId: Long, problem: String): Long = tx { db ->
        writableJob(db, jobId)
        val p = required(problem, "문제점")
        val id = db.add("issue", "job_id" to jobId, "problem" to p, "created_at" to now())
        log(db, Kind.ISSUE, id, "등록", new = "$p / ${Kind.JOB.code(jobId)}")
        id
    }

    fun saveAction(issueId: Long, text: String, done: Boolean) = saveStage(issueId, "action", "조치", text, done)
    fun saveCheck(issueId: Long, text: String, done: Boolean) = saveStage(issueId, "check", "확인", text, done)

    private fun saveStage(issueId: Long, col: String, label: String, text: String, done: Boolean) = tx { db ->
        writableIssue(db, issueId)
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
            // 확인 기한은 조치 완료일에서 나오므로, 조치를 다시 완료할 때 새로 계산한다.
            val checkDue = db.text("SELECT check_due FROM issue WHERE id=?", issueId)
            if (col == "action" && checkDue != null) {
                db.set("issue", issueId, "check_due" to null)
                log(db, Kind.ISSUE, issueId, "기한 변경", "확인 기한", checkDue, null, "조치 완료 해제")
            }
        }
    }

    /** 지금 해야 할 단계(조치 또는 확인)의 기한을 바꾼다. */
    fun changeIssueDue(issueId: Long, due: LocalDate, reason: String) = tx { db ->
        val r = required(reason, "변경 사유")
        writableIssue(db, issueId)
        val issue = snapshot().issue(issueId) ?: notFound()
        val old = issue.due ?: throw RuleException("완료된 이슈의 기한은 바꿀 수 없습니다.")
        if (old == due) throw RuleException("기존 기한과 같습니다.")
        val check = issue.stage == IssueStage.ACTION
        db.set("issue", issueId, (if (check) "check_due" else "action_due") to due.toString())
        dropMissed(db, Kind.ISSUE, issueId)
        log(db, Kind.ISSUE, issueId, "기한 변경", if (check) "확인 기한" else "조치 기한", old.toString(), due.toString(), r)
    }

    // ---------- 로그 ----------
    /** [completeJob] 이면 로그 등록과 Job 완료를 함께 처리한다. Job 완료는 이 경로뿐이다. */
    fun addLog(text: String, date: LocalDate, jobId: Long?, issueId: Long?, completeJob: Boolean, due: LocalDate? = null): Long = tx { db ->
        val t = required(text, "내용")
        checkTarget(db, jobId, issueId)
        if (completeJob && jobId == null) throw RuleException("완료할 Job을 선택하세요.")
        if (completeJob && due != null) throw RuleException("Job을 완료 처리하는 로그에는 기한을 넣을 수 없습니다.")
        val id = db.add("log", "text" to t, "log_date" to date.toString(), "created_at" to now(), "job_id" to jobId, "issue_id" to issueId, "due_date" to due?.toString())
        log(db, Kind.LOG, id, "등록", new = t + (due?.let { " / ~$it" } ?: "") + (target(jobId, issueId)?.let { " / $it" } ?: " / 미연결"))
        if (completeJob && jobId != null) {
            if (jobDone(db, jobId)) throw RuleException("이미 완료된 Job입니다.")
            db.set("job", jobId, "completed_at" to now(), "completed_log_id" to id)
            log(db, Kind.JOB, jobId, "완료", "완료 로그", null, Kind.LOG.code(id))
        }
        id
    }

    fun linkLog(logId: Long, jobId: Long?, issueId: Long?) = tx { db ->
        if (jobId == null && issueId == null) throw RuleException("연결할 Job 또는 이슈를 선택하세요.")
        if (db.long("SELECT canceled_at FROM log WHERE id=?", logId) != null) throw RuleException(CANCELED)
        checkTarget(db, jobId, issueId)
        val oldJob = db.long("SELECT job_id FROM log WHERE id=?", logId)
        val oldIssue = db.long("SELECT issue_id FROM log WHERE id=?", logId)
        if (oldJob != null || oldIssue != null) checkTarget(db, oldJob, oldIssue)
        if (oldJob == jobId && oldIssue == issueId) throw RuleException("이미 연결되어 있습니다.")
        if (completesJob(db, logId))
            throw RuleException("Job을 완료 처리한 로그는 연결을 바꿀 수 없습니다.")
        db.set("log", logId, "job_id" to jobId, "issue_id" to issueId)
        log(db, Kind.LOG, logId, "연결", "연결 대상", target(oldJob, oldIssue), target(jobId, issueId))
    }

    /** 처음 넣을 때는 사유가 없어도 되고, 이미 있는 기한을 바꿀 때는 필요하다. */
    fun changeLogDue(logId: Long, due: LocalDate, reason: String) = tx { db ->
        val entry = writableLog(db, logId)
        if (completesJob(db, logId)) throw RuleException("Job을 완료 처리한 로그에는 기한을 넣을 수 없습니다.")
        if (entry.done) throw RuleException("완료된 To do의 기한은 바꿀 수 없습니다.")
        val r = if (entry.due == null) reason.trim().ifEmpty { null } else required(reason, "변경 사유")
        if (entry.due == due) throw RuleException("기존 기한과 같습니다.")
        db.set("log", logId, "due_date" to due.toString())
        dropMissed(db, Kind.LOG, logId)
        log(db, Kind.LOG, logId, "기한 변경", "기한", entry.due?.toString(), due.toString(), r)
    }

    fun completeLog(logId: Long) = tx { db ->
        val entry = writableLog(db, logId)
        if (entry.due == null) throw RuleException("기한이 있는 To do만 완료할 수 있습니다.")
        if (entry.done) throw RuleException("이미 완료했습니다.")
        db.set("log", logId, "done_at" to now())
        log(db, Kind.LOG, logId, "완료")
    }

    fun undoLog(logId: Long, reason: String) = tx { db ->
        val r = required(reason, "되돌리는 사유")
        val at = writableLog(db, logId).doneAt ?: throw RuleException("완료된 로그가 아닙니다.")
        db.set("log", logId, "done_at" to null)
        log(db, Kind.LOG, logId, "완료 되돌리기", "완료 시각", Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(MINUTES), null, r)
    }

    // ---------- 오늘 목표 ----------
    fun setTarget(kind: Kind, id: Long) = tx { db ->
        val day = now().toLocalDate()
        when (kind) {
            Kind.JOB -> { writableJob(db, id); if (jobDone(db, id)) throw RuleException("완료된 Job입니다.") }
            Kind.ISSUE -> { writableIssue(db, id); if (snapshot().issue(id)?.due == null) throw RuleException("완료된 이슈입니다.") }
            Kind.LOG -> writableLog(db, id).let {
                if (it.due == null) throw RuleException("기한이 있는 로그만 오늘 목표로 정할 수 있습니다.")
                if (it.done) throw RuleException("완료된 로그입니다.")
            }
            else -> error("cannot target $kind")
        }
        if (Rules.openTasks(snapshot(), day).any { it.kind == kind && it.id == id && it.chosen }) throw RuleException("이미 오늘 목표입니다.")
        dropMissed(db, kind, id)
        db.add("target", "kind" to kind.name, "ref_id" to id, "day" to day.toString(), "created_at" to now())
        log(db, kind, id, "오늘 목표 설정", "오늘 목표", null, day.toString())
    }

    fun clearTarget(kind: Kind, id: Long) = tx { db ->
        val day = now().toLocalDate()
        val task = Rules.openTasks(snapshot(), day).firstOrNull { it.kind == kind && it.id == id }
        if (task?.chosen != true) throw RuleException("오늘 목표가 아닙니다.")
        targetIds(db, kind, id) { it == day.toString() }.forEach { db.set("target", it, "removed_at" to now()) }
        log(db, kind, id, "오늘 목표 해제", "오늘 목표", day.toString(), null)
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
        writableJob(db, pred)
        // 이 규칙 전에 만든 다른 목표와의 관계는 그대로 두고, 새로 만드는 것만 막는다.
        if (jobGoal(db, pred) != jobGoal(db, succ)) throw RuleException("같은 목표의 Job끼리만 연결할 수 있습니다.")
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
        if (db.long("SELECT closed_at FROM project WHERE id=?", projectId) != null)
            throw RuleException("마친 과제는 조회만 할 수 있습니다.")
    }

    private fun writableJob(db: SQLiteDatabase, jobId: Long) {
        writable(db, jobProject(db, jobId))
        if (db.long("SELECT canceled_at FROM job WHERE id=?", jobId) != null) throw RuleException(CANCELED)
    }

    private fun writableIssue(db: SQLiteDatabase, issueId: Long) {
        writableJob(db, db.long("SELECT job_id FROM issue WHERE id=?", issueId) ?: throw RuleException("이슈를 찾을 수 없습니다."))
        if (db.long("SELECT canceled_at FROM issue WHERE id=?", issueId) != null) throw RuleException(CANCELED)
    }

    private fun writableLog(db: SQLiteDatabase, logId: Long): LogEntry {
        val entry = snapshot().log(logId) ?: notFound()
        if (entry.canceled) throw RuleException(CANCELED)
        checkTarget(db, entry.jobId, entry.issueId)
        return entry
    }

    private fun targetIds(db: SQLiteDatabase, kind: Kind, id: Long, day: (String) -> Boolean): List<Long> =
        db.list("SELECT id,kind,ref_id,day FROM target WHERE removed_at IS NULL") { listOf(it.getLong(0), it.getString(1), it.getLong(2), it.getString(3)) }
            .filter { it[1] == kind.name && it[2] == id && day(it[3] as String) }.map { it[0] as Long }

    /** 일정을 다시 잡았으므로 지난 날의 못 끝낸 목표를 더는 지연으로 세지 않는다. */
    private fun dropMissed(db: SQLiteDatabase, kind: Kind, id: Long) {
        val today = now().toLocalDate().toString()
        targetIds(db, kind, id) { it < today }.forEach { db.set("target", it, "removed_at" to now()) }
    }

    private fun completesJob(db: SQLiteDatabase, logId: Long) = db.long("SELECT id FROM job WHERE completed_log_id=?", logId) != null

    private fun notFound(): Nothing = throw RuleException("항목을 찾을 수 없습니다.")

    private fun jobProject(db: SQLiteDatabase, jobId: Long): Long =
        db.long("SELECT project_id FROM job WHERE id=?", jobId) ?: throw RuleException("Job을 선택하세요.")

    private fun jobGoal(db: SQLiteDatabase, jobId: Long): Long =
        db.long("SELECT goal_id FROM job WHERE id=?", jobId) ?: throw RuleException("Job을 선택하세요.")

    private fun jobDone(db: SQLiteDatabase, jobId: Long) = db.long("SELECT completed_at FROM job WHERE id=?", jobId) != null

    private fun checkTarget(db: SQLiteDatabase, jobId: Long?, issueId: Long?) {
        if (jobId != null && issueId != null) throw RuleException("Job과 이슈 중 하나만 연결할 수 있습니다.")
        if (jobId != null) writableJob(db, jobId)
        if (issueId != null) writableIssue(db, issueId)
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

private const val CANCELED = "취소한 항목은 조회만 할 수 있습니다."
private val MINUTES = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun Cursor.longOrNull(i: Int): Long? = if (isNull(i)) null else getLong(i)

private fun Cursor.dateOrNull(i: Int): LocalDate? = if (isNull(i)) null else LocalDate.parse(getString(i))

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
