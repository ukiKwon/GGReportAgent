package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.service.Prep4Stages;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 200 — 전산(전산팀·전산팀장) 제안 준비 현황 '짧은 표'(GET /prep-board 의 view=IT 분기, PrepBoardItView).
 * 고정하는 것: 범위(본인 / 켜짐 팀·IT 부장 / 꺼짐·깨짐), 2구간 칸만, 응답 키 집합(정확히 일치 — 새 키가 생기면 실패), 끝난 건(3팀 작업 있을 때만),
 * 감사·접근 이력, 쓰기 관문 불변(체크 PUT·계획 PUT 403), 이사회 자료 API 전산 차단, 전산팀장의 담당 이름(it_assignee_names), team_resolved.
 * 가상 사용자·단위는 CaseHistoryApiTest H36 과 같다(건은 조직 꺼짐에서 먼저 만들고 켜짐은 나중에 켠다).
 * ⚠️ X-Emp-No 는 자기신고 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepBoardItApiTest {

    private static final String LEAD = "5047192";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String DESIGNER = "7130526";
    private static final String ADMIN = "8203417";   // 역할 '전산팀'
    private static final String INST = "nowon";
    private static final String INST2 = "dobong";
    private static final String IT_L = "6170433";    // 전산팀장(팀) T_IT_LOCAL
    private static final String IT_M = "6170488";    // 전산팀원 T_IT_LOCAL
    private static final String IT_M2 = "6170499";   // 전산팀원 T_IT_COURT(형제 팀)
    private static final String IT_H = "6170400";    // IT 부장 D_INST_IT
    private static final String NAME_M = "가상전산팀원1";
    private static final String NAME_M2 = "가상전산팀원2";

    /** 12-15 — 4단계 고정 순서(Prep4Stages.IDS). 옛 손 체크 칸(SEC2 중 PT 제외)은 응답에 나오면 안 된다. */
    private static final List<String> STAGES = Arrays.asList("PREP_PLAN", "PREP_WRITE", "PREP_APPR", "PT");
    private static final List<String> OLD_SEC2 = Arrays.asList("PROPOSAL", "SUBMIT_DOCS", "SUBMIT_MONITOR", "SUBMIT_PROPERTY", "PROPOSAL_SUBMIT");
    /** 2구간이 아닌 칸 코드(ALL) — 응답 어디에도 따옴표 친 값으로 나오면 안 된다. */
    private static final List<String> OTHER_COLS = Arrays.asList("NOTICE_CHECK", "INST_ANALYSIS", "PROFIT", "FIN_COMMITTEE", "RATE_PRE", "BIZ_COMMITTEE",
            "BOARD_SECRETARIAT", "BOARD_AUDIT", "BOARD_MONITOR", "BOARD_COMPLIANCE", "PRESENT_DOC", "RESULT", "PRIORITY_NEGO", "AGREE_LEGAL",
            "CONTRACT_AUDIT", "CONTRACT_MONITOR", "CONTRACT_STRATEGY", "CONTRACT_PROPERTY", "CONTRACT_LEGAL", "CONTRACT_BRANCH",
            "ATM", "KB_CARD", "IT_BUILD", "VIP", "RATE_APPROVAL", "CEREMONY");
    private static final List<String> FORBIDDEN_KEYS = Arrays.asList("rev_no", "actor", "actor_emp_no", "emp_no", "assignee", "assignee_names", "saved_at",
            "confirmed_by_name", "current_banks", "case_status", "result_cd", "proposal_prep", "due_soon_days", "columns", "marks");
    private static final List<String> ROW_KEYS = Arrays.asList("bid_case_id", "institution_id", "institution_name", "bid_subject_name", "bid_title",
            "state_cd", "state_name", "ended", "proposal_due", "proposal_due_tbd", "notice_due", "proposal_state", "stages", "it_assignee_names", "is_mine", "can_view");

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    private final ObjectMapper om = new ObjectMapper();
    private int taskSeq;

    @Before public void 옛_개설_신청_켜기() { openApproval.setForTest(true); }
    @After public void 옛_개설_신청_끄기() { openApproval.setForTest(false); }

    @Before
    public void 올해_목표_바탕() {
        TestGoals.seedThisYear(jdbc, INST);
        TestGoals.seedThisYear(jdbc, INST2);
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

    private MvcResult list(String emp, String query) throws Exception {
        return mockMvc.perform(get("/prep-board" + (query == null ? "" : "?" + query)).header("X-Emp-No", emp)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "open")).andReturn();
    }

    private JsonNode listOk(String emp, String query) throws Exception {
        MvcResult r = list(emp, query);
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, r.getResponse().getStatus());
        return json(r);
    }

    private static JsonNode row(JsonNode body, String bid) {
        for (JsonNode r : body.path("rows")) {
            if (bid.equals(r.path("bid_case_id").asText())) { return r; }
        }
        return null;
    }

    private String confirm(String inst) throws Exception {
        MvcResult r = postJson("/preps", MEMBER, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(201, r.getResponse().getStatus());
        return json(r).path("bid_case_id").asText();
    }

    /** 확정(1대리) → 개설 신청(윤서준 지명) → 영업팀장 승인. 진행 중(결재 끝난) 건. */
    private String opened(String inst) throws Exception {
        String bid = confirm(inst);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":[\"" + MEMBER2 + "\"]}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        long req = json(r).path("req_id").asLong();
        assertEquals(200, postJson("/approval-requests/" + req + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}").getResponse().getStatus());
        return bid;
    }

    /** 개설 뒤 중단 = 끝난 건(CaseHistoryApiTest.stopped 와 같다). */
    private String stopped(String inst) throws Exception {
        String bid = opened(inst);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"가상 중단 사유\"}");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        return bid;
    }

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private void insertUser(String emp, String name, String role, String grade, String position, String unit) throws Exception {
        jdbc.update("INSERT INTO USERS (EMP_NO, NAME, ROLE, POSITION_TITLE, APPROVAL_GRADE, STATUS, FAILED_LOGINS, CREATED_AT, UPDATED_AT, ORG_UNIT_CD) "
                + "VALUES (?,?,?,?,?,'ACTIVE',0,'2026-12-14T00:00:00.000000+00:00','2026-12-14T00:00:00.000000+00:00',?)",
                emp, name, role, position, grade, unit);
        flushCache();
    }

    private void orgOn() throws Exception {
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        flushCache();
    }

    private void unitOff(String where) throws Exception {
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE " + where);
        flushCache();
    }

    private void itAssign(String bid, String emp, String kind, int active) throws Exception {
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT, REQ_ID) VALUES (?,?,?,?,?,?,NULL)",
                bid, emp, kind, active, MEMBER, "2026-12-07T00:00:00+09:00");
        flushCache();
    }

    /** 그 건의 3팀 작업(TASKS) — has=false 면 모두 지운다(개설 때 동기화가 만든 것 포함), true 면 '전산' 한 줄만 둔다. */
    private void setTasks(String bid, boolean has) throws Exception {
        jdbc.update("DELETE FROM TASKS WHERE BID_CASE_ID = ?", bid);
        if (has) {
            jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE, FINAL_APPROVER) VALUES (?,?,?,?,?,?)",
                    "task-it200-" + (++taskSeq) + "-" + Math.abs(bid.hashCode() % 100000), bid, "전산", "2차완료", "6과장", null);
        }
        flushCache();
    }

    private void mark(String bid, String col, String markCd) throws Exception {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, markCd, Times.todayKst(), MEMBER2, "2026-12-07T00:00:00+09:00");
        flushCache();
    }

    private void users() throws Exception {
        insertUser(IT_L, "가상전산팀장", "전산팀장", "TEAM_LEAD", "팀장", "T_IT_LOCAL");
        insertUser(IT_M, NAME_M, "전산팀", "NONE", "사원", "T_IT_LOCAL");
        insertUser(IT_M2, NAME_M2, "전산팀", "NONE", "사원", "T_IT_COURT");
        insertUser(IT_H, "가상전산부장", "전산팀장", "DEPT_HEAD", "부장", "D_INST_IT");
    }

    private static void assertKeys(JsonNode node, List<String> expected) {
        Set<String> got = new HashSet<String>();
        Iterator<String> it = node.fieldNames();
        while (it.hasNext()) { got.add(it.next()); }
        assertEquals(node.toString(), new HashSet<String>(expected), got);
    }

    /** F2 — 모든 전산 응답이 같은 모양이다: 최상위·줄·칸·칸 정의 키 집합 정확히 일치, 허용 밖 칸·키 문자열 없음. */
    private static void assertShape(JsonNode b) {
        assertKeys(b, Arrays.asList("view", "scope", "scope_default", "team_resolved", "today", "stages", "truncated", "rows"));
        assertEquals(STAGES.size(), b.path("stages").size());
        int i = 0;
        for (JsonNode c : b.path("stages")) {
            assertKeys(c, Arrays.asList("stage_cd", "no", "label"));
            assertEquals(STAGES.get(i), c.path("stage_cd").asText());
            assertEquals(++i, c.path("no").asInt());
        }
        Set<String> states = new HashSet<String>(Arrays.asList("NONE", "IN_PROGRESS", "DONE", "NA"));
        for (JsonNode r : b.path("rows")) {
            assertKeys(r, ROW_KEYS);
            assertKeys(r.path("stages"), STAGES);
            for (JsonNode st : r.path("stages")) {
                assertKeys(st, Arrays.asList("state_cd"));
                assertTrue(st.toString(), states.contains(st.path("state_cd").asText()));
            }
        }
        String s = b.toString();
        for (String cd : OLD_SEC2) { assertFalse(cd, s.contains("\"" + cd + "\"")); }
        assertFalse("marked_on", s.contains("\"marked_on\""));
        for (String cd : OTHER_COLS) { assertFalse(cd, s.contains("\"" + cd + "\"")); }
        for (String k : FORBIDDEN_KEYS) { assertFalse(k, s.contains("\"" + k + "\"")); }
        assertFalse(s.contains("윤서준"));
        assertFalse(s.contains(MEMBER2));
        assertFalse(s.contains(IT_M));
        assertFalse(s.contains(IT_M2));
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void IT1_IT2_꺼짐_전산팀은_본인_배정_진행_건_한_줄이고_응답_키가_고정이다() throws Exception {
        String bid = opened(INST);
        itAssign(bid, ADMIN, "IT", 1);
        JsonNode b = listOk(ADMIN, null);
        assertEquals("IT", b.path("view").asText());
        assertEquals("mine", b.path("scope").asText());
        assertTrue(b.path("team_resolved").asBoolean());   // 전산팀원은 팀 개념이 없다
        JsonNode r = row(b, bid);
        assertNotNull(r);
        assertEquals(1, b.path("rows").size());
        assertTrue(r.path("is_mine").asBoolean());
        assertTrue(r.path("can_view").asBoolean());
        assertFalse(r.path("ended").asBoolean());
        assertTrue(r.path("it_assignee_names").isNull());   // 전산팀원 응답은 늘 null
        assertShape(b);
    }

    @Test
    public void IT3_4단계_상태만_오고_손_체크_칸_영업_칸_이름_사번은_없다() throws Exception {
        String bid = opened(INST);
        itAssign(bid, ADMIN, "IT", 1);
        mark(bid, "FIN_COMMITTEE", "DONE");   // 1구간 칸 — 새면 안 된다
        mark(bid, "PRESENT_DOC", "DONE");     // SHOWN 밖 칸
        mark(bid, "SUBMIT_DOCS", "DONE");
        JsonNode b = listOk(ADMIN, null);
        JsonNode r = row(b, bid);
        assertNotNull(r);
        assertEquals(4, r.path("stages").size());
        // 손 체크(SUBMIT_DOCS DONE)는 판정 재료가 아니다 — 2단계는 확정본·필수 서류로만 정해진다(IT3)
        assertEquals("NONE", r.path("stages").path("PREP_WRITE").path("state_cd").asText());
        assertEquals("NONE", r.path("stages").path("PREP_APPR").path("state_cd").asText());
        assertEquals("NONE", r.path("stages").path("PT").path("state_cd").asText());
        assertShape(b);
    }

    @Test
    public void IT4_꺼짐_다른_전산에게만_배정된_건은_안_나온다() throws Exception {
        String bid = opened(INST);
        users();
        itAssign(bid, IT_M, "IT", 1);
        JsonNode b = listOk(ADMIN, null);
        assertNull(row(b, bid));
        assertEquals(0, b.path("rows").size());
    }

    @Test
    public void IT5_꺼짐_전산팀장도_본인_건만이고_team_resolved는_false다() throws Exception {
        String bid = opened(INST);
        users();
        itAssign(bid, IT_M, "IT", 1);
        JsonNode b = listOk(IT_L, null);
        assertNull(row(b, bid));
        assertEquals("team", b.path("scope").asText());
        assertFalse(b.path("team_resolved").asBoolean());
        assertShape(b);
    }

    @Test
    public void IT6_IT18_켜짐_전산팀장은_팀원_건과_담당_이름을_보고_형제_팀은_못_본다() throws Exception {
        String bid = opened(INST);
        users();
        itAssign(bid, IT_M, "IT", 1);
        itAssign(bid, IT_M2, "IT", 1);   // 다른 팀 공동 담당 — 이름이 새면 안 된다
        orgOn();
        JsonNode l = listOk(IT_L, null);
        JsonNode lr = row(l, bid);
        assertNotNull(lr);
        assertEquals("team", l.path("scope").asText());
        assertTrue(l.path("team_resolved").asBoolean());
        assertFalse(lr.path("is_mine").asBoolean());
        assertTrue(lr.path("can_view").asBoolean());   // 12-15 — 전산팀장은 팀원 진행 중 건 상세를 2구간만 읽는다(itLeadViewer, PrepItLeadViewApiTest)
        assertEquals(1, lr.path("it_assignee_names").size());
        assertEquals(NAME_M, lr.path("it_assignee_names").get(0).asText());
        assertFalse(l.toString().contains(NAME_M2));
        assertShape(l);
        JsonNode m = listOk(IT_M, null);
        JsonNode mr = row(m, bid);
        assertNotNull(mr);
        assertTrue(mr.path("is_mine").asBoolean());
        assertTrue(mr.path("can_view").asBoolean());
        assertTrue(mr.path("it_assignee_names").isNull());   // 전산팀원 응답은 이름 없음
        assertShape(m);
        JsonNode h = listOk(IT_H, null);   // IT 부장 = 직속 하위 팀까지
        JsonNode hr = row(h, bid);
        assertNotNull(hr);
        assertTrue(hr.path("it_assignee_names").toString().contains(NAME_M));   // 부장 범위(직속 하위 팀 전체)에 든 사람의 이름만 — 형제 팀 IT_M2 도 부장 범위라 이름이 들 수 있다
    }

    @Test
    public void IT6b_켜짐_형제_팀_전산팀원은_다른_팀_건이_안_보인다() throws Exception {
        String bid = opened(INST);
        users();
        itAssign(bid, IT_M, "IT", 1);
        orgOn();
        assertNull(row(listOk(IT_M2, null), bid));
    }

    @Test
    public void IT7_조직이_깨지면_빈_표다() throws Exception {
        String bid = opened(INST);
        users();
        itAssign(bid, IT_M, "IT", 1);
        orgOn();
        unitOff("UNIT_LEVEL='DEPT'");   // 사용 중 DEPT 0 = BROKEN
        JsonNode b = listOk(IT_M, null);
        assertEquals(0, b.path("rows").size());
        assertShape(b);
    }

    @Test
    public void IT8_IT8c_끝난_건은_3팀_작업이_있을_때만_include_ended에_나오고_진행_중_해제_건은_안_나온다() throws Exception {
        String ended = stopped(INST);
        itAssign(ended, ADMIN, "IT", 0);   // 해제됐지만 배정됐던 건
        setTasks(ended, true);
        String live = opened(INST2);
        itAssign(live, ADMIN, "IT", 0);    // IT8b — 진행 중인데 해제 = 어느 목록에도 없다
        assertNull(row(listOk(ADMIN, null), ended));
        JsonNode b = listOk(ADMIN, "include_ended=true");
        JsonNode er = row(b, ended);
        assertNotNull(er);
        assertTrue(er.path("ended").asBoolean());
        assertTrue(er.path("can_view").asBoolean());   // b안 — historyAssignee 와 같은 판정
        assertNull(row(b, live));
        assertNull(row(listOk(ADMIN, null), live));
        assertShape(b);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST_ENDED' AND OUTCOME='OK' AND ACTOR_EMP_NO=?", ADMIN));
        // F1 — 3팀 작업이 없던 끝난 건은 싣지 않는다
        setTasks(ended, false);
        assertNull(row(listOk(ADMIN, "include_ended=true"), ended));
    }

    @Test
    public void IT9_목록_단계가_상세_판정과_같다() throws Exception {
        String bid = opened(INST);
        itAssign(bid, ADMIN, "IT", 1);
        mark(bid, "SUBMIT_DOCS", "DONE");   // 손 체크는 재료가 아니다
        mark(bid, "PT", "NA");
        JsonNode r = row(listOk(ADMIN, null), bid);
        assertNotNull(r);
        MvcResult w = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(w.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, w.getResponse().getStatus());
        JsonNode d = json(w);
        String due = d.path("proposal_due").isNull() ? null : d.path("proposal_due").asText();
        JsonNode pres = d.path("presentation");
        EventSched e = null;
        String ptDate = null;
        if (pres.isObject()) {
            e = new EventSched();
            ReflectionTestUtils.setField(e, "startTime", pres.path("start_time").isNull() ? null : pres.path("start_time").asText());
            ReflectionTestUtils.setField(e, "place", pres.path("place").isNull() ? null : pres.path("place").asText());
            ptDate = pres.path("date").isNull() ? null : pres.path("date").asText();
        }
        JsonNode st = r.path("stages");
        String noticeDue = r.path("notice_due").isNull() ? null : r.path("notice_due").asText();   // 공고 마감일 — 상세에는 없고 목록 행의 notice_due(SubmitDue)와 같은 값
        assertEquals(Prep4Stages.plan(due, noticeDue, d.path("proposal_assignee_count").asInt()), st.path("PREP_PLAN").path("state_cd").asText());
        assertEquals("NONE", st.path("PREP_WRITE").path("state_cd").asText());   // 확정본 없음 → 필수 서류가 다 돼도 완료 아님, 준비된 서류 없음
        assertEquals(Prep4Stages.appr(Integer.valueOf(d.path("prop_appr_count").asInt())), st.path("PREP_APPR").path("state_cd").asText());
        assertEquals(Prep4Stages.pt(ptDate, e, "NA"), st.path("PT").path("state_cd").asText());   // PT 칸 NA(날짜·시각·장소가 다 있으면 DONE)
    }

    @Test
    public void IT9b_PT_칸_NA면_4단계는_NA다() throws Exception {
        String bid = opened(INST);
        itAssign(bid, ADMIN, "IT", 1);
        mark(bid, "PT", "NA");
        assertEquals("NA", row(listOk(ADMIN, null), bid).path("stages").path("PT").path("state_cd").asText());
    }

    @Test
    public void IT10_범위_값은_형식만_보고_역할로_고정하며_실패_감사에_범위_태그가_없다() throws Exception {
        MvcResult bad = list(ADMIN, "scope=bogus");
        assertEquals(400, bad.getResponse().getStatus());
        assertEquals("BAD_SCOPE", json(bad).path("detail").path("code").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST' AND OUTCOME='INVALID' AND ACTOR_EMP_NO=? AND TASK_CD IS NULL", ADMIN));
        assertEquals("mine", listOk(ADMIN, "scope=dept").path("scope").asText());
        assertEquals("mine", listOk(ADMIN, "scope=team").path("scope").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTOR_EMP_NO=? AND TASK_CD IN ('SCOPE_TEAM','SCOPE_DEPT')", ADMIN));   // F3
    }

    @Test
    public void IT11_감사와_접근_이력에_전산_열람이_구분되어_남고_사번은_없다() throws Exception {
        String bid = opened(INST);
        itAssign(bid, ADMIN, "IT", 1);
        listOk(ADMIN, null);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST' AND TASK_CD='SCOPE_IT_MINE' AND OUTCOME='OK' AND ACTOR_EMP_NO=?", ADMIN));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_LIST_ROW' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", bid, ADMIN));
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND DETAIL LIKE 'prep-board rows=%' AND DETAIL LIKE '%view=IT'") >= 1);
        assertEquals(0, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE DETAIL LIKE 'prep-board%' AND DETAIL LIKE ?", "%" + ADMIN + "%"));
    }

    @Test
    public void IT12_IT17_쓰기_관문은_그대로다_체크_PUT과_계획_PUT은_전산에게_403() throws Exception {
        String bid = opened(INST);
        itAssign(bid, ADMIN, "IT", 1);
        int before = count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=?", bid);
        MvcResult c = mockMvc.perform(put("/bidcases/" + bid + "/prep/board-checks/SUBMIT_DOCS").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mark_cd\":\"DONE\",\"base_rev\":0}").header("X-Emp-No", ADMIN)
                .header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check")).andReturn();
        assertEquals(403, c.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='DASH_CHECK' AND OUTCOME='DENIED' AND BID_CASE_ID=?", bid));
        assertEquals(before, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=?", bid));
        MvcResult p = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PROPOSAL").contentType(MediaType.APPLICATION_JSON)
                .content("{}").header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(403, p.getResponse().getStatus());   // PrepPlanService.save 의 canList 관문
    }

    @Test
    public void IT13_IT14_디자이너는_403이고_영업_표는_그대로다() throws Exception {
        assertEquals(403, list(DESIGNER, null).getResponse().getStatus());
        String bid = opened(INST);
        JsonNode s = listOk(MEMBER2, null);
        assertFalse(s.has("view"));
        assertTrue(s.has("columns"));
        assertNotNull(row(s, bid));
    }

    @Test
    public void IT15_이사회_자료는_전산에게_계속_닫혀_있다() throws Exception {
        String bid = opened(INST);
        itAssign(bid, ADMIN, "IT", 1);
        MvcResult l = mockMvc.perform(get("/board-materials").header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(200, l.getResponse().getStatus());
        assertEquals(0, json(l).path("items").size());
        int of = mockMvc.perform(get("/board-materials/of-case").param("bid_case_id", bid).header("X-Emp-No", ADMIN)
                .header("X-Screen-Id", "case_history").header("X-Button-Id", "board_view")).andReturn().getResponse().getStatus();
        assertTrue("of-case " + of, of == 404 || of == 403);
        MvcResult w = mockMvc.perform(post("/board-materials").contentType(MediaType.APPLICATION_JSON)
                .content("{\"bid_case_id\":\"" + bid + "\",\"year\":2026}").header("X-Emp-No", ADMIN)
                .header("X-Screen-Id", "board_write").header("X-Button-Id", "save_version")).andReturn();
        assertEquals(403, w.getResponse().getStatus());
    }

    @Test
    public void IT16_디자이너_배정_행은_전산_표에_안_나온다() throws Exception {
        String bid = opened(INST);
        users();
        itAssign(bid, ADMIN, "DS", 1);
        itAssign(bid, IT_M, "DS", 1);
        assertNull(row(listOk(ADMIN, null), bid));
        orgOn();
        assertNull(row(listOk(IT_L, null), bid));
    }

    @Test
    public void IT18b_끝난_줄은_담당_이름이_null이고_진행_중_줄만_이름이_있다() throws Exception {
        String live = opened(INST);
        String ended = stopped(INST2);
        users();
        itAssign(live, IT_M, "IT", 1);
        itAssign(ended, IT_M, "IT", 0);
        setTasks(ended, true);
        orgOn();
        JsonNode b = listOk(IT_L, "include_ended=true");
        JsonNode lr = row(b, live);
        JsonNode er = row(b, ended);
        assertNotNull(lr);
        assertNotNull(er);
        assertEquals(NAME_M, lr.path("it_assignee_names").get(0).asText());
        assertTrue(er.path("ended").asBoolean());
        assertTrue(er.path("it_assignee_names").isNull());   // b안처럼 끝난 건은 이름을 가린다
        assertEquals(live, b.path("rows").get(0).path("bid_case_id").asText());   // 진행 중이 먼저
        assertShape(b);
    }

    @Test
    public void IT19_F4_team_resolved는_팀을_실제로_풀어_냈을_때만_true다() throws Exception {
        users();
        orgOn();
        assertTrue(listOk(IT_L, null).path("team_resolved").asBoolean());
        assertTrue(listOk(IT_H, null).path("team_resolved").asBoolean());
        jdbc.update("UPDATE ORG_UNIT SET FUNC_CD='SALES' WHERE UNIT_CD='T_IT_LOCAL'");   // 전산팀장 소속 단위가 IT 기능이 아니다
        flushCache();
        assertFalse(listOk(IT_L, null).path("team_resolved").asBoolean());
    }
}
