package com.kbstar.kgi.ggreport.web.support;

import com.kbstar.kgi.ggreport.web.dto.MenuDefinition;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 역할별 메뉴 <b>정의와 기본값</b>. Python {@code server/menus.py} 의 이관본이다.
 * 저장된 값은 {@code ROLE_MENUS} 테이블에 있고 여기 값을 덮어쓴다.
 *
 * <p>기본값을 코드에 두는 이유: 빈 운영 DB 에서도 화면이 정상이어야 하고, 나중에
 * 메뉴를 하나 추가했을 때 <b>아무도 그걸 못 보는 상태</b>가 되면 안 된다
 * (DB 에 행이 없다는 것은 '꺼짐'이 아니라 '아직 정하지 않음'이다).
 *
 * <p>⚠️ <b>권한은 화면 노출 제어이지 보안 경계가 아니다.</b> 프로필은 자기신고
 * (localStorage)이고 API 는 그대로 열려 있다. 실제 차단은 폐쇄망 + 앞단 인증이
 * 맡는다. 메뉴를 껐다고 그 데이터가 보호되는 것은 아니다.
 */
public final class Menus {

    private Menus() {
    }

    /** 관리 화면 자신. 이걸 모든 역할에서 끄면 되돌릴 수 없어 저장을 거부한다. */
    public static final String ADMIN_MENU = "admin";

    /**
     * {@code key} 는 탭 버튼 id 의 꼬리({@code tab-btn-<key>})와 같다 — 화면이 그대로
     * 조립한다. {@code serverOnly} 면 {@code file://} 에서는 켜져 있어도 숨는다(API 가
     * 없으므로).
     */
    public static final List<MenuDefinition> MENUS = Collections.unmodifiableList(Arrays.asList(
            new MenuDefinition("map", "기관·입찰 현황", false),
            new MenuDefinition("regions", "전국 지역별", false),
            new MenuDefinition("workflow", "제안서 진행 현황", true),
            new MenuDefinition("chat", "AI 대화", true),
            new MenuDefinition("knowledge", "지식 검색", true),
            new MenuDefinition("tasks", "작업함", true),
            new MenuDefinition("approvals", "결재함", true),
            new MenuDefinition(ADMIN_MENU, "시스템 관리", true)));

    public static final List<String> MENU_KEYS = menuKeys();

    /**
     * 접근 이력 화면 이름 허용 목록(전체 이름, NEXT 70 F-2). 메뉴 키 8개 + 시스템 관리 보기 4개 + 하위 화면.
     * 프런트 nav.screenName 이 보내는 값과 맞춘다 — 새 화면 이름을 쓰면 여기도 더한다.
     */
    public static final List<String> SCREENS = screens();

    private static List<String> screens() {
        List<String> out = new ArrayList<>(MENU_KEYS);
        out.addAll(Arrays.asList(ADMIN_MENU + ":users", ADMIN_MENU + ":perms", ADMIN_MENU + ":menus", ADMIN_MENU + ":audit",
                ADMIN_MENU + ":collect",   // 사업계획 수집 요청 처리 화면(045)
                "tasks:board", "tasks:board_review", "tasks:prep", "tasks:team"));
        return Collections.unmodifiableList(out);
    }

    private static final Map<String, Map<String, Boolean>> DEFAULT_MENUS = defaults();

    /** 모르는 역할(오타·옛 소속)에게 주는 값. 관리 화면이나 결재함을 열어주지 않는다(알려진 역할은 결재함이 전원 켜짐). */
    private static final Map<String, Boolean> FALLBACK_MENUS = row();

    private static List<String> menuKeys() {
        List<String> out = new ArrayList<>();
        for (MenuDefinition m : MENUS) {
            out.add(m.getKey());
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * 켜진 것만 적고 나머지는 꺼진 것으로 채운다.
     *
     * <p>{@code map}·{@code regions} 는 누구나 본다 — 이 시스템의 기본 화면이다.
     */
    private static Map<String, Boolean> row(String... on) {
        Map<String, Boolean> base = new LinkedHashMap<>();
        for (String key : MENU_KEYS) {
            base.put(key, Boolean.FALSE);
        }
        base.put("map", Boolean.TRUE);
        base.put("regions", Boolean.TRUE);
        for (String key : on) {
            base.put(key, Boolean.TRUE);
        }
        return base;
    }

    private static Map<String, Map<String, Boolean>> defaults() {
        Map<String, Map<String, Boolean>> out = new LinkedHashMap<>();
        // 팀원: 자기 작업함 + 협업 도구 + 결재함. 결재함은 전원에게 보인다(사용자 결정 2026-11-09) —
        // 승인 권한이 없으면 '내가 올린 요청'과 안내만 본다. 승인 가능 여부는 메뉴가 아니라 결재 규칙이 정한다.
        for (String role : Teams.MEMBER_ROLES) {
            out.put(role, row("workflow", "chat", "knowledge", "tasks", "approvals"));
        }
        // 팀장: 거기에 결재함.
        for (String role : Teams.LEAD_ROLES) {
            out.put(role, row("workflow", "chat", "knowledge", "tasks", "approvals"));
        }
        // 디자이너: 받은 것을 열어보고 작업물을 올린다. 워크플로 현황판은 필요 없다.
        out.put(Teams.DESIGNER_TEAM, row("chat", "knowledge", "tasks", "approvals"));
        // 영업부장: 전국 지도 · 결재함 · 대화 + 워크플로(2026-11-10 사용자 확정 — 참여결정 3단·게이트 승인 화면).
        // 지역별은 보지 않는다 — 결재에 필요한 맥락은 결재함 카드
        // 안에 통째로 실려 오고, 나머지는 켜고 싶으면 전산팀이 권한관리에서 켠다.
        Map<String, Boolean> head = row("approvals", "chat", "workflow");
        head.put("regions", Boolean.FALSE);
        out.put(Teams.FINAL_APPROVER, head);
        // 임원(대표·본부장, 조직 개편 12-03): 결재하지 않고 보기만 한다(Q5) — 결재함 없이 대화·워크플로 현황. {@link #allRoles}·/menus 는 Teams.ROLES 만 돌아 응답 계약은 그대로다.
        Map<String, Boolean> exec = row("chat", "workflow");
        exec.put("regions", Boolean.FALSE);
        out.put(Teams.EXEC_ROLE, exec);
        // 전산팀이 시스템 운영자를 겸한다(사용자 확정). 전산팀장도 관리자다(2026-11-15 사용자 답 ⓐ, NEXT 84) —
        // 단 이 기본 격자가 아니라 ROLE_MENUS 저장값(db 033)으로 켠다. 이 격자는 골든 04·05·server/menus.py 와 같아야 한다.
        out.get("전산팀").put(ADMIN_MENU, Boolean.TRUE);
        return Collections.unmodifiableMap(out);
    }

    /** 그 역할이 볼 메뉴. DB 에 저장된 값이 기본값을 덮어쓴다. */
    public static Map<String, Boolean> menusFor(String role, Map<String, Map<String, Boolean>> overrides) {
        Map<String, Boolean> base = new LinkedHashMap<>(
                DEFAULT_MENUS.containsKey(role) ? DEFAULT_MENUS.get(role) : FALLBACK_MENUS);
        Map<String, Boolean> saved = overrides == null ? null : overrides.get(role);
        if (saved != null) {
            for (Map.Entry<String, Boolean> e : saved.entrySet()) {
                // 정의에서 사라진 옛 메뉴 키는 조용히 무시한다.
                if (base.containsKey(e.getKey())) {
                    base.put(e.getKey(), e.getValue());
                }
            }
        }
        return base;
    }

    public static Map<String, Map<String, Boolean>> allRoles(Map<String, Map<String, Boolean>> overrides) {
        Map<String, Map<String, Boolean>> out = new LinkedHashMap<>();
        for (String role : Teams.ROLES) {
            out.put(role, menusFor(role, overrides));
        }
        return out;
    }
}
