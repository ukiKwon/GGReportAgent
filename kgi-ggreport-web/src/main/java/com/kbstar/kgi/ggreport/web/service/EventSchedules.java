package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.web.ApiException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * NEXT 147·151 — 행사(6종) 규칙의 순수 함수 자리(DB 없음). 커밋 ①은 임원 시작화면 읽기만 쓴다.
 * 행사 = 가격결정위원회·금리 승인·출연금심의위원회·이사회·제안 발표(PT)·협약식(사용자 12-07, 금리 승인도 모이는 행사).
 * 예정일의 정본은 BID_PREP_PLAN(위원회·이사회·PT·협약식 EVENT, 금리 승인 TARGET) — 여기서는 읽은 값을 판정만 한다.
 * ⚠️ 사번은 X-Emp-No 자기신고 — execViewer 는 업무 규칙(실수 방지)이지 사칭 방지가 아니다.
 */
final class EventSchedules {

    static final String PT = "PT", CEREMONY = "CEREMONY";
    /** 행사 코드(PrepSteps.ORDER 순서). */
    static final List<String> EVENTS = Collections.unmodifiableList(Arrays.asList(
            PrepSteps.FIN_COMMITTEE, PrepSteps.RATE_PRE, PrepSteps.BIZ_COMMITTEE, PrepSteps.BOARD, PT, CEREMONY));
    /** 판정·개최일을 stagesView 에서 읽는 행사(위원회 2·금리 승인·이사회). */
    static final List<String> STAGE_EVENTS = Collections.unmodifiableList(Arrays.asList(
            PrepSteps.FIN_COMMITTEE, PrepSteps.RATE_PRE, PrepSteps.BIZ_COMMITTEE, PrepSteps.BOARD));

    static final String ST_SCHEDULED = "SCHEDULED", ST_TBD = "TBD", ST_UNSET = "UNSET", ST_PAST = "PAST", ST_CANCELLED = "CANCELLED";
    static final String ATTEND_UNSET = "UNSET";
    static final int DEFAULT_BACK_DAYS = 31, DEFAULT_AHEAD_DAYS = 120, MAX_RANGE_DAYS = 366;
    private static final String DAY = "\\d{4}-\\d{2}-\\d{2}";
    static final String BAD_RANGE = "BAD_RANGE";
    private static final String BAD_RANGE_MSG = "조회 기간이 올바르지 않습니다. 시작일과 종료일(yyyy-MM-dd)을 함께, 366일 이내로 보내 주세요.";

    private EventSchedules() { }

    static boolean isEventStep(String step) { return step != null && EVENTS.contains(step); }

    /** 시작화면 탭 대상 — ACTIVE 이고 대표(직위 정확히 '대표')·본부장·영업부장. 그 밖(영업팀·영업팀장·대표 아닌 임원·잠긴 계정)은 false. */
    static boolean execViewer(SysUser u) {
        if (u == null || !"ACTIVE".equals(u.getStatus())) { return false; }
        String r = u.getRole() == null ? "" : u.getRole().trim();
        return OrgScope.isCeo(u) || OrgScope.isExecHead(u) || BidAssignmentService.HEAD_ROLE.equals(r);
    }

    /** '입찰 및 협약 완료된 건' = 협약 완료 + 미선정(사용자 12-07). */
    static boolean completed(String caseStatus) {
        return PrepStage5.ST_CONTRACTED.equals(caseStatus) || PrepStage5.ST_DROPPED.equals(caseStatus);
    }

    /** 앞 10자리가 yyyy-MM-dd 면 그 값, 아니면 null(원문을 내보내지 않는다). */
    static String ymd(String s) {
        if (s == null || s.length() < 10) { return null; }
        String d = s.substring(0, 10);
        return d.matches(DAY) ? d : null;
    }

    /**
     * 조회 기간 {from, to}. 둘 다 없으면 오늘−31일 ~ 오늘+120일. 하나만 있으면 400.
     * 엄격한 yyyy-MM-dd(2026-02-30 거부·앞뒤 공백 거부), from ≤ to, 간격 366일 이하. 오류 문구에 입력값을 싣지 않는다(security F10).
     */
    static String[] range(String fromRaw, String toRaw, String today) {
        if (fromRaw == null && toRaw == null) {
            LocalDate t = LocalDate.parse(today);
            return new String[]{t.minusDays(DEFAULT_BACK_DAYS).toString(), t.plusDays(DEFAULT_AHEAD_DAYS).toString()};
        }
        if (fromRaw == null || toRaw == null) { throw badRange(); }
        LocalDate f = day(fromRaw), t = day(toRaw);
        if (f == null || t == null || f.isAfter(t) || ChronoUnit.DAYS.between(f, t) > MAX_RANGE_DAYS) { throw badRange(); }
        return new String[]{f.toString(), t.toString()};
    }

    private static LocalDate day(String raw) {
        if (!raw.matches(DAY)) { return null; }
        try {
            return LocalDate.parse(raw);   // ISO_LOCAL_DATE = STRICT
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** 행 상태 — 미선정 건의 지나지 않은 행사는 CANCELLED, 날짜 없음은 TBD(미정 체크)/UNSET, 그 밖 PAST/SCHEDULED. */
    static String eventStatus(String date, boolean tbd, String today, String caseStatus) {
        boolean past = date != null && date.compareTo(today) < 0;
        if (!past && PrepStage5.ST_DROPPED.equals(caseStatus)) { return ST_CANCELLED; }
        if (date == null) { return tbd ? ST_TBD : ST_UNSET; }
        return past ? ST_PAST : ST_SCHEDULED;
    }

    /** 날짜 없는 행을 보일지 — 위원회·금리 승인·이사회는 '대상'으로 고른 단계이거나 미정 체크일 때만. PT·협약식은 날짜가 생기기 전에는 보이지 않는다(미정 행 쏟아짐 방지, 팀 결정). */
    static boolean undatedVisible(String step, String holdCd, boolean tbd) {
        if (PT.equals(step) || CEREMONY.equals(step)) { return false; }
        return tbd || PrepSteps.H_TARGET.equals(holdCd);
    }

    /** 오늘 이후(오늘 포함) 가장 이른 행사 {코드, 날짜} — 없으면 null. dates = 행사 → yyyy-MM-dd(대상 아님 단계는 호출자가 뺀다). */
    static String[] nextEvent(Map<String, String> dates, String today) {
        String[] best = null;
        for (String ev : EVENTS) {
            String d = dates.get(ev);
            if (d != null && d.compareTo(today) >= 0 && (best == null || d.compareTo(best[1]) < 0)) {
                best = new String[]{ev, d};
            }
        }
        return best;
    }

    static ApiException badRange() {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", BAD_RANGE);
        d.put("message", BAD_RANGE_MSG);
        return ApiException.withDetail(400, d);
    }
}
