package com.gwaje.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.Screen
import com.gwaje.app.Tab
import com.gwaje.app.domain.*

private const val SOON_DAYS = 7L

@Composable
fun HomeScreen(vm: AppViewModel) {
    val s = vm.data
    val today = vm.today
    val warnings = Rules.warnings(s, today)
    val open = s.jobs.filter { !it.done && s.project(it.projectId)?.deletedAt == null }.sortedBy { it.due }
    val urgent = open.filter { !it.due.isAfter(today.plusDays(SOON_DAYS)) }
    val unlinked = s.logs.filter { !it.linked }

    Page {
        if (s.activeProjects.isEmpty()) {
            Panel {
                Text("첫 과제를 등록하세요", style = MaterialTheme.typography.titleMedium)
                Hint("과제 > 달성목표 > Job 순서로 만들면 이 화면에 경고와 마감이 모입니다. 로그는 과제 없이도 바로 쓸 수 있습니다.")
                Button(onClick = { vm.push(Screen.NewProject) }, shape = RoundedCornerShape(8.dp)) { Text("과제 등록") }
            }
        }
        if (warnings.isNotEmpty()) {
            SectionTitle("경고 ${warnings.size}")
            warnings.forEach { w -> IssueRow(s, w.issue, today) { vm.push(Screen.IssueDetail(w.issue.id)) } }
        }
        if (s.activeProjects.isNotEmpty()) {
            SectionTitle("진행 현황") {
                TextButton(onClick = { vm.statusProject = null; vm.tab = Tab.STATUS }) { Text("현황 보기") }
            }
            Panel {
                s.activeProjects.forEach { p ->
                    val g = Rules.progress(s, s.jobsOf(p.id), today)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, maxLines = 1, modifier = Modifier.weight(1f))
                        Text(if (g.total == 0) "Job 없음" else "${g.percent}%", fontWeight = FontWeight.SemiBold)
                    }
                    ProgressBar(g, 8)
                    Spacer(Modifier.height(4.dp))
                }
            }
            SectionTitle("지연·${SOON_DAYS}일 이내 마감 ${urgent.size}")
            if (urgent.isEmpty()) Hint("급한 Job이 없습니다.")
            urgent.forEach { j -> JobRow(s, j, today, showProject = true) { vm.push(Screen.JobDetail(j.id)) } }
        }
        if (unlinked.isNotEmpty()) {
            SectionTitle("미연결 로그 ${unlinked.size}")
            unlinked.take(3).forEach { l -> LogRow(s, l) { vm.push(Screen.LogDetail(l.id)) } }
            if (unlinked.size > 3) TextButton(onClick = { vm.tab = Tab.LOGS }) { Text("로그에서 모두 보기") }
        }
    }
}
