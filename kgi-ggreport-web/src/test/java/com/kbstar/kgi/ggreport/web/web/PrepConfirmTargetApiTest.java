package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 125 S3b — 제안 확정에 목표 건 연결(target_no·bid_title), 확정 취소·중단의 연결 해제, 시작 판정(건 단위).
 * 설계 backend-dev a74f4551 시험 1~13·15 + security a935ab0e T17~T22·T24·T25(현황판 줄 14·16·T23 은 커밋 B, T26 은 closedCheck 몫).
 * 사람: 영업팀 1대리 3918264·윤서준 3361829, 영업팀장 2과장 5047192(같은 팀)·11부부장 5640327(다른 팀). 기관 jongno(목표 줄이 비어 있다).
 * 목표 건은 결재 스위치를 끈 채 API 로 넣는다(BidTargetCaseApiTest 와 같다) — 스위치는 시험 뒤 되돌린다.
 * 한 테스트 트랜잭션이라 서비스가 던진 오류 앞에서 쓴 행은 롤백되지 않는다 — 실패 케이스는 상태 코드·오류 코드와 '그 앞에서 쓰지 않은 것'만 단언한다.
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepConfirmTargetApiTest {

    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String LEAD = "5047192";
    private static final String LEAD2 = "5640327";
    private static final String INST = "jongno";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private BidTargetSettings settings;
    @Autowired private PrepOpenApprovalSwitch openApproval;

    @Before
    public void 스위치() {
        settings.setApprovalRequired(true);    // 켜 두어야 결재 없는 사전준비 시작(OPEN_APPROVAL_ON 아님)이 열린다 — 목표 건 넣을 때만 addTarget 이 잠시 끈다
        settings.setMultiSubject(true);
        openApproval.setForTest(false);
        com.kbstar.kgi.ggreport.web.support.TestTeams.assignLocal(jdbc, MEMBER, MEMBER2, LEAD, LEAD2);   // 12-16 — 팀 미배정은 목표 지정 불가, jongno 는 지자체
    }

    @After
    public void 스위치_복구() {
        settings.setApprovalRequired(true);
        settings.setMultiSubject(false);
        openApproval.setForTest(false);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private static int y() {
        return Integer.parseInt(Times.todayKst().substring(0, 4));
    }

    private static String raw(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static JsonNode json(MvcResult r) throws Exception {
        return JSON.readTree(raw(r));
    }

    private static int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private static String code(MvcResult r) throws Exception {
        return json(r).path("detail").path("code").asText();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private String state(String bid) {
        return jdbc.queryForObject("SELECT STATE_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid);
    }

    private MvcResult postRaw(String path, String emp, String body, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = post(path).contentType(MediaType.APPLICATION_JSON).content(body);
        if (emp != null) { b = b.header(Actor.HEADER, emp); }
        if (screen != null) { b = b.header("X-Screen-Id", screen); }
        if (button != null) { b = b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header(Actor.HEADER, emp)).andReturn();
    }

    private static Map<String, Object> body(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) { m.put((String) kv[i], kv[i + 1]); }
        return m;
    }

    /** 목표 건 하나를 넣고 번호를 돌려준다(올해, 결재 없음). 입찰 대상·금고 방식은 kv 로. */
    private int addTarget(String... kv) throws Exception {
        Map<String, Object> m = body("target_year", y(), "tag_cd", "NEW");
        for (int i = 0; i < kv.length; i += 2) { m.put(kv[i], kv[i + 1]); }
        settings.setApprovalRequired(false);   // 결재 없이 바로 반영
        MvcResult r;
        try {
            r = postRaw("/institutions/" + INST + "/bid-targets", MEMBER, JSON.writeValueAsString(m), "bid_board", "add_bid_target");
        } finally {
            settings.setApprovalRequired(true);
        }
        assertEquals(raw(r), 201, status(r));
        return json(r).path("item").path("target_no").asInt();
    }

    private MvcResult confirmRaw(String emp, String rawBody) throws Exception {
        return postRaw("/preps", emp, rawBody, "bid_board", "confirm");
    }

    private MvcResult confirmTarget(String emp, int tno, Object... extra) throws Exception {
        Map<String, Object> m = body("institution_id", INST, "target_no", tno);
        for (int i = 0; i < extra.length; i += 2) { m.put((String) extra[i], extra[i + 1]); }
        return confirmRaw(emp, JSON.writeValueAsString(m));
    }

    private String confirmOk(String emp, int tno, Object... extra) throws Exception {
        MvcResult r = confirmTarget(emp, tno, extra);
        assertEquals(raw(r), 201, status(r));
        return json(r).path("bid_case_id").asText();
    }

    private MvcResult unconfirm(String emp, String bid) throws Exception {
        return postRaw("/bidcases/" + bid + "/prep/unconfirm", emp, "{\"reason\":\"가상 취소\"}", "prep_detail", "unconfirm");
    }

    private MvcResult start(String emp, String bid) throws Exception {
        return postRaw("/bidcases/" + bid + "/prep/start", emp, "{\"emp_nos\":[\"" + MEMBER2 + "\"]}", "prep_detail", "open_start");
    }

    private MvcResult abort(String emp, String bid) throws Exception {
        return postRaw("/bidcases/" + bid + "/prep/cancel", emp, "{\"reason\":\"미참여 결정\"}", "prep_detail", "cancel_prep");
    }

    /** 그 목표 건의 최신 REV 의 연결된 건(없으면 null). */
    private String linkedCase(int tno) {
        return jdbc.queryForObject("SELECT b.BID_CASE_ID FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.TARGET_NO=?"
                + " AND b.REV_NO=(SELECT MAX(n.REV_NO) FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID=b.INSTITUTION_ID AND n.TARGET_NO=b.TARGET_NO)",
                String.class, INST, tno);
    }

    private int maxRev(int tno) {
        return count("SELECT MAX(REV_NO) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND TARGET_NO=?", INST, tno);
    }

    private void mark(String bid, String col, String mark) {
        int rev = count("SELECT COALESCE(MAX(REV_NO), 0) + 1 FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD=?", bid, col);
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?,?,?,?,NULL,?,?,?,0,'prep_detail','check',1,?)",
                bid, col, rev, mark, Times.todayKst(), MEMBER, "1대리", "2026-11-29T00:00:00+09:00");
    }

    private JsonNode prepRow(String bid) throws Exception {
        for (JsonNode it : json(getAs("/preps", MEMBER))) {
            if (bid.equals(it.path("bid_case_id").asText())) { return it; }
        }
        throw new AssertionError("건 줄이 없다: " + bid);
    }

    /** 점검 ④(ops integrity_check) — 두 목표 건이 같은 건을 가리키면 안 된다. */
    private void assertNoDoubleLink() {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT b.BID_CASE_ID, COUNT(*) AS N FROM INST_BID_TARGET b"
                + " WHERE b.BID_CASE_ID IS NOT NULL AND b.KIND_CD = 'GOAL' AND b.ACTION_CD <> 'CANCEL'"
                + " AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID = b.INSTITUTION_ID AND n.TARGET_NO = b.TARGET_NO AND n.REV_NO > b.REV_NO)"
                + " GROUP BY b.BID_CASE_ID HAVING COUNT(*) > 1");
        assertTrue(rows.toString(), rows.isEmpty());
    }

    // ── 시험 1~5 ─────────────────────────────────────────────────────

    @Test
    public void T01_켬이면_target_no가_없는_확정은_400_TARGET_REQUIRED이고_건이_안_생기며_INVALID_감사_한_줄() throws Exception {
        addTarget("aim_rank_cd", "FIRST");
        MvcResult r = confirmRaw(MEMBER, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(raw(r), 400, status(r));
        assertEquals("TARGET_REQUIRED", code(r));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=?", INST));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='CONFIRM' AND OUTCOME='INVALID'"));
    }

    @Test
    public void T02_켬이면_target_no로_확정하고_그_목표_건에_이어지며_감사와_접근_이력에_연결_종류만_남는다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        int t2 = addTarget("aim_rank_cd", "SECOND");
        int logs0 = count("SELECT COUNT(*) FROM ACCESS_LOG WHERE REQ_PATH='/preps' AND EMP_NO=? AND DETAIL LIKE ?", MEMBER, "% link=EXPLICIT");
        MvcResult r = confirmTarget(MEMBER, t1, "bid_title", "가상 공고 A");
        assertEquals(raw(r), 201, status(r));
        String bid = json(r).path("bid_case_id").asText();
        assertEquals(t1, json(r).path("target_no").asInt());
        assertEquals("EXPLICIT", json(r).path("link").asText());
        assertEquals(bid, linkedCase(t1));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND TARGET_NO=? AND REV_NO=2 AND BID_CASE_ID=? AND BUTTON_ID='confirm' AND SCREEN_ID='bid_board'", INST, t1, bid));
        assertEquals("FIRST", jdbc.queryForObject("SELECT BID_RANK_CD FROM BID_CASES WHERE BID_CASE_ID=?", String.class, bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TARGET_LINK' AND OUTCOME='OK' AND TASK_CD='EXPLICIT'", bid));
        assertEquals(logs0 + 1, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE REQ_PATH='/preps' AND EMP_NO=? AND DETAIL LIKE ?", MEMBER, "% link=EXPLICIT"));
        assertEquals("다른 목표 건은 그대로", 1, maxRev(t2));
        assertNoDoubleLink();
    }

    @Test
    public void T03_다른_목표_건은_새_건으로_확정되고_같은_목표_건을_다시_확정하면_409_PREP_ALREADY_ACTIVE() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        int t2 = addTarget("aim_rank_cd", "SECOND");
        String x = confirmOk(MEMBER, t1);
        String y2 = confirmOk(MEMBER, t2);   // 켬 = 목표 건마다 한 건 — 같은 기관에 활성 둘
        assertNotEquals(x, y2);
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=? AND STATE_CD='CONFIRMED'", INST));
        MvcResult dup = confirmTarget(MEMBER, t1);
        assertEquals(raw(dup), 409, status(dup));
        assertEquals("PREP_ALREADY_ACTIVE", code(dup));
        assertNoDoubleLink();
    }

    @Test
    public void T04_확정_취소는_연결을_풀고_다른_목표_건은_새_건이며_같은_목표_건은_취소한_건을_되살린다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        int t2 = addTarget("aim_rank_cd", "SECOND");
        String x = confirmOk(MEMBER, t1);
        assertEquals(200, status(unconfirm(MEMBER, x)));
        assertEquals("CANCELLED", state(x));
        assertEquals("확정 취소 뒤 연결이 풀린다", null, linkedCase(t1));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TARGET_UNLINK' AND OUTCOME='OK'", x));
        MvcResult r2 = confirmTarget(MEMBER, t2);   // 순위가 다른 취소 건(X)은 되살리지 않는다 — RANK_MISMATCH 없이 새 건
        assertEquals(raw(r2), 201, status(r2));
        assertNotEquals(x, json(r2).path("bid_case_id").asText());
        assertFalse(json(r2).path("revived").asBoolean());
        MvcResult r1 = confirmTarget(MEMBER, t1);
        assertEquals(raw(r1), 201, status(r1));
        assertEquals(x, json(r1).path("bid_case_id").asText());
        assertTrue(json(r1).path("revived").asBoolean());
        assertEquals(x, linkedCase(t1));
        assertNoDoubleLink();
    }

    /** 옛 잠든 연결을 흉내: 확정 취소로 풀린 T2 의 최신 REV 에 Y2 를 다시 이어 둔다(연결 풀기 이전 모습). 시험 트랜잭션 안의 SQL 이다. */
    private String sleepingLink(int t2) throws Exception {
        String y2 = confirmOk(MEMBER, t2);
        assertEquals(200, status(unconfirm(MEMBER, y2)));   // 개설 전 취소 건 Y2 — 연결이 풀린 상태
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID=? WHERE INSTITUTION_ID=? AND TARGET_NO=? AND REV_NO=?", y2, INST, t2, maxRev(t2));
        return y2;
    }

    @Test
    public void T05a_다른_목표_건에_이어진_건을_지정하면_409_CASE_LINKED() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        int t2 = addTarget("aim_rank_cd", "SECOND");
        String y2 = sleepingLink(t2);
        MvcResult linked = confirmTarget(MEMBER, t1, "bid_case_id", y2);
        assertEquals(raw(linked), 409, status(linked));
        assertEquals("CASE_LINKED", code(linked));
    }

    @Test
    public void T05b_건을_지정하지_않으면_다른_목표_건에_이어진_건은_되살림_후보가_아니라_새_건으로_확정된다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        int t2 = addTarget("aim_rank_cd", "SECOND");
        String y2 = sleepingLink(t2);
        MvcResult plain = confirmTarget(MEMBER, t1);
        assertEquals(raw(plain), 201, status(plain));
        assertNotEquals(y2, json(plain).path("bid_case_id").asText());
        assertFalse(json(plain).path("revived").asBoolean());
    }

    // ── 시험 6~10 ────────────────────────────────────────────────────

    @Test
    public void T06_금고_밖_목표_건은_확정하면_건의_입찰_대상이_바뀌고_바로_사전준비를_시작할_수_있다() throws Exception {
        int t1 = addTarget("bid_subject_cd", "CORP_CARD");
        String bid = confirmOk(MEMBER, t1);
        assertEquals("CORP_CARD", jdbc.queryForObject("SELECT BID_SUBJECT_CD FROM BID_CASES WHERE BID_CASE_ID=?", String.class, bid));
        JsonNode v = json(getAs("/bidcases/" + bid + "/prep", MEMBER)).path("viewer");
        assertTrue(v.path("can_start_prep").asBoolean());
        assertTrue(v.path("start_blocked_reason").isNull());
        MvcResult s = start(MEMBER, bid);
        assertEquals(raw(s), 200, status(s));
        assertEquals("IN_PROGRESS", state(bid));
    }

    @Test
    public void T07_탈락한_건이_있어도_같은_목표_건을_다시_확정하고_옛_건은_target_no가_빠지며_협약이_끝난_목표_건은_409_GOAL_CONTRACTED() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        String x = confirmOk(MEMBER, t1);
        mark(x, "RESULT", "LOST");
        String y2 = confirmOk(MEMBER, t1);   // 탈락(끝남) 건은 막지 않는다 — 재공고 확정
        assertNotEquals(x, y2);
        assertEquals(y2, linkedCase(t1));
        assertEquals("DROPPED", prepRow(x).path("case_status").asText());
        assertTrue(prepRow(x).path("target_no").isNull());
        assertEquals(t1, prepRow(y2).path("target_no").asInt());
        mark(y2, "CEREMONY", "DONE");
        MvcResult done = confirmTarget(MEMBER, t1);
        assertEquals(raw(done), 409, status(done));
        assertEquals("GOAL_CONTRACTED", code(done));
        assertNoDoubleLink();
    }

    @Test
    public void T07b_꺼짐에서도_탈락한_건은_기관_진행_중_검사에서_빠진다() throws Exception {
        settings.setMultiSubject(false);
        int t1 = addTarget();   // 꺼짐 — 금고 순위 없이 미정 한 건
        String x = confirmOk(MEMBER, t1);
        mark(x, "RESULT", "LOST");
        MvcResult r = confirmTarget(MEMBER, t1);
        assertEquals(raw(r), 201, status(r));
        assertNotEquals(x, json(r).path("bid_case_id").asText());
    }

    @Test
    public void T08_중단은_끝나지_않은_건만_연결을_풀고_탈락_건은_연결을_남긴다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        int t2 = addTarget("aim_rank_cd", "SECOND");
        String x = confirmOk(MEMBER, t1);
        String y2 = confirmOk(MEMBER, t2);
        assertEquals(200, status(start(MEMBER, x)));
        assertEquals(200, status(start(MEMBER, y2)));
        mark(y2, "RESULT", "LOST");
        MvcResult a = abort(LEAD, x);
        assertEquals(raw(a), 200, status(a));
        assertEquals("CANCELLED", state(x));
        assertEquals("끝나지 않은 건을 중단하면 연결이 풀린다", null, linkedCase(t1));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TARGET_UNLINK' AND OUTCOME='OK'", x));
        MvcResult b = abort(LEAD, y2);
        assertEquals(raw(b), 200, status(b));
        assertEquals("탈락으로 끝난 건은 연결이 남는다", y2, linkedCase(t2));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TARGET_UNLINK'", y2));
    }

    @Test
    public void T09_직접_확정의_공고명은_비어_있을_때만_저장되고_입력자가_남으며_제어_문자_길이_초과는_400() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        MvcResult r = confirmTarget(MEMBER, t1, "bid_title", "가상 법인카드 사업자 선정");
        assertEquals(raw(r), 201, status(r));
        String x = json(r).path("bid_case_id").asText();
        assertEquals("가상 법인카드 사업자 선정", json(r).path("bid_title").asText());
        assertEquals("가상 법인카드 사업자 선정", jdbc.queryForObject("SELECT TITLE FROM BID_CASES WHERE BID_CASE_ID=?", String.class, x));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='CASE_TITLE' AND OUTCOME='OK' AND ACTOR_EMP_NO=?", x, MEMBER));
        assertEquals(200, status(unconfirm(MEMBER, x)));
        MvcResult again = confirmTarget(MEMBER, t1, "bid_title", "가상 다른 공고명");   // 되살린 건 — 이미 있는 공고명을 덮지 않는다
        assertEquals(raw(again), 201, status(again));
        assertEquals(x, json(again).path("bid_case_id").asText());
        assertEquals("가상 법인카드 사업자 선정", jdbc.queryForObject("SELECT TITLE FROM BID_CASES WHERE BID_CASE_ID=?", String.class, x));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='CASE_TITLE'", x));

        int t2 = addTarget("aim_rank_cd", "SECOND");
        MvcResult ctl = confirmRaw(MEMBER, "{\"institution_id\":\"" + INST + "\",\"target_no\":" + t2 + ",\"bid_title\":\"가\\u0007상\"}");   // 끝에 두면 trim 이 잘라 낸다 — 가운데에 둔다
        assertEquals(raw(ctl), 400, status(ctl));
        assertFalse("오류에 입력 원문 없음", raw(ctl).contains("가상"));
        StringBuilder longTitle = new StringBuilder();
        for (int i = 0; i < 201; i++) { longTitle.append('가'); }
        assertEquals(400, status(confirmTarget(MEMBER, t2, "bid_title", longTitle.toString())));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP p JOIN BID_CASES c ON c.BID_CASE_ID=p.BID_CASE_ID WHERE p.INSTITUTION_ID=? AND p.STATE_CD='CONFIRMED' AND c.BID_RANK_CD='SECOND'", INST));
    }

    @Test
    public void T10_지정한_건의_입찰_대상이_반입_기본값이면_바로잡고_다르게_굳은_건은_409_SUBJECT_MISMATCH() throws Exception {
        int t1 = addTarget();                                          // 금고, 순위 미정
        int t2 = addTarget("bid_subject_cd", "CORP_CARD");
        String x = confirmOk(MEMBER, t1);
        assertEquals(200, status(unconfirm(MEMBER, x)));               // X: 개설 전 취소·금고 기본값
        MvcResult fix = confirmTarget(MEMBER, t2, "bid_case_id", x);
        assertEquals(raw(fix), 201, status(fix));
        assertEquals("CORP_CARD", jdbc.queryForObject("SELECT BID_SUBJECT_CD FROM BID_CASES WHERE BID_CASE_ID=?", String.class, x));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='CASE_SUBJECT' AND OUTCOME='OK'", x));
        assertEquals(200, status(unconfirm(MEMBER, x)));
        MvcResult back = confirmTarget(MEMBER, t1, "bid_case_id", x);   // 금고 목표에 법인카드 건 — 한 번 바로잡은 뒤에는 되돌리지 않는다
        assertEquals(raw(back), 409, status(back));
        assertEquals("SUBJECT_MISMATCH", code(back));
    }

    // ── 시험 11~13 ───────────────────────────────────────────────────

    @Test
    public void T11a_꺼짐_옛_경로는_빈_목표_하나에_자동으로_이어진다() throws Exception {
        settings.setMultiSubject(false);
        int t1 = addTarget();
        MvcResult r = confirmRaw(MEMBER, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(raw(r), 201, status(r));
        assertEquals("AUTO", json(r).path("link").asText());
        assertEquals(t1, json(r).path("target_no").asInt());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TARGET_LINK' AND TASK_CD='AUTO'", json(r).path("bid_case_id").asText()));
    }

    @Test
    public void T11b_꺼짐_옛_경로는_목표가_탈락_건에_이어진_채면_연결_없이_201이고_끝나지_않은_활성_건이_있으면_409() throws Exception {
        settings.setMultiSubject(false);
        addTarget();
        String x = confirmOk(MEMBER, 1);
        MvcResult blocked = confirmRaw(MEMBER, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(raw(blocked), 409, status(blocked));
        assertEquals("PREP_ALREADY_ACTIVE", code(blocked));
        mark(x, "RESULT", "LOST");
        MvcResult r = confirmRaw(MEMBER, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(raw(r), 201, status(r));
        assertEquals("NONE", json(r).path("link").asText());
        assertTrue(json(r).path("target_no").isNull());
        assertNotEquals(x, json(r).path("bid_case_id").asText());
    }

    @Test
    public void T12_켬이면_연결_없는_진행_중_건이_같은_대상의_새_확정을_막아_409_UNLINKED_ACTIVE() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        int t2 = addTarget("aim_rank_cd", "SECOND");
        String x = confirmOk(MEMBER, t1);
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID=NULL WHERE INSTITUTION_ID=? AND TARGET_NO=? AND REV_NO=?", INST, t1, maxRev(t1));   // 옛 확정 흉내
        MvcResult r = confirmTarget(MEMBER, t2);
        assertEquals(raw(r), 409, status(r));
        assertEquals("UNLINKED_ACTIVE", code(r));
        assertEquals("CONFIRMED", state(x));
    }

    @Test
    public void T13_결재_중_판정은_건_단위라_다른_목표_건은_확정과_시작이_되고_결재_중인_건만_막힌다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        int t2 = addTarget("aim_rank_cd", "SECOND");
        jdbc.update("INSERT INTO APPROVAL_REQUEST (REQ_TYPE, REQUESTER_EMP_NO, TITLE, PAYLOAD, STATUS, CURRENT_STEP, CREATED_AT)"
                + " VALUES ('TARGET_CHANGE', '3918264', 't', '{}', 'PENDING', 1, '2026-11-29T00:00:00+09:00')");
        Long reqId = jdbc.queryForObject("SELECT MAX(REQ_ID) FROM APPROVAL_REQUEST", Long.class);
        jdbc.update("INSERT INTO INST_BID_TARGET_REQ_ITEM (REQ_ID, INSTITUTION_ID, ITEM_NO, OP_CD, TARGET_NO, REQUESTER_EMP_NO, REQUESTER_NAME, CREATED_AT)"
                + " VALUES (?, ?, 1, 'EDIT', ?, '3918264', '1대리', '2026-11-29T00:00:00+09:00')", reqId, INST, t1);
        String y2 = confirmOk(MEMBER, t2);   // T2 는 결재 중이 아님
        MvcResult blocked = confirmTarget(MEMBER, t1);
        assertEquals(raw(blocked), 409, status(blocked));
        assertEquals("GOAL_CHANGE_PENDING", code(blocked));
        MvcResult s = start(MEMBER, y2);
        assertEquals(raw(s), 200, status(s));
    }

    // ── 보안 조건(a935ab0e) ─────────────────────────────────────────

    @Test
    public void T17_다른_기관이나_없는_target_no는_409_NOT_GOAL_TARGET이고_건이_안_생긴다() throws Exception {
        int made = addTarget("aim_rank_cd", "FIRST");   // INST 에 만든 목표 번호를 다른 기관으로 보낸다
        int rev0 = count("SELECT COUNT(*) FROM INST_BID_TARGET");
        int prep0 = count("SELECT COUNT(*) FROM BID_PREP");
        MvcResult other = postRaw("/preps", MEMBER, "{\"institution_id\":\"dobong\",\"target_no\":" + made + "}", "bid_board", "confirm");
        assertEquals(raw(other), 409, status(other));
        assertEquals("NOT_GOAL_TARGET", code(other));
        MvcResult none = confirmTarget(MEMBER, 999);
        assertEquals(409, status(none));
        assertEquals("NOT_GOAL_TARGET", code(none));
        assertEquals(prep0, count("SELECT COUNT(*) FROM BID_PREP"));
        assertEquals(rev0, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
    }

    @Test
    public void T18_target_no가_범위_밖이거나_정수가_아니면_400이고_건이_안_생긴다() throws Exception {
        addTarget("aim_rank_cd", "FIRST");
        String[] bad = {"0", "1000000", "-1", "\"x\"", "\"1\"", "1.5", "true"};
        for (String b : bad) {
            MvcResult r = confirmRaw(MEMBER, "{\"institution_id\":\"" + INST + "\",\"target_no\":" + b + "}");
            assertEquals(b + " " + raw(r), 400, status(r));
            assertFalse(raw(r).contains("1000000"));
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=?", INST));
    }

    @Test
    public void T19_공고명의_태그는_그대로_저장되고_응답되며_접근_이력에는_공고명이_없다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        String title = "<img src=x onerror=1>";
        MvcResult r = confirmTarget(MEMBER, t1, "bid_title", title);
        assertEquals(raw(r), 201, status(r));
        assertEquals(title, json(r).path("bid_title").asText());
        assertEquals(title, jdbc.queryForObject("SELECT TITLE FROM BID_CASES WHERE BID_CASE_ID=?", String.class, json(r).path("bid_case_id").asText()));
        assertEquals(0, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE DETAIL LIKE '%img src%'"));
    }

    @Test
    public void T20_공고명에_개인정보가_있으면_422_PII_BLOCKED이고_원문은_응답에_없으며_건이_안_생긴다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        MvcResult r = confirmTarget(MEMBER, t1, "bid_title", "가상 공고 900101-1234567");
        assertEquals(raw(r), 422, status(r));
        assertEquals("PII_BLOCKED", code(r));
        assertTrue(json(r).path("detail").path("kinds").isArray());
        assertFalse(raw(r).contains("1234567"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=?", INST));
        assertEquals(maxRev(t1), 1);
    }

    @Test
    public void T21_순위가_다른_건을_지정하면_409_RANK_MISMATCH이고_공고명과_입찰_대상은_그대로다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        int t2 = addTarget("aim_rank_cd", "SECOND");
        String s = confirmOk(MEMBER, t2);
        assertEquals(200, status(unconfirm(MEMBER, s)));   // 순위 SECOND 인 개설 전 취소 건
        MvcResult r = confirmTarget(MEMBER, t1, "bid_case_id", s);
        assertEquals(raw(r), 409, status(r));
        assertEquals("RANK_MISMATCH", code(r));
        assertEquals("MAIN_BANK", jdbc.queryForObject("SELECT BID_SUBJECT_CD FROM BID_CASES WHERE BID_CASE_ID=?", String.class, s));
        assertEquals("SECOND", jdbc.queryForObject("SELECT BID_RANK_CD FROM BID_CASES WHERE BID_CASE_ID=?", String.class, s));
        assertEquals(null, linkedCase(t1));
    }

    @Test
    public void T22_꺼짐에서_금고_밖_목표_건으로_확정하면_400이고_건이_안_생긴다() throws Exception {
        int t1 = addTarget("bid_subject_cd", "CORP_CARD");   // 켬 동안 만든 금고 밖 목표
        settings.setMultiSubject(false);
        MvcResult r = confirmTarget(MEMBER, t1);
        assertEquals(raw(r), 400, status(r));
        assertTrue("SUBJECT_OFF 문구", raw(r).contains("금고 밖의 입찰 대상은 아직 목표로 넣을 수 없습니다"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=?", INST));
        assertEquals(1, maxRev(t1));
    }

    /** security M1 — 꺼짐 옛 경로(target_no 없음)에서도 bid_case_id 로 지정한 건의 입찰 대상이 금고와 다르면 409 SUBJECT_MISMATCH(금고 목표 자동 연결 우회 차단). */
    @Test
    public void T22b_꺼짐에서_법인카드로_바로잡힌_취소_건을_bid_case_id로만_지정하면_409_SUBJECT_MISMATCH이고_목표는_그대로다() throws Exception {
        int t1 = addTarget();                                          // 금고, 순위 미정
        int t2 = addTarget("bid_subject_cd", "CORP_CARD");
        String x = confirmOk(MEMBER, t1);
        assertEquals(200, status(unconfirm(MEMBER, x)));
        assertEquals(201, status(confirmTarget(MEMBER, t2, "bid_case_id", x)));   // X 가 법인카드로 바로잡힌다
        assertEquals(200, status(unconfirm(MEMBER, x)));
        settings.setMultiSubject(false);
        int rev1 = maxRev(t1);
        MvcResult r = confirmRaw(MEMBER, "{\"institution_id\":\"" + INST + "\",\"bid_case_id\":\"" + x + "\"}");
        assertEquals(raw(r), 409, status(r));
        assertEquals("SUBJECT_MISMATCH", code(r));
        assertEquals(rev1, maxRev(t1));
        assertEquals(null, linkedCase(t1));
    }

    /** L5(b) — 코드표에서 꺼진 입찰 대상의 목표 건으로 확정하면 409 ITEM_INVALID. */
    @Test
    public void L5b_코드표에서_끈_대상의_목표_건으로_확정하면_409_ITEM_INVALID() throws Exception {
        int t1 = addTarget("bid_subject_cd", "CORP_CARD");
        jdbc.update("UPDATE COMMON_CODE SET ENABLED=0 WHERE CODE_GROUP='BID_SUBJECT' AND CODE='CORP_CARD'");
        MvcResult r = confirmTarget(MEMBER, t1);
        assertEquals(raw(r), 409, status(r));
        assertEquals("ITEM_INVALID", code(r));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=?", INST));
    }

    /** L5(e) — 끝의 탭은 trim 으로 빠져 "가상" 으로 저장되고, 끝의 U+202E(서식 문자)는 400. */
    @Test
    public void L5e_공고명_끝의_탭은_잘려_저장되고_끝의_U202E는_400() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        MvcResult bad = confirmRaw(MEMBER, "{\"institution_id\":\"" + INST + "\",\"target_no\":" + t1 + ",\"bid_title\":\"가상\\u202e\"}");
        assertEquals(raw(bad), 400, status(bad));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=?", INST));
        MvcResult ok = confirmRaw(MEMBER, "{\"institution_id\":\"" + INST + "\",\"target_no\":" + t1 + ",\"bid_title\":\"가상\\t\"}");
        assertEquals(raw(ok), 201, status(ok));
        assertEquals("가상", json(ok).path("bid_title").asText());
        assertEquals("가상", jdbc.queryForObject("SELECT TITLE FROM BID_CASES WHERE BID_CASE_ID=?", String.class, json(ok).path("bid_case_id").asText()));
    }

    @Test
    public void T24_다른_팀_팀장의_확정_취소는_403이고_연결은_풀리지_않는다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        String x = confirmOk(MEMBER, t1);
        int rev = maxRev(t1);
        MvcResult r = unconfirm(LEAD2, x);
        assertEquals(raw(r), 403, status(r));
        assertEquals("CONFIRMED", state(x));
        assertEquals(x, linkedCase(t1));
        assertEquals(rev, maxRev(t1));
    }

    @Test
    public void T25_끝나지_않은_건_중단의_해제_REV에는_화면과_버튼이_남고_감사에_TARGET_UNLINK가_한_줄이다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        String x = confirmOk(MEMBER, t1);
        assertEquals(200, status(start(MEMBER, x)));
        int rev = maxRev(t1);
        MvcResult a = abort(LEAD, x);
        assertEquals(raw(a), 200, status(a));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=? AND TARGET_NO=? AND REV_NO=? AND BID_CASE_ID IS NULL"
                + " AND SCREEN_ID='prep_detail' AND BUTTON_ID='cancel_prep'", INST, t1, rev + 1));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TARGET_UNLINK' AND OUTCOME='OK' AND ACTOR_EMP_NO=?", x, LEAD));
    }

    // ── 12-13 중단 단추 종류(Q1~Q3) — viewer.stop_kind·abort 본문 stop_kind·end_reason_cd ──

    private MvcResult abortBody(String emp, String bid, String body) throws Exception {
        return postRaw("/bidcases/" + bid + "/prep/cancel", emp, body, "prep_detail", "cancel_prep");
    }

    private JsonNode viewerOf(String emp, String bid) throws Exception {
        MvcResult r = getAs("/bidcases/" + bid + "/prep", emp);
        assertEquals(raw(r), 200, status(r));
        return json(r).path("viewer");
    }

    /** 목표 건 하나를 확정하고 시작한(IN_PROGRESS) 건을 돌려준다. */
    private String startedCase(int tno) throws Exception {
        String x = confirmOk(MEMBER, tno);
        assertEquals(200, status(start(MEMBER, x)));
        return x;
    }

    @Test
    public void A1_시작한_건은_팀장에게_PREP_STOP이고_팀원에게는_NONE이다() throws Exception {
        String x = startedCase(addTarget("aim_rank_cd", "FIRST"));
        JsonNode lead = viewerOf(LEAD, x);
        assertEquals("PREP_STOP", lead.path("stop_kind").asText());
        assertTrue(lead.path("cancel_blocked_reason").isNull());
        assertTrue(lead.path("can_cancel").asBoolean());
        JsonNode member = viewerOf(MEMBER2, x);
        assertEquals("NONE", member.path("stop_kind").asText());
        assertFalse(member.path("can_cancel").asBoolean());
    }

    @Test
    public void A2_제출_체크_뒤는_SUBMIT_END이고_사유_종류가_필수이며_이력에_남는다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        String x = startedCase(t1);
        mark(x, "PROPOSAL_SUBMIT", "DONE");
        assertEquals("SUBMIT_END", viewerOf(LEAD, x).path("stop_kind").asText());
        MvcResult bad = abortBody(LEAD, x, "{\"reason\":\"가상 사유\"}");
        assertEquals(raw(bad), 400, status(bad));
        assertEquals("BAD_END_REASON", code(bad));
        assertEquals("IN_PROGRESS", state(x));
        MvcResult ok = abortBody(LEAD, x, "{\"reason\":\"가상 사유\",\"stop_kind\":\"SUBMIT_END\",\"end_reason_cd\":\"BID_VOID\"}");
        assertEquals(raw(ok), 200, status(ok));
        assertEquals("CANCELLED", state(x));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='CANCEL' AND STOP_KIND_CD='SUBMIT_END' AND END_REASON_CD='BID_VOID'", x));
        boolean seen = false;
        for (JsonNode h : json(getAs("/bidcases/" + x + "/prep/history", LEAD))) {
            if ("CANCEL".equals(h.path("event_cd").asText())) {
                seen = true;
                assertEquals("SUBMIT_END", h.path("stop_kind").asText());
                assertEquals("BID_VOID", h.path("end_reason_cd").asText());
                assertEquals("입찰 무산", h.path("end_reason_name").asText());
            }
        }
        assertTrue("이력에 CANCEL 줄이 있어야 한다", seen);
        assertEquals("STOPPED", prepRow(x).path("case_status").asText());
    }

    @Test
    public void A3_선정_뒤_중단은_협약_무산으로_남고_연결을_유지하며_같은_목표를_다시_확정할_수_있다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        String x = startedCase(t1);
        mark(x, "RESULT", "WON");
        assertEquals("WON_UNSIGNED", viewerOf(LEAD, x).path("stop_kind").asText());
        MvcResult withReason = abortBody(LEAD, x, "{\"reason\":\"가상 사유\",\"end_reason_cd\":\"ETC\"}");
        assertEquals(raw(withReason), 400, status(withReason));
        assertEquals("BAD_END_REASON", code(withReason));
        assertEquals("IN_PROGRESS", state(x));
        MvcResult ok = abortBody(LEAD, x, "{\"reason\":\"가상 사유\"}");
        assertEquals(raw(ok), 200, status(ok));
        JsonNode row = prepRow(x);
        assertEquals("UNSIGNED", row.path("case_status").asText());
        assertEquals("UNSIGNED", row.path("end_kind").asText());
        assertEquals("ENDED", row.path("stage5_cd").asText());
        assertTrue(row.path("phase_cd").isNull());
        assertEquals("UNSIGNED", json(getAs("/bidcases/" + x + "/prep", LEAD)).path("case_status").asText());
        assertEquals("연결 유지", x, linkedCase(t1));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='TARGET_UNLINK'", x));
        String y2 = confirmOk(MEMBER, t1);   // 재공고 — 같은 목표 건을 다시 확정
        assertNotEquals(x, y2);
        assertEquals(y2, linkedCase(t1));
        assertNoDoubleLink();
    }

    @Test
    public void A4_협약_완료_건은_단추가_없고_중단은_409_CASE_CONTRACTED이며_담당_배정은_그대로다() throws Exception {
        String x = startedCase(addTarget("aim_rank_cd", "FIRST"));
        mark(x, "CEREMONY", "DONE");
        JsonNode v = viewerOf(LEAD, x);
        assertEquals("NONE", v.path("stop_kind").asText());
        assertFalse(v.path("can_cancel").asBoolean());
        int active = count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", x);
        MvcResult r = abort(LEAD, x);
        assertEquals(raw(r), 409, status(r));
        assertEquals("CASE_CONTRACTED", code(r));
        assertEquals("IN_PROGRESS", state(x));
        assertEquals(active, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", x));
    }

    @Test
    public void A5_탈락_건은_LOST_END이고_사유_종류_없이_중단되며_탈락과_연결이_남는다() throws Exception {
        int t1 = addTarget("aim_rank_cd", "FIRST");
        String x = startedCase(t1);
        mark(x, "RESULT", "LOST");
        assertEquals("LOST_END", viewerOf(LEAD, x).path("stop_kind").asText());
        MvcResult r = abort(LEAD, x);
        assertEquals(raw(r), 200, status(r));
        assertEquals("DROPPED", prepRow(x).path("case_status").asText());
        assertEquals(x, linkedCase(t1));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='CANCEL' AND STOP_KIND_CD='LOST_END' AND END_REASON_CD IS NULL", x));
    }

    /** security F9 — 107 의 CHECK: 닫힌 목록 밖 값은 표가 거절하고, 목록 안 값과 NULL 은 받는다. */
    @Test
    public void F9_이력_표는_닫힌_목록_밖의_종류를_거절한다() throws Exception {
        String x = startedCase(addTarget("aim_rank_cd", "FIRST"));
        String sql = "INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, STOP_KIND_CD, END_REASON_CD, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)"
                + " VALUES (?, 'CANCEL', 'IN_PROGRESS', 'CANCELLED', ?, ?, ?, 0, '2026-12-13T00:00:00+09:00')";
        assertEquals(1, jdbc.update(sql, x, "SUBMIT_END", "ETC", LEAD));
        assertEquals(1, jdbc.update(sql, x, null, null, LEAD));
        try {
            jdbc.update(sql, x, "BOGUS", null, LEAD);
            org.junit.Assert.fail("STOP_KIND_CD 검사에 걸려야 한다");
        } catch (org.springframework.dao.DataIntegrityViolationException expected) {
            // 기대한 거절
        }
        try {
            jdbc.update(sql, x, "SUBMIT_END", "BOGUS", LEAD);
            org.junit.Assert.fail("END_REASON_CD 검사에 걸려야 한다");
        } catch (org.springframework.dao.DataIntegrityViolationException expected) {
            // 기대한 거절
        }
    }

    @Test
    public void A6_본문_stop_kind가_서버_판정과_다르면_409_모르는_값이면_400이고_입력값을_싣지_않는다() throws Exception {
        String x = startedCase(addTarget("aim_rank_cd", "FIRST"));
        MvcResult changed = abortBody(LEAD, x, "{\"reason\":\"가상 사유\",\"stop_kind\":\"WON_UNSIGNED\"}");
        assertEquals(raw(changed), 409, status(changed));
        assertEquals("STOP_KIND_CHANGED", code(changed));
        MvcResult bad = abortBody(LEAD, x, "{\"reason\":\"가상 사유\",\"stop_kind\":\"가X\"}");
        assertEquals(raw(bad), 400, status(bad));
        assertEquals("BAD_STOP_KIND", code(bad));
        assertFalse(raw(bad), raw(bad).contains("가X"));
        assertEquals("IN_PROGRESS", state(x));
    }
}
