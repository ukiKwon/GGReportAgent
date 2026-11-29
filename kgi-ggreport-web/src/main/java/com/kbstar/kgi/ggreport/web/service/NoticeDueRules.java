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

    /** 공고 상태 기록이 확인을 대신하는가(logic.recordView: DELAYED 는 다음 확인일 > 오늘일 때만 보류). */
    static boolean recordSettles(Map<String, Object> item, String today) {
        if (item == null) {
            return false;
        }
        String st = item.get("status_cd") == null ? "" : String.valueOf(item.get("status_cd"));
        if ("IN_PROGRESS".equals(st) || "CLOSED".equals(st) || NoticeRoundRules.NO_BID.equals(st)) {
            return true;
        }
        if ("DELAYED".equals(st)) {
            Object nc = item.get("next_check_date");
            return nc != null && !String.valueOf(nc).isEmpty() && String.valueOf(nc).compareTo(today) > 0;
        }
        return false;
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
