package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.service.TodayPinService;
import com.kbstar.kgi.ggreport.web.service.TodayTaskService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * PUT·DELETE /me/today-pins/{bidCaseId} — 시작화면 '오늘 할 일' 별 켜기·끄기(사용자 12-14). 본인 별만(받는 사번 없음, 남의 별을 읽는 끝점 없음).
 * 오류는 400(건 번호 형식·고정 문구) / 401·403(MenuGuard, DENIED) / 404(내 오늘 할 일에 안 보이는 건 — 존재 여부 비노출) / 409(상한) — 입력값을 되돌려 보내지 않는다.
 * 감사(BID_PREP_ACT)는 쓰지 않는다(개인 표시 설정). 접근 이력 DETAIL 에는 켜기/끄기·개수만(건 번호·사번 없음 — 단 ACCESS_LOG 의 경로에는 다른 건 단위 API 처럼 건 번호가 남는다).
 * ⚠️ @Transactional 을 붙이지 말 것(TodayPinService 머리말). ⚠️ X-Emp-No 는 자기신고다.
 */
@RestController
public class TodayPinController {

    private static final Pattern BID = Pattern.compile("[A-Za-z0-9._-]{1,64}");   // 기존 caseKey 와 같다

    private final TodayPinService pins;
    private final TodayTaskService today;
    private final MenuGuard guard;

    public TodayPinController(TodayPinService pins, TodayTaskService today, MenuGuard guard) {
        this.pins = pins;
        this.today = today;
        this.guard = guard;
    }

    @PutMapping("/me/today-pins/{bidCaseId}")
    public ResponseEntity<Map<String, Object>> on(@PathVariable("bidCaseId") String bidCaseId, HttpServletRequest req) {
        return handle(bidCaseId, req, true);
    }

    @DeleteMapping("/me/today-pins/{bidCaseId}")
    public ResponseEntity<Map<String, Object>> off(@PathVariable("bidCaseId") String bidCaseId, HttpServletRequest req) {
        return handle(bidCaseId, req, false);
    }

    private ResponseEntity<Map<String, Object>> handle(String bidCaseId, HttpServletRequest req, boolean on) {
        SysUser me = guard.requireActiveUser(req);   // 401/403 은 MenuGuard 가 접근 이력(DENIED)에 남긴다
        if (bidCaseId == null || !BID.matcher(bidCaseId).matches()) { throw new ApiException(400, "잘못된 요청입니다."); }
        Set<String> visible = today.visibleCaseIds(me);
        List<String> ids = on ? pins.pin(me.getEmpNo(), bidCaseId, visible) : pins.unpin(me.getEmpNo(), bidCaseId, visible);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("bid_case_id", bidCaseId);
        body.put("pinned", ids.contains(bidCaseId));
        body.put("pin_n", ids.size());
        body.put("pin_max", TodayPinService.MAX);
        body.put("pin_ids", ids);
        req.setAttribute(AccessLogInterceptor.DETAIL, "today-pin " + (on ? "on" : "off") + " n=" + ids.size());
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(body);
    }
}
