package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.service.EventRemindService;
import com.kbstar.kgi.ggreport.web.service.NoticeDueService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;

/**
 * NEXT 120 ⑥ — 내 담당 건 중 예상 공고일이 지난 것(시작화면 한 줄). 받는 값 없음(자기 것만). 응답을 만든 뒤 팀장 쪽지 훑기를 한 번 돌릴 수 있다.
 * 영업팀·영업팀장·영업부장만(그 밖 403 DENIED). ⚠️ 사번은 X-Emp-No 자기신고 위의 업무 규칙이다. 응답은 사람마다 다르므로 no-store.
 */
@RestController
public class NoticeDueController {

    private static final Logger LOG = LoggerFactory.getLogger(NoticeDueController.class);

    private final com.kbstar.kgi.ggreport.web.service.NoticeDigestService digest;
    private final NoticeDueService due;
    private final EventRemindService eventRemind;   // NEXT 151 ② — 영업이 매일 여는 시작화면에서 행사 미기입 쪽지도 훑는다
    private final MenuGuard guard;

    public NoticeDueController(NoticeDueService due, EventRemindService eventRemind, MenuGuard guard, com.kbstar.kgi.ggreport.web.service.NoticeDigestService digest) {
        this.digest = digest;
        this.due = due;
        this.eventRemind = eventRemind;
        this.guard = guard;
    }

    @GetMapping("/me/notice-due")
    public ResponseEntity<Map<String, Object>> mine(HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        Map<String, Object> out;
        try {
            out = due.mine(me);
        } catch (ApiException e) {
            if (e.getStatus() == 403) {
                throw guard.denied(req, e);
            }
            throw e;
        }
        try { digest.sweepIfDue(); }
        catch (RuntimeException e) { LOG.warn("notice-digest sweep fail {}", e.getClass().getSimpleName()); }
        Integer swept = null;   // 훑기를 돌린 요청에만 값이 생긴다(C7 — 호출자가 보낸 것처럼 읽히지 않게 이름도 sweep_sent)
        try {
            if (due.sweepGate()) {
                swept = due.sweepNow();
            }
        } catch (RuntimeException e) {   // 쪽지 실패가 화면을 막지 않는다 — 내용은 로그에 남기지 않는다
            LOG.warn("notice-due sweep fail {}", e.getClass().getSimpleName());
        }
        Integer evSwept = null;
        try {
            if (eventRemind.sweepGate()) {
                evSwept = eventRemind.sweepNow();
            }
        } catch (RuntimeException e) {
            LOG.warn("event-remind sweep fail {}", e.getClass().getSimpleName());
        }
        req.setAttribute(AccessLogInterceptor.DETAIL, "notice_due n=" + ((List<?>) out.get("items")).size()
                + (swept == null ? "" : " sweep_sent=" + swept) + (evSwept == null ? "" : " ev_sweep_sent=" + evSwept) + " code=NOTICE_DUE");
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(out);
    }
}
