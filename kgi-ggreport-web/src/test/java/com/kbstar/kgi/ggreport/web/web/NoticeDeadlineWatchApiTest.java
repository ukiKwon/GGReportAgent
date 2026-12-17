package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.TestTeams;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** 공식 마감의 적용 대상인 관심 출처 진행 건도 담당 권한·확인·알림 대상이다. */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class NoticeDeadlineWatchApiTest {
    private static final String MEMBER = "3918264", PEER = "7742059", LEAD = "5047192";
    private static final String BID = "deadline-watch-review";
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;

    @Before public void setup() {
        TestTeams.assignLocal(jdbc, MEMBER, PEER, LEAD);
        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO=?, APPROVER_MANUAL=1 WHERE EMP_NO=?", LEAD, MEMBER);
        jdbc.update("UPDATE INSTITUTIONS SET TYPE='지자체', LAST_BID='2022-10-18' WHERE INSTITUTION_ID='jongno'");
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID, BID_SUBJECT_CD) VALUES (?, 'jongno', 'MAIN_BANK')", BID);
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, UPDATED_BY, UPDATED_AT, ORIGIN_CD, ORIGIN_EMP_NO)"
                + " VALUES (?, 'jongno', 'IN_PROGRESS', ?, '2026-12-04T00:00:00+09:00', ?, '2026-12-04T00:00:00+09:00', 'WATCH', ?)", BID, MEMBER, MEMBER, MEMBER);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT)"
                + " VALUES (?, 1, ?, '2026-12-04T00:00:00+09:00', ?, '2026-12-04T00:00:00+09:00')", BID, MEMBER, MEMBER);
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT)"
                + " VALUES (?, ?, 1, ?, '2026-12-04T00:00:00+09:00')", BID, MEMBER, MEMBER);
    }

    private String deadline() { return LocalDate.parse(Times.todayKst()).plusDays(30).toString(); }
    private JsonNode json(MvcResult r) throws Exception {
        return new ObjectMapper().readTree(r.getResponse().getContentAsString());
    }
    private boolean canEdit(String who) throws Exception {
        MvcResult r = mvc.perform(get("/institutions/jongno/notice-rounds").header(Actor.HEADER, who)).andReturn();
        assertEquals(200, r.getResponse().getStatus());
        return json(r).path("can_edit_deadline").asBoolean();
    }
    private MvcResult save(String who, String button) throws Exception {
        return mvc.perform(post("/institutions/jongno/notice-rounds/judgments")
                .header(Actor.HEADER, who).header("X-Screen-Id", "bid_notice").header("X-Button-Id", button)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"round_seq\":null,\"base_rev_no\":0,\"status_cd\":\"DELAYED\",\"opinion\":\"확인용 의견 본문\",\"notice_period\":{\"end_date\":\"" + deadline() + "\"}}"))
                .andReturn();
    }

    @Test public void 관심_건도_배정된_담당자만_마감을_바꾸고_공식_마감에_반영한다() throws Exception {
        assertTrue(canEdit(MEMBER));
        assertFalse(canEdit(PEER));
        MvcResult denied = save(PEER, "save_confirmed");
        assertEquals(403, denied.getResponse().getStatus());
        assertEquals("NOTICE_DEADLINE_FORBIDDEN", json(denied).path("detail").path("code").asText());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM NOTICE_ROUND_LOG WHERE INSTITUTION_ID='jongno'", Integer.class).intValue());
        assertEquals(201, save(MEMBER, "save_confirmed").getResponse().getStatus());
        MvcResult plans = mvc.perform(get("/bidcases/" + BID + "/prep/plan-dates").header(Actor.HEADER, MEMBER)).andReturn();
        assertEquals(plans.getResponse().getContentAsString(), 200, plans.getResponse().getStatus());
        assertEquals(deadline(), json(plans).path("final_submit_due").path("effective_date").asText());
        assertEquals("record", json(plans).path("final_submit_due").path("effective_basis").asText());
    }

    @Test public void 관심_건_팀장도_확인이_필요하고_확인_뒤_담당자에게_알린다() throws Exception {
        MvcResult ask = save(LEAD, "save");
        assertEquals(409, ask.getResponse().getStatus());
        assertEquals("ACTIVE_PREP_CONFIRM_REQUIRED", json(ask).path("detail").path("code").asText());
        MvcResult ok = save(LEAD, "save_confirmed");
        assertEquals(201, ok.getResponse().getStatus());
        assertEquals(1, json(ok).path("notified").asInt());
        String note = jdbc.queryForObject("SELECT CONTENT FROM NOTIFICATIONS WHERE RECIPIENT=? AND CONTENT LIKE '%공고 기간 수정%'", String.class, MEMBER);
        assertFalse(note.contains(deadline()));
        assertFalse(note.contains("확인용 의견 본문"));
    }

    @Test public void 취소된_관심_건은_담당_제한과_확인_알림_대상에서_빠진다() throws Exception {
        jdbc.update("UPDATE BID_PREP SET STATE_CD='CANCELLED' WHERE BID_CASE_ID=?", BID);
        assertTrue(canEdit(PEER));
        MvcResult ok = save(PEER, "save");
        assertEquals(201, ok.getResponse().getStatus());
        assertEquals(0, json(ok).path("notified").asInt());
    }

    @Test public void 금고가_아닌_관심_건은_담당_제한과_확인_알림_대상에서_빠진다() throws Exception {
        jdbc.update("UPDATE BID_CASES SET BID_SUBJECT_CD='CORP_CARD' WHERE BID_CASE_ID=?", BID);
        assertTrue(canEdit(PEER));
        MvcResult ok = save(PEER, "save");
        assertEquals(201, ok.getResponse().getStatus());
        assertEquals(0, json(ok).path("notified").asInt());
    }
}
