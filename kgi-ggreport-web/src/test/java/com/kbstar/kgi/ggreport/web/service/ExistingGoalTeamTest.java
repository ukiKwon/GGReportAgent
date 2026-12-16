package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.domain.*;
import com.kbstar.kgi.ggreport.web.mapper.BidTargetMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Before;
import org.junit.Test;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.Collections;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ExistingGoalTeamTest {
    private BidTargetMapper mapper;
    private SysUserMapper users;
    private BidTargetSettings settings;
    private BidTargetService service;
    private SysUser me;
    private BidTarget target;
    private GoalSetter setter;
    @Before public void setup() {
        mapper = mock(BidTargetMapper.class); users = mock(SysUserMapper.class);
        settings = new BidTargetSettings(true, true, "01-01"); settings.setTeamScope(true);
        service = new BidTargetService(mapper, users, null, null, settings, null,
                mock(PlatformTransactionManager.class), null, null, null, 30);
        me = new SysUser(); me.setRole("영업팀"); me.setOrgLevel("TEAM"); me.setOrgUnitCd("T_SALES_LOCAL"); me.setOrgDeptCd("D_INST_SALES");
        when(users.selectByEmpNo("test")).thenReturn(me);
        target = new BidTarget(); target.setKindCd("GOAL"); target.setTargetYear(2026); target.setTargetNo(1);
        setter = new GoalSetter(); setter.setTargetNo(1); setter.setTeamCd("T_SALES_PUBLIC"); setter.setTeamName("가상 팀"); setter.setDeptName("가상 부서");
        when(mapper.selectGoalSetters(2026, "inst")).thenReturn(Collections.singletonList(setter));
    }
    @Test public void 설정_팀이_다르면_쓰기403_승인시409() {
        try { service.requireExistingGoalTeam("test", "inst", target); fail(); }
        catch (ApiException e) { assertEquals(403, e.getStatus()); }
        try { service.requireExistingGoalTeamAtApprove("test", "inst", target); fail(); }
        catch (ApiException e) { assertEquals(409, e.getStatus()); }
    }
    @Test public void 같은_설정_팀과_영업부장은_통과한다() {
        setter.setTeamCd("T_SALES_LOCAL"); assertTrue(service.mayChangeGoalTeam(me, "inst", target));
        setter.setTeamCd("T_SALES_PUBLIC"); me.setRole("영업부장"); me.setOrgUnitCd(null);
        assertTrue(service.mayChangeGoalTeam(me, "inst", target));
    }
    @Test public void 설정_팀이_없으면_기관_종류로_판정한다() {
        when(mapper.selectGoalSetters(2026, "inst")).thenReturn(Collections.emptyList());
        BankContractInst inst = new BankContractInst(); inst.setType("공기업");
        when(mapper.selectInstitution("inst")).thenReturn(inst);
        assertFalse(service.mayChangeGoalTeam(me, "inst", target));
        inst.setType("지자체"); assertTrue(service.mayChangeGoalTeam(me, "inst", target));
    }
    @Test public void 팀_미배정은_거절하고_관심과_스위치끔은_유지한다() {
        me.setOrgUnitCd(null); assertFalse(service.mayChangeGoalTeam(me, "inst", target));
        target.setKindCd("WATCH"); assertTrue(service.mayChangeGoalTeam(me, "inst", target));
        target.setKindCd("GOAL"); settings.setTeamScope(false); assertTrue(service.mayChangeGoalTeam(me, "inst", target));
    }
}
