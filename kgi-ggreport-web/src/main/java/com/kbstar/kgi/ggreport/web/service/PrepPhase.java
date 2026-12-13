package com.kbstar.kgi.ggreport.web.service;

import java.util.Map;

/**
 * 사용자 12-11 '추진 단계' 5값. 순수 로직 — 기존 stage5_cd(PrepStage5)는 그대로 두고 응답 키만 더한다.
 * 입력 m = COL_CD → 현재 MARK_CD(PROPOSAL_SUBMIT·RESULT·CEREMONY·AGREE_LEGAL + SUBMIT_DATE·PT).
 * 'PT 완료'의 근거는 현황표 PT 칸 손 체크다(날짜가 지났다고 추정하지 않는다).
 */
public final class PrepPhase {
    public static final String BEFORE_START = "BEFORE_START", PREPARING = "PREPARING",
            INTERNAL_APPROVAL = "INTERNAL_APPROVAL", AFTER_SUBMIT = "AFTER_SUBMIT", CONTRACTED = "CONTRACTED";
    public static final String SUB_PT_DONE = "PT_DONE", SUB_NOT_CONTRACTED = "NOT_CONTRACTED";

    private PrepPhase() { }

    /** {phase_cd, phase_sub_cd}. state null = 건 없음. 중단은 {null, null} — '끝난 건'은 end_kind 로 본다. */
    public static String[] of(String state, Map<String, String> m, boolean submitPending) {
        if (state == null) { return pair(BEFORE_START, null); }
        if (PrepStage5.R_LOST.equals(m.get("RESULT"))) { return pair(AFTER_SUBMIT, SUB_NOT_CONTRACTED); }
        if (PrepStage5.contractDone(m.get("CEREMONY"), m.get("AGREE_LEGAL"))) { return pair(CONTRACTED, null); }
        if ("CANCELLED".equals(state)) { return pair(null, null); }   // 선정 뒤 중단 = 협약 무산(12-13) — 협약 칸에 두지 않고 end_kind 로 본다
        if (PrepStage5.R_WON.equals(m.get("RESULT"))) { return pair(CONTRACTED, null); }   // 선정 순간부터(사용자 12-11)
        if ("CONFIRMED".equals(state) || "OPEN_PENDING".equals(state)) { return pair(BEFORE_START, null); }
        if ("DONE".equals(m.get("PT"))) { return pair(AFTER_SUBMIT, SUB_PT_DONE); }
        String submit = PrepSubmitService.status(m.get(PrepSubmitLedger.COL), submitPending);
        if (PrepSubmitService.S_SUBMITTED.equals(submit)) {
            // 팀장 확인이 끝났어도 기관 제출일을 안 적었으면 '제출 내부 승인'에 남는다
            return pair("DONE".equals(m.get(PrepSubmitLedger.DATE_COL)) ? AFTER_SUBMIT : INTERNAL_APPROVAL, null);
        }
        return pair(PrepSubmitService.S_PENDING.equals(submit) ? INTERNAL_APPROVAL : PREPARING, null);
    }

    private static String[] pair(String phase, String sub) {
        return new String[]{phase, sub};
    }
}
