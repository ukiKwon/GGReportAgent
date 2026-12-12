package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.mapper.BidCaseMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.service.BidCaseCommandService;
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
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 140 C2a — 관심 기관(♥, BID_PREP.ORIGIN_CD='WATCH') 건의 열람 관문 {@code WatchGate} 와 생성·결재 차단(security F1·F4·F5·F6, 사용자 12-02 Q-2026-12-01-15).
 * 설계: handoff/agents/backend-dev/2026-12-04_0005_afa0b2a8.md 4-2. 시드: 영업팀 1대리 3918264(♥ 주인)·윤서준 3361829(담당, 결재선 영업팀장 2과장 5047192),
 * 영업팀장 2과장 5047192·11부부장 5640327(다른 팀), 영업부장 3부장 2674805, 디자이너 7130526.
 * 관심 건은 아직 만드는 API 가 없으므로(C2b) 목표 건으로 확정·시작한 뒤 JDBC 로 출처를 WATCH 로 바꿔 시험한다.
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class WatchGateAccessApiTest {

    private static final String OWNER = "3918264";
    private static final String ASSIGNEE = "3361829";
    private static final String LEAD = "5047192";
    private static final String LEAD2 = "5640327";
    private static final String HEAD = "2674805";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";
    private static final String INST2 = "dobong";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    @Autowired private BidTargetSettings targetSettings;
    @Autowired private BidCaseMapper bidCaseMapper;
    @Autowired private BidCaseCommandService commands;
    @Autowired private PrepMapper prepMapper;
    private final ObjectMapper om = new ObjectMapper();

    @Before
    public void 바탕() {
        openApproval.setForTest(false);
        TestGoals.seedThisYear(jdbc, INST);
        TestGoals.seedThisYear(jdbc, INST2);
    }

    @After
    public void 되돌리기() {
        openApproval.setForTest(false);
        targetSettings.setApprovalRequired(true);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String emp) {
        return emp == null ? b : b.header("X-Emp-No", emp);
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(as(get(path), emp)).andReturn();
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), emp)).andReturn();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    /** 직접 JDBC 로 쓴 뒤 MyBatis 일관 읽기 캐시를 비운다(PrepApiTest 와 같은 방식 — 쓰기 문장이 세션 캐시를 비운다). */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private int status(String path, String emp) throws Exception {
        return getAs(path, emp).getResponse().getStatus();
    }

    /** 목표 건으로 확정(OWNER)·시작(담당 ASSIGNEE)한 뒤 관심 건으로 바꾼다. */
    private String watchCase(String inst) throws Exception {
        MvcResult c = postJson("/preps", OWNER, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(c.getResponse().getContentAsString(), 201, c.getResponse().getStatus());
        String bid = json(c).path("bid_case_id").asText();
        MvcResult s = mockMvc.perform(as(post("/bidcases/" + bid + "/prep/start").contentType(MediaType.APPLICATION_JSON)
                .content("{\"emp_nos\":[\"" + ASSIGNEE + "\"]}").header("X-Screen-Id", "prep_detail").header("X-Button-Id", "open_start"), OWNER)).andReturn();
        assertEquals(s.getResponse().getContentAsString(), 200, s.getResponse().getStatus());
        toWatch(bid);
        // 12-11 병행 — 개설하면 작업 2건이 생긴다. 관심 건은 작업이 없어야 하므로(운영에 없는 SQL 전환 경로) 지운다.
        jdbc.update("DELETE FROM TASKS WHERE BID_CASE_ID=?", bid);
        return bid;
    }

    private void toWatch(String bid) throws Exception {
        assertEquals(1, jdbc.update("UPDATE BID_PREP SET ORIGIN_CD='WATCH', ORIGIN_EMP_NO=? WHERE BID_CASE_ID=?", OWNER, bid));
        flushCache();
    }

    private String goalCase(String inst) throws Exception {
        MvcResult c = postJson("/preps", OWNER, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(c.getResponse().getContentAsString(), 201, c.getResponse().getStatus());
        return json(c).path("bid_case_id").asText();
    }

    private Long insertMaterial(String bid, String inst) throws Exception {
        String now = Times.nowIso();
        jdbc.update("INSERT INTO BOARD_MATERIAL (BID_CASE_ID, INSTITUTION_ID, BOARD_YEAR, STATUS_CD, RESULT_CD, FORM_ID, FORM_VER, CUR_SNAP,"
                        + " CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, inst, 2026, "DRAFT", null, "default_doc", 0, 0, ASSIGNEE, now, ASSIGNEE, now);
        flushCache();
        return jdbc.queryForObject("SELECT MATERIAL_ID FROM BOARD_MATERIAL WHERE BID_CASE_ID=?", Long.class, bid);
    }

    private boolean listHas(String emp, String bid) throws Exception {
        MvcResult r = getAs("/board-materials", emp);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        for (JsonNode it : json(r).path("items")) {
            if (bid.equals(it.path("bid_case_id").asText())) {
                return true;
            }
        }
        return false;
    }

    // ── 시험 ────────────────────────────────────────────────────────

    @Test
    public void A1_관심_건_상세는_주인과_담당자만_열리고_부장_팀장_다른_팀_디자이너는_404() throws Exception {
        String bid = watchCase(INST);
        String path = "/bidcases/" + bid + "/prep";
        assertEquals(200, status(path, OWNER));
        assertEquals(200, status(path, ASSIGNEE));
        assertEquals("영업부장도 관심 건은 못 본다", 404, status(path, HEAD));
        assertEquals("같은 팀 팀장도 못 본다", 404, status(path, LEAD));
        assertEquals("다른 팀 팀장", 404, status(path, LEAD2));
        assertEquals("디자이너", 404, status(path, DESIGNER));
    }

    @Test
    public void A2_이력_첨부_제출서류도_부장에게_404이고_담당자에게는_열린다() throws Exception {
        String bid = watchCase(INST);
        String base = "/bidcases/" + bid + "/prep";
        for (String sub : new String[] {"/history", "/attachments", "/submit-docs"}) {
            assertEquals(sub + " 부장", 404, status(base + sub, HEAD));
            assertEquals(sub + " 같은 팀 팀장", 404, status(base + sub, LEAD));
            assertNotEquals(sub + " 담당자", 404, status(base + sub, ASSIGNEE));
        }
    }

    @Test
    public void A3_입찰_건_상세도_workflow_권한이_있는_부장에게_404이고_접근기록에_본문이_없다() throws Exception {
        String bid = watchCase(INST);
        assertEquals(404, status("/bidcases/" + bid, HEAD));
        assertNotEquals("담당자는 가린 응답이 아니다", 404, status("/bidcases/" + bid, ASSIGNEE));
        assertEquals("목표 건은 지금과 같다 — 없는 번호는 404", 404, status("/bidcases/no-such-case", HEAD));
        String detail = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE DETAIL LIKE 'bidcase case=" + bid + "%'", String.class).toString();
        assertFalse("기관 id 가 접근 기록에 없다", detail.contains(INST));
    }

    @Test
    public void A4_이사회_자료_목록은_관심_건_자료를_부장과_팀장에게_빼고_담당자에게는_보인다() throws Exception {
        String bid = watchCase(INST);
        insertMaterial(bid, INST);
        assertFalse("부장 전체 목록에 없다", listHas(HEAD, bid));
        assertFalse("같은 팀 팀장 목록에 없다", listHas(LEAD, bid));
        assertTrue("담당자는 본다", listHas(ASSIGNEE, bid));
    }

    @Test
    public void A5_이사회_자료_상세는_부장에게_404이고_담당자에게는_가린_응답이_아니다() throws Exception {
        String bid = watchCase(INST);
        Long id = insertMaterial(bid, INST);
        assertEquals(404, status("/board-materials/" + id, HEAD));
        assertEquals(404, status("/board-materials/" + id, LEAD));
        assertNotEquals(404, status("/board-materials/" + id, ASSIGNEE));
    }

    @Test
    public void A7_관심_건_기획승인_상신은_409_WATCH_APPROVAL_BLOCKED이고_결재_행이_늘지_않는다() throws Exception {
        String bid = watchCase(INST);
        int reqs0 = count("SELECT COUNT(*) FROM APPROVAL_REQUEST");
        MvcResult r = postJson("/bidcases/" + bid + "/prep/plan-approval-requests", ASSIGNEE, "");
        assertEquals(r.getResponse().getContentAsString(), 409, r.getResponse().getStatus());
        assertEquals("WATCH_APPROVAL_BLOCKED", json(r).path("detail").path("code").asText());
        assertEquals(reqs0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST"));
    }

    @Test
    public void A9_관심_건은_세_팀_작업을_만들지_않고_목표_건은_지금처럼_만든다() throws Exception {
        String w = watchCase(INST);
        String g = goalCase(INST2);
        assertEquals(1, bidCaseMapper.countNonGoalPrep(w));
        assertEquals(0, bidCaseMapper.countNonGoalPrep(g));
        List<String> none = commands.createTasksForBidCase(w);
        assertTrue("관심 건은 작업을 만들지 않는다", none.isEmpty());
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", w));
        List<String> made = commands.createTasksForBidCase(g);
        assertFalse("목표 건은 그대로 만든다", made.isEmpty());
        assertEquals(made.size(), count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", g));
    }

    @Test
    public void A10_관심_건은_기관의_최신_건_반입_대기_건으로_뽑히지_않는다() throws Exception {
        String w = watchCase(INST);
        String latest = bidCaseMapper.selectLatestIdByInstitution(INST);
        assertNotEquals("관심 건이 '최신 건'이 되지 않는다", w, latest);
        assertFalse(bidCaseMapper.selectPendingActivation(INST).contains(w));
    }

    @Test
    public void A11_목표_건은_지금과_같다() throws Exception {
        String g = goalCase(INST);
        MvcResult s = mockMvc.perform(as(post("/bidcases/" + g + "/prep/start").contentType(MediaType.APPLICATION_JSON)
                .content("{\"emp_nos\":[\"" + ASSIGNEE + "\"]}").header("X-Screen-Id", "prep_detail").header("X-Button-Id", "open_start"), OWNER)).andReturn();
        assertEquals(s.getResponse().getContentAsString(), 200, s.getResponse().getStatus());
        String path = "/bidcases/" + g + "/prep";
        // OWNER(3918264)는 목표 건을 확정했을 뿐 담당자(ASSIGNEE)도 팀장도 아닌 일반 영업팀 — 시작 뒤 기존 규칙(canSee)은 404.
        // 관문이 GOAL 건에 null 을 돌려 기존 규칙을 그대로 타는지 보는 시험이므로 기존 규칙의 결과를 그대로 단언한다.
        assertEquals("목표 건 — 담당 아닌 일반 영업팀은 기존 규칙대로 404", 404, status(path, OWNER));
        assertEquals(200, status(path, ASSIGNEE));
        assertEquals(200, status(path, HEAD));
        assertEquals(200, status(path, LEAD));
        assertEquals(404, status(path, DESIGNER));
        insertMaterial(g, INST);
        assertTrue("목표 건 자료는 부장 전체 목록에 보인다", listHas(HEAD, g));
    }

    @Test
    public void S1_관심_건_양식_확정취소는_담당자_팀의_팀장에게도_403이고_행이_늘지_않는다() throws Exception {
        String bid = watchCase(INST);
        int logs0 = count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=?", bid);
        int acts0 = count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=?", bid);
        MvcResult r = mockMvc.perform(as(post("/bidcases/" + bid + "/prep/forms/INST_SUMMARY/unconfirm")
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"가상 취소\"}")
                .header("X-Screen-Id", "prep_form").header("X-Button-Id", "form_unconfirm"), LEAD)).andReturn();
        assertEquals(r.getResponse().getContentAsString(), 403, r.getResponse().getStatus());
        assertEquals(logs0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=?", bid));
        // 거부(403)는 BID_PREP_ACT 에 DENIED 감사 1줄을 남기는 것이 기존 동작(PrepFormController.auditFailure) — 상태를 바꾸는 행(BID_PREP_LOG)은 그대로.
        assertEquals("거부 감사 DENIED 1줄만 늘어난다", acts0 + 1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=?", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND OUTCOME='DENIED'", bid));
    }

    @Test
    public void 관심_전용_목록_SQL은_남의_건을_빼고_주인과_담당자만_돌려준다() throws Exception {
        String w = watchCase(INST);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP WHERE BID_CASE_ID=? AND ORIGIN_CD='WATCH'", w));
        assertTrue(prepMapper.selectWatchList(OWNER).stream().anyMatch(p -> w.equals(p.getBidCaseId())));
        assertTrue(prepMapper.selectWatchList(ASSIGNEE).stream().anyMatch(p -> w.equals(p.getBidCaseId())));
        assertFalse(prepMapper.selectWatchList(HEAD).stream().anyMatch(p -> w.equals(p.getBidCaseId())));
        assertFalse(prepMapper.selectWatchList(LEAD).stream().anyMatch(p -> w.equals(p.getBidCaseId())));
    }
}
