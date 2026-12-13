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
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 150 4단계 — 배정된 전산·디자이너 담당자가 영업팀장 승인으로 1구간(PREP) 열람 허가를 받으면 상세·이력을 읽는다(읽기 전용, 사번은 가린다).
 * 허가로도 닫힌 끝점(대본 Word·입찰 없음·계획일 GET·첨부 목록·제출서류 원문 줄)은 404 그대로다.
 * 시나리오 ③ A1 — 허가 없는 활성 제안서 담당은 상세를 2구간만 읽고(view_basis PROPOSAL_ASSIGNEE) 이력은 404.
 * 준비·도우미는 ProposalReadOnlyApiTest·ProposalAssignApiTest 와 같다(복사 — 그 파일들은 고치지 않는다). L01 가상 시드, 건 A 진행 중.
 * 등장인물: 1대리 3918264(담당 영업)·강팀장 5047192(영업팀장)·5대리 4482971(IT)·6과장 6295038(같은 팀 IT 팀장)·4사원 7130526.
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class ProposalViewGrantApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String IT = "4482971";
    private static final String IT_LEAD = "6295038";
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
        flushCache();
    }

    @After
    public void 스위치_복원() {
        settings.setApprovalSkip(false);
    }

    // ── 도우미(ProposalReadOnlyApiTest·ProposalAssignApiTest 방식 복사) ──────────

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

    private MvcResult putJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult deleteAs(String path, String emp) throws Exception {
        return mockMvc.perform(delete(path).header("X-Emp-No", emp)).andReturn();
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

    private void assignDone(String target, String approver) throws Exception {
        long id = created(postJson("/bidcases/" + bid + "/proposal-assignees/requests", SALES, "{\"emp_no\":\"" + target + "\"}"));
        assertEquals(200, status(decide(id, approver, "APPROVE")));
    }

    /** 1구간(PREP) 열람 요청 → 영업팀장 승인. */
    private void prepGrant() throws Exception {
        long vid = created(postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"PREP\"}"));
        assertEquals(200, status(decide(vid, LEAD, "APPROVE")));
    }

    // ── 이 시험의 도우미 ─────────────────────────────────────────────

    private String prepPath() {
        return "/bidcases/" + bid + "/prep";
    }

    private int actCount(String action, String taskCd, String outcome) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID = ? AND ACTION_CD = ? AND TASK_CD = ? AND OUTCOME = ?",
                Integer.class, bid, action, taskCd, outcome).intValue();
    }

    /** 접근 이력(ACCESS_LOG, 별도 트랜잭션이라 남는다) 가장 최근 API 줄의 DETAIL. */
    private String lastDetail(String path, String emp) {
        List<String> rows = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='GET' AND REQ_PATH=? AND EMP_NO=? ORDER BY LOG_ID DESC",
                String.class, path, emp);
        assertFalse(path, rows.isEmpty());
        return rows.get(0);
    }

    /** 모든 마디를 돌며 키가 emp_no 이거나 _emp_no 로 끝나면 값이 null 인지 확인한다. */
    private static void emptyEmpNos(JsonNode n) {
        if (n.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = n.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                String k = e.getKey();
                if ("emp_no".equals(k) || k.endsWith("_emp_no")) {
                    assertTrue(k + " = " + e.getValue(), e.getValue().isNull());
                } else {
                    emptyEmpNos(e.getValue());
                }
            }
        } else if (n.isArray()) {
            for (JsonNode c : n) {
                emptyEmpNos(c);
            }
        }
    }

    private static boolean hasEmpNo(JsonNode arr, String keyName, String emp) {
        for (JsonNode c : arr) {
            if (emp.equals(c.path(keyName).asText())) {
                return true;
            }
        }
        return false;
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void 허가_전_상세는_2구간만_이력은_404() throws Exception {
        assignDone(IT, IT_LEAD);
        jdbc.update("INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, PREV_PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,"
                + " SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, DATE_TBD_YN) VALUES (?,?,?,?,?,NULL,?,?,0,?,?,0,?,0)",
                bid, "PT", 1, "EVENT", "2026-12-20", SALES, "1대리", "prep_detail", "plan_set", "2026-12-05T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_EVENT_SCHED (BID_CASE_ID, EVENT_CD, REV_NO, START_TIME, PLACE, ATTEND_CEO_CD, ATTEND_EXEC_CD, ATTEND_DEPT_CD,"
                + " CHANGED_CD, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?,?,?,?,?,?,?,?,?,?,?,0,?,?,0,?)",
                bid, "PT", 1, "14:30", "가상 본점 대회의실", "UNSET", "UNSET", "UNSET", "TIME,PLACE", SALES, "1대리", "event_sched", "event_save", "2026-12-05T00:00:00+09:00");
        flushCache();
        MvcResult d = getAs(prepPath(), IT);
        assertEquals(body(d), 200, status(d));
        JsonNode o = json(d);
        assertEquals("PROPOSAL_ASSIGNEE", o.path("view_basis").asText());
        // 1구간 — 키는 있고 값은 비어 있다(영업이 보는 stages 는 비어 있지 않다)
        assertTrue(json(getAs(prepPath(), SALES)).path("stages").size() > 0);
        assertEquals(0, o.path("stages").size());
        assertEquals(0, o.path("tasks").size());
        for (String k : new String[]{"progress", "board_result", "confirmed_by", "confirmed_at", "open_request", "past_open_requests", "plan_request", "nobid_notice"}) {
            assertTrue(k, o.has(k) && o.path(k).isNull());
        }
        assertFalse(o.path("plan_approval_ready").asBoolean());
        // 2구간 — 값이 실린다
        assertEquals("ok", o.path("proposal_final_state").asText());
        assertTrue(o.path("proposal_assignee_count").isNumber());
        assertTrue(o.path("prop_appr_count").isNumber());
        assertTrue(o.path("proposal_submit").isObject());
        assertEquals("가상 본점 대회의실", o.path("presentation").path("place").asText());
        // 읽기 전용 — 참인 단추가 하나도 없다
        Iterator<Map.Entry<String, JsonNode>> it = o.path("viewer").fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            assertFalse(e.getKey(), e.getValue().isBoolean() && e.getValue().asBoolean());
        }
        assertFalse(o.path("can_edit_presentation").asBoolean());
        for (String k : new String[]{"can_submit", "can_cancel", "can_reopen", "can_set_submitted_on", "can_cancel_reopen"}) {
            assertFalse(k, o.path("proposal_submit").path(k).asBoolean());
        }
        emptyEmpNos(o);
        String text = body(d);
        assertFalse(text, text.contains(SALES));
        assertFalse(text, text.contains(LEAD));
        assertEquals(404, status(getAs(prepPath() + "/history", IT)));
    }

    @Test
    public void 담당만으로는_쓰기가_열리지_않는다() throws Exception {
        assignDone(IT, IT_LEAD);
        int[] codes = {
            status(postJson(prepPath() + "/tasks/T1/check", IT, "{}")),
            status(postJson(prepPath() + "/tasks/T1/uncheck", IT, "{}")),
            status(postJson(prepPath() + "/plan-approval-requests", IT, "{}")),
            status(postJson(prepPath() + "/start-writing", IT, "{}")),
            status(postJson(prepPath() + "/proposal-submit", IT, "{}")),
            status(postJson(prepPath() + "/assignees/change", IT, "{}")),
            status(putJson(prepPath() + "/plan-dates/PROPOSAL", IT, "{\"plan_date\":\"2027-03-15\",\"base_rev\":0}")),
            status(putJson(prepPath() + "/board-checks/PRESENT_DOC", IT, "{\"mark_cd\":\"DONE\",\"base_rev\":0}")),
        };
        for (int i = 0; i < codes.length; i++) {
            assertTrue("#" + i + " = " + codes[i], codes[i] == 403 || codes[i] == 404 || codes[i] == 409);
        }
    }

    @Test
    public void 담당만으로도_닫힌_끝점은_404() throws Exception {
        assignDone(IT, IT_LEAD);
        assertEquals(200, status(getAs(prepPath(), IT)));
        assertEquals(404, status(getAs(prepPath() + "/history", IT)));
        assertEquals(404, status(postJson(prepPath() + "/board-script-docx", IT, "{}")));
        int ack = status(postJson(prepPath() + "/nobid-ack", IT, "{}"));
        assertTrue("" + ack, ack == 403 || ack == 404);
        assertEquals(404, status(getAs(prepPath() + "/plan-dates", IT)));
        assertEquals(404, status(getAs(prepPath() + "/attachments", IT)));
        assertEquals(404, status(getAs(prepPath() + "/notice-scoring", IT)));
        assertEquals(404, status(getAs(prepPath() + "/submit-docs/import/1/lines", IT)));
    }

    @Test
    public void 담당_상세_감사와_접근_이력() throws Exception {
        assignDone(IT, IT_LEAD);
        assertEquals(200, status(getAs(prepPath(), IT)));
        assertEquals(1, actCount("VIEW", "VIEW_PROPOSAL", "OK"));
        String dd = lastDetail(prepPath(), IT);
        assertTrue(dd, dd.contains("nobid=P"));
        assertTrue(dd, dd.contains("via=proposal"));
        assertFalse(dd, dd.contains("via=grant"));
    }

    @Test
    public void 배정_안된_사람_끝난_건은_404_디자이너는_같은_모양() throws Exception {
        assignDone(DESIGNER, LEAD);
        assertEquals(404, status(getAs(prepPath(), IT)));        // 배정 전 IT
        assertEquals(404, status(getAs(prepPath(), IT_LEAD)));   // 결재자일 뿐 담당 아님
        MvcResult d = getAs(prepPath(), DESIGNER);
        assertEquals(body(d), 200, status(d));
        assertEquals("PROPOSAL_ASSIGNEE", json(d).path("view_basis").asText());
        emptyEmpNos(json(d));
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CANCELLED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertEquals(404, status(getAs(prepPath(), DESIGNER)));
    }

    @Test
    public void PREP_허가_뒤_상세_이력_200_읽기전용() throws Exception {
        assignDone(IT, IT_LEAD);
        prepGrant();
        MvcResult d = getAs(prepPath(), IT);
        assertEquals(body(d), 200, status(d));
        JsonNode o = json(d);
        assertEquals("PROPOSAL_GRANT_PREP", o.path("view_basis").asText());
        assertFalse(o.path("viewer").path("is_assignee").asBoolean());
        assertFalse(o.path("viewer").path("can_upload").asBoolean());
        for (JsonNode t : o.path("tasks")) {
            assertFalse(t.path("can_check").asBoolean());
        }
        assertTrue(o.path("nobid_notice").isNull());
        assertTrue(o.path("submit_docs").isObject() || o.path("submit_docs").isNull());
        MvcResult h = getAs(prepPath() + "/history", IT);
        assertEquals(body(h), 200, status(h));
        assertTrue(json(h).isArray());
    }

    /** 12-13 security F1·F2·F4 — 허가 열람·제안서 담당에게는 끝난 건 종류(case_status·end_kind)와 중단 종류·사유 종류가 null. */
    @Test
    public void 중단_종류와_끝난_건_종류는_허가_열람과_제안서_담당에게_null이다() throws Exception {
        assignDone(IT, IT_LEAD);
        jdbc.update("INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, REASON, STOP_KIND_CD, END_REASON_CD, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)"
                + " VALUES (?, 'CANCEL', 'WRITING', 'CANCELLED', '가상 사유', 'SUBMIT_END', 'BID_VOID', ?, 0, '2026-12-06T00:00:00+09:00')", bid, SALES);
        flushCache();
        JsonNode before = json(getAs(prepPath(), IT));   // 허가 전 = 제안서 담당
        assertEquals("PROPOSAL_ASSIGNEE", before.path("view_basis").asText());
        assertTrue(before.has("case_status") && before.path("case_status").isNull());
        assertTrue(before.has("end_kind") && before.path("end_kind").isNull());
        prepGrant();
        JsonNode o = json(getAs(prepPath(), IT));
        assertEquals("PROPOSAL_GRANT_PREP", o.path("view_basis").asText());
        assertTrue(o.has("case_status") && o.path("case_status").isNull());
        assertTrue(o.has("end_kind") && o.path("end_kind").isNull());
        assertEquals("ACTIVE", json(getAs(prepPath(), SALES)).path("case_status").asText());   // 영업 담당은 그대로 본다
        boolean seen = false;
        for (JsonNode h : json(getAs(prepPath() + "/history", IT))) {
            if ("CANCEL".equals(h.path("event_cd").asText())) {
                seen = true;
                assertTrue(h.has("stop_kind") && h.path("stop_kind").isNull());
                assertTrue(h.has("end_reason_cd") && h.path("end_reason_cd").isNull());
                assertTrue(h.has("end_reason_name") && h.path("end_reason_name").isNull());
            }
        }
        assertTrue("이력에 CANCEL 줄이 있어야 한다", seen);
    }

    @Test
    public void 허가_열람_상세에_사번_값이_없다() throws Exception {
        assignDone(IT, IT_LEAD);
        prepGrant();
        MvcResult d = getAs(prepPath(), IT);
        assertEquals(body(d), 200, status(d));
        JsonNode o = json(d);
        emptyEmpNos(o);
        String text = body(d);
        assertFalse(text, text.contains(SALES));
        assertFalse(text, text.contains(LEAD));
        assertTrue(o.path("open_request").isNull());
        assertTrue(o.path("assignees").size() > 0);
        assertTrue(o.path("assignees").get(0).path("name").isTextual());
        assertEquals("PROPOSAL_GRANT_PREP", o.path("view_basis").asText());
    }

    @Test
    public void 허가_열람_이력에_사번_값이_없다() throws Exception {
        assignDone(IT, IT_LEAD);
        prepGrant();
        MvcResult h = getAs(prepPath() + "/history", IT);
        assertEquals(body(h), 200, status(h));
        JsonNode rows = json(h);
        assertTrue(rows.size() > 0);
        for (JsonNode row : rows) {
            assertTrue(row.path("actor_emp_no").isNull());
            assertTrue(row.path("actor_name").isTextual());
        }
        String text = body(h);
        assertFalse(text, text.contains(SALES));
        assertFalse(text, text.contains(LEAD));
    }

    @Test
    public void 허가로도_닫힌_끝점은_404() throws Exception {
        assignDone(IT, IT_LEAD);
        prepGrant();
        assertEquals(200, status(getAs(prepPath(), IT)));   // 허가는 살아 있다
        assertEquals(404, status(postJson(prepPath() + "/board-script-docx", IT, "{}")));
        int ack = status(postJson(prepPath() + "/nobid-ack", IT, "{}"));
        assertTrue("nobid-ack 는 허가로 열리지 않는다(403 역할 관문 또는 404): " + ack, ack == 403 || ack == 404);
        assertEquals(404, status(getAs(prepPath() + "/plan-dates", IT)));
        assertEquals(404, status(getAs(prepPath() + "/attachments", IT)));
        assertEquals(404, status(getAs(prepPath() + "/submit-docs/import/1/lines", IT)));
    }

    @Test
    public void AFTER_허가만이면_2구간_상세_이력_404() throws Exception {
        assignDone(IT, IT_LEAD);
        settings.setApprovalSkip(true);
        MvcResult skip = postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"AFTER\",\"skip_approval\":true}");
        assertEquals(body(skip), 201, status(skip));
        MvcResult d = getAs(prepPath(), IT);
        assertEquals(body(d), 200, status(d));
        assertEquals("PROPOSAL_ASSIGNEE", json(d).path("view_basis").asText());   // AFTER 허가는 상세에 실을 3구간 값이 없다 — 2구간 모양 그대로
        assertEquals(404, status(getAs(prepPath() + "/history", IT)));
    }

    @Test
    public void 배정_해제하면_다시_404() throws Exception {
        assignDone(IT, IT_LEAD);
        prepGrant();
        assertEquals(200, status(getAs(prepPath(), IT)));
        assertEquals(200, status(deleteAs("/bidcases/" + bid + "/proposal-assignees/" + IT, SALES)));
        assertEquals(404, status(getAs(prepPath(), IT)));
        assertEquals(404, status(getAs(prepPath() + "/history", IT)));
    }

    @Test
    public void 영업_열람자는_사번이_그대로다() throws Exception {
        assignDone(IT, IT_LEAD);
        prepGrant();
        MvcResult d = getAs(prepPath(), SALES);
        assertEquals(body(d), 200, status(d));
        JsonNode o = json(d);
        assertFalse(o.has("view_basis"));
        assertTrue(o.has("nobid_notice"));
        assertTrue(hasEmpNo(o.path("assignees"), "emp_no", SALES));
        assertEquals(SALES, o.path("confirmed_by").path("emp_no").asText());
        MvcResult h = getAs(prepPath() + "/history", SALES);
        assertEquals(body(h), 200, status(h));
        assertTrue(hasEmpNo(json(h), "actor_emp_no", SALES));
    }

    @Test
    public void 허가_열람_감사와_접근_이력() throws Exception {
        assignDone(IT, IT_LEAD);
        prepGrant();
        assertEquals(200, status(getAs(prepPath(), IT)));
        assertEquals(200, status(getAs(prepPath() + "/history", IT)));
        assertEquals(1, actCount("VIEW", "VIEW_GRANT_PREP", "OK"));
        assertEquals(1, actCount("HISTORY", "VIEW_GRANT_PREP", "OK"));
        String dd = lastDetail(prepPath(), IT);
        assertTrue(dd, dd.contains("nobid=G"));
        assertTrue(dd, dd.contains("via=grant"));
        String hd = lastDetail(prepPath() + "/history", IT);
        assertTrue(hd, hd.contains("via=grant"));
        // 영업 열람은 허가 표시가 없다
        assertEquals(200, status(getAs(prepPath(), SALES)));
        assertEquals(0, actCount("VIEW", "VIEW_GRANT_PREP", "DENIED"));
        String sd = lastDetail(prepPath(), SALES);
        assertTrue(sd, sd.contains("nobid="));
        assertFalse(sd, sd.contains("nobid=G"));
        assertFalse(sd, sd.contains("via=grant"));
    }

    @Test
    public void 취소된_건은_허가자도_404() throws Exception {
        assignDone(IT, IT_LEAD);
        prepGrant();
        assertEquals(200, status(getAs(prepPath(), IT)));
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CANCELLED' WHERE BID_CASE_ID = ?", bid);
        assertEquals(404, status(getAs(prepPath(), IT)));
        assertEquals(404, status(getAs(prepPath() + "/history", IT)));
    }

    @Test
    public void 디자이너도_허가_뒤_같은_모양() throws Exception {
        assignDone(DESIGNER, LEAD);
        long vid = created(postJson("/bidcases/" + bid + "/view-requests", DESIGNER, "{\"section_cd\":\"PREP\"}"));
        assertEquals(200, status(decide(vid, LEAD, "APPROVE")));
        MvcResult d = getAs(prepPath(), DESIGNER);
        assertEquals(body(d), 200, status(d));
        assertNotNull(json(d).path("view_basis"));
        assertEquals("PROPOSAL_GRANT_PREP", json(d).path("view_basis").asText());
        emptyEmpNos(json(d));
    }
}
