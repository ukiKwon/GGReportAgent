package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.service.GoalTeamScope;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.TestTeams;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 사용자 12-16 — 기관 종류로 정한 소관 팀 밖의 새 목표를 막고, 설정 팀이 다른 기존 목표의 변경도 막는다.
 * 팀 미배정 영업 직원(영업부장 제외)도 지정 불가(fail-closed). 사람: 영업 3918264 · 영업팀장 5047192(결재) · 영업부장 2674805. 가상 값만.
 * ⚠️ X-Emp-No 자기신고 위의 업무 규칙이라 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class GoalTeamScopeApiTest {
    private static final String SALES = "3918264", LEAD = "5047192", HEAD = "2674805";
    private static final String LOCAL_INST = "nowon";   // 지자체
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private BidTargetSettings settings;

    private String publicInst;   // TYPE='공공기관' 기관 하나

    @Before public void 바탕() {
        settings.setApprovalRequired(true);
        settings.setApprovalSkip(false);
        settings.setTeamScope(true);
        TestTeams.assign(jdbc, TestTeams.PUBLIC, SALES);   // 공공기관팀 — 롤백으로 원복
        TestTeams.assignLocal(jdbc, LEAD);
        List<String> t = jdbc.queryForList("SELECT TYPE FROM INSTITUTIONS WHERE INSTITUTION_ID=?", String.class, LOCAL_INST);
        assertFalse("지자체 시험 기관이 필요하다", t.isEmpty());
        TestTeams.setInstType(jdbc, LOCAL_INST, "지자체");
        List<String> p = jdbc.queryForList("SELECT MIN(INSTITUTION_ID) FROM INSTITUTIONS WHERE TYPE='공공기관'", String.class);
        if (p.isEmpty() || p.get(0) == null) {
            publicInst = "goal-public-test";
            jdbc.update("INSERT INTO INSTITUTIONS (INSTITUTION_ID, NAME_KO, TYPE, STAGE) VALUES (?, ?, '공공기관', 1)", publicInst, "가상 소관 팀 시험 기관");
        } else publicInst = p.get(0);
    }

    @After public void 복구() {
        settings.setApprovalRequired(true);
        settings.setApprovalSkip(false);
        settings.setTeamScope(true);
    }

    private static int y() { return TestGoals.thisYear(); }

    private MvcResult send(String emp, String method, String path, String screen, String button, Object content) throws Exception {
        MockHttpServletRequestBuilder b = "PUT".equals(method) ? put(path) : post(path);
        b = b.contentType(MediaType.APPLICATION_JSON).content(content == null ? "" : JSON.writeValueAsString(content));
        if (emp != null) b = b.header(Actor.HEADER, emp);
        b = b.header("X-Screen-Id", screen).header("X-Button-Id", button);
        return mockMvc.perform(b).andReturn();
    }
    private MvcResult change(String emp, Map<String, Object> body) throws Exception {
        return send(emp, "POST", "/bid-targets/changes", "bid_board", "submit_target_change", body);
    }
    private MvcResult getAs(String emp, String url) throws Exception {
        MockHttpServletRequestBuilder b = get(url);
        if (emp != null) b = b.header(Actor.HEADER, emp);
        return mockMvc.perform(b).andReturn();
    }
    private static JsonNode json(MvcResult r) throws Exception { return JSON.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)); }
    private static String raw(MvcResult r) throws Exception { return r.getResponse().getContentAsString(StandardCharsets.UTF_8); }
    private static int status(MvcResult r) { return r.getResponse().getStatus(); }
    private static String code(MvcResult r) throws Exception { return json(r).path("detail").path("code").asText(); }
    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }

    private static Map<String, Object> addReq(String inst) {
        Map<String, Object> it = new LinkedHashMap<String, Object>();
        it.put("institution_id", inst); it.put("op_cd", "ADD"); it.put("tag_cd", "NEW"); it.put("target_year", y() + 1);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("reason", "가상 사유");
        m.put("items", java.util.Collections.singletonList(it));
        return m;
    }
    private int requests() { return count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"); }
    private int denied(String path) {
        return count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=?", SALES, path);
    }

    @Test public void a_다른_팀_소관_종류는_일괄_변경_ADD가_403_요청은_안_생김() throws Exception {
        int reqs = requests(), den = denied("/bid-targets/changes");
        MvcResult r = change(SALES, addReq(LOCAL_INST));
        assertEquals(raw(r), 403, status(r));
        assertEquals(GoalTeamScope.CODE, code(r));
        assertEquals(GoalTeamScope.MSG, json(r).path("detail").path("message").asText());
        assertEquals(reqs, requests());
        assertEquals(den + 1, denied("/bid-targets/changes"));
        assertFalse("접근 이력에 기관 id 를 싣지 않는다", jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EMP_NO=? AND EVENT_TYPE='DENIED'", String.class, SALES).toString().contains(LOCAL_INST));
    }

    @Test public void b_자기_팀_소관_종류는_결재_요청이_올라간다() throws Exception {
        MvcResult r = change(SALES, addReq(publicInst));
        assertEquals(raw(r), 200, status(r));
        assertEquals("APPROVAL", json(r).path("mode").asText());
    }

    @Test public void c_관심_기관은_다른_팀_소관이어도_된다() throws Exception {
        MvcResult r = send(SALES, "PUT", "/institutions/" + LOCAL_INST + "/my-watch", "map_popover", "toggle_watch_heart", null);
        assertEquals(raw(r), 201, status(r));
    }

    @Test public void d_관심에서_목표로_전환은_다른_팀_소관이면_403() throws Exception {
        MvcResult h = send(SALES, "PUT", "/institutions/" + LOCAL_INST + "/my-watch", "map_popover", "toggle_watch_heart", null);
        assertEquals(raw(h), 201, status(h));
        Map<String, Object> it = new LinkedHashMap<String, Object>();
        it.put("institution_id", LOCAL_INST); it.put("op_cd", "TO_GOAL");
        it.put("target_no", json(h).path("target_no").asInt()); it.put("base_rev_no", json(h).path("rev_no").asInt()); it.put("target_year", y() + 1);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("reason", "가상 사유"); m.put("items", java.util.Collections.singletonList(it));
        MvcResult r = change(SALES, m);
        assertEquals(raw(r), 403, status(r));
        assertEquals(GoalTeamScope.CODE, code(r));
    }

    @Test public void e_조회는_goal_scope와_in_team_scope만_더하고_기존_목표는_그대로() throws Exception {
        TestGoals.seedThisYear(jdbc, LOCAL_INST);
        MvcResult r = getAs(SALES, "/bid-targets");
        assertEquals(raw(r), 200, status(r));
        JsonNode j = json(r);
        assertTrue(j.path("goal_scope").path("restricted").asBoolean());
        assertEquals("T_SALES_PUBLIC", j.path("goal_scope").path("team_cd").asText());
        boolean blocksLocal = false;
        for (JsonNode t : j.path("goal_scope").path("blocked_types")) if ("지자체".equals(t.asText())) blocksLocal = true;
        assertTrue(blocksLocal);
        boolean found = false;
        for (JsonNode it : j.path("items")) {
            if (LOCAL_INST.equals(it.path("institution_id").asText())) { found = true; assertFalse(it.path("in_team_scope").asBoolean()); }
        }
        assertTrue("기존 목표는 지워지지 않고 그대로 보인다", found);
    }

    @Test public void f_영업부장은_제한_없음() throws Exception {
        MvcResult r = change(HEAD, addReq(LOCAL_INST));
        // 팀 소관(GOAL_OUT_OF_TEAM)으로는 절대 막히지 않는다. 막힌다면 부서 범위(OUT_OF_DEPT) 규칙뿐이다(결정적 단언).
        assertNotEquals(raw(r), GoalTeamScope.CODE, status(r) == 403 ? code(r) : "");
        if (status(r) == 403) assertEquals(raw(r), "OUT_OF_DEPT", code(r));
        else assertEquals(raw(r), 200, status(r));
        assertFalse(json(getAs(HEAD, "/bid-targets")).path("goal_scope").path("restricted").asBoolean());
    }

    @Test public void g_스위치를_끄면_옛_동작() throws Exception {
        settings.setTeamScope(false);
        try {
            MvcResult r = change(SALES, addReq(LOCAL_INST));
            assertEquals(raw(r), 200, status(r));
            assertEquals("APPROVAL", json(r).path("mode").asText());
        } finally {
            settings.setTeamScope(true);
        }
    }

    @Test public void h_결재_없이_바로_넣는_단건_저장과_옮기기도_막힌다() throws Exception {
        settings.setApprovalRequired(false);
        try {
            Map<String, Object> b = new LinkedHashMap<String, Object>();
            b.put("target_year", y() + 1); b.put("tag_cd", "NEW");
            MvcResult s = send(SALES, "POST", "/institutions/" + LOCAL_INST + "/bid-targets", "bid_board", "add_bid_target", b);
            assertEquals(raw(s), 403, status(s));
            assertEquals(GoalTeamScope.CODE, code(s));
            MvcResult h = send(SALES, "PUT", "/institutions/" + LOCAL_INST + "/my-watch", "map_popover", "toggle_watch_heart", null);
            assertEquals(raw(h), 201, status(h));
            Map<String, Object> mv = new LinkedHashMap<String, Object>();
            mv.put("to_kind_cd", "GOAL"); mv.put("base_rev_no", json(h).path("rev_no").asInt()); mv.put("target_year", y() + 1);
            MvcResult m = send(SALES, "POST", "/institutions/" + LOCAL_INST + "/bid-targets/" + json(h).path("target_no").asInt() + "/move", "bid_board", "move_to_goal", mv);
            assertEquals(raw(m), 403, status(m));
            assertEquals(GoalTeamScope.CODE, code(m));
        } finally {
            settings.setApprovalRequired(true);
        }
    }

    @Test public void i_상신_뒤_기관_종류가_바뀌면_승인은_409로_반영되지_않는다() throws Exception {
        MvcResult r = change(SALES, addReq(publicInst));
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        jdbc.update("UPDATE INSTITUTIONS SET TYPE='지자체' WHERE INSTITUTION_ID=?", publicInst);   // 롤백으로 원복
        int rows = count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=?", publicInst);
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("decision", "APPROVE");
        MvcResult a = send(LEAD, "POST", "/approval-requests/" + id + "/decide", "approvals_inbox", "approve", d);
        assertEquals(raw(a), 409, status(a));
        assertEquals(GoalTeamScope.CODE, code(a));
        assertEquals(rows, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=?", publicInst));
        assertEquals("PENDING", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID=?", String.class, id));
    }

    @Test public void j_시연_건너뛰기_자동_승인_경로도_막힌다() throws Exception {
        settings.setApprovalSkip(true);
        Map<String, Object> b = addReq(LOCAL_INST);
        b.put("skip_approval", true);
        MvcResult r = change(SALES, b);
        assertEquals(raw(r), 403, status(r));
        assertEquals(GoalTeamScope.CODE, code(r));
    }

    @Test public void k_팀_미배정은_어떤_종류도_목표_지정_불가_메시지는_구분() throws Exception {
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD=NULL WHERE EMP_NO=?", SALES);
        for (String inst : new String[]{LOCAL_INST, publicInst}) {
            MvcResult r = change(SALES, addReq(inst));
            assertEquals(raw(r), 403, status(r));
            assertEquals(GoalTeamScope.CODE, code(r));
            assertEquals(GoalTeamScope.NO_TEAM_MSG, json(r).path("detail").path("message").asText());
        }
        JsonNode gs = json(getAs(SALES, "/bid-targets")).path("goal_scope");
        assertTrue(gs.path("restricted").asBoolean());
        assertEquals(0, gs.path("allowed_types").size());
        assertEquals(7, gs.path("blocked_types").size());
        // 관심 기관은 팀과 무관하게 된다
        assertEquals(201, status(send(SALES, "PUT", "/institutions/" + LOCAL_INST + "/my-watch", "map_popover", "toggle_watch_heart", null)));
    }

    @Test public void k2_소속_팀이_폐기되면_목표_지정_불가_12_16_부서팀_모두_지정() throws Exception {
        jdbc.update("UPDATE ORG_UNIT SET ENABLED=0 WHERE UNIT_CD=?", TestTeams.PUBLIC);   // 롤백으로 원복
        MvcResult r = change(SALES, addReq(publicInst));
        assertEquals(raw(r), 403, status(r));
        assertEquals(GoalTeamScope.CODE, code(r));
        assertEquals(GoalTeamScope.NO_TEAM_MSG, json(r).path("detail").path("message").asText());
    }

    @Test public void l_TO_GOAL_상신_뒤_요청자_팀이_바뀌면_승인은_409_PENDING_유지() throws Exception {
        MvcResult h = send(SALES, "PUT", "/institutions/" + publicInst + "/my-watch", "map_popover", "toggle_watch_heart", null);
        assertEquals(raw(h), 201, status(h));
        Map<String, Object> it = new LinkedHashMap<String, Object>();
        it.put("institution_id", publicInst); it.put("op_cd", "TO_GOAL");
        it.put("target_no", json(h).path("target_no").asInt()); it.put("base_rev_no", json(h).path("rev_no").asInt()); it.put("target_year", y() + 1);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("reason", "가상 사유"); m.put("items", java.util.Collections.singletonList(it));
        MvcResult r = change(SALES, m);
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        TestTeams.assignLocal(jdbc, SALES);   // 요청자가 지자체팀으로 옮겨 감 — 롤백으로 원복
        int rows = count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=?", publicInst);
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("decision", "APPROVE");
        MvcResult a = send(LEAD, "POST", "/approval-requests/" + id + "/decide", "approvals_inbox", "approve", d);
        assertEquals(raw(a), 409, status(a));
        assertEquals(GoalTeamScope.CODE, code(a));
        assertEquals(rows, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=?", publicInst));
        assertEquals("PENDING", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID=?", String.class, id));
    }

    @Test public void m_종류가_빈_기관은_팀이_있으면_허용_팀이_없으면_403() throws Exception {
        jdbc.update("UPDATE INSTITUTIONS SET TYPE='' WHERE INSTITUTION_ID=?", LOCAL_INST);   // 롤백으로 원복
        MvcResult ok = change(SALES, addReq(LOCAL_INST));
        assertEquals(raw(ok), 200, status(ok));
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD=NULL WHERE EMP_NO=?", SALES);
        MvcResult no = change(SALES, addReq(publicInst));
        assertEquals(raw(no), 403, status(no));
        assertEquals(GoalTeamScope.CODE, code(no));
        assertEquals(GoalTeamScope.NO_TEAM_MSG, json(no).path("detail").path("message").asText());
        jdbc.update("UPDATE INSTITUTIONS SET TYPE='' WHERE INSTITUTION_ID=?", publicInst);   // 종류가 빈 기관도 팀이 없으면 막힘
        MvcResult no2 = change(SALES, addReq(publicInst));
        assertEquals(raw(no2), 403, status(no2));
        assertEquals(GoalTeamScope.CODE, code(no2));
    }

    @Test public void o_타팀_목표는_직접_수정_취소_관심전환을_모두_막는다() throws Exception {
        Integer no = TestGoals.seedThisYear(jdbc, LOCAL_INST); // 설정자 SALES는 공공기관팀, LEAD는 지자체팀
        assertNotNull(no);
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND TARGET_NO=?", Integer.class, LOCAL_INST, no);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("target_no", no); body.put("base_rev_no", 1); body.put("target_year", y());
        body.put("memo", "가상 수정"); body.put("cancel_reason_cd", "DROPPED"); body.put("to_kind_cd", "WATCH");
        String root = "/institutions/" + LOCAL_INST + "/bid-targets";
        String[] paths = {root, root + "/" + no + "/cancel", root + "/" + no + "/move"};
        String[] buttons = {"edit_bid_target", "cancel_bid_target", "move_to_watch"};
        for (int i = 0; i < paths.length; i++) {
            MvcResult r = send(LEAD, "POST", paths[i], "bid_board", buttons[i], body);
            assertEquals(raw(r), 403, status(r));
            assertEquals(GoalTeamScope.CODE, code(r));
        }
        assertEquals(before, jdbc.queryForObject("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND TARGET_NO=?", Integer.class, LOCAL_INST, no).intValue());
    }

    @Test public void p_타팀_목표의_결재_변경_요청도_막는다() throws Exception {
        Integer no = TestGoals.seedThisYear(jdbc, LOCAL_INST);
        assertNotNull(no);
        Map<String, Object> item = new LinkedHashMap<String, Object>();
        item.put("institution_id", LOCAL_INST); item.put("op_cd", "CANCEL");
        item.put("target_no", no); item.put("base_rev_no", 1); item.put("cancel_reason_cd", "DROPPED");
        Map<String, Object> req = new LinkedHashMap<String, Object>();
        req.put("reason", "가상 사유"); req.put("items", java.util.Collections.singletonList(item));
        int before = requests();
        MvcResult r = change(LEAD, req);
        assertEquals(raw(r), 403, status(r));
        assertEquals(GoalTeamScope.CODE, code(r));
        assertEquals(before, requests());
    }

    @Test public void n_옛_이름_유형은_표준_종류로_접어_판정() throws Exception {
        jdbc.update("UPDATE INSTITUTIONS SET TYPE='공기업' WHERE INSTITUTION_ID=?", LOCAL_INST);   // 공기업 → 공공기관(공공기관팀 소관)
        MvcResult ok = change(SALES, addReq(LOCAL_INST));
        assertEquals(raw(ok), 200, status(ok));
        jdbc.update("UPDATE INSTITUTIONS SET TYPE='대학교' WHERE INSTITUTION_ID=?", publicInst);   // 대학교 → 대학(대학교팀 소관)
        MvcResult no = change(SALES, addReq(publicInst));
        assertEquals(raw(no), 403, status(no));
        assertEquals(GoalTeamScope.CODE, code(no));
    }
}
