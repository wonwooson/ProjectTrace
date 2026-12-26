package com.gwaje.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.Screen
import com.gwaje.app.domain.*

@Composable
fun HomeScreen(vm: AppViewModel) {
    val s = vm.data
    val home = remember(s, vm.today) { Rules.home(s, vm.today) }
    val left = home.open(Bucket.TODAY).size
    val done = home.goals.count { it.done }

    Page {
        if (s.activeProjects.isEmpty()) {
            Panel {
                Text("첫 과제를 등록하세요", style = MaterialTheme.typography.titleMedium)
                Hint("과제 > 달성목표 > Job 순서로 만들면 이 화면에 할 일과 마감이 모입니다. To do와 로그는 과제 없이도 바로 쓸 수 있습니다.")
                Button(onClick = { vm.push(Screen.NewProject) }, shape = RoundedCornerShape(8.dp)) { Text("과제 등록") }
            }
        }
        Panel({ vm.push(Screen.Tasks(Bucket.TODAY)) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(Bucket.TODAY.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Hint("${vm.today}")
                }
                CountBadge(left, LocalPalette.current.warn, LocalPalette.current.onWarn, MaterialTheme.typography.headlineMedium)
            }
        }
        SectionTitle("마감 임박")
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Bucket.LATE, Bucket.WEEK, Bucket.MONTH).forEach { b ->
                CountTile(b.label, home.open(b).size, b == Bucket.LATE, Modifier.weight(1f)) { vm.push(Screen.Tasks(b)) }
            }
        }
        SectionTitle("오늘 목표 진행률")
        Panel({ vm.push(Screen.Tasks(null)) }) {
            Text(if (home.goals.isEmpty()) "오늘 목표가 없습니다" else "$done/${home.goals.size} 완료", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            LinearProgressIndicator(
                progress = { if (home.goals.isEmpty()) 0f else done.toFloat() / home.goals.size },
                modifier = Modifier.fillMaxWidth().height(10.dp), color = statusColor(JobStatus.DONE),
                trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun CountTile(label: String, count: Int, late: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(onClick = onClick).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        CountBadge(count, if (late) LocalPalette.current.lateSolid else null, Color.White, MaterialTheme.typography.headlineSmall)
    }
}

/** 급한 숫자. 남은 것이 있을 때만 [fill] 로 채운다. */
@Composable
private fun CountBadge(count: Int, fill: Color?, onFill: Color, style: TextStyle) {
    val on = fill != null && count > 0
    Text(
        "$count", style = style, fontWeight = FontWeight.SemiBold,
        color = if (on) onFill else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.background(if (on) fill!! else Color.Transparent, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 2.dp),
    )
}

/** 홈의 숫자를 눌렀을 때 나오는 업무 목록. */
@Composable
fun TaskListScreen(vm: AppViewModel, bucket: Bucket?) {
    val home = remember(vm.data, vm.today) { Rules.home(vm.data, vm.today) }
    val list = if (bucket == null) home.goals else home.open(bucket)
    Page {
        if (list.isEmpty()) Hint(when (bucket) {
            null, Bucket.TODAY -> "오늘 목표로 남은 업무가 없습니다. 1주 이내나 1달 이내의 업무를 열어 오늘 목표로 정할 수 있습니다."
            else -> "해당하는 업무가 없습니다."
        })
        list.forEach { t -> TaskRow(vm, t) }
    }
}

@Composable
private fun TaskRow(vm: AppViewModel, t: Task) {
    val s = vm.data
    val job = when (t.kind) {
        Kind.JOB -> s.job(t.id)
        Kind.ISSUE -> s.job(s.issue(t.id)?.jobId)
        else -> s.log(t.id)?.let { l -> s.job(l.jobId) ?: s.job(s.issue(l.issueId)?.jobId) }
    }
    Panel({ vm.push(when (t.kind) { Kind.JOB -> Screen.JobDetail(t.id); Kind.ISSUE -> Screen.IssueDetail(t.id); else -> Screen.LogDetail(t.id) }) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Hint(if (t.kind == Kind.ISSUE && !t.done) "이슈 ${s.issue(t.id)!!.stage.label}" else s.log(t.id)?.label?.takeIf { t.kind == Kind.LOG } ?: t.kind.label)
            if (t.done) Badge("완료", statusColor(JobStatus.DONE))
            if (t.missed) Badge("목표 미완료", MaterialTheme.colorScheme.error)
            Spacer(Modifier.weight(1f))
            if (t.done) Hint("~${t.due}") else DueText(t.due, vm.today)
        }
        Text(t.text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Hint((listOfNotNull(s.project(job?.projectId)?.name) + job?.let { s.ancestorsOf(it) }.orEmpty().map { it.what } + listOfNotNull(job?.takeIf { t.kind != Kind.JOB }?.what)).joinToString(" > ").ifEmpty { "미연결" })
    }
}
