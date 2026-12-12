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
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 작업함 목록 표 GET /tasks/board(사용자 12-11 A안 · security 12-11 F1~F3·F5·F9). 시드(009, 가상): 김영업 3918264(영업팀) · 이영업 5047192(영업팀장) ·
 * 박영업 2674805(영업부장) · 박디자이너 7130526 · 권전산 4482971(전산팀) · 6295038(전산팀장). 조직 켜짐 시험은 L01(가상) + ENFORCE.
 * ⚠️ X-Emp-No 는 자기신고 — 고정하는 것은 업무 규칙이다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class TaskBoardApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String DESIGNER = "7130526";
    private static final String IT = "4482971";
    private static final String IT_LEAD = "6295038";
    private static final String NOW = "2026-12-11T00:00:00+09:00";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    private final ObjectMapper json = new ObjectMapper();

    private String k;
    private String bidA;   // 김영업 배정 건
    private String bidB;   // 배정 없음
    private String salesA;
    private String salesB;
    private String itA;

    @Before
    public void 두_건() {
        k = UUID.randomUUID().toString().substring(0, 8);
        bidA = "bc-bd-a-" + k;
        bidB = "bc-bd-b-" + k;
        bidCase(bidA, "2027-03-09");
        bidCase(bidB, "2027-03-01");
        salesA = "task-bd-sa-" + k;
        salesB = "task-bd-sb-" + k;
        itA = "task-bd-ia-" + k;
        task(salesA, bidA, "영업", "작성중", null);
        task(salesB, bidB, "영업", "작성중", null);
        task(itA, bidA, "전산", "2차완료", null);
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?,?,1,?,?)", bidA, SALES, LEAD, NOW);
        itAssign(bidA, IT, "IT");
    }

    // ── 도우미 ──────────────────────────────────────────────────────

    private void bidCase(String bid, String date) {
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID, CONFIRMED_DATE) VALUES (?,?,?)", bid, "nowon", date);
    }

    private void task(String id, String bid, String team, String status, String assignee) {
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE) VALUES (?,?,?,?,?)", id, bid, team, status, assignee);
    }

    private void itAssign(String bid, String emp, String kind) {
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?,?,?,1,?,?)",
                bid, emp, kind, LEAD, NOW);
    }

    private void caseDept(String bid, String dept) {
        jdbc.update("INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT) VALUES (?, ?, 'BF_MANUAL', NULL, ?)", bid, dept, NOW);
    }

    private void orgOn() {
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String emp) {
        b.header("X-User-Id", "web-user");
        if (emp != null) {
            b.header("X-Emp-No", emp);
        }
        return b;
    }

    private MockHttpServletResponse raw(String emp, String scope) throws Exception {
        MockHttpServletRequestBuilder b = MockMvcRequestBuilders.get("/tasks/board");
        if (scope != null) {
            b.param("scope", scope);
        }
        return mockMvc.perform(as(b, emp)).andReturn().getResponse();
    }

    private JsonNode board(String emp, String scope) throws Exception {
        MockHttpServletResponse r = raw(emp, scope);
        assertEquals(200, r.getStatus());
        return json.readTree(r.getContentAsString(StandardCharsets.UTF_8));
    }

    private static JsonNode find(JsonNode body, String bid) {
        for (JsonNode n : body.path("items")) {
            if (bid.equals(n.path("bid_case_id").asText())) {
                return n;
            }
        }
        return null;
    }

    private int approve(String taskId, String emp, boolean ok) throws Exception {
        return mockMvc.perform(as(MockMvcRequestBuilders.post("/tasks/" + taskId + "/approve"), emp)
                .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":" + ok + ",\"comment\":\"표 보완\"}"))
                .andReturn().getResponse().getStatus();
    }

    private int count(String sql, Object... a) {
        return jdbc.queryForObject(sql, Integer.class, a);
    }

    @Test
    public void 수기_공고_마감일이_있으면_담당과_부서장의_제출_마감이_그_날짜이고_확정이다() throws Exception {
        orgOn();
        caseDept(bidA, "D_INST_SALES");
        jdbc.update("INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, SCREEN_ID, BUTTON_ID, SAVED_AT)"
                + " VALUES (?, 'FINAL_SUBMIT_DUE', 1, 'TARGET', '2027-02-15', ?, 'x', 'prep_detail', 'x', ?)", bidA, SALES, NOW);
        for (String emp : new String[]{SALES, HEAD}) {
            JsonNode a = find(board(emp, null), bidA);
            assertEquals("2027-02-15", a.path("bid_date").asText());
            assertEquals("확정", a.path("schedule_confidence").asText());
            assertEquals("manual", a.path("due_basis").asText());   // NEXT 172 P3 — 담당자 수기 마감일
        }
    }

    // ── 진입 ────────────────────────────────────────────────────────

    @Test
    public void 사번_없으면_401_범위값이_틀리면_400_메뉴_없으면_403() throws Exception {
        assertEquals(401, raw(null, null).getStatus());
        assertEquals(400, raw(SALES, "bogus").getStatus());
        assertEquals(200, raw(HEAD, null).getStatus());            // 영업부장 — 메뉴 없이 읽기 전용(사용자 12-11)
        jdbc.update("UPDATE USERS SET STATUS='LOCKED' WHERE EMP_NO=?", HEAD);
        assertEquals(403, raw(HEAD, null).getStatus());            // 비활성은 메뉴 규칙 그대로(DENIED)
    }

    // ── 읽기 전용(영업부장·임원, 사용자 12-11) ────────────────────────

    private static final String BIZ_HEAD = "3806152", EXEC_HEAD = "1473958", CEO = "1290574", IT_COURT = "6513840";

    private String bidC() {   // 기관사업부 건 + 전산 작업(다른 IT 팀 배정)
        String c = "bc-bd-c-" + k;
        bidCase(c, "2027-03-05");
        task("task-bd-sc-" + k, c, "영업", "작성중", null);
        task("task-bd-ic-" + k, c, "전산", "작성중", null);
        itAssign(c, IT_COURT, "IT");
        caseDept(c, "D_INST_BIZ");
        return c;
    }

    @Test
    public void 부서장은_자기_부서_건만_읽기_전용_기본은_team() throws Exception {
        orgOn();
        caseDept(bidA, "D_INST_SALES");
        caseDept(bidB, "D_INST_BIZ");
        JsonNode h = board(HEAD, null);
        assertEquals("team", h.path("scope").asText());
        assertTrue(h.path("read_only").asBoolean());
        assertTrue(h.path("team").isNull());
        assertNotNull(find(h, bidA));
        assertNull("다른 부서 건", find(h, bidB));
        assertEquals(0, h.path("counts").path("mine").asInt());
        JsonNode a = find(h, bidA);
        assertFalse(a.path("is_mine").asBoolean());
        assertFalse(a.path("depts").get(0).path("mine_part").asBoolean());
        assertTrue(a.path("depts").get(1).path("in_scope").asBoolean());
        assertEquals(itA, a.path("depts").get(1).path("task_id").asText());   // 범위 안 칩
        assertEquals(0, board(HEAD, "mine").path("items").size());
        JsonNode b = board(BIZ_HEAD, null);
        assertNotNull(find(b, bidB));
        assertNull(find(b, bidA));
    }

    @Test
    public void 본부장은_기관영업부_건_전체와_기관IT개발부_배정_전산_작업만() throws Exception {
        orgOn();
        caseDept(bidA, "D_INST_SALES");
        caseDept(bidB, "D_INST_BIZ");
        String c = bidC();
        JsonNode e = board(EXEC_HEAD, null);
        assertNotNull(find(e, bidA));
        assertNull("기관사업부 건 — IT 근거 없음", find(e, bidB));
        JsonNode r = find(e, c);
        assertNotNull("기관사업부 건이라도 기관IT 배정 전산 작업", r);
        assertEquals("전산", r.path("row_team").asText());
        JsonNode sales = r.path("depts").get(0);
        assertFalse(sales.path("in_scope").asBoolean());
        assertTrue(sales.path("task_id").isNull());
        assertTrue(sales.path("status").isNull());
        assertEquals(0, sales.path("people").size());
        assertTrue(r.path("final_submit").isNull());
    }

    @Test
    public void 대표는_전_부서_건() throws Exception {
        orgOn();
        caseDept(bidA, "D_INST_SALES");
        caseDept(bidB, "D_INST_BIZ");
        String c = bidC();
        JsonNode t = board(CEO, null);
        assertNotNull(find(t, bidA));
        assertNotNull(find(t, bidB));
        assertNotNull(find(t, c));
        assertTrue(find(t, c).path("depts").get(0).path("in_scope").asBoolean());
    }

    @Test
    public void 읽기_전용_역할은_쓰기가_늘지_않는다() throws Exception {
        orgOn();
        caseDept(bidA, "D_INST_SALES");
        assertEquals(403, mockMvc.perform(as(MockMvcRequestBuilders.post("/tasks/" + salesA + "/submit"), HEAD)).andReturn().getResponse().getStatus());
        assertEquals(403, mockMvc.perform(as(MockMvcRequestBuilders.patch("/tasks/" + salesA + "/draft"), HEAD)
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"x\"}")).andReturn().getResponse().getStatus());
        assertEquals(403, mockMvc.perform(as(MockMvcRequestBuilders.post("/tasks/" + salesA + "/submit"), CEO)).andReturn().getResponse().getStatus());
        assertEquals("작업함 메뉴를 켜지 않았다 — 양식 화면은 그대로 403", 403,
                mockMvc.perform(as(MockMvcRequestBuilders.get("/board-forms"), HEAD)).andReturn().getResponse().getStatus());
        assertEquals("작성중", jdbc.queryForObject("SELECT STATUS FROM TASKS WHERE TASK_ID=?", String.class, salesA));
    }

    @Test
    public void 조직표가_고장나면_읽기_전용도_빈_목록() throws Exception {
        orgOn();
        caseDept(bidA, "D_INST_SALES");
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_LEVEL = 'DEPT'");
        JsonNode h = board(HEAD, null);
        assertEquals("mine", h.path("scope").asText());
        assertEquals(0, h.path("items").size());
        assertEquals(0, board(CEO, "team").path("items").size());
    }

    @Test
    public void 읽기_전용도_관심_건은_빠지고_꺼짐의_영업부장은_전부() throws Exception {
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, UPDATED_BY, UPDATED_AT, ORIGIN_CD, ORIGIN_EMP_NO)"
                + " VALUES (?, 'nowon', 'CONFIRMED', ?, ?, ?, ?, 'WATCH', ?)", bidB, LEAD, NOW, LEAD, NOW, LEAD);
        JsonNode h = board(HEAD, null);            // 조직 꺼짐 — 영업부장 = ALL(옛 규칙)
        assertNotNull(find(h, bidA));
        assertNull(find(h, bidB));
        List<String> d = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE REQ_PATH='/tasks/board' ORDER BY LOG_ID DESC", String.class);
        assertEquals("task board scope=team rows=" + h.path("items").size(), d.get(0));
    }

    // ── 내 업무 / 우리 팀 업무(조직 꺼짐) ──────────────────────────────

    @Test
    public void 내_업무는_배정된_건만_우리_팀은_파트_전체() throws Exception {
        JsonNode mine = board(SALES, null);
        assertEquals("mine", mine.path("scope").asText());
        assertEquals("영업", mine.path("team").asText());
        assertNotNull(find(mine, bidA));
        assertNull(find(mine, bidB));
        assertTrue(find(mine, bidA).path("is_mine").asBoolean());
        JsonNode team = board(SALES, "team");
        assertNotNull(find(team, bidA));
        assertNotNull(find(team, bidB));
        assertFalse(find(team, bidB).path("is_mine").asBoolean());
        assertTrue(team.path("counts").path("team").asInt() >= team.path("counts").path("mine").asInt() + 1);
        assertEquals(mine.path("counts").path("team").asInt(), team.path("counts").path("team").asInt());
    }

    @Test
    public void 다른_부서_칩에는_작업_ID가_없고_이름만_있다_사번은_없다() throws Exception {
        MockHttpServletResponse r = raw(SALES, "team");
        String text = r.getContentAsString(StandardCharsets.UTF_8);
        JsonNode a = find(json.readTree(text), bidA);
        assertEquals(salesA, a.path("task_id").asText());
        JsonNode sales = a.path("depts").get(0);
        JsonNode it = a.path("depts").get(1);
        JsonNode ds = a.path("depts").get(2);
        assertEquals(salesA, sales.path("task_id").asText());
        assertTrue(sales.path("mine_part").asBoolean());
        assertTrue(it.path("task_id").isNull());                     // security F2
        assertEquals("APPROVED", it.path("stage_cd").asText());
        assertEquals("권전산", it.path("people").get(0).path("name").asText());
        assertFalse(it.path("people").get(0).path("me").asBoolean());
        assertEquals("NONE", ds.path("stage_cd").asText());
        assertEquals(0, ds.path("people").size());
        assertFalse(text.contains(SALES));
        assertFalse(text.contains(LEAD));
        assertFalse(text.contains(IT));
    }

    @Test
    public void 중단된_건과_관심_건은_우리_팀에서_빠진다() throws Exception {
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, UPDATED_BY, UPDATED_AT)"
                + " VALUES (?, 'nowon', 'CANCELLED', ?, ?, ?, ?)", bidA, LEAD, NOW, LEAD, NOW);
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, UPDATED_BY, UPDATED_AT, ORIGIN_CD, ORIGIN_EMP_NO)"
                + " VALUES (?, 'nowon', 'CONFIRMED', ?, ?, ?, ?, 'WATCH', ?)", bidB, LEAD, NOW, LEAD, NOW, LEAD);
        assertNull("중단 건은 내 업무에서도 빠진다", find(board(SALES, null), bidA));
        JsonNode team = board(SALES, "team");
        assertNull(find(team, bidA));
        assertNull("관심 건은 우리 팀 범위에 들지 않는다(fail-closed)", find(team, bidB));
    }

    // ── 결재 기록(098)·감사(F5) ─────────────────────────────────────

    @Test
    public void 반려하면_내_결재가_반려와_결재자_이름을_보이고_감사가_덧붙는다() throws Exception {
        jdbc.update("UPDATE TASKS SET ASSIGNEE='김영업', STATUS='1차완료' WHERE TASK_ID=?", salesA);
        assertEquals(200, approve(salesA, LEAD, false));
        JsonNode a = find(board(SALES, null), bidA);
        assertEquals("작성중", a.path("depts").get(0).path("status").asText());
        assertEquals("WORKING", a.path("depts").get(0).path("stage_cd").asText());
        assertEquals("APPROVAL", a.path("my_approval").path("kind").asText());
        assertEquals("REJECTED", a.path("my_approval").path("state").asText());
        assertEquals("이영업", a.path("my_approval").path("by_name").asText());
        assertEquals("MINE", a.path("turn").asText());
        assertEquals("FIX", a.path("todo").asText());
        assertEquals("REJECTED", jdbc.queryForObject("SELECT LAST_DECISION_CD FROM TASKS WHERE TASK_ID=?", String.class, salesA));
        assertEquals(LEAD, jdbc.queryForObject("SELECT LAST_DECIDED_BY FROM TASKS WHERE TASK_ID=?", String.class, salesA));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TASK_REJECT' AND OUTCOME='OK' AND TASK_CD='TEAM_SALES'", bidA));

        jdbc.update("UPDATE TASKS SET STATUS='1차완료' WHERE TASK_ID=?", salesA);
        assertEquals(200, approve(salesA, LEAD, true));
        JsonNode b = find(board(SALES, null), bidA);
        assertEquals("APPROVED", b.path("my_approval").path("state").asText());
        assertEquals("이영업", b.path("my_approval").path("by_name").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TASK_APPROVE' AND OUTCOME='OK' AND TASK_CD='TEAM_SALES'", bidA));
        assertEquals("반려 감사는 덮이지 않는다", 1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TASK_REJECT'", bidA));
    }

    @Test
    public void 전산_작업_승인도_TEAM_IT로_감사가_남는다() throws Exception {
        jdbc.update("UPDATE TASKS SET ASSIGNEE='권전산', STATUS='1차완료' WHERE TASK_ID=?", itA);
        assertEquals(200, approve(itA, IT_LEAD, true));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TASK_APPROVE' AND OUTCOME='OK' AND TASK_CD='TEAM_IT'", bidA));
    }

    // ── 최종 제출·디자이너 확인 요청 ───────────────────────────────────

    @Test
    public void 최종_제출_대기와_반려() throws Exception {
        String title = "bd-final-" + k;
        jdbc.update("INSERT INTO APPROVAL_REQUEST (REQ_TYPE, REQUESTER_EMP_NO, TITLE, STATUS, CREATED_AT) VALUES ('PREP_LEAD_CHECK', ?, ?, 'PENDING', ?)", SALES, title, NOW);
        Long req = jdbc.queryForObject("SELECT MAX(REQ_ID) FROM APPROVAL_REQUEST WHERE TITLE=?", Long.class, title);
        jdbc.update("INSERT INTO APPROVAL_STEP (REQ_ID, STEP_NO, KIND, APPROVER_EMP_NO, STATUS) VALUES (?, 1, 'LINE', ?, 'PENDING')", req, LEAD);
        jdbc.update("INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, REQ_ID, ACTOR_EMP_NO, LOGGED_AT) VALUES (?, 'LEAD_CHECK_SUBMIT', ?, ?, ?)", bidA, req, SALES, NOW);
        JsonNode a = find(board(SALES, null), bidA);
        assertEquals("FINAL_SUBMIT", a.path("final_submit").path("kind").asText());
        assertEquals("PENDING", a.path("final_submit").path("state").asText());
        assertEquals("이영업", a.path("final_submit").path("by_name").asText());
        jdbc.update("INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, REQ_ID, ACTOR_EMP_NO, LOGGED_AT) VALUES (?, 'LEAD_CHECK_REJECT', ?, ?, ?)", bidA, req, LEAD, "2026-12-11T01:00:00+09:00");
        assertEquals("REJECTED", find(board(SALES, null), bidA).path("final_submit").path("state").asText());
    }

    @Test
    public void 디자이너_확인_요청_대기와_팀장_돌려보내기() throws Exception {
        String ds = "task-bd-d-" + k;
        task(ds, bidA, "디자이너", "1차완료", null);
        itAssign(bidA, DESIGNER, "DS");
        jdbc.update("INSERT INTO DESIGN_ROUND (TASK_ID, ROUND_NO, BID_CASE_ID, OPENED_BY, OPENED_AT, RECIP_COUNT) VALUES (?, 1, ?, ?, ?, 1)", ds, bidA, DESIGNER, NOW);
        jdbc.update("INSERT INTO DESIGN_ROUND_RECIP (TASK_ID, ROUND_NO, EMP_NO, REASON_CD, NOTIFICATION_ID) VALUES (?, 1, ?, 'LEAD', ?)", ds, LEAD, "n-bd-" + k);
        JsonNode a = find(board(DESIGNER, null), bidA);
        assertNotNull(a);
        assertEquals("DESIGN_CHECK", a.path("my_approval").path("kind").asText());
        assertEquals("PENDING", a.path("my_approval").path("state").asText());
        assertEquals("영업팀장", a.path("my_approval").path("by_role").asText());
        assertEquals("이영업", a.path("my_approval").path("by_name").asText());
        jdbc.update("UPDATE DESIGN_ROUND SET CLOSED_AT=?, CLOSE_CD='LEAD_RETURN', CLOSED_BY=? WHERE TASK_ID=?", NOW, LEAD, ds);
        jdbc.update("UPDATE TASKS SET STATUS='작성중' WHERE TASK_ID=?", ds);
        JsonNode b = find(board(DESIGNER, null), bidA);
        assertEquals("REJECTED", b.path("my_approval").path("state").asText());
        assertEquals("이영업", b.path("my_approval").path("by_name").asText());
    }

    // ── 조직 범위(F1) ───────────────────────────────────────────────

    @Test
    public void 조직이_켜지면_영업과_디자이너의_우리_팀은_내_부서_건만() throws Exception {
        orgOn();
        caseDept(bidA, "D_INST_SALES");
        caseDept(bidB, "D_INST_BIZ");
        JsonNode s = board(SALES, "team");
        assertNotNull(find(s, bidA));
        assertNull("다른 부서 건은 안 보인다", find(s, bidB));
        String dsA = "task-bd-da-" + k, dsB = "task-bd-db-" + k;
        task(dsA, bidA, "디자이너", "대기", null);
        task(dsB, bidB, "디자이너", "대기", null);
        JsonNode d = board(DESIGNER, "team");
        assertNotNull(find(d, bidA));
        assertNull("다른 부서 디자이너 작업은 안 보인다", find(d, bidB));
        assertNull("배정 없으면 내 업무에는 없다", find(board(DESIGNER, null), bidA));
    }

    @Test
    public void 조직이_켜지면_전산팀장은_팀원_배정_건만_전산팀원은_내_배정_건만() throws Exception {
        orgOn();
        String itB = "task-bd-ib-" + k;
        task(itB, bidB, "전산", "작성중", null);
        itAssign(bidB, "6513840", "IT");   // 다른 IT 팀(T_IT_COURT) 사람
        JsonNode lead = board(IT_LEAD, "team");
        assertNotNull("내 팀원(권전산) 배정 건", find(lead, bidA));
        assertNull("다른 팀 배정 건", find(lead, bidB));
        JsonNode member = board(IT, "team");
        assertNotNull(find(member, bidA));
        assertNull(find(member, bidB));
        assertEquals(member.path("counts").path("mine").asInt(), member.path("counts").path("team").asInt());
    }

    @Test
    public void 조직표가_고장나면_내_업무만_보인다() throws Exception {
        orgOn();
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_LEVEL = 'DEPT'");   // BROKEN
        JsonNode t = board(SALES, "team");
        assertNotNull(find(t, bidA));   // 배정 건(is_mine)
        assertNull(find(t, bidB));
        assertEquals(t.path("counts").path("mine").asInt(), t.path("counts").path("team").asInt());
    }

    // ── 접근 이력(F9) ───────────────────────────────────────────────

    @Test
    public void 접근_이력에는_범위와_줄_수만_남는다() throws Exception {
        JsonNode t = board(SALES, "team");
        List<String> d = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='GET' AND REQ_PATH='/tasks/board' ORDER BY LOG_ID DESC", String.class);
        assertFalse(d.isEmpty());
        assertEquals("task board scope=team rows=" + t.path("items").size(), d.get(0));
        assertFalse(d.get(0).contains(bidA));
    }
}
