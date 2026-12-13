package com.kbstar.kgi.ggreport.web.support;

import javax.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 사전준비 요청이 싣는 "어느 화면·어느 버튼" 식별자({@code X-Screen-Id}·{@code X-Button-Id}). {@link BoardUiIds} 와 같은 규칙 —
 * 허용 목록 밖의 값은 원문을 저장하지 않고 {@code UNKNOWN} 으로 바꾼다(400 아님 — 머리글 필수화는 NEXT 68 S8). ⚠️ 클라이언트 자기신고 값이다.
 * 결재함(approvals.js)이 개설·기획승인 결재를 회수·승인·반려할 때 보내는 approvals_mine/cancel_request·approvals_inbox/approve|reject 도 여기서 거른다.
 * [제안 확정]은 입찰 현황판에서만 한다(사용자 11-25 0시, NEXT 114) — 감사 칸은 {@link #forConfirm} 으로 bid_board/confirm 만 유효로 남긴다.
 * map_popover·bid_notice 는 다른 버튼(open_prep 등)에 계속 쓰이므로 SCREENS 에서는 빼지 않는다.
 * 입찰 없음 알림의 [계속 작성](048)은 prep_detail/nobid_continue 다(design 11-19).
 * 화면을 새로 만들면 여기 목록과 프런트 상수를 같이 더한다.
 */
public final class PrepUiIds {

    public static final Set<String> SCREENS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "prep_list", "prep_detail", "prep_history", "approvals_inbox", "approvals_mine", "map_popover", "bid_board", "bid_notice", "prep_dashboard",
            "case_history")));   // 184 — 이력 화면에서 기관 상세를 열 때(X-Screen-Id: case_history, X-Button-Id: open)
    public static final Set<String> BUTTONS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "open", "refresh", "confirm", "unconfirm", "open_request", "withdraw", "check", "uncheck",
            "plan_request", "start_writing", "history_open", "cancel_prep", "approve", "reject", "cancel_request",
            "attach_upload", "attach_download", "attach_void", "t3_set", "t3_clear", "open_prep", "nobid_continue", "open_start", "assignee_change")));

    /** [제안 확정] 감사용 화면 — 입찰 현황판만(NEXT 114). */
    public static final Set<String> CONFIRM_SCREENS = Collections.unmodifiableSet(new HashSet<String>(Collections.singletonList("bid_board")));
    public static final String CONFIRM_BUTTON = "confirm";

    /** [사전준비 시작] 감사용 — prep_detail/open_start 만 유효(security 11-25 하). */
    public static final String START_SCREEN = "prep_detail";
    public static final String START_BUTTON = "open_start";

    /** 3단계 선정 평가표 읽기 감사용(NEXT 121 하-3) — prep_detail/scoring_read. 일반 BUTTONS 에는 넣지 않는다(다른 화면 짝으로 유효해지지 않게). */
    public static final String SCORING_BUTTON = "scoring_read";

    /** 발표 대본 Word 감사용(NEXT 113 ⑤) — prep_detail/script_docx. 일반 BUTTONS 에는 넣지 않는다. */
    public static final String SCRIPT_BUTTON = "script_docx";

    /** 기관 상세 4단계 [다음] 창의 [지정하고 넘어가기] 감사용 — prep_detail/next_t3_set. 일반 BUTTONS 에는 넣지 않는다(다른 끝점이 받지 않게). */
    public static final String NEXT_T3_SET_BUTTON = "next_t3_set";

    /** 11단계 제출서류(NEXT 133) 감사용 버튼 — 전부 prep_detail 화면. 일반 BUTTONS 에는 넣지 않는다(다른 끝점 짝으로 유효해지지 않게).
     *  1차의 sd_upload·sd_link 는 끝점과 함께 없앴다(사용자 11-29) — 이미 쌓인 감사 행은 그대로 남는다. */
    public static final String SD_OPEN = "sd_open";
    public static final String SD_ADD = "sd_add";
    public static final String SD_EDIT = "sd_edit";
    public static final String SD_DEL = "sd_del";
    public static final String SD_CHECK = "sd_check";
    /** 공고에서 가져오기(083, NEXT 133 2차) — sd_import(POST …/import)·sd_source(GET …/import/{runId}/lines). */
    public static final String SD_IMPORT = "sd_import";
    public static final String SD_SOURCE = "sd_source";
    /** 공고에서 읽은 후보 보기(저장 없음, 12-12) — GET …/import/candidates. */
    public static final String SD_CANDIDATES = "sd_candidates";
    /** 미사용으로·준비 서류로 올리기(084) — 예전 sd_del(삭제)은 끝점과 함께 없앴다(이미 쌓인 감사 행은 그대로). SD_DEL 상수는 옛 값 참조용으로 남긴다. */
    public static final String SD_UNUSE = "sd_unuse";
    public static final String SD_RESTORE = "sd_restore";

    /** 단계 날짜(NEXT 129 ①) — prep_detail/plan_open(상세 날짜 읽기)·plan_set(저장). 일반 BUTTONS 에는 넣지 않는다. */
    public static final String PLAN_OPEN = "plan_open";
    public static final String PLAN_SET = "plan_set";

    /** 5·6·7단계 개최 여부 고르기(NEXT 143 단계 3a) — prep_detail/hold_target·hold_non_target·hold_unknown. 일반 BUTTONS 에는 넣지 않는다(다른 끝점 짝으로 유효해지지 않게). */
    public static final String HOLD_TARGET = "hold_target";
    public static final String HOLD_NON_TARGET = "hold_non_target";
    public static final String HOLD_UNKNOWN = "hold_unknown";
    public static final Set<String> STAGE_HOLD_BUTTONS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            HOLD_TARGET, HOLD_NON_TARGET, HOLD_UNKNOWN)));

    /** 5·6·7단계 구획 끝점(NEXT 143 단계 4) — prep_detail/mat_check(이사회 자료 확인)·result_save(위원회 결과)·stage_next([다음] 완료). 일반 BUTTONS 에는 넣지 않는다(3a 의 hold_* 와 같은 이유). */
    public static final String MAT_CHECK = "mat_check";
    public static final String RESULT_SAVE = "result_save";
    public static final String STAGE_NEXT = "stage_next";

    /** 옛 금리 승인 체크(NEXT 145 3b) 버튼 — 끝점(…/approval)은 12-06 에 없앴다. 이미 쌓인 감사 행 참조용으로만 남긴다(SD_DEL 과 같은 처리). */
    public static final String RATE_APPROVED = "rate_approved";
    public static final String RATE_NON_TARGET = "rate_non_target";
    public static final String RATE_UNKNOWN = "rate_unknown";
    /** 금리 승인 구획 1 승인일자 저장(12-06) — prep_detail/rate_date_save. 상태 3값은 hold_* 를 쓴다. 일반 BUTTONS 에는 넣지 않는다. */
    public static final String RATE_DATE_SAVE = "rate_date_save";

    /** 위원회 승인안(사용자 12-05, 091) — prep_detail/sheet_save(새 승인안·저장)·sheet_del(삭제)·sheet_memo_add(메모). 일반 BUTTONS 에는 넣지 않는다. */
    public static final String SHEET_SAVE = "sheet_save";
    public static final String SHEET_DEL = "sheet_del";
    public static final String SHEET_MEMO_ADD = "sheet_memo_add";

    /** 관심 기관 제안 준비(NEXT 140 C2b·C3'-1) 감사용 — 지도 팝업·입찰 공고 현황 팝업·입찰 현황판 '내 관심 기관' 탭(map_popover·bid_notice·bid_board) + watch_prep 만 유효. 일반 BUTTONS 에는 넣지 않는다. */
    public static final Set<String> WATCH_CONFIRM_SCREENS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList("map_popover", "bid_notice", "bid_board")));
    public static final String WATCH_CONFIRM_BUTTON = "watch_prep";

    /** 제안서 [제출](사용자 12-07) — prep_detail/proposal_submit, 기관 제출일 저장 — prep_detail/submitted_on_set. 일반 BUTTONS 에는 넣지 않는다(L1). forSubmitDoc 로 거른다. */
    public static final String PROPOSAL_SUBMIT_BUTTON = "proposal_submit";
    public static final String PROPOSAL_CHECK_SCREEN = "proposal_check";
    public static final String SUBMITTED_ON_BUTTON = "submitted_on_set";
    /** 확정 취소 요청(사용자 12-07) — prep_detail/proposal_reopen. 일반 BUTTONS 에는 넣지 않는다(L1). forSubmitDoc 로 거른다. */
    public static final String PROPOSAL_REOPEN_BUTTON = "proposal_reopen";

    private PrepUiIds() {
    }

    /** [관심 기관 제안 준비] 전용 — 화면이 map_popover|bid_notice|bid_board 이고 버튼이 watch_prep 일 때만 그 값, 아니면 UNKNOWN·ui_valid=false. 거절(400)하지 않는다(forConfirm 과 같다). ⚠️ 자기신고 값. */
    public static BoardUiIds.Ui forWatchConfirm(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = s != null && WATCH_CONFIRM_SCREENS.contains(s);
        boolean bv = WATCH_CONFIRM_BUTTON.equals(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    /** 단계 개최 여부 끝점 전용 — 화면 prep_detail 이고 버튼이 세 개 중 하나일 때만 유효. 거절 여부는 컨트롤러가 정한다(그 끝점은 400 UI_ID_REQUIRED). ⚠️ 자기신고 값. */
    public static BoardUiIds.Ui forStageHold(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = START_SCREEN.equals(s);
        boolean bv = b != null && STAGE_HOLD_BUTTONS.contains(b);
        if (sv && bv) {
            return new BoardUiIds.Ui(s, b, true);
        }
        return new BoardUiIds.Ui(s != null && SCREENS.contains(s) ? s : BoardUiIds.UNKNOWN, BoardUiIds.UNKNOWN, false);
    }

    /** 단계 구획 끝점 전용(NEXT 143 단계 4) — 화면 prep_detail 이고 버튼이 expected(mat_check|result_save|stage_next 중 그 끝점의 것)와 정확히 같을 때만 유효. 거절 여부는 컨트롤러(400 UI_ID_REQUIRED). ⚠️ 자기신고 값. */
    public static BoardUiIds.Ui forStageButton(HttpServletRequest req, String expected) {
        return forStageHoldLike(req, expected);
    }

    private static BoardUiIds.Ui forStageHoldLike(HttpServletRequest req, String expected) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = START_SCREEN.equals(s);
        boolean bv = expected != null && expected.equals(b);
        if (sv && bv) {
            return new BoardUiIds.Ui(s, b, true);
        }
        return new BoardUiIds.Ui(s != null && SCREENS.contains(s) ? s : BoardUiIds.UNKNOWN, BoardUiIds.UNKNOWN, false);
    }

    /**
     * 11단계 제출서류 끝점 전용(NEXT 133) — 화면 prep_detail, 버튼이 expected(sd_open·sd_add·sd_edit·sd_del·sd_check·sd_import·sd_source·sd_candidates 중 그 끝점의 것)와
     * 정확히 같을 때만 그 값·ui_valid=true. 그 밖은 버튼 UNKNOWN, 화면은 허용 목록 이름만 남기고 ui_valid=false. 거절(400)하지 않는다(forScript 와 같다).
     * 새 끝점이라 옛 화면 호환(refresh)은 두지 않는다(security 11-29 C9). ⚠️ 자기신고 값.
     */
    public static BoardUiIds.Ui forSubmitDoc(HttpServletRequest req, String expected) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = START_SCREEN.equals(s);
        boolean bv = expected != null && expected.equals(b);
        if (sv && bv) {
            return new BoardUiIds.Ui(s, b, true);
        }
        return new BoardUiIds.Ui(s != null && SCREENS.contains(s) ? s : BoardUiIds.UNKNOWN, BoardUiIds.UNKNOWN, false);
    }

    /** 두 화면이 같은 제출 결재를 요청한다. S3 화면 값은 이 끝점에만 허용한다. */
    public static BoardUiIds.Ui forProposalSubmit(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        if (PROPOSAL_CHECK_SCREEN.equals(s) && PROPOSAL_SUBMIT_BUTTON.equals(b)) {
            return new BoardUiIds.Ui(s, b, true);
        }
        return forSubmitDoc(req, PROPOSAL_SUBMIT_BUTTON);
    }

    /** 단계 날짜 끝점 전용(NEXT 129 ①) — forSubmitDoc 과 같은 규칙(prep_detail + 정확한 버튼일 때만 유효, 거절하지 않음). ⚠️ 자기신고 값. */
    public static BoardUiIds.Ui forPlan(HttpServletRequest req, String expected) {
        return forSubmitDoc(req, expected);
    }

    /**
     * T3 확정본 지정(PUT …/tasks/T3/confirmed-file) 전용 — 기존 t3_set(일반 판정 {@link #of} 그대로) 과 prep_detail/next_t3_set 둘만 유효.
     * next_t3_set 은 화면이 prep_detail 일 때만 유효하고, 다른 화면 짝이면 버튼이 UNKNOWN·ui_valid=false. 거절(400)하지 않는다. ⚠️ 자기신고 값.
     */
    public static BoardUiIds.Ui forT3Set(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        if (NEXT_T3_SET_BUTTON.equals(b)) {
            boolean sv = START_SCREEN.equals(s);
            return new BoardUiIds.Ui(sv ? s : (s != null && SCREENS.contains(s) ? s : BoardUiIds.UNKNOWN), sv ? b : BoardUiIds.UNKNOWN, sv);
        }
        return of(req);
    }

    /** [사전준비 시작] 전용 — 화면 prep_detail, 버튼 open_start 일 때만 그 값, 아니면 UNKNOWN·ui_valid=false. 거절(400)은 하지 않는다(forConfirm 과 같은 이유). */
    public static BoardUiIds.Ui forStart(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = START_SCREEN.equals(s);
        boolean bv = START_BUTTON.equals(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    /**
     * [제안 확정] 전용 — 화면은 bid_board, 버튼은 confirm 일 때만 그 값, 아니면 UNKNOWN·ui_valid=false. 거절(400)은 하지 않는다:
     * 머리글은 클라이언트 자기신고라 막는 근거가 못 되고, 서버의 실제 조건은 PrepService.requireGoalTarget(목표 기관) 이다.
     */
    public static BoardUiIds.Ui forConfirm(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = s != null && CONFIRM_SCREENS.contains(s);
        boolean bv = CONFIRM_BUTTON.equals(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    public static BoardUiIds.Ui of(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = s != null && SCREENS.contains(s);
        boolean bv = b != null && BUTTONS.contains(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    /** [담당자 변경] 전용 — 화면 prep_detail, 버튼 assignee_change 일 때만 그 값, 아니면 UNKNOWN·ui_valid=false(거절하지 않는다 — forStart 와 같다). */
    public static BoardUiIds.Ui forAssigneeChange(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = START_SCREEN.equals(s);
        boolean bv = "assignee_change".equals(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    /**
     * 선정 평가표 읽기(GET …/prep/notice-scoring) 전용 — 전용 짝 prep_detail/scoring_read 와 호환용 옛 짝 prep_detail/refresh(열려 있는 옛 화면) 둘만 유효.
     * 그 밖은 UNKNOWN·ui_valid=false(다른 화면 짝은 {@link #of} 로 넘기지 않는다 — security 11-26 하). 거절(400)하지 않는다. ⚠️ 자기신고 값.
     * 호환 분기는 BID_PREP_ACT 에서 SCORING_READ·BUTTON_ID='refresh' 가 1주 0건이면 거둔다.
     */
    public static BoardUiIds.Ui forScoring(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        if (START_SCREEN.equals(s) && (SCORING_BUTTON.equals(b) || "refresh".equals(b))) {
            return new BoardUiIds.Ui(s, b, true);
        }
        // 그 밖의 짝: 버튼은 어떤 것이든 UNKNOWN, 화면은 허용 목록 이름만 남기고(옛 시험·감사 읽기와 같음) ui_valid=false
        return new BoardUiIds.Ui(s != null && SCREENS.contains(s) ? s : BoardUiIds.UNKNOWN, BoardUiIds.UNKNOWN, false);
    }

    /** 발표 대본 Word(NEXT 113 ⑤) 전용 — 화면 prep_detail, 버튼 script_docx 일 때만 그 값, 아니면 UNKNOWN·ui_valid=false(거절하지 않는다 — forAssigneeChange 와 같다). 일반 BUTTONS 에는 넣지 않는다. */
    public static BoardUiIds.Ui forScript(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = START_SCREEN.equals(s);
        boolean bv = SCRIPT_BUTTON.equals(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    private static String clean(String v) {
        return v == null ? null : v.trim();
    }
}
