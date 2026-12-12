package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PrepStage;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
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
 * 기관 상세 진행 순서(ORDER)와 단계 상태·완료율 계산. 기존 RATE_PRE 코드는 일정·이력 호환을 위해 별도로 해석한다.
 * state() 는 frontend/js/preptask.js pt.stepState 의 closed·'na' 판정과 같아야 한다 — 바꾸면 화면과
 * 공용 사례 파일 src/test/resources/prep-step-parity.json 을 같이 바꾼다(PrepStepsParityTest).
 * 지연·주의 판정은 없다(사용자 12-01). 날짜가 없으면 지어내지 않는다(null).
 */
final class PrepSteps {
    static final String TARGET = "TARGET", EVENT = "EVENT";
    static final String SRC_PLAN = "PLAN", SRC_NOTICE = "NOTICE";
    static final String MEETING = "MEETING", DEADLINE = "DEADLINE";
    static final String START = "START", NOTICE_CHECK = "NOTICE_CHECK", BOARD = "BOARD", RESULT = "RESULT", PROPOSAL_SUBMIT = "PROPOSAL_SUBMIT";
    static final String FINAL_SUBMIT_DUE = "FINAL_SUBMIT_DUE";   // 공고가 없는 건의 수기 제출일. 단계 목록에는 넣지 않는다.
    static final String DONE = "DONE", NA = "NA", OPEN = "OPEN";
    static final Set<String> RETIRED = Collections.unmodifiableSet(Collections.singleton("PRESENT_DOC"));
    /** 제시 금리 승인(영업관리부) — NEXT 145. 결재 아님: 담당 자기 기록. 12-06 사용자: 가결위와 같은 구성(대상/비대상/확인 필요 · 1 승인일자 · 2 금리 승인안 · 3 담당자 파일 · 4 승인 결과 확인(선택) · [다음] 완료). */
    static final String RATE_PRE = "RATE_PRE";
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
        s.put(BOARD, Arrays.asList("BOARD_SECRETARIAT", "BOARD_AUDIT", "BOARD_MONITOR", "BOARD_COMPLIANCE"));
        s.put("SUBMIT_APPR", Arrays.asList("SUBMIT_MONITOR", "SUBMIT_PROPERTY"));
        s.put("CONTRACT_APPR", Arrays.asList("CONTRACT_AUDIT", "CONTRACT_MONITOR", "CONTRACT_STRATEGY",
                "CONTRACT_PROPERTY", "CONTRACT_LEGAL", "CONTRACT_BRANCH"));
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
        f.put(RATE_PRE, Arrays.asList(BOARD, PROPOSAL_SUBMIT));   // NEXT 145 — 목표일이 없으면 이사회 개최일 → 제안서 제출 마감
        for (String x : Arrays.asList("PROPOSAL", "PRESENT_DOC", "SUBMIT_DOCS", "SUBMIT_APPR")) { f.put(x, Collections.singletonList(PROPOSAL_SUBMIT)); }
        for (String x : Arrays.asList(RESULT, "PRIORITY_NEGO", "AGREE_LEGAL", "CONTRACT_APPR", "AFTER_CARE")) { f.put(x, Collections.singletonList("CEREMONY")); }
        FALLBACK = Collections.unmodifiableMap(f);
    }

    private PrepSteps() { }

    /** 형식 밖·모르는 단계면 null(가짜 단계·묶음 안 칸도 null). */
    // 기존 일정과 이력에서 사용한 RATE_PRE 코드도 해석한다.
    static String byCode(String raw) {
        return raw != null && raw.matches(CODE) && (ORDER.contains(raw) || RATE_PRE.equals(raw)) ? raw : null;
    }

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

    /** ORDER 각 단계의 상태. marks = 표의 칸 코드 → mark_cd, tasks = 과제 코드 → Task. */
    static Map<String, String> states(String caseState, Map<String, String> marks, Map<String, Task> tasks) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (String s : ORDER) { out.put(s, state(s, caseState, marks, tasks)); }
        return out;
    }

    /** 한 단계 — DONE(끝, 완료) / NA(끝, 대상 아님) / OPEN. preptask.js pt.stepState 의 closed·glyph 'na' 와 같다. */
    static String state(String step, String caseState, Map<String, String> marks, Map<String, Task> tasks) {
        if (RETIRED.contains(step)) { return NA; }
        if (START.equals(step)) {   // stepState kind start
            String sc = caseState == null ? "" : caseState;
            return sc.isEmpty() || PrepService.CONFIRMED.equals(sc) || PrepService.OPEN_PENDING.equals(sc)
                    || PrepService.CANCELLED.equals(sc) ? OPEN : DONE;
        }
        if (RATE_PRE.equals(step)) { return OPEN; }   // NEXT 145 — 손 칸 mark 가 없다. 판정은 state(StageIn)(단계 기록·문서·추정)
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
    static final String SEC_DATE = "DATE", SEC_MAT_CHECK = "MAT_CHECK", SEC_RESULT = "RESULT", SEC_CELLS = "CELLS";
    /** 위원회 구획 2 '승인안'(사용자 12-05, 091) — 필수 구획 키. */
    static final String SEC_SHEET = "SHEET";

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
        // NEXT 145 RATE_PRE 전용
        String confirmedAt;                                  // BID_PREP.CONFIRMED_AT(UTC ISO)
        String boardState;                                   // 같은 건 이사회 판정 DONE/NA/OPEN(boardStateForRatePre)
        String boardClosedAt;                                // 이사회 판정에 쓰인 기록 중 가장 늦은 시각(모르면 null)
        int docCount;                                        // 무효 아닌 RATE_PRE(구획 4 승인 문서) 첨부 수 — RATE_DOC(담당자 파일)는 세지 않는다
        int docExtra;                                        // 무효 아닌 RATE_DOC(구획 3 담당자 파일) 첨부 수 — 추정 판정(ratePreInferred)에만 더한다(security 12-06)
        boolean sheetReady;                                  // 위원회·금리 승인 — 지우지 않은 승인안에 값 있는 줄 1개 이상(사용자 12-05·12-06, PrepCmtSheet.ready)
        boolean sheetEver;                                   // 위원회·금리 승인 — 그 단계에 승인안을 한 번이라도 만들었는가(지운 것 포함). 옛 완료 유지 판정용(security 12-05)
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

    /** 개최 여부(hold)·[다음](done) 끝점을 받는 단계 — 세 단계 + 금리 승인(사용자 12-06). isStageStep 은 그대로 둔다(개최일 plan·MEETING_STEPS 용). */
    static boolean isHoldStep(String step) { return isStageStep(step) || RATE_PRE.equals(step); }

    /** 개최 여부 — 개정이 있으면 그 값, 없으면 기존 건 사실 추정(데이터는 고치지 않는다). 첫 쓰기의 기준값도 이 결과다. */
    static Hold hold(StageIn in) {
        if (RATE_PRE.equals(in.step)) {   // 체크(승인 받음·대상 아님)가 이긴다. 기록 없음·되돌림(UNKNOWN)이면 추정
            String c = in.rev == null ? null : in.rev.getHoldCd();
            if (H_TARGET.equals(c) || H_NON_TARGET.equals(c)) { return new Hold(c, false); }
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
        return BOARD.equals(in.step) && r != null && r.getMatId() != null
                && r.getMatSnapNo() != null && r.getMatSnapNo().intValue() > 0 && !matChecked(in);   // 버전 0 확인(12-11 이전 기록)은 '바뀜'이 아니라 '확인 전'
    }

    private static boolean matChecked(StageIn in) {
        PrepStage r = in.rev;
        return r != null && r.getMatId() != null && in.matId != null && r.getMatId().equals(in.matId)
                && r.getMatSnapNo() != null && in.matSnapNo != null && r.getMatSnapNo().equals(in.matSnapNo)
                && in.matSnapNo.intValue() > 0;   // 12-11 (10)-5 — 저장본(버전 1 이상)을 확인해야 확인이다
    }

    /** 필수 구획이 끝났는지(위원회: 개최일·승인안 — 결과는 선택, 사용자 12-05. 선택 구획인 자료·추가·발표·결과 문서는 판정하지 않는다). 키 순서 = 화면 순서. */
    static Map<String, Boolean> sections(StageIn in) {
        Map<String, Boolean> out = new LinkedHashMap<String, Boolean>();
        if (RATE_PRE.equals(in.step)) {   // 사용자 12-06 — 1 승인일자(087 FACT_DATE, '미정' 없음) + 2 금리 승인안(A·B 모두 적힌 줄 1개 이상). 승인 문서(구획 4)는 선택
            out.put(SEC_DATE, in.rev != null && in.rev.getFactDate() != null && !in.rev.getFactDate().isEmpty());
            out.put(SEC_SHEET, in.sheetReady);
            return out;
        }
        if (FIN_COMMITTEE.equals(in.step) || BIZ_COMMITTEE.equals(in.step)) {   // 사용자 12-05 — 위원회: 개최일(미정은 끝난 것이 아님) + 승인안. 결과 등록·결과 문서는 선택 구획
            out.put(SEC_DATE, in.planDate != null && !in.planDate.isEmpty());
            out.put(SEC_SHEET, in.sheetReady);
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
        if (!H_TARGET.equals(h.cd)) { return OPEN; }
        if (ratePreLegacyDone(in)) { return DONE; }   // 12-06 — 12-04 방식으로 이미 끝난 금리 승인([다음] 표시 없음)
        if (!doneMarked(in, h)) { return OPEN; }
        return legacyDone(in, h) || cmtLegacyDone(in) || !sections(in).containsValue(Boolean.FALSE) ? DONE : OPEN;
    }

    /** 완료 표시가 남았는데 필수 구획이 다시 열렸는가(옛 완료는 해당 없음). 금리 승인도 12-06 부터 위원회와 같다. */
    static boolean doneStale(StageIn in) {
        Hold h = hold(in);
        return H_TARGET.equals(h.cd) && doneMarked(in, h) && !legacyDone(in, h) && !cmtLegacyDone(in) && !ratePreLegacyDone(in)
                && sections(in).containsValue(Boolean.FALSE);
    }

    /**
     * 위원회 옛 완료 유지(팀 결정 12-05, security 3번) — [다음]으로 완료 표시가 있고(호출자가 doneMarked 확인), 그 단계에 승인안을 한 번도 만들지 않았고,
     * 옛 기준(개최일 또는 미정 + 결과 등록)을 만족하면 DONE 으로 본다. 새 건은 done() 이 새 구획(개최일·승인안)을 요구하므로 이 길로 완료를 새로 얻지 못한다.
     * 승인안을 한 번이라도 만들면(지웠어도) 새 규칙만 따른다.
     */
    private static boolean cmtLegacyDone(StageIn in) {
        if (!FIN_COMMITTEE.equals(in.step) && !BIZ_COMMITTEE.equals(in.step)) { return false; }
        if (in.sheetEver || in.rev == null) { return false; }
        boolean dated = (in.planDate != null && !in.planDate.isEmpty()) || in.planTbd;
        boolean result = in.rev.getResultCd() != null && !in.rev.getResultCd().isEmpty();
        return dated && result;
    }

    /**
     * 금리 승인 옛 완료 유지(팀 결정 12-06, cmtLegacyDone 과 같은 생각) — 12-04 기준(승인 받음 + 승인일 + 승인 문서 1개 이상)을 채웠고
     * 그 단계에 승인안을 한 번도 만들지 않았으면(지운 것 포함) [다음] 없이도 DONE. RESULT_CD=APPROVED 는 없앤 /approval 끝점만 썼다 —
     * 새 끝점(hold·approved-on·done)은 쓰기 직전 이 판정이 참일 때만 RESULT_CD 를 이어받는다(security 12-06 (a)): 자격을 한 번 잃으면 null 이 되어 다시 얻지 못한다.
     * 승인일을 지우거나 승인 문서를 모두 무효로 하면 풀린다(12-04 와 같다). 승인안을 한 번이라도 만들면 새 규칙(승인일·승인안·[다음])만 따른다.
     */
    static boolean ratePreLegacyDone(StageIn in) {
        if (!RATE_PRE.equals(in.step) || in.sheetEver || in.rev == null) { return false; }
        String d = in.rev.getFactDate();
        return H_TARGET.equals(in.rev.getHoldCd()) && R_APPROVED.equals(in.rev.getResultCd()) && d != null && !d.isEmpty() && in.docCount > 0;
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

    /** {마친 수, 대상 아님 수, 해당 수(ORDER 크기 − 대상 아님)}. */
    static int[] progress(Map<String, String> states) {
        int done = 0, na = 0;
        for (String s : ORDER) { String x = states.get(s); if (DONE.equals(x)) { done++; } else if (NA.equals(x)) { na++; } }
        return new int[]{done, na, ORDER.size() - na};
    }

    /**
     * 기관 상세(preptask.js pt.phaseModel)와 같은 16단계 기준 — {끝난 수(DONE·NA 모두), 전체 16}. 분모는 늘 16(대상 아님도 분모에 남는다, 사용자 12-12).
     * 사전준비 7 + 제안서 작성 4(planOk·writeOk·apprOk·PT) + 협약 5(결과·우선협상·협약서(+협약체결품의)·사후관리·협약식).
     * 제안서 작성 4단계는 서버 마크 칸이 아니라 사실 값이다 — planOk=담당자+작성기한, writeOk=확정본+필수서류 모두 준비, apprOk=품의 자료 1건 이상, ptOk=발표 날짜·시각·장소.
     * PT 는 옛 PT 칸이 DONE·NA 여도 끝난 것으로 센다(preptask.js 1652). 바꾸면 화면(preptask.js)과 같이 바꾼다.
     */
    static int[] detailProgress(Map<String, String> st, boolean planOk, boolean writeOk, boolean apprOk, boolean ptOk) {
        int done = 0, total = 0;
        for (String s : Arrays.asList(START, NOTICE_CHECK, "INST_ANALYSIS", "PROFIT", "FIN_COMMITTEE", "BIZ_COMMITTEE", BOARD,
                RESULT, "PRIORITY_NEGO", "AFTER_CARE", "CEREMONY")) {
            total++;
            if (closedState(st.get(s))) { done++; }
        }
        total++;   // 협약서 — 협약체결품의 6칸을 안에 넣어 한 단계로 센다
        if (closedState(st.get("AGREE_LEGAL")) && closedState(st.get("CONTRACT_APPR"))) { done++; }
        total += 4;
        if (planOk) { done++; }
        if (writeOk) { done++; }
        if (apprOk) { done++; }
        if (ptOk || closedState(st.get("PT"))) { done++; }
        return new int[]{done, total};
    }

    private static boolean closedState(String s) { return DONE.equals(s) || NA.equals(s); }

    /** 반올림(half-up) 정수 %, 해당 0 이면 null. 부동소수 없이. */
    static Integer pct(int done, int applicable) {
        return applicable <= 0 ? null : Integer.valueOf((done * 200 + applicable) / (2 * applicable));
    }

    /** 순서대로 처음 OPEN 인 단계(없으면 null). */
    static String firstOpen(Map<String, String> states) {
        for (String s : ORDER) { if (OPEN.equals(states.get(s))) { return s; } }
        return null;
    }

    /** 요약의 '지금 단계' — 뒤 구간이 시작됐으면 그 구간의 첫 미완료 칸. 앞에 남은 칸은 진행률이 말한다. */
    static String currentStep(Map<String, String> states, boolean proposalStarted) {
        int from = 0;
        if (DONE.equals(states.get(RESULT))) {
            from = ORDER.indexOf(RESULT);
        } else {
            boolean started = proposalStarted;
            for (String s : ORDER.subList(ORDER.indexOf("PROPOSAL"), ORDER.indexOf(RESULT))) {
                started = started || DONE.equals(states.get(s));
            }
            if (started) { from = ORDER.indexOf("PROPOSAL"); }
        }
        for (String s : ORDER.subList(from, ORDER.size())) { if (OPEN.equals(states.get(s))) { return s; } }
        return firstOpen(states);
    }

    // ---- NEXT 145 3b: 제시 금리 승인 RATE_PRE — 추정(읽을 때만, 저장 안 함) ----
    static final String R_APPROVED = "APPROVED", SEC_DOC = "DOC";
    /** 구현일(KST). 이날 KST 자정 전에 '제안 확정'과 '이사회 판정'이 모두 끝난 옛 건만 추정 대상(규칙집 기관 상세 85줄, security P1-1). -write 는 3b 를 커밋하는 날짜로 맞춘다. */
    static final String RATE_PRE_SINCE_KST = "2026-12-04";
    static final Instant RATE_PRE_SINCE = LocalDate.parse(RATE_PRE_SINCE_KST).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant();

    /** 기록이 없거나 되돌린(UNKNOWN) 옛 건 — 문서가 없고, 이사회가 DONE/NA 이고, 확정·이사회 판정 시각이 모두 구현일 전일 때만 '대상 아님'으로 읽는다. */
    static boolean ratePreInferred(StageIn in) {
        if (!RATE_PRE.equals(in.step)) { return false; }
        String c = in.rev == null ? null : in.rev.getHoldCd();
        boolean noChoice = c == null || c.isEmpty() || H_UNKNOWN.equals(c);
        boolean boardClosed = DONE.equals(in.boardState) || NA.equals(in.boardState);
        return noChoice && in.docCount == 0 && in.docExtra == 0 && boardClosed && beforeSince(in.confirmedAt) && beforeSince(in.boardClosedAt);
    }

    /**
     * 금리 승인 추정용 이사회 판정(보수적 — '닫힘'을 덜 말하는 쪽 = 확인 필요 쪽).
     * BOARD 개정이 있으면: 명시 NON_TARGET → NA, 옛 완료(LEGACY)를 이어받은 TARGET → DONE, 그 밖(새 [다음] 완료 포함) → OPEN(구획 판정을 하지 않는다).
     * 개정이 없으면 state(StageIn) 그대로(옛 3칸·T5·자료 유무만 쓴다 — 기록 없음 경로는 구획을 보지 않는다).
     */
    static String boardStateForRatePre(PrepStage boardRev, Map<String, String> marks, boolean t5Done, boolean matExists) {
        if (boardRev != null && boardRev.getHoldCd() != null && !boardRev.getHoldCd().isEmpty()) {
            if (H_NON_TARGET.equals(boardRev.getHoldCd())) { return NA; }
            return H_TARGET.equals(boardRev.getHoldCd()) && boardRev.getDoneYn() == 1 && DONE_LEGACY.equals(boardRev.getDoneSrc()) ? DONE : OPEN;
        }
        StageIn b = new StageIn(BOARD);
        b.marks = marks == null ? Collections.<String, String>emptyMap() : marks;
        b.matExists = matExists;
        Map<String, Task> t = new HashMap<String, Task>();
        t.put("T5", new Task("REQUIRED", t5Done ? "DONE" : "TODO"));
        b.tasks = t;
        return state(b);
    }

    /** 가장 늦은 시각 문자열(비교는 Instant). 비었거나 하나라도 없거나 읽을 수 없으면 null(시각을 모르면 추정하지 않는다). */
    static String latestIso(List<String> times) {
        if (times == null || times.isEmpty()) { return null; }
        String best = null;
        Instant bi = null;
        for (String t : times) {
            Instant i = instantOf(t);
            if (i == null) { return null; }
            if (bi == null || i.isAfter(bi)) { bi = i; best = t; }
        }
        return best;
    }

    /** UTC·KST 등 오프셋이 있는 ISO 시각이 구현일(KST 자정) 전인가. 없거나 읽을 수 없으면 false. */
    static boolean beforeSince(String iso) {
        Instant i = instantOf(iso);
        return i != null && i.isBefore(RATE_PRE_SINCE);
    }

    private static Instant instantOf(String iso) {
        if (iso == null || iso.trim().isEmpty()) { return null; }
        try { return OffsetDateTime.parse(iso.trim()).toInstant(); } catch (DateTimeParseException e) { return null; }
    }
}
