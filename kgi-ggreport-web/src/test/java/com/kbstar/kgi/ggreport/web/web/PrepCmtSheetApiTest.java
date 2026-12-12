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
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 위원회 구획 2 '승인안'(사용자 12-05, 091) — POST/PUT …/prep/stages/{FIN_COMMITTEE|BIZ_COMMITTEE}/sheets(/{no}(/delete|/memos)),
 * 완료 판정(개최일 + 승인안, 결과는 선택), 결과에 날짜 없음, 대상 아님 막기(SHEETS_EXIST — 단계 hold·현황판 칸 둘 다), 옛 완료 유지.
 * 도우미·시드는 PrepStageApiTest 를 따른다(영업 윤서준 3361829 = 담당, 김영업 3918264, 영업팀장 5047192, 영업부장 2674805, 디자이너 7130526).
 * 테스트 트랜잭션이 하나라 서비스가 던진 409 앞에서 쓴 행은 롤백되지 않는다 — 실패 케이스는 그 앞에서 쓴 것이 없는 순서로만 단언한다.
 * ⚠️ X-Emp-No 는 자기신고 — 업무 규칙을 고정할 뿐 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepCmtSheetApiTest {

    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";
    private static final String FIN = "FIN_COMMITTEE", BIZ = "BIZ_COMMITTEE";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    @Autowired private com.kbstar.kgi.ggreport.web.mapper.PrepCmtMapper cmt;
    private final ObjectMapper om = new ObjectMapper();

    @Before public void 옛_개설_신청_켜기() { openApproval.setForTest(true); }
    @After public void 옛_개설_신청_끄기() { openApproval.setForTest(false); }

    @Before
    public void 올해_목표_바탕() {
        TestGoals.seedThisYear(jdbc, INST);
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

    private MvcResult send(boolean isPost, String path, String emp, String body, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = (isPost ? post(path) : put(path)).contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "" : body).header("X-Emp-No", emp);
        if (screen != null) { b = b.header("X-Screen-Id", screen); }
        if (button != null) { b = b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private static String base(String bid, String step) {
        return "/bidcases/" + bid + "/prep/stages/" + step;
    }

    private MvcResult hold(String bid, String step, String hold, int base) throws Exception {
        String btn = "TARGET".equals(hold) ? "hold_target" : "NON_TARGET".equals(hold) ? "hold_non_target" : "hold_unknown";
        return send(false, base(bid, step) + "/hold", MEMBER2, "{\"hold_cd\":\"" + hold + "\",\"base_rev\":" + base + "}", "prep_detail", btn);
    }

    private MvcResult plan(String bid, String step, String date, int base) throws Exception {
        return send(false, "/bidcases/" + bid + "/prep/plan-dates/" + step, MEMBER2,
                "{\"plan_date\":\"" + date + "\",\"base_rev\":" + base + "}", "prep_detail", "plan_set");
    }

    private MvcResult planTbd(String bid, String step, int base) throws Exception {
        return send(false, "/bidcases/" + bid + "/prep/plan-dates/" + step, MEMBER2, "{\"tbd\":true,\"base_rev\":" + base + "}", "prep_detail", "plan_set");
    }

    private MvcResult doneCall(String bid, String step, int base) throws Exception {
        return send(true, base(bid, step) + "/done", MEMBER2, "{\"base_rev\":" + base + "}", "prep_detail", "stage_next");
    }

    private MvcResult res(String bid, String step, String result, String date, int base) throws Exception {
        String body = "{\"result_cd\":\"" + result + "\"" + (date == null ? "" : ",\"meeting_date\":\"" + date + "\"") + ",\"base_rev\":" + base + "}";
        return send(false, base(bid, step) + "/result", MEMBER2, body, "prep_detail", "result_save");
    }

    private MvcResult add(String emp, String bid, String step, String body) throws Exception {
        return send(true, base(bid, step) + "/sheets", emp, body, "prep_detail", "sheet_save");
    }

    private MvcResult add(String bid, String step, String body) throws Exception {
        return add(MEMBER2, bid, step, body);
    }

    private MvcResult save(String bid, String step, String no, String body) throws Exception {
        return send(false, base(bid, step) + "/sheets/" + no, MEMBER2, body, "prep_detail", "sheet_save");
    }

    private MvcResult del(String bid, String step, String no, int base) throws Exception {
        return send(true, base(bid, step) + "/sheets/" + no + "/delete", MEMBER2, "{\"base_rev\":" + base + "}", "prep_detail", "sheet_del");
    }

    private MvcResult memo(String bid, String step, String no, String text) throws Exception {
        return send(true, base(bid, step) + "/sheets/" + no + "/memos", MEMBER2,
                "{\"text\":" + om.writeValueAsString(text) + "}", "prep_detail", "sheet_memo_add");
    }

    private JsonNode stageOf(String emp, String bid, String step) throws Exception {
        MvcResult r = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", emp)).andReturn();
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r).path("stages").path(step);
    }

    private JsonNode stageOf(String bid, String step) throws Exception {
        return stageOf(MEMBER2, bid, step);
    }

    private int act(String bid, String action, String outcome, String task) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=? AND TASK_CD=?", bid, action, outcome, task);
    }

    private int sets(String bid) {
        return count("SELECT COUNT(*) FROM BID_PREP_CMT_SET WHERE BID_CASE_ID=?", bid);
    }

    private void stageRow(String bid, String step, int rev, String hold, String result, int done, String doneSrc) {
        jdbc.update("INSERT INTO BID_PREP_STAGE (BID_CASE_ID, STEP_CD, REV_NO, CHANGE_CD, HOLD_CD, RESULT_CD, DONE_YN, DONE_SRC, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, ?, 'HOLD', ?, ?, ?, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, step, rev, hold, result, done, doneSrc, MEMBER2, Times.nowIso());
    }

    private void markCell(String bid, String col, String mark) {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, mark, Times.todayKst(), MEMBER2, Times.nowIso());
    }

    private static String day(int plus) {
        return LocalDate.parse(Times.todayKst()).plusDays(plus).toString();
    }

    private static final String RATE_BODY = "{\"set_name\":\"MMDA\",\"rows\":[{\"kind\":\"1억 미만\",\"base_rate\":\"2.15\",\"add_rate\":\"0.5\",\"note\":\"가상\"},{}]}";
    private static final String AMT_BODY = "{\"set_name\":\"출연금\",\"rows\":[{\"kind\":\"기본\",\"amount\":\"12.5\"}]}";

    private static String filled(String step) { return FIN.equals(step) ? RATE_BODY : AMT_BODY; }

    // ── T1 대상 아니면 막힘 ──────────────────────────────────────────

    @Test
    public void T1_개최_여부를_고르지_않았으면_409_HOLD_UNKNOWN_표_0행() throws Exception {
        String bid = opened(INST);
        MvcResult r = add(bid, FIN, RATE_BODY);
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertTrue(text(r).contains("HOLD_UNKNOWN"));
        assertEquals(0, sets(bid));
        assertEquals(1, act(bid, "SHEET_ADD", "BLOCKED", "ST_FIN_COMMITTEE"));
        assertEquals(200, hold(bid, BIZ, "NON_TARGET", 0).getResponse().getStatus());
        MvcResult nt = add(bid, BIZ, AMT_BODY);
        assertEquals(409, nt.getResponse().getStatus());
        assertTrue(text(nt).contains("STAGE_NON_TARGET"));
        assertEquals(0, sets(bid));
    }

    // ── T2 금리: 생성·같은 값·고침·낡은 개정 ─────────────────────────

    @Test
    public void T2_금리_승인안_생성_같은_값_고침_낡은_개정() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, FIN, 0).getResponse().getStatus());   // qa P3-2 — 생성 전제(개최일자 저장)
        MvcResult r = add(bid, FIN, RATE_BODY);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertEquals(1, b.path("set_no").asInt());
        assertEquals(1, b.path("set_rev").asInt());
        JsonNode st = b.path("stage");
        assertEquals("RATE", st.path("sheet_kind").asText());
        assertEquals(1, st.path("sheets").size());
        assertEquals("MMDA", st.path("sheets").get(0).path("set_name").asText());
        assertEquals(1, st.path("sheets").get(0).path("rows").size());
        assertEquals("2.15", st.path("sheets").get(0).path("rows").get(0).path("base_rate").asText());   // 사용자 12-06 — 소수 둘째 자리
        assertEquals("0.50", st.path("sheets").get(0).path("rows").get(0).path("add_rate").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_SET WHERE BID_CASE_ID=? AND STEP_CD='FIN_COMMITTEE' AND SET_NO=1 AND REV_NO=1"
                + " AND CHANGE_CD='CREATE' AND DELETED_YN=0 AND ROW_CNT=1 AND BUTTON_ID='sheet_save' AND UI_VALID=1 AND EMP_VERIFIED=0", bid));
        assertEquals(1, act(bid, "SHEET_ADD", "OK", "ST_FIN_COMMITTEE"));
        assertFalse("응답에 사번이 없다", text(r).contains(MEMBER2));
        MvcResult third = save(bid, FIN, "1", RATE_BODY.replace("{\"set_name\"", "{\"base_rev\":1,\"set_name\"").replace("\"2.15\"", "\"2.150\""));
        assertEquals("셋째 자리는 0 이어도 거절(사용자 12-06)", 400, third.getResponse().getStatus());
        assertEquals("base_rate", json(third).path("detail").path("field").asText());
        MvcResult same = save(bid, FIN, "1", RATE_BODY.replace("{\"set_name\"", "{\"base_rev\":1,\"set_name\"").replace("\"2.15\"", "\"+2.15\""));
        assertEquals(text(same), 200, same.getResponse().getStatus());   // 앞 '+' 는 받고 같은 값
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(1, act(bid, "STAGE_SAME", "OK", "ST_FIN_COMMITTEE"));
        MvcResult changed = save(bid, FIN, "1", "{\"base_rev\":1,\"set_name\":\"MMDA\",\"rows\":[{\"kind\":\"1억 미만\",\"base_rate\":\"2.15\",\"add_rate\":\"-0.1\"}]}");
        assertEquals(text(changed), 200, changed.getResponse().getStatus());
        assertEquals(2, json(changed).path("set_rev").asInt());
        assertEquals("-0.10", json(changed).path("stage").path("sheets").get(0).path("rows").get(0).path("add_rate").asText());
        assertEquals(1, act(bid, "SHEET_SAVE", "OK", "ST_FIN_COMMITTEE"));
        MvcResult stale = save(bid, FIN, "1", "{\"base_rev\":1,\"set_name\":\"MMDA2\",\"rows\":[]}");
        assertEquals(409, stale.getResponse().getStatus());
        assertTrue(text(stale).contains("STALE_SHEET"));
    }

    @Test
    public void T2b_금액_승인안은_억원_소수_둘째_자리_금리_칸은_비어_있다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, BIZ, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, plan(bid, BIZ, day(5), 0).getResponse().getStatus());
        MvcResult r = add(bid, BIZ, "{\"set_name\":\"출연금\",\"rows\":[{\"kind\":\"기본\",\"amount\":\"1,200\",\"base_rate\":\"2.15\"},{\"kind\":\"추가\",\"amount\":\"0.5\"}]}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode st = json(r).path("stage");
        assertEquals("AMOUNT", st.path("sheet_kind").asText());
        JsonNode row = st.path("sheets").get(0).path("rows").get(0);
        assertEquals("1200.00", row.path("amount").asText());
        assertEquals("합계 행(사용자 12-11)", "1200.50", st.path("sheets").get(0).path("total").asText());
        assertFalse("금액 행에는 금리 키가 없다", row.has("base_rate"));
        assertFalse("1~4년 키는 더 싣지 않는다", row.has("y1"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_ROW WHERE BID_CASE_ID=? AND STEP_CD='BIZ_COMMITTEE' AND AMT_TOTAL=1200 AND AMT_Y1 IS NULL AND BASE_RATE IS NULL", bid));
        MvcResult old = add(bid, BIZ, "{\"set_name\":\"옛 화면\",\"rows\":[{\"kind\":\"기본\",\"y1\":\"1\"}]}");   // 옛 화면 — 새로 고침 안내
        assertEquals(400, old.getResponse().getStatus());
        assertEquals("amount", json(old).path("detail").path("field").asText());
        // qa 12-12 발견 1 — y 키가 null 로 와도(옛 화면이 빈칸으로 보낸 것) 400: AMT_TOTAL=NULL 개정이 생기면 안 된다
        int before = count("SELECT COUNT(*) FROM BID_PREP_CMT_ROW WHERE BID_CASE_ID=? AND STEP_CD='BIZ_COMMITTEE'", bid);
        MvcResult oldNull = add(bid, BIZ, "{\"set_name\":\"옛 화면 빈칸\",\"rows\":[{\"kind\":\"기본\",\"y1\":null}]}");
        assertEquals(text(oldNull), 400, oldNull.getResponse().getStatus());
        assertEquals("amount", json(oldNull).path("detail").path("field").asText());
        MvcResult both = add(bid, BIZ, "{\"set_name\":\"둘 다\",\"rows\":[{\"kind\":\"기본\",\"amount\":\"5\",\"y1\":\"1\"}]}");
        assertEquals(text(both), 400, both.getResponse().getStatus());
        assertEquals("amount", json(both).path("detail").path("field").asText());
        assertEquals("막힌 요청은 행을 남기지 않는다", before, count("SELECT COUNT(*) FROM BID_PREP_CMT_ROW WHERE BID_CASE_ID=? AND STEP_CD='BIZ_COMMITTEE'", bid));
        MvcResult only = add(bid, BIZ, "{\"set_name\":\"금액만\",\"rows\":[{\"kind\":\"기본\",\"amount\":\"5\"}]}");
        assertEquals(text(only), 200, only.getResponse().getStatus());
    }

    // ── T3완료 판정(두 위원회) ─────────────────────────────────────

    @Test
    public void T3_완료는_개최일과_값_있는_승인안_결과는_선택_승인안을_지우면_done_stale() throws Exception {
        String bid = opened(INST);
        for (String step : new String[]{FIN, BIZ}) {
            assertEquals(step, 200, hold(bid, step, "TARGET", 0).getResponse().getStatus());
            assertEquals(step, 200, planTbd(bid, step, 0).getResponse().getStatus());
            MvcResult open = doneCall(bid, step, 1);
            assertEquals(step, 409, open.getResponse().getStatus());
            assertTrue(text(open).contains("SECTIONS_OPEN"));
            assertTrue(text(open), text(open).contains("\"date\"") && text(open).contains("\"sheet\""));
            assertEquals(1, act(bid, "STAGE_DONE", "BLOCKED", "ST_" + step));
            assertEquals(step, 200, plan(bid, step, day(5), 1).getResponse().getStatus());
            MvcResult a = add(bid, step, "{\"set_name\":\"가상\",\"rows\":[{\"kind\":\"구분만\"}]}");   // 값 없는 줄
            assertEquals(text(a), 200, a.getResponse().getStatus());
            MvcResult still = doneCall(bid, step, 1);
            assertEquals(step, 409, still.getResponse().getStatus());
            assertTrue(text(still).contains("\"sheet\""));
            assertFalse(text(still), text(still).contains("\"date\""));
            String full = filled(step).replace("{\"set_name\"", "{\"base_rev\":1,\"set_name\"");
            assertEquals(step, 200, save(bid, step, "1", full).getResponse().getStatus());
            MvcResult ok = doneCall(bid, step, 1);
            assertEquals(text(ok), 200, ok.getResponse().getStatus());
            JsonNode st = json(ok).path("stage");
            assertEquals(step, "DONE", st.path("state").asText());
            assertTrue(step, st.path("result").path("result_cd").isNull());
            MvcResult d = del(bid, step, "1", 2);
            assertEquals(text(d), 200, d.getResponse().getStatus());
            JsonNode after = json(d).path("stage");
            assertEquals(step, "OPEN", after.path("state").asText());
            assertTrue(step, after.path("done_stale").asBoolean());
        }
    }

    // ── 옛 완료 유지(팀 결정 12-05·security 3번) ────────────────────

    @Test
    public void 옛_기준으로_완료된_위원회는_승인안이_없어도_DONE_승인안을_만들면_새_규칙() throws Exception {
        String bid = opened(INST);
        for (String step : new String[]{FIN, BIZ}) {
            stageRow(bid, step, 1, "TARGET", "PASSED", 1, "NEXT");   // 옛 규칙(개최일 + 결과)으로 [다음]을 누른 건
            assertEquals(step, 200, plan(bid, step, day(5), 0).getResponse().getStatus());
            JsonNode st = stageOf(bid, step);
            assertEquals(step, "DONE", st.path("state").asText());
            assertFalse(step, st.path("done_stale").asBoolean());
            MvcResult a = add(bid, step, "{\"set_name\":\"가상\",\"rows\":[{\"kind\":\"구분만\"}]}");   // 값 없는 승인안
            assertEquals(text(a), 200, a.getResponse().getStatus());
            assertEquals(step, "OPEN", json(a).path("stage").path("state").asText());
            assertTrue(step, json(a).path("stage").path("done_stale").asBoolean());
        }
    }

    // ── T4 삭제·보존 ────────────────────────────────────────────────

    @Test
    public void T4_삭제는_새_개정이고_행과_메모는_남는다_지운_승인안은_404() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, FIN, 0).getResponse().getStatus());
        assertEquals(200, add(bid, FIN, RATE_BODY).getResponse().getStatus());
        assertEquals(200, memo(bid, FIN, "1", "가상 메모").getResponse().getStatus());
        MvcResult d = del(bid, FIN, "1", 1);
        assertEquals(text(d), 200, d.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_SET WHERE BID_CASE_ID=? AND SET_NO=1 AND REV_NO=2 AND DELETED_YN=1 AND CHANGE_CD='DELETE'"
                + " AND BUTTON_ID='sheet_del'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_ROW WHERE BID_CASE_ID=? AND SET_NO=1 AND REV_NO=1", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_MEMO WHERE BID_CASE_ID=? AND SET_NO=1", bid));
        assertEquals(0, json(d).path("stage").path("sheets").size());
        assertEquals(1, act(bid, "SHEET_DEL", "OK", "ST_FIN_COMMITTEE"));
        MvcResult m = memo(bid, FIN, "1", "또");
        assertEquals(404, m.getResponse().getStatus());
        assertTrue(text(m).contains("SHEET_NOT_FOUND"));
        assertEquals(404, save(bid, FIN, "1", "{\"base_rev\":2,\"set_name\":\"x\",\"rows\":[]}").getResponse().getStatus());
        assertEquals(404, del(bid, FIN, "abc", 1).getResponse().getStatus());
        assertEquals(404, del(bid, FIN, "77", 1).getResponse().getStatus());
    }

    // ── T5 메모 ─────────────────────────────────────────────────────

    @Test
    public void T5_메모는_쌓이고_최신_먼저_이름만_싣는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, BIZ, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, BIZ, 0).getResponse().getStatus());
        assertEquals(200, add(bid, BIZ, AMT_BODY).getResponse().getStatus());
        assertEquals(200, memo(bid, BIZ, "1", "첫째").getResponse().getStatus());
        MvcResult r = memo(bid, BIZ, "1", "둘째\r\n줄");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(2, json(r).path("memo_no").asInt());
        JsonNode s = json(r).path("stage").path("sheets").get(0);
        assertEquals(2, s.path("memo_count").asInt());
        assertEquals("둘째\n줄", s.path("memos").get(0).path("text").asText());
        assertFalse(s.path("memos").get(0).path("by_name").asText().isEmpty());
        assertEquals(2, act(bid, "SHEET_MEMO_ADD", "OK", "ST_BIZ_COMMITTEE"));
        assertFalse("응답에 사번이 없다", text(r).contains(MEMBER2));
        assertEquals(400, memo(bid, BIZ, "1", "   ").getResponse().getStatus());
    }

    // ── T6 권한 ─────────────────────────────────────────────────────

    @Test
    public void T6_담당이_아니면_같은_403이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        String first = null;
        for (String emp : new String[]{MEMBER, LEAD, HEAD, DESIGNER}) {
            MvcResult r = add(emp, bid, FIN, RATE_BODY);
            assertEquals(emp, 403, r.getResponse().getStatus());
            if (first == null) { first = text(r); }
            assertEquals(first, text(r));
        }
        assertEquals(0, sets(bid));
    }

    // ── T7 머리글 ───────────────────────────────────────────────────

    @Test
    public void T7_머리글이_없거나_다른_버튼이면_관문_앞에서_400() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        MvcResult none = send(true, base(bid, FIN) + "/sheets", MEMBER2, RATE_BODY, null, null);
        assertEquals(400, none.getResponse().getStatus());
        assertTrue(text(none).contains("UI_ID_REQUIRED"));
        assertEquals(1, act(bid, "SHEET_ADD", "INVALID", "ST_FIN_COMMITTEE"));
        assertEquals(400, send(true, base(bid, FIN) + "/sheets", MEMBER2, RATE_BODY, "prep_detail", "sheet_memo_add").getResponse().getStatus());
        assertEquals(400, send(true, base(bid, FIN) + "/sheets", MEMBER2, RATE_BODY, "prep_detail", "result_save").getResponse().getStatus());
        assertEquals(0, sets(bid));
    }

    // ── T8 입력 ─────────────────────────────────────────────────────

    @Test
    public void T8_입력_오류는_줄과_칸을_알려주고_입력값을_되풀이하지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, hold(bid, BIZ, "TARGET", 0).getResponse().getStatus());
        MvcResult r = add(bid, FIN, "{\"set_name\":\"MMDA\",\"rows\":[{\"kind\":\"a\",\"base_rate\":\"1\",\"add_rate\":\"0.1%p\"}]}");
        assertEquals(400, r.getResponse().getStatus());
        JsonNode d = json(r).path("detail");
        assertEquals("BAD_VALUE", d.path("code").asText());
        assertEquals(1, d.path("row").asInt());
        assertEquals("add_rate", d.path("field").asText());
        assertFalse(text(r).contains("%p"));
        MvcResult neg = add(bid, BIZ, "{\"set_name\":\"출연금\",\"rows\":[{\"amount\":\"-1\"}]}");
        assertEquals(400, neg.getResponse().getStatus());
        assertEquals("amount", json(neg).path("detail").path("field").asText());
        MvcResult big = add(bid, BIZ, "{\"set_name\":\"출연금\",\"rows\":[{\"amount\":\"100,000,000\"}]}");   // security 12-05 — 총액 상한(99,999,999.99) 초과
        assertEquals(400, big.getResponse().getStatus());
        assertEquals("amount", json(big).path("detail").path("field").asText());
        assertEquals(400, add(bid, FIN, "{\"set_name\":\" \",\"rows\":[]}").getResponse().getStatus());
        MvcResult pii = add(bid, FIN, "{\"set_name\":\"MMDA\",\"rows\":[{\"kind\":\"a\",\"note\":\"900101-1234567\"}]}");
        assertEquals(422, pii.getResponse().getStatus());
        assertFalse(text(pii).contains("900101"));
        StringBuilder many = new StringBuilder("{\"set_name\":\"MMDA\",\"rows\":[");
        for (int i = 0; i < 51; i++) { many.append(i == 0 ? "" : ",").append("{\"kind\":\"k").append(i).append("\"}"); }
        assertEquals(400, add(bid, FIN, many.append("]}").toString()).getResponse().getStatus());
        assertEquals(0, sets(bid));
    }

    // ── T9 대상 아님 막힘 ───────────────────────────────────────────

    @Test
    public void T9_승인안이_있으면_대상_아님_409_SHEETS_EXIST_아직_모름_409_HAS_RECORDS() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertTrue(stageOf(bid, FIN).path("block_non_target").isNull());
        assertEquals(200, planTbd(bid, FIN, 0).getResponse().getStatus());
        assertEquals(200, add(bid, FIN, RATE_BODY).getResponse().getStatus());
        assertEquals("SHEETS_EXIST", stageOf(bid, FIN).path("block_non_target").asText());
        MvcResult nt = hold(bid, FIN, "NON_TARGET", 1);
        assertEquals(409, nt.getResponse().getStatus());
        assertTrue(text(nt).contains("SHEETS_EXIST"));
        MvcResult un = hold(bid, FIN, "UNKNOWN", 1);
        assertEquals(409, un.getResponse().getStatus());
        assertTrue(text(un).contains("HAS_RECORDS"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='FIN_COMMITTEE'", bid));
    }

    @Test
    public void 추정_대상에서_만든_승인안이_있으면_현황판_칸을_대상_아님_시작_전으로_못_바꾼다() throws Exception {   // security 12-05 2번
        String bid = opened(INST);
        markCell(bid, BIZ, "IN_PROGRESS");   // 단계 개정 없음 — 칸으로 추정 TARGET
        assertEquals("TARGET", stageOf(bid, BIZ).path("hold_cd").asText());
        assertEquals(200, planTbd(bid, BIZ, 0).getResponse().getStatus());
        assertEquals(200, add(bid, BIZ, AMT_BODY).getResponse().getStatus());
        for (String m : new String[]{"NA", "NONE"}) {
            MvcResult r = send(false, "/bidcases/" + bid + "/prep/board-checks/" + BIZ, MEMBER2,
                    "{\"mark_cd\":\"" + m + "\",\"base_rev\":1}", "prep_dashboard", "dash_check");
            assertEquals(m + text(r), 409, r.getResponse().getStatus());
            assertTrue(text(r).contains("SHEETS_EXIST"));
        }
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='BIZ_COMMITTEE'", bid));
        assertEquals("TARGET", stageOf(bid, BIZ).path("hold_cd").asText());
        MvcResult done = send(false, "/bidcases/" + bid + "/prep/board-checks/" + BIZ, MEMBER2,
                "{\"mark_cd\":\"DONE\",\"base_rev\":1}", "prep_dashboard", "dash_check");   // 대상을 유지하는 표시는 막지 않는다
        assertEquals(text(done), 200, done.getResponse().getStatus());
    }

    // ── T10 다른 단계 ───────────────────────────────────────────────

    @Test
    public void T10_위원회가_아닌_단계는_404() throws Exception {
        String bid = opened(INST);
        assertEquals(404, add(bid, "BOARD", RATE_BODY).getResponse().getStatus());
        MvcResult rp = add(bid, "RATE_PRE", RATE_BODY);   // 12-06 — 금리 승인도 승인안 단계: 대상을 고르기 전에는 409
        assertEquals(text(rp), 409, rp.getResponse().getStatus());
        assertTrue(text(rp).contains("HOLD_UNKNOWN"));
        assertEquals(0, sets(bid));
    }

    // ── T11 결과에 날짜 없음 ────────────────────────────────────────

    @Test
    public void T11_결과는_개최일_없이_저장되고_plan을_만들지_않는다() throws Exception {
        String bid = opened(INST);
        for (String step : new String[]{FIN, BIZ}) {
            assertEquals(200, hold(bid, step, "TARGET", 0).getResponse().getStatus());
            MvcResult r = res(bid, step, "PASSED", null, 1);
            assertEquals(text(r), 200, r.getResponse().getStatus());
            assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD=?", bid, step));
            MvcResult withDate = res(bid, step, "REJECTED", day(6), 2);   // 날짜를 보내도 읽지 않는다
            assertEquals(text(withDate), 200, withDate.getResponse().getStatus());
            assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD=?", bid, step));
            assertEquals(step, 200, plan(bid, step, day(7), 0).getResponse().getStatus());   // 결과가 있어도 개최일은 구획 1 에서
        }
    }

    // ── T12 팀장 보기 ───────────────────────────────────────────────

    @Test
    public void T12_담당이_아닌_열람자도_승인안을_보지만_고칠_수_없다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, FIN, 0).getResponse().getStatus());
        assertEquals(200, add(bid, FIN, RATE_BODY).getResponse().getStatus());
        MvcResult r = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", HEAD)).andReturn();
        if (r.getResponse().getStatus() == 200) {
            JsonNode fin = json(r).path("stages").path(FIN);
            assertEquals(1, fin.path("sheets").size());
            assertFalse(fin.path("can_edit").asBoolean());
            assertFalse(fin.toString().contains(MEMBER2));
        }
    }

    // ── T12b 팀장 메모(사용자 12-06 '팀장님도 담당자 메모를') ─────────────────

    private MvcResult memoBy(String emp, String bid, String step, String no, String text) throws Exception {
        return send(true, base(bid, step) + "/sheets/" + no + "/memos", emp,
                "{\"text\":" + om.writeValueAsString(text) + "}", "prep_detail", "sheet_memo_add");
    }

    @Test
    public void T12b_이_건_팀의_영업팀장은_메모만_쓰고_표_저장_삭제_생성은_403() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, FIN, 0).getResponse().getStatus());
        assertEquals(200, add(bid, FIN, RATE_BODY).getResponse().getStatus());
        MvcResult m = memoBy(LEAD, bid, FIN, "1", "팀장 가상 메모");
        assertEquals(text(m), 200, m.getResponse().getStatus());
        assertEquals(1, json(m).path("memo_no").asInt());
        assertFalse("팀장이 쓴 뒤에도 can_edit 는 false", json(m).path("stage").path("can_edit").asBoolean());
        assertTrue(json(m).path("stage").path("can_memo").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_MEMO WHERE BID_CASE_ID=? AND STEP_CD='FIN_COMMITTEE' AND ACTOR_EMP_NO=?", bid, LEAD));
        assertEquals(1, act(bid, "SHEET_MEMO_ADD", "OK", "ST_FIN_COMMITTEE"));
        // 표 저장·삭제·새 승인안·개최 여부는 팀장에게 여전히 403
        MvcResult sv = send(false, base(bid, FIN) + "/sheets/1", LEAD, rateSave(1, null, "2.0"), "prep_detail", "sheet_save");
        assertEquals(403, sv.getResponse().getStatus());
        assertEquals(403, send(true, base(bid, FIN) + "/sheets/1/delete", LEAD, "{\"base_rev\":1}", "prep_detail", "sheet_del").getResponse().getStatus());
        assertEquals(403, add(LEAD, bid, FIN, RATE_BODY).getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_SET WHERE BID_CASE_ID=?", bid));
        assertEquals(1, act(bid, "SHEET_SAVE", "DENIED", "ST_FIN_COMMITTEE"));
        // 담당자의 다음 저장은 팀장 메모를 '새 메모'로 본다(담당자 메모가 아니므로) — 자기 메모는 세지 않는 규칙 그대로
        MvcResult blocked = send(false, base(bid, FIN) + "/sheets/1", MEMBER2, rateSave(1, "0", "2.0"), "prep_detail", "sheet_save");
        assertEquals(text(blocked), 409, blocked.getResponse().getStatus());
        assertTrue(text(blocked).contains("MEMO_UNSEEN"));
    }

    @Test
    public void T12c_일반_조회자_부장_디자이너는_메모도_같은_403_상세의_can_memo는_담당자와_팀장만_true() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, BIZ, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, BIZ, 0).getResponse().getStatus());
        assertEquals(200, add(bid, BIZ, AMT_BODY).getResponse().getStatus());
        String first = null;
        for (String emp : new String[]{MEMBER, HEAD, DESIGNER}) {
            MvcResult r = memoBy(emp, bid, BIZ, "1", "가상");
            assertEquals(emp, 403, r.getResponse().getStatus());
            if (first == null) { first = text(r); }
            assertEquals(first, text(r));
            assertTrue(text(r), text(r).contains("이 입찰 건의 담당자·팀장만 쓸 수 있습니다."));
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_CMT_MEMO WHERE BID_CASE_ID=?", bid));
        assertEquals(3, act(bid, "SHEET_MEMO_ADD", "DENIED", "ST_BIZ_COMMITTEE"));
        assertTrue(stageOf(MEMBER2, bid, BIZ).path("can_memo").asBoolean());
        assertTrue(stageOf(LEAD, bid, BIZ).path("can_memo").asBoolean());
        assertFalse(stageOf(LEAD, bid, BIZ).path("can_edit").asBoolean());
        MvcResult h = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", HEAD)).andReturn();
        if (h.getResponse().getStatus() == 200) {   // 부장은 읽기 전용 열람이 켜진 설정에서만 열린다
            assertFalse(json(h).path("stages").path(BIZ).path("can_memo").asBoolean());
        }
    }

    // ── T12d~f 메모 음성(security 12-06 하-1·하-3) ────────────────────

    private static final String MEMO_DENY_MSG = "이 입찰 건의 담당자·팀장만 쓸 수 있습니다.";
    private static final String LEAD2 = "5640327";    // 다른 영업팀장(시드: 이 건의 담당 팀 아님)
    private static final String LEAD_B = "9990001";   // 가상 영업팀장 — 기본 시드에 없어 시험 안에서 만든다(4159283 은 개발 PC 전용 L01 시드라 시험 DB 에 없음)

    private void seedLeadB() throws Exception {
        jdbc.update("INSERT INTO USERS (EMP_NO, NAME, ROLE, POSITION_TITLE, APPROVAL_GRADE, STATUS, FAILED_LOGINS, CREATED_AT, UPDATED_AT)"
                + " VALUES (?, '가상팀장', '영업팀장', '팀장', 'TEAM_LEAD', 'ACTIVE', 0, '2026-12-06T00:00:00.000000+00:00', '2026-12-06T00:00:00.000000+00:00')", LEAD_B);
        flushCache();
    }

    /** JdbcTemplate 로 값을 바꾼 뒤 MyBatis 1차 캐시를 비운다(MyBatis 쓰기 한 번) — OrgScopeApiTest 와 같은 방식. */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    /** 목표 건 + 위원회 한도 안의 승인안 1개(메모 대상) — 담당자 MEMBER2. */
    private String bidWithSheet() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, FIN, 0).getResponse().getStatus());
        assertEquals(200, add(bid, FIN, RATE_BODY).getResponse().getStatus());
        return bid;
    }

    private int memoRows(String bid) {
        return count("SELECT COUNT(*) FROM BID_PREP_CMT_MEMO WHERE BID_CASE_ID=?", bid);
    }

    @Test
    public void T12d_다른_팀_다른_부서_팀장은_메모도_같은_403_문구는_메모_전용_쓰지_않는다() throws Exception {
        String bid = bidWithSheet();
        seedLeadB();
        for (String emp : new String[]{LEAD2, LEAD_B}) {
            MvcResult r = memoBy(emp, bid, FIN, "1", "가상");
            assertEquals(emp + text(r), 403, r.getResponse().getStatus());
            assertTrue(text(r), text(r).contains(MEMO_DENY_MSG));
        }
        // 이 건 팀 팀장은 같은 건에 쓸 수 있다 — 위 거절이 건 문제가 아님을 같이 본다
        assertEquals(200, memoBy(LEAD, bid, FIN, "1", "가상 팀장").getResponse().getStatus());
        assertEquals(1, memoRows(bid));
        assertEquals(2, act(bid, "SHEET_MEMO_ADD", "DENIED", "ST_FIN_COMMITTEE"));
        assertFalse("타 팀 팀장의 can_memo 는 false(상세가 열리면)", canMemoOrFalse(LEAD2, bid));
    }

    /** 상세가 열리지 않으면(403·404) false — 열리면 can_memo 값. */
    private boolean canMemoOrFalse(String emp, String bid) throws Exception {
        MvcResult r = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", emp)).andReturn();
        return r.getResponse().getStatus() == 200 && json(r).path("stages").path(FIN).path("can_memo").asBoolean();
    }

    @Test
    public void T12e_관심_건은_팀장도_메모_403_담당자는_계속_쓴다() throws Exception {
        String bid = bidWithSheet();
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD='WATCH', ORIGIN_EMP_NO=? WHERE BID_CASE_ID=?", MEMBER2, bid);
        flushCache();
        MvcResult r = memoBy(LEAD, bid, FIN, "1", "가상");
        assertEquals(text(r), 403, r.getResponse().getStatus());
        assertTrue(text(r), text(r).contains(MEMO_DENY_MSG));
        assertEquals(0, memoRows(bid));
        assertEquals(1, act(bid, "SHEET_MEMO_ADD", "DENIED", "ST_FIN_COMMITTEE"));
        assertEquals(200, memoBy(MEMBER2, bid, FIN, "1", "가상 담당").getResponse().getStatus());
        assertFalse(canMemoOrFalse(LEAD, bid));
    }

    @Test
    public void T12f_취소된_건과_끝난_건은_팀장_메모도_409_쓰지_않는다() throws Exception {
        // 끝난 건(탈락 표시) — CASE_CLOSED
        String closed = bidWithSheet();
        markCell(closed, "RESULT", "LOST");
        flushCache();
        MvcResult c = memoBy(LEAD, closed, FIN, "1", "가상");
        assertEquals(text(c), 409, c.getResponse().getStatus());
        assertTrue(text(c), text(c).contains("CASE_CLOSED"));
        assertEquals(0, memoRows(closed));
        // 취소된 건 — STATE_CHANGED
        String cancelled = bidWithSheet();
        jdbc.update("UPDATE BID_PREP SET STATE_CD='CANCELLED' WHERE BID_CASE_ID=?", cancelled);
        flushCache();
        MvcResult x = memoBy(LEAD, cancelled, FIN, "1", "가상");
        assertEquals(text(x), 409, x.getResponse().getStatus());
        assertTrue(text(x), text(x).contains("STATE_CHANGED"));
        assertEquals(0, memoRows(cancelled));
    }

    // ── T13 본문 상한 ───────────────────────────────────────────────

    @Test
    public void T13_본문이_65KB면_413이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        StringBuilder pad = new StringBuilder("{\"set_name\":\"MMDA\",\"pad\":\"");
        for (int i = 0; i < 65 * 1024; i++) { pad.append('a'); }
        MvcResult r = add(bid, FIN, pad.append("\"}").toString());
        assertEquals(413, r.getResponse().getStatus());
        assertEquals(0, sets(bid));
    }

    // ── T14 개최일자 없이는 생성 불가(qa P3-2, 팀 결정 12-05) ──────────

    @Test
    public void T14_개최일자가_저장되지_않았으면_생성은_409_PLAN_REQUIRED_날짜나_미정이_있으면_생성된다() throws Exception {
        String bid = opened(INST);
        for (String step : new String[]{FIN, BIZ}) {
            assertEquals(step, 200, hold(bid, step, "TARGET", 0).getResponse().getStatus());
            MvcResult none = add(bid, step, filled(step));   // plan 없음
            assertEquals(text(none), 409, none.getResponse().getStatus());
            assertTrue(text(none).contains("PLAN_REQUIRED"));
            assertEquals(step, 1, act(bid, "SHEET_ADD", "BLOCKED", "ST_" + step));
        }
        assertEquals(0, sets(bid));
        // 날짜를 적었다가 지운 plan(날짜 없음·미정 아님)도 저장된 개최일자가 아니다
        assertEquals(200, plan(bid, FIN, day(5), 0).getResponse().getStatus());
        assertEquals(200, plan(bid, FIN, "", 1).getResponse().getStatus());
        MvcResult cleared = add(bid, FIN, RATE_BODY);
        assertEquals(text(cleared), 409, cleared.getResponse().getStatus());
        assertTrue(text(cleared).contains("PLAN_REQUIRED"));
        assertEquals(0, sets(bid));
        // 미정(FIN)·날짜(BIZ) 저장 뒤에는 만들어진다
        assertEquals(200, planTbd(bid, FIN, 2).getResponse().getStatus());
        MvcResult fin = add(bid, FIN, RATE_BODY);
        assertEquals(text(fin), 200, fin.getResponse().getStatus());
        assertEquals(200, plan(bid, BIZ, day(6), 0).getResponse().getStatus());
        MvcResult biz = add(bid, BIZ, AMT_BODY);
        assertEquals(text(biz), 200, biz.getResponse().getStatus());
        assertEquals(2, sets(bid));
    }

    // ── T15 한도 ────────────────────────────────────────────────────

    @Test
    public void T15_지우지_않은_승인안이_20개면_생성은_409_TOO_MANY_SHEETS_하나_지우면_다시_만든다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, FIN, 0).getResponse().getStatus());
        for (int i = 1; i <= 20; i++) {
            MvcResult r = add(bid, FIN, "{\"set_name\":\"가상" + i + "\",\"rows\":[]}");
            assertEquals(i + text(r), 200, r.getResponse().getStatus());
        }
        MvcResult over = add(bid, FIN, "{\"set_name\":\"가상21\",\"rows\":[]}");
        assertEquals(text(over), 409, over.getResponse().getStatus());
        assertTrue(text(over).contains("TOO_MANY_SHEETS"));
        assertEquals(20, sets(bid));
        assertEquals(200, del(bid, FIN, "3", 1).getResponse().getStatus());   // 지운 승인안은 한도에 세지 않는다
        MvcResult again = add(bid, FIN, "{\"set_name\":\"가상21\",\"rows\":[]}");
        assertEquals(text(again), 200, again.getResponse().getStatus());
        assertEquals(21, json(again).path("set_no").asInt());
    }

    @Test
    public void T16_메모가_300개면_409_TOO_MANY_MEMOS이고_더_쌓지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, BIZ, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, BIZ, 0).getResponse().getStatus());
        assertEquals(200, add(bid, BIZ, AMT_BODY).getResponse().getStatus());
        java.util.List<Object[]> rows = new java.util.ArrayList<Object[]>();
        String now = Times.nowIso();
        for (int i = 1; i <= 300; i++) { rows.add(new Object[]{bid, BIZ, 1, i, "가상 메모 " + i, MEMBER2, now}); }
        jdbc.batchUpdate("INSERT INTO BID_PREP_CMT_MEMO (BID_CASE_ID, STEP_CD, SET_NO, MEMO_NO, MEMO_TEXT, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, ?, ?, ?, ?, 'x', 0, 'prep_detail', 'sheet_memo_add', 1, ?)", rows);
        MvcResult r = memo(bid, BIZ, "1", "301번째");
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertTrue(text(r).contains("TOO_MANY_MEMOS"));
        assertEquals(300, count("SELECT COUNT(*) FROM BID_PREP_CMT_MEMO WHERE BID_CASE_ID=? AND STEP_CD='BIZ_COMMITTEE' AND SET_NO=1", bid));
    }

    // ── T17 개인정보 ────────────────────────────────────────────────

    @Test
    public void T17_메모나_이름에_주민번호_모양이면_422_PII_DETECTED이고_값을_되풀이하지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, FIN, 0).getResponse().getStatus());
        MvcResult name = add(bid, FIN, "{\"set_name\":\"900101-1234567\",\"rows\":[]}");   // 가상 주민번호 모양
        assertEquals(text(name), 422, name.getResponse().getStatus());
        assertTrue(text(name).contains("PII_DETECTED"));
        assertFalse(text(name).contains("900101"));
        assertEquals(0, sets(bid));
        assertEquals(200, add(bid, FIN, RATE_BODY).getResponse().getStatus());
        MvcResult m = memo(bid, FIN, "1", "연락처 900101-1234567 확인");
        assertEquals(text(m), 422, m.getResponse().getStatus());
        assertTrue(text(m).contains("PII_DETECTED"));
        assertFalse(text(m).contains("900101"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_CMT_MEMO WHERE BID_CASE_ID=?", bid));
    }

    // ── T18~T20 새 메모 확인(사용자 12-06, planner ①+② — 저장·삭제 둘 다) ──────────

    /** 다른 담당자(가상)의 메모 — 담당 한 명(MEMBER2)만 쓸 수 있어 DB 에 직접 넣는다. */
    private void otherMemo(String bid, String step, int setNo, int memoNo, String emp, String text) {
        jdbc.update("INSERT INTO BID_PREP_CMT_MEMO (BID_CASE_ID, STEP_CD, SET_NO, MEMO_NO, MEMO_TEXT, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, ?, ?, ?, ?, '가상다른담당', 0, 'prep_detail', 'sheet_memo_add', 1, ?)",
                bid, step, setNo, memoNo, text, emp, Times.nowIso());
    }

    private static String rateSave(int base, String seen, String baseRate) {
        return "{\"base_rev\":" + base + (seen == null ? "" : ",\"seen_memo_no\":" + seen)
                + ",\"set_name\":\"MMDA\",\"rows\":[{\"kind\":\"1억 미만\",\"base_rate\":\"" + baseRate + "\",\"add_rate\":\"0.5\"}]}";
    }

    private MvcResult delSeen(String bid, String step, String no, int base, String seen) throws Exception {
        return send(true, base(bid, step) + "/sheets/" + no + "/delete", MEMBER2,
                "{\"base_rev\":" + base + ",\"seen_memo_no\":" + seen + "}", "prep_detail", "sheet_del");
    }

    private int revs(String bid, String step, int rev) {
        return count("SELECT COUNT(*) FROM BID_PREP_CMT_SET WHERE BID_CASE_ID=? AND STEP_CD=? AND SET_NO=1 AND REV_NO=?", bid, step, rev);
    }

    @Test
    public void T18_남의_새_메모가_있으면_저장은_409_MEMO_UNSEEN_본_번호로_다시_보내면_200_자기_메모는_세지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, FIN, 0).getResponse().getStatus());
        assertEquals(200, add(bid, FIN, RATE_BODY).getResponse().getStatus());
        assertEquals(200, memo(bid, FIN, "1", "내 메모").getResponse().getStatus());   // 1번 = 요청자 자신
        otherMemo(bid, FIN, 1, 2, MEMBER, "가상 지시 사항");                          // 2번 = 다른 담당자

        MvcResult blocked = save(bid, FIN, "1", rateSave(1, null, "2.2"));   // seen 없음 = 0
        assertEquals(text(blocked), 409, blocked.getResponse().getStatus());
        JsonNode d = json(blocked).path("detail");
        assertEquals("MEMO_UNSEEN", d.path("code").asText());
        assertEquals(2, d.path("max_memo_no").asInt());
        assertEquals("남이 쓴 메모만 싣는다", 1, d.path("memos").size());
        assertEquals(2, d.path("memos").get(0).path("memo_no").asInt());
        assertEquals("가상 지시 사항", d.path("memos").get(0).path("text").asText());
        assertEquals("가상다른담당", d.path("memos").get(0).path("by_name").asText());
        assertFalse(d.path("memos").get(0).path("at").asText().isEmpty());
        assertFalse("응답에 사번이 없다", text(blocked).contains(MEMBER) || text(blocked).contains(MEMBER2));
        assertEquals("값이 바뀌지 않는다", 0, revs(bid, FIN, 2));
        assertEquals(1, act(bid, "SHEET_SAVE", "BLOCKED", "ST_FIN_COMMITTEE"));

        MvcResult stillOld = save(bid, FIN, "1", rateSave(1, "1", "2.2"));
        assertEquals(text(stillOld), 409, stillOld.getResponse().getStatus());
        assertTrue(text(stillOld).contains("MEMO_UNSEEN"));
        assertEquals(0, revs(bid, FIN, 2));

        MvcResult ok = save(bid, FIN, "1", rateSave(1, "2", "2.2"));
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        assertEquals(2, json(ok).path("set_rev").asInt());
        assertEquals(1, act(bid, "SHEET_SAVE", "OK", "ST_FIN_COMMITTEE"));

        assertEquals(200, memo(bid, FIN, "1", "내 새 메모").getResponse().getStatus());   // 3번 = 자기 메모만 새로 생김
        MvcResult own = save(bid, FIN, "1", rateSave(2, "2", "2.3"));
        assertEquals(text(own), 200, own.getResponse().getStatus());
        assertEquals(3, json(own).path("set_rev").asInt());
    }

    @Test
    public void T19_판_충돌이_먼저다_rev가_틀리고_새_메모도_있으면_STALE_SHEET_seen_음수_글자는_400() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, FIN, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, FIN, 0).getResponse().getStatus());
        assertEquals(200, add(bid, FIN, RATE_BODY).getResponse().getStatus());
        otherMemo(bid, FIN, 1, 1, MEMBER, "가상 지시");
        MvcResult stale = save(bid, FIN, "1", rateSave(9, "0", "2.2"));
        assertEquals(text(stale), 409, stale.getResponse().getStatus());
        assertTrue(text(stale).contains("STALE_SHEET"));
        assertFalse(text(stale).contains("MEMO_UNSEEN"));
        MvcResult staleDel = delSeen(bid, FIN, "1", 9, "0");
        assertEquals(409, staleDel.getResponse().getStatus());
        assertTrue(text(staleDel).contains("STALE_SHEET"));
        for (String bad : new String[]{"-1", "\"abc\"", "\"1\"", "1.5"}) {
            MvcResult r = save(bid, FIN, "1", rateSave(1, bad, "2.2"));
            assertEquals(bad + text(r), 400, r.getResponse().getStatus());
            assertEquals(bad, "BAD_VALUE", json(r).path("detail").path("code").asText());
            assertEquals(bad, "seen_memo_no", json(r).path("detail").path("field").asText());
            MvcResult rd = delSeen(bid, FIN, "1", 1, bad);
            assertEquals(bad + text(rd), 400, rd.getResponse().getStatus());
        }
        assertEquals(0, revs(bid, FIN, 2));
    }

    @Test
    public void T20_삭제도_같은_규칙_남의_새_메모면_409_본_번호면_지워진다_자기_메모만이면_바로_지운다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, hold(bid, BIZ, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, BIZ, 0).getResponse().getStatus());
        assertEquals(200, add(bid, BIZ, AMT_BODY).getResponse().getStatus());
        assertEquals(200, add(bid, BIZ, "{\"set_name\":\"출연금2\",\"rows\":[]}").getResponse().getStatus());
        otherMemo(bid, BIZ, 1, 1, MEMBER, "지우지 말 것(가상)");
        MvcResult blocked = del(bid, BIZ, "1", 1);   // seen 없음
        assertEquals(text(blocked), 409, blocked.getResponse().getStatus());
        assertEquals("MEMO_UNSEEN", json(blocked).path("detail").path("code").asText());
        assertEquals(1, json(blocked).path("detail").path("max_memo_no").asInt());
        assertEquals("지우지 않았다", 0, revs(bid, BIZ, 2));
        assertEquals(1, act(bid, "SHEET_DEL", "BLOCKED", "ST_BIZ_COMMITTEE"));
        MvcResult ok = delSeen(bid, BIZ, "1", 1, "1");
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_SET WHERE BID_CASE_ID=? AND STEP_CD='BIZ_COMMITTEE' AND SET_NO=1 AND REV_NO=2 AND DELETED_YN=1", bid));
        assertEquals(200, memo(bid, BIZ, "2", "내 메모").getResponse().getStatus());   // 2번 세트 — 자기 메모만
        MvcResult own = del(bid, BIZ, "2", 1);
        assertEquals(text(own), 200, own.getResponse().getStatus());
        assertEquals(2, act(bid, "SHEET_DEL", "OK", "ST_BIZ_COMMITTEE"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_SET WHERE BID_CASE_ID=? AND STEP_CD='BIZ_COMMITTEE' AND SET_NO=2 AND REV_NO=2 AND DELETED_YN=1", bid));
    }

    @Test
    public void T21_내_메모_열쇠는_요청자가_쓴_메모만_사번은_비교에만_쓴다() throws Exception {   // 상세 mine 표시의 바탕(연결은 PrepStageService — 이관)
        String bid = opened(INST);
        assertEquals(200, hold(bid, BIZ, "TARGET", 0).getResponse().getStatus());
        assertEquals(200, planTbd(bid, BIZ, 0).getResponse().getStatus());
        assertEquals(200, add(bid, BIZ, AMT_BODY).getResponse().getStatus());
        assertEquals(200, memo(bid, BIZ, "1", "내 메모").getResponse().getStatus());
        otherMemo(bid, BIZ, 1, 2, MEMBER, "남 메모");
        java.util.List<com.kbstar.kgi.ggreport.web.domain.PrepCmtMemo> mine = cmt.selectMyMemoKeys(bid, BIZ, MEMBER2);
        assertEquals(1, mine.size());
        assertEquals(1, mine.get(0).getMemoNo());
        assertEquals(null, mine.get(0).getActorEmpNo());
        java.util.List<com.kbstar.kgi.ggreport.web.domain.PrepCmtMemo> fresh = cmt.selectUnseenMemos(bid, BIZ, 1, 0, MEMBER2);
        assertEquals(1, fresh.size());
        assertEquals(2, fresh.get(0).getMemoNo());
        assertEquals("사번은 읽지 않는다", null, fresh.get(0).getActorEmpNo());
        assertTrue(cmt.selectUnseenMemos(bid, BIZ, 1, 2, MEMBER2).isEmpty());
    }
}
