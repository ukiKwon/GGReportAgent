package com.kbstar.kgi.ggreport.web.support;

import javax.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * NEXT 147 — 임원 시작화면(대표·본부장·영업부장) 화면·버튼 식별자(security F8 (d)). 끝점·화면·버튼 짝이 허용 목록에 있을 때만 유효하고,
 * 밖은 UNKNOWN·ui_valid=false(400 아님 — PrepBoardUiIds 와 같은 규칙). 탭 진입·자동 팝업·요약 창·행사표 버튼을 구분해 '어느 버튼'을 남긴다.
 * ⚠️ 클라이언트 자기신고 값. 프런트 상수와 같이 바꾼다.
 */
public final class ExecHomeUiIds {

    public static final String CASES = "CASES", EVENTS = "EVENTS";
    public static final String S_HOME = "exec_home", S_EVENTS = "exec_events";
    public static final String B_TAB = "tab_open", B_REFRESH = "refresh", B_POPUP = "auto_popup",
            B_SUMMARY = "summary_open", B_EVENTS = "events_open";

    /** "끝점|화면" → 허용 버튼. */
    private static final Map<String, Set<String>> ALLOWED;

    static {
        Map<String, Set<String>> m = new HashMap<String, Set<String>>();
        m.put(CASES + "|" + S_HOME, set(B_TAB, B_REFRESH));
        m.put(EVENTS + "|" + S_HOME, set(B_POPUP, B_SUMMARY));
        m.put(EVENTS + "|" + S_EVENTS, set(B_TAB, B_EVENTS, B_REFRESH, B_SUMMARY));
        ALLOWED = Collections.unmodifiableMap(m);
    }

    private ExecHomeUiIds() {
    }

    public static BoardUiIds.Ui of(HttpServletRequest req, String endpoint) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        Set<String> btns = s == null ? null : ALLOWED.get(endpoint + "|" + s);
        boolean sv = btns != null;
        boolean bv = sv && b != null && btns.contains(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    private static Set<String> set(String... v) {
        return Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(v)));
    }

    private static String clean(String v) {
        return v == null ? null : v.trim();
    }
}
