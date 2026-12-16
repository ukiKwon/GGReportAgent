package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.PrepWatchSwitch;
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
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 140 C3'-2 — 관심(WATCH) 출처 제안 준비 건의 목표 전환(승인·바로 반영·옮기기) 시험.
 * 정본: handoff/agents/backend-dev/2026-12-06_2256_a88769f7.md '4. 테스트' G7~G21, handoff/agents/security/2026-12-06_2300_a83bb144.md 4절(G12c).
 * 영업 1대리 3918264(OWNER)·윤서준 3361829(ASSIGNEE). 기관 jongno(목표·관심 시드 없음). 결재자는 상신 응답의 첫 단계 결재자로 읽는다(팀 배치에 기대지 않는다).
 * 스위치(PrepWatchSwitch)는 시험 안에서만 켜고 @After 에서 null(강제 꺼짐 해제 전 기본)로 되돌린다.
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 *
 * 건너뛴 행: G12(다중 대상 켬 — 금고 칸 SLOT_PENDING 구분 3-B 는 보류라 아직 없음), G9b·G17·G18·G19·G20·G22·P2a(일부는 WatchBeginApiTest)·부장 save/move 409 변형.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class WatchGoalCarryApiTest {

    private static final String OWNER = "3918264";
    private static final String ASSIGNEE = "3361829";
    private static final String INST = "jongno";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    @Autowired private PrepWatchSwitch watchSwitch;
    @Autowired private BidTargetSettings settings;
    private final ObjectMapper om = new ObjectMapper();

    @Before
    public void 바탕() {
        openApproval.setForTest(false);
        watchSwitch.setForTest(Boolean.TRUE);
        settings.setApprovalRequired(true);
        settings.setApprovalSkip(false);
        settings.setMultiSubject(false);
        com.kbstar.kgi.ggreport.web.support.TestTeams.assignLocal(jdbc, OWNER, ASSIGNEE);   // 12-16 — 팀 미배정은 목표 지정 불가, jongno 는 지자체
    }

    @After
    public void 되돌리기() {
        openApproval.setForTest(false);
        watchSwitch.setForTest(null);   // 강제 꺼짐(기본)으로 — 다른 시험에 새지 않게
        settings.setApprovalRequired(true);
        settings.setApprovalSkip(false);
        settings.setMultiSubject(false);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private static int y() {
        return Integer.parseInt(Times.todayKst().substring(0, 4));
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String raw(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private MvcResult send(String emp, String path, String screen, String button, String body) throws Exception {
        MockHttpServletRequestBuilder b = post(path).contentType(MediaType.APPLICATION_JSON).content(body == null ? "" : body);
        if (emp != null) {
            b = b.header(Actor.HEADER, emp);
        }
        if (screen != null) {
            b = b.header("X-Screen-Id", screen);
        }
        if (button != null) {
            b = b.header("X-Button-Id", button);
        }
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult getAs(String emp, String url) throws Exception {
        MockHttpServletRequestBuilder b = get(url);
        if (emp != null) {
            b = b.header(Actor.HEADER, emp);
        }
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult change(String emp, String body) throws Exception {
        return send(emp, "/bid-targets/changes", "bid_board", "submit_target_change", body);
    }

    private MvcResult decide(String emp, long id, String decision, String comment) throws Exception {
        String body = "{\"decision\":\"" + decision + "\"" + (comment == null ? "" : ",\"comment\":\"" + comment + "\"") + "}";
        return send(emp, "/approval-requests/" + id + "/decide", "approvals_inbox", "APPROVE".equals(decision) ? "approve" : "reject", body);
    }

    private MvcResult begin(String emp) throws Exception {
        return send(emp, "/preps/watch/begin", "bid_board", "watch_prep", "{\"institution_id\":\"" + INST + "\"}");
    }

    private MvcResult heart(String emp) throws Exception {
        MvcResult r = mockMvc.perform(put("/institutions/" + INST + "/my-watch").header(Actor.HEADER, emp)
                .header("X-Screen-Id", "map_popover").header("X-Button-Id", "toggle_watch_heart")).andReturn();
        assertTrue(raw(r), status(r) == 200 || status(r) == 201);
        return r;
    }

    private MvcResult abort(String emp, String bid) throws Exception {
        return send(emp, "/bidcases/" + bid + "/prep/cancel", null, null, "{\"reason\":\"가상 중단\"}");
    }

    private static String addItem(int year, String aim) {
        return "{\"institution_id\":\"" + INST + "\",\"op_cd\":\"ADD\",\"tag_cd\":\"NEW\",\"target_year\":" + year
                + (aim == null ? "" : ",\"aim_rank_cd\":\"" + aim + "\"") + "}";
    }

    private static String toGoalItem(int no, int rev, int year) {
        return "{\"institution_id\":\"" + INST + "\",\"op_cd\":\"TO_GOAL\",\"target_no\":" + no + ",\"base_rev_no\":" + rev + ",\"target_year\":" + year + "}";
    }

    private static String req(String... items) {
        StringBuilder sb = new StringBuilder("{\"reason\":\"가상 사유\",\"items\":[");
        for (int i = 0; i < items.length; i++) {
            sb.append(i == 0 ? "" : ",").append(items[i]);
        }
        return sb.append("]}").toString();
    }

    /** 상신(200) — 요청 번호. */
    private long submit(String emp, String body) throws Exception {
        MvcResult r = change(emp, body);
        assertEquals(raw(r), 200, status(r));
        return json(r).path("request").path("req_id").asLong();
    }

    private String approverOf(String emp, long id) throws Exception {
        JsonNode card = findReq(emp, "mine", id);
        return card.path("steps").get(0).path("approver_emp_no").asText();
    }

    private JsonNode findReq(String emp, String box, long id) throws Exception {
        for (JsonNode it : json(getAs(emp, "/approval-requests?box=" + box)).path("items")) {
            if (it.path("req_id").asLong() == id) {
                return it;
            }
        }
        fail("결재 목록(" + box + ")에 요청이 없다: " + id);
        return null;
    }

    private String beginOk(String emp) throws Exception {
        MvcResult r = begin(emp);
        assertEquals(raw(r), 201, status(r));
        return json(r).path("bid_case_id").asText();
    }

    private String origin(String bid) {
        return jdbc.queryForObject("SELECT ORIGIN_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid);
    }

    private String state(String bid) {
        return jdbc.queryForObject("SELECT STATE_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid);
    }

    private static final String LATEST = " AND b.REV_NO=(SELECT MAX(n.REV_NO) FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID=b.INSTITUTION_ID AND n.TARGET_NO=b.TARGET_NO)";

    /** emp 의 살아 있는 ♥(각 번호의 최신 줄이 WATCH 인 것). */
    private List<Map<String, Object>> liveHearts(String emp) {
        return jdbc.queryForList("SELECT b.TARGET_NO, b.REV_NO, b.BID_CASE_ID FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.WATCH_EMP_NO=? AND b.KIND_CD='WATCH'"
                + LATEST + " ORDER BY b.TARGET_NO", INST, emp);
    }

    /** 최신 줄이 목표(GOAL)이고 이 건에 이어진 줄 수. */
    private int goalLinesOf(String bid) {
        return count("SELECT COUNT(*) FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.KIND_CD='GOAL' AND b.ACTION_CD<>'CANCEL' AND b.BID_CASE_ID=?" + LATEST, INST, bid);
    }

    private Map<String, Object> lastRow(int no) {
        return jdbc.queryForList("SELECT KIND_CD, BID_CASE_ID, TARGET_YEAR, REV_NO FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND TARGET_NO=? ORDER BY REV_NO DESC", INST, no).get(0);
    }

    private int heartNo(String emp) {
        List<Map<String, Object>> h = liveHearts(emp);
        assertEquals(1, h.size());
        return ((Number) h.get(0).get("TARGET_NO")).intValue();
    }

    private int heartRev(String emp) {
        return ((Number) liveHearts(emp).get(0).get("REV_NO")).intValue();
    }

    private int logCount(String bid, String event) {
        return count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD=?", bid, event);
    }

    private int actCount(String bid, String action) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME='OK'", bid, action);
    }

    private int notes(String emp, String prefix) {
        return count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=? AND CONTENT LIKE ?", emp, prefix + "%");
    }

    private void seedRow(int no, String kind, Integer year, String watchEmp) {
        jdbc.update("INSERT INTO INST_BID_TARGET (INSTITUTION_ID, TARGET_NO, REV_NO, ACTION_CD, KIND_CD, TARGET_YEAR, TAG_CD, MEMO, OWNER_EMP_NO, OWNER_NAME,"
                + " CANCEL_REASON_CD, CANCEL_REASON_ETC, EDITOR_EMP_NO, EDITOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, WATCH_EMP_NO)"
                + " VALUES (?,?,1,'SAVE',?,?,'NEW',NULL,NULL,NULL,NULL,NULL,'3918264','1대리',0,'bid_board','seed',1,'2026-11-18T00:00:00+09:00',?)",
                INST, no, kind, year, watchEmp);
    }

    /** 금고 방식(aim)이 있는 내 ♥ 1번을 JDBC 로 바로 넣는다(다중 대상 켬 시험용). */
    private void seedHeartWithAim(int no, String emp, String aim) {
        jdbc.update("INSERT INTO INST_BID_TARGET (INSTITUTION_ID, TARGET_NO, REV_NO, ACTION_CD, KIND_CD, TARGET_YEAR, TAG_CD, MEMO, OWNER_EMP_NO, OWNER_NAME,"
                + " CANCEL_REASON_CD, CANCEL_REASON_ETC, EDITOR_EMP_NO, EDITOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, WATCH_EMP_NO, AIM_RANK_CD)"
                + " VALUES (?,?,1,'SAVE','WATCH',NULL,'NEW',NULL,NULL,NULL,NULL,NULL,'3918264','1대리',0,'bid_board','seed',1,'2026-11-18T00:00:00+09:00',?,?)",
                INST, no, emp, aim);
    }

    /** 최신 줄을 복사해 REV+1 줄을 JDBC 로 더한다 — memoExpr·watchExpr 는 SQL 조각(상수만: 칸 이름 그대로 또는 '글자'). */
    private void newRev(int no, String memoExpr, String watchExpr) {
        jdbc.update("INSERT INTO INST_BID_TARGET (INSTITUTION_ID, TARGET_NO, REV_NO, ACTION_CD, KIND_CD, TARGET_YEAR, TAG_CD, MEMO, OWNER_EMP_NO, OWNER_NAME,"
                + " CANCEL_REASON_CD, CANCEL_REASON_ETC, EDITOR_EMP_NO, EDITOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT,"
                + " APPROVAL_REQ_ID, CARRY_FROM_NO, CARRY_BASIS_CD, WATCH_EMP_NO, AIM_RANK_CD, AIM_RANK_ETC, BID_SUBJECT_CD, BID_SUBJECT_ETC, BID_CASE_ID)"
                + " SELECT b.INSTITUTION_ID, b.TARGET_NO, b.REV_NO+1, b.ACTION_CD, b.KIND_CD, b.TARGET_YEAR, b.TAG_CD, " + memoExpr.replace("MEMO", "b.MEMO")
                + ", b.OWNER_EMP_NO, b.OWNER_NAME, b.CANCEL_REASON_CD, b.CANCEL_REASON_ETC, b.EDITOR_EMP_NO, b.EDITOR_NAME, b.EMP_VERIFIED, b.SCREEN_ID, b.BUTTON_ID, b.UI_VALID, b.SAVED_AT,"
                + " b.APPROVAL_REQ_ID, b.CARRY_FROM_NO, b.CARRY_BASIS_CD, " + watchExpr.replace("WATCH_EMP_NO", "b.WATCH_EMP_NO")
                + ", b.AIM_RANK_CD, b.AIM_RANK_ETC, b.BID_SUBJECT_CD, b.BID_SUBJECT_ETC, b.BID_CASE_ID"
                + " FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.TARGET_NO=?" + LATEST, INST, no);
    }

    // ── 시험 ────────────────────────────────────────────────────────

    @Test
    public void G7_내_ADD_승인이면_내_관심_건이_목표_건이_되고_목표_줄에_이어지며_이력_감사_쪽지가_남는다() throws Exception {
        int n0 = notes(OWNER, "[목표 기관 전환]");
        long id = submit(OWNER, req(addItem(y(), null)));
        String approver = approverOf(OWNER, id);
        MvcResult b = begin(OWNER);
        assertEquals(raw(b), 201, status(b));
        assertTrue(json(b).path("goal_request_pending").asBoolean());
        assertTrue(json(b).path("goal_request_mine").asBoolean());
        String bid = json(b).path("bid_case_id").asText();
        assertEquals("WATCH", origin(bid));

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));

        assertEquals("GOAL", origin(bid));
        assertEquals("새 목표 줄이 건에 이어진다", 1, goalLinesOf(bid));
        List<Map<String, Object>> hearts = liveHearts(OWNER);
        assertEquals("♥ 는 살아 있고 연결만 비워진다", 1, hearts.size());
        assertNull(hearts.get(0).get("BID_CASE_ID"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='WATCH_TO_GOAL' AND REQ_ID=?", bid, id));
        assertEquals("감사 행위자 = 결재자", 1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='WATCH_TO_GOAL' AND OUTCOME='OK' AND ACTOR_EMP_NO=?", bid, approver));
        assertEquals("요청자에게 쪽지", n0 + 1, notes(OWNER, "[목표 기관 전환]"));
    }

    @Test
    public void G7b_ADD_시연_건너뛰기도_관심_건_전환_쪽지가_요청자에게_간다() throws Exception {
        String bid = beginOk(OWNER);
        assertEquals("WATCH", origin(bid));
        int n0 = notes(OWNER, "[목표 기관 전환]");
        settings.setApprovalSkip(true);   // @After 가 되돌린다
        MvcResult r = change(OWNER, "{\"reason\":\"가상 사유\",\"skip_approval\":true,\"items\":[" + addItem(y(), null) + "]}");
        assertEquals(raw(r), 200, status(r));
        assertEquals("AUTO", json(r).path("mode").asText());
        assertEquals("GOAL", origin(bid));
        assertEquals("12-11 — 실제 승인과 같은 전환 쪽지", n0 + 1, notes(OWNER, "[목표 기관 전환]"));
    }

    @Test
    public void G8_하트_TO_GOAL_결재_중_begin이_하트에_연결_REV를_써도_승인은_200이고_하트_줄이_목표가_되어_건에_이어진다() throws Exception {
        heart(OWNER);
        int no = heartNo(OWNER);
        long id = submit(OWNER, req(toGoalItem(no, heartRev(OWNER), y())));
        String approver = approverOf(OWNER, id);
        String bid = beginOk(OWNER);

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals("ITEM_CHANGED 가 아니다: " + raw(d), 200, status(d));

        assertEquals("GOAL", origin(bid));
        Map<String, Object> last = lastRow(no);
        assertEquals("GOAL", last.get("KIND_CD"));
        assertEquals(bid, last.get("BID_CASE_ID"));
        assertEquals(1, logCount(bid, "WATCH_TO_GOAL"));
    }

    @Test
    public void G8b_begin_뒤_중단으로_연결이_풀렸어도_승인은_200이고_목표_줄은_연결_없음_건은_관심으로_남는다() throws Exception {
        heart(OWNER);
        int no = heartNo(OWNER);
        long id = submit(OWNER, req(toGoalItem(no, heartRev(OWNER), y())));
        String approver = approverOf(OWNER, id);
        String bid = beginOk(OWNER);
        MvcResult un = abort(OWNER, bid);   // 12-11 ① — begin 한 건은 진행 중이라 중단
        assertEquals(raw(un), 200, status(un));

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));

        assertEquals("GOAL", lastRow(no).get("KIND_CD"));
        assertNull(lastRow(no).get("BID_CASE_ID"));
        assertEquals("CANCELLED", state(bid));
        assertEquals("WATCH", origin(bid));
        assertEquals(0, logCount(bid, "WATCH_TO_GOAL"));
    }

    @Test
    public void G9_다른_영업의_ADD를_승인해도_내_관심_건은_그대로_하트_연결도_유지() throws Exception {
        long id = submit(ASSIGNEE, req(addItem(y(), null)));
        String approver = approverOf(ASSIGNEE, id);
        String bid = beginOk(OWNER);

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));

        assertEquals("WATCH", origin(bid));
        List<Map<String, Object>> hearts = liveHearts(OWNER);
        assertEquals(1, hearts.size());
        assertEquals(bid, hearts.get(0).get("BID_CASE_ID"));
        assertEquals(0, logCount(bid, "WATCH_TO_GOAL"));
        assertEquals(0, goalLinesOf(bid));
    }

    @Test
    public void G10_반려하면_건_상태와_연결은_그대로이고_전환_쪽지가_없다() throws Exception {
        int n0 = notes(OWNER, "[목표 기관 전환]");
        long id = submit(OWNER, req(addItem(y(), null)));
        String approver = approverOf(OWNER, id);
        String bid = beginOk(OWNER);

        MvcResult d = decide(approver, id, "REJECT", "보류");
        assertEquals(raw(d), 200, status(d));

        assertEquals("WATCH", origin(bid));
        assertEquals(bid, liveHearts(OWNER).get(0).get("BID_CASE_ID"));
        assertEquals(0, logCount(bid, "WATCH_TO_GOAL"));
        assertEquals(n0, notes(OWNER, "[목표 기관 전환]"));
    }

    @Test
    public void G11_내년_목표로_승인하면_건은_관심으로_남고_새_하트가_건에_이어진다() throws Exception {
        int n0 = notes(OWNER, "[목표 기관 반영]");
        heart(OWNER);
        int no = heartNo(OWNER);
        long id = submit(OWNER, req(toGoalItem(no, heartRev(OWNER), y() + 1)));
        String approver = approverOf(OWNER, id);
        String bid = beginOk(OWNER);

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));

        assertEquals("WATCH", origin(bid));
        List<Map<String, Object>> hearts = liveHearts(OWNER);
        assertEquals("새 ♥ 한 개", 1, hearts.size());
        assertNotEquals("새 번호", no, ((Number) hearts.get(0).get("TARGET_NO")).intValue());
        assertEquals(bid, hearts.get(0).get("BID_CASE_ID"));
        assertEquals(1, actCount(bid, "WATCH_KEEP_YEAR"));
        assertEquals(0, logCount(bid, "WATCH_TO_GOAL"));
        assertEquals(n0 + 1, notes(OWNER, "[목표 기관 반영]"));
    }

    @Test
    public void G11b_내_TO_WATCH_결재가_걸려_있으면_새_하트를_만들지_않고_감사_WATCH_KEEP_NOHEART() throws Exception {
        // 시험 바탕(JDBC): 목표 1번(내후년) — 이걸 관심으로 되돌리는 결재를 먼저 올린다(♥ 가 아직 없을 때만 올릴 수 있다).
        seedRow(1, "GOAL", y() + 2, null);
        MvcResult tw = change(OWNER, req("{\"institution_id\":\"" + INST + "\",\"op_cd\":\"TO_WATCH\",\"target_no\":1,\"base_rev_no\":1}"));
        assertEquals(raw(tw), 200, status(tw));
        // 그 뒤 ♥ 2번을 JDBC 로 바로 넣고(/my-watch 는 TO_WATCH 결재 중이면 409), ♥ TO_GOAL(내년)을 올린다.
        seedRow(2, "WATCH", null, OWNER);
        long id = submit(OWNER, req(toGoalItem(2, 1, y() + 1)));
        String approver = approverOf(OWNER, id);
        String bid = beginOk(OWNER);

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));

        assertEquals("WATCH", origin(bid));
        assertEquals("새 ♥ 없음", 0, liveHearts(OWNER).size());
        assertEquals(1, actCount(bid, "WATCH_KEEP_YEAR"));
        assertEquals(1, actCount(bid, "WATCH_KEEP_NOHEART"));
    }

    @Test
    public void G12b_다중_대상_꺼짐_같은_기관_ADD_결재_중_내가_또_ADD하면_409_GOAL_REQUEST_PENDING_mine_true() throws Exception {
        submit(OWNER, req(addItem(y(), null)));
        int reqs = count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'");
        MvcResult r = change(OWNER, req(addItem(y(), null)));   // 179 F4(12-13) — 같은 연도일 때만 막는다(다른 연도는 G12e)
        assertEquals(raw(r), 409, status(r));
        JsonNode d = json(r).path("detail");
        assertEquals("GOAL_REQUEST_PENDING", d.path("code").asText());
        assertTrue(d.path("mine").asBoolean());
        Set<String> allowed = new HashSet<String>(Arrays.asList("code", "message", "mine", "item_no", "institution_name"));
        for (Iterator<String> it = d.fieldNames(); it.hasNext(); ) {
            String k = it.next();
            assertTrue("뜻밖의 키: " + k, allowed.contains(k));
        }
        assertFalse("사번이 본문에 없다", raw(r).contains(OWNER) || raw(r).contains(ASSIGNEE));
        assertEquals("요청이 더 생기지 않는다", reqs, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));

        MvcResult other = change(ASSIGNEE, req(addItem(y(), null)));   // 남이 올려도 같다 — 같은 기관·연도·대상, mine=false
        assertEquals(raw(other), 409, status(other));
        assertEquals("GOAL_REQUEST_PENDING", json(other).path("detail").path("code").asText());
        assertFalse(json(other).path("detail").path("mine").asBoolean());
    }

    @Test
    public void G12d_179_관심_건_주인은_다른_사람의_ADD_결재_중이면_OTHER_목표_결재_요청도_409_내_결재_중이면_MINE() throws Exception {
        String bid = beginOk(OWNER);
        MvcResult none = getAs(OWNER, "/bidcases/" + bid + "/prep");
        assertEquals(raw(none), 200, status(none));
        assertEquals("NONE", json(none).path("viewer").path("goal_request").asText());
        assertTrue(json(none).path("viewer").path("can_request_goal").asBoolean());
        String gm = json(none).path("viewer").path("goal_change_mode").asText();   // 179 — 팝업 단추 글자용
        assertTrue(gm, "DIRECT".equals(gm) || "APPROVAL".equals(gm));

        submit(ASSIGNEE, req(addItem(y(), null)));   // 다른 사람이 같은 기관에 목표 결재를 올렸다
        MvcResult other = getAs(OWNER, "/bidcases/" + bid + "/prep");
        assertEquals("OTHER", json(other).path("viewer").path("goal_request").asText());
        assertFalse(json(other).path("viewer").path("can_request_goal").asBoolean());
        assertFalse("요청자 사번이 본문에 없다", raw(other).contains("\"requester"));
        int reqs = count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'");
        MvcResult mine = change(OWNER, req(addItem(y(), null)));   // 실제 목표 결재 요청 API 도 같은 기준으로 막는다(같은 기관·연도·대상, 요청자 무관)
        assertEquals(raw(mine), 409, status(mine));
        assertEquals("GOAL_REQUEST_PENDING", json(mine).path("detail").path("code").asText());
        assertFalse(json(mine).path("detail").path("mine").asBoolean());
        assertEquals(reqs, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));
    }

    @Test
    public void G12e_179_F4_다른_연도의_결재는_OTHER가_아니고_요청도_막지_않는다() throws Exception {
        String bid = beginOk(OWNER);
        submit(ASSIGNEE, req(addItem(y() + 1, null)));   // 남이 내년 목표로 결재 중 — 올해 기준인 내 관심 건과 칸이 다르다
        MvcResult v = getAs(OWNER, "/bidcases/" + bid + "/prep");
        assertEquals(raw(v), 200, status(v));
        assertEquals("NONE", json(v).path("viewer").path("goal_request").asText());
        assertTrue(json(v).path("viewer").path("can_request_goal").asBoolean());
        MvcResult mine = change(OWNER, req(addItem(y(), null)));   // 올해 칸은 비어 있다
        assertEquals(raw(mine), 200, status(mine));
        MvcResult same = change(OWNER, req(addItem(y() + 1, null)));   // 같은 내년 칸은 막힌다
        assertEquals(raw(same), 409, status(same));
        assertEquals("GOAL_REQUEST_PENDING", json(same).path("detail").path("code").asText());
    }

    @Test
    public void G12f_179_F4_EDIT_결재의_결과가_같은_연도_대상이면_OTHER_다른_연도면_NONE() throws Exception {
        seedRow(1, "GOAL", y() + 2, null);
        String bid = beginOk(OWNER);   // 목표 1번(내후년) — 남이 올해로 옮기는 EDIT 를 올린다
        submit(ASSIGNEE, req("{\"institution_id\":\"" + INST + "\",\"op_cd\":\"EDIT\",\"target_no\":1,\"base_rev_no\":1,\"tag_cd\":\"NEW\",\"target_year\":" + y() + "}"));
        MvcResult v = getAs(OWNER, "/bidcases/" + bid + "/prep");
        assertEquals(raw(v), 200, status(v));
        assertEquals("EDIT 결과가 올해 목표", "OTHER", json(v).path("viewer").path("goal_request").asText());
        assertFalse(json(v).path("viewer").path("can_request_goal").asBoolean());
        MvcResult mine = change(OWNER, req(addItem(y(), null)));
        assertEquals(raw(mine), 409, status(mine));   // SLOT_PENDING 이든 GOAL_REQUEST_PENDING 이든 409
    }

    @Test
    public void G12g_179_F4_EDIT_결재의_결과가_다른_연도면_OTHER_아님() throws Exception {
        seedRow(1, "GOAL", y() + 2, null);
        String bid = beginOk(OWNER);
        submit(ASSIGNEE, req("{\"institution_id\":\"" + INST + "\",\"op_cd\":\"EDIT\",\"target_no\":1,\"base_rev_no\":1,\"tag_cd\":\"NEW\",\"target_year\":" + (y() + 1) + "}"));
        MvcResult v = getAs(OWNER, "/bidcases/" + bid + "/prep");
        assertEquals(raw(v), 200, status(v));
        assertEquals("EDIT 결과가 내년 목표", "NONE", json(v).path("viewer").path("goal_request").asText());
        MvcResult mine = change(OWNER, req(addItem(y(), null)));
        assertEquals(raw(mine), 200, status(mine));
    }

    @Test
    public void G12c_한_요청에_같은_기관_같은_금고_칸_ADD_둘은_막힌다_꺼짐은_400_DUP_INST_켬은_409_결재가_만들어지지_않는다() throws Exception {
        int reqs = count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'");
        MvcResult off = change(OWNER, req(addItem(y(), null), addItem(y(), null)));
        assertEquals("다중 대상 꺼짐(한 요청에 같은 기관은 한 번만): " + raw(off), 400, status(off));
        assertEquals("DUP_INST", json(off).path("detail").path("code").asText());
        assertEquals(reqs, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM"));

        settings.setMultiSubject(true);   // @After 가 되돌린다
        MvcResult on = change(OWNER, req(addItem(y(), "FIRST"), addItem(y(), "FIRST")));
        assertEquals("다중 대상 켬 같은 칸(FIRST·FIRST): " + raw(on), 409, status(on));
        assertEquals(reqs, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));
    }

    @Test
    public void G13_팀원_단건_새_목표_저장과_옮기기는_403_APPROVAL_REQUIRED_가_GOAL_REQUEST_PENDING보다_먼저() throws Exception {
        submit(OWNER, req(addItem(y(), null)));   // 올해 ADD 결재 중 — 다른 해(내년)로 시험해 칸 충돌(SLOT_PENDING)과 섞이지 않게
        MvcResult save = send(OWNER, "/institutions/" + INST + "/bid-targets", "bid_board", "add_bid_target",
                "{\"target_year\":" + (y() + 1) + ",\"tag_cd\":\"NEW\"}");
        assertEquals(raw(save), 403, status(save));
        assertEquals("APPROVAL_REQUIRED", json(save).path("detail").path("code").asText());
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=?", OWNER, "/institutions/" + INST + "/bid-targets") >= 1);

        heart(OWNER);
        int no = heartNo(OWNER);
        MvcResult move = send(OWNER, "/institutions/" + INST + "/bid-targets/" + no + "/move", "bid_board", "move_to_goal",
                "{\"base_rev_no\":" + heartRev(OWNER) + ",\"to_kind_cd\":\"GOAL\",\"target_year\":" + (y() + 1) + "}");
        assertEquals(raw(move), 403, status(move));
        assertEquals("APPROVAL_REQUIRED", json(move).path("detail").path("code").asText());
        assertEquals("♥ 는 그대로", "WATCH", lastRow(no).get("KIND_CD"));
    }

    @Test
    public void G15_결재_카드_watch_prep는_요청자_본인_결재_중에만_값_결재자와_승인_뒤에는_null() throws Exception {
        long id = submit(OWNER, req(addItem(y(), null)));
        String approver = approverOf(OWNER, id);
        beginOk(OWNER);

        JsonNode mine = findReq(OWNER, "mine", id).path("target_items").get(0);
        assertTrue(mine.has("watch_prep") && mine.has("watch_prep_reason"));
        assertEquals("CARRIED", mine.path("watch_prep").asText());
        assertTrue(mine.path("watch_prep_reason").isNull());

        JsonNode inbox = findReq(approver, "inbox", id).path("target_items").get(0);
        assertTrue("키는 늘 있고", inbox.has("watch_prep") && inbox.has("watch_prep_reason"));
        assertTrue("결재자에게는 null", inbox.path("watch_prep").isNull() && inbox.path("watch_prep_reason").isNull());

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        JsonNode after = findReq(OWNER, "mine", id).path("target_items").get(0);
        assertTrue("승인 뒤에는 본인도 null", after.has("watch_prep") && after.path("watch_prep").isNull());
    }

    @Test
    public void G16_한_요청에_ADD_FIRST와_SECOND면_앞_항목_줄만_건에_이어지고_이력은_한_줄() throws Exception {
        settings.setMultiSubject(true);   // @After 가 되돌린다
        long id = submit(OWNER, req(addItem(y(), "FIRST"), addItem(y(), "SECOND")));
        String approver = approverOf(OWNER, id);
        String bid = beginOk(OWNER);

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));

        assertEquals("GOAL", origin(bid));
        assertEquals("건에 이어진 목표 줄은 하나", 1, goalLinesOf(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.AIM_RANK_CD='FIRST' AND b.BID_CASE_ID=?" + LATEST, INST, bid));
        assertEquals(1, logCount(bid, "WATCH_TO_GOAL"));
    }

    @Test
    public void G21_옮기기_하트에서_목표로_관심_건이_있으면_연결_CARRIED_없으면_연결_NULL() throws Exception {
        settings.setApprovalRequired(false);   // 바로 옮기기(결재 없이) — @After 가 되돌린다
        heart(OWNER);
        int no = heartNo(OWNER);
        String bid = beginOk(OWNER);
        MvcResult m = send(OWNER, "/institutions/" + INST + "/bid-targets/" + no + "/move", "bid_board", "move_to_goal",
                "{\"base_rev_no\":" + heartRev(OWNER) + ",\"to_kind_cd\":\"GOAL\",\"target_year\":" + y() + "}");
        assertEquals(raw(m), 201, status(m));
        assertEquals("CARRIED", json(m).path("watch_prep").asText());
        assertEquals(bid, lastRow(no).get("BID_CASE_ID"));
        assertEquals("GOAL", origin(bid));
        assertEquals(1, logCount(bid, "WATCH_TO_GOAL"));
    }

    @Test
    public void G21b_옮기기_관심_건이_없으면_목표_줄의_건_연결은_NULL이고_watch_prep_키가_없다() throws Exception {
        settings.setApprovalRequired(false);
        heart(OWNER);
        int no = heartNo(OWNER);
        MvcResult m = send(OWNER, "/institutions/" + INST + "/bid-targets/" + no + "/move", "bid_board", "move_to_goal",
                "{\"base_rev_no\":" + heartRev(OWNER) + ",\"to_kind_cd\":\"GOAL\",\"target_year\":" + y() + "}");
        assertEquals(raw(m), 201, status(m));
        assertFalse(json(m).has("watch_prep"));
        assertEquals("GOAL", lastRow(no).get("KIND_CD"));
        assertNull("잠복 결함 회귀 — WATCH 건 연결이 목표 줄에 남지 않는다", lastRow(no).get("BID_CASE_ID"));
    }

    @Test
    public void P2_1_한_요청_ADD_다음_TO_GOAL이면_하트_REV가_겹치지_않고_승인_200_ADD_줄에_건이_이어진다() throws Exception {
        settings.setMultiSubject(true);   // @After 가 되돌린다
        seedHeartWithAim(1, OWNER, "SECOND");
        String bid = beginOk(OWNER);   // ♥ 에 연결 REV(2)가 생긴다
        int no = heartNo(OWNER);
        assertEquals(1, no);
        int rev = heartRev(OWNER);
        long id = submit(OWNER, req(addItem(y(), "FIRST"), toGoalItem(no, rev, y())));
        String approver = approverOf(OWNER, id);

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals("REV 기본키 충돌(500)이 아니다: " + raw(d), 200, status(d));

        // ADD 가 ♥ 에 REV+1(연결 비움)을 쓰고, 뒤 TO_GOAL 은 그 위에 REV+2 — 같은 번호에 REV 가 하나씩만 있다
        assertEquals(rev + 2, ((Number) lastRow(no).get("REV_NO")).intValue());
        assertEquals("GOAL", lastRow(no).get("KIND_CD"));
        assertEquals("번호 1 의 REV 는 겹치지 않고 1..rev+2 연속", rev + 2, count("SELECT COUNT(DISTINCT REV_NO) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND TARGET_NO=?", INST, no));
        assertEquals("GOAL", origin(bid));
        assertEquals("ADD 줄(FIRST)에 건이 이어진다", 1, count("SELECT COUNT(*) FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.AIM_RANK_CD='FIRST' AND b.BID_CASE_ID=?" + LATEST, INST, bid));
        assertEquals(1, logCount(bid, "WATCH_TO_GOAL"));
    }

    @Test
    public void G9b_결재자_팀장에게_같은_기관_관심_건이_있어도_남의_ADD_승인으로는_그대로_WATCH_감사_없음() throws Exception {
        long id = submit(ASSIGNEE, req(addItem(y(), null)));
        String approver = approverOf(ASSIGNEE, id);
        heart(approver);
        String bidA = beginOk(approver);   // 결재자 본인의 관심 건

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));

        assertEquals("WATCH", origin(bidA));
        assertEquals(0, logCount(bidA, "WATCH_TO_GOAL"));
        assertEquals(0, actCount(bidA, "WATCH_TO_GOAL"));
        assertEquals(bidA, liveHearts(approver).get(0).get("BID_CASE_ID"));
    }

    @Test
    public void G17a_TO_GOAL_결재_중_하트의_새_REV가_MEMO만_바뀌면_승인은_409_ITEM_CHANGED() throws Exception {
        heart(OWNER);
        int no = heartNo(OWNER);
        long id = submit(OWNER, req(toGoalItem(no, heartRev(OWNER), y())));
        String approver = approverOf(OWNER, id);
        newRev(no, "'바뀐 메모'", "WATCH_EMP_NO");

        MvcResult d = decide(approver, id, "APPROVE", null);
        assertEquals(raw(d), 409, status(d));
        assertEquals("ITEM_CHANGED", json(d).path("detail").path("code").asText());
        assertEquals("♥ 는 그대로", "WATCH", lastRow(no).get("KIND_CD"));
    }

    @Test
    public void G17b_TO_GOAL_결재_중_하트의_새_REV가_WATCH_EMP_NO만_바뀌면_승인되지_않고_하트는_그대로() throws Exception {
        heart(OWNER);
        int no = heartNo(OWNER);
        long id = submit(OWNER, req(toGoalItem(no, heartRev(OWNER), y())));
        String approver = approverOf(OWNER, id);
        newRev(no, "MEMO", "'" + ASSIGNEE + "'");

        MvcResult d = decide(approver, id, "APPROVE", null);
        // 코드상 replan 이 requireWatchOwner(403 NOT_WATCH_OWNER)를 ITEM_CHANGED 판정보다 먼저 한다 — 어느 쪽이든 200 이 아니고 아무것도 옮겨지지 않는다
        assertTrue(raw(d), status(d) == 409 || status(d) == 403);
        assertEquals("WATCH", lastRow(no).get("KIND_CD"));
    }
}
