package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PrepStage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 기관 상세 19단계 — 단계 상태·완료 %의 서버 정본(NEXT 129 ①, 사용자 12-01 시안 C).
 * state() 는 frontend/js/preptask.js pt.stepState 의 closed·'na' 판정과 같아야 한다 — 바꾸면 화면과
 * 공용 사례 파일 src/test/resources/prep-step-parity.json 을 같이 바꾼다(PrepStepsParityTest).
 * 지연·주의 판정은 없다(사용자 12-01). 날짜가 없으면 지어내지 않는다(null).
 */
final class PrepSteps {
    static final String TARGET = "TARGET", EVENT = "EVENT";
    static final String SRC_PLAN = "PLAN", SRC_NOTICE = "NOTICE";
    static final String MEETING = "MEETING", DEADLINE = "DEADLINE";
    static final String START = "START", NOTICE_CHECK = "NOTICE_CHECK", BOARD = "BOARD", RESULT = "RESULT", PROPOSAL_SUBMIT = "PROPOSAL_SUBMIT";
    static final String DONE = "DONE", NA = "NA", OPEN = "OPEN";
    private static final String CODE = "[A-Z0-9_]{1,17}";
    private static final Set<String> MARKS = new HashSet<String>(Arrays.asList("DONE", "NA", "NONE", "IN_PROGRESS", "WON", "LOST"));

    static final List<String> ORDER = Collections.unmodifiableList(Arrays.asList(
            START, NOTICE_CHECK, "INST_ANALYSIS", "PROFIT", "FIN_COMMITTEE", "BIZ_COMMITTEE", BOARD,
            "PROPOSAL", "PRESENT_DOC", "SUBMIT_DOCS", "SUBMIT_APPR", PROPOSAL_SUBMIT, "PT",
            RESULT, "PRIORITY_NEGO", "AGREE_LEGAL", "CONTRACT_APPR", "AFTER_CARE", "CEREMONY"));
    static final Map<String, List<String>> SUBS;        // 묶음 → 칸(preptask.js subs)
    static final Map<String, List<String>> AUTO_TASKS;  // 과제가 채우는 단계 → 과제(preptask.js tasks, kind auto)
    static final Map<String, String> MILESTONES;        // 고비 → 날짜 원천(순서 = 표·달력 열 순서)
    static final Map<String, List<String>> FALLBACK;    // 단계 → 자기 날짜가 없을 때 대신 쓸 고비(앞에서부터 첫 날짜)

    static {
        Map<String, List<String>> s = new HashMap<String, List<String>>();
        s.put(BOARD, Arrays.asList("BOARD_SECRETARIAT", "BOARD_AUDIT", "BOARD_COMPLIANCE"));
        s.put("SUBMIT_APPR", Arrays.asList("SUBMIT_MONITOR", "SUBMIT_PROPERTY"));
        s.put("CONTRACT_APPR", Arrays.asList("CONTRACT_AUDIT", "CONTRACT_STRATEGY", "CONTRACT_PROPERTY", "CONTRACT_BRANCH"));
        s.put("AFTER_CARE", Arrays.asList("ATM", "KB_CARD", "IT_BUILD", "VIP", "RATE_APPROVAL"));
        SUBS = Collections.unmodifiableMap(s);
        Map<String, List<String>> a = new HashMap<String, List<String>>();
        a.put("INST_ANALYSIS", Arrays.asList("T1", "T2"));
        a.put("PROFIT", Collections.singletonList("T3"));
        AUTO_TASKS = Collections.unmodifiableMap(a);
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("FIN_COMMITTEE", SRC_PLAN); m.put("BIZ_COMMITTEE", SRC_PLAN); m.put(BOARD, SRC_PLAN);   // NEXT 143 단계 2: 세 단계 개최일은 모두 BID_PREP_PLAN(BOARD_MATERIAL.MEETING_DATE 는 사본)
        m.put(PROPOSAL_SUBMIT, SRC_NOTICE); m.put("PT", SRC_PLAN); m.put("CEREMONY", SRC_PLAN);
        MILESTONES = Collections.unmodifiableMap(m);
        Map<String, List<String>> f = new HashMap<String, List<String>>();
        List<String> early = Arrays.asList("FIN_COMMITTEE", "BIZ_COMMITTEE", BOARD);
        for (String x : Arrays.asList(NOTICE_CHECK, "INST_ANALYSIS", "PROFIT")) { f.put(x, early); }
        for (String x : Arrays.asList("FIN_COMMITTEE", "BIZ_COMMITTEE")) { f.put(x, Collections.singletonList(BOARD)); }
        for (String x : Arrays.asList("PROPOSAL", "PRESENT_DOC", "SUBMIT_DOCS", "SUBMIT_APPR")) { f.put(x, Collections.singletonList(PROPOSAL_SUBMIT)); }
        for (String x : Arrays.asList(RESULT, "PRIORITY_NEGO", "AGREE_LEGAL", "CONTRACT_APPR", "AFTER_CARE")) { f.put(x, Collections.singletonList("CEREMONY")); }
        FALLBACK = Collections.unmodifiableMap(f);
    }

    private PrepSteps() { }

    /** 형식 밖·모르는 단계면 null(가짜 단계·묶음 안 칸도 null). */
    static String byCode(String raw) { return raw != null && raw.matches(CODE) && ORDER.contains(raw) ? raw : null; }

    /** 적을 수 있는 종류 — TARGET / EVENT, 적을 수 없으면 null(START·PROPOSAL_SUBMIT). 이사회는 EVENT. */
    static String planKind(String step) {
        if (step == null || START.equals(step)) { return null; }
        String src = MILESTONES.get(step);
        if (src == null) { return TARGET; }
        return SRC_PLAN.equals(src) ? EVENT : null;
    }

    /** 자기 날짜의 종류 — TARGET·EVENT·NOTICE(START 는 null). */
    static String dateKind(String step) {
        String k = planKind(step);
        if (k != null) { return k; }
        return PROPOSAL_SUBMIT.equals(step) ? SRC_NOTICE : null;
    }

    static String msKind(String ms) { return PROPOSAL_SUBMIT.equals(ms) ? DEADLINE : MEETING; }

    static List<String> fallback(String step) {
        List<String> l = FALLBACK.get(step);
        return l == null ? Collections.<String>emptyList() : l;
    }

    static String auditTask(String kind, String step) { return (EVENT.equals(kind) ? "EV_" : "TG_") + step; }

    /** 과제 한 개(종류·상태). 상태 = PrepService.evaluate 의 LOCKED|TODO|DONE|NOT_APPLICABLE|PREPARING. */
    static final class Task {
        final String kind, state;
        Task(String kind, String state) { this.kind = kind; this.state = state; }
    }

    /** 19단계 전부의 상태. marks = 표 줄의 칸 → mark_cd(화면 row.cells 와 같은 값), tasks = 과제 코드 → Task. */
    static Map<String, String> states(String caseState, Map<String, String> marks, Map<String, Task> tasks) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (String s : ORDER) { out.put(s, state(s, caseState, marks, tasks)); }
        return out;
    }

    /** 한 단계 — DONE(끝, 완료) / NA(끝, 대상 아님) / OPEN. preptask.js pt.stepState 의 closed·glyph 'na' 와 같다. */
    static String state(String step, String caseState, Map<String, String> marks, Map<String, Task> tasks) {
        if (START.equals(step)) {   // stepState kind start
            String sc = caseState == null ? "" : caseState;
            return sc.isEmpty() || PrepService.CONFIRMED.equals(sc) || PrepService.OPEN_PENDING.equals(sc)
                    || PrepService.CANCELLED.equals(sc) ? OPEN : DONE;
        }
        if (RATE_PRE.equals(step)) { return OPEN; }   // ORDER 밖 기록 단계 — 손 칸 mark 가 없고 판정은 state(StageIn) 쪽이다
        String m = mark(marks.get(step));
        if (NOTICE_CHECK.equals(step)) { return "DONE".equals(m) ? DONE : OPEN; }            // kind notice — 대상 아님 없음
        if (RESULT.equals(step)) { return "WON".equals(m) || "LOST".equals(m) ? DONE : "NA".equals(m) ? NA : OPEN; }   // 옛 DONE·진행은 다시 고르기 전
        if (BOARD.equals(step)) {                                                              // kind board
            Task t5 = tasks.get("T5");
            boolean docDone = t5 != null && "DONE".equals(t5.state);
            boolean docClosed = docDone || (t5 != null && "NOT_APPLICABLE".equals(t5.state));
            int[] g = group(SUBS.get(BOARD), marks);
            if (!docClosed || g[0] + g[1] != g[2]) { return OPEN; }
            return g[0] + (docDone ? 1 : 0) > 0 ? DONE : NA;
        }
        List<String> subs = SUBS.get(step);
        if (subs != null) {                                                                    // kind group
            int[] g = group(subs, marks);
            if (g[2] == 0 || g[0] + g[1] != g[2]) { return OPEN; }
            return g[0] > 0 ? DONE : NA;
        }
        List<String> auto = AUTO_TASKS.get(step);
        if (auto != null) {                                                                    // kind auto — 과제가 먼저
            List<Task> live = new ArrayList<Task>(), must = new ArrayList<Task>();
            for (String cd : auto) {
                Task t = tasks.get(cd);
                if (t == null || "PREPARING".equals(t.state)) { continue; }
                live.add(t);
                if (!"OPTIONAL".equals(t.kind)) { must.add(t); }
            }
            List<Task> ts = must.isEmpty() ? live : must;
            if (!ts.isEmpty()) {
                int done = 0, na = 0;
                for (Task t : ts) { if ("DONE".equals(t.state)) { done++; } else if ("NOT_APPLICABLE".equals(t.state)) { na++; } }
                if (done + na != ts.size()) { return OPEN; }
                return done > 0 ? DONE : NA;
            }
        }
        return "DONE".equals(m) ? DONE : "NA".equals(m) ? NA : OPEN;                           // kind manual·proposal(과제 없는 auto 포함)
    }

    // ---- 5·6·7단계(위원회 2개·이사회) 개최 여부·구획·상태(NEXT 143 단계 1 — 새 함수만, 아직 아무도 부르지 않는다) ----
    static final String FIN_COMMITTEE = "FIN_COMMITTEE", BIZ_COMMITTEE = "BIZ_COMMITTEE";
    static final List<String> MEETING_STEPS = Collections.unmodifiableList(Arrays.asList(FIN_COMMITTEE, BIZ_COMMITTEE, BOARD));   // 개최일을 plan 에서 읽는 세 단계
    static final String H_TARGET = "TARGET", H_NON_TARGET = "NON_TARGET", H_UNKNOWN = "UNKNOWN";
    static final String DONE_NEXT = "NEXT", DONE_LEGACY = "LEGACY";
    static final String SEC_DATE = "DATE", SEC_MAT_CHECK = "MAT_CHECK", SEC_RESULT = "RESULT", SEC_CELLS = "CELLS", SEC_DOC = "DOC";

    // ---- 제시 금리 승인(영업관리부) RATE_PRE — NEXT 145 서버 3b. 결재가 아니라 담당 영업의 체크(승인 받음 / 대상 아님) + 승인일 + 승인 문서(첨부 종류 RATE_PRE).
    // ⚠️ 아직 ORDER·FALLBACK·현황 표 칸에 넣지 않는다 — 화면 STEPS 와의 짝맞춤(PrepStepsParityTest·prep-step-parity.json)이 있어 화면 작업(143 단계 5)과 함께 넣는다.
    // 그래서 지금은 'ORDER 밖의 기록 단계'다: 단계 기록 표(BID_PREP_STAGE)에 쓰고 상세 응답 stages.RATE_PRE 로만 나간다. 완료 표시(DONE_YN)·[다음]은 쓰지 않는다.
    static final String RATE_PRE = "RATE_PRE";
    static final String R_APPROVED = "APPROVED";   // 한 개정의 RESULT_CD — '승인 받음'(HOLD TARGET + FACT_DATE 승인일)
    /**
     * 이 시각 전에 닫힌 옛 건만 '대상 아님'으로 추정한다(UTC ISO — BID_PREP.CONFIRMED_AT·Times.nowIso 와 같은 모양이라 문자열 비교, KST 날짜 비교 금지).
     * 커밋(배포) 시각으로 맞춘다. 늦게 잡으면 새 건이 추정에 걸려 빠뜨린 일이 숨고, 이르게 잡으면 '확인 필요' 쪽으로 틀린다(안전한 쪽).
     */
    static final String RATE_PRE_SINCE = "2026-12-03T22:55:00.000000+00:00";

    /** 개최 여부 판정 입력. 서비스가 모아서 넘긴다(DB 없음). rev = 현재 BID_PREP_STAGE 개정 또는 null. */
    static final class StageIn {
        final String step;
        PrepStage rev;                                       // null = 기록 없음(기존 건 추정)
        String planDate;                                     // 개최일(없으면 null)
        boolean planTbd;                                     // 개최일 '미정' 체크
        Map<String, String> marks = Collections.emptyMap();  // 손 칸 mark(FIN·BIZ 는 marks[단계], 이사회는 3칸)
        Map<String, Task> tasks = Collections.emptyMap();    // 이사회 T5 판정용
        boolean matExists;                                   // 이사회 자료 행이 있음
        String matResult;                                    // 현재 자료의 결과(PASSED / REJECTED / 그 밖)
        Long matId;                                          // 현재 자료 id
        Integer matSnapNo;                                   // 현재 자료 버전
        // RATE_PRE 전용(NEXT 145) — 서비스가 모아서 넘긴다
        String confirmedAt;                                  // BID_PREP.CONFIRMED_AT(제안 확정 시각, UTC ISO)
        String boardState;                                   // 같은 건 BOARD 단계 판정(DONE / NA / OPEN) — 개정이 없거나 되돌렸을 때만 서비스가 계산한다
        String boardClosedAt;                                // BOARD 가 닫힌 시각 증거(UTC ISO) — 증명할 수 없으면 null(= 추정하지 않음)
        int docCount;                                        // 유효 RATE_PRE 첨부 수
        StageIn(String step) { this.step = step; }
    }

    /** 개최 여부 + 옛 완료를 이어받는지(기록이 없고 옛 칸이 완료일 때 true). */
    static final class Hold {
        final String cd;
        final boolean legacyDone;
        Hold(String cd, boolean legacyDone) { this.cd = cd; this.legacyDone = legacyDone; }
    }

    /** 세 단계인지(코드 FIN_COMMITTEE / BIZ_COMMITTEE / BOARD). */
    static boolean isStageStep(String step) { return FIN_COMMITTEE.equals(step) || BIZ_COMMITTEE.equals(step) || BOARD.equals(step); }

    /** 단계 기록 표를 쓰는 단계 — 세 단계 + RATE_PRE(ORDER 밖). isStageStep 은 그대로 둔다(077 미정·UI 필수 규칙을 RATE_PRE 에 넓히지 않는다). */
    static boolean isRecordStep(String step) { return isStageStep(step) || RATE_PRE.equals(step); }

    /**
     * RATE_PRE '대상 아님' 추정(읽을 때만, DB 에 쓰지 않는다 — security P1-1). 아래를 모두 만족할 때만 true — 하나라도 어기면 추정하지 않는다(= '확인 필요', 안전한 쪽).
     * ⓐ 개정이 없거나 마지막 개정이 UNKNOWN(되돌림) ⓑ 같은 건 BOARD 판정이 DONE 또는 NA ⓒ 제안 확정 시각 &lt; RATE_PRE_SINCE
     * ⓓ BOARD 가 닫힌 시각을 증명할 수 있고 그 시각도 RATE_PRE_SINCE 이전(증명 시각이 없으면 추정하지 않는다).
     */
    static boolean ratePreInferred(StageIn in) {
        boolean noChoice = in.rev == null || !(H_TARGET.equals(in.rev.getHoldCd()) || H_NON_TARGET.equals(in.rev.getHoldCd()));
        boolean boardClosed = DONE.equals(in.boardState) || NA.equals(in.boardState);
        return noChoice && boardClosed && beforeSince(in.confirmedAt) && beforeSince(in.boardClosedAt);
    }

    private static boolean beforeSince(String isoUtc) { return isoUtc != null && !isoUtc.isEmpty() && isoUtc.compareTo(RATE_PRE_SINCE) < 0; }

    /** 개최 여부 — 개정이 있으면 그 값, 없으면 기존 건 사실 추정(데이터는 고치지 않는다). 첫 쓰기의 기준값도 이 결과다. */
    static Hold hold(StageIn in) {
        if (RATE_PRE.equals(in.step)) {   // 명시 체크(TARGET·NON_TARGET)가 이긴다. 기록 없음·되돌림(UNKNOWN)은 추정 또는 '확인 필요'
            if (in.rev != null && (H_TARGET.equals(in.rev.getHoldCd()) || H_NON_TARGET.equals(in.rev.getHoldCd()))) { return new Hold(in.rev.getHoldCd(), false); }
            return new Hold(ratePreInferred(in) ? H_NON_TARGET : H_UNKNOWN, false);
        }
        if (in.rev != null && in.rev.getHoldCd() != null && !in.rev.getHoldCd().isEmpty()) { return new Hold(in.rev.getHoldCd(), false); }
        if (FIN_COMMITTEE.equals(in.step) || BIZ_COMMITTEE.equals(in.step)) {
            String m = mark(in.marks.get(in.step));
            if ("DONE".equals(m)) { return new Hold(H_TARGET, true); }
            if ("NA".equals(m)) { return new Hold(H_NON_TARGET, false); }
            if ("IN_PROGRESS".equals(m)) { return new Hold(H_TARGET, false); }
            return new Hold(H_UNKNOWN, false);
        }
        if (BOARD.equals(in.step)) {
            if (DONE.equals(state(BOARD, "IN_PROGRESS", in.marks, in.tasks))) { return new Hold(H_TARGET, true); }
            int[] g = group(SUBS.get(BOARD), in.marks);
            if (g[1] == g[2] && !in.matExists) { return new Hold(H_NON_TARGET, false); }
            if (in.matExists || g[0] + g[1] > 0 || anyMark(SUBS.get(BOARD), in.marks)) { return new Hold(H_TARGET, false); }
        }
        return new Hold(H_UNKNOWN, false);
    }

    private static boolean anyMark(List<String> cells, Map<String, String> marks) {
        for (String c : cells) { if (!"NONE".equals(mark(marks.get(c)))) { return true; } }
        return false;
    }

    /** 이사회 구획 2 확인 뒤 자료 버전이 바뀌었는가(확인한 적 있는데 지금 자료·버전과 다름). */
    static boolean matCheckStale(StageIn in) {
        PrepStage r = in.rev;
        return BOARD.equals(in.step) && r != null && r.getMatId() != null && !matChecked(in);
    }

    private static boolean matChecked(StageIn in) {
        PrepStage r = in.rev;
        return r != null && r.getMatId() != null && in.matId != null && r.getMatId().equals(in.matId)
                && r.getMatSnapNo() != null && in.matSnapNo != null && r.getMatSnapNo().equals(in.matSnapNo);
    }

    /** 필수 구획이 끝났는지(선택 구획인 자료·추가·발표·결과 문서는 판정하지 않는다). 키 순서 = 화면 순서. */
    static Map<String, Boolean> sections(StageIn in) {
        Map<String, Boolean> out = new LinkedHashMap<String, Boolean>();
        if (RATE_PRE.equals(in.step)) {   // 승인 받음 / 승인일 / 승인 문서 — 개최일(plan)은 쓰지 않는다
            out.put(SEC_RESULT, in.rev != null && R_APPROVED.equals(in.rev.getResultCd()));
            out.put(SEC_DATE, in.rev != null && in.rev.getFactDate() != null && !in.rev.getFactDate().isEmpty());
            out.put(SEC_DOC, in.docCount > 0);
            return out;
        }
        boolean dated = (in.planDate != null && !in.planDate.isEmpty()) || in.planTbd;
        out.put(SEC_DATE, dated);
        if (BOARD.equals(in.step)) {
            out.put(SEC_MAT_CHECK, matChecked(in));
            out.put(SEC_RESULT, "PASSED".equals(in.matResult) || "REJECTED".equals(in.matResult));
            int[] g = group(SUBS.get(BOARD), in.marks);
            out.put(SEC_CELLS, g[0] + g[1] == g[2]);
        } else {
            out.put(SEC_RESULT, in.rev != null && in.rev.getResultCd() != null && !in.rev.getResultCd().isEmpty());
        }
        return out;
    }

    /**
     * 단계 상태 — NON_TARGET → NA / TARGET 이고 완료 표시가 있고(옛 완료 LEGACY 이거나 필수 구획이 모두 끝남) → DONE / 그 밖 → OPEN.
     * 구획을 나중에 되돌리면 완료 표시는 남지만 상태는 OPEN 이다(done_stale).
     */
    static String state(StageIn in) {
        Hold h = hold(in);
        if (H_NON_TARGET.equals(h.cd)) { return NA; }
        if (RATE_PRE.equals(in.step)) {   // 승인 받음 + 승인일 + 문서 1개 이상 → DONE, 그 밖(문서 없음·확인 필요) → OPEN. 완료 표시(DONE_YN)를 쓰지 않아 done_stale 이 없다
            return H_TARGET.equals(h.cd) && !sections(in).containsValue(Boolean.FALSE) ? DONE : OPEN;
        }
        if (!H_TARGET.equals(h.cd)) { return OPEN; }
        if (!doneMarked(in, h)) { return OPEN; }
        return legacyDone(in, h) || !sections(in).containsValue(Boolean.FALSE) ? DONE : OPEN;
    }

    /** 완료 표시가 남았는데 필수 구획이 다시 열렸는가(옛 완료는 해당 없음). */
    static boolean doneStale(StageIn in) {
        Hold h = hold(in);
        return H_TARGET.equals(h.cd) && doneMarked(in, h) && !legacyDone(in, h) && sections(in).containsValue(Boolean.FALSE);
    }

    private static boolean doneMarked(StageIn in, Hold h) {
        return in.rev != null ? in.rev.getDoneYn() == 1 : h.legacyDone;
    }

    private static boolean legacyDone(StageIn in, Hold h) {
        return in.rev != null ? in.rev.getDoneYn() == 1 && DONE_LEGACY.equals(in.rev.getDoneSrc()) : h.legacyDone;
    }

    private static String mark(String raw) { return raw != null && MARKS.contains(raw) ? raw : "NONE"; }

    private static int[] group(List<String> subs, Map<String, String> marks) {
        int done = 0, na = 0;
        for (String c : subs) { String x = mark(marks.get(c)); if ("DONE".equals(x)) { done++; } else if ("NA".equals(x)) { na++; } }
        return new int[]{done, na, subs.size()};
    }

    /** {마친 수, 대상 아님 수, 해당 수(19 − 대상 아님)}. */
    static int[] progress(Map<String, String> states) {
        int done = 0, na = 0;
        for (String s : ORDER) { String x = states.get(s); if (DONE.equals(x)) { done++; } else if (NA.equals(x)) { na++; } }
        return new int[]{done, na, ORDER.size() - na};
    }

    /** 반올림(half-up) 정수 %, 해당 0 이면 null. 부동소수 없이. */
    static Integer pct(int done, int applicable) {
        return applicable <= 0 ? null : Integer.valueOf((done * 200 + applicable) / (2 * applicable));
    }

    /** 순서대로 처음 OPEN 인 단계(없으면 null). */
    static String firstOpen(Map<String, String> states) {
        for (String s : ORDER) { if (OPEN.equals(states.get(s))) { return s; } }
        return null;
    }
}
