package com.gwaje.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.BuildConfig
import com.gwaje.app.Screen
import com.gwaje.app.data.RuleException
import com.gwaje.app.data.Sample
import com.gwaje.app.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 과제 이력에는 그 과제에 속한 목표·Job·이슈·로그의 이력까지 함께 보여준다. */
private fun related(s: Snapshot, id: Long): (Event) -> Boolean {
    // 취소한 항목의 이력도 보여야 하므로 취소를 거르는 목록을 쓰지 않는다.
    val keys = buildSet {
        add(Kind.PROJECT.name to id)
        s.goals.filter { it.projectId == id }.forEach { add(Kind.GOAL.name to it.id) }
        s.jobs.filter { it.projectId == id }.forEach { add(Kind.JOB.name to it.id) }
        s.issues.filter { s.projectOf(it)?.id == id }.forEach { add(Kind.ISSUE.name to it.id) }
        s.logs.filter { s.projectOf(it)?.id == id }.forEach { add(Kind.LOG.name to it.id) }
    }
    return { (it.kind to it.entityId) in keys }
}

/** 이력에는 번호만 저장되므로 화면에서 이름을 찾아 붙인다. */
private fun nameOf(s: Snapshot, e: Event): String? = when (e.kind) {
    Kind.PROJECT.name -> s.project(e.entityId)?.name
    Kind.GOAL.name -> s.goal(e.entityId)?.text
    Kind.JOB.name -> s.job(e.entityId)?.what
    Kind.ISSUE.name -> s.issue(e.entityId)?.problem
    Kind.LOG.name -> s.log(e.entityId)?.text
    else -> null
}

@Composable
fun HistoryScreen(vm: AppViewModel) {
    var projectId by rememberSaveable { mutableStateOf<Long?>(null) }
    var events by remember { mutableStateOf<List<Event>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(vm.data) { events = withContext(Dispatchers.IO) { vm.repo.events() } }
    val scoped = remember(events, vm.data, projectId) {
        events?.let { e -> projectId?.let { id -> e.filter(related(vm.data, id)) } ?: e }
    }
    val shown = remember(scoped, query) {
        val q = query.trim()
        scoped?.filter { e -> q.isEmpty() || listOf(e.code, nameOf(vm.data, e), e.action, e.field, e.oldValue, e.newValue, e.reason).any { it?.contains(q, ignoreCase = true) == true } }
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
        // null 은 전체 이력이다.
        Picker("과제", vm.data.project(projectId), listOf<Project?>(null) + vm.data.projects.asReversed(), { if (it == null) "전체" else it.name }, placeholder = "전체") { projectId = it?.id }
        Spacer(Modifier.height(8.dp))
        Field("내용으로 찾기", query, { query = it })
        if (shown?.isEmpty() == true) Hint("해당하는 이력이 없습니다.", Modifier.padding(top = 12.dp))
        LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown.orEmpty(), key = { it.id }) { e ->
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CodeText(e.code)
                        Text(e.action, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Hint(e.at.formatTime())
                    }
                    // 등록 이력의 내용에는 이름이 이미 들어 있다.
                    if (e.action != "등록") nameOf(vm.data, e)?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    if (e.field != null) Text("${e.field}: ${e.oldValue ?: "없음"} → ${e.newValue ?: "없음"}")
                    else e.newValue?.let { Text(it) }
                    e.reason?.let { Text("사유: $it") }
                    Hint("앱 ${e.appVersion}")
                }
            }
        }
    }
}

private const val MAX_BACKUP = 50 * 1024 * 1024

@Composable
fun BackupScreen(vm: AppViewModel) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    LaunchedEffect(vm.data) { files = withContext(Dispatchers.IO) { vm.repo.autoBackups() } }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.save<Unit>("백업 파일을 저장했습니다.") { repo ->
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw RuleException("파일을 쓸 수 없습니다.")
            out.use { it.write(repo.exportJson().toByteArray()) }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.save<String>("백업 파일을 읽었습니다.", { pending = it }) {
            val input = context.contentResolver.openInputStream(uri) ?: throw RuleException("파일을 읽을 수 없습니다.")
            val bytes = input.use { it.readBytes() }
            if (bytes.size > MAX_BACKUP) throw RuleException("백업 파일이 너무 큽니다.")
            bytes.decodeToString()
        }
    }

    Page {
        Text("데이터는 이 휴대폰에만 저장됩니다. 휴대폰 분실, 초기화, 앱 삭제에 대비해 백업 파일을 다른 곳에 보관하세요.")
        SaveButton("백업 파일 내보내기", !vm.busy) { export.launch("gwaje-${vm.today}.json") }
        OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }, enabled = !vm.busy,
            shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("백업 파일에서 복원") }
        SectionTitle("자동 백업 ${files.size}")
        Hint("앱이 데이터 구조를 바꾸기 전과 복원하기 전에 자동으로 만듭니다. 앱을 지우면 함께 사라집니다.")
        files.forEach { f ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(f.name.substringBeforeLast('-')); Hint(f.lastModified().formatTime()) }
                    PillButton(onClick = { vm.save<String>("백업 파일을 읽었습니다.", { pending = it }) { f.readText() } }, enabled = !vm.busy) { Text("복원") }
                }
            }
        }
    }
    pending?.let { text ->
        Confirm("이 백업으로 되돌릴까요?", "복원", { pending = null }, enabled = !vm.busy, onConfirm = {
            pending = null
            vm.save<Unit>("복원했습니다.") { it.restore(text) }
        }) { Text("현재 데이터는 모두 백업 시점의 내용으로 바뀝니다. 바꾸기 전 상태는 자동 백업에 남습니다.") }
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val context = LocalContext.current
    Page {
        SectionTitle("관리")
        Panel({ vm.push(Screen.ManageProjects) }) {
            Text("과제 관리", style = MaterialTheme.typography.titleMedium)
            Hint("과제 마치기와 삭제, 지난 과제 보기와 다시 진행")
        }
        Panel({ vm.push(Screen.History) }) {
            Text("이력 관리", style = MaterialTheme.typography.titleMedium)
            Hint("전체 또는 과제별 변경 이력과 검색")
        }
        SectionTitle("화면")
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("색각 이상용 색", style = MaterialTheme.typography.titleMedium)
                    Hint("지연, 진행, 대기, 완료를 구분하기 쉬운 색으로 바꿉니다.")
                }
                Switch(checked = vm.safeColors, onCheckedChange = { vm.chooseSafeColors(it) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(JobStatus.LATE, JobStatus.ACTIVE, JobStatus.WAITING, JobStatus.DONE).forEach { StatusBadge(it) }
                WarnText("오늘")
            }
        }
        SectionTitle("알림")
        Text("이슈 경고를 하루 한 번, 오전 9시 무렵에 알립니다. 휴대폰 절전 상태에 따라 늦어질 수 있습니다.")
        OutlinedButton(shape = RoundedCornerShape(8.dp), onClick = {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { Text("휴대폰 알림 설정 열기") }
        SectionTitle("경고 기준")
        Text("조치 기한이 지났을 때 (기본 문제점 등록 후 ${ACTION_LIMIT_DAYS}일)")
        Text("확인 기한이 지났을 때 (기본 조치 완료 후 ${CHECK_LIMIT_DAYS}일)")
        SectionTitle("앱 정보")
        Text("버전 ${BuildConfig.VERSION_NAME}")
        // 실제 기록과 섞이지 않게 시험용 앱에서만 보인다.
        if (BuildConfig.DEBUG) {
            SectionTitle("시험")
            Hint("하위 Job, 흐름도 편집, 일정 만들기를 시험할 가상 과제를 하나 만듭니다. 고칠 곳은 Job 이름에 적혀 있습니다.")
            OutlinedButton(shape = RoundedCornerShape(8.dp), enabled = !vm.busy, onClick = {
                vm.save<Long>("예제 과제를 만들었습니다.", { vm.push(Screen.ProjectDetail(it)) }) { Sample.create(it, vm.today) }
            }) { Text("예제 과제 만들기") }
        }
    }
}

@Composable
fun HelpScreen() = Page {
    listOf(
        "시작하기" to "현황에서 과제를, 과제에서 목표를, 목표에서 Job을, Job에서 이슈와 To do, 로그를 ＋ 버튼으로 등록합니다. 홈의 ＋ 버튼으로는 과제 없이 To do와 로그를 바로 쓸 수 있습니다.",
        "홈 화면" to "Job, 이슈, To do를 오늘의 할 일, 지연, 1주 이내, 1달 이내로 나눠 셉니다. 숫자를 누르면 목록이 열리고, 항목을 열어 기한을 바꾸거나 '오늘 목표로 설정'을 누릅니다.",
        "오늘 목표" to "오늘 마감인 업무는 자동으로 들어갑니다. 끝내지 못한 목표는 다음 날 지연으로 넘어가며, 끝내거나 다시 오늘 목표로 정하거나 기한을 바꾸면 빠집니다.",
        "To do와 로그" to "To do는 기한까지 할 일이고 '완료'를 누를 수 있습니다. 로그는 한 일의 기록입니다. 로그 화면의 'To do로 바꾸기'로 기한을 넣을 수 있습니다. Job 완료는 로그로만 합니다.",
        "고칠 수 있는 것" to "Job, 이슈, To do의 기한(사유 필수), Job의 이름과 상위, 선후 관계, 이슈의 조치와 확인, To do와 로그의 연결 대상. 나머지는 등록 후 고칠 수 없습니다.",
        "과제명을 바꾸려면" to "로그가 없으면 과제를 삭제하고, 있으면 과제를 마친 뒤 새로 등록합니다. 둘 다 설정의 '과제 관리'에서 하며, 기록도 그곳의 '지난 과제'에서 볼 수 있습니다.",
        "과제 마치기" to "설정의 '과제 관리'에서 합니다. 완료한 Job이나 로그가 있는 과제에는 '마치기'가, 없는 과제에는 '삭제'가 나옵니다. 남은 Job과 이슈가 없으면 완료, 있으면 중단으로 기록합니다. 마친 과제는 같은 화면의 '지난 과제'에서 다시 진행할 수 있습니다.",
        "잘못 등록했을 때" to "Job은 상세 화면 아래의 '삭제'를, 이슈, To do, 로그는 '등록 취소'를, 달성목표는 과제 화면의 '목표 관리'에서 '취소'를 누릅니다. 진행률과 경고에서 빠지고 기록은 남습니다. 목표는 '목표 관리'에서, 나머지는 목표 화면 요약의 '취소한 항목'이나 To do·로그 탭의 '취소한 항목'에서 되돌릴 수 있습니다.",
        "Job 완료" to "Job 화면의 '로그 쓰고 완료'를 누르거나, 로그를 쓸 때 완료 스위치를 켭니다. 잘못 완료했으면 Job 화면 아래의 '완료 되돌리기'를 누르고, 새 로그로 다시 완료합니다.",
        "큰 Job 나누기" to "Job 화면의 'Job 편집'이나 흐름도의 '편집'에서 '하위로 나누기'를 누르고 한 줄에 하나씩 씁니다. 하위 Job도 다시 나눌 수 있습니다. 하위를 모두 완료하면 상위도 완료되고, 상위의 기한은 남은 하위 가운데 가장 늦은 기한입니다. 진행률과 홈에는 하위가 없는 Job만 셉니다.",
        "흐름도 편집" to "흐름도에서 '편집'을 누르고 Job을 누르면 이전·다음 Job 추가, 하위로 나누기, 관계 연결·해제, 이름 수정, 다른 상위로 옮기기, 삭제를 할 수 있습니다. 하위가 있는 Job은 편집을 끝낸 뒤 누르면 그 안의 흐름도가 열립니다.",
        "일정 만들기" to "타임라인의 '일정 만들기'에서 Job마다 소요일을 넣으면 선후 관계 순서대로 새 기한을 계산해 보여줍니다. 사유를 쓰고 확인해야 기한이 바뀝니다. 토·일요일은 빼고 세며 공휴일은 빼지 않습니다. 소요일이 없거나 '납기 고정'을 켠 Job의 기한은 바뀌지 않습니다. 일정이 바뀌면 다시 만들면 됩니다.",
        "순차와 병행" to "Job을 등록할 때 먼저 끝나야 하는 이전 Job을 모두 고릅니다. 이전 Job이 같은 Job끼리는 동시에 진행할 수 있습니다. 이전 Job이 끝나지 않아도 완료할 수는 있으며, 이때 확인 창에서 알려줍니다. 등록한 뒤에는 흐름도에서 먼저 할 Job을 길게 누르고 다음에 할 Job을 누르면 연결됩니다. 해제하려면 '편집'을 누르고 연결선을 누른 뒤 아래의 '연결 해제'를 누릅니다. 편집 메뉴의 '관계 연결·해제'로도 할 수 있습니다. 상위가 같은 Job끼리만 연결합니다. 상위 Job이 기다리면 하위도 기다립니다.",
        "Job 상태" to "대기는 이전 Job이 남은 상태, 진행은 시작할 수 있는 상태, 지연은 기한이 지난 상태입니다.",
        "화면 순서" to "현황에서 과제를, 과제에서 목표를, 목표에서 Job을 누릅니다. 목표 화면에는 그 목표의 Job만 나오고, 이슈와 To do, 로그는 Job 화면에 있습니다. 목적과 시작일은 과제 화면의 '과제 정보'를 누르면 나옵니다.",
        "목표의 네 가지 보기" to "요약은 급한 순서의 Job 목록, 흐름도는 순서와 병행, 타임라인은 기간과 지연, 보드는 상태별 Job을 볼 때 씁니다. 타임라인은 큰 Job만 먼저 보여줍니다. 이름을 누르면 하위를 펼치거나 접고, 막대를 누르면 그 Job이 열립니다.",
        "색의 뜻" to "빨강은 기한이 지난 것, 노랑은 오늘 마감과 주의, 파랑은 지금 할 수 있는 것, 초록은 완료, 회색은 대기와 취소입니다. 버튼에는 색을 쓰지 않습니다. 색을 구분하기 어려우면 설정에서 '색각 이상용 색'을 켜세요.",
        "추적" to "모든 등록과 변경은 지울 수 없는 이력으로 남습니다. 설정의 '이력 관리'에서 과제나 내용으로 찾을 수 있습니다. 이력에는 항목을 정확히 가리키도록 J-003 같은 번호를 함께 보여줍니다.",
    ).forEach { (t, b) -> SectionTitle(t); Text(b) }
}
