package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kbstar.kgi.ggreport.web.AppTest;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 사용자 12-08 — 대표·본부장 '내 참석' 한 칸 저장(PUT .../my-attend)과 '행사별 일정' 통합 목록(GET /event-schedules).
 * 등장인물·준비는 EventScheduleApiTest 와 같다(L01 가상 시드). ⚠️ X-Emp-No 는 자기신고 — 업무 규칙 고정 시험이다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class EventAttendApiTest {

    private static final String CEO = "1290574";
    private static final String EXEC_HEAD = "1473958";
    private static final String HEAD = "2674805";
    private static final String HEAD_OTHER = "3806152";
    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String IT_HEAD = "6731049";
    private static final String INST = "nowon";
    private static final String MEMO = "가상 메모";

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
        flushCache();
        MvcResult p = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + today(10) + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals("준비: PT 계획일", 200, p.getResponse().getStatus());
    }

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)); }
    private String text(MvcResult r) throws Exception { return r.getResponse().getContentAsString(StandardCharsets.UTF_8); }
    private int count(String sql, Object... a) { return jdbc.queryForObject(sql, Integer.class, a).intValue(); }
    private static String today(int plus) { return LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(plus).toString(); }
    private String col(String c, int rev) {
        return jdbc.queryForObject("SELECT " + c + " FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND EVENT_CD = 'PT' AND REV_NO = ?", String.class, bid, rev);
    }
    private int revs() { return count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid); }

    private String full(int base) {
        ObjectNode n = om.createObjectNode();
        n.put("start_time", "14:00");
        n.put("place", "본점 대회의실");
        n.put("attend_ceo", "UNSET");
        n.put("attend_exec_head", "ABSENT");
        n.put("attend_dept_head", "ATTEND");
        n.putArray("attend_dept_cds").add("D_INST_SALES");
        n.put("memo", MEMO);
        n.put("base_rev", base);
        return n.toString();
    }

    private MvcResult putFull(String emp, String body) throws Exception {
        return mockMvc.perform(put("/bidcases/" + bid + "/events/PT").contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8")
                .content(body.getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", emp)
                .header("X-Screen-Id", "event_sched").header("X-Button-Id", "edit_save")).andReturn();
    }

    private String attendBody(String attend, Integer base) {
        ObjectNode n = om.createObjectNode();
        if (attend != null) { n.put("attend", attend); }
        if (base != null) { n.put("base_rev", base.intValue()); }
        return n.toString();
    }

    private MvcResult attendAs(String ev, String emp, String body, String button) throws Exception {
        MockHttpServletRequestBuilder b = put("/bidcases/" + bid + "/events/" + ev + "/my-attend").contentType(MediaType.APPLICATION_JSON)
                .characterEncoding("UTF-8").content(body.getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", emp);
        if (button != null) { b.header("X-Screen-Id", "event_sched").header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private JsonNode listRow(String emp) throws Exception {
        MvcResult r = mockMvc.perform(get("/event-schedules").header("X-Emp-No", emp)
                .header("X-Screen-Id", "event_sched").header("X-Button-Id", "tab_open")).andReturn();
        assertEquals(text(r), 200, r.getResponse().getStatus());
        for (JsonNode n : json(r).path("rows")) {
            if (bid.equals(n.path("bid_case_id").asText()) && "PT".equals(n.path("event_cd").asText())) { return n; }
        }
        return null;
    }

    @Test
    public void A1_대표는_자기_칸만_바꾸고_다른_칸은_그대로() throws Exception {
        assertEquals(200, putFull(SALES, full(0)).getResponse().getStatus());
        MvcResult r = attendAs("PT", CEO, attendBody("ATTEND", 1), "attend_save");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertEquals("CEO", b.path("attend_field").asText());
        assertEquals(2, b.path("base_rev").asInt());
        assertFalse("응답에 메모가 없다", text(r).contains(MEMO));
        for (String c : new String[]{"START_TIME", "PLACE", "ATTEND_EXEC_CD", "ATTEND_DEPT_CD", "ATTEND_DEPT_CDS", "MEMO"}) {
            assertEquals(c + " 가 바뀌었다", col(c, 1), col(c, 2));
        }
        assertEquals("ATTEND", col("ATTEND_CEO_CD", 2));
        assertEquals("ATTEND_CEO", col("CHANGED_CD", 2));
        assertEquals(CEO, col("ACTOR_EMP_NO", 2));
        assertEquals("attend_save", col("BUTTON_ID", 2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID = ? AND STEP_CD = 'PT'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_ATTEND' AND OUTCOME = 'OK' AND TASK_CD = 'EVS_PT'"
                + " AND BUTTON_ID = 'attend_save' AND UI_VALID = 1 AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, CEO));
    }

    @Test
    public void A2_본부장은_본부장_칸만_본문의_다른_키는_무시() throws Exception {
        assertEquals(200, putFull(SALES, full(0)).getResponse().getStatus());
        ObjectNode n = (ObjectNode) om.readTree(attendBody("ATTEND", 1));
        n.put("attend_ceo", "ABSENT");
        n.put("place", "바꾸면 안 되는 장소");
        n.put("memo", "바꾸면 안 되는 메모");
        n.put("start_time", "09:00");
        MvcResult r = attendAs("PT", EXEC_HEAD, n.toString(), "attend_save");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("EXEC_HEAD", json(r).path("attend_field").asText());
        assertEquals("ATTEND", col("ATTEND_EXEC_CD", 2));
        assertEquals("UNSET", col("ATTEND_CEO_CD", 2));
        assertEquals("본점 대회의실", col("PLACE", 2));
        assertEquals("14:00", col("START_TIME", 2));
        assertEquals(MEMO, col("MEMO", 2));
        assertEquals("ATTEND_EXEC", col("CHANGED_CD", 2));
    }

    @Test
    public void A3_개정이_없던_행사도_내_칸만_채운_첫_개정() throws Exception {
        MvcResult r = attendAs("PT", CEO, attendBody("ABSENT", 0), "attend_save");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("ABSENT", col("ATTEND_CEO_CD", 1));
        assertEquals("UNSET", col("ATTEND_EXEC_CD", 1));
        assertEquals("UNSET", col("ATTEND_DEPT_CD", 1));
        assertEquals(null, col("PLACE", 1));
        assertEquals(null, col("MEMO", 1));
    }

    @Test
    public void A4_같은_값이면_saved_false_개정_없음() throws Exception {
        assertEquals(200, attendAs("PT", CEO, attendBody("ATTEND", 0), "attend_save").getResponse().getStatus());
        MvcResult unset = attendAs("PT", CEO, attendBody("UNSET", 1), "attend_save");
        assertEquals(400, unset.getResponse().getStatus());
        assertEquals("BAD_ATTEND", json(unset).path("detail").path("code").asText());
        assertEquals("ATTEND", col("ATTEND_CEO_CD", 1));
        MvcResult r = attendAs("PT", CEO, attendBody("ATTEND", 1), "attend_save");
        assertEquals(200, r.getResponse().getStatus());
        assertFalse(json(r).path("saved").asBoolean());
        assertEquals(1, revs());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_ATTEND_SAME' AND BID_CASE_ID = ?", bid));
    }

    @Test
    public void 관심_건은_본인_참석을_저장할_수_없다() throws Exception {
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH', ORIGIN_EMP_NO = ? WHERE BID_CASE_ID = ?", SALES, bid);
        flushCache();
        assertEquals(403, attendAs("PT", CEO, attendBody("ATTEND", 0), "attend_save").getResponse().getStatus());
        assertEquals(0, revs());
    }

    @Test
    public void PT_비대상은_두_저장_경로에서_차단되고_목록에서_숨긴다() throws Exception {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'PT', 1, 'NA', NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, today(0), SALES, "2026-12-07T00:00:00+09:00");
        flushCache();
        MvcResult own = attendAs("PT", CEO, attendBody("ATTEND", 0), "attend_save");
        MvcResult full = putFull(SALES, full(0));
        for (MvcResult result : new MvcResult[]{own, full}) {
            assertEquals(409, result.getResponse().getStatus());
            assertEquals("STAGE_NON_TARGET", json(result).path("detail").path("code").asText());
        }
        assertNull(listRow(CEO));
        assertEquals(0, revs());
    }

    @Test
    public void A5_낡은_base_rev는_409_대표_저장_뒤_영업의_옛_통째_저장도_409() throws Exception {
        assertEquals(200, putFull(SALES, full(0)).getResponse().getStatus());
        MvcResult stale = attendAs("PT", CEO, attendBody("ATTEND", 0), "attend_save");
        assertEquals(409, stale.getResponse().getStatus());
        assertEquals("STALE_EVENT", json(stale).path("detail").path("code").asText());
        assertEquals(200, attendAs("PT", CEO, attendBody("ATTEND", 1), "attend_save").getResponse().getStatus());
        MvcResult sales = putFull(SALES, full(1));   // 대표 저장 전 개정을 본 화면
        assertEquals(text(sales), 409, sales.getResponse().getStatus());
        assertEquals("ATTEND", jdbc.queryForObject("SELECT ATTEND_CEO_CD FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND REV_NO = 2", String.class, bid));
        assertEquals(2, revs());
    }

    @Test
    public void A6_영업_팀장은_403이고_DENIED_감사_12_13_부장과_IT부장은_범위_밖이어도_저장() throws Exception {
        for (String e : new String[]{SALES, LEAD}) {
            MvcResult r = attendAs("PT", e, attendBody("ATTEND", 0), "attend_save");
            assertEquals(e + " " + text(r), 403, r.getResponse().getStatus());
        }
        assertEquals(0, revs());
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_ATTEND' AND OUTCOME = 'DENIED' AND BID_CASE_ID = ?", bid) >= 2);
        // 12-13 — 다른 부서 부장·기관IT 부장은 보이는 모든 행사에서 내 부서를 넣는다
        assertEquals(200, attendAs("PT", HEAD_OTHER, attendBody("ATTEND", null), "attend_save").getResponse().getStatus());
        assertEquals(200, attendAs("PT", IT_HEAD, attendBody("ATTEND", null), "attend_save").getResponse().getStatus());
        assertEquals("D_INST_BIZ,D_INST_IT", col("ATTEND_DEPT_CDS", 2));
    }

    @Test
    public void A7_잘못된_값_base_rev_없음_화면_버튼_틀림은_400() throws Exception {
        MvcResult bad = attendAs("PT", CEO, attendBody("YES", 0), "attend_save");
        assertEquals(400, bad.getResponse().getStatus());
        assertEquals("BAD_ATTEND", json(bad).path("detail").path("code").asText());
        assertFalse(text(bad).contains("YES"));
        assertEquals("BAD_ATTEND", json(attendAs("PT", CEO, attendBody(null, 0), "attend_save")).path("detail").path("code").asText());
        assertEquals("BAD_VALUE", json(attendAs("PT", CEO, attendBody("ATTEND", null), "attend_save")).path("detail").path("code").asText());
        assertEquals("UI_ID_REQUIRED", json(attendAs("PT", CEO, attendBody("ATTEND", 0), null)).path("detail").path("code").asText());
        assertEquals("UI_ID_REQUIRED", json(attendAs("PT", CEO, attendBody("ATTEND", 0), "edit_save")).path("detail").path("code").asText());
        assertEquals(404, attendAs("NOPE", CEO, attendBody("ATTEND", 0), "attend_save").getResponse().getStatus());
        assertEquals(0, revs());
    }

    @Test
    public void A8_끝난_건도_내_참석은_저장_취소_건은_409_STATE_CHANGED() throws Exception {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RESULT', 1, 'LOST', NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, today(0), SALES, "2026-12-07T00:00:00+09:00");
        flushCache();
        MvcResult closed = attendAs("PT", CEO, attendBody("ATTEND", 0), "attend_save");
        assertEquals(text(closed), 200, closed.getResponse().getStatus());
        assertEquals("ATTEND", col("ATTEND_CEO_CD", 1));
        JsonNode row = listRow(CEO);
        assertNotNull(row);
        assertTrue(row.path("can_edit_my_attend").asBoolean());
        assertFalse(row.path("can_edit").asBoolean());
        assertFalse("영업은 끝난 건을 고칠 수 없다", listRow(SALES).path("can_edit").asBoolean());
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CANCELLED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult cancelled = attendAs("PT", EXEC_HEAD, attendBody("ATTEND", 0), "attend_save");
        assertEquals(409, cancelled.getResponse().getStatus());
        assertEquals("STATE_CHANGED", json(cancelled).path("detail").path("code").asText());
        assertEquals(1, revs());
    }

    @Test
    public void A9_본부장은_범위_밖_건에서도_본부장_칸을_저장_12_13() throws Exception {
        jdbc.update("UPDATE BID_CASE_DEPT SET DEPT_CD = 'D_INST_BIZ' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        MvcResult r = attendAs("PT", EXEC_HEAD, attendBody("ATTEND", 0), "attend_save");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue("범위 밖 줄은 개정 번호를 싣지 않는다", json(r).path("base_rev").isNull());
        assertEquals("ATTEND", col("ATTEND_EXEC_CD", 1));
        assertEquals("ATTEND_EXEC", col("CHANGED_CD", 1));
        // 범위 밖 줄은 base_rev 없이도 저장 — 다른 칸은 최신 개정 그대로
        assertEquals(200, attendAs("PT", EXEC_HEAD, attendBody("ABSENT", null), "attend_save").getResponse().getStatus());
        assertEquals("ABSENT", col("ATTEND_EXEC_CD", 2));
        assertEquals(200, attendAs("PT", CEO, attendBody("ATTEND", 2), "attend_save").getResponse().getStatus());
        assertEquals("ABSENT", col("ATTEND_EXEC_CD", 3));
        assertEquals("ATTEND", col("ATTEND_CEO_CD", 3));
        // 범위 안 건은 지금처럼 base_rev 가 필요하다(낡은 값은 409, 없으면 400)
        jdbc.update("UPDATE BID_CASE_DEPT SET DEPT_CD = 'D_INST_SALES' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertEquals(409, attendAs("PT", EXEC_HEAD, attendBody("ATTEND", 0), "attend_save").getResponse().getStatus());
        assertEquals("BAD_VALUE", json(attendAs("PT", EXEC_HEAD, attendBody("ATTEND", null), "attend_save")).path("detail").path("code").asText());
    }

    @Test
    public void A10_대기_PENDING은_저장되고_부장의_내_참석도_대기() throws Exception {
        ObjectNode n = (ObjectNode) om.readTree(full(0));
        n.put("attend_dept_head", "PENDING");
        n.putArray("attend_dept_cds");
        assertEquals(200, putFull(SALES, n.toString()).getResponse().getStatus());
        MvcResult r = attendAs("PT", CEO, attendBody("PENDING", 1), "attend_save");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("PENDING", col("ATTEND_CEO_CD", 2));
        assertEquals("PENDING", col("ATTEND_DEPT_CD", 2));
        assertEquals("PENDING", listRow(CEO).path("my_attend").asText());
        assertEquals("PENDING", listRow(HEAD).path("my_attend").asText());
    }

    @Test
    public void L1_통합_목록의_줄별_본인_칸_표시() throws Exception {
        assertEquals(200, putFull(SALES, full(0)).getResponse().getStatus());
        JsonNode ceo = listRow(CEO);
        assertNotNull(ceo);
        assertEquals("CEO", ceo.path("attend_field").asText());
        assertTrue(ceo.path("can_edit_my_attend").asBoolean());
        assertFalse(ceo.path("can_edit").asBoolean());
        assertEquals("UNSET", ceo.path("my_attend").asText());
        assertTrue(ceo.path("memo").isNull());
        assertEquals(today(0), ceo.path("modified_on").asText());
        JsonNode exec = listRow(EXEC_HEAD);
        assertEquals("EXEC_HEAD", exec.path("attend_field").asText());
        assertEquals("ABSENT", exec.path("my_attend").asText());
        JsonNode sales = listRow(SALES);
        assertTrue(sales.path("attend_field").isNull());
        assertFalse(sales.path("can_edit_my_attend").asBoolean());
        assertTrue(sales.path("can_edit").asBoolean());
        JsonNode head = listRow(HEAD);
        assertEquals("ATTEND", head.path("my_attend").asText());
        assertEquals("기관영업부", head.path("attend_dept_names").get(0).asText());
    }

    @Test
    public void L2_다른_부서_부장은_통합_목록에서도_자기_부서_참석_줄만_칸_제한으로() throws Exception {
        ObjectNode n = (ObjectNode) om.readTree(full(0));
        n.putArray("attend_dept_cds").add("D_INST_BIZ");
        assertEquals(200, putFull(SALES, n.toString()).getResponse().getStatus());
        JsonNode r = listRow(HEAD_OTHER);
        assertNotNull("내 부서가 참석인 행사는 범위 밖이어도 보인다", r);
        assertFalse(r.path("in_scope").asBoolean());
        assertTrue(r.path("institution_id").isNull());
        assertEquals(0, r.path("assignee_names").size());
        assertTrue(r.path("remind").isNull());
        assertTrue(r.path("memo").isNull());
        assertTrue(r.path("base_rev").isNull());
        assertTrue(r.path("plan_base_rev").isNull());
        assertTrue(r.path("attend_dept_cds").isArray());
        assertEquals(0, r.path("attend_dept_cds").size());
        assertFalse(r.path("can_edit").asBoolean());
        assertTrue("내 부서가 참석인 범위 밖 줄은 빼기 가능", r.path("can_edit_my_attend").asBoolean());
        assertEquals("DEPT_HEAD", r.path("attend_field").asText());
        assertEquals("ATTEND", r.path("my_attend").asText());
    }

    // ── 12-12 영업부장 '내 부서' 참석 ─────────────────────────────────

    private String withDepts(String... cds) throws Exception {
        ObjectNode n = (ObjectNode) om.readTree(full(0));
        ArrayNode a = n.putArray("attend_dept_cds");
        for (String c : cds) { a.add(c); }
        return n.toString();
    }

    @Test
    public void D1_부장은_범위_안_건에서_내_부서만_넣고_다른_칸은_그대로() throws Exception {
        assertEquals(200, putFull(SALES, withDepts("D_INST_BIZ")).getResponse().getStatus());
        MvcResult r = attendAs("PT", HEAD, attendBody("ATTEND", 1), "attend_save");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("DEPT_HEAD", json(r).path("attend_field").asText());
        assertEquals(2, json(r).path("base_rev").asInt());
        assertEquals("D_INST_BIZ,D_INST_SALES", col("ATTEND_DEPT_CDS", 2));
        assertEquals("ATTEND", col("ATTEND_DEPT_CD", 2));
        assertEquals("ATTEND_DEPT", col("CHANGED_CD", 2));
        for (String c : new String[]{"START_TIME", "PLACE", "ATTEND_CEO_CD", "ATTEND_EXEC_CD", "MEMO"}) { assertEquals(c, col(c, 1), col(c, 2)); }
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_ATTEND' AND OUTCOME = 'OK' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, HEAD));
        JsonNode row = listRow(HEAD);
        assertTrue(row.path("can_edit_my_attend").asBoolean());
        assertEquals("ATTEND", row.path("my_attend").asText());
    }

    @Test
    public void D2_부장_둘은_낡은_base_rev여도_최신_개정에_병합되고_영업_옛_화면은_409() throws Exception {
        assertEquals(200, putFull(SALES, withDepts("D_INST_BIZ")).getResponse().getStatus());
        assertEquals(200, attendAs("PT", HEAD, attendBody("ATTEND", 0), "attend_save").getResponse().getStatus());       // 낡은 0
        MvcResult other = attendAs("PT", HEAD_OTHER, attendBody("ABSENT", 0), "attend_save");                              // 범위 밖·빼기
        assertEquals(text(other), 200, other.getResponse().getStatus());
        assertTrue("범위 밖이면 개정 번호를 싣지 않는다", json(other).path("base_rev").isNull());
        assertEquals("D_INST_SALES", col("ATTEND_DEPT_CDS", 3));
        assertEquals("ATTEND", col("ATTEND_DEPT_CD", 3));
        assertEquals(409, putFull(SALES, full(1)).getResponse().getStatus());
        assertEquals(3, revs());
    }

    @Test
    public void D3_마지막_부서가_빠지면_부장_칸은_불참_내_부서가_없는_불참은_쓰기_없음() throws Exception {
        assertEquals(200, putFull(SALES, full(0)).getResponse().getStatus());   // D_INST_SALES 만
        assertEquals(200, attendAs("PT", HEAD, attendBody("ABSENT", 1), "attend_save").getResponse().getStatus());
        assertEquals("ABSENT", col("ATTEND_DEPT_CD", 2));
        assertNull(col("ATTEND_DEPT_CDS", 2));
        MvcResult r = attendAs("PT", HEAD, attendBody("ABSENT", null), "attend_save");   // base_rev 없어도 부장은 허용 · 이미 빠짐(S1)
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertFalse(json(r).path("saved").asBoolean());
        assertEquals(2, revs());
    }

    @Test
    public void D4_부장_대기_미선택은_400_모르는_행사는_범위_밖이면_403_12_13_범위_밖_부장도_넣는다() throws Exception {
        assertEquals("BAD_ATTEND", json(attendAs("PT", HEAD, attendBody("PENDING", 0), "attend_save")).path("detail").path("code").asText());
        assertEquals("BAD_ATTEND", json(attendAs("PT", HEAD, attendBody("UNSET", 0), "attend_save")).path("detail").path("code").asText());
        assertEquals("BAD_VALUE", json(attendAs("PT", HEAD, attendBody("ATTEND", -1), "attend_save")).path("detail").path("code").asText());
        assertEquals(403, attendAs("NOPE", HEAD_OTHER, attendBody("ATTEND", 0), "attend_save").getResponse().getStatus());
        assertEquals(404, attendAs("NOPE", HEAD, attendBody("ATTEND", 0), "attend_save").getResponse().getStatus());
        assertEquals(0, revs());
        // 12-13 — 다른 부서 건·목록에 없어도 부장은 내 부서를 넣는다
        assertEquals(200, attendAs("PT", HEAD_OTHER, attendBody("ATTEND", 0), "attend_save").getResponse().getStatus());
        assertEquals("D_INST_BIZ", col("ATTEND_DEPT_CDS", 1));
        assertEquals(1, revs());
    }

    @Test
    public void D5_범위_밖_부장은_빠진_뒤에도_목록에_남고_다시_넣을_수_있다_12_13() throws Exception {
        assertEquals(200, putFull(SALES, withDepts("D_INST_BIZ")).getResponse().getStatus());
        assertEquals(200, attendAs("PT", HEAD_OTHER, attendBody("ABSENT", null), "attend_save").getResponse().getStatus());
        JsonNode row = listRow(HEAD_OTHER);
        assertNotNull("공유 목록이라 빠진 뒤에도 남는다", row);
        assertFalse(row.path("in_scope").asBoolean());
        assertTrue(row.path("can_edit_my_attend").asBoolean());
        assertEquals("ABSENT", row.path("my_attend").asText());
        assertEquals(200, attendAs("PT", HEAD_OTHER, attendBody("ATTEND", null), "attend_save").getResponse().getStatus());
        assertEquals("D_INST_BIZ", col("ATTEND_DEPT_CDS", 3));
        assertEquals(3, revs());
    }

    @Test
    public void D6_부장도_끝난_건은_저장_취소_건은_409() throws Exception {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RESULT', 1, 'LOST', NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, today(0), SALES, "2026-12-07T00:00:00+09:00");
        flushCache();
        assertEquals(200, attendAs("PT", HEAD, attendBody("ATTEND", 0), "attend_save").getResponse().getStatus());
        assertTrue(listRow(HEAD).path("can_edit_my_attend").asBoolean());
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CANCELLED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertEquals("STATE_CHANGED", json(attendAs("PT", HEAD, attendBody("ABSENT", 1), "attend_save")).path("detail").path("code").asText());
    }

    @Test
    public void D7_부장_칸이_대기이면_불참은_쓰기_없음_saved_false_개정_그대로() throws Exception {
        ObjectNode n = (ObjectNode) om.readTree(full(0));
        n.put("attend_dept_head", "PENDING");
        n.putArray("attend_dept_cds");
        assertEquals(200, putFull(SALES, n.toString()).getResponse().getStatus());
        MvcResult r = attendAs("PT", HEAD, attendBody("ABSENT", 1), "attend_save");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertFalse(json(r).path("saved").asBoolean());
        assertEquals("PENDING", col("ATTEND_DEPT_CD", 1));
        assertEquals(1, revs());
    }

    @Test
    public void D8_본문에_부서_코드를_끼워도_내_부서만_바뀐다() throws Exception {
        assertEquals(200, putFull(SALES, withDepts("D_INST_BIZ")).getResponse().getStatus());
        ObjectNode body = (ObjectNode) om.readTree(attendBody("ATTEND", 1));
        body.putArray("attend_dept_cds").add("D_INST_X");
        body.put("my_dept", "D_INST_X");
        MvcResult r = attendAs("PT", HEAD, body.toString(), "attend_save");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("D_INST_BIZ,D_INST_SALES", col("ATTEND_DEPT_CDS", 2));
        assertEquals(2, revs());
    }

    @Test
    public void D9_범위_밖_부장은_다른_행사도_저장_대상_아님이면_409_STAGE_NON_TARGET_12_13() throws Exception {
        assertEquals(200, putFull(SALES, withDepts("D_INST_BIZ")).getResponse().getStatus());   // PT 에만 BIZ
        MvcResult r = attendAs("CEREMONY", HEAD_OTHER, attendBody("ATTEND", null), "attend_save");
        int st = r.getResponse().getStatus();
        assertTrue(text(r), st == 200 || st == 409);   // 403 이 아니다 — 공유 목록이라 범위 때문에 막지 않는다
        if (st == 409) {
            assertEquals("STAGE_NON_TARGET", json(r).path("detail").path("code").asText());
            assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND EVENT_CD = 'CEREMONY'", bid));
        } else {
            assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND EVENT_CD = 'CEREMONY'", bid));
        }
    }

    @Test
    public void D10_잠긴_부장은_403이고_DENIED_감사() throws Exception {
        jdbc.update("UPDATE USERS SET STATUS='LOCKED' WHERE EMP_NO=?", HEAD);
        flushCache();
        MvcResult r = attendAs("PT", HEAD, attendBody("ATTEND", 0), "attend_save");
        assertEquals(text(r), 403, r.getResponse().getStatus());
        assertEquals(0, revs());
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_ATTEND' AND OUTCOME = 'DENIED' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, HEAD) >= 1);
    }
}
