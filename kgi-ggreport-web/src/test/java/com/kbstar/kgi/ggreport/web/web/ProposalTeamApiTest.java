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
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 제안팀 구성·배정(12-08) — 부서별 담당 변경 결재·건너뛰기·직접 반영, TASKS 담당 맞추기·낡은 담당 인수, 열람 범위.
 * 준비는 ProposalAssignApiTest 와 같다(L01 가상 시드, ENFORCE, 건 A 진행 중, 김영업 담당). ⚠️ X-Emp-No 는 자기신고다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class ProposalTeamApiTest {

    private static final String SALES = "3918264";
    private static final String SALES2 = "3361829";
    private static final String LEAD = "5047192";
    private static final String CEO = "1290574";
    private static final String IT = "4482971";
    private static final String IT2 = "4907362";
    private static final String IT_OTHER = "6513840";
    private static final String IT_LEAD = "6295038";
    private static final String IT_LEAD_OTHER = "8892046";
    private static final String INST = "nowon";
    private static final String AT = "2026-12-04T00:00:00+09:00";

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
        flushCache();
        MvcResult r = postJson("/preps", SALES, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, AT, SALES, AT);
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, AT);
        flushCache();
    }

    @After
    public void 스위치_복원() {
        settings.setApprovalSkip(false);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult change(String emp, String body) throws Exception {
        return postJson("/bidcases/" + bid + "/proposal-team/changes", emp, body);
    }

    private MvcResult decide(long id, String emp) throws Exception {
        return postJson("/approval-requests/" + id + "/decide", emp, "{\"decision\":\"APPROVE\",\"comment\":\"\"}");
    }

    private int draft(String taskId, String emp) throws Exception {
        return mockMvc.perform(patch("/tasks/" + taskId + "/draft").header("X-Emp-No", emp).header("X-User-Id", "web-user")
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"메모\"}")).andReturn().getResponse().getStatus();
    }

    private static void expect(int status, MvcResult r) throws Exception {
        assertEquals(r.getResponse().getContentAsString(), status, r.getResponse().getStatus());
    }

    private void expectCode(int status, String code, MvcResult r) throws Exception {
        expect(status, r);
        assertEquals(code, json(r).path("detail").path("code").asText());
    }

    private int activeIt(String emp) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID = ? AND EMP_NO = ? AND ACTIVE_YN = 1",
                Integer.class, bid, emp).intValue();
    }

    private void seedIt(String emp) throws Exception {
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT, KIND_CD) VALUES (?, ?, 1, ?, ?, 'IT')",
                bid, emp, SALES, AT);
        flushCache();
    }

    private String task(String team, String assignee) throws Exception {
        jdbc.update("DELETE FROM TASKS WHERE BID_CASE_ID = ? AND TEAM = ?", bid, team);
        String id = "task-pt-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE) VALUES (?, ?, ?, '작성중', ?)", id, bid, team, assignee);
        flushCache();
        return id;
    }

    private String assignee(String taskId) {
        return jdbc.queryForObject("SELECT ASSIGNEE FROM TASKS WHERE TASK_ID = ?", String.class, taskId);
    }

    private static String itChange(String add, String remove, String extra) {
        return "{\"dept_cd\":\"IT\",\"add_emp_nos\":[" + (add == null ? "" : "\"" + add + "\"") + "],\"remove_emp_nos\":["
                + (remove == null ? "" : "\"" + remove + "\"") + "]" + (extra == null ? "" : "," + extra) + "}";
    }

    // ── 전산 담당 ────────────────────────────────────────────────────

    @Test
    public void 처음_배정은_기존_배정_결재이고_배정_뒤_영업은_바꿀_수_없다() throws Exception {
        MvcResult first = change(SALES, itChange(IT, null, null));
        expect(201, first);
        assertEquals("APPROVAL", json(first).path("mode").asText());
        long id = json(first).path("req_id").asLong();
        assertEquals("PROPOSAL_ASSIGN", jdbc.queryForObject("SELECT REQ_TYPE FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id));
        assertEquals(IT_LEAD, jdbc.queryForObject("SELECT APPROVER_EMP_NO FROM BID_PROPOSAL_REQ WHERE REQ_ID = ?", String.class, id));
        expect(200, decide(id, IT_LEAD));
        expectCode(403, "SAME_DEPT_ONLY", change(SALES, itChange(IT2, null, null)));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE = 'DENIED' AND REQ_PATH LIKE ?",
                Integer.class, "%" + bid + "/proposal-team%").intValue());
    }

    @Test
    public void 담당_교대는_전산팀장_결재_뒤_반영되고_작업_담당도_넘어간다() throws Exception {
        seedIt(IT);
        String t = task("전산", "권전산");
        String body = itChange(IT2, IT, "\"reason\":\"교대\"");
        MvcResult r = change(IT, body);
        expect(201, r);
        assertEquals("APPROVAL", json(r).path("mode").asText());
        long id = json(r).path("req_id").asLong();
        java.util.Map<String, Object> row = jdbc.queryForMap("SELECT KIND_CD, APPROVER_EMP_NO, OPEN_KEY FROM BID_PROPOSAL_REQ WHERE REQ_ID = ?", id);
        assertEquals("TEAM_IT", row.get("KIND_CD"));
        assertEquals(IT_LEAD, row.get("APPROVER_EMP_NO"));
        assertEquals(bid + "|T|IT", row.get("OPEN_KEY"));
        expectCode(409, "TEAM_CHANGE_PENDING", change(IT, body));
        expect(403, decide(id, IT_LEAD_OTHER));
        expect(200, decide(id, IT_LEAD));
        assertEquals(0, activeIt(IT));
        assertEquals(1, activeIt(IT2));
        assertEquals("문태양", assignee(t));
        assertEquals(200, draft(t, IT2));
        // 12-08 — 승인 반영이면 요청자가 스스로 빠져도 해제 쪽지를 받고(처리한 본인만 제외), 들어온 사람은 지정 쪽지 한 번
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND CONTENT LIKE '%담당에서 빠졌습니다%'", Integer.class, IT).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND CONTENT LIKE '[IT 배정]%'", Integer.class, IT2).intValue());
    }

    @Test
    public void 전산팀장이_바꾸면_바로_반영된다() throws Exception {
        seedIt(IT);
        MvcResult r = change(IT_LEAD, itChange(IT2, null, null));
        expect(201, r);
        assertEquals("DIRECT", json(r).path("mode").asText());
        assertEquals("LEAD_SELF", jdbc.queryForObject(
                "SELECT CAUSE_CD FROM BID_IT_ASSIGN_LOG WHERE BID_CASE_ID = ? AND ACTION_CD = 'IT_ASSIGN' AND TARGET_EMP_NO = ?", String.class, bid, IT2));
    }

    @Test
    public void 건너뛰기는_스위치가_켜져야_하고_처리자는_전산팀장이다() throws Exception {
        seedIt(IT);
        String body = itChange(IT2, null, "\"reason\":\"보강\",\"skip_approval\":true");
        expectCode(403, "APPROVAL_SKIP_OFF", change(IT, body));
        settings.setApprovalSkip(true);
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS", Integer.class).intValue();
        MvcResult r = change(IT, body);
        expect(201, r);
        assertEquals("AUTO", json(r).path("mode").asText());
        long id = json(r).path("req_id").asLong();
        java.util.Map<String, Object> step = jdbc.queryForMap("SELECT ACTED_BY, COMMENT_TEXT FROM APPROVAL_STEP WHERE REQ_ID = ?", id);
        assertEquals(IT_LEAD, step.get("ACTED_BY"));
        assertEquals(com.kbstar.kgi.ggreport.web.service.TargetChangeService.AUTO_COMMENT, step.get("COMMENT_TEXT"));
        java.util.Map<String, Object> log = jdbc.queryForMap(
                "SELECT ACTOR_EMP_NO, EMP_VERIFIED, CAUSE_CD FROM BID_IT_ASSIGN_LOG WHERE REQ_ID = ? AND ACTION_CD = 'IT_ASSIGN'", id);
        assertEquals(IT_LEAD, log.get("ACTOR_EMP_NO"));
        assertEquals(0, ((Number) log.get("EMP_VERIFIED")).intValue());
        assertEquals("DEMO_SKIP", log.get("CAUSE_CD"));
        // 12-11 사용자 — IT2 배정 쪽지(보낸 사람 = 요청자 IT) + 요청자 결재결과(보낸 사람 = IT_LEAD)
        assertEquals(before + 2, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS", Integer.class).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND CONTENT LIKE '[IT 배정]%'", Integer.class, IT2).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND KIND = '결재결과' AND SENDER = (SELECT NAME FROM USERS WHERE EMP_NO = ?)",
                Integer.class, IT, IT_LEAD).intValue());
    }

    @Test
    public void 다른_팀_사람과_마지막_담당_빼기와_개인정보_사유는_거부() throws Exception {
        seedIt(IT);
        expectCode(400, "OTHER_UNIT", change(IT, itChange(IT_OTHER, null, "\"reason\":\"보강\"")));
        expectCode(400, "NO_ASSIGNEE_LEFT", change(IT, itChange(null, IT, "\"reason\":\"교대\"")));
        expect(422, change(IT, itChange(IT2, null, "\"reason\":\"연락처 010-1234-5678\"")));
    }

    // ── 영업 담당 ────────────────────────────────────────────────────

    @Test
    public void 영업_건너뛰기는_영업팀장_처리로_남고_기록에_DEMO_SKIP() throws Exception {
        settings.setApprovalSkip(true);
        MvcResult r = change(SALES, "{\"dept_cd\":\"SALES\",\"add_emp_nos\":[\"" + SALES2 + "\"],\"reason\":\"보강\",\"skip_approval\":true}");
        expect(201, r);
        assertEquals("AUTO", json(r).path("mode").asText());
        long id = json(r).path("req_id").asLong();
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID = ? AND EMP_NO = ? AND ACTIVE_YN = 1",
                Integer.class, bid, SALES2).intValue());
        java.util.Map<String, Object> log = jdbc.queryForMap(
                "SELECT ACTOR_EMP_NO, EMP_VERIFIED FROM BID_ASSIGN_LOG WHERE BID_CASE_ID = ? AND ACTION_CD = 'ADD'", bid);
        assertEquals(LEAD, log.get("ACTOR_EMP_NO"));
        assertEquals(0, ((Number) log.get("EMP_VERIFIED")).intValue());
        assertTrue(jdbc.queryForObject("SELECT TITLE FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id).startsWith("[시연 자동 승인] "));
        MvcResult h = getAs("/bidcases/" + bid + "/proposal-team/history", SALES);
        expect(200, h);
        boolean found = false;
        for (JsonNode x : json(h).path("items")) {
            if ("SALES".equals(x.path("dept_cd").asText()) && "DEMO_SKIP".equals(x.path("via_cd").asText())) {
                found = true;
            }
        }
        assertTrue(found);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND CONTENT LIKE '[담당자 지정]%' AND SENDER = (SELECT NAME FROM USERS WHERE EMP_NO = ?)", Integer.class, SALES2, LEAD).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND KIND = '결재결과'", Integer.class, SALES).intValue());
    }

    @Test
    public void 영업_결재형은_담당자_변경_결재이고_빠지는_사람이_없으면_작업_담당은_그대로() throws Exception {
        String t = task("영업", "김영업");
        MvcResult r = change(SALES, "{\"dept_cd\":\"SALES\",\"add_emp_nos\":[\"" + SALES2 + "\"],\"reason\":\"보강\"}");
        expect(201, r);
        assertEquals("APPROVAL", json(r).path("mode").asText());
        long id = json(r).path("req_id").asLong();
        assertEquals("ASSIGNEE_CHANGE", jdbc.queryForObject("SELECT REQ_TYPE FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id));
        expect(200, decide(id, LEAD));
        assertEquals("김영업", assignee(t));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND CONTENT LIKE '[담당자 지정]%'", Integer.class, SALES2).intValue());
    }

    // ── 열람 ─────────────────────────────────────────────────────────

    @Test
    public void 대표는_보고_관계없는_전산은_404() throws Exception {
        MvcResult view = getAs("/bidcases/" + bid + "/proposal-team", CEO);
        expect(200, view);
        assertFalse(json(view).has("note"));
        expect(404, getAs("/bidcases/" + bid + "/proposal-team", IT_OTHER));
    }

    @Test
    public void 관심_건은_상세가_404() throws Exception {
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH', ORIGIN_EMP_NO = ? WHERE BID_CASE_ID = ?", SALES, bid);
        flushCache();
        expect(404, getAs("/bidcases/" + bid + "/proposal-team", SALES));
    }

    @Test
    public void 목록은_담당과_빈_부서를_보여_준다() throws Exception {
        MvcResult r = getAs("/proposal-teams", SALES);
        expect(200, r);
        JsonNode row = null;
        for (JsonNode x : json(r).path("items")) {
            if (bid.equals(x.path("bid_case_id").asText())) {
                row = x;
            }
        }
        assertTrue(row != null);
        assertEquals(SALES, row.path("sales").path(0).path("emp_no").asText());
        assertTrue(row.path("vacant_depts").toString(), row.path("vacant_depts").toString().contains("IT"));
        assertTrue(row.path("vacant_depts").toString().contains("DS"));
    }

    // ── 낡은 담당 인수 ───────────────────────────────────────────────

    @Test
    public void 제안팀에_없는_이름이_남은_작업은_지금_담당이_이어받는다() throws Exception {
        seedIt(IT);
        String t = task("전산", "퇴직자");
        assertEquals(200, draft(t, IT));
        assertEquals("권전산", assignee(t));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID = ? AND ACTION_CD = 'TASK_TAKEOVER'",
                Integer.class, bid).intValue());
        assertEquals(403, draft(t, IT2));   // 배정 안 된 사람은 그대로 403
    }
}
