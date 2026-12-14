package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.domain.TaskApprovalIn;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.service.OrgScope;
import com.kbstar.kgi.ggreport.web.service.TaskCommandService;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Teams;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 196 C3·C4·F1~F6 — 제안서 확정본(최종본) 담당 판정 위의 결재·디자인 작업·배정 막기.
 * 디자이너 배정이 없으면 담당 영업 작업이 확정본(영업팀장 → 건 부서 부장), 활성 디자이너 배정이 있으면 디자이너 작업이 확정본이다.
 * 번호는 원 설계(handoff/agents/backend-dev/2026-12-14_2335_a3592ce3.md 4절)의 1~12 + 지시서(2026-12-14_2351_afccf145.md)의 F1~F6·R3.
 * 준비는 PrepProposalFinalApiTest 와 같다(L01 가상 조직 + ENFORCE). 등장인물: 1대리 3918264(담당 영업)·강팀장 5047192(영업팀장)·3부장 2674805(기관영업부 부장)·
 * 12부장 3806152(기관사업부 부장)·4사원 7130526(디자이너). ⚠️ X-Emp-No 는 자기신고 — 업무 규칙을 고정하는 시험이다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class ProposalFinalOwnerApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";       // 기관영업부(D_INST_SALES) 부장 — 건 부서 기본값
    private static final String BIZ_HEAD = "3806152";   // 기관사업부(D_INST_BIZ) 부장
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";
    private static final String NOW = "2026-12-15T00:00:00+09:00";
    private static final String LOGGED = "2026-12-07T10:20:30+09:00";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private TaskCommandService commands;
    @Autowired private SysUserMapper users;
    @Autowired private PrepMapper preps;
    @Autowired private OrgScope org;
    @Autowired private com.kbstar.kgi.ggreport.web.service.DesignReviewService design;
    private final ObjectMapper om = new ObjectMapper();

    private String bid;
    private String k;
    private int seq;

    @Before
    public void 준비() throws Exception {
        k = java.util.UUID.randomUUID().toString().substring(0, 8);
        TestGoals.seedThisYear(jdbc, INST);
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        flushCache();
        MvcResult r = postJ("/preps", SALES, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(body(r), 201, status(r));
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String body(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private String code(MvcResult r) throws Exception {
        return json(r).path("detail").path("code").asText();
    }

    private MvcResult postJ(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-User-Id", "web-user").header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-User-Id", "web-user").header("X-Emp-No", emp)).andReturn();
    }

    private int count(String sql, Object... a) {
        return jdbc.queryForObject(sql, Integer.class, a);
    }

    private String task(String team, String status, String assignee) {
        return taskOn(bid, team, status, assignee);
    }

    private String taskOn(String bidCase, String team, String status, String assignee) {
        String id = "task-fo-" + k + "-" + (seq++);
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE) VALUES (?,?,?,?,?)", id, bidCase, team, status, assignee);
        return id;
    }

    private String statusOf(String taskId) {
        return jdbc.queryForObject("SELECT STATUS FROM TASKS WHERE TASK_ID=?", String.class, taskId);
    }

    private String taskId(String team) {
        return jdbc.queryForObject("SELECT TASK_ID FROM TASKS WHERE BID_CASE_ID=? AND TEAM=?", String.class, bid, team);
    }

    private void dsAssign(String emp, int active) {
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT, REQ_ID) VALUES (?,?,?,?,?,?,NULL)",
                bid, emp, "DS", active, SALES, "2026-12-05T00:00:00+09:00");
    }

    private void caseDept(String dept) {
        jdbc.update("DELETE FROM BID_CASE_DEPT WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT) VALUES (?, ?, 'BF_MANUAL', NULL, ?)", bid, dept, NOW);
    }

    private void orgOff() throws Exception {
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 0 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        flushCache();
    }

    private MvcResult approve(String taskId, String emp, boolean ok, String comment) throws Exception {
        return postJ("/tasks/" + taskId + "/approve", emp,
                "{\"approved\":" + ok + (comment == null ? "" : ",\"comment\":\"" + comment + "\"") + "}");
    }

    private MvcResult openDesign(String emp) throws Exception {
        return postJ("/bidcases/" + bid + "/design-task", emp, "");
    }

    private MvcResult completeDesign(String taskId, String emp) throws Exception {
        return postJ("/tasks/" + taskId + "/design/complete", emp, "");
    }

    private MvcResult requestDesigner(String actor) throws Exception {
        return postJ("/bidcases/" + bid + "/proposal-assignees/requests", actor, "{\"emp_no\":\"" + DESIGNER + "\"}");
    }

    private String ownerCd() throws Exception {
        flushCache();
        MvcResult d = getAs("/bidcases/" + bid + "/prep", SALES);
        assertEquals(body(d), 200, status(d));
        return json(d).path("proposal_final_owner_cd").asText();
    }

    private JsonNode approvalItem(String emp, String taskId) throws Exception {
        MvcResult r = getAs("/approvals", emp);
        assertEquals(body(r), 200, status(r));
        for (JsonNode n : json(r).path("items")) {
            if (taskId.equals(n.path("task_id").asText())) {
                return n;
            }
        }
        return null;
    }

    private int denied(String emp, String path) {
        return count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=? AND STATUS_CODE=403", emp, path);
    }

    // ── F1 — 디자인 작업(열기·완료·결재 승인) 막기 ────────────────────────

    @Test
    public void F1_a_디자이너_배정이_없는_건의_디자인_열기는_409_DESIGNER_NOT_ASSIGNED() throws Exception {
        task("영업", "2차완료", "1대리");
        MvcResult r = openDesign(DESIGNER);
        assertEquals(body(r), 409, status(r));
        assertEquals("DESIGNER_NOT_ASSIGNED", code(r));
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=? AND TEAM='디자이너'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='DSN_OPEN' AND OUTCOME='BLOCKED'", bid));
    }

    @Test
    public void F1_b_배정_없는_건의_디자인_작업_완료와_제출은_409_상태_그대로() throws Exception {
        task("영업", "2차완료", "1대리");
        String d = task("디자이너", "작성중", DESIGNER);
        MvcResult c = completeDesign(d, DESIGNER);
        assertEquals(body(c), 409, status(c));
        assertEquals("DESIGNER_NOT_ASSIGNED", code(c));
        MvcResult s = postJ("/tasks/" + d + "/submit", DESIGNER, "{}");
        assertEquals(body(s), 409, status(s));
        assertEquals("DESIGNER_NOT_ASSIGNED", code(s));
        assertEquals("작성중", statusOf(d));
    }

    @Test
    public void F1_c_활성_디자이너_배정이_있으면_열기_201_완료_200_1차완료() throws Exception {
        dsAssign(DESIGNER, 1);
        task("영업", "2차완료", "1대리");
        MvcResult o = openDesign(DESIGNER);
        assertEquals(body(o), 201, status(o));
        String d = taskId("디자이너");
        MvcResult c = completeDesign(d, DESIGNER);
        assertEquals(body(c), 200, status(c));
        assertEquals("1차완료", statusOf(d));
    }

    @Test
    public void F1_d_배정_뒤_1차완료까지_간_본은_배정이_풀려도_디자이너가_담당_영업팀장_승인_200() throws Exception {
        dsAssign(DESIGNER, 1);
        task("영업", "2차완료", "1대리");
        assertEquals(201, status(openDesign(DESIGNER)));
        String d = taskId("디자이너");
        assertEquals(200, status(completeDesign(d, DESIGNER)));
        jdbc.update("UPDATE BID_IT_ASSIGNMENT SET ACTIVE_YN = 0 WHERE BID_CASE_ID = ? AND KIND_CD = 'DS'", bid);
        assertEquals("DESIGNER", ownerCd());   // 이력 있음 + 1차완료 = 그 본을 먼저 끝낸다(4번 규칙)
        MvcResult a = approve(d, LEAD, true, null);
        assertEquals(body(a), 200, status(a));
        assertEquals("2차완료", statusOf(d));
    }

    @Test
    public void F1_e_배정_이력이_없는_건의_디자이너_1차완료는_담당을_빼앗지_못하고_승인은_409_반려는_200() throws Exception {
        task("영업", "2차완료", "1대리");
        String d = task("디자이너", "1차완료", DESIGNER);
        assertEquals("SALES", ownerCd());
        MvcResult ok = approve(d, LEAD, true, null);
        assertEquals(body(ok), 409, status(ok));
        assertEquals("DESIGNER_NOT_ASSIGNED", code(ok));
        assertEquals("1차완료", statusOf(d));
        MvcResult no = approve(d, LEAD, false, "보완 필요");
        assertEquals(body(no), 200, status(no));
        assertEquals("작성중", statusOf(d));
    }

    @Test
    public void F1_f_영업_최종완료_뒤에는_배정된_디자이너도_열_수_없다_409_PROPOSAL_FINAL_CONFIRMED() throws Exception {
        dsAssign(DESIGNER, 1);
        task("영업", "최종완료", "1대리");
        MvcResult r = openDesign(DESIGNER);
        assertEquals(body(r), 409, status(r));
        assertEquals("PROPOSAL_FINAL_CONFIRMED", code(r));
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=? AND TEAM='디자이너'", bid));
    }

    // ── C3 1~5 — 영업 최종본 결재선 ────────────────────────────────────

    @Test
    public void C3_1_디자이너_없는_건_영업팀장_승인은_2차완료_영업부장에게_상신_쪽지_1건() throws Exception {
        String s = task("영업", "1차완료", "1대리");
        MvcResult a = approve(s, LEAD, true, null);
        assertEquals(body(a), 200, status(a));
        assertEquals("2차완료", statusOf(s));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=? AND CONTENT LIKE '%영업 최종본 상신%'", s, Teams.FINAL_APPROVER));
    }

    @Test
    public void C3_2_영업부장_승인은_최종완료_TASK_FINAL_1건_확정본_담당은_SALES() throws Exception {
        String s = task("영업", "1차완료", "1대리");
        assertEquals(200, status(approve(s, LEAD, true, null)));
        MvcResult f = approve(s, HEAD, true, null);
        assertEquals(body(f), 200, status(f));
        assertEquals("최종완료", statusOf(s));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TASK_FINAL' AND OUTCOME='OK' AND TASK_CD='TEAM_SALES'", bid));
        assertNotNull(jdbc.queryForObject("SELECT FINAL_APPROVER FROM TASKS WHERE TASK_ID=?", String.class, s));
        assertEquals("SALES", ownerCd());
    }

    @Test
    public void C3_3_부장_돌려보내기는_사유_필수_사유가_있으면_작성중_TASK_RETURN_담당에게_쪽지() throws Exception {
        String s = task("영업", "2차완료", "1대리");
        MvcResult none = approve(s, HEAD, false, null);
        assertEquals(body(none), 400, status(none));
        assertEquals("REASON_REQUIRED", code(none));
        assertEquals("2차완료", statusOf(s));
        MvcResult ok = approve(s, HEAD, false, "표 보완 필요");
        assertEquals(body(ok), 200, status(ok));
        assertEquals("작성중", statusOf(s));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TASK_RETURN' AND OUTCOME='OK' AND TASK_CD='TEAM_SALES'", bid));
        assertTrue(count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=? AND CONTENT LIKE '%반려%'", s, "1대리") >= 1);
    }

    @Test
    public void C3_4_활성_디자이너_배정_건의_영업_2차완료는_종점_부장_승인은_403() throws Exception {
        dsAssign(DESIGNER, 1);
        String s = task("영업", "2차완료", "1대리");
        MvcResult r = approve(s, HEAD, true, null);
        assertEquals(body(r), 403, status(r));
        assertEquals("2차완료", statusOf(s));
    }

    @Test
    public void C3_5_팀장_본인_담당_영업_작업은_부장_한_번으로_최종완료() throws Exception {
        String s = task("영업", "1차완료", LEAD);
        MvcResult r = approve(s, HEAD, true, null);
        assertEquals(body(r), 200, status(r));
        assertEquals("최종완료", statusOf(s));
        assertNotNull(jdbc.queryForObject("SELECT FINAL_APPROVER FROM TASKS WHERE TASK_ID=?", String.class, s));
    }

    // ── C4 6~9 — 디자이너 배정 막기 ──────────────────────────────────────

    @Test
    public void C4_6_영업_최종본_결재_중에는_디자이너_배정이_409_승인_취소_뒤에는_성공() throws Exception {
        String s = task("영업", "1차완료", "1대리");
        MvcResult one = requestDesigner(LEAD);
        assertEquals(body(one), 409, status(one));
        assertEquals("SALES_FINAL_IN_REVIEW", code(one));
        jdbc.update("UPDATE TASKS SET STATUS = '2차완료' WHERE TASK_ID = ?", s);
        MvcResult two = requestDesigner(LEAD);
        assertEquals(body(two), 409, status(two));
        assertEquals("SALES_FINAL_IN_REVIEW", code(two));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID=? AND KIND_CD='DS'", bid));
        MvcResult re = postJ("/tasks/" + s + "/reopen", LEAD, "{\"reason\":\"보완\"}");
        assertEquals(body(re), 200, status(re));
        MvcResult three = requestDesigner(LEAD);
        assertEquals(body(three), 201, status(three));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID=? AND KIND_CD='DS' AND ACTIVE_YN=1", bid));
    }

    @Test
    public void C4_7_결재_대기_중이던_디자이너_배정_요청은_그_사이_영업이_상신되면_승인이_409로_되돌아간다() throws Exception {
        MvcResult req = requestDesigner(SALES);
        assertEquals(body(req), 201, status(req));
        long id = json(req).path("req_id").asLong();
        task("영업", "1차완료", "1대리");
        MvcResult d = postJ("/approval-requests/" + id + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":\"\"}");
        assertEquals(body(d), 409, status(d));
        assertEquals("SALES_FINAL_IN_REVIEW", code(d));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID=? AND KIND_CD='DS'", bid));
    }

    @Test
    public void C4_8_영업_최종완료_뒤에도_배정은_되지만_디자이너_열기는_409_담당은_SALES_유지() throws Exception {
        task("영업", "최종완료", "1대리");
        MvcResult a = requestDesigner(LEAD);
        assertEquals(body(a), 201, status(a));
        MvcResult o = openDesign(DESIGNER);
        assertEquals(body(o), 409, status(o));
        assertEquals("PROPOSAL_FINAL_CONFIRMED", code(o));
        assertEquals("SALES", ownerCd());
    }

    @Test
    public void C4_9_활성_디자이너_배정이_있으면_DESIGNER_해제하면_SALES() throws Exception {
        assertEquals("SALES", ownerCd());
        dsAssign(DESIGNER, 1);
        assertEquals("DESIGNER", ownerCd());
        jdbc.update("UPDATE BID_IT_ASSIGNMENT SET ACTIVE_YN = 0 WHERE BID_CASE_ID = ? AND KIND_CD = 'DS'", bid);
        assertEquals("SALES", ownerCd());
    }

    // ── F2·C4 11·12 — 부장 결재함 ────────────────────────────────────────

    @Test
    public void C4_11_꺼짐_영업부장_결재함에_영업_최종본_카드_final_true_담당_본인_부장에게는_없다() throws Exception {
        orgOff();
        String s = task("영업", "2차완료", "1대리");
        JsonNode card = approvalItem(HEAD, s);
        assertNotNull("영업 최종본 카드", card);
        assertTrue(card.toString(), card.path("final").asBoolean());
        jdbc.update("UPDATE TASKS SET ASSIGNEE = ? WHERE TASK_ID = ?", HEAD, s);
        assertEquals(null, approvalItem(HEAD, s));
    }

    @Test
    public void F2_a_b_팀장_담당_영업_1차는_건_부서_부장_결재함에만_뜨고_옛_흐름_카드는_그대로() throws Exception {
        caseDept("D_INST_BIZ");
        String s = task("영업", "1차완료", LEAD);
        String oldBid = "bc-fo-old-" + k;
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", oldBid, INST);
        String oldTask = taskOn(oldBid, "영업", "1차완료", LEAD);
        flushCache();
        assertEquals("건 부서가 아닌 기관영업부 부장 — 새 흐름 카드 없음", null, approvalItem(HEAD, s));
        assertTrue("픽스처 고정 — 기관영업부 부장은 옛 흐름 담당 부서", org.legacyHead(users.selectByEmpNo(HEAD)));
        assertNotNull("옛 흐름 카드는 기존 규칙 그대로", approvalItem(HEAD, oldTask));
        JsonNode card = approvalItem(BIZ_HEAD, s);
        assertNotNull("건 부서 부장 — 카드 1건", card);
        assertFalse(card.toString(), card.path("final").asBoolean(true));
        MvcResult wrong = approve(s, HEAD, true, null);
        assertEquals(body(wrong), 403, status(wrong));
        MvcResult ok = approve(s, BIZ_HEAD, true, null);
        assertEquals(body(ok), 200, status(ok));
        assertEquals("최종완료", statusOf(s));
    }

    @Test
    public void C4_12_켜짐_디자이너_최종은_건_부서_부장만_결재하고_결재함도_같다() throws Exception {
        caseDept("D_INST_BIZ");
        dsAssign(DESIGNER, 1);
        String d = task("디자이너", "2차완료", DESIGNER);
        flushCache();
        assertEquals(null, approvalItem(HEAD, d));
        JsonNode card = approvalItem(BIZ_HEAD, d);
        assertNotNull(card);
        assertTrue(card.toString(), card.path("final").asBoolean());
        MvcResult no = approve(d, HEAD, true, null);
        assertEquals(body(no), 403, status(no));
        MvcResult ok = approve(d, BIZ_HEAD, true, null);
        assertEquals(body(ok), 200, status(ok));
        assertEquals("최종완료", statusOf(d));
    }

    // ── F3 — [승인 취소]도 같은 부장 판정 ────────────────────────────────

    @Test
    public void F3_팀장_담당_영업_2차완료의_승인_취소는_건_부서_부장만() throws Exception {
        caseDept("D_INST_BIZ");
        dsAssign(DESIGNER, 1);   // 디자이너 건이라 영업 2차완료가 종점 — reopen 대상
        String s = task("영업", "2차완료", LEAD);
        flushCache();
        MvcResult st = getAs("/tasks/" + s + "/approval-state", HEAD);
        assertEquals(body(st), 200, status(st));
        assertFalse(body(st), json(st).path("can_reopen").asBoolean());
        MvcResult no = postJ("/tasks/" + s + "/reopen", HEAD, "{\"reason\":\"보완\"}");
        assertEquals(body(no), 403, status(no));
        assertTrue(denied(HEAD, "/tasks/" + s + "/reopen") >= 1);
        MvcResult st2 = getAs("/tasks/" + s + "/approval-state", BIZ_HEAD);
        assertTrue(body(st2), json(st2).path("can_reopen").asBoolean());
        MvcResult ok = postJ("/tasks/" + s + "/reopen", BIZ_HEAD, "{\"reason\":\"보완\"}");
        assertEquals(body(ok), 200, status(ok));
        assertEquals("작성중", statusOf(s));
    }

    // ── F4 — 결재 진입점은 하나, 새 흐름 건은 건 번호 없이 결재하지 않는다 ─────

    @Test
    public void F4_건_번호_없이_서비스를_부르면_목표_건은_409_옛_흐름_건은_200() throws Exception {
        orgOff();
        String s = task("영업", "1차완료", "1대리");
        SysUser lead = users.selectByEmpNo(LEAD);
        TaskApprovalIn in = new TaskApprovalIn();
        in.setApproved(true);
        try {
            commands.approve(s, null, in, "web-user", lead, Actor.claimed(LEAD), BoardUiIds.unknown());
            fail("목표 건은 건 번호 없이 결재할 수 없다");
        } catch (ApiException e) {
            assertEquals(409, e.getStatus());
        }
        assertEquals("1차완료", statusOf(s));
        String oldBid = "bc-fo-f4-" + k;
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", oldBid, INST);
        String oldTask = taskOn(oldBid, "영업", "1차완료", "1대리");
        Task done = commands.approve(oldTask, null, in, "web-user", lead, Actor.claimed(LEAD), BoardUiIds.unknown());
        assertEquals("2차완료", done.getStatus());
    }

    // ── F6 — 중단 건 ───────────────────────────────────────────────────

    @Test
    public void F6_중단된_건의_영업_디자이너_최종_카드는_부장_결재함에_없다() throws Exception {
        dsAssign(DESIGNER, 1);
        String s = task("영업", "2차완료", "1대리");
        String d = task("디자이너", "2차완료", DESIGNER);
        flushCache();
        assertNotNull("중단 전 디자이너 최종 카드", approvalItem(HEAD, d));
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CANCELLED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertEquals(null, approvalItem(HEAD, d));
        assertEquals(null, approvalItem(HEAD, s));
    }

    // ── qa P2-1 — 작업함 단계 표시는 새 흐름(목표 건)만 영업 확정본 규칙 ──────────

    private JsonNode boardRow(String emp, String bidCase) throws Exception {
        MvcResult r = getAs("/tasks/board", emp);
        assertEquals(body(r), 200, status(r));
        for (JsonNode n : json(r).path("items")) {
            if (bidCase.equals(n.path("bid_case_id").asText())) {
                return n;
            }
        }
        return null;
    }

    private String stageOf(JsonNode row, String team) {
        for (JsonNode d : row.path("depts")) {
            if (team.equals(d.path("team").asText())) {
                return d.path("stage_cd").asText();
            }
        }
        return null;
    }

    @Test
    public void P2_1_작업함_영업_2차완료는_옛_흐름이면_APPROVED_새_흐름_디자이너_없음이면_SUBMITTED_FINAL_APPROVAL() throws Exception {
        orgOff();
        String oldBid = "bc-fo-bd-" + k;
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", oldBid, INST);
        taskOn(oldBid, "영업", "2차완료", "1대리");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)", oldBid, SALES, LEAD, NOW);
        task("영업", "2차완료", "1대리");
        JsonNode old = boardRow(SALES, oldBid);
        assertNotNull(old);
        assertEquals("APPROVED", stageOf(old, "영업"));
        assertFalse(old.toString(), "FINAL_APPROVAL".equals(old.path("wait_on").asText()));
        JsonNode neu = boardRow(SALES, bid);
        assertNotNull(neu);
        assertEquals("SUBMITTED", stageOf(neu, "영업"));
        assertEquals("FINAL_APPROVAL", neu.path("wait_on").asText());
    }

    // ── qa 공백 2 — complete 는 건 번호 없이 새 흐름 건을 완료하지 않는다 ─────────

    @Test
    public void complete_건_번호_없이_부르면_새_흐름_건은_409_옛_흐름_건은_통과() throws Exception {
        orgOff();
        dsAssign(DESIGNER, 1);
        task("영업", "2차완료", "1대리");
        String d = task("디자이너", "작성중", DESIGNER);
        SysUser me = users.selectByEmpNo(DESIGNER);
        try {
            design.complete(me, Actor.claimed(DESIGNER), BoardUiIds.unknown(), d, null);
            fail("목표 건은 건 번호 없이 완료할 수 없다");
        } catch (ApiException e) {
            assertEquals(409, e.getStatus());
        }
        assertEquals("작성중", statusOf(d));
        String oldBid = "bc-fo-c-" + k;
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", oldBid, INST);
        taskOn(oldBid, "영업", "2차완료", "1대리");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)", oldBid, SALES, LEAD, NOW);
        String od = taskOn(oldBid, "디자이너", "작성중", DESIGNER);
        design.complete(me, Actor.claimed(DESIGNER), BoardUiIds.unknown(), od, null);
        assertEquals("1차완료", statusOf(od));
    }

    // ── security N1·N2 ────────────────────────────────────────────────

    @Test
    public void N1_다른_디자이너는_활성_배정이_없으면_열기와_완료가_409() throws Exception {
        dsAssign("1625983", 1);   // 다른 디자이너만 배정
        task("영업", "2차완료", "1대리");
        MvcResult o = openDesign(DESIGNER);
        assertEquals(body(o), 409, status(o));
        assertEquals("DESIGNER_NOT_ASSIGNED", code(o));
        String d = task("디자이너", "작성중", DESIGNER);
        MvcResult c = completeDesign(d, DESIGNER);
        assertEquals(body(c), 409, status(c));
        assertEquals("DESIGNER_NOT_ASSIGNED", code(c));
    }

    @Test
    public void N2_조직_범위_밖_건은_다른_409보다_먼저_404() throws Exception {
        caseDept("D_INST_BIZ");
        task("영업", "최종완료", "1대리");   // 범위 안이면 PROPOSAL_FINAL_CONFIRMED 409 가 될 건
        dsAssign(DESIGNER, 1);
        MvcResult r = openDesign(DESIGNER);   // 디자이너 7130526 = 기관영업부 소속
        assertEquals(body(r), 404, status(r));
    }

    // ── qa 공백 6 — 팀 변경 막기·designer_block_cd ───────────────────────

    @Test
    public void C4_팀_변경_요청도_영업_최종본_결재_중이면_409_designer_block_cd가_내려간다() throws Exception {
        MvcResult none = getAs("/bidcases/" + bid + "/proposal-assignees", SALES);
        assertEquals(body(none), 200, status(none));
        assertTrue(body(none), json(none).path("designer_block_cd").isNull());
        task("영업", "1차완료", "1대리");
        MvcResult blocked = getAs("/bidcases/" + bid + "/proposal-assignees", SALES);
        assertEquals("SALES_FINAL_IN_REVIEW", json(blocked).path("designer_block_cd").asText());
        MvcResult r = postJ("/bidcases/" + bid + "/proposal-team/changes", SALES,
                "{\"dept_cd\":\"DS\",\"add_emp_nos\":[\"" + DESIGNER + "\"],\"remove_emp_nos\":[],\"reason\":\"보강\"}");
        assertEquals(body(r), 409, status(r));
        assertEquals("SALES_FINAL_IN_REVIEW", code(r));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID=? AND KIND_CD='DS'", bid));
    }

    // ── R3 — 영업 확정 건도 확정본 결재 시각이 나온다 ───────────────────────

    @Test
    public void R3_영업_최종완료_TASK_FINAL_기록이_확정본_결재_시각으로_읽힌다() throws Exception {
        jdbc.update("INSERT INTO BID_PREP_ACT (BID_CASE_ID, ACTION_CD, OUTCOME, STATE_CD, SCREEN_ID, BUTTON_ID, TASK_CD, LOGGED_AT) VALUES (?,?,?,?,?,?,?,?)",
                bid, "TASK_FINAL", "OK", "IN_PROGRESS", "TASK_BOARD", "TASK_FINAL", "TEAM_SALES", LOGGED);
        assertEquals(LOGGED, preps.selectProposalFinalAt(bid));
        // 이력 목록·상세의 final_on 은 이 값에 PrepBoardService.kstDate 를 씌운 것이다(CaseHistoryService 329·393·432)
    }
}
