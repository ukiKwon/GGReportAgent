package com.kbstar.kgi.ggreport.web.support;

import javax.servlet.http.HttpServletRequest;

/** 제안팀 구성·배정 화면의 "어느 화면·어느 버튼"(12-08). 허용 목록 밖 값은 UNKNOWN(거절하지 않는다). ⚠️ 클라이언트 자기신고 값. */
public final class ProposalTeamUiIds {
    public static final String SCREEN = "proposal_team";
    public static final String BUTTON_LIST = "team_list", BUTTON_VIEW = "team_view", BUTTON_HISTORY = "team_history",
            BUTTON_CHANGE = "team_change";

    private ProposalTeamUiIds() {
    }

    public static BoardUiIds.Ui of(HttpServletRequest req, String button) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = SCREEN.equals(s);
        boolean bv = button.equals(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    private static String clean(String v) {
        return v == null ? null : v.trim();
    }
}
