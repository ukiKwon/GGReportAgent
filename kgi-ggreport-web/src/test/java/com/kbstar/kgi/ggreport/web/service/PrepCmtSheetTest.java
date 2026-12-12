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

    private static PrepCmtSheetIn.Row amtRow(String kind, String amount) {
        PrepCmtSheetIn.Row r = new PrepCmtSheetIn.Row();
        r.setKind(kind); r.setAmount(amount);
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
        assertEquals("RATE", PrepCmtSheet.kindOf("RATE_PRE"));   // 12-06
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
    public void 금리는_소수_둘째_자리_범위_안_앞_플러스_허용() {   // 사용자 12-06 — 셋째 자리 거절, '+' 허용
        for (String ok : new String[]{"2.15", "-0.1", "99.99", "0", "-99.99", "+0.25", "+1"}) {
            assertEquals(ok, new BigDecimal(ok).setScale(3), PrepCmtSheet.rate(ok, "A", "base_rate", 1, FAIL));
        }
        assertEquals("2.15", PrepCmtSheet.rateText(PrepCmtSheet.rate("2.15", "A", "base_rate", 1, FAIL)));
        assertEquals("-0.10", PrepCmtSheet.rateText(PrepCmtSheet.rate("-0.1", "A", "base_rate", 1, FAIL)));
        assertEquals("0.25", PrepCmtSheet.rateText(PrepCmtSheet.rate("+0.25", "A", "base_rate", 1, FAIL)));
        assertEquals("12-06 전에 저장된 셋째 자리 값은 그대로 보인다", "2.155", PrepCmtSheet.rateText(new BigDecimal("2.155")));
        assertNull(PrepCmtSheet.rateText(null));
        for (String bad : new String[]{"100", "2.1234", "2.150", "99.999", "-0.125", "0.1%p", "1e-3", "+-1", "++1", "+"}) {
            ApiException e = expect(() -> PrepCmtSheet.rate(bad, "가산금리(B)", "add_rate", 2, FAIL));
            assertEquals(bad, 400, e.getStatus());
            assertEquals(bad, "add_rate", detail(e).get("field"));
            assertEquals(bad, 2, detail(e).get("row"));
            assertFalse(bad, String.valueOf(detail(e).get("message")).contains(bad));
        }
    }

    @Test
    public void 금액은_0_이상_소수_둘째_자리_쉼표는_세_자리_묶음_상한_99999999_99() {
        assertEquals("12.50", PrepCmtSheet.fmt(PrepCmtSheet.amount("12.5", "금액", "amount", 1, FAIL), 2));
        assertEquals("1200.00", PrepCmtSheet.fmt(PrepCmtSheet.amount("1,200", "금액", "amount", 1, FAIL), 2));
        assertEquals("0.00", PrepCmtSheet.fmt(PrepCmtSheet.amount("0", "금액", "amount", 1, FAIL), 2));
        assertEquals("99999999.99", PrepCmtSheet.fmt(PrepCmtSheet.amount("99999999.99", "금액", "amount", 1, FAIL), 2));
        assertEquals("99999999.99", PrepCmtSheet.fmt(PrepCmtSheet.amount("99,999,999.99", "금액", "amount", 1, FAIL), 2));
        for (String bad : new String[]{"-1", "1.234", "12,34", "100000000", "1,2345", "100,000,000", "999,999,999"}) {
            ApiException e = expect(() -> PrepCmtSheet.amount(bad, "금액", "amount", 4, FAIL));
            assertEquals(bad, 400, e.getStatus());
            assertEquals(bad, "amount", detail(e).get("field"));
            assertEquals(bad, 4, detail(e).get("row"));
        }
        assertFalse("음수는 아직 받지 않는다(사용자 답 대기)", PrepCmtSheet.AMT_ALLOW_NEGATIVE);
    }

    @Test
    public void 금액_행은_금리_키를_무시하고_빈_줄은_빠진다() {
        PrepCmtSheetIn.Row r = amtRow("기본", "12.5");
        r.setBaseRate("2.15");
        PrepCmtSheet.Parsed p = PrepCmtSheet.parse("AMOUNT", body("출연금", r, amtRow(null, " "), null));
        assertEquals(1, p.rows.size());
        assertNull(p.rows.get(0).getBaseRate());
        assertEquals(0, new BigDecimal("12.5").compareTo(p.rows.get(0).getAmtTotal()));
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

    private static PrepCmtRow row(int setNo, String a, String b, String total) {
        PrepCmtRow r = new PrepCmtRow();
        r.setSetNo(setNo); r.setRowNo(1);
        r.setBaseRate(a == null ? null : new BigDecimal(a)); r.setAddRate(b == null ? null : new BigDecimal(b));
        r.setAmtTotal(total == null ? null : new BigDecimal(total));
        return r;
    }

    @Test
    public void 옛_화면_y1만_보내면_400_새로_고침_안내() {
        PrepCmtSheetIn.Row old = new PrepCmtSheetIn.Row();
        old.setKind("기본"); old.setY1("1");
        ApiException e = expect(() -> PrepCmtSheet.parse("AMOUNT", body("출연금", old)));
        assertEquals(400, e.getStatus());
        assertEquals("amount", detail(e).get("field"));
        assertTrue(String.valueOf(detail(e).get("message")).contains("Ctrl+F5"));
    }

    @Test
    public void 옛_화면_y1이_null_이어도_키가_오면_400_amount_와_함께여도_400() {   // qa 12-12 발견 1
        PrepCmtSheetIn.Row nul = new PrepCmtSheetIn.Row();
        nul.setKind("기본"); nul.setY1(null);
        ApiException e = expect(() -> PrepCmtSheet.parse("AMOUNT", body("출연금", nul)));
        assertEquals(400, e.getStatus());
        assertEquals("amount", detail(e).get("field"));
        PrepCmtSheetIn.Row both = amtRow("기본", "5");
        both.setY2("1");
        assertEquals(400, expect(() -> PrepCmtSheet.parse("AMOUNT", body("출연금", both))).getStatus());
        PrepCmtSheet.Parsed ok = PrepCmtSheet.parse("AMOUNT", body("출연금", amtRow("기본", "5")));
        assertEquals(0, new BigDecimal("5").compareTo(ok.rows.get(0).getAmtTotal()));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void 상세_합계_경계_행_없음_null_모두_null_null_섞이면_값만_합() {
        PrepCmtSet empty = new PrepCmtSet(); empty.setSetNo(1); empty.setRevNo(1); empty.setSetName("행없음");
        PrepCmtSet allNull = new PrepCmtSet(); allNull.setSetNo(2); allNull.setRevNo(1); allNull.setSetName("모두 null");
        PrepCmtSet mixed = new PrepCmtSet(); mixed.setSetNo(3); mixed.setRevNo(1); mixed.setSetName("섞임");
        List<Map<String, Object>> v = PrepCmtSheet.view("AMOUNT", Arrays.asList(empty, allNull, mixed),
                Arrays.asList(row(2, null, null, null), row(2, null, null, null),
                        row(3, null, null, null), row(3, null, null, "7.5"), row(3, null, null, "2")),
                Collections.<PrepCmtMemo>emptyList());
        assertEquals(3, v.size());
        assertNull("행 없음", v.get(0).get("total"));
        assertTrue(v.get(0).containsKey("total"));
        assertNull("모두 null", v.get(1).get("total"));
        assertEquals("값만 합", "9.50", v.get(2).get("total"));
        assertFalse("금리 종류는 total 을 싣지 않는다",
                PrepCmtSheet.view("RATE", Collections.singletonList(empty), Collections.<PrepCmtRow>emptyList(),
                        Collections.<PrepCmtMemo>emptyList()).get(0).containsKey("total"));
    }

    @Test
    public void 완료_판정_입력() {
        assertFalse(PrepCmtSheet.ready("RATE", Collections.singletonList(row(1, "2.15", null, null))));
        assertTrue(PrepCmtSheet.ready("RATE", Collections.singletonList(row(1, "2.15", "0.1", null))));
        assertFalse(PrepCmtSheet.ready("AMOUNT", Collections.singletonList(row(1, null, null, null))));
        assertTrue(PrepCmtSheet.ready("AMOUNT", Collections.singletonList(row(1, null, null, "3"))));
        assertFalse(PrepCmtSheet.ready("RATE", null));
    }

    @Test
    public void 같은_값은_숫자_자릿수와_무관() {
        assertTrue(PrepCmtSheet.sameRows(Collections.singletonList(row(1, "2.15", "0.5", null)),
                Collections.singletonList(row(1, "2.150", "0.500", null))));
        assertTrue(PrepCmtSheet.sameRows(Collections.singletonList(row(1, null, null, "12.5")),
                Collections.singletonList(row(1, null, null, "12.50"))));
        assertFalse(PrepCmtSheet.sameRows(Collections.singletonList(row(1, "2.15", "0.5", null)),
                Collections.singletonList(row(1, "2.15", "0.6", null))));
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
                Arrays.asList(row(1, null, null, "12.5"), row(1, null, null, "7.5")), Arrays.asList(m2, m1));
        assertEquals(1, v.size());
        Map<String, Object> s = v.get(0);
        assertEquals(1, s.get("set_no"));
        assertEquals(2, s.get("memo_count"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> memos = (List<Map<String, Object>>) s.get("memos");
        assertEquals("둘째", memos.get(0).get("text"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) s.get("rows");
        assertEquals(Arrays.asList("row_no", "kind", "amount"), new ArrayList<String>(rows.get(0).keySet()));
        assertEquals("12.50", rows.get(0).get("amount"));
        assertEquals("합계 행(사용자 12-11)", "20.00", s.get("total"));
        assertFalse(s.containsKey("actor_emp_no"));
        assertFalse(v.toString().contains("1234567"));
        assertFalse("요청자를 모르면 mine 을 싣지 않는다", memos.get(0).containsKey("mine"));
    }

    private static PrepCmtMemo memo(int setNo, int no, String text) {
        PrepCmtMemo m = new PrepCmtMemo();
        m.setSetNo(setNo); m.setMemoNo(no); m.setMemoText(text); m.setActorName("가상" + no); m.setSavedAt("2026-12-06T10:0" + no + ":00");
        return m;
    }

    @Test
    public void 메모마다_mine_은_요청자가_쓴_것만_true_사번은_싣지_않는다() {   // 사용자 12-06
        PrepCmtSet live = new PrepCmtSet();
        live.setSetNo(1); live.setRevNo(1); live.setSetName("MMDA");
        PrepCmtMemo m2 = memo(1, 2, "남"), m1 = memo(1, 1, "나");
        m2.setActorEmpNo("7654321"); m1.setActorEmpNo("1234567");
        java.util.Set<String> mine = PrepCmtSheet.mineKeys(Collections.singletonList(memo(1, 1, null)));
        List<Map<String, Object>> v = PrepCmtSheet.view("RATE", Collections.singletonList(live),
                Collections.<PrepCmtRow>emptyList(), Arrays.asList(m2, m1), mine);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> memos = (List<Map<String, Object>>) v.get(0).get("memos");
        assertEquals(Boolean.FALSE, memos.get(0).get("mine"));
        assertEquals(Boolean.TRUE, memos.get(1).get("mine"));
        assertFalse(v.toString().contains("1234567"));
        assertFalse(v.toString().contains("7654321"));
        assertTrue(PrepCmtSheet.mineKeys(null).isEmpty());
    }

    @Test
    public void seen_memo_no_는_없으면_0_정수만_음수와_글자는_400() {
        PrepCmtSheetIn in = new PrepCmtSheetIn();
        assertEquals(0, PrepCmtSheet.seenMemoNo(in));
        assertEquals(0, PrepCmtSheet.seenMemoNo(null));
        in.setSeenMemoNo(Integer.valueOf(3));
        assertEquals(3, PrepCmtSheet.seenMemoNo(in));
        in.setSeenMemoNo(Long.valueOf(0));
        assertEquals(0, PrepCmtSheet.seenMemoNo(in));
        for (Object bad : new Object[]{Integer.valueOf(-1), "3", "abc", Double.valueOf(1.5), new BigDecimal("2"),
                Long.valueOf(Integer.MAX_VALUE + 1L), Boolean.TRUE, new java.math.BigInteger("99999999999999999999")}) {
            in.setSeenMemoNo(bad);
            ApiException e = expect(() -> PrepCmtSheet.seenMemoNo(in));
            assertEquals(String.valueOf(bad), 400, e.getStatus());
            assertEquals("BAD_VALUE", detail(e).get("code"));
            assertEquals("seen_memo_no", detail(e).get("field"));
        }
    }

    @Test
    public void MEMO_UNSEEN_은_409_새_메모_최신_먼저와_최대_번호_사번_없음() {
        PrepCmtMemo m3 = memo(1, 3, "셋째"), m2 = memo(1, 2, "둘째");
        m3.setActorEmpNo("7654321");
        ApiException e = PrepCmtSheet.memoUnseen(Arrays.asList(m3, m2), 4);
        assertEquals(409, e.getStatus());
        Map<String, Object> d = detail(e);
        assertEquals("MEMO_UNSEEN", d.get("code"));
        assertEquals(4, d.get("max_memo_no"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ms = (List<Map<String, Object>>) d.get("memos");
        assertEquals(2, ms.size());
        assertEquals(Arrays.asList("memo_no", "text", "by_name", "at"), new ArrayList<String>(ms.get(0).keySet()));
        assertEquals(3, ms.get(0).get("memo_no"));
        assertEquals("셋째", ms.get(0).get("text"));
        assertFalse(d.toString().contains("7654321"));
    }
}
