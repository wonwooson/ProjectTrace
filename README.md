# 과제관리 앱 빌드 가이드 (Windows, Android Studio)

## 준비물
- Android Studio (2025년 하반기 이후 버전 권장). JDK는 따로 설치하지 않아도 됩니다.
- Android 8.0 이상 휴대폰과 USB 케이블
- 첫 빌드는 인터넷 연결이 필요합니다.

## 1. 프로젝트 열기
1. ZIP을 `C:\Users\<사용자>\AndroidStudioProjects\` 에 풉니다.
2. Android Studio에서 **File > Open**을 누르고 `ProjectTrace` 폴더를 선택합니다. 바로 안에 `settings.gradle.kts`가 보이는 폴더여야 합니다.
3. "Trust Project"가 나오면 신뢰를 선택합니다.
4. 아래쪽에 Sync가 끝날 때까지 기다립니다. 처음에는 필요한 파일을 내려받습니다.
5. SDK 설치 안내가 나오면 **Install missing platform(s)** 를 누릅니다. 안내가 없으면 Tools > SDK Manager에서 **Android API 36**을 설치합니다.
6. "AGP Upgrade" 제안은 첫 빌드가 성공할 때까지 받지 마세요. 버전 조합이 바뀝니다.

## 2. 규칙 시험 실행 (선택)
Android Studio의 Terminal에서:

    .\gradlew.bat testDebugUnitTest

`BUILD SUCCESSFUL`이면 경고 기준일, 진행률, 선후 관계 계산이 정상입니다.

## 3. 휴대폰에서 시험 실행
1. 휴대폰 설정 > 휴대전화 정보 > 소프트웨어 정보에서 **빌드번호를 7번** 누릅니다.
2. 설정 > 개발자 옵션에서 **USB 디버깅**을 켭니다.
3. USB로 연결하고 휴대폰에 뜨는 디버깅 허용 창에서 허용을 누릅니다.
4. Android Studio 위쪽에서 휴대폰을 선택하고 **Run(▶)** 을 누릅니다.

"과제관리 시험"이라는 이름으로 설치됩니다. 실제 사용할 앱과 데이터가 분리됩니다.

## 4. 실제 사용할 APK 만들기
PowerShell에서:

    powershell -ExecutionPolicy Bypass -File C:\ProjectTrace\tools\release.ps1

1. 처음 실행하면 서명 키를 `C:\Users\<사용자>\ProjectTrace-key\release.jks`에 만듭니다. 새 비밀번호를 두 번 입력합니다. 화면에는 `*`로 보입니다.
2. 전체 시험을 돌린 뒤 `app/build/outputs/apk/release/ProjectTrace-<버전>.apk`를 만듭니다.
3. 이 APK를 휴대폰에 설치합니다. "과제관리"라는 이름으로, 시험용 앱과 따로 설치됩니다.

비밀번호는 어디에도 저장하지 않으므로 만들 때마다 입력합니다.

> **서명 키와 비밀번호를 반드시 따로 보관하세요.** 업데이트는 같은 키로 서명해야 합니다.
> 키를 잃어버리면 앱을 지우고 새로 설치해야 하며, 앱을 지우면 데이터도 사라집니다.

## 5. 기능을 개선해 업데이트할 때
1. 앱의 ⋮ > 백업과 복원에서 백업 파일을 내보냅니다.
2. `app/build.gradle.kts`에서 `versionCode`를 1 올리고 `versionName`을 바꿉니다.
3. 4번의 스크립트로 APK를 만들어 기존 앱 위에 설치합니다. 앱을 먼저 지우지 마세요.

데이터 구조를 바꿀 때는 `data/Schema.kt`의 기존 단계(V1)를 고치지 말고 목록 끝에 새 단계를 추가합니다.
앱이 다음 실행 때 자동 백업을 만든 뒤 순서대로 적용합니다. `applicationId`는 바꾸지 마세요.

## 문제가 생기면
| 증상 | 조치 |
|---|---|
| `Unsupported class file major version` 또는 Java 버전 오류 | Settings > Build, Execution, Deployment > Build Tools > Gradle > **Gradle JDK**를 17 또는 21로 선택 |
| `SDK location not found` | Tools > SDK Manager에서 SDK 설치 후 다시 Sync |
| `Could not resolve ...` | 회사망의 프록시·방화벽 확인. `dl.google.com`, `repo.maven.apache.org`, `plugins.gradle.org`, `services.gradle.org` 접속 필요 |
| 휴대폰이 목록에 없음 | 데이터 전송용 케이블인지, USB 디버깅을 허용했는지, 제조사 USB 드라이버가 있는지 확인 |
| `App not installed` | 다른 키로 서명한 같은 앱이 있는 경우. 백업 후 기존 앱을 지우고 설치 |
| 코드 오류로 빌드 실패 | Build 창의 첫 번째 빨간 오류(`e:`로 시작하는 줄)를 복사해 Claude에게 전달 |

## 코드 위치 (`app/src/main/java/com/gwaje/app`)
- `domain/Rules.kt`: 상태, 진행률, 7일/5일 경고, 선후 관계 계산
- `data/Schema.kt`, `Db.kt`, `Repo.kt`: 저장 구조, 데이터 이전, 백업, 변경 이력
- `ui/StatusScreen.kt`: 현황(과제 요약)
- `ui/GoalScreen.kt`: 목표 화면과 4가지 보기
- `ui/*Screens.kt`: 나머지 화면
- `WarningWorker.kt`: 하루 한 번 경고 알림
