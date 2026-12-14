package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.service.EventRemindService;
import com.kbstar.kgi.ggreport.web.service.EventScheduleService;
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
import java.util.HashSet;
import java.util.Set;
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
 * 준비·등장인물은 ExecHomeApiTest 와 같다(L01 가상 시드, 조직 켬, 건 A 진행 중, 1대리 담당). 추가: OTHER_LEAD 13팀장 4159283(영업팀장, 다른 팀) · IT_HEAD 18부장 6731049(전산팀장).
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
        assertEquals("준비: 건 부서가 확정자(1대리)의 부서여야 한다", "D_INST_SALES",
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
    public void 모르는_행사는_404_관심_건은_403_진행_전_상태는_409() throws Exception {
        assertEquals(404, putAs("NOPE", SALES, fullBody(0), true).getResponse().getStatus());
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CONFIRMED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult early = putAs("PT", SALES, fullBody(0), true);
        assertEquals(text(early), 409, early.getResponse().getStatus());
        assertEquals("STATE_CHANGED", json(early).path("detail").path("code").asText());
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS', ORIGIN_CD = 'WATCH', ORIGIN_EMP_NO = ? WHERE BID_CASE_ID = ?", SALES, bid);
        flushCache();
        MvcResult watch = putAs("PT", SALES, fullBody(0), true);
        assertEquals(403, watch.getResponse().getStatus());
        assertEquals(text(putAs("PT", HEAD_OTHER, fullBody(0), true)), text(watch));
    }

    @Test
    public void 부장은_이전에_선택한_비활성_부서를_유지하며_시각을_고칠_수_있다() throws Exception {
        saveOk("PT", HEAD, fullBody(0));
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_CD IN ('D_INST_IT', 'D_INST_BIZ')");
        flushCache();
        String retained = body("14:30", "본점 대회의실", "ATTEND", "UNSET", "ATTEND",
                new String[]{"D_INST_SALES", "D_INST_IT"}, MEMO, 1);
        MvcResult result = putAs("PT", HEAD, retained, true);
        assertEquals(text(result), 200, result.getResponse().getStatus());
        JsonNode event = json(result).path("event");
        assertEquals("14:30", event.path("start_time").asText());
        assertEquals("D_INST_IT", event.path("attend_dept_cds").get(1).asText());
        String added = body("15:00", "본점 대회의실", "ATTEND", "UNSET", "ATTEND",
                new String[]{"D_INST_SALES", "D_INST_IT", "D_INST_BIZ"}, MEMO, 2);
        MvcResult rejected = putAs("PT", HEAD, added, true);
        assertEquals(400, rejected.getResponse().getStatus());
        assertEquals("BAD_DEPT", json(rejected).path("detail").path("code").asText());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        String removed = body("14:30", "본점 대회의실", "ATTEND", "UNSET", "ATTEND",
                new String[]{"D_INST_SALES"}, MEMO, 2);
        saveOk("PT", HEAD, removed);
        MvcResult stale = putAs("PT", HEAD, retained, true);
        assertEquals(409, stale.getResponse().getStatus());
        assertEquals("STALE_EVENT", json(stale).path("detail").path("code").asText());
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
        // 12-13 — 기관IT 부장(전산팀장 ∧ 부장급)도 주요 일정을 본다(범위 밖 줄은 칸 제한)
        assertEquals(200, getAs("/event-schedules", IT_HEAD, "event_sched", "tab_open").getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_ROW' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, SALES));
    }

    @Test
    public void 본부장은_범위_밖_건도_목록에_보이되_칸_제한_줄이고_남은_배정이_있어도_넓어지지_않는다() throws Exception {
        planPt(today(10));
        // 건을 본부장 범위(기관영업부·기관IT개발부) 밖 부서로 옮긴다
        jdbc.update("UPDATE BID_CASE_DEPT SET DEPT_CD = 'D_INST_BIZ' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertLimitedRow("준비: 12-13 범위 밖 건도 본부장에게 보인다(칸 제한)", rowOf(json(getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open")), bid, "PT"));
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, EXEC_HEAD, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
        MvcResult r = getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open");
        assertEquals(200, r.getResponse().getStatus());
        assertLimitedRow("남은 배정이 있어도 본부장의 범위 밖 줄은 칸 제한 그대로(N1)", rowOf(json(r), bid, "PT"));
        assertNotNull("영업 담당은 그대로 본다", rowOf(json(getAs("/event-schedules", SALES, "event_sched", "tab_open")), bid, "PT"));
    }

    /** 칸 제한 줄 — 기관 번호·담당·메모·개정 번호·부서 코드가 비고 통째 저장은 못 하며 장소·시각·참석은 보인다. */
    private static void assertLimitedRow(String msg, JsonNode row) {
        assertNotNull(msg, row);
        assertFalse(msg, row.path("in_scope").asBoolean());
        assertTrue(msg, row.path("institution_id").isNull());
        assertEquals(msg, 0, row.path("assignee_names").size());
        assertTrue(msg, row.path("memo").isNull());
        assertTrue(msg, row.path("base_rev").isNull());
        assertTrue(msg, row.path("plan_base_rev").isNull());
        assertEquals(msg, 0, row.path("attend_dept_cds").size());
        assertFalse(msg, row.path("can_edit").asBoolean());
        assertFalse(msg, row.path("can_edit_date").asBoolean());
    }

    private static Set<String> keysOf(JsonNode body) {
        Set<String> s = new HashSet<String>();
        for (JsonNode n : body.path("rows")) { s.add(n.path("bid_case_id").asText() + "|" + n.path("event_cd").asText()); }
        return s;
    }

    private MvcResult myAttendAs(String ev, String emp, String attend, Integer base) throws Exception {
        ObjectNode n = om.createObjectNode();
        n.put("attend", attend);
        if (base != null) { n.put("base_rev", base.intValue()); }
        return mockMvc.perform(put("/bidcases/" + bid + "/events/" + ev + "/my-attend").contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8")
                .content(n.toString().getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", emp)
                .header("X-Screen-Id", "event_sched").header("X-Button-Id", "attend_save")).andReturn();
    }

    // ── 12-13 모든 부장·본부장은 대표와 같은 목록(범위 밖 줄은 칸 제한) ─────────────────

    @Test
    public void S1_다른_부서_부장은_부장_칸이_빈_다른_부서_건도_칸_제한_줄로_보고_내_부서를_넣을_수_있다() throws Exception {
        planPt(today(10));
        saveOk("PT", SALES, body("14:00", "본점 대회의실", "UNSET", "UNSET", "UNSET", null, MEMO, 0));
        MvcResult r = getAs("/event-schedules", HEAD_OTHER, "event_sched", "tab_open");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue("shared_view", json(r).path("shared_view").asBoolean());
        JsonNode pt = rowOf(json(r), bid, "PT");
        assertLimitedRow("다른 부서 건이 칸 제한 줄로 보인다", pt);
        assertEquals("14:00", pt.path("start_time").asText());
        assertEquals("본점 대회의실", pt.path("place").asText());
        assertTrue(pt.path("can_edit_my_attend").asBoolean());
        assertEquals("DEPT_HEAD", pt.path("attend_field").asText());
        assertFalse("메모가 새면 안 된다", text(r).contains("가상 메모"));
        assertNoEmpNo(text(r));
    }

    @Test
    public void S2_부장과_본부장의_행사_줄_집합은_대표와_같다() throws Exception {
        planPt(today(10));
        Set<String> ceo = keysOf(json(getAs("/event-schedules", CEO, "event_sched", "tab_open")));
        assertTrue("준비: 대표 목록에 PT 가 있다", ceo.contains(bid + "|PT"));
        assertEquals(ceo, keysOf(json(getAs("/event-schedules", HEAD_OTHER, "event_sched", "tab_open"))));
        assertEquals(ceo, keysOf(json(getAs("/event-schedules", IT_HEAD, "event_sched", "tab_open"))));
        assertEquals("본부장 = 대표(건이 본부장 범위 밖이어도)", ceo, keysOf(json(getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open"))));
        jdbc.update("UPDATE BID_CASE_DEPT SET DEPT_CD = 'D_INST_BIZ' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertEquals("기관사업부 건 — 본부장 목록 = 대표 목록", keysOf(json(getAs("/event-schedules", CEO, "event_sched", "tab_open"))),
                keysOf(json(getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open"))));
        assertFalse("기관사업부 건은 본부장에게 칸 제한 줄",
                rowOf(json(getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open")), bid, "PT").path("in_scope").asBoolean());
        assertTrue("대표는 전체 범위라 칸 제한이 아니다",
                rowOf(json(getAs("/event-schedules", CEO, "event_sched", "tab_open")), bid, "PT").path("in_scope").asBoolean());
    }

    @Test
    public void S3_범위_밖_부장의_통째_저장은_403이고_DENIED_감사() throws Exception {
        planPt(today(10));
        MvcResult r = putAs("PT", HEAD_OTHER, fullBody(0), true);
        assertEquals(text(r), 403, r.getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SET' AND OUTCOME = 'DENIED' AND ACTOR_EMP_NO = ?", HEAD_OTHER) >= 1);
        // 본부장·IT 부장도 통째 저장은 못 한다(상세 권한은 넓히지 않는다)
        assertEquals(403, putAs("PT", EXEC_HEAD, fullBody(0), true).getResponse().getStatus());
        assertEquals(403, putAs("PT", IT_HEAD, fullBody(0), true).getResponse().getStatus());
    }

    @Test
    public void S4_IT_부장은_목록을_보고_내_부서를_부장_칸에_넣는다() throws Exception {
        planPt(today(10));
        MvcResult r = getAs("/event-schedules", IT_HEAD, "event_sched", "tab_open");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode pt = rowOf(json(r), bid, "PT");
        assertLimitedRow("IT 부장에게도 영업 건은 칸 제한 줄", pt);
        assertEquals("DEPT_HEAD", pt.path("attend_field").asText());
        assertTrue(pt.path("can_edit_my_attend").asBoolean());
        MvcResult a = myAttendAs("PT", IT_HEAD, "ATTEND", null);
        assertEquals(text(a), 200, a.getResponse().getStatus());
        assertEquals("D_INST_IT", jdbc.queryForObject("SELECT ATTEND_DEPT_CDS FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND EVENT_CD = 'PT'", String.class, bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_ATTEND' AND OUTCOME = 'OK' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, IT_HEAD));
    }

    @Test
    public void F1_조직_꺼짐이면_IT_부장의_모든_줄이_칸_제한이고_내_참석은_범위_밖_감사로_남는다() throws Exception {
        planPt(today(10));
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 0 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        flushCache();
        MvcResult r = getAs("/event-schedules", IT_HEAD, "event_sched", "tab_open");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode pt = rowOf(json(r), bid, "PT");
        assertLimitedRow("조직 꺼짐 — IT 부장은 모든 줄이 칸 제한(fail-closed)", pt);
        for (JsonNode n : json(r).path("rows")) {
            assertFalse("꺼짐에서도 in_scope=true 줄이 없어야 한다", n.path("in_scope").asBoolean());
            assertTrue(n.path("institution_id").isNull());
            assertEquals(0, n.path("assignee_names").size());
        }
        assertNoEmpNo(text(r));
        // 영업 담당은 꺼짐에서도 자기 건을 본다(영향 없음)
        JsonNode mine = rowOf(json(getAs("/event-schedules", SALES, "event_sched", "tab_open")), bid, "PT");
        assertNotNull(mine);
        assertTrue(mine.path("in_scope").asBoolean());
        // 꺼짐에서 IT 부장 내 부서 참석 — 현재 동작 고정: 200, 감사 TASK_CD 는 범위 밖 구분(_X)
        MvcResult a = myAttendAs("PT", IT_HEAD, "ATTEND", null);
        assertEquals(text(a), 200, a.getResponse().getStatus());
        assertEquals(1, act("EVSCHED_ATTEND", "EVS_PT_X", "OK"));
        assertEquals(0, act("EVSCHED_ATTEND", "EVS_PT", "OK"));
    }

    @Test
    public void F4_범위_안_내_참석_저장_감사는_EVS_행사_그대로이고_범위_밖은_X가_붙는다() throws Exception {
        planPt(today(10));
        // 범위 밖(공유) — 본부장 범위 밖 부서로 옮기고 본부장이 내 칸 저장
        jdbc.update("UPDATE BID_CASE_DEPT SET DEPT_CD = 'D_INST_BIZ' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult o = myAttendAs("PT", EXEC_HEAD, "ATTEND", null);
        assertEquals(text(o), 200, o.getResponse().getStatus());
        assertEquals(1, act("EVSCHED_ATTEND", "EVS_PT_X", "OK"));
        // 범위 안 — 건을 다시 본부장 범위로 되돌리면 구분 없이 EVS_PT
        jdbc.update("UPDATE BID_CASE_DEPT SET DEPT_CD = 'D_INST_SALES' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult i = myAttendAs("PT", EXEC_HEAD, "ABSENT", 1);
        assertEquals(text(i), 200, i.getResponse().getStatus());
        assertEquals(1, act("EVSCHED_ATTEND", "EVS_PT", "OK"));
        assertEquals(1, act("EVSCHED_ATTEND", "EVS_PT_X", "OK"));
    }

    /** security F3(12-13) — 공유 경로(범위 밖)는 목록에 보이는 건(목표마다 최신 진행 건)만. 같은 목표의 옛 진행 건을 직접 부르면 403. */
    @Test
    public void F3_공유_경로의_내_참석은_목록에_보이는_최신_건만_옛_진행_건은_403() throws Exception {
        planPt(today(10));
        // 본부장 범위 밖 건으로 만들고, 같은 목표(같은 기관·주체·순위, 목표 연결 없음)의 더 새로운 진행 건을 더한다
        jdbc.update("UPDATE BID_CASE_DEPT SET DEPT_CD = 'D_INST_BIZ' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID = NULL WHERE BID_CASE_ID = ?", bid);
        java.util.Map<String, Object> bc = jdbc.queryForMap("SELECT BID_SUBJECT_CD, BID_SUBJECT_ETC, BID_RANK_CD FROM BID_CASES WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES ('f3-new', ?)", INST);
        jdbc.update("UPDATE BID_CASES SET BID_SUBJECT_CD = ?, BID_SUBJECT_ETC = ?, BID_RANK_CD = ? WHERE BID_CASE_ID = 'f3-new'",
                bc.get("BID_SUBJECT_CD"), bc.get("BID_SUBJECT_ETC"), bc.get("BID_RANK_CD"));
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, UPDATED_BY, UPDATED_AT)"
                + " VALUES ('f3-new', ?, 'IN_PROGRESS', ?, '2099-01-01T00:00:00+09:00', ?, '2099-01-01T00:00:00+09:00')", INST, SALES, SALES);
        flushCache();
        MvcResult old = myAttendAs("PT", EXEC_HEAD, "ATTEND", null);
        assertEquals("옛 진행 건은 목록에 없으니 직접 불러도 403 — " + text(old), 403, old.getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        MvcResult oldHead = myAttendAs("PT", HEAD, "ATTEND", null);   // 건이 기관사업부로 옮겨져 기관영업부 부장(HEAD)은 범위 밖
        assertEquals(text(oldHead), 403, oldHead.getResponse().getStatus());
        assertNull("목록에도 옛 건은 없다", rowOf(json(getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open")), bid, "PT"));
    }

    @Test
    public void S5_IT_팀장은_403() throws Exception {
        jdbc.update("UPDATE USERS SET POSITION_TITLE = '팀장', APPROVAL_GRADE = 'TEAM_LEAD' WHERE EMP_NO = ?", IT_HEAD);
        flushCache();
        assertEquals(403, getAs("/event-schedules", IT_HEAD, "event_sched", "tab_open").getResponse().getStatus());
        assertEquals(403, myAttendAs("PT", IT_HEAD, "ATTEND", null).getResponse().getStatus());
    }

    @Test
    public void S6_조직_표가_깨지면_공유하지_않고_자기_건만() throws Exception {
        planPt(today(10));
        // 사용 중인 부서(DEPT)가 하나도 없으면 BROKEN
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_LEVEL = 'DEPT'");
        flushCache();
        MvcResult r = getAs("/event-schedules", HEAD_OTHER, "event_sched", "tab_open");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertFalse(json(r).path("shared_view").asBoolean());
        assertNull("BROKEN 이면 범위 밖 줄을 받지 않는다", rowOf(json(r), bid, "PT"));
        assertNull(rowOf(json(getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open")), bid, "PT"));
    }

    @Test
    public void S7_공유_목록_조회의_요약_감사는_SCOPE_SHARED_범위_밖_건도_줄_감사() throws Exception {
        planPt(today(10));
        assertEquals(200, getAs("/event-schedules", HEAD_OTHER, "event_sched", "tab_open").getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_LIST' AND TASK_CD = 'SCOPE_SHARED' AND ACTOR_EMP_NO = ?", HEAD_OTHER));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_ROW' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, HEAD_OTHER));
        assertEquals(200, getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open").getResponse().getStatus());
        assertEquals("본부장도 공유 목록이라 SCOPE_SHARED", 1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_LIST' AND TASK_CD = 'SCOPE_SHARED' AND ACTOR_EMP_NO = ?", EXEC_HEAD));
        assertEquals(200, getAs("/event-schedules", CEO, "event_sched", "tab_open").getResponse().getStatus());
        assertEquals("대표는 전체 범위 그대로(SCOPE_SHARED 아님)", 0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_LIST' AND TASK_CD = 'SCOPE_SHARED' AND ACTOR_EMP_NO = ?", CEO));
    }

    @Test
    public void X1_본부장은_범위_밖_건에서도_본부장_칸을_고치고_통째_저장은_403() throws Exception {
        planPt(today(10));
        jdbc.update("UPDATE BID_CASE_DEPT SET DEPT_CD = 'D_INST_BIZ' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        JsonNode row = rowOf(json(getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open")), bid, "PT");
        assertNotNull(row);
        assertTrue("본부장 칸은 범위 밖 줄에서도 고친다", row.path("can_edit_my_attend").asBoolean());
        assertEquals("EXEC_HEAD", row.path("attend_field").asText());
        MvcResult r = myAttendAs("PT", EXEC_HEAD, "ATTEND", null);   // 범위 밖 줄은 개정 번호를 받지 않는다
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue("범위 밖이면 개정 번호를 싣지 않는다", json(r).path("base_rev").isNull());
        assertEquals("ATTEND", jdbc.queryForObject("SELECT ATTEND_EXEC_CD FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND EVENT_CD = 'PT'", String.class, bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_ATTEND' AND OUTCOME = 'OK' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, EXEC_HEAD));
        assertEquals("ATTEND", rowOf(json(getAs("/event-schedules", EXEC_HEAD, "event_sched", "tab_open")), bid, "PT").path("my_attend").asText());
        assertEquals(403, putAs("PT", EXEC_HEAD, fullBody(0), true).getResponse().getStatus());
        assertEquals("건 없음은 여전히 403", 403, mockMvc.perform(put("/bidcases/NOPE-1/events/PT/my-attend").contentType(MediaType.APPLICATION_JSON)
                .content("{\"attend\":\"ATTEND\"}").header("X-Emp-No", EXEC_HEAD).header("X-Screen-Id", "event_sched").header("X-Button-Id", "attend_save")).andReturn().getResponse().getStatus());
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
    public void 다른_부서_부장은_자기_부서가_참석인_행사도_범위_밖_줄로_본다() throws Exception {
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

    // ── ④ 예정 날짜(plan_base_rev) — 정본 BID_PREP_PLAN, 기관 상세와 같은 개정 ─────────────────

    /** 통째 바꾸기 본문에 날짜 칸을 더한다 — null 이면 그 키를 보내지 않는다. */
    private String withDate(String json, String planDate, Integer planBase, Boolean tbd) throws Exception {
        ObjectNode n = (ObjectNode) om.readTree(json);
        if (planDate != null) { n.put("plan_date", planDate); }
        if (tbd != null) { n.put("tbd", tbd.booleanValue()); }
        if (planBase != null) { n.put("plan_base_rev", planBase.intValue()); }
        return n.toString();
    }

    private int planRows(String step) {
        return count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID = ? AND STEP_CD = ?", bid, step);
    }

    private int act(String action, String task, String outcome) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = ? AND TASK_CD = ? AND OUTCOME = ? AND BID_CASE_ID = ?", action, task, outcome, bid);
    }

    private JsonNode stepOf(JsonNode planView, String step) {
        for (JsonNode n : planView.path("steps")) {
            if (step.equals(n.path("step_cd").asText())) { return n; }
        }
        return null;
    }

    private MvcResult planView(String emp) throws Exception {
        return getAs("/bidcases/" + bid + "/prep/plan-dates", emp, "prep_detail", "plan_open");
    }

    /** PT 계획일 today(10)(rev 1) 뒤 SALES 가 행사 일정 화면에서 today(12)로 옮긴다(rev 2). */
    private MvcResult movePt() throws Exception {
        planPt(today(10));
        return putAs("PT", SALES, withDate(fullBody(0), today(12), 1, null), true);
    }

    @Test
    public void D1_행사_일정에서_날짜를_고치면_plan_개정이_쌓이고_감사가_둘_남는다() throws Exception {
        planPt(today(10));
        int setBefore = act("SCHED_SET", "EV_PT", "OK");
        MvcResult r = putAs("PT", SALES, withDate(fullBody(0), today(12), 1, null), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertTrue(b.path("date_saved").asBoolean());
        assertEquals(today(12), b.path("event").path("plan_date").asText());
        assertEquals(2, b.path("event").path("plan_base_rev").asInt());
        assertEquals(1, b.path("event").path("base_rev").asInt());
        assertEquals(2, count("SELECT MAX(REV_NO) FROM BID_PREP_PLAN WHERE BID_CASE_ID = ? AND STEP_CD = 'PT'", bid));
        assertEquals(today(12), jdbc.queryForObject("SELECT PLAN_DATE FROM BID_PREP_PLAN WHERE BID_CASE_ID = ? AND STEP_CD = 'PT' AND REV_NO = 2", String.class, bid));
        assertEquals(today(10), jdbc.queryForObject("SELECT PREV_PLAN_DATE FROM BID_PREP_PLAN WHERE BID_CASE_ID = ? AND STEP_CD = 'PT' AND REV_NO = 2", String.class, bid));
        assertEquals("event_sched", jdbc.queryForObject("SELECT SCREEN_ID FROM BID_PREP_PLAN WHERE BID_CASE_ID = ? AND STEP_CD = 'PT' AND REV_NO = 2", String.class, bid));
        assertEquals(setBefore + 1, act("SCHED_SET", "EV_PT", "OK"));
        assertEquals(1, act("EVSCHED_SET", "EVS_PT", "OK"));
        assertNoEmpNo(text(r));
    }

    @Test
    public void D2_기관_상세_날짜와_행사_일정_날짜가_같은_값이다() throws Exception {
        assertEquals(200, movePt().getResponse().getStatus());
        JsonNode v = json(planView(SALES));
        JsonNode pt = stepOf(v, "PT");
        assertNotNull(pt);
        assertEquals(today(12), pt.path("plan_date").asText());
        assertEquals(2, pt.path("rev_no").asInt());
        boolean fromEventSched = false;
        for (JsonNode h : v.path("history")) {
            if ("PT".equals(h.path("step_cd").asText()) && "event_sched".equals(h.path("screen_id").asText())) { fromEventSched = true; }
        }
        assertTrue("날짜 이력에 '행사 일정 화면에서 바꿈'이 보여야 한다", fromEventSched);
    }

    @Test
    public void D3_목록_행에_바뀐_날짜와_plan_base_rev가_실린다() throws Exception {
        assertEquals(200, movePt().getResponse().getStatus());
        JsonNode pt = rowOf(json(getAs("/event-schedules", SALES, "event_sched", "tab_open")), bid, "PT");
        assertNotNull(pt);
        assertEquals(today(12), pt.path("plan_date").asText());
        assertEquals(2, pt.path("plan_base_rev").asInt());
    }

    @Test
    public void D4_날짜만_바꾸면_일정_표에_줄을_더하지_않고_SCHED_SET만_남는다() throws Exception {
        assertEquals(200, movePt().getResponse().getStatus());
        int setBefore = act("SCHED_SET", "EV_PT", "OK");
        int evBefore = act("EVSCHED_SET", "EVS_PT", "OK");
        MvcResult r = putAs("PT", SALES, withDate(fullBody(1), today(13), 2, null), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("saved").asBoolean());
        assertTrue(json(r).path("date_saved").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        assertEquals(evBefore, act("EVSCHED_SET", "EVS_PT", "OK"));
        assertEquals(setBefore + 1, act("SCHED_SET", "EV_PT", "OK"));
        assertEquals(3, planRows("PT"));
    }

    @Test
    public void D5_낡은_plan_base_rev는_409_STALE_PLAN이고_아무것도_바뀌지_않는다() throws Exception {
        assertEquals(200, movePt().getResponse().getStatus());
        MvcResult r = putAs("PT", SALES, withDate(fullBody(1), today(14), 1, null), true);
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("STALE_PLAN", json(r).path("detail").path("code").asText());
        assertEquals(2, planRows("PT"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        assertEquals(1, act("EVSCHED_SET", "EVS_PT", "BLOCKED"));
        assertEquals("S3: 날짜를 보낸 실패는 SCHED_SET 도 남는다", 1, act("SCHED_SET", "EV_PT", "BLOCKED"));
    }

    @Test
    public void D6_plan_base_rev가_없으면_날짜를_건드리지_않는다_옛_화면_호환() throws Exception {
        planPt(today(10));
        MvcResult r = putAs("PT", SALES, withDate(fullBody(0), today(30), null, null), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertFalse(json(r).path("date_saved").asBoolean());
        assertEquals(1, planRows("PT"));
        assertEquals(today(10), json(r).path("event").path("plan_date").asText());
    }

    @Test
    public void D6b_plan_base_rev만_보내고_날짜가_없으면_400_DATE_REQUIRED() throws Exception {
        planPt(today(10));
        MvcResult r = putAs("PT", SALES, withDate(fullBody(0), null, 1, null), true);
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("DATE_REQUIRED", json(r).path("detail").path("code").asText());
        MvcResult blank = putAs("PT", SALES, withDate(fullBody(0), "", 1, null), true);
        assertEquals(text(blank), 400, blank.getResponse().getStatus());
        assertEquals("DATE_REQUIRED", json(blank).path("detail").path("code").asText());
        assertEquals(1, planRows("PT"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void D6c_모르는_날짜_키는_400_UNKNOWN_DATE_KEY이고_아무것도_바뀌지_않는다() throws Exception {
        planPt(today(10));
        ObjectNode n = (ObjectNode) om.readTree(fullBody(0));
        n.put("event_date", today(30));
        MvcResult r = putAs("PT", SALES, n.toString(), true);
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("UNKNOWN_DATE_KEY", json(r).path("detail").path("code").asText());
        assertFalse(text(r), text(r).contains("event_date") || text(r).contains(today(30)));
        assertEquals(1, planRows("PT"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        MvcResult ok = putAs("PT", SALES, withDate(fullBody(0), today(12), 1, null), true);
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        assertTrue(json(ok).path("date_saved").asBoolean());
    }

    @Test
    public void D6d_날짜와_무관한_모르는_키는_무시하고_200() throws Exception {
        planPt(today(10));
        ObjectNode n = (ObjectNode) om.readTree(fullBody(0));
        n.put("foo", "bar");
        MvcResult r = putAs("PT", SALES, n.toString(), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertFalse(json(r).path("date_saved").asBoolean());
    }

    @Test
    public void D7_PT에_미정은_400_TBD_NOT_ALLOWED() throws Exception {
        planPt(today(10));
        MvcResult r = putAs("PT", SALES, withDate(fullBody(0), null, 1, Boolean.TRUE), true);
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("TBD_NOT_ALLOWED", json(r).path("detail").path("code").asText());
        assertEquals(1, planRows("PT"));
    }

    @Test
    public void D8_잘못된_날짜는_400_BAD_DATE이고_입력값을_되풀이하지_않는다() throws Exception {
        planPt(today(10));
        String far = LocalDate.now(ZoneId.of("Asia/Seoul")).plusYears(4).toString();
        for (String bad : new String[]{"2026-02-30", far, "abc"}) {
            MvcResult r = putAs("PT", SALES, withDate(fullBody(0), bad, 1, null), true);
            String t = text(r);
            assertEquals(t, 400, r.getResponse().getStatus());
            assertEquals("BAD_DATE", json(r).path("detail").path("code").asText());
            assertFalse(t.contains(bad));
        }
        assertEquals(1, planRows("PT"));
    }

    @Test
    public void D9_같은_팀_팀장도_행사_날짜를_바꾼다_기관_상세_plan_dates는_403() throws Exception {
        planPt(today(10));
        MvcResult r = putAs("PT", LEAD, withDate(fullBody(0), today(12), 1, null), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(2, planRows("PT"));
        MvcResult planDates = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + today(14) + "\",\"base_rev\":2}").header("X-Emp-No", LEAD)).andReturn();
        assertEquals("권한 차이를 고정한다", 403, planDates.getResponse().getStatus());
    }

    @Test
    public void D10_다른_팀_팀장_대표_본부장은_날짜를_못_바꾼다() throws Exception {
        planPt(today(10));
        for (String e : new String[]{OTHER_LEAD, CEO, EXEC_HEAD}) {
            MvcResult r = putAs("PT", e, withDate(fullBody(0), today(12), 1, null), true);
            assertEquals(e + " " + text(r), 403, r.getResponse().getStatus());
        }
        assertEquals(1, planRows("PT"));
        assertTrue("S3: 날짜를 보낸 거부도 SCHED_SET/DENIED 로 남는다",
                count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'SCHED_SET' AND TASK_CD = 'EV_PT' AND OUTCOME = 'DENIED' AND ACTOR_EMP_NO = ?", OTHER_LEAD) >= 1);
    }

    @Test
    public void D11_이사회_날짜는_담당이_바꾸면_plan_dates와_같은_값() throws Exception {
        MvcResult r = putAs("BOARD", SALES, withDate(fullBody(0), today(15), 0, null), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("date_saved").asBoolean());
        assertEquals(today(15), json(r).path("event").path("plan_date").asText());
        assertEquals(today(15), json(planView(SALES)).path("board_meeting_date").asText());
        assertEquals(1, act("SCHED_SET", "EV_BOARD", "OK"));
    }

    @Test
    public void D12_이사회_의결_결과가_있으면_날짜는_409_RESULT_SET_장소만_바꾸면_200() throws Exception {
        MvcResult c = mockMvc.perform(post("/board-materials").contentType(MediaType.APPLICATION_JSON)
                .content("{\"bid_case_id\":\"" + bid + "\",\"year\":" + LocalDate.now(ZoneId.of("Asia/Seoul")).getYear() + "}")
                .header("X-Emp-No", SALES).header("X-Screen-Id", "board_write").header("X-Button-Id", "create")).andReturn();
        assertEquals("준비: 이사회 자료 " + text(c), 201, c.getResponse().getStatus());
        long id = json(c).path("material_id").asLong();
        jdbc.update("UPDATE BOARD_MATERIAL SET RESULT_CD = 'PASSED' WHERE MATERIAL_ID = ?", id);
        saveOk("PT", SALES, fullBody(0));   // MyBatis 1차 캐시를 비운다(JDBC 로 바꾼 결과를 읽게)
        MvcResult r = putAs("BOARD", SALES, withDate(fullBody(0), today(16), 0, null), true);
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("RESULT_SET", json(r).path("detail").path("code").asText());
        assertEquals(0, planRows("BOARD"));
        MvcResult place = putAs("BOARD", SALES, body("10:00", "별관", "UNSET", "UNSET", "UNSET", null, null, 0), true);
        assertEquals(text(place), 200, place.getResponse().getStatus());
    }

    @Test
    public void D13_진행_전_상태는_409_STATE_CHANGED이고_plan은_그대로() throws Exception {
        planPt(today(10));
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CONFIRMED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult r = putAs("PT", SALES, withDate(fullBody(0), today(12), 1, null), true);
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("STATE_CHANGED", json(r).path("detail").path("code").asText());
        assertEquals(1, planRows("PT"));
    }

    @Test
    public void D14_날짜를_앞당기면_새_날짜_기준으로_미기입_쪽지가_간다() throws Exception {
        planPt(today(20));
        remind.sweep(today(0));
        assertEquals("20일 뒤는 쪽지 구간 밖", 0, count("SELECT COUNT(*) FROM BID_EVENT_REMIND WHERE BID_CASE_ID = ?", bid));
        MvcResult r = putAs("PT", SALES, withDate(body(null, null, "UNSET", "UNSET", "UNSET", null, null, 0), today(5), 1, null), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        remind.sweep(today(0));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_REMIND WHERE BID_CASE_ID = ? AND EVENT_CD = 'PT' AND STAGE_CD = 'D7'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND KIND = ?", SALES, "행사일정"));
    }

    @Test
    public void S1_이사회_날짜는_담당만_팀장_부장은_403이고_자료와_이력이_그대로() throws Exception {
        int logBefore = count("SELECT COUNT(*) FROM BOARD_MATERIAL_LOG");
        for (String e : new String[]{LEAD, HEAD}) {
            MvcResult r = putAs("BOARD", e, withDate(fullBody(0), today(15), 0, null), true);
            if (EventScheduleService.BOARD_DATE_ASSIGNEE_ONLY_RULE) {
                assertEquals(e + " " + text(r), 403, r.getResponse().getStatus());
                assertEquals("BOARD_DATE_ASSIGNEE_ONLY", json(r).path("detail").path("code").asText());
                assertTrue(text(r).contains("이사회 개최일은 담당 영업만 바꿀 수 있습니다."));
                assertEquals(0, planRows("BOARD"));
                assertEquals(logBefore, count("SELECT COUNT(*) FROM BOARD_MATERIAL_LOG"));
            } else {
                assertEquals(e + " " + text(r), 200, r.getResponse().getStatus());
                break;   // 상수를 풀면 팀장이 먼저 바꾸고 낡은 개정 때문에 다음 사람은 409 — 한 명만 본다
            }
        }
        // 나머지 4개 행사는 설계대로 팀장·부장도 가능 — 출연금심의위원회로 확인
        MvcResult biz = putAs("BIZ_COMMITTEE", HEAD, withDate(fullBody(0), today(11), 0, null), true);
        assertEquals(text(biz), 200, biz.getResponse().getStatus());
    }

    @Test
    public void S6_PT_협약식_첫_날짜는_409_FIRST_DATE_ELSEWHERE() throws Exception {
        for (String ev : new String[]{"PT", "CEREMONY"}) {
            MvcResult r = putAs(ev, SALES, withDate(fullBody(0), today(10), 0, null), true);
            if (EventScheduleService.FIRST_DATE_ELSEWHERE_RULE) {
                assertEquals(ev + " " + text(r), 409, r.getResponse().getStatus());
                assertEquals("FIRST_DATE_ELSEWHERE", json(r).path("detail").path("code").asText());
                assertTrue(text(r).contains("날짜는 기관 상세에서 먼저 정해 주세요."));
                assertEquals(0, planRows(ev));
            } else {
                assertEquals(ev + " " + text(r), 200, r.getResponse().getStatus());
            }
        }
    }

    @Test
    public void 위원회는_미정을_고를_수_있고_날짜가_비워진다() throws Exception {
        MvcResult r = putAs("FIN_COMMITTEE", SALES, withDate(fullBody(0), null, 0, Boolean.TRUE), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("date_saved").asBoolean());
        assertTrue(json(r).path("event").path("tbd").asBoolean());
        assertTrue(json(r).path("event").path("plan_date").isNull());
        assertEquals(1, planRows("FIN_COMMITTEE"));
    }

    @Test
    public void 숨긴_옛_행사_RATE_PRE는_저장_404이고_기록이_있어도_어디에도_안_나온다() throws Exception {
        MvcResult save = putAs("RATE_PRE", SALES, withDate(fullBody(0), today(5), 0, null), true);
        assertEquals(text(save), 404, save.getResponse().getStatus());
        assertEquals(0, planRows("RATE_PRE"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));

        // 옛 기록(단계 목표일)이 남아 있는 건 — D-5, 시각·장소 없음
        MvcResult plan = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/RATE_PRE").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + today(5) + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals("준비: 옛 목표일 저장 " + text(plan), 200, plan.getResponse().getStatus());
        assertNull(rowOf(json(getAs("/event-schedules", SALES, "event_sched", "tab_open")), bid, "RATE_PRE"));
        assertNull(rowOf(json(getAs("/exec-home/events", CEO, "exec_events", "events_open")), bid, "RATE_PRE"));
        JsonNode row = rowOf(json(getAs("/exec-home/cases", CEO, "exec_home", "tab_open")), bid, null);
        assertNotNull(row);
        assertTrue(row.path("next_event").isNull());
        MvcResult cal = getAs("/me/calendar?month=" + today(5).substring(0, 7), SALES, "hdr_calendar", "cal_open");
        assertEquals(text(cal), 200, cal.getResponse().getStatus());
        assertFalse(text(cal), text(cal).contains("RATE_PRE"));
        remind.sweep(today(0));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_REMIND WHERE BID_CASE_ID = ?", bid));
        assertEquals("DB 기록은 남는다", 1, planRows("RATE_PRE"));
    }

    // ── qa 보완(12-07): 닫힌 건·결과 있는 이사회·자료 사본 동기화·같은 날짜·can_edit_date·감사 범위 ──────────

    private long createMaterial() throws Exception {
        MvcResult c = mockMvc.perform(post("/board-materials").contentType(MediaType.APPLICATION_JSON)
                .content("{\"bid_case_id\":\"" + bid + "\",\"year\":" + LocalDate.now(ZoneId.of("Asia/Seoul")).getYear() + "}")
                .header("X-Emp-No", SALES).header("X-Screen-Id", "board_write").header("X-Button-Id", "create")).andReturn();
        assertEquals("준비: 이사회 자료 " + text(c), 201, c.getResponse().getStatus());
        return json(c).path("material_id").asLong();
    }

    private String copyDate(long id) {
        Object d = jdbc.queryForMap("SELECT MEETING_DATE FROM BOARD_MATERIAL WHERE MATERIAL_ID=?", id).get("MEETING_DATE");
        return d == null ? null : String.valueOf(d).substring(0, 10);
    }

    private int meetingLogs(long id) {
        return count("SELECT COUNT(*) FROM BOARD_MATERIAL_LOG WHERE MATERIAL_ID=? AND EVENT_CD='MEETING'", id);
    }

    @Test
    public void Q1_끝난_건은_날짜_변경도_409_CASE_CLOSED() throws Exception {
        planPt(today(10));
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RESULT', 1, 'LOST', NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, today(0), SALES, "2026-12-07T00:00:00+09:00");
        flushCache();
        MvcResult r = putAs("PT", SALES, withDate(fullBody(0), today(12), 1, null), true);
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("CASE_CLOSED", json(r).path("detail").path("code").asText());
        assertEquals(1, planRows("PT"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void Q2_취소된_건은_409_STATE_CHANGED() throws Exception {
        planPt(today(10));
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CANCELLED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult r = putAs("PT", SALES, withDate(fullBody(0), today(12), 1, null), true);
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("STATE_CHANGED", json(r).path("detail").path("code").asText());
        assertEquals(1, planRows("PT"));
    }

    @Test
    public void Q3_결과_있는_이사회도_같은_날짜면_장소만_저장되고_date_saved_false() throws Exception {
        assertEquals(200, putAs("BOARD", SALES, withDate(fullBody(0), today(16), 0, null), true).getResponse().getStatus());
        long id = createMaterial();
        jdbc.update("UPDATE BOARD_MATERIAL SET RESULT_CD = 'PASSED' WHERE MATERIAL_ID = ?", id);
        saveOk("PT", SALES, fullBody(0));   // MyBatis 1차 캐시를 비운다
        MvcResult r = putAs("BOARD", SALES, withDate(body("10:00", "별관", "UNSET", "UNSET", "UNSET", null, null, 1), today(16), 1, null), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("saved").asBoolean());
        assertFalse(json(r).path("date_saved").asBoolean());
        assertEquals("별관", json(r).path("event").path("place").asText());
        assertEquals(1, planRows("BOARD"));
    }

    @Test
    public void Q4_이사회_자료가_있으면_담당의_날짜_변경이_사본과_MEETING_이력에_따라간다() throws Exception {
        assertEquals(200, putAs("BOARD", SALES, withDate(fullBody(0), today(15), 0, null), true).getResponse().getStatus());
        long id = createMaterial();
        assertEquals(today(15), copyDate(id));
        int before = meetingLogs(id);
        MvcResult r = putAs("BOARD", SALES, withDate(fullBody(1), today(17), 1, null), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("date_saved").asBoolean());
        assertEquals(today(17), copyDate(id));
        assertEquals(before + 1, meetingLogs(id));
    }

    @Test
    public void Q5_이사회_자료가_있어도_팀장은_403이고_사본과_이력이_그대로() throws Exception {
        assertEquals(200, putAs("BOARD", SALES, withDate(fullBody(0), today(15), 0, null), true).getResponse().getStatus());
        long id = createMaterial();
        int before = meetingLogs(id);
        int allBefore = count("SELECT COUNT(*) FROM BOARD_MATERIAL_LOG");
        MvcResult r = putAs("BOARD", LEAD, withDate(fullBody(1), today(17), 1, null), true);
        if (EventScheduleService.BOARD_DATE_ASSIGNEE_ONLY_RULE) {
            assertEquals(text(r), 403, r.getResponse().getStatus());
            assertEquals(today(15), copyDate(id));
            assertEquals(before, meetingLogs(id));
            assertEquals(allBefore, count("SELECT COUNT(*) FROM BOARD_MATERIAL_LOG"));
            assertEquals(1, planRows("BOARD"));
        } else {
            assertEquals(text(r), 200, r.getResponse().getStatus());
        }
    }

    @Test
    public void Q6_같은_날짜에_다른_칸만_바꾸면_plan_개정은_그대로_EVSCHED_SET만_남는다() throws Exception {
        planPt(today(10));
        saveOk("PT", SALES, fullBody(0));
        int setBefore = act("SCHED_SET", "EV_PT", "OK");
        int evBefore = act("EVSCHED_SET", "EVS_PT", "OK");
        MvcResult r = putAs("PT", SALES, withDate(body("14:00", "다른 장소", "ATTEND", "UNSET", "ATTEND", new String[]{"D_INST_SALES", "D_INST_IT"}, MEMO, 1), today(10), 1, null), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("saved").asBoolean());
        assertFalse(json(r).path("date_saved").asBoolean());
        assertEquals(1, planRows("PT"));
        assertEquals(setBefore, act("SCHED_SET", "EV_PT", "OK"));
        assertEquals(evBefore + 1, act("EVSCHED_SET", "EVS_PT", "OK"));
    }

    @Test
    public void Q7_같은_날짜에_같은_칸이면_saved_false() throws Exception {
        planPt(today(10));
        saveOk("PT", SALES, fullBody(0));
        MvcResult r = putAs("PT", SALES, withDate(fullBody(1), today(10), 1, null), true);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertFalse(json(r).path("saved").asBoolean());
        assertFalse(json(r).path("date_saved").asBoolean());
        assertEquals(1, planRows("PT"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void Q8_모르는_행사에_plan_base_rev를_보내도_404이고_SCHED_SET_감사는_없다() throws Exception {
        MvcResult r = putAs("PROFIT", SALES, withDate(fullBody(0), today(12), 0, null), true);
        assertEquals(text(r), 404, r.getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'SCHED_SET' AND BID_CASE_ID = ?", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void Q9_목록의_can_edit_date는_이사회만_담당으로_좁혀진다() throws Exception {
        planPt(today(10));
        assertEquals(200, putAs("BOARD", SALES, withDate(fullBody(0), today(10), 0, null), true).getResponse().getStatus());
        assertEquals(200, putAs("FIN_COMMITTEE", SALES, withDate(fullBody(0), today(9), 0, null), true).getResponse().getStatus());
        JsonNode sales = json(getAs("/event-schedules", SALES, "event_sched", "tab_open"));
        assertTrue(rowOf(sales, bid, "BOARD").path("can_edit_date").asBoolean());
        assertTrue(rowOf(sales, bid, "PT").path("can_edit_date").asBoolean());
        JsonNode lead = json(getAs("/event-schedules", LEAD, "event_sched", "tab_open"));
        JsonNode board = rowOf(lead, bid, "BOARD");
        assertNotNull(board);
        assertTrue(board.path("can_edit").asBoolean());
        assertEquals(!EventScheduleService.BOARD_DATE_ASSIGNEE_ONLY_RULE, board.path("can_edit_date").asBoolean());
        assertTrue(rowOf(lead, bid, "PT").path("can_edit_date").asBoolean());
        assertTrue(rowOf(lead, bid, "FIN_COMMITTEE").path("can_edit_date").asBoolean());
        JsonNode ceo = rowOf(json(getAs("/event-schedules", CEO, "event_sched", "tab_open")), bid, "BOARD");
        assertNotNull(ceo);
        assertFalse(ceo.path("can_edit_date").asBoolean());
    }
}
