package com.kbstar.kgi.ggreport.web.service;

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
    static final String SRC_PLAN = "PLAN", SRC_BOARD = "BOARD_MATERIAL", SRC_NOTICE = "NOTICE";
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
        m.put("FIN_COMMITTEE", SRC_PLAN); m.put("BIZ_COMMITTEE", SRC_PLAN); m.put(BOARD, SRC_BOARD);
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

    /** 적을 수 있는 종류 — TARGET / EVENT, 적을 수 없으면 null(START·BOARD·PROPOSAL_SUBMIT). */
    static String planKind(String step) {
        if (step == null || START.equals(step)) { return null; }
        String src = MILESTONES.get(step);
        if (src == null) { return TARGET; }
        return SRC_PLAN.equals(src) ? EVENT : null;
    }

    /** 자기 날짜의 종류 — TARGET·EVENT·BOARD_MATERIAL·NOTICE(START 는 null). */
    static String dateKind(String step) {
        String k = planKind(step);
        if (k != null) { return k; }
        return BOARD.equals(step) ? SRC_BOARD : PROPOSAL_SUBMIT.equals(step) ? SRC_NOTICE : null;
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
