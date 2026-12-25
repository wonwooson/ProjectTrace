package com.gwaje.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gwaje.app.AppViewModel
import com.gwaje.app.Screen
import com.gwaje.app.domain.*

/** 모든 과제의 요약. 과제 > 목표 > Job 순서로 들어가는 첫 단계다. */
@Composable
fun StatusScreen(vm: AppViewModel) = Page {
    val projects = Rules.byUrgency(vm.data, vm.data.activeProjects, vm.today)
    if (projects.isEmpty()) Hint("등록된 과제가 없습니다. 홈의 ＋ 버튼으로 등록하세요.")
    projects.forEach { SummaryCard(vm, it) }
}

@Composable
private fun SummaryCard(vm: AppViewModel, project: Project) {
    val b = Rules.brief(vm.data, project.id, vm.today)
    val p = b.progress
    Panel({ vm.push(Screen.ProjectDetail(project.id)) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(project.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (p.total > 0) Text("${p.percent}%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        ProgressBar(p, 10)
        if (p.total == 0) Hint("등록된 Job이 없습니다.")
        else Hint("${p.done}/${p.total} 완료, 진행 ${p.active}, 대기 ${p.waiting}")
        BriefCounts(b)
    }
}

/** 급한 것의 수. 과제 요약과 목표 요약에서 같은 모양으로 보여준다. */
@Composable
fun BriefCounts(b: Brief) {
    val alert = MaterialTheme.colorScheme.error
    val normal = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelLarge
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("지연 ${b.progress.late}", color = if (b.progress.late > 0) alert else normal, style = style)
        Text("1주 이내 마감 ${b.weekDue}", color = normal, style = style)
        Text("이슈 ${b.openIssues}", color = normal, style = style)
        if (b.lateIssues > 0) Text("이슈 지연 ${b.lateIssues}", color = alert, style = style)
    }
}
