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
 * NEXT 145 3b — 제시 금리 승인(RATE_PRE): PUT /bidcases/{id}/prep/stages/RATE_PRE/approval, 문서 올리기, 추정, 상세·현황 표 모양.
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

    private static String rateBody(String choice, String date, int base) {
        return "{\"choice\":\"" + choice + "\"," + (date == null ? "" : "\"approved_on\":\"" + date + "\",") + "\"base_rev\":" + base + "}";
    }

    private static String btn(String choice) {
        return "APPROVED".equals(choice) ? "rate_approved" : "NON_TARGET".equals(choice) ? "rate_non_target" : "rate_unknown";
    }

    private MvcResult rate(String emp, String bid, String step, String body, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = put("/bidcases/" + bid + "/prep/stages/" + step + "/approval").contentType(MediaType.APPLICATION_JSON)
                .content(body).header("X-Emp-No", emp);
        if (screen != null) { b = b.header("X-Screen-Id", screen); }
        if (button != null) { b = b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult rate(String bid, String choice, String date, int base) throws Exception {
        return rate(MEMBER2, bid, "RATE_PRE", rateBody(choice, date, base), "prep_detail", btn(choice));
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
    public void T1_승인_받음_저장_같은_값은_저장하지_않는다() throws Exception {
        String bid = opened(INST);
        String today = Times.todayKst();
        MvcResult r = rate(bid, "APPROVED", today, 0);
        assertEquals(text(r), 200, status(r));
        JsonNode j = json(r);
        assertTrue(j.path("saved").asBoolean());
        assertEquals(1, j.path("rev_no").asInt());
        assertEquals("TARGET", j.path("hold_cd").asText());
        JsonNode st = j.path("stage");
        assertEquals("OPEN", st.path("state").asText());
        assertTrue(st.path("sections").path("result").asBoolean());
        assertTrue(st.path("sections").path("date").asBoolean());
        assertFalse(st.path("sections").path("doc").asBoolean());
        assertEquals(today, st.path("approved_on").asText());
        assertTrue(st.path("self_reported").asBoolean());
        assertFalse(st.path("hold_inferred").asBoolean());
        assertFalse(st.path("by_name").isNull());
        assertFalse("응답에 사번이 없다", text(r).contains(MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND HOLD_CD='TARGET' AND RESULT_CD='APPROVED'"
                + " AND FACT_DATE=? AND CHANGE_CD='RATE' AND DONE_YN=0", bid, today));
        MvcResult same = rate(bid, "APPROVED", today, 1);
        assertEquals(text(same), 200, status(same));
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(1, rows(bid));
        assertEquals(1, act(bid, "STAGE_HOLD", "OK", "ST_RATE_PRE"));
        assertEquals(1, act(bid, "STAGE_SAME", "OK", "ST_RATE_PRE"));
    }

    @Test
    public void T2_입력_검사는_저장_앞에서_400이고_보낸_날짜를_되풀이하지_않는다() throws Exception {
        String bid = opened(INST);
        String[] badDates = {day(1), day(-367), "2026-02-30", "2026/12/01"};
        for (String d : badDates) {
            MvcResult r = rate(bid, "APPROVED", d, 0);
            assertEquals(d, 400, status(r));
            assertTrue(text(r), text(r).contains("BAD_DATE"));
            assertFalse(text(r).contains(d));
        }
        MvcResult none = rate(bid, "APPROVED", null, 0);
        assertEquals(400, status(none));
        assertTrue(text(none).contains("BAD_DATE"));
        assertEquals(400, status(rate(bid, "NON_TARGET", day(-1), 0)));
        assertEquals(400, status(rate(bid, "UNKNOWN", day(-1), 0)));
        assertEquals(400, status(rate(MEMBER2, bid, "RATE_PRE", rateBody("approved", day(-1), 0), "prep_detail", "rate_approved")));
        assertEquals(400, status(rate(MEMBER2, bid, "RATE_PRE", rateBody("DONE", null, 0), "prep_detail", "rate_approved")));
        assertEquals(0, rows(bid));
        assertEquals(200, status(rate(bid, "APPROVED", day(-366), 0)));
        assertEquals(200, status(rate(bid, "APPROVED", Times.todayKst(), 1)));
    }

    @Test
    public void T3_화면_식별_헤더가_틀리면_400_UI_ID_REQUIRED() throws Exception {
        String bid = opened(INST);
        String body = rateBody("APPROVED", day(-1), 0);
        MvcResult[] rs = {
                rate(MEMBER2, bid, "RATE_PRE", body, null, null),
                rate(MEMBER2, bid, "RATE_PRE", body, "prep_detail", null),
                rate(MEMBER2, bid, "RATE_PRE", body, "prep_detail", "hold_target"),
                rate(MEMBER2, bid, "RATE_PRE", body, "prep_dashboard", "rate_approved")};
        for (MvcResult r : rs) {
            assertEquals(text(r), 400, status(r));
            assertTrue(text(r).contains("UI_ID_REQUIRED"));
        }
        assertEquals(0, rows(bid));
        assertEquals(4, act(bid, "STAGE_HOLD", "INVALID", "ST_RATE_PRE"));
    }

    @Test
    public void T4_담당이_아니거나_없는_건은_403() throws Exception {
        String bid = opened(INST);
        for (String emp : new String[]{MEMBER, LEAD, HEAD, DESIGNER}) {
            assertEquals(emp, 403, status(rate(emp, bid, "RATE_PRE", rateBody("NON_TARGET", null, 0), "prep_detail", "rate_non_target")));
        }
        assertEquals(403, status(rate(MEMBER2, "NO-SUCH-CASE", "RATE_PRE", rateBody("NON_TARGET", null, 0), "prep_detail", "rate_non_target")));
        assertEquals(0, rows(bid));
    }

    @Test
    public void T5_낡은_개정_다른_단계_끝난_건() throws Exception {
        String bid = opened(INST);
        MvcResult stale = rate(bid, "NON_TARGET", null, 3);
        assertEquals(text(stale), 409, status(stale));
        assertTrue(text(stale).contains("STALE_STAGE"));
        assertEquals(404, status(rate(MEMBER2, bid, "FIN_COMMITTEE", rateBody("NON_TARGET", null, 0), "prep_detail", "rate_non_target")));
        assertEquals(404, status(mockMvc.perform(put("/bidcases/" + bid + "/prep/stages/RATE_PRE/hold").contentType(MediaType.APPLICATION_JSON)
                .content("{\"hold_cd\":\"TARGET\",\"base_rev\":0}").header("X-Emp-No", MEMBER2)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "hold_target")).andReturn()));
        assertEquals(404, status(mockMvc.perform(post("/bidcases/" + bid + "/prep/stages/RATE_PRE/done").contentType(MediaType.APPLICATION_JSON)
                .content("{\"base_rev\":0}").header("X-Emp-No", MEMBER2)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "stage_next")).andReturn()));
        assertEquals(0, rows(bid));
        String closed = opened("dobong");
        mark(closed, "RESULT", "LOST");
        MvcResult c = rate(closed, "NON_TARGET", null, 0);
        assertEquals(text(c), 409, status(c));
        assertTrue(text(c).contains("CASE_CLOSED"));
        assertEquals(0, rows(closed));
    }

    @Test
    public void T6_문서_흐름_대상_아님이면_업로드_거절_문서가_있으면_대상_아님_거절() throws Exception {
        String bid = opened(INST);
        assertEquals(200, status(rate(bid, "NON_TARGET", null, 0)));
        MvcResult up = upload(bid, "RATE_PRE");
        assertEquals(text(up), 409, status(up));
        assertTrue(text(up).contains("STAGE_NON_TARGET"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD='RATE_PRE'", bid));
        assertEquals(200, status(rate(bid, "APPROVED", Times.todayKst(), 1)));
        assertEquals(text(up), 201, status(upload(bid, "RATE_PRE")));
        JsonNode st = stage(bid);
        assertEquals("DONE", st.path("state").asText());
        assertEquals(1, st.path("doc_count").asInt());
        assertEquals("RATE_DOC_EXISTS", st.path("block_non_target").asText());
        MvcResult nt = rate(bid, "NON_TARGET", null, 2);
        assertEquals(text(nt), 409, status(nt));
        assertTrue(text(nt).contains("RATE_DOC_EXISTS"));
        assertEquals(2, rows(bid));
        assertEquals(200, status(rate(bid, "UNKNOWN", null, 2)));
        JsonNode after = stage(bid);
        assertEquals("UNKNOWN", after.path("hold_cd").asText());
        assertEquals("OPEN", after.path("state").asText());
        assertFalse(after.path("hold_inferred").asBoolean());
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
        MvcResult same = rate(bid, "UNKNOWN", null, 0);
        assertEquals(text(same), 200, status(same));
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(0, rows(bid));
        JsonNode ap = json(rate(bid, "APPROVED", Times.todayKst(), 0)).path("stage");
        assertEquals("TARGET", ap.path("hold_cd").asText());
        assertFalse(ap.path("hold_inferred").asBoolean());
        assertEquals("OPEN", ap.path("state").asText());
        MvcResult back = rate(bid, "UNKNOWN", null, 1);
        assertTrue(json(back).path("saved").asBoolean());
        JsonNode inf = stage(bid);
        assertEquals("NON_TARGET", inf.path("hold_cd").asText());
        assertTrue(inf.path("hold_inferred").asBoolean());
        assertEquals("NA", inf.path("state").asText());
        JsonNode ex = json(rate(bid, "NON_TARGET", null, 2)).path("stage");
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
        assertEquals(200, status(rate(bid, "APPROVED", Times.todayKst(), 0)));
        JsonNode st = stage(bid);
        assertEquals(Arrays.asList("hold_cd", "hold_inferred", "rev", "state", "sections", "approved_on", "doc_count", "self_reported",
                "can_edit", "block_non_target", "by_name", "saved_at"), names(st));
        assertEquals(Arrays.asList("result", "date", "doc"), names(st.path("sections")));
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
        assertEquals("금리 승인(영업관리부)", cols.get(rp).path("label").asText());
        JsonNode cell = boardRow(bid).path("cells").path("RATE_PRE");
        assertEquals(Arrays.asList("state", "hold_cd", "inferred", "approved_on"), names(cell));
        assertEquals("OPEN", cell.path("state").asText());
        assertTrue(cell.path("approved_on").isNull());
        String today = Times.todayKst();
        assertEquals(200, status(rate(bid, "APPROVED", today, 0)));
        assertEquals(201, status(upload(bid, "RATE_PRE")));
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
    public void T17_버튼과_choice가_짝이_아니면_400이고_저장하지_않는다() throws Exception {
        String bid = opened(INST);
        MvcResult[] rs = {
                rate(MEMBER2, bid, "RATE_PRE", rateBody("NON_TARGET", null, 0), "prep_detail", "rate_approved"),
                rate(MEMBER2, bid, "RATE_PRE", rateBody("APPROVED", day(-1), 0), "prep_detail", "rate_unknown"),
                rate(MEMBER2, bid, "RATE_PRE", rateBody("UNKNOWN", null, 0), "prep_detail", "rate_non_target")};
        for (MvcResult r : rs) {
            assertEquals(text(r), 400, status(r));
            assertTrue(text(r), text(r).contains("BAD_VALUE"));
        }
        assertEquals(0, rows(bid));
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
        jdbc.update("INSERT INTO BID_PREP_STAGE (BID_CASE_ID, STEP_CD, REV_NO, CHANGE_CD, HOLD_CD, RESULT_CD, DONE_YN, FACT_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RATE_PRE', 1, 'RATE', 'TARGET', 'APPROVED', 0, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, old, MEMBER2, Times.nowIso());
        MvcResult same = rate(bid, "APPROVED", old, 1);
        assertEquals(text(same), 200, status(same));
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(1, rows(bid));
        MvcResult other = rate(bid, "APPROVED", day(-399), 1);   // 다른 값은 범위 검사를 그대로 받는다
        assertEquals(text(other), 400, status(other));
        assertTrue(text(other).contains("BAD_DATE"));
    }
}
