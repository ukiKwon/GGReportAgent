package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import org.junit.After;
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

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** 개최일자 협의대상: 날짜와 독립된 개정·권한·감사 계약. */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepConsultApiTest {
    private static final String MEMBER = "3918264", MEMBER2 = "3361829", LEAD = "5047192", IT = "4482971";
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    private final ObjectMapper json = new ObjectMapper();

    @Before public void setup() { openApproval.setForTest(true); TestGoals.seedThisYear(jdbc, "nowon"); }
    @After public void cleanup() { openApproval.setForTest(false); }

    private JsonNode body(MvcResult r) throws Exception { return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)); }
    private int count(String bid) { return jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_CONSULT WHERE BID_CASE_ID=?", Integer.class, bid); }
    private String opened() throws Exception {
        MvcResult created = mvc.perform(post("/preps").header("X-Emp-No", MEMBER).contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"nowon\"}")).andReturn();
        assertEquals(201, created.getResponse().getStatus());
        String bid = body(created).path("bid_case_id").asText();
        MvcResult request = mvc.perform(post("/bidcases/" + bid + "/prep/open-requests").header("X-Emp-No", MEMBER)
                .contentType(MediaType.APPLICATION_JSON).content("{\"emp_nos\":[\"" + MEMBER2 + "\"]}")).andReturn();
        assertEquals(201, request.getResponse().getStatus());
        long req = body(request).path("req_id").asLong();
        assertEquals(200, mvc.perform(post("/approval-requests/" + req + "/decide").header("X-Emp-No", LEAD)
                .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"APPROVE\",\"comment\":null}")).andReturn().getResponse().getStatus());
        return bid;
    }
    private MvcResult save(String bid, String emp, String jsonBody, String button) throws Exception {
        return mvc.perform(put("/bidcases/" + bid + "/prep/consult")
                .header("X-Emp-No", emp).header("X-Screen-Id", "prep_detail").header("X-Button-Id", button)
                .contentType(MediaType.APPLICATION_JSON).content(jsonBody)).andReturn();
    }

    @Test public void 주무부서_메모_저장과_조회_개정_동일값_날짜분리() throws Exception {
        String bid = opened();
        MvcResult first = save(bid, MEMBER2, "{\"consult_target_cd\":\"DEPT\",\"dept_memo\":\"담당 부서 협의\",\"base_rev\":0}", "consult_set");
        assertEquals(200, first.getResponse().getStatus());
        assertTrue(body(first).path("saved").asBoolean());
        assertEquals(1, body(first).path("rev_no").asInt());
        assertEquals(1, count(bid));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=?", Integer.class, bid).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_CONSULT WHERE BID_CASE_ID=? AND CONSULT_TARGET_CD='DEPT' AND DEPT_MEMO='담당 부서 협의' AND BUTTON_ID='consult_set' AND UI_VALID=1", Integer.class, bid).intValue());
        MvcResult same = save(bid, MEMBER2, "{\"consult_target_cd\":\"DEPT\",\"dept_memo\":\"담당 부서 협의\",\"base_rev\":1}", "consult_set");
        assertEquals(200, same.getResponse().getStatus());
        assertFalse(body(same).path("saved").asBoolean());
        assertEquals(1, count(bid));
        MvcResult viewed = mvc.perform(get("/bidcases/" + bid + "/prep/consult").header("X-Emp-No", LEAD)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "consult_open")).andReturn();
        assertEquals(200, viewed.getResponse().getStatus());
        assertEquals("no-store", viewed.getResponse().getHeader("Cache-Control"));
        assertEquals("DEPT", body(viewed).path("consult_target_cd").asText());
        assertFalse(viewed.getResponse().getContentAsString(StandardCharsets.UTF_8).contains(MEMBER2));
    }

    @Test public void 잘못된_값과_타팀은_거부하고_기존_기록은_그대로() throws Exception {
        String bid = opened();
        assertEquals(200, save(bid, MEMBER2, "{\"consult_target_cd\":\"SUB_ALCO\",\"base_rev\":0}", "consult_set").getResponse().getStatus());
        assertEquals(403, save(bid, IT, "{\"consult_target_cd\":\"DEPT\",\"base_rev\":1}", "consult_set").getResponse().getStatus());
        assertEquals(400, save(bid, MEMBER2, "{\"consult_target_cd\":\"UNKNOWN\",\"base_rev\":1}", "consult_set").getResponse().getStatus());
        assertEquals(400, save(bid, MEMBER2, "{\"consult_target_cd\":\"SUB_ALCO\",\"dept_memo\":\"숨김 메모\",\"base_rev\":1}", "consult_set").getResponse().getStatus());
        assertEquals(409, save(bid, MEMBER2, "{\"consult_target_cd\":\"DEPT\",\"base_rev\":0}", "consult_set").getResponse().getStatus());
        assertEquals(400, save(bid, MEMBER2, "{\"consult_target_cd\":\"DEPT\",\"base_rev\":1}", "wrong_button").getResponse().getStatus());
        assertEquals(1, count(bid));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_CONSULT WHERE BID_CASE_ID=? AND CONSULT_TARGET_CD='SUB_ALCO'", Integer.class, bid).intValue());
    }

    @Test public void 협의대상을_비우면_새_개정으로_기록하고_메모도_비운다() throws Exception {
        String bid = opened();
        assertEquals(200, save(bid, MEMBER2, "{\"consult_target_cd\":\"DEPT\",\"dept_memo\":\"선택 메모\",\"base_rev\":0}", "consult_set").getResponse().getStatus());
        MvcResult clear = save(bid, MEMBER2, "{\"consult_target_cd\":null,\"dept_memo\":null,\"base_rev\":1}", "consult_set");
        assertEquals(200, clear.getResponse().getStatus());
        assertEquals(2, body(clear).path("rev_no").asInt());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_CONSULT WHERE BID_CASE_ID=? AND REV_NO=2 AND CONSULT_TARGET_CD IS NULL AND DEPT_MEMO IS NULL", Integer.class, bid).intValue());
    }
}
