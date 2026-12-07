package com.kbstar.kgi.ggreport.web.support;

import javax.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * NEXT 152 — 머리 띠 [주요 일정] 달력 창의 화면·버튼 식별자(감사 '어느 화면·어느 버튼'). 화면은 달력 창 하나(hdr_calendar)이고 버튼이 들어온 길을 가른다.
 * 허용 목록 밖은 UNKNOWN·ui_valid=false(400 아님 — 읽기 끝점, ExecHomeUiIds 와 같은 규칙). ⚠️ 클라이언트 자기신고 값. 프런트 상수와 같이 바꾼다.
 */
public final class CalendarUiIds {

    public static final String S_CAL = "hdr_calendar";
    public static final String B_OPEN = "cal_open", B_FROM_POPUP = "cal_from_popup", B_PREV = "cal_prev", B_NEXT = "cal_next",
            B_TODAY = "cal_today", B_SCOPE = "cal_scope", B_REFRESH = "refresh";
    private static final Set<String> ALLOWED = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            B_OPEN, B_FROM_POPUP, B_PREV, B_NEXT, B_TODAY, B_SCOPE, B_REFRESH)));

    private CalendarUiIds() {
    }

    public static BoardUiIds.Ui of(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = S_CAL.equals(s);
        boolean bv = sv && b != null && ALLOWED.contains(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    private static String clean(String v) {
        return v == null ? null : v.trim();
    }
}
