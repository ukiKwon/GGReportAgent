package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PrepCmtMemo;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtRow;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtSet;
import com.kbstar.kgi.ggreport.web.dto.PrepCmtSheetIn;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 위원회 승인안(사용자 12-05, 091) 순수 함수 — 입력 검사·같은 값·완료 판정 입력·상세 모양. DB 없음. */
public class PrepCmtSheetTest {

    private static final String FAIL = "x ";

    private static PrepCmtSheetIn.Row rateRow(String kind, String a, String b, String note) {
        PrepCmtSheetIn.Row r = new PrepCmtSheetIn.Row();
        r.setKind(kind); r.setBaseRate(a); r.setAddRate(b); r.setNote(note);
        return r;
    }

    private static PrepCmtSheetIn.Row amtRow(String kind, String y1, String y2, String y3, String y4) {
        PrepCmtSheetIn.Row r = new PrepCmtSheetIn.Row();
        r.setKind(kind); r.setY1(y1); r.setY2(y2); r.setY3(y3); r.setY4(y4);
        return r;
    }

    private static PrepCmtSheetIn body(String name, PrepCmtSheetIn.Row... rows) {
        PrepCmtSheetIn in = new PrepCmtSheetIn();
        in.setSetName(name);
        in.setRows(new ArrayList<PrepCmtSheetIn.Row>(Arrays.asList(rows)));
        return in;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> detail(ApiException e) {
        return (Map<String, Object>) e.getDetailObject();
    }

    private static ApiException expect(Runnable r) {
        try {
            r.run();
        } catch (ApiException e) {
            return e;
        }
        fail("ApiException 이 나야 한다");
        return null;
    }

    @Test
    public void 종류는_위원회만() {
        assertEquals("RATE", PrepCmtSheet.kindOf("FIN_COMMITTEE"));
        assertEquals("AMOUNT", PrepCmtSheet.kindOf("BIZ_COMMITTEE"));
        assertNull(PrepCmtSheet.kindOf("BOARD"));
        assertNull(PrepCmtSheet.kindOf(null));
    }

    @Test
    public void 이름은_필수_30자_한_줄() {
        ApiException e = expect(() -> PrepCmtSheet.parse("RATE", body("  ")));
        assertEquals(400, e.getStatus());
        assertEquals("set_name", detail(e).get("field"));
        assertTrue(String.valueOf(detail(e).get("message")).contains("상품 이름을 적으세요"));
        ApiException e2 = expect(() -> PrepCmtSheet.parse("AMOUNT", body(null)));
        assertTrue(String.valueOf(detail(e2).get("message")).contains("이름을 적으세요"));
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 31; i++) { s.append('가'); }
        assertEquals(400, expect(() -> PrepCmtSheet.parse("RATE", body(s.toString()))).getStatus());
        assertEquals(400, expect(() -> PrepCmtSheet.parse("RATE", body("a\nb"))).getStatus());
    }

    @Test
    public void 금리는_소수_셋째_자리_범위_안() {
        for (String ok : new String[]{"2.15", "-0.1", "99.999", "0", "-99.999"}) {
            assertEquals(ok, new BigDecimal(ok).setScale(3), PrepCmtSheet.rate(ok, "A", "base_rate", 1, FAIL));
        }
        assertEquals("2.150", PrepCmtSheet.fmt(PrepCmtSheet.rate("2.15", "A", "base_rate", 1, FAIL), 3));
        assertEquals("-0.100", PrepCmtSheet.fmt(PrepCmtSheet.rate("-0.1", "A", "base_rate", 1, FAIL), 3));
        for (String bad : new String[]{"100", "2.1234", "0.1%p", "1e-3", "+1"}) {
            ApiException e = expect(() -> PrepCmtSheet.rate(bad, "가산금리(B)", "add_rate", 2, FAIL));
            assertEquals(bad, 400, e.getStatus());
            assertEquals(bad, "add_rate", detail(e).get("field"));
            assertEquals(bad, 2, detail(e).get("row"));
            assertFalse(bad, String.valueOf(detail(e).get("message")).contains(bad));
        }
    }

    @Test
    public void 금액은_0_이상_소수_둘째_자리_쉼표는_세_자리_묶음_상한_9999999_99() {
        assertEquals("12.50", PrepCmtSheet.fmt(PrepCmtSheet.amount("12.5", "1년", "y1", 1, FAIL), 2));
        assertEquals("1200.00", PrepCmtSheet.fmt(PrepCmtSheet.amount("1,200", "1년", "y1", 1, FAIL), 2));
        assertEquals("0.00", PrepCmtSheet.fmt(PrepCmtSheet.amount("0", "1년", "y1", 1, FAIL), 2));
        assertEquals("9999999.99", PrepCmtSheet.fmt(PrepCmtSheet.amount("9999999.99", "1년", "y1", 1, FAIL), 2));
        assertEquals("9999999.99", PrepCmtSheet.fmt(PrepCmtSheet.amount("9,999,999.99", "1년", "y1", 1, FAIL), 2));
        for (String bad : new String[]{"-1", "1.234", "12,34", "10000000", "1,2345", "10,000,000", "999,999,999"}) {
            ApiException e = expect(() -> PrepCmtSheet.amount(bad, "3년", "y3", 4, FAIL));
            assertEquals(bad, 400, e.getStatus());
            assertEquals(bad, "y3", detail(e).get("field"));
            assertEquals(bad, 4, detail(e).get("row"));
        }
        assertFalse("음수는 아직 받지 않는다(사용자 답 대기)", PrepCmtSheet.AMT_ALLOW_NEGATIVE);
    }

    @Test
    public void 금액_행은_금리_키를_무시하고_빈_줄은_빠진다() {
        PrepCmtSheetIn.Row r = amtRow("기본", "12.5", null, null, null);
        r.setBaseRate("2.15");
        PrepCmtSheet.Parsed p = PrepCmtSheet.parse("AMOUNT", body("출연금", r, amtRow(null, " ", null, "", null), null));
        assertEquals(1, p.rows.size());
        assertNull(p.rows.get(0).getBaseRate());
        assertEquals(0, new BigDecimal("12.5").compareTo(p.rows.get(0).getAmtY1()));
        PrepCmtSheet.Parsed q = PrepCmtSheet.parse("RATE", body("MMDA", rateRow(null, null, null, null), rateRow("구분만", null, null, null)));
        assertEquals("구분만 있는 줄은 저장한다", 1, q.rows.size());
    }

    @Test
    public void 비고_개인정보는_422_입력값을_되풀이하지_않는다() {
        ApiException e = expect(() -> PrepCmtSheet.parse("RATE", body("MMDA", rateRow("가", "1", "1", "900101-1234567"))));
        assertEquals(422, e.getStatus());
        assertEquals("note", detail(e).get("field"));
        assertFalse(String.valueOf(detail(e).get("message")).contains("900101"));
    }

    @Test
    public void 줄은_50개까지() {
        PrepCmtSheetIn.Row[] rows = new PrepCmtSheetIn.Row[51];
        for (int i = 0; i < rows.length; i++) { rows[i] = rateRow("k" + i, "1", "1", null); }
        ApiException e = expect(() -> PrepCmtSheet.parse("RATE", body("MMDA", rows)));
        assertEquals(400, e.getStatus());
        assertEquals("rows", detail(e).get("field"));
    }

    @Test
    public void 메모는_필수_500자_줄바꿈_허용_탭_불가() {
        assertEquals(400, expect(() -> PrepCmtSheet.memo("  ")).getStatus());
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 501; i++) { s.append('a'); }
        assertEquals(400, expect(() -> PrepCmtSheet.memo(s.toString())).getStatus());
        assertEquals(400, expect(() -> PrepCmtSheet.memo("a\tb")).getStatus());
        assertEquals("a\nb", PrepCmtSheet.memo("a\r\nb"));
    }

    private static PrepCmtRow row(int setNo, String a, String b, String y1, String y3) {
        PrepCmtRow r = new PrepCmtRow();
        r.setSetNo(setNo); r.setRowNo(1);
        r.setBaseRate(a == null ? null : new BigDecimal(a)); r.setAddRate(b == null ? null : new BigDecimal(b));
        r.setAmtY1(y1 == null ? null : new BigDecimal(y1)); r.setAmtY3(y3 == null ? null : new BigDecimal(y3));
        return r;
    }

    @Test
    public void 완료_판정_입력() {
        assertFalse(PrepCmtSheet.ready("RATE", Collections.singletonList(row(1, "2.15", null, null, null))));
        assertTrue(PrepCmtSheet.ready("RATE", Collections.singletonList(row(1, "2.15", "0.1", null, null))));
        assertFalse(PrepCmtSheet.ready("AMOUNT", Collections.singletonList(row(1, null, null, null, null))));
        assertTrue(PrepCmtSheet.ready("AMOUNT", Collections.singletonList(row(1, null, null, null, "3"))));
        assertFalse(PrepCmtSheet.ready("RATE", null));
    }

    @Test
    public void 같은_값은_숫자_자릿수와_무관() {
        assertTrue(PrepCmtSheet.sameRows(Collections.singletonList(row(1, "2.15", "0.5", null, null)),
                Collections.singletonList(row(1, "2.150", "0.500", null, null))));
        assertTrue(PrepCmtSheet.sameRows(Collections.singletonList(row(1, null, null, "12.5", null)),
                Collections.singletonList(row(1, null, null, "12.50", null))));
        assertFalse(PrepCmtSheet.sameRows(Collections.singletonList(row(1, "2.15", "0.5", null, null)),
                Collections.singletonList(row(1, "2.15", "0.6", null, null))));
    }

    @Test
    public void 상세_모양_지운_세트_제외_메모_최신_먼저_사번_없음() {
        PrepCmtSet live = new PrepCmtSet();
        live.setSetNo(1); live.setRevNo(2); live.setSetName("출연금"); live.setActorName("가상담당"); live.setActorEmpNo("1234567");
        PrepCmtSet gone = new PrepCmtSet();
        gone.setSetNo(2); gone.setRevNo(3); gone.setDeletedYn(1); gone.setSetName("지움");
        PrepCmtMemo m2 = new PrepCmtMemo(); m2.setSetNo(1); m2.setMemoNo(2); m2.setMemoText("둘째");
        PrepCmtMemo m1 = new PrepCmtMemo(); m1.setSetNo(1); m1.setMemoNo(1); m1.setMemoText("첫째");
        List<Map<String, Object>> v = PrepCmtSheet.view("AMOUNT", Arrays.asList(live, gone),
                Collections.singletonList(row(1, null, null, "12.5", null)), Arrays.asList(m2, m1));
        assertEquals(1, v.size());
        Map<String, Object> s = v.get(0);
        assertEquals(1, s.get("set_no"));
        assertEquals(2, s.get("memo_count"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> memos = (List<Map<String, Object>>) s.get("memos");
        assertEquals("둘째", memos.get(0).get("text"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) s.get("rows");
        assertEquals(Arrays.asList("row_no", "kind", "y1", "y2", "y3", "y4"), new ArrayList<String>(rows.get(0).keySet()));
        assertEquals("12.50", rows.get(0).get("y1"));
        assertFalse(s.containsKey("actor_emp_no"));
        assertFalse(v.toString().contains("1234567"));
    }
}
