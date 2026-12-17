package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.Institution;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.*;
import org.junit.Before;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** 독립 QA: 기관 단위 공식 마감에 서로 다른 부서의 활성 금고 건이 연결된 경우. */
public class NoticeDeadlineMultipleTeamsTest {
    private final NoticeRoundMapper rounds = mock(NoticeRoundMapper.class);
    private final SysUserMapper users = mock(SysUserMapper.class);
    private final BidAssignmentService assignments = mock(BidAssignmentService.class);
    private final InstitutionMapper institutions = mock(InstitutionMapper.class);
    private final NoticeDeadlineAccess access = new NoticeDeadlineAccess(rounds, users, assignments,
            institutions, mock(OrgUnitMapper.class));

    @Before public void setup() {
        user("a", "영업팀", "T_SALES_LOCAL", "D_INST_SALES");
        user("b", "영업팀", "T_BIZ_COURT", "D_INST_BIZ");
        user("peer", "영업팀", "T_SALES_LOCAL", "D_INST_SALES");
        SysUser leadA = user("lead-a", "영업팀장", "T_SALES_LOCAL", "D_INST_SALES");
        SysUser leadB = user("lead-b", "영업팀장", "T_BIZ_COURT", "D_INST_BIZ");
        user("head-a", "영업부장", "D_INST_SALES", "D_INST_SALES");
        user("head-b", "영업부장", "D_INST_BIZ", "D_INST_BIZ");
        when(assignments.teamLeadOfEmp("a")).thenReturn(leadA);
        when(assignments.teamLeadOfEmp("b")).thenReturn(leadB);
        Institution inst = new Institution(); inst.setType("지자체");
        when(institutions.selectById("inst")).thenReturn(inst);
        when(rounds.selectActiveMainAssigneeEmpNos("inst")).thenReturn(Arrays.asList("a", "b"));
    }

    private SysUser user(String emp, String role, String unit, String dept) {
        SysUser u = new SysUser(); u.setEmpNo(emp); u.setRole(role); u.setStatus("ACTIVE");
        u.setOrgUnitCd(unit); u.setOrgDeptCd(dept);
        u.setOrgLevel("영업부장".equals(role) ? "DEPT" : "TEAM");
        when(users.selectByEmpNo(emp)).thenReturn(u); return u;
    }

    @Test public void 여러_활성건의_실제담당조직은_허용하지만_소관팀동료는_거부한다() {
        for (String emp : Arrays.asList("a", "b", "lead-a", "lead-b", "head-a", "head-b")) {
            assertTrue(emp, access.canEdit(emp, "inst"));
        }
        assertFalse(access.canEdit("peer", "inst"));
    }

    @Test public void 배정해제_뒤에는_예전담당자와_그조직의_권한이_남지_않는다() {
        assertTrue(access.canEdit("b", "inst"));
        when(rounds.selectActiveMainAssigneeEmpNos("inst")).thenReturn(Collections.singletonList("a"));
        for (String emp : Arrays.asList("b", "lead-b", "head-b")) {
            assertFalse(emp, access.canEdit(emp, "inst"));
        }
        assertTrue(access.canEdit("a", "inst"));
    }
}
