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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 12-07 제안서 [제출] = 영업팀장 확인 결재(PREP_LEAD_CHECK)·기관 제출일. 준비는 PrepProposalFinalApiTest 와 같다(복사 — 그 파일은 고치지 않는다).
 * 등장인물(가상): 1대리 3918264(담당 영업)·강팀장 5047192(영업팀장)·3부장 2674805(영업부장)·5대리 4482971(IT).
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepProposalSubmitApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String IT = "4482971";
    private static final String INST = "nowon";
    private static final String TID = "task-ps-final-1";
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

    private MvcResult postJson(String path, String emp, String b) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(b).header("X-Emp-No", emp)).andReturn();
    }

    private String prepPath() { return "/bidcases/" + bid + "/prep"; }

    private MvcResult submitTo(String path, String emp, String b) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(b).header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "proposal_submit")).andReturn();
    }

    private MvcResult submit(String emp, String b) throws Exception { return submitTo(prepPath() + "/proposal-submit", emp, b); }

    private MvcResult submitInS3() throws Exception {
        return mockMvc.perform(post(prepPath() + "/proposal-submit").contentType(MediaType.APPLICATION_JSON).content("{}")
                .header("X-Emp-No", SALES).header("X-Screen-Id", "proposal_check")
                .header("X-Button-Id", "proposal_submit")).andReturn();
    }

    private long created(MvcResult r) throws Exception {
        assertEquals(body(r), 201, status(r));
        return json(r).path("req_id").asLong();
    }

    private MvcResult decide(long id, String emp, String decision, String comment) throws Exception {
        return postJson("/approval-requests/" + id + "/decide", emp, "{\"decision\":\"" + decision + "\",\"comment\":\"" + comment + "\"}");
    }

    private MvcResult putDate(String emp, String day, int base) throws Exception {
        return mockMvc.perform(put(prepPath() + "/proposal-submit/submitted-on").contentType(MediaType.APPLICATION_JSON)
                .content("{\"submitted_on\":\"" + day + "\",\"base_rev\":" + base + "}").header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "submitted_on_set")).andReturn();
    }

    private JsonNode ps(String emp) throws Exception {
        MvcResult d = mockMvc.perform(get(prepPath()).header("X-Emp-No", emp)).andReturn();
        assertEquals(body(d), 200, status(d));
        return json(d).path("proposal_submit");
    }

    private JsonNode prepsRow() throws Exception {
        for (JsonNode r : json(mockMvc.perform(get("/preps").header("X-Emp-No", SALES)).andReturn())) {
            if (bid.equals(r.path("bid_case_id").asText())) { return r; }
        }
        throw new AssertionError("목록에 건이 없다");
    }

    private String code(MvcResult r) throws Exception { return json(r).path("detail").path("code").asText(); }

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
                "dddddddddddddddddddddddddddddd01", "CHECKED", 1, SALES, "2026-12-05T00:00:00+09:00", 0);
        flushCache();
    }

    // ── 시험 ───────────────────────────────────────────────

    @Test
    public void 두_화면은_이사회_결과와_무관하게_같은_결재를_공유한다() throws Exception {
        ready();
        jdbc.update("UPDATE BOARD_MATERIAL SET RESULT_CD = 'REJECTED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertTrue(ps(SALES).path("can_submit").asBoolean());
        long id = created(submitInS3());
        assertEquals(id, ps(SALES).path("pending_req_id").asLong());
        assertEquals("SUBMIT_PENDING", code(submit(SALES, "{}")));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_CHECK_SUBMIT'"
                + " AND OUTCOME='OK' AND SCREEN_ID='proposal_check' AND UI_VALID=1", bid));
        assertEquals(200, status(decide(id, LEAD, "APPROVE", "")));   // 부결 상태에서도 승인된다(이사회 결과는 보지 않는다)
        assertEquals("SUBMITTED", ps(SALES).path("status").asText());
    }

    @Test
    public void 사전준비_중인_IN_PROGRESS_건도_제출을_요청할_수_있다() throws Exception {
        ready();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);   // 12-11 병행 — 사전준비 승인 없이도
        flushCache();
        assertTrue(ps(SALES).path("can_submit").asBoolean());
        created(submit(SALES, "{}"));
    }

    @Test
    public void S1_이사회_자료_행이_없어도_요청이_정상_생성된다() throws Exception {
        ready();
        jdbc.update("DELETE FROM BOARD_MATERIAL WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertTrue(ps(SALES).path("can_submit").asBoolean());
        created(submit(SALES, "{}"));
        assertEquals(1, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE = 'PREP_LEAD_CHECK'"));
    }

    @Test
    public void S2_시연_건너뛰기도_부결이어도_자동_승인된다() throws Exception {
        ready();
        jdbc.update("UPDATE BOARD_MATERIAL SET RESULT_CD = 'REJECTED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        settings.setApprovalSkip(true);
        MvcResult r = submit(SALES, "{\"skip_approval\":true}");
        created(r);
        assertEquals("SUBMITTED", json(r).path("status").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE = 'PREP_LEAD_CHECK'"));
    }

    @Test
    public void 빠진_과정은_409_SUBMIT_INCOMPLETE_정해진_순서() throws Exception {
        MvcResult r = submit(SALES, "{}");
        assertEquals(body(r), 409, status(r));
        JsonNode d = json(r).path("detail");
        assertEquals("SUBMIT_INCOMPLETE", d.path("code").asText());
        String[] want = {"PROPOSAL_DUE", "FINAL_SUBMIT_DUE", "PROPOSAL_FINAL", "SUBMIT_DOCS", "PROP_APPR"};   // NEXT 196 — 담당자 배정 항목 빠짐
        assertEquals(want.length, d.path("missing").size());
        for (int i = 0; i < want.length; i++) {
            assertEquals(want[i], d.path("missing").get(i).path("code").asText());
        }
        assertEquals("제안서 작성기한", d.path("missing").get(0).path("label").asText());
        assertEquals("제안서 공고 마감일", d.path("missing").get(1).path("label").asText());
        assertEquals("제안서 확정본(최종 결재 완료)", d.path("missing").get(2).path("label").asText());
        assertFalse(d.path("missing").get(0).has("detail"));
        assertEquals("필수 서류 목록이 없습니다", d.path("missing").get(3).path("detail").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE = 'PREP_LEAD_CHECK'"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_CHECK_SUBMIT' AND OUTCOME='BLOCKED'", bid));
    }

    // ── 12-15 공고 마감일 필수 ─────────────────────────────

    private void removeOfficialDue() throws Exception {
        jdbc.update("DELETE FROM BID_PREP_PLAN WHERE BID_CASE_ID = ? AND STEP_CD = 'FINAL_SUBMIT_DUE'", bid);
        flushCache();
    }

    @Test
    public void 공고_마감일이_없으면_409_SUBMIT_INCOMPLETE() throws Exception {
        ready();
        removeOfficialDue();
        MvcResult r = submit(SALES, "{}");
        assertEquals(body(r), 409, status(r));
        assertEquals("SUBMIT_INCOMPLETE", code(r));
        JsonNode miss = json(r).path("detail").path("missing");
        assertEquals(1, miss.size());
        assertEquals("FINAL_SUBMIT_DUE", miss.get(0).path("code").asText());
        assertEquals("제안서 공고 마감일", miss.get(0).path("label").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE = 'PREP_LEAD_CHECK'"));
    }

    @Test
    public void 금고_건은_수기_입력이_없어도_공고_마감일이_있으면_제출된다() throws Exception {
        ready();
        removeOfficialDue();
        jdbc.update("INSERT INTO EXT_CHECK (CHECK_KEY, INSTITUTION_ID, BATCH_ID, CHECK_ID, CHECKED_AT, SOURCE_KIND, SOURCE_SLUG, STATUS_CD,"
                        + " DEADLINE_AT, IMPORTED_AT) VALUES (?, ?, '2026-12-08_0700_test196', 'c-196-1', ?, 'notice', 'eminwon', 'found', ?, ?)",
                String.format("s196%028d", 1), INST, "2099-01-01T07:00:00+09:00", "2026-12-28", "2099-01-01T07:00:00+09:00");
        flushCache();
        created(submit(SALES, "{}"));
    }

    @Test
    public void 승인_때_공고_마감일이_없으면_409_SUBMIT_INCOMPLETE() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        removeOfficialDue();
        MvcResult r = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(r), 409, status(r));
        assertEquals("SUBMIT_INCOMPLETE", code(r));
        assertEquals("FINAL_SUBMIT_DUE", json(r).path("detail").path("missing").get(0).path("code").asText());
        assertEquals("PENDING", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id));
    }

    @Test
    public void 시연_건너뛰기도_공고_마감일이_없으면_409이고_요청이_생기지_않는다() throws Exception {
        ready();
        removeOfficialDue();
        settings.setApprovalSkip(true);
        MvcResult r = submit(SALES, "{\"skip_approval\":true}");
        assertEquals(body(r), 409, status(r));
        assertEquals("SUBMIT_INCOMPLETE", code(r));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE = 'PREP_LEAD_CHECK'"));
    }

    @Test
    public void 구비서류가_일부만_준비면_필수_n건_중_m건() throws Exception {
        ready();
        doc(3, 0);
        flushCache();
        MvcResult r = submit(SALES, "{}");
        assertEquals(409, status(r));
        JsonNode miss = json(r).path("detail").path("missing");
        assertEquals(1, miss.size());
        assertEquals("SUBMIT_DOCS", miss.get(0).path("code").asText());
        assertEquals("필수 3건 중 2건 준비", miss.get(0).path("detail").asText());
    }

    @Test
    public void 담당_아닌_사람과_없는_건은_같은_403() throws Exception {
        ready();
        MvcResult notMine = submit(LEAD, "{}");
        MvcResult none = submitTo("/bidcases/NO-SUCH-CASE-1/prep/proposal-submit", SALES, "{}");
        assertEquals(403, status(notMine));
        assertEquals(403, status(none));
        assertEquals(json(notMine).path("detail").toString(), json(none).path("detail").toString());
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE = 'PREP_LEAD_CHECK'"));
    }

    @Test
    public void 화면_정보가_없으면_400_UI_ID_REQUIRED() throws Exception {
        ready();
        MvcResult r = postJson(prepPath() + "/proposal-submit", SALES, "{}");
        assertEquals(400, status(r));
        assertEquals("UI_ID_REQUIRED", code(r));
    }

    @Test
    public void 올리면_201_PENDING_상세_목록_이력() throws Exception {
        ready();
        MvcResult r = submit(SALES, "{}");
        long id = created(r);
        assertEquals("PENDING", json(r).path("status").asText());
        assertFalse(json(r).path("auto_approved").asBoolean());
        JsonNode s = ps(SALES);
        assertEquals("PENDING", s.path("status").asText());
        assertEquals(id, s.path("pending_req_id").asLong());
        assertTrue(s.path("can_cancel").asBoolean());
        assertFalse(s.path("can_submit").asBoolean());
        assertEquals("SUBMIT_PENDING", s.path("submit_block").asText());
        assertTrue(s.path("approved_on").isNull());
        assertTrue(s.path("submitted_on").isNull());
        assertEquals("SUBMIT_PENDING", code(submit(SALES, "{}")));
        assertEquals("IN_PROGRESS", prepsRow().path("marks").path("submit").path("mark_cd").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM APPROVAL_STEP WHERE REQ_ID=? AND APPROVER_EMP_NO=?", id, LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_CHECK_SUBMIT' AND OUTCOME='OK' AND TASK_CD='CK_PROPOSAL_SUBMIT' AND ACTOR_EMP_NO=?", bid, SALES));
        String hist = body(mockMvc.perform(get(prepPath() + "/history").header("X-Emp-No", SALES)).andReturn());
        assertTrue(hist, hist.contains("제안서 제출 — 팀장 확인 요청"));
    }

    /** 12-13 A7 — 제출 확인 결재 중에는 중단 단추가 비활성(이유 SUBMIT_PENDING)이고 중단은 409. */
    @Test
    public void 제출_확인_결재_중이면_중단_단추는_비활성이고_중단은_409_SUBMIT_PENDING() throws Exception {
        ready();
        created(submit(SALES, "{}"));
        MvcResult d = mockMvc.perform(get(prepPath()).header("X-Emp-No", LEAD)).andReturn();
        assertEquals(body(d), 200, status(d));
        JsonNode v = json(d).path("viewer");
        assertNotEquals("NONE", v.path("stop_kind").asText());
        assertEquals("SUBMIT_PENDING", v.path("cancel_blocked_reason").asText());
        assertFalse(v.path("can_cancel").asBoolean());
        MvcResult a = mockMvc.perform(post(prepPath() + "/cancel").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"가상 사유\"}")
                .header("X-Emp-No", LEAD).header("X-Screen-Id", "prep_detail").header("X-Button-Id", "cancel_prep")).andReturn();
        assertEquals(body(a), 409, status(a));
        assertEquals("SUBMIT_PENDING", code(a));
    }

    @Test
    public void 팀장이_승인하면_SUBMITTED_approved_on_오늘() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        MvcResult d = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(d), 200, status(d));
        JsonNode s = ps(SALES);
        assertEquals("SUBMITTED", s.path("status").asText());
        assertEquals(Times.todayKst(), s.path("approved_on").asText());
        assertTrue(s.path("submitted_on").isNull());
        assertTrue(s.path("can_set_submitted_on").asBoolean());
        assertEquals("ALREADY_SUBMITTED", s.path("submit_block").asText());
        assertEquals("ALREADY_SUBMITTED", code(submit(SALES, "{}")));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_CHECK_APPROVE' AND OUTCOME='OK'", bid));
        assertEquals("DONE", prepsRow().path("marks").path("submit").path("mark_cd").asText());
    }

    @Test
    public void 반려하면_시작_전으로_돌아가고_다시_올릴_수_있다() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        assertEquals(200, status(decide(id, LEAD, "REJECT", "보완 필요")));
        JsonNode s = ps(SALES);
        assertEquals("NONE", s.path("status").asText());
        assertTrue(s.path("can_submit").asBoolean());
        assertFalse(s.has("reason"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND REV_NO=2 AND MARK_CD='NONE'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='LEAD_CHECK_REJECT' AND REASON IS NULL", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=? AND CONTENT LIKE ?", SALES, "%보완 필요%"));
        created(submit(SALES, "{}"));
    }

    @Test
    public void 요청자만_취소하고_팀장_취소는_403() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        assertEquals(403, status(postJson("/approval-requests/" + id + "/cancel", LEAD, "{}")));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_CHECK_WITHDRAW' AND OUTCOME='DENIED'", bid));
        assertEquals(200, status(postJson("/approval-requests/" + id + "/cancel", SALES, "{}")));
        assertEquals("NONE", ps(SALES).path("status").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_CHECK_WITHDRAW' AND OUTCOME='OK'", bid));
    }

    @Test
    public void 시연_건너뛰기는_스위치_켜짐에서만_처리자는_팀장() throws Exception {
        ready();
        MvcResult off = submit(SALES, "{\"skip_approval\":true}");
        assertEquals(403, status(off));
        assertEquals("APPROVAL_SKIP_OFF", code(off));
        settings.setApprovalSkip(true);
        MvcResult r = submit(SALES, "{\"skip_approval\":true}");
        long id = created(r);
        assertEquals("SUBMITTED", json(r).path("status").asText());
        assertTrue(json(r).path("auto_approved").asBoolean());
        assertEquals(LEAD, jdbc.queryForObject("SELECT ACTED_BY FROM APPROVAL_STEP WHERE REQ_ID = ?", String.class, id));
        assertEquals("APPROVED", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_CHECK_APPROVE' AND OUTCOME='OK'"
                + " AND TASK_CD='DEMO_SKIP' AND ACTOR_EMP_NO=? AND EMP_VERIFIED=0", bid, LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_CHECK_SUBMIT' AND OUTCOME='OK' AND ACTOR_EMP_NO=?", bid, SALES));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND MARK_CD='DONE' AND ACTOR_EMP_NO=? AND EMP_VERIFIED=0", bid, LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='결재결과' AND RECIPIENT=? AND CONTENT LIKE '%[시연 자동 승인]%' AND SENDER=(SELECT NAME FROM USERS WHERE EMP_NO=?)", SALES, LEAD));
    }

    @Test
    public void 기관_제출일은_승인_뒤_담당_영업이_적고_미래_형식_개정을_막는다() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        String today = Times.todayKst();
        String yesterday = LocalDate.parse(today).minusDays(1).toString();
        String tomorrow = LocalDate.parse(today).plusDays(1).toString();
        assertEquals("NOT_SUBMITTED", code(putDate(SALES, today, 0)));
        assertEquals(200, status(decide(id, LEAD, "APPROVE", "")));
        assertEquals(403, status(putDate(LEAD, today, 0)));
        assertEquals("BAD_DATE", code(putDate(SALES, tomorrow, 0)));
        assertEquals("BAD_DATE", code(putDate(SALES, "2026/12/01", 0)));
        MvcResult ok = putDate(SALES, yesterday, 0);
        assertEquals(body(ok), 200, status(ok));
        assertEquals(1, json(ok).path("submitted_rev").asInt());
        JsonNode s = ps(SALES);
        assertEquals(yesterday, s.path("submitted_on").asText());
        assertEquals(today, s.path("approved_on").asText());
        assertEquals(1, s.path("submitted_rev").asInt());
        assertEquals("STALE_CHECK", code(putDate(SALES, today, 0)));
        assertEquals(200, status(putDate(SALES, today, 1)));
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='SUBMIT_DATE_SET' AND REASON IS NULL", bid));
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SUBMIT_DATE_SET' AND OUTCOME='OK' AND TASK_CD='CK_SUBMIT_DATE'", bid));
        assertEquals("DONE", jdbc.queryForObject("SELECT MARK_CD FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND REV_NO=2", String.class, bid));
    }

    @Test
    public void 요청자가_담당에서_빠지면_대기_요청이_자동_취소된다() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        settings.setApprovalSkip(true);   // 12-08 — 담당자 변경은 결재. 시연 건너뛰기로 같은 요청에서 반영
        MvcResult ch = postJson(prepPath() + "/assignees/change", LEAD,
                "{\"add_emp_nos\":[\"" + LEAD + "\"],\"remove_emp_nos\":[\"" + SALES + "\"],\"reason\":\"인사 이동\",\"skip_approval\":true}");
        assertEquals(body(ch), 200, status(ch));
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id));
        assertEquals("담당 해제로 자동 취소", jdbc.queryForObject("SELECT RESULT_NOTE FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='PROPOSAL_SUBMIT' AND REV_NO=2 AND MARK_CD='NONE'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='LEAD_CHECK_CANCEL'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='LEAD_CHECK_CANCEL' AND OUTCOME='OK'", bid));
    }

    @Test
    public void 결재_중이면_중단은_409_SUBMIT_PENDING() throws Exception {
        ready();
        created(submit(SALES, "{}"));
        MvcResult r = postJson(prepPath() + "/cancel", LEAD, "{\"reason\":\"가상 중단 사유\"}");
        assertEquals(body(r), 409, status(r));
        assertEquals("SUBMIT_PENDING", code(r));
    }

    @Test
    public void 결재_없는_옛_진행_체크는_시작_전으로_읽는다() throws Exception {
        ready();
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'PROPOSAL_SUBMIT', 1, 'IN_PROGRESS', NULL, '2026-11-30', ?, '1대리', 0, 'seed', 'seed', 1, '2026-11-30T00:00:00+09:00')",
                bid, SALES);
        flushCache();
        JsonNode m = prepsRow().path("marks").path("submit");
        assertEquals("NONE", m.path("mark_cd").asText());
        assertTrue(m.path("marked_on").isNull());
        JsonNode s = ps(SALES);
        assertEquals("NONE", s.path("status").asText());
        assertTrue(s.path("can_submit").asBoolean());
        long id = created(submit(SALES, "{}"));
        assertEquals(200, status(decide(id, LEAD, "APPROVE", "")));   // check_rev = 2 와 진행 행 개정이 맞는다
        assertEquals("SUBMITTED", ps(SALES).path("status").asText());
    }

    @Test
    public void 영업팀장이_담당에_있으면_영업부장이_결재한다() throws Exception {
        ready();
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, LEAD, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
        long id = created(submit(SALES, "{}"));
        assertEquals(1, count("SELECT COUNT(*) FROM APPROVAL_STEP WHERE REQ_ID=? AND APPROVER_EMP_NO=?", id, HEAD));
        assertEquals(403, status(decide(id, LEAD, "APPROVE", "")));
        MvcResult ok = decide(id, HEAD, "APPROVE", "");
        assertEquals(body(ok), 200, status(ok));
        assertEquals("SUBMITTED", ps(SALES).path("status").asText());
    }

    // ── 12-07 security·qa 지적 반영 ────────────────────────────

    @Test
    public void M3_허가_열람자의_이력에는_제출_확인과_제출일_줄이_없고_상세_proposal_submit은_null() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        assertEquals(200, status(decide(id, LEAD, "APPROVE", "")));
        assertEquals(200, status(putDate(SALES, Times.todayKst(), 0)));
        jdbc.update("INSERT INTO BID_PROPOSAL_REQ (REQ_ID, BID_CASE_ID, KIND_CD, SECTION_CD, SUBJECT_EMP_NO, REQUESTER_EMP_NO, APPROVER_EMP_NO, STATUS_CD, OPEN_KEY, CREATED_AT)"
                + " VALUES (990002, ?, 'VIEW', 'PREP', ?, ?, ?, 'APPROVED', NULL, ?)", bid, IT, IT, LEAD, "2026-12-07T00:00:00+09:00");
        flushCache();
        String own = body(mockMvc.perform(get(prepPath() + "/history").header("X-Emp-No", SALES)).andReturn());
        assertTrue(own, own.contains("LEAD_CHECK_APPROVE") && own.contains("SUBMIT_DATE_SET"));   // 담당 본인에게는 보인다
        MvcResult hist = mockMvc.perform(get(prepPath() + "/history").header("X-Emp-No", IT)).andReturn();
        assertEquals(body(hist), 200, status(hist));
        String h = body(hist);
        assertTrue(h, h.contains("event_cd"));
        assertFalse(h, h.contains("LEAD_CHECK_"));
        assertFalse(h, h.contains("SUBMIT_DATE_SET"));
        MvcResult d = mockMvc.perform(get(prepPath()).header("X-Emp-No", IT)).andReturn();
        assertEquals(body(d), 200, status(d));
        assertTrue(json(d).path("proposal_submit").isNull());
    }

    @Test
    public void 승인_때_구비서류가_풀려_있으면_409_SUBMIT_INCOMPLETE() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        jdbc.update("UPDATE BID_PREP_DOC_ITEM SET CHECKED_YN = 0 WHERE BID_CASE_ID = ? AND SORT_NO = 1", bid);
        flushCache();
        MvcResult r = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(r), 409, status(r));
        assertEquals("SUBMIT_INCOMPLETE", code(r));
        assertEquals("SUBMIT_DOCS", json(r).path("detail").path("missing").get(0).path("code").asText());
    }

    @Test
    public void 승인_때_결과가_탈락이면_409_CASE_CLOSED() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RESULT', 1, 'LOST', NULL, ?, ?, '1대리', 0, 'seed', 'seed', 1, ?)",
                bid, Times.todayKst(), SALES, Times.nowIso());
        flushCache();
        MvcResult r = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(r), 409, status(r));
        assertEquals("CASE_CLOSED", code(r));
    }

    @Test
    public void 승인_때_요청자가_담당에서_빠져_있으면_409_REQUESTER_GONE() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        jdbc.update("UPDATE BID_ASSIGNMENT SET ACTIVE_YN = 0 WHERE BID_CASE_ID = ? AND EMP_NO = ?", bid, SALES);
        flushCache();
        MvcResult r = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(r), 409, status(r));
        assertEquals("REQUESTER_GONE", code(r));
    }

    @Test
    public void 승인_때_관심_건으로_바뀌어_있으면_409_WATCH_APPROVAL_BLOCKED() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult r = decide(id, LEAD, "APPROVE", "");
        assertEquals(body(r), 409, status(r));
        assertEquals("WATCH_APPROVAL_BLOCKED", code(r));
    }

    @Test
    public void 대결자의_승인은_403이고_관리자의_취소도_403() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        String from = Times.todayKst();
        String to = LocalDate.parse(from).plusDays(3).toString();
        MvcResult dep = postJson("/approval-deputies", LEAD, "{\"deputy_emp_no\":\"5640327\",\"start_date\":\"" + from
                + "\",\"end_date\":\"" + to + "\",\"reason\":\"출장\"}");
        assertEquals(body(dep), 200, status(dep));
        assertEquals(403, status(decide(id, "5640327", "APPROVE", "")));
        assertEquals(403, status(postJson("/approval-requests/" + id + "/cancel", "8203417", "{}")));
        assertEquals("PENDING", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id));
    }

    @Test
    public void 현황판_PUT_SUBMIT_DATE는_404이고_행이_생기지_않는다() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        assertEquals(200, status(decide(id, LEAD, "APPROVE", "")));
        MvcResult r = mockMvc.perform(put("/bidcases/" + bid + "/prep/board-checks/SUBMIT_DATE").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mark_cd\":\"DONE\",\"base_rev\":0}").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check")).andReturn();
        assertEquals(body(r), 404, status(r));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='SUBMIT_DATE'", bid));
    }

    @Test
    public void 제출일_경계_없는_날짜는_BAD_DATE이고_같은_날짜_재저장은_saved_false() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        assertEquals(200, status(decide(id, LEAD, "APPROVE", "")));
        assertEquals("BAD_DATE", code(putDate(SALES, "2026-02-30", 0)));
        String today = Times.todayKst();
        MvcResult first = putDate(SALES, today, 0);
        assertEquals(body(first), 200, status(first));
        assertTrue(json(first).path("saved").asBoolean());
        MvcResult again = putDate(SALES, today, 1);
        assertEquals(body(again), 200, status(again));
        assertFalse(json(again).path("saved").asBoolean());
        assertEquals(1, json(again).path("submitted_rev").asInt());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='SUBMIT_DATE_SET'", bid));
    }

    @Test
    public void 담당에_들어온_결재자는_승인_단추는_꺼지고_반려_can_reject는_켜진다() throws Exception {
        ready();
        long id = created(submit(SALES, "{}"));
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, LEAD, SALES, "2026-12-07T00:00:00+09:00");   // 결재자가 담당에 들어오면 서버는 승인만 막고 반려는 받는다
        flushCache();
        JsonNode mine = null;
        for (JsonNode n : json(mockMvc.perform(get("/approval-requests").param("box", "inbox").header("X-Emp-No", LEAD)).andReturn()).path("items")) {
            if (n.path("req_id").asLong() == id) { mine = n; }
        }
        assertTrue("결재함에 요청이 있어야 한다", mine != null);
        assertFalse(mine.path("can_decide").asBoolean());
        assertTrue(mine.path("can_reject").asBoolean());
        assertEquals(403, status(decide(id, LEAD, "APPROVE", "")));
        // 이 시험 클래스는 @Transactional 한 트랜잭션이라 403 에서 서비스가 '롤백 표시'만 하고 앞서 쓴 승인 행은 남는다(운영에서는 실제로 되돌아감).
        // 그 시험 인공물을 되돌려 반려를 시험한다 — 서버 코드는 승인 403 뒤에도 요청을 PENDING 으로 되돌린다.
        jdbc.update("UPDATE APPROVAL_STEP SET STATUS = 'PENDING', ACTED_BY = NULL, ACTED_AT = NULL WHERE REQ_ID = ?", id);
        jdbc.update("UPDATE APPROVAL_REQUEST SET STATUS = 'PENDING', DECIDED_AT = NULL, RESULT_NOTE = NULL WHERE REQ_ID = ?", id);
        MvcResult rej = decide(id, LEAD, "REJECT", "보완 필요");
        assertEquals(body(rej), 200, status(rej));
    }

    // ── 148 S2 제안 준비 현황 재료(proposal_prep) ───────────────────

    private JsonNode boardRow(String emp) throws Exception {
        MvcResult r = mockMvc.perform(get("/prep-board?scope=mine").header("X-Emp-No", emp)).andReturn();
        assertEquals(body(r), 200, status(r));
        JsonNode b = json(r);
        assertEquals(3, b.path("due_soon_days").asInt());
        for (JsonNode row : b.path("rows")) {
            if (bid.equals(row.path("bid_case_id").asText())) { return row; }
        }
        throw new AssertionError("현황 표에 건이 없다");
    }

    private String day(int plusDays) { return LocalDate.parse(Times.todayKst()).plusDays(plusDays).toString(); }

    /** 작성 중이지만 완료된 칸은 하나도 없는 상태(디자이너 최종완료·서류·품의 없음). */
    private void writingOnly() throws Exception {
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'WRITING' WHERE BID_CASE_ID = ?", bid);
        flushCache();
    }

    private void assertThreeStates(JsonNode pp, String want) {
        assertEquals(want, pp.path("proposal").path("state").asText());
        assertEquals(want, pp.path("docs").path("state").asText());
        assertEquals(want, pp.path("appr").path("state").asText());
    }

    @Test
    public void S2_A1_현황_표_재료는_내부_마감_세_칸_완료_행사_날짜를_싣고_기존_칸은_그대로다() throws Exception {
        ready();
        plan("BOARD", "TARGET", "2026-12-10");
        JsonNode row = boardRow(SALES);
        JsonNode pp = row.path("proposal_prep");
        assertTrue(pp.path("known").asBoolean());
        assertEquals(DUE, pp.path("due_internal").asText());
        assertFalse(pp.path("due_internal_tbd").asBoolean());
        assertTrue(pp.path("proposal").path("done").asBoolean());
        assertEquals("DONE", pp.path("proposal").path("state").asText());
        assertEquals(2, pp.path("docs").path("total").asInt());
        assertTrue(pp.path("docs").path("done").asBoolean());
        assertTrue(pp.path("appr").path("done").asBoolean());
        assertEquals("NONE", pp.path("submit").path("status").asText());
        assertEquals("2026-12-10", pp.path("events").path("board").asText());
        assertTrue(pp.path("events").path("fin_committee").isNull());
        assertEquals("DONE", row.path("cells").path("PROPOSAL").path("mark_cd").asText());
        assertEquals("AUTO", row.path("cells").path("PROPOSAL").path("source").asText());
    }

    @Test
    public void S2_A3_내부_마감이_어제면_미완료_세_칸이_모두_OVERDUE이고_날짜는_하나다() throws Exception {
        writingOnly();
        jdbc.update("INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, PREV_PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,"
                        + " SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, DATE_TBD_YN) VALUES (?,?,?,?,?,NULL,?,?,0,?,?,0,?,0)",
                bid, "PROPOSAL", 1, "TARGET", day(-1), SALES, "1대리", "prep_detail", "plan_set", "2026-12-05T00:00:00+09:00");
        JsonNode pp = boardRow(SALES).path("proposal_prep");
        assertEquals(day(-1), pp.path("due_internal").asText());
        assertThreeStates(pp, "OVERDUE");
    }

    @Test
    public void S2_A4_내부_마감이_오늘_3일_뒤면_세_칸이_DUE_SOON이다() throws Exception {
        writingOnly();
        jdbc.update("INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, PREV_PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,"
                        + " SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, DATE_TBD_YN) VALUES (?,?,?,?,?,NULL,?,?,0,?,?,0,?,0)",
                bid, "PROPOSAL", 1, "TARGET", day(3), SALES, "1대리", "prep_detail", "plan_set", "2026-12-05T00:00:00+09:00");
        assertThreeStates(boardRow(SALES).path("proposal_prep"), "DUE_SOON");
    }

    @Test
    public void S2_A5_내부_마감을_미정으로_저장한_건은_날짜_null_tbd_true_PROGRESS다() throws Exception {
        writingOnly();
        jdbc.update("INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, PREV_PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,"
                        + " SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, DATE_TBD_YN) VALUES (?,?,?,?,NULL,NULL,?,?,0,?,?,0,?,1)",
                bid, "PROPOSAL", 1, "TARGET", SALES, "1대리", "prep_detail", "plan_set", "2026-12-05T00:00:00+09:00");
        JsonNode pp = boardRow(SALES).path("proposal_prep");
        assertTrue(pp.path("due_internal").isNull());
        assertTrue(pp.path("due_internal_tbd").asBoolean());
        assertThreeStates(pp, "PROGRESS");
    }

    @Test
    public void S2_A6_제출_칸은_공고_제출_마감으로_판정하고_세_칸은_내부_마감_그대로다() throws Exception {
        writingOnly();
        jdbc.update("INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, PREV_PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,"
                        + " SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, DATE_TBD_YN) VALUES (?,?,?,?,?,NULL,?,?,0,?,?,0,?,0)",
                bid, "PROPOSAL", 1, "TARGET", day(-1), SALES, "1대리", "prep_detail", "plan_set", "2026-12-05T00:00:00+09:00");
        jdbc.update("INSERT INTO EXT_CHECK (CHECK_KEY, INSTITUTION_ID, BATCH_ID, CHECK_ID, CHECKED_AT, SOURCE_KIND, SOURCE_SLUG, STATUS_CD,"
                        + " DEADLINE_AT, IMPORTED_AT) VALUES (?, ?, '2026-12-08_0700_test148', 'c-148-1', ?, 'notice', 'eminwon', 'found', ?, ?)",
                String.format("s148%028d", 1), INST, "2099-01-01T07:00:00+09:00", day(2), "2099-01-01T07:00:00+09:00");
        flushCache();
        JsonNode pp = boardRow(SALES).path("proposal_prep");
        assertEquals(day(2), pp.path("submit").path("due_notice").asText());
        assertEquals("DUE_SOON", pp.path("submit").path("state").asText());
        assertThreeStates(pp, "OVERDUE");
    }

    @Test
    public void S2_A9_전산은_짧은_표이고_영업_키가_새지_않는다() throws Exception {
        MvcResult r = mockMvc.perform(get("/prep-board?scope=mine").header("X-Emp-No", IT)).andReturn();
        assertEquals(200, status(r));   // NEXT 200 — 전산 짧은 표(영업 표 키는 없다)
        assertTrue(body(r).contains("\"view\":\"IT\""));
        assertFalse(body(r).contains("proposal_prep"));
        assertFalse(body(r).contains("due_soon_days"));
    }

    @Test
    public void DC_A1_작성_전_건도_위원회_PT_날짜로_칠하고_PT를_대상_아님으로_하면_날짜가_빠진다() throws Exception {
        plan("FIN_COMMITTEE", "EVENT", day(-1));
        plan("PT", "EVENT", day(2));
        flushCache();
        JsonNode pp = boardRow(SALES).path("proposal_prep");
        assertEquals("OVERDUE", pp.path("due_cells").path("FIN_COMMITTEE").path("state").asText());
        assertEquals("DUE_SOON", pp.path("due_cells").path("PT").path("state").asText());
        // 12-11 병행 — 팀 결정 C: 개설 뒤부터 제안서 칸은 진행 중(PrepService.writeOpen)
        assertEquals("PROGRESS", pp.path("proposal").path("state").asText());
        MvcResult r = mockMvc.perform(put("/bidcases/" + bid + "/prep/board-checks/PT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mark_cd\":\"NA\",\"base_rev\":0}").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check")).andReturn();
        assertEquals(body(r), 200, status(r));
        pp = boardRow(SALES).path("proposal_prep");
        assertEquals("NA", pp.path("due_cells").path("PT").path("state").asText());
        assertTrue(pp.path("pt").path("date").isNull());
    }

    // 담당 해제 자동 취소와 동시 상신의 경합(FOR UPDATE 잠금 읽기)은 단일 트랜잭션 MockMvc 시험으로 두 스레드를 만들 수 없어 생략 — 보고서 참조.
}
