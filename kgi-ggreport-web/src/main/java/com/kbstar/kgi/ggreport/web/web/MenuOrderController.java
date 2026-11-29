package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.service.MenuOrderService;
import com.kbstar.kgi.ggreport.web.support.AdminUiIds;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 사이드바 메뉴 순서(전사 공통).
 *
 * <ul>
 *   <li>{@code GET /menu-order} — 누구나(내보내는 id·등급은 전 직원에게 내려가는 nav.js 에 이미 있다). 사번·시각은 싣지 않는다.</li>
 *   <li>{@code PUT /menu-order/{group_id}} — 관리자만. 본문 {@code {"item_ids":[…],"rev":n}}.</li>
 *   <li>{@code DELETE /menu-order/{group_id}?rev=n} — 관리자만. 코드 기본 순서로 복원.</li>
 * </ul>
 *
 * <p>⚠️ 관리자 확인({@link AdminGuard})을 <b>경로 변수·본문 검증보다 먼저</b> 한다(security C1) — 그래서 본문은 {@code String} 으로 받아
 * 가드 뒤에 직접 해석한다(byte[] 로 받는다)(깨진 JSON 이 가드 전에 400 으로 나가지 않게). 사번은 헤더 자기신고라 위조할 수 있다 —
 * 바뀌는 것은 화면 배치뿐이고 권한은 그대로다. 오류 메시지에 입력 원문(id·group_id·rev)을 싣지 않는다(C5).
 * 요청 본문은 {@code BoardWriteLimitFilter} 가 16KB 로 막는다(C2).
 */
@RestController
public class MenuOrderController {

    private static final Pattern REV = Pattern.compile("\\d{1,9}");

    private final MenuOrderService service;
    private final AdminGuard adminGuard;
    private final ObjectMapper mapper = new ObjectMapper();

    public MenuOrderController(MenuOrderService service, AdminGuard adminGuard) {
        this.service = service;
        this.adminGuard = adminGuard;
    }

    @GetMapping("/menu-order")
    public Map<String, Object> list() {
        return service.list();
    }

    @PutMapping("/menu-order/{group_id}")
    public Map<String, Object> put(@PathVariable("group_id") String groupId,
                                   @RequestBody(required = false) byte[] body, HttpServletRequest req) {
        Actor actor = adminGuard.require(req);   // 먼저 — 관리자가 아니면 카탈로그 구조를 400 으로 떠볼 수 없다
        JsonNode root = parse(body);
        JsonNode idsNode = root.get("item_ids");
        if (idsNode == null || !idsNode.isArray()) {
            throw ApiException.badRequest("항목 순서 목록이 필요합니다.");
        }
        List<String> ids = new ArrayList<String>();
        for (JsonNode n : idsNode) {
            ids.add(n.isTextual() ? n.asText() : null);   // 문자열이 아니면 서비스가 '없는 항목'으로 400
        }
        JsonNode revNode = root.get("rev");
        Integer rev = revNode != null && revNode.isIntegralNumber() && revNode.canConvertToInt() ? revNode.asInt() : null;
        return service.put(groupId, ids, rev, actor, AdminUiIds.of(req));
    }

    @DeleteMapping("/menu-order/{group_id}")
    public Map<String, Object> reset(@PathVariable("group_id") String groupId,
                                     @RequestParam(name = "rev", required = false) String rev, HttpServletRequest req) {
        Actor actor = adminGuard.require(req);
        Integer r = rev != null && REV.matcher(rev).matches() ? Integer.valueOf(rev) : null;
        return service.reset(groupId, r, actor, AdminUiIds.of(req));
    }

    private JsonNode parse(byte[] body) {   // 바이트로 받는다 — 문자 집합 추정 없이 Jackson 이 UTF-8 로 읽는다
        try {
            JsonNode n = body == null || body.length == 0 ? null : mapper.readTree(body);
            if (n != null && n.isObject()) {
                return n;
            }
        } catch (java.io.IOException e) {
            // 아래에서 고정 문구로 400
        }
        throw ApiException.badRequest("요청 형식이 올바르지 않습니다.");
    }
}
