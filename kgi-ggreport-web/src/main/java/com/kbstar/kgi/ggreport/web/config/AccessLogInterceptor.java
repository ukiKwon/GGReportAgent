package com.kbstar.kgi.ggreport.web.config;

import com.kbstar.kgi.ggreport.web.service.AccessLogService;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.AdminGuard;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * 모든 API 요청을 접근 이력({@code API})으로 남긴다 — <b>누가(자기신고/검증), 언제, 무엇을, 결과 코드</b>.
 *
 * <p><b>남기지 않는 것</b>: 요청·응답 본문, 쿼리스트링(값에 개인정보가 섞일 수 있다), 정적 파일
 * (경로 마지막 조각에 점이 있으면 정적으로 본다), 2초 폴링인 {@code GET …/status}(로그를 삼킨다),
 * {@code /auth/**}(컨트롤러가 이벤트 유형을 정해 직접 남긴다), 이미 {@code DENIED} 로 남긴 요청, 결과가 아직 없는 AI 폴링(컨트롤러가 {@link #SKIP} 표시).
 *
 * <p>⚠️ 응답이 끝난 뒤({@code afterCompletion})에 쓰므로 업무 응답 시간에 영향이 작고, 기록 실패는
 * {@link AccessLogService#record} 안에서 삼킨다 — 로그 때문에 업무가 멈추지 않는다.
 */
@Component
public class AccessLogInterceptor implements HandlerInterceptor {

    private static final String START = "ggreport.access.start";
    /** 컨트롤러가 남길 요약(결과 code·건수·크기만 — 본문·파일명·값 금지). 문자열만 받는다. */
    public static final String DETAIL = "ggreport.access.detail";
    /** 컨트롤러가 이 요청을 접근 이력에서 빼라고 표시(값 무관). 결과가 정해지지 않은 AI 폴링(PENDING)만 쓴다 — DONE·FAILED·404·401·403 은 남는다. */
    public static final String SKIP = "ggreport.access.skip";

    private final AccessLogService accessLog;

    public AccessLogInterceptor(AccessLogService accessLog) {
        this.accessLog = accessLog;
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        req.setAttribute(START, System.nanoTime());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
        // 컨텍스트 경로(/ggreport)·;jsessionid 를 뗀 경로로 판정하고 그 값을 기록한다 — 컨텍스트가 없으면 이전과 같다.
        String path = StaticCacheFilter.stripContext(req.getRequestURI(), req.getContextPath());
        if (skip(req.getMethod(), path) || req.getAttribute(AdminGuard.DENIED_LOGGED) != null || req.getAttribute(SKIP) != null) {
            return;
        }
        Object start = req.getAttribute(START);
        Integer ms = start == null ? null : (int) ((System.nanoTime() - (Long) start) / 1_000_000L);
        Object detail = req.getAttribute(DETAIL);
        accessLog.record(Actor.of(req), "API", req.getMethod(), path, res.getStatus(),
                req.getRemoteAddr(), req.getHeader("User-Agent"), ms,
                detail instanceof String ? (String) detail : null);
    }

    static boolean skip(String method, String path) {
        if (path == null || path.startsWith("/auth/")) {
            return true;
        }
        String last = path.substring(path.lastIndexOf('/') + 1);
        if (last.indexOf('.') >= 0 && StaticCacheFilter.isStaticPath(path)) {
            return true;                                   // 정적 파일 — 점이 있어도 API 다운로드(/tasks/1/files/a.xlsx)는 기록한다(NEXT 70 F7)
        }
        return "GET".equals(method) && path.endsWith("/status");   // 폴링
    }
}
