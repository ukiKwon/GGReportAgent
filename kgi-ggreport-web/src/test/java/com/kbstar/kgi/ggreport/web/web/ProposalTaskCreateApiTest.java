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
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 178·179 — 작업함 작업 생성 = 제안서 담당자 배정 반영(승인·시연 건너뛰기·팀장 직접), 개설 때는 만들지 않는다.
 * 관심 건의 배정 시도는 안쪽 사람 409 WATCH_GOAL_REQUIRED·바깥 사람 404(goal_request 없음). 빈 담당 칸 선점은 그 건의 제안팀만(security F1).
 * 준비·등장인물은 ProposalAssignApiTest 와 같다. ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class ProposalTaskCreateApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String IT = "4482971";
    private static final String IT_LEAD = "6295038";
    private static final String IT_LEAD_OTHER = "8892046";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";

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
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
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

    private MvcResult requestAssign(String actor, String target, String extra) throws Exception {
        return postJson("/bidcases/" + bid + "/proposal-assignees/requests", actor,
                "{\"emp_no\":\"" + target + "\"" + (extra == null ? "" : "," + extra) + "}");
    }

    private long created(MvcResult r) throws Exception {
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        return json(r).path("req_id").asLong();
    }

    private MvcResult decide(long id, String emp, String decision) throws Exception {
        return postJson("/approval-requests/" + id + "/decide", emp,
                "{\"decision\":\"" + decision + "\",\"comment\":\"" + ("REJECT".equals(decision) ? "사유" : "") + "\"}");
    }

    private int tasks() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID = ?", Integer.class, bid).intValue();
    }

    private List<String> teams() {
        return jdbc.queryForList("SELECT TEAM FROM TASKS WHERE BID_CASE_ID = ? ORDER BY TEAM", String.class, bid);
    }

    private int startLogs() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID = ? AND EVENT_CD = 'WRITE_START_ASSIGN'", Integer.class, bid).intValue();
    }

    private String taskId(String team) {
        return jdbc.queryForObject("SELECT TASK_ID FROM TASKS WHERE BID_CASE_ID = ? AND TEAM = ?", String.class, bid, team);
    }

    // ── 178 ──────────────────────────────────────────────────────────

    @Test
    public void T1_개설해도_작업이_없고_요청만_하거나_반려해도_없다() throws Exception {
        assertEquals(0, tasks());
        long id = created(requestAssign(SALES, IT, null));
        assertEquals(0, tasks());
        assertEquals(200, decide(id, IT_LEAD, "REJECT").getResponse().getStatus());
        assertEquals(0, tasks());
        assertEquals(0, startLogs());
    }

    @Test
    public void T2_T3_IT_배정_승인이면_영업_전산_작업이_생기고_이력_1줄_디자이너_배정은_디자이너만_더한다() throws Exception {
        long id = created(requestAssign(SALES, IT, null));
        assertEquals(200, decide(id, IT_LEAD, "APPROVE").getResponse().getStatus());
        assertEquals(java.util.Arrays.asList("영업", "전산"), teams());
        assertEquals(1, startLogs());
        java.util.Map<String, Object> log = jdbc.queryForMap("SELECT ACTOR_EMP_NO, REQ_ID, FROM_STATE, TO_STATE, EMP_VERIFIED FROM BID_PREP_LOG WHERE BID_CASE_ID = ? AND EVENT_CD = 'WRITE_START_ASSIGN'", bid);
        assertEquals(IT_LEAD, log.get("ACTOR_EMP_NO"));   // 결재 경로의 행위자 = 결재자
        assertEquals(id, ((Number) log.get("REQ_ID")).longValue());
        assertEquals(log.get("FROM_STATE"), log.get("TO_STATE"));   // 상태는 그대로
        assertEquals("IN_PROGRESS", jdbc.queryForObject("SELECT STATE_CD FROM BID_PREP WHERE BID_CASE_ID = ?", String.class, bid));
        String sales = taskId("영업");
        for (java.util.Map<String, Object> t : jdbc.queryForList("SELECT TASK_ID, STATUS, ASSIGNEE FROM TASKS WHERE BID_CASE_ID = ?", bid)) {
            assertEquals("대기", t.get("STATUS"));
            assertEquals(null, t.get("ASSIGNEE"));
            assertTrue(t.get("TASK_ID").toString().startsWith("task-"));
        }
        long ds = created(requestAssign(SALES, DESIGNER, null));
        assertEquals(200, decide(ds, LEAD, "APPROVE").getResponse().getStatus());
        assertEquals(java.util.Arrays.asList("디자이너", "영업", "전산"), teams());
        assertEquals(1, startLogs());
        assertEquals(sales, taskId("영업"));
    }

    @Test
    public void T4_디자이너_먼저_팀장_직접_배정이면_영업_디자이너_작업_이력의_요청_번호는_없다() throws Exception {
        MvcResult direct = requestAssign(LEAD, DESIGNER, null);
        assertEquals(direct.getResponse().getContentAsString(), 201, direct.getResponse().getStatus());
        assertEquals(java.util.Arrays.asList("디자이너", "영업"), teams());
        assertEquals(1, startLogs());
        assertEquals(null, jdbc.queryForObject("SELECT REQ_ID FROM BID_PREP_LOG WHERE BID_CASE_ID = ? AND EVENT_CD = 'WRITE_START_ASSIGN'", Long.class, bid));
    }

    @Test
    public void T5_시연_건너뛰기_이력_행위자는_결재자이고_확인되지_않은_행위다() throws Exception {
        settings.setApprovalSkip(true);
        MvcResult r = requestAssign(SALES, IT, "\"skip_approval\":true");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        assertEquals(java.util.Arrays.asList("영업", "전산"), teams());
        java.util.Map<String, Object> log = jdbc.queryForMap("SELECT ACTOR_EMP_NO, EMP_VERIFIED FROM BID_PREP_LOG WHERE BID_CASE_ID = ? AND EVENT_CD = 'WRITE_START_ASSIGN'", bid);
        assertEquals(IT_LEAD, log.get("ACTOR_EMP_NO"));   // 요청자(SALES)가 아니라 결재자
        assertEquals(0, ((Number) log.get("EMP_VERIFIED")).intValue());
    }

    @Test
    public void T8_마지막_IT를_해제해도_작업_행은_남고_다시_배정하면_같은_작업을_이어_쓴다() throws Exception {
        long id = created(requestAssign(SALES, IT, null));
        assertEquals(200, decide(id, IT_LEAD, "APPROVE").getResponse().getStatus());
        String it = taskId("전산");
        assertEquals(200, mockMvc.perform(delete("/bidcases/" + bid + "/proposal-assignees/" + IT).header("X-Emp-No", SALES)).andReturn().getResponse().getStatus());
        assertEquals(it, taskId("전산"));
        assertEquals(null, jdbc.queryForObject("SELECT ASSIGNEE FROM TASKS WHERE TASK_ID = ?", String.class, it));
        long again = created(requestAssign(SALES, IT, null));
        assertEquals(200, decide(again, IT_LEAD, "APPROVE").getResponse().getStatus());
        assertEquals(it, taskId("전산"));
        assertEquals(2, tasks());
        assertEquals(1, startLogs());
    }

    // ── 179·security F2 ──────────────────────────────────────────────

    @Test
    public void T17_관심_건_배정_시도는_안쪽_사람_409_WATCH_GOAL_REQUIRED_바깥_사람_404이고_바깥에는_goal_request가_없다() throws Exception {
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH', ORIGIN_EMP_NO = ? WHERE BID_CASE_ID = ?", SALES, bid);
        flushCache();
        MvcResult in = requestAssign(SALES, IT, null);
        assertEquals(in.getResponse().getContentAsString(), 409, in.getResponse().getStatus());
        JsonNode d = json(in).path("detail");
        assertEquals("WATCH_GOAL_REQUIRED", d.path("code").asText());
        assertEquals("NONE", d.path("goal_request").asText());
        assertTrue(d.path("can_request_goal").asBoolean());
        String mode = d.path("goal_change_mode").asText();   // 179 — 팝업 단추 글자용. 기존 목표 전환 판정(directGoal)과 같은 값
        assertTrue(mode, "DIRECT".equals(mode) || "APPROVAL".equals(mode));
        String raw = in.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse("사번·결재 번호가 본문에 없다", raw.contains(IT_LEAD) || raw.contains("req_id"));
        MvcResult out = requestAssign(IT, IT, null);
        assertEquals(404, out.getResponse().getStatus());
        assertFalse(out.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("goal_request"));
        assertEquals(0, tasks());
    }

    // ── security F1 ──────────────────────────────────────────────────

    @Test
    public void F1_빈_담당_칸은_그_건의_제안팀만_선점하고_다른_건의_전산팀원은_403() throws Exception {
        long id = created(requestAssign(SALES, IT, null));
        assertEquals(200, decide(id, IT_LEAD, "APPROVE").getResponse().getStatus());
        String it = taskId("전산");
        assertEquals(403, draft(it, IT_LEAD_OTHER));   // 전산팀장 자격이어도 이 건 제안팀이 아니면 빈 담당 칸을 못 가진다
        assertEquals(null, jdbc.queryForObject("SELECT ASSIGNEE FROM TASKS WHERE TASK_ID = ?", String.class, it));
        assertNotEquals(403, draft(it, IT));   // 이 건 활성 IT 배정자는 선점한다
    }

    private int draft(String taskId, String emp) throws Exception {
        return mockMvc.perform(patch("/tasks/" + taskId + "/draft").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"x\"}").header("X-User-Id", "dave").header("X-Emp-No", emp)).andReturn().getResponse().getStatus();
    }
}
