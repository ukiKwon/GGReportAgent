package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.OrgUnit;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * {@code ORG_UNIT}·{@code USER_ORG_SCOPE}·{@code BID_CASE_DEPT}(080) + 스위치 {@code COMMON_CODE(ORG_MODE, ENFORCE)}(081).
 * 조직 개편 U1 — 읽기 전용 몇 개와 건 부서 기록만. 소속 저장·열람 부서 쓰기는 U3 가 더한다.
 */
@Mapper
public interface OrgUnitMapper {

    /** 기동 점검 — 080 의 표 셋(ORG_UNIT·USER_ORG_SCOPE·BID_CASE_DEPT)이 있는지만 본다(행 0건 조회, 항상 0). 표가 없으면 SQL 오류. */
    int probeTables();

    /** COMMON_CODE(ORG_MODE, ENFORCE) ENABLED=1 수(0 또는 1). */
    int countEnforce();

    int countEnabledDepts();

    /** 사용 중인 단위 전체. ORDER BY SORT_NO, UNIT_CD. */
    List<OrgUnit> selectEnabled();

    OrgUnit selectEnabledOne(@Param("unitCd") String unitCd);

    /** 본부장이 볼 부서 코드. */
    List<String> selectScopes(@Param("empNo") String empNo);

    /** 건의 부서 코드. 기록이 없으면 null. */
    String selectCaseDept(@Param("bidCaseId") String bidCaseId);

    /** 목록용 1회 조회 — 키 BID_CASE_ID, DEPT_CD. */
    List<Map<String, Object>> selectCaseDepts();

    /** U2c — 기관별 목표(GOAL) 건과 그 건의 부서(기록 없으면 DEPT_CD null). 관심(비GOAL) 건은 뺀다. inst 가 null 이면 전 기관. 키 INSTITUTION_ID, BID_CASE_ID, DEPT_CD. */
    List<Map<String, Object>> selectInstCaseDepts(@Param("inst") String inst);

    int insertCaseDept(@Param("bidCaseId") String bidCaseId, @Param("deptCd") String deptCd, @Param("basis") String basis,
                       @Param("by") String by, @Param("now") String now);

    int updateCaseDept(@Param("bidCaseId") String bidCaseId, @Param("deptCd") String deptCd, @Param("basis") String basis,
                       @Param("by") String by, @Param("now") String now);

    /** 되살리기를 소속 없는 사람이 했을 때 옛 건 부서 행을 지운다(행이 없으면 0). */
    int deleteCaseDept(@Param("bidCaseId") String bidCaseId);

    /** 그 건에 지금까지 한 번이라도 배정된 사람 수(emps 중). 빈 컬렉션을 넘기지 말 것. */
    int countEverAssignedAny(@Param("bidCaseId") String bidCaseId, @Param("emps") Collection<String> emps);

    // ── U3 — 소속·열람 부서 쓰기(관리자 화면) ────────────────────────────

    /** USERS.ORG_UNIT_CD 를 바꾼다. unitCd 가 null 이면 소속을 비운다. */
    int updateUserOrg(@Param("empNo") String empNo, @Param("unitCd") String unitCd, @Param("now") String now);

    int insertScope(@Param("empNo") String empNo, @Param("unitCd") String unitCd, @Param("now") String now,
                    @Param("by") String by);

    int deleteScope(@Param("empNo") String empNo, @Param("unitCd") String unitCd);

    /** 그 사람의 열람 부서를 모두 지운다. */
    int deleteScopes(@Param("empNo") String empNo);
}
