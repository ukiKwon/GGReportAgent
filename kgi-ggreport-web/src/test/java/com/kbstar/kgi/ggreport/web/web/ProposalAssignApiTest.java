package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import org.junit.After;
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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 092 제안서 담당자 배정(결재형)·구간 열람 요청 1단계 — 결재자 해석(전산팀원=전산팀장, 전산팀장=직속 상위 부장, 디자이너=영업팀장), 지정 결재자 본인만 승인,
 * LEAD_SELF 즉시 반영, 건너뛰기, 반려·취소, 해제 연쇄, 퇴직 연쇄. 준비는 ItAssignApiTest 와 같다(L01 가상 시드, 스위치 켬, 건 A 진행 중).
 * 등장인물: 1대리 3918264(담당 영업)·강팀장 5047192(영업팀장, 담당 아님, 디자이너·영업팀원의 팀장)·5대리 4482971(IT)·6과장 6295038(같은 팀 IT 팀장)·
 * 19부부장 8892046(다른 IT 팀장)·18부장 6731049(IT 부서 부장)·4사원 7130526·3부장 2674805(영업부장)·마스터 8203417(관리자).
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class ProposalAssignApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String IT = "4482971";
    private static final String IT_LEAD = "6295038";
    private static final String IT_LEAD_OTHER = "8892046";
    private static final String IT_HEAD = "6731049";
    private static final String DESIGNER = "7130526";
    private static final String ADMIN = "8203417";
    private static final String INST = "nowon";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private BidTargetSettings settings;
    @Autowired private com.kbstar.kgi.ggreport.web.service.ProposalTeamTaskSync taskSync;
    private final ObjectMapper om = new ObjectMapper();

    private String bid;

    @Before
    public void 준비() throws Exception {
        TestGoals.seedThisYear(jdbc, INST);
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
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

    @After
    public void 스위치_복원() {
        settings.setApprovalSkip(false);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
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

    private MvcResult requestAssign(String actor, String target, String extra) throws Exception {
        return postJson("/bidcases/" + bid + "/proposal-assignees/requests", actor,
                "{\"emp_no\":\"" + target + "\"" + (extra == null ? "" : "," + extra) + "}");
    }

    private long created(MvcResult r) throws Exception {
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        return json(r).path("req_id").asLong();
    }

    private MvcResult decide(long id, String emp, String decision) throws Exception {
        return postJson("/approval-requests/" + id + "/decide", emp,
                "{\"decision\":\"" + decision + "\",\"comment\":\"" + ("REJECT".equals(decision) ? "비밀사유" : "") + "\"}");
    }

    private int activeRows(String emp) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID = ? AND EMP_NO = ? AND ACTIVE_YN = 1",
                Integer.class, bid, emp).intValue();
    }

    private String reqCol(long id, String col) {
        return jdbc.queryForObject("SELECT " + col + " FROM BID_PROPOSAL_REQ WHERE REQ_ID = ?", String.class, id);
    }

    private void assignDone(String target, String approver) throws Exception {
        long id = created(requestAssign(SALES, target, null));
        assertEquals(200, decide(id, approver, "APPROVE").getResponse().getStatus());
    }

    // ── 배정 ─────────────────────────────────────────────────────────

    @Test
    public void 전산팀원은_그_팀_전산팀장이_결재하고_지정_결재자_밖은_403() throws Exception {
        long id = created(requestAssign(SALES, IT, "\"reason\":\"급한 건\""));
        assertEquals(IT_LEAD, reqCol(id, "APPROVER_EMP_NO"));
        assertEquals("PENDING", reqCol(id, "STATUS_CD"));
        assertEquals(0, activeRows(IT));
        assertEquals(403, decide(id, IT_LEAD_OTHER, "APPROVE").getResponse().getStatus());
        assertEquals(403, decide(id, HEAD, "APPROVE").getResponse().getStatus());
        assertEquals(403, decide(id, SALES, "APPROVE").getResponse().getStatus());   // 요청자 본인
        assertEquals(409, requestAssign(SALES, IT, null).getResponse().getStatus());   // PROPOSAL_REQ_PENDING
        assertEquals(200, decide(id, IT_LEAD, "APPROVE").getResponse().getStatus());
        assertEquals(1, activeRows(IT));
        assertEquals("IT", jdbc.queryForObject("SELECT KIND_CD FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID = ? AND EMP_NO = ?", String.class, bid, IT));
        assertEquals(Long.valueOf(id), jdbc.queryForObject("SELECT REQ_ID FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID = ? AND EMP_NO = ?", Long.class, bid, IT));
        assertEquals("APPROVED", reqCol(id, "STATUS_CD"));
        assertNull(reqCol(id, "OPEN_KEY"));
        assertEquals(409, requestAssign(SALES, IT, null).getResponse().getStatus());   // ASSIGNED_ALREADY
    }

    @Test
    public void 전산팀장_대상은_직속_상위_부장이_결재한다() throws Exception {
        long id = created(requestAssign(SALES, IT_LEAD, null));
        assertEquals(IT_HEAD, reqCol(id, "APPROVER_EMP_NO"));
        assertEquals(403, decide(id, IT_LEAD_OTHER, "APPROVE").getResponse().getStatus());   // 다른 전산팀장(같은 직급)은 결재자가 아니다
        assertEquals(200, decide(id, IT_HEAD, "APPROVE").getResponse().getStatus());
        assertEquals(1, activeRows(IT_LEAD));
    }

    @Test
    public void 디자이너는_소속_영업팀장이_결재하고_그_팀장이_요청하면_바로_반영된다() throws Exception {
        long id = created(requestAssign(SALES, DESIGNER, null));
        assertEquals(LEAD, reqCol(id, "APPROVER_EMP_NO"));
        assertEquals(200, decide(id, LEAD, "APPROVE").getResponse().getStatus());
        assertEquals("DS", jdbc.queryForObject("SELECT KIND_CD FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID = ? AND EMP_NO = ?", String.class, bid, DESIGNER));
        assertEquals(200, deleteAs("/bidcases/" + bid + "/proposal-assignees/" + DESIGNER, SALES).getResponse().getStatus());
        // 팀장 본인 요청 = LEAD_SELF(결재 행 없음). skip 은 스위치 꺼짐이면 403 APPROVAL_SKIP_OFF(먼저 검사), 켜짐이면 400 APPROVAL_SKIP_NOT_NEEDED
        MvcResult off = requestAssign(LEAD, DESIGNER, "\"skip_approval\":true");
        assertEquals(off.getResponse().getContentAsString(), 403, off.getResponse().getStatus());
        assertEquals("APPROVAL_SKIP_OFF", json(off).path("detail").path("code").asText());
        settings.setApprovalSkip(true);   // @After 가 false 로 되돌린다
        MvcResult skip = requestAssign(LEAD, DESIGNER, "\"skip_approval\":true");
        assertEquals(skip.getResponse().getContentAsString(), 400, skip.getResponse().getStatus());
        assertEquals("APPROVAL_SKIP_NOT_NEEDED", json(skip).path("detail").path("code").asText());
        assertEquals(0, activeRows(DESIGNER));
        settings.setApprovalSkip(false);
        MvcResult direct = requestAssign(LEAD, DESIGNER, null);
        assertEquals(direct.getResponse().getContentAsString(), 201, direct.getResponse().getStatus());
        assertEquals("DIRECT", json(direct).path("mode").asText());
        assertEquals(1, activeRows(DESIGNER));
        java.util.List<String> causes = jdbc.queryForList("SELECT CAUSE_CD FROM BID_IT_ASSIGN_LOG WHERE BID_CASE_ID = ? AND ACTION_CD = 'DS_ASSIGN' AND TARGET_EMP_NO = ? ORDER BY LOG_ID",
                String.class, bid, DESIGNER);
        assertEquals("LEAD_SELF", causes.get(causes.size() - 1));
    }

    @Test
    public void 비개설_사람은_404_관심_건은_막힌다() throws Exception {
        assertEquals(404, requestAssign(IT, IT, null).getResponse().getStatus());
        assertEquals(404, requestAssign(HEAD, IT, null).getResponse().getStatus());
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH', ORIGIN_EMP_NO = ? WHERE BID_CASE_ID = ?", SALES, bid);
        flushCache();
        assertEquals(409, requestAssign(SALES, IT, null).getResponse().getStatus());   // ♥ 내부자 WATCH_APPROVAL_BLOCKED
        assertEquals(404, requestAssign(IT, IT, null).getResponse().getStatus());
    }

    // ── 건너뛰기 ─────────────────────────────────────────────────────

    @Test
    public void 열람_건너뛰기도_요청자에게_결재결과_보낸_사람은_결재자() throws Exception {
        assignDone(IT, IT_LEAD);
        settings.setApprovalSkip(true);
        MvcResult v = postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"PREP\",\"skip_approval\":true}");
        assertEquals(v.getResponse().getContentAsString(), 201, v.getResponse().getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND KIND = '결재결과' AND CONTENT LIKE '%(시연 자동 승인).'"
                + " AND SENDER = (SELECT NAME FROM USERS WHERE EMP_NO = ?)", Integer.class, IT, LEAD).intValue());
    }

    @Test
    public void 스위치_꺼짐이면_skip은_403_켜짐이면_자동_승인_쪽지는_실제_승인과_같다() throws Exception {
        assertEquals(403, requestAssign(SALES, IT, "\"skip_approval\":true").getResponse().getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM BID_PROPOSAL_REQ", Integer.class).intValue());
        settings.setApprovalSkip(true);
        MvcResult r = requestAssign(SALES, IT, "\"skip_approval\":true");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        assertEquals("AUTO", json(r).path("mode").asText());
        long id = json(r).path("req_id").asLong();
        assertEquals(1, activeRows(IT));
        assertEquals("DEMO_SKIP", reqCol(id, "CLOSE_CAUSE_CD"));
        // 사용자 12-07 — 처리자·이력·감사 행위자 = 그 건의 실제 결재자(IT 대상의 팀장), 누른 사람(요청자) = 요청 이력
        assertEquals(IT_LEAD, jdbc.queryForObject("SELECT ACTED_BY FROM APPROVAL_STEP WHERE REQ_ID = ?", String.class, id));
        // 12-11 사용자 — 대상(IT)에게 배정 쪽지(보낸 사람 = 요청자), 요청자에게 결재결과(보낸 사람 = 대신 처리된 IT_LEAD, 끝에 시연 표시). 결재자 본인은 없다
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND KIND = '사전준비알림' AND CONTENT LIKE '[IT 배정]%'", Integer.class, IT).intValue());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ?", Integer.class, IT_LEAD).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT = ? AND KIND = '결재결과' AND CONTENT LIKE '%(시연 자동 승인).'"
                + " AND SENDER = (SELECT NAME FROM USERS WHERE EMP_NO = ?)", Integer.class, SALES, IT_LEAD).intValue());
        assertEquals(0, jdbc.queryForObject("SELECT EMP_VERIFIED FROM BID_IT_ASSIGN_LOG WHERE REQ_ID = ? AND ACTION_CD = 'IT_ASSIGN'", Integer.class, id).intValue());
        assertEquals(IT_LEAD, jdbc.queryForObject("SELECT ACTOR_EMP_NO FROM BID_IT_ASSIGN_LOG WHERE REQ_ID = ? AND ACTION_CD = 'IT_ASSIGN'", String.class, id));
        assertEquals(SALES, jdbc.queryForObject("SELECT ACTOR_EMP_NO FROM BID_IT_ASSIGN_LOG WHERE REQ_ID = ? AND ACTION_CD = 'PA_REQUEST'", String.class, id));
        assertEquals(SALES, jdbc.queryForObject("SELECT ASSIGNED_BY FROM BID_IT_ASSIGNMENT WHERE BID_CASE_ID = ? AND EMP_NO = ?", String.class, bid, IT));
        java.util.Map<String, Object> aud = jdbc.queryForMap("SELECT ACTOR_EMP_NO, EMP_VERIFIED FROM BID_PREP_ACT WHERE BID_CASE_ID = ? AND ACTION_CD = 'IT_ASSIGN' AND TASK_CD = 'DEMO_SKIP'", bid);
        assertEquals(IT_LEAD, aud.get("ACTOR_EMP_NO"));
        assertEquals(0, ((Number) aud.get("EMP_VERIFIED")).intValue());
        // 앞선 403 시도가 남긴 DENIED 행이 함께 있어 OUTCOME='OK'(성공한 상신)만 센다 — 요청자 SALES 만 1건, 결재자 행은 없다
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID = ? AND ACTION_CD = 'PA_REQUEST' AND OUTCOME = 'OK' AND ACTOR_EMP_NO = ?", Integer.class, bid, SALES).intValue());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID = ? AND ACTION_CD = 'PA_REQUEST' AND OUTCOME = 'OK' AND ACTOR_EMP_NO <> ?", Integer.class, bid, SALES).intValue());
        assertTrue(json(r).path("request").path("auto_approved").asBoolean());
    }

    // ── 반려·취소 ────────────────────────────────────────────────────

    @Test
    public void 반려하면_열린_키가_풀려_다시_요청되고_쪽지에_사유가_없다() throws Exception {
        long id = created(requestAssign(SALES, IT, null));
        assertEquals(200, decide(id, IT_LEAD, "REJECT").getResponse().getStatus());
        assertEquals("REJECTED", reqCol(id, "STATUS_CD"));
        assertNull(reqCol(id, "OPEN_KEY"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE CONTENT LIKE '%비밀사유%'", Integer.class).intValue());
        long id2 = created(requestAssign(SALES, IT, null));
        MvcResult c = postJson("/approval-requests/" + id2 + "/cancel", SALES, "{}");
        assertEquals(c.getResponse().getContentAsString(), 200, c.getResponse().getStatus());
        assertEquals("CANCELLED", reqCol(id2, "STATUS_CD"));
        assertNull(reqCol(id2, "OPEN_KEY"));
        assertEquals(403, postJson("/approval-requests/" + id2 + "/cancel", ADMIN, "{}").getResponse().getStatus());
    }

    // ── 해제·열람 요청 연쇄 ──────────────────────────────────────────

    @Test
    public void 열람_요청_허가는_배정_해제와_함께_거둬진다() throws Exception {
        assignDone(IT, IT_LEAD);
        MvcResult v = postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"PREP\"}");
        long vid = created(v);
        assertEquals(LEAD, reqCol(vid, "APPROVER_EMP_NO"));
        assertEquals(409, postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"PREP\"}").getResponse().getStatus());
        assertEquals(400, postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"X\"}").getResponse().getStatus());
        assertEquals(404, postJson("/bidcases/" + bid + "/view-requests", IT_LEAD_OTHER, "{\"section_cd\":\"PREP\"}").getResponse().getStatus());
        assertEquals(403, decide(vid, SALES, "APPROVE").getResponse().getStatus());
        assertEquals(200, decide(vid, LEAD, "APPROVE").getResponse().getStatus());
        assertEquals("APPROVED", reqCol(vid, "STATUS_CD"));
        long after = created(postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"AFTER\"}"));
        // 대상의 현재 팀장(전산팀장 6과장)도 해제할 수 있다 — 개설 팀이 아닌 결재자
        assertEquals(200, deleteAs("/bidcases/" + bid + "/proposal-assignees/" + IT, IT_LEAD).getResponse().getStatus());
        assertEquals("REVOKED", reqCol(vid, "STATUS_CD"));
        assertNull(reqCol(vid, "OPEN_KEY"));
        assertEquals("CANCELLED", reqCol(after, "STATUS_CD"));
        assertEquals("ASSIGN_GONE", reqCol(after, "CLOSE_CAUSE_CD"));
        assertEquals("TARGET_LEAD", jdbc.queryForObject("SELECT CAUSE_CD FROM BID_IT_ASSIGN_LOG WHERE BID_CASE_ID = ? AND ACTION_CD = 'IT_RELEASE'", String.class, bid));
        assertEquals(404, postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"PREP\"}").getResponse().getStatus());
    }

    @Test
    public void 결재자가_퇴직하면_진행_중_요청이_취소된다() throws Exception {
        long id = created(requestAssign(SALES, IT, null));
        assertEquals(200, putJson("/sysadmin/users/" + IT_LEAD + "/status", ADMIN, "{\"status\":\"RETIRED\"}").getResponse().getStatus());
        assertEquals("CANCELLED", reqCol(id, "STATUS_CD"));
        assertEquals("APPROVER_GONE", reqCol(id, "CLOSE_CAUSE_CD"));
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id));
    }

    @Test
    public void 감사와_쪽지_제목에_사번과_사유가_없다() throws Exception {
        long id = created(requestAssign(SALES, IT, "\"reason\":\"비밀사유\""));
        String title = jdbc.queryForObject("SELECT TITLE FROM APPROVAL_REQUEST WHERE REQ_ID = ?", String.class, id);
        assertFalse(title.contains(IT) || title.contains("비밀사유"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM NOTIFICATIONS WHERE CONTENT LIKE '%비밀사유%' OR CONTENT LIKE ?", Integer.class, "%" + IT + "%").intValue());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM BID_PROPOSAL_REQ WHERE OPEN_KEY LIKE '%비밀사유%'", Integer.class).intValue());
    }

    // ── 2단계: 읽기 API (access · proposal-workspace · me/proposal-cases) ──

    /** null 값이 JSON null 로 오든 키가 생략되든(서버의 null 직렬화 설정에 따라) 같게 본다. */
    private static boolean nullish(JsonNode n) {
        return n == null || n.isNull() || n.isMissingNode();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    @Test
    public void access_배정된_전산팀원은_제안서_WRITE_나머지_NONE_담당_영업은_전부_WRITE() throws Exception {
        assignDone(IT, IT_LEAD);
        MvcResult r = getAs("/bidcases/" + bid + "/access", IT);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode a = json(r).path("access");
        assertEquals(bid, json(r).path("bid_case_id").asText());
        assertEquals("PROPOSAL_ASSIGNEE", a.path("basis").asText());
        assertEquals("NONE", a.path("sections").path("prep").asText());
        assertEquals("WRITE", a.path("sections").path("proposal").asText());
        assertEquals("NONE", a.path("sections").path("after").asText());
        assertEquals("NONE", a.path("view_requests").path("prep").path("status").asText());
        assertTrue(a.path("view_requests").path("prep").path("can_request").asBoolean());
        assertTrue(a.path("view_requests").path("prep").path("approver_name").isTextual());   // 결재자 = 그 건 영업팀장(이름만, 사번 없음)
        assertFalse(a.path("proposal_assign").path("enabled").asBoolean());   // 전산팀원은 개설 팀이 아니다
        assertEquals("NOT_OPENING_TEAM", a.path("proposal_assign").path("reason").asText());

        JsonNode s = json(getAs("/bidcases/" + bid + "/access", SALES)).path("access");
        assertEquals("SALES_ASSIGNEE", s.path("basis").asText());
        assertEquals("WRITE", s.path("sections").path("prep").asText());
        assertEquals("WRITE", s.path("sections").path("after").asText());
        assertTrue(nullish(s.path("view_requests")));
        assertTrue(s.path("proposal_assign").path("enabled").asBoolean());
        assertTrue(nullish(s.path("proposal_assign").path("reason")));

        assertEquals(404, getAs("/bidcases/" + bid + "/access", IT_LEAD_OTHER).getResponse().getStatus());   // 관계없는 사람
        assertEquals(404, getAs("/bidcases/NO-SUCH-CASE/access", SALES).getResponse().getStatus());
    }

    @Test
    public void access_배정된_담당자는_200_관계없는_계정과_없는_id와_형식_틀린_id는_500이_아니라_404() throws Exception {
        assignDone(IT, IT_LEAD);
        MvcResult r = getAs("/bidcases/" + bid + "/access", IT);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals("PROPOSAL_ASSIGNEE", json(r).path("access").path("basis").asText());
        assertEquals(404, getAs("/bidcases/" + bid + "/access", IT_LEAD_OTHER).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/NO-SUCH-CASE/access", IT).getResponse().getStatus());
        StringBuilder longId = new StringBuilder();
        for (int i = 0; i < 70; i++) {
            longId.append('x');
        }
        assertEquals(404, getAs("/bidcases/" + longId + "/access", IT).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/bad%20id!/access", IT).getResponse().getStatus());
    }

    @Test
    public void access_관심_건은_내부자만_200이고_배정은_WATCH_CASE로_막힌다() throws Exception {
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH', ORIGIN_EMP_NO = ? WHERE BID_CASE_ID = ?", SALES, bid);
        flushCache();
        MvcResult r = getAs("/bidcases/" + bid + "/access", SALES);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode pa = json(r).path("access").path("proposal_assign");
        assertFalse(pa.path("enabled").asBoolean());
        assertEquals("WATCH_CASE", pa.path("reason").asText());
        assertEquals(404, getAs("/bidcases/" + bid + "/access", IT_LEAD_OTHER).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/" + bid + "/access", LEAD).getResponse().getStatus());   // 관심 건은 영업팀장도 ♥ 내부자가 아니면 404
    }

    @Test
    public void access_영업부장은_세_구간_모두_READ() throws Exception {
        MvcResult r = getAs("/bidcases/" + bid + "/access", HEAD);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode sec = json(r).path("access").path("sections");
        assertEquals("READ", sec.path("prep").asText());
        assertEquals("READ", sec.path("proposal").asText());
        assertEquals("READ", sec.path("after").asText());
        assertTrue(nullish(json(r).path("access").path("view_requests")));
        assertFalse(json(r).path("access").path("proposal_assign").path("enabled").asBoolean());
    }

    @Test
    public void workspace_제안서_구간만_오고_NONE_구간_키는_아예_없다() throws Exception {
        assignDone(IT, IT_LEAD);
        MvcResult r = getAs("/bidcases/" + bid + "/proposal-workspace", IT);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode w = json(r);
        assertFalse(w.has("prep"));
        assertFalse(w.has("after"));
        assertTrue(w.has("proposal"));
        assertEquals("PROPOSAL", w.path("proposal").path("section_cd").asText());
        String body = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
        for (String forbidden : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD_AUDIT", "NOTICE_CHECK", "RESULT", "PRIORITY_NEGO", "CEREMONY", "AFTER_CARE"}) {
            assertFalse(forbidden, body.contains(forbidden));
        }
        boolean presentDocWritable = false, monitorWritable = true;
        for (JsonNode c : w.path("proposal").path("cells")) {
            if ("PRESENT_DOC".equals(c.path("col_cd").asText())) {
                presentDocWritable = c.path("writable").asBoolean();
            }
            if ("SUBMIT_MONITOR".equals(c.path("col_cd").asText())) {
                monitorWritable = c.path("writable").asBoolean();
            }
        }
        assertFalse(presentDocWritable);   // 사용자 12-07: 담당자는 제안서 작성 구간 읽기만
        assertFalse(monitorWritable);
        assertTrue(w.path("proposal").path("plans").isArray());
        // 사번·행위자 이름 열은 싣지 않는다
        assertFalse(body.contains(IT) || body.contains(SALES));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID = ? AND ACTION_CD = 'PW_VIEW' AND OUTCOME = 'OK'",
                Integer.class, bid).intValue());
        // 제안서 담당자가 아니면 404 — 담당 영업·관계없는 사람 모두
        assertEquals(404, getAs("/bidcases/" + bid + "/proposal-workspace", SALES).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/" + bid + "/proposal-workspace", IT_LEAD_OTHER).getResponse().getStatus());
    }

    @Test
    public void workspace_허가받은_구간의_칸만_더해진다() throws Exception {
        assignDone(IT, IT_LEAD);
        // 1구간(PREP) — 영업팀장 승인으로 허가
        long vid = created(postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"PREP\"}"));
        JsonNode pending = json(getAs("/bidcases/" + bid + "/access", IT)).path("access").path("view_requests").path("prep");
        assertEquals("PENDING", pending.path("status").asText());
        assertEquals(vid, pending.path("req_id").asLong());
        assertFalse(pending.path("can_request").asBoolean());
        assertEquals(200, decide(vid, LEAD, "APPROVE").getResponse().getStatus());
        JsonNode w = json(getAs("/bidcases/" + bid + "/proposal-workspace", IT));
        assertTrue(w.has("prep"));
        assertFalse(w.has("after"));
        assertEquals("PREP", w.path("prep").path("section_cd").asText());
        assertFalse(w.path("prep").has("plans"));
        assertEquals("READ", w.path("access").path("sections").path("prep").asText());
        assertEquals("NONE", w.path("access").path("sections").path("after").asText());
        assertEquals("APPROVED", w.path("access").path("view_requests").path("prep").path("status").asText());
        // 3구간(AFTER) — 시연 건너뛰기(켜짐)로 허가
        settings.setApprovalSkip(true);
        MvcResult skip = postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"AFTER\",\"skip_approval\":true}");
        assertEquals(skip.getResponse().getContentAsString(), 201, skip.getResponse().getStatus());
        JsonNode w2 = json(getAs("/bidcases/" + bid + "/proposal-workspace", IT));
        assertTrue(w2.has("prep"));
        assertTrue(w2.has("after"));
        assertEquals("AFTER", w2.path("after").path("section_cd").asText());
        assertEquals("READ", w2.path("access").path("sections").path("after").asText());
        // 배정을 풀면 허가도 거둬져 404
        assertEquals(200, deleteAs("/bidcases/" + bid + "/proposal-assignees/" + IT, SALES).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/" + bid + "/proposal-workspace", IT).getResponse().getStatus());
    }

    @Test
    public void 공고가_없으면_내_담당_건의_제출_마감은_수기_마감일이다() throws Exception {
        String due = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).plusDays(9).toString();
        MvcResult saved = putJson("/bidcases/" + bid + "/prep/plan-dates/FINAL_SUBMIT_DUE", SALES, "{\"plan_date\":\"" + due + "\",\"base_rev\":0}");
        assertEquals(saved.getResponse().getContentAsString(), 200, saved.getResponse().getStatus());
        assignDone(IT, IT_LEAD);
        assertEquals(due, json(getAs("/me/proposal-cases", IT)).path("items").get(0).path("proposal_due_date").asText());
    }

    private JsonNode todayLineOf(String emp) throws Exception {
        MvcResult r = mockMvc.perform(get("/me/today-tasks").header("X-Emp-No", emp)).andReturn();
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        for (JsonNode n : json(r).path("items")) { if (bid.equals(n.path("bid_case_id").asText())) { return n; } }
        return null;
    }

    @Test
    public void 오늘_할_일_전산_줄은_제안서_작성기한이_있으면_그_날짜_PROPOSAL이고_없으면_공고_마감_PROPOSAL_SUBMIT이다() throws Exception {
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        String notice = today.plusDays(9).toString();
        String own = today.plusDays(5).toString();
        MvcResult saved = putJson("/bidcases/" + bid + "/prep/plan-dates/FINAL_SUBMIT_DUE", SALES, "{\"plan_date\":\"" + notice + "\",\"base_rev\":0}");
        assertEquals(saved.getResponse().getContentAsString(), 200, saved.getResponse().getStatus());
        assignDone(IT, IT_LEAD);
        JsonNode before = todayLineOf(IT);
        assertTrue("전산 줄이 있다", before != null);
        assertEquals(notice, before.path("date").asText());
        assertEquals("PROPOSAL_SUBMIT", before.path("date_ms").asText());
        MvcResult own1 = putJson("/bidcases/" + bid + "/prep/plan-dates/PROPOSAL", SALES, "{\"plan_date\":\"" + own + "\",\"base_rev\":0}");
        assertEquals(own1.getResponse().getContentAsString(), 200, own1.getResponse().getStatus());
        flushCache();   // 1차 캐시·건 캐시 비움
        JsonNode after = todayLineOf(IT);
        assertTrue(after != null);
        assertEquals(own, after.path("date").asText());
        assertEquals("PROPOSAL", after.path("date_ms").asText());
    }

    @Test
    public void 내_제안서_담당_건_목록은_담당자만_채워진다() throws Exception {
        assertEquals(0, json(getAs("/me/proposal-cases", IT)).path("items").size());
        assignDone(IT, IT_LEAD);
        MvcResult r = getAs("/me/proposal-cases", IT);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode items = json(r).path("items");
        assertEquals(1, items.size());
        assertEquals(bid, items.get(0).path("bid_case_id").asText());
        assertEquals("IT", items.get(0).path("kind_cd").asText());
        assertEquals("GOAL", items.get(0).path("origin_cd").asText());
        assertTrue(items.get(0).path("institution_name").isTextual());
        assertEquals(INST, items.get(0).path("institution_id").asText());
        assertTrue(items.get(0).has("proposal_due_date") || nullish(items.get(0).path("proposal_due_date")));   // 공고 마감일이 없으면 null(키 생략 가능)
        assertEquals("WRITE", items.get(0).path("access").path("sections").path("proposal").asText());
        assertEquals("NONE", items.get(0).path("access").path("sections").path("prep").asText());
        assertEquals(0, json(getAs("/me/proposal-cases", SALES)).path("items").size());
        assertEquals(200, getAs("/me/it-cases", IT).getResponse().getStatus());   // 기존 끝점은 그대로
    }

    @Test
    public void 배정_현황은_pending에_사번과_can_release를_싣고_assignees에도_can_release를_싣는다() throws Exception {
        assignDone(IT, IT_LEAD);
        long id = created(requestAssign(SALES, DESIGNER, null));
        MvcResult r = getAs("/bidcases/" + bid + "/proposal-assignees", SALES);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode j = json(r);
        assertEquals(1, j.path("assignees").size());
        assertEquals(IT, j.path("assignees").get(0).path("emp_no").asText());
        assertTrue(j.path("assignees").get(0).path("can_release").asBoolean());   // 개설 팀
        assertEquals(1, j.path("pending").size());
        assertEquals(id, j.path("pending").get(0).path("req_id").asLong());
        assertEquals(DESIGNER, j.path("pending").get(0).path("emp_no").asText());
        assertTrue(j.path("pending").get(0).path("can_release").asBoolean());   // 요청자 본인
        // 요청자가 아닌 사람은 요청 취소 불가, 개설 팀이 아니면 해제 불가(대표·부장 읽기 범위가 열려 있을 때만 200)
        MvcResult h = getAs("/bidcases/" + bid + "/proposal-assignees", HEAD);
        if (h.getResponse().getStatus() == 200) {
            assertFalse(json(h).path("assignees").get(0).path("can_release").asBoolean());
            assertFalse(json(h).path("pending").get(0).path("can_release").asBoolean());
        }
        // 접근 이력 DETAIL 에는 사번이 없다
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ACCESS_LOG WHERE DETAIL LIKE ?", Integer.class, "%" + DESIGNER + "%").intValue());
    }

    // ── 12-11: 같은 부서에 몇 명이든(같은 사람 중복·상한만 막는다) ─────────────

    @Test
    public void 담당이_있는_부서에도_개설_팀이_더_붙이고_결재자는_대상의_팀장이다() throws Exception {
        assignDone(IT, IT_LEAD);
        long id = created(requestAssign(SALES, IT_LEAD, null));
        assertEquals(IT_HEAD, reqCol(id, "APPROVER_EMP_NO"));   // 제안팀 담당 변경 경로와 같은 결재자(전산팀장 → 직속 상위 부장)
        assertEquals(200, decide(id, IT_HEAD, "APPROVE").getResponse().getStatus());
        assertEquals(1, activeRows(IT));
        assertEquals(1, activeRows(IT_LEAD));
        assertEquals("ASSIGNED_ALREADY", json(requestAssign(SALES, IT_LEAD, null)).path("detail").path("code").asText());
    }

    @Test
    public void 같은_부서_여러_명을_연달아_요청하고_둘_다_승인된다_같은_사람은_409() throws Exception {
        long a = created(requestAssign(SALES, IT, null));
        long b = created(requestAssign(SALES, IT_LEAD, null));
        MvcResult same = requestAssign(SALES, IT, null);
        assertEquals(409, same.getResponse().getStatus());
        assertEquals("PROPOSAL_REQ_PENDING", json(same).path("detail").path("code").asText());
        assertEquals(200, decide(a, IT_LEAD, "APPROVE").getResponse().getStatus());
        assertEquals(200, decide(b, IT_HEAD, "APPROVE").getResponse().getStatus());   // 승인 때도 부서로 막지 않는다
        assertEquals(1, activeRows(IT));
        assertEquals(1, activeRows(IT_LEAD));
    }

    @Test
    public void 상한은_결재_중_요청까지_센다() throws Exception {
        for (int i = 1; i <= 9; i++) {   // 가상 사번 9명 활성 — 개수만 본다
            jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 'IT', 1, ?, ?)",
                    bid, "100000" + i, SALES, "2026-12-11T00:00:00+09:00");
        }
        created(requestAssign(SALES, IT, null));                  // 9 + 결재 중 1 = 10
        MvcResult over = requestAssign(SALES, DESIGNER, null);
        assertEquals(400, over.getResponse().getStatus());
        assertEquals("TOO_MANY_PROPOSAL_ASSIGNEES", json(over).path("detail").path("code").asText());
    }

    @Test
    public void 후보는_담당_있는_부서도_보여_주고_vacant_kinds는_빈_부서만() throws Exception {
        assignDone(IT, IT_LEAD);
        JsonNode j = json(getAs("/bidcases/" + bid + "/proposal-assignees", SALES));
        assertEquals(1, j.path("vacant_kinds").size());
        assertEquals("DS", j.path("vacant_kinds").get(0).asText());
        java.util.Set<String> cand = new java.util.HashSet<String>();
        for (JsonNode c : j.path("candidates")) {
            cand.add(c.path("emp_no").asText());
        }
        assertTrue(cand.contains(IT_LEAD));      // 같은 IT 부서도 후보
        assertTrue(cand.contains(DESIGNER));
        assertFalse(cand.contains(IT));          // 이미 배정된 사람은 빠진다
    }

    @Test
    public void 후보는_부서와_소속_표기만_더_싣고_개인정보는_늘지_않는다() throws Exception {
        JsonNode j = json(getAs("/bidcases/" + bid + "/proposal-assignees", SALES));
        assertTrue(j.path("candidates").size() > 0);
        java.util.Set<String> expect = new java.util.HashSet<String>(java.util.Arrays.asList(
                "emp_no", "name", "kind_cd", "org_label", "dept_cd", "dept_name", "approver_name", "approver_resolved"));
        for (JsonNode c : j.path("candidates")) {
            java.util.Set<String> got = new java.util.HashSet<String>();
            java.util.Iterator<String> it = c.fieldNames();
            while (it.hasNext()) { got.add(it.next()); }
            assertEquals(expect, got);
            if (!c.path("dept_name").isNull()) {
                assertTrue(c.path("org_label").asText().startsWith(c.path("dept_name").asText()));
                assertFalse(c.path("dept_cd").isNull());
            } else {
                assertTrue(c.path("dept_cd").isNull());
            }
        }
    }

    // ── 12-11 결함 ②: 디자이너 배정 반영 때 디자이너 작업 행 ──────────

    private int designerTasks() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID = ? AND TEAM = '디자이너'", Integer.class, bid).intValue();
    }

    @Test
    public void 디자이너_배정이_승인되면_디자이너_작업이_생기고_작업함_내_업무에_보인다() throws Exception {
        long id = created(requestAssign(SALES, DESIGNER, null));
        assertEquals(0, designerTasks());   // 승인 전에는 만들지 않는다
        assertEquals(200, decide(id, LEAD, "APPROVE").getResponse().getStatus());
        assertEquals(1, designerTasks());
        java.util.Map<String, Object> t = jdbc.queryForMap("SELECT TASK_ID, STATUS, ASSIGNEE FROM TASKS WHERE BID_CASE_ID = ? AND TEAM = '디자이너'", bid);
        assertEquals("대기", t.get("STATUS"));
        assertNull(t.get("ASSIGNEE"));
        MvcResult b = getAs("/tasks/board?scope=mine", DESIGNER);
        assertEquals(b.getResponse().getContentAsString(), 200, b.getResponse().getStatus());
        JsonNode items = json(b).path("items");
        assertEquals(1, items.size());
        assertEquals(t.get("TASK_ID"), items.get(0).path("task_id").asText());
        assertTrue(items.get(0).path("is_mine").asBoolean());
        assertEquals("WAITING", items.get(0).path("turn").asText());          // 이 준비에는 영업 작업이 없다 — DESIGN_PREREQ 선
        assertEquals("SALES_APPROVAL", items.get(0).path("wait_on").asText());
    }

    @Test
    public void 디자이너_배정_시연_건너뛰기도_실제_승인과_같이_작업을_만든다() throws Exception {
        settings.setApprovalSkip(true);
        MvcResult r = requestAssign(SALES, DESIGNER, "\"skip_approval\":true");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        assertEquals("AUTO", json(r).path("mode").asText());
        assertEquals(1, designerTasks());
    }

    @Test
    public void 다시_배정해도_디자이너_작업은_하나이고_전산_배정은_디자이너_작업을_만들지_않는다() throws Exception {
        assignDone(IT, IT_LEAD);
        assertEquals(0, designerTasks());
        assignDone(DESIGNER, LEAD);
        String first = jdbc.queryForObject("SELECT TASK_ID FROM TASKS WHERE BID_CASE_ID = ? AND TEAM = '디자이너'", String.class, bid);
        assertEquals(200, deleteAs("/bidcases/" + bid + "/proposal-assignees/" + DESIGNER, SALES).getResponse().getStatus());
        assertEquals(1, designerTasks());   // 해제해도 작업 행은 남는다
        MvcResult direct = requestAssign(LEAD, DESIGNER, null);   // 팀장 본인 = 즉시 반영
        assertEquals(direct.getResponse().getContentAsString(), 201, direct.getResponse().getStatus());
        assertEquals(1, designerTasks());
        assertEquals(first, jdbc.queryForObject("SELECT TASK_ID FROM TASKS WHERE BID_CASE_ID = ? AND TEAM = '디자이너'", String.class, bid));
    }

    @Test
    public void 디자이너_작업_자리는_목표_건_개설_뒤에만_만든다() throws Exception {
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CANCELLED' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        assertNull(taskSync.ensureDesignerTask(bid));
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'WRITING', ORIGIN_CD = 'WATCH', ORIGIN_EMP_NO = ? WHERE BID_CASE_ID = ?", SALES, bid);
        flushCache();
        assertNull(taskSync.ensureDesignerTask(bid));
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'GOAL' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        org.junit.Assert.assertNotNull(taskSync.ensureDesignerTask(bid));
        assertNull(taskSync.ensureDesignerTask(bid));   // 이미 있음
        assertEquals(1, designerTasks());
    }

    @Test
    public void secOf는_PrepSteps_순서로_구간을_가른다() {
        org.junit.Assert.assertEquals(com.kbstar.kgi.ggreport.web.service.ProposalAccess.Sec.PREP, com.kbstar.kgi.ggreport.web.service.ProposalAccess.secOf("BOARD_AUDIT"));
        org.junit.Assert.assertEquals(com.kbstar.kgi.ggreport.web.service.ProposalAccess.Sec.PREP, com.kbstar.kgi.ggreport.web.service.ProposalAccess.secOf("RATE_PRE"));
        org.junit.Assert.assertEquals(com.kbstar.kgi.ggreport.web.service.ProposalAccess.Sec.PROPOSAL, com.kbstar.kgi.ggreport.web.service.ProposalAccess.secOf("PROPOSAL"));
        org.junit.Assert.assertEquals(com.kbstar.kgi.ggreport.web.service.ProposalAccess.Sec.PROPOSAL, com.kbstar.kgi.ggreport.web.service.ProposalAccess.secOf("SUBMIT_MONITOR"));
        org.junit.Assert.assertEquals(com.kbstar.kgi.ggreport.web.service.ProposalAccess.Sec.PROPOSAL, com.kbstar.kgi.ggreport.web.service.ProposalAccess.secOf("PROPOSAL_SUBMIT"));
        org.junit.Assert.assertEquals(com.kbstar.kgi.ggreport.web.service.ProposalAccess.Sec.PROPOSAL, com.kbstar.kgi.ggreport.web.service.ProposalAccess.secOf("PT"));
        org.junit.Assert.assertEquals(com.kbstar.kgi.ggreport.web.service.ProposalAccess.Sec.AFTER, com.kbstar.kgi.ggreport.web.service.ProposalAccess.secOf("RESULT"));
        org.junit.Assert.assertEquals(com.kbstar.kgi.ggreport.web.service.ProposalAccess.Sec.AFTER, com.kbstar.kgi.ggreport.web.service.ProposalAccess.secOf("RATE_APPROVAL"));
        assertNull(com.kbstar.kgi.ggreport.web.service.ProposalAccess.secOf("NOPE"));
        assertNull(com.kbstar.kgi.ggreport.web.service.ProposalAccess.secOf(null));
    }
}
