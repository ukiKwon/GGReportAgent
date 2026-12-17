package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.*;
import com.kbstar.kgi.ggreport.web.mapper.*;
import org.junit.Before;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class NoticeDeadlineAccessTest {
    private NoticeRoundMapper rounds;
    private SysUserMapper users;
    private BidAssignmentService assignments;
    private InstitutionMapper institutions;
    private OrgUnitMapper units;
    private NoticeDeadlineAccess access;
    private SysUser member, peer, lead, head, outsider;
    @Before public void setup() {
        rounds = mock(NoticeRoundMapper.class); users = mock(SysUserMapper.class);
        assignments = mock(BidAssignmentService.class); institutions = mock(InstitutionMapper.class);
        units = mock(OrgUnitMapper.class);
        access = new NoticeDeadlineAccess(rounds, users, assignments, institutions, units);
        member = user("member", "영업팀", "T_SALES_LOCAL", "D_INST_SALES");
        peer = user("peer", "영업팀", "T_SALES_LOCAL", "D_INST_SALES");
        lead = user("lead", "영업팀장", "T_SALES_LOCAL", "D_INST_SALES");
        head = user("head", "영업부장", "D_INST_SALES", "D_INST_SALES"); head.setOrgLevel("DEPT");
        outsider = user("outsider", "영업부장", "D_INST_BIZ", "D_INST_BIZ"); outsider.setOrgLevel("DEPT");
        when(assignments.teamLeadOfEmp("member")).thenReturn(lead);
        when(rounds.selectActiveMainAssigneeEmpNos("inst")).thenReturn(Collections.singletonList("member"));
        Institution inst = new Institution(); inst.setType("지자체"); when(institutions.selectById("inst")).thenReturn(inst);
        OrgUnit team = new OrgUnit(); team.setUnitLevel("TEAM"); team.setParentCd("D_INST_SALES");
        when(units.selectEnabledOne("T_SALES_LOCAL")).thenReturn(team);
    }
    private SysUser user(String emp, String role, String team, String dept) {
        SysUser u = new SysUser(); u.setEmpNo(emp); u.setRole(role); u.setStatus("ACTIVE");
        u.setOrgUnitCd(team); u.setOrgDeptCd(dept); u.setOrgLevel("TEAM");
        when(users.selectByEmpNo(emp)).thenReturn(u); return u;
    }
    @Test public void 담당자와_담당팀장부장만_허용하고_같은팀_동료도_차단한다() {
        assertTrue(access.canEdit("member", "inst")); assertTrue(access.canEdit("lead", "inst"));
        assertTrue(access.canEdit("head", "inst")); assertFalse(access.canEdit("peer", "inst"));
        assertFalse(access.canEdit("outsider", "inst"));
    }
    @Test public void 미배정은_소관팀_영업직원과_소관부장만_허용한다() {
        when(rounds.selectActiveMainAssigneeEmpNos("inst")).thenReturn(Collections.emptyList());
        assertTrue(access.canEdit("peer", "inst")); assertTrue(access.canEdit("lead", "inst"));
        assertTrue(access.canEdit("head", "inst")); assertFalse(access.canEdit("outsider", "inst"));
        peer.setOrgUnitCd("T_SALES_PUBLIC"); assertFalse(access.canEdit("peer", "inst"));
        peer.setOrgUnitCd(null); assertFalse(access.canEdit("peer", "inst"));
    }
    @Test public void 전산디자인배정은_영업담당으로_간주하지_않는다() {
        user("it", "전산팀", "T_IT_LOCAL", "D_INST_IT");
        when(rounds.selectActiveMainAssigneeEmpNos("inst")).thenReturn(Collections.singletonList("it"));
        assertTrue(access.canEdit("peer", "inst")); assertFalse(access.canEdit("it", "inst"));
    }
    @Test public void 비활성사용자와_소관종류불명은_차단한다() {
        member.setStatus("INACTIVE"); assertFalse(access.canEdit("member", "inst"));
        when(rounds.selectActiveMainAssigneeEmpNos("inst")).thenReturn(Collections.emptyList());
        Institution inst = new Institution(); inst.setType("미분류"); when(institutions.selectById("inst")).thenReturn(inst);
        assertFalse(access.canEdit("peer", "inst")); assertFalse(access.canEdit("head", "inst"));
    }
    @Test public void 미등록계정과_다른팀의_수동팀장결재선은_거부한다() {
        assertFalse(access.canEdit("missing", "inst"));
        lead.setOrgUnitCd("T_SALES_PUBLIC");
        assertFalse(access.canEdit("lead", "inst"));
    }
    @Test public void 배정이_있으면_기관종류의_소관팀보다_담당자를_우선한다() {
        member.setOrgUnitCd("T_SALES_PUBLIC"); member.setOrgDeptCd("D_OTHER");
        when(assignments.teamLeadOfEmp("member")).thenReturn(null);
        assertTrue(access.canEdit("member", "inst")); assertFalse(access.canEdit("peer", "inst"));
        assertFalse(access.canEdit("head", "inst")); assertFalse(access.canEdit("lead", "inst"));
    }
}
