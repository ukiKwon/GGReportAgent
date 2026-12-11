package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** 건의 공식 제출 마감 — 공고(주금고) → 담당자 수기(FINAL_SUBMIT_DUE) → 공고. PrepPlanService.officialDue 와 같은 선. */
final class SubmitDue {
    static final String MANUAL = "manual";
    final String date, basis;

    private SubmitDue(String date, String basis) { this.date = date; this.basis = basis; }

    static SubmitDue of(String subjectCd, String notice, String manual) {
        boolean main = subjectCd == null || BidSubjects.MAIN_BANK.equals(subjectCd);
        if (notice != null && (main || manual == null)) { return new SubmitDue(notice, ExecHomeService.BASIS_NOTICE); }
        return manual == null ? null : new SubmitDue(manual, MANUAL);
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
