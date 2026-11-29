package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.llm.LlmCallException;
import com.kbstar.kgi.ggreport.web.llm.LlmModelUnavailableException;
import com.kbstar.kgi.ggreport.web.llm.OllamaProperties;
import org.junit.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** NEXT 129 ⑤ — 발표 대본 AI 초안 서비스의 순수 함수(묻는 칸·허용 숫자·정리·사유 매핑·자리 잡기). DB·서버 없음. */
public class ScriptDraftServiceTest {

    private static Set<String> set(String... k) {
        return new LinkedHashSet<String>(Arrays.asList(k));
    }

    private static ScriptDraftBasisReader.Basis basis() {
        ScriptDraftBasisReader.Basis b = new ScriptDraftBasisReader.Basis();
        b.instName = "가상구청";
        b.budget = "예산 1,000억원";
        b.staff = "임직원 350명";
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

    @Test
    public void 묻는_칸은_근거가_있을_때만() {
        ScriptDraftBasisReader.Basis b = new ScriptDraftBasisReader.Basis();
        b.instName = "가상구청";
        b.budget = "1,000억원";
        assertEquals(set("intro"), ScriptDraftService.askable(b));

        ScriptDraftBasisReader.Basis e = new ScriptDraftBasisReader.Basis();
        e.effect.add("가상 기대효과");
        assertEquals(set("effect"), ScriptDraftService.askable(e));

        ScriptDraftBasisReader.Basis money = new ScriptDraftBasisReader.Basis();
        money.instName = "가상구청";
        money.amountTotal = new BigDecimal("6.00");
        money.profit = new BigDecimal("10.14");
        assertTrue("이사회 숫자만으로는 묻지 않는다", ScriptDraftService.askable(money).isEmpty());
    }

    @Test
    public void 경쟁_동향이_있으면_사전_설명도_묻는다() {
        ScriptDraftBasisReader.Basis c = new ScriptDraftBasisReader.Basis();
        c.instName = "가상구청";
        c.competition.add("가상 경쟁은행 동향");
        assertEquals(set("intro", "effect"), ScriptDraftService.askable(c));

        ScriptDraftBasisReader.Basis noName = new ScriptDraftBasisReader.Basis();
        noName.competition.add("가상 경쟁은행 동향");
        assertEquals("기관명이 없으면 intro 는 묻지 않는다", set("effect"), ScriptDraftService.askable(noName));
    }

    @Test
    public void 경쟁_동향은_한_번만_싣고_두_칸의_허용_숫자에_모두_들어간다() {
        ScriptDraftBasisReader.Basis b = basis();
        b.competition.add("경쟁은행 3곳이 참여 예상");
        b.effect.add("가상 기대효과");
        ScriptDraftService.Plan p = plan(b, set("intro", "effect"));
        String key = "경쟁은행 동향 및 중점 제안 사항";
        int idx = p.prompt.indexOf(key);
        assertTrue(idx >= 0);
        assertEquals("같은 키는 한 번만", -1, p.prompt.indexOf(key, idx + 1));
        assertTrue(p.facts.allowed.get("intro").contains("3"));
        assertTrue(p.facts.allowed.get("effect").contains("3"));
    }

    @Test
    public void 칸별_허용_숫자_집합() {
        ScriptDraftBasisReader.Basis b = basis();
        b.competition.add("경쟁은행 3곳");
        b.effect.add("가상 기대효과");
        b.profit = new BigDecimal("10.1400");
        ScriptDraftService.Plan p = plan(b, set("intro", "effect"));

        // intro 에 순이익 숫자 — intro 집합에 없다
        ScriptDraftService.Result r = ScriptDraftService.finish(p, out("순이익은 10.14억원입니다.", "순이익은 10.14억원입니다."), "test-model", 5L);
        assertEquals("", r.fields.get("intro"));
        assertEquals("NUMBER_NOT_IN_BASIS", r.emptyReasons.get("intro"));
        assertEquals("effect 의 10.14 는 통과", "순이익은 10.14억원입니다.", r.fields.get("effect"));
        assertEquals("OK", r.state);

        // 임직원 수 350 은 intro 에서만
        r = ScriptDraftService.finish(p, out("임직원 350명 규모입니다.", "임직원 350명 규모입니다."), "test-model", 5L);
        assertEquals("임직원 350명 규모입니다.", r.fields.get("intro"));
        assertEquals("", r.fields.get("effect"));
        assertEquals("NUMBER_NOT_IN_BASIS", r.emptyReasons.get("effect"));

        // 연도는 어느 집합에도 없다
        r = ScriptDraftService.finish(p, out("2026년 건입니다.", "2026년 건입니다."), "test-model", 5L);
        assertEquals("", r.fields.get("intro"));
        assertEquals("", r.fields.get("effect"));
        assertEquals("EMPTY", r.state);
        assertEquals("ALL_BLANKED", r.reason);
        assertEquals("답을 받았으니 결과는 OK", "OK", r.outcome());
    }

    @Test
    public void 같은_값은_표기가_달라도_같게_본다() {
        Set<String> allowed = new LinkedHashSet<String>();
        ScriptDraftService.collect("합계 6.00억원, 1,234천원", allowed);
        assertTrue(ScriptDraftService.numbersAllowed("6억원", allowed));
        assertTrue(ScriptDraftService.numbersAllowed("1234천원", allowed));
        assertFalse(ScriptDraftService.numbersAllowed("99억원", allowed));
        assertTrue(ScriptDraftService.numbersAllowed("숫자 없는 문장", allowed));
    }

    @Test
    public void 묻지_않은_칸에_모델이_글을_넣어도_비우고_NO_BASIS() {
        ScriptDraftBasisReader.Basis b = basis();   // intro 만 묻는다
        ScriptDraftService.Plan p = plan(b, set("intro"));
        ScriptDraftService.Result r = ScriptDraftService.finish(p, out("가상구청은 예산 1,000억원 규모입니다.", "끼워 넣은 기대효과"), "test-model", 5L);
        assertEquals("", r.fields.get("effect"));
        assertEquals("NO_BASIS", r.emptyReasons.get("effect"));
        assertTrue(r.fields.get("intro").startsWith("가상구청"));
    }

    @Test
    public void 개인정보_모양이_나오면_그_칸을_비운다() {
        ScriptDraftBasisReader.Basis b = basis();
        ScriptDraftService.Plan p = plan(b, set("intro"));
        ScriptDraftService.Result r = ScriptDraftService.finish(p, out("문의는 test@example.com 으로 하세요.", ""), "test-model", 5L);
        assertEquals("", r.fields.get("intro"));
        assertEquals("PII", r.emptyReasons.get("intro"));
    }

    @Test
    public void 전각_숫자는_NFKC로_바뀐_뒤_숫자_검사에서_걸린다() {
        assertEquals("99억원", ScriptDraftService.tidy("９９억원"));
        ScriptDraftBasisReader.Basis b = basis();
        ScriptDraftService.Plan p = plan(b, set("intro"));
        ScriptDraftService.Result r = ScriptDraftService.finish(p, out("임직원 ９９９명 규모입니다.", ""), "test-model", 5L);
        assertEquals("", r.fields.get("intro"));
        assertEquals("NUMBER_NOT_IN_BASIS", r.emptyReasons.get("intro"));
        // 자료에 있는 값(350)을 전각으로 써도 정규화 뒤 같은 값으로 통과한다 — 막히는 것은 자료에 없는 숫자
        ScriptDraftService.Result ok = ScriptDraftService.finish(p, out("임직원 ３５０명 규모입니다.", ""), "test-model", 5L);
        assertEquals("임직원 350명 규모입니다.", ok.fields.get("intro"));
    }

    @Test
    public void 유선전화도_개인정보로_보고_금액_예산은_오탐하지_않는다() {
        assertTrue(ScriptDraftService.piiFound("문의는 02-1234-5678 로 하세요"));
        assertTrue(ScriptDraftService.piiFound("문의 010-1234-5678"));
        assertTrue(ScriptDraftService.piiFound("문의 test@example.com"));
        assertFalse(ScriptDraftService.piiFound("예산 1,000억원, 임직원 350명, 순이익 10.14억원, 합계 1,234,567천원"));
        assertFalse(ScriptDraftService.piiFound("경쟁은행 3곳이 참여 예상, 2026년 12월 31일 마감"));
    }

    @Test
    public void BUSY로_못_잡은_쪽은_release하지_않으므로_게이트는_한_자리만_유지된다() {
        ScriptDraftService s = service(0);
        assertNull(s.reserve("1111111"));
        assertEquals("BUSY", s.reserve("2222222"));
        assertEquals("BUSY", s.reserve("3333333"));
        s.release();                                    // 잡은 쪽만 반납
        assertNull(s.reserve("2222222"));
        assertEquals("반납이 늘어나지 않았다 — 한 자리뿐", "BUSY", s.reserve("3333333"));
        s.release();
    }

    @Test
    public void tidy는_상한과_제어문자를_다룬다() {
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 13; i++) {
            many.append("줄").append(i).append('\n');
        }
        assertEquals(12, ScriptDraftService.tidy(many.toString()).split("\n").length);

        StringBuilder wide = new StringBuilder();
        for (int i = 0; i < 1200; i++) {
            wide.append((char) ('가' + (i % 10)));
            if (i % 250 == 249) {
                wide.append('\n');
            }
        }
        assertTrue(ScriptDraftService.tidy(wide.toString()).length() <= 1000 + 12);

        assertEquals("a b", ScriptDraftService.tidy("a\tb"));
        assertEquals("ab", ScriptDraftService.tidy(new String(new char[]{'a', (char) 0x202e, 'b'})).replace(" ", ""));
        assertEquals("", ScriptDraftService.tidy(null));
    }

    private static String sentence(int len, char fill) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len - 2; i++) sb.append(fill);
        return sb.append("다.").toString();
    }

    @Test
    public void tidy는_300자_넘는_한_문단을_문장_경계에서_나눈다() {
        String s1 = sentence(100, '가');
        String s2 = sentence(100, '나');
        String s3 = sentence(100, '다');
        String r = ScriptDraftService.tidy(s1 + " " + s2 + " " + s3);
        assertEquals(s1 + "\n" + s2 + "\n" + s3, r);
        for (String line : r.split("\n")) {
            assertTrue(line.length() <= 300);
            assertTrue(line.endsWith("다."));
        }
    }

    @Test
    public void tidy는_300자_넘는_문장부터_버린다() {
        String s1 = sentence(50, '가');
        String s3 = sentence(50, '다');
        assertEquals(s1, ScriptDraftService.tidy(s1 + " " + sentence(322, '나') + " " + s3));
    }

    @Test
    public void 첫_문장부터_300자를_넘으면_비고_EMPTY_OUTPUT() {
        String longOne = sentence(322, '나');
        assertEquals("", ScriptDraftService.tidy(longOne));
        ScriptDraftService.Plan p = plan(basis(), set("intro"));
        ScriptDraftService.Result r = ScriptDraftService.finish(p, out(longOne, ""), "test-model", 5L);
        assertEquals("", r.fields.get("intro"));
        assertEquals("EMPTY_OUTPUT", r.emptyReasons.get("intro"));
    }

    @Test
    public void tidy는_날짜_점을_문장_경계로_보지_않는다() {
        assertEquals("약정기간은 2027. 1. 1.부터입니다.\n다음 문장입니다.",
                ScriptDraftService.tidy("약정기간은 2027. 1. 1.부터입니다. 다음 문장입니다."));
    }

    @Test
    public void tidy는_숫자와_단위_사이_공백을_지우되_뜻이_갈리는_단위는_둔다() {
        assertEquals("2028년 1월부터 60개월, 경쟁은행 3곳",
                ScriptDraftService.tidy("2028 년 1 월부터 60 개월, 경쟁은행 3 곳"));
        assertEquals("순위 1 위", ScriptDraftService.tidy("순위 1 위"));
    }

    @Test
    public void tidy는_합계_1000자에서_문장_단위로_멈춘다() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) sb.append(sentence(290, (char) ('가' + i))).append(' ');
        assertEquals(3, ScriptDraftService.tidy(sb.toString()).split("\n").length);
    }

    @Test
    public void 공백_정규화_뒤에도_공고_숫자_검사를_통과한다() {
        ScriptDraftBasisReader.Basis b = basis();
        b.notice.add("[개요] 약정기간 2028년까지");
        ScriptDraftService.Plan p = plan(b, set("intro"));
        ScriptDraftService.Result r = ScriptDraftService.finish(p, out("2028 년부터입니다.", ""), "test-model", 5L);
        assertEquals(r.emptyReasons.toString(), "2028년부터입니다.", r.fields.get("intro"));
    }

    @Test
    public void 실패_예외는_사유_코드로_바뀐다() {
        assertEquals("MODEL_MISSING", ScriptDraftService.reasonOf(new LlmModelUnavailableException(LlmCallException.MODEL_MISSING, 404, "m")));
        assertEquals("BUSY", ScriptDraftService.reasonOf(new LlmCallException(LlmCallException.BUSY, 0)));
        assertEquals("TIMEOUT", ScriptDraftService.reasonOf(new LlmCallException(LlmCallException.TIMEOUT, 0)));
        assertEquals("UNREACHABLE", ScriptDraftService.reasonOf(new LlmCallException(LlmCallException.UNREACHABLE, 0)));
        assertEquals("BAD_OUTPUT", ScriptDraftService.reasonOf(new LlmCallException(LlmCallException.BAD_OUTPUT, 200)));
        assertEquals("BAD_OUTPUT", ScriptDraftService.reasonOf(new LlmCallException(LlmCallException.TRUNCATED, 200)));
        assertEquals("LLM_ERROR", ScriptDraftService.reasonOf(new LlmCallException(LlmCallException.HTTP, 500)));
    }

    // ── 자리 잡기 ─────────────────────────────────────────────

    private static ScriptDraftService service(int cooldownSeconds) {
        OllamaProperties p = new OllamaProperties();
        p.setCooldownSeconds(cooldownSeconds);
        return new ScriptDraftService(null, null, null, null, p);
    }

    @Test
    public void 같은_사번은_COOLDOWN_다른_사번_동시는_BUSY_release_뒤에는_잡힌다() {
        ScriptDraftService s = service(60);
        assertNull(s.reserve("1111111"));
        assertEquals("COOLDOWN", s.reserve("1111111"));
        assertEquals("BUSY", s.reserve("2222222"));
        s.release();
        assertNull("release 뒤 다른 사번은 잡힌다", s.reserve("2222222"));
        s.release();
        assertEquals("앞 요청 시작부터 쿨다운", "COOLDOWN", s.reserve("1111111"));
    }

    @Test
    public void 쿨다운_0이면_COOLDOWN이_없다() {
        ScriptDraftService s = service(0);
        assertNull(s.reserve("1111111"));
        s.release();
        assertNull(s.reserve("1111111"));
        s.release();
    }

    // ── 응답 모양 ─────────────────────────────────────────────

    @Test
    @SuppressWarnings("unchecked")
    public void 응답의_basis_draft는_실린_자료가_확정_전일_때_true() {
        ScriptDraftBasisReader.Basis b = basis();
        b.effect.add("가상 기대효과");
        b.profit = new BigDecimal("10.14");
        b.boardId = 7L;
        b.boardConfirmed = false;
        ScriptDraftService.Plan p = plan(b, set("intro", "effect"));
        ScriptDraftService.Result r = ScriptDraftService.finish(p, out("가상구청입니다.", "순이익은 10.14억원입니다."), "test-model", 5L);
        Map<String, Object> m = r.toMap();
        Map<String, Object> bs = (Map<String, Object>) m.get("basis");
        assertEquals("CURRENT", bs.get("board"));
        assertEquals(Boolean.TRUE, bs.get("draft"));
        assertEquals("NONE", bs.get("notice"));
        assertEquals(Boolean.TRUE, m.get("ai_draft"));
        assertEquals(Arrays.asList("intro", "effect"), Arrays.asList(((Map<String, String>) m.get("fields")).keySet().toArray()));

        // effect 를 묻지 않으면 이사회 자료는 실리지 않는다
        ScriptDraftService.Plan onlyIntro = plan(b, set("intro"));
        Map<String, Object> bs2 = (Map<String, Object>) ScriptDraftService.finish(onlyIntro, out("가상구청입니다.", ""), "test-model", 5L)
                .toMap().get("basis");
        assertEquals("NONE", bs2.get("board"));
        assertEquals(Boolean.FALSE, bs2.get("draft"));
        assertFalse(onlyIntro.sendsConfirmedBoard());
    }

    // ── 칸 맨 앞 인사 떼기(11-30 ⓐ) ──────────────────────────

    @Test
    public void 맨_앞_호칭과_인사를_뗀다() {
        assertEquals("저희는 가상구청 금고 입찰 건을 보고드립니다.", ScriptDraftService.tidy("존경하는 이사회 여러분, 저희는 가상구청 금고 입찰 건을 보고드립니다."));
        assertEquals("가상연금공단 주거래 은행 입찰 건을 보고드립니다.", ScriptDraftService.tidy("존경하는 이사회 여러분, 가상연금공단 주거래 은행 입찰 건을 보고드립니다."));
        assertEquals("가상구청은 금고 은행을 새로 뽑습니다.",
                ScriptDraftService.tidy("안녕하십니까.\n존경하는 이사님 여러분께 말씀드립니다.\n가상구청은 금고 은행을 새로 뽑습니다."));
        assertEquals("가상구청은 금고 은행을 뽑습니다.", ScriptDraftService.tidy("안녕하십니까. 가상구청은 금고 은행을 뽑습니다."));
        assertEquals("가상구청 건입니다.", ScriptDraftService.tidy("이사회 여러분, 가상구청 건입니다."));
    }

    @Test
    public void 인사가_아닌_글은_그대로_둔다() {
        String a = "가상구청은 존경하는 이사회 여러분께 보고할 사항이 있습니다.";
        assertEquals("맨 앞이 아니다", a, ScriptDraftService.tidy(a));
        assertEquals("첫 문장 뒤는 손대지 않는다", "가상구청은 금고를 뽑습니다.\n존경하는 이사회 여러분, 감사합니다.",
                ScriptDraftService.tidy("가상구청은 금고를 뽑습니다. 존경하는 이사회 여러분, 감사합니다."));
        assertEquals("쉼표가 없다", "이사회 여러분의 판단이 필요합니다.", ScriptDraftService.tidy("이사회 여러분의 판단이 필요합니다."));
        assertEquals("호칭이 없다", "존경하는 마음으로 지역에 기여하겠습니다.", ScriptDraftService.tidy("존경하는 마음으로 지역에 기여하겠습니다."));
        assertEquals("꼬리는 호칭 뒤에서만", "보고드립니다.", ScriptDraftService.tidy("보고드립니다."));
    }

    @Test
    public void 인사만_있는_칸은_빈_답으로_본다() {
        ScriptDraftService.Plan p = plan(basis(), set("intro"));
        ScriptDraftService.Result r = ScriptDraftService.finish(p, out("안녕하십니까.", ""), "test-model", 5L);
        assertEquals("", r.fields.get("intro"));
        assertEquals("EMPTY_OUTPUT", r.emptyReasons.get("intro"));
    }

    @Test
    public void 인사를_뗀_글은_숫자_검사를_거쳐_통과한다() {
        ScriptDraftService.Plan p = plan(basis(), set("intro"));
        ScriptDraftService.Result r = ScriptDraftService.finish(p, out("존경하는 이사회 여러분, 가상구청은 예산 1,000억원입니다.", ""), "test-model", 5L);
        assertEquals("OK", r.getState());
        assertEquals("가상구청은 예산 1,000억원입니다.", r.fields.get("intro"));
    }

    @Test
    public void 인사_떼기는_두_번_해도_같다() {
        String once = ScriptDraftService.tidy("존경하는 이사회 여러분, 저희는 가상구청 금고 입찰 건을 보고드립니다.");
        assertEquals(once, ScriptDraftService.tidy(once));
    }

    @Test
    public void 확정_이사회_숫자를_싣는_계획만_보내기_전_감사_대상() {
        ScriptDraftBasisReader.Basis b = basis();
        b.effect.add("가상 기대효과");
        b.profit = new BigDecimal("10.14");
        b.boardId = 7L;
        b.boardConfirmed = true;
        assertTrue(plan(b, set("intro", "effect")).sendsConfirmedBoard());
        assertFalse(plan(b, Collections.singleton("intro")).sendsConfirmedBoard());
    }
}
