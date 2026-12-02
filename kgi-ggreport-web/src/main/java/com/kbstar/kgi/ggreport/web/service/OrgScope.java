package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.OrgUnitMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 조직(부서·팀) 열람 범위의 단일 자리(조직 개편 사용자 12-02, 12-03 Q1~Q6).
 *
 * <p>U1 최소판 — 스위치 상태({@link #mode()}·{@link #enabled()})와 건의 부서 기록({@link #stampCaseDept})만 있다.
 * 범위 판정(reach)·대표/본부장 판정·결재선 분기는 U2/U2b 가 이 클래스에 더한다. 지금은 아무도 판정에 쓰지 않는다(응답 변화 0).
 *
 * <p>모드: OFF = ENFORCE 0 → 옛 규칙 그대로. ON = ENFORCE 1 ∧ 사용 중 DEPT ≥ 1.
 * BROKEN = ENFORCE 1 ∧ 사용 중 DEPT 0(fail-closed 대상, U2 가 쓴다).
 *
 * <p>⚠️ 사번은 X-Emp-No 자기신고다 — 이 판정은 업무 규칙(실수 방지)이지 사칭 방지가 아니다.
 */
@Service
public class OrgScope {

    public enum Mode { OFF, ON, BROKEN }

    static final String FN_SALES = "SALES";

    /** 건 부서 기록 근거 — 확정자(CREATOR) · 개설 전 취소 건 되살리기(REVIVE, 새로 만든 것과 같다). 백필 값은 ops SQL 이 넣는다. */
    public static final String BASIS_CREATOR = "CREATOR", BASIS_REVIVE = "REVIVE";

    private final OrgUnitMapper units;

    public OrgScope(OrgUnitMapper units) {
        this.units = units;
    }

    @Transactional(readOnly = true)
    public Mode mode() {
        if (units.countEnforce() == 0) {
            return Mode.OFF;
        }
        return units.countEnabledDepts() > 0 ? Mode.ON : Mode.BROKEN;
    }

    /** 소속 분기를 쓰는가 — BROKEN 도 '켜짐'(소속을 못 읽어 닫히는 쪽). */
    public boolean enabled() {
        return mode() != Mode.OFF;
    }

    /** 확정자의 영업 부서(TEAM 이면 상위, DEPT 면 자기). 소속이 없거나 영업이 아니면 null — 런북 점검 P4 가 잡아 백필한다. */
    public static String deptOf(SysUser u) {
        return u != null && FN_SALES.equals(u.getOrgFuncCd()) ? u.getOrgDeptCd() : null;
    }

    /**
     * 건의 부서를 기록한다(Q6) — 확정 때 고정, 사람이 부서를 옮겨도 바뀌지 않는다. 쓰기 전용이고 아직 아무도 읽지 않는다.
     * 확정자에게 영업 부서가 없으면 기록하지 않는다. 이미 있으면 되살리기(REVIVE)일 때만 다시 찍는다.
     * 호출 쪽은 기관 행 잠금 안(lockInstitution)이라 먼저 SELECT 하고 INSERT 해도 경합이 없다.
     */
    @Transactional
    public void stampCaseDept(String bid, SysUser creator, String basis, String now) {
        String d = deptOf(creator);
        if (d == null) {
            return;
        }
        if (units.selectCaseDept(bid) == null) {
            units.insertCaseDept(bid, d, basis, creator.getEmpNo(), now);
            return;
        }
        if (BASIS_REVIVE.equals(basis)) {
            units.updateCaseDept(bid, d, basis, creator.getEmpNo(), now);
        }
    }
}
