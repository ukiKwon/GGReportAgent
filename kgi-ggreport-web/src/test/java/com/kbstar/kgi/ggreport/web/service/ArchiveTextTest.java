package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 기관 아카이브 검색(121) 글 도우미 — 낱말 쪼개기·순위·발췌·개인정보 가림·숫자 근거 검사(security M-5). DB·스프링 없음. */
public class ArchiveTextTest {

    // ── 낱말 쪼개기 ──

    @Test
    public void 질문을_낱말로_자르고_끝_조사_한_번만_뗀다() {
        assertEquals(Arrays.asList("기준금리", "확정"), ArchiveText.tokens("기준금리는 확정?"));
        assertEquals(Arrays.asList("출연금", "한도"), ArchiveText.tokens("출연금의 한도가"));
    }

    @Test
    public void 한_글자와_불용어는_버리고_조사를_떼면_두_글자_미만이_되는_말은_그대로_둔다() {
        assertEquals(Collections.singletonList("기관"), ArchiveText.tokens("기관 어떻게 알려줘 가 나"));
        assertEquals(Collections.singletonList("고이"), ArchiveText.tokens("고이"));   // 끝 '이' 를 떼면 한 글자만 남아 → 떼지 않는다
    }

    @Test
    public void 영문_숫자_퍼센트는_낱말로_남고_소문자로_본다() {
        List<String> t = ArchiveText.tokens("MMDA 2.35% 금리");
        assertTrue(t.contains("mmda"));
        assertTrue(t.contains("2.35%"));
    }

    @Test
    public void 빈_질문은_낱말이_없다() {
        assertTrue(ArchiveText.tokens(null).isEmpty());
        assertTrue(ArchiveText.tokens("  ").isEmpty());
    }

    // ── 순위·발췌 ──

    @Test
    public void 점수는_본문에_든_낱말_수다() {
        List<String> t = Arrays.asList("금리", "한도");
        assertEquals(2, ArchiveText.score(t, "기준 금리와 한도"));
        assertEquals(1, ArchiveText.score(t, "금리만"));
        assertEquals(0, ArchiveText.score(t, "무관한 글"));
        assertEquals(0, ArchiveText.score(Collections.<String>emptyList(), "금리"));
    }

    @Test
    public void 발췌는_첫_일치의_앞_60자_뒤_100자이고_자르면_말줄임표가_붙는다() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            sb.append('가');
        }
        sb.append("금리");
        for (int i = 0; i < 200; i++) {
            sb.append('나');
        }
        String s = ArchiveText.snippet(sb.toString(), Collections.singletonList("금리"));
        assertTrue(s.startsWith("…"));
        assertTrue(s.endsWith("…"));
        assertEquals(1 + 160 + 1, s.length());
        assertTrue(s.contains("금리"));
        assertEquals("짧은 글", ArchiveText.snippet("짧은   글", Collections.singletonList("없음")));
    }

    @Test
    public void 질문_정규화는_공백과_끝_물음표를_지운다() {
        assertEquals(ArchiveText.normalizeQuestion("시험 금리는 얼마였나요?"), ArchiveText.normalizeQuestion("시험금리는  얼마였나요 ？"));
    }

    // ── 개인정보 형태 가림 ──

    @Test
    public void 주민번호_전화_카드_계좌_메일_형태를_가린다() {
        assertEquals("[가림] 문의", ArchiveText.maskPii("900101-1234567 문의"));
        assertEquals("연락 [가림]", ArchiveText.maskPii("연락 010-1234-5678"));
        assertEquals("[가림]", ArchiveText.maskPii("02-123-4567"));
        assertEquals("[가림]", ArchiveText.maskPii("1234-5678-9012-3456"));
        assertEquals("계좌 [가림]", ArchiveText.maskPii("계좌 110-123-456789"));
        assertEquals("[가림]", ArchiveText.maskPii("a.b@bank.co.kr"));
        assertEquals("[가림]", ArchiveText.maskPii("1234567890123"));
    }

    @Test
    public void 날짜와_금리와_금액은_가리지_않는다() {
        assertEquals("2026-12-18 기준금리 2.35% 1,234,567원", ArchiveText.maskPii("2026-12-18 기준금리 2.35% 1,234,567원"));
    }

    // ── 숫자 근거 검사 ──

    @Test
    public void 숫자가_본문에_그대로_있으면_통과하고_다르면_거른다() {
        List<String> cited = Collections.singletonList("… 기준금리 2.35% …");
        assertTrue(ArchiveText.grounded("금리 2.35%", cited));
        assertFalse(ArchiveText.grounded("금리 2.40%", cited));
    }

    @Test
    public void 부분_문자열로는_통과하지_않는다_M5() {
        List<String> cited = Collections.singletonList("금리 12.35% 로 확정");
        assertFalse("2.35 는 12.35 의 일부일 뿐", ArchiveText.grounded("금리 2.35%", cited));
        assertFalse(ArchiveText.grounded("금액 35 입니다", Collections.singletonList("금액 135 입니다")));
        assertTrue(ArchiveText.grounded("금액 135 입니다", Collections.singletonList("금액 135 입니다")));
    }

    @Test
    public void 쉼표는_빼고_비교한다() {
        assertTrue(ArchiveText.grounded("한도 1000", Collections.singletonList("한도 1,000 으로")));
        assertTrue(ArchiveText.grounded("한도 1,000", Collections.singletonList("한도 1000 으로")));
    }

    @Test
    public void 숫자_없는_문장은_출처만_있으면_통과하고_출처가_없거나_너무_길면_거른다() {
        assertTrue(ArchiveText.grounded("협의가 필요합니다", Collections.singletonList("협의 메모")));
        assertFalse(ArchiveText.grounded("협의가 필요합니다", Collections.<String>emptyList()));
        assertFalse(ArchiveText.grounded("협의가 필요합니다", null));
        assertFalse(ArchiveText.grounded("  ", Collections.singletonList("x")));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 301; i++) {
            sb.append('가');
        }
        assertFalse(ArchiveText.grounded(sb.toString(), Collections.singletonList("가")));
    }

    @Test
    public void 한글_수사가_든_문장은_버린다() {
        List<String> cited = Collections.singletonList("한도 이천만원 으로 확정");
        assertFalse(ArchiveText.grounded("한도는 이천만원 입니다", cited));
        assertTrue(ArchiveText.hasKoreanNumeral("삼십 억"));
        assertTrue(ArchiveText.hasKoreanNumeral("약 오백만원"));
        assertFalse(ArchiveText.hasKoreanNumeral("기준금리 협의 결과"));
    }

    // ── 시각 ──

    @Test
    public void 저장_시각은_한국_날짜로_바꾼다() {
        assertEquals("2026-11-03", ArchiveText.kstDate("2026-11-02T15:00:00.000000+00:00"));
        assertEquals("2026-11-02", ArchiveText.kstDate("2026-11-02T14:59:59.000000+00:00"));
        assertEquals("", ArchiveText.kstDate(null));
    }
}
