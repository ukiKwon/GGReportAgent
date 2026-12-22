package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.PrepWatchSwitch;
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

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 140 C2b — 관심 기관(♥)에서 제안 준비: POST·GET /preps/watch, 시작(담당자에게만 알림)·확정 취소·중단(♥ 주인만)·♥ 끄기 막기·제출 칸 409.
 * 설계: handoff/agents/backend-dev/2026-12-04_0005_afa0b2a8.md 3-7~3-10·4-3. 시드: 영업팀 1대리 3918264(♥ 주인)·윤서준 3361829(담당),
 * 영업팀장 2과장 5047192(같은 팀), 영업부장 3부장 2674805, 디자이너 7130526. 목표 기관 nowon(시드), 관심 기관 dobong(목표 없음).
 * 스위치는 setForTest 로 켠다(속성은 시험 컨텍스트가 캐시되므로 쓰지 않는다).
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 * 설계 시험 B8(/prep-board)·B17(남의 관심 건 번호 확정 404)·C3(전환)은 이 커밋 범위 밖(B17은 목표 시나리오가 길어 별도).
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class WatchPrepApiTest {

    private static final String OWNER = "3918264";
    private static final String ASSIGNEE = "3361829";
    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String DESIGNER = "7130526";
    private static final String GOAL_INST = "nowon";
    private static final String WATCH_INST = "dobong";
    private static final String NOTICE_KIND = "사전준비알림";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    @Autowired private PrepWatchSwitch watchSwitch;
    @Autowired private BidTargetSettings targetSettings;
    private final ObjectMapper om = new ObjectMapper();

    @Before
    public void 바탕() {
        openApproval.setForTest(false);
        watchSwitch.setForTest(Boolean.TRUE);
        TestGoals.seedThisYear(jdbc, GOAL_INST);
    }

    @After
    public void 되돌리기() {
        openApproval.setForTest(false);
        watchSwitch.setForTest(null);
        targetSettings.setApprovalRequired(true);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String emp) {
        return emp == null ? b : b.header("X-Emp-No", emp);
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String raw(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(as(get(path), emp)).andReturn();
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), emp)).andReturn();
    }

    /** 지도 ♥ — 켬(PUT)·끔(DELETE). */
    private MvcResult heart(boolean on, String emp, String inst) throws Exception {
        MockHttpServletRequestBuilder b = on ? put("/institutions/" + inst + "/my-watch") : delete("/institutions/" + inst + "/my-watch");
        return mockMvc.perform(as(b.header("X-Screen-Id", "map_popover").header("X-Button-Id", "toggle_watch_heart"), emp)).andReturn();
    }

    private MvcResult confirmWatch(String emp, String body) throws Exception {
        return mockMvc.perform(as(post("/preps/watch").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Screen-Id", "map_popover").header("X-Button-Id", "watch_prep"), emp)).andReturn();
    }

    private MvcResult start(String bid, String emp, String empNos) throws Exception {
        return mockMvc.perform(as(post("/bidcases/" + bid + "/prep/start").contentType(MediaType.APPLICATION_JSON)
                .content("{\"emp_nos\":[" + empNos + "]}").header("X-Screen-Id", "prep_detail").header("X-Button-Id", "open_start"), emp)).andReturn();
    }

    private MvcResult cancel(String bid, String emp) throws Exception {
        return postJson("/bidcases/" + bid + "/prep/cancel", emp, "{\"reason\":\"가상 중단\"}");
    }

    /** ♥ 를 켜고 관심 확정한 건 번호. */
    private String watchCase(String emp) throws Exception {
        MvcResult h = heart(true, emp, WATCH_INST);
        assertTrue(raw(h), h.getResponse().getStatus() == 200 || h.getResponse().getStatus() == 201);
        MvcResult c = confirmWatch(emp, "{\"institution_id\":\"" + WATCH_INST + "\"}");
        assertEquals(raw(c), 201, c.getResponse().getStatus());
        return json(c).path("bid_case_id").asText();
    }

    /** 시작까지 한 관심 건(12-11 — 담당 = 주인 혼자). */
    private String startedCase() throws Exception {
        String bid = watchCase(OWNER);
        MvcResult s = start(bid, OWNER, "\"" + OWNER + "\"");
        assertEquals(raw(s), 200, s.getResponse().getStatus());
        return bid;
    }

    /** 12-11 규칙 전에 시작된 기존 관심 건 모양 — 다른 담당(ASSIGNEE)이 있다. ownerActive=false 면 주인은 담당이 아니다(지금 API 로는 못 만듦). */
    private String legacyStartedCase(boolean ownerActive) throws Exception {
        String bid = startedCase();
        String now = Times.nowIso();
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?,?,1,?,?)", bid, ASSIGNEE, OWNER, now);
        if (!ownerActive) {
            jdbc.update("UPDATE BID_ASSIGNMENT SET ACTIVE_YN=0, RELEASED_BY=?, RELEASED_AT=? WHERE BID_CASE_ID=? AND EMP_NO=?", OWNER, now, bid, OWNER);
        }
        flushCache();
        return bid;
    }

    /** 직접 JDBC 로 쓴 뒤 MyBatis 세션 캐시 비우기(WatchGateAccessApiTest 와 같은 방식). */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"" + GOAL_INST + "\"}").header("X-User-Id", "dave")).andReturn();
    }

    private MvcResult change(String bid, String emp, String add, String remove) throws Exception {
        return postJson("/bidcases/" + bid + "/prep/assignees/change", emp,
                "{\"add_emp_nos\":[" + add + "],\"remove_emp_nos\":[" + remove + "],\"reason\":\"가상 변경\"}");
    }

    private JsonNode viewer(String bid, String emp) throws Exception {
        MvcResult r = getAs("/bidcases/" + bid + "/prep", emp);
        assertEquals(raw(r), 200, r.getResponse().getStatus());
        return json(r).path("viewer");
    }

    private boolean arrayHas(MvcResult r, String bid) throws Exception {
        assertEquals(raw(r), 200, r.getResponse().getStatus());
        for (JsonNode it : json(r)) {
            if (bid.equals(it.path("bid_case_id").asText())) {
                return true;
            }
        }
        return false;
    }

    private String latestWatchCaseId() {
        List<String> l = jdbc.queryForList("SELECT b.BID_CASE_ID FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.WATCH_EMP_NO=?"
                + " AND b.REV_NO=(SELECT MAX(n.REV_NO) FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID=b.INSTITUTION_ID AND n.TARGET_NO=b.TARGET_NO)",
                String.class, WATCH_INST, OWNER);
        return l.isEmpty() ? null : l.get(0);
    }

    /** 내 ♥ 기록의 최신 {target_no, rev_no}. */
    private int[] latestWatchRow() {
        return jdbc.queryForObject("SELECT b.TARGET_NO, b.REV_NO FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.WATCH_EMP_NO=?"
                + " AND b.REV_NO=(SELECT MAX(n.REV_NO) FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID=b.INSTITUTION_ID AND n.TARGET_NO=b.TARGET_NO)",
                (rs, i) -> new int[] {rs.getInt(1), rs.getInt(2)}, WATCH_INST, OWNER);
    }

    // ── 시험 ────────────────────────────────────────────────────────

    @Test
    public void W5a_스위치가_꺼지면_기존_관심_건_시작도_409_WATCH_PREP_OFF() throws Exception {
        String bid = watchCase(OWNER);
        watchSwitch.setForTest(Boolean.FALSE);
        MvcResult r = start(bid, OWNER, "\"" + ASSIGNEE + "\"");
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("WATCH_PREP_OFF", json(r).path("detail").path("code").asText());
    }

    @Test
    public void W5b_제안_준비_중인_관심_건은_현황판의_관심_기록_빼기_경로로도_409_WATCH_PREP_ACTIVE() throws Exception {
        startedCase();
        int[] row = latestWatchRow();
        MvcResult r = postJson("/institutions/" + WATCH_INST + "/bid-targets/" + row[0] + "/cancel", OWNER,
                "{\"base_rev_no\":" + row[1] + ",\"cancel_reason_cd\":\"WRONG\"}");
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("WATCH_PREP_ACTIVE", json(r).path("detail").path("code").asText());
        assertEquals("빼지 않았다", row[1], latestWatchRow()[1]);
    }

    @Test
    public void W5c_목표_확정_POST_preps_에_남의_관심_건_bid_case_id_를_주면_404() throws Exception {
        String bid = watchCase(OWNER);
        int[] row = latestWatchRow();
        // 자기 관심 기록 번호(target_no)는 올해 목표가 아니라 거절 — 정상 동작
        MvcResult own = postJson("/preps", OWNER, "{\"institution_id\":\"" + WATCH_INST + "\",\"target_no\":" + row[0] + "}");
        assertEquals(raw(own), 409, own.getResponse().getStatus());
        assertEquals("NOT_GOAL_TARGET", json(own).path("detail").path("code").asText());
        // 관심 확정 뒤에 그 기관에 올해 목표를 심고(먼저 심으면 ALREADY_GOAL), 주인도 담당도 아닌 영업 직원이 관심 건 번호를 지정 → 존재 은닉 404
        Integer goalNo = TestGoals.seedThisYear(jdbc, WATCH_INST);
        assertTrue("목표 시드", goalNo != null);
        MvcResult r = postJson("/preps", LEAD, "{\"institution_id\":\"" + WATCH_INST + "\",\"target_no\":" + goalNo + ",\"bid_case_id\":\"" + bid + "\"}");
        assertEquals(raw(r), 404, r.getResponse().getStatus());
    }

    @Test
    public void W2_스위치는_설정값을_따르고_setForTest가_우선한다() throws Exception {
        PrepWatchSwitch s = new PrepWatchSwitch(true);
        assertTrue(s.isOn());
        s.setForTest(Boolean.FALSE);
        assertFalse(s.isOn());
        s.setForTest(null);
        assertTrue(s.isOn());
        PrepWatchSwitch off = new PrepWatchSwitch(false);
        assertFalse(off.isOn());
        off.setForTest(Boolean.TRUE);
        assertTrue(off.isOn());
        off.setForTest(null);
        assertFalse(off.isOn());
    }

    @Test
    public void B1_스위치가_꺼져_있으면_409_WATCH_PREP_OFF() throws Exception {
        watchSwitch.setForTest(Boolean.FALSE);
        heart(true, OWNER, WATCH_INST);
        MvcResult r = confirmWatch(OWNER, "{\"institution_id\":\"" + WATCH_INST + "\"}");
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("WATCH_PREP_OFF", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE ORIGIN_CD='WATCH'"));
    }

    @Test
    public void B2_디자이너는_403이고_접근기록과_감사에_DENIED가_남는다() throws Exception {
        int acts0 = count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='WATCH_CONFIRM' AND OUTCOME='DENIED'");
        MvcResult r = confirmWatch(DESIGNER, "{\"institution_id\":\"" + WATCH_INST + "\"}");
        assertEquals(raw(r), 403, r.getResponse().getStatus());
        assertEquals(acts0 + 1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='WATCH_CONFIRM' AND OUTCOME='DENIED'"));
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH='/preps/watch' AND STATUS_CODE=403", DESIGNER) >= 1);
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE ORIGIN_CD='WATCH'"));
    }

    @Test
    public void B3_관심으로_두지_않은_기관은_409_NOT_WATCHING() throws Exception {
        MvcResult r = confirmWatch(OWNER, "{\"institution_id\":\"" + WATCH_INST + "\"}");
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("NOT_WATCHING", json(r).path("detail").path("code").asText());
    }

    @Test
    public void B4_본문에_target_no_나_bid_case_id_가_오면_400() throws Exception {
        heart(true, OWNER, WATCH_INST);
        assertEquals(400, confirmWatch(OWNER, "{\"institution_id\":\"" + WATCH_INST + "\",\"target_no\":1}").getResponse().getStatus());
        assertEquals(400, confirmWatch(OWNER, "{\"institution_id\":\"" + WATCH_INST + "\",\"bid_case_id\":\"x\"}").getResponse().getStatus());
        assertEquals(400, confirmWatch(OWNER, "{}").getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE ORIGIN_CD='WATCH'"));
    }

    @Test
    public void B5_올해_목표_기관은_409_ALREADY_GOAL() throws Exception {
        heart(true, OWNER, GOAL_INST);
        MvcResult r = confirmWatch(OWNER, "{\"institution_id\":\"" + GOAL_INST + "\"}");
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("ALREADY_GOAL", json(r).path("detail").path("code").asText());
    }

    @Test
    public void B6_관심_확정은_새_건을_만들고_출처_WATCH와_주인을_남기며_접근기록에_기관_id가_없다() throws Exception {
        heart(true, OWNER, WATCH_INST);
        MvcResult r = confirmWatch(OWNER, "{\"institution_id\":\"" + WATCH_INST + "\"}");
        assertEquals(raw(r), 201, r.getResponse().getStatus());
        JsonNode out = json(r);
        String bid = out.path("bid_case_id").asText();
        assertEquals("CONFIRMED", out.path("state_cd").asText());
        assertEquals("WATCH", out.path("origin_cd").asText());
        assertEquals("WATCH", jdbc.queryForObject("SELECT ORIGIN_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid));
        assertEquals(OWNER, jdbc.queryForObject("SELECT ORIGIN_EMP_NO FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid));
        assertEquals("♥ 의 새 REV 가 건에 이어진다", bid, latestWatchCaseId());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='WATCH_CONFIRM' AND OUTCOME='OK'", bid));
        String detail = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE DETAIL LIKE 'prep case=" + bid + "%'", String.class).toString();
        assertTrue(detail, detail.contains("code=WATCH_CONFIRM"));
        assertFalse("기관 id 가 접근 기록에 없다", detail.contains(WATCH_INST));
    }

    @Test
    public void B7_같은_요청을_다시_하면_409_PREP_ALREADY_ACTIVE() throws Exception {
        watchCase(OWNER);
        MvcResult r = confirmWatch(OWNER, "{\"institution_id\":\"" + WATCH_INST + "\"}");
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("PREP_ALREADY_ACTIVE", json(r).path("detail").path("code").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP WHERE ORIGIN_CD='WATCH'"));
    }

    @Test
    public void B8_B9_관심_건은_목표_목록에_없고_관심_전용_목록은_주인에게만_보인다() throws Exception {
        String bid = watchCase(OWNER);
        for (String emp : new String[] {OWNER, HEAD, LEAD}) {
            assertFalse(emp + " — 목표 목록에 관심 건이 없다", arrayHas(getAs("/preps", emp), bid));
        }
        MvcResult mine = getAs("/preps/watch", OWNER);
        assertTrue(raw(mine), arrayHas(mine, bid));
        JsonNode row = null;
        for (JsonNode it : json(mine)) {
            if (bid.equals(it.path("bid_case_id").asText())) {
                row = it;
            }
        }
        assertEquals("WATCH", row.path("origin_cd").asText());
        assertTrue(row.path("is_owner").asBoolean());
        assertEquals("TO_GOAL", row.path("convert").path("op_cd").asText());
        assertEquals(WATCH_INST, row.path("convert").path("institution_id").asText());
        assertTrue(row.path("convert").path("target_no").asInt() >= 1);
        assertFalse("부장 — 관심 목록에 없다", arrayHas(getAs("/preps/watch", HEAD), bid));
        assertFalse("같은 팀 팀장 — 없다", arrayHas(getAs("/preps/watch", LEAD), bid));
        assertFalse("담당 지정 전의 팀원 — 없다", arrayHas(getAs("/preps/watch", ASSIGNEE), bid));
    }

    @Test
    public void B10_B11_시작은_주인만_하고_팀장에게는_404이며_다른_사람을_고르면_400_아무것도_쓰지_않는다() throws Exception {
        String bid = watchCase(OWNER);
        assertEquals(404, start(bid, LEAD, "\"" + LEAD + "\"").getResponse().getStatus());
        int notes0 = count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND=?", NOTICE_KIND);
        MvcResult bad = start(bid, OWNER, "\"" + OWNER + "\",\"" + ASSIGNEE + "\"");
        assertEquals(raw(bad), 400, bad.getResponse().getStatus());
        assertEquals("WATCH_SOLO_ASSIGNEE", json(bad).path("detail").path("code").asText());
        assertFalse("사번을 싣지 않는다", raw(bad).contains(ASSIGNEE));
        assertEquals("CONFIRMED", jdbc.queryForObject("SELECT STATE_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGN_CASE WHERE BID_CASE_ID=?", bid));
        MvcResult r = start(bid, OWNER, "");   // emp_nos 비움 = 주인
        assertEquals(raw(r), 200, r.getResponse().getStatus());
        assertEquals(1, json(r).path("assignee_count").asInt());
        assertEquals(0, json(r).path("notified_count").asInt());
        assertTrue(json(r).path("can_view").asBoolean());
        assertEquals("팀장·부장·다른 팀원에게 알림 없음", notes0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND=?", NOTICE_KIND));
        assertEquals(404, getAs("/bidcases/" + bid + "/prep", LEAD).getResponse().getStatus());
        assertEquals("담당 아닌 팀원은 모른다", 404, getAs("/bidcases/" + bid + "/prep", ASSIGNEE).getResponse().getStatus());
        JsonNode v = viewer(bid, OWNER);
        assertTrue(v.path("is_assignee").asBoolean());
        assertTrue(v.path("can_upload").asBoolean());
        assertTrue(v.path("watch_case").asBoolean());
        assertTrue(v.path("assignee_locked").asBoolean());
        assertFalse(v.path("can_owner_rejoin").asBoolean());
    }

    @Test
    public void B12_혼자_담당으로_시작해도_알림_받을_사람이_없다고_막지_않는다() throws Exception {
        String bid = watchCase(OWNER);
        MvcResult r = start(bid, OWNER, "\"" + OWNER + "\"");
        assertEquals(raw(r), 200, r.getResponse().getStatus());
        assertEquals(0, json(r).path("notified_count").asInt());
        assertEquals(1, json(r).path("assignee_count").asInt());
    }

    @Test
    public void B13_중단은_주인만_하고_팀장은_404_다른_담당자는_403이며_중단하면_관심_연결이_비워진다() throws Exception {
        String bid = legacyStartedCase(true);
        assertEquals("같은 팀 팀장 — 관심 건은 보이지 않는다", 404, cancel(bid, LEAD).getResponse().getStatus());
        assertEquals("주인이 아닌 담당자", 403, cancel(bid, ASSIGNEE).getResponse().getStatus());
        assertEquals("영업 밖 역할", 403, cancel(bid, DESIGNER).getResponse().getStatus());
        MvcResult r = cancel(bid, OWNER);
        assertEquals(raw(r), 200, r.getResponse().getStatus());
        assertEquals("CANCELLED", json(r).path("state_cd").asText());
        assertNull("♥ 의 연결이 비워진다", latestWatchCaseId());
    }

    /** 12-13 A9 — 관심 건 ♥ 주인: 시작하면 PREP_STOP, 선정 표시 뒤 중단하면 협약 무산(UNSIGNED). */
    @Test
    public void A9_관심_건_주인은_PREP_STOP이고_선정_뒤_중단하면_UNSIGNED이다() throws Exception {
        String bid = startedCase();
        MvcResult d = getAs("/bidcases/" + bid + "/prep", OWNER);
        assertEquals(raw(d), 200, d.getResponse().getStatus());
        assertEquals("PREP_STOP", json(d).path("viewer").path("stop_kind").asText());
        assertTrue(json(d).path("viewer").path("can_cancel").asBoolean());
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RESULT', 1, 'WON', NULL, '2026-12-13', ?, '1대리', 0, 'prep_detail', 'check', 1, '2026-12-13T00:00:00+09:00')",
                bid, OWNER);
        assertEquals("WON_UNSIGNED", json(getAs("/bidcases/" + bid + "/prep", OWNER)).path("viewer").path("stop_kind").asText());
        MvcResult r = cancel(bid, OWNER);
        assertEquals(raw(r), 200, r.getResponse().getStatus());
        assertEquals("UNSIGNED", json(getAs("/bidcases/" + bid + "/prep", OWNER)).path("case_status").asText());
    }

    @Test
    public void B13b_시작_전_확정_취소도_주인만_하고_팀장은_404() throws Exception {
        String bid = watchCase(OWNER);
        MvcResult byLead = postJson("/bidcases/" + bid + "/prep/unconfirm", LEAD, "{\"reason\":\"가상 취소\"}");
        assertEquals(raw(byLead), 404, byLead.getResponse().getStatus());
        MvcResult r = postJson("/bidcases/" + bid + "/prep/unconfirm", OWNER, "{\"reason\":\"가상 취소\"}");
        assertEquals(raw(r), 200, r.getResponse().getStatus());
        assertEquals("CANCELLED", json(r).path("state_cd").asText());
        assertNull(latestWatchCaseId());
    }

    @Test
    public void B14_제안_준비_중에는_하트를_끌_수_없고_중단_뒤에는_끌_수_있다() throws Exception {
        String bid = startedCase();
        MvcResult off = heart(false, OWNER, WATCH_INST);
        assertEquals(raw(off), 409, off.getResponse().getStatus());
        assertEquals("WATCH_PREP_ACTIVE", json(off).path("detail").path("code").asText());
        assertEquals(200, cancel(bid, OWNER).getResponse().getStatus());
        MvcResult off2 = heart(false, OWNER, WATCH_INST);
        assertEquals(raw(off2), 200, off2.getResponse().getStatus());
        assertTrue(json(off2).path("changed").asBoolean());
    }

    @Test
    public void B15_B16_제출_칸은_409_WATCH_NEEDS_GOAL이고_다른_칸은_막지_않는다() throws Exception {
        String bid = legacyStartedCase(true);
        int checks0 = count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=?", bid);
        MvcResult r = mockMvc.perform(as(put("/bidcases/" + bid + "/prep/board-checks/PROPOSAL_SUBMIT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mark_cd\":\"DONE\",\"base_rev\":0}").header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check"), ASSIGNEE)).andReturn();
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("WATCH_NEEDS_GOAL", json(r).path("detail").path("code").asText());
        assertTrue("주인이 아니면 전환 요청 값이 없다", json(r).path("detail").path("convert").isNull() || json(r).path("detail").path("convert").isMissingNode());
        assertEquals(checks0, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE BID_CASE_ID=?", bid));
        MvcResult other = mockMvc.perform(as(put("/bidcases/" + bid + "/prep/board-checks/FIN_COMMITTEE").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mark_cd\":\"DONE\",\"base_rev\":0}").header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check"), ASSIGNEE)).andReturn();
        assertNotEquals(raw(other), "WATCH_NEEDS_GOAL", json(other).path("detail").path("code").asText());
    }

    @Test
    public void B15b_주인이_담당이면_전환_요청_값을_받는다() throws Exception {
        String bid = watchCase(OWNER);
        MvcResult s = start(bid, OWNER, "\"" + OWNER + "\"");
        assertEquals(raw(s), 200, s.getResponse().getStatus());
        MvcResult r = mockMvc.perform(as(put("/bidcases/" + bid + "/prep/board-checks/PROPOSAL_SUBMIT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mark_cd\":\"DONE\",\"base_rev\":0}").header("X-Screen-Id", "prep_dashboard").header("X-Button-Id", "dash_check"), OWNER)).andReturn();
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        JsonNode convert = json(r).path("detail").path("convert");
        assertEquals("TO_GOAL", convert.path("op_cd").asText());
        assertEquals(WATCH_INST, convert.path("institution_id").asText());
        assertTrue(convert.path("target_no").asInt() >= 1);
        assertTrue(convert.has("base_rev_no"));
    }

    @Test
    public void B18_관심_건이_진행_중이어도_목표_기관_제안_확정은_막지_않는다() throws Exception {
        startedCase();
        MvcResult g = postJson("/preps", OWNER, "{\"institution_id\":\"" + GOAL_INST + "\"}");
        assertEquals(raw(g), 201, g.getResponse().getStatus());
        assertEquals("목표 건의 출처", "GOAL", jdbc.queryForObject("SELECT ORIGIN_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, json(g).path("bid_case_id").asText()));
    }

    @Test
    public void B19_관심_건_담당자_변경_주인_복귀는_되고_다른_사람_추가와_주인_빼기는_400() throws Exception {
        String bid = legacyStartedCase(false);   // 주인이 담당이 아닌 기존 건
        assertEquals(404, change(bid, LEAD, "\"" + OWNER + "\"", "").getResponse().getStatus());
        JsonNode v0 = viewer(bid, OWNER);
        assertFalse(v0.path("is_assignee").asBoolean());
        assertTrue(v0.path("can_owner_rejoin").asBoolean());
        targetSettings.setApprovalSkip(true);
        try {   // 12-08 — 관심 건은 결재가 없으니 건너뛰기를 받지 않는다
            MvcResult skip = postJson("/bidcases/" + bid + "/prep/assignees/change", OWNER,
                    "{\"add_emp_nos\":[\"" + OWNER + "\"],\"remove_emp_nos\":[],\"reason\":\"가상 변경\",\"skip_approval\":true}");
            assertEquals(raw(skip), 400, skip.getResponse().getStatus());
            assertEquals("APPROVAL_SKIP_NOT_NEEDED", json(skip).path("detail").path("code").asText());
        } finally {
            targetSettings.setApprovalSkip(false);
        }
        int act0 = count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid);
        MvcResult other = change(bid, OWNER, "\"" + LEAD + "\"", "");
        assertEquals(raw(other), 400, other.getResponse().getStatus());
        assertEquals("WATCH_SOLO_ASSIGNEE", json(other).path("detail").path("code").asText());
        assertEquals(act0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        int toLead0 = count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=? AND KIND=?", LEAD, NOTICE_KIND);
        MvcResult back = change(bid, OWNER, "\"" + OWNER + "\"", "");
        assertEquals(raw(back), 200, back.getResponse().getStatus());
        assertEquals("DIRECT", json(back).path("mode").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGN_LOG WHERE BID_CASE_ID=? AND ACTION_CD='ADD' AND TARGET_EMP_NO=? AND ACTOR_EMP_NO=?", bid, OWNER, OWNER));
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ASSIGNEE_CHANGE' AND OUTCOME='OK'", bid) >= 1);
        assertEquals(toLead0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=? AND KIND=?", LEAD, NOTICE_KIND));
        assertTrue(viewer(bid, OWNER).path("is_assignee").asBoolean());
        for (String who : new String[] {OWNER, ASSIGNEE}) {   // 주인 자신도, 기존 다른 담당도 주인을 못 뺀다
            MvcResult rm = change(bid, who, "", "\"" + OWNER + "\"");
            assertEquals(who, 400, rm.getResponse().getStatus());
            assertEquals("WATCH_OWNER_FIXED", json(rm).path("detail").path("code").asText());
        }
        MvcResult solo = change(bid, OWNER, "", "\"" + ASSIGNEE + "\"");   // 기존 다른 담당 빼기는 된다
        assertEquals(raw(solo), 200, solo.getResponse().getStatus());
        assertEquals(1, json(solo).path("assignee_count").asInt());
    }

    @Test
    public void B20_목표로_전환되면_잠금이_풀리고_담당자_변경은_목표_건_규칙을_탄다() throws Exception {
        String bid = startedCase();
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD='GOAL' WHERE BID_CASE_ID=?", bid);   // promote 와 같은 칸(이력·감사는 이 시험 범위 밖 — WatchGoalCarryApiTest)
        flushCache();
        JsonNode v = viewer(bid, OWNER);
        assertFalse(v.path("watch_case").asBoolean());
        assertFalse(v.path("assignee_locked").asBoolean());
        String mode = v.path("assignee_change_mode").asText();   // 12-22 — 담당 전원이 요청자 팀이면 DIRECT, 팀이 다르면 APPROVAL
        assertTrue(mode, "APPROVAL".equals(mode) || "DIRECT".equals(mode));
        MvcResult r = change(bid, OWNER, "\"" + ASSIGNEE + "\"", "");
        assertNotEquals(raw(r), "WATCH_SOLO_ASSIGNEE", json(r).path("detail").path("code").asText());
        MvcResult rm = change(bid, OWNER, "", "\"" + OWNER + "\"");
        assertNotEquals(raw(rm), "WATCH_OWNER_FIXED", json(rm).path("detail").path("code").asText());
    }

    @Test
    public void 관심_건은_개설_결재와_기획승인_결재를_올릴_수_없다() throws Exception {
        String bid = legacyStartedCase(true);
        int reqs0 = count("SELECT COUNT(*) FROM APPROVAL_REQUEST");
        MvcResult plan = postJson("/bidcases/" + bid + "/prep/plan-approval-requests", ASSIGNEE, "");
        assertEquals(raw(plan), 409, plan.getResponse().getStatus());
        assertEquals("WATCH_APPROVAL_BLOCKED", json(plan).path("detail").path("code").asText());
        assertEquals(reqs0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST"));
    }

    @Test
    public void 설정_사본은_모든_환경에서_관심_기관_제안_준비가_켜져_있다() throws Exception {
        for (String env : new String[] {"prod", "stg", "dev", "local", "out-local"}) {
            File f = new File("config-envs/" + env + "/application.properties");   // surefire 작업 폴더 = kgi-ggreport-web
            assertTrue("설정 사본 없음: " + env, f.isFile());
            Properties p = new Properties();
            try (Reader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
                p.load(r);
            }
            assertEquals(env, "true", String.valueOf(p.getProperty("ggreport.prep.watch.enabled")).trim());
        }
    }
}
