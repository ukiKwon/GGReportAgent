package com.kbstar.kgi.ggreport.web.support;

import javax.servlet.http.HttpServletRequest;

/**
 * IT 건 배정·'제안서 작성' 읽기 요청이 싣는 "어느 화면·어느 버튼"(조직 개편 U4). 요청 헤더 {@code X-Screen-Id}·{@code X-Button-Id}.
 * 이 기능 전용 짝만 유효하고(허용 목록 밖의 값은 원문을 저장하지 않고 {@code UNKNOWN}), 거절(400)하지 않는다 — PrepUiIds.forAssigneeChange 와 같다.
 * ⚠️ 클라이언트가 보내는 자기신고 값이다(위조 가능).
 * 화면 짝: 담당 영업이 [IT 배정]·[IT 해제] = prep_detail / it_assign · it_release, IT·팀장·부장·본부장이 읽기 화면 = it_proposal / proposal_view.
 */
public final class ItAssignUiIds {

    public static final String ASSIGN_SCREEN = "prep_detail";
    public static final String BUTTON_ASSIGN = "it_assign";
    public static final String BUTTON_RELEASE = "it_release";
    /** 092 제안서 담당자 배정 요청·해제·열람 요청 — 같은 화면(prep_detail)의 버튼. forAssign(req, 버튼)으로 거른다. */
    public static final String BUTTON_PROPOSAL_REQUEST = "proposal_assign";
    public static final String BUTTON_PROPOSAL_RELEASE = "proposal_release";
    public static final String BUTTON_VIEW_REQUEST = "view_request";
    public static final String VIEW_SCREEN = "it_proposal";
    public static final String BUTTON_VIEW = "proposal_view";

    public static final String LIST_SCREEN = "portal";
    public static final String BUTTON_LIST = "it_cases";

    private ItAssignUiIds() {
    }

    /** 시작 화면 '제안서 작성 배정' 목록 조회 — portal / it_cases. */
    public static BoardUiIds.Ui forList(HttpServletRequest req) {
        return pair(req, LIST_SCREEN, BUTTON_LIST);
    }

    /** 배정·해제·배정 목록 조회 — expectedButton 은 호출하는 끝점의 버튼(it_assign·it_release). 목록 조회는 it_assign 으로 본다. */
    public static BoardUiIds.Ui forAssign(HttpServletRequest req, String expectedButton) {
        return pair(req, ASSIGN_SCREEN, expectedButton);
    }

    public static BoardUiIds.Ui forView(HttpServletRequest req) {
        return pair(req, VIEW_SCREEN, BUTTON_VIEW);
    }

    private static BoardUiIds.Ui pair(HttpServletRequest req, String screen, String button) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = screen.equals(s);
        boolean bv = button.equals(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    private static String clean(String v) {
        return v == null ? null : v.trim();
    }
}
