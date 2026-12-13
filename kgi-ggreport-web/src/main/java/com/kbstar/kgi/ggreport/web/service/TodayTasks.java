package com.kbstar.kgi.ggreport.web.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * NEXT 186 — 시작화면 '오늘 할 일' 규칙(순수 함수, DB 없음).
 * 단계 = 기관 상세 16단계(preptask.js pt.STEPS id 순서), 끝남 판정 = PrepSteps.detailProgress 와 같다 — 바꾸면 둘을 같이 바꾼다(TodayTasksTest 가 대조).
 * 옛 ORDER 19칸을 쓰지 않는다: 12-07 뒤 제안서 구간 칸은 손 표시를 받지 않아 첫 미완료가 그 칸에 멈춘다. RATE_PRE 는 단계가 아니다(옛 기록 호환 코드).
 * 지연·주의 판정 없음(사용자 12-01). 날짜가 없으면 지어내지 않는다(date·days null).
 * 제출 마감(사용자 12-14 A, withSubmitDue): 팀장 사내 제출 확인 전이면 단계 날짜와 빌릴 날 중 이른 날을 쓰고 빌리면 date_source = SUBMIT_DUE.
 * 빌릴 날 = 품의 등록 전 제안서 작성기한(없으면 공고마감일), 품의 등록 뒤~확인 전 공고마감일(PT 뒤 단계여도). 추정 예상 공고일 줄은 바꾸지 않는다.
 * 정렬(ORDER): 날짜 순 → 같은 날은 단계 번호 순(사용자 12-14 '앞 단계 먼저, 구간 안도 번호 순') → 확정 먼저 → 기관 이름 → 건 번호.
 */
final class TodayTasks {
    static final String PT = "PT", CEREMONY = "CEREMONY", AGREE_LEGAL = "AGREE_LEGAL", CONTRACT_APPR = "CONTRACT_APPR";
    static final String PREP_PLAN = "PREP_PLAN", PREP_WRITE = "PREP_WRITE", PREP_APPR = "PREP_APPR";
    static final List<String> PHASES = Collections.unmodifiableList(Arrays.asList(
            PrepSteps.START, PrepSteps.NOTICE_CHECK, "INST_ANALYSIS", "PROFIT", PrepSteps.FIN_COMMITTEE, PrepSteps.BIZ_COMMITTEE, PrepSteps.BOARD,
            PREP_PLAN, PREP_WRITE, PREP_APPR, PT, PrepSteps.RESULT, "PRIORITY_NEGO", AGREE_LEGAL, "AFTER_CARE", CEREMONY));
    static final String SRC_OWN = "OWN", SRC_MILESTONE = "MILESTONE", SRC_NOTICE_EXPECTED = "NOTICE_EXPECTED", SRC_SUBMIT_DUE = "SUBMIT_DUE";
    /** 내부 마감(BID_PREP_PLAN PROPOSAL) — 현황 표 제안서·서류·품의 칸(proposal_prep.due_internal)의 기준. */
    static final String MS_INTERNAL = "PROPOSAL";
    static final String N_CALL = "CALL_INSTITUTION", N_EVENT = "SET_EVENT_DATE", N_BOARD = "SET_BOARD_DATE",
            N_TARGET = "SET_TARGET_DATE", N_PLAN = "SET_PROPOSAL_PLAN", N_DO = "DO_STEP";
    private static final List<String> EARLY_TARGET = Arrays.asList(PrepSteps.NOTICE_CHECK, "INST_ANALYSIS", "PROFIT");
    private static final List<String> LATE_TARGET = Arrays.asList(PrepSteps.RESULT, "PRIORITY_NEGO", AGREE_LEGAL, "AFTER_CARE");
    private static final Set<String> EVENT_OWN = new HashSet<String>(Arrays.asList(PrepSteps.FIN_COMMITTEE, PrepSteps.BIZ_COMMITTEE, PT, CEREMONY));

    private TodayTasks() { }

    /** 단계마다 끝났는지(DONE·NA = 끝). detailProgress 와 같은 기준. */
    static Map<String, Boolean> closed(Map<String, String> st, boolean planOk, boolean writeOk, boolean apprOk, boolean ptOk) {
        Map<String, Boolean> out = new LinkedHashMap<String, Boolean>();
        for (String s : PHASES) {
            boolean c;
            if (PREP_PLAN.equals(s)) { c = planOk; }
            else if (PREP_WRITE.equals(s)) { c = writeOk; }
            else if (PREP_APPR.equals(s)) { c = apprOk; }
            else if (PT.equals(s)) { c = ptOk || done(st.get(PT)); }
            else if (AGREE_LEGAL.equals(s)) { c = done(st.get(AGREE_LEGAL)) && done(st.get(CONTRACT_APPR)); }
            else { c = done(st.get(s)); }
            out.put(s, Boolean.valueOf(c));
        }
        return out;
    }

    private static boolean done(String x) { return PrepSteps.DONE.equals(x) || PrepSteps.NA.equals(x); }

    static String firstOpen(Map<String, Boolean> closed) {
        for (String s : PHASES) { if (!Boolean.TRUE.equals(closed.get(s))) { return s; } }
        return null;
    }

    static int stepNo(String phase) { return PHASES.indexOf(phase) + 1; }

    /** 단계 날짜 재료 — 서비스가 건마다 채운다. 대상 아님 단계는 호출자가 빼고 넣는다. */
    static final class In {
        final Map<String, String> plan = new HashMap<String, String>();     // 단계 → BID_PREP_PLAN 현재 날짜(YYYY-MM-DD)
        final Map<String, String> meeting = new HashMap<String, String>();  // FIN·BIZ·BOARD → 개최일(현황 표 due_cells 와 같은 원천, 미정이면 없음)
        final Set<String> tbd = new HashSet<String>();                     // '미정' 체크
        String internalDue, officialDue, noticeExpected;
        boolean noticeEstimated;   // 예상 공고일이 공고 주기 추측으로 나왔는가(S1 — 화면은 '추정' 표시)
        boolean submitted;         // 팀장 사내 제출 확인(제출 장부 DONE)이 끝났는가
        boolean apprOk;            // 품의 자료가 등록됐는가(PREP_APPR 끝남 판정과 같은 재료)
    }

    static final class Pick {
        final String date, source, ms;
        final boolean tbd, estimated;
        Pick(String date, String source, String ms, boolean tbd) { this(date, source, ms, tbd, false); }
        Pick(String date, String source, String ms, boolean tbd, boolean estimated) {
            this.date = date; this.source = source; this.ms = ms; this.tbd = tbd; this.estimated = estimated;
        }
    }

    static Pick dateOf(String phase, In in) {
        boolean tbd = in.tbd.contains(phase);
        if (PrepSteps.NOTICE_CHECK.equals(phase) && in.noticeExpected != null) {
            return new Pick(in.noticeExpected, SRC_NOTICE_EXPECTED, null, false, in.noticeEstimated);
        }
        if (PrepSteps.MEETING_STEPS.contains(phase)) {
            String d = in.meeting.get(phase);
            if (d != null) { return new Pick(d, SRC_OWN, phase, false); }
            if (PrepSteps.BOARD.equals(phase)) { return new Pick(null, null, null, tbd); }
            String b = in.meeting.get(PrepSteps.BOARD);   // 위원회 날짜가 없으면 이사회 날짜(PrepSteps.FALLBACK 과 같은 순서)
            return b != null ? new Pick(b, SRC_MILESTONE, PrepSteps.BOARD, tbd) : new Pick(null, null, null, tbd);
        }
        if (PT.equals(phase) || CEREMONY.equals(phase)) {
            String d = in.plan.get(phase);
            return d != null ? new Pick(d, SRC_OWN, phase, false) : new Pick(null, null, null, tbd);
        }
        if (PREP_PLAN.equals(phase) || PREP_WRITE.equals(phase) || PREP_APPR.equals(phase)) {   // 작성기한(PROPOSAL) 우선, 없으면 공고마감일
            if (in.apprOk && !in.submitted && in.officialDue != null) { return official(in); }   // 품의 등록 뒤~사내 제출 확인 전은 작성기한 대신 공고마감일
            return in.internalDue != null ? new Pick(in.internalDue, SRC_OWN, MS_INTERNAL, false) : official(in);
        }
        String own = in.plan.get(phase);
        if (own == null && AGREE_LEGAL.equals(phase)) { own = in.plan.get(CONTRACT_APPR); }
        if (own != null) { return new Pick(own, SRC_OWN, null, false); }
        if (EARLY_TARGET.contains(phase)) {
            for (String ms : PrepSteps.MEETING_STEPS) {
                String d = in.meeting.get(ms);
                if (d != null) { return new Pick(d, SRC_MILESTONE, ms, false); }
            }
        } else if (LATE_TARGET.contains(phase)) {
            String d = in.plan.get(CEREMONY);
            if (d != null) { return new Pick(d, SRC_MILESTONE, CEREMONY, false); }
        }
        return new Pick(null, null, null, false);
    }

    private static Pick official(In in) {
        return in.officialDue != null ? new Pick(in.officialDue, SRC_SUBMIT_DUE, PrepSteps.PROPOSAL_SUBMIT, false) : new Pick(null, null, null, false);   // 화면은 '제안 공고마감일' 이름만(기준 꼴 아님)
    }

    /**
     * 제출 줄 표기(사용자 12-14 A) — 팀장 사내 제출 확인 전에는 단계 날짜와 '빌릴 날' 중 이른 날을 그 줄의 날짜로 쓴다.
     * 빌릴 날: 품의 자료 등록 전(apprOk=false)은 제안서 작성기한(없으면 공고마감일), 등록 뒤~확인 전은 공고마감일.
     * 빌린 날이 더 이르거나 단계 날짜가 없으면 빌리고 date_source = SUBMIT_DUE(ms: 작성기한 PROPOSAL / 공고마감 PROPOSAL_SUBMIT). 같은 날이면 단계 날짜를 그대로 둔다.
     * 제안발표(PT) 뒤 단계는 제출이 끝난 건으로 보고 바꾸지 않는다(제출 장부를 안 눌러도 지난 마감이 영영 남지 않게). 추정 예상 공고일 줄도 바꾸지 않는다.
     */
    static Pick withSubmitDue(String phase, Pick p, In in) {
        if (in.submitted || SRC_NOTICE_EXPECTED.equals(p.source)) { return p; }
        if (stepNo(phase) > stepNo(PT)) {   // PT 뒤 첫 미완료 — 품의 등록됐고 확인 전이면 사내 제출 확인이 결과발표보다 먼저라 공고마감일
            if (in.apprOk && in.officialDue != null) { return new Pick(in.officialDue, SRC_SUBMIT_DUE, PrepSteps.PROPOSAL_SUBMIT, false); }
            return p;
        }
        boolean internal = !in.apprOk && in.internalDue != null;
        String limit = internal ? in.internalDue : in.officialDue;
        if (limit == null) { return p; }
        if (p.date == null || limit.compareTo(p.date) < 0) {
            return new Pick(limit, SRC_SUBMIT_DUE, internal ? MS_INTERNAL : PrepSteps.PROPOSAL_SUBMIT, false);
        }
        return p;
    }

    static final String N_REQUEST_CONFIRM = "REQUEST_SUBMIT_CONFIRM";

    /** 첫 단계가 PT이고 품의 자료가 등록됐고 팀장 확인 전이면 '팀장 제출 확인 요청'. 아니면 2인자 nextCd. */
    static String nextCd(String phase, Pick p, In in) {
        if (stepNo(phase) >= stepNo(PT) && in.apprOk && !in.submitted) { return N_REQUEST_CONFIRM; }
        return nextCd(phase, p);
    }

    /** 다음 할 일 — 단계 자신의 날짜(withSubmitDue 적용 전) 기준. 제출 마감을 골랐어도 단계 날짜 입력 안내는 그대로 둔다. */
    static String nextCd(String phase, Pick p) {
        if (SRC_NOTICE_EXPECTED.equals(p.source)) { return N_CALL; }
        if (PREP_PLAN.equals(phase)) { return N_PLAN; }
        boolean own = SRC_OWN.equals(p.source);
        if (PrepSteps.BOARD.equals(phase) && !own) { return N_BOARD; }
        if (EVENT_OWN.contains(phase) && !own) { return N_EVENT; }
        if ((EARLY_TARGET.contains(phase) || LATE_TARGET.contains(phase)) && p.date == null) { return N_TARGET; }
        return N_DO;
    }

    static Long days(LocalDate today, String date) {
        if (date == null) { return null; }
        try { return Long.valueOf(ChronoUnit.DAYS.between(today, LocalDate.parse(date))); }
        catch (DateTimeParseException e) { return null; }
    }

    /**
     * 같은 날 단계 번호 순(사용자 12-14 '앞 단계 먼저, 구간 안도 번호 순') — 사전준비와 제안서 작성은 병행되지 않아 앞 단계가 선행·긴급.
     * step_no(영업 줄)가 있으면 그 값, 없으면(디자이너·전산 줄) date_ms 로 단계 번호를 대신 정한다:
     * 위원회 5·6 · 이사회 7 · 작성기한(PROPOSAL) 9(PREP_WRITE) · 공고마감(PROPOSAL_SUBMIT) 10(PREP_APPR) · PT 11 · 협약식 16. 그 밖(날짜 없음 등)은 맨 뒤.
     */
    static int stepRank(Object stepNo, Object ms) {
        if (stepNo instanceof Number) { return ((Number) stepNo).intValue(); }
        if (PrepSteps.FIN_COMMITTEE.equals(ms)) { return stepNo(PrepSteps.FIN_COMMITTEE); }
        if (PrepSteps.BIZ_COMMITTEE.equals(ms)) { return stepNo(PrepSteps.BIZ_COMMITTEE); }
        if (PrepSteps.BOARD.equals(ms)) { return stepNo(PrepSteps.BOARD); }
        if (MS_INTERNAL.equals(ms)) { return stepNo(PREP_WRITE); }
        if (PrepSteps.PROPOSAL_SUBMIT.equals(ms)) { return stepNo(PREP_APPR); }
        if (PT.equals(ms)) { return stepNo(PT); }
        if (CEREMONY.equals(ms)) { return stepNo(CEREMONY); }
        return 99;
    }

    /** 추정 날짜(date_estimated=true)면 1, 확정·키 없음(디자이너·전산 줄)이면 0. */
    private static int estRank(Object e) { return Boolean.TRUE.equals(e) ? 1 : 0; }

    /** days 오름차순(많이 지난 순, null 맨 뒤) → 단계 번호 순(stepRank) → 확정 날짜 먼저·추정 나중 → 기관 이름 → 건 번호. 제안서·디자이너·전산 줄이 같은 비교를 쓴다. */
    static final Comparator<Map<String, Object>> ORDER = new Comparator<Map<String, Object>>() {
        @Override
        public int compare(Map<String, Object> a, Map<String, Object> b) {
            Long x = (Long) a.get("days"), y = (Long) b.get("days");
            if (x == null && y != null) { return 1; }
            if (x != null && y == null) { return -1; }
            if (x != null) { int c = x.compareTo(y); if (c != 0) { return c; } }
            int c = stepRank(a.get("step_no"), a.get("date_ms")) - stepRank(b.get("step_no"), b.get("date_ms"));
            if (c != 0) { return c; }
            c = estRank(a.get("date_estimated")) - estRank(b.get("date_estimated"));
            if (c != 0) { return c; }
            c = String.valueOf(a.get("institution_name")).compareTo(String.valueOf(b.get("institution_name")));
            return c != 0 ? c : String.valueOf(a.get("bid_case_id")).compareTo(String.valueOf(b.get("bid_case_id")));
        }
    };
}
