package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * 건의 공식 제출 마감(사용자 12-16) — 금고 건: 기관 상세 직접 입력(FINAL_SUBMIT_DUE) → 공고 상태 기록 담당 마감 → 공고 자료.
 * 금고 외: of 는 수기 → 공고, official 은 수기만(종전과 같음). 공고 상태 기록 값은 금고 건에만, 부르는 쪽이 진행 중 건에만 넘긴다(security 12-16 중-2).
 * 제출 마감을 정하는 곳은 이 클래스 하나다 — 따로 구현하지 않는다.
 */
final class SubmitDue {
    static final String MANUAL = "manual", RECORD = "record";
    final String date, basis;

    private SubmitDue(String date, String basis) { this.date = date; this.basis = basis; }

    static SubmitDue of(String subjectCd, String notice, String record, String manual) {
        if (manual != null) { return new SubmitDue(manual, MANUAL); }
        if (isMain(subjectCd) && record != null) { return new SubmitDue(record, RECORD); }
        return notice == null ? null : new SubmitDue(notice, ExecHomeService.BASIS_NOTICE);
    }

    /** 현황 표 제출 칸 규칙(PrepBoardService·TodayTaskService·PrepSubmitService·PrepPlanService 작성기한 검사와 같은 선) — 금고 건은 수기 → 기록 → 공고, 그 밖은 수기만. of() 와 다르다. 근거(basis)까지. */
    static SubmitDue officialOf(String subjectCd, String notice, String record, String manual) {
        if (manual != null) { return new SubmitDue(manual, MANUAL); }
        if (!isMain(subjectCd)) { return null; }
        if (record != null) { return new SubmitDue(record, RECORD); }
        return notice == null ? null : new SubmitDue(notice, ExecHomeService.BASIS_NOTICE);
    }

    static String official(String subjectCd, String notice, String record, String manual) {
        SubmitDue s = officialOf(subjectCd, notice, record, manual);
        return s == null ? null : s.date;
    }

    /** 기관 단위 기록 마감을 이 건에 붙일지 — 진행 중(CHECK_STATES) 건에만. 끝난·시작 전 건은 null(security 12-16 중-2). */
    static String recordFor(String stateCd, String record) {
        return stateCd != null && PrepBoardService.CHECK_STATES.contains(stateCd) ? record : null;
    }

    private static boolean isMain(String subjectCd) {
        return subjectCd == null || BidSubjects.MAIN_BANK.equals(subjectCd);
    }

    /** 건 번호 → 수기 공고 마감일(현재 개정, 형식 밖은 버린다). 묶음 질의 1회. */
    static Map<String, String> manualByCase(PrepPlanMapper plans) {
        Map<String, String> out = new HashMap<String, String>();
        for (PrepPlanDate d : plans.selectCurrentBySteps(Collections.singletonList(PrepSteps.FINAL_SUBMIT_DUE))) {
            String day = CalendarService.day(d.getPlanDate());
            if (day != null) { out.put(d.getBidCaseId(), day); }
        }
        return out;
    }
}
