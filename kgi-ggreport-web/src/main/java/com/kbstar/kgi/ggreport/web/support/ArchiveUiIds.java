package com.kbstar.kgi.ggreport.web.support;

import javax.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 기관 아카이브 검색(121) 요청이 싣는 "어느 화면·어느 버튼" 식별자 — {@link MinutesUiIds} 와 같은 규칙(헤더 X-Screen-Id·X-Button-Id,
 * 허용 목록 밖은 원문을 버리고 UNKNOWN). 자기신고 값이라 위조할 수 있다. 화면을 바꾸면 여기와 프런트 상수를 같이 더한다.
 * 허용 버튼: ask(질문 보내기)·preset(예시 질문)·cite_open(인용 열기)·history_list(내 질문 목록)·history_open(내 질문 다시 열기)·new_chat(새 질문)·history_hide(내 목록에서 지우기).
 */
public final class ArchiveUiIds {

    public static final String SCREEN = "archive";
    public static final Set<String> SCREENS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(SCREEN)));
    public static final Set<String> BUTTONS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "ask", "preset", "cite_open", "history_list", "history_open", "new_chat", "history_hide")));

    private ArchiveUiIds() {
    }

    public static BoardUiIds.Ui of(HttpServletRequest req) {
        String s = clean(req.getHeader(BoardUiIds.H_SCREEN));
        String b = clean(req.getHeader(BoardUiIds.H_BUTTON));
        boolean sv = s != null && SCREENS.contains(s);
        boolean bv = b != null && BUTTONS.contains(b);
        return new BoardUiIds.Ui(sv ? s : BoardUiIds.UNKNOWN, bv ? b : BoardUiIds.UNKNOWN, sv && bv);
    }

    private static String clean(String v) {
        return v == null ? null : v.trim();
    }
}
