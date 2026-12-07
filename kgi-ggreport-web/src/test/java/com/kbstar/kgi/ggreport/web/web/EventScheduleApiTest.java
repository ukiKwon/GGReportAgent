package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.service.EventRemindService;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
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
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 151 커밋 ② — GET /event-schedules · PUT /bidcases/{id}/events/{eventCd} · 임원 행사표의 시각·장소·참석 · 미기입 쪽지 훑기.
 * 준비·등장인물은 ExecHomeApiTest 와 같다(L01 가상 시드, 조직 켬, 건 A 진행 중, 김영업 담당). 추가: OTHER_LEAD 강법원 4159283(영업팀장, 다른 팀) · IT_HEAD 남전산 6731049(전산팀장).
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class EventScheduleApiTest {

    private static final String CEO = "1290574";
    private static final String EXEC_HEAD = "1473958";
    private static final String HEAD = "2674805";
    private static final String HEAD_OTHER = "3806152";
    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String OTHER_LEAD = "4159283";
    private static final String IT_HEAD = "6731049";
    private static final String INST = "nowon";
    private static final String MEMO = "가상 메모 줄1\n줄2";
    private static final Pattern EMP7 = Pattern.compile("(?<![0-9])[0-9]{7}(?![0-9])");

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private EventRemindService remind;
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
        flushCache();
        assertEquals("준비: 건 부서가 확정자(김영업)의 부서여야 한다", "D_INST_SALES",
                jdbc.queryForObject("SELECT DEPT_CD FROM BID_CASE_DEPT WHERE BID_CASE_ID = ?", String.class, bid));
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult getAs(String path, String emp, String screen, String button) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp).header("X-Screen-Id", screen).header("X-Button-Id", button)).andReturn();
    }

    private static JsonNode rowOf(JsonNode body, String bidCaseId, String eventCd) {
        for (JsonNode n : body.path("rows")) {
            if (bidCaseId.equals(n.path("bid_case_id").asText()) && (eventCd == null || eventCd.equals(n.path("event_cd").asText()))) {
                return n;
            }
        }
        return null;
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args).intValue();
    }

    private static String today(int plus) {
        return LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(plus).toString();
    }

    private void planPt(String date) throws Exception {
        MvcResult r = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + date + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals("준비: PT 계획일 저장 " + r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
    }

    /** 통째 바꾸기 본문 — cds 가 null 이면 부서 칸을 보내지 않는다. */
    private String body(String time, String place, String ceo, String exec, String dept, String[] cds, String memo, int base) {
        ObjectNode n = om.createObjectNode();
        n.put("start_time", time);
        n.put("place", place);
        n.put("attend_ceo", ceo);
        n.put("attend_exec_head", exec);
        n.put("attend_dept_head", dept);
        if (cds != null) {
            ArrayNode a = n.putArray("attend_dept_cds");
            for (String c : cds) { a.add(c); }
        }
        n.put("memo", memo);
        n.put("base_rev", base);
        return n.toString();
    }

    private String fullBody(int base) {
        return body("14:00", "본점 대회의실", "ATTEND", "UNSET", "ATTEND", new String[]{"D_INST_SALES", "D_INST_IT"}, MEMO, base);
    }

    private MvcResult putAs(String ev, String emp, String json, boolean ui) throws Exception {
        MockHttpServletRequestBuilder b = put("/bidcases/" + bid + "/events/" + ev)
                .contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8")
                .content(json.getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", emp);
        if (ui) { b.header("X-Screen-Id", "event_sched").header("X-Button-Id", "edit_save"); }
        return mockMvc.perform(b).andReturn();
    }

    private String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private void saveOk(String ev, String emp, String json) throws Exception {
        MvcResult r = putAs(ev, emp, json, true);
        assertEquals("준비: 행사 일정 저장 " + text(r), 200, r.getResponse().getStatus());
    }

    private static void assertNoEmpNo(String body) {
        for (String e : new String[]{CEO, EXEC_HEAD, HEAD, HEAD_OTHER, SALES, LEAD, OTHER_LEAD, IT_HEAD}) {
            assertFalse("응답에 사번이 실렸다", body.contains(e));
        }
        String s = body.replaceAll("\"(bid_case_id|institution_id)\":\"[^\"]*\"", "");
        assertFalse("응답에 7자리 숫자가 있다", EMP7.matcher(s).find());
    }

    // ── 저장 ─────────────────────────────────────────────────────────

    @Test
    public void 담당이_저장하면_개정이_쌓이고_감사가_남는다() throws Exception {
        MvcResult r = putAs("PT", SALES, fullBody(0), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertEquals(1, b.path("event").path("base_rev").asInt());
        assertEquals(2, b.path("event").path("attend_dept_names").size());
        assertEquals("기관영업부", b.path("event").path("attend_dept_names").get(0).asText());
        assertEquals("기관IT개발부", b.path("event").path("attend_dept_names").get(1).asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        assertTrue(jdbc.queryForObject("SELECT CHANGED_CD FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", String.class, bid).contains("TIME"));
        assertEquals("event_sched", jdbc.queryForObject("SELECT SCREEN_ID FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", String.class, bid));
        assertEquals(SALES, jdbc.queryForObject("SELECT ACTOR_EMP_NO FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", String.class, bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SET' AND OUTCOME = 'OK' AND TASK_CD = 'EVS_PT' "
                + "AND BUTTON_ID = 'edit_save' AND UI_VALID = 1 AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, SALES));
    }

    @Test
    public void 같은_값을_다시_저장하면_saved_false_개정_없음() throws Exception {
        saveOk("PT", SALES, fullBody(0));
        MvcResult r = putAs("PT", SALES, fullBody(1), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertFalse(json(r).path("saved").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SAME' AND BID_CASE_ID = ?", bid));
    }

    @Test
    public void 낡은_base_rev는_409_STALE_EVENT() throws Exception {
        saveOk("PT", SALES, fullBody(0));
        MvcResult r = putAs("PT", SALES, body("14:00", "다른 장소", "ATTEND", "UNSET", "ATTEND", new String[]{"D_INST_SALES", "D_INST_IT"}, MEMO, 0), true);
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("STALE_EVENT", json(r).path("detail").path("code").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void 같은_팀_팀장은_고치고_다른_팀_팀장은_403() throws Exception {
        MvcResult other = putAs("PT", OTHER_LEAD, fullBody(0), true);
        assertEquals(text(other), 403, other.getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SET' AND OUTCOME = 'DENIED' AND ACTOR_EMP_NO = ?", OTHER_LEAD) >= 1);
        MvcResult own = putAs("PT", LEAD, fullBody(0), true);
        assertEquals(text(own), 200, own.getResponse().getStatus());
        assertTrue(json(own).path("saved").asBoolean());
    }

    @Test
    public void 같은_부서_부장은_고치고_다른_부서_부장은_403() throws Exception {
        MvcResult other = putAs("PT", HEAD_OTHER, fullBody(0), true);
        assertEquals(text(other), 403, other.getResponse().getStatus());
        MvcResult own = putAs("PT", HEAD, fullBody(0), true);
        assertEquals(text(own), 200, own.getResponse().getStatus());
    }

    @Test
    public void 대표와_본부장은_담당으로_남아_있어도_403() throws Exception {
        for (String e : new String[]{CEO, EXEC_HEAD}) {
            jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                    bid, e, SALES, "2026-12-04T00:00:00+09:00");
        }
        flushCache();
        assertEquals(403, putAs("PT", CEO, fullBody(0), true).getResponse().getStatus());
        assertEquals(403, putAs("PT", EXEC_HEAD, fullBody(0), true).getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void 화면_버튼이_없으면_400이고_저장되지_않는다() throws Exception {
        MvcResult r = putAs("PT", SALES, fullBody(0), false);
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("UI_ID_REQUIRED", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void 잘못된_입력은_400이고_입력값을_되풀이하지_않는다() throws Exception {
        // {기대 코드, 시각, 장소, 부장 참석, 메모}
        String[][] cases = {
                {"BAD_TIME", "24:00", "본점", "UNSET", null},
                {"BAD_PLACE", "10:00", "a" + (char) 0x202E + "b", "UNSET", null},
                {"BAD_MEMO", "10:00", "본점", "UNSET", memo501()},
                {"BAD_ATTEND", "10:00", "본점", "YES", null},
                {"BAD_DEPT", "10:00", "본점", "ATTEND", null}};
        for (String[] c : cases) {
            String[] cds = "BAD_DEPT".equals(c[0]) ? new String[]{"NOPE"} : null;
            MvcResult r = putAs("PT", SALES, body(c[1], c[2], "UNSET", "UNSET", c[3], cds, c[4], 0), true);
            String t = text(r);
            assertEquals(c[0] + " " + t, 400, r.getResponse().getStatus());
            assertEquals(c[0], json(r).path("detail").path("code").asText());
            assertFalse(t.contains("24:00"));
            assertFalse(t.contains("NOPE"));
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    private static String memo501() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 501; i++) { sb.append('가'); }
        return sb.toString();
    }

    @Test
    public void 모르는_행사와_관심_건은_404_진행_전_상태는_409() throws Exception {
        assertEquals(404, putAs("NOPE", SALES, fullBody(0), true).getResponse().getStatus());
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CONFIRMED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult early = putAs("PT", SALES, fullBody(0), true);
        assertEquals(text(early), 409, early.getResponse().getStatus());
        assertEquals("STATE_CHANGED", json(early).path("detail").path("code").asText());
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS', ORIGIN_CD = 'WATCH', ORIGIN_EMP_NO = ? WHERE BID_CASE_ID = ?", SALES, bid);
        flushCache();
        assertEquals(404, putAs("PT", SALES, fullBody(0), true).getResponse().getStatus());
    }

    // ── 목록·행사표 ───────────────────────────────────────────────────

    @Test
    public void 관리_목록은_권한자에게_can_edit와_메모를_주고_임원에게는_보기만() throws Exception {
        planPt(today(10));
        saveOk("PT", SALES, fullBody(0));
        MvcResult r = getAs("/event-schedules", SALES, "event_sched", "tab_open");
        String t = text(r);
        assertEquals(t, 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(r);
        JsonNode pt = rowOf(b, bid, "PT");
        assertNotNull(pt);
        assertTrue(pt.path("can_edit").asBoolean());
        assertEquals(MEMO, pt.path("memo").asText());
        assertEquals(1, pt.path("base_rev").asInt());
        assertEquals(today(0), pt.path("modified_on").asText());
        assertEquals(today(10), pt.path("plan_date").asText());
        assertEquals("14:00", pt.path("start_time").asText());
        assertTrue(b.path("dept_options").size() >= 3);
        JsonNode ceo = rowOf(json(getAs("/event-schedules", CEO, "event_sched", "tab_open")), bid, "PT");
        assertNotNull(ceo);
        assertFalse(ceo.path("can_edit").asBoolean());
        assertTrue(ceo.path("memo").isNull());
        assertEquals(403, getAs("/event-schedules", IT_HEAD, "event_sched", "tab_open").getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_ROW' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, SALES));
    }

    @Test
    public void 본부장은_범위_밖_남은_배정_건을_관리_목록에서_보지_않는다() throws Exception {
        planPt(today(10));
        // 건을 본부장 범위(기관영업부·기관IT개발부) 밖 부서로 옮긴다
        jdbc.update("UPDATE BID_CASE_DEPT SET DEPT_CD = 'D_INST_BIZ' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertNull("준비: 범위 밖 건은 본부장에게 안 보인다", rowOf(json(getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open")), bid, "PT"));
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, EXEC_HEAD, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
        MvcResult r = getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open");
        assertEquals(200, r.getResponse().getStatus());
        assertNull("남은 배정이 있어도 본부장은 범위 밖 건을 보지 않는다(N1)", rowOf(json(r), bid, "PT"));
        assertNotNull("영업 담당은 그대로 본다", rowOf(json(getAs("/event-schedules", SALES, "event_sched", "tab_open")), bid, "PT"));
    }

    @Test
    public void 행사표에_시각_장소_참석이_보이고_내_참석이_계산된다() throws Exception {
        planPt(today(10));
        saveOk("PT", SALES, body("14:00", "본점 대회의실", "ATTEND", "ABSENT", "ATTEND", new String[]{"D_INST_SALES"}, MEMO, 0));
        MvcResult r = getAs("/exec-home/events", CEO, "exec_events", "events_open");
        String t = text(r);
        assertEquals(t, 200, r.getResponse().getStatus());
        JsonNode pt = rowOf(json(r), bid, "PT");
        assertNotNull(pt);
        assertEquals("14:00", pt.path("start_time").asText());
        assertEquals("본점 대회의실", pt.path("place").asText());
        assertEquals("ATTEND", pt.path("my_attend").asText());
        assertTrue(pt.path("memo").isMissingNode());
        assertTrue(pt.path("in_scope").asBoolean());
        assertFalse(t.contains("가상 메모"));
        assertNoEmpNo(t);
        JsonNode exec = rowOf(json(getAs("/exec-home/events", EXEC_HEAD, "exec_events", "events_open")), bid, "PT");
        assertNotNull(exec);
        assertEquals("ABSENT", exec.path("my_attend").asText());
        JsonNode head = rowOf(json(getAs("/exec-home/events", HEAD, "exec_events", "events_open")), bid, "PT");
        assertNotNull(head);
        assertEquals("ATTEND", head.path("my_attend").asText());
    }

    @Test
    public void 다른_부서_부장은_자기_부서가_참석인_행사만_범위_밖_줄로_본다() throws Exception {
        planPt(today(10));
        saveOk("PT", SALES, body("14:00", "본점 대회의실", "UNSET", "UNSET", "ATTEND", new String[]{"D_INST_BIZ"}, MEMO, 0));
        MvcResult r = getAs("/exec-home/events", HEAD_OTHER, "exec_events", "events_open");
        String t = text(r);
        assertEquals(t, 200, r.getResponse().getStatus());
        JsonNode pt = rowOf(json(r), bid, "PT");
        assertNotNull("내 부서가 참석인 행사는 범위 밖이어도 보인다", pt);
        assertFalse(pt.path("in_scope").asBoolean());
        assertEquals(0, pt.path("assignee_names").size());
        assertTrue(pt.path("institution_id").isNull());
        assertEquals("ATTEND", pt.path("my_attend").asText());
        assertTrue(pt.path("remind").isNull());
        assertFalse(t.contains("가상 메모"));
        assertNull("기관별 진행에는 안 보인다", rowOf(json(getAs("/exec-home/cases", HEAD_OTHER, "exec_home", "tab_open")), bid, null));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_EVENTS_ROW' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, HEAD_OTHER));
    }

    // ── 미기입 쪽지 ──────────────────────────────────────────────────

    @Test
    public void 미기입_행사는_7일_전_담당에게_한_번만_쪽지가_간다() throws Exception {
        planPt(today(5));
        assertFalse("시험 환경은 스위치가 꺼져 있다", remind.sweepGate());
        remind.sweep(today(0));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_REMIND WHERE BID_CASE_ID = ? AND EVENT_CD = 'PT' AND STAGE_CD = 'D7'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND KIND = ?", SALES, "행사일정"));
        remind.sweep(today(0));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_REMIND WHERE BID_CASE_ID = ?", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND KIND = ?", SALES, "행사일정"));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND KIND = ? AND CONTENT LIKE ?", SALES, "행사일정", "%제안 발표%"));
    }

    @Test
    public void 삼_일_안이면_D3만() throws Exception {
        planPt(today(2));
        remind.sweep(today(0));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_REMIND WHERE BID_CASE_ID = ? AND STAGE_CD = 'D3'", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_REMIND WHERE BID_CASE_ID = ? AND STAGE_CD = 'D7'", bid));
    }

    @Test
    public void 시각과_장소를_채운_행사는_쪽지가_없다() throws Exception {
        planPt(today(5));
        saveOk("PT", SALES, fullBody(0));
        remind.sweep(today(0));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_REMIND WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void 임원이_된_담당에게는_미기입_쪽지가_가지_않는다() throws Exception {
        planPt(today(5));
        jdbc.update("UPDATE USERS SET ROLE = '임원', POSITION_TITLE = '본부장', APPROVAL_GRADE = 'DEPT_HEAD' WHERE EMP_NO = ?", SALES);
        flushCache();
        remind.sweep(today(0));
        assertEquals("받는 사람이 없으면 차지하지 않는다", 0, count("SELECT COUNT(*) FROM BID_EVENT_REMIND WHERE BID_CASE_ID = ?", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND KIND = ?", SALES, "행사일정"));
    }
}
