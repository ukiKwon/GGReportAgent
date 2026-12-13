package com.kbstar.kgi.ggreport.web.support;

import javax.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** NEXT 186 — 시작화면 '오늘 할 일' 화면·버튼 식별자. 밖의 값은 UNKNOWN·ui_valid=false(400 아님, ExecHomeUiIds 와 같은 규칙). ⚠️ 자기신고 값 — 프런트 상수와 같이 바꾼다. */
public final class TodayUiIds {
    public static final String S_HOME = "home_portal";
    public static final String B_ENTER = "home_enter", B_AFTER_ACTION = "after_action";   // 화면 진입 / 결재 처리 뒤 다시 읽기(주기 호출 없음)
    private static final Set<String> BUTTONS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(B_ENTER, B_AFTER_ACTION)));

    private TodayUiIds() { }

    public static BoardUiIds.Ui of(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = S_HOME.equals(s);
        boolean bv = sv && b != null && BUTTONS.contains(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    private static String clean(String v) { return v == null ? null : v.trim(); }
}
