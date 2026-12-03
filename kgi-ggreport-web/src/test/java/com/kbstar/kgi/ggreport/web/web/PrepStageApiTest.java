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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 143 단계 3a — PUT /bidcases/{id}/prep/stages/{step}/hold(개최 여부 3값)와 그 효과(날짜 숨김·plan 409·C4 BOARD_NA·T5 NOT_APPLICABLE).
 * 도우미·시드는 PrepPlanApiTest 를 따른다(영업 윤서준 3361829 = 담당, 김영업 3918264, 영업팀장 5047192·다른 팀장 5640327, 영업부장 2674805, 디자이너 7130526).
 * 테스트 트랜잭션이 하나라 서비스가 던진 409 앞에서 쓴 행은 롤백되지 않는다 — 실패 케이스는 그 앞에서 쓴 것이 없는 순서로만 단언한다.
 * ⚠️ X-Emp-No 는 자기신고 — 업무 규칙을 고정할 뿐 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepStageApiTest {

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

    private String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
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

    private static String buttonOf(String hold) {
        return "TARGET".equals(hold) ? "hold_target" : "NON_TARGET".equals(hold) ? "hold_non_target" : "hold_unknown";
    }

    private static String body(String hold, int base) {
        return "{\"hold_cd\":\"" + hold + "\",\"base_rev\":" + base + "}";
    }

    private MvcResult hold(String emp, String bid, String step, String body, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = put("/bidcases/" + bid + "/prep/stages/" + step + "/hold").contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "" : body).header("X-Emp-No", emp);
        if (screen != null) { b = b.header("X-Screen-Id", screen); }
        if (button != null) { b = b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    /** 정상 머리글(prep_detail + 고른 값에 맞는 버튼)로 담당(윤서준)이 보낸다. */
    private MvcResult hold(String bid, String step, String hold, int base) throws Exception {
        return hold(MEMBER2, bid, step, body(hold, base), "prep_detail", buttonOf(hold));
    }

    private int act(String bid, String action, String outcome, String task) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=? AND TASK_CD=?", bid, action, outcome, task);
    }

    private int rows(String bid) {
        return count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=?", bid);
    }

    private void stageRow(String bid, String step, int rev, String hold, String result, int done, String doneSrc) {
        jdbc.update("INSERT INTO BID_PREP_STAGE (BID_CASE_ID, STEP_CD, REV_NO, CHANGE_CD, HOLD_CD, RESULT_CD, DONE_YN, DONE_SRC, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, ?, 'HOLD', ?, ?, ?, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, step, rev, hold, result, done, doneSrc, MEMBER2, Times.nowIso());
    }

    private void mark(String bid, String col, String mark) {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, mark, Times.todayKst(), MEMBER2, Times.nowIso());
    }

    private static String day(int plus) {
        return LocalDate.parse(Times.todayKst()).plusDays(plus).toString();
    }

    private MvcResult plan(String bid, String step, String date, int base) throws Exception {
        return mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/" + step).contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + date + "\",\"base_rev\":" + base + "}").header("X-Emp-No", MEMBER2)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_set")).andReturn();
    }

    private MvcResult boardPost(String path, String body, String button) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", MEMBER2)
                .header("X-Screen-Id", "board_write").header("X-Button-Id", button)).andReturn();
    }

    private long material(String bid, int year) throws Exception {
        MvcResult r = boardPost("/board-materials", "{\"bid_case_id\":\"" + bid + "\",\"year\":" + year + "}", "create");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        return json(r).path("material_id").asLong();
    }

    private JsonNode planView(String bid) throws Exception {
        return json(mockMvc.perform(get("/bidcases/" + bid + "/prep/plan-dates").header("X-Emp-No", MEMBER2)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_open")).andReturn());
    }

    private String t5State(String bid) throws Exception {
        MvcResult r = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn();
        assertEquals(text(r), 200, r.getResponse().getStatus());
        for (JsonNode t : json(r).path("tasks")) {
            if ("T5".equals(t.path("task_cd").asText())) { return t.path("state").asText(); }
        }
        throw new AssertionError("T5 과제가 없다");
    }

    // ── 저장·감사 ────────────────────────────────────────────────────

    @Test
    public void 담당이_대상_아님을_고르면_표와_감사에_남고_응답에_사번이_없다() throws Exception {
        String bid = opened(INST);
        MvcResult r = hold(bid, "FIN_COMMITTEE", "NON_TARGET", 0);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertEquals("NON_TARGET", b.path("hold_cd").asText());
        assertEquals(1, b.path("rev_no").asInt());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='FIN_COMMITTEE' AND REV_NO=1 AND CHANGE_CD='HOLD'"
                + " AND HOLD_CD='NON_TARGET' AND SCREEN_ID='prep_detail' AND BUTTON_ID='hold_non_target' AND UI_VALID=1 AND EMP_VERIFIED=0", bid));
        assertEquals(1, act(bid, "STAGE_HOLD", "OK", "ST_FIN_COMMITTEE"));
        assertFalse("응답에 사번이 없다", text(r).contains(MEMBER2));
        assertFalse("응답에 이름이 없다", text(r).contains("윤서준"));
    }

    @Test
    public void 세_단계_모두_저장되고_TASK_CD는_ST_단계다() throws Exception {
        String bid = opened(INST);
        for (String s : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD"}) {
            assertEquals(s, 200, hold(bid, s, "TARGET", 0).getResponse().getStatus());
            assertEquals(s, 1, act(bid, "STAGE_HOLD", "OK", "ST_" + s));
        }
        assertEquals(3, rows(bid));
    }

    @Test
    public void 같은_값은_저장하지_않고_STAGE_SAME_개정이_없을_때의_추정값도_같은_값이다() throws Exception {
        String bid = opened(INST);
        MvcResult unknown = hold(bid, "BIZ_COMMITTEE", "UNKNOWN", 0);   // 아무 기록 없음 → 추정 UNKNOWN
        assertEquals(text(unknown), 200, unknown.getResponse().getStatus());
        assertFalse(json(unknown).path("saved").asBoolean());
        assertEquals(0, rows(bid));
        assertEquals(1, act(bid, "STAGE_SAME", "OK", "ST_BIZ_COMMITTEE"));
        assertEquals(200, hold(bid, "BIZ_COMMITTEE", "TARGET", 0).getResponse().getStatus());
        MvcResult same = hold(bid, "BIZ_COMMITTEE", "TARGET", 1);
        assertEquals(200, same.getResponse().getStatus());
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(1, rows(bid));
        assertEquals(2, act(bid, "STAGE_SAME", "OK", "ST_BIZ_COMMITTEE"));
    }

    @Test
    public void base_rev가_현재_개정과_다르면_409_STALE_STAGE이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        MvcResult stale = hold(bid, "FIN_COMMITTEE", "TARGET", 3);
        assertEquals(409, stale.getResponse().getStatus());
        assertTrue(text(stale).contains("STALE_STAGE"));
        assertEquals(0, rows(bid));
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "TARGET", 0).getResponse().getStatus());
        MvcResult again = hold(bid, "FIN_COMMITTEE", "NON_TARGET", 0);   // 이미 rev 1
        assertEquals(409, again.getResponse().getStatus());
        assertTrue(text(again).contains("STALE_STAGE"));
        assertEquals(1, rows(bid));
        assertEquals("낡은 개정 두 번 모두 BLOCKED 감사", 2, act(bid, "STAGE_HOLD", "BLOCKED", "ST_FIN_COMMITTEE"));
    }

    @Test
    public void 값이_틀리면_400_모르는_단계는_404_입력값을_되풀이하지_않는다() throws Exception {
        String bid = opened(INST);
        MvcResult bad = hold(MEMBER2, bid, "FIN_COMMITTEE", "{\"hold_cd\":\"zzz-secret\",\"base_rev\":0}", "prep_detail", "hold_target");
        assertEquals(400, bad.getResponse().getStatus());
        assertFalse(text(bad), text(bad).contains("zzz-secret"));
        assertEquals(400, hold(MEMBER2, bid, "FIN_COMMITTEE", "{\"hold_cd\":\"TARGET\"}", "prep_detail", "hold_target").getResponse().getStatus());
        assertEquals(400, hold(MEMBER2, bid, "FIN_COMMITTEE", "{\"hold_cd\":\"target\",\"base_rev\":0}", "prep_detail", "hold_target").getResponse().getStatus());
        for (String s : new String[]{"PROFIT", "BOARD_AUDIT", "XYZ", "START"}) {
            assertEquals(s, 404, hold(bid, s, "TARGET", 0).getResponse().getStatus());
        }
        assertEquals(0, rows(bid));
    }

    // ── 관문(C2·C3) ──────────────────────────────────────────────────

    @Test
    public void 머리글이_없거나_틀리면_관문_앞에서_400_UI_ID_REQUIRED_감사_INVALID_한_줄_표_0행() throws Exception {
        String bid = opened(INST);
        MvcResult none = hold(MEMBER2, bid, "FIN_COMMITTEE", body("TARGET", 0), null, null);
        assertEquals(400, none.getResponse().getStatus());
        assertTrue(text(none).contains("UI_ID_REQUIRED"));
        assertEquals(1, act(bid, "STAGE_HOLD", "INVALID", "ST_FIN_COMMITTEE"));
        MvcResult wrong = hold(MEMBER2, bid, "FIN_COMMITTEE", body("TARGET", 0), "prep_detail", "plan_set");   // 다른 끝점의 버튼
        assertEquals(400, wrong.getResponse().getStatus());
        assertEquals(2, act(bid, "STAGE_HOLD", "INVALID", "ST_FIN_COMMITTEE"));
        assertEquals(400, hold(MEMBER2, bid, "BOARD", body("TARGET", 0), "prep_list", "hold_target").getResponse().getStatus());   // 다른 화면
        assertEquals(0, rows(bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='STAGE_HOLD' AND OUTCOME='OK'", bid));
    }

    @Test
    public void 담당이_아니거나_영업_밖이거나_없는_건이면_같은_403이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        String first = null;
        for (String emp : new String[]{MEMBER, LEAD, LEAD2, HEAD, DESIGNER}) {
            MvcResult r = hold(emp, bid, "FIN_COMMITTEE", body("TARGET", 0), "prep_detail", "hold_target");
            assertEquals(emp, 403, r.getResponse().getStatus());
            if (first == null) { first = text(r); }
            assertEquals("같은 응답", first, text(r));
        }
        MvcResult none = hold(MEMBER2, "NO-SUCH-CASE", "FIN_COMMITTEE", body("TARGET", 0), "prep_detail", "hold_target");
        assertEquals(403, none.getResponse().getStatus());
        assertEquals("없는 건도 같은 응답", first, text(none));
        assertEquals(0, rows(bid));
        assertTrue(act(bid, "STAGE_HOLD", "DENIED", "ST_FIN_COMMITTEE") >= 4);
    }

    @Test
    public void 건_상태가_바뀌었으면_409_STATE_CHANGED() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE BID_PREP SET STATE_CD = ? WHERE BID_CASE_ID = ?", "CONFIRMED", bid);
        MvcResult r = hold(bid, "FIN_COMMITTEE", "TARGET", 0);
        assertEquals(409, r.getResponse().getStatus());
        assertTrue(text(r).contains("STATE_CHANGED"));
        assertEquals(0, rows(bid));
    }

    @Test
    public void 끝난_건은_읽기만_409_CASE_CLOSED() throws Exception {
        String bid = opened(INST);
        mark(bid, "RESULT", "LOST");
        for (String s : new String[]{"BOARD", "FIN_COMMITTEE"}) {
            MvcResult r = hold(bid, s, "TARGET", 0);
            assertEquals(s, 409, r.getResponse().getStatus());
            assertTrue(text(r).contains("CASE_CLOSED"));
        }
        assertEquals(0, rows(bid));
    }

    // ── C1 — 이사회 비대상 진입·이탈은 IN_PROGRESS 만 ───────────────────

    @Test
    public void 이사회_대상_아님은_승인_요청_뒤에는_409_PLAN_LOCKED_위원회는_그대로_200() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE BID_PREP SET STATE_CD = ? WHERE BID_CASE_ID = ?", "APPROVAL_PENDING", bid);
        MvcResult board = hold(bid, "BOARD", "NON_TARGET", 0);
        assertEquals(409, board.getResponse().getStatus());
        assertTrue(text(board).contains("PLAN_LOCKED"));
        assertEquals(0, rows(bid));
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "NON_TARGET", 0).getResponse().getStatus());
        // 이사회의 대상 ↔ 모름 은 비대상이 얽히지 않으므로 승인 중에도 된다
        assertEquals(200, hold(bid, "BOARD", "TARGET", 0).getResponse().getStatus());
        assertEquals(2, rows(bid));
    }

    @Test
    public void 이사회가_이미_대상_아님이면_나오는_것도_승인_요청_뒤에는_409_PLAN_LOCKED() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, "BOARD", "NON_TARGET", 0).getResponse().getStatus());   // IN_PROGRESS 에서 들어감
        jdbc.update("UPDATE BID_PREP SET STATE_CD = ? WHERE BID_CASE_ID = ?", "APPROVAL_PENDING", bid);
        MvcResult r = hold(bid, "BOARD", "TARGET", 1);
        assertEquals(409, r.getResponse().getStatus());
        assertTrue(text(r).contains("PLAN_LOCKED"));
        assertEquals(1, rows(bid));
    }

    // ── 바꾸기 규칙 ──────────────────────────────────────────────────

    @Test
    public void 이사회_자료가_작성_중이면_대상_아님은_409_BOARD_DOC_DRAFT_결재_중이면_IN_FLIGHT() throws Exception {
        String bid = opened(INST);
        material(bid, 2026);   // 상태 PREP
        MvcResult draft = hold(bid, "BOARD", "NON_TARGET", 0);
        assertEquals(409, draft.getResponse().getStatus());
        assertTrue(text(draft).contains("BOARD_DOC_DRAFT"));
        jdbc.update("UPDATE BOARD_MATERIAL SET STATUS_CD='DRAFT' WHERE BID_CASE_ID=?", bid);
        assertTrue(text(hold(bid, "BOARD", "NON_TARGET", 0)).contains("BOARD_DOC_DRAFT"));
        jdbc.update("UPDATE BOARD_MATERIAL SET STATUS_CD='SUBMITTED' WHERE BID_CASE_ID=?", bid);
        MvcResult sub = hold(bid, "BOARD", "NON_TARGET", 0);
        assertEquals(409, sub.getResponse().getStatus());
        assertTrue(text(sub).contains("BOARD_DOC_IN_FLIGHT"));
        assertEquals(0, rows(bid));
    }

    @Test
    public void 위원회_결과가_있으면_대상_아님은_409_COMMITTEE_RESULT_SET() throws Exception {
        String bid = opened(INST);
        stageRow(bid, "FIN_COMMITTEE", 1, "TARGET", "PASSED", 0, null);
        MvcResult r = hold(bid, "FIN_COMMITTEE", "NON_TARGET", 1);
        assertEquals(409, r.getResponse().getStatus());
        assertTrue(text(r).contains("COMMITTEE_RESULT_SET"));
        assertEquals(1, rows(bid));
        // 결과가 있으면 '아직 모름'도 안 된다
        assertTrue(text(hold(bid, "FIN_COMMITTEE", "UNKNOWN", 1)).contains("HAS_RECORDS"));
    }

    @Test
    public void 대상_아님에서_대상으로는_늘_되고_이어받은_기록이_그대로다() throws Exception {
        String bid = opened(INST);
        stageRow(bid, "BIZ_COMMITTEE", 1, "TARGET", null, 0, null);
        assertEquals(200, hold(bid, "BIZ_COMMITTEE", "NON_TARGET", 1).getResponse().getStatus());
        MvcResult back = hold(bid, "BIZ_COMMITTEE", "TARGET", 2);
        assertEquals(text(back), 200, back.getResponse().getStatus());
        assertEquals(3, json(back).path("rev_no").asInt());
        assertEquals(3, rows(bid));
    }

    @Test
    public void 결과_확인_완료_기록이_있으면_아직_모름은_409_HAS_RECORDS() throws Exception {
        String bid = opened(INST);
        stageRow(bid, "BIZ_COMMITTEE", 1, "TARGET", null, 1, "NEXT");
        MvcResult r = hold(bid, "BIZ_COMMITTEE", "UNKNOWN", 1);
        assertEquals(409, r.getResponse().getStatus());
        assertTrue(text(r).contains("HAS_RECORDS"));
        assertEquals(1, rows(bid));
    }

    @Test
    public void 개정이_없을_때_옛_완료는_추정값으로_이어받는다_첫_쓰기가_완료를_지우지_않는다() throws Exception {
        String bid = opened(INST);
        mark(bid, "FIN_COMMITTEE", "DONE");   // 옛 손 칸 완료 → 추정 TARGET + 완료(LEGACY)
        MvcResult unknown = hold(bid, "FIN_COMMITTEE", "UNKNOWN", 0);
        assertEquals(409, unknown.getResponse().getStatus());
        assertTrue(text(unknown).contains("HAS_RECORDS"));
        assertEquals(0, rows(bid));
        assertTrue("추정 TARGET 과 같은 값은 저장하지 않는다", !json(hold(bid, "FIN_COMMITTEE", "TARGET", 0)).path("saved").asBoolean());
        MvcResult r = hold(bid, "FIN_COMMITTEE", "NON_TARGET", 0);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='FIN_COMMITTEE' AND REV_NO=1 AND DONE_YN=1 AND DONE_SRC='LEGACY'", bid));
    }

    @Test
    public void 옛_칸이_대상_아님이면_추정은_NON_TARGET이라_같은_값은_저장하지_않는다() throws Exception {
        String bid = opened(INST);
        mark(bid, "BIZ_COMMITTEE", "NA");
        MvcResult same = hold(bid, "BIZ_COMMITTEE", "NON_TARGET", 0);
        assertEquals(200, same.getResponse().getStatus());
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(0, rows(bid));
        assertEquals(200, hold(bid, "BIZ_COMMITTEE", "TARGET", 0).getResponse().getStatus());
        assertEquals(1, rows(bid));
    }

    // ── 효과 ─────────────────────────────────────────────────────────

    @Test
    public void 대상_아님이면_날짜를_내지_않고_대상으로_돌리면_다시_나온다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, plan(bid, "BOARD", day(5), 0).getResponse().getStatus());
        assertEquals(day(5), planView(bid).path("board_meeting_date").asText());
        assertEquals(200, hold(bid, "BOARD", "NON_TARGET", 0).getResponse().getStatus());
        JsonNode v = planView(bid);
        assertTrue("대상 아님이면 이사회 날짜가 없다", v.path("board_meeting_date").isNull());
        for (JsonNode s : v.path("steps")) {
            if ("BOARD".equals(s.path("step_cd").asText())) { assertTrue(s.path("plan_date").isNull()); assertFalse(s.path("tbd").asBoolean()); }
        }
        assertEquals(200, hold(bid, "BOARD", "TARGET", 1).getResponse().getStatus());
        assertEquals(day(5), planView(bid).path("board_meeting_date").asText());
    }

    @Test
    public void 대상_아님_단계에_날짜_PUT은_409_STAGE_NON_TARGET_대상으로_돌리면_저장된다() throws Exception {
        String bid = opened(INST);
        for (String s : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD"}) {
            assertEquals(s, 200, hold(bid, s, "NON_TARGET", 0).getResponse().getStatus());
            MvcResult r = plan(bid, s, day(5), 0);
            assertEquals(s, 409, r.getResponse().getStatus());
            assertTrue(text(r).contains("STAGE_NON_TARGET"));
            assertEquals(s, 200, hold(bid, s, "TARGET", 1).getResponse().getStatus());
            assertEquals(s, 200, plan(bid, s, day(5), 0).getResponse().getStatus());
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND PLAN_DATE IS NULL", bid));
    }

    @Test
    public void 이사회가_대상_아님이면_자료_만들기와_제출은_409_BOARD_NA() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, "BOARD", "NON_TARGET", 0).getResponse().getStatus());
        MvcResult create = boardPost("/board-materials", "{\"bid_case_id\":\"" + bid + "\",\"year\":2026}", "create");
        assertEquals(409, create.getResponse().getStatus());
        assertTrue(text(create).contains("BOARD_NA"));
        assertEquals(0, count("SELECT COUNT(*) FROM BOARD_MATERIAL WHERE BID_CASE_ID=?", bid));
        // 대상으로 돌리면 만들 수 있고, 제출은 그 뒤 다시 대상 아님이 된 경우(직접 기록)에 막힌다
        assertEquals(200, hold(bid, "BOARD", "TARGET", 1).getResponse().getStatus());
        long id = material(bid, 2026);
        stageRow(bid, "BOARD", 3, "NON_TARGET", null, 0, null);   // 자료가 이미 있는 상태에서 다른 경로로 대상 아님이 기록된 경합
        MvcResult sub = boardPost("/board-materials/" + id + "/submit", "{}", "submit");
        assertEquals(409, sub.getResponse().getStatus());
        assertTrue(text(sub).contains("BOARD_NA"));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='BOARD_SUBMIT'"));
    }

    @Test
    public void 이사회가_대상_아님이고_T5가_미완료면_T5는_NOT_APPLICABLE_아니면_그_전_판정이다() throws Exception {
        String bid = opened(INST);
        String before = t5State(bid);
        assertNotEquals("NOT_APPLICABLE", before);
        assertEquals(200, hold(bid, "BOARD", "NON_TARGET", 0).getResponse().getStatus());
        assertEquals("NOT_APPLICABLE", t5State(bid));
        assertEquals(200, hold(bid, "BOARD", "TARGET", 1).getResponse().getStatus());
        assertEquals(before, t5State(bid));
        assertEquals("위원회 대상 아님은 T5 에 영향이 없다", before, t5StateAfter(bid));
    }

    private String t5StateAfter(String bid) throws Exception {
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "NON_TARGET", 0).getResponse().getStatus());
        return t5State(bid);
    }

    @Test
    public void T5_완료_사실이_있으면_대상_아님이어도_완료가_이긴다() throws Exception {
        String bid = opened(INST);
        long id = material(bid, 2026);
        jdbc.update("UPDATE BOARD_MATERIAL SET STATUS_CD='CONFIRMED', CONFIRMED_SNAP=1, CONFIRMED_BY=?, CONFIRMED_AT=? WHERE MATERIAL_ID=?",
                LEAD, "2026-11-10T09:00:00+09:00", id);
        stageRow(bid, "BOARD", 1, "NON_TARGET", null, 0, null);   // 확정 자료가 있는데 비대상(옛 경로·경합) — 사실이 이긴다
        assertNotEquals("NOT_APPLICABLE", t5State(bid));
    }

    // ── 크기 상한(security P1-2) ─────────────────────────────────────

    @Test
    public void 본문이_16KB를_넘으면_413이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        StringBuilder pad = new StringBuilder("{\"hold_cd\":\"TARGET\",\"base_rev\":0,\"pad\":\"");
        for (int i = 0; i < 17 * 1024; i++) { pad.append('a'); }
        pad.append("\"}");
        MvcResult r = hold(MEMBER2, bid, "FIN_COMMITTEE", pad.toString(), "prep_detail", "hold_target");
        assertEquals(413, r.getResponse().getStatus());
        assertEquals(0, rows(bid));
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "TARGET", 0).getResponse().getStatus());
    }
}
