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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 145 — 제시 금리 승인(RATE_PRE, 12-06 가격결정위원회와 같은 구성): hold·approved-on·sheets·done 끝점, 문서 올리기, 추정, 옛 완료 유지, 상세·현황 표 모양.
 * 12-04 의 PUT …/approval 은 없앴다(T5 가 404/405 와 행 0건을 고정한다).
 * 도우미·시드는 PrepStageApiTest 를 따른다. 테스트 트랜잭션이 하나라 409 앞에서 쓴 행은 롤백되지 않는다 — 실패 단언은 그 앞에 쓴 행이 없는 순서로 둔다.
 * ⚠️ X-Emp-No 는 자기신고 — 업무 규칙을 고정할 뿐 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepRatePreApiTest {

    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";
    private static final String OLD = "2026-11-01T01:00:00.000000+00:00";
    private static final String[] BOARD_CELLS = {"BOARD_SECRETARIAT", "BOARD_AUDIT", "BOARD_COMPLIANCE"};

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

    private JsonNode json(MvcResult r) throws Exception { return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)); }
    private String text(MvcResult r) throws Exception { return r.getResponse().getContentAsString(StandardCharsets.UTF_8); }
    private int status(MvcResult r) { return r.getResponse().getStatus(); }
    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private String opened(String inst) throws Exception {
        MvcResult c = postJson("/preps", MEMBER, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(201, status(c));
        String bid = json(c).path("bid_case_id").asText();
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":[\"" + MEMBER2 + "\"]}");
        assertEquals(text(r), 201, status(r));
        long req = json(r).path("req_id").asLong();
        assertEquals(200, status(postJson("/approval-requests/" + req + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}")));
        return bid;
    }

    private int act(String bid, String action, String outcome, String task) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=? AND TASK_CD=?", bid, action, outcome, task);
    }

    private int rows(String bid) { return count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=?", bid); }

    private void mark(String bid, String col, String mark) { markAt(bid, col, mark, Times.nowIso()); }

    private void markAt(String bid, String col, String mark, String savedAt) {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, mark, Times.todayKst(), MEMBER2, savedAt);
    }

    private void oldCase(String bid) { jdbc.update("UPDATE BID_PREP SET CONFIRMED_AT=? WHERE BID_CASE_ID=?", OLD, bid); }
    private void boardNa(String bid, String at) { for (String c : BOARD_CELLS) { markAt(bid, c, "NA", at); } }

    private static String day(int plus) { return LocalDate.parse(Times.todayKst()).plusDays(plus).toString(); }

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

    private MvcResult send(String emp, boolean isPost, String path, String body, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = (isPost ? post(path) : put(path)).contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "" : body).header("X-Emp-No", emp);
        if (screen != null) { b = b.header("X-Screen-Id", screen); }
        if (button != null) { b = b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private static String path(String bid, String step) { return "/bidcases/" + bid + "/prep/stages/" + step; }

    private MvcResult hold(String bid, String hold, int base) throws Exception {
        String btn = "TARGET".equals(hold) ? "hold_target" : "NON_TARGET".equals(hold) ? "hold_non_target" : "hold_unknown";
        return send(MEMBER2, false, path(bid, "RATE_PRE") + "/hold", "{\"hold_cd\":\"" + hold + "\",\"base_rev\":" + base + "}", "prep_detail", btn);
    }

    private static String dateBody(String date, int base) {
        return "{" + (date == null ? "" : "\"approved_on\":\"" + date + "\",") + "\"base_rev\":" + base + "}";
    }

    private MvcResult dateSave(String emp, String bid, String step, String body, String screen, String button) throws Exception {
        return send(emp, false, path(bid, step) + "/approved-on", body, screen, button);
    }

    private MvcResult dateSave(String bid, String date, int base) throws Exception {
        return dateSave(MEMBER2, bid, "RATE_PRE", dateBody(date, base), "prep_detail", "rate_date_save");
    }

    private static final String SHEET = "{\"set_name\":\"MMDA\",\"rows\":[{\"kind\":\"1억 미만\",\"base_rate\":\"2.15\",\"add_rate\":\"0.5\",\"note\":\"가상\"}]}";

    private MvcResult addSheet(String emp, String bid) throws Exception {
        return send(emp, true, path(bid, "RATE_PRE") + "/sheets", SHEET, "prep_detail", "sheet_save");
    }

    private MvcResult doneCall(String bid, int base) throws Exception {
        return send(MEMBER2, true, path(bid, "RATE_PRE") + "/done", "{\"base_rev\":" + base + "}", "prep_detail", "stage_next");
    }

    /** 12-04 방식으로 쓰인 옛 개정(없앤 /approval 이 쓰던 모양). */
    private void legacyRow(String bid, String date) {
        jdbc.update("INSERT INTO BID_PREP_STAGE (BID_CASE_ID, STEP_CD, REV_NO, CHANGE_CD, HOLD_CD, RESULT_CD, DONE_YN, FACT_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RATE_PRE', 1, 'RATE', 'TARGET', 'APPROVED', 0, ?, ?, 'x', 0, 'prep_detail', 'rate_approved', 0, ?)",
                bid, date, MEMBER2, Times.nowIso());
    }

    /** 대상 + 승인일(오늘) + 승인안 1개. 단계 rev 2([다음] 전). */
    private void ready(String bid) throws Exception {
        assertEquals(200, status(hold(bid, "TARGET", 0)));
        assertEquals(200, status(dateSave(bid, Times.todayKst(), 1)));
        MvcResult s = addSheet(MEMBER2, bid);
        assertEquals(text(s), 200, status(s));
    }

    private JsonNode stage(String bid) throws Exception {
        MvcResult r = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn();
        assertEquals(text(r), 200, status(r));
        return json(r).path("stages").path("RATE_PRE");
    }

    private JsonNode board() throws Exception {
        MvcResult r = mockMvc.perform(get("/prep-board?scope=mine").header("X-Emp-No", MEMBER2)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "open")).andReturn();
        assertEquals(text(r), 200, status(r));
        return json(r);
    }

    private JsonNode boardRow(String bid) throws Exception {
        for (JsonNode row : board().path("rows")) { if (bid.equals(row.path("bid_case_id").asText())) { return row; } }
        throw new AssertionError("row not found");
    }

    private static List<String> names(JsonNode o) {
        List<String> out = new ArrayList<String>();
        for (Iterator<String> it = o.fieldNames(); it.hasNext(); ) { out.add(it.next()); }
        return out;
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void T1_대상_뒤_승인일_저장_같은_값은_저장하지_않는다() throws Exception {
        String bid = opened(INST);
        String today = Times.todayKst();
        assertEquals(200, status(hold(bid, "TARGET", 0)));
        MvcResult r = dateSave(bid, today, 1);
        assertEquals(text(r), 200, status(r));
        JsonNode j = json(r);
        assertTrue(j.path("saved").asBoolean());
        assertEquals(2, j.path("rev_no").asInt());
        assertEquals("TARGET", j.path("hold_cd").asText());
        JsonNode st = j.path("stage");
        assertEquals("OPEN", st.path("state").asText());
        assertTrue(st.path("sections").path("date").asBoolean());
        assertFalse(st.path("sections").path("sheet").asBoolean());
        assertEquals(today, st.path("approved_on").asText());
        assertTrue(st.path("self_reported").asBoolean());
        assertEquals("RATE", st.path("sheet_kind").asText());
        assertFalse(st.path("hold_inferred").asBoolean());
        assertFalse(st.path("by_name").isNull());
        assertFalse("응답에 사번이 없다", text(r).contains(MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND REV_NO=2 AND CHANGE_CD='DATE' AND FACT_DATE=?"
                + " AND RESULT_CD IS NULL AND DONE_YN=0", bid, today));
        MvcResult same = dateSave(bid, today, 2);
        assertEquals(text(same), 200, status(same));
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(2, rows(bid));
        assertEquals(1, act(bid, "STAGE_HOLD", "OK", "ST_RATE_PRE"));
        assertEquals(1, act(bid, "STAGE_DATE", "OK", "ST_RATE_PRE"));
        assertEquals(1, act(bid, "STAGE_SAME", "OK", "ST_RATE_PRE"));
    }

    @Test
    public void T2_승인일_입력_검사는_저장_앞에서_400이고_보낸_날짜를_되풀이하지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, status(hold(bid, "TARGET", 0)));
        String[] badDates = {day(1), day(-367), "2026-02-30", "2026/12/01"};
        for (String d : badDates) {
            MvcResult r = dateSave(bid, d, 1);
            assertEquals(d, 400, status(r));
            assertTrue(text(r), text(r).contains("BAD_DATE"));
            assertFalse(text(r).contains(d));
        }
        MvcResult none = dateSave(bid, null, 1);
        assertEquals(400, status(none));
        assertTrue(text(none).contains("BAD_DATE"));
        assertEquals(1, rows(bid));
        assertEquals(200, status(dateSave(bid, day(-366), 1)));
        MvcResult clear = dateSave(bid, "", 2);   // 빈 문자열 = 지움
        assertEquals(text(clear), 200, status(clear));
        assertTrue(json(clear).path("saved").asBoolean());
        assertTrue(json(clear).path("stage").path("approved_on").isNull());
        assertFalse(json(clear).path("stage").path("sections").path("date").asBoolean());
    }

    @Test
    public void T3_화면_식별_헤더가_틀리면_400_UI_ID_REQUIRED() throws Exception {
        String bid = opened(INST);
        assertEquals(200, status(hold(bid, "TARGET", 0)));
        String body = dateBody(day(-1), 1);
        MvcResult[] rs = {
                dateSave(MEMBER2, bid, "RATE_PRE", body, null, null),
                dateSave(MEMBER2, bid, "RATE_PRE", body, "prep_detail", null),
                dateSave(MEMBER2, bid, "RATE_PRE", body, "prep_detail", "hold_target"),
                dateSave(MEMBER2, bid, "RATE_PRE", body, "prep_dashboard", "rate_date_save"),
                dateSave(MEMBER2, bid, "RATE_PRE", body, "prep_detail", "rate_approved")};
        for (MvcResult r : rs) {
            assertEquals(text(r), 400, status(r));
            assertTrue(text(r).contains("UI_ID_REQUIRED"));
        }
        assertEquals(1, rows(bid));
        assertEquals(5, act(bid, "STAGE_DATE", "INVALID", "ST_RATE_PRE"));
    }

    @Test
    public void T4_담당이_아니거나_없는_건은_403() throws Exception {
        String bid = opened(INST);
        for (String emp : new String[]{MEMBER, LEAD, HEAD, DESIGNER}) {
            assertEquals(emp, 403, status(dateSave(emp, bid, "RATE_PRE", dateBody(day(-1), 0), "prep_detail", "rate_date_save")));
        }
        assertEquals(403, status(dateSave(MEMBER2, "NO-SUCH-CASE", "RATE_PRE", dateBody(day(-1), 0), "prep_detail", "rate_date_save")));
        assertEquals(0, rows(bid));
    }

    @Test
    public void T5_낡은_개정_다른_단계_없앤_끝점_끝난_건() throws Exception {
        String bid = opened(INST);
        MvcResult stale = hold(bid, "NON_TARGET", 3);
        assertEquals(text(stale), 409, status(stale));
        assertTrue(text(stale).contains("STALE_STAGE"));
        MvcResult unk = dateSave(bid, day(-1), 0);   // 대상을 고르기 전
        assertEquals(text(unk), 409, status(unk));
        assertTrue(text(unk).contains("HOLD_UNKNOWN"));
        assertEquals(404, status(dateSave(MEMBER2, bid, "FIN_COMMITTEE", dateBody(day(-1), 0), "prep_detail", "rate_date_save")));
        // 12-06 — 없앤 /approval 끝점: 404(또는 정적 자원 처리기의 405), 행은 0건
        int gone = status(send(MEMBER2, false, path(bid, "RATE_PRE") + "/approval",
                "{\"choice\":\"APPROVED\",\"approved_on\":\"" + day(-1) + "\",\"base_rev\":0}", "prep_detail", "rate_approved"));
        assertTrue("approval 끝점은 없다: " + gone, gone == 404 || gone == 405);
        assertEquals(404, status(send(MEMBER2, false, path(bid, "RATE_PRE") + "/result", "{\"result_cd\":\"PASSED\",\"base_rev\":0}", "prep_detail", "result_save")));
        assertEquals(0, rows(bid));
        String closed = opened("dobong");
        mark(closed, "RESULT", "LOST");
        MvcResult c = hold(closed, "NON_TARGET", 0);
        assertEquals(text(c), 409, status(c));
        assertTrue(text(c).contains("CASE_CLOSED"));
        assertEquals(0, rows(closed));
    }

    @Test
    public void T6_완료는_승인일과_승인안과_다음이고_문서는_선택이다() throws Exception {
        String bid = opened(INST);
        String today = Times.todayKst();
        assertEquals(200, status(hold(bid, "TARGET", 0)));
        // 사용자 12-06 — 금리 승인은 승인일 없이도 승인안을 만든다(위원회의 PLAN_REQUIRED 는 적용하지 않는다)
        MvcResult first = addSheet(MEMBER2, bid);
        assertEquals(text(first), 200, status(first));
        MvcResult early = doneCall(bid, 1);
        assertEquals(text(early), 409, status(early));
        assertTrue(text(early).contains("SECTIONS_OPEN"));
        assertTrue(text(early).contains("date"));
        assertFalse(text(early).contains("\"sheet\""));
        assertEquals(200, status(dateSave(bid, today, 1)));
        JsonNode open = stage(bid);
        assertEquals("OPEN", open.path("state").asText());
        assertTrue(open.path("sections").path("date").asBoolean());
        assertTrue(open.path("sections").path("sheet").asBoolean());
        assertFalse(open.path("done").asBoolean());
        assertTrue(boardRow(bid).path("cells").path("RATE_PRE").path("approved_on").isNull());
        MvcResult d = doneCall(bid, 2);
        assertEquals(text(d), 200, status(d));
        assertTrue(json(d).path("saved").asBoolean());
        assertEquals("DONE", json(d).path("stage").path("state").asText());
        assertTrue(json(d).path("stage").path("done").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND REV_NO=3 AND CHANGE_CD='DONE'"
                + " AND DONE_YN=1 AND DONE_SRC='NEXT' AND FACT_DATE=? AND RESULT_CD IS NULL", bid, today));
        assertEquals(1, act(bid, "STAGE_DONE", "OK", "ST_RATE_PRE"));
        JsonNode cell = boardRow(bid).path("cells").path("RATE_PRE");
        assertEquals("DONE", cell.path("state").asText());
        assertEquals(today, cell.path("approved_on").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD='RATE_PRE'", bid));
        assertFalse(json(doneCall(bid, 3)).path("saved").asBoolean());
        // 승인안을 지우면 완료 표시는 남고 구획이 다시 열린다
        MvcResult del = send(MEMBER2, true, path(bid, "RATE_PRE") + "/sheets/1/delete", "{\"base_rev\":1}", "prep_detail", "sheet_del");
        assertEquals(text(del), 200, status(del));
        JsonNode stale = stage(bid);
        assertEquals("OPEN", stale.path("state").asText());
        assertTrue(stale.path("done").asBoolean());
        assertTrue(stale.path("done_stale").asBoolean());
        MvcResult back = hold(bid, "UNKNOWN", 3);
        assertEquals(text(back), 409, status(back));
        assertTrue(text(back).contains("HAS_RECORDS"));
    }

    @Test
    public void T6b_승인안은_대상만_골라_있으면_승인일_없이_만들어진다_위원회는_여전히_PLAN_REQUIRED() throws Exception {
        String bid = opened(INST);
        MvcResult none = addSheet(MEMBER2, bid);   // 대상을 고르기 전
        assertEquals(text(none), 409, status(none));
        assertTrue(text(none).contains("HOLD_UNKNOWN"));
        assertEquals(200, status(hold(bid, "TARGET", 0)));
        MvcResult ok = addSheet(MEMBER2, bid);
        assertEquals(text(ok), 200, status(ok));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_SET WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE'", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND FACT_DATE IS NOT NULL", bid));
        // 위원회(가결위)는 개최일자 저장 전에는 승인안을 못 만든다
        MvcResult fin0 = send(MEMBER2, false, path(bid, "FIN_COMMITTEE") + "/hold", "{\"hold_cd\":\"TARGET\",\"base_rev\":0}", "prep_detail", "hold_target");
        assertEquals(text(fin0), 200, status(fin0));
        MvcResult fin = send(MEMBER2, true, path(bid, "FIN_COMMITTEE") + "/sheets", SHEET, "prep_detail", "sheet_save");
        assertEquals(text(fin), 409, status(fin));
        assertTrue(text(fin).contains("PLAN_REQUIRED"));
    }

    @Test
    public void T7_끝난_건에는_금리_승인_문서를_올릴_수_없다() throws Exception {
        String bid = opened(INST);
        assertEquals(201, status(upload(bid, "RATE_PRE")));
        mark(bid, "RESULT", "LOST");
        MvcResult r = upload(bid, "RATE_PRE");
        assertEquals(text(r), 409, status(r));
        assertTrue(text(r).contains("CASE_CLOSED"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD='RATE_PRE'", bid));
    }

    @Test
    public void T8_추정과_덮기() throws Exception {
        String bid = opened(INST);
        oldCase(bid);
        boardNa(bid, OLD);
        JsonNode st = stage(bid);
        assertEquals("NON_TARGET", st.path("hold_cd").asText());
        assertTrue(st.path("hold_inferred").asBoolean());
        assertEquals("NA", st.path("state").asText());
        assertEquals(0, st.path("rev").asInt());
        assertTrue(st.path("by_name").isNull());
        MvcResult same = hold(bid, "UNKNOWN", 0);
        assertEquals(text(same), 200, status(same));
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(0, rows(bid));
        MvcResult tg = hold(bid, "TARGET", 0);
        assertEquals(text(tg), 200, status(tg));
        JsonNode ap = stage(bid);
        assertEquals("TARGET", ap.path("hold_cd").asText());
        assertFalse(ap.path("hold_inferred").asBoolean());
        assertEquals("OPEN", ap.path("state").asText());
        MvcResult back = hold(bid, "UNKNOWN", 1);
        assertTrue(json(back).path("saved").asBoolean());
        JsonNode inf = stage(bid);
        assertEquals("NON_TARGET", inf.path("hold_cd").asText());
        assertTrue(inf.path("hold_inferred").asBoolean());
        assertEquals("NA", inf.path("state").asText());
        assertEquals(200, status(hold(bid, "NON_TARGET", 2)));
        JsonNode ex = stage(bid);
        assertEquals("NA", ex.path("state").asText());
        assertFalse(ex.path("hold_inferred").asBoolean());
    }

    @Test
    public void T9_이사회_판정이_새로우면_추정하지_않는다() throws Exception {
        String bid = opened(INST);
        oldCase(bid);
        boardNa(bid, Times.nowIso());
        JsonNode st = stage(bid);
        assertEquals("UNKNOWN", st.path("hold_cd").asText());
        assertFalse(st.path("hold_inferred").asBoolean());
        assertEquals("OPEN", st.path("state").asText());
    }

    @Test
    public void T10_제안_확정이_새로우면_추정하지_않는다() throws Exception {
        String bid = opened(INST);
        boardNa(bid, OLD);   // 확정(CONFIRMED_AT)은 지금
        assertEquals("OPEN", stage(bid).path("state").asText());
    }

    @Test
    public void T11_이사회_칸이_다_닫히지_않았으면_추정하지_않는다() throws Exception {
        String bid = opened(INST);
        oldCase(bid);
        markAt(bid, "BOARD_SECRETARIAT", "NA", OLD);
        assertEquals("OPEN", stage(bid).path("state").asText());
    }

    @Test
    public void T12_상세_응답_키와_순서() throws Exception {
        String bid = opened(INST);
        ready(bid);
        JsonNode st = stage(bid);
        assertEquals(Arrays.asList("hold_cd", "hold_inferred", "rev", "state", "sections", "done", "done_stale", "approved_on", "doc_count", "self_reported",
                "sheet_kind", "sheets", "can_memo", "can_edit", "block_non_target", "by_name", "saved_at"), names(st));
        assertEquals(Arrays.asList("date", "sheet"), names(st.path("sections")));
        assertEquals(1, st.path("sheets").size());
        assertEquals("MMDA", st.path("sheets").get(0).path("set_name").asText());
        MvcResult r = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn();
        assertFalse("상세 stages 에 사번이 없다", json(r).path("stages").toString().contains(MEMBER2));
    }

    @Test
    public void T13_현황_표_칸은_계산_칸이고_키는_네_개뿐이다() throws Exception {
        String bid = opened(INST);
        JsonNode cols = board().path("columns");
        assertEquals(29, cols.size());
        int fin = -1, rp = -1;
        for (int i = 0; i < cols.size(); i++) {
            String cd = cols.get(i).path("col_cd").asText();
            if ("FIN_COMMITTEE".equals(cd)) { fin = i; }
            if ("RATE_PRE".equals(cd)) { rp = i; }
            if ("RATE_APPROVAL".equals(cd)) { assertEquals("적용 금리 확인", cols.get(i).path("label").asText()); }
        }
        assertEquals(fin + 1, rp);
        assertEquals("COMPUTED", cols.get(rp).path("kind").asText());
        assertFalse(cols.get(rp).path("editable").asBoolean());
        assertEquals("금리 승인", cols.get(rp).path("label").asText());
        JsonNode cell = boardRow(bid).path("cells").path("RATE_PRE");
        assertEquals(Arrays.asList("state", "hold_cd", "inferred", "approved_on"), names(cell));
        assertEquals("OPEN", cell.path("state").asText());
        assertTrue(cell.path("approved_on").isNull());
        String today = Times.todayKst();
        ready(bid);
        assertEquals("승인일·승인안이 있어도 [다음] 전에는 열림", "OPEN", boardRow(bid).path("cells").path("RATE_PRE").path("state").asText());
        assertEquals(200, status(doneCall(bid, 2)));
        JsonNode done = boardRow(bid).path("cells").path("RATE_PRE");
        assertEquals("DONE", done.path("state").asText());
        assertEquals(today, done.path("approved_on").asText());
        assertEquals(4, names(done).size());
        MvcResult chk = mockMvc.perform(put("/bidcases/" + bid + "/prep/board-checks/RATE_PRE").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mark_cd\":\"DONE\",\"base_rev\":0}").header("X-Emp-No", MEMBER2)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check")).andReturn();
        assertEquals(text(chk), 409, status(chk));
        assertTrue(text(chk).contains("NOT_MANUAL"));
    }

    // ── qa·security 보강(12-04): 일괄 경로 추정·확정 자료 경로·끝난 건·버튼 짝·오래된 승인일 ──────────────

    private void confirmedMaterial(String bid, String confirmedAt) {
        String now = Times.nowIso();
        jdbc.update("INSERT INTO BOARD_MATERIAL (BID_CASE_ID, INSTITUTION_ID, BOARD_YEAR, STATUS_CD, RESULT_CD, FORM_ID, FORM_VER, CUR_SNAP,"
                + " CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, INST, 2026, "CONFIRMED", null, "default_doc", 0, 0, MEMBER2, now, MEMBER2, now);
        jdbc.update("UPDATE BOARD_MATERIAL SET CONFIRMED_BY=?, CONFIRMED_AT=? WHERE BID_CASE_ID=?", MEMBER2, confirmedAt, bid);
    }

    @Test
    public void T14_현황_표_일괄_경로_추정_옛_판정은_추정_새_판정은_확인_필요() throws Exception {
        String oldBid = opened(INST);
        oldCase(oldBid);
        boardNa(oldBid, OLD);
        String newBid = opened("dobong");
        oldCase(newBid);
        boardNa(newBid, Times.nowIso());
        JsonNode o = boardRow(oldBid).path("cells").path("RATE_PRE");
        assertEquals("NA", o.path("state").asText());
        assertEquals("NON_TARGET", o.path("hold_cd").asText());
        assertTrue(o.path("inferred").asBoolean());
        assertTrue(o.path("approved_on").isNull());
        JsonNode n = boardRow(newBid).path("cells").path("RATE_PRE");
        assertEquals("OPEN", n.path("state").asText());
        assertFalse(n.path("inferred").asBoolean());
    }

    @Test
    public void T15_이사회_자료_확정_시각이_옛것이면_추정_지금이면_추정_안_함() throws Exception {
        String oldBid = opened(INST);
        oldCase(oldBid);
        boardNa(oldBid, OLD);
        confirmedMaterial(oldBid, OLD);
        assertTrue(stage(oldBid).path("hold_inferred").asBoolean());
        assertTrue(boardRow(oldBid).path("cells").path("RATE_PRE").path("inferred").asBoolean());
        String newBid = opened("dobong");
        oldCase(newBid);
        boardNa(newBid, OLD);
        confirmedMaterial(newBid, Times.nowIso());
        assertFalse(stage(newBid).path("hold_inferred").asBoolean());
        assertFalse(boardRow(newBid).path("cells").path("RATE_PRE").path("inferred").asBoolean());
    }

    @Test
    public void T16_끝난_건은_담당이_상세를_열어도_금리_승인을_고칠_수_없다() throws Exception {
        String bid = opened(INST);
        mark(bid, "RESULT", "LOST");
        assertFalse(stage(bid).path("can_edit").asBoolean());
    }

    @Test
    public void T17_대상_아님_막기와_파일_막기() throws Exception {
        String bid = opened(INST);
        ready(bid);
        assertEquals("SHEETS_EXIST", stage(bid).path("block_non_target").asText());
        MvcResult sh = hold(bid, "NON_TARGET", 2);
        assertEquals(text(sh), 409, status(sh));
        assertTrue(text(sh).contains("SHEETS_EXIST"));
        assertEquals(201, status(upload(bid, "RATE_PRE")));
        MvcResult doc = hold(bid, "NON_TARGET", 2);
        assertEquals(text(doc), 409, status(doc));
        assertTrue(text(doc).contains("RATE_DOC_EXISTS"));
        assertEquals(2, rows(bid));
        // 담당자 파일(RATE_DOC)은 대상 아님으로 바꾸는 것을 막지 않는다
        String other = opened("dobong");
        assertEquals(200, status(hold(other, "TARGET", 0)));
        assertEquals(201, status(upload(other, "RATE_DOC")));
        assertEquals(200, status(hold(other, "NON_TARGET", 1)));
        // 명시 대상 아님이면 두 종류 모두 업로드 거절
        for (String kind : new String[]{"RATE_PRE", "RATE_DOC"}) {
            MvcResult up = upload(other, kind);
            assertEquals(text(up), 409, status(up));
            assertTrue(text(up).contains("STAGE_NON_TARGET"));
        }
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD IN ('RATE_PRE','RATE_DOC')", other));
    }

    @Test
    public void T18_끝난_건의_금리_승인_문서는_무효_처리할_수_없다() throws Exception {
        String bid = opened(INST);
        assertEquals(201, status(upload(bid, "RATE_PRE")));
        long attachId = jdbc.queryForObject("SELECT ATTACH_ID FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD='RATE_PRE'", Long.class, bid);
        mark(bid, "RESULT", "LOST");
        MvcResult r = postJson("/bidcases/" + bid + "/prep/attachments/" + attachId + "/void", MEMBER2, "{}");
        assertEquals(text(r), 409, status(r));
        assertTrue(text(r), text(r).contains("CASE_CLOSED"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD='RATE_PRE' AND VALID_YN=1", bid));
    }

    @Test
    public void T19_저장된_승인일이_366일을_넘어도_같은_값_재전송은_저장하지_않는다() throws Exception {
        String bid = opened(INST);
        String old = day(-400);
        legacyRow(bid, old);
        MvcResult same = dateSave(bid, old, 1);
        assertEquals(text(same), 200, status(same));
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(1, rows(bid));
        MvcResult other = dateSave(bid, day(-399), 1);   // 다른 값은 범위 검사를 그대로 받는다
        assertEquals(text(other), 400, status(other));
        assertTrue(text(other).contains("BAD_DATE"));
    }

    // ── 12-06 위원회와 같은 구성으로 바꾸며 더한 시험 ──────────────────────────

    @Test
    public void T20_옛_완료는_유지되고_다음_쓰기에서_옛_표시를_이어받는_것은_자격이_있을_때만() throws Exception {
        String bid = opened(INST);
        String today = Times.todayKst();
        legacyRow(bid, today);
        assertEquals(201, status(upload(bid, "RATE_PRE")));
        JsonNode st = stage(bid);
        assertEquals("DONE", st.path("state").asText());
        assertTrue(st.path("done").asBoolean());
        assertFalse(st.path("done_stale").asBoolean());
        assertFalse(st.path("sections").path("sheet").asBoolean());
        JsonNode cell = boardRow(bid).path("cells").path("RATE_PRE");
        assertEquals("DONE", cell.path("state").asText());
        assertEquals(today, cell.path("approved_on").asText());
        assertFalse("옛 완료는 [다음]이 필요 없다", json(doneCall(bid, 1)).path("saved").asBoolean());
        // 쓰기 직전에 자격이 있으므로 RESULT_CD 를 이어받아 DONE 이 유지된다
        assertEquals(200, status(dateSave(bid, day(-1), 1)));
        assertEquals("DONE", stage(bid).path("state").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND REV_NO=2 AND CHANGE_CD='DATE' AND RESULT_CD='APPROVED'", bid));
        MvcResult back = hold(bid, "UNKNOWN", 2);
        assertEquals(text(back), 409, status(back));
        assertTrue(text(back).contains("HAS_RECORDS"));
        // 승인안을 만들면 새 규칙(승인안 + [다음])
        MvcResult s = addSheet(MEMBER2, bid);
        assertEquals(text(s), 200, status(s));
        JsonNode now = stage(bid);
        assertEquals("OPEN", now.path("state").asText());
        assertTrue(now.path("sections").path("sheet").asBoolean());
        assertEquals(200, status(doneCall(bid, 2)));
        assertEquals("DONE", stage(bid).path("state").asText());
        // 새 [다음] 개정은 옛 표시를 이어받지 않는다
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND REV_NO=3 AND CHANGE_CD='DONE' AND RESULT_CD IS NULL", bid));
    }

    @Test
    public void T21_옛_자격을_잃으면_다시_얻지_못한다_문서를_무효로_한_뒤_쓰고_문서를_다시_올려도_완료가_아니다() throws Exception {
        String bid = opened(INST);
        legacyRow(bid, day(-3));
        assertEquals("문서가 없으면 옛 기준도 아니다", "OPEN", stage(bid).path("state").asText());
        assertEquals(201, status(upload(bid, "RATE_PRE")));
        assertEquals("DONE", stage(bid).path("state").asText());
        long attachId = jdbc.queryForObject("SELECT ATTACH_ID FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD='RATE_PRE'", Long.class, bid);
        MvcResult v = postJson("/bidcases/" + bid + "/prep/attachments/" + attachId + "/void", MEMBER2, "{\"reason\":\"잘못 올림\"}");
        assertEquals(text(v), 200, status(v));
        assertEquals("OPEN", stage(bid).path("state").asText());
        // 자격이 없는 상태에서 쓰면 RESULT_CD 를 이어받지 않는다(security 12-06 (a))
        assertEquals(200, status(dateSave(bid, day(-2), 1)));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND REV_NO=2 AND RESULT_CD IS NULL", bid));
        assertEquals(201, status(upload(bid, "RATE_PRE")));
        JsonNode st = stage(bid);
        assertEquals("문서를 다시 올려도 옛 완료로 돌아가지 않는다", "OPEN", st.path("state").asText());
        assertFalse(st.path("done").asBoolean());
        assertEquals("새 개정 어디에도 옛 표시가 없다", 0, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND RESULT_CD IS NOT NULL AND REV_NO>1", bid));
    }

    @Test
    public void T22_팀장_메모와_새_메모_확인() throws Exception {
        String bid = opened(INST);
        ready(bid);
        MvcResult m = send(LEAD, true, path(bid, "RATE_PRE") + "/sheets/1/memos", "{\"text\":\"가상 지시\"}", "prep_detail", "sheet_memo_add");
        assertEquals(text(m), 200, status(m));
        assertEquals(1, act(bid, "SHEET_MEMO_ADD", "OK", "ST_RATE_PRE"));
        assertFalse(json(m).path("stage").path("can_edit").asBoolean());
        assertTrue(json(m).path("stage").path("can_memo").asBoolean());
        MvcResult blocked = send(MEMBER2, false, path(bid, "RATE_PRE") + "/sheets/1",
                "{\"set_name\":\"MMDA\",\"rows\":[{\"kind\":\"1억 미만\",\"base_rate\":\"2.20\",\"add_rate\":\"0.5\"}],\"base_rev\":1,\"seen_memo_no\":0}",
                "prep_detail", "sheet_save");
        assertEquals(text(blocked), 409, status(blocked));
        assertTrue(text(blocked).contains("MEMO_UNSEEN"));
        assertEquals(403, status(dateSave(LEAD, bid, "RATE_PRE", dateBody(day(-1), 2), "prep_detail", "rate_date_save")));
    }

    @Test
    public void T23_가결위와_승인안이_섞이지_않고_담당자_파일은_구획_4_문서_수에_세지_않는다() throws Exception {
        String bid = opened(INST);
        ready(bid);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CMT_SET WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE'", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_CMT_SET WHERE BID_CASE_ID=? AND STEP_CD='FIN_COMMITTEE'", bid));
        MvcResult r = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn();
        assertEquals(0, json(r).path("stages").path("FIN_COMMITTEE").path("sheets").size());
        assertEquals(201, status(upload(bid, "RATE_DOC")));
        JsonNode st = stage(bid);
        assertEquals(0, st.path("doc_count").asInt());
        assertEquals("SHEETS_EXIST", st.path("block_non_target").asText());
    }

    @Test
    public void T24_담당자_파일만_있어도_추정_대상_아님으로_읽지_않는다() throws Exception {
        String bid = opened(INST);
        oldCase(bid);
        boardNa(bid, OLD);
        assertTrue(stage(bid).path("hold_inferred").asBoolean());   // 파일 없음 — 추정 대상 아님
        assertEquals(201, status(upload(bid, "RATE_DOC")));          // 추정 NA 는 업로드를 막지 않는다
        JsonNode st = stage(bid);
        assertEquals("UNKNOWN", st.path("hold_cd").asText());
        assertFalse(st.path("hold_inferred").asBoolean());
        assertEquals("OPEN", st.path("state").asText());
        JsonNode cell = boardRow(bid).path("cells").path("RATE_PRE");   // 일괄 경로도 같다
        assertEquals("OPEN", cell.path("state").asText());
        assertFalse(cell.path("inferred").asBoolean());
    }
}
