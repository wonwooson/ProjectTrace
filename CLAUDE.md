# 과제관리 앱 (ProjectTrace)

한 사람이 휴대폰 한 대에서 쓰는 과제 관리 안드로이드 앱. Kotlin, Jetpack Compose, SQLite.
데이터 구조, 화면, 동작 규칙, 결정 이유, 미결정 사항은 `docs/design.md`에 있다. 작업 전에 관련 부분을 읽는다.

## 반드시 지킬 규칙
1. 과제 삭제는 숨김이다. 하위 Job, 이슈, 로그와 이력을 지우지 않는다.
2. Job 완료는 로그 등록으로만 한다. 별도의 완료 버튼을 만들지 않는다. 하위가 있는 Job만 예외로, 하위가 모두 끝나면 완료로 표시한다.
3. Job 기한 변경에는 사유가 필수다. 이전 기한, 새 기한, 사유, 시각을 이력에 남긴다.

## 변경할 때 지킬 것
- 위 세 규칙을 바꾸는 요청이면 먼저 사용자에게 확인한다.
- `docs/design.md`의 미결정 사항은 답을 받기 전까지 현재 동작을 유지한다.
- 저장 기능은 `Repo.kt`에 추가하고, 데이터 변경과 이력 기록을 같은 트랜잭션에 넣는다.
- 데이터 구조는 `Schema.kt`의 `steps` 끝에 새 단계로만 추가하고, 이전 버전 데이터로 시험한다. 기존 단계는 고치지 않는다.
- `applicationId`(`com.gwaje.app`)와 번호 앞글자 P, G, J, I, L은 바꾸지 않는다.
- 배포할 때 `versionCode`를 1 올리고 같은 서명 키를 쓴다. 서명 키와 비밀번호는 저장소에 넣지 않는다. 정식 APK는 비밀번호가 필요하므로 사용자가 `tools/release.ps1`을 실행한다.

## 빌드와 시험
JDK 17 또는 21과 Android SDK 36이 필요하다. Windows에서는 `.\gradlew.bat`을 쓴다.

```bash
./gradlew testDebugUnitTest   # RulesTest, RepoTest, LifecycleTest, HierarchyTest, ScheduleTest, HomeTest, UpgradeTest, PaletteTest
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```
