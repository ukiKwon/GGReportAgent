package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PrepCmtMemo;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtRow;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtSet;
import com.kbstar.kgi.ggreport.web.dto.PrepCmtSheetIn;
import com.kbstar.kgi.ggreport.web.support.Pii;
import com.kbstar.kgi.ggreport.web.web.ApiException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 위원회 승인안(사용자 12-05, 091) — 입력 검사·같은 값·완료 판정 입력·상세 응답 모양(순수, DB 없음).
 * 종류: FIN_COMMITTEE = RATE(구분·A·B·비고, 연 %, 소수 2자리(12-06 — 그 전에 저장된 셋째 자리 값은 그대로 보인다), -99.99~99.99) / BIZ_COMMITTEE = AMOUNT(구분·금액(약정 기간 총액, 100), 억원, 0 이상, 소수 2자리, 99,999,999.99 까지).
 * 글 칸: 앞뒤 공백 제거, 제어·서식 문자 400, 길이(코드 포인트) 400, 개인정보 모양 422. 한 줄 칸은 줄바꿈 400, 메모만 줄바꿈 허용.
 * 오류 메시지는 입력값을 되풀이하지 않고 field·row(보낸 순번)를 싣는다.
 */
final class PrepCmtSheet {
    static final String RATE = "RATE", AMOUNT = "AMOUNT";
    static final int MAX_NAME = 30, MAX_KIND = 30, MAX_NOTE = 100, MAX_MEMO = 500, MAX_ROWS = 50, MAX_ROWS_IN = 100;
    /** 금액 상한(억원) — DB 열 AMT_TOTAL NUMBER(11,2)/DECIMAL(11,2) 의 정수 9자리 안, 정수 8자리까지(security 12-05: 쉼표 형식이 더 긴 자리까지 통과하던 것 차단). */
    static final BigDecimal AMT_MAX = new BigDecimal("99999999.99");   // 옛 4년 합(최대 39,999,999.96)도 다시 저장된다
    /**
     * 금액 음수 허용 여부(사용자 답 대기 — 환수 등 음수가 필요한지). 지금은 0 이상만 받는다.
     * 바꿀 때: 이 상수를 true 로 바꾸면 정규식이 앞의 '-' 를 받고 하한이 -{@link #AMT_MAX} 가 된다(DB 열은 이미 음수를 담을 수 있다).
     */
    static final boolean AMT_ALLOW_NEGATIVE = false;
    /** 금리 — 소수 둘째 자리까지(사용자 12-06). 앞 '+' 는 받는다(화면이 떼서 보내지만 방어). DB 열(091) 정밀도 셋째 자리는 그대로. */
    private static final Pattern RATE_RX = Pattern.compile("[+-]?\\d{1,2}(?:\\.\\d{1,2})?");
    private static final Pattern AMT_RX = Pattern.compile((AMT_ALLOW_NEGATIVE ? "-?" : "")
            + "(?:\\d{1,8}|\\d{1,3}(?:,\\d{3}){1,2})(?:\\.\\d{1,2})?");
    private static final String MEMO_FAIL = "메모를 남기지 못했습니다. ";

    private PrepCmtSheet() { }

    /** 단계 → 승인안 종류(승인안 단계가 아니면 null). 금리 승인(RATE_PRE)도 RATE(사용자 12-06) — 091 표를 STEP_CD 로 나눠 쓰므로 가결위 승인안과 값이 섞이지 않는다(12-05 규칙 유지). */
    static String kindOf(String step) {
        return PrepSteps.FIN_COMMITTEE.equals(step) || PrepSteps.RATE_PRE.equals(step) ? RATE
                : PrepSteps.BIZ_COMMITTEE.equals(step) ? AMOUNT : null;
    }

    private static String saveFail(String kind) {
        return (RATE.equals(kind) ? "금리" : "금액") + " 승인안을 저장하지 못했습니다. ";
    }

    static final class Parsed {
        final String name;
        final List<PrepCmtRow> rows;
        Parsed(String name, List<PrepCmtRow> rows) { this.name = name; this.rows = rows; }
    }

    /** 저장 본문 → 이름 + 저장할 행(모든 칸이 빈 줄은 뺀다). 그 종류에 없는 칸은 읽지 않는다. */
    static Parsed parse(String kind, PrepCmtSheetIn in) {
        if (in == null) { throw bad(400, "BAD_VALUE", "요청 본문이 필요합니다.", null, null); }
        String fail = saveFail(kind);
        String nameLabel = RATE.equals(kind) ? "상품 이름" : "이름";
        String name = line(in.getSetName(), MAX_NAME, nameLabel, "set_name", null, fail);
        if (name == null) { throw bad(400, "BAD_VALUE", fail + nameLabel + "을 적으세요.", "set_name", null); }
        List<PrepCmtSheetIn.Row> raw = in.getRows() == null ? Collections.<PrepCmtSheetIn.Row>emptyList() : in.getRows();
        if (raw.size() > MAX_ROWS_IN) { throw tooManyRows(fail); }
        List<PrepCmtRow> rows = new ArrayList<PrepCmtRow>();
        for (int i = 0; i < raw.size(); i++) {
            PrepCmtSheetIn.Row r = raw.get(i);
            if (r == null) { continue; }
            int n = i + 1;
            PrepCmtRow x = new PrepCmtRow();
            x.setKindText(line(r.getKind(), MAX_KIND, "구분", "kind", n, fail));
            boolean empty;
            if (RATE.equals(kind)) {
                x.setBaseRate(rate(r.getBaseRate(), "기준금리(A)", "base_rate", n, fail));
                x.setAddRate(rate(r.getAddRate(), "가산금리(B)", "add_rate", n, fail));
                x.setNoteText(line(r.getNote(), MAX_NOTE, "비고", "note", n, fail));
                empty = x.getBaseRate() == null && x.getAddRate() == null && x.getNoteText() == null;
            } else {
                if (r.legacyKeySeen()) {   // y1~y4 키가 오면 값이 null 이어도 옛 화면 — AMT_TOTAL=NULL 개정 방지(qa 12-12)
                    throw bad(400, "BAD_VALUE", fail + "화면이 예전 모양입니다. 새로 고침(Ctrl+F5) 한 뒤 다시 저장하세요.", "amount", n);
                }
                x.setAmtTotal(amount(r.getAmount(), "금액", "amount", n, fail));
                empty = x.getAmtTotal() == null;
            }
            if (empty && x.getKindText() == null) { continue; }   // 빈 줄은 저장하지 않는다
            rows.add(x);
        }
        if (rows.size() > MAX_ROWS) { throw tooManyRows(fail); }
        return new Parsed(name, rows);
    }

    static String line(String raw, int max, String label, String field, Integer row, String fail) {
        String t = raw == null ? "" : raw.trim();
        if (t.isEmpty()) { return null; }
        check(t, false, max, (row == null ? "" : row + "번째 줄 ") + label, fail, field, row);
        return t;
    }

    /** 메모 — 줄바꿈 허용(CRLF → LF), 필수, 500자. */
    static String memo(String raw) {
        String t = raw == null ? "" : raw.replace("\r\n", "\n").trim();
        if (t.isEmpty()) { throw bad(400, "BAD_VALUE", MEMO_FAIL + "메모를 적으세요.", "text", null); }
        check(t, true, MAX_MEMO, "메모", MEMO_FAIL, "text", null);
        return t;
    }

    /** 금리 — 비면 null, 형식 밖(셋째 자리 포함) 400. 저장값은 DB 열에 맞춰 scale 3(셋째 자리는 늘 0). */
    static BigDecimal rate(String raw, String label, String field, int row, String fail) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) { return null; }
        if (!RATE_RX.matcher(s).matches()) {
            throw bad(400, "BAD_VALUE", fail + row + "번째 줄 " + label + "는 숫자만 적으세요(예: 0.25, -0.10). 소수 둘째 자리까지, -99.99~99.99 안에서 적습니다.", field, row);
        }
        return new BigDecimal(s).setScale(3, RoundingMode.UNNECESSARY);
    }

    /**
     * 금리 표시 — 소수 둘째 자리("2.15", "0.50"). 12-06 전에 셋째 자리까지 저장된 값(예: 2.155)만 셋째 자리로 그대로 보인다
     * (반올림해 보이면 실제 저장값과 달라진다). 화면이 받은 값을 그대로 다시 보내도 새 규칙(둘째 자리)에 걸리지 않게 한다.
     */
    static String rateText(BigDecimal v) {
        if (v == null) { return null; }
        BigDecimal three = v.setScale(3, RoundingMode.HALF_UP);
        BigDecimal two = three.setScale(2, RoundingMode.DOWN);
        return two.compareTo(three) == 0 ? two.toPlainString() : three.toPlainString();
    }

    /** 금액(억원) — 비면 null, 0 이상·소수 둘째 자리·쉼표는 세 자리 묶음만·99,999,999.99 까지. 형식·범위 밖 400. */
    static BigDecimal amount(String raw, String label, String field, int row, String fail) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) { return null; }
        String msg = fail + row + "번째 줄 " + label + " 값은 숫자만 적으세요(예: 12.5, 1,200). 억원 단위, "
                + (AMT_ALLOW_NEGATIVE ? "" : "0 이상, ") + "소수 둘째 자리까지, 99,999,999.99 이하로 적습니다.";
        if (!AMT_RX.matcher(s).matches()) { throw bad(400, "BAD_VALUE", msg, field, row); }
        BigDecimal v = new BigDecimal(s.replace(",", "")).setScale(2, RoundingMode.UNNECESSARY);
        if (v.abs().compareTo(AMT_MAX) > 0) { throw bad(400, "BAD_VALUE", msg, field, row); }   // 쉼표 형식 9자리 정수 차단(상한 정수 8자리)
        return v;
    }

    private static void check(String t, boolean multiLine, int max, String where, String fail, String field, Integer row) {
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            i += Character.charCount(cp);
            if (badChar(cp, multiLine)) { throw bad(400, "BAD_VALUE", fail + where + "에 쓸 수 없는 문자가 있습니다.", field, row); }
        }
        if (t.codePointCount(0, t.length()) > max) {
            throw bad(400, "BAD_VALUE", fail + where + josa(where, "은", "는") + " " + max + "자 이하로 적으세요.", field, row);
        }
        if (!Pii.scanLoose(t).isEmpty()) {
            throw bad(422, "PII_DETECTED", fail + where + "에 개인정보로 보이는 값이 있습니다. 지우고 다시 적으세요.", field, row);
        }
    }

    /** BoardMaterialService.checkedText 와 같은 문자 집합 + 한 줄 칸은 줄바꿈도 막는다. */
    private static boolean badChar(int cp, boolean multiLine) {
        if (cp == '\n') { return !multiLine; }
        int ty = Character.getType(cp);
        return ty == Character.CONTROL || ty == Character.FORMAT || ty == Character.SURROGATE
                || ty == Character.LINE_SEPARATOR || ty == Character.PARAGRAPH_SEPARATOR
                || (cp >= 0x2066 && cp <= 0x2069) || cp == 0x061C;
    }

    static String josa(String w, String withFinal, String without) {
        char c = w.isEmpty() ? ' ' : w.charAt(w.length() - 1);
        if (c < 0xAC00 || c > 0xD7A3) { return without; }
        return (c - 0xAC00) % 28 != 0 ? withFinal : without;
    }

    private static ApiException tooManyRows(String fail) {
        return bad(400, "BAD_VALUE", fail + "표의 줄은 " + MAX_ROWS + "개까지 적을 수 있습니다.", "rows", null);
    }

    static ApiException bad(int status, String code, String message, String field, Integer row) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code); d.put("message", message);
        if (field != null) { d.put("field", field); }
        if (row != null) { d.put("row", row); }
        return ApiException.withDetail(status, d);
    }

    /** 완료 판정 입력 — 지우지 않은 세트 행 중 값 있는 줄이 있는가. RATE: A·B 모두 / AMOUNT: 금액 값이 있는 줄. */
    static boolean ready(String kind, List<PrepCmtRow> liveRows) {
        if (liveRows == null) { return false; }
        for (PrepCmtRow r : liveRows) {
            if (RATE.equals(kind) ? r.getBaseRate() != null && r.getAddRate() != null
                    : r.getAmtTotal() != null) { return true; }
        }
        return false;
    }

    static int liveCount(List<PrepCmtSet> sets) {
        int n = 0;
        if (sets != null) { for (PrepCmtSet s : sets) { if (s.getDeletedYn() == 0) { n++; } } }
        return n;
    }

    /** 같은 행 목록인가(순서·글·숫자 값 — 2.15 와 2.150 은 같다). */
    static boolean sameRows(List<PrepCmtRow> a, List<PrepCmtRow> b) {
        if (a.size() != b.size()) { return false; }
        for (int i = 0; i < a.size(); i++) {
            PrepCmtRow x = a.get(i), y = b.get(i);
            if (!Objects.equals(x.getKindText(), y.getKindText()) || !Objects.equals(x.getNoteText(), y.getNoteText())
                    || !same(x.getBaseRate(), y.getBaseRate()) || !same(x.getAddRate(), y.getAddRate())
                    || !same(x.getAmtTotal(), y.getAmtTotal())) { return false; }
        }
        return true;
    }

    private static boolean same(BigDecimal x, BigDecimal y) {
        return x == null ? y == null : y != null && x.compareTo(y) == 0;
    }

    static String fmt(BigDecimal v, int scale) {
        return v == null ? null : v.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * 저장·삭제 본문의 seen_memo_no(화면이 본 그 항목의 최대 memo_no, 사용자 12-06 새 메모 확인) — 없으면 0.
     * JSON 정수만 받는다(문자열·소수·음수·int 범위 밖은 400 BAD_VALUE).
     */
    static int seenMemoNo(PrepCmtSheetIn in) {
        Object v = in == null ? null : in.getSeenMemoNo();
        if (v == null) { return 0; }
        if (v instanceof Integer || v instanceof Long || v instanceof Short || v instanceof Byte) {
            long n = ((Number) v).longValue();
            if (n >= 0 && n <= Integer.MAX_VALUE) { return (int) n; }
        }
        throw bad(400, "BAD_VALUE", "seen_memo_no는 0 이상의 정수여야 합니다.", "seen_memo_no", null);
    }

    /**
     * 409 MEMO_UNSEEN — 화면이 본 뒤 다른 담당자가 남긴 메모(최신 먼저)와 그 항목의 최대 메모 번호.
     * 메모 글·이름·시각만 싣고 사번은 싣지 않는다(감사에는 이 내용이 남지 않는다 — 컨트롤러가 BLOCKED 한 줄만).
     */
    static ApiException memoUnseen(List<PrepCmtMemo> fresh, int maxMemoNo) {
        List<Map<String, Object>> ms = new ArrayList<Map<String, Object>>();
        for (PrepCmtMemo x : fresh) { ms.add(memoView(x)); }
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", "MEMO_UNSEEN");
        d.put("message", "이 화면을 연 뒤 다른 담당자가 메모 " + fresh.size() + "개를 남겼습니다. 메모를 확인한 뒤 다시 시도하세요.");
        d.put("memos", ms);
        d.put("max_memo_no", maxMemoNo);
        return ApiException.withDetail(409, d);
    }

    /** 요청자가 쓴 메모의 (세트, 메모 번호) 열쇠 — {@link #view(String, List, List, List, Set)} 의 mine 판정용. 사번은 SQL 비교에만 쓰고 여기 오지 않는다. */
    static Set<String> mineKeys(List<PrepCmtMemo> mine) {
        Set<String> s = new HashSet<String>();
        if (mine != null) { for (PrepCmtMemo m : mine) { s.add(memoKey(m.getSetNo(), m.getMemoNo())); } }
        return s;
    }

    private static String memoKey(int setNo, int memoNo) { return setNo + ":" + memoNo; }

    private static Map<String, Object> memoView(PrepCmtMemo x) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("memo_no", x.getMemoNo()); m.put("text", x.getMemoText()); m.put("by_name", x.getActorName()); m.put("at", x.getSavedAt());
        return m;
    }

    /** 상세 stages.{위원회}.sheets — mine 표시 없이(요청자를 모를 때). */
    static List<Map<String, Object>> view(String kind, List<PrepCmtSet> sets, List<PrepCmtRow> liveRows, List<PrepCmtMemo> memos) {
        return view(kind, sets, liveRows, memos, null);
    }

    /**
     * 상세 stages.{위원회}.sheets — 지운 세트는 싣지 않는다. 이름만 싣고 사번은 싣지 않는다.
     * mineKeys 가 null 이 아니면 메모마다 "mine"(요청자가 쓴 메모인지, 사용자 12-06)을 싣는다.
     */
    static List<Map<String, Object>> view(String kind, List<PrepCmtSet> sets, List<PrepCmtRow> liveRows, List<PrepCmtMemo> memos, Set<String> mineKeys) {
        Map<Integer, List<Map<String, Object>>> rowsBy = new HashMap<Integer, List<Map<String, Object>>>();
        Map<Integer, BigDecimal> totalBy = new HashMap<Integer, BigDecimal>();
        for (PrepCmtRow r : liveRows) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("row_no", r.getRowNo()); m.put("kind", r.getKindText());
            if (RATE.equals(kind)) {
                m.put("base_rate", rateText(r.getBaseRate())); m.put("add_rate", rateText(r.getAddRate())); m.put("note", r.getNoteText());
            } else {
                m.put("amount", fmt(r.getAmtTotal(), 2));
                if (r.getAmtTotal() != null) { totalBy.merge(r.getSetNo(), r.getAmtTotal(), BigDecimal::add); }
            }
            listOf(rowsBy, r.getSetNo()).add(m);
        }
        Map<Integer, List<Map<String, Object>>> memosBy = new HashMap<Integer, List<Map<String, Object>>>();
        for (PrepCmtMemo x : memos) {
            Map<String, Object> m = memoView(x);
            if (mineKeys != null) { m.put("mine", mineKeys.contains(memoKey(x.getSetNo(), x.getMemoNo()))); }
            listOf(memosBy, x.getSetNo()).add(m);
        }
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (PrepCmtSet s : sets) {
            if (s.getDeletedYn() != 0) { continue; }
            List<Map<String, Object>> ms = listOf(memosBy, s.getSetNo());
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("set_no", s.getSetNo()); m.put("rev", s.getRevNo()); m.put("set_name", s.getSetName());
            m.put("rows", listOf(rowsBy, s.getSetNo()));
            if (AMOUNT.equals(kind)) { m.put("total", fmt(totalBy.get(s.getSetNo()), 2)); }
            m.put("memo_count", ms.size()); m.put("memos", ms);
            m.put("by_name", s.getActorName()); m.put("saved_at", s.getSavedAt());
            out.add(m);
        }
        return out;
    }

    private static List<Map<String, Object>> listOf(Map<Integer, List<Map<String, Object>>> by, int key) {
        List<Map<String, Object>> l = by.get(Integer.valueOf(key));
        if (l == null) { l = new ArrayList<Map<String, Object>>(); by.put(Integer.valueOf(key), l); }
        return l;
    }
}
