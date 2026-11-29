package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PermChange;
import com.kbstar.kgi.ggreport.web.domain.RoleMenu;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.UserMenuPerm;
import com.kbstar.kgi.ggreport.web.dto.MenuChangesIn;
import com.kbstar.kgi.ggreport.web.mapper.PermChangeLogMapper;
import com.kbstar.kgi.ggreport.web.mapper.RoleMenuMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.UserMenuPermMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Menus;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 역할별 메뉴 조회. Python {@code server/routers/menus.py} 의 GET 쪽 +
 * {@code menu_repository.load_overrides}.
 *
 * <p>⚠️ 이 엔드포인트는 <b>누가 부르는지 확인하지 않는다.</b> 권한은 화면 노출
 * 제어이지 보안 경계가 아니다 — 프로필이 자기신고라 서버가 신원을 확인할 방법이
 * 애초에 없다. 실제 차단은 폐쇄망 + 앞단 인증이 맡는다.
 */
@Service
public class MenuService {

    private final RoleMenuMapper mapper;
    private final SysUserMapper users;
    private final UserMenuPermMapper perms;
    private final PermChangeLogMapper changeLog;

    public MenuService(RoleMenuMapper mapper, SysUserMapper users, UserMenuPermMapper perms,
                       PermChangeLogMapper changeLog) {
        this.mapper = mapper;
        this.users = users;
        this.perms = perms;
        this.changeLog = changeLog;
    }

    /** {@code {역할: {메뉴: 켜짐}}} — 저장된 것만. 없으면 빈 맵. */
    public Map<String, Map<String, Boolean>> overrides() {
        Map<String, Map<String, Boolean>> out = new LinkedHashMap<>();
        List<RoleMenu> rows = mapper.selectAll();
        for (RoleMenu row : rows) {
            Map<String, Boolean> byMenu = out.get(row.getRole());
            if (byMenu == null) {
                byMenu = new LinkedHashMap<>();
                out.put(row.getRole(), byMenu);
            }
            byMenu.put(row.getMenu(), row.isEnabled());
        }
        return out;
    }

    /** 그 역할이 볼 메뉴(저장값이 기본값을 덮어쓴다). */
    public Map<String, Boolean> menusFor(String role) {
        return Menus.menusFor(role, overrides());
    }

    /** 관리 화면용 역할×메뉴 격자. */
    public Map<String, Map<String, Boolean>> allRoles() {
        return Menus.allRoles(overrides());
    }

    /**
     * 바뀐 칸만 저장한다 — Task 5B.4. Python {@code put_menus} + {@code save_changes}.
     *
     * <p>⚠️ <b>자물쇠 검사를 저장 전에 한다.</b> 저장하고 나서 확인하면 이미 아무도 못
     * 들어가는 상태가 된 뒤다 — 되돌릴 화면이 바로 그 화면이라 <b>복구 방법이 없다.</b>
     * 그래서 "저장 뒤의 모습"을 메모리에 먼저 그려 보고 판단한다.
     *
     * @return 저장한 칸 수
     */
    @Transactional
    public int save(List<MenuChangesIn.MenuChange> changes) {
        return save(changes, null, BoardUiIds.unknown());
    }

    /**
     * 값이 실제로 바뀐 칸마다 PERM_CHANGE_LOG 에 'role_menu:<메뉴>' 1행(TARGET_ROLE=역할, TARGET_EMP_NO=NULL)을 같은 트랜잭션에 남긴다
     * (누가·어느 화면·어느 버튼, 2026-11-16 관리자 증적). 반환값(요청 칸 수)은 그대로 — 골든·화면 계약.
     */
    @Transactional
    public int save(List<MenuChangesIn.MenuChange> changes, Actor actor, BoardUiIds.Ui ui) {
        // 자기 역할 줄은 다른 역할의 관리자가 바꾼다 — 본인 메뉴 권한이 함께 바뀌므로(사용자 11-16 ⓐ, security 중-1)
        SysUser me = actor != null && actor.isKnown() ? users.selectByEmpNo(actor.getEmpNo()) : null;
        if (me != null) {
            for (MenuChangesIn.MenuChange change : changes) {
                if (me.getRole() != null && me.getRole().equals(change.getRole())) {
                    throw ApiException.badRequest("본인 역할(" + me.getRole() + ")의 메뉴는 다른 역할의 관리자가 바꿉니다.");
                }
            }
        }
        for (MenuChangesIn.MenuChange change : changes) {
            if (!Menus.MENU_KEYS.contains(change.getMenu())) {
                throw ApiException.badRequest("모르는 메뉴입니다: " + change.getMenu());
            }
            if (!Teams.ROLES.contains(change.getRole())) {
                throw ApiException.badRequest("모르는 역할입니다: " + change.getRole());
            }
        }

        Map<String, Map<String, Boolean>> after = Menus.allRoles(overrides());
        for (MenuChangesIn.MenuChange change : changes) {
            Map<String, Boolean> row = after.get(change.getRole());
            if (row == null) {
                row = new LinkedHashMap<>();
                after.put(change.getRole(), row);
            }
            row.put(change.getMenu(), change.isEnabled());
        }
        if (!activeAdminRemains(after)) {
            throw ApiException.badRequest(
                    "이 저장 뒤에는 시스템 관리를 볼 수 있는 활성 사용자가 한 명도 남지 않습니다 — "
                            + "그러면 아무도 이 화면에 들어올 수 없어 되돌릴 방법이 없습니다. "
                            + "먼저 다른 역할이나 사용자에게 시스템 관리를 켜 주세요.");
        }

        Map<String, Map<String, Boolean>> current = Menus.allRoles(overrides());   // 저장 전 실제 값(이력의 '이전')
        String stamp = Times.nowIso();
        for (MenuChangesIn.MenuChange change : changes) {
            Map<String, Boolean> row = current.get(change.getRole());
            boolean before = row != null && Boolean.TRUE.equals(row.get(change.getMenu()));
            upsert(change);
            if (before != change.isEnabled()) {
                PermChange c = PermChangeRows.of(actor, ui, null, "role_menu:" + change.getMenu(),
                        before ? "1" : "0", change.isEnabled() ? "1" : "0", stamp);
                c.setTargetRole(change.getRole());
                changeLog.insert(c);
            }
            if (row != null) {
                row.put(change.getMenu(), change.isEnabled());   // 같은 칸이 한 요청에 두 번 와도 이력이 어긋나지 않게
            }
        }
        return changes.size();
    }

    /**
     * 저장 뒤 격자에서 권한관리를 볼 수 있는 <b>활성 사용자</b>가 남는가 — PermissionService.canAdmin 과 같은 규칙
     * (사용자 예외 행 > 역할 격자)을 '저장 뒤 격자'로 계산한다. 격자 칸만 보면 그 역할에 활성 사용자가 없거나
     * 모두 예외로 꺼져 있어도 통과해 잠길 수 있다(NEXT 84). PermissionService 가 이 클래스에 의존하므로
     * 거꾸로 부르지 못해 같은 규칙을 여기 다시 쓴다 — 규칙을 바꾸면 두 곳을 함께 고친다.
     */
    private boolean activeAdminRemains(Map<String, Map<String, Boolean>> grid) {
        Map<String, Boolean> exception = new HashMap<>();
        for (UserMenuPerm p : perms.selectAll()) {
            if (Menus.ADMIN_MENU.equals(p.getMenuKey())) {
                exception.put(p.getEmpNo(), p.isCanView());
            }
        }
        for (SysUser u : users.selectAll()) {
            if (!"ACTIVE".equals(u.getStatus())) {
                continue;
            }
            Boolean own = exception.get(u.getEmpNo());
            Map<String, Boolean> row = grid.get(u.getRole());
            boolean view = own != null ? own : row != null && Boolean.TRUE.equals(row.get(Menus.ADMIN_MENU));
            if (view) {
                return true;
            }
        }
        return false;
    }

    /**
     * upsert — 원본은 {@code ON CONFLICT DO UPDATE} 지만 Oracle 9i~11g 에는 그 문법이
     * 없다. 갱신 먼저, 걸린 행이 없으면 삽입한다.
     *
     * <p>⚠️ 이 메서드는 {@link #save} 의 트랜잭션 안에서만 부른다 — 갱신과 삽입 사이에
     * 다른 트랜잭션이 같은 (역할, 메뉴)를 넣으면 삽입이 PK 로 실패한다. 관리 화면은
     * 동시 저장이 드물지만, 실패하더라도 <b>조용히 덮이지는 않는다.</b>
     */
    private void upsert(MenuChangesIn.MenuChange change) {
        int updated = mapper.updateEnabled(change.getRole(), change.getMenu(), change.isEnabled());
        if (updated == 0) {
            mapper.insert(change.getRole(), change.getMenu(), change.isEnabled());
        }
    }
}
