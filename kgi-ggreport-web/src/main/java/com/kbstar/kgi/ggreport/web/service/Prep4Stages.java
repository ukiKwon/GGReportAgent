package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 12-15 — 기관 상세 '제안서 작성' 4단계(담당자 및 마감일정 · 제안서 및 서류 · 제안서 품의 · 제안발표(PT))의 서버 판정. 순수 static, DB 없음.
 * 기준: ExecHomeService.Facts(writeOk·apprOk·ptOk — 진행률 16단계)와 화면 preptask p4Checks/stepState. 읽기 실패한 조건은 호출처가 '끝나지 않음'(null)으로 넘긴다.
 * 1단계 완료 = 제안서 작성기한(PROPOSAL) ∧ 공고 마감일(SubmitDue — 12-15 사용자 결정, 화면규칙 00_업무흐름). 오늘 할 일(TodayTaskService·Facts.planOk)은 '작성기한만'으로 따로 정해 이 판정을 쓰지 않는다.
 * 상태: NONE · IN_PROGRESS · DONE · NA(4단계 PT 칸이 '대상 아님'일 때만).
 */
public final class Prep4Stages {

    public static final String NONE = "NONE", IN_PROGRESS = "IN_PROGRESS", DONE = "DONE", NA = "NA";
    public static final String PLAN = "PREP_PLAN", WRITE = "PREP_WRITE", APPR = "PREP_APPR", PT = "PT";
    public static final List<String> IDS = Collections.unmodifiableList(Arrays.asList(PLAN, WRITE, APPR, PT));
    public static final Map<String, String> LABEL;

    static {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put(PLAN, "담당자 및 마감일정");
        m.put(WRITE, "제안서 및 서류");
        m.put(APPR, "제안서 품의");
        m.put(PT, "제안발표(PT)");
        LABEL = Collections.unmodifiableMap(m);
    }

    private Prep4Stages() { }

    private static boolean notBlank(String s) { return s != null && !s.trim().isEmpty(); }

    /** 필수 제출서류가 1개 이상이고 모두 준비됨. */
    static boolean docsOk(PrepDocCount c) {
        return c != null && c.getReqTotal() >= 1 && c.getReqReady() >= c.getReqTotal();
    }

    public static boolean writeOk(boolean fin, PrepDocCount c) {
        return fin && docsOk(c);
    }

    public static boolean apprOk(Integer n) {
        return n != null && n.intValue() >= 1;
    }

    /** 발표 날짜(plan)·시각·장소가 모두 있다. */
    public static boolean ptOk(String ptDate, EventSched e) {
        return ptDate != null && e != null && notBlank(e.getStartTime()) && notBlank(e.getPlace());
    }

    /** 1단계 — 작성기한 ∧ 공고 마감일(공고 값, 없으면 수기값)이 모두 있으면 DONE(배정은 조건 아님), 그 밖에 하나라도 있거나 활성 IT 배정이 1건 이상이면 IN_PROGRESS, 아니면 NONE. */
    public static String plan(String due, String noticeDue, int activeAssignees) {
        boolean a = due != null, b = noticeDue != null;
        if (a && b) { return DONE; }
        return a || b || activeAssignees >= 1 ? IN_PROGRESS : NONE;
    }

    /** 2단계 — 확정본·필수 서류 둘 다면 DONE, 하나면 IN_PROGRESS, 없으면 NONE. */
    public static String write(boolean fin, PrepDocCount c) {
        boolean d = docsOk(c);
        if (fin && d) { return DONE; }
        return fin || d ? IN_PROGRESS : NONE;
    }

    /** 3단계 — 유효한 품의 자료가 1건 이상이면 DONE, 아니면 NONE(진행 상태 없음). */
    public static String appr(Integer n) {
        return apprOk(n) ? DONE : NONE;
    }

    /** 4단계 — 완료(날짜·시각·장소 모두, 또는 PT 칸 DONE)가 대상 아님보다 앞선다. ptMark = PT 칸 값(없으면 null). */
    public static String pt(String ptDate, EventSched e, String ptMark) {
        if (ptOk(ptDate, e) || DONE.equals(ptMark)) { return DONE; }
        return NA.equals(ptMark) ? NA : NONE;
    }
}
