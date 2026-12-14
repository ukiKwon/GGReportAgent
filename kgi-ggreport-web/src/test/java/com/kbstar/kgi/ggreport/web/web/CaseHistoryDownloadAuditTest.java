package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.service.CaseHistoryService;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * NEXT 184 C3 — [제안서 작업] 내려받기의 OK 감사는 파일을 연 뒤에만 남는다(Spring 없는 단위 시험).
 * 파일이 없으면 OK 0줄·HIDDEN 1줄(404), 감사 기록이 실패하면 응답 500(예외)·본문 없음·ERROR 실패 줄 1회.
 */
public class CaseHistoryDownloadAuditTest {

    private static final String ACT = CaseHistoryService.ACT_WORK_DOWNLOAD;

    private CaseHistoryService history;
    private PrepService prep;
    private PrepAudit audit;
    private MenuGuard guard;
    private CaseHistoryController controller;
    private MockHttpServletRequest req;

    @Before
    public void 준비() {
        history = mock(CaseHistoryService.class);
        prep = mock(PrepService.class);
        audit = mock(PrepAudit.class);
        guard = mock(MenuGuard.class);
        controller = new CaseHistoryController(history, prep, audit, guard);
        SysUser me = new SysUser();
        me.setEmpNo("3918264");
        when(guard.requireActiveUser(any())).thenReturn(me);
        req = new MockHttpServletRequest();
        req.addHeader("X-Emp-No", "3918264");
    }

    @Test
    public void 파일이_없으면_OK_감사는_없고_HIDDEN_한_줄과_404다() throws Exception {
        when(history.download(any(), eq("B-1"), eq("a.pptx"), any(), any()))
                .thenReturn(new CaseHistoryService.Fetch(Paths.get("target", "no-such-184", "a.pptx"), "CANCELLED"));
        try {
            controller.download("B-1", "a.pptx", req);
            fail("404 가 나야 한다");
        } catch (ApiException e) {
            assertEquals(404, e.getStatus());
        }
        verify(audit, never()).record(eq("B-1"), eq(ACT), eq("OK"), any(), any(), any(), any());
        verify(audit, times(1)).record(eq("B-1"), eq(ACT), eq("HIDDEN"), eq("CANCELLED"), isNull(), any(), any());
    }

    @Test
    public void 파일을_열면_OK_한_줄이_남고_본문이_나간다() throws Exception {
        Path f = Files.createTempFile("case-history-184", ".pptx");
        try {
            Files.write(f, "pf".getBytes(StandardCharsets.UTF_8));
            when(history.download(any(), eq("B-1"), eq("a.pptx"), any(), any())).thenReturn(new CaseHistoryService.Fetch(f, "CANCELLED"));
            assertNotNull(controller.download("B-1", "a.pptx", req).getBody());
            verify(audit, times(1)).record(eq("B-1"), eq(ACT), eq("OK"), eq("CANCELLED"), isNull(), any(), any());
        } finally {
            Files.deleteIfExists(f);
        }
    }

    @Test
    public void OK_감사_기록이_실패하면_예외_본문_없음_ERROR_줄_한_번이다() throws Exception {
        Path f = Files.createTempFile("case-history-184", ".pptx");
        try {
            Files.write(f, "pf".getBytes(StandardCharsets.UTF_8));
            when(history.download(any(), eq("B-1"), eq("a.pptx"), any(), any())).thenReturn(new CaseHistoryService.Fetch(f, "CANCELLED"));
            doThrow(new IllegalStateException("가상 DB 오류")).when(audit).record(eq("B-1"), eq(ACT), eq("OK"), any(), any(), any(), any());
            try {
                controller.download("B-1", "a.pptx", req);
                fail("감사 실패는 500(예외)이어야 하고 파일은 나가지 않는다");
            } catch (IllegalStateException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("가상"));   // 서비스 예외가 그대로 올라가 500 으로 처리된다(본문 없음)
            }
            verify(audit, times(1)).record(eq("B-1"), eq(ACT), eq("ERROR"), eq("CANCELLED"), isNull(), any(), any());
        } finally {
            Files.deleteIfExists(f);
        }
    }

    @Test
    public void 서비스가_ApiException_이_아닌_예외를_던져도_ERROR_줄이_남는다() throws Exception {
        when(history.download(any(), eq("B-1"), eq("a.pptx"), any(), any())).thenThrow(new IllegalStateException("가상"));
        try {
            controller.download("B-1", "a.pptx", req);
            fail();
        } catch (IllegalStateException expected) {
            // 500
        }
        verify(audit, times(1)).record(eq("B-1"), eq(ACT), eq("ERROR"), any(), isNull(), any(), any());
        verify(audit, never()).record(eq("B-1"), eq(ACT), eq("OK"), any(), any(), any(), any());
    }

    /** [상세 확인](HIST_WORK_DETAIL) — 서비스가 예상 밖 예외를 던지면 ERROR 줄 1회(컨트롤러가 남기고, OK 줄은 없다). security R7. */
    @Test
    public void 상세_확인이_예상_밖_예외로_실패하면_ERROR_한_줄이_남고_예외가_올라간다() {
        String act = CaseHistoryService.ACT_WORK_DETAIL;
        when(history.workCaseDetail(any(), eq("B-1"), any(), any())).thenThrow(new IllegalStateException("가상"));
        try {
            controller.detail("B-1", req);
            fail();
        } catch (IllegalStateException expected) {
            // 500
        }
        verify(audit, times(1)).record(eq("B-1"), eq(act), eq("ERROR"), any(), isNull(), any(), any());
        verify(audit, never()).record(eq("B-1"), eq(act), eq("OK"), any(), any(), any(), any());
    }
}
