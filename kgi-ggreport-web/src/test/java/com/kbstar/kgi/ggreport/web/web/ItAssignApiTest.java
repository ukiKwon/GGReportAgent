package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 조직 개편 U4 — IT 건 배정(담당 영업만)과 읽기 전용 '제안서 작성' 보기(security S5: 요청마다 재확인·자동 해제·정확한 응답 키 집합).
 * 준비: 가상 계정 시드 db-local/oracle/L01_org_users.sql 을 시험 트랜잭션 안에서 돌리고(롤백됨) 스위치를 켠다. 건 A = 김영업(3918264)이
 * 확정한 노원 건을 '진행 중'으로 바꾸고 김영업을 활성 담당 영업으로 넣는다(JdbcTemplate).
 * 등장인물: 김영업 3918264(담당 영업)·강팀장 5047192(영업팀장, 담당 아님)·박영업 2674805(영업부장)·권전산 4482971(IT, 지자체팀)·
 * 오전산 6295038(IT 팀장, 같은 팀)·조은우 8892046(다른 IT 팀 팀장)·양서현 6513840(다른 IT 팀 직원)·남전산 6731049(IT 부서 부장)·
 * 백수아 1473958(본부장, 열람 부서 영업+IT)·김대표 1290574(대표)·마스터 8203417(관리자, IT 팀 직원).
 * ⚠️ X-Emp-No 는 자기신고다 — 이 시험이 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class ItAssignApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String IT = "4482971";
    private static final String IT_LEAD = "6295038";
    private static final String IT_LEAD_OTHER = "8892046";
    private static final String IT_OTHER = "6513840";
    private static final String IT_HEAD = "6731049";
    private static final String EXEC = "1473958";
    private static final String CEO = "1290574";
    private static final String ADMIN = "8203417";
    private static final String INST = "nowon";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    private final ObjectMapper om = new ObjectMapper();

    private String bid;

    @Before
    public void 준비_시드_켜기_진행_중_건() throws Exception {
        TestGoals.seedThisYear(jdbc, INST);
        runL01();
        setEnforce(1);
        flushCache();
        MvcResult r = postJson("/preps", SALES, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void runL01() throws Exception {
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
    }

    private void setEnforce(int v) {
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = ? WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'", v);
    }

    /** JdbcTemplate 으로 값을 바꾼 뒤 MyBatis 1차 캐시를 비운다(MyBatis 쓰기 한 번). */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult putJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult deleteAs(String path, String emp) throws Exception {
        return mockMvc.perform(delete(path).header("X-Emp-No", emp)).andReturn();
    }

    /** 092 — 배정은 결재 요청이다(옛 POST /it-assignees 는 409 USE_ASSIGN_REQUEST). 요청만 올린다(결재 전). */
    private MvcResult assignAs(String actor, String target) throws Exception {
        return postJson("/bidcases/" + bid + "/proposal-assignees/requests", actor, "{\"emp_no\":\"" + target + "\"}");
    }

    /** 요청을 올리고 대상의 팀장(approver)이 승인해 활성 배정까지 만든다. 요청 응답을 돌려준다. */
    private MvcResult assignViaApproval(String actor, String target, String approver) throws Exception {
        MvcResult r = assignAs(actor, target);
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        long id = json(r).path("req_id").asLong();
        MvcResult d = postJson("/approval-requests/" + id + "/decide", approver, "{\"decision\":\"APPROVE\"}");
        assertEquals(d.getResponse().getContentAsString(), 200, d.getResponse().getStatus());
        return r;
    }

    private int viewStatus(String emp) throws Exception {
        return getAs("/bidcases/" + bid + "/proposal-view", emp).getResponse().getStatus();
    }

    private void assignIt() throws Exception {
        assignViaApproval(SALES, IT, IT_LEAD);
    }

    private static Set<String> keys(JsonNode n) {
        Set<String> s = new TreeSet<String>();
        Iterator<String> it = n.fieldNames();
        while (it.hasNext()) {
            s.add(it.next());
        }
        return s;
    }

    private static Set<String> set(String... a) {
        return new TreeSet<String>(Arrays.asList(a));
    }

    /** 그 사람이 그 건에서 남긴 성공(OK) 감사의 TASK_CD(오래된 순). 실패(DENIED·HIDDEN 등)는 TASK_CD 가 없어 세지 않는다. */
    private List<String> auditTasks(String action, String emp) {
        return jdbc.queryForList("SELECT TASK_CD FROM BID_PREP_ACT WHERE BID_CASE_ID = ? AND ACTION_CD = ? AND ACTOR_EMP_NO = ? AND OUTCOME = 'OK' ORDER BY ACT_ID",
                String.class, bid, action, emp);
    }

    private int auditCount(String action, String outcome, String emp) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = ? AND OUTCOME = ? AND ACTOR_EMP_NO = ?",
                Integer.class, action, outcome, emp).intValue();
    }

    private List<String> logCauses(String action, String target) {
        return jdbc.queryForList("SELECT CAUSE_CD FROM BID_IT_ASSIGN_LOG WHERE BID_CASE_ID = ? AND ACTION_CD = ? AND TARGET_EMP_NO = ? ORDER BY LOG_ID",
                String.class, bid, action, target);
    }

    private int activeRows(String emp) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID = ? AND EMP_NO = ? AND ACTIVE_YN = 1",
                Integer.class, bid, emp).intValue();
    }

    // ── 배정: 담당 영업만 ───────────────────────────────────────────

    @Test
    public void 배정_요청은_개설_팀만_다른_사람은_404_옛_POST는_409() throws Exception {
        assertEquals(404, assignAs(HEAD, IT).getResponse().getStatus());      // 영업부장
        assertEquals(404, assignAs(IT, IT).getResponse().getStatus());        // IT 본인
        assertEquals(404, assignAs(IT_LEAD, IT).getResponse().getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID = ?", Integer.class, bid).intValue());
        assertTrue("실패도 감사에 남는다", auditCount("PA_REQUEST", "HIDDEN", HEAD) >= 1);
        assertEquals(401, mockMvc.perform(post("/bidcases/" + bid + "/proposal-assignees/requests").contentType(MediaType.APPLICATION_JSON)
                .content("{\"emp_no\":\"" + IT + "\"}")).andReturn().getResponse().getStatus());
        MvcResult old = postJson("/bidcases/" + bid + "/it-assignees", SALES, "{\"emp_no\":\"" + IT + "\"}");
        assertEquals(409, old.getResponse().getStatus());
        assertTrue(old.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("USE_ASSIGN_REQUEST"));
    }

    @Test
    public void 배정_입력과_중복과_알림() throws Exception {
        assertEquals(400, assignAs(SALES, "abc").getResponse().getStatus());
        MvcResult notIt = assignAs(SALES, LEAD);   // 영업 사번
        assertEquals(400, notIt.getResponse().getStatus());
        assertTrue(notIt.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("NOT_PROPOSAL_MEMBER"));
        assertEquals(400, assignAs(SALES, "9999999").getResponse().getStatus());   // 없는 사번
        assertEquals(404, postJson("/bidcases/no-such-case/proposal-assignees/requests", SALES, "{\"emp_no\":\"" + IT + "\"}").getResponse().getStatus());

        MvcResult ok = assignAs(SALES, IT);
        assertEquals(ok.getResponse().getContentAsString(), 201, ok.getResponse().getStatus());
        assertEquals("APPROVAL", json(ok).path("mode").asText());
        assertEquals(0, activeRows(IT));   // 결재 전에는 배정이 없다
        assertEquals(409, assignAs(SALES, IT).getResponse().getStatus());   // PROPOSAL_REQ_PENDING
        long id = json(ok).path("req_id").asLong();
        assertEquals(200, postJson("/approval-requests/" + id + "/decide", IT_LEAD, "{\"decision\":\"APPROVE\"}").getResponse().getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND = '사전준비알림' AND RECIPIENT = ? AND CONTENT LIKE '[IT 배정]%'",
                Integer.class, IT).intValue());
        assertEquals(1, activeRows(IT));
        assertEquals(409, assignAs(SALES, IT).getResponse().getStatus());   // ASSIGNED_ALREADY
        assertEquals(Arrays.asList("APPROVAL"), logCauses("IT_ASSIGN", IT));
        assertEquals(1, auditTasks("IT_ASSIGN", IT_LEAD).size());
    }

    @Test
    public void 해제하면_해제된_IT_직원에게만_쪽지_팀장에는_없다() throws Exception {
        assignIt();
        String like = "CONTENT LIKE '%IT 담당 지정이 해제되었습니다%'";
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE " + like, Integer.class).intValue());
        MvcResult r = deleteAs("/bidcases/" + bid + "/it-assignees/" + IT, SALES);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND " + like, Integer.class, IT).intValue());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND " + like, Integer.class, IT_LEAD).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE " + like, Integer.class).intValue());
        // 없는 배정을 다시 해제하면 404, 쪽지 추가 없음
        assertEquals(404, deleteAs("/bidcases/" + bid + "/it-assignees/" + IT, SALES).getResponse().getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE " + like, Integer.class).intValue());
    }

    @Test
    public void 다른_부서_다른_팀_IT도_붙일_수_있다() throws Exception {
        assignViaApproval(SALES, IT_OTHER, IT_LEAD_OTHER);   // 조은우 팀(법원 IT 팀)의 직원 — 결재자는 그 팀의 전산팀장
        assertEquals(200, viewStatus(IT_OTHER));
    }

    @Test
    public void 배정_목록은_담당_영업만_보고_후보에_IT만_있다() throws Exception {
        assignIt();
        MvcResult r = getAs("/bidcases/" + bid + "/it-assignees", SALES);
        assertEquals(200, r.getResponse().getStatus());
        JsonNode body = json(r);
        assertEquals(set("bid_case_id", "assignees", "can_assign", "candidates"), keys(body));
        assertEquals(1, body.path("assignees").size());
        Set<String> cand = new TreeSet<String>();
        for (JsonNode c : body.path("candidates")) {
            cand.add(c.path("emp_no").asText());
            assertEquals(set("emp_no", "name", "org_label", "role"), keys(c));
        }
        assertTrue(cand.contains(IT_OTHER));
        assertFalse("이미 배정된 사람은 후보에서 빠진다", cand.contains(IT));
        assertFalse(cand.contains(LEAD));
        assertEquals(403, getAs("/bidcases/" + bid + "/it-assignees", LEAD).getResponse().getStatus());
        assertEquals(403, getAs("/bidcases/" + bid + "/it-assignees", IT).getResponse().getStatus());
    }

    // ── 읽기 전용 '제안서 작성' ─────────────────────────────────────

    @Test
    public void 배정된_IT는_정확한_키_집합만_받고_감사에_근거가_남는다() throws Exception {
        assignIt();
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT)"
                + " VALUES (?, 'PRESENT_DOC', 1, 'DONE', NULL, '2026-12-01', ?, '김영업', 0, 'UNKNOWN', 'UNKNOWN', 0, '2026-12-01T00:00:00+09:00')", bid, SALES);
        flushCache();
        MvcResult r = getAs("/bidcases/" + bid + "/proposal-view", IT);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode v = json(r);
        assertEquals(set("bid_case_id", "institution_name", "bid_subject_name", "bid_title", "state_cd", "state_name",
                "sales_names", "it_assignees", "steps", "viewer"), keys(v));
        assertEquals(bid, v.path("bid_case_id").asText());
        assertEquals("IN_PROGRESS", v.path("state_cd").asText());
        assertEquals(1, v.path("sales_names").size());
        assertEquals(1, v.path("it_assignees").size());
        assertEquals(set("name", "org_label"), keys(v.path("it_assignees").get(0)));
        assertEquals(set("basis", "can_edit"), keys(v.path("viewer")));
        assertEquals("IT_ASSIGNEE", v.path("viewer").path("basis").asText());
        assertFalse(v.path("viewer").path("can_edit").asBoolean());

        JsonNode steps = v.path("steps");
        assertEquals(6, steps.size());
        List<String> stepCds = new ArrayList<String>();
        int cells = 0;
        for (JsonNode s : steps) {
            stepCds.add(s.path("step_cd").asText());
            assertEquals(set("step_cd", "label", "cells"), keys(s));
            for (JsonNode c : s.path("cells")) {
                cells++;
                assertEquals(set("col_cd", "label", "mark_cd", "mark_name", "mark_date"), keys(c));
            }
        }
        assertEquals(Arrays.asList("PROPOSAL", "PRESENT_DOC", "SUBMIT_DOCS", "SUBMIT_APPR", "PROPOSAL_SUBMIT", "PT"), stepCds);
        assertEquals(7, cells);
        assertEquals(2, steps.get(3).path("cells").size());   // 제안서제출품의 = 감시 + 재산상이익
        JsonNode present = steps.get(1).path("cells").get(0);
        assertEquals("PRESENT_DOC", present.path("col_cd").asText());
        assertEquals("DONE", present.path("mark_cd").asText());
        assertEquals("완료", present.path("mark_name").asText());
        assertEquals("2026-12-01", present.path("mark_date").asText());
        JsonNode pt = steps.get(5).path("cells").get(0);
        assertEquals("NONE", pt.path("mark_cd").asText());
        assertTrue(pt.path("mark_date").isNull());
        String raw = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse("목표일·체크한 사람은 싣지 않는다", raw.contains("target") || raw.contains("by_name") || raw.contains("emp_no"));

        List<String> tasks = auditTasks("IT_VIEW", IT);
        assertEquals(Arrays.asList("IT_ASSIGNEE"), tasks);
    }

    @Test
    public void 배정되지_않은_IT와_영업과_대표는_404() throws Exception {
        assignIt();
        assertEquals(404, viewStatus(ADMIN));            // 같은 팀 IT 직원이지만 배정 아님
        assertEquals(404, viewStatus(IT_OTHER));
        assertEquals(404, viewStatus(IT_LEAD_OTHER));    // 다른 팀 IT 팀장
        assertEquals(404, viewStatus(SALES));            // 담당 영업도 이 화면의 열람자가 아니다
        assertEquals(404, viewStatus(HEAD));
        assertEquals(404, viewStatus(CEO));              // 대표는 열람자 목록에 없다(사용자 12-03 Q1)
        assertEquals(404, getAs("/bidcases/no-such-case/proposal-view", IT).getResponse().getStatus());
        assertEquals(401, mockMvc.perform(get("/bidcases/" + bid + "/proposal-view")).andReturn().getResponse().getStatus());
        assertTrue("실패도 감사에 남는다", auditCount("IT_VIEW", "HIDDEN", ADMIN) >= 1);
        assertEquals(404, getAs("/bidcases/" + bid + "/prep", IT).getResponse().getStatus());   // IT 는 사전준비 상세는 못 연다
    }

    @Test
    public void IT_팀장_IT_부장_본부장은_근거와_함께_본다() throws Exception {
        assignIt();
        assertEquals(200, viewStatus(IT_LEAD));
        assertEquals(200, viewStatus(IT_HEAD));
        assertEquals(200, viewStatus(EXEC));
        assertEquals("IT_LEAD_TEAM", lastBasis(IT_LEAD));
        assertEquals("IT_HEAD_DEPT", lastBasis(IT_HEAD));
        assertEquals("IT_EXEC_SCOPE", lastBasis(EXEC));
        MvcResult r = getAs("/bidcases/" + bid + "/proposal-view", EXEC);
        assertEquals("IT_EXEC_SCOPE", json(r).path("viewer").path("basis").asText());
        assertFalse(json(r).path("viewer").path("can_edit").asBoolean());
        assertEquals(404, viewStatus(IT_LEAD_OTHER));
    }

    private String lastBasis(String emp) {
        List<String> t = auditTasks("IT_VIEW", emp);
        return t.get(t.size() - 1);
    }

    @Test
    public void 접근_이력에는_대상_사번이_없다() throws Exception {
        assignIt();
        assertEquals(200, viewStatus(IT));
        List<String> details = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE REQ_PATH LIKE '%it-assignees%' OR REQ_PATH LIKE '%proposal-view%'", String.class);
        for (String d : details) {
            assertTrue(d, d == null || !d.contains(IT));
        }
    }

    // ── 내 건 목록 /me/it-cases ─────────────────────────────────────

    private JsonNode myCases(String emp) throws Exception {
        MvcResult r = getAs("/me/it-cases", emp);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(r);
        assertEquals(set("items"), keys(b));
        return b.path("items");
    }

    @Test
    public void 내_건_목록은_배정된_IT_팀장_부장_본부장에게_근거와_함께_나온다() throws Exception {
        assignIt();
        JsonNode mine = myCases(IT);
        assertEquals(1, mine.size());
        assertEquals(set("bid_case_id", "institution_name", "state_name", "basis", "assigned_at"), keys(mine.get(0)));
        assertEquals(bid, mine.get(0).path("bid_case_id").asText());
        assertEquals("IT_ASSIGNEE", mine.get(0).path("basis").asText());
        assertEquals("IT_LEAD_TEAM", myCases(IT_LEAD).get(0).path("basis").asText());
        assertEquals("IT_HEAD_DEPT", myCases(IT_HEAD).get(0).path("basis").asText());
        assertEquals("IT_EXEC_SCOPE", myCases(EXEC).get(0).path("basis").asText());
        String raw = getAs("/me/it-cases", IT).getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse("사번은 싣지 않는다", raw.contains("emp_no") || raw.contains(IT) || raw.contains(SALES));
    }

    @Test
    public void 내_건_목록은_배정_없는_IT_다른_팀장_영업_대표에게_빈_목록() throws Exception {
        assignIt();
        assertEquals(0, myCases(ADMIN).size());           // 같은 팀 IT 지만 배정 아님
        assertEquals(0, myCases(IT_OTHER).size());
        assertEquals(0, myCases(IT_LEAD_OTHER).size());   // 다른 팀 IT 팀장
        assertEquals(0, myCases(SALES).size());
        assertEquals(0, myCases(HEAD).size());
        assertEquals(0, myCases(CEO).size());
        assertEquals(401, mockMvc.perform(get("/me/it-cases")).andReturn().getResponse().getStatus());
    }

    @Test
    public void 내_건_목록은_해제_종료_깨짐에서_비고_접근_이력에_사번이_없다() throws Exception {
        assignIt();
        assertEquals(1, myCases(IT).size());
        List<String> details = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE REQ_PATH LIKE '%it-cases%'", String.class);
        for (String d : details) {
            assertTrue(d, d == null || !d.contains(IT));
        }
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CANCELLED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertEquals(0, myCases(IT).size());
        assertEquals(0, myCases(IT_LEAD).size());
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertEquals(1, myCases(IT).size());
        assertEquals(200, deleteAs("/bidcases/" + bid + "/it-assignees/" + IT, SALES).getResponse().getStatus());
        assertEquals(0, myCases(IT).size());
        assertEquals(0, myCases(IT_LEAD).size());
        assignIt();
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_LEVEL = 'DEPT'");
        flushCache();
        assertEquals(0, myCases(IT).size());
    }

    // ── 해제: 즉시 닫힘 ─────────────────────────────────────────────

    @Test
    public void 해제하면_바로_닫히고_다시_붙일_수_있다() throws Exception {
        assignIt();
        assertEquals(200, viewStatus(IT));
        assertEquals(200, viewStatus(IT_LEAD));
        assertEquals(404, deleteAs("/bidcases/" + bid + "/it-assignees/" + IT, IT_LEAD_OTHER).getResponse().getStatus());   // 개설 팀·대상의 팀장만(그 밖은 404)
        assertEquals(200, viewStatus(IT));
        MvcResult r = deleteAs("/bidcases/" + bid + "/it-assignees/" + IT, SALES);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(0, json(r).path("assignees").size());
        assertEquals(0, activeRows(IT));
        assertEquals(404, viewStatus(IT));
        assertEquals(404, viewStatus(IT_LEAD));          // 배정이 없으니 팀장도 닫힌다
        assertEquals(404, deleteAs("/bidcases/" + bid + "/it-assignees/" + IT, SALES).getResponse().getStatus());
        assertEquals(Arrays.asList("MANUAL"), logCauses("IT_RELEASE", IT));
        assertEquals(Arrays.asList("MANUAL"), auditTasks("IT_RELEASE", SALES));
        assignIt();   // 해제된 행을 다시 켠다
        assertEquals(200, viewStatus(IT));
        assertEquals(2, logCauses("IT_ASSIGN", IT).size());
    }

    // ── 자동 해제(S5) ───────────────────────────────────────────────

    @Test
    public void 잠그면_자동_해제되고_다시_풀어도_살아나지_않는다() throws Exception {
        assignIt();
        MvcResult r = putJson("/sysadmin/users/" + IT + "/status", ADMIN, "{\"status\":\"LOCKED\"}");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(0, activeRows(IT));
        assertEquals(Arrays.asList("USER_LOCKED"), logCauses("IT_RELEASE", IT));
        assertEquals(Arrays.asList("USER_LOCKED"), auditTasks("IT_RELEASE", ADMIN));
        assertEquals(403, viewStatus(IT));   // 잠긴 계정
        assertEquals(200, putJson("/sysadmin/users/" + IT + "/status", ADMIN, "{\"status\":\"ACTIVE\"}").getResponse().getStatus());
        assertEquals(404, viewStatus(IT));   // 다시 켜도 배정은 돌아오지 않는다
    }

    @Test
    public void 퇴직하면_USER_RETIRED로_해제된다() throws Exception {
        assignIt();
        assertEquals(200, putJson("/sysadmin/users/" + IT + "/status", ADMIN, "{\"status\":\"RETIRED\"}").getResponse().getStatus());
        assertEquals(Arrays.asList("USER_RETIRED"), logCauses("IT_RELEASE", IT));
        assertEquals(0, activeRows(IT));
    }

    @Test
    public void IT_역할에서_벗어나면_ROLE_CHANGE로_해제된다() throws Exception {
        assignIt();
        MvcResult r = putJson("/sysadmin/users/" + IT, ADMIN,
                "{\"name\":\"권전산\",\"role\":\"영업팀\",\"position_title\":\"대리\",\"approval_grade\":\"NONE\"}");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(Arrays.asList("ROLE_CHANGE"), logCauses("IT_RELEASE", IT));
        assertEquals(0, activeRows(IT));
        assertEquals(404, viewStatus(IT));
    }

    @Test
    public void 이름만_바꾸는_수정은_배정을_건드리지_않는다() throws Exception {
        assignIt();
        MvcResult r = putJson("/sysadmin/users/" + IT, ADMIN,
                "{\"name\":\"권전산\",\"role\":\"전산팀\",\"position_title\":\"과장\",\"approval_grade\":\"NONE\"}");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(1, activeRows(IT));
        assertEquals(200, viewStatus(IT));
    }

    @Test
    public void 소속을_비우면_ORG_CHANGE로_해제된다() throws Exception {
        assignIt();
        MvcResult r = putJson("/sysadmin/users/" + IT + "/org", ADMIN, "{\"org_unit_cd\":null}");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(Arrays.asList("ORG_CHANGE"), logCauses("IT_RELEASE", IT));
        assertEquals(0, activeRows(IT));
    }

    @Test
    public void 소속_기능이_IT가_아니면_해제_없이도_열람이_닫힌다_요청마다_재확인() throws Exception {
        assignIt();
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD = 'T_SALES_LOCAL' WHERE EMP_NO = ?", IT);   // 관리 화면을 거치지 않은 어긋남(경합 흉내)
        flushCache();
        assertEquals(404, viewStatus(IT));
        assertEquals(1, activeRows(IT));   // 행은 남아 있어도 열람은 요청마다 다시 판정해 닫는다
    }

    // ── 건 상태 ─────────────────────────────────────────────────────

    @Test
    public void 끝난_건은_열람_404_배정_409() throws Exception {
        assignIt();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CANCELLED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertEquals(404, viewStatus(IT));
        assertEquals(404, viewStatus(IT_LEAD));
        assertEquals(404, getAs("/bidcases/" + bid + "/it-assignees", SALES).getResponse().getStatus());
        assertEquals(409, assignAs(SALES, IT_OTHER).getResponse().getStatus());
    }

    // ── 스위치 꺼짐·깨짐 ────────────────────────────────────────────

    @Test
    public void 꺼짐에서는_역할만_보고_옛_결재선으로_팀장을_가른다() throws Exception {
        setEnforce(0);
        flushCache();
        assignViaApproval(SALES, IT, IT_LEAD);   // 꺼짐: 결재자 = 결재선의 첫 전산팀장(오전산)
        assertEquals(200, viewStatus(IT));
        MvcResult lead = getAs("/bidcases/" + bid + "/proposal-view", IT_LEAD);
        assertEquals(200, lead.getResponse().getStatus());
        assertEquals("IT_LEAD_TEAM", json(lead).path("viewer").path("basis").asText());
        assertEquals(404, viewStatus(IT_LEAD_OTHER));   // 다른 결재선
        assertEquals(404, viewStatus(IT_OTHER));
        assertEquals(404, viewStatus(EXEC));            // 꺼짐에서는 본부장 범위가 없다
        assertEquals(404, viewStatus(CEO));
    }

    @Test
    public void 깨짐에서는_전원_닫히고_배정은_409() throws Exception {
        assignIt();
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_LEVEL = 'DEPT'");
        flushCache();
        assertEquals(404, viewStatus(IT));
        assertEquals(404, viewStatus(IT_LEAD));
        assertEquals(409, assignAs(SALES, IT_OTHER).getResponse().getStatus());
    }
}
