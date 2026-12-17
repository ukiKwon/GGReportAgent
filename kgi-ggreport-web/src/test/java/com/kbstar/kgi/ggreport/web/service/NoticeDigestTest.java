package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.domain.*;
import com.kbstar.kgi.ggreport.web.mapper.*;
import com.kbstar.kgi.ggreport.web.support.TestTeams;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.transaction.annotation.*;
import java.util.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(SpringRunner.class) @AppTest @Transactional
public class NoticeDigestTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private NoticeDigestService service;
    @Autowired private NoticeDigestSender sender;
    @Autowired private NotificationCommandService notes;
    @Autowired private InstitutionMapper institutions;
    @Autowired private BidCaseMapper cases;
    @Autowired private NoticeRoundService rounds;
    @Autowired private TermCycleService terms;
    private void record(String id,String type,String status,String date) {
        jdbc.update("UPDATE INSTITUTIONS SET TYPE=?,LAST_BID='2022-10-18' WHERE INSTITUTION_ID=?",type,id);
        jdbc.update("INSERT INTO NOTICE_ROUND (INSTITUTION_ID,ROUND_SEQ,SOURCE_CD,ANCHOR_LAST_BID,OPENED_AT,OPENED_BY) VALUES (?,1,'INST_DATA','2022-10-18','2026-12-16T00:00:00+09:00','3918264')",id);
        jdbc.update("INSERT INTO NOTICE_ROUND_LOG (INSTITUTION_ID,ROUND_SEQ,REV_NO,STATUS_CD,HANDLER_EMP_NO,HANDLER_NAME,SCREEN_ID,BUTTON_ID,HANDLED_AT,NOTICE_START_DATE,OPINION) VALUES (?,1,1,?,'3918264','시험 담당','bid_notice','save','2026-12-16T00:00:00+09:00',?,'쪽지제외비밀의견')",id,status,date);
    }
    @Test public void 기본꺼짐이면_평가와_발송을_실행하지_않는다() {
        int before=jdbc.queryForObject("SELECT COUNT(*) FROM NOTICE_DIGEST_SEND",Integer.class);
        assertEquals(0,service.sweepIfDue()); assertEquals(before,jdbc.queryForObject("SELECT COUNT(*) FROM NOTICE_DIGEST_SEND",Integer.class).intValue());
    }
    @Test public void 제안전기관_미정과_지난담당일_미처리를_모으고_의견은_제외한다() {
        record("jongno","지자체","DELAYED",null);
        record("jung","공공기관","DELAYED","2026-12-01");
        List<NoticeDigestService.Item> found=service.evaluate("2026-12-16");
        NoticeDigestService.Item a=null,b=null;
        for(NoticeDigestService.Item i:found) { if("jongno".equals(i.id))a=i; if("jung".equals(i.id))b=i; }
        assertNotNull(a);assertNotNull(b); assertEquals("미정(지연·재공고 대기)",a.status);assertEquals("미처리",b.status);
        assertEquals("T_SALES_LOCAL",a.team); assertEquals("T_SALES_PUBLIC",b.team);
        assertEquals(Long.valueOf(0),a.checkedDays);
        for(NoticeDigestService.Item i:service.evaluate("2026-12-19")) if("jongno".equals(i.id)) {
            assertEquals(Long.valueOf(3),i.checkedDays);
            assertTrue(NoticeDigestService.body("HEAD:ALL","2026-12-14",Collections.singletonList(i)).contains("(3일 전)"));
        }
        assertFalse(NoticeDigestService.body("HEAD:ALL","2026-12-14",found).contains("쪽지제외비밀의견"));
    }
    @Test public void 팀별활성영업만_받고_부장은_미분류까지_한통_받는다() {
        record("jongno","지자체","DELAYED",null);
        record("jung","분류없음","DELAYED",null);
        SysUserMapper users=mock(SysUserMapper.class); NoticeDigestSender sends=mock(NoticeDigestSender.class);
        SysUser member=user("1111111","영업팀","TEAM","T_SALES_LOCAL");
        SysUser lead=user("2222222","영업팀장","TEAM","T_SALES_LOCAL");
        SysUser head=user("3333333","영업부장","DEPT","D_INST_SALES");
        SysUser inactive=user("4444444","영업팀","TEAM","T_SALES_LOCAL"); inactive.setStatus("INACTIVE");
        SysUser designer=user("5555555","디자이너","TEAM","T_SALES_LOCAL");
        when(users.selectAll()).thenReturn(Arrays.asList(member,lead,head,inactive,designer));
        NoticeDigestService sut=new NoticeDigestService(institutions,cases,rounds,terms,users,sends);
        sut.sweep("2026-12-16");
        verify(sends).send(eq("TEAM:T_SALES_LOCAL"),eq("2026-12-14"),eq(Arrays.asList("1111111","2222222")),anyInt(),argThat(s->s.contains("시험 담당")&&!s.contains("쪽지제외비밀의견")));
        verify(sends).send(eq("HEAD:ALL"),eq("2026-12-14"),eq(Collections.singletonList("3333333")),anyInt(),anyString());
        verifyNoMoreInteractions(sends);
    }
    private SysUser user(String emp,String role,String level,String unit) {
        SysUser u=new SysUser();u.setEmpNo(emp);u.setRole(role);u.setStatus("ACTIVE");u.setOrgLevel(level);u.setOrgUnitCd(unit);u.setOrgDeptCd("D_INST_SALES");return u;
    }
    @Test public void 긴목록은_건수와_생략수를_보이고_같은기관은_한줄이다() {
        List<NoticeDigestService.Item> list=new ArrayList<>();
        for(int x=0;x<55;x++){NoticeDigestService.Item i=new NoticeDigestService.Item();i.name="기관"+x;i.status="미정";list.add(i);}
        String body=NoticeDigestService.body("HEAD:ALL","2026-12-14",list);
        assertTrue(body.contains("55곳"));assertTrue(body.contains("외 5곳"));
        assertNotEquals(NoticeDigestSender.noteId("TEAM:A","2026-12-14","1111111"),NoticeDigestSender.noteId("TEAM:A","2026-12-14","2222222"));
    }
    @Test @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public void 일부수신자실패시_claim과_앞선쪽지도_롤백한다() {
        String scope="TEST:ROLLBACK",week="2026-12-14";
        String first=NoticeDigestSender.noteId(scope,week,"1111111"),second=NoticeDigestSender.noteId(scope,week,"2222222");
        try {
            notes.createFixed(second,"2222222","공고주간안내","기존");
            try {sender.send(scope,week,Arrays.asList("1111111","2222222"),1,"본문");fail();}catch(DuplicateKeyException expected){}
            assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM NOTICE_DIGEST_SEND WHERE SCOPE_CD=?",Integer.class,scope).intValue());
            assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE NOTIFICATION_ID=?",Integer.class,first).intValue());
            jdbc.update("DELETE FROM NOTIFICATIONS WHERE NOTIFICATION_ID=?",second);
            assertEquals(2,sender.send(scope,week,Arrays.asList("1111111","2222222"),1,"재시도"));
            try {sender.send(scope,week,Collections.singletonList("3333333"),1,"변경된 구성");fail();}catch(DuplicateKeyException expected){}
            assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE NOTIFICATION_ID IN (?,?)",Integer.class,first,second).intValue());
        } finally {
            jdbc.update("DELETE FROM NOTICE_DIGEST_SEND WHERE SCOPE_CD=?",scope);
            jdbc.update("DELETE FROM NOTIFICATIONS WHERE NOTIFICATION_ID IN (?,?)",first,second);
        }
    }
}
