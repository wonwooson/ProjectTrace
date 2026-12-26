package com.gwaje.app.data

/**
 * 데이터 구조. 규칙:
 *  1. 이미 배포한 단계(아래 목록의 기존 항목)는 절대 고치지 않는다.
 *  2. 기능을 추가할 때는 목록 끝에 새 단계를 추가한다. 앱이 다음 실행 때 자동 백업 후 순서대로 적용한다.
 *  3. 기존 테이블·열은 지우지 않는다. 새 열/테이블만 추가한다.
 */
object Schema {
    private val V1 = listOf(
        """CREATE TABLE project(
            id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, purpose TEXT NOT NULL,
            start_date TEXT NOT NULL, created_at INTEGER NOT NULL, deleted_at INTEGER)""",
        """CREATE TABLE goal(
            id INTEGER PRIMARY KEY AUTOINCREMENT, project_id INTEGER NOT NULL REFERENCES project(id),
            text TEXT NOT NULL, created_at INTEGER NOT NULL)""",
        """CREATE TABLE job(
            id INTEGER PRIMARY KEY AUTOINCREMENT, project_id INTEGER NOT NULL REFERENCES project(id),
            goal_id INTEGER NOT NULL REFERENCES goal(id), what TEXT NOT NULL, due_date TEXT NOT NULL,
            created_at INTEGER NOT NULL, completed_at INTEGER, completed_log_id INTEGER)""",
        """CREATE TABLE job_link(
            id INTEGER PRIMARY KEY AUTOINCREMENT, pred_id INTEGER NOT NULL REFERENCES job(id),
            succ_id INTEGER NOT NULL REFERENCES job(id), created_at INTEGER NOT NULL, removed_at INTEGER,
            CHECK(pred_id <> succ_id))""",
        "CREATE UNIQUE INDEX job_link_active ON job_link(pred_id, succ_id) WHERE removed_at IS NULL",
        """CREATE TABLE issue(
            id INTEGER PRIMARY KEY AUTOINCREMENT, job_id INTEGER NOT NULL REFERENCES job(id),
            problem TEXT NOT NULL, created_at INTEGER NOT NULL,
            action_text TEXT NOT NULL DEFAULT '', action_done_at INTEGER,
            check_text TEXT NOT NULL DEFAULT '', check_done_at INTEGER,
            CHECK(check_done_at IS NULL OR action_done_at IS NOT NULL))""",
        """CREATE TABLE log(
            id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT NOT NULL, log_date TEXT NOT NULL,
            created_at INTEGER NOT NULL, job_id INTEGER REFERENCES job(id), issue_id INTEGER REFERENCES issue(id),
            CHECK(job_id IS NULL OR issue_id IS NULL))""",
        """CREATE TABLE event(
            id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, app_version TEXT NOT NULL,
            kind TEXT NOT NULL, entity_id INTEGER NOT NULL, action TEXT NOT NULL,
            field TEXT, old_value TEXT, new_value TEXT, reason TEXT)""",
        "CREATE INDEX event_entity ON event(kind, entity_id)",
        // 수정 불가 규칙을 화면이 아니라 데이터베이스에서 막는다.
        block("event_no_update", "BEFORE UPDATE ON event"),
        block("event_no_delete", "BEFORE DELETE ON event"),
        block("project_fixed", "BEFORE UPDATE OF id, name, purpose, start_date, created_at ON project"),
        block("project_no_delete", "BEFORE DELETE ON project"),
        block("goal_fixed", "BEFORE UPDATE ON goal"),
        block("goal_no_delete", "BEFORE DELETE ON goal"),
        block("job_fixed", "BEFORE UPDATE OF id, project_id, goal_id, what, created_at ON job"),
        block("job_no_delete", "BEFORE DELETE ON job"),
        block("issue_fixed", "BEFORE UPDATE OF id, job_id, problem, created_at ON issue"),
        block("issue_no_delete", "BEFORE DELETE ON issue"),
        block("log_fixed", "BEFORE UPDATE OF id, text, log_date, created_at ON log"),
        block("log_no_delete", "BEFORE DELETE ON log"),
    )

    /** 과제 마치기와 등록 취소. 새 열이 비어 있으면 진행 중이고 취소되지 않은 것이다. */
    private val V2 = listOf(
        "ALTER TABLE project ADD COLUMN closed_at INTEGER",
        "ALTER TABLE project ADD COLUMN closed_as TEXT CHECK(closed_as IN ('DONE','STOPPED'))",
        "ALTER TABLE goal ADD COLUMN canceled_at INTEGER",
        "ALTER TABLE job ADD COLUMN canceled_at INTEGER",
        "ALTER TABLE issue ADD COLUMN canceled_at INTEGER",
        "ALTER TABLE log ADD COLUMN canceled_at INTEGER",
        // V1 은 goal 의 모든 수정을 막았다. 내용은 계속 막고 취소만 허용한다.
        "DROP TRIGGER goal_fixed",
        block("goal_fixed", "BEFORE UPDATE OF id, project_id, text, created_at ON goal"),
    )

    /** 홈의 오늘 목표와, 이슈와 로그의 기한. 이슈 기한이 비어 있으면 등록일과 조치 완료일로 계산한다. */
    private val V3 = listOf(
        "ALTER TABLE issue ADD COLUMN action_due TEXT",
        "ALTER TABLE issue ADD COLUMN check_due TEXT",
        "ALTER TABLE log ADD COLUMN due_date TEXT",
        "ALTER TABLE log ADD COLUMN done_at INTEGER",
        """CREATE TABLE target(
            id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL CHECK(kind IN ('JOB','ISSUE','LOG')),
            ref_id INTEGER NOT NULL, day TEXT NOT NULL, created_at INTEGER NOT NULL, removed_at INTEGER)""",
        block("target_fixed", "BEFORE UPDATE OF id, kind, ref_id, day, created_at ON target"),
        block("target_no_delete", "BEFORE DELETE ON target"),
    )

    /** Job 의 계층. 비어 있으면 목표 바로 아래다. 옮기거나 복원할 때 상위의 번호가 더 클 수 있어 저장이 끝날 때 검사한다. */
    private val V4 = listOf(
        "ALTER TABLE job ADD COLUMN parent_id INTEGER REFERENCES job(id) DEFERRABLE INITIALLY DEFERRED",
        // 이름은 이력을 남기고 고칠 수 있다.
        "DROP TRIGGER job_fixed",
        block("job_fixed", "BEFORE UPDATE OF id, project_id, goal_id, created_at ON job"),
    )

    /** 일정 만들기에 쓰는 소요일(토·일 제외)과, 기한을 바꾸지 않을 Job 의 표시. */
    private val V5 = listOf(
        "ALTER TABLE job ADD COLUMN days INTEGER CHECK(days > 0)",
        "ALTER TABLE job ADD COLUMN due_fixed INTEGER NOT NULL DEFAULT 0 CHECK(due_fixed IN (0,1))",
    )

    /** steps[n] 을 적용하면 버전 n+1 이 된다. 새 버전은 여기 끝에 추가. */
    val steps: List<List<String>> = listOf(V1, V2, V3, V4, V5)
    val version: Int get() = steps.size

    /** 복원 시 넣는 순서(부모 먼저). 새 테이블은 끝에 추가. */
    val tables = listOf("project", "goal", "job", "job_link", "issue", "log", "event", "target")

    private fun block(name: String, on: String) =
        "CREATE TRIGGER $name $on BEGIN SELECT RAISE(ABORT, 'locked record'); END"
}
