package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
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
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 186 — GET /me/today-tasks(시작화면 '오늘 할 일'). 준비는 CalendarApiTest 와 같다(L01 가상 시드, 조직 켬, 건 A 진행 중, 1대리 담당).
 * 줄 상한(itemCap)을 낮출 수 있어야 해서 같은 패키지에 둔다. 등장인물(모두 가상): 1대리 3918264(담당) · 강팀장 5047192(영업팀장) ·
 * 13팀장 4159283(영업팀장, 다른 팀) · 3부장 2674805(영업부장) · 9대표 1290574 · 7대리 1857403(예산팀) · 4사원 7130526(디자이너).
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class TodayTaskApiTest {

    private static final String CEO = "1290574";
    private static final String HEAD = "2674805";
    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String OTHER_LEAD = "4159283";
    private static final String DESIGNER = "7130526";
    private static final String FIN = "1857403";
    private static final String INST = "nowon";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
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
        MvcResult r = mockMvc.perform(post("/preps").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"" + INST + "\"}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("DELETE FROM BID_PREP_TASK WHERE BID_CASE_ID = ?", bid);   // 과제 판정이 손 표시보다 먼저라 비운다
        flushCache();
    }

    @After
    public void 상한_복원() {
        TodayTaskService.itemCap = TodayTaskService.ITEM_CAP;
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args).intValue();
    }

    private static String today(int plus) {
        return LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(plus).toString();
    }

    private String nameOf(String emp) {
        return jdbc.queryForObject("SELECT NAME FROM USERS WHERE EMP_NO = ?", String.class, emp);
    }

    /** 손 표시(BID_PREP_CHECK) 추가 — 다음 개정 번호로. */
    private void mark(String col, String cd) throws Exception {
        int rev = count("SELECT COALESCE(MAX(REV_NO), 0) + 1 FROM BID_PREP_CHECK WHERE BID_CASE_ID = ? AND COL_CD = ?", bid, col);
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, ?, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, rev, cd, today(0), SALES, "2026-12-07T00:00:00+09:00");
        flushCache();
    }

    private void planStep(String step, String date, int base) throws Exception {
        MvcResult r = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/" + step).contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + date + "\",\"base_rev\":" + base + "}").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_set")).andReturn();
        assertEquals("준비: " + step + " 계획일 저장 " + text(r), 200, r.getResponse().getStatus());
    }

    private MvcResult tasks(String emp) throws Exception {
        return mockMvc.perform(get("/me/today-tasks").header("X-Emp-No", emp)
                .header("X-Screen-Id", "home_portal").header("X-Button-Id", "home_enter")).andReturn();
    }

    private JsonNode ok(String emp) throws Exception {
        MvcResult r = tasks(emp);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
    }

    private JsonNode lineOf(JsonNode body) {
        for (JsonNode n : body.path("items")) { if (bid.equals(n.path("bid_case_id").asText())) { return n; } }
        return null;
    }

    private static void assertNoEmpNo(String body) {
        for (String e : new String[]{CEO, HEAD, SALES, LEAD, OTHER_LEAD, DESIGNER, FIN}) {
            assertFalse("응답에 사번이 실렸다", body.contains(e));
        }
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void 영업팀원은_내_담당_건을_사번없이_no_store_감사와_함께_받는다() throws Exception {
        MvcResult r = tasks(SALES);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(String.valueOf(r.getResponse().getHeader("Cache-Control")).contains("no-store"));
        assertNoEmpNo(text(r));
        JsonNode b = json(r);
        assertEquals("MEMBER", b.path("view_cd").asText());
        assertEquals(1, b.path("total").asInt());
        JsonNode line = lineOf(b);
        assertNotNull(line);
        assertEquals(TodayTasks.stepNo(line.path("step_cd").asText()), line.path("step_no").asInt());
        assertTrue(b.path("team_resolved").isNull());
        assertTrue(b.path("auto_approver_excluded_n").isNull());
        assertEquals(0, b.path("members").size());
        assertTrue(line.has("date_estimated"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'TODAY_LIST' AND ACTOR_EMP_NO = ? AND SCREEN_ID = 'home_portal' AND BUTTON_ID = 'home_enter' AND UI_VALID = 1", SALES));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'TODAY_ROW' AND BID_CASE_ID = ?", bid));
    }

    @Test
    public void 제출_확인_전이면_가까운_공식_마감이_그_줄의_날짜가_되고_확인_뒤에는_아니다() throws Exception {
        mark("NOTICE_CHECK", "DONE");
        planStep("FINAL_SUBMIT_DUE", today(1), 0);
        JsonNode line = lineOf(ok(SALES));
        assertNotNull(line);
        assertEquals(today(1), line.path("date").asText());
        assertEquals(1, line.path("days").asInt());
        assertEquals("SUBMIT_DUE", line.path("date_source").asText());
        assertEquals("PROPOSAL_SUBMIT", line.path("date_ms").asText());
        mark("PROPOSAL_SUBMIT", "DONE");   // 팀장 사내 제출 확인 끝
        JsonNode after = lineOf(ok(SALES));
        assertNotNull(after);
        assertFalse("SUBMIT_DUE".equals(after.path("date_source").asText()));
    }

    @Test
    public void 영업팀장은_팀원_건과_이름_칩을_받는다() throws Exception {
        JsonNode b = ok(LEAD);
        assertEquals("LEAD", b.path("view_cd").asText());
        assertTrue(b.path("team_resolved").asBoolean());
        JsonNode line = lineOf(b);
        assertNotNull(line);
        assertEquals(1, line.path("assignee_names").size());
        assertEquals(nameOf(SALES), line.path("assignee_names").get(0).asText());
        assertEquals(1, b.path("members").size());
        JsonNode chip = b.path("members").get(0);
        assertEquals(nameOf(SALES), chip.path("name").asText());
        assertEquals(1, chip.path("count").asInt());
        assertFalse(chip.path("is_me").asBoolean());
        assertEquals(chip.path("key").asText(), line.path("member_keys").get(0).asText());
        assertEquals(0, b.path("auto_approver_excluded_n").asInt());   // 켜짐 모드는 해당 없음
        assertNoEmpNo(json(tasks(LEAD)).toString());
    }

    @Test
    public void 다른_팀_팀장은_이_건을_받지_못한다() throws Exception {
        assertEquals(null, lineOf(ok(OTHER_LEAD)));
    }

    @Test
    public void 켜짐_모드에서도_같은_단위_다른_영업팀장은_이름과_칩에서_빠지고_함께_맡은_건_줄은_남는다() throws Exception {
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD = (SELECT ORG_UNIT_CD FROM (SELECT ORG_UNIT_CD FROM USERS WHERE EMP_NO = ?) x) WHERE EMP_NO = ?", LEAD, OTHER_LEAD);
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, OTHER_LEAD, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
        JsonNode b = ok(LEAD);
        JsonNode line = lineOf(b);
        assertNotNull("팀원과 함께 맡은 건은 줄이 남는다", line);
        String other = nameOf(OTHER_LEAD);
        assertFalse(line.path("assignee_names").toString().contains(other));
        assertFalse(b.path("members").toString().contains(other));
        assertTrue(line.path("assignee_names").toString().contains(nameOf(SALES)));
    }

    @Test
    public void 관심_건은_누구에게도_나오지_않는다() throws Exception {
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertEquals(0, ok(SALES).path("total").asInt());
        assertEquals(0, ok(LEAD).path("total").asInt());
    }

    @Test
    public void 영업부장_대표_예산팀은_빈_응답이다() throws Exception {
        for (String emp : new String[]{HEAD, CEO, FIN}) {
            JsonNode b = ok(emp);
            assertEquals(emp, "NONE", b.path("view_cd").asText());
            assertEquals(0, b.path("items").size());
            assertEquals(0, b.path("total").asInt());
        }
    }

    @Test
    public void 배정_없는_디자이너는_빈_목록이다() throws Exception {
        JsonNode b = ok(DESIGNER);
        assertEquals("DESIGNER", b.path("view_cd").asText());
        assertEquals(0, b.path("items").size());
    }

    @Test
    public void S2_줄_상한을_넘으면_items는_상한까지만_truncated이고_감사는_상한_전_전체_건에_남는다() throws Exception {
        TestGoals.seedThisYear(jdbc, "dobong");
        MvcResult r = mockMvc.perform(post("/preps").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(text(r), 201, r.getResponse().getStatus());
        String bid2 = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid2);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid2, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid2, SALES, SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("DELETE FROM BID_PREP_TASK WHERE BID_CASE_ID = ?", bid2);
        flushCache();
        TodayTaskService.itemCap = 1;   // @After 상한_복원 이 ITEM_CAP 으로 되돌린다
        JsonNode b = ok(SALES);
        assertEquals(2, b.path("total").asInt());
        assertEquals(1, b.path("items").size());
        assertTrue(b.path("truncated").asBoolean());
        assertEquals(1, b.path("item_cap").asInt());
        assertEquals("상한과 관계없이 진행 중인 두 건 모두 TODAY_ROW 가 남는다", 2,
                count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'TODAY_ROW' AND BID_CASE_ID IN (?, ?)", bid, bid2));
    }

    @Test
    public void 팀을_못_정한_영업팀장은_team_resolved가_false이고_넓히지_않으며_감사_태그가_VIEW_LEAD_SELF다() throws Exception {
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD = NULL WHERE EMP_NO = ?", LEAD);   // 켜짐 모드에서 소속 팀 단위가 없으면 팀을 정하지 못한다(OrgScope.team → null)
        flushCache();
        JsonNode b = ok(LEAD);
        assertEquals("LEAD", b.path("view_cd").asText());
        assertTrue(b.path("team_resolved").isBoolean());
        assertFalse(b.path("team_resolved").asBoolean());
        assertEquals("팀원 건으로 넓히지 않는다(나 혼자)", null, lineOf(b));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'TODAY_LIST' AND TASK_CD = 'VIEW_LEAD_SELF' AND ACTOR_EMP_NO = ?", LEAD));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'TODAY_LIST' AND TASK_CD = 'VIEW_LEAD' AND ACTOR_EMP_NO = ?", LEAD));
    }

    @Test
    public void 사번_헤더가_없으면_401이다() throws Exception {
        MvcResult r = mockMvc.perform(get("/me/today-tasks")).andReturn();
        assertEquals(401, r.getResponse().getStatus());
    }

    @Test
    public void 화면_헤더가_없으면_감사에_UNKNOWN_유효_아님으로_남는다() throws Exception {
        MvcResult r = mockMvc.perform(get("/me/today-tasks").header("X-Emp-No", SALES)).andReturn();
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'TODAY_LIST' AND SCREEN_ID = 'UNKNOWN' AND UI_VALID = 0 AND ACTOR_EMP_NO = ?", SALES));
    }

    @Test
    public void 꺼짐_모드에서_결재자가_자동_지정이면_그_팀원_건은_빠지고_수만_알린다() throws Exception {
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 0 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO = ?, APPROVER_MANUAL = 0 WHERE EMP_NO = ?", LEAD, SALES);
        flushCache();
        JsonNode auto = ok(LEAD);
        assertEquals("자동 지정이면 팀에서 빠진다(fail-closed)", null, lineOf(auto));
        int n = auto.path("auto_approver_excluded_n").asInt();
        assertTrue("빠진 팀원 수가 실린다", n >= 1);
        assertFalse("이름은 싣지 않는다", auto.toString().contains(nameOf(SALES)));
        jdbc.update("UPDATE USERS SET APPROVER_MANUAL = 1 WHERE EMP_NO = ?", SALES);
        flushCache();
        JsonNode manual = ok(LEAD);
        assertNotNull("수동 지정이면 팀에 든다", lineOf(manual));
        assertEquals(n - 1, manual.path("auto_approver_excluded_n").asInt());
    }
}
