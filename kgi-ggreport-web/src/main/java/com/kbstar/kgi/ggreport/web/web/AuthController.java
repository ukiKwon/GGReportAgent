package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.SysAdminIn;
import com.kbstar.kgi.ggreport.web.service.AccessLogService;
import com.kbstar.kgi.ggreport.web.service.AuthService;
import com.kbstar.kgi.ggreport.web.support.Menus;
import com.kbstar.kgi.ggreport.web.config.LoginDirectorySettings;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 사번 로그인·로그아웃·화면 열람 기록. 접근 이력의 입구다.
 *
 * <p>로그인은 사번이 등록·활성인지 확인할 뿐 <b>비밀번호는 보지 않는다</b>({@link AuthService} 참조).
 * 응답에는 화면이 프로필을 채울 값(사번·이름·역할·직위·결재 등급)만 담는다.
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService auth;
    private final AccessLogService accessLog;

    private static final int DIRECTORY_MAX = 2000;

    private final LoginDirectorySettings directory;
    private final SysUserMapper users;

    public AuthController(AuthService auth, AccessLogService accessLog,
                          LoginDirectorySettings directory, SysUserMapper users) {
        this.auth = auth;
        this.accessLog = accessLog;
        this.directory = directory;
        this.users = users;
    }

    /** 로그인 화면 사용자 목록 — 스위치(기본 꺼짐)가 꺼져 있으면 404. 사번·이름·역할·직위·조직 라벨만 낸다. */
    @GetMapping("/directory")
    public ResponseEntity<Map<String, Object>> directory(HttpServletRequest req) {
        if (!directory.isEnabled()) {
            throw new ApiException(404, "찾을 수 없습니다.");
        }
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (SysUser u : users.selectLoginCandidates()) {
            if (items.size() >= DIRECTORY_MAX) {
                break;
            }
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("emp_no", u.getEmpNo());
            m.put("name", u.getName());
            m.put("role", u.getRole());
            m.put("position_title", u.getPositionTitle());
            m.put("org_unit_cd", u.getOrgUnitCd());
            m.put("org_label", u.getOrgLabel());
            items.add(m);
        }
        accessLog.record(Actor.of(req), "API", "GET", "/auth/directory", 200,
                req.getRemoteAddr(), req.getHeader("User-Agent"), null, null);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("items", items);
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(out);
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody SysAdminIn.Login in, HttpServletRequest req) {
        SysUser u = auth.login(in.getEmpNo(), req.getRemoteAddr(), req.getHeader("User-Agent"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("emp_no", u.getEmpNo());
        out.put("name", u.getName());
        out.put("role", u.getRole());
        out.put("position_title", u.getPositionTitle());
        out.put("approval_grade", u.getApprovalGrade());
        String label = u.getOrgLabel();   // 조직 개편 U3 — 화면 표기용(대표 = '기관영업그룹 김대표')
        out.put("org_label", label);
        out.put("display_name", label == null ? u.getName() : label + " " + u.getName());
        return out;
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest req) {
        accessLog.record(Actor.of(req), "LOGOUT", "POST", "/auth/logout", 200,
                req.getRemoteAddr(), req.getHeader("User-Agent"), null, null);
        return java.util.Collections.<String, Object>singletonMap("ok", true);
    }

    /** 화면 열람 기록 — 화면 이름은 알려진 메뉴 키·'view:' 꼴만 받는다(임의 문자열은 버린다). */
    @PostMapping("/screen")
    public Map<String, Object> screen(@RequestBody SysAdminIn.Screen in, HttpServletRequest req) {
        String s = in.getScreen();
        boolean ok = s != null && Menus.SCREENS.contains(s);   // 전체 이름 허용 목록(NEXT 70 F-2) — 앞부분만 맞는 거짓 화면명을 버린다
        if (ok) {
            accessLog.record(Actor.of(req), "SCREEN_VIEW", "POST", "/auth/screen", 200,
                    req.getRemoteAddr(), req.getHeader("User-Agent"), null, s);
        }
        return java.util.Collections.<String, Object>singletonMap("ok", ok);
    }
}
