package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.service.NoticeDueService;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 120 ⑥ — GET /me/notice-due(담당 시작화면 한 줄)와 팀장 쪽지 훑기. 시드: 영업팀 1대리 3918264·윤서준 3361829(결재자 = 영업팀장 2과장 5047192, 수동), 디자이너 7130526.
 * 건은 POST /bidcases + 배정 API + BID_PREP 직접 INSERT 로 만든다(BidAssignmentApiTest·BidTargetApiTest 방식). 훑기는 sweep(today)를 직접 부른다.
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class NoticeDueApiTest {

    private static final String LEAD = "5047192";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";
    private static final String KIND = "공고일확인";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private NoticeDueService service;
    private final ObjectMapper om = new ObjectMapper();

    private java.util.Set<String> priorEstimateKeys;
    @org.junit.Before public void captureEstimateKeys() {
        priorEstimateKeys = new java.util.HashSet<>(jdbc.query("SELECT INSTITUTION_ID, ROUND_ANCHOR FROM NOTICE_ESTIMATE_SNAPSHOT", (rs,n) -> rs.getString(1)+"|"+rs.getString(2)));
    }
    @org.springframework.test.context.transaction.AfterTransaction public void removeNewCommittedEstimates() {
        for(String key : jdbc.query("SELECT INSTITUTION_ID, ROUND_ANCHOR FROM NOTICE_ESTIMATE_SNAPSHOT", (rs,n) -> rs.getString(1)+"|"+rs.getString(2))) {
            if(!priorEstimateKeys.contains(key)) { String[] pair=key.split("\\|",2); jdbc.update("DELETE FROM NOTICE_ESTIMATE_SNAPSHOT WHERE INSTITUTION_ID=? AND ROUND_ANCHOR=?",pair[0],pair[1]); }
        }
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private static String today() { return Times.todayKst(); }
    private static String daysAgo(int n) { return LocalDate.parse(Times.todayKst()).minusDays(n).toString(); }

    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private MvcResult getAs(String emp) throws Exception {
        MockHttpServletRequestBuilder b = get("/me/notice-due");
        return mockMvc.perform(emp == null ? b : b.header("X-Emp-No", emp)).andReturn();
    }

    private JsonNode item(MvcResult r, String bc) throws Exception {
        for (JsonNode n : json(r).path("items")) {
            if (bc.equals(n.path("bid_case_id").asText())) { return n; }
        }
        return null;
    }

    private MvcResult assign(String bc, String emp, String empNo) throws Exception {
        return mockMvc.perform(post("/bidcases/" + bc + "/assignments").contentType(MediaType.APPLICATION_JSON)
                .content("{\"emp_nos\":[\"" + empNo + "\"]}").header("X-Emp-No", emp)).andReturn();
    }

    /** 노원 제안 준비 건 하나(담당 = assignee, 상태 state)와 기관 종료일(추정) = due. 기관의 공고 기록·확정 공고일은 비운다. */
    private String seed(String state, String due, String assignee) throws Exception {
        String res = mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"" + INST + "\"}").header("X-User-Id", "dave")).andReturn().getResponse().getContentAsString();
        String bc = om.readTree(res).path("bid_case_id").asText();
        assertFalse(bc.isEmpty());
        assertEquals(201, assign(bc, LEAD, assignee).getResponse().getStatus());
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, UPDATED_BY, UPDATED_AT)"
                + " VALUES (?, ?, ?, ?, '2026-11-16T00:00:00+09:00', ?, '2026-11-16T00:00:00+09:00')", bc, INST, state, MEMBER, MEMBER);
        jdbc.update("UPDATE BID_CASES SET EXPECTED_DATE = NULL, CONFIRMED_DATE = NULL WHERE INSTITUTION_ID = ?", INST);
        setDue(due);
        return bc;
    }

    private void setDue(String due) {
        jdbc.update("UPDATE INSTITUTIONS SET CONTRACT_END = ?, CONTRACT_END_CONFIRMED = 0, LAST_BID = NULL WHERE INSTITUTION_ID = ?", due, INST);
    }

    private int notesTo(String recipient) {
        return count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND = ? AND RECIPIENT = ?", KIND, recipient);
    }

    /** 쪽지 아이디(건 + 예상일로 정해짐 — NoticeDueRules.noteId, 패키지 비공개라 반사로 부른다). */
    private String noteId(String bc, String due) throws Exception {
        return (String) ReflectionTestUtils.invokeMethod(
                Class.forName("com.kbstar.kgi.ggreport.web.service.NoticeDueRules"), "noteId", bc, due);
    }

    /** 받는 사람 + 쪽지 아이디로 센 수(다른 건의 쪽지가 섞여도 이 건만 센다). */
    private int notesFor(String recipient, String id) {
        return count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND = ? AND RECIPIENT = ? AND NOTIFICATION_ID = ?", KIND, recipient, id);
    }

    private void mark(String bc, String col, String markCd) {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT)"
                + " VALUES (?, ?, 1, ?, NULL, ?, ?, '1대리', 0, 'seed', 'seed', 1, '2026-11-25T00:00:00+09:00')", bc, col, markCd, today(), MEMBER);
    }

    private void addTarget(String bc, String tag) {
        int no = count("SELECT COALESCE(MAX(TARGET_NO), 0) + 1 FROM INST_BID_TARGET WHERE INSTITUTION_ID = ?", INST);
        jdbc.update("INSERT INTO INST_BID_TARGET (INSTITUTION_ID, TARGET_NO, REV_NO, ACTION_CD, KIND_CD, TARGET_YEAR, TAG_CD, EDITOR_EMP_NO, EDITOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, BID_SUBJECT_CD, BID_CASE_ID)"
                + " VALUES (?, ?, 1, 'SAVE', 'GOAL', ?, ?, '3918264', '1대리', 0, 'bid_board', 'seed', 1, '2026-11-25T00:00:00+09:00', 'MAIN_BANK', ?)",
                INST, no, Integer.parseInt(today().substring(0, 4)), tag, bc);
    }

    private void noticeRecord(String status, String next) {
        jdbc.update("INSERT INTO NOTICE_ROUND (INSTITUTION_ID, ROUND_SEQ, SOURCE_CD, OPENED_AT, OPENED_BY)"
                + " VALUES (?, 1, 'INST_DATA', '2026-01-01T00:00:00+09:00', '3918264')", INST);
        jdbc.update("INSERT INTO NOTICE_ROUND_LOG (INSTITUTION_ID, ROUND_SEQ, REV_NO, STATUS_CD, NEXT_CHECK_DATE, HANDLER_EMP_NO, HANDLER_NAME, SCREEN_ID, BUTTON_ID, HANDLED_AT)"
                + " VALUES (?, 1, 1, ?, ?, '3918264', '1대리', 'bid_notice', 'save', '2026-11-16T00:00:00+09:00')", INST, status, next);
    }

    // ── 시작화면 줄 ──────────────────────────────────────────────────

    @Test
    public void N1_담당_팀원은_자기_건의_지난_예상일을_보고_응답은_no_store() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(1), MEMBER);
        MvcResult r = getAs(MEMBER);
        assertEquals(200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode it = item(r, bc);
        assertNotNull(it);
        assertEquals(1, it.path("days_over").asInt());
        assertEquals("institution", it.path("date_basis").asText());
        assertEquals(daysAgo(1), it.path("expected_date").asText());
        assertEquals(INST, it.path("institution_id").asText());
        assertFalse(it.path("institution_name").asText().isEmpty());
    }

    @Test
    public void N2_같은_팀_다른_팀원은_남의_건을_보지_못한다() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(3), MEMBER);
        assertNull(item(getAs(MEMBER2), bc));
        assertNotNull(item(getAs(MEMBER), bc));
    }

    @Test
    public void N3_예상일이_오늘이면_아직_지난_것이_아니다() throws Exception {
        String bc = seed("CONFIRMED", today(), MEMBER);
        assertNull(item(getAs(MEMBER), bc));
    }

    @Test
    public void N4_수의계약_구분이면_예외() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(2), MEMBER);
        assertNotNull(item(getAs(MEMBER), bc));
        addTarget(bc, "NEW_PRIVATE");
        assertNull(item(getAs(MEMBER), bc));
    }

    @Test
    public void N5_공고_상태를_기록하면_해제되고_지연은_다음_확인일과_무관하게_계속_해제() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(2), MEMBER);
        noticeRecord("IN_PROGRESS", null);
        assertNull(item(getAs(MEMBER), bc));
        jdbc.update("UPDATE NOTICE_ROUND_LOG SET STATUS_CD = 'DELAYED', NEXT_CHECK_DATE = ? WHERE INSTITUTION_ID = ?", today(), INST);
        assertNull(item(getAs(MEMBER), bc));   // 옛 행의 다음 확인일이 지나도 다시 올라오지 않는다(NEXT 171)
        jdbc.update("UPDATE NOTICE_ROUND_LOG SET NEXT_CHECK_DATE = NULL WHERE INSTITUTION_ID = ?", INST);
        assertNull(item(getAs(MEMBER), bc));
    }

    /** 12-16 공고 기간 — 담당이 적은 공고 시작일(START)·미정(tbd)이 든 기록 한 건. */
    private void noticeRecordPeriod(String status, String start, int startTbd) {
        noticeRecord(status, null);
        jdbc.update("UPDATE NOTICE_ROUND_LOG SET NOTICE_START_DATE = ?, NOTICE_START_TBD = ? WHERE INSTITUTION_ID = ?", start, startTbd, INST);
    }

    @Test
    public void N12_지연_기록의_지난_담당_예정일은_다시_미처리로_올라오고_근거는_record() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(5), MEMBER);   // 기관 종료일 추정은 5일 전 — 담당 예정일이 우선한다
        noticeRecordPeriod("DELAYED", daysAgo(1), 0);
        JsonNode it = item(getAs(MEMBER), bc);
        assertNotNull(it);
        assertEquals("record", it.path("date_basis").asText());
        assertEquals(daysAgo(1), it.path("expected_date").asText());
        assertEquals(1, it.path("days_over").asInt());
        assertFalse(it.path("date_estimated").asBoolean());
        // 공고 진행 중으로 바뀌면(지난 날짜 = 확정 공고일) 빠진다
        jdbc.update("UPDATE NOTICE_ROUND_LOG SET STATUS_CD = 'IN_PROGRESS' WHERE INSTITUTION_ID = ?", INST);
        assertNull(item(getAs(MEMBER), bc));
    }

    @Test
    public void N13_지연_기록의_미래_예정일_오늘_미정은_알림이_없다() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(5), MEMBER);
        noticeRecordPeriod("DELAYED", LocalDate.parse(today()).plusDays(3).toString(), 0);
        assertNull("미래 예정일", item(getAs(MEMBER), bc));
        jdbc.update("UPDATE NOTICE_ROUND_LOG SET NOTICE_START_DATE = ? WHERE INSTITUTION_ID = ?", today(), INST);
        assertNull("오늘은 아직 경과가 아니다", item(getAs(MEMBER), bc));
        jdbc.update("UPDATE NOTICE_ROUND_LOG SET NOTICE_START_DATE = NULL, NOTICE_START_TBD = 1 WHERE INSTITUTION_ID = ?", INST);
        assertNull("미정", item(getAs(MEMBER), bc));
    }

    private void line(int no, String from, String to) {
        jdbc.update("INSERT INTO INST_BANK_CONTRACT (INSTITUTION_ID, CONTRACT_NO, REV_NO, ACTION_CD, ORIGIN_CD, RANK_CD, BANK_CD, TERM_FROM, TERM_TO,"
                + " SRC_KIND, SRC_NO, CHECKED_DATE, EDITOR_EMP_NO, EDITOR_NAME, SCREEN_ID, BUTTON_ID, SAVED_AT)"
                + " VALUES (?, ?, 1, 'SAVE', 'MANUAL', 'FIRST', 'B04', ?, ?, 'DOC_NO', '제2019-1호', '2026-11-25', '3918264', '1대리', 'seed', 'seed',"
                + " '2026-11-25T00:00:00+09:00')", INST, no, from, to);
    }

    @Test
    public void N10_첫_서버추정일은_date_estimated_참이고_직접주기_수정으로_밀리지_않는다() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(1), MEMBER);
        LocalDate t = LocalDate.parse(today());
        jdbc.update("UPDATE INSTITUTIONS SET CONTRACT_END = NULL, LAST_BID = ?, TERM = 3 WHERE INSTITUTION_ID = ?",
                t.minusYears(4).minusDays(1).toString(), INST);
        line(1, "2015-01-01", "2018-12-31");
        line(2, "2019-01-01", "2022-12-31");
        JsonNode it = item(getAs(MEMBER), bc);
        assertNotNull(it);
        assertEquals("estimate", it.path("date_basis").asText());
        assertTrue(it.path("date_estimated").asBoolean());
        jdbc.update("INSERT INTO INST_TERM_CYCLE (INSTITUTION_ID, REV_NO, ACTION_CD, TERM_YEARS, REASON, EDITOR_EMP_NO, EDITOR_NAME,"
                + " SCREEN_ID, BUTTON_ID, SAVED_AT) VALUES (?, 1, 'SAVE', 5, '조례 확인', '3918264', '1대리', 'institution_edit',"
                + " 'save_term_cycle', '2026-12-13T00:00:00+09:00')", INST);
        assertEquals(it.path("expected_date"), item(getAs(MEMBER), bc).path("expected_date"));   // 첫 추정은 주기 수정으로 밀리지 않는다
    }

    @Test
    public void N11_기관_자료_주기_계산도_서버추정일로_표시한다() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(1), MEMBER);
        LocalDate t = LocalDate.parse(today());
        jdbc.update("UPDATE INSTITUTIONS SET CONTRACT_END = NULL, LAST_BID = ?, TERM = 4 WHERE INSTITUTION_ID = ?",
                t.minusYears(4).minusDays(1).toString(), INST);
        JsonNode it = item(getAs(MEMBER), bc);
        assertNotNull(it);
        assertEquals("estimate", it.path("date_basis").asText());
        assertTrue(it.path("date_estimated").asBoolean());
    }

    @Test
    public void N6_끝난_건은_대상이_아니다() throws Exception {
        String bc = seed("CANCELLED", daysAgo(2), MEMBER);
        assertNull(item(getAs(MEMBER), bc));
    }

    @Test
    public void N7_영업_밖_역할은_403이고_DENIED가_남고_사번이_없으면_401() throws Exception {
        seed("CONFIRMED", daysAgo(2), MEMBER);
        int before = count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE = 'DENIED' AND REQ_PATH = '/me/notice-due'");
        assertEquals(403, getAs(DESIGNER).getResponse().getStatus());
        assertEquals(before + 1, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE = 'DENIED' AND REQ_PATH = '/me/notice-due'"));
        assertEquals(401, getAs(null).getResponse().getStatus());
    }

    // ── 팀장 쪽지 훑기 ───────────────────────────────────────────────

    @Test
    public void N8_훑으면_팀장에게_쪽지_1통_두번째는_0_본문에_사번이_없다() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(2), MEMBER);
        String id = noteId(bc, daysAgo(2));
        assertEquals(0, notesFor(LEAD, id));
        service.sweep(today());   // 다른 건의 쪽지가 같이 나갈 수 있어 보낸 수가 아니라 이 건의 쪽지로 센다
        assertEquals(1, notesFor(LEAD, id));
        service.sweep(today());   // 중복 시도는 다시 보내지 않는다(C9)
        assertEquals(1, notesFor(LEAD, id));
        assertTrue(id.startsWith("ntf-due-"));
        assertEquals(40, id.length());
        String sender = jdbc.queryForObject("SELECT SENDER FROM NOTIFICATIONS WHERE NOTIFICATION_ID = ?", String.class, id);
        assertEquals("시스템", sender);
        String content = jdbc.queryForObject("SELECT CONTENT FROM NOTIFICATIONS WHERE NOTIFICATION_ID = ?", String.class, id);
        assertTrue(content.contains(daysAgo(2) + ", 협약 종료일로 추정)"));
        assertFalse(Pattern.compile("\\d{7}").matcher(content).find());   // 사번 형식 값 없음(C9)
        assertNotNull(bc);
    }

    @Test
    public void N9_예상일이_바뀌어_다시_지나면_쪽지가_1통_더_간다() throws Exception {
        seed("CONFIRMED", daysAgo(3), MEMBER);
        int base = notesTo(LEAD);
        assertEquals(1, service.sweep(today()));
        setDue(daysAgo(1));
        assertEquals(1, service.sweep(today()));
        assertEquals(base + 2, notesTo(LEAD));
        setDue(daysAgo(3));   // 같은 날짜로 되돌려도 다시 보내지 않는다
        assertEquals(0, service.sweep(today()));
    }

    @Test
    public void N10_팀장이_담당이면_쪽지가_없다_시작화면_줄로_충분() throws Exception {
        seed("CONFIRMED", daysAgo(2), LEAD);
        int base = notesTo(LEAD);
        assertEquals(0, service.sweep(today()));
        assertEquals(base, notesTo(LEAD));
    }

    @Test
    public void N11_결재선_미지정_팀원이_담당이면_쪽지를_보내지_않는다() throws Exception {
        seed("CONFIRMED", daysAgo(2), MEMBER);
        jdbc.update("UPDATE USERS SET APPROVER_MANUAL = 0 WHERE EMP_NO = ?", MEMBER);
        int base = notesTo(LEAD);
        assertEquals(0, service.sweep(today()));
        assertEquals(base, notesTo(LEAD));
    }

    @Test
    public void N12_스위치_기본은_꺼짐이라_sweepIfDue는_0이고_쪽지가_없다() throws Exception {
        seed("CONFIRMED", daysAgo(2), MEMBER);
        int base = notesTo(LEAD);
        assertEquals(0, service.sweepIfDue());
        assertEquals(base, notesTo(LEAD));
    }

    @Test
    public void N13_팀원_B가_GET을_불러도_받는_사람은_담당의_팀장이고_이력에는_숫자만() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(2), MEMBER);
        String id = noteId(bc, daysAgo(2));
        int base = notesTo(MEMBER2);
        Object old = ReflectionTestUtils.getField(service, "notifyEnabled");
        Object oldSweep = ReflectionTestUtils.getField(service, "lastSweep");   // 다른 시험에 새지 않게 원래 값으로 되돌린다
        ReflectionTestUtils.setField(service, "notifyEnabled", true);
        ReflectionTestUtils.setField(service, "lastSweep", new java.util.concurrent.atomic.AtomicLong(0L));
        try {
            MvcResult r = getAs(MEMBER2);
            assertEquals(200, r.getResponse().getStatus());
            assertNull(item(r, bc));   // B 의 건이 아니다
        } finally {
            ReflectionTestUtils.setField(service, "notifyEnabled", old);
            ReflectionTestUtils.setField(service, "lastSweep", oldSweep);
        }
        assertEquals(1, notesFor(LEAD, id));
        assertEquals(0, notesFor(MEMBER2, id));
        assertEquals(base, notesTo(MEMBER2));
        List<String> detail = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE REQ_PATH = '/me/notice-due' ORDER BY LOG_ID DESC", String.class);
        assertTrue(detail.get(0), detail.get(0).matches("notice_due n=0 sweep_sent=\\d+ code=NOTICE_DUE.*"));
        assertFalse(detail.get(0).contains(INST));
    }

    // ── 대상 거름·받는 사람 경로(qa 보강) ────────────────────────────

    @Test
    public void N14_띠_칸이_제안서_제출_탈락_협약_완료면_줄과_쪽지에서_빠진다() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(2), MEMBER);
        String id = noteId(bc, daysAgo(2));
        assertNotNull(item(getAs(MEMBER), bc));
        String[][] cases = {{"PROPOSAL_SUBMIT", "DONE"}, {"RESULT", "LOST"}, {"CEREMONY", "DONE"}};
        for (String[] c : cases) {
            mark(bc, c[0], c[1]);
            assertNull(c[0] + "=" + c[1], item(getAs(MEMBER), bc));
            service.sweep(today());
            assertEquals(c[0], 0, notesFor(LEAD, id));
            jdbc.update("DELETE FROM BID_PREP_CHECK WHERE BID_CASE_ID = ?", bc);
            assertNotNull(c[0] + " 지우면 다시 대상", item(getAs(MEMBER), bc));
        }
    }

    @Test
    public void N15_담당이_없으면_확정자의_팀장에게_확정자가_팀장이면_그에게() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(2), MEMBER);
        String id = noteId(bc, daysAgo(2));
        jdbc.update("UPDATE BID_ASSIGNMENT SET ACTIVE_YN = 0 WHERE BID_CASE_ID = ?", bc);
        assertNull(item(getAs(MEMBER), bc));   // 담당이 없으니 시작화면 줄은 없다
        service.sweep(today());                // 확정자 = 1대리(팀원) → 그의 팀장
        assertEquals(1, notesFor(LEAD, id));
        jdbc.update("DELETE FROM NOTIFICATIONS WHERE NOTIFICATION_ID = ?", id);
        jdbc.update("UPDATE BID_PREP SET CONFIRMED_BY = ? WHERE BID_CASE_ID = ?", LEAD, bc);
        service.sweep(today());                // 확정자 = 팀장 본인 → 그에게
        assertEquals(1, notesFor(LEAD, id));
    }

    @Test
    public void N16_금고가_아닌_입찰_대상은_줄도_쪽지도_없다() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(2), MEMBER);
        String id = noteId(bc, daysAgo(2));
        assertNotNull(item(getAs(MEMBER), bc));
        jdbc.update("UPDATE BID_CASES SET BID_SUBJECT_CD = 'FUND_MGMT' WHERE BID_CASE_ID = ?", bc);
        assertNull(item(getAs(MEMBER), bc));
        service.sweep(today());
        assertEquals(0, notesFor(LEAD, id));
    }

    @Test
    public void N17_입찰_건에_확정_공고일이_있으면_줄도_쪽지도_없다() throws Exception {
        String bc = seed("CONFIRMED", daysAgo(2), MEMBER);
        String id = noteId(bc, daysAgo(2));
        jdbc.update("UPDATE BID_CASES SET CONFIRMED_DATE = ? WHERE BID_CASE_ID = ?", LocalDate.parse(today()).plusDays(10).toString(), bc);
        assertNull(item(getAs(MEMBER), bc));
        service.sweep(today());
        assertEquals(0, notesFor(LEAD, id));
    }

    @Test
    public void N18_같은_기관의_진행_건이_둘이면_시작화면은_한_줄과_건_수() throws Exception {
        String bc1 = seed("CONFIRMED", daysAgo(2), MEMBER);
        String bc2 = seed("CONFIRMED", daysAgo(2), MEMBER);
        JsonNode body = json(getAs(MEMBER));
        int lines = 0;
        JsonNode line = null;
        for (JsonNode n : body.path("items")) {
            if (INST.equals(n.path("institution_id").asText())) {
                lines++;
                line = n;
            }
        }
        assertEquals(1, lines);
        assertEquals(2, line.path("case_count").asInt());
        assertEquals(2, line.path("days_over").asInt());
        String kept = line.path("bid_case_id").asText();
        assertTrue(kept.equals(bc1) || kept.equals(bc2));
        // 쪽지는 건 단위 1회 그대로 — 두 건이 각자 1통
        service.sweep(today());
        assertEquals(1, notesFor(LEAD, noteId(bc1, daysAgo(2))));
        assertEquals(1, notesFor(LEAD, noteId(bc2, daysAgo(2))));
    }
}
