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
 * 도우미는 PrepBoardApiTest 틀을 따른다. 시드: 영업팀 1대리 3918264·윤서준 3361829(담당), 영업팀장 2과장 5047192, 다른 팀장 5640327,
 * 영업부장 3부장 2674805, 디자이너 7130526. ⚠️ X-Emp-No 는 자기신고 — 업무 규칙을 고정할 뿐 사칭 방지가 아니다.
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

    @Test
    public void 최종_제출일은_공고가_없을_때만_별도_일정으로_저장한다() throws Exception {
        String bid = opened(INST), step = "FINAL_SUBMIT_DUE";
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD='T_SALES_LOCAL' WHERE EMP_NO IN (?, ?)", MEMBER2, LEAD2);
        assertTrue(json(view(MEMBER2, bid)).path("final_submit_due").path("notice_date").isNull());
        assertTrue(json(view(MEMBER2, bid)).path("final_submit_due").path("can_edit").asBoolean());
        MvcResult emptyFirst = plan(MEMBER2, bid, step, body(null, 0));   // 12-16 — 비우기가 허용된다(처음부터 비어 있으면 저장 없이 같은 값)
        assertEquals(200, emptyFirst.getResponse().getStatus());
        assertFalse(json(emptyFirst).path("saved").asBoolean());
        assertEquals(0, rows(bid));
        assertEquals(403, plan(HEAD, bid, step, body(day(7), 0)).getResponse().getStatus());
        assertEquals(403, plan(LEAD2, bid, step, body(day(7), 0)).getResponse().getStatus());
        assertEquals(200, plan(MEMBER2, bid, step, body(day(7), 0)).getResponse().getStatus());
        assertEquals(409, plan(MEMBER2, bid, step, body(day(8), 0)).getResponse().getStatus());
        JsonNode finalDue = json(view(MEMBER2, bid)).path("final_submit_due");
        assertEquals(day(7), finalDue.path("plan_date").asText());
        assertEquals(1, finalDue.path("rev_no").asInt());
        assertEquals(1, rows(bid));

        jdbc.update("UPDATE USERS SET ORG_UNIT_CD='T_IT_LOCAL' WHERE EMP_NO=?", MEMBER2);
        JsonNode outside = json(view(MEMBER2, bid));
        assertTrue(outside.path("can_edit").asBoolean());
        assertFalse(outside.path("final_submit_due").path("can_edit").asBoolean());
        assertEquals(403, plan(MEMBER2, bid, step, body(day(8), 1)).getResponse().getStatus());
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD='T_BIZ_COURT' WHERE EMP_NO=?", MEMBER2);
        assertTrue(json(view(MEMBER2, bid)).path("final_submit_due").path("can_edit").asBoolean());
        assertEquals(200, plan(MEMBER2, bid, step, body(day(7), 1)).getResponse().getStatus());

        jdbc.update("INSERT INTO EXT_CHECK (CHECK_KEY, INSTITUTION_ID, BATCH_ID, CHECK_ID, CHECKED_AT, SOURCE_KIND, SOURCE_SLUG, STATUS_CD,"
                + " DEADLINE_AT, IMPORTED_AT) VALUES (?, ?, 'final-due-test', 'final-due', ?, 'notice', 'eminwon', 'found', ?, ?)",
                "fd000000000000000000000000000001", INST, Times.nowIso(), day(9), Times.nowIso());
        JsonNode withNotice = json(view(MEMBER2, bid)).path("final_submit_due");
        assertEquals(day(9), withNotice.path("notice_date").asText());
        assertTrue("12-16 — 공고가 있어도 직접 입력할 수 있다", withNotice.path("can_edit").asBoolean());
        assertEquals("manual", withNotice.path("effective_basis").asText());
        assertEquals(day(7), withNotice.path("effective_date").asText());
        assertTrue("직접 입력이 공고 자료와 다르다", withNotice.path("differs_from_notice").asBoolean());
        assertTrue(withNotice.path("can_clear").asBoolean());
        MvcResult over = plan(MEMBER2, bid, step, body(day(8), 1));   // NOTICE_DUE_EXISTS 폐지 — 직접 입력이 공고보다 앞선다
        assertEquals(over.getResponse().getContentAsString(), 200, over.getResponse().getStatus());
        assertEquals(2, rows(bid));
        int setBefore = act(bid, "SCHED_SET", "OK", null);

        MvcResult clear = plan(MEMBER2, bid, step, body(null, 2));   // 비우기 = 공고 값으로 돌아가기(새 개정 + 감사)
        assertEquals(clear.getResponse().getContentAsString(), 200, clear.getResponse().getStatus());
        assertTrue(json(clear).path("saved").asBoolean());
        assertEquals(3, rows(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD=? AND REV_NO=3 AND PLAN_DATE IS NULL AND PREV_PLAN_DATE=?", bid, step, day(8)));
        assertEquals(setBefore + 1, act(bid, "SCHED_SET", "OK", null));
        JsonNode back = json(view(MEMBER2, bid)).path("final_submit_due");
        assertEquals("notice", back.path("effective_basis").asText());
        assertEquals(day(9), back.path("effective_date").asText());
        assertFalse(back.path("differs_from_notice").asBoolean());
        assertFalse(back.path("can_clear").asBoolean());
        assertEquals(403, plan(HEAD, bid, step, body(null, 3)).getResponse().getStatus());   // 비우기도 직접 입력과 같은 권한

        jdbc.update("UPDATE BID_CASES SET BID_SUBJECT_CD='FUND_MGMT', BID_RANK_CD=NULL WHERE BID_CASE_ID=?", bid);
        JsonNode nonBank = json(view(MEMBER2, bid)).path("final_submit_due");
        assertTrue(nonBank.path("notice_date").isNull());
        assertTrue(nonBank.path("can_edit").asBoolean());
        assertEquals(200, plan(MEMBER2, bid, step, body(day(8), 3)).getResponse().getStatus());
    }

    // ── 12-16 공고 상태 기록의 담당 마감(record) 병합 ──

    private void recordEnd(String inst, String end, String status) {
        jdbc.update("INSERT INTO NOTICE_ROUND (INSTITUTION_ID, ROUND_SEQ, SOURCE_CD, OPENED_AT, OPENED_BY) VALUES (?, 1, 'INST_DATA', ?, 'x')", inst, Times.nowIso());
        jdbc.update("INSERT INTO NOTICE_ROUND_LOG (INSTITUTION_ID, ROUND_SEQ, REV_NO, STATUS_CD, ACTIVE_PREP, SNAP_DUE_CONFIRMED, HANDLER_EMP_NO, HANDLER_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, HANDLED_AT, NOTICE_END_DATE) VALUES (?, 1, 1, ?, 0, 0, 'x', 'x', 0, 'UNKNOWN', 'UNKNOWN', 0, ?, ?)",
                inst, status, Times.nowIso(), end);
    }

    @Test
    public void 기록_마감은_수기_앞이_아니라_공고_앞이고_비금고_건에는_붙지_않는다() throws Exception {
        String bid = opened(INST), step = "FINAL_SUBMIT_DUE";
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD='T_SALES_LOCAL' WHERE EMP_NO IN (?, ?)", MEMBER2, LEAD2);
        recordEnd(INST, day(10), "IN_PROGRESS");
        JsonNode v = json(view(MEMBER2, bid)).path("final_submit_due");
        assertEquals(day(10), v.path("record_date").asText());
        assertEquals("record", v.path("effective_basis").asText());
        assertEquals(day(10), v.path("effective_date").asText());
        assertEquals(200, plan(MEMBER2, bid, step, body(day(7), 0)).getResponse().getStatus());
        JsonNode m = json(view(MEMBER2, bid)).path("final_submit_due");
        assertEquals("manual", m.path("effective_basis").asText());
        assertEquals(day(10), m.path("record_date").asText());
        // 작성기한은 실효 마감(수기 day(7))보다 앞서야 한다
        assertEquals(400, plan(MEMBER2, bid, "PROPOSAL", body(day(7), 0)).getResponse().getStatus());
        jdbc.update("UPDATE BID_CASES SET BID_SUBJECT_CD='FUND_MGMT', BID_RANK_CD=NULL WHERE BID_CASE_ID=?", bid);
        assertTrue("비금고 건에는 기록 마감이 붙지 않는다", json(view(MEMBER2, bid)).path("final_submit_due").path("record_date").isNull());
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
    public void 제출_마감과_담당자_지정은_날짜를_적지_않는다() throws Exception {
        String bid = opened(INST);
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
    public void 작성기한은_공고_마감일보다_엄격히_앞서야_하고_같은_날도_400이다() throws Exception {
        String bid = opened(INST);
        jdbc.update("INSERT INTO EXT_CHECK (CHECK_KEY, INSTITUTION_ID, BATCH_ID, CHECK_ID, CHECKED_AT, SOURCE_KIND, SOURCE_SLUG, STATUS_CD,"
                + " DEADLINE_AT, IMPORTED_AT) VALUES (?, ?, 'due-order-test', 'due-order', ?, 'notice', 'eminwon', 'found', ?, ?)",
                "fd000000000000000000000000000002", INST, Times.nowIso(), day(9), Times.nowIso());
        MvcResult later = plan(MEMBER2, bid, "PROPOSAL", body(day(10), 0));
        assertEquals(400, later.getResponse().getStatus());
        String text = later.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(text, text.contains("DUE_AFTER_OFFICIAL"));
        assertFalse(text, text.contains(day(10)));
        assertFalse(text, text.contains(day(9)));
        assertEquals(0, rows(bid));
        MvcResult same = plan(MEMBER2, bid, "PROPOSAL", body(day(9), 0));
        assertEquals(400, same.getResponse().getStatus());
        assertEquals("DUE_AFTER_OFFICIAL", json(same).path("detail").path("code").asText());
        assertEquals(0, rows(bid));
        assertEquals(200, plan(MEMBER2, bid, "PROPOSAL", body(day(8), 0)).getResponse().getStatus());
        assertEquals(1, rows(bid));
    }

    @Test
    public void 공고와_수기_마감이_모두_없으면_작성기한_검사를_하지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(MEMBER2, bid, "PROPOSAL", body(day(300), 0)).getResponse().getStatus());
    }

    @Test
    public void 수기_공고_마감이_있으면_작성기한이_앞서야_하고_반대로_수기_마감도_작성기한_이하면_400이다() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD='T_SALES_LOCAL' WHERE EMP_NO IN (?, ?)", MEMBER2, LEAD2);
        view(MEMBER2, bid);   // 기존 시험(128행)과 같은 준비 — jdbc 로 바꾼 소속을 같은 세션의 읽기 캐시가 모르므로, 쓰기 감사가 캐시를 비우도록 먼저 읽는다
        assertTrue(json(view(MEMBER2, bid)).path("final_submit_due").path("can_edit").asBoolean());
        assertEquals(200, plan(MEMBER2, bid, "FINAL_SUBMIT_DUE", body(day(7), 0)).getResponse().getStatus());
        assertEquals(400, plan(MEMBER2, bid, "PROPOSAL", body(day(7), 0)).getResponse().getStatus());
        assertEquals(400, plan(MEMBER2, bid, "PROPOSAL", body(day(8), 0)).getResponse().getStatus());
        assertEquals(200, plan(MEMBER2, bid, "PROPOSAL", body(day(6), 0)).getResponse().getStatus());
        // 반대 방향 — 수기 마감을 작성기한(day 6) 이하로 저장해도 막지 않는다(12-14 결정: 공고 사실 입력, 경고는 화면 pd-late)
        assertEquals(200, plan(MEMBER2, bid, "FINAL_SUBMIT_DUE", body(day(6), 1)).getResponse().getStatus());
        assertEquals(200, plan(MEMBER2, bid, "FINAL_SUBMIT_DUE", body(day(5), 2)).getResponse().getStatus());
        // 작성기한(day 6)은 이제 공고 마감(day 5) 이상이지만 같은 값 재저장은 통과 — 값이 바뀔 때만 검사한다
        MvcResult same = plan(MEMBER2, bid, "PROPOSAL", body(day(6), 1));
        assertEquals(200, same.getResponse().getStatus());
        assertFalse(json(same).path("saved").asBoolean());
        // 다른 값으로 바꾸려는 저장은 여전히 400(공고 마감 이상)
        assertEquals(400, plan(MEMBER2, bid, "PROPOSAL", body(day(7), 1)).getResponse().getStatus());
        // 비우기는 통과
        MvcResult clear = plan(MEMBER2, bid, "PROPOSAL", body(null, 1));
        assertEquals(200, clear.getResponse().getStatus());
        assertTrue(json(clear).path("saved").asBoolean());
        assertEquals(200, plan(MEMBER2, bid, "FINAL_SUBMIT_DUE", body(day(8), 3)).getResponse().getStatus());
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

    // ── NEXT 143 단계 2: 세 단계 개최일 단일 출처(plan)·미정·보안 P1-a~d·이사회 자료 사본 ─────────────

    private static String tbdBody(boolean tbd, String date, int base) {
        return "{\"plan_date\":" + (date == null ? "null" : "\"" + date + "\"") + ",\"tbd\":" + tbd + ",\"base_rev\":" + base + "}";
    }

    private MvcResult board(String path, String body, String button) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", MEMBER2)
                .header("X-Screen-Id", "board_write").header("X-Button-Id", button)).andReturn();
    }

    private long material(String bid, int year) throws Exception {
        MvcResult r = board("/board-materials", "{\"bid_case_id\":\"" + bid + "\",\"year\":" + year + "}", "create");
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 201, r.getResponse().getStatus());
        return json(r).path("material_id").asLong();
    }

    private void confirm(long id, String bid) throws Exception {
        jdbc.update("UPDATE BOARD_MATERIAL SET STATUS_CD='CONFIRMED', CONFIRMED_SNAP=1, CONFIRMED_BY=?, CONFIRMED_AT=? WHERE MATERIAL_ID=?",
                LEAD, "2026-11-10T09:00:00+09:00", id);
        // MyBatis 1차 캐시(테스트 트랜잭션 하나)가 낡은 자료 줄을 돌려주지 않게 — 아무 쓰기 하나가 캐시를 비운다
        MvcResult w = plan(MEMBER2, bid, "PROFIT", body(day(7), curRev(bid, "PROFIT")));
        assertEquals(200, w.getResponse().getStatus());
    }

    private int curRev(String bid, String step) {
        return count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD=?", bid, step);
    }

    private MvcResult result(long id, String body) throws Exception {
        return board("/board-materials/" + id + "/result", body, "result_save");
    }

    private String copyOf(long id) {
        Object d = jdbc.queryForMap("SELECT MEETING_DATE FROM BOARD_MATERIAL WHERE MATERIAL_ID=?", id).get("MEETING_DATE");
        return d == null ? null : String.valueOf(d).substring(0, 10);
    }

    private String viewBoardDate(String bid) throws Exception {
        JsonNode n = json(view(MEMBER2, bid)).path("board_meeting_date");
        return n.isNull() ? null : n.asText();
    }

    @Test
    public void 이사회_날짜는_자료_없이_저장되고_읽기도_그_값이다() throws Exception {
        String bid = opened(INST);
        MvcResult r = plan(MEMBER2, bid, "BOARD", body(day(5), 0));
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, r.getResponse().getStatus());
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertEquals("EVENT", b.path("kind_cd").asText());
        assertEquals(1, b.path("plan").path("rev_no").asInt());
        assertEquals(1, act(bid, "SCHED_SET", "OK", "EV_BOARD"));
        assertEquals(0, count("SELECT COUNT(*) FROM BOARD_MATERIAL WHERE BID_CASE_ID=?", bid));
        assertEquals(day(5), viewBoardDate(bid));
    }

    @Test
    public void 미정은_세_단계만_저장되고_0과_1_사이_변경도_저장된다() throws Exception {
        String bid = opened(INST);
        MvcResult t1 = plan(MEMBER2, bid, "FIN_COMMITTEE", tbdBody(true, null, 0));
        assertEquals(t1.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, t1.getResponse().getStatus());
        assertTrue(json(t1).path("saved").asBoolean());          // 날짜 없음 → 미정: 같은 값이 아니다(P1-c)
        assertTrue(json(t1).path("plan").path("tbd").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD='FIN_COMMITTEE' AND DATE_TBD_YN=1 AND PLAN_DATE IS NULL", bid));
        MvcResult same = plan(MEMBER2, bid, "FIN_COMMITTEE", tbdBody(true, null, 1));
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(1, curRev(bid, "FIN_COMMITTEE"));
        MvcResult d = plan(MEMBER2, bid, "FIN_COMMITTEE", tbdBody(false, day(9), 1));
        assertTrue(json(d).path("saved").asBoolean());
        assertEquals(2, json(d).path("plan").path("rev_no").asInt());
        MvcResult t2 = plan(MEMBER2, bid, "FIN_COMMITTEE", tbdBody(true, null, 2));   // 날짜 → 미정
        assertTrue(json(t2).path("saved").asBoolean());
        MvcResult clear = plan(MEMBER2, bid, "FIN_COMMITTEE", tbdBody(false, null, 3)); // 미정 → 지움(날짜 없음끼리여도 tbd 1→0)
        assertTrue(json(clear).path("saved").asBoolean());
        assertEquals(4, json(clear).path("plan").path("rev_no").asInt());
        // 세 단계 밖은 400, 미정 + 날짜도 400 — 아무것도 쓰지 않는다
        MvcResult other = plan(MEMBER2, bid, "PROFIT", tbdBody(true, null, 0));
        assertEquals(400, other.getResponse().getStatus());
        assertTrue(other.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("TBD_NOT_ALLOWED"));
        assertEquals(400, plan(MEMBER2, bid, "BIZ_COMMITTEE", tbdBody(true, day(5), 0)).getResponse().getStatus());
        assertEquals(0, curRev(bid, "PROFIT"));
        assertEquals(0, curRev(bid, "BIZ_COMMITTEE"));
    }

    @Test
    public void 세_단계는_화면_버튼_머리글이_없으면_400이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        for (String s : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD"}) {
            MvcResult none = plan(MEMBER2, bid, s, body(day(5), 0), null, null);
            assertEquals(s, 400, none.getResponse().getStatus());
            assertTrue(none.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("UI_ID_REQUIRED"));
            assertEquals(s, 400, plan(MEMBER2, bid, s, body(day(5), 0), "prep_detail", "no_such_button").getResponse().getStatus());
        }
        assertEquals(0, rows(bid));
    }

    @Test
    public void 끝난_건은_읽기만_409_CASE_CLOSED() throws Exception {
        String bid = opened(INST);
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RESULT', 1, 'LOST', NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, Times.todayKst(), MEMBER2, Times.nowIso());
        for (String s : new String[]{"BOARD", "FIN_COMMITTEE", "PROFIT"}) {
            MvcResult r = plan(MEMBER2, bid, s, body(day(5), 0));
            assertEquals(s, 409, r.getResponse().getStatus());
            assertTrue(r.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("CASE_CLOSED"));
        }
        assertEquals(0, rows(bid));
    }

    @Test
    public void 이사회_자료를_만들면_plan_날짜가_사본으로_복사된다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(MEMBER2, bid, "BOARD", body(day(5), 0)).getResponse().getStatus());
        long id = material(bid, 2026);
        assertEquals(day(5), copyOf(id));
        // plan 을 고치면 현재 자료 사본이 따라가고 이력 MEETING 이 남는다
        assertEquals(200, plan(MEMBER2, bid, "BOARD", body(day(6), 1)).getResponse().getStatus());
        assertEquals(day(6), copyOf(id));
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MATERIAL_LOG WHERE MATERIAL_ID=? AND EVENT_CD='MEETING'", id));
        // 미정으로 바꾸면 사본은 비고, 읽는 값은 plan(미정 = 날짜 없음)이다
        assertEquals(200, plan(MEMBER2, bid, "BOARD", tbdBody(true, null, 2)).getResponse().getStatus());
        assertEquals(null, copyOf(id));
        assertEquals(null, viewBoardDate(bid));
    }

    @Test
    public void 결과_저장이_날짜를_바꾸면_plan_개정이_더해지고_사본_plan_읽기가_같다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(MEMBER2, bid, "BOARD", body(day(5), 0)).getResponse().getStatus());
        long id = material(bid, 2026);
        confirm(id, bid);
        MvcResult r = result(id, "{\"result\":\"SCHEDULED\",\"meeting_date\":\"" + day(8) + "\"}");
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, r.getResponse().getStatus());
        assertEquals(2, curRev(bid, "BOARD"));
        assertEquals(day(8), copyOf(id));
        assertEquals(day(8), viewBoardDate(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD='BOARD' AND REV_NO=2 AND PLAN_DATE=? AND PREV_PLAN_DATE=?", bid, day(8), day(5)));
        // 같은 날짜로 한 번 더 저장하면 개정을 더하지 않는다
        assertEquals(200, result(id, "{\"result\":\"SCHEDULED\",\"meeting_date\":\"" + day(8) + "\"}").getResponse().getStatus());
        assertEquals(2, curRev(bid, "BOARD"));
        // 결과가 가결로 등록된 뒤 plan PUT 은 409 RESULT_SET
        assertEquals(200, result(id, "{\"result\":\"PASSED\",\"meeting_date\":\"" + day(8) + "\"}").getResponse().getStatus());
        MvcResult late = plan(MEMBER2, bid, "BOARD", body(day(9), 2));
        assertEquals(409, late.getResponse().getStatus());
        assertTrue(late.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("RESULT_SET"));
        assertEquals(2, curRev(bid, "BOARD"));
    }

    @Test
    public void 현재가_아닌_옛_자료의_결과_저장은_plan을_덮지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(MEMBER2, bid, "BOARD", body(day(5), 0)).getResponse().getStatus());
        long old = material(bid, 2025);
        long cur = material(bid, 2026);   // 최신 연도 = 현재 자료
        confirm(old, bid);
        MvcResult r = result(old, "{\"result\":\"SCHEDULED\",\"meeting_date\":\"" + day(30) + "\"}");
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, r.getResponse().getStatus());
        assertEquals(day(30), copyOf(old));            // 옛 자료 사본만 고쳐진다
        assertEquals(1, curRev(bid, "BOARD"));         // plan 개정 없음
        assertEquals(day(5), copyOf(cur));
        assertEquals(day(5), viewBoardDate(bid));
    }

    @Test
    public void plan이_미정이거나_비었으면_날짜_없는_결과_저장은_400이고_날짜가_있으면_그_값을_쓴다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(MEMBER2, bid, "BOARD", tbdBody(true, null, 0)).getResponse().getStatus());
        long id = material(bid, 2026);
        confirm(id, bid);
        MvcResult noDate = result(id, "{\"result\":\"PASSED\"}");
        assertEquals(400, noDate.getResponse().getStatus());
        assertTrue(noDate.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("MEETING_DATE_REQUIRED"));
        assertEquals(null, jdbc.queryForMap("SELECT RESULT_CD FROM BOARD_MATERIAL WHERE MATERIAL_ID=?", id).get("RESULT_CD"));
        // plan 에 날짜가 생기면 요청에 날짜가 없어도 plan 값으로 저장된다
        assertEquals(200, plan(MEMBER2, bid, "BOARD", body(day(12), 1)).getResponse().getStatus());
        MvcResult ok = result(id, "{\"result\":\"PASSED\"}");
        assertEquals(ok.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, ok.getResponse().getStatus());
        assertEquals(day(12), copyOf(id));
        assertEquals(2, curRev(bid, "BOARD"));
    }

    @Test
    public void 낡은_plan_base_rev로_결과를_저장하면_409_STALE_PLAN이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(MEMBER2, bid, "BOARD", body(day(5), 0)).getResponse().getStatus());
        long id = material(bid, 2026);
        confirm(id, bid);
        MvcResult stale = result(id, "{\"result\":\"SCHEDULED\",\"meeting_date\":\"" + day(8) + "\",\"plan_base_rev\":0}");
        assertEquals(409, stale.getResponse().getStatus());
        assertTrue(stale.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("STALE_PLAN"));
        assertEquals(1, curRev(bid, "BOARD"));
        assertEquals(day(5), copyOf(id));
        assertEquals(200, result(id, "{\"result\":\"SCHEDULED\",\"meeting_date\":\"" + day(8) + "\",\"plan_base_rev\":1}").getResponse().getStatus());
        assertEquals(2, curRev(bid, "BOARD"));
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
            assertEquals(17, b.path("steps").size());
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
