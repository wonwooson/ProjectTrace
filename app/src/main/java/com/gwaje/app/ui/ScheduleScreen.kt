package com.gwaje.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.domain.*
import java.time.LocalDate

private fun LocalDate.short() = "$monthValue/$dayOfMonth(${"월화수목금토일"[dayOfWeek.value - 1]})"

/**
 * 소요일을 넣으면 바뀔 기한을 바로 보여주고, 사유를 받은 뒤에만 저장한다.
 * 미리보기와 저장은 같은 [Rules.plan] 을 쓴다.
 */
@Composable
fun ScheduleScreen(vm: AppViewModel, goalId: Long, parentId: Long?) {
    val s = vm.data
    val goal = s.goal(goalId) ?: return
    val parent = s.job(parentId)
    // 고친 값만 담는다. 빈 글자는 소요일을 지운다는 뜻이다.
    var typed by rememberSaveable { mutableStateOf(HashMap<Long, String>()) }
    var fixed by rememberSaveable { mutableStateOf(HashMap<Long, Boolean>()) }
    var start by rememberSaveable { mutableStateOf(maxOf(vm.today, s.project(goal.projectId)?.startDate ?: vm.today)) }
    var asking by rememberSaveable { mutableStateOf(false) }

    val days = typed.mapValues { (_, v) -> v.toIntOrNull()?.takeIf { it in 1..Rules.MAX_DAYS } }
    val draft = s.copy(jobs = s.jobs.map { j -> j.copy(days = if (j.id in days) days[j.id] else j.days, fixed = fixed[j.id] ?: j.fixed) })
    val scope = Rules.inOrder(draft, goalId, parentId).filter { !draft.isGroup(it.id) }
    val plans = Rules.plan(draft, scope, start).associateBy { it.job.id }
    val moved = plans.values.filter { it.moved }
    val missing = plans.values.count { it.job.days == null && !it.job.fixed }
    val edited = plans.values.any { p -> s.job(p.job.id)!!.let { it.days != p.job.days || it.fixed != p.job.fixed } }
    val bad = typed.any { (id, v) -> id in plans && v.isNotEmpty() && days[id] == null }

    Page {
        Hint("${s.project(goal.projectId)?.name.orEmpty()} > ${goal.text}" + (parent?.let { " > ${jobLabel(s, it)}" } ?: ""))
        DateField("언제부터", start) { start = it }
        if (start.isBefore(vm.today)) WarnText("오늘보다 앞선 날입니다")
        Hint("소요일은 토·일요일을 빼고 셉니다. 공휴일은 빼지 않습니다. 이미 시작한 Job에는 남은 날을 넣으세요. 소요일이 없거나 납기를 고정한 Job의 기한은 바꾸지 않습니다.")

        scope.filter { it.id in plans }.forEach { j ->
            val p = plans.getValue(j.id)
            Panel {
                val above = s.ancestorsOf(j).let { l -> l.drop(l.indexOfFirst { it.id == parentId } + 1) }
                if (above.isNotEmpty()) Hint(above.joinToString(" > ") { it.what })
                Text(j.what)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = typed[j.id] ?: j.days?.toString().orEmpty(),
                        onValueChange = { v -> if (v.length <= 3 && v.all { it in '0'..'9' }) typed = HashMap(typed).apply { put(j.id, v) } },
                        label = { Text("소요일") }, suffix = { Text("일") }, singleLine = true, shape = RoundedCornerShape(8.dp),
                        isError = !typed[j.id].isNullOrEmpty() && days[j.id] == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(112.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    FilterChip(selected = j.fixed, onClick = { fixed = HashMap(fixed).apply { put(j.id, !j.fixed) } }, label = { Text("납기 고정") })
                }
                if (p.moved) Text("${p.start.short()} ~ ${p.end.short()}, 기한 ${j.due.short()} → ${p.end.short()}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                else Hint("기한 ${j.due.short()} 그대로")
                if (p.late) WarnText("지금 순서로는 빨라도 ${p.earliest.short()}에 끝납니다")
            }
        }

        if (plans.isEmpty()) { Hint("일정을 만들 남은 Job이 없습니다."); return@Page }
        if (missing > 0) Hint("소요일을 넣지 않은 Job ${missing}개는 지금 기한을 그대로 씁니다.")
        plans.values.maxOf { it.end }.let { Text("마지막 기한 ${it.short()}", fontWeight = FontWeight.SemiBold) }
        SaveButton(if (moved.isEmpty()) "바뀌는 기한이 없습니다" else "일정 만들기 (기한 ${moved.size}개 변경)", moved.isNotEmpty() && !bad && !vm.busy) { asking = true }
        if (edited) PillButton(onClick = { vm.save<Unit>("저장했습니다. 기한은 바꾸지 않았습니다.", { vm.pop() }) { it.savePlan(days, fixed) } }, enabled = !bad && !vm.busy) { Text("기한은 두고 저장") }
    }

    if (asking) ReasonDialog(
        "일정을 만들까요?", "일정 만들기",
        "Job ${moved.size}개의 기한이 바뀝니다. Job마다 이전 기한과 새 기한, 아래 사유를 이력에 남깁니다.",
        true, vm.busy, { asking = false },
    ) { reason -> vm.save<Int>("일정을 만들었습니다.", { vm.pop() }) { it.schedule(goalId, parentId, start, days, fixed, reason) } }
}
