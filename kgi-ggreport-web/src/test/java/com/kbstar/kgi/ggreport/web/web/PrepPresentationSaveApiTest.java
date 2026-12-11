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
 * 12-11 기관 상세 4단계 제안발표(PT) 일시·장소 저장 — PUT /bidcases/{id}/prep/presentation (화면 prep_detail · 버튼 pt_save).
 * 준비·등장인물은 EventScheduleApiTest 와 같다(L01 가상 시드, 조직 켬, 건 A 진행 중, 김영업 담당).
 * 고정하는 것: ① 첫 날짜 허용(행사별 일정은 409 FIRST_DATE_ELSEWHERE 그대로) ② 참석·메모 보존 ③ 응답 event 에 메모·참석 키 없음
 * ④ 권한(담당·그 팀 팀장·그 부서 부장만) ⑤ 화면·버튼 ⑥ 값·개정 검사 ⑦ 상세의 can_edit_presentation·base_rev.
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepPresentationSaveApiTest {

    private static final String CEO = "1290574";
    private static final String EXEC_HEAD = "1473958";
    private static final String HEAD = "2674805";
    private static final String HEAD_OTHER = "3806152";
    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String OTHER_LEAD = "4159283";
    private static final String DESIGNER = "7130526";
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

    /** 본문 — 시각·장소는 항상 둘 다(프런트 계약). planBase 가 null 이면 날짜를 건드리지 않는다. */
    private String body(int base, String time, String place, Integer planBase, String date) {
        ObjectNode n = om.createObjectNode();
        n.put("base_rev", base);
        n.put("start_time", time);
        n.put("place", place);
        if (planBase != null) {
            n.put("plan_base_rev", planBase.intValue());
            n.put("plan_date", date);
        }
        return n.toString();
    }

    private MvcResult presAs(String emp, String json, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = put("/bidcases/" + bid + "/prep/presentation")
                .contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8")
                .content(json.getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", emp);
        if (screen != null) { b.header("X-Screen-Id", screen); }
        if (button != null) { b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult pres(String emp, String json) throws Exception {
        return presAs(emp, json, "prep_detail", "pt_save");
    }

    private MvcResult eventPut(String emp, String json) throws Exception {
        return mockMvc.perform(put("/bidcases/" + bid + "/events/PT").contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8")
                .content(json.getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", emp)
                .header("X-Screen-Id", "event_sched").header("X-Button-Id", "edit_save")).andReturn();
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
    public void 담당이_첫_날짜와_시각_장소를_한_번에_저장한다_응답에_메모_참석_키가_없다() throws Exception {
        MvcResult r = pres(SALES, body(0, "14:00", "본관 3층 중회의실", 0, day(10)));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertTrue(b.path("date_saved").asBoolean());
        JsonNode ev = b.path("event");
        assertEquals(1, ev.path("base_rev").asInt());
        assertEquals(1, ev.path("plan_base_rev").asInt());
        assertEquals("14:00", ev.path("start_time").asText());
        assertEquals("본관 3층 중회의실", ev.path("place").asText());
        for (String k : new String[]{"memo", "attend_ceo", "attend_exec_head", "attend_dept_head", "attend_dept_cds", "attend_dept_names"}) {
            assertFalse("응답 event 에 " + k + " 가 실렸다", ev.has(k));
        }
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SET' AND OUTCOME = 'OK' AND TASK_CD = 'EVS_PT' "
                + "AND SCREEN_ID = 'prep_detail' AND BUTTON_ID = 'pt_save' AND UI_VALID = 1 AND BID_CASE_ID = ?", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'SCHED_SET' AND OUTCOME = 'OK' AND BID_CASE_ID = ?", bid));
        JsonNode d = detailAs(SALES).path("presentation");
        assertEquals(day(10), d.path("date").asText());
        assertEquals("14:00", d.path("start_time").asText());
        assertEquals("본관 3층 중회의실", d.path("place").asText());
        assertEquals(1, d.path("base_rev").asInt());
        assertEquals(1, d.path("plan_base_rev").asInt());
        assertFalse(d.has("saved_by_name"));
        assertFalse(d.has("saved_at"));
    }

    @Test
    public void 같은_본문을_행사별_일정으로_보내면_첫_날짜는_여전히_409_FIRST_DATE_ELSEWHERE() throws Exception {
        MvcResult r = eventPut(SALES, body(0, "14:00", "본관", 0, day(10)));
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("FIRST_DATE_ELSEWHERE", code(r));
        // 행사별 일정 끝점에서는 pt_save 가 유효하지 않다 — 완화는 매핑이 정한다
        MvcResult r2 = mockMvc.perform(put("/bidcases/" + bid + "/events/PT").contentType(MediaType.APPLICATION_JSON)
                .content(body(0, "14:00", "본관", 0, day(10))).header("X-Emp-No", SALES)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "pt_save")).andReturn();
        assertEquals(text(r2), 400, r2.getResponse().getStatus());
        assertEquals("UI_ID_REQUIRED", code(r2));
    }

    @Test
    public void 행사_일정에서_적은_참석_메모는_기관_상세_저장이_지우지_않는다() throws Exception {
        // 준비: 날짜 + 참석·메모를 행사별 일정으로 먼저 저장(plan-dates 로 첫 날짜)
        MvcResult pd = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + day(10) + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(text(pd), 200, pd.getResponse().getStatus());
        ObjectNode full = om.createObjectNode();
        full.put("base_rev", 0);
        full.put("start_time", "14:00");
        full.put("place", "본점 대회의실");
        full.put("attend_ceo", "ATTEND");
        full.put("attend_exec_head", "PENDING");
        full.put("attend_dept_head", "ATTEND");
        full.putArray("attend_dept_cds").add("D_INST_SALES");
        full.put("memo", "가상 메모 줄1\n줄2");
        MvcResult first = eventPut(SALES, full.toString());
        assertEquals(text(first), 200, first.getResponse().getStatus());
        // 기관 상세에서 장소만 바꾼다(클라이언트가 참석·메모를 보내도 쓰이지 않는다)
        ObjectNode in = (ObjectNode) om.readTree(body(1, "14:00", "다른 장소", null, null));
        in.put("memo", "덮어쓰기 시도");
        in.put("attend_ceo", "ABSENT");
        MvcResult r = pres(SALES, in.toString());
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(2, json(r).path("event").path("base_rev").asInt());
        assertEquals("PLACE", jdbc.queryForObject("SELECT CHANGED_CD FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND REV_NO = 2", String.class, bid));
        assertEquals("가상 메모 줄1\n줄2", jdbc.queryForObject("SELECT MEMO FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND REV_NO = 2", String.class, bid));
        assertEquals("ATTEND", jdbc.queryForObject("SELECT ATTEND_CEO_CD FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND REV_NO = 2", String.class, bid));
        assertEquals("PENDING", jdbc.queryForObject("SELECT ATTEND_EXEC_CD FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND REV_NO = 2", String.class, bid));
        assertEquals("D_INST_SALES", jdbc.queryForObject("SELECT ATTEND_DEPT_CDS FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ? AND REV_NO = 2", String.class, bid));
    }

    @Test
    public void 같은_값을_다시_저장하면_saved_false() throws Exception {
        assertEquals(200, pres(SALES, body(0, "14:00", "본관", 0, day(10))).getResponse().getStatus());
        MvcResult r = pres(SALES, body(1, "14:00", "본관", 1, day(10)));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertFalse(json(r).path("saved").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SAME' AND BID_CASE_ID = ?", bid));
    }

    @Test
    public void 그_팀_팀장과_그_부서_부장은_저장할_수_있다() throws Exception {
        MvcResult a = pres(LEAD, body(0, "10:00", "팀장 저장", 0, day(10)));
        assertEquals(text(a), 200, a.getResponse().getStatus());
        MvcResult b = pres(HEAD, body(1, "11:00", "부장 저장", null, null));
        assertEquals(text(b), 200, b.getResponse().getStatus());
    }

    @Test
    public void 다른_팀_팀장_다른_부서_부장_임원_디자이너는_403() throws Exception {
        for (String emp : new String[]{OTHER_LEAD, HEAD_OTHER, CEO, EXEC_HEAD, DESIGNER}) {
            MvcResult r = pres(emp, body(0, "10:00", "x", 0, day(10)));
            assertEquals(emp + " " + text(r), 403, r.getResponse().getStatus());
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SET' AND OUTCOME = 'DENIED' AND BID_CASE_ID = ?", bid) > 0);
    }

    @Test
    public void 화면_버튼이_없거나_틀리면_400_UI_ID_REQUIRED() throws Exception {
        String b = body(0, "10:00", "x", 0, day(10));
        assertEquals("UI_ID_REQUIRED", code(presAs(SALES, b, null, null)));
        assertEquals("UI_ID_REQUIRED", code(presAs(SALES, b, "event_sched", "edit_save")));
        assertEquals("UI_ID_REQUIRED", code(presAs(SALES, b, "prep_detail", "edit_save")));
        assertEquals(400, presAs(SALES, b, "prep_detail", "x").getResponse().getStatus());
    }

    @Test
    public void 값_검사_BAD_TIME_BAD_PLACE_TBD_DATE_REQUIRED() throws Exception {
        MvcResult t = pres(SALES, body(0, "25:00", "x", null, null));
        assertEquals(text(t), 400, t.getResponse().getStatus());
        assertEquals("BAD_TIME", code(t));
        StringBuilder long101 = new StringBuilder();
        for (int i = 0; i < 101; i++) { long101.append('가'); }
        assertEquals("BAD_PLACE", code(pres(SALES, body(0, "10:00", long101.toString(), null, null))));
        assertEquals("BAD_PLACE", code(pres(SALES, body(0, "10:00", "줄\u0007바꿈", null, null))));
        ObjectNode tbd = (ObjectNode) om.readTree(body(0, "10:00", "x", 0, null));
        tbd.put("tbd", true);
        assertEquals("TBD_NOT_ALLOWED", code(pres(SALES, tbd.toString())));
        assertEquals("DATE_REQUIRED", code(pres(SALES, body(0, "10:00", "x", 0, null))));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void 옛_개정은_409_STALE_EVENT_STALE_PLAN() throws Exception {
        assertEquals(200, pres(SALES, body(0, "14:00", "본관", 0, day(10))).getResponse().getStatus());
        MvcResult e = pres(SALES, body(0, "15:00", "본관", null, null));
        assertEquals(text(e), 409, e.getResponse().getStatus());
        assertEquals("STALE_EVENT", code(e));
        MvcResult p = pres(SALES, body(1, "15:00", "본관", 0, day(11)));
        assertEquals(text(p), 409, p.getResponse().getStatus());
        assertEquals("STALE_PLAN", code(p));
    }

    @Test
    public void 끝난_건은_409_CASE_CLOSED_PT_대상_아님은_409_STAGE_NON_TARGET() throws Exception {
        insertCheck("PT", "NA");
        MvcResult n = pres(SALES, body(0, "14:00", "본관", 0, day(10)));
        assertEquals(text(n), 409, n.getResponse().getStatus());
        assertEquals("STAGE_NON_TARGET", code(n));
        insertCheck("RESULT", "LOST");
        MvcResult c = pres(SALES, body(0, "14:00", "본관", 0, day(10)));
        assertEquals(text(c), 409, c.getResponse().getStatus());
        assertEquals("CASE_CLOSED", code(c));
    }

    // ── 상세 ─────────────────────────────────────────────────────────

    @Test
    public void 상세의_can_edit_presentation_과_발표_자료_개수() throws Exception {
        assertTrue(detailAs(SALES).path("can_edit_presentation").asBoolean());
        assertTrue(detailAs(LEAD).path("can_edit_presentation").asBoolean());
        assertTrue(detailAs(HEAD).path("can_edit_presentation").asBoolean());
        JsonNode s = detailAs(SALES);
        assertEquals(0, s.path("pt_doc_count").asInt());
        assertEquals(0, s.path("pt_script_count").asInt());
        assertTrue(s.has("pt_doc_count") && s.has("pt_script_count"));
    }

    // ── 협약식 일시·장소(12-11) ───────────────────────────────────────

    private MvcResult cerAs(String emp, String json, String button) throws Exception {
        return mockMvc.perform(put("/bidcases/" + bid + "/prep/ceremony")
                .contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8")
                .content(json.getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", button)).andReturn();
    }

    @Test
    public void 협약식_첫_날짜와_시각_장소를_저장하면_상세에_나온다() throws Exception {
        MvcResult r = cerAs(SALES, body(0, "15:00", "시청 소회의실", 0, day(20)), "ceremony_save");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("CEREMONY", json(r).path("event_cd").asText());
        assertFalse(json(r).path("event").has("memo"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_SET' AND OUTCOME = 'OK' "
                + "AND SCREEN_ID = 'prep_detail' AND BUTTON_ID = 'ceremony_save' AND UI_VALID = 1 AND BID_CASE_ID = ?", bid));
        JsonNode d = detailAs(SALES);
        JsonNode c = d.path("ceremony");
        assertEquals("ok", d.path("ceremony_state").asText());
        assertEquals(day(20), c.path("date").asText());
        assertEquals("15:00", c.path("start_time").asText());
        assertEquals("시청 소회의실", c.path("place").asText());
        assertEquals(1, c.path("base_rev").asInt());
        assertEquals(1, c.path("plan_base_rev").asInt());
        assertTrue(d.path("can_edit_ceremony").asBoolean());
        assertEquals("GOAL", d.path("origin_cd").asText());
        assertTrue("PT 값은 건드리지 않는다", d.path("presentation").path("start_time").isNull());
    }

    @Test
    public void 협약식은_ceremony_save_버튼만_유효하고_다른_팀_팀장은_403() throws Exception {
        String b = body(0, "10:00", "x", 0, day(20));
        assertEquals("UI_ID_REQUIRED", code(cerAs(SALES, b, "pt_save")));
        assertEquals("UI_ID_REQUIRED", code(presAs(SALES, b, "prep_detail", "ceremony_save")));
        assertEquals(403, cerAs(OTHER_LEAD, b, "ceremony_save").getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID = ?", bid));
    }

    @Test
    public void 협약식_대상_아님은_409_STAGE_NON_TARGET() throws Exception {
        insertCheck("CEREMONY", "NA");
        MvcResult r = cerAs(SALES, body(0, "10:00", "x", 0, day(20)), "ceremony_save");
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("STAGE_NON_TARGET", code(r));
    }

    @Test
    public void 협약식_완료_뒤_저장은_409_CASE_CLOSED() throws Exception {
        insertCheck("CEREMONY", "DONE");
        MvcResult r = cerAs(SALES, body(0, "10:00", "x", 0, day(20)), "ceremony_save");
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("CASE_CLOSED", code(r));
    }

    // ── 추진 단계(12-11) ─────────────────────────────────────────────

    private JsonNode listRow() throws Exception {
        for (JsonNode row : json(mockMvc.perform(get("/preps").header("X-Emp-No", SALES)).andReturn())) {
            if (bid.equals(row.path("bid_case_id").asText())) { return row; }
        }
        throw new AssertionError("목록에 건이 없다");
    }

    @Test
    public void 목록의_추진_단계는_PT_체크를_반영한다() throws Exception {
        assertEquals("PREPARING", listRow().path("phase_cd").asText());
        insertCheck("PT", "DONE");
        JsonNode row = listRow();
        assertEquals("AFTER_SUBMIT", row.path("phase_cd").asText());
        assertEquals("PT_DONE", row.path("phase_sub_cd").asText());
        assertEquals("PREP", row.path("stage5_cd").asText());   // 기존 키 값은 그대로
    }
}
