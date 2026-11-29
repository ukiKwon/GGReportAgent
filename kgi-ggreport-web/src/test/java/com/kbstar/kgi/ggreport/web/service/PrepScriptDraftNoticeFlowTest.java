package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.llm.LlmResponse;
import com.kbstar.kgi.ggreport.web.llm.OllamaGuard;
import com.kbstar.kgi.ggreport.web.llm.OllamaLlmClient;
import com.kbstar.kgi.ggreport.web.llm.OllamaProperties;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import com.kbstar.kgi.ggreport.web.web.ApiExceptionHandler;
import com.kbstar.kgi.ggreport.web.web.MenuGuard;
import com.kbstar.kgi.ggreport.web.web.PrepScriptDraftController;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 129 ⑤ — 공고 자료가 실리는 AI 초안 흐름: 보내기 전 감사 SCRIPT_AI_NOTICE(첨부 번호, fail-closed)·순서(이사회 감사 → 공고 감사 → LLM),
 * 공고를 덜어 내도 창을 넘으면 TOO_LONG(LLM 없음). 스프링 없이 Mockito 로 세운다(PrepScriptDraftFlowTest 와 같은 방식). 모든 값은 가상.
 */
public class PrepScriptDraftNoticeFlowTest {

    private static final String BID = "b-notice-flow-1";
    private static final String EMP = "3361829";
    private static final String ACT = "SCRIPT_AI_DRAFT";
    private static final String NOTICE = "SCRIPT_AI_NOTICE";
    private static final String SEND = "SCRIPT_AI_SEND";
    private static final Long ATTACH = 55L;

    private final ObjectMapper om = new ObjectMapper();
    private PrepService prep;
    private PrepAudit audit;
    private BoardMaterialAudit boardAudit;
    private MenuGuard guard;
    private BoardAccess boardAccess;
    private ScriptDraftBasisReader reader;
    private OllamaLlmClient client;
    private ObjectProvider<OllamaLlmClient> provider;
    private BidPrep bidPrep;
    private ScriptDraftBasisReader.Basis basis;
    private MockMvc mvc;

    @Before
    @SuppressWarnings("unchecked")
    public void 준비() {
        prep = mock(PrepService.class);
        audit = mock(PrepAudit.class);
        boardAudit = mock(BoardMaterialAudit.class);
        guard = mock(MenuGuard.class);
        boardAccess = mock(BoardAccess.class);
        reader = mock(ScriptDraftBasisReader.class);
        client = mock(OllamaLlmClient.class);
        provider = mock(ObjectProvider.class);

        SysUser me = new SysUser();
        me.setEmpNo(EMP);
        me.setStatus("ACTIVE");
        me.setRole("영업팀");
        when(guard.requireActiveUser(any(HttpServletRequest.class))).thenReturn(me);
        when(guard.denied(any(HttpServletRequest.class), any(ApiException.class))).thenAnswer(i -> i.getArgument(1));

        bidPrep = new BidPrep();
        bidPrep.setBidCaseId(BID);
        bidPrep.setInstitutionId("inst-x");
        bidPrep.setInstitutionName("가상구청");
        bidPrep.setStateCd(PrepService.IN_PROGRESS);
        when(prep.requireVisible(any(SysUser.class), eq(BID))).thenReturn(bidPrep);
        when(prep.stateOf(BID)).thenReturn(PrepService.IN_PROGRESS);
        when(boardAccess.canViewCase(EMP, BID)).thenReturn(true);

        when(client.state()).thenReturn(OllamaGuard.State.READY);
        when(provider.getIfAvailable()).thenReturn(client);

        basis = new ScriptDraftBasisReader.Basis();
        basis.instName = "가상구청";
        basis.budget = "예산 1,000억원";
        basis.effect.add("가상 기대효과");
        basis.profit = new BigDecimal("10.14");
        basis.boardId = 7L;
        basis.boardSnap = 1;
        basis.boardConfirmed = true;
        when(reader.read(any(SysUser.class), any(BidPrep.class))).thenReturn(basis);
        when(boardAudit.before("7")).thenReturn(new BoardMaterialAudit.Ctx(7L, BID, null, 1));
        llmReturns("가상구청은 예산 1,000억원 규모입니다.", "순이익은 10.14억원입니다.");
        build(0, 0, okSource(Arrays.asList("[개요] 약정기간은 삼 년")));
    }

    @SuppressWarnings("unchecked")
    private void build(int cooldownSeconds, int numCtx, NoticeBasisSource src) {
        OllamaProperties props = new OllamaProperties();
        props.setCooldownSeconds(cooldownSeconds);
        props.setNumCtx(numCtx);
        ObjectProvider<NoticeBasisSource> np = mock(ObjectProvider.class);
        when(np.getIfAvailable()).thenReturn(src);
        ScriptDraftService drafts = new ScriptDraftService(prep, boardAccess, reader, provider, props, np);
        PrepScriptDraftController ctl = new PrepScriptDraftController(prep, audit, boardAudit, guard, drafts, provider, boardAccess);
        mvc = MockMvcBuilders.standaloneSetup(ctl).setControllerAdvice(new ApiExceptionHandler(false)).build();
    }

    private static NoticeBasisSource okSource(final List<String> lines) {
        return (me, p, skipScoring) -> NoticeBasis.ok(ATTACH, "공고문.hwpx", "NOTICE", lines, Arrays.asList(NoticePicker.OVERVIEW), false);
    }

    private static NoticeBasisSource statusSource(final String status) {
        return (me, p, skipScoring) -> NoticeBasis.of(status);
    }

    private void llmReturns(String intro, String effect) {
        ScriptDraftOut o = new ScriptDraftOut();
        o.intro = intro;
        o.effect = effect;
        doReturn(new LlmResponse<ScriptDraftOut>(o, "test-model", false)).when(client).draft(any());
    }

    private MockHttpServletResponse draft() throws Exception {
        return mvc.perform(post("/bidcases/" + BID + "/prep/board-script-draft").header("X-Emp-No", EMP)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "script_ai_draft")).andReturn().getResponse();
    }

    private JsonNode json(MockHttpServletResponse r) throws Exception {
        return om.readTree(r.getContentAsString(StandardCharsets.UTF_8));
    }

    private void verifyNoticeAudit(int times) {
        verify(audit, times(times)).record(eq(BID), eq(NOTICE), any(), any(), any(), any(), any(), any());
    }

    private void verifyAct(String outcome) {
        verify(audit).record(eq(BID), eq(ACT), eq(outcome), eq(PrepService.IN_PROGRESS), eq("T6"), any(), any());
    }

    // ── 감사 순서·fail-closed ─────────────────────────────────

    @Test
    public void 이사회_감사_다음_공고_파일_감사_다음_LLM_다음_결과_감사_순서다() throws Exception {
        MockHttpServletResponse r = draft();
        assertEquals(r.getContentAsString(StandardCharsets.UTF_8), 200, r.getStatus());
        JsonNode j = json(r);
        assertEquals("OK", j.path("state").asText());
        assertEquals("USED", j.path("basis").path("notice").asText());
        assertEquals(55, j.path("basis").path("notice_file").path("attach_id").asInt());
        assertEquals("NOTICE", j.path("basis").path("notice_file").path("kind").asText());

        InOrder o = inOrder(boardAudit, audit, client);
        o.verify(boardAudit).record(any(), eq(SEND), eq("OK"), any(), any());
        o.verify(audit).record(eq(BID), eq(NOTICE), eq("OK"), eq(PrepService.IN_PROGRESS), eq("T6"), eq(ATTACH), any(), any());
        o.verify(client).draft(any());
        o.verify(audit).record(eq(BID), eq(ACT), eq("OK"), eq(PrepService.IN_PROGRESS), eq("T6"), any(), any());
        verifyNoticeAudit(1);
    }

    @Test
    public void 공고_파일_감사가_실패하면_500이고_LLM을_부르지_않으며_자리를_돌려준다() throws Exception {
        doThrow(new IllegalStateException("db-secret")).when(audit).record(eq(BID), eq(NOTICE), any(), any(), any(), any(), any(), any());
        MockHttpServletResponse r = draft();
        assertEquals(500, r.getStatus());
        assertFalse(r.getContentAsString(StandardCharsets.UTF_8).contains("db-secret"));
        verify(client, never()).draft(any());
        verifyAct("ERROR");

        // 자리를 돌려줬는지 — 쿨다운 0 이라 바로 다시 요청이 들어가고 BUSY 가 아니다
        org.mockito.Mockito.reset(audit);
        assertEquals("OK", json(draft()).path("state").asText());
        verify(client, times(1)).draft(any());
    }

    @Test
    public void 읽은_파일이_없으면_공고_감사_줄이_없고_LLM은_공고_없이_부른다() throws Exception {
        build(0, 0, statusSource(NoticeBasis.NO_FILE));
        MockHttpServletResponse r = draft();
        assertEquals(200, r.getStatus());
        JsonNode j = json(r);
        assertEquals("OK", j.path("state").asText());
        assertEquals("NO_FILE", j.path("basis").path("notice").asText());
        assertTrue(j.path("basis").path("notice_file").isNull());
        verifyNoticeAudit(0);
        verify(client, times(1)).draft(any());
    }

    @Test
    public void 요약서_배점만_실리면_파일을_보내지_않았으므로_공고_감사_줄이_없다() throws Exception {
        basis.scoring.add("[평가 배점] 평가항목 | 배점");
        build(0, 0, statusSource(NoticeBasis.NO_FILE));
        MockHttpServletResponse r = draft();
        assertEquals(200, r.getStatus());
        assertEquals("SUMMARY", json(r).path("basis").path("notice_scoring").asText());
        verifyNoticeAudit(0);
        verify(client, times(1)).draft(any());
    }

    @Test
    public void 같은_사번_즉시_재요청은_COOLDOWN이고_두번째_몫의_공고_감사는_없다() throws Exception {
        build(60, 0, okSource(Arrays.asList("[개요] 약정기간은 삼 년")));
        assertEquals("OK", json(draft()).path("state").asText());
        MockHttpServletResponse r = draft();
        assertEquals("COOLDOWN", json(r).path("reason").asText());
        verifyNoticeAudit(1);
        verify(client, times(1)).draft(any());
    }

    @Test
    public void 확정_이사회_자료_감사가_실패하면_공고_감사_줄도_남기지_않는다() throws Exception {
        doThrow(new IllegalStateException("db-secret")).when(boardAudit).record(any(), eq(SEND), any(), any(), any());
        assertEquals(500, draft().getStatus());
        verifyNoticeAudit(0);
        verify(client, never()).draft(any());
    }

    @Test
    public void 공고_소스가_예외를_던져도_초안은_공고_없이_만든다() throws Exception {
        build(0, 0, (me, p, skip) -> {
            throw new IllegalStateException("boom-secret");
        });
        MockHttpServletResponse r = draft();
        assertEquals(200, r.getStatus());
        assertFalse(r.getContentAsString(StandardCharsets.UTF_8).contains("boom-secret"));
        JsonNode j = json(r);
        assertEquals("OK", j.path("state").asText());
        assertEquals("ERROR", j.path("basis").path("notice").asText());
        verifyNoticeAudit(0);
    }

    // ── 창 크기 ───────────────────────────────────────────────

    private static List<String> manyNoticeLines() {
        List<String> lines = new ArrayList<String>();
        String pad = "가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차";   // 50자
        for (int i = 0; i < 27; i++) lines.add("[개요] 가상 공고 줄 " + i + " " + pad + pad);
        return lines;
    }

    private void bigOverview(int n, int chars) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < chars / 10; i++) s.append("가나다라마바사아자차");
        for (int i = 0; i < n; i++) basis.overview.add(i + s.toString());
    }

    @Test
    public void 창을_넘으면_공고_줄을_덜어_내고_표시하되_감사는_남긴다() throws Exception {
        basis.boardId = null;                       // 이사회 자료 없이
        bigOverview(5, 200);
        basis.effect.clear();
        build(0, 0, okSource(manyNoticeLines()));   // num-ctx 미설정 = 4,096 으로 본다(상한 4,261자)
        JsonNode j = json(draft());
        assertEquals("OK", j.path("state").asText());
        assertEquals("USED", j.path("basis").path("notice").asText());
        assertTrue(j.path("basis").path("notice_trimmed").asBoolean());
        verifyNoticeAudit(1);
    }

    @Test
    public void 창이_넓으면_공고_줄을_덜어_내지_않는다() throws Exception {
        basis.boardId = null;
        bigOverview(5, 200);
        basis.effect.clear();
        build(0, 8192, okSource(manyNoticeLines()));
        JsonNode j = json(draft());
        assertEquals("USED", j.path("basis").path("notice").asText());
        assertFalse(j.path("basis").path("notice_trimmed").asBoolean(true));
    }

    @Test
    public void 공고를_다_덜어_내도_창을_넘으면_TOO_LONG이고_LLM_이사회_공고_감사가_없다() throws Exception {
        bigOverview(5, 300);
        for (int i = 0; i < 5; i++) {
            basis.competition.add(i + "가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차"
                    + "가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차"
                    + "가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차"
                    + "가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차");
            basis.effect.add(i + "가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차"
                    + "가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차"
                    + "가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차"
                    + "가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차가나다라마바사아자차");
        }
        build(0, 0, okSource(manyNoticeLines()));
        MockHttpServletResponse r = draft();
        assertEquals(200, r.getStatus());
        JsonNode j = json(r);
        assertEquals("EMPTY", j.path("state").asText());
        assertEquals("TOO_LONG", j.path("reason").asText());
        verify(client, never()).draft(any());
        verify(boardAudit, never()).record(any(), any(), any(), any(), any());
        verifyNoticeAudit(0);
        verifyAct("BLOCKED");
    }
}
