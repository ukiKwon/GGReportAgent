package com.kbstar.kgi.ggreport.web.service;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * NEXT 120 ①·125 — 제안 건의 띠 칸·건 상태(사용자 11-25·11-26). 근거 = BID_PREP 상태 + 손 체크(BID_PREP_CHECK)뿐, 추정 없음.
 * 결과발표 옛 값(DONE·IN_PROGRESS)은 선정/탈락으로 추정하지 않는다 — UNDECIDED(담당이 다시 고름, 사용자 11-26 ②).
 * '진행 중'(같은 목표 건의 새 확정을 막는 활성) = 상태 6종이면서 탈락·협약 완료가 아님(사용자 11-26 ①).
 * 판정 순서: 탈락 → 협약 완료 → 취소·중단(선정 뒤 중단은 협약 무산, 사용자 12-13 Q1ⓐ) (탈락 뒤 중단해도 탈락으로 남게, qa P1-3). 순수 로직.
 * 입력 맵 m = COL_CD → 현재 MARK_CD(PROPOSAL_SUBMIT·RESULT·CEREMONY·AGREE_LEGAL).
 */
public final class PrepStage5 {
    public static final String BEFORE = "BEFORE", PREP = "PREP", SUBMITTED = "SUBMITTED", PLANNED = "CONTRACT_PLANNED",
            DONE = "CONTRACT_DONE", ENDED = "ENDED";
    public static final String END_DROP = "DROP", END_STOP = "STOP", END_UNCONFIRMED = "UNCONFIRMED", END_UNSIGNED = "UNSIGNED";
    public static final String ST_ACTIVE = "ACTIVE", ST_DROPPED = "DROPPED", ST_CONTRACTED = "CONTRACTED", ST_STOPPED = "STOPPED",
            ST_UNCONFIRMED = "UNCONFIRMED", ST_UNSIGNED = "UNSIGNED", ST_NONE = "NONE";
    public static final String R_WON = "WON", R_LOST = "LOST", R_UNDECIDED = "UNDECIDED";
    /** 중단 단추 종류(사용자 12-13 Q1~Q3) — viewer.stop_kind·abort 본문 stop_kind·BID_PREP_LOG.STOP_KIND_CD(107). */
    public static final String SK_PREP_STOP = "PREP_STOP", SK_SUBMIT_END = "SUBMIT_END", SK_WON_UNSIGNED = "WON_UNSIGNED",
            SK_LOST_END = "LOST_END", SK_NONE = "NONE";
    public static final Set<String> STOP_KINDS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            SK_PREP_STOP, SK_SUBMIT_END, SK_WON_UNSIGNED, SK_LOST_END)));
    /** PrepMapper.countActiveByInstitution 과 같은 상태 목록 — 바꾸면 둘 다. */
    public static final Set<String> OPEN_STATES = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "CONFIRMED", "OPEN_PENDING", "IN_PROGRESS", "APPROVAL_PENDING", "WRITABLE", "WRITING")));
    /** 단추가 보이는 상태 — 중단 가능 3종 + 옛 사전준비 승인 중(비활성 + PLAN_PENDING). PrepService.ABORTABLE 과 짝. */
    private static final Set<String> STOP_STATES = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "IN_PROGRESS", "APPROVAL_PENDING", "WRITABLE", "WRITING")));

    /** 12-14 표시 보조 이름 — state_name('사전준비 중')은 그대로 두고 stage_name 만 더한다. 이름 문구는 여기 한 곳. */
    public static final String LABEL_SUBMITTED = "제안서 제출", LABEL_PLANNED = "협약 예정", LABEL_DONE = "협약 완료";

    private PrepStage5() { }

    /**
     * stage_name — state_cd 가 IN_PROGRESS 일 때만. ACTIVE 건은 SUBMITTED·CONTRACT_PLANNED 이름, 협약 완료(CONTRACT_DONE)는 status() 가
     * CONTRACTED 로 판정하므로 CONTRACTED 일 때 "협약 완료". 그 밖은 null(화면이 state_name 으로 되돌아간다).
     */
    public static String label(String stateCd, String caseStatus, String stage5Cd) {
        if (!"IN_PROGRESS".equals(stateCd) || stage5Cd == null) return null;
        if (ST_ACTIVE.equals(caseStatus)) {
            if (SUBMITTED.equals(stage5Cd)) return LABEL_SUBMITTED;
            if (PLANNED.equals(stage5Cd)) return LABEL_PLANNED;
        } else if (ST_CONTRACTED.equals(caseStatus) && DONE.equals(stage5Cd)) {
            return LABEL_DONE;
        }
        return null;
    }

    public static boolean contractDone(String ceremony, String agree) {
        return "DONE".equals(ceremony) || ("NA".equals(ceremony) && "DONE".equals(agree));
    }

    /** 결과발표 → WON|LOST|UNDECIDED(옛 DONE·IN_PROGRESS)|null(기록 없음·NA·NONE). */
    public static String resultCd(String mark) {
        if (R_WON.equals(mark) || R_LOST.equals(mark)) return mark;
        return "DONE".equals(mark) || "IN_PROGRESS".equals(mark) ? R_UNDECIDED : null;
    }

    public static boolean isFinal(Map<String, String> m) {
        return R_LOST.equals(m.get("RESULT")) || contractDone(m.get("CEREMONY"), m.get("AGREE_LEGAL"));
    }

    /** 중단할 때 목표 건 연결을 남기는가 — 탈락·협약 완료(isFinal)와 선정(협약 무산, 12-13). isFinal 자체는 바꾸지 않는다(선정 뒤 진행 중 건은 쓸 수 있어야). */
    public static boolean keepsLinkOnStop(Map<String, String> m) {
        return isFinal(m) || R_WON.equals(m.get("RESULT"));
    }

    /** 같은 목표 건의 새 확정·순위 잠금·추정 연결을 막는 '진행 중'인가. */
    public static boolean blocking(String state, Map<String, String> m) {
        return OPEN_STATES.contains(state) && !isFinal(m);
    }

    public static String status(String state, String openedAt, Map<String, String> m) {
        if (state == null) return ST_NONE;
        if (R_LOST.equals(m.get("RESULT"))) return ST_DROPPED;
        if (contractDone(m.get("CEREMONY"), m.get("AGREE_LEGAL"))) return ST_CONTRACTED;
        if ("CANCELLED".equals(state)) {
            if (R_WON.equals(m.get("RESULT"))) return ST_UNSIGNED;   // 12-13 Q1ⓐ 협약 무산(선정 후 미체결)
            return openedAt != null ? ST_STOPPED : ST_UNCONFIRMED;
        }
        return ST_ACTIVE;
    }

    /** [띠 칸, 끝난 종류]. */
    public static String[] of(String state, String openedAt, Map<String, String> m) {
        if (R_LOST.equals(m.get("RESULT"))) return new String[]{ENDED, END_DROP};
        if (contractDone(m.get("CEREMONY"), m.get("AGREE_LEGAL"))) return new String[]{DONE, null};
        if ("CANCELLED".equals(state)) {
            if (R_WON.equals(m.get("RESULT"))) return new String[]{ENDED, END_UNSIGNED};
            return new String[]{ENDED, openedAt != null ? END_STOP : END_UNCONFIRMED};
        }
        if (R_WON.equals(m.get("RESULT"))) return new String[]{PLANNED, null};
        if ("DONE".equals(m.get("PROPOSAL_SUBMIT"))) return new String[]{SUBMITTED, null};
        if ("CONFIRMED".equals(state) || "OPEN_PENDING".equals(state)) return new String[]{BEFORE, null};
        return new String[]{PREP, null};
    }

    /** 중단 단추 종류(권한·결재 중은 따로 — PrepService.stopBlocked). 판정 순서는 status 와 같다(탈락 → 협약 완료 → 선정 → 제출). */
    public static String stopKind(String state, Map<String, String> m) {
        if (state == null || !STOP_STATES.contains(state)) return SK_NONE;
        String r = m.get("RESULT");
        if (R_LOST.equals(r)) return SK_LOST_END;
        if (contractDone(m.get("CEREMONY"), m.get("AGREE_LEGAL"))) return SK_NONE;   // Q2ⓐ 숨김
        if (R_WON.equals(r)) return SK_WON_UNSIGNED;
        if ("DONE".equals(m.get("PROPOSAL_SUBMIT")) || R_UNDECIDED.equals(resultCd(r))) return SK_SUBMIT_END;
        return SK_PREP_STOP;
    }
}
