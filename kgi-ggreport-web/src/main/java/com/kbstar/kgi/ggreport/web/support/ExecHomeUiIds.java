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

    public static final String CASES = "CASES", EVENTS = "EVENTS", EVSCHED_LIST = "EVSCHED_LIST", EVSCHED_SAVE = "EVSCHED_SAVE",
            EVSCHED_ATTEND = "EVSCHED_ATTEND", PT_SAVE = "PT_SAVE", CEREMONY_SAVE = "CEREMONY_SAVE", STAGE_TIME_SAVE = "STAGE_TIME_SAVE",
            PT_OWNER_VIEW = "PT_OWNER_VIEW", PT_OWNER_ADD = "PT_OWNER_ADD", PT_OWNER_DEL = "PT_OWNER_DEL";
    public static final String S_HOME = "exec_home", S_EVENTS = "exec_events", S_EVSCHED = "event_sched", S_PREP_DETAIL = "prep_detail";
    public static final String B_TAB = "tab_open", B_REFRESH = "refresh", B_POPUP = "auto_popup",
            B_SUMMARY = "summary_open", B_EVENTS = "events_open", B_EDIT_SAVE = "edit_save", B_ATTEND_SAVE = "attend_save",
            B_PT_SAVE = "pt_save", B_CEREMONY_SAVE = "ceremony_save", B_STAGE_TIME_SAVE = "stage_time_save", B_EXCEL = "excel_down",
            B_PT_OWNER_OPEN = "pt_owner_open", B_PT_OWNER_ADD = "pt_owner_add", B_PT_OWNER_DEL = "pt_owner_del";

    /** "끝점|화면" → 허용 버튼. */
    private static final Map<String, Set<String>> ALLOWED;

    static {
        Map<String, Set<String>> m = new HashMap<String, Set<String>>();
        m.put(CASES + "|" + S_HOME, set(B_TAB, B_REFRESH));
        m.put(EVENTS + "|" + S_HOME, set(B_POPUP, B_SUMMARY));
        m.put(EVENTS + "|" + S_EVENTS, set(B_TAB, B_EVENTS, B_REFRESH, B_SUMMARY));
        m.put(EVSCHED_LIST + "|" + S_EVSCHED, set(B_TAB, B_REFRESH, B_EXCEL));   // NEXT 151 ② 행사 일정 관리 목록 · 12-12 [엑셀 내려받기](GET /event-schedules/xlsx 도 같은 끝점 이름)
        m.put(EVSCHED_SAVE + "|" + S_EVSCHED, set(B_EDIT_SAVE));        // 행 더블클릭 → 수정 팝업의 [저장]
        m.put(EVSCHED_ATTEND + "|" + S_EVSCHED, set(B_ATTEND_SAVE));    // 12-08 행사별 일정 — 대표·본부장 '내 참석' [저장]
        m.put(PT_SAVE + "|" + S_PREP_DETAIL, set(B_PT_SAVE));           // 12-11 기관 상세 4단계 제안발표(PT) [저장]
        m.put(CEREMONY_SAVE + "|" + S_PREP_DETAIL, set(B_CEREMONY_SAVE));   // 12-11 기관 상세 협약식 [저장]
        m.put(STAGE_TIME_SAVE + "|" + S_PREP_DETAIL, set(B_STAGE_TIME_SAVE));   // 12-14 기관 상세 세 단계 개최 시작 시각 [저장]
        m.put(PT_OWNER_VIEW + "|" + S_PREP_DETAIL, set(B_PT_OWNER_OPEN));   // 12-20 기관 상세 PT [+ 담당자 추가] 창 열기
        m.put(PT_OWNER_ADD + "|" + S_PREP_DETAIL, set(B_PT_OWNER_ADD));     // 창의 [추가]
        m.put(PT_OWNER_DEL + "|" + S_PREP_DETAIL, set(B_PT_OWNER_DEL));     // 담당자 줄의 [빼기]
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
