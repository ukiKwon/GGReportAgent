package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.service.OrgAdminService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.Map;

/**
 * 조직 개편 U3 — 자기 소속 표시. 등록된 활성 사용자가 자기 것만 본다(401/403 은 MenuGuard 가 DENIED 로 남긴다).
 * ⚠️ X-Emp-No 자기신고 위의 표시용 값이다.
 */
@RestController
public class OrgController {

    private final MenuGuard guard;
    private final OrgAdminService orgAdmin;

    public OrgController(MenuGuard guard, OrgAdminService orgAdmin) {
        this.guard = guard;
        this.orgAdmin = orgAdmin;
    }

    /** {emp_no, name, position_title, org_unit_cd, org_label, display_name} — 대표는 "기관영업그룹 김대표". */
    @GetMapping("/me/org")
    public Map<String, Object> me(HttpServletRequest req) {
        SysUser me = guard.requireActiveUser(req);
        return orgAdmin.me(me);
    }
}
