package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidCase;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;

/** NEXT 120 ⑥ — 예상 공고일 지남 판정 규칙(화면 logic.effectiveBid·recordView 와 같은 순서·규칙, 서버가 아는 값만). 순수 로직. */
final class NoticeDueRules {
    static final String BASIS_BID_CASE = "bid_case", BASIS_INSTITUTION = "institution", BASIS_CYCLE = "cycle";
    /** 1회 쪽지 아이디 접두 — Ids.notification()("ntf-"+hex) 과 겹치지 않는다. */
    static final String NOTE_PREFIX = "ntf-due-";

    private NoticeDueRules() { }

    static final String BASIS_RECORD = "record";   // 12-16 공고 상태 기록에 담당이 적은 공고 예정일

    /**
     * 12-16 — 담당 시작일이 맨 앞(사용자 확정). 예정일 = [날짜, record], 확정 공고일(진행 중·종료 + 날짜 ≤ 오늘) = null(공고가 남),
     * 미정 = null(담당이 '미정'을 적어 AI 추정·자료 추정을 가린다), 비움 = 기존 순서.
     */
    static String[] expected(Map<String, Object> rec, String today, BidCase latest, String instEnd, Integer instEndConfirmed, String lastBid, Integer term) {
        String kind = NoticePeriod.startKind(rec, today);
        if (NoticePeriod.EXPECTED.equals(kind)) {
            return new String[]{NoticePeriod.startDate(rec), BASIS_RECORD};
        }
        if (kind != null) {
            return null;
        }
        return expected(latest, instEnd, instEndConfirmed, lastBid, term);
    }

    /** [예상일, 근거] — 확정 공고일이 있으면(공고가 남) 또는 날짜를 모르면 null. */
    static String[] expected(BidCase latest, String instEnd, Integer instEndConfirmed, String lastBid, Integer term) {
        if (latest != null) {
            if (ymd(latest.getConfirmedDate()) != null) {
                return null;
            }
            String e = ymd(latest.getExpectedDate());
            if (e != null) {
                return new String[]{e, BASIS_BID_CASE};
            }
        }
        String ie = ymd(instEnd);
        if (ie != null) {
            return instEndConfirmed != null && instEndConfirmed.intValue() == 1 ? null : new String[]{ie, BASIS_INSTITUTION};
        }
        String lb = ymd(lastBid);
        if (lb != null && term != null && term.intValue() > 0 && term.intValue() <= 20) {
            return new String[]{LocalDate.parse(lb).plusYears(term.intValue()).toString(), BASIS_CYCLE};
        }
        return null;
    }

    /** 공고 상태 기록이 확인을 대신하는가 — 네 판정 모두(NEXT 171, 사용자 12-12: '지연·재공고 대기'는 다시 미처리로 올라오지 않는다.
     *  입찰 예정일이 바뀌면 회차가 넘어가(LAST_BID) currentItems 에서 빠지므로 다시 판단된다).
     *  예외(사용자 12-16 M5): '지연·재공고 대기' 기록이라도 담당이 적은 공고 예정일이 오늘 이전이면 다시 미처리. 공고 종료·입찰 없음은 끝난 기록이라 날짜로 풀지 않고,
     *  공고 진행 중 + 지난 날짜는 확정 공고일이라 예정일이 아니다. */
    static boolean recordSettles(Map<String, Object> item, String today) {
        if (item == null) {
            return false;
        }
        String st = item.get("status_cd") == null ? "" : String.valueOf(item.get("status_cd"));
        if (!("IN_PROGRESS".equals(st) || "CLOSED".equals(st) || NoticeRoundRules.NO_BID.equals(st) || "DELAYED".equals(st))) {
            return false;
        }
        if ("DELAYED".equals(st) && NoticePeriod.EXPECTED.equals(NoticePeriod.startKind(item, today))) {
            String s = NoticePeriod.startDate(item);
            if (s != null && today != null && s.compareTo(today) < 0) {
                return false;
            }
        }
        return true;
    }

    /** 1회 키 = (건, 예상일) → 쪽지 아이디(40자). PK 가 중복을 막는다. */
    static String noteId(String bidCaseId, String due) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest((bidCaseId + "|" + due).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(NOTE_PREFIX);
            for (int i = 0; i < 16; i++) {
                sb.append(String.format("%02x", h[i] & 0xff));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 'YYYY-MM-DD…' 앞 10자리가 날짜면 그 값, 아니면 null. */
    static String ymd(String s) {
        if (s == null || s.trim().length() < 10) {
            return null;
        }
        String d = s.trim().substring(0, 10);
        try {
            return LocalDate.parse(d).toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
