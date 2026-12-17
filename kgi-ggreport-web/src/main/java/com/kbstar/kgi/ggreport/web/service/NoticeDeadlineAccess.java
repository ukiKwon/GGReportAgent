package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.*;
import com.kbstar.kgi.ggreport.web.mapper.*;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import org.springframework.stereotype.Service;
import java.util.*;

/** 공고 마감 변경: 활성 영업 담당자와 담당 팀장·부장, 미배정은 기관 종류 소관 팀. */
@Service
public class NoticeDeadlineAccess {
    private final NoticeRoundMapper rounds;
    private final SysUserMapper users;
    private final BidAssignmentService assignments;
    private final InstitutionMapper institutions;
    private final OrgUnitMapper units;

    public NoticeDeadlineAccess(NoticeRoundMapper rounds, SysUserMapper users, BidAssignmentService assignments,
                                InstitutionMapper institutions, OrgUnitMapper units) {
        this.rounds = rounds; this.users = users; this.assignments = assignments;
        this.institutions = institutions; this.units = units;
    }

    public boolean canEdit(String emp, String inst) {
        SysUser me = users.selectByEmpNo(emp);
        if (me == null || !ApproverRules.active(me) || !HeadRules.isSales(me.getRole())) return false;
        List<SysUser> assigned = new ArrayList<SysUser>();
        for (String e : rounds.selectActiveMainAssigneeEmpNos(inst)) {
            SysUser u = users.selectByEmpNo(e);
            if (u != null && ApproverRules.active(u) && HeadRules.isSales(u.getRole())) assigned.add(u);
        }
        if (!assigned.isEmpty()) {
            for (SysUser u : assigned) {
                if (emp.equals(u.getEmpNo())) return true;
                if (HeadRules.ROLE_LEAD.equals(me.getRole())) {
                    SysUser lead = assignments.teamLeadOfEmp(u.getEmpNo());
                    if (lead != null && emp.equals(lead.getEmpNo())
                            && (u.getOrgUnitCd() == null || u.getOrgUnitCd().equals(me.getOrgUnitCd()))) return true;
                }
                if (HeadRules.ROLE_HEAD.equals(me.getRole()) && sameDept(me, u)) return true;
            }
            return false;
        }
        Institution institution = institutions.selectById(inst);
        String owner = institution == null ? null : GoalTeamScope.ownerTeam(institution.getType());
        if (owner == null) return false;
        if (owner.equals(GoalTeamScope.validTeam(me))) return true;
        OrgUnit team = units.selectEnabledOne(owner);
        return HeadRules.ROLE_HEAD.equals(me.getRole()) && "DEPT".equals(me.getOrgLevel())
                && me.getOrgDeptCd() != null && team != null && "TEAM".equals(team.getUnitLevel())
                && me.getOrgDeptCd().equals(team.getParentCd());
    }

    private static boolean sameDept(SysUser head, SysUser member) {
        return "DEPT".equals(head.getOrgLevel()) && head.getOrgDeptCd() != null
                && head.getOrgDeptCd().equals(member.getOrgDeptCd());
    }
}
