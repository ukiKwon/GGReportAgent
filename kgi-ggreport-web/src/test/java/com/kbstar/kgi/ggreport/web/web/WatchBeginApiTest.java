package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.PrepWatchSwitch;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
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
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 140 C3'-1 — POST /preps/watch/begin ([제안 사전준비] 확인) 시험 B1~B11(B12 전역 RETRY 는 이번 단위 밖이라 생략).
 * 정본: handoff/agents/backend-dev/2026-12-06_1235_a50c8ce0.md '4. 테스트'. 시드·도우미는 WatchPrepApiTest 와 같다.
 * 영업팀 1대리 3918264(OWNER)·윤서준 3361829(ASSIGNEE), 디자이너 7130526. 목표 기관 nowon(올해 목표 시드), 관심 기관 dobong.
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class WatchBeginApiTest {

    private static final String OWNER = "3918264";
    private static final String ASSIGNEE = "3361829";
    private static final String DESIGNER = "7130526";
    private static final String GOAL_INST = "nowon";
    private static final String WATCH_INST = "dobong";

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
        targetSettings.setApprovalRequired(true);
        com.kbstar.kgi.ggreport.web.support.TestTeams.assignLocal(jdbc, OWNER, ASSIGNEE);   // 12-16 — 팀 미배정은 목표 지정 불가, nowon·dobong 은 지자체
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

    private static String instBody(String inst) {
        return "{\"institution_id\":\"" + inst + "\"}";
    }

    /** begin 호출 — 화면·버튼을 지정한다. */
    private MvcResult begin(String emp, String body, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = post("/preps/watch/begin").contentType(MediaType.APPLICATION_JSON).content(body);
        if (screen != null) {
            b = b.header("X-Screen-Id", screen);
        }
        if (button != null) {
            b = b.header("X-Button-Id", button);
        }
        return mockMvc.perform(as(b, emp)).andReturn();
    }

    private MvcResult begin(String emp, String inst) throws Exception {
        return begin(emp, instBody(inst), "bid_board", "watch_prep");
    }

    private MvcResult heart(String emp, String inst) throws Exception {
        return mockMvc.perform(as(put("/institutions/" + inst + "/my-watch")
                .header("X-Screen-Id", "map_popover").header("X-Button-Id", "toggle_watch_heart"), emp)).andReturn();
    }

    private MvcResult confirmWatch(String emp, String inst) throws Exception {
        return mockMvc.perform(as(post("/preps/watch").contentType(MediaType.APPLICATION_JSON).content(instBody(inst))
                .header("X-Screen-Id", "map_popover").header("X-Button-Id", "watch_prep"), emp)).andReturn();
    }

    private MvcResult change(String emp, String body) throws Exception {
        return mockMvc.perform(as(post("/bid-targets/changes").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Screen-Id", "bid_board").header("X-Button-Id", "submit_target_change"), emp)).andReturn();
    }

    private int y() {
        return Integer.parseInt(com.kbstar.kgi.ggreport.web.support.Times.todayKst().substring(0, 4));
    }

    /** emp 의 기관 ♥ 행 수(모든 REV). */
    private int watchRows(String emp, String inst) {
        return count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND WATCH_EMP_NO=?", inst, emp);
    }

    private int prepRows() {
        return count("SELECT COUNT(*) FROM BID_PREP");
    }

    private void userPerm(String emp, String menu, int view, int edit) {
        jdbc.update("DELETE FROM USER_MENU_PERMS WHERE EMP_NO=? AND MENU_KEY=?", emp, menu);
        jdbc.update("INSERT INTO USER_MENU_PERMS (EMP_NO, MENU_KEY, CAN_VIEW, CAN_WRITE, CAN_EDIT, CAN_APPROVE, UPDATED_AT)"
                + " VALUES (?,?,?,0,?,0,'2026-11-17T00:00:00+00:00')", emp, menu, view, edit);   // @Transactional 롤백으로 원복
    }

    // ── 시험 ────────────────────────────────────────────────────────

    @Test
    public void B1_신규는_201_출처_WATCH_하트_연결_감사_OK_접근기록에_기관_id가_없다() throws Exception {
        MvcResult r = begin(OWNER, WATCH_INST);
        assertEquals(raw(r), 201, r.getResponse().getStatus());
        JsonNode out = json(r);
        String bid = out.path("bid_case_id").asText();
        assertFalse(out.path("existing").asBoolean());
        assertTrue(out.path("watch_created").asBoolean());
        assertEquals("WATCH", out.path("origin_cd").asText());
        assertEquals("WATCH", jdbc.queryForObject("SELECT ORIGIN_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid));
        assertEquals(OWNER, jdbc.queryForObject("SELECT ORIGIN_EMP_NO FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid));
        assertEquals("♥ 의 최신 REV 가 건에 이어진다", 1, count("SELECT COUNT(*) FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.WATCH_EMP_NO=? AND b.BID_CASE_ID=?"
                + " AND b.REV_NO=(SELECT MAX(n.REV_NO) FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID=b.INSTITUTION_ID AND n.TARGET_NO=b.TARGET_NO)", WATCH_INST, OWNER, bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='WATCH_CONFIRM' AND OUTCOME='OK'"
                + " AND SCREEN_ID='bid_board' AND BUTTON_ID='watch_prep'", bid));
        String detail = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE DETAIL LIKE 'prep case=" + bid + "%'", String.class).toString();
        assertTrue(detail, detail.contains("code=WATCH_BEGIN") && detail.contains("watch_created=1"));
        assertFalse("기관 id 가 접근 기록에 없다", detail.contains(WATCH_INST));
        // 12-11 ① — 확인 한 번으로 주인 혼자 담당·진행 중
        assertEquals("IN_PROGRESS", out.path("state_cd").asText());
        assertTrue(out.path("started").asBoolean());
        assertTrue(detail, detail.contains("started=1"));
        assertEquals("IN_PROGRESS", jdbc.queryForObject("SELECT STATE_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND EMP_NO=? AND ACTIVE_YN=1", bid, OWNER));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='OPEN_START'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='OPEN_START' AND OUTCOME='OK'", bid));
        assertEquals("주인 혼자라 시작 쪽지가 없다", 0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE CONTENT LIKE '[관심 기관 제안 준비 시작]%'"));
    }

    @Test
    public void B12_확정됨에_멈춘_내_관심_건은_begin이_이어서_시작하고_다시_하면_쓰기가_없다() throws Exception {
        assertEquals(201, heart(OWNER, WATCH_INST).getResponse().getStatus());
        MvcResult c = confirmWatch(OWNER, WATCH_INST);
        assertEquals(raw(c), 201, c.getResponse().getStatus());
        String bid = json(c).path("bid_case_id").asText();
        MvcResult r = begin(OWNER, WATCH_INST);
        assertEquals(raw(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("existing").asBoolean());
        assertTrue(json(r).path("started").asBoolean());
        assertEquals("IN_PROGRESS", json(r).path("state_cd").asText());
        assertEquals(bid, json(r).path("bid_case_id").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND EMP_NO=? AND ACTIVE_YN=1", bid, OWNER));
        int acts = count("SELECT COUNT(*) FROM BID_PREP_ACT");
        MvcResult again = begin(OWNER, WATCH_INST);
        assertEquals(raw(again), 200, again.getResponse().getStatus());
        assertFalse(json(again).path("started").asBoolean());
        assertEquals(acts, count("SELECT COUNT(*) FROM BID_PREP_ACT"));
    }

    @Test
    public void B13_begin_직후_사전준비_시작을_다시_부르면_409_STATE_CHANGED() throws Exception {
        MvcResult r = begin(OWNER, WATCH_INST);
        assertEquals(raw(r), 201, r.getResponse().getStatus());
        String bid = json(r).path("bid_case_id").asText();
        MvcResult s = mockMvc.perform(as(post("/bidcases/" + bid + "/prep/start").contentType(MediaType.APPLICATION_JSON).content("{}")
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "open_start"), OWNER)).andReturn();
        assertEquals(raw(s), 409, s.getResponse().getStatus());
        assertEquals("STATE_CHANGED", json(s).path("detail").path("code").asText());
    }

    @Test
    public void B2_같은_요청을_다시_하면_200_existing_쓰기_변화_없음() throws Exception {
        MvcResult first = begin(OWNER, WATCH_INST);
        assertEquals(raw(first), 201, first.getResponse().getStatus());
        String bid = json(first).path("bid_case_id").asText();
        int preps = prepRows();
        int targets = count("SELECT COUNT(*) FROM INST_BID_TARGET");
        int acts = count("SELECT COUNT(*) FROM BID_PREP_ACT");
        MvcResult again = begin(OWNER, WATCH_INST);
        assertEquals(raw(again), 200, again.getResponse().getStatus());
        assertTrue(json(again).path("existing").asBoolean());
        assertFalse(json(again).path("watch_created").asBoolean());
        assertEquals(bid, json(again).path("bid_case_id").asText());
        assertEquals(preps, prepRows());
        assertEquals(targets, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
        assertEquals("기존 건 응답에는 새 감사를 쓰지 않는다", acts, count("SELECT COUNT(*) FROM BID_PREP_ACT"));
    }

    @Test
    public void B3_하트를_미리_켜_두었으면_201_watch_created_false() throws Exception {
        int s = heart(OWNER, WATCH_INST).getResponse().getStatus();
        assertTrue(s == 200 || s == 201);
        MvcResult r = begin(OWNER, WATCH_INST);
        assertEquals(raw(r), 201, r.getResponse().getStatus());
        assertFalse(json(r).path("watch_created").asBoolean());
        assertFalse(json(r).path("existing").asBoolean());
        assertEquals("WATCH", json(r).path("origin_cd").asText());
    }

    @Test
    public void B4_올해_목표_기관은_409_ALREADY_GOAL_하트도_건도_만들지_않는다() throws Exception {
        int preps = prepRows();
        MvcResult r = begin(OWNER, GOAL_INST);
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("ALREADY_GOAL", json(r).path("detail").path("code").asText());
        assertEquals(0, watchRows(OWNER, GOAL_INST));
        assertEquals(preps, prepRows());
    }

    @Test
    public void B5_스위치가_꺼져_있으면_409_WATCH_PREP_OFF() throws Exception {
        watchSwitch.setForTest(Boolean.FALSE);
        int preps = prepRows();
        MvcResult r = begin(OWNER, WATCH_INST);
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("WATCH_PREP_OFF", json(r).path("detail").path("code").asText());
        assertEquals(0, watchRows(OWNER, WATCH_INST));
        assertEquals(preps, prepRows());
    }

    @Test
    public void B5b_스위치가_꺼져_있으면_없는_기관_id_여도_404가_아니라_409_WATCH_PREP_OFF() throws Exception {
        watchSwitch.setForTest(Boolean.FALSE);
        int preps = prepRows();
        MvcResult r = begin(OWNER, "nosuchinst");
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("WATCH_PREP_OFF", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE WATCH_EMP_NO=? AND INSTITUTION_ID=?", OWNER, "nosuchinst"));
        assertEquals(preps, prepRows());
    }

    @Test
    public void B5c_watch_prep_enabled_키는_스위치를_그대로_따른다() throws Exception {
        for (boolean on : new boolean[] {true, false}) {
            watchSwitch.setForTest(Boolean.valueOf(on));
            MvcResult t = mockMvc.perform(as(get("/bid-targets"), OWNER)).andReturn();
            assertEquals(raw(t), 200, t.getResponse().getStatus());
            assertTrue(raw(t), json(t).has("watch_prep_enabled"));
            assertEquals(raw(t), on, json(t).path("watch_prep_enabled").asBoolean());
            MvcResult w = mockMvc.perform(as(get("/my-watch"), OWNER)).andReturn();
            assertEquals(raw(w), 200, w.getResponse().getStatus());
            assertTrue(raw(w), json(w).has("watch_prep_enabled"));
            assertEquals(raw(w), on, json(w).path("watch_prep_enabled").asBoolean());
        }
    }

    @Test
    public void B6_디자이너는_403이고_접근기록과_감사에_DENIED가_남는다() throws Exception {
        int acts0 = count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='WATCH_CONFIRM' AND OUTCOME='DENIED'");
        MvcResult r = begin(DESIGNER, WATCH_INST);
        assertEquals(raw(r), 403, r.getResponse().getStatus());
        assertEquals(acts0 + 1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='WATCH_CONFIRM' AND OUTCOME='DENIED'"));
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH='/preps/watch/begin' AND STATUS_CODE=403", DESIGNER) >= 1);
        assertEquals(0, watchRows(DESIGNER, WATCH_INST));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE ORIGIN_CD='WATCH'"));
    }

    @Test
    public void B6b_지도_메뉴_조회_권한이_없는_영업_직원은_403_DENIED_하트_0행() throws Exception {
        userPerm(ASSIGNEE, "map", 0, 0);
        int acts0 = count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='WATCH_CONFIRM' AND OUTCOME='DENIED'");
        MvcResult r = begin(ASSIGNEE, WATCH_INST);
        assertEquals(raw(r), 403, r.getResponse().getStatus());
        assertEquals(acts0 + 1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='WATCH_CONFIRM' AND OUTCOME='DENIED'"));
        assertTrue("qa P3 Q6 — 지도 메뉴 403 도 접근 이력에 남는다",
                count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EMP_NO=? AND REQ_PATH='/preps/watch/begin' AND STATUS_CODE=403", ASSIGNEE) >= 1);
        assertEquals(0, watchRows(ASSIGNEE, WATCH_INST));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE ORIGIN_CD='WATCH'"));
    }

    @Test
    public void B7_입력_오류_본문_target_no_bid_case_id_빈_본문은_400_없는_기관은_404() throws Exception {
        assertEquals(400, begin(OWNER, "{\"institution_id\":\"" + WATCH_INST + "\",\"target_no\":1}", "bid_board", "watch_prep").getResponse().getStatus());
        assertEquals(400, begin(OWNER, "{\"institution_id\":\"" + WATCH_INST + "\",\"bid_case_id\":\"x\"}", "bid_board", "watch_prep").getResponse().getStatus());
        assertEquals(400, begin(OWNER, "{}", "bid_board", "watch_prep").getResponse().getStatus());
        assertEquals(404, begin(OWNER, "nosuchinst").getResponse().getStatus());
        assertEquals(0, watchRows(OWNER, WATCH_INST));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE ORIGIN_CD='WATCH'"));
    }

    @Test
    public void B8_begin_뒤_올해_목표가_생기면_주인은_200_existing_다른_영업은_409_ALREADY_GOAL() throws Exception {
        MvcResult r = begin(OWNER, WATCH_INST);
        assertEquals(raw(r), 201, r.getResponse().getStatus());
        String bid = json(r).path("bid_case_id").asText();
        assertTrue("목표 시드", TestGoals.seedThisYear(jdbc, WATCH_INST) != null);
        MvcResult own = begin(OWNER, WATCH_INST);
        assertEquals(raw(own), 200, own.getResponse().getStatus());
        assertTrue(json(own).path("existing").asBoolean());
        assertEquals(bid, json(own).path("bid_case_id").asText());
        MvcResult other = begin(ASSIGNEE, WATCH_INST);
        assertEquals(raw(other), 409, other.getResponse().getStatus());
        assertEquals("ALREADY_GOAL", json(other).path("detail").path("code").asText());
    }

    @Test
    public void B9_화면_이름_3종은_유효하고_버튼이_confirm_이면_UNKNOWN_으로_남기되_거절하지_않는다() throws Exception {
        String[] screens = {"map_popover", "bid_notice", "bid_board"};
        String[] insts = {WATCH_INST, "mapo", "jung"};
        for (int i = 0; i < screens.length; i++) {
            MvcResult r = begin(OWNER, instBody(insts[i]), screens[i], "watch_prep");
            assertEquals(screens[i] + " " + raw(r), 201, r.getResponse().getStatus());
            String bid = json(r).path("bid_case_id").asText();
            assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='WATCH_CONFIRM' AND OUTCOME='OK'"
                    + " AND SCREEN_ID=? AND BUTTON_ID='watch_prep' AND UI_VALID=1", bid, screens[i]));
        }
        MvcResult c = begin(OWNER, instBody("jongno"), "bid_board", "confirm");
        assertEquals(raw(c), 201, c.getResponse().getStatus());
        String bid = json(c).path("bid_case_id").asText();
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='WATCH_CONFIRM' AND OUTCOME='OK'"
                + " AND BUTTON_ID='UNKNOWN' AND UI_VALID=0", bid));
    }

    @Test
    public void B10_남이_올린_올해_ADD_결재가_있어도_201_pending_true_mine_false_본문에_상대_사번_없음() throws Exception {
        MvcResult add = change(ASSIGNEE, "{\"reason\":\"가상 추가\",\"items\":[{\"institution_id\":\"" + WATCH_INST
                + "\",\"op_cd\":\"ADD\",\"tag_cd\":\"NEW\",\"target_year\":" + y() + "}]}");
        assertTrue(raw(add), add.getResponse().getStatus() < 300);
        MvcResult r = begin(OWNER, WATCH_INST);
        assertEquals(raw(r), 201, r.getResponse().getStatus());
        assertTrue(json(r).path("goal_request_pending").asBoolean());
        assertFalse(json(r).path("goal_request_mine").asBoolean());
        assertFalse("요청자 사번이 본문에 없다", raw(r).contains(ASSIGNEE));
    }

    /** 본인 ♥ 의 목표 전환 결재가 걸려 있어도 /preps/watch 는 막히지 않는다(사용자 12-04 밤). C3'-2 에서 승인 쪽이 ♥ 연결 REV 를 받아 주므로(E3) 더는 알려진 한계가 아니다 — WatchGoalCarryApiTest G8. */
    @Test
    public void B11_본인_하트_TO_GOAL_결재_중에도_201_begin은_200_existing() throws Exception {
        MvcResult h = heart(OWNER, WATCH_INST);
        assertTrue(raw(h), h.getResponse().getStatus() == 200 || h.getResponse().getStatus() == 201);
        int no = jdbc.queryForObject("SELECT MAX(b.TARGET_NO) FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.WATCH_EMP_NO=?"
                + " AND b.REV_NO=(SELECT MAX(n.REV_NO) FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID=b.INSTITUTION_ID AND n.TARGET_NO=b.TARGET_NO)",
                Integer.class, WATCH_INST, OWNER);
        int rev = jdbc.queryForObject("SELECT MAX(REV_NO) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND TARGET_NO=?", Integer.class, WATCH_INST, no);
        MvcResult tg = change(OWNER, "{\"reason\":\"가상 목표 전환\",\"items\":[{\"institution_id\":\"" + WATCH_INST
                + "\",\"op_cd\":\"TO_GOAL\",\"target_no\":" + no + ",\"base_rev_no\":" + rev + ",\"target_year\":" + y() + "}]}");
        assertTrue(raw(tg), tg.getResponse().getStatus() < 300);   // 결재 대기 — 승인은 하지 않는다
        MvcResult c = confirmWatch(OWNER, WATCH_INST);
        assertEquals("예전에는 409 CHANGE_PENDING " + raw(c), 201, c.getResponse().getStatus());
        MvcResult r = begin(OWNER, WATCH_INST);
        assertEquals(raw(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("existing").asBoolean());
        assertTrue(json(r).path("goal_request_pending").asBoolean());
        assertTrue(json(r).path("goal_request_mine").asBoolean());
    }

    // ── 140 C3'-2 — qa P3 Q1~Q8 보강(정본: handoff/agents/backend-dev/2026-12-06_2256_a88769f7.md '4. 테스트') ──────────────
    // Q4b(BidCaseCommandService.create 가 RuntimeException)·Q5(CannotAcquireLockException)는 @SpyBean 이 AppTest 의 단일 컨텍스트 규칙을 깨므로 여기 두지 않았다.
    // Q5 는 WatchBeginRetryTest(컨텍스트 없는 컨트롤러 시험), Q4b 는 건너뜀 — 보고서 참조.

    private MvcResult abort(String emp, String bid) throws Exception {
        return mockMvc.perform(as(post("/bidcases/" + bid + "/prep/cancel").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"가상 중단\"}"), emp)).andReturn();
    }

    private List<String> accessDetails(String like) {
        return jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE DETAIL LIKE ? ORDER BY LOG_ID", String.class, like);
    }

    /** ♥ 의 최신 줄이 잇고 있는 건 번호(없으면 null). */
    private String heartCase(String emp, String inst) {
        List<String> l = jdbc.queryForList("SELECT b.BID_CASE_ID FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.WATCH_EMP_NO=? AND b.KIND_CD='WATCH'"
                + " AND b.REV_NO=(SELECT MAX(n.REV_NO) FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID=b.INSTITUTION_ID AND n.TARGET_NO=b.TARGET_NO)", String.class, inst, emp);
        return l.isEmpty() ? null : l.get(0);
    }

    @Test
    public void Q1_형식_밖_기관_id는_begin_공백_포함도_confirm_슬래시_포함도_400이고_쓰기가_없다() throws Exception {
        int preps = prepRows();
        int targets = count("SELECT COUNT(*) FROM INST_BID_TARGET");
        assertEquals(400, begin(OWNER, instBody("a b"), "bid_board", "watch_prep").getResponse().getStatus());
        assertEquals(400, confirmWatch(OWNER, "a/b").getResponse().getStatus());
        assertEquals(preps, prepRows());
        assertEquals(targets, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
    }

    @Test
    public void Q2_같은_요청을_다시_하면_접근_이력에_WATCH_EXISTING_watch_created_0이_남는다() throws Exception {
        MvcResult first = begin(OWNER, WATCH_INST);
        assertEquals(raw(first), 201, first.getResponse().getStatus());
        String bid = json(first).path("bid_case_id").asText();
        assertEquals(200, begin(OWNER, WATCH_INST).getResponse().getStatus());
        boolean found = false;
        for (String d : accessDetails("prep case=" + bid + "%")) {
            if (d.contains("code=WATCH_EXISTING") && d.contains("watch_created=0")) {
                found = true;
            }
        }
        assertTrue(accessDetails("prep case=" + bid + "%").toString(), found);
    }

    @Test
    public void Q3a_begin_뒤_중단하고_다시_begin하면_201_새_건이고_하트가_새_건에_이어진다() throws Exception {
        MvcResult first = begin(OWNER, WATCH_INST);
        assertEquals(raw(first), 201, first.getResponse().getStatus());
        String bid1 = json(first).path("bid_case_id").asText();
        MvcResult un = abort(OWNER, bid1);   // 12-11 ① — begin 한 건은 진행 중이라 확정 취소 대신 중단(♥ 연결도 풀린다)
        assertEquals(raw(un), 200, un.getResponse().getStatus());
        MvcResult again = begin(OWNER, WATCH_INST);
        assertEquals(raw(again), 201, again.getResponse().getStatus());
        String bid2 = json(again).path("bid_case_id").asText();
        assertFalse(json(again).path("existing").asBoolean());
        assertFalse("끝난 건이 아니라 연결 없던 ♥ 라 옮김이 아니다", json(again).path("relinked").asBoolean());
        assertTrue(!bid1.equals(bid2));
        assertEquals(bid2, heartCase(OWNER, WATCH_INST));
    }

    @Test
    public void Q3b_P2a_하트가_목표_건에_이어져_있으면_begin도_confirm도_201_새_건으로_연결을_옮기고_begin은_relinked_1이_남는다() throws Exception {
        MvcResult first = begin(OWNER, WATCH_INST);
        assertEquals(raw(first), 201, first.getResponse().getStatus());
        String bid1 = json(first).path("bid_case_id").asText();
        assertEquals(1, jdbc.update("UPDATE BID_PREP SET ORIGIN_CD='GOAL' WHERE BID_CASE_ID=?", bid1));   // 옛 자료 흉내(12-04 이전: ♥ 가 목표 건을 가리킴)
        MvcResult again = begin(OWNER, WATCH_INST);
        assertEquals(raw(again), 201, again.getResponse().getStatus());
        String bid2 = json(again).path("bid_case_id").asText();
        assertTrue(json(again).path("relinked").asBoolean());
        assertTrue(!bid1.equals(bid2));
        assertEquals("WATCH", jdbc.queryForObject("SELECT ORIGIN_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid2));
        assertEquals(bid2, heartCase(OWNER, WATCH_INST));
        boolean found = false;
        for (String d : accessDetails("prep case=" + bid2 + "%")) {
            if (d.contains("relinked=1")) {
                found = true;
            }
        }
        assertTrue(accessDetails("prep case=" + bid2 + "%").toString(), found);

        assertEquals(1, jdbc.update("UPDATE BID_PREP SET ORIGIN_CD='GOAL' WHERE BID_CASE_ID=?", bid2));
        MvcResult c = confirmWatch(OWNER, WATCH_INST);   // /preps/watch 도 같은 판정(K11)
        assertEquals(raw(c), 201, c.getResponse().getStatus());
        assertTrue(json(c).path("relinked").asBoolean());
        assertEquals(json(c).path("bid_case_id").asText(), heartCase(OWNER, WATCH_INST));
        boolean foundConfirm = false;   // P3-2 — /preps/watch 접근 이력에도 relinked=1(건 번호 외 정보 없음)
        for (String d : accessDetails("prep case=" + json(c).path("bid_case_id").asText() + "%")) {
            if (d.contains("code=WATCH_CONFIRM") && d.contains("relinked=1")) {
                foundConfirm = true;
            }
        }
        assertTrue(accessDetails("prep case=" + json(c).path("bid_case_id").asText() + "%").toString(), foundConfirm);
    }

    @Test
    public void P2b_내_관심_진행_건이면_begin은_200_existing_confirm은_409_PREP_ALREADY_ACTIVE() throws Exception {
        MvcResult first = begin(OWNER, WATCH_INST);
        assertEquals(raw(first), 201, first.getResponse().getStatus());
        assertEquals(200, begin(OWNER, WATCH_INST).getResponse().getStatus());
        MvcResult c = confirmWatch(OWNER, WATCH_INST);
        assertEquals(raw(c), 409, c.getResponse().getStatus());
        assertEquals("PREP_ALREADY_ACTIVE", json(c).path("detail").path("code").asText());
    }

    @Test
    public void Q4a_내년_목표_기관에_내_TO_WATCH_결재가_대기면_begin은_409_CHANGE_PENDING_하트도_건도_0() throws Exception {
        jdbc.update("INSERT INTO INST_BID_TARGET (INSTITUTION_ID, TARGET_NO, REV_NO, ACTION_CD, KIND_CD, TARGET_YEAR, TAG_CD, MEMO, OWNER_EMP_NO, OWNER_NAME,"
                + " CANCEL_REASON_CD, CANCEL_REASON_ETC, EDITOR_EMP_NO, EDITOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, WATCH_EMP_NO)"
                + " VALUES (?,1,1,'SAVE','GOAL',?,'NEW',NULL,NULL,NULL,NULL,NULL,'3918264','1대리',0,'bid_board','seed',1,'2026-11-18T00:00:00+09:00',NULL)",
                WATCH_INST, y() + 1);
        MvcResult tw = change(OWNER, "{\"reason\":\"가상 관심으로\",\"items\":[{\"institution_id\":\"" + WATCH_INST
                + "\",\"op_cd\":\"TO_WATCH\",\"target_no\":1,\"base_rev_no\":1}]}");
        assertTrue(raw(tw), tw.getResponse().getStatus() < 300);
        int preps = prepRows();
        MvcResult r = begin(OWNER, WATCH_INST);
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        assertEquals("CHANGE_PENDING", json(r).path("detail").path("code").asText());
        assertEquals(0, watchRows(OWNER, WATCH_INST));
        assertEquals(preps, prepRows());
    }

    @Test
    public void Q7_신규_begin의_하트_첫_줄에_화면_bid_board_버튼_watch_prep이_남는다() throws Exception {
        MvcResult r = begin(OWNER, WATCH_INST);
        assertEquals(raw(r), 201, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND WATCH_EMP_NO=? AND REV_NO=1 AND SCREEN_ID='bid_board' AND BUTTON_ID='watch_prep'",
                WATCH_INST, OWNER));
    }

    /** 12-16 — 시드 올해 목표의 입력자를 바꾸고 결재 연결을 뗀다(설정 팀 판정은 입력자 경로). */
    private void setGoalEditor(String emp) {
        jdbc.update("UPDATE INST_BID_TARGET SET EDITOR_EMP_NO=?, APPROVAL_REQ_ID=NULL WHERE INSTITUTION_ID=? AND KIND_CD='GOAL' AND TARGET_YEAR=?",
                emp, GOAL_INST, y());
    }

    private boolean listHas(String path, String emp, String bid) throws Exception {
        MvcResult r = mockMvc.perform(as(get(path), emp)).andReturn();
        assertEquals(raw(r), 200, r.getResponse().getStatus());
        for (JsonNode it : json(r)) {
            if (bid.equals(it.path("bid_case_id").asText())) return true;
        }
        return false;
    }

    @Test
    public void T1_다른_팀이_설정한_목표_기관에서도_begin이_열리고_관심_목록에만_보인다() throws Exception {
        com.kbstar.kgi.ggreport.web.support.TestTeams.assign(jdbc, com.kbstar.kgi.ggreport.web.support.TestTeams.PUBLIC, ASSIGNEE);
        setGoalEditor(ASSIGNEE);   // 목표는 공공기관팀이 설정, OWNER 는 지자체팀
        int goals = count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND KIND_CD='GOAL'", GOAL_INST);
        MvcResult r = begin(OWNER, GOAL_INST);
        int s = r.getResponse().getStatus();
        assertTrue(raw(r), s == 200 || s == 201);
        assertEquals("WATCH", json(r).path("origin_cd").asText());
        String bid = json(r).path("bid_case_id").asText();
        assertTrue("관심 목록에 시작한 사람에게 보인다", listHas("/preps/watch", OWNER, bid));
        assertFalse("목표 목록에는 없다", listHas("/preps", OWNER, bid));
        assertEquals("목표 행은 그대로", goals, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND KIND_CD='GOAL'", GOAL_INST));
    }

    @Test
    public void T2_설정_팀을_알_수_없고_종류도_빈_목표_기관은_begin이_열린다() throws Exception {
        setGoalEditor("0000000");   // USERS 에 없는 입력자 — 설정 팀 불명
        com.kbstar.kgi.ggreport.web.support.TestTeams.setInstType(jdbc, GOAL_INST, "");   // 종류 없음 → 소관 팀 환산 불가 = 미상(사용자 12-16: 열어 준다)
        MvcResult r = begin(OWNER, GOAL_INST);
        int s = r.getResponse().getStatus();
        assertTrue(raw(r), s == 200 || s == 201);
        assertEquals("WATCH", json(r).path("origin_cd").asText());
    }

    /** 사용자 12-16 — 설정 팀을 모르는 목표(부장 직접 지정 등)는 기관 종류의 소관 팀이 설정한 것으로 본다. nowon = 지자체. */
    @Test
    public void T4_부장이_직접_정한_지자체_기관_목표는_지자체팀원은_409_공공기관팀원은_열린다() throws Exception {
        setGoalEditor("0000000");   // 설정 팀 불명 → 지자체 → 지자체팀
        MvcResult same = begin(OWNER, GOAL_INST);
        assertEquals(raw(same), 409, same.getResponse().getStatus());
        assertEquals("ALREADY_GOAL", json(same).path("detail").path("code").asText());

        com.kbstar.kgi.ggreport.web.support.TestTeams.assign(jdbc, com.kbstar.kgi.ggreport.web.support.TestTeams.PUBLIC, ASSIGNEE);
        MvcResult other = begin(ASSIGNEE, GOAL_INST);
        int s = other.getResponse().getStatus();
        assertTrue(raw(other), s == 200 || s == 201);
        assertEquals("WATCH", json(other).path("origin_cd").asText());
    }

    @Test
    public void T5_소관_표_밖_종류_목표도_설정_팀_불명이면_열린다() throws Exception {
        setGoalEditor("0000000");
        com.kbstar.kgi.ggreport.web.support.TestTeams.setInstType(jdbc, GOAL_INST, "자치구");   // 소관 표 밖
        MvcResult r = begin(OWNER, GOAL_INST);
        int s = r.getResponse().getStatus();
        assertTrue(raw(r), s == 200 || s == 201);
    }

    @Test
    public void T3_내_팀이_설정한_목표는_여전히_409_내_유효_팀이_없으면_409() throws Exception {
        setGoalEditor(ASSIGNEE);   // ASSIGNEE 도 지자체팀 — 같은 팀
        MvcResult same = begin(OWNER, GOAL_INST);
        assertEquals(raw(same), 409, same.getResponse().getStatus());
        assertEquals("ALREADY_GOAL", json(same).path("detail").path("code").asText());

        com.kbstar.kgi.ggreport.web.support.TestTeams.assign(jdbc, com.kbstar.kgi.ggreport.web.support.TestTeams.PUBLIC, ASSIGNEE);
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD=NULL WHERE EMP_NO=?", OWNER);   // 내 팀 없음 — fail-closed
        MvcResult noTeam = begin(OWNER, GOAL_INST);
        assertEquals(raw(noTeam), 409, noTeam.getResponse().getStatus());
        assertEquals("ALREADY_GOAL", json(noTeam).path("detail").path("code").asText());
    }

    @Test
    public void Q8_올해_목표_기관_409의_접근_이력은_코드만_남기고_기관_id가_없다() throws Exception {
        MvcResult r = begin(OWNER, GOAL_INST);
        assertEquals(raw(r), 409, r.getResponse().getStatus());
        List<String> d = accessDetails("prep watch begin%");
        assertTrue(d.toString(), d.contains("prep watch begin 409 ALREADY_GOAL"));
        for (String s : d) {
            assertFalse(s, s.contains(GOAL_INST));
        }
    }
}
