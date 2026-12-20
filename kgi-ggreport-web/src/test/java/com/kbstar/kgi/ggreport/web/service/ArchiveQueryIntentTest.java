package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.InstNameRow;
import com.kbstar.kgi.ggreport.web.mapper.ArchiveMapper;
import org.junit.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 기관 아카이브 검색(121)의 질문 해석 — 기관·종류·기간. DB·스프링 없음, 오늘은 2026-12-20 로 고정한다(사용자 12-20: '작년' = 묻는 날 KST 기준 전년). */
public class ArchiveQueryIntentTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 20);
    private static final List<InstNameMatcher.Row> DICT = Arrays.asList(
            new InstNameMatcher.Row("g2b-B554388", "한국부동산원", null),
            new InstNameMatcher.Row("sido-seoul-edu", "서울특별시교육청", "11"),
            new InstNameMatcher.Row("nowon", "서울특별시 노원구", "11"));

    private static ArchiveQueryIntent.Intent read(String q) {
        return ArchiveQueryIntent.read(q, TODAY, null, DICT);
    }

    @Test
    public void 글_속_시점_낱말을_연도로_바꿔_자리와_함께_돌려준다() {
        List<int[]> w = ArchiveQueryIntent.timeWords("재작년과 작년, 2024년", 2026);
        assertEquals(3, w.size());
        assertEquals(2024, w.get(0)[2]);
        assertEquals(2025, w.get(1)[2]);
        assertEquals(2024, w.get(2)[2]);
        assertTrue(ArchiveQueryIntent.timeWords("약정 기간은 2023-03-12부터", 2026).isEmpty());
    }

    private static ArchiveQueryIntent withDict() {
        ArchiveMapper m = org.mockito.Mockito.mock(ArchiveMapper.class);
        InstNameRow a = new InstNameRow();
        a.setInstitutionId("kuk-1");
        a.setNameKo("국민연금공단");
        InstNameRow b = new InstNameRow();
        b.setInstitutionId("kuk-2");
        b.setNameKo("국민건강보험공단");
        org.mockito.Mockito.when(m.selectInstitutionNames()).thenReturn(Arrays.asList(a, b));
        return new ArchiveQueryIntent(m);
    }

    @Test
    public void 되물음에_대한_답은_기관_하나만_가리킬_때만_기관_id가_된다() {
        ArchiveQueryIntent qi = withDict();
        List<String> cand = Arrays.asList("kuk-1", "kuk-2");
        assertEquals("kuk-1", qi.resolveReply("국민연금공단", TODAY, cand));
        assertEquals("kuk-1", qi.resolveReply("국민연금공단입니다", TODAY, cand));
        assertEquals("정식 이름의 일부", "kuk-1", qi.resolveReply("국민연금", TODAY, cand));
        assertNull("둘 이상에 맞으면 정하지 않는다", qi.resolveReply("국민", TODAY, cand));
        assertNull("종류 낱말이 있으면 새 질문", qi.resolveReply("국민연금공단 사업계획", TODAY, cand));
        assertNull("기간 낱말이 있으면 새 질문", qi.resolveReply("작년 국민연금공단", TODAY, cand));
        assertEquals("국민건강보험공단", qi.nameOf("kuk-2"));
        assertNull(qi.nameOf("없는-id"));
    }

    @Test
    public void 후속_답으로_기관이_정해지면_질문에서_종류와_기간만_읽고_기관은_그_id로_채운다() {
        ArchiveQueryIntent.Intent it = withDict().readWithInstitution("국민연금공단 작년 금고 선정 결과", TODAY, "kuk-2");
        assertEquals(Collections.singletonList("kuk-2"), it.instIds);
        assertEquals(ArchiveQueryIntent.QUESTION, it.instSource);
        assertEquals("2025-01-01", it.from);
        assertTrue(it.kinds.contains("SELECTION"));
        assertNull(withDict().readWithInstitution("작년 금고 선정", TODAY, "없는-id"));
    }

    @Test
    public void 작년은_오늘_기준_전년이고_기관과_종류도_읽는다() {
        ArchiveQueryIntent.Intent it = read("작년 한국부동산원 금고 선정");
        assertEquals("2025-01-01", it.from);
        assertEquals("2025-12-31", it.to);
        assertEquals("작년(2025)", it.periodLabel);
        assertEquals(ArchiveQueryIntent.QUESTION, it.periodSource);
        assertEquals(Collections.singletonList("g2b-B554388"), it.instIds);
        assertEquals(new LinkedHashSet<String>(Collections.singletonList("SELECTION")), it.kinds);
        assertEquals(ArchiveQueryIntent.QUESTION, it.instSource);
        assertEquals(ArchiveQueryIntent.QUESTION, it.kindSource);
    }

    @Test
    public void 재작년_절대_연도_반기_여러_기간을_읽는다() {
        assertEquals("2024-01-01", read("재작년 회의록").from);
        assertEquals("2024-12-31", read("재작년 회의록").to);
        ArchiveQueryIntent.Intent half = read("2025년 하반기 메모");
        assertEquals("2025-07-01", half.from);
        assertEquals("2025-12-31", half.to);
        ArchiveQueryIntent.Intent both = read("올해와 작년 사업계획");
        assertEquals("2025-01-01", both.from);
        assertEquals("2026-12-31", both.to);
    }

    @Test
    public void 기간이_5년을_넘으면_기간을_쓰지_않는다() {
        ArchiveQueryIntent.Intent it = read("2019년부터 2026년 사업계획");
        assertNull(it.from);
        assertNull(it.to);
        assertEquals(ArchiveQueryIntent.NONE, it.periodSource);
    }

    @Test
    public void 기관은_정식_이름만_잡고_흔한_낱말은_기관이_아니다() {
        ArchiveQueryIntent.Intent plain = read("교육청 회의록");
        assertTrue(plain.instIds.isEmpty());
        assertEquals(ArchiveQueryIntent.NONE, plain.instSource);
        assertEquals(new LinkedHashSet<String>(Collections.singletonList("MINUTES")), plain.kinds);

        ArchiveQueryIntent.Intent full = read("서울특별시교육청 회의록");
        assertEquals(Collections.singletonList("sido-seoul-edu"), full.instIds);
        assertEquals(new LinkedHashSet<String>(Collections.singletonList("MINUTES")), full.kinds);
    }

    @Test
    public void 주거래가_들어오면_선정_종류이고_참석_종류는_이번_단계에_없다() {
        ArchiveQueryIntent.Intent it = read("우리 주거래 참석자");
        assertEquals(new LinkedHashSet<String>(Collections.singletonList("SELECTION")), it.kinds);
        assertFalse(ArchiveQueryIntent.KINDS.contains("ATTEND"));
        assertEquals(Arrays.asList("MEMO", "MINUTES", "SELECTION", "PLAN"), ArchiveQueryIntent.KINDS);
    }

    @Test
    public void 순위_낱말은_기관_이름_종류_말_기간_말을_뺀_나머지다() {
        String q = "한국부동산원 지난번 금고 선정 결과";
        ArchiveQueryIntent.Intent it = read(q);
        assertTrue(ArchiveQueryIntent.residual(ArchiveText.tokens(q), it).isEmpty());

        String q2 = "작년 한국부동산원 금고 iM뱅크 확정";
        ArchiveQueryIntent.Intent it2 = read(q2);
        assertEquals(Arrays.asList("im뱅크", "확정"), ArchiveQueryIntent.residual(ArchiveText.tokens(q2), it2));
    }

    @Test
    public void 단독_은행_금고는_종류_낱말이_아니고_은행_이름은_순위_낱말로_남는다_P1_1() {
        ArchiveQueryIntent.Intent a = read("한국부동산원 다른 은행 견적");
        assertTrue(a.kinds.isEmpty());
        String q = "한국부동산원 신한은행 금리 제안";
        ArchiveQueryIntent.Intent it = read(q);
        assertTrue(it.kinds.isEmpty());
        assertEquals(Arrays.asList("신한은행", "금리", "제안"), ArchiveQueryIntent.residual(ArchiveText.tokens(q), it));
        String q2 = "한국부동산원 KB국민은행 선정 결과";
        ArchiveQueryIntent.Intent it2 = read(q2);
        assertEquals(new LinkedHashSet<String>(Collections.singletonList("SELECTION")), it2.kinds);
        assertEquals(Collections.singletonList("kb국민은행"), ArchiveQueryIntent.residual(ArchiveText.tokens(q2), it2));
    }

    @Test
    public void 이유_내용_같은_일반_낱말은_순위_낱말이_아니고_종류_낱말_토큰은_따로_돌려준다() {
        String q = "한국부동산원 유찰 이유";
        ArchiveQueryIntent.Intent it = read(q);
        List<String> toks = ArchiveText.tokens(q);
        assertTrue(ArchiveQueryIntent.residual(toks, it).isEmpty());
        assertEquals(Collections.singletonList("유찰"), ArchiveQueryIntent.kindTokens(toks, it));
    }

    @Test
    public void 해당해의_당해는_올해가_아니고_2000만원은_연도가_아니다_P3() {
        assertNull(read("이 기관에 해당해?").from);
        assertEquals("2026-01-01", read("당해 메모").from);
        ArchiveQueryIntent.Intent it = read("작년 약정 2000만원 2025년 확정");
        assertEquals(Arrays.asList("2000만원", "확정"), ArchiveQueryIntent.residual(ArchiveText.tokens("작년 약정 2000만원 2025년 확정"), it));
    }

    @Test
    public void 작년은_해가_바뀐_2027_01_01에는_2026년이다() {
        ArchiveQueryIntent.Intent it = ArchiveQueryIntent.read("작년", LocalDate.of(2027, 1, 1), null, DICT);
        assertEquals("2026-01-01", it.from);
        assertEquals("2026-12-31", it.to);
    }

    @Test
    public void 한국을_뗀_기관_이름과_기관_같은_낱말_못_찾음() {
        List<InstNameMatcher.Row> dict = Arrays.asList(
                new InstNameMatcher.Row("kroad", "(재)한국도로교통공단", null),
                new InstNameMatcher.Row("nowon", "서울특별시 노원구", "11"));
        ArchiveQueryIntent.Intent a = ArchiveQueryIntent.read("도로교통공단 메모", TODAY, null, dict);
        assertEquals(Collections.singletonList("kroad"), a.instIds);
        assertNull(a.unmatchedInstitution);
        assertEquals(Collections.singletonList("kroad"), ArchiveQueryIntent.read("한국도로교통공단 메모", TODAY, null, dict).instIds);

        ArchiveQueryIntent.Intent b = ArchiveQueryIntent.read("가상산업진흥원 메모", TODAY, null, dict);
        assertTrue(b.instIds.isEmpty());
        assertEquals("가상산업진흥원", b.unmatchedInstitution);
        assertEquals("가상산업진흥원", b.view().get("unmatched_institution"));
        assertNull(ArchiveQueryIntent.read("직원 메모", TODAY, null, dict).unmatchedInstitution);
    }

    @Test
    public void 광역_명칭_축약_별칭_서울시교육청_서울교육청은_서울특별시교육청이다() {
        assertEquals(Collections.singletonList("sido-seoul-edu"), read("서울시교육청 메모").instIds);
        assertEquals(Collections.singletonList("sido-seoul-edu"), read("서울교육청 메모").instIds);
        assertNull(read("서울시교육청 메모").unmatchedInstitution);
        assertNull("2000만원 같은 숫자 낱말은 기관 낱말이 아니다", ArchiveQueryIntent.read("2000만원", TODAY, null, DICT).unmatchedInstitution);
    }

    @Test
    public void 본문_거르기가_있으면_질문_해석보다_먼저다() {
        ArchiveSearchService.Filters body = new ArchiveSearchService.Filters();
        body.instId = "nowon";
        body.kinds = new LinkedHashSet<String>(Collections.singletonList("MEMO"));
        body.from = "2020-01-01";
        body.to = "2020-12-31";
        ArchiveQueryIntent.Intent it = ArchiveQueryIntent.read("작년 한국부동산원 금고 선정", TODAY, body, DICT);
        assertEquals(Collections.singletonList("nowon"), it.instIds);
        assertEquals(new LinkedHashSet<String>(Collections.singletonList("MEMO")), it.kinds);
        assertEquals("2020-01-01", it.from);
        assertEquals("2020-12-31", it.to);
        assertEquals(ArchiveQueryIntent.FILTER, it.instSource);
        assertEquals(ArchiveQueryIntent.FILTER, it.kindSource);
        assertEquals(ArchiveQueryIntent.FILTER, it.periodSource);
        assertFalse("본문으로 준 종류는 질문 해석이 아니라 넓히기·최근 순 보기 대상이 아니다", it.fromQuestion());
    }

    @Test
    public void 해석이_없으면_전_종류_전_기관_기간_없음이다() {
        ArchiveQueryIntent.Intent it = read("기준금리 확정");
        assertTrue(it.instIds.isEmpty());
        assertTrue(it.kinds.isEmpty());
        assertNull(it.from);
        assertFalse(it.fromQuestion());
        assertEquals("MEMO,MINUTES,SELECTION,PLAN", it.kindsCsv());
        assertTrue(it.kindOk("PLAN"));
        assertTrue(it.inPeriod(null));
    }

    @Test
    public void 기간_안_판정과_구간_겹침_판정() {
        ArchiveQueryIntent.Intent it = read("작년");
        assertTrue(it.inPeriod("2025-06-30"));
        assertFalse(it.inPeriod("2026-01-01"));
        assertFalse("날짜가 없으면 기간 안이 아니다", it.inPeriod(null));
        assertTrue(it.overlaps("2024-11-24", "2025-01-02"));
        assertFalse(it.overlaps("2026-01-01", "2029-11-23"));
        assertTrue("끝이 없는 구간은 열려 있다", it.overlaps("2025-03-01", null));
    }

    @Test
    public void 저장용_해석에는_기관_이름과_질문_글이_없다() {
        ArchiveQueryIntent.Intent it = read("작년 한국부동산원 금고");
        String stored = it.storeView().toString();
        assertTrue(stored.contains("g2b-B554388"));
        assertFalse(stored.contains("한국부동산원"));
        assertFalse(stored.contains("금고"));
        assertEquals("한국부동산원", ((java.util.Map<?, ?>) ((java.util.List<?>) it.view().get("institutions")).get(0)).get("institution_name"));
    }
}
