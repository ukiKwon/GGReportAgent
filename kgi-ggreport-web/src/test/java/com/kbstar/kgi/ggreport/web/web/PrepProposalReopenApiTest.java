package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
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
import java.time.LocalDate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 12-08 확정 취소(PREP_LEAD_REOPEN) — 승인된 제안서 [제출]을 담당 영업이 요청하고 영업팀장이 승인해 되돌린다. 준비는 PrepProposalSubmitApiTest 와 같다(복사 — 그 파일은 고치지 않는다).
 * 등장인물(가상): 1대리 3918264(담당 영업)·강팀장 5047192(영업팀장)·3부장 2674805(영업부장)·5대리 4482971(IT).
 * 참고: 이 클래스는 @Transactional 한 트랜잭션이라 서비스가 403·409 로 '롤백 표시'만 해도 앞서 쓴 행이 남는다 — 실패 뒤 행 상태는 단언하지 않고 상태 코드·코드만 본다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepProposalReopenApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String IT = "4482971";
    private static final String INST = "nowon";
    private static final String TID = "task-ps-reopen-1";
    private static final String DUE = "2026-12-20";
    private static final String OK_BODY = "{\"section_cd\":\"PROPOSAL\",\"reason\":\"서류 오기\"}";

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
        flushCache();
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

    private MvcResult postJson(String path, String emp, String b) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(b).header("X-Emp-No", emp)).andReturn();
    }

    private String prepPath() { return "/bidcases/" + bid + "/prep"; }

    private MvcResult submit(String emp, String b) throws Exception {
        return mockMvc.perform(post(prepPath() + "/proposal-submit").contentType(MediaType.APPLICATION_JSON).content(b).header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "proposal_submit")).andReturn();
    }

    private MvcResult reopenTo(String path, String emp, String b) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(b).header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "proposal_reopen")).andReturn();
    }

    private MvcResult reopen(String emp, String b) throws Exception { return reopenTo(prepPath() + "/proposal-submit/reopen", emp, b); }

    private long created(MvcResult r) throws Exception {
        assertEquals(body(r), 201, status(r));
        return json(r).path("req_id").asLong();
    }

    private MvcResult decide(long id, String emp, String decision, String comment) throws Exception {
        return postJson("/approval-requests/" + id + "/decide", emp, "{\"decision\":\"" + decision + "\",\"comment\":\"" + comment + "\"}");
    }

    private JsonNode ps(String emp) throws Exception {
        MvcResult d = mockMvc.perform(get(prepPath()).header("X-Emp-No", emp)).andReturn();
        assertEquals(body(d), 200, status(d));
        return json(d).path("proposal_submit");
    }

    private void plan(String step, String kind, String day) {
        jdbc.update("INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, PREV_PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,"
                        + " SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, DATE_TBD_YN) VALUES (?,?,?,?,?,NULL,?,?,0,?,?,0,?,0)",
                bid, step, 1, kind, day, SALES, "1대리", "prep_detail", "plan_set", "2026-12-05T00:00:00+09:00");
    }

    private void doc(int sort, int checked) {
        jdbc.update("INSERT INTO BID_PREP_DOC_ITEM (BID_CASE_ID, SORT_NO, DOC_NAME, KIND_CD, CREATED_BY, CREATED_AT, CHECKED_YN) VALUES (?,?,?,?,?,?,?)",
                bid, sort, "가상 서류 " + sort, "REQ", SALES, "2026-12-05T00:00:00+09:00", checked);
    }

    /** 빠진 과정이 하나도 없는 상태 — 작성 중·전산 1명·제안서 마감일·디자이너 최종완료·필수 서류 2/2·품의 자료 1. */
    private void ready() throws Exception {
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'WRITING' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BOARD_MATERIAL (BID_CASE_ID, INSTITUTION_ID, BOARD_YEAR, STATUS_CD, RESULT_CD, FORM_ID, FORM_VER,"
                        + " CUR_SNAP, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, ?, 2026, 'CONFIRMED', 'PASSED', 'default_doc', 0, 0, ?, ?, ?, ?)",
                bid, INST, SALES, "2026-12-05T00:00:00+09:00", SALES, "2026-12-05T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT, REQ_ID) VALUES (?,?,?,?,?,?,NULL)",
                bid, IT, "IT", 1, SALES, "2026-12-05T00:00:00+09:00");
        plan("PROPOSAL", "TARGET", DUE);
        plan("FINAL_SUBMIT_DUE", "TARGET", "2026-12-28");
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE, FINAL_APPROVER) VALUES (?,?,?,?,?,?)",
                TID, bid, "디자이너", "최종완료", "4사원", "표부장");
        doc(1, 1);
        doc(2, 1);
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, "PROP_APPR", "가상.pdf", "pdf", 10, "0000000000000000000000000000000000000000000000000000000000000000",
                "dddddddddddddddddddddddddddddd02", "CHECKED", 1, SALES, "2026-12-05T00:00:00+09:00", 0);
        flushCache();
    }

    /** 준비 상태 S — 상신 → 팀장 승인까지 끝난 건(DONE). */
    private void submitted() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        assertEquals(200, status(decide(id, LEAD, "APPROVE", "")));
        assertEquals("SUBMITTED", ps(SALES).path("status").asText());
    }

    private int reopenRows() { return count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE = 'PREP_LEAD_REOPEN'"); }

    private String reqStatus(long id) {
        return jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id);
    }

    /** 승인이 409 로 끝난 뒤 — 해제(NONE) 새 행도, 승인 이력 줄도 없다(그 줄들은 성공 때만 쓴다). */
    private void assertNoReopenEffect() {
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND MARK_CD='NONE' AND REV_NO > 2", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='LEAD_REOPEN_APPROVE'", bid));
    }

    /** 이 클래스는 @Transactional 한 트랜잭션이라 승인이 예외로 끝나도 앞서 쓴 승인 행이 남는다 — 요청을 대기로 되돌린다(PrepProposalSubmitApiTest 와 같은 방식). */
    private void revertToPending(long id) {
        jdbc.update("UPDATE APPROVAL_STEP SET STATUS = 'PENDING', ACTED_BY = NULL, ACTED_AT = NULL WHERE REQ_ID = ?", id);
        jdbc.update("UPDATE APPROVAL_REQUEST SET STATUS = 'PENDING', DECIDED_AT = NULL, RESULT_NOTE = NULL WHERE REQ_ID = ?", id);
    }

    private void addAssignee(String emp) {
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, emp, SALES, "2026-12-07T00:00:00+09:00");
    }

    // ── 시험 ───────────────────────────────────────────────

    @Test
    public void R1_담당이_요청하면_201_REOPEN_PENDING_칸은_DONE_유지() throws Exception {
        submitted();
        MvcResult r = reopen(SALES, OK_BODY);
        long id = created(r);
        assertEquals("REOPEN_PENDING", json(r).path("status").asText());
        assertFalse(json(r).path("auto_approved").asBoolean());
        JsonNode s = ps(SALES);
        assertEquals("SUBMITTED", s.path("status").asText());
        assertEquals(id, s.path("reopen_pending_req_id").asLong());
        assertFalse(s.path("can_reopen").asBoolean());
        assertTrue(s.path("can_cancel_reopen").asBoolean());
        assertTrue(s.path("lead_locked").asBoolean());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND MARK_CD='NONE' AND REV_NO > 2", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='LEAD_REOPEN_SUBMIT' AND REASON IS NULL", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_REOPEN_SUBMIT' AND OUTCOME='OK' AND TASK_CD='CK_PROPOSAL_REOPEN' AND ACTOR_EMP_NO=?", bid, SALES));
        String hist = body(mockMvc.perform(get(prepPath() + "/history").header("X-Emp-No", SALES)).andReturn());
        assertTrue(hist, hist.contains("확정 취소 요청"));
        assertFalse(hist, hist.contains("서류 오기"));   // 사유는 이력·감사에 싣지 않는다
    }

    @Test
    public void R2_제출_전_건은_409_NOT_SUBMITTED_요청_행_0() throws Exception {
        ready();
        MvcResult none = reopen(SALES, OK_BODY);
        assertEquals(body(none), 409, status(none));
        assertEquals("NOT_SUBMITTED", code(none));
        created(submit(SALES, "{}"));   // 확인 대기(PENDING)
        MvcResult pend = reopen(SALES, OK_BODY);
        assertEquals(body(pend), 409, status(pend));
        assertEquals("NOT_SUBMITTED", code(pend));
        assertEquals(0, reopenRows());
    }

    @Test
    public void R3_이미_요청이_있으면_409_REOPEN_PENDING() throws Exception {
        submitted();
        created(reopen(SALES, OK_BODY));
        MvcResult again = reopen(SALES, OK_BODY);
        assertEquals(body(again), 409, status(again));
        assertEquals("REOPEN_PENDING", code(again));
        assertEquals(1, reopenRows());
    }

    @Test
    public void R4_비담당_영업_밖_없는_건은_같은_403() throws Exception {
        submitted();
        MvcResult notMine = reopen(LEAD, OK_BODY);
        MvcResult outside = reopen(IT, OK_BODY);
        MvcResult none = reopenTo("/bidcases/NO-SUCH-CASE-1/prep/proposal-submit/reopen", SALES, OK_BODY);
        assertEquals(403, status(notMine));
        assertEquals(403, status(outside));
        assertEquals(403, status(none));
        assertEquals(json(notMine).path("detail").toString(), json(none).path("detail").toString());
        assertEquals(json(outside).path("detail").toString(), json(none).path("detail").toString());
        // 이 건 번호로 남는 403 은 비담당 영업팀장·영업 밖 두 번(없는 건 번호는 다른 건 번호로 남는다)
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_REOPEN_SUBMIT' AND OUTCOME='DENIED'", bid));
        assertEquals(0, reopenRows());
    }

    @Test
    public void R5_입력_검증_사유_없음_201자_구간_틀림_화면정보_없음() throws Exception {
        submitted();
        MvcResult empty = reopen(SALES, "{\"section_cd\":\"PREP\",\"reason\":\"  \"}");
        assertEquals(body(empty), 400, status(empty));
        assertEquals("REASON_REQUIRED", code(empty));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 201; i++) { sb.append('가'); }
        MvcResult longer = reopen(SALES, "{\"section_cd\":\"PREP\",\"reason\":\"" + sb + "\"}");
        assertEquals(body(longer), 400, status(longer));
        assertEquals("BAD_VALUE", code(longer));
        MvcResult sec = reopen(SALES, "{\"section_cd\":\"AGREE\",\"reason\":\"서류 오기\"}");
        assertEquals(body(sec), 400, status(sec));
        assertEquals("BAD_VALUE", code(sec));
        MvcResult noUi = postJson(prepPath() + "/proposal-submit/reopen", SALES, OK_BODY);
        assertEquals(body(noUi), 400, status(noUi));
        assertEquals("UI_ID_REQUIRED", code(noUi));
        assertEquals(0, reopenRows());
    }

    @Test
    public void R6_팀장이_승인하면_새_개정_NONE_다시_제출_가능_잠금_풀림() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        MvcResult d = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(d), 200, status(d));
        assertEquals("APPROVED", reqStatus(id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND REV_NO=3 AND MARK_CD='NONE' AND PREV_MARK_CD='DONE'", bid));
        JsonNode s = ps(SALES);
        assertEquals("NONE", s.path("status").asText());
        assertTrue(s.path("can_submit").asBoolean());
        assertFalse(s.path("lead_locked").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='LEAD_REOPEN_APPROVE'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_REOPEN_APPROVE' AND OUTCOME='OK'", bid));
    }

    @Test
    public void R7_확정_취소_뒤_다시_제출하면_팀장_확인을_다시_받는다() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        assertEquals(200, status(decide(id, LEAD, "APPROVE", "")));
        MvcResult again = submit(SALES, "{}");
        created(again);
        assertEquals("PENDING", json(again).path("status").asText());
    }

    @Test
    public void R8_팀장이_반려하면_DONE_유지_이력만() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        assertEquals(200, status(decide(id, LEAD, "REJECT", "사유 부족")));
        assertEquals("REJECTED", reqStatus(id));
        JsonNode s = ps(SALES);
        assertEquals("SUBMITTED", s.path("status").asText());
        assertTrue(s.path("reopen_pending_req_id").isNull());
        assertTrue(s.path("can_reopen").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='LEAD_REOPEN_REJECT' AND REASON IS NULL", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND MARK_CD='NONE' AND REV_NO > 2", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_REOPEN_REJECT' AND OUTCOME='OK'", bid));
    }

    @Test
    public void R9_요청자는_취소하고_관리자_취소는_403() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        assertEquals(403, status(postJson("/approval-requests/" + id + "/cancel", "8203417", "{}")));
        assertEquals(200, status(postJson("/approval-requests/" + id + "/cancel", SALES, "{}")));
        assertEquals("CANCELLED", reqStatus(id));
        assertEquals("SUBMITTED", ps(SALES).path("status").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='LEAD_REOPEN_WITHDRAW'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_REOPEN_WITHDRAW' AND OUTCOME='OK'", bid));
    }

    @Test
    public void R10_시연_건너뛰기는_스위치_켜짐에서만_바로_풀린다() throws Exception {
        submitted();
        MvcResult off = reopen(SALES, "{\"section_cd\":\"PREP\",\"reason\":\"서류 오기\",\"skip_approval\":true}");
        assertEquals(body(off), 403, status(off));
        assertEquals("APPROVAL_SKIP_OFF", code(off));
        assertEquals(0, reopenRows());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD LIKE 'LEAD_REOPEN_%'", bid));
        settings.setApprovalSkip(true);
        int notes = count("SELECT COUNT(*) FROM NOTIFICATIONS");
        MvcResult r = reopen(SALES, "{\"section_cd\":\"PREP\",\"reason\":\"서류 오기\",\"skip_approval\":true}");
        long id = created(r);
        assertEquals("REOPENED", json(r).path("status").asText());
        assertTrue(json(r).path("auto_approved").asBoolean());
        assertEquals("APPROVED", reqStatus(id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND REV_NO=3 AND MARK_CD='NONE' AND EMP_VERIFIED=0", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_REOPEN_APPROVE' AND OUTCOME='OK' AND TASK_CD='DEMO_SKIP'", bid));
        assertEquals("12-11 — 요청자 결재결과 1통(실제 승인과 같다)", notes + 1, count("SELECT COUNT(*) FROM NOTIFICATIONS"));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='결재결과' AND RECIPIENT=? AND CONTENT LIKE '%[시연 자동 승인]%'"
                + " AND SENDER=(SELECT u.NAME FROM USERS u JOIN APPROVAL_STEP s ON s.ACTED_BY=u.EMP_NO WHERE s.REQ_ID=?)", SALES, id));
        assertEquals("NONE", ps(SALES).path("status").asText());
    }

    @Test
    public void R11_요청자가_담당에서_빠지면_요청만_자동_취소되고_DONE_유지() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        settings.setApprovalSkip(true);   // 12-08 — 담당자 변경은 결재. 시연 건너뛰기로 같은 요청에서 반영
        MvcResult ch = postJson(prepPath() + "/assignees/change", LEAD,
                "{\"add_emp_nos\":[\"" + LEAD + "\"],\"remove_emp_nos\":[\"" + SALES + "\"],\"reason\":\"인사 이동\",\"skip_approval\":true}");
        assertEquals(body(ch), 200, status(ch));
        assertEquals("CANCELLED", reqStatus(id));
        assertEquals("담당 해제로 자동 취소", jdbc.queryForObject("SELECT RESULT_NOTE FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='LEAD_REOPEN_CANCEL'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_REOPEN_CANCEL' AND OUTCOME='OK'", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND MARK_CD='NONE' AND REV_NO > 2", bid));
    }

    @Test
    public void R12_승인_때_결과가_정해졌으면_409_CASE_CLOSED() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RESULT', 1, 'LOST', NULL, ?, ?, '1대리', 0, 'seed', 'seed', 1, ?)",
                bid, Times.todayKst(), SALES, Times.nowIso());
        flushCache();
        MvcResult r = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(r), 409, status(r));
        assertEquals("CASE_CLOSED", code(r));
        assertNoReopenEffect();
    }

    @Test
    public void R13_승인_때_제출_칸_개정이_바뀌었으면_409_STATE_CHANGED() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'PROPOSAL_SUBMIT', 3, 'DONE', 'DONE', ?, ?, '1대리', 0, 'seed', 'seed', 1, ?)",
                bid, Times.todayKst(), SALES, Times.nowIso());
        flushCache();
        MvcResult r = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(r), 409, status(r));
        assertEquals("STATE_CHANGED", code(r));
        assertNoReopenEffect();
    }

    @Test
    public void R14_결재함_can_decide_와_영업팀장이_담당이면_영업부장_결재() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        JsonNode mine = null;
        for (JsonNode n : json(mockMvc.perform(get("/approval-requests").param("box", "inbox").header("X-Emp-No", LEAD)).andReturn()).path("items")) {
            if (n.path("req_id").asLong() == id) { mine = n; }
        }
        assertTrue("결재함에 확정 취소 요청이 있어야 한다", mine != null);
        assertTrue(mine.path("can_decide").asBoolean());
        assertTrue(mine.has("auto_approved"));
        assertEquals(200, status(postJson("/approval-requests/" + id + "/cancel", SALES, "{}")));
        // 팀장이 담당에 들어오면 새 요청의 결재자는 영업부장
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, LEAD, SALES, "2026-12-07T00:00:00+09:00");
        flushCache();
        long id2 = created(reopen(SALES, OK_BODY));
        assertEquals(1, count("SELECT COUNT(*) FROM APPROVAL_STEP WHERE REQ_ID=? AND APPROVER_EMP_NO=?", id2, HEAD));
        // 결재선(step)에 없는 팀장은 결재 자격(eligibility)에서 403 — 승인 반영(applyReopen)까지 가지 않는다
        assertEquals(403, status(decide(id2, LEAD, "APPROVE", "")));
        MvcResult ok = decide(id2, HEAD, "APPROVE", "");
        assertEquals(body(ok), 200, status(ok));
        assertEquals("NONE", ps(SALES).path("status").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND REV_NO=3 AND MARK_CD='NONE' AND PREV_MARK_CD='DONE'", bid));
    }

    @Test
    public void R14b_요청_뒤_다른_영업팀장이_담당에_들어오면_결재자_팀장_승인은_409_APPROVER_ROLE_MISMATCH() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));   // 이때는 팀장이 담당에 없어 결재자 = 영업팀장(LEAD)
        assertEquals(1, count("SELECT COUNT(*) FROM APPROVAL_STEP WHERE REQ_ID=? AND APPROVER_EMP_NO=?", id, LEAD));
        addAssignee("4159283");   // 다른 영업팀장(가상)이 담당에 합류 — 팀장 관련 건이 됨(결재자 LEAD 는 담당이 아니라 403 이 아니다)
        flushCache();
        MvcResult r = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(r), 409, status(r));
        assertEquals("APPROVER_ROLE_MISMATCH", code(r));
        assertNoReopenEffect();
    }

    @Test
    public void R19_결재자_팀장이_담당에_들어오면_승인_403_반려는_200_DONE_유지() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        addAssignee(LEAD);
        flushCache();
        assertEquals(403, status(decide(id, LEAD, "APPROVE", "")));   // applyReopen 의 담당 판정
        revertToPending(id);
        MvcResult rej = decide(id, LEAD, "REJECT", "보완 필요");
        assertEquals(body(rej), 200, status(rej));
        assertEquals("REJECTED", reqStatus(id));
        assertEquals("SUBMITTED", ps(SALES).path("status").asText());
        assertNoReopenEffect();
    }

    @Test
    public void R20_대기_중_관심_건으로_바뀌면_승인은_409_WATCH_APPROVAL_BLOCKED() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult r = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(r), 409, status(r));
        assertEquals("WATCH_APPROVAL_BLOCKED", code(r));
        assertNoReopenEffect();
    }

    @Test
    public void R21_요청자가_담당에서_빠진_뒤_승인은_409_REQUESTER_GONE() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        jdbc.update("UPDATE BID_ASSIGNMENT SET ACTIVE_YN = 0 WHERE BID_CASE_ID = ? AND EMP_NO = ?", bid, SALES);
        flushCache();
        MvcResult r = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(r), 409, status(r));
        assertEquals("REQUESTER_GONE", code(r));
        assertNoReopenEffect();
    }

    @Test
    public void R22_확정_취소_뒤_다시_제출_승인하고_다시_확정_취소하면_201_check_rev_증가() throws Exception {
        submitted();
        long id1 = created(reopen(SALES, OK_BODY));
        int rev1 = om.readTree(jdbc.queryForObject("SELECT PAYLOAD FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id1)).path("check_rev").asInt();
        assertEquals(200, status(decide(id1, LEAD, "APPROVE", "")));
        long sub = created(submit(SALES, "{}"));
        assertEquals(200, status(decide(sub, LEAD, "APPROVE", "")));
        assertEquals("SUBMITTED", ps(SALES).path("status").asText());
        long id2 = created(reopen(SALES, OK_BODY));
        int rev2 = om.readTree(jdbc.queryForObject("SELECT PAYLOAD FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id2)).path("check_rev").asInt();
        assertTrue("check_rev 가 늘어야 한다: " + rev1 + " → " + rev2, rev2 > rev1);
        assertEquals(2, reopenRows());
    }

    @Test
    public void R23_상세_키_팀장은_둘_다_false_스위치_켠_담당은_reopen_skip_available_true() throws Exception {
        submitted();
        JsonNode lead = ps(LEAD);
        assertFalse(lead.path("can_reopen").asBoolean());
        assertFalse(lead.path("can_cancel_reopen").asBoolean());
        assertFalse(ps(SALES).path("reopen_skip_available").asBoolean());   // 스위치 꺼짐
        settings.setApprovalSkip(true);
        flushCache();
        JsonNode s = ps(SALES);
        assertTrue(s.path("can_reopen").asBoolean());
        assertTrue(s.path("reopen_skip_available").asBoolean());
        assertFalse(ps(LEAD).path("reopen_skip_available").asBoolean());
    }

    @Test
    public void R24_사유에_개인정보_422_요청_행_0_감사_INVALID_1줄_서식_문자는_400() throws Exception {
        submitted();
        String pii = "900101-1234567";
        MvcResult r = reopen(SALES, "{\"section_cd\":\"PREP\",\"reason\":\"담당 " + pii + "\"}");
        assertEquals(body(r), 422, status(r));
        assertEquals("PII_DETECTED", code(r));
        assertFalse(body(r), body(r).contains(pii));
        assertEquals(0, reopenRows());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_REOPEN_SUBMIT' AND OUTCOME='INVALID'", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD LIKE 'LEAD_REOPEN_%'", bid));
        MvcResult bidi = reopen(SALES, "{\"section_cd\":\"PREP\",\"reason\":\"서류\\u202e오기\"}");   // JSON 이스케이프로 서식 문자(RLO)가 들어간다
        assertEquals(body(bidi), 400, status(bidi));
        assertEquals(0, reopenRows());
    }

    @Test
    public void R15_확정_취소_결재_중에는_중단이_409_REOPEN_PENDING() throws Exception {
        submitted();
        created(reopen(SALES, OK_BODY));
        MvcResult r = postJson(prepPath() + "/cancel", LEAD, "{\"reason\":\"가상 중단 사유\"}");
        assertEquals(body(r), 409, status(r));
        assertEquals("REOPEN_PENDING", code(r));
    }

    private JsonNode boardSubmitCell() throws Exception {
        MvcResult r = mockMvc.perform(get("/prep-board").header("X-Emp-No", SALES)).andReturn();
        assertEquals(body(r), 200, status(r));
        for (JsonNode row : json(r).path("rows")) {
            if (bid.equals(row.path("bid_case_id").asText())) { return row.path("cells").path("PROPOSAL_SUBMIT"); }
        }
        throw new AssertionError("현황판에 건이 없다");
    }

    private JsonNode listSubmitMark() throws Exception {
        for (JsonNode row : json(mockMvc.perform(get("/preps").header("X-Emp-No", SALES)).andReturn())) {
            if (bid.equals(row.path("bid_case_id").asText())) { return row.path("marks").path("submit"); }
        }
        throw new AssertionError("목록에 건이 없다");
    }

    private MvcResult putResult(String mark) throws Exception {
        return mockMvc.perform(put("/bidcases/" + bid + "/prep/board-checks/RESULT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mark_cd\":\"" + mark + "\",\"base_rev\":0}").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check")).andReturn();
    }

    private int resultRows() { return count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='RESULT'", bid); }

    @Test
    public void R25_확정_취소_대기_중_현황판과_목록의_제출_칸은_취소_대기_표기_DONE_유지() throws Exception {
        submitted();
        JsonNode before = boardSubmitCell();
        assertEquals("SUBMITTED", before.path("submit_status").asText());
        assertFalse(before.path("reopen_pending").asBoolean());
        assertTrue(before.path("status_label").isNull());
        created(reopen(SALES, OK_BODY));
        JsonNode cell = boardSubmitCell();
        assertEquals("DONE", cell.path("mark_cd").asText());
        assertEquals("REOPEN_PENDING", cell.path("submit_status").asText());
        assertTrue(cell.path("reopen_pending").asBoolean());
        assertEquals("취소 대기", cell.path("status_label").asText());
        JsonNode mark = listSubmitMark();
        assertEquals("DONE", mark.path("mark_cd").asText());
        assertEquals("REOPEN_PENDING", mark.path("submit_status").asText());
        assertEquals("취소 대기", mark.path("status_label").asText());
    }

    @Test
    public void R26_확정_취소_대기_중_결과_칸_저장은_409_REOPEN_PENDING_결과_행_0() throws Exception {
        submitted();
        created(reopen(SALES, OK_BODY));
        MvcResult r = putResult("WON");
        assertEquals(body(r), 409, status(r));
        assertEquals("REOPEN_PENDING", code(r));
        assertEquals(0, resultRows());
    }

    @Test
    public void R27_대기가_반려로_풀리면_결과_칸_저장_200() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        assertEquals(409, status(putResult("WON")));
        assertEquals(200, status(decide(id, LEAD, "REJECT", "사유 부족")));
        MvcResult r = putResult("WON");
        assertEquals(body(r), 200, status(r));
        assertEquals(1, resultRows());
        assertEquals("SUBMITTED", boardSubmitCell().path("submit_status").asText());
    }

    @Test
    public void R16_허가_열람자의_이력에는_확정_취소_줄이_없다() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        assertEquals(200, status(decide(id, LEAD, "APPROVE", "")));
        jdbc.update("INSERT INTO BID_PROPOSAL_REQ (REQ_ID, BID_CASE_ID, KIND_CD, SECTION_CD, SUBJECT_EMP_NO, REQUESTER_EMP_NO, APPROVER_EMP_NO, STATUS_CD, OPEN_KEY, CREATED_AT)"
                + " VALUES (990003, ?, 'VIEW', 'PREP', ?, ?, ?, 'APPROVED', NULL, ?)", bid, IT, IT, LEAD, "2026-12-07T00:00:00+09:00");
        flushCache();
        String own = body(mockMvc.perform(get(prepPath() + "/history").header("X-Emp-No", SALES)).andReturn());
        assertTrue(own, own.contains("LEAD_REOPEN_APPROVE"));
        MvcResult hist = mockMvc.perform(get(prepPath() + "/history").header("X-Emp-No", IT)).andReturn();
        assertEquals(body(hist), 200, status(hist));
        assertFalse(body(hist), body(hist).contains("LEAD_REOPEN_"));
    }

    @Test
    public void R17_대결자의_승인은_403() throws Exception {
        submitted();
        long id = created(reopen(SALES, OK_BODY));
        String from = Times.todayKst();
        String to = LocalDate.parse(from).plusDays(3).toString();
        MvcResult dep = postJson("/approval-deputies", LEAD, "{\"deputy_emp_no\":\"5640327\",\"start_date\":\"" + from
                + "\",\"end_date\":\"" + to + "\",\"reason\":\"출장\"}");
        assertEquals(body(dep), 200, status(dep));
        assertEquals(403, status(decide(id, "5640327", "APPROVE", "")));
        assertEquals("PENDING", reqStatus(id));
    }

    @Test
    public void R18_관심_건이면_409_WATCH_APPROVAL_BLOCKED() throws Exception {
        submitted();
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult r = reopen(SALES, OK_BODY);
        assertEquals(body(r), 409, status(r));
        assertEquals("WATCH_APPROVAL_BLOCKED", code(r));
        assertEquals(0, reopenRows());
    }
}
