package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 12-14 기관 상세 세 단계(금리승인·출연금심의위원회·이사회) 개최 시작 시각 저장 —
 * PUT /bidcases/{id}/prep/stage-events/{단계}/time (화면 prep_detail · 버튼 stage_time_save). 날짜는 plan-dates 가 맡는다.
 * 준비는 PrepPresentationSaveApiTest 와 같다(L01 가상 시드, 건 A 진행 중, 1대리 담당).
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepStageTimeSaveApiTest {

    private static final String HEAD = "2674805";
    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String OTHER_LEAD = "4159283";
    private static final String INST = "nowon";
    private static final String EV = "FIN_COMMITTEE";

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
        assertEquals(text(r), 201, r.getResponse().getStatus());
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(text(r));
    }

    private String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args).intValue();
    }

    private static String day(int plus) {
        return LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(plus).toString();
    }

    private String body(int base, String time) {
        ObjectNode n = om.createObjectNode();
        n.put("base_rev", base);
        n.put("start_time", time);
        return n.toString();
    }

    private void setDate(String ev, int plus) throws Exception {
        MvcResult pd = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/" + ev).contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + day(plus) + "\",\"base_rev\":0}").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_set")).andReturn();
        assertEquals(text(pd), 200, pd.getResponse().getStatus());
    }

    private MvcResult timeAs(String emp, String ev, String json, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = put("/bidcases/" + bid + "/prep/stage-events/" + ev + "/time")
                .contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8")
                .content(json.getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", emp);
        if (screen != null) { b.header("X-Screen-Id", screen); }
        if (button != null) { b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult time(String emp, String ev, String json) throws Exception {
        return timeAs(emp, ev, json, "prep_detail", "stage_time_save");
    }

    private JsonNode detailAs(String emp) throws Exception {
        MvcResult d = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", emp)).andReturn();
        assertEquals(text(d), 200, d.getResponse().getStatus());
        return json(d);
    }

    private void insertCheck(String col, String mark) {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, mark, Times.todayKst(), SALES, Times.nowIso());
    }

    private String code(MvcResult r) throws Exception {
        return json(r).path("detail").path("code").asText();
    }

    // ── 저장 ─────────────────────────────────────────────────────────

    @Test
    public void 담당이_날짜_뒤_시각을_저장한다_장소_참석_메모는_그대로_응답에_메모_참석_키가_없다() throws Exception {
        setDate(EV, 10);
        MvcResult r = time(SALES, EV, body(0, "14:30"));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertFalse(b.path("date_saved").asBoolean());
        assertEquals("14:30", b.path("event").path("start_time").asText());
        assertEquals(1, b.path("event").path("base_rev").asInt());
        for (String k : new String[]{"memo", "attend_ceo", "attend_exec_head", "attend_dept_head", "attend_dept_cds", "attend_dept_names"}) {
            assertFalse("응답 event 에 " + k + " 가 실렸다", b.path("event").has(k));
        }
        assertEquals("14:30", jdbc.queryForObject("SELECT START_TIME FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND EVENT_CD = ? AND REV_NO = 1", String.class, bid, EV));
        assertEquals("TIME", jdbc.queryForObject("SELECT CHANGED_CD FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND EVENT_CD = ? AND REV_NO = 1", String.class, bid, EV));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SET' AND OUTCOME = 'OK' AND TASK_CD = 'EVS_FIN_COMMITTEE' "
                + "AND SCREEN_ID = 'prep_detail' AND BUTTON_ID = 'stage_time_save' AND UI_VALID = 1 AND BID_CASE_ID = ?", bid));
        // 날짜는 plan 개정 1줄 그대로(시각 저장이 올리지 않는다)
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID = ? AND STEP_CD = ?", bid, EV));
    }

    @Test
    public void 상세의_단계_meeting_에_start_time_과_event_rev_가_실린다() throws Exception {
        setDate(EV, 10);
        JsonNode before = detailAs(SALES).path("stages").path(EV).path("meeting");
        assertTrue(before.has("start_time"));
        assertTrue(before.path("start_time").isNull());
        assertEquals(0, before.path("event_rev").asInt());
        assertEquals(200, time(SALES, EV, body(0, "09:05")).getResponse().getStatus());
        JsonNode after = detailAs(SALES).path("stages").path(EV).path("meeting");
        assertEquals("09:05", after.path("start_time").asText());
        assertEquals(1, after.path("event_rev").asInt());
        assertEquals(day(10), after.path("date").asText());
    }

    @Test
    public void 같은_값은_saved_false_비우면_NULL과_개정_줄() throws Exception {
        setDate(EV, 10);
        assertEquals(200, time(SALES, EV, body(0, "14:30")).getResponse().getStatus());
        MvcResult same = time(SALES, EV, body(1, "14:30"));
        assertEquals(text(same), 200, same.getResponse().getStatus());
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SAME' AND BID_CASE_ID = ?", bid));
        MvcResult clr = time(SALES, EV, body(1, ""));
        assertEquals(text(clr), 200, clr.getResponse().getStatus());
        assertTrue(json(clr).path("saved").asBoolean());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND EVENT_CD = ?", bid, EV));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND EVENT_CD = ? AND REV_NO = 2 AND START_TIME IS NULL", bid, EV));
    }

    @Test
    public void 시각_모양이_틀리면_400_BAD_TIME_날짜_없이_시각은_400_TIME_NEEDS_DATE() throws Exception {
        MvcResult nd = time(SALES, EV, body(0, "14:30"));
        assertEquals(text(nd), 400, nd.getResponse().getStatus());
        assertEquals("TIME_NEEDS_DATE", code(nd));
        setDate(EV, 10);
        for (String bad : new String[]{"25:00", "9:0", "14:"}) {
            MvcResult r = time(SALES, EV, body(0, bad));
            assertEquals(bad + " " + text(r), 400, r.getResponse().getStatus());
            assertEquals("BAD_TIME", code(r));
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void 세_단계_밖은_404_팀장_타팀_팀장_부장은_403() throws Exception {
        setDate(EV, 10);
        for (String ev : new String[]{"PT", "CEREMONY", "RATE_PRE", "NOPE"}) {
            assertEquals(ev, 404, time(SALES, ev, body(0, "14:30")).getResponse().getStatus());
        }
        for (String emp : new String[]{LEAD, OTHER_LEAD, HEAD}) {
            MvcResult r = time(emp, EV, body(0, "14:30"));
            assertEquals(emp + " " + text(r), 403, r.getResponse().getStatus());
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SET' AND OUTCOME = 'DENIED' AND BID_CASE_ID = ?", bid) > 0);
    }

    @Test
    public void 화면_버튼이_없거나_틀리면_400_UI_ID_REQUIRED() throws Exception {
        setDate(EV, 10);
        String b = body(0, "14:30");
        assertEquals("UI_ID_REQUIRED", code(timeAs(SALES, EV, b, null, null)));
        assertEquals("UI_ID_REQUIRED", code(timeAs(SALES, EV, b, "prep_detail", "pt_save")));
        assertEquals("UI_ID_REQUIRED", code(timeAs(SALES, EV, b, "event_sched", "edit_save")));
    }

    @Test
    public void 옛_개정은_409_STALE_EVENT_끝난_건은_409_CASE_CLOSED() throws Exception {
        setDate(EV, 10);
        assertEquals(200, time(SALES, EV, body(0, "14:30")).getResponse().getStatus());
        MvcResult e = time(SALES, EV, body(0, "15:00"));
        assertEquals(text(e), 409, e.getResponse().getStatus());
        assertEquals("STALE_EVENT", code(e));
        insertCheck("RESULT", "LOST");
        MvcResult c = time(SALES, EV, body(1, "15:00"));
        assertEquals(text(c), 409, c.getResponse().getStatus());
        assertEquals("CASE_CLOSED", code(c));
    }

    /** 12-15 사용자 — 이사회 자료(현재본)가 결재 중이면 개최일·시작 시간을 잠그고, 회수·반려로 작성 중이 되면 다시 고칠 수 있다. */
    @Test
    public void 이사회_자료가_결재_중이면_개최일과_시각은_409_BOARD_DOC_IN_FLIGHT_회수_뒤는_200() throws Exception {
        setDate("BOARD", 10);
        MvcResult mc = mockMvc.perform(post("/board-materials").contentType(MediaType.APPLICATION_JSON)
                .content("{\"bid_case_id\":\"" + bid + "\",\"year\":2026}").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "board_write").header("X-Button-Id", "save_version")).andReturn();
        assertEquals(text(mc), 201, mc.getResponse().getStatus());
        long mid = json(mc).path("material_id").asLong();
        jdbc.update("UPDATE BOARD_MATERIAL SET STATUS_CD = 'SUBMITTED' WHERE MATERIAL_ID = ?", mid);
        flushCache();
        MvcResult t = time(SALES, "BOARD", body(0, "14:30"));
        assertEquals(text(t), 409, t.getResponse().getStatus());
        assertEquals("BOARD_DOC_IN_FLIGHT", code(t));
        MvcResult pd = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/BOARD").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + day(20) + "\",\"base_rev\":1}").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_set")).andReturn();
        assertEquals(text(pd), 409, pd.getResponse().getStatus());
        assertEquals("BOARD_DOC_IN_FLIGHT", code(pd));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND EVENT_CD = 'BOARD'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID = ? AND STEP_CD = 'BOARD'", bid));
        // 회수 — 작성 중으로 돌아가면 같은 요청이 통과한다
        jdbc.update("UPDATE BOARD_MATERIAL SET STATUS_CD = 'DRAFT' WHERE MATERIAL_ID = ?", mid);
        flushCache();
        MvcResult t2 = time(SALES, "BOARD", body(0, "14:30"));
        assertEquals(text(t2), 200, t2.getResponse().getStatus());
        MvcResult pd2 = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/BOARD").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + day(20) + "\",\"base_rev\":1}").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_set")).andReturn();
        assertEquals(text(pd2), 200, pd2.getResponse().getStatus());
    }

    @Test
    public void 본문에_날짜를_넣어도_날짜는_바뀌지_않는다() throws Exception {
        setDate(EV, 10);
        ObjectNode n = (ObjectNode) om.readTree(body(0, "14:30"));
        n.put("plan_base_rev", 1);
        n.put("plan_date", day(20));
        MvcResult r = time(SALES, EV, n.toString());
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID = ? AND STEP_CD = ?", bid, EV));
        assertEquals(day(10), detailAs(SALES).path("stages").path(EV).path("meeting").path("date").asText());
    }
}
