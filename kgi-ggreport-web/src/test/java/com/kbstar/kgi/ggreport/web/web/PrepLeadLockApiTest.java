package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 12-11 ⑬ⓑ [제안 준비완료] 구간 잠금(PrepLeadLock). 준비는 PrepProposalReopenApiTest 와 같다(복사).
 * 등장인물(가상): 김영업 3918264(담당 영업)·영업팀장 5047192·권전산 4482971(IT)·전산팀장 6295038.
 * 이 클래스는 @Transactional 한 트랜잭션이라 실패 뒤 앞서 쓴 행이 남을 수 있다 — 필요하면 되돌려 놓고 본다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepLeadLockApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String IT = "4482971";
    private static final String IT_LEAD = "6295038";
    private static final String INST = "nowon";
    private static final String TID = "task-ps-lock-1";
    private static final String IT_TID = "task-ps-lock-it-1";
    private static final String DUE = "2026-12-20";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private BidTargetSettings settings;
    private final ObjectMapper om = new ObjectMapper();
    private String bid;

    @Before
    public void 준비() throws Exception {
        TestGoals.seedThisYear(jdbc, INST);
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        settings.setApprovalSkip(false);
        flushCache();
        MvcResult r = postJson("/preps", SALES, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(body(r), 201, status(r));
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        ready();
    }

    @After
    public void 정리() {
        settings.setApprovalSkip(false);
    }

    // ── 도우미 ─────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)); }
    private String body(MvcResult r) throws Exception { return r.getResponse().getContentAsString(StandardCharsets.UTF_8); }
    private int status(MvcResult r) { return r.getResponse().getStatus(); }
    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }
    private String code(MvcResult r) throws Exception { return json(r).path("detail").path("code").asText(); }
    private String reason(MvcResult r) throws Exception { return json(r).path("detail").path("lock_reason").asText(); }

    private MvcResult postJson(String path, String emp, String b) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(b).header("X-Emp-No", emp)).andReturn();
    }

    private String prepPath() { return "/bidcases/" + bid + "/prep"; }

    private MvcResult submit() throws Exception {
        return mockMvc.perform(post(prepPath() + "/proposal-submit").contentType(MediaType.APPLICATION_JSON).content("{}")
                .header("X-Emp-No", SALES).header("X-Screen-Id", "prep_detail").header("X-Button-Id", "proposal_submit")).andReturn();
    }

    private MvcResult reopen() throws Exception {
        return mockMvc.perform(post(prepPath() + "/proposal-submit/reopen").contentType(MediaType.APPLICATION_JSON)
                .content("{\"section_cd\":\"PROPOSAL\",\"reason\":\"서류 오기\"}")
                .header("X-Emp-No", SALES).header("X-Screen-Id", "prep_detail").header("X-Button-Id", "proposal_reopen")).andReturn();
    }

    private long created(MvcResult r) throws Exception {
        assertEquals(body(r), 201, status(r));
        return json(r).path("req_id").asLong();
    }

    private MvcResult decide(long id, String decision, String comment) throws Exception {
        return postJson("/approval-requests/" + id + "/decide", LEAD, "{\"decision\":\"" + decision + "\",\"comment\":\"" + comment + "\"}");
    }

    private MvcResult planDate(String emp, String step, String day, int baseRev) throws Exception {
        return mockMvc.perform(put(prepPath() + "/plan-dates/" + step).contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + day + "\",\"base_rev\":" + baseRev + "}").header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_set")).andReturn();
    }

    /** 작성기한(PROPOSAL) 고치기 — 잠금 판정용 대표 쓰기. */
    private MvcResult due() throws Exception { return planDate(SALES, "PROPOSAL", "2026-12-21", 1); }

    private MvcResult boardCheck(String col) throws Exception {
        return mockMvc.perform(put(prepPath() + "/board-checks/" + col).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mark_cd\":\"DONE\",\"base_rev\":0}").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check")).andReturn();
    }

    private JsonNode ps() throws Exception {
        MvcResult d = mockMvc.perform(get(prepPath()).header("X-Emp-No", SALES)).andReturn();
        assertEquals(body(d), 200, status(d));
        return json(d).path("proposal_submit");
    }

    private MvcResult itReopen() throws Exception {
        return mockMvc.perform(post("/tasks/" + IT_TID + "/reopen").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"보완\"}")
                .header("X-User-Id", "web-user").header("X-Emp-No", IT_LEAD)
                .header("X-Screen-Id", "task_work").header("X-Button-Id", "task_reopen")).andReturn();
    }

    private int dateNotes() {
        return count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=? AND CONTENT LIKE '[일정 변경]%'", LEAD);
    }

    /** 빠진 과정이 하나도 없는 상태 + 승인 끝난 전산 작업. */
    private void ready() throws Exception {
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'WRITING' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BOARD_MATERIAL (BID_CASE_ID, INSTITUTION_ID, BOARD_YEAR, STATUS_CD, RESULT_CD, FORM_ID, FORM_VER,"
                        + " CUR_SNAP, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, ?, 2026, 'CONFIRMED', 'PASSED', 'default_doc', 0, 0, ?, ?, ?, ?)",
                bid, INST, SALES, "2026-12-05T00:00:00+09:00", SALES, "2026-12-05T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT, REQ_ID) VALUES (?,?,?,?,?,?,NULL)",
                bid, IT, "IT", 1, SALES, "2026-12-05T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, PREV_PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,"
                        + " SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, DATE_TBD_YN) VALUES (?,?,?,?,?,NULL,?,?,0,?,?,0,?,0)",
                bid, "PROPOSAL", 1, "TARGET", DUE, SALES, "김영업", "prep_detail", "plan_set", "2026-12-05T00:00:00+09:00");
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE, FINAL_APPROVER) VALUES (?,?,?,?,?,?)",
                TID, bid, "디자이너", "최종완료", "박디자이너", "표부장");
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE) VALUES (?,?,?,?,?)", IT_TID, bid, "전산", "2차완료", "권전산");
        for (int sort = 1; sort <= 2; sort++) {
            jdbc.update("INSERT INTO BID_PREP_DOC_ITEM (BID_CASE_ID, SORT_NO, DOC_NAME, KIND_CD, CREATED_BY, CREATED_AT, CHECKED_YN) VALUES (?,?,?,?,?,?,?)",
                    bid, sort, "가상 서류 " + sort, "REQ", SALES, "2026-12-05T00:00:00+09:00", 1);
        }
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, "PROP_APPR", "가상.pdf", "pdf", 10, "0000000000000000000000000000000000000000000000000000000000000000",
                "dddddddddddddddddddddddddddddd03", "CHECKED", 1, SALES, "2026-12-05T00:00:00+09:00", 0);
        flushCache();
    }

    // ── 시험 ───────────────────────────────────────────────

    @Test
    public void L1_결재_중에는_작성기한_첨부삭제_현황칸이_409_CHECK_PENDING() throws Exception {
        created(submit());
        MvcResult d = due();
        assertEquals(body(d), 409, status(d));
        assertEquals("LEAD_LOCKED", code(d));
        assertEquals("CHECK_PENDING", reason(d));
        long aid = jdbc.queryForObject("SELECT ATTACH_ID FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD='PROP_APPR'", Long.class, bid);
        MvcResult v = postJson(prepPath() + "/attachments/" + aid + "/void", SALES, "{}");
        assertEquals(body(v), 409, status(v));
        assertEquals("LEAD_LOCKED", code(v));
        MvcResult c = boardCheck("SUBMIT_MONITOR");
        assertEquals(body(c), 409, status(c));
        assertEquals("LEAD_LOCKED", code(c));
    }

    @Test
    public void L1b_제출서류_목록의_import_블록은_잠금을_잠금_읽기_없이_판정한다() throws Exception {
        MvcResult r0 = mockMvc.perform(get(prepPath() + "/submit-docs").header("X-Emp-No", SALES)).andReturn();
        assertEquals(body(r0), 200, status(r0));
        assertTrue(json(r0).path("import").path("block_reason").isNull());
        created(submit());
        MvcResult r = mockMvc.perform(get(prepPath() + "/submit-docs").header("X-Emp-No", SALES)).andReturn();
        assertEquals(body(r), 200, status(r));
        JsonNode imp = json(r).path("import");
        assertFalse(imp.path("can_import").asBoolean());
        if (json(r).path("can_edit").asBoolean()) {
            assertEquals("LEAD_LOCKED", imp.path("block_reason").asText());
            assertEquals("CHECK_PENDING", imp.path("lock_reason").asText());
        }
    }

    @Test
    public void L2_결재_중_개최일은_열려_있고_결재자에게_쪽지_한_통_값은_싣지_않는다() throws Exception {
        created(submit());
        int before = dateNotes();
        MvcResult r = planDate(SALES, "FIN_COMMITTEE", "2027-01-15", 0);
        assertEquals(body(r), 200, status(r));
        assertTrue(json(r).path("saved").asBoolean());
        assertEquals(before + 1, dateNotes());
        assertEquals(0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE CONTENT LIKE '[일정 변경]%' AND CONTENT LIKE '%2027%'"));
        MvcResult pt = boardCheck("PT");
        assertEquals(body(pt), 200, status(pt));
        assertEquals("현황표 PT 칸은 쪽지가 없다", before + 1, dateNotes());
        JsonNode s = ps();
        assertTrue(s.path("lead_locked").asBoolean());
        assertEquals("CHECK_PENDING", s.path("lead_lock_reason").asText());
        assertTrue(s.path("lead_lock_editable").toString().contains("\"PT\""));
    }

    @Test
    public void L3_상신을_취소하면_풀린다() throws Exception {
        long id = created(submit());
        assertEquals(200, status(postJson("/approval-requests/" + id + "/cancel", SALES, "{}")));
        MvcResult r = due();
        assertEquals(body(r), 200, status(r));
        JsonNode s = ps();
        assertFalse(s.path("lead_locked").asBoolean());
        assertTrue(s.path("lead_lock_reason").isNull());
        assertEquals(0, s.path("lead_lock_editable").size());
    }

    @Test
    public void L4_반려하면_풀린다() throws Exception {
        long id = created(submit());
        assertEquals(200, status(decide(id, "REJECT", "보완 필요")));
        MvcResult r = due();
        assertEquals(body(r), 200, status(r));
    }

    @Test
    public void L5_L6_확인_뒤_CHECKED_확정_취소_중_REOPEN_PENDING_취소_승인하면_풀린다() throws Exception {
        long id = created(submit());
        assertEquals(200, status(decide(id, "APPROVE", "")));
        assertEquals("CHECKED", reason(due()));
        long re = created(reopen());
        assertEquals("REOPEN_PENDING", reason(due()));
        assertEquals(200, status(decide(re, "REJECT", "사유 부족")));
        assertEquals("CHECKED", reason(due()));
        long re2 = created(reopen());
        assertEquals(200, status(decide(re2, "APPROVE", "")));
        MvcResult r = due();
        assertEquals(body(r), 200, status(r));
    }

    @Test
    public void L7_비담당에게는_잠금_상태를_알리지_않고_403() throws Exception {
        created(submit());
        MvcResult r = planDate(IT, "PROPOSAL", "2026-12-21", 1);
        assertEquals(body(r), 403, status(r));
        assertFalse(body(r), body(r).contains("LEAD_LOCKED"));
    }

    @Test
    public void L10_전산_승인_취소는_결재_중_SUBMIT_PENDING_확인_뒤_ALREADY_SUBMITTED() throws Exception {
        long id = created(submit());
        MvcResult p = itReopen();
        assertEquals(body(p), 409, status(p));
        assertEquals("SUBMIT_PENDING", code(p));
        assertEquals(200, status(decide(id, "APPROVE", "")));
        MvcResult a = itReopen();
        assertEquals(body(a), 409, status(a));
        assertEquals("ALREADY_SUBMITTED", code(a));
    }

    @Test
    public void L11_결재_중에도_전산_배정_해제는_되고_담당_0명이면_승인이_막힌다() throws Exception {
        long id = created(submit());
        MvcResult del = mockMvc.perform(delete("/bidcases/" + bid + "/it-assignees/" + IT).header("X-Emp-No", SALES)).andReturn();
        assertEquals(body(del), 200, status(del));
        MvcResult no = decide(id, "APPROVE", "");
        assertEquals(body(no), 409, status(no));
        assertTrue(body(no), body(no).contains("PROPOSAL_ASSIGNEE"));
        jdbc.update("UPDATE APPROVAL_STEP SET STATUS = 'PENDING', ACTED_BY = NULL, ACTED_AT = NULL WHERE REQ_ID = ?", id);
        jdbc.update("UPDATE APPROVAL_REQUEST SET STATUS = 'PENDING', DECIDED_AT = NULL, RESULT_NOTE = NULL WHERE REQ_ID = ?", id);
        jdbc.update("UPDATE BID_IT_ASSIGNMENT SET ACTIVE_YN = 1 WHERE BID_CASE_ID = ? AND EMP_NO = ?", bid, IT);
        flushCache();
        MvcResult ok = decide(id, "APPROVE", "");
        assertEquals(body(ok), 200, status(ok));
    }
}
