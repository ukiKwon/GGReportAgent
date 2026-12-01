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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 129 ① 단계 날짜 서버 — PUT /bidcases/{id}/prep/plan-dates/{step}(담당만·개정 번호·감사)와 GET plan-dates(상세 열람자만·no-store).
 * 도우미는 PrepBoardApiTest 틀을 따른다. 시드: 영업팀 김영업 3918264·윤서준 3361829(담당), 영업팀장 이영업 5047192, 다른 팀장 5640327,
 * 영업부장 박영업 2674805, 디자이너 7130526. ⚠️ X-Emp-No 는 자기신고 — 업무 규칙을 고정할 뿐 사칭 방지가 아니다.
 * 테스트 트랜잭션이 하나라 서비스가 던진 409 앞에서 쓴 행은 롤백되지 않는다 — 실패 케이스는 그 앞에서 쓴 것이 없는 순서로만 단언한다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepPlanApiTest {

    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String LEAD2 = "5640327";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    private final ObjectMapper om = new ObjectMapper();

    @Before public void 옛_개설_신청_켜기() { openApproval.setForTest(true); }
    @After public void 옛_개설_신청_끄기() { openApproval.setForTest(false); }

    @Before
    public void 올해_목표_바탕() {
        TestGoals.seedThisYear(jdbc, INST);
        TestGoals.seedThisYear(jdbc, "dobong");
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private String opened(String inst) throws Exception {
        MvcResult c = postJson("/preps", MEMBER, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(201, c.getResponse().getStatus());
        String bid = json(c).path("bid_case_id").asText();
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":[\"" + MEMBER2 + "\"]}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        long req = json(r).path("req_id").asLong();
        assertEquals(200, postJson("/approval-requests/" + req + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}").getResponse().getStatus());
        return bid;
    }

    private MvcResult plan(String emp, String bid, String step, String body, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = put("/bidcases/" + bid + "/prep/plan-dates/" + step).contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "" : body).header("X-Emp-No", emp);
        if (screen != null) { b = b.header("X-Screen-Id", screen); }
        if (button != null) { b = b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult plan(String emp, String bid, String step, String body) throws Exception {
        return plan(emp, bid, step, body, "prep_detail", "plan_set");
    }

    private MvcResult view(String emp, String bid) throws Exception {
        return mockMvc.perform(get("/bidcases/" + bid + "/prep/plan-dates").header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_open")).andReturn();
    }

    private static String body(String date, int base) {
        return "{\"plan_date\":" + (date == null ? "null" : "\"" + date + "\"") + ",\"base_rev\":" + base + "}";
    }

    private static String day(int plus) {
        return LocalDate.parse(Times.todayKst()).plusDays(plus).toString();
    }

    private int act(String bid, String action, String outcome, String task) {
        return task == null
                ? count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=?", bid, action, outcome)
                : count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=? AND TASK_CD=?", bid, action, outcome, task);
    }

    private int rows(String bid) {
        return count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=?", bid);
    }

    // ── 쓰기 ─────────────────────────────────────────────────────────

    @Test
    public void 담당이_목표일을_저장하면_표와_감사에_남는다() throws Exception {
        String bid = opened(INST);
        MvcResult r = plan(MEMBER2, bid, "PROFIT", body(day(5), 0));
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertEquals("TARGET", b.path("kind_cd").asText());
        assertEquals(1, b.path("plan").path("rev_no").asInt());
        assertEquals(day(5), b.path("plan").path("plan_date").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD='PROFIT' AND KIND_CD='TARGET' AND SCREEN_ID='prep_detail' AND BUTTON_ID='plan_set' AND UI_VALID=1 AND EMP_VERIFIED=0", bid));
        assertEquals(1, act(bid, "SCHED_SET", "OK", "TG_PROFIT"));
        assertFalse("응답에 사번이 없다", r.getResponse().getContentAsString(StandardCharsets.UTF_8).contains(MEMBER2));
    }

    @Test
    public void 같은_값은_저장하지_않고_SAME_감사_지우면_새_개정이다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(MEMBER2, bid, "PROFIT", body(day(5), 0)).getResponse().getStatus());
        MvcResult same = plan(MEMBER2, bid, "PROFIT", body(day(5), 1));
        assertEquals(200, same.getResponse().getStatus());
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(1, rows(bid));
        assertEquals(1, act(bid, "SCHED_SAME", "OK", "TG_PROFIT"));
        MvcResult clear = plan(MEMBER2, bid, "PROFIT", body(null, 1));
        assertEquals(200, clear.getResponse().getStatus());
        assertEquals(2, json(clear).path("plan").path("rev_no").asInt());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND REV_NO=2 AND PLAN_DATE IS NULL AND PREV_PLAN_DATE=?", bid, day(5)));
    }

    @Test
    public void 위원회_단계는_예정일_EVENT로_저장된다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(MEMBER2, bid, "FIN_COMMITTEE", body(day(10), 0)).getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD='FIN_COMMITTEE' AND KIND_CD='EVENT'", bid));
        assertEquals(1, act(bid, "SCHED_SET", "OK", "EV_FIN_COMMITTEE"));
    }

    @Test
    public void 이사회와_제출_마감과_담당자_지정은_날짜를_적지_않는다() throws Exception {
        String bid = opened(INST);
        MvcResult board = plan(MEMBER2, bid, "BOARD", body(day(5), 0));
        assertEquals(409, board.getResponse().getStatus());
        assertTrue(board.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("BOARD_DATE_ELSEWHERE"));
        for (String s : new String[]{"PROPOSAL_SUBMIT", "START"}) {
            MvcResult r = plan(MEMBER2, bid, s, body(day(5), 0));
            assertEquals(s, 409, r.getResponse().getStatus());
            assertTrue(r.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("NOT_PLANNABLE"));
        }
        assertEquals(0, rows(bid));
    }

    @Test
    public void 모르는_단계는_404() throws Exception {
        String bid = opened(INST);
        for (String s : new String[]{"XYZ", "profit", "BOARD_AUDIT"}) {
            assertEquals(s, 404, plan(MEMBER2, bid, s, body(day(5), 0)).getResponse().getStatus());
        }
        assertEquals(0, rows(bid));
    }

    @Test
    public void 담당이_아니면_403이고_저장_0줄_DENIED_감사() throws Exception {
        String bid = opened(INST);
        for (String emp : new String[]{MEMBER, LEAD, HEAD, DESIGNER}) {
            assertEquals(emp, 403, plan(emp, bid, "PROFIT", body(day(5), 0)).getResponse().getStatus());
        }
        assertEquals(0, rows(bid));
        assertTrue(act(bid, "SCHED_SET", "DENIED", "TG_PROFIT") >= 4);
    }

    @Test
    public void 날짜_형식과_범위_오류는_400이고_입력값을_되풀이하지_않는다() throws Exception {
        String bid = opened(INST);
        for (String bad : new String[]{"2026-02-30", "2026/12/01", "20261201", day(-400), day(366 * 4)}) {
            MvcResult r = plan(MEMBER2, bid, "PROFIT", body(bad, 0));
            String text = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertEquals(bad, 400, r.getResponse().getStatus());
            assertTrue(text, text.contains("BAD_DATE"));
            assertFalse(text, text.contains(bad));
        }
        assertEquals(0, rows(bid));
    }

    @Test
    public void base_rev가_없으면_400_틀리면_409() throws Exception {
        String bid = opened(INST);
        MvcResult none = plan(MEMBER2, bid, "PROFIT", "{\"plan_date\":\"" + day(5) + "\"}");
        assertEquals(400, none.getResponse().getStatus());
        assertTrue(none.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("BAD_VALUE"));
        MvcResult stale = plan(MEMBER2, bid, "PROFIT", body(day(5), 5));
        assertEquals(409, stale.getResponse().getStatus());
        assertTrue(stale.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("STALE_PLAN"));
        assertEquals(0, rows(bid));
    }

    @Test
    public void 건_상태가_바뀌었으면_409() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE BID_PREP SET STATE_CD = ? WHERE BID_CASE_ID = ?", "CONFIRMED", bid);
        MvcResult r = plan(MEMBER2, bid, "PROFIT", body(day(5), 0));
        assertEquals(409, r.getResponse().getStatus());
        assertTrue(r.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("STATE_CHANGED"));
        assertEquals(0, rows(bid));
    }

    @Test
    public void 머리글이_없으면_저장은_되고_UI_VALID_0_화면_UNKNOWN() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(MEMBER2, bid, "PROFIT", body(day(5), 0), null, null).getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND UI_VALID=0 AND SCREEN_ID='UNKNOWN'", bid));
    }

    // ── 읽기 ─────────────────────────────────────────────────────────

    @Test
    public void 상세_읽기는_열람자만_200이고_no_store다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(MEMBER2, bid, "PROFIT", body(day(5), 0)).getResponse().getStatus());
        for (String emp : new String[]{MEMBER2, LEAD}) {
            MvcResult r = view(emp, bid);
            assertEquals(emp, 200, r.getResponse().getStatus());
            assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
            JsonNode b = json(r);
            assertEquals(16, b.path("steps").size());
            assertTrue(b.has("board_meeting_date"));
            assertNotNull(b.path("history"));
            assertEquals(1, b.path("history").size());
            assertEquals(MEMBER2.equals(emp), b.path("can_edit").asBoolean());
            assertFalse(b.path("history").get(0).path("emp_verified").asBoolean());
        }
        assertEquals(2, act(bid, "SCHED_VIEW", "OK", null));
        for (String emp : new String[]{LEAD2, DESIGNER}) {
            assertEquals(emp, 404, view(emp, bid).getResponse().getStatus());
        }
        assertEquals(2, act(bid, "SCHED_VIEW", "HIDDEN", null));
    }
}
