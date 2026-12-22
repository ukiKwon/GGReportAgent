package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.config.AccessLogInterceptor;
import com.kbstar.kgi.ggreport.web.config.ArchiveSettings;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.ArchiveSearchIn;
import com.kbstar.kgi.ggreport.web.service.ArchiveRecorder;
import com.kbstar.kgi.ggreport.web.service.ArchiveSearchService;
import com.kbstar.kgi.ggreport.web.support.ArchiveUiIds;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 기관 아카이브 검색(121) — 담당자 메모·이사회 회의록을 권한 안에서 찾아 출처와 함께 답한다.
 * 메뉴 키는 {@code chat} 를 그대로 쓴다(골든 04·05·{@code Menus} 무변경 — 화면 이름만 '기관 아카이브 검색').
 *
 * <p>관문 순서: 기능이 꺼져 있으면 모든 경로 404(기록 없음) → 호출자 확인({@link MenuGuard#requireUser}: 401/403 은 ACCESS_LOG DENIED)
 * → (설정 시) 앞단 인증 필수({@code VERIFIED_REQUIRED} 403) → 서비스. 기록 단위의 권한 밖은 모두 404 로 존재를 숨긴다.
 * 접근 이력(ACCESS_LOG) 상세에는 고정 문구뿐 — 질문 글·본문·사번 없음. 모든 응답에 {@code Cache-Control: no-store}.
 * ⚠️ X-Emp-No·X-Screen-Id·X-Button-Id 는 자기신고다 — 사칭·위조 방지가 아니다.
 */
@RestController
@RequestMapping("/archive")
public class ArchiveController {

    static final String MENU = "chat";

    private final MenuGuard guard;
    private final ArchiveSearchService service;
    private final ArchiveRecorder recorder;
    private final ArchiveSettings settings;

    private final ObjectMapper om;

    public ArchiveController(MenuGuard guard, ArchiveSearchService service, ArchiveRecorder recorder, ArchiveSettings settings,
                             ObjectMapper om) {
        this.guard = guard;
        this.service = service;
        this.recorder = recorder;
        this.settings = settings;
        this.om = om;
    }

    /**
     * 본문은 글로 받아 관문(기능 스위치·호출자·인증)과 간격 제한을 지난 <b>뒤</b>에 읽는다 — 깨진 JSON 도 일반 입력 오류처럼
     * 간격 제한·INVALID 감사를 받는다(Spring 이 컨트롤러 앞에서 400 을 내면 둘 다 건너뛴다). 깨진 JSON·잘못된 모양은 본문이 없는 것과 같이 400 BAD_QUESTION.
     */
    @PostMapping("/search")
    public Map<String, Object> search(HttpServletRequest req, HttpServletResponse res,
                                      @RequestBody(required = false) String raw) {
        Call c = open(req, res, "SEARCH");
        ArchiveSearchIn in = null;
        if (raw != null && raw.length() <= 20000) {
            try {
                in = om.readValue(raw, ArchiveSearchIn.class);
            } catch (Exception e) {
                in = null;   // 읽을 수 없음 — 서비스가 BAD_QUESTION 으로 거절하고 INVALID 로 남긴다
            }
        }
        return service.search(c.me, c.actor, c.ui, in);
    }

    @GetMapping("/presets")
    public Map<String, Object> presets(HttpServletRequest req, HttpServletResponse res) {
        Call c = open(req, res, "PRESETS");
        return service.presets(c.me, c.actor, c.ui);
    }

    @GetMapping("/records/{id}")
    public Map<String, Object> record(@PathVariable("id") String id,
                                      @RequestParam(name = "query_id", required = false) String queryId,
                                      HttpServletRequest req, HttpServletResponse res) {
        Call c = open(req, res, "RECORD_OPEN");
        return service.record(c.me, c.actor, c.ui, id, queryId);
    }

    @GetMapping("/queries")
    public Map<String, Object> queries(HttpServletRequest req, HttpServletResponse res) {
        Call c = open(req, res, "HISTORY_LIST");
        return service.queries(c.me, c.actor, c.ui);
    }

    @GetMapping("/queries/{queryId}")
    public Map<String, Object> query(@PathVariable("queryId") String queryId, HttpServletRequest req, HttpServletResponse res) {
        Call c = open(req, res, "HISTORY_OPEN");
        return service.query(c.me, c.actor, c.ui, queryId);
    }

    /**
     * 내 질문 기록에서 지우기(소프트) — 질문·인용·감사 행은 남기고 ARCHIVE_ACT 'HIDE' 한 줄만 더한다. 없음·남의 것·형식 오류는 같은 404.
     * 주의: '내 것' 판정은 자기신고 사번 기준이다 — 사칭 방지가 아니다.
     */
    @PostMapping("/queries/{queryId}/hide")
    public Map<String, Object> hide(@PathVariable("queryId") String queryId, HttpServletRequest req, HttpServletResponse res) {
        Call c = open(req, res, "HIDE");
        return service.hide(c.me, c.actor, c.ui, queryId);
    }

    /** 발췌 먼저·AI 문장 나중 — 내 질의의 AI 문장 상태(PENDING·DONE·FAILED). 없음·남의 것·만료는 같은 404. ARCHIVE_ACT 에는 남기지 않는다(폴링 소음). */
    @GetMapping("/answers/{queryId}/ai")
    public Map<String, Object> aiAnswer(@PathVariable("queryId") String queryId, HttpServletRequest req, HttpServletResponse res) {
        Call c = open(req, res, "AI_POLL");
        Map<String, Object> out = service.aiResult(c.me, c.actor, c.ui, queryId);
        if ("PENDING".equals(out.get("status"))) {
            req.setAttribute(AccessLogInterceptor.SKIP, Boolean.TRUE);   // 진행 중 폴링은 접근 이력 소음 — 결과(DONE·FAILED)와 404 는 남긴다
        }
        return out;
    }

    private static final class Call {
        final SysUser me;
        final Actor actor;
        final BoardUiIds.Ui ui;

        Call(SysUser me, Actor actor, BoardUiIds.Ui ui) {
            this.me = me;
            this.actor = actor;
            this.ui = ui;
        }
    }

    private Call open(HttpServletRequest req, HttpServletResponse res, String code) {
        if (!settings.isEnabled()) {
            throw new ApiException(404, "찾을 수 없습니다.");
        }
        res.setHeader("Cache-Control", "no-store");
        req.setAttribute(AccessLogInterceptor.DETAIL, "archive code=" + code);
        SysUser me = guard.requireUser(req, MENU);   // 401 / 403(chat 꺼짐) → ACCESS_LOG DENIED
        Actor actor = Actor.of(req);
        BoardUiIds.Ui ui = ArchiveUiIds.of(req);
        if (settings.isRequireVerified() && !actor.isVerified()) {
            recorder.act(null, null, null, code, "DENIED", actor, ui);
            guard.denied(req, new ApiException(403, "archive: verified identity required"));
            Map<String, Object> d = new LinkedHashMap<String, Object>();
            d.put("code", "VERIFIED_REQUIRED");
            d.put("message", "앞단 인증이 필요한 기능입니다.");
            throw ApiException.withDetail(403, d);
        }
        return new Call(me, actor, ui);
    }
}
