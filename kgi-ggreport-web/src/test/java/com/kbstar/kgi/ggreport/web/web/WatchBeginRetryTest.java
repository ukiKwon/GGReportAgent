package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.service.ApprovalRequestService;
import com.kbstar.kgi.ggreport.web.service.BoardMaterialAudit;
import com.kbstar.kgi.ggreport.web.service.PrepAttachService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepNobidService;
import com.kbstar.kgi.ggreport.web.service.PrepScriptService;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import org.junit.Before;
import org.junit.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 140 C3'-2 qa P3 Q5 — POST /preps/watch/begin 에서 잠금 경합 패자(PessimisticLockingFailureException)가 나면
 * 409 {code:RETRY} + X-Error-Ref 머리글이고, 본문에 예외 문구가 없고, 실패 감사(WATCH_CONFIRM ERROR)와 접근 이력(prep watch begin 409 RETRY)이 남는다.
 *
 * <p>정본은 {@code @SpyBean PrepService.beginFromWatch} 였지만 {@code @SpyBean} 은 AppTest 의 단일 컨텍스트 규칙을 깬다(AppTest 주석) —
 * PrepAuditIsolationTest 처럼 스프링 컨텍스트 없이 컨트롤러를 Mockito 협력 객체로 세우고, 전역 처리기(ApiExceptionHandler)를 standalone MockMvc 에 붙인다.
 * DB 에는 닿지 않는다(감사 행 자체는 PrepAudit 목으로 확인).
 */
public class WatchBeginRetryTest {

    private static final String EMP = "3918264";
    private static final String SECRET = "lock wait timeout secret-xyz";   // 예외 원문 — 본문에 새면 안 된다

    private PrepService prep;
    private PrepAudit audit;
    private MockMvc mvc;
    private final ObjectMapper om = new ObjectMapper();

    @Before
    public void 준비() {
        prep = mock(PrepService.class);
        audit = mock(PrepAudit.class);
        MenuGuard guard = mock(MenuGuard.class);
        PrepController ctl = new PrepController(prep, mock(PrepAttachService.class), mock(ApprovalRequestService.class), audit, guard,
                mock(PrepNobidService.class), mock(PrepScriptService.class), mock(BoardMaterialAudit.class),
                mock(com.kbstar.kgi.ggreport.web.service.PrepSubmitDocService.class),
                mock(com.kbstar.kgi.ggreport.web.service.PrepSubmitImportService.class));
        SysUser me = new SysUser();
        me.setEmpNo(EMP);
        me.setStatus("ACTIVE");
        when(guard.requireActiveUser(any(HttpServletRequest.class))).thenReturn(me);
        mvc = MockMvcBuilders.standaloneSetup(ctl).setControllerAdvice(new ApiExceptionHandler(false)).build();
    }

    private MvcResult beginWith(RuntimeException toThrow) throws Exception {
        when(prep.beginFromWatch(any(), any(), any(), any())).thenThrow(toThrow);
        return mvc.perform(post("/preps/watch/begin").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}")
                .header(Actor.HEADER, EMP).header("X-Screen-Id", "bid_board").header("X-Button-Id", "watch_prep")).andReturn();
    }

    private void expectRetry(MvcResult r) throws Exception {
        String body = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(body, 409, r.getResponse().getStatus());
        JsonNode d = om.readTree(body).path("detail");
        assertEquals("RETRY", d.path("code").asText());
        assertFalse(d.path("message").asText().isEmpty());
        String ref = r.getResponse().getHeader("X-Error-Ref");
        assertNotNull("상관 ID 머리글", ref);
        assertEquals(8, ref.length());
        assertFalse("예외 원문이 본문에 없다: " + body, body.contains("secret-xyz") || body.contains("lock wait") || body.contains("ORA-"));
        assertEquals("접근 이력 DETAIL — 기관 id·원문 없음", "prep watch begin 409 RETRY", r.getRequest().getAttribute(AccessLogInterceptor.DETAIL));
        verify(audit).record(eq("NONE"), eq("WATCH_CONFIRM"), eq("ERROR"), eq("NONE"), isNull(), isNull(), any(), any());
    }

    @Test
    public void Q5_CannotAcquireLockException은_409_RETRY_X_Error_Ref_본문에_원문_없음_실패_감사_ERROR() throws Exception {
        expectRetry(beginWith(new CannotAcquireLockException(SECRET)));
    }

    @Test
    public void Q5b_교착_패자_DeadlockLoserDataAccessException도_같다() throws Exception {
        expectRetry(beginWith(new DeadlockLoserDataAccessException(SECRET, new java.sql.SQLException("ORA-00060"))));
    }
}
