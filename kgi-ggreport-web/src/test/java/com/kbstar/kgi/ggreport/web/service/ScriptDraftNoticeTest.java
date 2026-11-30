package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * NEXT 129 ⑤ — 공고 자료가 초안 입력·프롬프트·숫자 검사에 실리는 방식. 공고 숫자는 intro 칸에서만 (숫자, 단위) 쌍으로 허용한다
 * (사용자 11-27 5·7회차, security 중-3). DB·서버 없음, 모든 값은 가상.
 */
public class ScriptDraftNoticeTest {

    private static Set<String> set(String... k) {
        return new LinkedHashSet<String>(Arrays.asList(k));
    }

    private static NoticeBasis fileOf(List<String> lines) {
        return NoticeBasis.ok(7L, "공고문.hwpx", "NOTICE", lines, Arrays.asList(NoticePicker.OVERVIEW), false);
    }

    private static ScriptDraftBasisReader.Basis basis() {
        ScriptDraftBasisReader.Basis b = new ScriptDraftBasisReader.Basis();
        b.instName = "가상구청";
        b.budget = "예산 1,000억원";
        b.effect.add("가상 기대효과");
        return b;
    }

    private static ScriptDraftService.Plan plan(ScriptDraftBasisReader.Basis b, Set<String> ask) {
        ScriptDraftPrompt.Facts f = ScriptDraftPrompt.facts(b, ask);
        return new ScriptDraftService.Plan(b, ask, f, ScriptDraftPrompt.build(f, ask));
    }

    private static ScriptDraftOut out(String intro, String effect) {
        ScriptDraftOut o = new ScriptDraftOut();
        o.intro = intro;
        o.effect = effect;
        return o;
    }

    private static ScriptDraftService.Result run(ScriptDraftBasisReader.Basis b, Set<String> ask, String intro, String effect) {
        return ScriptDraftService.finish(plan(b, ask), out(intro, effect), "m", 1L);
    }

    // ── 입력 정리(addNotice·trimNotice) ────────────────────────

    @Test
    public void 파일_줄이_40개여도_27줄까지이고_글자는_3600자_이하() {
        ScriptDraftBasisReader.Basis b = new ScriptDraftBasisReader.Basis();
        List<String> lines = new ArrayList<String>();
        for (int i = 0; i < 40; i++) lines.add("[개요] 가상 공고 줄 " + i + " 설명");
        ScriptDraftBasisReader.addNotice(b, fileOf(lines));
        assertEquals(27, b.notice.size());
        assertEquals("noticeFileLines 는 파일에서 온 줄 수", 27, b.noticeFileLines);
        assertEquals(Long.valueOf(7L), b.noticeAttachId);
        assertEquals("NOTICE", b.noticeKind);
        assertEquals(NoticeBasis.OK, b.noticeStatus);

        ScriptDraftBasisReader.Basis c = new ScriptDraftBasisReader.Basis();
        List<String> longLines = new ArrayList<String>();
        for (int i = 0; i < 20; i++) {
            StringBuilder s = new StringBuilder("[개요] 줄" + i);
            for (int k = 0; k < 25; k++) s.append("가나다라마바사아자차");   // 약 250자
            longLines.add(s.toString());
        }
        ScriptDraftBasisReader.addNotice(c, fileOf(longLines));
        int total = 0;
        for (String s : c.notice) total += s.length();
        assertTrue("글자 " + total, total <= ScriptDraftBasisReader.MAX_NOTICE_CHARS);
        assertTrue(c.notice.size() < 20);
    }

    @Test
    public void 사번_모양_줄은_버리고_센다() {
        ScriptDraftBasisReader.Basis b = new ScriptDraftBasisReader.Basis();
        ScriptDraftBasisReader.addNotice(b, fileOf(Arrays.asList("[개요] 담당 1234567", "[개요] 약정기간은 삼 년")));
        assertEquals(Arrays.asList("[개요] 약정기간은 삼 년"), b.notice);
        assertEquals(1, b.piiDropped);
    }

    @Test
    public void 요약서_배점은_파일_줄_뒤에_붙고_파일_줄_수에는_세지_않는다() {
        ScriptDraftBasisReader.Basis b = new ScriptDraftBasisReader.Basis();
        b.scoring.add("[평가 배점] 평가항목 | 배점");
        ScriptDraftBasisReader.addNotice(b, fileOf(Arrays.asList("[개요] 약정기간은 삼 년")));
        assertEquals(Arrays.asList("[개요] 약정기간은 삼 년", "[평가 배점] 평가항목 | 배점"), b.notice);
        assertEquals(1, b.noticeFileLines);

        ScriptDraftBasisReader.Basis only = new ScriptDraftBasisReader.Basis();
        only.scoring.add("[평가 배점] 평가항목 | 배점");
        ScriptDraftBasisReader.addNotice(only, NoticeBasis.of(NoticeBasis.NO_FILE));
        assertEquals(1, only.notice.size());
        assertEquals(0, only.noticeFileLines);
        assertNull("파일이 없으면 첨부 번호도 없다", only.noticeAttachId);
        assertEquals(NoticeBasis.NO_FILE, only.noticeStatus);
    }

    @Test
    public void 창을_넘으면_뒤에서부터_덜어_내고_표시한다() {
        ScriptDraftBasisReader.Basis b = new ScriptDraftBasisReader.Basis();
        List<String> lines = new ArrayList<String>();
        String pad = "가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차";   // 40자
        for (int i = 0; i < 10; i++) lines.add("[개요] 가상 공고 줄 " + i + " " + pad + pad);
        ScriptDraftBasisReader.addNotice(b, fileOf(lines));
        int before = b.notice.size();
        ScriptDraftBasisReader.trimNotice(b, 500);
        assertTrue(b.notice.size() < before);
        assertTrue("앞쪽 줄은 남는다", b.notice.size() > 0);
        assertTrue(b.noticeTrimmed);
        assertTrue(b.noticeFileLines <= b.notice.size());
        assertEquals("[개요] 가상 공고 줄 0 " + pad + pad, b.notice.get(0));
    }

    // ── 프롬프트 ──────────────────────────────────────────────

    @Test
    public void 프롬프트는_공고_숫자_규칙과_갈래_안내를_싣고_닫는_문장으로_끝난다() {
        ScriptDraftBasisReader.Basis b = basis();
        b.notice.add("[개요] 약정기간 2027. 1. 1. ~ 2030. 12. 31.");
        Set<String> both = set("intro", "effect");
        String p = ScriptDraftPrompt.build(ScriptDraftPrompt.facts(b, both), both);
        assertFalse(p, p.contains("<공고자료>의 숫자는 옮기지 않는다"));
        assertTrue(p, p.contains("7. <공고자료>의 각 줄 앞 [ ]"));
        assertTrue("마지막 말이 외부 글이 되지 않게", p.endsWith("규칙대로 JSON 객체 하나로만 답한다.\n"));
        int close = p.indexOf("</공고자료>");
        assertTrue(close > 0 && p.indexOf("</공고자료>", close + 1) < 0);

        ScriptDraftBasisReader.Basis none = basis();
        String q = ScriptDraftPrompt.build(ScriptDraftPrompt.facts(none, both), both);
        assertFalse(q, q.contains("규칙대로 JSON 객체 하나로만"));
    }

    @Test
    public void 기관명과_공고_줄만_있어도_사전_설명을_묻는다() {
        ScriptDraftBasisReader.Basis b = new ScriptDraftBasisReader.Basis();
        b.instName = "가상구청";
        assertTrue(ScriptDraftService.askable(b).isEmpty());
        b.notice.add("[개요] 약정기간은 삼 년");
        assertEquals(set("intro"), ScriptDraftService.askable(b));
    }

    @Test
    public void 프롬프트_글자_상한은_창_크기로_정한다() {
        assertEquals(4261, ScriptDraftService.maxPromptChars(0));
        assertEquals(4261, ScriptDraftService.maxPromptChars(4096));
        assertEquals(9722, ScriptDraftService.maxPromptChars(8192));
    }

    // ── 숫자 검사: 공고 숫자는 intro 에서만, (숫자, 단위) 쌍으로 ──

    @Test
    public void 공고_날짜는_년_월_일로_옮기면_통과하고_다른_연도는_비운다() {
        ScriptDraftBasisReader.Basis b = basis();
        b.notice.add("[개요] 약정기간 2027. 1. 1. ~ 2030. 12. 31.");
        ScriptDraftService.Result ok = run(b, set("intro"), "약정기간은 2030년 12월 31일까지입니다.", "");
        assertEquals(ok.reason, "OK", ok.getState());
        assertEquals("약정기간은 2030년 12월 31일까지입니다.", ok.fields.get("intro"));

        ScriptDraftService.Result bad = run(b, set("intro"), "약정기간은 2031년까지입니다.", "");
        assertEquals("NUMBER_NOT_IN_BASIS", bad.emptyReasons.get("intro"));
        assertEquals("", bad.fields.get("intro"));
    }

    @Test
    public void 단위가_다르거나_없으면_공고_숫자로_보지_않는다() {
        ScriptDraftBasisReader.Basis b = basis();
        b.notice.add("[평가 배점] 지역사회 기여 | 30");
        b.notice.add("[거래 조건] 협력사업비 3,000억원 출연");
        assertEquals("30점", "OK", run(b, set("intro"), "지역사회 기여는 30점입니다.", "").getState());
        assertEquals("억 = 억원", "OK", run(b, set("intro"), "협력사업비는 3000억을 출연합니다.", "").getState());
        assertEquals("단위가 다르다", "NUMBER_NOT_IN_BASIS", run(b, set("intro"), "지역사회 기여는 30%입니다.", "").emptyReasons.get("intro"));
        assertEquals("단위가 없다", "NUMBER_NOT_IN_BASIS", run(b, set("intro"), "지역사회 기여 배점은 30입니다.", "").emptyReasons.get("intro"));
        assertEquals("뜻이 바뀐 단위", "NUMBER_NOT_IN_BASIS", run(b, set("intro"), "협력사업비는 30억원입니다.", "").emptyReasons.get("intro"));
    }

    @Test
    public void 기대효과에_공고_숫자가_나오면_그_칸을_비운다() {
        ScriptDraftBasisReader.Basis b = basis();
        b.notice.add("[평가 배점] 지역사회 기여 | 30");
        ScriptDraftService.Result r = run(b, set("intro", "effect"), "지역사회 기여는 30점입니다.", "협력사업비 30억원을 출연하겠습니다.");
        assertEquals("OK", r.getState());
        assertEquals("지역사회 기여는 30점입니다.", r.fields.get("intro"));
        assertEquals("", r.fields.get("effect"));
        assertEquals("NUMBER_NOT_IN_BASIS", r.emptyReasons.get("effect"));
    }

    @Test
    public void 공고_숫자는_허용_숫자_집합에_들어가지_않는다() {
        ScriptDraftBasisReader.Basis b = basis();
        b.notice.add("[개요] 약정기간 2027. 1. 1. ~ 2030. 12. 31.");
        ScriptDraftPrompt.Facts f = ScriptDraftPrompt.facts(b, set("intro", "effect"));
        assertFalse(f.allowed.get("intro").contains("2030"));
        assertFalse(f.allowed.get("effect").contains("2030"));
        assertTrue(f.noticePairs.contains("2030|년"));
        assertTrue(f.noticePairs.contains("12|월"));
        assertTrue(f.noticePairs.contains("31|일"));

        ScriptDraftPrompt.Facts onlyEffect = ScriptDraftPrompt.facts(b, set("effect"));
        assertTrue("intro 를 묻지 않으면 공고 숫자 쌍도 없다", onlyEffect.noticePairs.isEmpty());
    }

    @Test
    public void collectNoticePairs는_배점_줄의_단위_없는_숫자를_점으로_본다() {
        Set<String> out = new LinkedHashSet<String>();
        ScriptDraftService.collectNoticePairs("[평가 배점] 금고 관리 능력 | 30", out);
        ScriptDraftService.collectNoticePairs("[거래 조건] 금리 1.5% 우대, 5 개월 약정", out);
        assertTrue(out.toString(), out.contains("30|점"));
        assertTrue(out.toString(), out.contains("1.5|%"));
        assertTrue(out.toString(), out.contains("5|개월"));
        assertFalse("연도처럼 보이지 않는 소수는 날짜로 쪼개지 않는다", out.contains("1.5|년"));
    }

    // ── 공고 기간 밖 연도 차단(11-30 ⓑ) ─────────────────────────

    private static final String P = "[개요] 약정기간: 2028. 1. 1. ~ 2032. 12. 31.(60개월)";

    /** 공고 기간 줄 + 다른 자료(추진 배경)에 2026 이 있는 건 — 실측을 재현한다. */
    private static ScriptDraftBasisReader.Basis periodBasis(String... notice) {
        ScriptDraftBasisReader.Basis b = basis();
        b.overview.add("2026년 가상 추진 배경");
        b.notice.addAll(Arrays.asList(notice));
        return b;
    }

    private static ScriptDraftService.Result runIntro(ScriptDraftBasisReader.Basis b, String intro) {
        return run(b, set("intro"), intro, "");
    }

    @Test
    public void 기간_실측_재현_다른_자료의_2026이_공고_기간_자리에_들어가면_비운다() {
        ScriptDraftService.Result r = runIntro(periodBasis(P), "약정기간은 2026년부터 2032년까지 60개월입니다.");
        assertEquals("", r.fields.get("intro"));
        assertEquals("PERIOD_MISMATCH", r.emptyReasons.get("intro"));
    }

    @Test
    public void 기간_공고와_같은_연도면_통과한다() {
        ScriptDraftService.Result r = runIntro(periodBasis(P), "약정기간은 2028년 1월 1일부터 2032년 12월 31일까지 60개월입니다.");
        assertEquals(r.emptyReasons.toString(), "OK", r.getState());
    }

    @Test
    public void 기간_한글_날짜_공고도_읽는다() {
        ScriptDraftService.Result r = runIntro(periodBasis("[개요] 약정기간은 2028년 1월 1일부터 2032년 12월 31일까지"),
                "2026년부터 2032년까지 운영합니다.");
        assertEquals("PERIOD_MISMATCH", r.emptyReasons.get("intro"));
    }

    @Test
    public void 기간_공고에_기간이_없으면_검사하지_않는다() {
        ScriptDraftBasisReader.Basis b = basis();
        b.overview.add("2026년 착수 2032년 완료");
        b.notice.add("[개요] 가상 공고 2026. 3. 1.");
        ScriptDraftService.Result r = runIntro(b, "2026년부터 2032년까지 추진합니다.");
        assertEquals(r.emptyReasons.toString(), "OK", r.getState());
    }

    @Test
    public void 기간_범위가_아닌_단독_연도는_보지_않는다() {
        ScriptDraftService.Result r = runIntro(periodBasis(P), "가상구청은 2026년 공고로 금고 은행을 뽑으며 약정기간은 2028년부터 2032년까지입니다.");
        assertEquals(r.emptyReasons.toString(), "OK", r.getState());
    }

    @Test
    public void 기간_낱말_없는_한쪽_끝은_보지_않는다() {
        ScriptDraftService.Result r = runIntro(periodBasis(P), "가상구청은 2026년부터 디지털 전환을 추진하고 있습니다.");
        assertEquals(r.emptyReasons.toString(), "OK", r.getState());
    }

    @Test
    public void 기간_낱말_있는_한쪽_끝은_본다() {
        // 내부 자료에 나온 연도(2026)는 한쪽 끝으로 쓸 수 있다 — 공고에도 내부 자료에도 없는 연도만 막는다(11-30 qa P2-2)
        assertFalse(ScriptDraftService.periodMatches("약정기간은 2026년부터 60개월입니다.", set("2028"), set("2032")));
        assertEquals("OK", runIntro(periodBasis(P), "약정기간은 2026년부터 60개월입니다.").getState());
        assertEquals("OK", runIntro(periodBasis(P), "약정기간은 2028년 1월부터 60개월입니다.").getState());
        assertEquals("OK", runIntro(periodBasis(P), "약정기간은 2032년까지입니다.").getState());
    }

    @Test
    public void 기간_공고에_기간이_여러_개면_합쳐서_본다() {
        ScriptDraftBasisReader.Basis b = periodBasis("[개요] 현 약정기간 2023. 1. 1. ~ 2027. 12. 31., 다음 약정기간 2028. 1. 1. ~ 2032. 12. 31.");
        ScriptDraftService.Result r = runIntro(b, "현 약정기간은 2023년부터 2027년까지입니다.");
        assertEquals(r.emptyReasons.toString(), "OK", r.getState());
    }

    @Test
    public void 기간_자료에_없는_연도는_기존_사유가_먼저다() {
        ScriptDraftService.Result r = runIntro(periodBasis(P), "약정기간은 2026년부터 2033년까지입니다.");
        assertEquals("NUMBER_NOT_IN_BASIS", r.emptyReasons.get("intro"));
    }

    @Test
    public void 기간_검사는_intro_칸만_한다() {
        ScriptDraftBasisReader.Basis b = periodBasis(P);
        b.effect.add("2026년부터 2032년까지 가상 효과");
        ScriptDraftService.Result r = run(b, set("effect"), "", "2026년부터 2032년까지 가상 효과가 있습니다.");
        assertEquals(r.emptyReasons.toString(), "OK", r.getState());
        assertEquals("2026년부터 2032년까지 가상 효과가 있습니다.", r.fields.get("effect"));
    }

    private static final String RULE11 = "11. <자료>에 '공고 약정기간'이 있으면";

    private static String promptOf(ScriptDraftBasisReader.Basis b, Set<String> ask) {
        return ScriptDraftPrompt.build(ScriptDraftPrompt.facts(b, ask), ask);
    }

    @Test
    public void 공고_약정기간_사실과_11번_규칙이_intro에_실린다() {
        String p = promptOf(periodBasis(P), set("intro"));
        assertTrue(p, p.contains("\"공고 약정기간\" : \"2028년~2032년\""));
        assertTrue(p.contains(RULE11));
    }

    @Test
    public void 공고_기간이_없으면_사실도_11번_규칙도_없다() {
        ScriptDraftBasisReader.Basis b = basis();
        b.notice.add("[개요] 가상 공고 2026. 3. 1.");
        String p = promptOf(b, set("intro"));
        assertFalse(p.contains("공고 약정기간"));
        assertFalse(p.contains("11. "));
    }

    @Test
    public void effect만_묻으면_공고_약정기간도_11번_규칙도_없다() {
        String p = promptOf(periodBasis(P), set("effect"));
        assertFalse(p.contains("공고 약정기간"));
        assertFalse(p.contains("11. "));
    }

    @Test
    public void 공고_기간이_둘이면_오름차순으로_이어_싣고_두_번_만들어도_같다() {
        ScriptDraftBasisReader.Basis b = periodBasis(
                "[개요] 다음 약정기간 2028. 1. 1. ~ 2032. 12. 31.", "[개요] 현 약정기간 2023. 1. 1. ~ 2027. 12. 31.");
        String p = promptOf(b, set("intro"));
        assertTrue(p, p.contains("\"공고 약정기간\" : \"2023년~2027년, 2028년~2032년\""));
        assertEquals(p, promptOf(b, set("intro")));
        assertEquals(promptOf(periodBasis(P), set("intro")), promptOf(periodBasis(P), set("intro")));
    }

    @Test
    public void collectNoticePeriod는_기간_표지_줄의_연도_범위만_모은다() {
        Set<String> s = new LinkedHashSet<String>();
        Set<String> e = new LinkedHashSet<String>();
        ScriptDraftService.collectNoticePeriod("[거래 조건] 약정기간 5년(2028~2032)", s, e);
        assertEquals(set("2028"), s);
        assertEquals(set("2032"), e);

        Set<String> s2 = new LinkedHashSet<String>();
        Set<String> e2 = new LinkedHashSet<String>();
        ScriptDraftService.collectNoticePeriod("[개요] 공고일 2027. 3. 1. ~ 2027. 3. 15.", s2, e2);
        assertTrue(s2.isEmpty());
        assertTrue(e2.isEmpty());
    }

    @Test
    public void 기간_내부_자료의_연도_범위는_통과한다() {
        ScriptDraftBasisReader.Basis b = periodBasis(P);
        b.overview.add("현 금고 약정기간 2024~2027");
        ScriptDraftService.Result r = runIntro(b, "현 금고 약정기간은 2024~2027이며 다음 약정기간은 2028년부터 2032년까지입니다.");
        assertEquals(r.emptyReasons.toString(), "OK", r.getState());
    }

    @Test
    public void 기간_내부_자료에_단독으로_나온_연도는_한쪽_끝으로_통과한다() {
        ScriptDraftBasisReader.Basis b = periodBasis(P);
        b.currentBank = "가상은행(2024년부터 거래)";
        ScriptDraftService.Result r = runIntro(b, "현 거래는 2024년부터이며 약정기간은 2028년부터 60개월입니다.");
        assertEquals(r.emptyReasons.toString(), "OK", r.getState());
    }

    @Test
    public void 기간_단독_연도_두개를_짝지은_범위는_내부_범위가_없으면_막는다() {
        // 2026 은 개요에 단독으로만 있다 — 범위 쌍(2026,2032)은 공고에도 내부 범위에도 없다
        ScriptDraftService.Result r = runIntro(periodBasis(P), "약정기간은 2026년부터 2032년까지입니다.");
        assertEquals("PERIOD_MISMATCH", r.emptyReasons.get("intro"));
    }

    @Test
    public void 기간_단기간_장기간은_기간_낱말이_아니다() {
        assertTrue(ScriptDraftService.periodMatches("단기간에 2026년부터 추진합니다.", set("2028"), set("2032")));
        assertTrue(ScriptDraftService.periodMatches("장기간 2026년까지 이어졌습니다.", set("2028"), set("2032")));
        assertFalse(ScriptDraftService.periodMatches("약정기간은 2026년부터입니다.", set("2028"), set("2032")));
    }

    @Test
    public void 기간_내부_연도_집합은_intro를_물을_때만_채운다() {
        ScriptDraftBasisReader.Basis b = periodBasis(P);
        b.overview.add("현 금고 약정기간 2024~2027");
        ScriptDraftPrompt.Facts f = ScriptDraftPrompt.facts(b, set("effect"));
        assertTrue(f.rangePairs.isEmpty());
        assertTrue(f.internalYears.isEmpty());
        ScriptDraftPrompt.Facts g = ScriptDraftPrompt.facts(b, set("intro"));
        assertTrue(g.rangePairs.contains("2024|2027"));
        assertTrue(g.internalYears.contains("2026"));
        assertTrue(g.internalYears.contains("2024"));
    }

    @Test
    public void periodMatches는_수량_범위를_연도로_보지_않는다() {
        assertTrue(ScriptDraftService.periodMatches("임직원 1950~2000명입니다.", set("2028"), set("2032")));
    }

    @Test
    public void 기간_effect만_묻는_facts에는_기간_집합이_비어_있다() {
        ScriptDraftPrompt.Facts f = ScriptDraftPrompt.facts(periodBasis(P), set("effect"));
        assertTrue(f.periodStarts.isEmpty());
        assertTrue(f.periodEnds.isEmpty());
        ScriptDraftPrompt.Facts g = ScriptDraftPrompt.facts(periodBasis(P), set("intro"));
        assertEquals(set("2028"), g.periodStarts);
        assertEquals(set("2032"), g.periodEnds);
    }

    // ── 응답 모양 ─────────────────────────────────────────────

    @Test
    @SuppressWarnings("unchecked")
    public void 응답은_공고_파일_정보와_갈래_배점_출처_덜어냄을_싣는다() {
        ScriptDraftBasisReader.Basis b = basis();
        ScriptDraftBasisReader.addNotice(b, fileOf(Arrays.asList("[개요] 약정기간은 삼 년")));
        ScriptDraftService.Plan p = plan(b, set("intro"));
        assertEquals(Long.valueOf(7L), p.noticeAttachSent());
        Map<String, Object> bs = (Map<String, Object>) ScriptDraftService.finish(p, out("가상구청입니다.", ""), "m", 1L).toMap().get("basis");
        assertEquals("USED", bs.get("notice"));
        Map<String, Object> nf = (Map<String, Object>) bs.get("notice_file");
        assertEquals(Long.valueOf(7L), nf.get("attach_id"));
        assertEquals("공고문.hwpx", nf.get("name"));
        assertEquals("NOTICE", nf.get("kind"));
        assertEquals(Arrays.asList(NoticePicker.OVERVIEW), bs.get("notice_parts"));
        assertEquals("NONE", bs.get("notice_scoring"));
        assertEquals(Boolean.FALSE, bs.get("notice_trimmed"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void 요약서_배점만_있으면_파일_기준으로는_NO_FILE이고_첨부_번호는_보내지_않는다() {
        ScriptDraftBasisReader.Basis b = basis();
        b.scoring.add("[평가 배점] 평가항목 | 배점");
        ScriptDraftBasisReader.addNotice(b, NoticeBasis.of(NoticeBasis.NO_FILE));
        ScriptDraftService.Plan p = plan(b, set("intro"));
        assertNull("파일 줄이 없으면 SCRIPT_AI_NOTICE 대상이 아니다", p.noticeAttachSent());
        Map<String, Object> bs = (Map<String, Object>) ScriptDraftService.finish(p, out("가상구청입니다.", ""), "m", 1L).toMap().get("basis");
        assertEquals("NO_FILE", bs.get("notice"));
        assertNull(bs.get("notice_file"));
        assertEquals(Collections.emptyList(), bs.get("notice_parts"));
        assertEquals("SUMMARY", bs.get("notice_scoring"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void 보내지_않은_응답은_NOT_SENT() {
        ScriptDraftBasisReader.Basis b = new ScriptDraftBasisReader.Basis();
        ScriptDraftService.Plan p = new ScriptDraftService.Plan(b, set(), null, null);
        Map<String, Object> bs = (Map<String, Object>) ScriptDraftService.finish(p, out("", ""), "m", 1L).toMap().get("basis");
        assertEquals("NOT_SENT", bs.get("notice"));
    }
}
