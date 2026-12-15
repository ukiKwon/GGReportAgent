package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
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
import java.util.Iterator;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 12-15 NEXT 200 후속 ⓐ — 전산팀장이 팀원의 '진행 중' IT 배정 건 상세를 2구간만 읽기 전용으로 연다(ProposalAccess.itLeadViewer, view_basis PROPOSAL_TEAM).
 * 고정하는 것: 열림(상세·/access·제출서류 목록·목록 can_view), 끝난 건 제외(손 체크로 끝난 건 — security M1), 접근 이력 via=proposal_team·nobid=T(M2),
 * 쓰기·workspace·첨부 원본·열람 요청·제안팀 배정 요청 막힘(DB 행 수 그대로), 본인 배정이 먼저(PROPOSAL_ASSIGNEE), IT 부장·형제 팀, 역할이 바뀐 뒤 404, 응답에 사번·이름 없음.
 * 데이터 준비는 PrepBoardItApiTest 와 같다(건은 조직 꺼짐에서 먼저 만들고 켜짐은 나중에 켠다). ⚠️ X-Emp-No 자기신고 — 업무 규칙 고정이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepItLeadViewApiTest {

    private static final String LEAD = "5047192";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String INST = "nowon";
    private static final String INST2 = "dobong";
    private static final String IT_L = "6170433";    // 전산팀장(팀) T_IT_LOCAL
    private static final String IT_M = "6170488";    // 전산팀원 T_IT_LOCAL
    private static final String IT_M2 = "6170499";   // 전산팀원 T_IT_COURT(형제 팀)
    private static final String IT_H = "6170400";    // IT 부장 D_INST_IT
    private static final String IT_L2 = "6170455";   // 전산팀장 T_IT_COURT(형제 팀 팀장)
    private static final String NAME_M = "가상전산팀원1";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    private final ObjectMapper om = new ObjectMapper();
    private int taskSeq;

    @Before public void 옛_개설_신청_켜기() { openApproval.setForTest(true); }
    @After public void 옛_개설_신청_끄기() { openApproval.setForTest(false); }

    @Before
    public void 올해_목표_바탕() {
        TestGoals.seedThisYear(jdbc, INST);
        TestGoals.seedThisYear(jdbc, INST2);
    }

    // ── 도우미(PrepBoardItApiTest 와 같다) ────────────────────────────────

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    private int status(MvcResult r) { return r.getResponse().getStatus(); }

    private MvcResult list(String emp, String query) throws Exception {
        return mockMvc.perform(get("/prep-board" + (query == null ? "" : "?" + query)).header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "open")).andReturn();
    }

    private JsonNode listOk(String emp, String query) throws Exception {
        MvcResult r = list(emp, query);
        assertEquals(text(r), 200, status(r));
        return json(r);
    }

    private static JsonNode row(JsonNode body, String bid) {
        for (JsonNode r : body.path("rows")) {
            if (bid.equals(r.path("bid_case_id").asText())) { return r; }
        }
        return null;
    }

    private String confirm(String inst) throws Exception {
        MvcResult r = postJson("/preps", MEMBER, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(201, status(r));
        return json(r).path("bid_case_id").asText();
    }

    private String opened(String inst) throws Exception {
        String bid = confirm(inst);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":[\"" + MEMBER2 + "\"]}");
        assertEquals(text(r), 201, status(r));
        long req = json(r).path("req_id").asLong();
        assertEquals(200, status(postJson("/approval-requests/" + req + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}")));
        return bid;
    }

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private void insertUser(String emp, String name, String role, String grade, String position, String unit) throws Exception {
        jdbc.update("INSERT INTO USERS (EMP_NO, NAME, ROLE, POSITION_TITLE, APPROVAL_GRADE, STATUS, FAILED_LOGINS, CREATED_AT, UPDATED_AT, ORG_UNIT_CD) "
                + "VALUES (?,?,?,?,?,'ACTIVE',0,'2026-12-14T00:00:00.000000+00:00','2026-12-14T00:00:00.000000+00:00',?)",
                emp, name, role, position, grade, unit);
        flushCache();
    }

    private void orgOn() throws Exception {
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        flushCache();
    }

    private void itAssign(String bid, String emp, String kind, int active) throws Exception {
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT, REQ_ID) VALUES (?,?,?,?,?,?,NULL)",
                bid, emp, kind, active, MEMBER, "2026-12-07T00:00:00+09:00");
        flushCache();
    }

    private void setTasks(String bid, boolean has) throws Exception {
        jdbc.update("DELETE FROM TASKS WHERE BID_CASE_ID = ?", bid);
        if (has) {
            jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE, FINAL_APPROVER) VALUES (?,?,?,?,?,?)",
                    "task-itlead1215-" + (++taskSeq) + "-" + Math.abs(bid.hashCode() % 100000), bid, "전산", "2차완료", "6과장", null);
        }
        flushCache();
    }

    private void mark(String bid, String col, String markCd) throws Exception {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, markCd, Times.todayKst(), MEMBER2, "2026-12-07T00:00:00+09:00");
        flushCache();
    }

    private void users() throws Exception {
        insertUser(IT_L, "가상전산팀장", "전산팀장", "TEAM_LEAD", "팀장", "T_IT_LOCAL");
        insertUser(IT_M, NAME_M, "전산팀", "NONE", "사원", "T_IT_LOCAL");
        insertUser(IT_M2, "가상전산팀원2", "전산팀", "NONE", "사원", "T_IT_COURT");
        insertUser(IT_H, "가상전산부장", "전산팀장", "DEPT_HEAD", "부장", "D_INST_IT");
    }

    /** 진행 중 건 + 팀원(IT_M)만 활성 IT 배정 + 조직 켜짐. 전산팀장(IT_L)은 배정 없음. */
    private String teamMemberCase() throws Exception {
        String bid = opened(INST);
        users();
        itAssign(bid, IT_M, "IT", 1);
        orgOn();
        return bid;
    }

    private static String firstEmpNoKey(JsonNode n) {
        if (n.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = n.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                String k = e.getKey();
                boolean empKey = "emp_no".equals(k) || k.endsWith("_emp_no") || "emp_nos".equals(k) || k.endsWith("_emp_nos");
                JsonNode v = e.getValue();
                if (empKey && !v.isNull() && !(v.isContainerNode() && v.size() == 0)) { return k; }
                String inner = firstEmpNoKey(v);
                if (inner != null) { return inner; }
            }
        } else if (n.isArray()) {
            for (JsonNode c : n) {
                String inner = firstEmpNoKey(c);
                if (inner != null) { return inner; }
            }
        }
        return null;
    }

    private void assertDenied(String what, MvcResult r) {
        int s = status(r);
        assertTrue(what + " status=" + s, s == 403 || s == 404);
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void L1_전산팀장은_팀원_진행_건_상세를_PROPOSAL_TEAM으로_읽고_목록_can_view도_true다() throws Exception {
        String bid = teamMemberCase();
        MvcResult d = getAs("/bidcases/" + bid + "/prep", IT_L);
        assertEquals(text(d), 200, status(d));
        JsonNode j = json(d);
        assertEquals("PROPOSAL_TEAM", j.path("view_basis").asText());
        assertEquals(0, j.path("assignees").size());
        assertTrue(j.path("nobid_notice").isNull());
        JsonNode r = row(listOk(IT_L, null), bid);
        assertNotNull(r);
        assertTrue(r.path("can_view").asBoolean());   // 목록과 상세가 같은 판정
        assertFalse(r.path("is_mine").asBoolean());
        // /access — 2구간만 읽기, 열람 요청 없음
        MvcResult a = getAs("/bidcases/" + bid + "/access", IT_L);
        assertEquals(text(a), 200, status(a));
        JsonNode aj = json(a).path("access");   // 응답 구조: {bid_case_id, access:{basis, sections, view_requests}}
        assertEquals("PROPOSAL_TEAM", aj.path("basis").asText());
        assertEquals("NONE", aj.path("sections").path("prep").asText());
        assertEquals("READ", aj.path("sections").path("proposal").asText());
        assertEquals("NONE", aj.path("sections").path("after").asText());
        assertTrue(aj.path("view_requests").isNull());
        // 제출서류 목록 — 읽기만, import 없음
        MvcResult s = getAs("/bidcases/" + bid + "/prep/submit-docs", IT_L);
        assertEquals(text(s), 200, status(s));
        assertEquals("PROPOSAL_TEAM", json(s).path("view_basis").asText());
        assertTrue(json(s).path("import").isNull());
    }

    @Test
    public void L2_접근_이력과_감사에_via_proposal_team_nobid_T가_남고_grant가_아니다() throws Exception {
        String bid = teamMemberCase();
        assertEquals(200, status(getAs("/bidcases/" + bid + "/prep", IT_L)));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='VIEW' AND TASK_CD='VIEW_PROP_TEAM' AND OUTCOME='OK' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", bid, IT_L));
        assertEquals(1, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND REQ_PATH=? AND DETAIL LIKE '% via=proposal_team nobid=T'", "/bidcases/" + bid + "/prep"));
        assertEquals(0, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND REQ_PATH=? AND DETAIL LIKE '%via=grant%'", "/bidcases/" + bid + "/prep"));
        assertEquals(0, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND REQ_PATH=? AND DETAIL LIKE ?", "/bidcases/" + bid + "/prep", "%" + IT_L + "%"));
    }

    @Test
    public void L3_쓰기_workspace_첨부_열람요청_배정요청은_막히고_DB_행_수는_그대로다() throws Exception {
        String bid = teamMemberCase();
        int checks = count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=?", bid);
        int assigns = count("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID=?", bid);
        int reqs = count("SELECT COUNT(*) FROM APPROVAL_REQUEST");
        MvcResult c = mockMvc.perform(put("/bidcases/" + bid + "/prep/board-checks/SUBMIT_DOCS").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mark_cd\":\"DONE\",\"base_rev\":0}").header("X-Emp-No", IT_L)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check")).andReturn();
        assertDenied("체크 PUT", c);
        assertDenied("계획 PUT", mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PROPOSAL").contentType(MediaType.APPLICATION_JSON)
                .content("{}").header("X-Emp-No", IT_L)).andReturn());
        assertEquals("workspace 는 담당자 전용", 404, status(getAs("/bidcases/" + bid + "/proposal-workspace", IT_L)));
        assertDenied("첨부 목록", getAs("/bidcases/" + bid + "/prep/attachments", IT_L));
        assertDenied("첨부 원본", getAs("/bidcases/" + bid + "/prep/attachments/1/content", IT_L));
        assertDenied("열람 요청", postJson("/bidcases/" + bid + "/view-requests", IT_L, "{\"section_cd\":\"PREP\"}"));
        assertDenied("제안팀 배정 요청", postJson("/bidcases/" + bid + "/proposal-assignees/requests", IT_L, "{\"emp_no\":\"" + IT_M2 + "\"}"));
        assertEquals(checks, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=?", bid));
        assertEquals(assigns, count("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID=?", bid));
        assertEquals(reqs, count("SELECT COUNT(*) FROM APPROVAL_REQUEST"));
    }

    @Test
    public void L4_팀장과_팀원이_함께_배정이면_본인_자격_PROPOSAL_ASSIGNEE가_먼저다() throws Exception {
        String bid = opened(INST);
        users();
        itAssign(bid, IT_M, "IT", 1);
        itAssign(bid, IT_L, "IT", 1);
        orgOn();
        assertEquals("PROPOSAL_ASSIGNEE", json(getAs("/bidcases/" + bid + "/access", IT_L)).path("access").path("basis").asText());
        assertEquals("PROPOSAL_ASSIGNEE", json(getAs("/bidcases/" + bid + "/prep", IT_L)).path("view_basis").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE TASK_CD='VIEW_PROP_TEAM' AND BID_CASE_ID=?", bid));
    }

    @Test
    public void L5_IT_부장은_하위_팀_건이_열리고_형제_팀_팀장은_404다() throws Exception {
        String bid = teamMemberCase();
        insertUser(IT_L2, "가상전산팀장2", "전산팀장", "TEAM_LEAD", "팀장", "T_IT_COURT");
        MvcResult h = getAs("/bidcases/" + bid + "/prep", IT_H);
        assertEquals(text(h), 200, status(h));
        assertEquals("PROPOSAL_TEAM", json(h).path("view_basis").asText());
        assertEquals("다른 팀(형제 팀) 팀장은 팀원이 아니다", 404, status(getAs("/bidcases/" + bid + "/prep", IT_L2)));
        assertEquals(404, status(getAs("/bidcases/" + bid + "/access", IT_L2)));
        assertEquals(404, status(getAs("/bidcases/" + bid + "/prep/submit-docs", IT_L2)));
    }

    @Test
    public void L6_팀원이_디자이너로_바뀌면_IT_배정이_남아도_404다() throws Exception {
        String bid = teamMemberCase();
        assertEquals(200, status(getAs("/bidcases/" + bid + "/prep", IT_L)));
        jdbc.update("UPDATE USERS SET ROLE = ? WHERE EMP_NO = ?", com.kbstar.kgi.ggreport.web.support.Teams.DESIGNER_TEAM, IT_M);
        flushCache();
        assertEquals(404, status(getAs("/bidcases/" + bid + "/prep", IT_L)));
        assertEquals(404, status(getAs("/bidcases/" + bid + "/access", IT_L)));
        JsonNode r = row(listOk(IT_L, null), bid);
        assertTrue(r == null || !r.path("can_view").asBoolean());
    }

    @Test
    public void L7_상세_응답_전체에_사번과_이름이_없다() throws Exception {
        String bid = teamMemberCase();
        MvcResult d = getAs("/bidcases/" + bid + "/prep", IT_L);
        assertEquals(200, status(d));
        JsonNode j = json(d);
        assertNull("사번 값이 있는 키: " + firstEmpNoKey(j), firstEmpNoKey(j));
        String body = text(d);
        for (String leak : new String[]{"윤서준", NAME_M, IT_M, MEMBER, MEMBER2, LEAD}) {
            assertFalse("새는 값: " + leak, body.contains(leak));
        }
        assertEquals(0, j.path("assignees").size());
        MvcResult s = getAs("/bidcases/" + bid + "/prep/submit-docs", IT_L);
        assertNull(firstEmpNoKey(json(s)));
    }

    @Test
    public void L8_M1_상태는_진행_중이나_손_체크로_끝난_건은_상세_404이고_목록_can_view도_false다() throws Exception {
        String bid = teamMemberCase();
        mark(bid, "RESULT", "LOST");   // 탈락 — 상태(STATE_CD)는 그대로 진행 중, endedGoal 만 참
        setTasks(bid, false);          // 3팀 작업 없음 = 이력 경로(historyAssignee)도 닫힘
        assertEquals(404, status(getAs("/bidcases/" + bid + "/prep", IT_L)));
        assertEquals(404, status(getAs("/bidcases/" + bid + "/access", IT_L)));
        assertEquals(404, status(getAs("/bidcases/" + bid + "/prep/submit-docs", IT_L)));
        assertNull("진행 중 목록에는 안 나온다", row(listOk(IT_L, null), bid));
        assertNull("3팀 작업 없는 끝난 건은 싣지 않는다", row(listOk(IT_L, "include_ended=true"), bid));
        // 3팀 작업이 있으면 기존 이력 경로(PROPOSAL_HISTORY)가 맡는다 — PROPOSAL_TEAM 이 아니다
        setTasks(bid, true);
        JsonNode r = row(listOk(IT_L, "include_ended=true"), bid);
        assertNotNull(r);
        assertTrue(r.path("ended").asBoolean());
        assertTrue(r.path("can_view").asBoolean());
        MvcResult d = getAs("/bidcases/" + bid + "/prep", IT_L);
        assertEquals(text(d), 200, status(d));
        assertEquals("PROPOSAL_HISTORY", json(d).path("view_basis").asText());
    }
}
