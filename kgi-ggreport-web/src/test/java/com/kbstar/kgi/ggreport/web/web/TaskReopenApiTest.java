package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Collections;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 영업 작업 승인 뒤 잠금·[승인 취소](사용자 12-08). 시드(009, 가상): 김영업 3918264(영업팀) · 이영업 5047192(영업팀장) · 박영업 2674805(영업부장) ·
 * 박디자이너 7130526 · 권전산 4482971(전산팀) · 6295038(전산팀장). ⚠️ X-Emp-No 는 자기신고 — 고정하는 것은 업무 규칙이다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class TaskReopenApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String DESIGNER = "7130526";
    private static final String IT_LEAD = "6295038";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    private final ObjectMapper json = new ObjectMapper();

    private String bid;
    private String sales;
    private String it;
    private String k;

    @Before
    public void 승인된_영업_작업() {
        k = UUID.randomUUID().toString().substring(0, 8);
        bid = "bc-ro-" + k;
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", bid, "nowon");
        sales = "task-ro-s-" + k;
        it = "task-ro-i-" + k;
        task(sales, "영업", "2차완료", "김영업");
        task(it, "전산", "2차완료", "권전산");
    }

    // ── 도우미 ──────────────────────────────────────────────────────

    private void task(String id, String team, String status, String assignee) {
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE) VALUES (?,?,?,?,?)", id, bid, team, status, assignee);
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String emp) {
        b.header("X-User-Id", "web-user");
        if (emp != null) {
            b.header("X-Emp-No", emp);
        }
        return b;
    }

    private MockHttpServletResponse reopen(String taskId, String emp, String reason) throws Exception {
        String body = reason == null ? "{}" : json.writeValueAsString(Collections.singletonMap("reason", reason));
        return mockMvc.perform(as(MockMvcRequestBuilders.post("/tasks/" + taskId + "/reopen"), emp)
                .header("X-Screen-Id", "task_work").header("X-Button-Id", "task_reopen")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
    }

    private JsonNode state(String taskId, String emp) throws Exception {
        MockHttpServletResponse r = mockMvc.perform(as(MockMvcRequestBuilders.get("/tasks/" + taskId + "/approval-state"), emp))
                .andReturn().getResponse();
        assertEquals(200, r.getStatus());
        return json.readTree(r.getContentAsString(StandardCharsets.UTF_8));
    }

    private MockHttpServletResponse draft(String taskId, String emp) throws Exception {
        return mockMvc.perform(as(MockMvcRequestBuilders.patch("/tasks/" + taskId + "/draft"), emp)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"메모\"}")).andReturn().getResponse();
    }

    private String code(MockHttpServletResponse r) throws Exception {
        return json.readTree(r.getContentAsString(StandardCharsets.UTF_8)).path("detail").path("code").asText();
    }

    private String status(String id) {
        return jdbc.queryForObject("SELECT STATUS FROM TASKS WHERE TASK_ID=?", String.class, id);
    }

    private int count(String sql, Object... a) {
        return jdbc.queryForObject(sql, Integer.class, a);
    }

    private int acts(String outcome) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TASK_REOPEN' AND OUTCOME=? AND TASK_CD='TEAM_SALES'", bid, outcome);
    }

    private int itActs(String outcome) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TASK_REOPEN' AND OUTCOME=? AND TASK_CD='TEAM_IT'", bid, outcome);
    }

    private int submit(String taskId, String emp) throws Exception {
        return mockMvc.perform(as(MockMvcRequestBuilders.post("/tasks/" + taskId + "/submit"), emp)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus();
    }

    private int approve(String taskId, String emp) throws Exception {
        return mockMvc.perform(as(MockMvcRequestBuilders.post("/tasks/" + taskId + "/approve"), emp)
                .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":true,\"comment\":\"\"}")).andReturn().getResponse().getStatus();
    }

    private int designCalls(String designTask) {
        return count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=? AND CONTENT LIKE '[디자인 작업 요청]%'", designTask, DESIGNER);
    }

    // ── 전산 [승인 취소](12-11 ⑬) ───────────────────────────────────

    @Test
    public void 전산팀장이_취소하면_작성중이_되고_담당에게_쪽지_감사는_TEAM_IT() throws Exception {
        int before = count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=?", it, "권전산");
        JsonNode s = state(it, IT_LEAD);
        assertTrue(s.path("can_reopen").asBoolean());
        assertEquals("APPROVED", s.path("lock_code").asText());
        assertEquals("NOT_ALLOWED", state(it, LEAD).path("reopen_block").asText());
        assertEquals(200, reopen(it, IT_LEAD, "보완").getStatus());
        assertEquals("작성중", status(it));
        assertEquals(before + 1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=?", it, "권전산"));
        assertTrue(count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=? AND CONTENT LIKE '%전산 작업물%'", it, "권전산") >= 1);
        assertEquals(1, itActs("OK"));
        assertEquals(200, draft(it, "4482971").getStatus());
        MockHttpServletResponse again = reopen(it, IT_LEAD, "다시");
        assertEquals(409, again.getStatus());
        assertEquals("NOT_APPROVED", code(again));
    }

    @Test
    public void 전산_취소는_전산팀장만_담당이_팀장이면_영업부장만() throws Exception {
        assertEquals(403, reopen(it, LEAD, "보완").getStatus());
        assertEquals(403, reopen(it, SALES, "보완").getStatus());
        assertEquals(403, reopen(it, HEAD, "보완").getStatus());
        assertEquals(403, reopen(it, "4482971", "보완").getStatus());
        assertEquals("2차완료", status(it));
        assertTrue(itActs("DENIED") >= 1);
        jdbc.update("UPDATE TASKS SET ASSIGNEE=? WHERE TASK_ID=?", IT_LEAD, it);
        assertEquals(403, reopen(it, IT_LEAD, "보완").getStatus());
        assertEquals(200, reopen(it, HEAD, "보완").getStatus());
    }

    @Test
    public void 전산_취소_때_디자이너가_작성중이면_전산용_쪽지() throws Exception {
        String d = "task-ro-d-" + k;
        task(d, "디자이너", "작성중", "박디자이너");
        MockHttpServletResponse r = reopen(it, IT_LEAD, "보완");
        assertEquals(200, r.getStatus());
        assertTrue(json.readTree(r.getContentAsString(StandardCharsets.UTF_8)).path("designer_notified").asBoolean());
        String body = jdbc.queryForObject("SELECT CONTENT FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=?", String.class, d, DESIGNER);
        assertTrue(body, body.contains("전산 작업"));
        assertFalse(body, body.contains("[디자인 작업 완료]를 할 수"));
    }

    @Test
    public void 전산_취소도_디자이너가_검토_중이거나_최종완료면_409() throws Exception {
        String d = "task-ro-d-" + k;
        task(d, "디자이너", "1차완료", "박디자이너");
        assertEquals("DESIGN_IN_PROGRESS", code(reopen(it, IT_LEAD, "보완")));
        jdbc.update("UPDATE TASKS SET STATUS='최종완료' WHERE TASK_ID=?", d);
        assertEquals("DESIGN_FINALIZED", code(reopen(it, IT_LEAD, "보완")));
        assertEquals("2차완료", status(it));
    }

    @Test
    public void 전산_승인_취소_뒤_재승인하면_디자이너_작업_요청_쪽지가_다시_한_통() throws Exception {
        String d = "task-ro-d-" + k;
        task(d, "디자이너", "작성중", "박디자이너");
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?,?,'DS',1,?,?)",
                bid, DESIGNER, LEAD, "2026-12-11T00:00:00+09:00");
        jdbc.update("UPDATE TASKS SET STATUS='1차완료' WHERE TASK_ID=?", it);
        assertEquals(200, approve(it, IT_LEAD));
        assertEquals(1, designCalls(d));
        assertEquals(200, reopen(it, IT_LEAD, "보완").getStatus());
        assertEquals("취소 쪽지는 작업 요청 쪽지가 아니다", 1, designCalls(d));
        assertEquals(200, submit(it, "4482971"));
        assertEquals(200, approve(it, IT_LEAD));
        assertEquals("2차완료", status(it));
        assertEquals("재승인 때 다시 1통", 2, designCalls(d));
    }

    @Test
    public void 제출한_작업의_상태_플래그는_SUBMITTED() throws Exception {
        jdbc.update("UPDATE TASKS SET STATUS='1차완료' WHERE TASK_ID=?", it);
        JsonNode s = state(it, IT_LEAD);
        assertTrue(s.path("locked").asBoolean());
        assertEquals("SUBMITTED", s.path("lock_code").asText());
        assertEquals("NOT_APPROVED", s.path("reopen_block").asText());
    }

    // ── 잠금 ────────────────────────────────────────────────────────

    @Test
    public void 승인된_영업_작업은_임시저장_업로드_삭제가_409_TASK_LOCKED() throws Exception {
        MockHttpServletResponse d = draft(sales, SALES);
        assertEquals(409, d.getStatus());
        assertEquals("TASK_LOCKED", code(d));
        MockMultipartFile f = new MockMultipartFile("file", "a.pptx", MediaType.APPLICATION_OCTET_STREAM_VALUE, new byte[]{1});
        MockHttpServletResponse up = mockMvc.perform(as(MockMvcRequestBuilders.multipart("/tasks/" + sales + "/files").file(f), SALES))
                .andReturn().getResponse();
        assertEquals(409, up.getStatus());
        assertEquals("TASK_LOCKED", code(up));
        assertEquals(409, mockMvc.perform(as(MockMvcRequestBuilders.delete("/tasks/" + sales + "/files/a.pptx"), SALES))
                .andReturn().getResponse().getStatus());
        assertEquals("2차완료", status(sales));
    }

    @Test
    public void 상태_플래그는_잠김과_취소_가능을_사람별로_알려준다() throws Exception {
        JsonNode lead = state(sales, LEAD);
        assertTrue(lead.path("locked").asBoolean());
        assertEquals("APPROVED", lead.path("lock_code").asText());
        assertTrue(lead.path("can_reopen").asBoolean());
        assertTrue(lead.path("reopen_block").isNull());
        JsonNode member = state(sales, SALES);
        assertTrue(member.path("locked").asBoolean());
        assertFalse(member.path("can_reopen").asBoolean());
        assertEquals("NOT_ALLOWED", member.path("reopen_block").asText());
        assertEquals(401, mockMvc.perform(as(MockMvcRequestBuilders.get("/tasks/" + sales + "/approval-state"), null))
                .andReturn().getResponse().getStatus());
    }

    // ── 승인 취소 정상 ──────────────────────────────────────────────

    @Test
    public void 영업팀장이_사유를_적어_취소하면_작성중이_되고_담당에게_쪽지_감사_한_줄() throws Exception {
        int before = count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=?", sales, "김영업");
        MockHttpServletResponse r = reopen(sales, LEAD, "표 수치를 보완해 주세요");
        assertEquals(200, r.getStatus());
        assertEquals("작성중", status(sales));
        assertEquals(before + 1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=?", sales, "김영업"));
        assertEquals(1, acts("OK"));
        assertEquals("다시 열리면 담당이 고칠 수 있다", 200, draft(sales, SALES).getStatus());
        JsonNode after = state(sales, LEAD);
        assertFalse(after.path("locked").asBoolean());
        assertEquals("NOT_APPROVED", after.path("reopen_block").asText());
        assertEquals("두 번째 취소는 409", 409, reopen(sales, LEAD, "다시").getStatus());
    }

    @Test
    public void 팀장_담당_건은_영업부장만_취소한다() throws Exception {
        jdbc.update("UPDATE TASKS SET ASSIGNEE='이영업' WHERE TASK_ID=?", sales);
        assertEquals(403, reopen(sales, LEAD, "보완").getStatus());
        assertEquals("2차완료", status(sales));
        assertEquals(200, reopen(sales, HEAD, "보완").getStatus());
        assertEquals("작성중", status(sales));
    }

    // ── 거부 ────────────────────────────────────────────────────────

    @Test
    public void 결재자가_아니면_403이고_DENIED와_감사가_남는다() throws Exception {
        assertEquals(403, reopen(sales, IT_LEAD, "보완").getStatus());
        assertEquals("팀원 담당 건에 영업부장은 결재자가 아니다", 403, reopen(sales, HEAD, "보완").getStatus());
        assertEquals(403, reopen(sales, SALES, "보완").getStatus());
        assertEquals(403, reopen(sales, DESIGNER, "보완").getStatus());
        assertEquals("2차완료", status(sales));
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=? AND STATUS_CODE=403",
                IT_LEAD, "/tasks/" + sales + "/reopen") >= 1);
        assertTrue(acts("DENIED") >= 1);
    }

    @Test
    public void 사유가_없으면_400_개인정보면_422_상태는_그대로() throws Exception {
        MockHttpServletResponse empty = reopen(sales, LEAD, null);
        assertEquals(400, empty.getStatus());
        assertEquals("REASON_REQUIRED", code(empty));
        assertEquals(422, reopen(sales, LEAD, "주민번호 900101-1234567 확인").getStatus());
        assertEquals("2차완료", status(sales));
        assertEquals(0, acts("OK"));
    }

    @Test
    public void 영업_전산_외_작업과_미승인_작업과_없는_작업() throws Exception {
        String b = "task-ro-b-" + k;
        task(b, "예산", "2차완료", "예산담당");
        MockHttpServletResponse r = reopen(b, IT_LEAD, "보완");
        assertEquals(409, r.getStatus());
        assertEquals("REOPEN_NOT_SUPPORTED", code(r));
        jdbc.update("UPDATE TASKS SET STATUS='작성중' WHERE TASK_ID=?", sales);
        MockHttpServletResponse n = reopen(sales, LEAD, "보완");
        assertEquals(409, n.getStatus());
        assertEquals("NOT_APPROVED", code(n));
        assertEquals(404, reopen("task-ro-none-" + k, LEAD, "보완").getStatus());
    }

    @Test
    public void 디자이너가_작성중이면_취소되고_디자이너에게_사번_쪽지() throws Exception {
        String d = "task-ro-d-" + k;
        task(d, "디자이너", "작성중", "박디자이너");
        int before = count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=?", d, DESIGNER);
        MockHttpServletResponse r = reopen(sales, LEAD, "보완");
        assertEquals(200, r.getStatus());
        assertTrue(json.readTree(r.getContentAsString(StandardCharsets.UTF_8)).path("designer_notified").asBoolean());
        assertEquals(before + 1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=?", d, DESIGNER));
    }

    @Test
    public void 디자이너가_검토_결재_중이거나_최종완료면_409() throws Exception {
        String d = "task-ro-d-" + k;
        task(d, "디자이너", "1차완료", "박디자이너");
        MockHttpServletResponse r1 = reopen(sales, LEAD, "보완");
        assertEquals(409, r1.getStatus());
        assertEquals("DESIGN_IN_PROGRESS", code(r1));
        jdbc.update("UPDATE TASKS SET STATUS='2차완료' WHERE TASK_ID=?", d);
        assertEquals("DESIGN_IN_PROGRESS", code(reopen(sales, LEAD, "보완")));
        jdbc.update("UPDATE TASKS SET STATUS='최종완료' WHERE TASK_ID=?", d);
        MockHttpServletResponse r3 = reopen(sales, LEAD, "보완");
        assertEquals("DESIGN_FINALIZED", code(r3));
        assertEquals("2차완료", status(sales));
        assertTrue(acts("BLOCKED") >= 3);
    }

    @Test
    public void 옛_흐름_최종_확정_건은_409_CASE_FINALIZED() throws Exception {
        jdbc.update("UPDATE BID_CASES SET FINALIZED_AT='2026-12-08T00:00:00.000000+00:00' WHERE BID_CASE_ID=?", bid);
        jdbc.update("UPDATE INSTITUTIONS SET STAGE=7 WHERE INSTITUTION_ID='nowon'");
        MockHttpServletResponse r = reopen(sales, LEAD, "보완");
        assertEquals(409, r.getStatus());
        assertEquals("CASE_FINALIZED", code(r));
    }

    @Test
    public void 조직표가_켜지면_건_부서_밖_영업팀장은_403() throws Exception {
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        jdbc.update("INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT) VALUES (?, 'D_INST_BIZ', 'BF_MANUAL', NULL, '2026-12-08T00:00:00+09:00')", bid);
        assertEquals("T_SALES_LOCAL 팀장은 기관사업부 건 밖", 403, reopen(sales, LEAD, "보완").getStatus());
        assertEquals("2차완료", status(sales));
    }
}
