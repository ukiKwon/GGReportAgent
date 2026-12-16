package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import java.util.*;

/**
 * 사용자 12-16 — 기관 종류(INSTITUTIONS.TYPE)로 소관 팀을 정하고, 다른 팀 소관 종류는 '목표 기관' 지정(새 목표·관심→목표)만 막는다.
 * 관심 기관(♥)·사전준비는 막지 않는다. 기존 목표 행은 지우지 않는다(표시만 in_team_scope 로).
 * 제한 없음 = 영업부장뿐. 팀 미배정·매핑에 없는 팀 = 목표 지정 불가(fail-closed, 12-16 확정). 종류가 비었거나 어느 팀 소관도 아닌 종류 = 공용(소관 팀이 있는 사람만 지정 가능).
 * ⚠️ 사번은 X-Emp-No 자기신고 — 실수 방지 업무 규칙이지 사칭 방지가 아니다.
 */
public final class GoalTeamScope {
    public static final String CODE = "GOAL_OUT_OF_TEAM";
    public static final String MSG = "이 기관은 다른 팀이 맡은 종류라 목표 기관으로 지정할 수 없습니다. 관심 기관 등록과 사전 준비는 그대로 할 수 있습니다.";
    public static final String NO_TEAM_MSG = "소속 팀이 지정되지 않아 목표 기관을 지정할 수 없습니다. 관리자에게 팀 배정을 요청하세요.";   // 코드는 GOAL_OUT_OF_TEAM 그대로(메시지만 구분)
    public static final String APPROVE_MSG = "요청자의 팀이 맡지 않는 종류의 기관이라 목표로 반영할 수 없습니다. 반려해 주세요.";

    static final Map<String, List<String>> TEAM_TYPES;
    static final Map<String, String> TEAM_NAMES;
    static final Set<String> OWNED_TYPES;
    /**
     * 옛 유형 이름 → 표준 종류 접기 표. frontend/js/logic.js 의 logic.KIND_OF_TYPE 과 같아야 한다(한쪽을 고치면 다른 쪽도 고친다).
     * 표에 없는 값은 접지 않고 그대로 본다(그러면 소관 종류가 아니라 공용). blockedTypes·view 는 접기와 무관하게 표준 종류 7개를 그대로 쓴다.
     */
    static final Map<String, String> KIND_OF_TYPE;
    static {
        Map<String, String> k = new LinkedHashMap<String, String>();
        k.put("지자체", "지자체"); k.put("공공기관", "공공기관"); k.put("공기업", "공공기관");
        k.put("교육청", "교육청"); k.put("지방공기업", "공공기관");
        k.put("대학", "대학"); k.put("대학교", "대학"); k.put("법원", "법원"); k.put("병원", "병원"); k.put("대학병원", "병원");
        KIND_OF_TYPE = Collections.unmodifiableMap(k);
    }
    static {
        // ===== 종류 → 소관 팀 매핑(상수 한 곳). 교육청·지방공기업 = 공공기관팀 (사용자 12-16 확정) =====
        Map<String, List<String>> m = new LinkedHashMap<String, List<String>>();
        m.put("T_SALES_LOCAL", list("지자체"));
        m.put("T_SALES_PUBLIC", list("공공기관", "교육청", "지방공기업"));   // 교육청·지방공기업 = 확정(12-16)
        m.put("T_BIZ_COURT", list("법원"));
        m.put("T_BIZ_UNIV", list("대학"));
        m.put("T_BIZ_HOSP", list("병원"));
        TEAM_TYPES = Collections.unmodifiableMap(m);
        Map<String, String> n = new LinkedHashMap<String, String>();
        n.put("T_SALES_LOCAL", "지자체팀"); n.put("T_SALES_PUBLIC", "공공기관팀");
        n.put("T_BIZ_COURT", "법원팀"); n.put("T_BIZ_UNIV", "대학교팀"); n.put("T_BIZ_HOSP", "병원팀");
        TEAM_NAMES = Collections.unmodifiableMap(n);
        Set<String> all = new LinkedHashSet<String>();
        for (List<String> l : m.values()) all.addAll(l);
        OWNED_TYPES = Collections.unmodifiableSet(all);
    }

    private GoalTeamScope() { }

    private static List<String> list(String... v) { return Collections.unmodifiableList(Arrays.asList(v)); }

    static String norm(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    /** 옛 이름이면 표준 종류로 접는다. 빈 값은 null, 표에 없으면 trim 한 원래 값. */
    static String fold(String s) {
        String t = norm(s);
        if (t == null) return null;
        String k = KIND_OF_TYPE.get(t);
        return k == null ? t : k;
    }

    /** 사용자 12-16 — 기관 종류(접기 적용)의 소관 팀 코드. 종류가 비었거나 소관 표 밖이면 null(미상). */
    public static String ownerTeam(String instType) {
        String t = fold(instType);
        if (t == null) return null;
        for (Map.Entry<String, List<String>> e : TEAM_TYPES.entrySet()) if (e.getValue().contains(t)) return e.getKey();
        return null;
    }

    /**
     * 사용자 12-16 ④ — 소속 부서와 팀이 모두 지정된 경우의 팀 코드. 단위가 TEAM 수준·사용 중이고(orgLevel 은 사용 중 단위일 때만 값)
     * 사용 중 부모 부서가 있을 때(orgDeptCd 는 TEAM + 사용 중 부모일 때만 값, SysUserMapper) 만 값. 그 밖은 null.
     */
    public static String validTeam(SysUser u) {
        if (u == null) return null;
        String team = norm(u.getOrgUnitCd());
        return team != null && "TEAM".equals(u.getOrgLevel()) && norm(u.getOrgDeptCd()) != null ? team : null;
    }

    /**
     * null = 제한 없음(영업부장뿐). 빈 목록 = 어떤 종류도 불가(사용자 없음·팀 미배정·매핑 없는 팀·폐기 팀·부서 없는 팀, 사용자 12-16 확정 fail-closed).
     * 제한을 끄는 판단은 호출자(설정 스위치)가 하고, 사용자 null 을 제한 없음으로 쓰지 않는다.
     */
    public static List<String> allowedTypes(SysUser u) {
        if (u == null) return Collections.<String>emptyList();
        if (HeadRules.ROLE_HEAD.equals(HeadRules.roleOf(u.getRole()))) return null;
        String team = validTeam(u);
        List<String> l = team == null ? null : TEAM_TYPES.get(team);
        return l == null ? Collections.<String>emptyList() : l;
    }

    /** 팀 미배정(또는 매핑에 없는 팀)이라 막힌 사용자인가 — 거부 메시지를 구분하는 데 쓴다. */
    public static boolean noTeam(SysUser u) {
        List<String> allowed = allowedTypes(u);
        return allowed != null && allowed.isEmpty();
    }

    /** 이 사용자가 이 종류의 기관을 목표로 지정할 수 있나. 제한 없음이면 true, 팀 미배정이면 항상 false, 종류가 비었거나 어느 팀 소관도 아니면 true(공용). */
    public static boolean mayGoal(SysUser u, String instType) {
        List<String> allowed = allowedTypes(u);
        if (allowed == null) return true;
        if (allowed.isEmpty()) return false;
        String t = fold(instType);
        return t == null || !OWNED_TYPES.contains(t) || allowed.contains(t);
    }

    /** 제한 없음이면 빈 목록. 화면은 rec.type 이 여기 있으면 '목표 지정 불가' 태그. */
    static List<String> blockedTypes(List<String> allowed) {
        List<String> out = new ArrayList<String>();
        if (allowed == null) return out;
        for (String t : OWNED_TYPES) if (!allowed.contains(t)) out.add(t);
        return out;
    }

    /** GET /bid-targets 의 goal_scope. apply=false(쓰기 자격 없음·스위치 끔)면 restricted=false. */
    public static Map<String, Object> view(SysUser u, boolean apply) {
        List<String> allowed = apply ? allowedTypes(u) : null;
        String cd = u == null ? null : norm(u.getOrgUnitCd());
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("restricted", allowed != null);
        m.put("team_cd", cd);
        m.put("team_name", u == null ? null : u.getOrgUnitName() != null ? u.getOrgUnitName() : TEAM_NAMES.get(cd));
        m.put("allowed_types", allowed);
        m.put("blocked_types", blockedTypes(allowed));
        return m;
    }
}
