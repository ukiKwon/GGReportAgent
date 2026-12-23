package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.InstNameRow;
import com.kbstar.kgi.ggreport.web.mapper.ArchiveMapper;
import org.junit.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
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
    public void 기간_문장과_해석_한_줄과_조사() {
        assertEquals("2025년(작년)", ArchiveQueryIntent.periodText("2025-01-01", "2025-12-31", "작년(2025)"));
        assertEquals("2025년 상반기", ArchiveQueryIntent.periodText("2025-01-01", "2025-06-30", "2025년상반기"));
        assertTrue(ArchiveQueryIntent.periodText("2023-01-01", "2025-12-31", "2023년·2025년").contains("한 구간으로 묶음"));
        assertNull(ArchiveQueryIntent.periodText(null, null, null));
        List<String> nm = Collections.singletonList("국민연금공단");
        String minutes = ArchiveQueryIntent.interpretation(nm, 1, Collections.singletonList("MINUTES"), null, null, null, Collections.<String>emptyList(), false, false);
        assertTrue(minutes, minutes.contains("이사회 회의록으로 이해하고 찾았습니다."));
        String plan = ArchiveQueryIntent.interpretation(nm, 1, Collections.singletonList("PLAN"), null, null, null, Collections.<String>emptyList(), false, false);
        assertTrue(plan, plan.contains("사업계획으로 이해하고"));
        String memo = ArchiveQueryIntent.interpretation(nm, 1, Collections.singletonList("MEMO"), null, null, null, Collections.<String>emptyList(), false, false);
        assertTrue(memo, memo.contains("담당자 메모로 이해하고"));
        String sel = ArchiveQueryIntent.interpretation(nm, 1, Collections.singletonList("SELECTION"), "2025-01-01", "2025-12-31", "작년(2025)",
                Collections.<String>emptyList(), false, false);
        assertTrue(sel, sel.contains("2025년(작년)에 어느 은행과 금고 협약을 맺고 있었는지"));
        assertEquals("는", ArchiveQueryIntent.eunNeun("서울특별시 노원구"));
        assertEquals("은", ArchiveQueryIntent.eunNeun("국민연금공단"));
    }

    @Test
    public void 이어받기는_기관_하나만_잇고_잘못된_값은_버린다() throws Exception {
        ArchiveQueryIntent qi = withDict();
        com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
        com.fasterxml.jackson.databind.JsonNode one = om.readTree("{\"institution_ids\":[\"kuk-1\"],\"kinds\":[\"MEMO\",\"EVIL\"],"
                + "\"date_from\":\"2025-01-01\",\"date_to\":\"2025-12-31\",\"period_label\":\"작년(2025)\"}");
        ArchiveQueryIntent.Intent it = ArchiveQueryIntent.read("회의록은", TODAY, null, Collections.<InstNameMatcher.Row>emptyList());
        it.kinds.clear();
        List<String> dims = qi.inherit(it, one, Collections.singletonList("금리"), true);
        assertEquals(Collections.singletonList("kuk-1"), it.instIds);
        assertEquals(Collections.singleton("MEMO"), it.kinds);   // 이상한 종류는 버린다
        assertTrue(dims.contains("institution") && dims.contains("kinds") && dims.contains("period") && dims.contains("terms"));
        assertEquals(ArchiveQueryIntent.INHERIT, it.instSource);

        com.fasterxml.jackson.databind.JsonNode two = om.readTree("{\"institution_ids\":[\"kuk-1\",\"kuk-2\"],\"date_from\":\"2025/01/01\"}");
        ArchiveQueryIntent.Intent it2 = ArchiveQueryIntent.read("그럼", TODAY, null, Collections.<InstNameMatcher.Row>emptyList());
        assertTrue("기관 2곳이던 앞 해석은 잇지 않고 틀린 날짜는 버린다", qi.inherit(it2, two, null, true).isEmpty());
        assertTrue(it2.instIds.isEmpty());
    }

    @Test
    public void 줄임말은_후보_안에서만_정식_이름_일부로_앞에_둔다() {
        ArchiveQueryIntent qi = withDict();
        java.util.Set<String> within = new java.util.HashSet<String>(Arrays.asList("kuk-1", "kuk-2"));
        assertEquals(Collections.singleton("kuk-1"), qi.partialNameHits(Collections.singletonList("국민연금"), within));
        assertTrue("2자 낱말은 쓰지 않는다", qi.partialNameHits(Collections.singletonList("국민"), within).isEmpty());
        assertTrue(qi.partialNameHits(Collections.singletonList("국민연금"), Collections.singleton("kuk-2")).isEmpty());   // 후보 밖은 앞으로 두지 않는다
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
    public void 주거래_참석자는_선정과_참석_종류다() {
        ArchiveQueryIntent.Intent it = read("우리 주거래 참석자");
        assertEquals(new LinkedHashSet<String>(Arrays.asList("SELECTION", "ATTEND")), it.kinds);
        assertFalse("본문 거르기 종류에는 ATTEND 가 없다", ArchiveQueryIntent.KINDS.contains("ATTEND"));
        assertEquals(Arrays.asList("MEMO", "MINUTES", "SELECTION", "PLAN"), ArchiveQueryIntent.KINDS);
        assertEquals(Arrays.asList("MEMO", "MINUTES", "SELECTION", "PLAN", "ATTEND"), ArchiveQueryIntent.ALL_KINDS);
    }

    @Test
    public void 협약식_장소는_참석_종류만이고_금고_협약이_아니다() {
        assertEquals(new LinkedHashSet<String>(Collections.singletonList("ATTEND")), read("한국부동산원 협약식 장소").kinds);
        assertEquals(new LinkedHashSet<String>(Arrays.asList("MINUTES", "ATTEND")), read("서울특별시 노원구 이사회 일정").kinds);
    }

    @Test
    public void 일정_낱말은_단순_포함이_아니다_일정_비율_일정액은_참석_종류가_아니다_security_12_23() {
        assertFalse(read("서울특별시 노원구 출연금 일정 비율").kinds.contains("ATTEND"));
        assertFalse(read("서울특별시 노원구 일정액 출연").kinds.contains("ATTEND"));
        assertFalse(read("서울특별시 노원구 일정한 금액").kinds.contains("ATTEND"));
        assertFalse(read("서울특별시 노원구 일정하게 낸다").kinds.contains("ATTEND"));
        assertFalse(read("서울특별시 노원구 일정비 얼마").kinds.contains("ATTEND"));
        assertFalse(read("서울특별시 노원구 일정 부분 출연").kinds.contains("ATTEND"));
        assertFalse(read("서울특별시 노원구 일정 수준 이상").kinds.contains("ATTEND"));
        assertFalse(read("서울특별시 노원구 일정 금액 이상").kinds.contains("ATTEND"));
        assertFalse(read("서울특별시 노원구 일정 기간 동안").kinds.contains("ATTEND"));
        assertTrue(read("서울특별시 노원구 일정 알려줘").kinds.contains("ATTEND"));
        assertTrue(read("서울특별시 노원구 일정은 언제야").kinds.contains("ATTEND"));
    }

    @Test
    public void 종류_저장값은_참석을_질문에서_읽었을_때만_넣고_5종도_40자_안이다() {
        ArchiveQueryIntent.Intent it = read("서울특별시 노원구 이사회 일정");
        assertEquals("MINUTES,ATTEND", it.kindsCsv());
        assertEquals("MEMO,MINUTES,SELECTION,PLAN", read("서울특별시 노원구 금리").kindsCsv());
        ArchiveQueryIntent.Intent all = read("서울특별시 노원구 금리");
        all.kinds.addAll(ArchiveQueryIntent.ALL_KINDS);
        assertEquals("MEMO,MINUTES,SELECTION,PLAN,ATTEND", all.kindsCsv());
        assertTrue(all.kindsCsv().length() <= 40);
    }

    @Test
    public void 이어받기는_앞_질의의_ATTEND_종류를_잇는다() throws Exception {
        com.fasterxml.jackson.databind.JsonNode st = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree("{\"institution_ids\":[\"kuk-1\"],\"kinds\":[\"ATTEND\"]}");
        ArchiveQueryIntent.Intent it = ArchiveQueryIntent.read("그럼", TODAY, null, Collections.<InstNameMatcher.Row>emptyList());
        withDict().inherit(it, st, null, true);
        assertEquals(Collections.singleton("ATTEND"), it.kinds);
    }

    @Test
    public void 일정_조회_창은_366일_이하이고_빈틈이_없다() {
        List<String[]> one = ArchiveSearchService.attendWindows(null, null, "2026-12-23");
        assertEquals(1, one.size());
        assertEquals("2026-04-22", one.get(0)[0]);
        assertEquals("2027-04-22", one.get(0)[1]);
        List<String[]> many = ArchiveSearchService.attendWindows("2022-01-01", "2026-12-31", "2026-12-23");
        assertTrue(many.size() <= ArchiveSearchService.ATTEND_WINDOWS);
        for (int i = 0; i < many.size(); i++) {
            long days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(many.get(i)[0]), LocalDate.parse(many.get(i)[1]));
            assertTrue(days <= 366);
            if (i > 0) {
                assertEquals("빈틈 없이 이어진다", LocalDate.parse(many.get(i)[1]).plusDays(1), LocalDate.parse(many.get(i - 1)[0]));
            }
        }
        assertEquals("2022-01-01", many.get(many.size() - 1)[0]);
    }

    @Test
    public void 일정_인용_키는_형식과_행사_날짜를_검사하고_그대로_되돌린다() {
        assertNull(ArchiveSearchService.parseRef("ATTN~b1~BOARD~20251301~1"));
        assertNull(ArchiveSearchService.parseRef("ATTN~b1~XX~0~1"));
        String ev = EventSchedules.EVENTS.get(0);
        String key = "ATTN~b1~" + ev + "~20251231~2";
        ArchiveSearchService.Ref r = ArchiveSearchService.parseRef(key);
        assertEquals("ATTEND", r.kind());
        assertEquals(key, r.id());
        assertEquals("ATTN~b1~" + ev + "~0~0", ArchiveSearchService.parseRef("ATTN~b1~" + ev + "~0~0").id());
    }

    @Test
    public void 일정_줄은_칸_제한이면_빠지고_메모는_조각에_싣지_않는다() {
        String ev = EventSchedules.EVENTS.get(0);
        java.util.Map<String, Object> m = new java.util.HashMap<String, Object>();
        m.put("bid_case_id", "b1");
        m.put("institution_id", "nowon");
        m.put("institution_name", "서울특별시 노원구");
        m.put("event_cd", ev);
        m.put("plan_date", "2026-12-30");
        m.put("base_rev", 1);
        m.put("place", "본점 회의실");
        m.put("memo", "내부 비밀 메모");
        m.put("assignee_names", Collections.singletonList("홍길동"));
        m.put("in_scope", Boolean.FALSE);
        assertNull(ArchiveSearchService.attendRec(m));
        m.put("in_scope", Boolean.TRUE);
        ArchiveSearchService.Rec x = ArchiveSearchService.attendRec(m);
        assertEquals("ATTEND", x.kind);
        assertEquals("ATTN~b1~" + ev + "~20261230~1", x.id);
        assertTrue(x.text.contains("본점 회의실"));
        assertFalse(x.text.contains("내부 비밀 메모"));
        assertFalse(x.text.contains("홍길동"));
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
    public void N월_M일은_그_날_하루_기간이고_연도가_없으면_올해_미래면_작년이다() {
        ArchiveQueryIntent.Intent it = read("국민연금공단 12월 9일 이사회 회의록");
        assertEquals("2026-12-09", it.from);
        assertEquals("2026-12-09", it.to);
        assertEquals("12월 9일(2026-12-09)", it.periodLabel);
        assertTrue(it.kinds.contains("MINUTES"));
        List<String> rest = ArchiveQueryIntent.residual(ArchiveText.tokens("국민연금공단 12월 9일 이사회 회의록"), it);
        assertFalse(rest.contains("12월"));
        assertFalse(rest.contains("9일"));
        assertEquals("2025-12-30", read("12월 30일 회의록").from);   // 오늘(12-20)보다 뒤라 작년
        ArchiveQueryIntent.Intent withYear = read("2025년 12월 9일 회의록");
        assertEquals("2025-12-09", withYear.from);
        assertEquals("2025-12-09", withYear.to);
    }

    @Test
    public void 없는_날짜와_금액_낱말은_기간으로_읽지_않는다() {
        assertNull(read("2월 30일 회의록").from);
        assertNull(read("약정 2000만원 9일 회의록").from);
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

    @Test
    public void 서술어는_순위_낱말이_아니다_바뀌었나_정해졌나_됐나_바뀌었는지() {
        String q = "한국부동산원 가산금리 바뀌었나 정해졌나 됐나 바뀌었는지";
        ArchiveQueryIntent.Intent it = read(q);
        assertEquals(Collections.singletonList("가산금리"), ArchiveQueryIntent.residual(ArchiveText.tokens(q), it));
        assertTrue(ArchiveText.isPredicate("바뀌었나"));
        assertTrue(ArchiveText.isPredicate("됐나"));
        assertTrue(ArchiveText.isPredicate("바뀌었는지"));
        assertFalse("내용어는 서술어가 아니다", ArchiveText.isPredicate("가산금리"));
        assertFalse(ArchiveText.isPredicate("회의록"));
    }

    @Test
    public void 그_전_회차_지난번_직전_회차는_기간이_아니라_직전_회차이고_순위_낱말이_아니다() {
        for (String q : new String[]{"한국부동산원 그 전 회차는 어땠어", "한국부동산원 직전 회차 바뀌었나", "한국부동산원 지난번 가산금리 정해졌나"}) {
            ArchiveQueryIntent.Intent it = read(q);
            assertTrue(q, it.prevRound);
            assertNull(q, it.from);
            assertEquals(ArchiveQueryIntent.NONE, it.periodSource);
            List<String> rest = ArchiveQueryIntent.residual(ArchiveText.tokens(q), it);
            assertTrue(q + " -> " + rest, rest.isEmpty() || rest.equals(Collections.singletonList("가산금리")));
        }
        assertFalse(read("한국부동산원 작년 금고 선정").prevRound);
        String line = ArchiveQueryIntent.interpretation(Collections.singletonList("한국부동산원"), 1, Collections.<String>emptyList(), null, null, null,
                Collections.singletonList("가산금리"), false, false, true);
        assertTrue(line, line.contains("· 직전 회차를 따로 가를 수 없어 전체 기록에서 찾았습니다."));
        assertFalse(line, line.contains("이해하고 찾았습니다"));
        assertTrue(line, line.contains("'가산금리' 관련"));
        assertEquals(Boolean.TRUE, read("지난번 약정").view().get("prev_round"));
    }

    @Test
    public void 종류_낱말은_띄어쓴_글에서_찾는다_낱말_사이를_건너_붙은_글자는_종류가_아니다() {
        assertTrue("금리 조건에는 종류가 없다", read("한국부동산원 금리 조건").kinds.isEmpty());
        assertTrue("'이 사회' 는 이사회가 아니다", read("한국부동산원 이 사회 환원 금리").kinds.isEmpty());
        assertEquals(new LinkedHashSet<String>(Collections.singletonList("MINUTES")), read("한국부동산원 이사회 금리").kinds);
    }

    private static final List<InstNameMatcher.Row> DICT2 = Arrays.asList(
            new InstNameMatcher.Row("sido-seoul-edu", "서울특별시교육청", "11"),
            new InstNameMatcher.Row("incheon-metro", "인천교통공사", "28"));

    private List<String> inheritDims(String q, String prevJson, ArchiveQueryIntent.Intent[] out) throws Exception {
        com.fasterxml.jackson.databind.JsonNode st = new com.fasterxml.jackson.databind.ObjectMapper().readTree(prevJson);
        ArchiveQueryIntent.Intent it = ArchiveQueryIntent.read(q, TODAY, null, DICT2);
        out[0] = it;
        boolean shortFollow = ArchiveQueryIntent.residual(ArchiveText.tokens(q), it).isEmpty();
        return inheritQi().inherit(it, st, null, shortFollow);
    }

    private ArchiveQueryIntent inheritQi() {
        ArchiveMapper m = org.mockito.Mockito.mock(ArchiveMapper.class);
        InstNameRow a = new InstNameRow();
        a.setInstitutionId("sido-seoul-edu");
        a.setNameKo("서울특별시교육청");
        InstNameRow b = new InstNameRow();
        b.setInstitutionId("incheon-metro");
        b.setNameKo("인천교통공사");
        org.mockito.Mockito.when(m.selectInstitutionNames()).thenReturn(Arrays.asList(a, b));
        return new ArchiveQueryIntent(m);
    }

    private static final String PREV_EDU = "{\"institution_ids\":[\"sido-seoul-edu\"],\"kinds\":[\"SELECTION\"],"
            + "\"date_from\":\"2025-01-01\",\"date_to\":\"2025-12-31\",\"period_label\":\"작년(2025)\"}";

    @Test
    public void 기관과_종류가_둘_다_바뀌면_기간을_잇지_않는다() throws Exception {
        ArchiveQueryIntent.Intent[] o = new ArchiveQueryIntent.Intent[1];
        List<String> dims = inheritDims("인천교통공사 회의록", PREV_EDU, o);
        assertTrue(dims.toString(), dims.isEmpty());
        assertNull(o[0].from);
        assertEquals(ArchiveQueryIntent.NONE, o[0].periodSource);
    }

    @Test
    public void 기관만_바뀌면_작년을_잇는다() throws Exception {
        ArchiveQueryIntent.Intent[] o = new ArchiveQueryIntent.Intent[1];
        List<String> dims = inheritDims("인천교통공사는?", PREV_EDU, o);
        assertTrue(dims.toString(), dims.contains("period") && dims.contains("kinds"));
        assertEquals("2025-01-01", o[0].from);
    }

    @Test
    public void 종류만_바뀌면_기관과_작년을_잇는다() throws Exception {
        ArchiveQueryIntent.Intent[] o = new ArchiveQueryIntent.Intent[1];
        List<String> dims = inheritDims("회의록은?", PREV_EDU, o);
        assertTrue(dims.toString(), dims.contains("institution") && dims.contains("period"));
        assertEquals(Collections.singletonList("sido-seoul-edu"), o[0].instIds);
        assertEquals("2025-01-01", o[0].from);
    }

    @Test
    public void 후속_질문에_내용어가_없고_지시어_시점어_서술어뿐이면_앞_낱말도_잇는다() throws Exception {
        ArchiveQueryIntent qi = withDict();
        com.fasterxml.jackson.databind.JsonNode st = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree("{\"institution_ids\":[\"kuk-1\"]}");
        String q = "그 전 회차는 어땠나 바뀌었나";
        ArchiveQueryIntent.Intent it = ArchiveQueryIntent.read(q, TODAY, null, Collections.<InstNameMatcher.Row>emptyList());
        boolean shortFollow = ArchiveQueryIntent.residual(ArchiveText.tokens(q), it).isEmpty();
        assertTrue(shortFollow);
        List<String> dims = qi.inherit(it, st, Collections.singletonList("가산금리"), shortFollow);
        assertTrue(dims.toString(), dims.contains("institution") && dims.contains("terms"));
    }

    @Test
    public void 일정_낱말은_공백_없는_부분_수준_금액_기간_량_률도_참석_종류가_아니다() {
        for (String w : new String[]{"일정부분", "일정수준", "일정금액", "일정기간", "일정량", "일정률", "일정 량", "일정 률"}) {
            assertFalse(w, read("서울특별시 노원구 출연금 " + w + " 이상").kinds.contains("ATTEND"));
        }
        assertTrue(read("서울특별시 노원구 일정 알려줘").kinds.contains("ATTEND"));
        assertTrue(read("서울특별시 노원구 일정과 장소").kinds.contains("ATTEND"));
    }

    @Test
    public void 예정일_없는_일정_다시_열기_창은_검색의_첫_창과_같다() {
        String[] w = ArchiveSearchService.attendUndatedWindow("2026-12-23");
        assertArrayEquals(ArchiveSearchService.attendWindows(null, null, "2026-12-23").get(0), w);
        assertEquals("2026-04-22", w[0]);
        assertEquals("2027-04-22", w[1]);
    }

    @Test
    public void 순위는_든_낱말_수가_먼저이고_같으면_희귀어가_든_기록이_위다_같은_낱말이면_날짜_내림차순이다_233_1d() {
        List<ArchiveSearchService.Rec> recs = new java.util.ArrayList<ArchiveSearchService.Rec>();
        recs.add(rec("a", "2026-01-01", "금리 한도 금리 한도"));      // 흔한 낱말 둘 → 2개
        recs.add(rec("b", "2026-02-01", "금리 한도"));               // 흔한 낱말 둘 → 2개(날짜가 더 최근)
        recs.add(rec("c", "2026-03-01", "금리 메모"));               // '금리'만 → 1개(최근)
        recs.add(rec("d", "2025-01-01", "한도 가산한도만 출연금"));   // '한도'+'출연금' → 2개, 희귀어
        List<ArchiveSearchService.Rec> r = ArchiveSearchService.rank(recs, Arrays.asList("금리", "한도", "출연금"));
        assertEquals("d", r.get(0).id);                   // 개수 2 안에서 희귀어 '출연금'이 든 기록이 위
        assertEquals("b", r.get(1).id);                   // 같은 낱말 집합은 날짜 내림차순 — 예전과 같다
        assertEquals("a", r.get(2).id);
        assertEquals("c", r.get(3).id);                   // 개수 1은 개수 2 뒤
    }

    private static ArchiveSearchService.Rec rec(String id, String date, String text) {
        ArchiveSearchService.Rec x = new ArchiveSearchService.Rec();
        x.id = id;
        x.date = date;
        x.text = text;
        return x;
    }
}
