# 과제 마치기, 등록 취소, 완료 되돌리기 구현 계획

> **작업자용:** superpowers:executing-plans 또는 superpowers:subagent-driven-development로 과업 순서대로 진행한다. 체크박스로 진행을 표시한다.

**목표:** 기록을 지우지 않고 과제를 마치고, 잘못 등록한 항목을 취소하고, Job 완료를 되돌릴 수 있게 한다.

**구조:** 버전 2 단계로 상태 시각 열을 추가한다. 제외 규칙은 `Snapshot`과 `Rules` 한 곳에 두고, `Repo`는 트랜잭션 안에서 같은 규칙으로 검사한다. 화면은 상태에 맞는 버튼 하나만 보여준다.

**기술:** Kotlin 2.2.20, Jetpack Compose, SQLite, JUnit 4, Robolectric 4.14.1

**설계:** [2026-12-25-close-cancel-undo-design.md](../specs/2026-12-25-close-cancel-undo-design.md)

## 공통 조건

- 과제 삭제는 숨김, Job 완료는 `addLog`로만, 기한 변경은 사유 필수.
- `Schema.kt`의 V1은 고치지 않는다. 데이터 변경과 이력은 같은 `tx`에 넣는다.
- 화면마다 상태 변경 버튼은 하나. 종류를 고르게 하지 않는다.
- `applicationId`와 번호 앞글자는 바꾸지 않는다. `versionCode`는 정식 배포 때 올린다.
- 이 폴더는 git 저장소가 아니다. 커밋 대신 시작 전에 `app/src`와 `docs`를 프로젝트 밖에 복사하고, 과업마다 전체 테스트를 통과시킨다.

시험 명령 (PowerShell, 이하 **전체 테스트**):

```powershell
$env:JAVA_HOME="$env:ProgramFiles\Android\Android Studio\jbr"; $env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"; .\gradlew.bat testDebugUnitTest --console=plain
```

## 놓치기 쉬운 것

1. 취소한 항목의 이력이 과제 '변경 이력'에서 사라지면 안 된다 → 과업 4
2. 취소한 Job을 거쳐 순환하는 연결을 만든 뒤 취소를 되돌리면 안 된다 → 과업 3
3. 버전 1 백업을 버전 2 앱에서 복원할 수 있어야 한다 → 과업 1
4. 확인 창을 연 사이 상태가 바뀌어도 저장 시점의 상태로 완료와 중단을 정한다 → 과업 3
5. 마친 과제의 이슈가 휴대폰 알림에 나오면 안 된다 → 과업 2

---

### 과업 1: 버전 2 데이터 구조

**파일:** 수정 `data/Schema.kt`, `domain/Models.kt`, `data/Repo.kt`(`snapshot`), `RepoTest.kt`. 생성 `app/src/test/java/com/gwaje/app/UpgradeTest.kt`

**제공:**
- `enum class CloseKind(val label: String) { DONE("완료"), STOPPED("중단") }`
- `Project.closedAt: Long? = null`, `Project.closedAs: CloseKind? = null`, `Project.ended: Boolean` (삭제 또는 마침)
- `Goal`, `Job`, `Issue`, `LogEntry`에 `canceledAt: Long? = null`, `canceled: Boolean`. 기존 시험이 위치 인자로 생성하므로 새 인자는 모두 끝에 둔다.

- [ ] **1. 실패하는 시험 작성** (`UpgradeTest`, `RepoTest`와 같은 Robolectric 설정)
  - `upgradeKeepsV1Data`: `gwaje.db`를 `Db.migrate(db, 0, 1)`과 `version = 1`로 만들고 테이블마다 한 행을 넣는다. `Db`로 연다.
    - `db.version == 2`, 모든 V1 열 값이 그대로, 새 열은 모두 `null`, `업데이트전-v1` 백업 파일 1개
  - `v1BackupRestores`: V1 데이터베이스를 `Backup.dump(db, 1, "1.0.0")`한 JSON을 V2 `Repo.restore`로 복원하면 과제, 목표, Job, 이슈, 로그 수와 내용이 같다.
  - `goalTextStillLocked`: V2에서 `UPDATE goal SET text='x'`는 `locked`로 거부되고, `UPDATE goal SET canceled_at=1`은 성공한다.
- [ ] **2. 전체 테스트로 실패 확인**
- [ ] **3. `Schema.kt`에 V2를 추가하고 `steps = listOf(V1, V2)`로 바꾼다**

```kotlin
private val V2 = listOf(
    "ALTER TABLE project ADD COLUMN closed_at INTEGER",
    "ALTER TABLE project ADD COLUMN closed_as TEXT CHECK(closed_as IN ('DONE','STOPPED'))",
    "ALTER TABLE goal ADD COLUMN canceled_at INTEGER",
    "ALTER TABLE job ADD COLUMN canceled_at INTEGER",
    "ALTER TABLE issue ADD COLUMN canceled_at INTEGER",
    "ALTER TABLE log ADD COLUMN canceled_at INTEGER",
    "DROP TRIGGER goal_fixed",
    block("goal_fixed", "BEFORE UPDATE OF id, project_id, text, created_at ON goal"),
)
```

- [ ] **4. 모델 필드를 추가하고 `Repo.snapshot()`이 새 열을 읽게 한다**
- [ ] **5. `RepoTest`에서 버전 1을 전제한 두 곳을 고친다.** `"\"schema\":1"`은 `"\"schema\":${Schema.version}"`으로, 가상 업데이트의 `steps[1]`은 `steps.last()`로, 백업의 버전은 `Schema.version`으로 바꾼다. 항목 수 45는 유지한다.
- [ ] **6. 전체 테스트 통과 확인**

### 과업 2: 제외 규칙

**파일:** 수정 `domain/Models.kt`, `domain/Rules.kt`, `RulesTest.kt`

**제공 (`Snapshot`):**
- `activeProjects`: `!ended`. `deletedProjects`는 `pastProjects`(`ended`, 마치거나 삭제한 시각의 최신순)로 바꾼다.
- `goalsOf`, `jobsOf`, `issuesOfJob`, `issuesOf`, `predsOf`, `succsOf`, `logsOf`: 취소한 항목 제외. `issuesOf`는 취소한 Job의 이슈도 제외. `links`는 거르지 않는다.
- `canceledGoalsOf(projectId)`, `canceledJobsOf(projectId)`, `canceledIssuesOf(projectId)`, `canceledLogsOf(projectId)`, `canceledFreeLogs`
- `activeIssues`: 끝난 과제, 취소한 Job, 취소한 이슈 제외. `activeLogs`: 삭제한 과제와 취소한 로그만 제외하고 마친 과제의 로그는 포함.
- `isReadOnly(projectId)`: `ended`. `locked(job: Job)`, `locked(issue: Issue)`, `locked(log: LogEntry)`: 자신, 상위 항목, 과제 중 하나라도 취소되거나 끝났으면 `true`

**제공 (`Rules`):**
- `data class CloseCheck(val openJobs: Int, val openIssues: Int, val doneJobs: Int) { val kind: CloseKind }`
- `fun closeCheck(s: Snapshot, projectId: Long): CloseCheck`
- `fun canDelete(s: Snapshot, projectId: Long): Boolean`: 완료한 Job이 없고 `logsOf`가 비었음

- [ ] **1. 실패하는 시험 작성** (`RulesTest`)
  - `canceledJobLeavesProgress`: Job 2개 중 1개 완료, 1개 취소 → `total == 1`, `percent == 100`
  - `canceledPredDoesNotBlock`: A(미완료, 취소) → B → B는 `ACTIVE`, `links` 수는 그대로
  - `noWarningWhenCanceledOrClosed`: 10일 된 이슈가 이슈 취소, Job 취소, 과제 마침일 때 각각 `warnings`가 비어 있음
  - `closeKind`: 완료 1·남은 Job 0·열린 이슈 0 → `DONE`. 남은 Job 1 → `STOPPED`. 완료한 Job의 이슈 1개 열림 → `STOPPED`. 전부 취소 → `STOPPED`
  - `canDelete`: Job만 있음 → `true`. 로그 1개 → `false`. 그 로그를 취소 → `true`
  - `closedProjectLogsStay`: 마친 과제의 로그는 `activeLogs`에 있고, 삭제한 과제의 로그는 없음
- [ ] **2. 전체 테스트로 실패 확인**
- [ ] **3. 위 인터페이스 구현.** `deletedProjects`를 쓰는 `DeletedScreen`은 이 과업에서 `pastProjects`로 이름만 맞춰 컴파일되게 한다.
- [ ] **4. 전체 테스트 통과 확인**

### 과업 3: 저장 기능

**파일:** 수정 `data/Repo.kt`. 생성 `app/src/test/java/com/gwaje/app/LifecycleTest.kt`

**제공:**
- `closeProject(id: Long, reason: String): CloseKind`
- `reopenProject(id: Long, reason: String)`
- `cancel(kind: Kind, id: Long, reason: String)`, `uncancel(kind: Kind, id: Long, reason: String)` (`GOAL`, `JOB`, `ISSUE`, `LOG`)
- `undoComplete(jobId: Long, reason: String)`

판단은 `tx` 안에서 `snapshot()`을 읽어 과업 2의 규칙으로 한다. 이력의 `action`은 `완료`, `중단`, `다시 진행`, `등록 취소`, `취소 되돌리기`, `완료 되돌리기`이고, 사유는 `reason`에 넣는다.

| 거부하는 경우 | 메시지 |
| --- | --- |
| 기록이 있는 과제 삭제 | 기록이 있는 과제는 삭제할 수 없습니다. '과제 마치기'를 사용하세요. |
| 마친 과제 변경 | 마친 과제는 조회만 할 수 있습니다. |
| 취소한 항목 변경 | 취소한 항목은 조회만 할 수 있습니다. |
| 완료된 Job 취소 | 완료를 먼저 되돌리세요. |
| Job이 남은 목표 취소 | 이 목표의 Job을 먼저 취소하세요. |
| 완료 처리한 로그 취소 | Job 완료를 먼저 되돌리세요. |
| 취소한 목표의 Job 되돌리기 | 달성목표의 취소를 먼저 되돌리세요. |
| 완료되지 않은 Job 되돌리기 | 완료된 Job이 아닙니다. |
| 사유 없음 | `required`의 기존 형식: `중단 사유`, `다시 진행 사유`, `취소 사유`, `되돌리는 사유` |

- [ ] **1. 실패하는 시험 작성** (`LifecycleTest`, 시험마다 새 데이터베이스)
  - `closeDone`: 완료한 Job만 있으면 빈 사유로 `DONE`, 이력 `완료`
  - `closeStoppedNeedsReason`: 남은 Job이 있으면 빈 사유는 `중단 사유`로 거부되고 상태 변화 없음, 사유가 있으면 `STOPPED`
  - `closedIsReadOnlyUntilReopened`: `createJob`, `addLog`, `deleteProject`, `undoComplete`가 거부되고 `reopenProject` 뒤에는 `addLog` 성공
  - `deleteOnlyWithoutRecords`: 로그가 있으면 거부, Job만 있으면 성공
  - `cancelJobRules`: 완료된 Job 거부. 취소한 Job에 `changeDue`, `link`, `createIssue`, `addLog` 거부. 되돌리면 원래 이슈가 `activeIssues`에 다시 있음
  - `cancelGoalRules`: Job이 있으면 거부, Job 취소 뒤 성공, 목표가 취소된 동안 `createJob`과 Job `uncancel` 거부
  - `cancelIssueAndLog`: 취소한 이슈의 `saveAction`과 취소한 로그의 `linkLog` 거부. 완료 처리한 로그는 취소 거부
  - `cycleThroughCanceledJob`: A→B→C에서 B를 취소한 뒤 `link(C, A)`는 `순환`으로 거부
  - `undoCompleteKeepsHistory`: `completedAt`과 `completedLogId`가 `null`, 로그는 남음, 이력의 `oldValue`에 이전 로그 번호와 완료 시각, `reason` 있음. 새 `addLog(..., completeJob = true)`로 다시 완료됨
  - `reasonsRequired`: 다섯 기능(완료 마치기 제외)에 빈 사유를 넣으면 거부되고 이력이 늘지 않음
- [ ] **2. 전체 테스트로 실패 확인**
- [ ] **3. 구현.** `writable`에 마친 과제 검사를 넣고, Job을 바꾸는 모든 경로는 과제와 Job 취소 여부를 함께 보는 `writableJob(db, jobId)`를 거친다. `createJob`은 취소한 목표도 거부한다.
- [ ] **4. 전체 테스트 통과 확인**

### 과업 4: 화면

**파일:** 수정 `ui/Common.kt`, `ProjectScreens.kt`, `JobScreens.kt`, `IssueScreens.kt`, `LogScreens.kt`, `HomeScreen.kt`, `MoreScreens.kt`, `AppRoot.kt`

**제공 (`Common.kt`):**
- `ReasonDialog(title: String, confirm: String, message: String, required: Boolean, busy: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit)`. 필수인데 비어 있으면 확인 버튼을 끈다.
- `Confirm`의 닫는 버튼 문구를 모든 대화상자에서 `닫기`로 바꾼다.
- `JobRow`, `IssueRow`, `LogRow`: 취소한 항목이면 상태와 경고 대신 `취소됨` 표시

- [ ] **1. 과제 화면.** 맨 아래 버튼은 `ended`면 `다시 진행`(삭제한 과제는 버튼 없음), `Rules.canDelete`면 `과제 삭제`, 아니면 `과제 마치기`. 마치기 창은 제목 `P-001 과제를 마칠까요?`, 본문 `완료로 기록합니다.` 또는 `Job 2개, 이슈 1개가 남아 중단으로 기록합니다.`(남은 것이 없는데 중단이면 `완료한 Job이 없어 중단으로 기록합니다.`), 중단일 때만 사유 칸을 보인다.
- [ ] **2. 목표 줄.** 누르면 `G-001 등록 취소` 창. 읽기 전용이면 누를 수 없다.
- [ ] **3. 취소한 항목.** 하나라도 있으면 `취소한 항목 N` 한 줄. 누르면 목표, Job, 이슈, 로그 순으로 펼친다. Job, 이슈, 로그는 상세 화면으로, 목표는 `취소 되돌리기` 창으로 간다.
- [ ] **4. Job, 이슈, 로그 상세.** `locked`면 등록, 기한, 조치, 연결 조작을 숨긴다. 맨 아래 버튼은 설계의 버튼 표를 따른다. 과제나 상위 항목 때문에 잠겼으면 버튼을 숨긴다. Job을 완료 처리한 로그에도 버튼을 숨긴다.
- [ ] **5. 확인 창 안내.** Job 취소는 이후 Job이 있으면 `더 이상 이 Job을 기다리지 않는 Job: J-003`을 보인다. 완료 되돌리기는 `이미 완료된 이후 Job: J-003`을 보인다. 로그 완료 창은 `되돌리려면 사유가 필요합니다.`로 바꾼다.
- [ ] **6. 홈과 로그 탭.** 홈의 마감 Job은 `activeProjects`의 `jobsOf`에서, 미연결 로그는 `activeLogs`에서 가져온다. 로그 탭 맨 아래에 `취소한 로그 N`을 둔다.
- [ ] **7. 지난 과제와 이력.** 메뉴와 제목을 `지난 과제`로 바꾸고 완료, 중단, 삭제 표시와 시각을 보인다. `related()`는 취소 여부와 관계없이 `s.goals`, `s.jobs`, `s.issues`, `s.logs`에서 과제에 속한 항목을 모두 찾는다.
- [ ] **8. 도움말.** 과제 마치기, 등록 취소, 완료 되돌리기를 설명하고 '완료는 되돌릴 수 없습니다'와 '삭제된 과제' 문구를 고친다.
- [ ] **9. 확인.** 전체 테스트와 `assembleDebug` 성공. `Grep "삭제된 과제|되돌릴 수 없"`으로 남은 옛 문구를 점검한다.

### 과업 5: 휴대폰 검증과 문서

**파일:** 수정 `docs/design.md`, `CLAUDE.md`(시험 목록), `README.md`(해당 문구가 있을 때)

- [ ] **1. 덮어 설치.** Galaxy S22의 버전 1 시험용 앱에 `adb install --user 0 -r`로 설치한다. 기존 과제, Job 2개, 이슈, 로그가 그대로이고 '백업과 복원'에 `업데이트전-v1`이 있는지 확인한다.
- [ ] **2. 화면 시험.** 완료 되돌리기 → 새 로그로 다시 완료 → Job 취소와 되돌리기 → 이슈 취소 시 홈 경고 사라짐 → 중단으로 마치기 → 다시 진행 → 완료로 마치기 → 지난 과제 표시 → 과제 변경 이력에 취소한 항목 포함.
- [ ] **3. 오류 기록 확인.** `adb logcat -d -b crash`에 `gwaje`가 없어야 한다. 휴대폰에 만든 임시 파일을 지운다.
- [ ] **4. `design.md` 갱신.** 버전 2 열, 버튼 표, 동작 규칙, 시험 결과를 반영하고 미결정 3번과 4번을 '결정과 이유'로 옮긴다. '완료는 되돌릴 수 없다'는 문장을 고친다.
