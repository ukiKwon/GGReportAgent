package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidTarget;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.support.Teams;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/** 확정 취소·중단 판정 함수 하나(viewer 와 입찰 없음 알림이 같이 쓴다, security 11-19 중-1) — 영업부장·디자이너는 어느 상태에서도 없다. */
public class PrepServiceRulesTest {

    private static final String[] STATES = {PrepService.CONFIRMED, PrepService.OPEN_PENDING, PrepService.IN_PROGRESS,
            PrepService.APPROVAL_PENDING, PrepService.WRITABLE, PrepService.WRITING, PrepService.CANCELLED};

    private static SysUser user(String emp, String role) {
        SysUser u = new SysUser();
        u.setEmpNo(emp);
        u.setRole(role);
        u.setStatus("ACTIVE");
        return u;
    }

    private static BidPrep prep(String state, String confirmer) {
        BidPrep p = new BidPrep();
        p.setBidCaseId("rule-case");
        p.setStateCd(state);
        p.setConfirmedBy(confirmer);
        return p;
    }

    @Test
    public void 영업부장과_디자이너는_자기가_확정했어도_확정취소도_중단도_없다() {
        for (String role : new String[]{BidAssignmentService.HEAD_ROLE, Teams.DESIGNER_TEAM}) {
            SysUser u = user("1000001", role);
            for (String st : STATES) {
                assertFalse(role + "/" + st, PrepService.canUnconfirm(u, prep(st, "1000001"), true));   // 팀장 자격이 참이어도 부장·디자이너는 없다
                assertFalse(role + "/" + st, PrepService.canCancel(u, prep(st, "1000001"), true));
            }
            assertFalse(PrepService.hasUnconfirmAuthority(u, prep(PrepService.CONFIRMED, "1000001"), true));
            assertFalse(PrepService.hasCancelAuthority(u, true));
        }
    }

    @Test
    public void 확정취소는_CONFIRMED에서_확정한_영업팀이나_그_팀의_영업팀장만() {
        SysUser member = user("1000002", BidAssignmentService.MEMBER_ROLE);
        SysUser lead = user("1000003", BidAssignmentService.LEAD_ROLE);
        for (String st : STATES) {
            boolean confirmed = PrepService.CONFIRMED.equals(st);
            assertEquals(st, confirmed, PrepService.canUnconfirm(member, prep(st, "1000002"), false));
            assertFalse(st, PrepService.canUnconfirm(member, prep(st, "9999999"), false));
            assertFalse(st, PrepService.canUnconfirm(member, prep(st, "9999999"), true));   // 팀원은 팀장 자격이 참이어도 남의 확정을 못 취소한다
            assertEquals(st, confirmed, PrepService.canUnconfirm(lead, prep(st, "9999999"), true));
            assertFalse(st, PrepService.canUnconfirm(lead, prep(st, "9999999"), false));   // 다른 팀 팀장(11-27)
        }
    }

    @Test
    public void 중단은_개설_뒤_세_상태에서_그_팀의_영업팀장만() {
        SysUser member = user("1000002", BidAssignmentService.MEMBER_ROLE);
        SysUser lead = user("1000003", BidAssignmentService.LEAD_ROLE);
        for (String st : STATES) {
            boolean open = PrepService.IN_PROGRESS.equals(st) || PrepService.WRITABLE.equals(st) || PrepService.WRITING.equals(st);
            assertEquals(st, open, PrepService.canCancel(lead, prep(st, "1000002"), true));
            assertFalse(st, PrepService.canCancel(lead, prep(st, "1000002"), false));   // 다른 팀 팀장은 중단 못 함(11-27)
            assertFalse(st, PrepService.canCancel(member, prep(st, "1000002"), true));
        }
    }

    /** NEXT 125 S3b — 건 번호 → 명시 연결된 목표 건 번호 색인(/preps 의 target_no). 연결이 없는 건은 색인에 없다(null). */
    @Test
    public void 건_번호로_목표_건_번호를_찾는_색인() {
        BidTarget a = new BidTarget();
        a.setBidCaseId("CASE-A");
        a.setTargetNo(3);
        BidTarget b = new BidTarget();
        b.setBidCaseId("CASE-B");
        b.setTargetNo(7);
        Map<String, Integer> idx = PrepService.targetIndex(Arrays.asList(a, b));
        assertEquals(Integer.valueOf(3), idx.get("CASE-A"));
        assertEquals(Integer.valueOf(7), idx.get("CASE-B"));
        assertNull(idx.get("CASE-C"));
        assertEquals(0, PrepService.targetIndex(Collections.<BidTarget>emptyList()).size());
    }
}
