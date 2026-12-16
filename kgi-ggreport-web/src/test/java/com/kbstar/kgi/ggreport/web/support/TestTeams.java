package com.kbstar.kgi.ggreport.web.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 시험 바탕 — 사용자 12-16 확정: 팀이 배정되지 않은 영업 직원(영업부장 제외)은 목표 기관을 지정할 수 없다(GoalTeamScope).
 * 목표를 쓰는 시험은 준비 단계(@Transactional 안 — 롤백으로 원복)에서 쓰는 사번에 팀을 배정한다. 가상 사번(시드)만 쓴다.
 */
public final class TestTeams {
    public static final String LOCAL = "T_SALES_LOCAL";   // 지자체팀
    public static final String PUBLIC = "T_SALES_PUBLIC";  // 공공기관팀

    public static final String COURT = "T_BIZ_COURT";      // 법원팀
    public static final String UNIV = "T_BIZ_UNIV";        // 대학교팀
    public static final String HOSP = "T_BIZ_HOSP";        // 병원팀

    private TestTeams() {
    }

    /** 시험용 — 기관 종류(INSTITUTIONS.TYPE)를 바꾼다(롤백으로 원복). 빈 문자열이면 종류 없음으로 본다. */
    public static void setInstType(JdbcTemplate jdbc, String inst, String type) {
        jdbc.update("UPDATE INSTITUTIONS SET TYPE=? WHERE INSTITUTION_ID=?", type, inst);
    }

    /** 사번들의 팀을 지정한다(USERS.ORG_UNIT_CD). 영업부장은 배정과 무관하게 제한이 없다. */
    public static void assign(JdbcTemplate jdbc, String teamCd, String... empNos) {
        for (String e : empNos) {
            jdbc.update("UPDATE USERS SET ORG_UNIT_CD=? WHERE EMP_NO=?", teamCd, e);
        }
    }

    /** 서울 구(지자체) 기관을 쓰는 시험의 기본 — 지자체팀. */
    public static void assignLocal(JdbcTemplate jdbc, String... empNos) {
        assign(jdbc, LOCAL, empNos);
    }
}
