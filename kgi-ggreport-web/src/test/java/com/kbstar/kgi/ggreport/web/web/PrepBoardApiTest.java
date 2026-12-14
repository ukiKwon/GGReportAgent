package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.service.BidSubjects;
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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 102 대시보드 서버 — GET /prep-board(열·행·열람 범위·감사)와 PUT 칸 체크(담당·개정 번호·감사). PrepApiTest 의 도우미 틀을 따른다.
 * 시드: 영업팀 1대리 3918264·윤서준 3361829, 영업팀장 2과장 5047192, 영업부장 3부장 2674805, 관리자 8203417, 디자이너 7130526.
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 * 테스트 트랜잭션이 하나라 서비스가 던진 409 앞에서 쓴 행은 롤백되지 않는다 — 실패 케이스는 그 앞에서 쓴 것이 없는 순서로만 단언한다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepBoardApiTest {

    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String LEAD2 = "5640327";   // 다른 영업팀장(시드: 아래 팀원 없음)
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String DESIGNER = "7130526";
    private static final String ADMIN = "8203417";
    private static final String INST = "nowon";
    private static final String COL = "FIN_COMMITTEE";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    @Autowired private PrepMapper prepMapper;
    private final ObjectMapper om = new ObjectMapper();

    @Before public void 옛_개설_신청_켜기() { openApproval.setForTest(true); }   // 옛 흐름·남은 대기 건 처리를 본다 — 새 흐름은 PrepStartApiTest
    @After public void 옛_개설_신청_끄기() { openApproval.setForTest(false); }

    @Before
    public void 올해_목표_바탕() {   // NEXT 114 — 제안 확정은 올해 목표 기관만. 시험 트랜잭션 안이라 끝나면 롤백된다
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

    private String confirm(String emp, String inst) throws Exception {
        MvcResult r = postJson("/preps", emp, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(201, r.getResponse().getStatus());
        return json(r).path("bid_case_id").asText();
    }

    /** 확정(1대리) → 개설 신청(윤서준 지명) → 영업팀장 승인. 담당자는 윤서준이다. */
    private String opened(String inst) throws Exception {
        String bid = confirm(MEMBER, inst);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":[\"" + MEMBER2 + "\"]}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        long req = json(r).path("req_id").asLong();
        assertEquals(200, postJson("/approval-requests/" + req + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}").getResponse().getStatus());
        return bid;
    }

    private MvcResult list(String emp, String query, String button) throws Exception {
        MockHttpServletRequestBuilder b = get("/prep-board" + (query == null ? "" : "?" + query)).header("X-Emp-No", emp);
        if (button != null) { b = b.header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult check(String emp, String bid, String col, String body) throws Exception {
        return mockMvc.perform(put("/bidcases/" + bid + "/prep/board-checks/" + col).contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "" : body).header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check")).andReturn();
    }

    private static String mark(String m, int base) {
        return "{\"mark_cd\":\"" + m + "\",\"base_rev\":" + base + "}";
    }

    private JsonNode row(JsonNode listBody, String bid) {
        for (JsonNode r : listBody.path("rows")) {
            if (bid.equals(r.path("bid_case_id").asText())) { return r; }
        }
        return null;
    }

    private int actCount(String bid, String action, String outcome) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=?", bid, action, outcome);
    }

    private int checkRows(String bid) {
        return count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=?", bid);
    }

    /** 역할을 바꾼 뒤 사용자 캐시를 비운다 — PrepApiTest.flushCache 와 같은 방식(쓰기 호출이 캐시를 비운다). */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    /** 12-11 (10)-6 — T1 체크 전제(기관 정보 요약 확정 판). 가상 해시. */
    private void confirmSummary(String bid) throws Exception {
        String now = Times.nowIso();
        jdbc.update("INSERT INTO BID_PREP_FORM (BID_CASE_ID, FORM_CD, TASK_CD, CUR_VER, CONFIRMED_VER, CONFIRMED_SHA256, CONFIRMED_BY, CONFIRMED_VERIFIED, CONFIRMED_AT,"
                        + " CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?,'INST_SUMMARY','T1',1,1,?,?,0,?,?,?,?,?)",
                bid, new String(new char[64]).replace('\0', '0'), MEMBER2, now, MEMBER2, now, MEMBER2, now);
        flushCache();
    }

    private void setState(String bid, String state) {
        jdbc.update("UPDATE BID_PREP SET STATE_CD = ? WHERE BID_CASE_ID = ?", state, bid);   // PrepFormApiTest 관례 — 승인 흐름 대신 직접 지정
    }

    /** 체크 감사 한 줄 수 — TASK_CD 가 null 이면 IS NULL 로 비교한다. */
    private int actByCol(String bid, String action, String outcome, String taskCd) {
        return taskCd == null
                ? count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=? AND TASK_CD IS NULL", bid, action, outcome)
                : count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=? AND TASK_CD=?", bid, action, outcome, taskCd);
    }

    // ── 목록 ─────────────────────────────────────────────────────────

    @Test
    public void D1_목록은_현황표_30칸과_아이콘_4값을_주고_행에_가결_부결_키가_없다() throws Exception {
        String bid = opened(INST);
        MvcResult r = list(MEMBER, "scope=team", "open");
        assertEquals(200, r.getResponse().getStatus());
        JsonNode b = json(r);
        assertEquals(30, b.path("columns").size());
        boolean hasSubmit = false;
        for (JsonNode c : b.path("columns")) {
            if ("PROPOSAL_SUBMIT".equals(c.path("col_cd").asText())) {
                hasSubmit = true;
                assertEquals("제안서 제출", c.path("label").asText());
                assertFalse(c.path("editable").asBoolean());   // 12-07 — [제출] 팀장 확인으로만(AUTO)
                assertEquals(4, c.path("marks").size());
            }
            if ("RESULT".equals(c.path("col_cd").asText())) {
                assertEquals("WON", c.path("marks").get(0).asText());
                assertEquals("LOST", c.path("marks").get(1).asText());
            }
        }
        assertTrue(hasSubmit);
        assertEquals(4, b.path("result_marks").size());
        assertEquals("WON", b.path("result_marks").get(0).path("mark_cd").asText());
        assertEquals("선정", b.path("result_marks").get(0).path("name").asText());
        assertEquals("탈락", b.path("result_marks").get(1).path("name").asText());
        JsonNode first = b.path("columns").get(0);
        assertEquals("NOTICE_CHECK", first.path("col_cd").asText());
        assertEquals("NOTICE", first.path("kind").asText());
        assertFalse(first.path("editable").asBoolean());
        boolean atmEditable = false;
        for (JsonNode c : b.path("columns")) {
            assertFalse("BOARD 칸(T5)은 없다", "BOARD".equals(c.path("col_cd").asText()));
            assertFalse("묶음 머리는 칸이 아니다", "SUBMIT_APPR".equals(c.path("col_cd").asText()));
            if ("ATM".equals(c.path("col_cd").asText())) { atmEditable = c.path("editable").asBoolean(); }
        }
        assertTrue(atmEditable);
        assertEquals(4, b.path("groups").size());
        assertEquals("사후 관리", b.path("groups").path("AFTER_CARE").asText());
        assertEquals(4, b.path("marks").size());
        assertEquals("V", b.path("marks").get(0).path("symbol").asText());
        assertEquals("△", b.path("marks").get(1).path("symbol").asText());
        assertEquals("-", b.path("marks").get(2).path("symbol").asText());
        assertEquals("", b.path("marks").get(3).path("symbol").asText());
        JsonNode row = row(b, bid);
        assertNotNull(row);
        assertFalse(row.path("can_check").asBoolean());   // 1대리은 담당이 아니다
        assertFalse(row.path("is_mine").asBoolean());
        assertFalse("개설 승인 뒤(IN_PROGRESS) 상세는 담당·팀장·부장만 — 담당 아닌 영업팀원은 칸 값만 본다(canSee)", row.path("can_view").asBoolean());
        assertTrue(row.path("assignee_names").size() == 1);
        assertFalse(row.has("board_result"));
        assertFalse(row.has("detail_cd"));
        assertEquals(30, row.path("cells").size());
        assertEquals("ACTIVE", row.path("case_status").asText());
        assertTrue(row.path("result_cd").isNull());
        assertFalse(row.path("result_recheck").asBoolean());
        JsonNode fin = row.path("cells").path(COL);
        assertEquals("NONE", fin.path("mark_cd").asText());
        assertTrue(fin.path("marked_on").isNull());
        assertEquals(0, fin.path("rev_no").asInt());
        assertEquals("NOTICE", row.path("cells").path("NOTICE_CHECK").path("source").asText());
    }

    @Test
    public void 협약체결품의_항목은_요청_순서로_표시하고_각각_저장한다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, "CONTRACT_AUDIT", mark("DONE", 0)).getResponse().getStatus());
        JsonNode before = json(list(MEMBER2, "scope=mine", "open"));
        java.util.List<String> names = new java.util.ArrayList<>();
        for (JsonNode col : before.path("columns")) {
            if ("CONTRACT_APPR".equals(col.path("group").asText())) {
                names.add(col.path("label").asText());
            }
        }
        assertEquals(java.util.Arrays.asList("일상감사", "일상감시", "전략기획부", "준법추진부", "법률지원부", "영업점 안내"), names);
        assertEquals("NONE", row(before, bid).path("cells").path("CONTRACT_MONITOR").path("mark_cd").asText());
        assertEquals(200, check(MEMBER2, bid, "CONTRACT_MONITOR", mark("IN_PROGRESS", 0)).getResponse().getStatus());
        assertEquals(200, check(MEMBER2, bid, "CONTRACT_LEGAL", mark("NA", 0)).getResponse().getStatus());
        JsonNode cells = row(json(list(MEMBER2, "scope=mine", "open")), bid).path("cells");
        assertEquals("DONE", cells.path("CONTRACT_AUDIT").path("mark_cd").asText());
        assertEquals("IN_PROGRESS", cells.path("CONTRACT_MONITOR").path("mark_cd").asText());
        assertEquals("NA", cells.path("CONTRACT_LEGAL").path("mark_cd").asText());
    }

    @Test
    public void S3a_결과발표_칸만_선정_탈락을_받고_제안서_제출_칸은_직접_체크가_409_NOT_MANUAL이며_옛_완료는_제출로_읽히고_건_상태_키가_목록에_실린다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, "RESULT", mark("WON", 0)).getResponse().getStatus());
        MvcResult bad = check(MEMBER2, bid, "RESULT", mark("DONE", 1));   // 새 저장은 옛 완료를 받지 않는다
        assertEquals(400, bad.getResponse().getStatus());
        assertEquals("BAD_MARK", json(bad).path("detail").path("code").asText());
        assertEquals(400, check(MEMBER2, bid, "PT", mark("WON", 0)).getResponse().getStatus());   // 다른 칸은 선정·탈락 불가
        assertEquals(400, check(MEMBER2, bid, "ATM", mark("LOST", 0)).getResponse().getStatus());
        MvcResult ps = check(MEMBER2, bid, "PROPOSAL_SUBMIT", mark("DONE", 0));   // 12-07 — 직접 체크 불가
        assertEquals(409, ps.getResponse().getStatus());
        assertEquals("NOT_MANUAL", json(ps).path("detail").path("code").asText());
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'PROPOSAL_SUBMIT', 1, 'DONE', NULL, ?, ?, '윤서준', 0, 'seed', 'seed', 1, ?)",
                bid, com.kbstar.kgi.ggreport.web.support.Times.todayKst(), MEMBER2, com.kbstar.kgi.ggreport.web.support.Times.nowIso());   // 옛 손 체크 완료 = 제출(읽기 규칙)

        JsonNode p = preps(MEMBER, bid);
        assertEquals("CONTRACT_PLANNED", p.path("stage5_cd").asText());      // 선정 + 협약 전
        assertEquals("ACTIVE", p.path("case_status").asText());
        assertEquals("WON", p.path("result_cd").asText());
        assertFalse(p.path("result_recheck").asBoolean());
        assertEquals("DONE", p.path("marks").path("submit").path("mark_cd").asText());
        assertEquals("WON", p.path("marks").path("result").path("mark_cd").asText());
        assertEquals("NONE", p.path("marks").path("ceremony").path("mark_cd").asText());
        assertFalse(p.path("opened_at").isNull());
        assertTrue(p.path("case_year").asInt() >= 2026);
        assertFalse("목록에는 사람 이름 키가 없다", p.has("by_name"));

        assertEquals(200, check(MEMBER2, bid, "RESULT", mark("LOST", 1)).getResponse().getStatus());
        JsonNode lost = preps(MEMBER, bid);
        assertEquals("ENDED", lost.path("stage5_cd").asText());
        assertEquals("DROP", lost.path("end_kind").asText());
        assertEquals("DROPPED", lost.path("case_status").asText());
        JsonNode br = row(json(list(MEMBER2, null, "open")), bid);
        assertEquals("DROPPED", br.path("case_status").asText());
        assertEquals("LOST", br.path("result_cd").asText());
    }

    @Test
    public void S3a2_stage_name은_협약_완료_건에만_실리고_state_name은_사전준비_중_그대로이며_일반_진행_건은_null이다() throws Exception {
        String bid = opened(INST);
        JsonNode plain = preps(MEMBER, bid);
        assertTrue(plain.has("stage_name"));
        assertTrue("일반 진행 건은 null", plain.path("stage_name").isNull());
        JsonNode plainDetail = json(mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn());
        assertTrue(plainDetail.has("stage_name") && plainDetail.path("stage_name").isNull());

        assertEquals(200, check(MEMBER2, bid, "CEREMONY", mark("DONE", 0)).getResponse().getStatus());
        JsonNode done = preps(MEMBER, bid);
        assertEquals("CONTRACT_DONE", done.path("stage5_cd").asText());
        assertEquals("협약 완료", done.path("stage_name").asText());
        assertEquals("IN_PROGRESS", done.path("state_cd").asText());
        assertEquals("사전준비 중", done.path("state_name").asText());
        JsonNode doneDetail = json(mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn());
        assertEquals("협약 완료", doneDetail.path("stage_name").asText());
        assertEquals("사전준비 중", doneDetail.path("state_name").asText());
    }

    private JsonNode preps(String emp, String bid) throws Exception {
        JsonNode all = json(mockMvc.perform(get("/preps").header("X-Emp-No", emp)).andReturn());
        for (JsonNode r : all) { if (bid.equals(r.path("bid_case_id").asText())) { return r; } }
        throw new AssertionError("목록에 건이 없다: " + bid);
    }

    @Test
    public void D2_목록을_열면_DASH_LIST_감사_한_줄이_누가_어느_화면_어느_버튼으로_남는다() throws Exception {
        opened(INST);
        assertEquals(200, list(MEMBER, null, "open").getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST' AND OUTCOME='OK' AND BID_CASE_ID='NONE'"
                + " AND ACTOR_EMP_NO=? AND SCREEN_ID='prep_dashboard' AND BUTTON_ID='open' AND UI_VALID=1", MEMBER));
    }

    @Test
    public void D3_담당자_본인의_행만_is_mine_이고_can_check_가_참이다() throws Exception {
        String bid = opened(INST);
        JsonNode mine = row(json(list(MEMBER2, null, "open")), bid);
        assertTrue(mine.path("is_mine").asBoolean());
        assertTrue(mine.path("can_check").asBoolean());
        JsonNode other = row(json(list(MEMBER, "scope=team", "open")), bid);
        assertFalse(other.path("is_mine").asBoolean());
        assertNull("확정만 한 사람의 내 작업에는 없다(사용자 11-27)", row(json(list(MEMBER, null, "open")), bid));
    }

    @Test
    public void D4_영업팀장과_영업부장은_열람은_되고_담당이_아니면_체크는_안_된다() throws Exception {
        String bid = opened(INST);
        for (String emp : new String[]{LEAD, HEAD}) {
            MvcResult r = list(emp, null, "open");
            assertEquals(200, r.getResponse().getStatus());
            JsonNode row = row(json(r), bid);
            assertFalse(row.path("can_check").asBoolean());
            assertFalse(row.path("is_mine").asBoolean());
            assertTrue(row.path("can_view").asBoolean());
        }
    }

    @Test
    public void D5_디자이너는_403이고_거부_감사가_남는다_전산팀인_관리자는_전산_짧은_표() throws Exception {
        assertEquals(403, list(DESIGNER, null, "open").getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST' AND OUTCOME='DENIED' AND ACTOR_EMP_NO=?", DESIGNER));
        MvcResult it = list(ADMIN, null, "open");   // NEXT 200 — ADMIN 계정의 역할은 '전산팀'
        assertEquals(200, it.getResponse().getStatus());
        assertEquals("IT", json(it).path("view").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST' AND OUTCOME='DENIED' AND ACTOR_EMP_NO=?", ADMIN));
    }

    @Test
    public void D6_담당이_T1을_끝내면_기관_정보_분석_칸이_V와_오늘_날짜가_된다() throws Exception {
        String bid = opened(INST);
        confirmSummary(bid);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/tasks/T1/check", MEMBER2, "").getResponse().getStatus());
        JsonNode cells = row(json(list(MEMBER, "scope=team", "refresh")), bid).path("cells");
        JsonNode t1 = cells.path("INST_ANALYSIS");
        assertEquals("DONE", t1.path("mark_cd").asText());
        assertEquals(Times.todayKst(), t1.path("marked_on").asText());
        assertEquals("AUTO", t1.path("source").asText());
        assertEquals("NONE", cells.path("PROFIT").path("mark_cd").asText());
    }

    @Test
    public void D7_확정만_한_건은_자동_칸이_모두_빈칸이고_체크할_수_없다() throws Exception {
        String bid = confirm(MEMBER, INST);
        JsonNode row = row(json(list(MEMBER, null, "open")), bid);
        assertFalse(row.path("can_check").asBoolean());
        for (String c : new String[]{"INST_ANALYSIS", "PROFIT", "PROPOSAL"}) {
            assertEquals(c, "NONE", row.path("cells").path(c).path("mark_cd").asText());
        }
    }

    @Test
    public void D21_끝난_건은_기본_목록에_없고_include_ended는_ended와_감사_DASH_LIST_ENDED를_남긴다() throws Exception {
        String bid = confirm(MEMBER, INST);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/unconfirm", LEAD, "{\"reason\":\"가상 취소\"}").getResponse().getStatus());
        assertEquals(null, row(json(list(MEMBER, null, "open")), bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST_ENDED'"));
        JsonNode with = row(json(list(MEMBER, "include_ended=true", "refresh")), bid);
        assertNotNull(with);
        assertTrue(with.path("ended").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST_ENDED' AND OUTCOME='OK' AND BID_CASE_ID='NONE'"
                + " AND ACTOR_EMP_NO=? AND SCREEN_ID='prep_dashboard' AND BUTTON_ID='refresh' AND UI_VALID=1", MEMBER));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST' AND OUTCOME='OK'"));   // 앞의 기본 목록 한 줄은 그대로
        // 시작 전 확정 취소는 담당 미정 — 확정자(1대리)가 속한 팀장의 팀 작업, 부서 작업, 확정자 본인의 '내 작업'에 실리고 다른 팀 팀장의 팀 작업에는 없다(사용자 11-27 밤).
        assertNull(row(json(list(MEMBER2, "include_ended=1", "refresh")), bid));
        assertNotNull(row(json(list(LEAD, "include_ended=1", "refresh")), bid));
        assertNull(row(json(list(LEAD2, "include_ended=1", "refresh")), bid));   // 다른 팀
        JsonNode inDept = row(json(list(HEAD, "include_ended=1&scope=dept", "refresh")), bid);
        assertNotNull(inDept);
        assertTrue(inDept.path("can_view").asBoolean());                 // 부장은 모든 상태를 본다
        JsonNode otherDept = row(json(list(MEMBER2, "include_ended=1&scope=dept", "refresh")), bid);
        assertNotNull(otherDept);
        assertFalse(otherDept.path("can_view").asBoolean());             // 확정자가 아닌 팀원은 못 연다 → 이름 가림(P3-4)
        assertTrue(otherDept.path("confirmed_by_name").isNull());
        assertEquals(0, otherDept.path("assignee_names").size());       // security F2 — 담당자 이름 가림도 고정
        for (JsonNode c : otherDept.path("cells")) {                      // 칸마다 체크한 사람 이름 가림 — AUTO 칸은 by_name 키 자체가 없다(NOTICE·MANUAL 칸만 키가 있다)
            if (c.has("by_name")) { assertTrue(c.path("by_name").isNull()); }
        }
        assertFalse(with.path("confirmed_by_name").isNull());   // 확정자 본인은 상세를 볼 수 있다
    }

    // ── 체크 ─────────────────────────────────────────────────────────

    // ── NEXT 133 11단계 제출서류 숫자(현황 표 SUBMIT_DOCS 칸) ─────────────────

    private long[] sdAdd(String bid, String lines, String kind) throws Exception {
        com.fasterxml.jackson.databind.node.ObjectNode body = om.createObjectNode().put("lines", lines).put("kind_cd", kind);
        if ("NA".equals(kind)) { body.put("na_reason_cd", "01"); }   // DB 076 이후 NA는 na_reason_cd 필수 (01 = 제출 예외, COMMON_CODE PREP_DOC_NA_REASON)
        MvcResult r = postJson("/bidcases/" + bid + "/prep/submit-docs/items", MEMBER2, body.toString());
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 201, r.getResponse().getStatus());
        JsonNode a = json(r).path("added");
        long[] ids = new long[a.size()];
        for (int i = 0; i < ids.length; i++) { ids[i] = a.get(i).path("item_id").asLong(); }
        return ids;
    }

    private void sdCheck(String bid, long itemId, int rev, boolean on) throws Exception {
        MvcResult r = mockMvc.perform(put("/bidcases/" + bid + "/prep/submit-docs/items/" + itemId + "/check").contentType(MediaType.APPLICATION_JSON)
                .content("{\"base_rev\":" + rev + ",\"checked\":" + on + "}").header("X-Emp-No", MEMBER2)).andReturn();
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, r.getResponse().getStatus());
    }

    // submitDocsCell_hasCounts
    @Test
    public void 제출서류_칸에는_목록_필수_준비_숫자_셋이_실리고_체크_값은_그대로다() throws Exception {
        String bid = opened(INST);
        long[] req = sdAdd(bid, "비밀서류이름A\n비밀서류이름B\n비밀서류이름C", "REQ");
        long opt = sdAdd(bid, "비밀서류이름D", "OPT")[0];
        sdCheck(bid, req[0], 1, true);
        sdCheck(bid, req[1], 1, true);
        sdCheck(bid, opt, 1, true);   // 선택 서류의 체크는 준비 n 에 안 센다
        MvcResult r = list(MEMBER2, null, "open");
        JsonNode cell = row(json(r), bid).path("cells").path("SUBMIT_DOCS");
        assertEquals(4, cell.path("docs_listed").asInt());
        assertEquals(3, cell.path("docs_required").asInt());
        assertEquals(2, cell.path("docs_ready").asInt());
        assertEquals("NONE", cell.path("mark_cd").asText());
        assertEquals(0, cell.path("rev_no").asInt());
        // 담당이 아닌 영업팀원도 숫자는 보지만 서류 이름은 보지 않는다
        MvcResult other = list(MEMBER, "scope=team", "open");
        assertEquals(3, row(json(other), bid).path("cells").path("SUBMIT_DOCS").path("docs_required").asInt());
        assertFalse(other.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("비밀서류이름"));
        assertFalse(r.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("비밀서류이름"));
        // 11단계 완료는 손 체크 — 준비가 다 안 돼도 [완료]가 되고 숫자는 그대로다
        assertEquals(200, check(MEMBER2, bid, "SUBMIT_DOCS", mark("DONE", 0)).getResponse().getStatus());
        JsonNode done = row(json(list(MEMBER2, null, "refresh")), bid).path("cells").path("SUBMIT_DOCS");
        assertEquals("DONE", done.path("mark_cd").asText());
        assertEquals(2, done.path("docs_ready").asInt());
    }

    // submitDocsCell_noList_zeros — 집계 SQL 이 깨지면 방어 코드가 null 로 삼키므로 0(null 아님)을 단언한다
    @Test
    public void 항목이_없는_건의_제출서류_칸은_null이_아니라_0_0_0이다() throws Exception {
        String opened = opened(INST);
        String confirmed = confirm(MEMBER, "dobong");   // 확정만 한 건 — 개설 전
        for (String bid : new String[]{opened, confirmed}) {
            JsonNode cell = row(json(list(MEMBER, bid.equals(opened) ? "scope=team" : null, "open")), bid).path("cells").path("SUBMIT_DOCS");
            for (String k : new String[]{"docs_listed", "docs_required", "docs_ready"}) {
                assertFalse(bid + " " + k, cell.path(k).isNull() || cell.path(k).isMissingNode());
                assertTrue(bid + " " + k, cell.path(k).isNumber());
                assertEquals(bid + " " + k, 0, cell.path(k).asInt());
            }
        }
        JsonNode d = json(mockMvc.perform(get("/bidcases/" + opened + "/prep").header("X-Emp-No", MEMBER2)).andReturn()).path("submit_docs");
        assertEquals(0, d.path("listed").asInt());
        assertTrue(d.path("listed").isNumber());
    }

    // summary_matches_board_counts — REQ 5(체크 3·체크 없음 1·체크했다 푼 것 1) + OPT 1 + NA 1 + 삭제된 REQ 1
    @Test
    public void 목록_요약과_현황_표_칸의_숫자가_같다() throws Exception {
        String bid = opened(INST);
        long[] r = sdAdd(bid, "가서류\n나서류\n다서류\n라서류\n마서류\n삭제될서류", "REQ");   // r[0]·r[2]·r[4] 체크
        long opt = sdAdd(bid, "선택서류", "OPT")[0];
        long na = sdAdd(bid, "제외서류", "NA")[0];
        sdCheck(bid, r[0], 1, true);
        sdCheck(bid, r[1], 1, true);
        sdCheck(bid, r[1], 2, false);                 // 체크했다 푼 것 — 안 센다
        sdCheck(bid, r[2], 1, true);
        sdCheck(bid, r[4], 1, true);
        sdCheck(bid, opt, 1, true);
        sdCheck(bid, na, 1, true);
        sdCheck(bid, r[5], 1, true);                  // 체크 뒤 미사용으로 — 안 센다(체크값은 남지만 n/m 에서 빠진다)
        // 1차의 옛 짝 행이 남아 있어도 준비됨으로 세지 않는다(r[3] 은 체크 없음)
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, "SUBMIT", "옛파일.pdf", "pdf", 10, "0000000000000000000000000000000000000000000000000000000000000000",
                String.format("%032x", 0x5e0000ffL), "CHECKED", 1, MEMBER2, Times.nowIso(), 0);
        long legacy = jdbc.queryForObject("SELECT ATTACH_ID FROM BID_PREP_ATTACH WHERE STORE_KEY=?", Long.class, String.format("%032x", 0x5e0000ffL));
        jdbc.update("INSERT INTO BID_PREP_DOC_LINK (BID_CASE_ID, ITEM_ID, ATTACH_ID, VALID_YN, LINKED_BY, LINKED_AT, LINKED_VERIFIED) VALUES (?,?,?,1,?,?,0)",
                bid, r[3], legacy, MEMBER2, Times.nowIso());
        flushCache();
        MvcResult del = postJson("/bidcases/" + bid + "/prep/submit-docs/items/" + r[5] + "/unuse", MEMBER2, "{\"base_rev\":2}");
        assertEquals(del.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, del.getResponse().getStatus());
        JsonNode s = json(mockMvc.perform(get("/bidcases/" + bid + "/prep/submit-docs").header("X-Emp-No", MEMBER2)).andReturn()).path("summary");
        JsonNode cell = row(json(list(MEMBER2, null, "open")), bid).path("cells").path("SUBMIT_DOCS");
        assertEquals(7, s.path("listed").asInt());       // REQ 5 + OPT 1 + NA 1 (미사용으로 옮긴 것은 뺀다)
        assertEquals(5, s.path("req_total").asInt());
        assertEquals(3, s.path("req_ready").asInt());    // r[0]·r[2]·r[4] 체크
        assertEquals(s.path("listed").asInt(), cell.path("docs_listed").asInt());
        assertEquals(s.path("req_total").asInt(), cell.path("docs_required").asInt());
        assertEquals(s.path("req_ready").asInt(), cell.path("docs_ready").asInt());
        JsonNode d = json(mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER2)).andReturn()).path("submit_docs");
        assertEquals(s.path("listed").asInt(), d.path("listed").asInt());
        assertEquals(s.path("req_total").asInt(), d.path("req_total").asInt());
        assertEquals(s.path("req_ready").asInt(), d.path("req_ready").asInt());
    }

    @Test
    public void D8_담당이_체크하면_저장되고_오늘_날짜_감사_두_곳에_남는다() throws Exception {
        String bid = opened(INST);
        MvcResult r = check(MEMBER2, bid, COL, mark("DONE", 0));
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode b = json(r);
        assertTrue(b.path("saved").asBoolean());
        assertEquals(1, b.path("cell").path("rev_no").asInt());
        assertEquals(Times.todayKst(), b.path("cell").path("marked_on").asText());
        assertFalse(b.path("cell").path("by_name").isNull());
        assertFalse(b.path("cell").path("emp_verified").asBoolean());   // 자기신고
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD=? AND MARK_CD='DONE' AND MARK_DATE=?"
                + " AND PREV_MARK_CD IS NULL AND UI_VALID=1 AND SCREEN_ID='prep_dashboard' AND BUTTON_ID='dash_check'", bid, COL, Times.todayKst()));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_CHECK' AND OUTCOME='OK'"
                + " AND TASK_CD='CK_FIN_COMMITTEE' AND ACTOR_EMP_NO=?", bid, MEMBER2));
    }

    @Test
    public void D9_같은_값을_다시_저장하면_행은_그대로고_DASH_CHECK_SAME_감사가_남는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, COL, mark("DONE", 0)).getResponse().getStatus());
        MvcResult r = check(MEMBER2, bid, COL, mark("DONE", 1));
        assertEquals(200, r.getResponse().getStatus());
        assertFalse(json(r).path("saved").asBoolean());
        assertEquals(1, checkRows(bid));
        assertEquals(1, actCount(bid, "DASH_CHECK_SAME", "OK"));
    }

    @Test
    public void D10_낡은_개정_번호는_409_STALE_CHECK이고_행은_그대로다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, COL, mark("DONE", 0)).getResponse().getStatus());
        MvcResult r = check(MEMBER2, bid, COL, mark("IN_PROGRESS", 0));
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("STALE_CHECK", json(r).path("detail").path("code").asText());
        assertEquals(1, checkRows(bid));
        assertEquals(1, actCount(bid, "DASH_CHECK", "BLOCKED"));
    }

    /** qa T6 — 시험 트랜잭션 안이라 진짜 동시 실행 대신 직렬 재현(다른 표시값·없는 미래 번호까지). 진짜 동시 시험은 별도 비트랜잭션 클래스로 보류. */
    @Test
    public void D11_같은_칸을_낡은_번호나_없는_번호로_연달아_저장하면_먼저_온_것만_남고_409_STALE_CHECK이며_행은_1개다_직렬() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, COL, mark("DONE", 0)).getResponse().getStatus());   // 먼저 온 쪽
        MvcResult late = check(MEMBER2, bid, COL, mark("NA", 0));            // 같은 화면을 본 늦은 쪽 — 낡은 번호
        assertEquals(409, late.getResponse().getStatus());
        assertEquals("STALE_CHECK", json(late).path("detail").path("code").asText());
        MvcResult future = check(MEMBER2, bid, COL, mark("IN_PROGRESS", 7)); // 없는 미래 번호도 같은 409
        assertEquals(409, future.getResponse().getStatus());
        assertEquals("STALE_CHECK", json(future).path("detail").path("code").asText());
        assertEquals(1, checkRows(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND REV_NO=1 AND MARK_CD='DONE'", bid));
        assertEquals(2, actCount(bid, "DASH_CHECK", "BLOCKED"));
        assertEquals(200, check(MEMBER2, bid, COL, mark("IN_PROGRESS", 1)).getResponse().getStatus());   // 맞는 번호로 다시 하면 저장
        assertEquals(2, checkRows(bid));
    }

    @Test
    public void D12_담당이_아닌_사람은_영업팀장과_부장도_403이고_행이_늘지_않는다() throws Exception {
        String bid = opened(INST);
        for (String emp : new String[]{MEMBER, LEAD, HEAD}) {
            assertEquals(emp, 403, check(emp, bid, COL, mark("DONE", 0)).getResponse().getStatus());
        }
        assertEquals(0, checkRows(bid));
        assertEquals(3, actCount(bid, "DASH_CHECK", "DENIED"));
    }

    @Test
    public void D13_없는_건은_남의_건과_같은_403이다() throws Exception {
        opened(INST);
        MvcResult none = check(MEMBER2, "NOPE-1", COL, mark("DONE", 0));
        assertEquals(403, none.getResponse().getStatus());
    }

    @Test
    public void D14_모르는_열이나_형식_밖_열은_404다() throws Exception {
        String bid = opened(INST);
        assertEquals(404, check(MEMBER2, bid, "XYZ", mark("DONE", 0)).getResponse().getStatus());
        assertEquals(404, check(MEMBER2, bid, "fin", mark("DONE", 0)).getResponse().getStatus());
        assertEquals(404, check(MEMBER2, bid, "BOARD", mark("DONE", 0)).getResponse().getStatus());        // 27칸 — 이사회 칸(T5)은 없다
        assertEquals(404, check(MEMBER2, bid, "SUBMIT_APPR", mark("DONE", 0)).getResponse().getStatus());  // 묶음 머리
        assertEquals(0, checkRows(bid));
    }

    @Test
    public void D15_자동_칸은_409_NOT_MANUAL이다() throws Exception {
        String bid = opened(INST);
        for (String c : new String[]{"INST_ANALYSIS", "PROPOSAL"}) {
            MvcResult r = check(MEMBER2, bid, c, mark("DONE", 0));
            assertEquals(c, 409, r.getResponse().getStatus());
            assertEquals("NOT_MANUAL", json(r).path("detail").path("code").asText());
        }
        assertEquals(0, checkRows(bid));
    }

    @Test
    public void D15b_공고_칸은_확인과_취소만_적고_목록에_확인한_날과_사람이_실린다() throws Exception {
        String bid = opened(INST);
        // 진행·대상 아님은 받지 않는다
        for (String mk : new String[]{"IN_PROGRESS", "NA"}) {
            MvcResult bad = check(MEMBER2, bid, "NOTICE_CHECK", mark(mk, 0));
            assertEquals(mk, 400, bad.getResponse().getStatus());
            assertEquals("BAD_MARK", json(bad).path("detail").path("code").asText());
        }
        assertEquals(0, checkRows(bid));
        // 확인 전: 예전과 같이 mark_cd 없음
        JsonNode before = row(json(list(MEMBER2, "scope=mine", "refresh")), bid).path("cells").path("NOTICE_CHECK");
        assertTrue(before.path("mark_cd").isNull());
        assertEquals(0, before.path("rev_no").asInt());
        // 확인
        MvcResult ok = check(MEMBER2, bid, "NOTICE_CHECK", mark("DONE", 0));
        assertEquals(200, ok.getResponse().getStatus());
        assertTrue(json(ok).path("saved").asBoolean());
        assertEquals(1, checkRows(bid));
        JsonNode after = row(json(list(MEMBER2, "scope=mine", "refresh")), bid).path("cells").path("NOTICE_CHECK");
        assertEquals("DONE", after.path("mark_cd").asText());
        assertEquals(1, after.path("rev_no").asInt());
        assertFalse(after.path("confirmed_on").isNull());
        assertFalse(after.path("by_name").isNull());
        assertEquals("NOTICE", after.path("source").asText());   // 공고 상태 값은 그대로 읽기 전용
        // 취소 — 이력은 남고(2줄) 목록은 다시 확인 전
        assertEquals(200, check(MEMBER2, bid, "NOTICE_CHECK", mark("NONE", 1)).getResponse().getStatus());
        assertEquals(2, checkRows(bid));
        assertTrue(row(json(list(MEMBER2, "scope=mine", "refresh")), bid).path("cells").path("NOTICE_CHECK").path("mark_cd").isNull());
    }

    private MvcResult checkAs(String emp, String bid, String col, String body, String screen, String button) throws Exception {
        return mockMvc.perform(put("/bidcases/" + bid + "/prep/board-checks/" + col).contentType(MediaType.APPLICATION_JSON)
                .content(body).header("X-Emp-No", emp).header("X-Screen-Id", screen).header("X-Button-Id", button)).andReturn();
    }

    @Test
    public void D15c_상세_2단계_다음_확인은_prep_detail_notice_confirm으로_체크와_감사에_남는다() throws Exception {
        String bid = opened(INST);
        MvcResult ok = checkAs(MEMBER2, bid, "NOTICE_CHECK", mark("DONE", 0), "prep_detail", "notice_confirm");
        assertEquals(ok.getResponse().getContentAsString(), 200, ok.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='NOTICE_CHECK' AND SCREEN_ID='prep_detail'"
                + " AND BUTTON_ID='notice_confirm' AND UI_VALID=1 AND ACTOR_EMP_NO=?", bid, MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_CHECK' AND OUTCOME='OK'"
                + " AND TASK_CD='CK_NOTICE_CHECK' AND SCREEN_ID='prep_detail' AND BUTTON_ID='notice_confirm' AND UI_VALID=1", bid));
    }

    @Test
    public void D15d_다음_확인_이름을_다른_칸에_붙이면_저장은_되고_감사는_UNKNOWN이다() throws Exception {
        String bid = opened(INST);
        setState(bid, "WRITABLE");   // D22 와 같은 바탕
        MvcResult r = checkAs(MEMBER2, bid, COL, mark("DONE", 0), "prep_detail", "notice_confirm");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD=? AND SCREEN_ID='UNKNOWN'"
                + " AND BUTTON_ID='UNKNOWN' AND UI_VALID=0", bid, COL));
    }

    @Test
    public void D15e_상세_안_칸_직접_체크는_prep_detail_dash_check로_체크와_감사에_남는다() throws Exception {
        String bid = opened(INST);
        setState(bid, "WRITABLE");   // D15d 와 같은 바탕
        MvcResult r = checkAs(MEMBER2, bid, COL, mark("DONE", 0), "prep_detail", "dash_check");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD=? AND SCREEN_ID='prep_detail'"
                + " AND BUTTON_ID='dash_check' AND UI_VALID=1 AND ACTOR_EMP_NO=?", bid, COL, MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_CHECK' AND OUTCOME='OK'"
                + " AND TASK_CD=? AND SCREEN_ID='prep_detail' AND BUTTON_ID='dash_check' AND UI_VALID=1", bid, "CK_" + COL));
    }

    @Test
    public void D16_표시와_개정_번호가_틀리면_400이고_저장되지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals("BAD_MARK", json(check(MEMBER2, bid, COL, "{\"mark_cd\":\"FOO\",\"base_rev\":0}")).path("detail").path("code").asText());
        assertEquals("BAD_MARK", json(check(MEMBER2, bid, COL, "{\"base_rev\":0}")).path("detail").path("code").asText());
        assertEquals("BAD_MARK", json(check(MEMBER2, bid, COL, null)).path("detail").path("code").asText());
        assertEquals("BAD_VALUE", json(check(MEMBER2, bid, COL, "{\"mark_cd\":\"DONE\"}")).path("detail").path("code").asText());
        assertEquals("BAD_VALUE", json(check(MEMBER2, bid, COL, "{\"mark_cd\":\"DONE\",\"base_rev\":-1}")).path("detail").path("code").asText());
        assertEquals(0, checkRows(bid));
    }

    @Test
    public void D17_본문의_날짜는_무시하고_서버가_오늘로_정한다() throws Exception {
        String bid = opened(INST);
        MvcResult r = check(MEMBER2, bid, COL, "{\"mark_cd\":\"DONE\",\"base_rev\":0,\"done_date\":\"2020-01-01\"}");
        assertEquals(200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND MARK_DATE=?", bid, Times.todayKst()));
    }

    @Test
    public void D18_뒤쪽_열_ATM도_체크할_수_있다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, "ATM", mark("IN_PROGRESS", 0)).getResponse().getStatus());
    }

    @Test
    public void D19_시작_전으로_되돌리면_날짜가_빠지고_이전_값이_남는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, COL, mark("DONE", 0)).getResponse().getStatus());
        MvcResult r = check(MEMBER2, bid, COL, mark("NONE", 1));
        assertEquals(200, r.getResponse().getStatus());
        assertEquals("NONE", json(r).path("cell").path("mark_cd").asText());
        assertTrue(json(r).path("cell").path("marked_on").isNull());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND REV_NO=2 AND PREV_MARK_CD='DONE'", bid));
    }

    @Test
    public void D20_중단된_건은_담당이어도_체크할_수_없다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());
        int s = check(MEMBER2, bid, COL, mark("DONE", 0)).getResponse().getStatus();
        assertTrue("403(담당 해제) 또는 409(상태 바뀜): " + s, s == 403 || s == 409);
        assertEquals(0, checkRows(bid));
    }

    @Test
    public void D22_작성_가능_건에서_담당이_체크하면_체크_표와_감사에_화면_버튼_상태가_남는다() throws Exception {
        String bid = opened(INST);
        setState(bid, "WRITABLE");
        MvcResult r = check(MEMBER2, bid, COL, mark("DONE", 0));
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD=? AND SCREEN_ID='prep_dashboard'"
                + " AND BUTTON_ID='dash_check' AND UI_VALID=1 AND ACTOR_EMP_NO=?", bid, COL, MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_CHECK' AND OUTCOME='OK'"
                + " AND STATE_CD='WRITABLE' AND TASK_CD='CK_FIN_COMMITTEE' AND ACTOR_EMP_NO=? AND SCREEN_ID='prep_dashboard'"
                + " AND BUTTON_ID='dash_check' AND UI_VALID=1", bid, MEMBER2));
    }

    @Test
    public void D23_작성_중_건도_체크되고_감사_상태는_WRITING이다() throws Exception {
        String bid = opened(INST);
        setState(bid, "WRITING");
        assertEquals(200, check(MEMBER2, bid, COL, mark("DONE", 0)).getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_CHECK' AND OUTCOME='OK'"
                + " AND STATE_CD='WRITING' AND ACTOR_EMP_NO=?", bid, MEMBER2));
        assertTrue(row(json(list(MEMBER2, null, "refresh")), bid).path("can_check").asBoolean());
    }

    @Test
    public void D24_확정_또는_개설_대기_상태는_활성_담당이_남아도_읽기_전용이다_합성_상태() throws Exception {
        // 합성 시험: 실제 흐름에서는 이 두 상태에 활성 담당이 없다(D31). 담당이 남은 합성 건에서도 상태 규칙이 막는지 고정한다(팀 결정 A).
        String bid = opened(INST);
        for (String st : new String[] {"CONFIRMED", "OPEN_PENDING"}) {
            setState(bid, st);
            assertFalse(st, row(json(list(MEMBER2, null, "refresh")), bid).path("can_check").asBoolean());
            assertEquals(st, "PRE_OPEN", row(json(list(MEMBER2, null, "refresh")), bid).path("check_block").asText());
            MvcResult r = check(MEMBER2, bid, COL, mark("DONE", 0));
            assertEquals(st, 409, r.getResponse().getStatus());
            assertEquals(st, "STATE_CHANGED", json(r).path("detail").path("code").asText());
        }
        assertEquals(0, checkRows(bid));
        assertEquals(2, actCount(bid, "DASH_CHECK", "BLOCKED"));
        assertEquals(0, actCount(bid, "DASH_CHECK", "OK"));
    }

    @Test
    public void D25_화면_버튼_머리글이_없으면_200이고_UNKNOWN_UI_VALID_0이_체크_표와_감사_모두에_남는다() throws Exception {
        String bid = opened(INST);
        MvcResult r = mockMvc.perform(put("/bidcases/" + bid + "/prep/board-checks/" + COL).contentType(MediaType.APPLICATION_JSON)
                .content(mark("DONE", 0)).header("X-Emp-No", MEMBER2)).andReturn();   // X-Screen-Id·X-Button-Id 없음
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND SCREEN_ID='UNKNOWN' AND BUTTON_ID='UNKNOWN' AND UI_VALID=0", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_CHECK' AND OUTCOME='OK'"
                + " AND SCREEN_ID='UNKNOWN' AND BUTTON_ID='UNKNOWN' AND UI_VALID=0", bid));
    }

    @Test
    public void D26_실패_경로는_INVALID_HIDDEN_BLOCKED_감사가_열_코드와_함께_한_줄씩_남고_형식_밖_열은_TASK_CD가_NULL이다() throws Exception {
        String bid = opened(INST);
        assertEquals(400, check(MEMBER2, bid, COL, "{\"mark_cd\":\"FOO\",\"base_rev\":0}").getResponse().getStatus());
        assertEquals(1, actByCol(bid, "DASH_CHECK", "INVALID", "CK_FIN_COMMITTEE"));
        assertEquals(404, check(MEMBER2, bid, "XYZ", mark("DONE", 0)).getResponse().getStatus());   // 형식은 맞고 없는 열
        assertEquals(1, actByCol(bid, "DASH_CHECK", "HIDDEN", "CK_XYZ"));
        assertEquals(404, check(MEMBER2, bid, "fin", mark("DONE", 0)).getResponse().getStatus());   // 형식 밖 → NULL
        assertEquals(1, actByCol(bid, "DASH_CHECK", "HIDDEN", null));
        assertEquals(409, check(MEMBER2, bid, "PROPOSAL", mark("DONE", 0)).getResponse().getStatus());
        assertEquals(1, actByCol(bid, "DASH_CHECK", "BLOCKED", "CK_PROPOSAL"));
        assertEquals(0, checkRows(bid));
    }

    private int rowsOf(JsonNode body, String inst) {
        int n = 0;
        for (JsonNode r : body.path("rows")) {
            if (inst.equals(r.path("institution_id").asText())) { n++; }
        }
        return n;
    }

    @Test
    public void D27_include_ended_목록은_활성_1줄과_끝난_건_각_1줄이고_끄면_기관당_활성_1줄이다() throws Exception {
        String old = opened(INST);   // nowon: 중단된 건 + 다시 확정한 활성 건
        assertEquals(200, postJson("/bidcases/" + old + "/prep/cancel", LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());
        String active = confirm(MEMBER2, INST);   // PrepApiTest 관례 — 중단 뒤 확정은 새 건. 확정자 MEMBER2 는 old 의 옛 담당이기도 해 세 건이 모두 MEMBER2 의 내 작업이다(사용자 11-27)
        String ended1 = confirm(MEMBER2, "dobong");   // dobong: 끝난 건만(확정 취소 뒤 재확정은 같은 건을 되살리므로 끝난 건은 1건)
        assertEquals(200, postJson("/bidcases/" + ended1 + "/prep/unconfirm", LEAD, "{\"reason\":\"가상 취소\"}").getResponse().getStatus());
        JsonNode on = json(list(MEMBER2, "include_ended=true", "refresh"));
        assertEquals(2, rowsOf(on, INST));
        assertEquals(1, rowsOf(on, "dobong"));
        assertFalse(row(on, active).path("ended").asBoolean());
        assertTrue("같은 기관의 옛 중단 건도 줄로 나온다(P3-6)", row(on, old).path("ended").asBoolean());
        assertTrue(row(on, ended1).path("ended").asBoolean());
        JsonNode off = json(list(MEMBER2, null, "refresh"));
        assertEquals(1, rowsOf(off, INST));
        assertEquals(0, rowsOf(off, "dobong"));
        assertNull(row(off, old));
        assertNotNull(row(off, active));
    }

    /** 그 기관의 목표 건 연결을 시험용으로 지정한다(null = 연결 없음) — 시험 트랜잭션 안이라 롤백된다. */
    private void linkGoals(String inst, String bid) {
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID = ? WHERE INSTITUTION_ID = ? AND KIND_CD = 'GOAL'", bid, inst);
    }

    @Test
    public void T23_탈락한_건이_목표_건과_연결이_없고_같은_기관에_새_진행_중_건이_있으면_탈락을_되돌리는_저장은_409_REOPEN_BLOCKED이고_저장되지_않는다() throws Exception {
        String x = opened(INST);
        linkGoals(INST, null);   // 옛 건 X — 연결이 새 건으로 넘어간 상태를 만든다
        assertEquals(200, check(MEMBER2, x, "RESULT", mark("LOST", 0)).getResponse().getStatus());
        String y = confirm(MEMBER2, INST);   // 탈락(끝남) 건은 기관 진행 중 검사에서 빠진다 — 재공고 확정
        assertTrue(!x.equals(y));
        MvcResult r = check(MEMBER2, x, "RESULT", mark("NONE", 1));
        assertEquals(r.getResponse().getContentAsString(), 409, r.getResponse().getStatus());
        assertEquals("REOPEN_BLOCKED", json(r).path("detail").path("code").asText());
        assertEquals("표가 늘지 않는다", 1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='RESULT'", x));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='RESULT' AND MARK_CD='LOST'", x));
    }

    @Test
    public void T23b_탈락한_건이_목표_건에_이어진_채여도_연결_없는_같은_대상의_새_진행_중_건이_있으면_되돌리는_저장은_409다() throws Exception {
        String x = opened(INST);
        linkGoals(INST, x);
        assertEquals(200, check(MEMBER2, x, "RESULT", mark("LOST", 0)).getResponse().getStatus());
        confirm(MEMBER2, INST);   // 새 건 Y — 목표 건은 X 에 이어진 채라 자동 연결되지 않는다(스위치 꺼짐 기본 경로)
        MvcResult r = check(MEMBER2, x, "RESULT", mark("NONE", 1));
        assertEquals(r.getResponse().getContentAsString(), 409, r.getResponse().getStatus());
        assertEquals("REOPEN_BLOCKED", json(r).path("detail").path("code").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='RESULT'", x));
    }

    @Test
    public void T23d_탈락한_건에서_선정으로_정정하는_저장도_409고_같은_값_저장은_200_SAME이다() throws Exception {
        String x = opened(INST);
        linkGoals(INST, null);
        assertEquals(200, check(MEMBER2, x, "RESULT", mark("LOST", 0)).getResponse().getStatus());
        confirm(MEMBER2, INST);
        MvcResult won = check(MEMBER2, x, "RESULT", mark("WON", 1));
        assertEquals(409, won.getResponse().getStatus());
        assertEquals("REOPEN_BLOCKED", json(won).path("detail").path("code").asText());
        MvcResult same = check(MEMBER2, x, "RESULT", mark("LOST", 1));
        assertEquals(200, same.getResponse().getStatus());
        assertEquals(1, actCount(x, "DASH_CHECK_SAME", "OK"));
    }

    @Test
    public void T23e_협약식_완료를_되돌리면_409고_협약서만_바꿔_끝남이_유지되면_200이다() throws Exception {
        String x = opened(INST);
        linkGoals(INST, null);
        assertEquals(200, check(MEMBER2, x, "CEREMONY", mark("DONE", 0)).getResponse().getStatus());
        assertEquals(200, check(MEMBER2, x, "AGREE_LEGAL", mark("DONE", 0)).getResponse().getStatus());
        confirm(MEMBER2, INST);
        assertEquals("협약식 DONE 이 남아 끝남이 유지된다", 200, check(MEMBER2, x, "AGREE_LEGAL", mark("NONE", 1)).getResponse().getStatus());
        MvcResult r = check(MEMBER2, x, "CEREMONY", mark("NONE", 1));
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("REOPEN_BLOCKED", json(r).path("detail").path("code").asText());
    }

    @Test
    public void T23f_같은_대상이어도_순위가_다른_진행_중_건이면_다른_목표라서_되돌릴_수_있다() throws Exception {
        String x = opened(INST);
        linkGoals(INST, null);
        assertEquals(200, check(MEMBER2, x, "RESULT", mark("LOST", 0)).getResponse().getStatus());
        String y = confirm(MEMBER2, INST);
        jdbc.update("UPDATE BID_CASES SET BID_RANK_CD = 'FIRST' WHERE BID_CASE_ID = ?", x);   // 1금고 건 X, 2금고 건 Y(1·2금고는 분리 공고)
        jdbc.update("UPDATE BID_CASES SET BID_RANK_CD = 'SECOND' WHERE BID_CASE_ID = ?", y);
        linkGoals(INST, null);
        MvcResult r = check(MEMBER2, x, "RESULT", mark("NONE", 1));
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
    }

    @Test
    public void T23g_탈락한_건과_재공고_건이_함께_있으면_기본_목록에_두_줄로_나온다() throws Exception {
        String x = opened(INST);
        linkGoals(INST, null);
        assertEquals(200, check(MEMBER2, x, "RESULT", mark("LOST", 0)).getResponse().getStatus());
        String y = confirm(MEMBER2, INST);
        JsonNode body = json(list(MEMBER2, null, "refresh"));
        assertEquals(2, rowsOf(body, INST));
        assertEquals("DROPPED", row(body, x).path("case_status").asText());
        assertEquals("ACTIVE", row(body, y).path("case_status").asText());
    }

    @Test
    public void T23c_탈락한_건이_연결이_없어도_같은_기관에_다른_진행_중_건이_없으면_되돌릴_수_있다() throws Exception {
        String x = opened(INST);
        linkGoals(INST, null);
        assertEquals(200, check(MEMBER2, x, "RESULT", mark("LOST", 0)).getResponse().getStatus());
        assertEquals(200, check(MEMBER2, x, "RESULT", mark("WON", 1)).getResponse().getStatus());
    }

    @Test
    public void D28_담당_배정이_남은_채_역할이_영업_밖으로_바뀐_사용자는_체크가_403이고_거부_감사가_남는다() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE USERS SET ROLE='디자이너' WHERE EMP_NO=?", MEMBER2);
        flushCache();
        assertEquals(403, check(MEMBER2, bid, COL, mark("DONE", 0)).getResponse().getStatus());
        assertEquals(0, checkRows(bid));
        assertEquals(1, actByCol(bid, "DASH_CHECK", "DENIED", "CK_FIN_COMMITTEE"));
        assertEquals(0, actCount(bid, "DASH_CHECK", "OK"));
    }

    @Test
    public void D29_사전준비가_시작된_건이_표에_실리면_목록_감사에_건마다_한_줄이_같은_시각_화면_버튼으로_남는다() throws Exception {
        String done = opened(INST);
        setState(done, "WRITABLE");
        String other = opened("dobong");   // IN_PROGRESS — 11-25 패치 B 로 건 줄이 남는다(이전에는 없었다)
        assertEquals(200, list(MEMBER2, null, "open").getResponse().getStatus());   // 담당자라 두 건 모두 내 작업(사용자 11-27)
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_LIST_ROW' AND OUTCOME='OK'"
                + " AND STATE_CD='WRITABLE' AND TASK_CD IS NULL AND ACTOR_EMP_NO=? AND SCREEN_ID='prep_dashboard' AND BUTTON_ID='open'"
                + " AND UI_VALID=1", done, MEMBER2));
        assertEquals("IN_PROGRESS 도 건 줄이 남는다(패치 B)", 1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_LIST_ROW'"
                + " AND OUTCOME='OK' AND STATE_CD='IN_PROGRESS' AND ACTOR_EMP_NO=?", other, MEMBER2));
        assertEquals("요약 줄은 그대로 한 줄", 1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST' AND BID_CASE_ID='NONE' AND ACTOR_EMP_NO=?", MEMBER2));
        assertEquals("건 줄은 요약 줄과 같은 LOGGED_AT", 1, count("SELECT COUNT(*) FROM BID_PREP_ACT a WHERE a.ACTION_CD='DASH_LIST_ROW' AND a.BID_CASE_ID=?"
                + " AND a.LOGGED_AT = (SELECT b.LOGGED_AT FROM BID_PREP_ACT b WHERE b.ACTION_CD='DASH_LIST' AND b.BID_CASE_ID='NONE' AND b.ACTOR_EMP_NO=?)", done, MEMBER2));
        setState(other, "WRITING");
        assertEquals(200, list(LEAD, "include_ended=true", "refresh").getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_LIST_ROW' AND OUTCOME='OK'"
                + " AND STATE_CD='WRITING' AND ACTOR_EMP_NO=? AND BUTTON_ID='refresh'", other, LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_LIST_ROW' AND ACTOR_EMP_NO=?", done, LEAD));
        assertEquals(403, list(DESIGNER, null, "open").getResponse().getStatus());   // 거부면 건 줄 없음
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST_ROW' AND ACTOR_EMP_NO=?", DESIGNER));
    }

    @Test
    public void D30_상세를_못_여는_끝난_건은_확정자_담당자_체크자_이름을_모두_가리고_칸_값은_그대로다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, COL, mark("DONE", 0)).getResponse().getStatus());
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());
        // 확정자만으로는 내 작업에 없다(사용자 11-27).
        assertNull("확정자만으로는 내 작업에 없다(사용자 11-27)", row(json(list(MEMBER, "include_ended=true", "refresh")), bid));
        // 184 이력 열람: 같은 팀 영업(확정자·비담당)은 끝난 건의 상세를 읽기 전용으로 열므로 이름이 보인다(설계 5절의 예상 변화).
        JsonNode sameTeam = row(json(list(MEMBER, "include_ended=true&scope=team", "refresh")), bid);
        assertTrue(sameTeam.path("ended").asBoolean());
        assertTrue(sameTeam.path("can_view").asBoolean());
        assertFalse(sameTeam.path("confirmed_by_name").isNull());
        assertFalse(sameTeam.path("cells").path(COL).path("by_name").isNull());
        // 상세를 못 여는 사람 = 다른 팀 팀장(부서 작업 범위로 줄은 보이나 열 수 없다) — 이름 가림 의도는 이 사람으로 지킨다.
        JsonNode hidden = row(json(list(LEAD2, "include_ended=true&scope=dept", "refresh")), bid);
        assertTrue(hidden.path("ended").asBoolean());
        assertFalse(hidden.path("can_view").asBoolean());
        assertTrue(hidden.path("confirmed_by_name").isNull());
        assertEquals(0, hidden.path("assignee_names").size());
        assertTrue(hidden.path("cells").path(COL).path("by_name").isNull());
        assertEquals("DONE", hidden.path("cells").path(COL).path("mark_cd").asText());
        assertEquals(1, hidden.path("cells").path(COL).path("rev_no").asInt());
        for (String emp : new String[]{MEMBER2, LEAD}) {   // 옛 담당·영업팀장은 상세를 열므로 이름이 보인다
            JsonNode shown = row(json(list(emp, "include_ended=true", "refresh")), bid);
            assertTrue(emp, shown.path("can_view").asBoolean());
            assertFalse(emp, shown.path("confirmed_by_name").isNull());
            assertFalse(emp, shown.path("cells").path(COL).path("by_name").isNull());
        }
    }

    @Test
    public void D31_실제_흐름에서_확정만_한_건은_활성_담당이_없어_확정자도_체크가_403이다() throws Exception {
        String bid = confirm(MEMBER, INST);
        assertFalse(row(json(list(MEMBER, null, "open")), bid).path("can_check").asBoolean());
        assertEquals(403, check(MEMBER, bid, COL, mark("DONE", 0)).getResponse().getStatus());
        assertEquals(0, checkRows(bid));
        assertEquals(1, actByCol(bid, "DASH_CHECK", "DENIED", "CK_FIN_COMMITTEE"));
    }

    @Test
    public void D32_취소_중단_상태는_담당_배정이_남아_있어도_409_STATE_CHANGED이고_can_check가_거짓이다() throws Exception {
        String bid = opened(INST);
        setState(bid, "CANCELLED");   // 합성: 배정은 활성으로 남는다(실제 중단은 배정을 해제한다 — D20)
        assertFalse(row(json(list(MEMBER2, "include_ended=true", "refresh")), bid).path("can_check").asBoolean());
        MvcResult r = check(MEMBER2, bid, COL, mark("DONE", 0));
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("STATE_CHANGED", json(r).path("detail").path("code").asText());
        assertEquals(0, checkRows(bid));
        assertEquals(1, actByCol(bid, "DASH_CHECK", "BLOCKED", "CK_FIN_COMMITTEE"));
    }

    @Test
    public void 공고가_없으면_제출_칸의_마감은_수기_공고_마감일이다() throws Exception {
        String bid = opened(INST);
        jdbc.update("INSERT INTO BID_PREP_PLAN (BID_CASE_ID, STEP_CD, REV_NO, KIND_CD, PLAN_DATE, ACTOR_EMP_NO, ACTOR_NAME, SCREEN_ID, BUTTON_ID, SAVED_AT)"
                + " VALUES (?, 'FINAL_SUBMIT_DUE', 1, 'TARGET', ?, ?, 'x', 'prep_detail', 'x', ?)", bid, ymd(9), MEMBER2, Times.nowIso());
        JsonNode r = row(json(list(MEMBER2, "scope=mine", "open")), bid);
        assertEquals(ymd(9), r.path("proposal_prep").path("submit").path("due_notice").asText());
    }

    /** 시나리오 ⑮용 단계 개정 한 줄(가상 값). */
    private void stageRev(String bid, String step, int rev, String hold) throws Exception {
        jdbc.update("INSERT INTO BID_PREP_STAGE (BID_CASE_ID, STEP_CD, REV_NO, CHANGE_CD, HOLD_CD, DONE_YN, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, ?, 'HOLD', ?, 0, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, step, rev, hold, MEMBER2, Times.nowIso());
        flushCache();
    }

    @Test
    public void 위원회_칸은_단계_개정이_있으면_상세의_대상_여부가_정본이고_저장_값은_그대로다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, COL, mark("NA", 0)).getResponse().getStatus());
        assertEquals(200, check(MEMBER2, bid, "BIZ_COMMITTEE", mark("DONE", 0)).getResponse().getStatus());
        stageRev(bid, COL, 1, "TARGET");
        stageRev(bid, "BIZ_COMMITTEE", 1, "NON_TARGET");
        JsonNode r = row(json(list(MEMBER2, "scope=mine", "open")), bid);
        // 12-12: 손 표시 NA 이지만 상세가 '개최 대상'이고 아직 끝나지 않았으면(OPEN) 표는 진행(예전엔 시작 전 NONE)
        assertEquals("IN_PROGRESS", r.path("cells").path(COL).path("mark_cd").asText());
        assertEquals(1, r.path("cells").path(COL).path("rev_no").asInt());
        assertFalse("NA".equals(r.path("proposal_prep").path("due_cells").path(COL).path("state").asText()));
        assertEquals("NA", r.path("cells").path("BIZ_COMMITTEE").path("mark_cd").asText());
        assertEquals("NA", r.path("proposal_prep").path("due_cells").path("BIZ_COMMITTEE").path("state").asText());
        assertEquals("NA", jdbc.queryForObject("SELECT MARK_CD FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD=?", String.class, bid, COL));
        assertEquals("DONE", jdbc.queryForObject("SELECT MARK_CD FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='BIZ_COMMITTEE'", String.class, bid));
    }

    /** 외부 확인 한 줄(가상 값) — CHECK_KEY 32자, 같은 배치 안 CHECK_ID 유일. */
    private void extCheck(int n, String inst, String checkedAt, String status, String deadline) {
        jdbc.update("INSERT INTO EXT_CHECK (CHECK_KEY, INSTITUTION_ID, BATCH_ID, CHECK_ID, CHECKED_AT, SOURCE_KIND, SOURCE_SLUG, STATUS_CD,"
                + " DEADLINE_AT, IMPORTED_AT) VALUES (?, ?, '2026-11-23_0700_test102', ?, ?, 'notice', 'eminwon', ?, ?, ?)",
                String.format("d102%028d", n), inst, "c-102-" + n, checkedAt, status, deadline, checkedAt);
    }

    @Test
    public void D33_입찰_예정일은_공고_마감일이_있으면_그_날짜와_notice_없으면_약정_만료일과_expiry이고_그_순서로_정렬된다() throws Exception {
        String withNotice = confirm(MEMBER, INST);
        String expiryOnly = confirm(MEMBER, "dobong");
        jdbc.update("UPDATE INSTITUTIONS SET CONTRACT_END=? WHERE INSTITUTION_ID=?", "2027-06-30", INST);
        jdbc.update("UPDATE INSTITUTIONS SET CONTRACT_END=? WHERE INSTITUTION_ID=?", "2027-01-31", "dobong");
        extCheck(1, INST, "2026-11-01T07:00:00+09:00", "found", "2026-12-31");        // 더 오래된 found — 밀린다
        extCheck(2, INST, "2026-11-10T07:00:00+09:00", "found", "2025-12-10");        // 최신 found+마감일 — 지난 날짜도 그대로
        extCheck(3, INST, "2026-11-15T07:00:00+09:00", "found", null);                // 마감일 없는 더 새 found — 제외
        extCheck(4, INST, "2026-11-20T07:00:00+09:00", "not_found", "2026-12-01");    // found 아님 — 제외
        extCheck(5, "dobong", "2026-11-20T07:00:00+09:00", "error", "2026-11-25");    // error — 제외
        JsonNode body = json(list(MEMBER, null, "open"));
        JsonNode n = row(body, withNotice);
        assertEquals("2025-12-10", n.path("bid_expected_date").asText());
        assertEquals("notice", n.path("bid_expected_basis").asText());
        JsonNode d = row(body, expiryOnly);
        assertEquals("2027-01-31", d.path("bid_expected_date").asText());
        assertEquals("expiry", d.path("bid_expected_basis").asText());
        int iN = -1, iD = -1, i = 0;
        for (JsonNode r : body.path("rows")) {
            if (withNotice.equals(r.path("bid_case_id").asText())) { iN = i; }
            if (expiryOnly.equals(r.path("bid_case_id").asText())) { iD = i; }
            i++;
        }
        assertTrue("공고 마감일(2025-12-10)이 약정 만료일(2027-01-31)보다 앞선다: " + iN + "," + iD, iN >= 0 && iD >= 0 && iN < iD);
    }

    // ── 현재 금고 약정(current_banks) ────────────────────────────────

    private String ymd(int plusDays) {
        return LocalDate.parse(Times.todayKst()).plusDays(plusDays).toString();
    }

    private void bankRev(String inst, int no, int rev, String action, String rank, String bankCd, String etcName, String termTo) {
        jdbc.update("INSERT INTO INST_BANK_CONTRACT (INSTITUTION_ID, CONTRACT_NO, REV_NO, ACTION_CD, ORIGIN_CD, RANK_CD, BANK_CD, BANK_NAME_ETC,"
                + " TERM_TO, SRC_KIND, CHECKED_DATE, EDITOR_EMP_NO, EDITOR_NAME, SCREEN_ID, BUTTON_ID, SAVED_AT)"
                + " VALUES (?, ?, ?, ?, 'MANUAL', ?, ?, ?, ?, 'STAFF', '2026-11-23', '3918264', '1대리', 'bank_contract', 'seed', '2026-11-23T00:00:00+09:00')",
                inst, no, rev, action, rank, bankCd, etcName, termTo);
    }

    private void clearBanks() {
        jdbc.update("DELETE FROM INST_BANK_CONTRACT WHERE INSTITUTION_ID IN (?, ?)", INST, "dobong");
    }

    private JsonNode banksOf(String emp, String bid) throws Exception {
        return row(json(list(emp, null, "refresh")), bid).path("current_banks");
    }

    @Test
    public void D34_같은_줄은_최신_개정만_현재_약정으로_나온다() throws Exception {
        clearBanks();
        String bid = confirm(MEMBER, INST);
        bankRev(INST, 1, 1, "SAVE", "FIRST", "B02", null, ymd(365));
        bankRev(INST, 1, 2, "SAVE", "SECOND", "B03", null, ymd(400));
        JsonNode b = banksOf(MEMBER, bid);
        assertEquals(1, b.size());
        assertEquals("신한은행", b.get(0).path("bank_name").asText());
        assertEquals("SECOND", b.get(0).path("rank_cd").asText());
        assertEquals(ymd(400), b.get(0).path("term_to").asText());
    }

    @Test
    public void D35_최신_개정이_CANCEL인_줄은_빠지고_아래_SAVE가_되살아나지_않는다() throws Exception {
        clearBanks();
        String bid = confirm(MEMBER, INST);
        bankRev(INST, 1, 1, "SAVE", "FIRST", "B02", null, ymd(365));
        bankRev(INST, 2, 1, "SAVE", "SECOND", "B04", null, ymd(365));
        bankRev(INST, 2, 2, "CANCEL", "SECOND", "B04", null, ymd(365));
        JsonNode b = banksOf(MEMBER, bid);
        assertEquals(1, b.size());
        assertEquals("KB국민은행", b.get(0).path("bank_name").asText());
    }

    @Test
    public void D36_코드표에_없는_은행코드는_직접_입력_이름으로_나온다() throws Exception {
        clearBanks();
        String bid = confirm(MEMBER, INST);
        bankRev(INST, 1, 1, "SAVE", "FIRST", "Z99", "가상저축", ymd(365));
        JsonNode b = banksOf(MEMBER, bid);
        assertEquals(1, b.size());
        assertEquals("가상저축", b.get(0).path("bank_name").asText());
    }

    @Test
    public void D37_어제_만료된_줄은_빠지고_오늘_만료와_내일_만료는_남는다() throws Exception {
        clearBanks();
        String bid = confirm(MEMBER, INST);
        bankRev(INST, 1, 1, "SAVE", "FIRST", "B02", null, ymd(-1));
        bankRev(INST, 2, 1, "SAVE", "SECOND", "B03", null, ymd(1));
        bankRev(INST, 3, 1, "SAVE", "FIRST", "B05", null, ymd(0));   // 경계: 오늘 만료는 아직 유효(qa P3-1)
        JsonNode b = banksOf(MEMBER, bid);
        assertEquals(2, b.size());
        assertEquals("신한은행", b.get(0).path("bank_name").asText());
        assertEquals("하나은행", b.get(1).path("bank_name").asText());
    }

    @Test
    public void D38_약정은_기관별로_나뉜다_줄_번호가_겹쳐도_섞이지_않는다() throws Exception {
        clearBanks();
        String nowon = confirm(MEMBER, INST);
        String dobong = confirm(MEMBER, "dobong");
        bankRev(INST, 1, 1, "SAVE", "FIRST", "B02", null, ymd(365));
        bankRev(INST, 2, 1, "SAVE", "SECOND", "B03", null, ymd(365));
        bankRev("dobong", 1, 1, "SAVE", "FIRST", "B05", null, ymd(365));
        JsonNode body = json(list(MEMBER, null, "refresh"));
        assertEquals(2, row(body, nowon).path("current_banks").size());
        JsonNode d = row(body, dobong).path("current_banks");
        assertEquals(1, d.size());
        assertEquals("하나은행", d.get(0).path("bank_name").asText());
    }

    @Test
    public void D39_현재_약정은_줄_번호_순으로_나온다() throws Exception {
        clearBanks();
        String bid = confirm(MEMBER, INST);
        // 은행 이름 순서와 다르게 둔다(qa P3-2). 단 MySQL InnoDB는 PK 순서로 읽어 ORDER BY 누락은 Oracle에서만 드러난다.
        bankRev(INST, 3, 1, "SAVE", "FIRST", "B03", null, ymd(365));
        bankRev(INST, 1, 1, "SAVE", "FIRST", "B05", "가상", ymd(365));   // 코드 이름이 직접 입력 이름보다 먼저(qa P3-3)
        bankRev(INST, 2, 1, "SAVE", "FIRST", "B02", null, ymd(365));
        JsonNode b = banksOf(MEMBER, bid);
        assertEquals(3, b.size());
        assertEquals("하나은행", b.get(0).path("bank_name").asText());
        assertEquals("KB국민은행", b.get(1).path("bank_name").asText());
        assertEquals("신한은행", b.get(2).path("bank_name").asText());
    }

    @Test
    public void D40_약정_끝이_연_또는_연월이면_그_해_그_달_말일까지_유효하고_지난해_지난달_깨진_값은_빠진다() throws Exception {
        clearBanks();
        String bid = confirm(MEMBER, INST);
        LocalDate today = LocalDate.parse(Times.todayKst());
        bankRev(INST, 1, 1, "SAVE", "FIRST", "B02", null, String.valueOf(today.getYear()));              // 올해 → 12-31 까지 유효
        bankRev(INST, 2, 1, "SAVE", "SECOND", "B03", null, today.toString().substring(0, 7));            // 이번 달 → 말일까지 유효
        bankRev(INST, 3, 1, "SAVE", "FIRST", "B05", null, String.valueOf(today.getYear() - 1));          // 지난해 → 제외
        bankRev(INST, 4, 1, "SAVE", "FIRST", "B04", null, "abc");                                         // 깨진 값 → 제외
        bankRev(INST, 5, 1, "SAVE", "FIRST", "B05", null, today.minusMonths(1).toString().substring(0, 7));   // 지난달 → 제외
        JsonNode b = banksOf(MEMBER, bid);
        assertEquals(2, b.size());
        assertEquals("KB국민은행", b.get(0).path("bank_name").asText());
        assertEquals("신한은행", b.get(1).path("bank_name").asText());
    }

    @Test
    public void D41_은행이_기타이면_직접_입력_이름이_나오고_이름이_없으면_코드표_이름_그것도_없으면_코드값이다() throws Exception {
        clearBanks();
        String bid = confirm(MEMBER, INST);
        bankRev(INST, 1, 1, "SAVE", "FIRST", "ETC", "가상조합", ymd(365));
        bankRev(INST, 2, 1, "SAVE", "SECOND", "ETC", null, ymd(365));
        bankRev(INST, 3, 1, "SAVE", "FIRST", "Z99", null, ymd(365));
        bankRev(INST, 4, 1, "SAVE", "SECOND", "ETC", "   ", ymd(365));   // 공백만 → 이름 없음으로 본다
        JsonNode b = banksOf(MEMBER, bid);
        assertEquals(4, b.size());
        assertEquals("기타(직접 입력)", b.get(3).path("bank_name").asText());
        assertEquals("가상조합", b.get(0).path("bank_name").asText());
        assertEquals("기타(직접 입력)", b.get(1).path("bank_name").asText());
        assertEquals("Z99", b.get(2).path("bank_name").asText());
    }

    @Test
    public void D42_check_block은_상태_먼저_담당_나중이고_can_check와_짝이다() throws Exception {
        String pre = confirm(MEMBER, "dobong");          // CONFIRMED — 승인 전
        String open = opened(INST);                       // IN_PROGRESS, 담당 MEMBER2
        JsonNode asMember2 = json(list(MEMBER2, "include_ended=true", "refresh"));
        assertNull("남이 확정만 한 건은 내 작업에 없다", row(asMember2, pre));   // PRE_OPEN 검사는 아래 MEMBER(확정자)가 맡는다
        assertTrue(row(asMember2, open).path("check_block").isNull());
        assertTrue(row(asMember2, open).path("can_check").asBoolean());
        JsonNode asMember = json(list(MEMBER, "include_ended=true&scope=team", "refresh"));   // 확정만 한 사람은 팀 작업에서 본다(사용자 11-27)
        assertEquals("NOT_MINE", row(asMember, open).path("check_block").asText());
        assertEquals("PRE_OPEN", row(json(list(MEMBER, "include_ended=true", "refresh")), pre).path("check_block").asText());   // 상태가 먼저 — 담당이 아니어도 PRE_OPEN. pre 는 mine(확정자)에 있다
        setState(open, "CANCELLED");                      // 합성: 배정은 활성으로 남는다
        assertEquals("ENDED", row(json(list(MEMBER2, "include_ended=true", "refresh")), open).path("check_block").asText());
        JsonNode endedAsMember = row(json(list(MEMBER, "include_ended=true&scope=team", "refresh")), open);   // 담당이 아닌 사람 눈에도 ENDED
        assertEquals("ENDED", endedAsMember.path("check_block").asText());
        assertFalse(endedAsMember.path("is_mine").asBoolean());
        assertFalse(endedAsMember.path("can_check").asBoolean());
        for (JsonNode r : json(list(MEMBER2, "include_ended=true", "refresh")).path("rows")) {
            assertEquals(r.path("check_block").isNull(), r.path("can_check").asBoolean());
        }
    }

    @Test
    public void D43_담당이_아닌_사용자가_승인_전_줄이나_남의_줄을_PUT하면_403이다() throws Exception {
        String pre = confirm(MEMBER, "dobong");
        assertEquals(403, check(MEMBER2, pre, COL, mark("DONE", 0)).getResponse().getStatus());
        String open = opened(INST);
        assertEquals(403, check(MEMBER, open, COL, mark("DONE", 0)).getResponse().getStatus());
        assertEquals(0, checkRows(pre));
        assertEquals(0, checkRows(open));
    }

    // ── 조회 범위(scope=mine|team|dept, 사용자 11-24) ─────────────────

    private JsonNode body(String emp, String query) throws Exception {
        MvcResult r = list(emp, query, "refresh");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        return json(r);
    }

    private int summaryTag(String action, String emp, String tag) {
        return tag == null
                ? count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND BID_CASE_ID='NONE' AND ACTOR_EMP_NO=? AND TASK_CD IS NULL", action, emp)
                : count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND BID_CASE_ID='NONE' AND ACTOR_EMP_NO=? AND TASK_CD=?", action, emp, tag);
    }

    @Test
    public void D44_scope가_없으면_역할_기본값_팀원_mine_팀장_team_부장_dept다() throws Exception {
        opened(INST);
        String[][] cases = {{MEMBER2, "mine"}, {LEAD, "team"}, {HEAD, "dept"}};
        for (String[] c : cases) {
            JsonNode b = body(c[0], null);
            assertEquals(c[0], c[1], b.path("scope").asText());
            assertEquals(c[0], c[1], b.path("scope_default").asText());
            assertTrue(c[0], b.path("team_resolved").asBoolean());
        }
    }

    @Test
    public void D45_scope가_형식_밖이면_400_BAD_SCOPE이고_입력값을_싣지_않으며_감사는_TASK_CD_없이_INVALID다() throws Exception {
        opened(INST);
        for (String q : new String[]{"scope=all", "scope=MINE", "scope="}) {
            MvcResult r = list(MEMBER, q, "refresh");
            assertEquals(q, 400, r.getResponse().getStatus());
            JsonNode d = json(r).path("detail");
            assertEquals(q, "BAD_SCOPE", d.path("code").asText());
            assertFalse(q, d.path("message").asText().contains("MINE") || d.path("message").asText().contains("all"));
        }
        assertEquals(3, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST' AND OUTCOME='INVALID' AND BID_CASE_ID='NONE'"
                + " AND ACTOR_EMP_NO=? AND TASK_CD IS NULL", MEMBER));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST_ROW' AND ACTOR_EMP_NO=?", MEMBER));
    }

    @Test
    public void D46_mine은_활성_담당과_시작_전_건의_확정자이고_남이_담당인_건은_빠진다() throws Exception {
        String pre = confirm(MEMBER, "dobong");
        String open = opened(INST);
        JsonNode m2 = body(MEMBER2, null);
        assertNotNull(row(m2, open));
        assertNull(row(m2, pre));
        JsonNode m1 = body(MEMBER, null);
        assertNull("남이 담당인 건은 확정자의 내 작업이 아니다(사용자 11-27)", row(m1, open));
        assertNotNull("팀 작업에서는 보인다", row(body(MEMBER, "scope=team"), open));
        assertNotNull(row(m1, pre));
        JsonNode lead = body(LEAD, "scope=mine");
        assertNull(row(lead, open));
        assertNull(row(lead, pre));
    }

    @Test
    public void D47_담당_미정_건은_확정자_팀의_팀_작업과_부서_작업_확정자_내_작업에_싣고_다른_팀의_팀_작업에는_싣지_않는다() throws Exception {
        String pre = confirm(MEMBER, "dobong");   // CONFIRMED
        String pend = confirm(MEMBER, INST);
        MvcResult r = postJson("/bidcases/" + pend + "/prep/open-requests", MEMBER, "{\"emp_nos\":[\"" + MEMBER2 + "\"]}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());   // OPEN_PENDING, 승인 안 함
        for (JsonNode v : new JsonNode[]{body(MEMBER, "scope=team"), body(LEAD, null), body(MEMBER2, "scope=team")}) {   // 확정자 팀의 팀 작업에는 있다(사용자 11-27 "팀원이 했다면 팀작업에")
            assertNotNull(row(v, pre));
            assertNotNull(row(v, pend));
        }
        JsonNode otherTeam = body(LEAD2, null);   // 다른 팀(LEAD2 혼자)의 팀 작업에는 없다 — 부서 작업에서만 본다
        assertEquals("team", otherTeam.path("scope").asText());
        assertTrue(otherTeam.path("team_resolved").asBoolean());
        assertNull(row(otherTeam, pre));
        assertNull(row(otherTeam, pend));
        for (JsonNode v : new JsonNode[]{body(HEAD, null), body(HEAD, "scope=dept"), body(HEAD, "scope=team"),
                body(MEMBER2, "scope=dept"), body(LEAD2, "scope=dept")}) {   // 부서 작업(부장 기본·부장 team 포함)에는 있다
            assertNotNull(row(v, pre));
            assertNotNull(row(v, pend));
        }
        JsonNode d = body(MEMBER2, "scope=dept");
        JsonNode dp = row(d, pre);
        assertFalse(dp.path("is_mine").asBoolean());
        assertFalse(dp.path("can_check").asBoolean());
        assertEquals("PRE_OPEN", dp.path("check_block").asText());
        assertEquals(0, dp.path("assignee_names").size());                 // 화면 '담당 미정'
        assertTrue(dp.path("can_view").asBoolean());                         // 확정됨은 영업부서 전원이 연다(11-11)
        assertFalse(row(d, pend).path("can_view").asBoolean());              // 개설 대기는 신청자·그 팀 팀장·부장만 — 눌리지 않는 글자
        assertTrue("못 여는 개설 대기 줄은 확정자 이름을 가린다(security F1 11-29)", row(d, pend).path("confirmed_by_name").isNull());
        assertFalse("열 수 있는 부장에게는 확정자 이름이 실린다", row(body(HEAD, "scope=dept"), pend).path("confirmed_by_name").isNull());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST_ROW' AND BID_CASE_ID IN (?, ?)", pre, pend));   // 시작 전 건은 건 줄 감사 대상 아님
        JsonNode mine = body(MEMBER, null);
        assertNotNull(row(mine, pre));
        assertNotNull(row(mine, pend));
    }

    @Test
    public void D48_팀은_결재선_기준이고_다른_팀장은_못_보며_수동_지정이_풀리면_나_혼자로_좁힌다() throws Exception {
        String open = opened(INST);   // 담당 MEMBER2
        assertNotNull(row(body(LEAD, null), open));
        assertNotNull(row(body(MEMBER, "scope=team"), open));
        JsonNode other = body(LEAD2, null);
        assertEquals("team", other.path("scope").asText());
        assertTrue(other.path("team_resolved").asBoolean());
        assertNull(row(other, open));
        assertNotNull(row(body(LEAD2, "scope=dept"), open));
        jdbc.update("UPDATE USERS SET APPROVER_MANUAL=0 WHERE EMP_NO=?", MEMBER);
        flushCache();
        JsonNode narrowed = body(MEMBER, "scope=team");
        assertFalse(narrowed.path("team_resolved").asBoolean());
        assertNull(row(narrowed, open));
    }

    // D52~D55: 테스트 트랜잭션이 끝나면 USERS·배정 변경은 롤백된다(D48 과 같은 방식) — 별도 원복 불필요.

    @Test
    public void D52_부장의_team은_dept와_같은_행이고_team_resolved는_true다() throws Exception {
        opened(INST);
        confirm(MEMBER, "dobong");
        JsonNode team = body(HEAD, "scope=team");
        JsonNode dept = body(HEAD, "scope=dept");
        assertEquals("team", team.path("scope").asText());
        assertTrue(team.path("team_resolved").asBoolean());
        assertEquals(dept.path("rows").size(), team.path("rows").size());
        for (JsonNode r : dept.path("rows")) {
            assertNotNull(row(team, r.path("bid_case_id").asText()));
        }
    }

    @Test
    public void D53_결재선에_영업팀장이_없는_팀원은_team이_나_혼자로_좁혀진다() throws Exception {
        String open = opened(INST);   // 담당 MEMBER2
        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO=? WHERE EMP_NO=?", HEAD, MEMBER);   // 수동 지정, 결재자 = 부장 직결
        flushCache();
        JsonNode b = body(MEMBER, "scope=team");
        assertFalse(b.path("team_resolved").asBoolean());
        assertNull(row(b, open));
    }

    @Test
    public void D53b_팀_판정이_실패해도_담당_미정_건은_본인이_확정한_것만_팀_작업에_있다() throws Exception {
        String preOther = confirm(MEMBER2, "dobong");   // 다른 사람이 확정한 담당 미정 건
        String preMine = confirm(MEMBER, INST);          // 본인이 확정한 담당 미정 건
        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO=? WHERE EMP_NO=?", HEAD, MEMBER);   // D53 과 같은 방식 — 팀 판정 실패
        flushCache();
        JsonNode b = body(MEMBER, "scope=team");
        assertFalse(b.path("team_resolved").asBoolean());
        assertNull(row(b, preOther));
        assertNotNull(row(b, preMine));
    }

    @Test
    public void D54_결재선의_첫_팀장이_비활성이면_그_팀원의_team은_나_혼자로_좁혀진다() throws Exception {
        String open = opened(INST);
        jdbc.update("UPDATE USERS SET STATUS='LOCKED' WHERE EMP_NO=?", LEAD);
        flushCache();
        JsonNode b = body(MEMBER, "scope=team");
        assertFalse(b.path("team_resolved").asBoolean());
        assertNull(row(b, open));
    }

    @Test
    public void D55_팀장_본인만_담당인_건도_같은_팀_팀원의_team에는_보인다() throws Exception {
        String open = opened(INST);
        jdbc.update("UPDATE BID_ASSIGNMENT SET EMP_NO=? WHERE BID_CASE_ID=? AND EMP_NO=?", LEAD, open, MEMBER2);
        JsonNode b = body(MEMBER, "scope=team");
        assertTrue(b.path("team_resolved").asBoolean());
        assertNotNull(row(b, open));
    }

    @Test
    public void D49_끝난_건은_개설_뒤_중단과_확정자_팀의_확정_취소가_팀에_실리고_확정_취소는_부서와_확정자_mine에도_실린다() throws Exception {
        String stopped = opened(INST);
        assertEquals(200, postJson("/bidcases/" + stopped + "/prep/cancel", LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());
        String unconfirmed = confirm(MEMBER, "dobong");
        assertEquals(200, postJson("/bidcases/" + unconfirmed + "/prep/unconfirm", LEAD, "{\"reason\":\"가상 취소\"}").getResponse().getStatus());
        JsonNode lead = body(LEAD, "include_ended=true");   // 기본 team — 개설 뒤 중단 건과, 확정자(MEMBER)가 팀 사람인 시작 전 확정 취소 건
        assertNotNull(row(lead, stopped));
        assertNotNull(row(lead, unconfirmed));
        JsonNode m2 = body(MEMBER2, "include_ended=true");   // 기본 mine — 확정자도 옛 담당도 아닌 시작 전 확정 취소는 없다
        assertNotNull(row(m2, stopped));
        assertNull(row(m2, unconfirmed));
        assertNotNull(row(body(MEMBER, "include_ended=true&scope=team"), unconfirmed));
        JsonNode headDept = body(HEAD, "include_ended=true");   // 부장 기본 dept — 담당 미정 끝난 건도 싣는다(사용자 11-27)
        assertNotNull(row(headDept, stopped));
        assertNotNull(row(headDept, unconfirmed));
        assertNotNull(row(body(LEAD2, "include_ended=true&scope=dept"), unconfirmed));
        assertNotNull(row(body(MEMBER, "include_ended=true"), unconfirmed));
        assertNull("시작 뒤 중단 건은 확정자만이면 내 작업에 없다(사용자 11-27)", row(body(MEMBER, "include_ended=true"), stopped));
        assertNotNull(row(body(MEMBER, "include_ended=true&scope=team"), stopped));
        assertNull(row(body(LEAD2, "include_ended=true"), stopped));
        assertNull(row(body(LEAD2, "include_ended=true"), unconfirmed));
    }

    @Test
    public void D50_목록_요약_감사_줄의_TASK_CD는_실제_적용_범위이고_건_줄은_NULL이다() throws Exception {
        String done = opened(INST);
        setState(done, "WRITABLE");
        assertEquals(200, list(MEMBER2, null, "open").getResponse().getStatus());
        assertEquals(200, list(MEMBER2, "scope=dept", "open").getResponse().getStatus());
        assertEquals(200, list(LEAD, "include_ended=true", "refresh").getResponse().getStatus());
        assertEquals(1, summaryTag("DASH_LIST", MEMBER2, "SCOPE_MINE"));
        assertEquals(1, summaryTag("DASH_LIST", MEMBER2, "SCOPE_DEPT"));
        assertEquals(1, summaryTag("DASH_LIST_ENDED", LEAD, "SCOPE_TEAM"));
        assertEquals(3, actByCol(done, "DASH_LIST_ROW", "OK", null));
    }

    @Test
    public void D51_영업부서_밖은_범위_값과_무관하게_403이고_거부_감사의_TASK_CD는_형식이_맞을_때만_남는다() throws Exception {
        assertEquals(403, list(DESIGNER, "scope=team", "open").getResponse().getStatus());
        assertEquals(403, list(DESIGNER, "scope=bad", "open").getResponse().getStatus());
        assertEquals(1, summaryTag("DASH_LIST", DESIGNER, "SCOPE_TEAM"));
        assertEquals(1, summaryTag("DASH_LIST", DESIGNER, null));
    }

    @Test
    public void D56_담당_추가_뒤에는_확정자가_바로_상세를_열고_내_작업에_담당으로_뜬다() throws Exception {
        String bid = opened(INST);   // 확정자 MEMBER, 담당 MEMBER2
        assertEquals(404, mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER)).andReturn().getResponse().getStatus());
        assertNull("담당이 아닌 확정자의 내 작업에는 없다", row(body(MEMBER, null), bid));
        MvcResult ok = postJson("/bidcases/" + bid + "/prep/assignees/change", MEMBER2,
                "{\"add_emp_nos\":[\"" + MEMBER + "\"],\"reason\":\"함께 맡음\"}");
        assertEquals(ok.getResponse().getContentAsString(), 200, ok.getResponse().getStatus());
        long rid = new com.fasterxml.jackson.databind.ObjectMapper().readTree(ok.getResponse().getContentAsString()).path("req_id").asLong();
        assertEquals(200, postJson("/approval-requests/" + rid + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}").getResponse().getStatus());   // 12-08 — 팀장 결재 뒤 반영
        assertEquals(200, mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", MEMBER)).andReturn().getResponse().getStatus());
        JsonNode r = row(body(MEMBER, null), bid);
        assertNotNull(r);
        assertTrue(r.path("is_mine").asBoolean());
        assertTrue(r.path("can_view").asBoolean());
        assertTrue(r.path("can_check").asBoolean());
    }

    // ── 12-13 결과발표 탈락 마무리(108) — LF1~LF11 + 보안 보강 ─────────────────────────

    private static String finishBody(String mark, int base) {
        return "{\"mark_cd\":\"" + mark + "\",\"base_rev\":" + base + ",\"finish_lost\":true}";
    }

    private MvcResult finish(String emp, String bid, int base) throws Exception {
        return checkAs(emp, bid, "RESULT", finishBody("LOST", base), "prep_dashboard", "lost_finish");
    }

    private int notes(String recipient) {
        return count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=? AND KIND='사전준비알림' AND CONTENT LIKE '[탈락 마무리]%'", recipient);
    }

    private int finishRows(String bid) {
        return count("SELECT COUNT(*) FROM BID_PREP_LOST_FINISH WHERE BID_CASE_ID=?", bid);
    }

    private JsonNode detail(String emp, String bid) throws Exception {
        return json(mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", emp)).andReturn());
    }

    /** LF1 기대값 근거: 시드 USERS 3361829(윤서준)는 APPROVER_MANUAL=1·APPROVER_EMP_NO=5047192(011_seed_approvers) — 수동 결재선 첫 영업팀장이 LEAD 라 쪽지 1통(notified_count=1). */
    @Test
    public void LF1_담당이_탈락을_마무리하면_기록_1줄_감사_2줄_팀장_쪽지_1통이고_시드_결재선이_5047192라서_notified_count는_1이다() throws Exception {
        String bid = opened(INST);
        MvcResult r = finish(MEMBER2, bid, 0);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode o = json(r);
        assertTrue(o.path("saved").asBoolean());
        assertTrue(o.path("lost_finished").asBoolean());
        assertEquals(1, o.path("notified_count").asInt());
        assertFalse(o.path("notify_unresolved").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOST_FINISH WHERE BID_CASE_ID=? AND RESULT_REV_NO=1 AND BUTTON_ID='lost_finish' AND UI_VALID=1", bid));
        assertEquals(1, actCount(bid, "DASH_CHECK", "OK"));
        assertEquals(1, actCount(bid, "LOST_FINISH", "OK"));
        assertEquals(1, actByCol(bid, "LOST_FINISH", "OK", "CK_RESULT"));
        assertEquals(1, notes(LEAD));
        String content = jdbc.queryForObject("SELECT CONTENT FROM NOTIFICATIONS WHERE RECIPIENT=? AND CONTENT LIKE '[탈락 마무리]%'", String.class, LEAD);
        assertTrue(content, content.startsWith("[탈락 마무리] 윤서준님이 '"));
        assertTrue(content, content.contains("' 제안 준비를 탈락으로 마쳤습니다. 기관 상세 오른쪽 위 [탈락 건 종료…]로 건을 닫아 주세요."));
        String inst = prepMapper.selectInstitutionNameByBid(bid);
        String subj = BidSubjects.label(prepMapper.selectBidSubject(bid));   // 입찰 대상 이름(없으면 기관명만)
        assertNotNull(inst);
        assertTrue(content, content.contains("'" + inst + (subj == null ? "" : " · " + subj) + "' 제안 준비를"));
        JsonNode list = body(MEMBER2, null);
        assertTrue(row(list, bid).path("lost_finished").asBoolean());
        assertEquals(14, list.path("lost_finish_cols").size());
    }

    @Test
    public void LF2_finish_lost는_탈락이_아니면_400_BAD_VALUE고_아무것도_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        MvcResult r = checkAs(MEMBER2, bid, "RESULT", finishBody("WON", 0), "prep_dashboard", "lost_finish");
        assertEquals(400, r.getResponse().getStatus());
        assertEquals("BAD_VALUE", json(r).path("detail").path("code").asText());
        assertEquals(0, checkRows(bid));
        assertEquals(0, finishRows(bid));
    }

    @Test
    public void LF3_finish_lost는_결과발표_칸이_아니면_400_BAD_VALUE다() throws Exception {
        String bid = opened(INST);
        MvcResult r = checkAs(MEMBER2, bid, COL, finishBody("DONE", 0), "prep_dashboard", "lost_finish");
        assertEquals(400, r.getResponse().getStatus());
        assertEquals("BAD_VALUE", json(r).path("detail").path("code").asText());
        assertEquals(0, finishRows(bid));
    }

    @Test
    public void LF4_옛_탈락_건은_같은_PUT에_finish_lost만_더해_마무리하고_결과_칸은_그대로다() throws Exception {
        String bid = opened(INST);
        MvcResult first = check(MEMBER2, bid, "RESULT", mark("LOST", 0));
        assertEquals(200, first.getResponse().getStatus());
        assertFalse(json(first).path("lost_finished").asBoolean());
        assertEquals(0, notes(LEAD));
        MvcResult second = finish(MEMBER2, bid, 1);
        assertEquals(second.getResponse().getContentAsString(), 200, second.getResponse().getStatus());
        assertFalse(json(second).path("saved").asBoolean());
        assertTrue(json(second).path("lost_finished").asBoolean());
        assertEquals(1, actCount(bid, "DASH_CHECK_SAME", "OK"));
        assertEquals(1, actCount(bid, "LOST_FINISH", "OK"));
        assertEquals(1, notes(LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='RESULT'", bid));
    }

    @Test
    public void LF5_같은_개정에_마무리를_다시_보내면_SAME이고_쪽지는_늘지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        MvcResult again = finish(MEMBER2, bid, 1);
        assertEquals(200, again.getResponse().getStatus());
        assertTrue(json(again).path("notified_count").isNull());
        assertEquals(1, actCount(bid, "LOST_FINISH_SAME", "OK"));
        assertEquals(1, actCount(bid, "LOST_FINISH", "OK"));
        assertEquals(1, finishRows(bid));
        assertEquals(1, notes(LEAD));
    }

    @Test
    public void LF6_결과를_바꾸면_마무리가_무효가_되고_다시_탈락해도_예전_마무리는_되살아나지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        MvcResult won = check(MEMBER2, bid, "RESULT", mark("WON", 1));
        assertEquals(won.getResponse().getContentAsString(), 200, won.getResponse().getStatus());
        assertFalse(json(won).path("lost_finished").asBoolean());
        assertFalse(row(body(MEMBER2, null), bid).path("lost_finished").asBoolean());
        assertEquals("마무리 줄은 남는다", 1, finishRows(bid));
        assertEquals(1, actCount(bid, "LOST_FINISH_VOID", "OK"));
        MvcResult lostAgain = check(MEMBER2, bid, "RESULT", mark("LOST", 2));
        assertEquals(200, lostAgain.getResponse().getStatus());
        assertFalse("개정 3 ≠ 마무리한 개정 1", json(lostAgain).path("lost_finished").asBoolean());
    }

    @Test
    public void LF7_마무리_뒤_결과발표_뒤_칸_쓰기는_409_LOST_FINISHED고_마무리_전에는_받는다() throws Exception {
        String before = opened(INST);
        assertEquals(200, check(MEMBER2, before, "RESULT", mark("LOST", 0)).getResponse().getStatus());
        assertEquals("마무리 전에는 받는다", 200, check(MEMBER2, before, "ATM", mark("DONE", 0)).getResponse().getStatus());
        String bid = opened("dobong");
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        for (String col : new String[]{"ATM", "AGREE_LEGAL", "CEREMONY"}) {
            MvcResult r = check(MEMBER2, bid, col, mark("DONE", 0));
            assertEquals(col, 409, r.getResponse().getStatus());
            assertEquals(col, "LOST_FINISHED", json(r).path("detail").path("code").asText());
        }
        assertEquals("체크 줄이 늘지 않는다", 1, checkRows(bid));
    }

    @Test
    public void LF8_담당이_아닌_사람의_마무리는_403이고_실패_감사_action은_LOST_FINISH다() throws Exception {
        String bid = opened(INST);
        MvcResult r = finish(MEMBER, bid, 0);
        assertEquals(403, r.getResponse().getStatus());
        assertEquals(0, finishRows(bid));
        assertEquals(0, checkRows(bid));
        assertEquals(1, actCount(bid, "LOST_FINISH", "DENIED"));
        assertEquals(0, actCount(bid, "DASH_CHECK", "DENIED"));
    }

    @Test
    public void LF9_마무리_뒤_팀장의_건_닫기는_기존대로_되고_상세는_finished_true_can_finish_false다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        MvcResult c = postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"가상 사유\"}");
        assertEquals(c.getResponse().getContentAsString(), 200, c.getResponse().getStatus());
        JsonNode lf = detail(MEMBER2, bid).path("lost_finish");
        assertTrue(lf.path("finished").asBoolean());
        assertFalse(lf.path("can_finish").asBoolean());
    }

    @Test
    public void LF10_탈락만_저장한_건의_상세는_담당에게만_can_finish_true다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, "RESULT", mark("LOST", 0)).getResponse().getStatus());
        JsonNode mine = detail(MEMBER2, bid);
        assertTrue(mine.path("lost_finish").path("can_finish").asBoolean());
        assertFalse(mine.path("lost_finish").path("finished").asBoolean());
        assertEquals(14, mine.path("lost_finish_cols").size());
        assertFalse(detail(LEAD, bid).path("lost_finish").path("can_finish").asBoolean());
    }

    @Test
    public void LF11_lost_finish_단추는_결과발표_칸에서만_유효하고_다른_칸은_UNKNOWN으로_남는다() throws Exception {
        String bid = opened(INST);
        MvcResult r = checkAs(MEMBER2, bid, "ATM", mark("DONE", 0), "prep_dashboard", "lost_finish");
        assertEquals(200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DASH_CHECK' AND BUTTON_ID='UNKNOWN' AND UI_VALID=0", bid));
    }

    @Test
    public void LF12_비활성_팀장은_공동_담당이어도_쪽지를_받지_않고_notify_unresolved가_true다() throws Exception {
        String bid = opened(INST);
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?,?,1,?,?)",
                bid, LEAD, MEMBER2, Times.nowIso());
        jdbc.update("UPDATE USERS SET STATUS='LOCKED' WHERE EMP_NO=?", LEAD);
        flushCache();
        MvcResult r = finish(MEMBER2, bid, 0);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(0, json(r).path("notified_count").asInt());
        assertTrue(json(r).path("notify_unresolved").asBoolean());
        assertEquals(0, notes(LEAD));
    }

    @Test
    public void LF13_이름이_빈_사용자의_쪽지_본문은_사번_대신_담당자다() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE USERS SET NAME=' ' WHERE EMP_NO=?", MEMBER2);
        flushCache();
        MvcResult r = finish(MEMBER2, bid, 0);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        String content = jdbc.queryForObject("SELECT CONTENT FROM NOTIFICATIONS WHERE RECIPIENT=? AND CONTENT LIKE '[탈락 마무리]%'", String.class, LEAD);
        assertTrue(content, content.startsWith("[탈락 마무리] 담당자님이 '"));
        assertFalse(content, content.contains(MEMBER2));
    }

    @Test
    public void LF14_결과를_바꿔_마무리가_무효가_되면_결과발표_뒤_칸이_다시_열린다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        assertEquals("마무리 중에는 409", 409, check(MEMBER2, bid, "ATM", mark("DONE", 0)).getResponse().getStatus());
        assertEquals(200, check(MEMBER2, bid, "RESULT", mark("WON", 1)).getResponse().getStatus());
        MvcResult atm = check(MEMBER2, bid, "ATM", mark("DONE", 0));
        assertEquals(atm.getResponse().getContentAsString(), 200, atm.getResponse().getStatus());
        assertTrue(json(atm).path("saved").asBoolean());
    }

    @Test
    public void LF15_결과를_바꿨다_다시_탈락으로_마무리하면_줄_2개_감사_2줄_쪽지_2통이고_다시_마무리됨이다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        assertEquals(200, check(MEMBER2, bid, "RESULT", mark("WON", 1)).getResponse().getStatus());
        MvcResult again = finish(MEMBER2, bid, 2);
        assertEquals(again.getResponse().getContentAsString(), 200, again.getResponse().getStatus());
        assertTrue(json(again).path("lost_finished").asBoolean());
        assertEquals(1, json(again).path("notified_count").asInt());
        assertEquals(2, finishRows(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOST_FINISH WHERE BID_CASE_ID=? AND RESULT_REV_NO=1", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOST_FINISH WHERE BID_CASE_ID=? AND RESULT_REV_NO=3", bid));
        assertEquals(2, actCount(bid, "LOST_FINISH", "OK"));
        assertEquals(2, notes(LEAD));
    }

    @Test
    public void LF16_마무리_뒤에도_이미_있는_값과_같은_값을_쓰는_것은_막지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, check(MEMBER2, bid, "ATM", mark("DONE", 0)).getResponse().getStatus());
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        MvcResult same = check(MEMBER2, bid, "ATM", mark("DONE", 1));
        assertEquals(same.getResponse().getContentAsString(), 200, same.getResponse().getStatus());
        assertFalse(json(same).path("saved").asBoolean());
    }

    // ── 12-14 마무리 건의 협약식(일시·장소·협약 일자) 저장 차단 ─────────────────────────

    private MvcResult ceremonySave(String emp, String bid, int base) throws Exception {
        String body = "{\"start_time\":\"14:00\",\"place\":\"가상 회의실\",\"attend_ceo\":\"UNSET\",\"attend_exec_head\":\"UNSET\","
                + "\"attend_dept_head\":\"UNSET\",\"memo\":null,\"base_rev\":" + base + "}";
        return mockMvc.perform(put("/bidcases/" + bid + "/prep/ceremony").contentType(MediaType.APPLICATION_JSON)
                .content(body.getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "ceremony_save")).andReturn();
    }

    private MvcResult ceremonyDate(String emp, String bid, int base) throws Exception {
        return mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/CEREMONY").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + ymd(30) + "\",\"base_rev\":" + base + "}").header("X-Emp-No", emp)).andReturn();
    }

    private int ceremonyRows(String bid) {
        return count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID=? AND EVENT_CD='CEREMONY'", bid)
                + count("SELECT COUNT(*) FROM BID_PREP_PLAN WHERE BID_CASE_ID=? AND STEP_CD='CEREMONY'", bid);
    }

    @Test
    public void LF18_마무리_건의_협약식_일시_장소_저장은_409_LOST_FINISHED고_줄이_늘지_않으며_실패_감사가_남는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        MvcResult r = ceremonySave(MEMBER2, bid, 0);
        assertEquals(r.getResponse().getContentAsString(), 409, r.getResponse().getStatus());
        assertEquals("LOST_FINISHED", json(r).path("detail").path("code").asText());
        assertEquals(0, ceremonyRows(bid));
        assertEquals("같은 값(변경 없음)도 막는다", 409, ceremonySave(MEMBER2, bid, 0).getResponse().getStatus());
    }

    @Test
    public void LF19_마무리_건의_협약_일자_저장_plan_dates_CEREMONY도_409_LOST_FINISHED다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        MvcResult r = ceremonyDate(MEMBER2, bid, 0);
        assertEquals(r.getResponse().getContentAsString(), 409, r.getResponse().getStatus());
        assertEquals("LOST_FINISHED", json(r).path("detail").path("code").asText());
        assertEquals(0, ceremonyRows(bid));
    }

    @Test
    public void LF20_탈락만_저장한_건은_기존_CASE_CLOSED_마무리_건은_LOST_FINISHED_결과를_WON으로_바꾸면_다시_200() throws Exception {
        String open = opened(INST);
        assertEquals(200, check(MEMBER2, open, "RESULT", mark("LOST", 0)).getResponse().getStatus());   // 탈락만 저장(마무리 없음) — 결과가 탈락이면 협약식 일정은 이미 닫힘
        MvcResult a = ceremonySave(MEMBER2, open, 0);
        assertEquals(a.getResponse().getContentAsString(), 409, a.getResponse().getStatus());
        assertEquals("CASE_CLOSED", json(a).path("detail").path("code").asText());
        assertFalse("LOST_FINISHED이 아니라 CASE_CLOSED여야 한다", "LOST_FINISHED".equals(json(a).path("detail").path("code").asText()));
        String bid = opened("dobong");
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        assertEquals(409, ceremonySave(MEMBER2, bid, 0).getResponse().getStatus());
        assertEquals(200, check(MEMBER2, bid, "RESULT", mark("WON", 1)).getResponse().getStatus());
        MvcResult again = ceremonySave(MEMBER2, bid, 0);
        assertEquals(again.getResponse().getContentAsString(), 200, again.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_EVENT_SCHED WHERE BID_CASE_ID=? AND EVENT_CD='CEREMONY'", bid));
    }

    @Test
    public void LF21_마무리_건의_다른_행사_PT_저장은_막지_않는다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, finish(MEMBER2, bid, 0).getResponse().getStatus());
        MvcResult r = mockMvc.perform(put("/bidcases/" + bid + "/prep/presentation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"start_time\":\"14:00\",\"place\":\"가상\",\"attend_ceo\":\"UNSET\",\"attend_exec_head\":\"UNSET\",\"attend_dept_head\":\"UNSET\",\"base_rev\":0}"
                        .getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", MEMBER2)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "pt_save")).andReturn();
        assertFalse(r.getResponse().getContentAsString(), 409 == r.getResponse().getStatus()
                && "LOST_FINISHED".equals(json(r).path("detail").path("code").asText()));
    }

    @Test
    public void LF17_마무리의_base_rev가_어긋나면_409_STALE_CHECK이고_마무리_줄_쪽지_감사가_없다() throws Exception {
        String bid = opened(INST);
        MvcResult r = finish(MEMBER2, bid, 5);
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("STALE_CHECK", json(r).path("detail").path("code").asText());
        assertEquals(0, finishRows(bid));
        assertEquals(0, checkRows(bid));
        assertEquals(0, notes(LEAD));
        assertEquals(0, actCount(bid, "LOST_FINISH", "OK"));
    }
}
