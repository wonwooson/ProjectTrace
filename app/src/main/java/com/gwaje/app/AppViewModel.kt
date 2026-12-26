package com.gwaje.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gwaje.app.data.Repo
import com.gwaje.app.data.RuleException
import com.gwaje.app.domain.Bucket
import com.gwaje.app.domain.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class Tab(val label: String) { HOME("홈"), STATUS("현황"), ISSUES("이슈"), LOGS("To do·로그") }
/** 목표 화면의 네 가지 보기. */
enum class GoalView(val label: String) { SUMMARY("요약"), FLOW("흐름도"), TIMELINE("타임라인"), BOARD("보드") }

sealed interface Screen {
    data class ProjectDetail(val id: Long) : Screen
    data class GoalDetail(val id: Long) : Screen
    /** [view] 는 하위가 있는 Job 을 열 때 처음 보여줄 보기. */
    data class JobDetail(val id: Long, val view: GoalView? = null) : Screen
    data class IssueDetail(val id: Long) : Screen
    data class LogDetail(val id: Long) : Screen
    data object NewProject : Screen
    // 등록 화면은 연 위치의 상위 항목을 받는다. 받은 것은 다시 고르지 않는다.
    data class NewGoals(val projectId: Long) : Screen
    /** 흐름도에서 열면 [predId] 다음이나 [succId] 앞에 넣는다. */
    data class NewJob(val goalId: Long, val parentId: Long? = null, val predId: Long? = null, val succId: Long? = null) : Screen
    data class SplitJob(val jobId: Long) : Screen
    /** [parentId] 가 있으면 그 Job 의 하위만. */
    data class Schedule(val goalId: Long, val parentId: Long?) : Screen
    data class NewIssue(val jobId: Long?) : Screen
    /** [todo] 면 기한을 받는 To do, 아니면 로그. */
    data class NewLog(val todo: Boolean, val jobId: Long? = null, val issueId: Long? = null, val complete: Boolean = false) : Screen
    data class Goals(val projectId: Long) : Screen
    /** null 이면 끝낸 것을 포함한 오늘 목표 전체. */
    data class Tasks(val bucket: Bucket?) : Screen
    data object ManageProjects : Screen
    data object History : Screen
    data object BackupRestore : Screen
    data object Settings : Screen
    data object Help : Screen
}

class StackEntry(val key: String, val screen: Screen)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo: Repo = (app as App).repo

    var data by mutableStateOf(Snapshot())
        private set
    var loaded by mutableStateOf(false)
        private set
    var today: LocalDate by mutableStateOf(LocalDate.now())
        private set
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set

    // 화면 이동
    var tab by mutableStateOf(Tab.HOME)
    val stack = mutableStateListOf<StackEntry>()
    private var nextKey = 0
    fun push(screen: Screen) { stack.add(StackEntry("s${nextKey++}", screen)) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.size - 1) }

    // 화면 표시 설정. 과제 데이터가 아니므로 백업에 넣지 않는다.
    private val prefs = app.getSharedPreferences("ui", Context.MODE_PRIVATE)
    var safeColors by mutableStateOf(prefs.getBoolean("safe_colors", false))
        private set
    fun chooseSafeColors(on: Boolean) { safeColors = on; prefs.edit().putBoolean("safe_colors", on).apply() }

    fun refresh() {
        today = LocalDate.now()
        viewModelScope.launch {
            try {
                data = withContext(Dispatchers.IO) { repo.snapshot() }
                loaded = true
            } catch (e: Exception) {
                message = "데이터를 불러오지 못했습니다: ${e.message}"
            }
        }
    }

    /** 저장이 끝난 뒤에만 [onOk] 를 부른다. 실패하면 입력 화면이 그대로 남는다. */
    fun <T> save(done: String, onOk: (T) -> Unit = {}, block: (Repo) -> T) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { block(repo) }
                data = withContext(Dispatchers.IO) { repo.snapshot() }
                message = done
                onOk(result)
            } catch (e: RuleException) {
                message = e.message
            } catch (e: Exception) {
                message = "처리하지 못했습니다: ${e.message}"
            } finally {
                busy = false
            }
        }
    }
}
