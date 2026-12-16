package com.kbstar.kgi.ggreport.web.service;

import java.util.Map;

/**
 * 공고 상태 기록의 '공고 기간'(시작 = 공고 게시일 또는 공고 예정일, 마감 = 제안서 접수 마감일, 사용자 12-16). 순수 규칙 — 화면 logic 과 같은 판정 한 벌.
 * 값의 세 상태: 날짜 / 미정(날짜 비움 + tbd) / 비움.
 */
final class NoticePeriod {
    static final String CONFIRMED = "confirmed", EXPECTED = "expected", TBD = "tbd";

    private NoticePeriod() { }

    /**
     * 담당 시작일의 성격: ('공고 진행 중' 또는 '공고 종료') + 날짜 ≤ 오늘 = 확정 공고일, 그 밖의 날짜 = 예정일, 미정 = tbd, 비움 = null.
     * ('공고 종료'로 적은 시작일은 실제 공고일 — 사용자 12-16, security 상-3.) 판정할 때마다 오늘로 계산한다.
     */
    static String startKind(String status, String startDate, boolean startTbd, String today) {
        if (startTbd) {
            return TBD;
        }
        String d = NoticeDueRules.ymd(startDate);
        if (d == null) {
            return null;
        }
        boolean actual = NoticeRoundRules.IN_PROGRESS.equals(status) || NoticeRoundRules.CLOSED.equals(status);
        return actual && today != null && d.compareTo(today) <= 0 ? CONFIRMED : EXPECTED;
    }

    /** current() 항목 하나 기준. */
    static String startKind(Map<String, Object> item, String today) {
        if (item == null) {
            return null;
        }
        return startKind(str(item.get("status_cd")), str(item.get("notice_start_date")),
                Boolean.TRUE.equals(item.get("notice_start_tbd")), today);
    }

    static String startDate(Map<String, Object> item) {
        return item == null ? null : NoticeDueRules.ymd(str(item.get("notice_start_date")));
    }

    /** 담당 마감일 — 날짜일 때만. 미정·비움은 null(날짜가 아니므로 다음 순위 = 공고 자료). */
    static String end(String endDate, int endTbd) {
        return endTbd == 1 ? null : NoticeDueRules.ymd(endDate);
    }

    static String end(Map<String, Object> item) {
        return item == null || Boolean.TRUE.equals(item.get("notice_end_tbd")) ? null : NoticeDueRules.ymd(str(item.get("notice_end_date")));
    }

    /** 담당 마감일 — 열린 회차(round_closed 아님)의 날짜일 때만. '입찰 없음'으로 닫힌 회차의 마감은 제출 마감에 쓰지 않는다. */
    static String endIfOpen(Map<String, Object> item) {
        return item == null || Boolean.TRUE.equals(item.get("round_closed")) ? null : end(item);
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
