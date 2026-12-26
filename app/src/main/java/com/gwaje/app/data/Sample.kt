package com.gwaje.app.data

import java.time.LocalDate

/**
 * 하위 Job 과 흐름도 편집을 시험하는 예제 과제. 시험용 앱의 설정에서만 만든다.
 * 일부러 틀리게 넣은 곳이 다섯 군데 있고, 이름에 무엇을 고칠지 적어 둔다.
 */
object Sample {
    const val NAME = "[예제] 사내 워크숍 준비"

    fun create(r: Repo, today: LocalDate): Long {
        fun day(n: Long) = today.plusDays(n)
        val p = r.createProject(NAME, "하위 Job과 흐름도 편집을 시험하기 위한 가상 과제", day(-5), listOf("워크숍 당일 운영 준비를 끝낸다", "워크숍 결과를 공유한다"))
        val (g1, g2) = r.snapshot().goalsOf(p).map { it.id }

        val place = r.createJob(g1, "장소 확정", day(5), emptyList())
        val old = r.createJob(g1, "지난해 자료 옮겨 적기 (필요 없음, 삭제)", day(6), listOf(place))
        val program = r.createJob(g1, "프로그램 구성", day(9), listOf(old))
        val notice = r.createJob(g1, "참가 안내", day(14), listOf(place, program))
        r.createJob(g1, "당일 진행", day(20), listOf(notice))
        r.createJob(g1, "다과 주문 (참가 안내 다음에 연결)", day(17), emptyList())

        val search = r.createJob(g1, "후보 3곳 조사", day(-1), emptyList(), place)
        val visit = r.createJob(g1, "현장 방문", day(2), listOf(search), place)
        r.createJob(g1, "계약", day(5), listOf(visit), place)
        r.createJob(g1, "참가자 명단 정리 (참가 안내로 옮기기)", day(12), emptyList(), place)

        val teacher = r.createJob(g1, "강사 섭외", day(8), emptyList(), program)
        r.createJob(g1, "교재 만들기", day(9), listOf(teacher), program)
        val pick = r.createJob(g1, "강사 후보 정하기", day(3), emptyList(), teacher)
        r.createJob(g1, "강사 일정 협의", day(8), listOf(pick), teacher)

        val write = r.createJob(g1, "안내문 작성", day(11), emptyList(), notice)
        r.createJob(g1, "참가 신청 밧기 (이름 고치기)", day(14), listOf(write), notice)

        r.createJob(g2, "결과 보고서 쓰기 (하위로 나누기)", day(30), emptyList())

        // 일정 만들기를 시험할 소요일. '계약'은 비워 두고 '당일 진행'은 납기를 고정한다.
        val s = r.snapshot()
        fun id(part: String) = s.jobsOf(p).single { it.what.startsWith(part) }.id
        r.savePlan(mapOf(old to 1, visit to 2, id("참가자 명단") to 1, id("다과") to 1, pick to 2, id("강사 일정") to 3, id("교재") to 4,
            write to 1, id("참가 신청") to 3, id("당일") to 1, id("결과 보고서") to 5), mapOf(id("당일") to true))

        r.addLog("후보 3곳의 비용과 위치를 비교함", day(-1), search, null, true)
        r.createIssue(visit, "주차 공간이 부족할 수 있음")
        r.addLog("방문 시간 전화로 확인", today, visit, null, false, day(1))
        return p
    }
}
