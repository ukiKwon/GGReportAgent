package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.TaskFiles;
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
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 148 2차 — 상세(GET /bidcases/{id}/prep)의 {@code proposal_final}: 디자이너 작업이 최종완료(영업부장 최종 결재까지 끝)일 때만 그 작업 폴더의 파일이 행으로 나온다.
 * 열람 허가자에게는 빈 배열, 응답에 사번 키·값이 없다. 준비·도우미는 ProposalViewGrantApiTest 와 같다(복사 — 그 파일은 고치지 않는다).
 * 작업 폴더는 테스트 설정의 output-root 아래에 만들고 @After 에서 지운다. 등장인물: 1대리 3918264(담당 영업)·강팀장 5047192(영업팀장)·5대리 4482971(IT)·6과장 6295038(IT 팀장).
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepProposalFinalApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String IT = "4482971";
    private static final String IT_LEAD = "6295038";
    private static final String INST = "nowon";
    private static final String TID = "task-pf-final-1";
    private static final String FILE_NAME = "제안서_최종.pptx";
    private static final String APPROVER = "표부장";
    private static final String LOGGED = "2026-12-07T10:20:30+09:00";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private BidTargetSettings settings;
    @Autowired private AppProperties properties;
    private final ObjectMapper om = new ObjectMapper();

    private String bid;
    private String instName;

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
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        instName = jdbc.queryForObject("SELECT NAME_KO FROM INSTITUTIONS WHERE INSTITUTION_ID = ?", String.class, INST);
        flushCache();
    }

    @After
    public void 정리() {
        settings.setApprovalSkip(false);
        try {
            File dir = TaskFiles.taskDir(properties.getOutputRoot(), instName, TID);
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    f.delete();
                }
            }
            dir.delete();
        } catch (RuntimeException ignore) {
            // 준비 단계에서 실패해 instName 이 없을 수 있다
        }
    }

    // ── 도우미(ProposalViewGrantApiTest 방식 복사) ─────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String body(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    private int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private long created(MvcResult r) throws Exception {
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        return json(r).path("req_id").asLong();
    }

    private MvcResult decide(long id, String emp, String decision) throws Exception {
        return postJson("/approval-requests/" + id + "/decide", emp, "{\"decision\":\"" + decision + "\",\"comment\":\"\"}");
    }

    // ── 이 시험의 도우미 ─────────────────────────────────────────────

    private String prepPath() {
        return "/bidcases/" + bid + "/prep";
    }

    /** 디자이너 작업 한 건 + 작업 폴더에 파일 1개. */
    private void designTask(String statusValue) throws Exception {
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE, FINAL_APPROVER) VALUES (?,?,?,?,?,?)",
                TID, bid, "디자이너", statusValue, "4사원", APPROVER);
        TaskFiles.save(properties.getOutputRoot(), instName, TID, FILE_NAME, "pf".getBytes(StandardCharsets.UTF_8));
    }

    private void dsnFinalAct() {
        jdbc.update("INSERT INTO BID_PREP_ACT (BID_CASE_ID, ACTION_CD, OUTCOME, STATE_CD, SCREEN_ID, BUTTON_ID, LOGGED_AT) VALUES (?,?,?,?,?,?,?)",
                bid, "DSN_FINAL", "OK", "IN_PROGRESS", "DESIGN_REVIEW", "DSN_FINAL", LOGGED);
    }

    private JsonNode detailAsSales() throws Exception {
        MvcResult d = getAs(prepPath(), SALES);
        assertEquals(body(d), 200, status(d));
        return json(d);
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void 최종완료면_확정본_1행() throws Exception {
        designTask("최종완료");
        dsnFinalAct();
        JsonNode pf = detailAsSales().path("proposal_final");
        assertTrue(pf.isArray());
        assertEquals(1, pf.size());
        JsonNode row = pf.get(0);
        assertEquals(FILE_NAME, row.path("name").asText());
        assertEquals("pptx", row.path("kind").asText());
        assertEquals(LOGGED, row.path("approved_at").asText());
        assertEquals(APPROVER, row.path("approver_name").asText());
        assertEquals(TID, row.path("task_id").asText());
        assertFalse(row.toString(), row.has("emp_no") || row.has("approver_emp_no"));
    }

    @Test
    public void 결재자_값이_사번이면_사용자_이름으로_나간다() throws Exception {
        designTask("최종완료");
        dsnFinalAct();
        jdbc.update("UPDATE TASKS SET FINAL_APPROVER = ? WHERE TASK_ID = ?", LEAD, TID);
        flushCache();
        String name = jdbc.queryForObject("SELECT NAME FROM USERS WHERE EMP_NO = ?", String.class, LEAD);
        JsonNode row = detailAsSales().path("proposal_final").get(0);
        assertEquals(name, row.path("approver_name").asText());
        assertFalse(row.toString(), row.toString().contains(LEAD));
    }

    @Test
    public void 결재자_값이_없는_사번이면_null() throws Exception {
        designTask("최종완료");
        dsnFinalAct();
        jdbc.update("UPDATE TASKS SET FINAL_APPROVER = ? WHERE TASK_ID = ?", "9999999", TID);
        flushCache();
        JsonNode row = detailAsSales().path("proposal_final").get(0);
        assertTrue(row.toString(), row.path("approver_name").isNull());
        assertFalse(row.toString(), row.toString().contains("9999999"));
    }

    @Test
    public void 최종완료_전_상태는_빈_배열() throws Exception {
        designTask("1차완료");
        dsnFinalAct();
        JsonNode pf = detailAsSales().path("proposal_final");
        assertTrue(pf.isArray());
        assertEquals(0, pf.size());
        jdbc.update("UPDATE TASKS SET STATUS = '2차완료' WHERE TASK_ID = ?", TID);
        flushCache();
        pf = detailAsSales().path("proposal_final");
        assertTrue(pf.isArray());
        assertEquals(0, pf.size());
    }

    @Test
    public void 결재_기록_없는_최종완료는_시각_null() throws Exception {
        designTask("최종완료");
        JsonNode pf = detailAsSales().path("proposal_final");
        assertEquals(1, pf.size());
        assertTrue(pf.get(0).path("approved_at").isNull());
        assertEquals(APPROVER, pf.get(0).path("approver_name").asText());
    }

    @Test
    public void 열람_허가자는_빈_배열_사번_없음() throws Exception {
        designTask("최종완료");
        dsnFinalAct();
        long aid = created(postJson("/bidcases/" + bid + "/proposal-assignees/requests", SALES, "{\"emp_no\":\"" + IT + "\"}"));
        assertEquals(200, status(decide(aid, IT_LEAD, "APPROVE")));
        long vid = created(postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"PREP\"}"));
        assertEquals(200, status(decide(vid, LEAD, "APPROVE")));
        MvcResult d = getAs(prepPath(), IT);
        assertEquals(body(d), 200, status(d));
        JsonNode o = json(d);
        assertEquals("PROPOSAL_GRANT_PREP", o.path("view_basis").asText());
        assertTrue(o.path("proposal_final").isArray());
        assertEquals(0, o.path("proposal_final").size());
        String text = body(d);
        assertFalse(text, text.contains(SALES));
        assertFalse(text, text.contains(LEAD));
        assertFalse(text, text.contains(FILE_NAME));
        // 150 — 허가 열람은 1구간 판정 숫자·날짜·확정본 상태가 모두 null(2구간 값이 새지 않는다). 키는 있고 값만 null.
        assertTrue(text, o.has("proposal_assignee_count") && o.path("proposal_assignee_count").isNull());
        assertTrue(text, o.has("prop_appr_count") && o.path("prop_appr_count").isNull());
        assertTrue(text, o.has("proposal_due") && o.path("proposal_due").isNull());
        assertTrue(text, o.has("proposal_final_state") && o.path("proposal_final_state").isNull());
    }

    // ── 1구간 판정용 새 키(proposal_assignee_count·prop_appr_count·proposal_due·proposal_final_state) ──

    private static final String SALES_HEAD = "2674805";   // 영업부장 3부장 — 1대리(T_SALES_LOCAL)의 부서 D_INST_SALES 소속(12부장 3806152 는 D_INST_BIZ 라 조직 켜짐에서 404)

    private JsonNode detailAs(String emp) throws Exception {
        MvcResult d = getAs(prepPath(), emp);
        assertEquals(body(d), 200, status(d));
        return json(d);
    }

    private void itAssign(String emp, int active) {
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT, REQ_ID) VALUES (?,?,?,?,?,?,NULL)",
                bid, emp, "IT", active, SALES, "2026-12-05T00:00:00+09:00");
    }

    private void propAppr(String storeKey, int valid) {
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, "PROP_APPR", "가상.pdf", "pdf", 10, "0000000000000000000000000000000000000000000000000000000000000000",
                storeKey, "CHECKED", valid, SALES, "2026-12-05T00:00:00+09:00", 0);
    }

    @Test
    public void 활성_담당자만_센다_영업_담당과_영업부장_같은_값() throws Exception {
        assertEquals(0, detailAsSales().path("proposal_assignee_count").asInt(-1));
        itAssign(IT, 1);
        itAssign(IT_LEAD, 0);   // 해제된 행은 세지 않는다
        flushCache();
        assertEquals(1, detailAsSales().path("proposal_assignee_count").asInt(-1));
        assertEquals(1, detailAs(SALES_HEAD).path("proposal_assignee_count").asInt(-1));
    }

    @Test
    public void 승인_대기_요청은_담당자_수에_넣지_않는다() throws Exception {
        created(postJson("/bidcases/" + bid + "/proposal-assignees/requests", SALES, "{\"emp_no\":\"" + IT + "\"}"));
        JsonNode o = detailAsSales();
        assertTrue(o.path("proposal_assignee_count").isNumber());
        assertEquals(0, o.path("proposal_assignee_count").asInt(-1));
    }

    @Test
    public void 제안서_서류_유효_첨부만_센다() throws Exception {
        propAppr("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbb01", 1);
        propAppr("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbb02", 0);
        flushCache();
        assertEquals(1, detailAsSales().path("prop_appr_count").asInt(-1));
        assertEquals(1, detailAs(SALES_HEAD).path("prop_appr_count").asInt(-1));
    }

    @Test
    public void 제안서_계획일은_저장_전_null_저장_뒤_같은_값() throws Exception {
        assertTrue(detailAsSales().path("proposal_due").isNull());
        String day = java.time.LocalDate.parse(com.kbstar.kgi.ggreport.web.support.Times.todayKst()).plusDays(5).toString();
        MvcResult r = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(prepPath() + "/plan-dates/PROPOSAL")
                .contentType(MediaType.APPLICATION_JSON).content("{\"plan_date\":\"" + day + "\",\"base_rev\":0}")
                .header("X-Emp-No", SALES).header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_set")).andReturn();
        assertEquals(body(r), 200, status(r));
        flushCache();
        assertEquals(day, detailAsSales().path("proposal_due").asText());
        assertEquals(day, detailAs(SALES_HEAD).path("proposal_due").asText());
    }

    @Test
    public void 확정본_목록_정상이면_state_ok() throws Exception {
        assertEquals("ok", detailAsSales().path("proposal_final_state").asText());
        designTask("최종완료");
        flushCache();
        assertEquals("ok", detailAsSales().path("proposal_final_state").asText());
    }

    // ── a4 — 4단계 '제안발표(PT)' 일시·장소(presentation·presentation_state) ──

    private void ptDate(String day) {
        jdbc.update("INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, PREV_PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,"
                        + " SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, DATE_TBD_YN) VALUES (?,?,?,?,?,NULL,?,?,0,?,?,0,?,0)",
                bid, "PT", 1, "EVENT", day, SALES, "1대리", "prep_detail", "plan_set", "2026-12-05T00:00:00+09:00");
    }

    private void ptSched(String time, String place) {
        jdbc.update("INSERT INTO BID_EVENT_SCHED (BID_CASE_ID, EVENT_CD, REV_NO, START_TIME, PLACE, ATTEND_CEO_CD, ATTEND_EXEC_CD, ATTEND_DEPT_CD,"
                        + " CHANGED_CD, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?,?,?,?,?,?,?,?,?,?,?,0,?,?,0,?)",
                bid, "PT", 1, time, place, "UNSET", "UNSET", "UNSET", "TIME,PLACE", SALES, "1대리", "event_sched", "event_save", "2026-12-05T00:00:00+09:00");
    }

    @Test
    public void 발표_값_없으면_각_null_state_ok() throws Exception {
        JsonNode o = detailAsSales();
        assertTrue(o.path("presentation").isObject());
        assertTrue(o.path("presentation").has("date") && o.path("presentation").path("date").isNull());
        assertTrue(o.path("presentation").has("start_time") && o.path("presentation").path("start_time").isNull());
        assertTrue(o.path("presentation").has("place") && o.path("presentation").path("place").isNull());
        assertEquals("ok", o.path("presentation_state").asText());
    }

    @Test
    public void 발표_값_있으면_날짜_시각_장소() throws Exception {
        ptDate("2026-12-20");
        ptSched("14:30", "가상 본점 대회의실");
        flushCache();
        JsonNode o = detailAsSales();
        assertEquals("2026-12-20", o.path("presentation").path("date").asText());
        assertEquals("14:30", o.path("presentation").path("start_time").asText());
        assertEquals("가상 본점 대회의실", o.path("presentation").path("place").asText());
        assertEquals("ok", o.path("presentation_state").asText());
        assertEquals("2026-12-20", detailAs(SALES_HEAD).path("presentation").path("date").asText());
    }

    @Test
    public void 발표_열람_허가자는_null() throws Exception {
        ptDate("2026-12-20");
        ptSched("14:30", "가상 본점 대회의실");
        designTask("최종완료");
        dsnFinalAct();
        long aid = created(postJson("/bidcases/" + bid + "/proposal-assignees/requests", SALES, "{\"emp_no\":\"" + IT + "\"}"));
        assertEquals(200, status(decide(aid, IT_LEAD, "APPROVE")));
        long vid = created(postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"PREP\"}"));
        assertEquals(200, status(decide(vid, LEAD, "APPROVE")));
        MvcResult d = getAs(prepPath(), IT);
        assertEquals(body(d), 200, status(d));
        JsonNode o = json(d);
        assertEquals("PROPOSAL_GRANT_PREP", o.path("view_basis").asText());
        String text = body(d);
        assertTrue(text, o.has("presentation") && o.path("presentation").isNull());
        assertTrue(text, o.has("presentation_state") && o.path("presentation_state").isNull());
        assertFalse(text, text.contains("가상 본점 대회의실"));
    }

    // ── NEXT 196 C2 — 확정본 = 디자이너 최종본, 없으면 담당 영업 최종본 ──

    private void dsAssign(String emp, int active) {
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT, REQ_ID) VALUES (?,?,?,?,?,?,NULL)",
                bid, emp, "DS", active, SALES, "2026-12-05T00:00:00+09:00");
    }

    private void salesTask(String statusValue) throws Exception {
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE, FINAL_APPROVER) VALUES (?,?,?,?,?,?)",
                TID, bid, "영업", statusValue, "1대리", APPROVER);
        TaskFiles.save(properties.getOutputRoot(), instName, TID, FILE_NAME, "pf".getBytes(StandardCharsets.UTF_8));
    }

    private void salesFinalAct() {
        jdbc.update("INSERT INTO BID_PREP_ACT (BID_CASE_ID, ACTION_CD, OUTCOME, STATE_CD, SCREEN_ID, BUTTON_ID, TASK_CD, LOGGED_AT) VALUES (?,?,?,?,?,?,?,?)",
                bid, "TASK_FINAL", "OK", "IN_PROGRESS", "TASK_BOARD", "TASK_FINAL", "TEAM_SALES", LOGGED);
    }

    @Test
    public void C2_영업_최종완료도_확정본_1행_결재_시각은_TASK_FINAL() throws Exception {
        salesTask("최종완료");
        salesFinalAct();
        JsonNode o = detailAsSales();
        JsonNode pf = o.path("proposal_final");
        assertEquals(o.toString(), 1, pf.size());
        assertEquals(TID, pf.get(0).path("task_id").asText());
        assertEquals(LOGGED, pf.get(0).path("approved_at").asText());
        assertEquals("SALES", o.path("proposal_final_owner_cd").asText());
    }

    @Test
    public void C2_상세_proposal_final_owner_cd_활성_DS_배정이면_DESIGNER_없으면_SALES() throws Exception {
        assertEquals("SALES", detailAsSales().path("proposal_final_owner_cd").asText());
        dsAssign(IT, 1);
        flushCache();
        assertEquals("DESIGNER", detailAsSales().path("proposal_final_owner_cd").asText());
    }
}
