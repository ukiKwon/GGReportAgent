package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 143 단계 3a — PUT /bidcases/{id}/prep/stages/{step}/hold(개최 여부 3값)와 그 효과(날짜 숨김·plan 409·C4 BOARD_NA·T5 NOT_APPLICABLE).
 * 도우미·시드는 PrepPlanApiTest 를 따른다(영업 윤서준 3361829 = 담당, 1대리 3918264, 영업팀장 5047192·다른 팀장 5640327, 영업부장 2674805, 디자이너 7130526).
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
    @Autowired private org.mybatis.spring.SqlSessionTemplate sqlSession;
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

    /** 12-11 (10)-5 — 저장본 버전을 흉내 낸다(JDBC). MyBatis 1차 캐시를 비운다. */
    private void setSnap(long id, int snap) {
        jdbc.update("UPDATE BOARD_MATERIAL SET CUR_SNAP=? WHERE MATERIAL_ID=?", snap, id);
        sqlSession.clearCache();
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

    @Test
    public void 금리승인_협의대상_저장과_동시수정_검사_및_다음_개정_유지() throws Exception {
        String bid = opened(INST);
        String url = "/bidcases/" + bid + "/prep/stages/FIN_COMMITTEE/consultation";
        MvcResult invalid = consultation(url, "OTHER", 0);
        assertEquals(400, invalid.getResponse().getStatus());
        MvcResult saved = consultation(url, "SUB_ALCO", 0);
        assertEquals(text(saved), 200, saved.getResponse().getStatus());
        assertEquals(1, act(bid, "STAGE_CONSULT", "OK", "ST_FIN_COMMITTEE"));
        assertEquals(409, consultation(url, "LEAD_DEPT", 0).getResponse().getStatus());
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "TARGET", 1).getResponse().getStatus());
        MvcResult detail = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn();
        assertEquals("SUB_ALCO", json(detail).path("stages").path("FIN_COMMITTEE").path("consultation_cd").asText());
    }

    private MvcResult consultation(String url, String choice, int rev) throws Exception {
        return mockMvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                .content("{\"consultation_cd\":\"" + choice + "\",\"base_rev\":" + rev + "}")
                .header("X-Emp-No", MEMBER2).header("X-Screen-Id", "prep_detail")
                .header("X-Button-Id", "consultation_save")).andReturn();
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
    public void 이사회_자료가_결재_중이면_대상_아님은_409_BOARD_DOC_IN_FLIGHT_작성_중이면_통과() throws Exception {
        String bid = opened(INST);
        setSnap(material(bid, 2026), 1);   // 상태 PREP + 저장본 있음
        jdbc.update("UPDATE BOARD_MATERIAL SET STATUS_CD='SUBMITTED' WHERE BID_CASE_ID=?", bid);
        MvcResult sub = hold(bid, "BOARD", "NON_TARGET", 0);
        assertEquals(409, sub.getResponse().getStatus());
        assertTrue(text(sub).contains("BOARD_DOC_IN_FLIGHT"));
        assertEquals(0, rows(bid));
        jdbc.update("UPDATE BOARD_MATERIAL SET STATUS_CD='DRAFT' WHERE BID_CASE_ID=?", bid);
        MvcResult draft = hold(bid, "BOARD", "NON_TARGET", 0);
        assertEquals(text(draft), 200, draft.getResponse().getStatus());
        assertEquals(1, rows(bid));
    }

    @Test
    public void 비대상으로_바꿔도_작성_중_자료는_그대로_남고_되돌리면_이어진다() throws Exception {
        String bid = opened(INST);
        setSnap(material(bid, 2026), 1);   // 상태 PREP + 저장본 1
        MvcResult off = hold(bid, "BOARD", "NON_TARGET", 0);
        assertEquals(text(off), 200, off.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MATERIAL WHERE BID_CASE_ID=?", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MATERIAL WHERE BID_CASE_ID=? AND STATUS_CD='PREP' AND CUR_SNAP=1", bid));
        MvcResult on = hold(bid, "BOARD", "TARGET", 1);
        assertEquals(text(on), 200, on.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MATERIAL WHERE BID_CASE_ID=? AND STATUS_CD='PREP' AND CUR_SNAP=1", bid));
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

    // ── 단계 4: mat-check · 위원회 result · done · 첨부 · 상세 stages ─────────

    private MvcResult send(boolean isPost, String bid, String step, String sub, String emp, String body, String screen, String button) throws Exception {
        String path = "/bidcases/" + bid + "/prep/stages/" + step + "/" + sub;
        MockHttpServletRequestBuilder b = (isPost ? post(path) : put(path)).contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "" : body).header("X-Emp-No", emp);
        if (screen != null) { b = b.header("X-Screen-Id", screen); }
        if (button != null) { b = b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private static String resBody(String result, String agenda, String date, int base) {
        StringBuilder s = new StringBuilder("{\"result_cd\":").append(result == null ? "null" : "\"" + result + "\"");
        if (agenda != null) { s.append(",\"agenda_no\":\"").append(agenda).append("\""); }
        if (date != null) { s.append(",\"meeting_date\":\"").append(date).append("\""); }
        return s.append(",\"base_rev\":").append(base).append("}").toString();
    }

    private MvcResult res(String bid, String step, String result, String agenda, String date, int base) throws Exception {
        return send(false, bid, step, "result", MEMBER2, resBody(result, agenda, date, base), "prep_detail", "result_save");
    }

    private MvcResult matChk(String bid, long mat, int snap, int base) throws Exception {
        return send(false, bid, "BOARD", "mat-check", MEMBER2,
                "{\"material_id\":" + mat + ",\"snap_no\":" + snap + ",\"base_rev\":" + base + "}", "prep_detail", "mat_check");
    }

    private MvcResult doneCall(String bid, String step, int base) throws Exception {
        return send(true, bid, step, "done", MEMBER2, "{\"base_rev\":" + base + "}", "prep_detail", "stage_next");
    }

    private MvcResult planTbd(String bid, String step, int base) throws Exception {
        return mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/" + step).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tbd\":true,\"base_rev\":" + base + "}").header("X-Emp-No", MEMBER2)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_set")).andReturn();
    }

    private JsonNode stageOf(String bid, String step) throws Exception {
        MvcResult r = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn();
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r).path("stages").path(step);
    }

    private int curSnap(long id) {
        return count("SELECT CUR_SNAP FROM BOARD_MATERIAL WHERE MATERIAL_ID=?", id);
    }

    private static byte[] docx(String paragraph) throws Exception {
        try (XWPFDocument d = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            d.createParagraph().createRun().setText(paragraph);
            d.write(out);
            return out.toByteArray();
        }
    }

    private MvcResult upload(String bid, String kind) throws Exception {
        return mockMvc.perform(multipart("/bidcases/" + bid + "/prep/attachments")
                .file(new MockMultipartFile("file", "a.docx", "application/octet-stream", docx("가상 설명")))
                .param("task_cd", kind).header("X-Emp-No", MEMBER2)).andReturn();
    }

    @Test
    public void mat_check_정상은_개정과_감사를_남기고_같은_값은_저장하지_않는다() throws Exception {
        String bid = opened(INST);
        long id = material(bid, 2026);
        setSnap(id, 1);   // 12-11 (10)-5 — 저장본이 있어야 확인
        int snap = curSnap(id);
        MvcResult r = matChk(bid, id, snap, 0);   // 자료가 있으면 추정 TARGET
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("saved").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='BOARD' AND REV_NO=1 AND CHANGE_CD='MAT_CHECK'"
                + " AND HOLD_CD='TARGET' AND MAT_ID=? AND MAT_SNAP_NO=? AND BUTTON_ID='mat_check' AND UI_VALID=1", bid, id, snap));
        assertEquals(1, act(bid, "STAGE_MATCHK", "OK", "ST_BOARD"));
        assertFalse("응답에 사번이 없다", text(r).contains(MEMBER2));
        assertTrue(stageOf(bid, "BOARD").path("sections").path("mat_check").asBoolean());
        MvcResult same = matChk(bid, id, snap, 1);
        assertEquals(200, same.getResponse().getStatus());
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=?", bid));
        assertEquals(1, act(bid, "STAGE_SAME", "OK", "ST_BOARD"));
        MvcResult stale = matChk(bid, id, snap, 0);   // 이미 rev 1
        assertEquals(409, stale.getResponse().getStatus());
        assertTrue(text(stale).contains("STALE_STAGE"));
    }

    @Test
    public void mat_check_다른_건_자료는_400_낡은_snap은_409_대상_아님은_409() throws Exception {
        String bid = opened(INST);
        String other = opened("dobong");
        long mine = material(bid, 2026);
        long theirs = material(other, 2026);
        MvcResult wrong = matChk(bid, theirs, curSnap(theirs), 0);   // 자료가 있으면 추정 TARGET(개정 0)
        assertEquals(400, wrong.getResponse().getStatus());
        assertTrue(text(wrong).contains("BAD_MATERIAL"));
        jdbc.update("UPDATE BOARD_MATERIAL SET CUR_SNAP=3 WHERE MATERIAL_ID=?", mine);
        MvcResult old = matChk(bid, mine, 1, 0);   // 현재 버전은 3
        assertEquals(409, old.getResponse().getStatus());
        assertTrue(text(old).contains("STALE_MATERIAL"));
        assertEquals(400, send(false, bid, "BOARD", "mat-check", MEMBER2, "{\"base_rev\":0}", "prep_detail", "mat_check").getResponse().getStatus());
        assertEquals(0, rows(bid));
        assertEquals(404, send(false, bid, "FIN_COMMITTEE", "mat-check", MEMBER2, "{\"material_id\":" + mine + ",\"snap_no\":3,\"base_rev\":0}",
                "prep_detail", "mat_check").getResponse().getStatus());
    }

    // ── 12-11 (10)-5 — 저장본(버전 1 이상)만 확인 ──────────────────────

    @Test
    public void M1_저장본_없는_자료_확인은_409_MATERIAL_NOT_SAVED() throws Exception {
        String bid = opened(INST);
        long id = material(bid, 2026);
        setSnap(id, 0);
        MvcResult r = matChk(bid, id, 0, 0);
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertTrue(text(r).contains("MATERIAL_NOT_SAVED"));
        assertEquals(0, rows(bid));
        JsonNode board = stageOf(bid, "BOARD");
        assertFalse(board.path("sections").path("mat_check").asBoolean());
        assertFalse(board.path("mat_check_stale").asBoolean());
    }

    @Test
    public void M2_저장본_없는_작성_전_자료는_대상_아님을_막지_않는다() throws Exception {
        String bid = opened(INST);
        setSnap(material(bid, 2026), 0);
        assertTrue(stageOf(bid, "BOARD").path("block_non_target").isNull());
        MvcResult r = hold(bid, "BOARD", "NON_TARGET", 0);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(stageOf(bid, "BOARD").path("block_non_target").isNull());
    }

    @Test
    public void M3_확인은_버전에_묶여_새_버전이_저장되면_다시_확인한다() throws Exception {
        String bid = opened(INST);
        long id = material(bid, 2026);
        setSnap(id, 1);
        assertEquals(200, matChk(bid, id, 1, 0).getResponse().getStatus());
        setSnap(id, 2);
        JsonNode board = stageOf(bid, "BOARD");
        assertFalse(board.path("sections").path("mat_check").asBoolean());
        assertTrue(board.path("mat_check_stale").asBoolean());
        MvcResult again = matChk(bid, id, 2, 1);
        assertEquals(text(again), 200, again.getResponse().getStatus());
        assertTrue(stageOf(bid, "BOARD").path("sections").path("mat_check").asBoolean());
    }

    @Test
    public void M4_옛_버전_0_확인_기록은_확인_전이고_바뀜이_아니다() throws Exception {
        String bid = opened(INST);
        long id = material(bid, 2026);
        setSnap(id, 0);
        stageRow(bid, "BOARD", 1, "TARGET", null, 0, null);
        jdbc.update("UPDATE BID_PREP_STAGE SET MAT_ID=?, MAT_SNAP_NO=0 WHERE BID_CASE_ID=? AND STEP_CD='BOARD'", id, bid);
        sqlSession.clearCache();
        JsonNode board = stageOf(bid, "BOARD");
        assertFalse(board.path("sections").path("mat_check").asBoolean());
        assertFalse(board.path("mat_check_stale").asBoolean());
    }

    @Test
    public void mat_check_대상_아님이면_자료가_맞아도_409() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, "BOARD", "NON_TARGET", 0).getResponse().getStatus());
        MvcResult nt = matChk(bid, 1L, 1, 1);
        assertEquals(409, nt.getResponse().getStatus());
        assertTrue(text(nt).contains("STAGE_NON_TARGET"));
        assertEquals(1, rows(bid));
    }

    @Test
    public void 위원회_결과는_날짜_없이_저장되고_plan을_덮지_않는다_같은_값은_저장하지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "TARGET", 0).getResponse().getStatus());
        assertEquals(200, plan(bid, "FIN_COMMITTEE", day(5), 0).getResponse().getStatus());
        MvcResult r = res(bid, "FIN_COMMITTEE", "PASSED", "제12호", day(6), 1);   // meeting_date 는 읽지 않는다(사용자 12-05)
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertEquals(2, b.path("rev_no").asInt());
        assertEquals("PASSED", b.path("stage").path("result").path("result_cd").asText());
        assertEquals(day(5), b.path("stage").path("meeting").path("date").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='FIN_COMMITTEE' AND REV_NO=2 AND CHANGE_CD='RESULT'"
                + " AND RESULT_CD='PASSED' AND AGENDA_NO='제12호' AND BUTTON_ID='result_save'", bid));
        assertEquals("plan 개정 없음", 1, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD='FIN_COMMITTEE'", bid));
        assertEquals(1, act(bid, "STAGE_RESULT", "OK", "ST_FIN_COMMITTEE"));
        assertFalse("응답에 사번이 없다", text(r).contains(MEMBER2));
        MvcResult same = res(bid, "FIN_COMMITTEE", "PASSED", "제12호", null, 2);
        assertEquals(text(same), 200, same.getResponse().getStatus());
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(2, rows(bid));   // hold rev 1 + result rev 2
        assertEquals(1, act(bid, "STAGE_SAME", "OK", "ST_FIN_COMMITTEE"));
        assertEquals("결과가 있어도 개최일은 구획 1 에서 고친다", 200, plan(bid, "FIN_COMMITTEE", day(9), 1).getResponse().getStatus());
        assertTrue(text(hold(bid, "FIN_COMMITTEE", "NON_TARGET", 2)).contains("COMMITTEE_RESULT_SET"));
    }

    @Test
    public void 위원회_결과_지우기는_개정을_더하고_결과가_없는_상태가_된다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, "BIZ_COMMITTEE", "TARGET", 0).getResponse().getStatus());
        assertEquals(200, plan(bid, "BIZ_COMMITTEE", day(5), 0).getResponse().getStatus());
        assertEquals(200, res(bid, "BIZ_COMMITTEE", "REJECTED", null, null, 1).getResponse().getStatus());
        MvcResult clear = res(bid, "BIZ_COMMITTEE", "", null, null, 2);
        assertEquals(text(clear), 200, clear.getResponse().getStatus());
        assertTrue(json(clear).path("saved").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='BIZ_COMMITTEE' AND REV_NO=3 AND RESULT_CD IS NULL", bid));
        assertTrue(stageOf(bid, "BIZ_COMMITTEE").path("result").path("result_cd").isNull());
        assertEquals(200, plan(bid, "BIZ_COMMITTEE", day(7), 1).getResponse().getStatus());   // 결과가 없으니 다시 날짜를 고칠 수 있다
    }

    @Test
    public void 위원회_결과_입력_검증_소문자_의안번호_날짜는_받지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, "BIZ_COMMITTEE", "TARGET", 0).getResponse().getStatus());
        for (String bad : new String[]{"passed", "SCHEDULED", "zzz-secret"}) {
            MvcResult r = res(bid, "BIZ_COMMITTEE", bad, null, null, 1);
            assertEquals(bad, 400, r.getResponse().getStatus());
            assertFalse(text(r), text(r).contains("zzz-secret"));
        }
        StringBuilder long31 = new StringBuilder();
        for (int i = 0; i < 31; i++) { long31.append('a'); }
        assertEquals(400, res(bid, "BIZ_COMMITTEE", "PASSED", long31.toString(), null, 1).getResponse().getStatus());
        MvcResult pii = res(bid, "BIZ_COMMITTEE", "PASSED", "900101-1234567", null, 1);   // 가상 주민번호 모양
        assertEquals(422, pii.getResponse().getStatus());
        assertFalse(text(pii), text(pii).contains("900101"));
        assertEquals(400, res(bid, "BIZ_COMMITTEE", "PASSED", "a\\tb", null, 1).getResponse().getStatus());   // 제어문자(탭)
        assertEquals(404, res(bid, "BOARD", "PASSED", null, null, 0).getResponse().getStatus());   // 이사회 결과는 자료 화면 몫
        assertEquals("거절된 요청은 아무것도 쓰지 않았다", 1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=?", bid));
        MvcResult ok = res(bid, "BIZ_COMMITTEE", "PASSED", null, "2026-13-45", 1);   // 개최일이 없어도 결과는 저장된다·날짜 칸은 읽지 않는다(사용자 12-05)
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        assertEquals("plan 을 만들지 않는다", 0, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD='BIZ_COMMITTEE'", bid));
    }

    @Test
    public void 결과는_대상일_때만_아직_모름과_대상_아님은_409() throws Exception {
        String bid = opened(INST);
        MvcResult unknown = res(bid, "FIN_COMMITTEE", "PASSED", null, day(5), 0);
        assertEquals(409, unknown.getResponse().getStatus());
        assertTrue(text(unknown).contains("HOLD_UNKNOWN"));
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "NON_TARGET", 0).getResponse().getStatus());
        MvcResult nt = res(bid, "FIN_COMMITTEE", "PASSED", null, day(5), 1);
        assertEquals(409, nt.getResponse().getStatus());
        assertTrue(text(nt).contains("STAGE_NON_TARGET"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=?", bid));
    }

    // 위원회 done 흐름(SECTIONS_OPEN·DONE·같은 값·done_stale)은 사용자 12-05 규칙(개최일 + 승인안)으로 PrepCmtSheetApiTest 의 T3 에서 두 위원회 모두 시험한다.

    @Test
    public void 이사회_done은_구획_넷이_끝나야_하고_모두_끝나면_저장된다() throws Exception {
        String bid = opened(INST);
        long id = material(bid, 2026);   // 자료가 있으면 추정 TARGET(개정 0)
        setSnap(id, 1);   // 12-11 (10)-5 — 저장본이 있어야 확인
        MvcResult open = doneCall(bid, "BOARD", 0);
        assertEquals(409, open.getResponse().getStatus());
        assertTrue(text(open).contains("SECTIONS_OPEN"));
        assertTrue(text(open).contains("mat_check"));
        assertEquals(200, plan(bid, "BOARD", day(5), 0).getResponse().getStatus());
        assertEquals(200, matChk(bid, id, curSnap(id), 0).getResponse().getStatus());   // rev 1
        jdbc.update("UPDATE BOARD_MATERIAL SET STATUS_CD='CONFIRMED', RESULT_CD='PASSED', CONFIRMED_SNAP=1, CONFIRMED_BY=?, CONFIRMED_AT=? WHERE MATERIAL_ID=?",
                LEAD, "2026-11-10T09:00:00+09:00", id);
        for (String c : new String[]{"BOARD_SECRETARIAT", "BOARD_AUDIT", "BOARD_MONITOR", "BOARD_COMPLIANCE"}) { mark(bid, c, "DONE"); }
        MvcResult ok = doneCall(bid, "BOARD", 1);
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        assertEquals("DONE", stageOf(bid, "BOARD").path("state").asText());
    }

    @Test
    public void 머리글이_없거나_다른_버튼이면_구획_끝점도_관문_앞에서_400_표_0행() throws Exception {
        String bid = opened(INST);
        long id = material(bid, 2026);
        MvcResult none = send(false, bid, "FIN_COMMITTEE", "result", MEMBER2, resBody("PASSED", null, day(5), 0), null, null);
        assertEquals(400, none.getResponse().getStatus());
        assertTrue(text(none).contains("UI_ID_REQUIRED"));
        assertEquals(1, act(bid, "STAGE_RESULT", "INVALID", "ST_FIN_COMMITTEE"));
        assertEquals(400, send(false, bid, "FIN_COMMITTEE", "result", MEMBER2, resBody("PASSED", null, day(5), 0), "prep_detail", "hold_target").getResponse().getStatus());
        assertEquals(400, send(true, bid, "BOARD", "done", MEMBER2, "{\"base_rev\":0}", "prep_detail", "result_save").getResponse().getStatus());   // 다른 끝점의 버튼
        assertEquals(400, send(false, bid, "BOARD", "mat-check", MEMBER2, "{\"material_id\":" + id + ",\"snap_no\":1,\"base_rev\":0}", null, "mat_check").getResponse().getStatus());
        assertEquals(1, act(bid, "STAGE_DONE", "INVALID", "ST_BOARD"));
        assertEquals(1, act(bid, "STAGE_MATCHK", "INVALID", "ST_BOARD"));
        assertEquals(0, rows(bid));
    }

    @Test
    public void 구획_끝점도_담당이_아니면_같은_403이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "TARGET", 0).getResponse().getStatus());
        String first = null;
        for (String emp : new String[]{MEMBER, LEAD, HEAD, DESIGNER}) {
            MvcResult r = send(false, bid, "FIN_COMMITTEE", "result", emp, resBody("PASSED", null, day(5), 1), "prep_detail", "result_save");
            assertEquals(emp, 403, r.getResponse().getStatus());
            if (first == null) { first = text(r); }
            assertEquals(first, text(r));
        }
        assertEquals(1, rows(bid));
    }

    @Test
    public void 대상_아님으로_명시한_단계에는_첨부_업로드가_409_추정_대상_아님은_막지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "NON_TARGET", 0).getResponse().getStatus());
        assertEquals(200, hold(bid, "BOARD", "NON_TARGET", 0).getResponse().getStatus());
        for (String kind : new String[]{"FIN_DOC", "FIN_RES", "BOARD_ADD", "BOARD_RES"}) {
            MvcResult r = upload(bid, kind);
            assertEquals(kind + text(r), 409, r.getResponse().getStatus());
            assertTrue(text(r).contains("STAGE_NON_TARGET"));
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
        // 사업 위원회: 개정은 없고 옛 칸만 '대상 아님'(추정 NA) — 막지 않는다
        mark(bid, "BIZ_COMMITTEE", "NA");
        for (String kind : new String[]{"BIZ_DOC", "BIZ_RES"}) {
            MvcResult r = upload(bid, kind);
            assertEquals(kind + text(r), 201, r.getResponse().getStatus());
        }
        // 대상으로 돌리면 재무 자료도 올라간다
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "TARGET", 1).getResponse().getStatus());
        assertEquals(201, upload(bid, "FIN_DOC").getResponse().getStatus());
        assertEquals(3, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 상세_응답의_stages는_세_단계를_싣고_사번을_싣지_않는다() throws Exception {
        String bid = opened(INST);
        mark(bid, "BIZ_COMMITTEE", "NA");   // 옛 칸 → 추정 대상 아님
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "TARGET", 0).getResponse().getStatus());
        assertEquals(200, plan(bid, "FIN_COMMITTEE", day(5), 0).getResponse().getStatus());
        MvcResult r = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn();
        assertEquals(200, r.getResponse().getStatus());
        JsonNode stages = json(r).path("stages");
        assertTrue(stages.has("FIN_COMMITTEE") && stages.has("BIZ_COMMITTEE") && stages.has("BOARD"));
        JsonNode fin = stages.path("FIN_COMMITTEE");
        assertEquals("TARGET", fin.path("hold_cd").asText());
        assertFalse(fin.path("hold_inferred").asBoolean());
        assertEquals(1, fin.path("rev").asInt());
        assertEquals("OPEN", fin.path("state").asText());
        assertTrue(fin.path("sections").path("date").asBoolean());
        assertFalse(fin.path("sections").path("result").asBoolean());
        assertFalse("위원회에는 자료 준비·확인 구획이 없다", fin.path("sections").has("mat_check"));
        assertEquals(day(5), fin.path("meeting").path("date").asText());
        assertEquals(1, fin.path("meeting").path("rev").asInt());
        assertTrue(fin.path("can_edit").asBoolean());
        assertTrue(fin.has("by_name") && fin.has("saved_at") && fin.has("done") && fin.has("done_stale") && fin.has("block_non_target"));
        JsonNode biz = stages.path("BIZ_COMMITTEE");
        assertEquals("NON_TARGET", biz.path("hold_cd").asText());
        assertTrue(biz.path("hold_inferred").asBoolean());
        assertEquals("NA", biz.path("state").asText());
        JsonNode board = stages.path("BOARD");
        assertEquals("UNKNOWN", board.path("hold_cd").asText());
        assertTrue(board.path("sections").has("mat_check") && board.path("sections").has("cells"));
        assertFalse("stages 에 사번이 없다", stages.toString().contains(MEMBER2));
        assertFalse(stages.toString().contains("actor_emp_no"));
        // 담당이 아닌 열람자(영업부장)는 can_edit=false
        MvcResult head = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", HEAD)).andReturn();
        if (head.getResponse().getStatus() == 200) {
            assertFalse(json(head).path("stages").path("FIN_COMMITTEE").path("can_edit").asBoolean());
        }
    }

    @Test
    public void POST_done_본문이_17KB면_413이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        StringBuilder pad = new StringBuilder("{\"base_rev\":0,\"pad\":\"");
        for (int i = 0; i < 17 * 1024; i++) { pad.append('a'); }
        pad.append("\"}");
        MvcResult r = send(true, bid, "FIN_COMMITTEE", "done", MEMBER2, pad.toString(), "prep_detail", "stage_next");
        assertEquals(413, r.getResponse().getStatus());
        assertEquals(0, rows(bid));
    }

    @Test
    public void 상세_stages의_block_non_target은_결과가_있을_때_COMMITTEE_RESULT_SET() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, "FIN_COMMITTEE", "TARGET", 0).getResponse().getStatus());
        assertTrue(stageOf(bid, "FIN_COMMITTEE").path("block_non_target").isNull());
        assertEquals(200, plan(bid, "FIN_COMMITTEE", day(5), 0).getResponse().getStatus());
        assertEquals(200, res(bid, "FIN_COMMITTEE", "PASSED", null, null, 1).getResponse().getStatus());
        assertEquals("COMMITTEE_RESULT_SET", stageOf(bid, "FIN_COMMITTEE").path("block_non_target").asText());
    }
}
