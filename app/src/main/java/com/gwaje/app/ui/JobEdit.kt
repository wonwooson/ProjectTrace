@file:OptIn(ExperimentalMaterial3Api::class)

package com.gwaje.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.Screen
import com.gwaje.app.domain.*

private enum class JobEdit { MENU, RENAME, MOVE, CANCEL }

/** Job 하나를 고치는 메뉴. 흐름도 편집과 Job 화면이 같이 쓴다. [onLink] 는 흐름도에서만 있다. */
@Composable
fun JobEditSheet(vm: AppViewModel, job: Job, onLink: (() -> Unit)? = null, onDismiss: () -> Unit) {
    val s = vm.data
    val group = s.isGroup(job.id)
    // 하위가 모두 끝난 상위는 잠그지 않는다. 하위를 더 넣을 수 있다.
    val finished = job.done && !group
    var step by rememberSaveable { mutableStateOf(JobEdit.MENU) }
    when (step) {
        JobEdit.MENU -> ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                Text(job.what, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                @Composable
                fun item(name: String, desc: String, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 10.dp)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    Hint(desc)
                }
                if (!job.done) item("이전 Job 추가", "이 Job을 시작하기 전에 할 일") { onDismiss(); vm.push(Screen.NewJob(job.goalId, job.parentId, succId = job.id)) }
                item("다음 Job 추가", "이 Job이 끝나면 할 일") { onDismiss(); vm.push(Screen.NewJob(job.goalId, job.parentId, job.id)) }
                if (!finished) item(if (group) "하위 Job 추가" else "하위로 나누기", "실행할 수 있는 크기의 Job으로 나누기") { onDismiss(); vm.push(Screen.SplitJob(job.id)) }
                if (onLink != null) item("관계 연결·해제", "이 Job 다음에 할 Job을 흐름도에서 고르기") { onDismiss(); onLink() }
                if (!finished) item("이름 수정", "이전 이름은 이력에 남습니다") { step = JobEdit.RENAME }
                item("다른 상위로 옮기기", "하위 Job도 함께 옮깁니다") { step = JobEdit.MOVE }
                if (finished) Hint("완료한 Job은 완료를 되돌려야 나누거나 고치거나 삭제할 수 있습니다.", Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
                else item("삭제", "등록을 취소합니다. 기록은 남고 되돌릴 수 있습니다") { step = JobEdit.CANCEL }
            }
        }
        JobEdit.RENAME -> {
            var text by rememberSaveable { mutableStateOf(job.what) }
            Confirm("이름 수정", "저장", onDismiss, enabled = text.isNotBlank() && text.trim() != job.what && !vm.busy,
                onConfirm = { vm.save<Unit>("이름을 바꿨습니다.", { onDismiss() }) { it.renameJob(job.id, text) } }) {
                Field("무엇을", text, { text = it }, lines = 2)
            }
        }
        JobEdit.MOVE -> MoveDialog(vm, job, onDismiss)
        JobEdit.CANCEL -> JobCancelDialog(vm, job, onDismiss)
    }
}

@Composable
private fun MoveDialog(vm: AppViewModel, job: Job, onDismiss: () -> Unit) {
    val s = vm.data
    val options = (listOf<Job?>(null) + s.levelOf(job.goalId, null).flatMap { listOf(it) + s.descendantsOf(it.id) }).filter { Rules.canMove(s, job, it) }
    // 0 은 목표 바로 아래.
    var chosen by rememberSaveable { mutableStateOf<Long?>(null) }
    Confirm("어디로 옮길까요?", "옮기기", onDismiss, enabled = chosen != null && !vm.busy, onConfirm = {
        val target = chosen?.takeIf { it != 0L }
        vm.save<Unit>("옮겼습니다.", { onDismiss() }) { it.moveJob(job.id, target) }
    }) {
        if (options.isEmpty()) Hint("옮길 수 있는 곳이 없습니다.")
        else if (s.links.any { it.pred == job.id || it.succ == job.id }) Hint("지금 있는 곳의 선후 관계는 해제됩니다. 옮긴 뒤 흐름도에서 다시 연결하세요.")
        options.forEach { o ->
            val key = o?.id ?: 0L
            Row(Modifier.fillMaxWidth().clickable { chosen = key }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = chosen == key, onClick = null)
                Text(o?.let { jobLabel(s, it) } ?: "목표 바로 아래", modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
}

/** 사유를 받고 등록을 취소한다. 앞뒤에 Job 이 모두 있으면 둘을 이을지 고른다. */
@Composable
fun JobCancelDialog(vm: AppViewModel, job: Job, onDismiss: () -> Unit) {
    val s = vm.data
    val below = s.descendantsOf(job.id)
    val issues = (below + job).sumOf { s.issuesOfJob(it.id).size }
    fun near(j: Job) = j.goalId == job.goalId && j.parentId == job.parentId
    val preds = s.predsOf(job.id).filter(::near)
    val succs = s.succsOf(job.id)
    val next = succs.filter(::near)
    val blocked = below.any { it.done && !s.isGroup(it.id) }
    var reason by rememberSaveable { mutableStateOf("") }
    var bridge by rememberSaveable { mutableStateOf(true) }
    val canBridge = preds.isNotEmpty() && next.isNotEmpty()
    Confirm("이 Job을 삭제할까요?", "삭제", onDismiss, enabled = !blocked && reason.isNotBlank() && !vm.busy, onConfirm = {
        vm.save<Unit>("삭제했습니다. 목표 요약의 '취소한 항목'에서 되돌릴 수 있습니다.", { onDismiss() }) { it.cancel(Kind.JOB, job.id, reason, canBridge && bridge) }
    }) {
        Text(job.what)
        if (blocked) { Text("완료한 하위 Job이 있어 삭제할 수 없습니다. 완료를 먼저 되돌리거나 다른 곳으로 옮기세요."); return@Confirm }
        Hint("목록과 계산에서 빠지고 기록은 남습니다. 나중에 되돌릴 수 있습니다.")
        if (below.isNotEmpty()) Text("하위 Job ${below.size}개도 함께 삭제됩니다.")
        if (issues > 0) Text("이슈 ${issues}개도 목록과 경고에서 빠집니다.")
        if (canBridge) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${jobNames(preds)} 다음에 ${jobNames(next)} 잇기", modifier = Modifier.weight(1f).padding(end = 12.dp))
            Switch(checked = bridge, onCheckedChange = { bridge = it })
        } else if (succs.isNotEmpty()) Text("더 이상 이 Job을 기다리지 않는 Job: ${jobNames(succs)}")
        Field("사유 (필수)", reason, { reason = it }, lines = 2)
    }
}

/** 하위 Job 을 한 줄에 하나씩 쓴다. */
@Composable
fun SplitJobScreen(vm: AppViewModel, id: Long) {
    val s = vm.data
    val job = s.job(id) ?: return
    val has = s.isGroup(id)
    var text by rememberSaveable { mutableStateOf("") }
    var chain by rememberSaveable { mutableStateOf(true) }
    Page {
        Hint(jobPath(s, job))
        Field("하위 Job (한 줄에 하나)", text, { text = it }, lines = 5)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("쓴 순서대로 잇기")
                Hint(if (!chain) "모두 동시에 시작할 수 있습니다." else if (has) "지금 있는 하위 Job의 맨 뒤에 잇습니다." else "앞의 Job이 끝나야 다음을 시작합니다.")
            }
            Switch(checked = chain, onCheckedChange = { chain = it })
        }
        Hint("기한은 모두 ${job.due}로 넣습니다. 각 Job에서 사유를 남기고 바꿀 수 있습니다.")
        if (!has) Hint("나눈 뒤에는 하위 Job을 모두 완료하면 이 Job도 완료됩니다. 이 Job에 쓴 이슈와 로그는 그대로 남습니다.")
        SaveButton("하위 Job 등록", text.isNotBlank() && !vm.busy) {
            vm.save<Unit>("하위 Job을 등록했습니다.", { vm.pop() }) { it.splitJob(id, text.lines(), chain) }
        }
    }
}
