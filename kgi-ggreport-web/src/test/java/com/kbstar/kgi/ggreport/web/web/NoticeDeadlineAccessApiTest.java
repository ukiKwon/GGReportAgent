package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.*;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.*;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@RunWith(SpringRunner.class) @AppTest @Transactional
public class NoticeDeadlineAccessApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    private static final String MEMBER="3918264", PEER="7742059", LEAD="5047192", HEAD="2674805", OTHER="2189346";
    @Before public void setup() {
        TestTeams.assignLocal(jdbc, MEMBER, PEER, LEAD);
        TestTeams.assign(jdbc, TestTeams.PUBLIC, OTHER);
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD='D_INST_SALES' WHERE EMP_NO=?", HEAD);
        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO=?, APPROVER_MANUAL=1 WHERE EMP_NO=?", LEAD, MEMBER);
        jdbc.update("UPDATE INSTITUTIONS SET TYPE='지자체', LAST_BID='2022-10-18' WHERE INSTITUTION_ID='jongno'");
    }
    private String date() { return LocalDate.parse(Times.todayKst()).plusDays(30).toString(); }
    private MvcResult save(String who, int rev, String period) throws Exception {
        String body="{\"round_seq\":"+(rev==0?"null":"1")+",\"base_rev_no\":"+rev+",\"status_cd\":\"DELAYED\",\"opinion\":\"확인 "+rev+"\""+(period==null?"":",\"notice_period\":"+period)+"}";
        return mvc.perform(post("/institutions/jongno/notice-rounds/judgments").header(Actor.HEADER,who)
            .header("X-Screen-Id","bid_notice").header("X-Button-Id","save_confirmed")
            .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }
    private void assigned() {
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID,INSTITUTION_ID,STATE_CD,CONFIRMED_BY,CONFIRMED_AT,UPDATED_BY,UPDATED_AT) VALUES ('deadline-case','jongno','IN_PROGRESS',?,'2026-12-04T00:00:00+09:00',?,'2026-12-04T00:00:00+09:00')",MEMBER,MEMBER);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID,GROUP_VER,CREATED_BY,CREATED_AT,UPDATED_BY,UPDATED_AT) VALUES ('deadline-case',1,?,'2026-12-04T00:00:00+09:00',?,'2026-12-04T00:00:00+09:00')",MEMBER,MEMBER);
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID,EMP_NO,ACTIVE_YN,ASSIGNED_BY,ASSIGNED_AT) VALUES ('deadline-case',?,1,?,'2026-12-04T00:00:00+09:00')",MEMBER,MEMBER);
    }
    private boolean flag(String who) throws Exception {
        MvcResult r=mvc.perform(get("/institutions/jongno/notice-rounds").header(Actor.HEADER,who)).andReturn();
        assertEquals(200,r.getResponse().getStatus());
        return new ObjectMapper().readTree(r.getResponse().getContentAsString()).path("can_edit_deadline").asBoolean();
    }
    @Test public void 같은팀_동료도_마감변경은_거부하고_상태의견은_보존한다() throws Exception {
        assigned(); assertTrue(flag(MEMBER)); assertFalse(flag(PEER));
        assertEquals(403,save(PEER,0,"{\"end_date\":\""+date()+"\"}").getResponse().getStatus());
        assertEquals(201,save(PEER,0,null).getResponse().getStatus());
        assertEquals(201,save(MEMBER,1,"{\"end_date\":\""+date()+"\"}").getResponse().getStatus());
        assertEquals(403,save(PEER,2,"{}").getResponse().getStatus());
        assertEquals(403,save(PEER,2,"{\"end_tbd\":true}").getResponse().getStatus());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM NOTICE_ROUND_LOG WHERE INSTITUTION_ID='jongno'",Integer.class).intValue());
    }
    @Test public void 담당팀장과부장도_마감을_변경한다() throws Exception {
        assigned(); assertTrue(flag(LEAD)); assertTrue(flag(HEAD));
        assertEquals(201,save(LEAD,0,"{\"end_date\":\""+date()+"\"}").getResponse().getStatus());
        assertEquals(201,save(HEAD,1,"{\"end_tbd\":true}").getResponse().getStatus());
    }
    @Test public void 미배정기관은_소관팀만_허용한다() throws Exception {
        assertTrue(flag(PEER)); assertFalse(flag(OTHER));
        assertEquals(403,save(OTHER,0,"{\"end_tbd\":true}").getResponse().getStatus());
        assertEquals(201,save(PEER,0,"{\"end_date\":\""+date()+"\"}").getResponse().getStatus());
    }
}
