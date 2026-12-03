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
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 145 서버 3b — PUT /bidcases/{id}/prep/stages/RATE_PRE/approval(승인 받음 / 대상 아님 / 확인 필요 + 승인일), 첨부 종류 RATE_PRE, 상세 stages.RATE_PRE.
 * 도우미·시드는 PrepStageApiTest 를 따른다(영업 윤서준 3361829 = 담당). 테스트 트랜잭션이 하나라 서비스가 던진 409·400 앞에서 쓴 행은 롤백되지 않는다 —
 * 실패 케이스는 그 앞에서 쓴 것이 없는 순서로만 단언한다. 추정 시험은 시각을 DB 에 고정값으로 넣는다(시험 실행 시각과 무관하게).
 * ⚠️ X-Emp-No 는 자기신고 — 업무 규칙을 고정할 뿐 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepRatePreApiTest {

    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String LEAD2 = "5640327";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";
    private static final String OLD = "2026-11-01T00:00:00.000000+00:00";   // RATE_PRE_SINCE 이전
    private static final String NEW = "2999-01-01T00:00:00.000000+00:00";   // RATE_PRE_SINCE 이후

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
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

    private static String day(int plus) {
        return LocalDate.parse(Times.todayKst()).plusDays(plus).toString();
    }

    private static String buttonOf(String choice) {
        return "APPROVED".equals(choice) ? "rate_approved" : "NON_TARGET".equals(choice) ? "rate_non_target" : "rate_unknown";
    }

    private static String body(String choice, String date, int base) {
        StringBuilder s = new StringBuilder("{\"choice\":\"").append(choice).append("\"");
        if (date != null) { s.append(",\"approved_on\":\"").append(date).append("\""); }
        return s.append(",\"base_rev\":").append(base).append("}").toString();
    }

    private MvcResult approval(String emp, String bid, String body, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = put("/bidcases/" + bid + "/prep/stages/RATE_PRE/approval").contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "" : body).header("X-Emp-No", emp);
        if (screen != null) { b = b.header("X-Screen-Id", screen); }
        if (button != null) { b = b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    /** 정상 머리글(prep_detail + 고른 값에 맞는 버튼)로 담당(윤서준)이 보낸다. */
    private MvcResult approval(String bid, String choice, String date, int base) throws Exception {
        return approval(MEMBER2, bid, body(choice, date, base), "prep_detail", buttonOf(choice));
    }

    private int act(String bid, String action, String outcome, String task) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=? AND TASK_CD=?", bid, action, outcome, task);
    }

    private int rows(String bid) {
        return count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE'", bid);
    }

    private void stageRowAt(String bid, String step, int rev, String hold, String savedAt) {
        jdbc.update("INSERT INTO BID_PREP_STAGE (BID_CASE_ID, STEP_CD, REV_NO, CHANGE_CD, HOLD_CD, RESULT_CD, DONE_YN, DONE_SRC, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, ?, 'HOLD', ?, NULL, 0, NULL, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, step, rev, hold, MEMBER2, savedAt);
    }

    private void mark(String bid, String col, String mark) {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, mark, Times.todayKst(), MEMBER2, Times.nowIso());
    }

    private JsonNode stage(String bid) throws Exception {
        MvcResult r = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn();
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r).path("stages").path("RATE_PRE");
    }

    private static byte[] docx(String paragraph) throws Exception {
        try (XWPFDocument d = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            d.createParagraph().createRun().setText(paragraph);
            d.write(out);
            return out.toByteArray();
        }
    }

    private MvcResult upload(String bid) throws Exception {
        return mockMvc.perform(multipart("/bidcases/" + bid + "/prep/attachments")
                .file(new MockMultipartFile("file", "a.docx", "application/octet-stream", docx("가상 설명")))
                .param("task_cd", "RATE_PRE").header("X-Emp-No", MEMBER2)).andReturn();
    }

    // ── 저장·감사·응답 ────────────────────────────────────────────────

    @Test
    public void 승인_받음은_개정과_감사를_남기고_응답에_사번이_없고_자기신고_표시가_있다() throws Exception {
        String bid = opened(INST);
        String d = day(-3);
        MvcResult r = approval(bid, "APPROVED", d, 0);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertEquals("TARGET", b.path("hold_cd").asText());
        assertEquals(1, b.path("rev_no").asInt());
        assertEquals(d, b.path("approved_on").asText());
        assertTrue("자기 진술 표시", b.path("self_reported").asBoolean());
        assertEquals("윤서준", b.path("by_name").asText());
        assertTrue(b.path("saved_at").asText().length() > 0);
        assertFalse("응답에 사번이 없다", text(r).contains(MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND REV_NO=1 AND CHANGE_CD='RATE'"
                + " AND HOLD_CD='TARGET' AND RESULT_CD='APPROVED' AND FACT_DATE=? AND DONE_YN=0 AND SCREEN_ID='prep_detail' AND BUTTON_ID='rate_approved'"
                + " AND UI_VALID=1 AND EMP_VERIFIED=0", bid, d));
        assertEquals(1, act(bid, "STAGE_HOLD", "OK", "ST_RATE_PRE"));
        assertFalse("승인일이 감사 로그에 없다", jdbc.queryForList("SELECT * FROM BID_PREP_ACT WHERE BID_CASE_ID=?", bid).toString().contains(d));
    }

    @Test
    public void 같은_값이면_저장하지_않고_saved_false_STAGE_SAME이다() throws Exception {
        String bid = opened(INST);
        String d = day(-1);
        assertEquals(200, approval(bid, "APPROVED", d, 0).getResponse().getStatus());
        MvcResult same = approval(bid, "APPROVED", d, 1);
        assertEquals(text(same), 200, same.getResponse().getStatus());
        assertFalse(json(same).path("saved").asBoolean());
        assertEquals(1, json(same).path("rev_no").asInt());
        assertEquals(1, rows(bid));
        assertEquals(1, act(bid, "STAGE_SAME", "OK", "ST_RATE_PRE"));
        MvcResult other = approval(bid, "APPROVED", day(-2), 1);   // 승인일만 바뀌면 새 개정
        assertTrue(json(other).path("saved").asBoolean());
        assertEquals(2, rows(bid));
    }

    @Test
    public void 기록이_없는_건에_확인_필요를_보내도_같은_값이다() throws Exception {
        String bid = opened(INST);
        MvcResult r = approval(bid, "UNKNOWN", null, 0);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertFalse(json(r).path("saved").asBoolean());
        assertEquals(0, rows(bid));
        assertEquals(1, act(bid, "STAGE_SAME", "OK", "ST_RATE_PRE"));
    }

    @Test
    public void 승인_받음에서_대상_아님으로_바꿀_수_있고_이전_개정은_이력으로_남는다() throws Exception {
        String bid = opened(INST);
        String d = day(-5);
        assertEquals(200, approval(bid, "APPROVED", d, 0).getResponse().getStatus());
        assertEquals(201, upload(bid).getResponse().getStatus());   // 승인 문서 한 개
        MvcResult nt = approval(bid, "NON_TARGET", null, 1);
        assertEquals(text(nt), 200, nt.getResponse().getStatus());
        assertTrue(json(nt).path("saved").asBoolean());
        assertEquals("NON_TARGET", json(nt).path("hold_cd").asText());
        assertEquals(2, rows(bid));
        assertEquals("승인 받음 개정의 승인일은 이력에 남는다", 1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND REV_NO=1 AND FACT_DATE=?", bid, d));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_STAGE WHERE BID_CASE_ID=? AND STEP_CD='RATE_PRE' AND REV_NO=2 AND HOLD_CD='NON_TARGET' AND FACT_DATE IS NULL AND RESULT_CD IS NULL", bid));
        assertEquals("올린 문서는 그대로 남는다", 1, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD='RATE_PRE' AND VALID_YN=1", bid));
        JsonNode s = stage(bid);
        assertEquals("NA", s.path("state").asText());
        assertFalse("명시 체크는 추정이 아니다", s.path("hold_inferred").asBoolean());
        assertEquals(2, s.path("rev").asInt());
    }

    @Test
    public void 확인_필요로_되돌리면_승인일이_비고_상태는_확인_필요다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, approval(bid, "APPROVED", day(-5), 0).getResponse().getStatus());
        MvcResult back = approval(bid, "UNKNOWN", null, 1);
        assertEquals(text(back), 200, back.getResponse().getStatus());
        assertTrue(json(back).path("saved").asBoolean());
        JsonNode s = stage(bid);
        assertEquals("UNKNOWN", s.path("hold_cd").asText());
        assertEquals("OPEN", s.path("state").asText());
        assertTrue(s.path("approved_on").isNull());
        assertFalse(s.path("hold_inferred").asBoolean());   // 새 건 — 추정하지 않는다
    }

    // ── 입력 검사 ────────────────────────────────────────────────────

    @Test
    public void 미래_승인일은_400_BAD_DATE이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        MvcResult r = approval(bid, "APPROVED", day(1), 0);
        assertEquals(400, r.getResponse().getStatus());
        assertTrue(text(r).contains("BAD_DATE"));
        assertFalse("입력값을 되풀이하지 않는다", text(r).contains(day(1)));
        assertEquals(200, approval(bid, "APPROVED", day(0), 0).getResponse().getStatus());   // 오늘(KST)은 된다
    }

    @Test
    public void 승인일_하한_오늘_366일보다_이전은_400이고_366일_전은_된다() throws Exception {
        String bid = opened(INST);
        MvcResult old = approval(bid, "APPROVED", day(-367), 0);
        assertEquals(400, old.getResponse().getStatus());
        assertTrue(text(old).contains("BAD_DATE"));
        assertEquals(0, rows(bid));
        assertEquals(200, approval(bid, "APPROVED", day(-366), 0).getResponse().getStatus());
    }

    @Test
    public void 없는_날짜_날짜_없음_형식_오류는_400_BAD_DATE() throws Exception {
        String bid = opened(INST);
        for (String d : new String[]{"2026-02-30", "2026/12/01", "20261201", "내일"}) {
            MvcResult r = approval(bid, "APPROVED", d, 0);
            assertEquals(d, 400, r.getResponse().getStatus());
            assertTrue(text(r).contains("BAD_DATE"));
            assertFalse(text(r).contains(d));
        }
        MvcResult none = approval(bid, "APPROVED", null, 0);
        assertEquals(400, none.getResponse().getStatus());
        assertTrue(text(none).contains("BAD_DATE"));
        MvcResult blank = approval(MEMBER2, bid, "{\"choice\":\"APPROVED\",\"approved_on\":\"  \",\"base_rev\":0}", "prep_detail", "rate_approved");
        assertEquals(400, blank.getResponse().getStatus());
        assertEquals(0, rows(bid));
    }

    @Test
    public void 대상_아님이나_확인_필요에_날짜가_있으면_400이다() throws Exception {
        String bid = opened(INST);
        for (String c : new String[]{"NON_TARGET", "UNKNOWN"}) {
            MvcResult r = approval(bid, c, day(-1), 0);
            assertEquals(c, 400, r.getResponse().getStatus());
            assertFalse(text(r).contains(day(-1)));
        }
        assertEquals(0, rows(bid));
    }

    @Test
    public void 소문자_모르는_값_choice_없음은_400_BAD_VALUE_입력값을_되풀이하지_않는다() throws Exception {
        String bid = opened(INST);
        MvcResult low = approval(MEMBER2, bid, "{\"choice\":\"approved\",\"approved_on\":\"" + day(-1) + "\",\"base_rev\":0}", "prep_detail", "rate_approved");
        assertEquals(400, low.getResponse().getStatus());
        assertTrue(text(low).contains("BAD_VALUE"));
        MvcResult bad = approval(MEMBER2, bid, "{\"choice\":\"zzz-secret\",\"base_rev\":0}", "prep_detail", "rate_approved");
        assertEquals(400, bad.getResponse().getStatus());
        assertFalse(text(bad), text(bad).contains("zzz-secret"));
        assertEquals(400, approval(MEMBER2, bid, "{\"approved_on\":\"" + day(-1) + "\",\"base_rev\":0}", "prep_detail", "rate_approved").getResponse().getStatus());
        assertEquals(400, approval(MEMBER2, bid, "{\"choice\":\"UNKNOWN\"}", "prep_detail", "rate_unknown").getResponse().getStatus());   // base_rev 없음
        assertEquals(400, approval(MEMBER2, bid, null, "prep_detail", "rate_unknown").getResponse().getStatus());                          // 본문 없음
        assertEquals(0, rows(bid));
    }

    // ── 관문(C2·C3, C1 미적용) ───────────────────────────────────────

    @Test
    public void 머리글이_없거나_틀리면_관문_앞에서_400_UI_ID_REQUIRED_감사_INVALID_표_0행() throws Exception {
        String bid = opened(INST);
        MvcResult none = approval(MEMBER2, bid, body("UNKNOWN", null, 0), null, null);
        assertEquals(400, none.getResponse().getStatus());
        assertTrue(text(none).contains("UI_ID_REQUIRED"));
        assertEquals(1, act(bid, "STAGE_HOLD", "INVALID", "ST_RATE_PRE"));
        MvcResult wrong = approval(MEMBER2, bid, body("APPROVED", day(-1), 0), "prep_detail", "hold_target");   // 다른 끝점의 버튼
        assertEquals(400, wrong.getResponse().getStatus());
        assertEquals(400, approval(MEMBER2, bid, body("APPROVED", day(-1), 0), "prep_list", "rate_approved").getResponse().getStatus());   // 다른 화면
        assertEquals(0, rows(bid));
        assertEquals(0, act(bid, "STAGE_HOLD", "OK", "ST_RATE_PRE"));
    }

    @Test
    public void 담당이_아니거나_영업_밖이거나_없는_건이면_같은_403이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        String first = null;
        for (String emp : new String[]{MEMBER, LEAD, LEAD2, HEAD, DESIGNER}) {
            MvcResult r = approval(emp, bid, body("APPROVED", day(-1), 0), "prep_detail", "rate_approved");
            assertEquals(emp, 403, r.getResponse().getStatus());
            if (first == null) { first = text(r); }
            assertEquals("같은 응답", first, text(r));
        }
        MvcResult none = approval(MEMBER2, "NO-SUCH-CASE", body("APPROVED", day(-1), 0), "prep_detail", "rate_approved");
        assertEquals(403, none.getResponse().getStatus());
        assertEquals("없는 건도 같은 응답", first, text(none));
        assertEquals(0, rows(bid));
    }

    @Test
    public void 끝난_건은_409_CASE_CLOSED() throws Exception {
        String bid = opened(INST);
        mark(bid, "RESULT", "LOST");
        MvcResult r = approval(bid, "APPROVED", day(-1), 0);
        assertEquals(409, r.getResponse().getStatus());
        assertTrue(text(r).contains("CASE_CLOSED"));
        assertEquals(0, rows(bid));
    }

    @Test
    public void 건_상태가_바뀌었으면_409_STATE_CHANGED_승인_요청_중은_C1_없이_저장된다() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE BID_PREP SET STATE_CD = ? WHERE BID_CASE_ID = ?", "APPROVAL_PENDING", bid);
        MvcResult ok = approval(bid, "NON_TARGET", null, 0);   // C1 은 RATE_PRE 에 적용하지 않는다(결재 근거가 아님)
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        jdbc.update("UPDATE BID_PREP SET STATE_CD = ? WHERE BID_CASE_ID = ?", "CONFIRMED", bid);
        MvcResult r = approval(bid, "APPROVED", day(-1), 1);
        assertEquals(409, r.getResponse().getStatus());
        assertTrue(text(r).contains("STATE_CHANGED"));
        assertEquals(1, rows(bid));
    }

    @Test
    public void base_rev가_낡으면_409_STALE_STAGE이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        MvcResult stale = approval(bid, "NON_TARGET", null, 3);
        assertEquals(409, stale.getResponse().getStatus());
        assertTrue(text(stale).contains("STALE_STAGE"));
        assertEquals(0, rows(bid));
        assertEquals(200, approval(bid, "NON_TARGET", null, 0).getResponse().getStatus());
        MvcResult again = approval(bid, "APPROVED", day(-1), 0);   // 이미 rev 1
        assertEquals(409, again.getResponse().getStatus());
        assertTrue(text(again).contains("STALE_STAGE"));
        assertEquals(1, rows(bid));
    }

    // ── 첨부 종류 RATE_PRE ───────────────────────────────────────────

    @Test
    public void 명시_대상_아님이면_RATE_PRE_업로드는_409_STAGE_NON_TARGET_승인_받음으로_바꾸면_올라간다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, approval(bid, "NON_TARGET", null, 0).getResponse().getStatus());
        MvcResult r = upload(bid);
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertTrue(text(r).contains("STAGE_NON_TARGET"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD='RATE_PRE'", bid));
        assertEquals(200, approval(bid, "APPROVED", day(-2), 1).getResponse().getStatus());
        assertEquals(201, upload(bid).getResponse().getStatus());
    }

    @Test
    public void 기록이_없으면_업로드가_된다_승인_받음과_승인일과_문서가_모두_있으면_DONE() throws Exception {
        String bid = opened(INST);
        assertEquals("문서만 먼저 올려도 된다(명시 대상 아님이 아니다)", 201, upload(bid).getResponse().getStatus());
        JsonNode before = stage(bid);
        assertEquals("OPEN", before.path("state").asText());
        assertEquals(1, before.path("doc_count").asInt());
        String d = day(-4);
        assertEquals(200, approval(bid, "APPROVED", d, 0).getResponse().getStatus());
        JsonNode s = stage(bid);
        assertEquals("DONE", s.path("state").asText());
        assertEquals("TARGET", s.path("hold_cd").asText());
        assertEquals(d, s.path("approved_on").asText());
        assertTrue(s.path("sections").path("result").asBoolean() && s.path("sections").path("date").asBoolean() && s.path("sections").path("doc").asBoolean());
        assertTrue(s.path("can_edit").asBoolean());
        assertTrue(s.path("self_reported").asBoolean());
        assertEquals(1, s.path("rev").asInt());
        assertEquals("윤서준", s.path("by_name").asText());
        assertFalse("stages 에 사번이 없다", s.toString().contains(MEMBER2));
    }

    @Test
    public void 승인_받음인데_문서가_없으면_OPEN이다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, approval(bid, "APPROVED", day(-4), 0).getResponse().getStatus());
        JsonNode s = stage(bid);
        assertEquals("OPEN", s.path("state").asText());
        assertFalse(s.path("sections").path("doc").asBoolean());
        assertEquals(0, s.path("doc_count").asInt());
    }

    // ── 상세 응답과 추정(읽을 때만) ──────────────────────────────────

    @Test
    public void 새_건의_상세는_확인_필요이고_추정이_아니다() throws Exception {
        String bid = opened(INST);
        JsonNode s = stage(bid);
        assertEquals("UNKNOWN", s.path("hold_cd").asText());
        assertFalse(s.path("hold_inferred").asBoolean());
        assertEquals("OPEN", s.path("state").asText());
        assertEquals(0, s.path("rev").asInt());
        assertTrue(s.path("by_name").isNull());
        assertTrue(s.path("self_reported").asBoolean());
    }

    @Test
    public void 이사회가_배포_전에_닫힌_옛_건은_읽을_때만_대상_아님으로_추정하고_업로드는_막지_않는다() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE BID_PREP SET CONFIRMED_AT = ? WHERE BID_CASE_ID = ?", OLD, bid);
        stageRowAt(bid, "BOARD", 1, "NON_TARGET", OLD);   // BOARD 가 배포 전에 닫힘(증명 시각 OLD)
        JsonNode s = stage(bid);
        assertEquals("NON_TARGET", s.path("hold_cd").asText());
        assertTrue(s.path("hold_inferred").asBoolean());
        assertEquals("NA", s.path("state").asText());
        assertEquals("추정은 DB 에 쓰지 않는다", 0, rows(bid));
        assertEquals("추정 NA 는 업로드를 막지 않는다", 201, upload(bid).getResponse().getStatus());
    }

    @Test
    public void 배포_전_확정이어도_이사회가_배포_뒤에_닫혔으면_추정하지_않는다() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE BID_PREP SET CONFIRMED_AT = ? WHERE BID_CASE_ID = ?", OLD, bid);
        stageRowAt(bid, "BOARD", 1, "NON_TARGET", NEW);   // 이사회 판정 시각이 배포 뒤
        JsonNode s = stage(bid);
        assertEquals("UNKNOWN", s.path("hold_cd").asText());
        assertFalse(s.path("hold_inferred").asBoolean());
        assertEquals("OPEN", s.path("state").asText());
    }

    @Test
    public void 제안_확정이_배포_뒤인_건은_이사회가_닫혀도_추정하지_않는다() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE BID_PREP SET CONFIRMED_AT = ? WHERE BID_CASE_ID = ?", NEW, bid);
        stageRowAt(bid, "BOARD", 1, "NON_TARGET", OLD);
        JsonNode s = stage(bid);
        assertEquals("UNKNOWN", s.path("hold_cd").asText());
        assertFalse(s.path("hold_inferred").asBoolean());
        assertEquals("OPEN", s.path("state").asText());
    }

    @Test
    public void 되돌림은_다시_추정으로_돌아가고_체크하면_추정을_덮는다() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE BID_PREP SET CONFIRMED_AT = ? WHERE BID_CASE_ID = ?", OLD, bid);
        stageRowAt(bid, "BOARD", 1, "NON_TARGET", OLD);
        assertEquals(200, approval(bid, "APPROVED", day(-3), 0).getResponse().getStatus());   // 체크가 추정을 덮는다
        JsonNode t = stage(bid);
        assertEquals("TARGET", t.path("hold_cd").asText());
        assertFalse(t.path("hold_inferred").asBoolean());
        assertEquals(200, approval(bid, "UNKNOWN", null, 1).getResponse().getStatus());       // 되돌림 → 다시 추정
        JsonNode back = stage(bid);
        assertEquals("NON_TARGET", back.path("hold_cd").asText());
        assertTrue(back.path("hold_inferred").asBoolean());
        assertEquals("NA", back.path("state").asText());
        assertEquals(2, back.path("rev").asInt());
    }
}
