package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.LegacyFlowSwitch;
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
import java.time.LocalDate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 70 제안서 사전준비 서버 1차 — 제안 확정 → 개설 신청·승인 → 과제 체크 → 기획승인 → 작성하기, 중단, 목록.
 * 시드: 영업팀 1대리 3918264·윤서준 3361829, 영업팀장 2과장 5047192·11부부장 5640327, 영업부장 3부장 2674805, 관리자 8203417, 디자이너 7130526.
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 * 테스트 트랜잭션이 하나라 서비스가 던진 409 앞에서 쓴 행은 롤백되지 않는다 — 실패 케이스는 그 앞에서 쓴 것이 없는 순서로만 단언한다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepApiTest {

    private static final String LEAD = "5047192";
    private static final String LEAD2 = "5640327";
    private static final String HEAD = "2674805";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String DESIGNER = "7130526";
    private static final String ADMIN = "8203417";
    private static final String INST = "nowon";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private LegacyFlowSwitch legacy;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    private final ObjectMapper om = new ObjectMapper();

    @Before public void 옛_개설_신청_켜기() { openApproval.setForTest(true); }   // 옛 흐름·남은 대기 건 처리를 본다 — 새 흐름은 PrepStartApiTest
    @After public void 옛_개설_신청_끄기() { openApproval.setForTest(false); }

    @Before
    public void 올해_목표_바탕() {   // NEXT 114 — 제안 확정은 올해 목표 기관만. 시험 트랜잭션 안이라 끝나면 롤백된다
        TestGoals.seedThisYear(jdbc, INST);
        TestGoals.seedThisYear(jdbc, "dobong");
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String emp) {
        return emp == null ? b : b.header("X-Emp-No", emp);
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String arr(String... x) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < x.length; i++) {
            sb.append(i == 0 ? "" : ",").append('"').append(x[i]).append('"');
        }
        return sb.append("]").toString();
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), emp)).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(as(get(path), emp)).andReturn();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private String state(String bid) {
        return jdbc.queryForObject("SELECT STATE_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid);
    }

    /** JdbcTemplate 으로 값을 바꾼 뒤 MyBatis 1차 캐시를 비운다(MyBatis 쓰기 한 번). */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private String confirm(String emp, String inst) throws Exception {
        MvcResult r = postJson("/preps", emp, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(201, r.getResponse().getStatus());
        assertEquals("CONFIRMED", json(r).path("state_cd").asText());
        String bid = json(r).path("bid_case_id").asText();
        assertFalse(bid.isEmpty());
        return bid;
    }

    private long openReq(String bid, String emp, String... nominees) throws Exception {
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", emp, "{\"emp_nos\":" + arr(nominees) + "}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        return json(r).path("req_id").asLong();
    }

    private MvcResult decide(String emp, long id, String decision, String comment) throws Exception {
        String body = "{\"decision\":\"" + decision + "\",\"comment\":" + (comment == null ? "null" : "\"" + comment + "\"") + "}";
        return postJson("/approval-requests/" + id + "/decide", emp, body);
    }

    private boolean inInbox(String emp, long id) throws Exception {
        MvcResult r = mockMvc.perform(as(get("/approval-requests").param("box", "inbox"), emp)).andReturn();
        for (JsonNode n : json(r).path("items")) {
            if (n.path("req_id").asLong() == id) {
                return true;
            }
        }
        return false;
    }

    /** 확정(1대리) → 개설 신청(윤서준 지명) → 영업팀장 승인. 담당자는 윤서준이다. */
    private String opened(String inst) throws Exception {
        String bid = confirm(MEMBER, inst);
        long req = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, decide(LEAD, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
        return bid;
    }

    /** T1·T2 체크 + T3 확정본 지정 + T5 를 선택 과제로(필수 과제를 모두 끝낸 상태). T5 는 이사회 확정 실물이 있어야 끝나서 테스트에서는 선택으로 둔다. */
    private void makeReady(String bid) throws Exception {
        confirmSummary(bid);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/tasks/T1/check", MEMBER2, "").getResponse().getStatus());
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/tasks/T2/check", MEMBER2, "").getResponse().getStatus());
        setT3Confirmed(bid);
        jdbc.update("UPDATE BID_PREP_TASK SET KIND_CD = 'OPTIONAL' WHERE BID_CASE_ID = ? AND TASK_CD = 'T5'", bid);
        flushCache();
    }

    /** 12-11 (10)-6 — T1 체크 전제(기관 정보 요약 확정 판). 가상 해시. */
    private void confirmSummary(String bid) throws Exception {
        insertSummary(bid, Integer.valueOf(1));
        flushCache();
    }

    private void insertSummary(String bid, Integer confirmedVer) {
        String now = Times.nowIso();
        jdbc.update("INSERT INTO BID_PREP_FORM (BID_CASE_ID, FORM_CD, TASK_CD, CUR_VER, CONFIRMED_VER, CONFIRMED_SHA256, CONFIRMED_BY, CONFIRMED_VERIFIED, CONFIRMED_AT,"
                        + " CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?,'INST_SUMMARY','T1',1,?,?,?,0,?,?,?,?,?)",
                bid, confirmedVer, confirmedVer == null ? null : new String(new char[64]).replace('\0', '0'),
                confirmedVer == null ? null : MEMBER2, confirmedVer == null ? null : now, MEMBER2, now, MEMBER2, now);
    }

    @Test
    public void S1_요약이_없으면_T1_체크는_409_SUMMARY_NOT_CONFIRMED이고_쓰지_않는다() throws Exception {
        String bid = opened(INST);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/tasks/T1/check", MEMBER2, "");
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("SUMMARY_NOT_CONFIRMED", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT DONE_YN FROM BID_PREP_TASK WHERE BID_CASE_ID=? AND TASK_CD='T1'", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='TASK_CHECK'", bid));
    }

    @Test
    public void S2_요약을_저장만_하고_확정하지_않으면_409() throws Exception {
        String bid = opened(INST);
        insertSummary(bid, null);
        flushCache();
        MvcResult r = postJson("/bidcases/" + bid + "/prep/tasks/T1/check", MEMBER2, "");
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("SUMMARY_NOT_CONFIRMED", json(r).path("detail").path("code").asText());
    }

    @Test
    public void S3_요약을_확정하면_T1_체크가_된다() throws Exception {
        String bid = opened(INST);
        confirmSummary(bid);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/tasks/T1/check", MEMBER2, "").getResponse().getStatus());
    }

    @Test
    public void S4_요약_없이_완료된_옛_자료는_완료_취소가_된다() throws Exception {
        String bid = opened(INST);
        jdbc.update("UPDATE BID_PREP_TASK SET DONE_YN=1 WHERE BID_CASE_ID=? AND TASK_CD='T1'", bid);
        flushCache();
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/tasks/T1/uncheck", MEMBER2, "").getResponse().getStatus());
    }

    /**
     * T3 확정본이 지정된 상태를 만든다 — 025 이후 T3 완료는 '그 건의 무효 아닌 T3 첨부를 가리키는 지정'이어야 하므로 첨부 행을 직접 넣고(저장 파일은 필요 없다)
     * 과제 행이 그것을 가리키게 한다. 실제 업로드·지정 경로는 PrepAttachApiTest 가 본다.
     */
    private void setT3Confirmed(String bid) {
        String sha = "00000000000000000000000000000000000000000000000000000000000000aa";
        String now = Times.nowIso();
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, "T3", "가상.xlsx", "xlsx", 10, sha, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "CHECKED", 1, MEMBER2, now, 0);
        long id = jdbc.queryForObject("SELECT MAX(ATTACH_ID) FROM BID_PREP_ATTACH WHERE BID_CASE_ID = ?", Long.class, bid);
        jdbc.update("UPDATE BID_PREP_TASK SET REF_ATTACH_ID = ?, REF_SHA256 = ?, REF_BY = ?, REF_AT = ? WHERE BID_CASE_ID = ? AND TASK_CD = 'T3'",
                id, sha, MEMBER2, now, bid);
    }

    private long planReq(String bid, String emp) throws Exception {
        MvcResult r = postJson("/bidcases/" + bid + "/prep/plan-approval-requests", emp, "");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        return json(r).path("req_id").asLong();
    }

    private MvcResult postUi(String path, String emp, String body, String screen, String button) throws Exception {
        MockHttpServletRequestBuilder b = post(path).contentType(MediaType.APPLICATION_JSON).content(body);
        if (screen != null) { b = b.header("X-Screen-Id", screen); }
        if (button != null) { b = b.header("X-Button-Id", button); }
        return mockMvc.perform(as(b, emp)).andReturn();
    }

    private static String decision(String d, String comment) {
        return "{\"decision\":\"" + d + "\",\"comment\":" + (comment == null ? "null" : "\"" + comment + "\"") + "}";
    }

    /** BID_PREP_ACT 에서 건·행위·결과·사번·화면·버튼·ui_valid·직전 상태가 모두 맞는 줄 수. */
    private int act(String bid, String action, String outcome, String emp, String screen, String button, int valid, String st) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=? AND ACTOR_EMP_NO=?"
                + " AND SCREEN_ID=? AND BUTTON_ID=? AND UI_VALID=? AND STATE_CD=?", bid, action, outcome, emp, screen, button, valid, st);
    }

    private int acts(String bid, String action) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=?", bid, action);
    }

    // ── 결재 감사(개설·기획승인의 회수·승인·반려) ───────────────────────

    @Test
    public void 개설_신청의_회수_반려_승인은_BID_PREP_ACT에_누가_어느_화면_어느_버튼을_한_줄씩_남긴다() throws Exception {
        String bid = confirm(MEMBER, INST);
        long r1 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, postUi("/approval-requests/" + r1 + "/cancel", MEMBER, "", "prep_detail", "withdraw").getResponse().getStatus());
        assertEquals(1, acts(bid, "OPEN_WITHDRAW"));
        assertEquals(1, act(bid, "OPEN_WITHDRAW", "OK", MEMBER, "prep_detail", "withdraw", 1, "OPEN_PENDING"));

        long r2 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, postUi("/approval-requests/" + r2 + "/decide", LEAD, decision("REJECT", "지명 재검토"),
                "approvals_inbox", "reject").getResponse().getStatus());
        assertEquals(1, acts(bid, "OPEN_REJECT"));
        assertEquals(1, act(bid, "OPEN_REJECT", "OK", LEAD, "approvals_inbox", "reject", 1, "OPEN_PENDING"));

        long r3 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, postUi("/approval-requests/" + r3 + "/decide", LEAD, decision("APPROVE", null),
                "approvals_inbox", "approve").getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
        assertEquals(1, acts(bid, "OPEN_APPROVE"));
        assertEquals(1, act(bid, "OPEN_APPROVE", "OK", LEAD, "approvals_inbox", "approve", 1, "OPEN_PENDING"));
    }

    @Test
    public void 기획승인의_결재함_취소_반려_승인도_한_줄씩_남고_결재함_취소_버튼은_허용_목록이다() throws Exception {
        String bid = opened(INST);
        makeReady(bid);
        long r1 = planReq(bid, MEMBER2);
        assertEquals(200, postUi("/approval-requests/" + r1 + "/cancel", MEMBER2, "", "approvals_mine", "cancel_request").getResponse().getStatus());
        assertEquals(1, act(bid, "PLAN_WITHDRAW", "OK", MEMBER2, "approvals_mine", "cancel_request", 1, "APPROVAL_PENDING"));

        long r2 = planReq(bid, MEMBER2);
        assertEquals(200, postUi("/approval-requests/" + r2 + "/decide", HEAD, decision("REJECT", "자료 보완 필요"),
                "approvals_inbox", "reject").getResponse().getStatus());
        assertEquals(1, act(bid, "PLAN_REJECT", "OK", HEAD, "approvals_inbox", "reject", 1, "APPROVAL_PENDING"));

        long r3 = planReq(bid, MEMBER2);
        assertEquals(200, postUi("/approval-requests/" + r3 + "/decide", HEAD, decision("APPROVE", null),
                "approvals_inbox", "approve").getResponse().getStatus());
        assertEquals("WRITING", state(bid));
        assertEquals(1, acts(bid, "PLAN_APPROVE"));
        assertEquals(1, act(bid, "PLAN_APPROVE", "OK", HEAD, "approvals_inbox", "approve", 1, "APPROVAL_PENDING"));
    }

    @Test
    public void 결재_머리글이_없거나_목록_밖이면_UNKNOWN으로_남고_원문은_저장하지_않는다() throws Exception {
        String bid = confirm(MEMBER, INST);
        long r1 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, postUi("/approval-requests/" + r1 + "/cancel", MEMBER, "", null, null).getResponse().getStatus());
        assertEquals(1, act(bid, "OPEN_WITHDRAW", "OK", MEMBER, "UNKNOWN", "UNKNOWN", 0, "OPEN_PENDING"));

        long r2 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, postUi("/approval-requests/" + r2 + "/decide", LEAD, decision("REJECT", "지명 재검토"),
                "board_review", "reject<script>").getResponse().getStatus());   // 이사회 화면 이름은 사전준비 목록 밖
        assertEquals(1, act(bid, "OPEN_REJECT", "OK", LEAD, "UNKNOWN", "UNKNOWN", 0, "OPEN_PENDING"));

        long r3 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, postUi("/approval-requests/" + r3 + "/decide", LEAD, decision("APPROVE", null),
                "approvals_inbox", "confirmed_docx").getResponse().getStatus());   // 화면만 맞음
        assertEquals(1, act(bid, "OPEN_APPROVE", "OK", LEAD, "approvals_inbox", "UNKNOWN", 0, "OPEN_PENDING"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND (SCREEN_ID='board_review'"
                + " OR BUTTON_ID LIKE '%script%' OR BUTTON_ID='confirmed_docx')", bid));
    }

    @Test
    public void 결재_실패_시도도_결과와_함께_한_줄씩_남고_성공_줄은_없다() throws Exception {
        String bid = confirm(MEMBER, INST);
        long r1 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(401, postUi("/approval-requests/" + r1 + "/decide", null, decision("APPROVE", null),
                "approvals_inbox", "approve").getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD LIKE 'OPEN_%' AND ACTOR_EMP_NO IS NULL", bid));
        assertEquals(403, postUi("/approval-requests/" + r1 + "/cancel", ADMIN, "", "approvals_mine", "cancel_request").getResponse().getStatus());
        assertEquals(1, act(bid, "OPEN_WITHDRAW", "DENIED", ADMIN, "approvals_mine", "cancel_request", 1, "OPEN_PENDING"));
        assertEquals(400, postUi("/approval-requests/" + r1 + "/decide", LEAD, decision("REJECT", null),
                "approvals_inbox", "reject").getResponse().getStatus());
        assertEquals(1, act(bid, "OPEN_REJECT", "INVALID", LEAD, "approvals_inbox", "reject", 1, "OPEN_PENDING"));
        assertEquals(400, postUi("/approval-requests/" + r1 + "/decide", LEAD, decision("MAYBE", null),
                "approvals_inbox", "approve").getResponse().getStatus());
        assertEquals(1, act(bid, "OPEN_DECIDE", "INVALID", LEAD, "approvals_inbox", "approve", 1, "OPEN_PENDING"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD IN ('OPEN_REJECT','OPEN_APPROVE') AND OUTCOME='OK'", bid));

        assertEquals(200, postUi("/approval-requests/" + r1 + "/cancel", MEMBER, "", "prep_detail", "withdraw").getResponse().getStatus());
        assertEquals(409, postUi("/approval-requests/" + r1 + "/cancel", MEMBER, "", "prep_detail", "withdraw").getResponse().getStatus());
        assertEquals(1, act(bid, "OPEN_WITHDRAW", "BLOCKED", MEMBER, "prep_detail", "withdraw", 1, "CONFIRMED"));
        assertEquals(1, act(bid, "OPEN_WITHDRAW", "OK", MEMBER, "prep_detail", "withdraw", 1, "OPEN_PENDING"));
    }

    // ── 제안 확정 ────────────────────────────────────────────────────

    @Test
    public void 제안_확정은_영업팀만_하고_기관당_활성_건은_하나다() throws Exception {
        assertEquals(401, postJson("/preps", null, "{\"institution_id\":\"" + INST + "\"}").getResponse().getStatus());
        assertEquals(403, postJson("/preps", DESIGNER, "{\"institution_id\":\"" + INST + "\"}").getResponse().getStatus());
        assertEquals(403, postJson("/preps", HEAD, "{\"institution_id\":\"" + INST + "\"}").getResponse().getStatus());
        assertEquals(404, postJson("/preps", MEMBER, "{\"institution_id\":\"no-such-inst\"}").getResponse().getStatus());
        String bid = confirm(MEMBER, INST);
        MvcResult second = postJson("/preps", LEAD, "{\"institution_id\":\"" + INST + "\"}");   // 같은 기관 두 번째 확정
        assertEquals(409, second.getResponse().getStatus());
        assertEquals("PREP_ALREADY_ACTIVE", json(second).path("detail").path("code").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=?", INST));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='CONFIRM'", bid));
    }

    @Test
    public void 확정_취소는_확정한_사람이나_영업팀장만_사유가_필요하고_취소하면_같은_건으로_다시_확정된다() throws Exception {
        String bid = confirm(MEMBER, INST);
        int cases = count("SELECT COUNT(*) FROM BID_CASES WHERE INSTITUTION_ID=?", INST);
        String path = "/bidcases/" + bid + "/prep/unconfirm";
        assertEquals(403, postJson(path, MEMBER2, "{\"reason\":\"사정이 바뀜\"}").getResponse().getStatus());   // 확정자도 팀장도 아님
        assertEquals(400, postJson(path, LEAD, "{\"reason\":\"\"}").getResponse().getStatus());
        assertEquals(422, postJson(path, LEAD, "{\"reason\":\"연락처 010-1234-5678\"}").getResponse().getStatus());
        assertEquals("CONFIRMED", state(bid));
        assertEquals(200, postJson(path, MEMBER, "{\"reason\":\"기관 사정으로 보류\"}").getResponse().getStatus());
        assertEquals("CANCELLED", state(bid));
        // 개설 전 확정 취소 건의 열람(security F3): 확정자·영업팀장·영업부장만. 취소 표시명은 '확정 취소'
        MvcResult seen = getAs("/bidcases/" + bid + "/prep", MEMBER);
        assertEquals(200, seen.getResponse().getStatus());
        assertEquals("확정 취소", json(seen).path("state_name").asText());
        assertEquals(404, getAs("/bidcases/" + bid + "/prep", MEMBER2).getResponse().getStatus());
        assertEquals(200, getAs("/bidcases/" + bid + "/prep", LEAD).getResponse().getStatus());
        assertEquals(200, getAs("/bidcases/" + bid + "/prep", HEAD).getResponse().getStatus());

        // 다시 확정하면 같은 BID_CASE 를 되살린다 — 새 건 없음, 확정자 갱신, 이력 CANCELLED→CONFIRMED
        MvcResult again = postJson("/preps", LEAD, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(201, again.getResponse().getStatus());
        assertEquals(bid, json(again).path("bid_case_id").asText());
        assertTrue(json(again).path("revived").asBoolean());
        assertEquals("CONFIRMED", state(bid));
        assertEquals(cases, count("SELECT COUNT(*) FROM BID_CASES WHERE INSTITUTION_ID=?", INST));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=?", INST));
        assertEquals(LEAD, jdbc.queryForObject("SELECT CONFIRMED_BY FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid));
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='CONFIRM'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='CONFIRM' AND FROM_STATE='CANCELLED' AND TO_STATE='CONFIRMED'", bid));
    }

    // ── 개설 신청·승인 ───────────────────────────────────────────────

    @Test
    public void 개설_대기_중_지명자는_상세가_404이고_체크는_403이며_배정은_아직_없다() throws Exception {
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);
        assertEquals("OPEN_PENDING", state(bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=?", bid));   // 승인 전 배정 없음
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_TASK WHERE BID_CASE_ID=?", bid));

        MvcResult hidden = getAs("/bidcases/" + bid + "/prep", MEMBER2);
        MvcResult none = getAs("/bidcases/no-such-case/prep", MEMBER2);
        assertEquals(404, hidden.getResponse().getStatus());
        assertEquals(404, none.getResponse().getStatus());
        assertEquals(none.getResponse().getContentAsString(StandardCharsets.UTF_8),
                hidden.getResponse().getContentAsString(StandardCharsets.UTF_8));   // 없는 건과 같은 응답 바이트
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/history", MEMBER2).getResponse().getStatus());
        assertEquals(403, postJson("/bidcases/" + bid + "/prep/tasks/T1/check", MEMBER2, "").getResponse().getStatus());
        // 상세·이력 두 번 숨겼으니 HIDDEN 2행
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTOR_EMP_NO=? AND OUTCOME='HIDDEN'", bid, MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTOR_EMP_NO=? AND ACTION_CD='CHECK' AND OUTCOME='DENIED'", bid, MEMBER2));

        MvcResult head = getAs("/bidcases/" + bid + "/prep", HEAD);   // 영업부장은 개설 대기 상세를 본다
        assertEquals(200, head.getResponse().getStatus());
        assertEquals("OPEN_PENDING", json(head).path("state_cd").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTOR_EMP_NO=? AND ACTION_CD='VIEW' AND OUTCOME='OK'", bid, HEAD));
        assertTrue(inInbox(LEAD, req));
    }

    @Test
    public void 개설_승인_뒤_진행_상태가_되고_지명자가_담당자로_배정되며_과제가_복사된다() throws Exception {
        String bid = opened(INST);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND EMP_NO=? AND ACTIVE_YN=1", bid, MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGN_LOG WHERE BID_CASE_ID=? AND ACTION_CD='ASSIGN' AND REQ_ID IS NOT NULL", bid));
        assertEquals(6, count("SELECT COUNT(*) FROM BID_PREP_TASK WHERE BID_CASE_ID=?", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='OPEN_APPROVE'", bid));
        assertEquals("개설 승인 — 지명 담당자에게 지정 쪽지 1통", 1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=? AND CONTENT LIKE '[담당자 지정]%'", MEMBER2));
        assertEquals("지명되지 않은 상신자에게는 지정 쪽지 없음", 0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=? AND CONTENT LIKE '[담당자 지정]%'", MEMBER));
        assertEquals("승인자에게는 없음", 0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=? AND CONTENT LIKE '[담당자 지정]%'", LEAD));

        MvcResult r = getAs("/bidcases/" + bid + "/prep", MEMBER2);
        assertEquals(200, r.getResponse().getStatus());
        JsonNode v = json(r);
        assertEquals("IN_PROGRESS", v.path("state_cd").asText());
        assertTrue(v.path("viewer").path("is_assignee").asBoolean());
        assertEquals(6, v.path("tasks").size());
        assertEquals(4, v.path("progress").path("total").asInt());   // T4·T6 은 준비중이라 분모에서 빠진다
        assertEquals(0, v.path("progress").path("done").asInt());
        assertFalse(v.path("plan_approval_ready").asBoolean());
        JsonNode t5 = null;
        for (JsonNode t : v.path("tasks")) {
            if ("T5".equals(t.path("task_cd").asText())) {
                t5 = t;
            }
        }
        assertNotNull(t5);
        assertEquals("LOCKED", t5.path("state").asText());   // T3 이 끝나야 열린다
        assertEquals("T3", t5.path("locked_by").asText());
        // 담당이 아닌 영업팀원은 404, 영업부장은 200
        assertEquals(404, getAs("/bidcases/" + bid + "/prep", MEMBER).getResponse().getStatus());
        assertEquals(200, getAs("/bidcases/" + bid + "/prep", HEAD).getResponse().getStatus());
    }

    @Test
    public void 승인자가_지명자이면_403이고_배정은_생기지_않는다() throws Exception {
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);
        // 신청 뒤 지명 목록에 결재자가 끼어든 상황을 만든다(서버 방어 확인 — API 로는 만들 수 없다)
        jdbc.update("UPDATE APPROVAL_REQUEST SET PAYLOAD = ? WHERE REQ_ID = ?",
                "{\"bid_case_id\":\"" + bid + "\",\"nominee_emp_nos\":" + arr(MEMBER2, LEAD) + "}", req);
        flushCache();
        assertEquals(403, decide(LEAD, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("OPEN_PENDING", state(bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=?", bid));
        assertEquals("403이면 지정 쪽지 없음", 0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=? AND CONTENT LIKE '[담당자 지정]%'", MEMBER2));
    }

    @Test
    public void 팀장이_상신하거나_지명되면_영업부장이_결재한다() throws Exception {
        String bid = confirm(LEAD, INST);
        long req = openReq(bid, LEAD, MEMBER2);   // 팀장 상신
        assertTrue(inInbox(HEAD, req));
        assertFalse(inInbox(LEAD2, req));
        assertEquals(403, decide(LEAD2, req, "APPROVE", null).getResponse().getStatus());   // 다른 팀장은 결재할 수 없다
        assertEquals(200, decide(HEAD, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND EMP_NO=?", bid, MEMBER2));
    }

    @Test
    public void 팀장을_지명하면_영업부장이_결재한다() throws Exception {
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2, LEAD);   // 지명자 중 영업팀장(같은 팀 — 다른 팀 지명은 11-27 부터 400)
        assertTrue(inInbox(HEAD, req));
        assertFalse(inInbox(LEAD, req));
        assertEquals(200, decide(HEAD, req, "APPROVE", null).getResponse().getStatus());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
    }

    @Test
    public void 개설_신청은_영업팀만_하고_지명은_영업부장_불가_이미_대기_중이면_409() throws Exception {
        String bid = confirm(MEMBER, INST);
        String path = "/bidcases/" + bid + "/prep/open-requests";
        assertEquals(403, postJson(path, DESIGNER, "{\"emp_nos\":" + arr(MEMBER2) + "}").getResponse().getStatus());
        assertEquals(400, postJson(path, MEMBER, "{\"emp_nos\":" + arr(HEAD) + "}").getResponse().getStatus());   // 영업부장 지명 불가
        assertEquals(400, postJson(path, MEMBER, "{\"emp_nos\":[]}").getResponse().getStatus());
        assertEquals(400, postJson(path, MEMBER, "{\"emp_nos\":" + arr(MEMBER2, MEMBER2) + "}").getResponse().getStatus());
        openReq(bid, MEMBER, MEMBER2);
        MvcResult dup = postJson(path, MEMBER, "{\"emp_nos\":" + arr(MEMBER2) + "}");
        assertEquals(409, dup.getResponse().getStatus());
        assertEquals("OPEN_PENDING", json(dup).path("detail").path("code").asText());
        // 대기 중 확정 취소는 먼저 회수하라는 409
        MvcResult un = postJson("/bidcases/" + bid + "/prep/unconfirm", LEAD, "{\"reason\":\"취소\"}");
        assertEquals(409, un.getResponse().getStatus());
        assertEquals("OPEN_PENDING", json(un).path("detail").path("code").asText());
    }

    @Test
    public void 개설_신청_회수와_반려는_확정됨으로_되돌린다() throws Exception {
        String bid = confirm(MEMBER, INST);
        long r1 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(403, postJson("/approval-requests/" + r1 + "/cancel", ADMIN, "").getResponse().getStatus());   // 관리자도 남의 신청은 못 거둔다
        assertEquals(200, postJson("/approval-requests/" + r1 + "/cancel", MEMBER, "").getResponse().getStatus());
        assertEquals("CONFIRMED", state(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='OPEN_WITHDRAW'", bid));

        long r2 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(400, decide(LEAD, r2, "REJECT", null).getResponse().getStatus());   // 반려는 의견 필수
        assertEquals(200, decide(LEAD, r2, "REJECT", "지명 재검토").getResponse().getStatus());
        assertEquals("CONFIRMED", state(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='OPEN_REJECT'", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=?", bid));
        assertEquals("회수·반려에는 지정 쪽지 없음", 0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=? AND CONTENT LIKE '[담당자 지정]%'", MEMBER2));
        openReq(bid, MEMBER, MEMBER2);   // 다시 신청할 수 있다
    }

    // ── 과제 체크·기획승인·작성하기 ──────────────────────────────────

    @Test
    public void 체크는_담당자만_직접_체크_과제만_잠긴_과제는_409() throws Exception {
        String bid = opened(INST);
        String base = "/bidcases/" + bid + "/prep/tasks/";
        assertEquals(403, postJson(base + "T1/check", MEMBER, "").getResponse().getStatus());   // 담당 아님
        assertEquals(403, postJson(base + "T1/check", HEAD, "").getResponse().getStatus());     // 영업부장은 읽기 전용
        assertEquals(401, postJson(base + "T1/check", null, "").getResponse().getStatus());
        MvcResult fact = postJson(base + "T3/check", MEMBER2, "");   // 사실 판정 과제
        assertEquals(409, fact.getResponse().getStatus());
        assertEquals("NOT_MANUAL", json(fact).path("detail").path("code").asText());
        assertEquals(404, postJson(base + "T9/check", MEMBER2, "").getResponse().getStatus());
        MvcResult prepairing = postJson(base + "T6/check", MEMBER2, "");   // 준비중(실물 없음)
        assertEquals(409, prepairing.getResponse().getStatus());
        assertEquals("TASK_NOT_AVAILABLE", json(prepairing).path("detail").path("code").asText());

        confirmSummary(bid);
        MvcResult ok = postJson(base + "T1/check", MEMBER2, "");
        assertEquals(200, ok.getResponse().getStatus());
        assertEquals(1, json(ok).path("progress").path("done").asInt());
        assertEquals(409, postJson(base + "T1/check", MEMBER2, "").getResponse().getStatus());   // 이미 체크됨
        assertEquals(200, postJson(base + "T1/uncheck", MEMBER2, "").getResponse().getStatus());
        assertEquals(409, postJson(base + "T1/uncheck", MEMBER2, "").getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='TASK_CHECK' AND ACTOR_EMP_NO=?", bid, MEMBER2));
    }

    @Test
    public void 필수_과제가_남아_있으면_기획승인_요청은_409_NOT_READY() throws Exception {
        String bid = opened(INST);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/plan-approval-requests", MEMBER2, "");
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("NOT_READY", json(r).path("detail").path("code").asText());
        String missing = json(r).path("detail").path("missing").toString();
        assertTrue(missing, missing.contains("T1") && missing.contains("T2") && missing.contains("T3") && missing.contains("T5"));
        assertEquals(403, postJson("/bidcases/" + bid + "/prep/plan-approval-requests", MEMBER, "").getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
    }

    @Test
    public void 기획승인_승인_때_필수_과제를_다시_판정해_어긋나면_409() throws Exception {
        String bid = opened(INST);
        makeReady(bid);
        long req = planReq(bid, MEMBER2);
        assertEquals("APPROVAL_PENDING", state(bid));
        assertTrue(inInbox(HEAD, req));
        // 상신 뒤 T3 확정본 지정이 풀린 상황
        jdbc.update("UPDATE BID_PREP_TASK SET REF_ATTACH_ID = NULL WHERE BID_CASE_ID = ? AND TASK_CD = 'T3'", bid);
        flushCache();
        MvcResult r = decide(HEAD, req, "APPROVE", null);
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("NOT_READY", json(r).path("detail").path("code").asText());
        assertEquals("APPROVAL_PENDING", state(bid));
        assertEquals(0, count("SELECT DONE_YN FROM BID_PREP_TASK WHERE BID_CASE_ID=? AND TASK_CD='T3'", bid));   // 자동 미완료 전환
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='AUTO_UNDONE' AND ACTOR_EMP_NO IS NULL", bid));
    }

    @Test
    public void 기획승인_승인은_바로_작성_중이고_세_팀_작업을_만들며_작성하기는_409() throws Exception {
        String bid = opened(INST);
        makeReady(bid);
        long req = planReq(bid, MEMBER2);
        assertEquals(403, decide(LEAD, req, "APPROVE", null).getResponse().getStatus());   // 결재자는 영업부장 고정
        assertEquals(200, decide(HEAD, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("WRITING", state(bid));
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", bid));   // 178 — 작업은 제안서 담당자 배정 반영 때 생긴다
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='PLAN_APPROVE'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='WRITE_START' AND ACTOR_EMP_NO=? AND REQ_ID=?",
                bid, HEAD, req));
        // 자동 작성 시작 행의 이력 문구(사용자 12-07 a4p) — REQ_ID 가 있는 WRITE_START 만 '(사전준비 승인)'
        String autoLabel = null;
        for (JsonNode h : json(getAs("/bidcases/" + bid + "/prep/history", HEAD))) {
            if ("WRITE_START".equals(h.path("event_cd").asText())) {
                autoLabel = h.path("event_name").asText();
            }
        }
        assertEquals("제안서 작성 시작(사전준비 승인)", autoLabel);

        String path = "/bidcases/" + bid + "/prep/start-writing";
        assertEquals(403, postJson(path, MEMBER, "").getResponse().getStatus());
        assertEquals(403, postJson(path, HEAD, "").getResponse().getStatus());
        assertEquals(409, postJson(path, MEMBER2, "").getResponse().getStatus());   // 이미 작성 중
        assertEquals("WRITING", state(bid));
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", bid));
    }

    /** 178 — 개설·사전준비 승인은 작업을 만들지 않는다(작업은 제안서 담당자 배정 반영 때). 작업이 필요한 시험은 배정 결과를 SQL 로 흉내 낸다. */
    private void seedTasks(String bid) {
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, PROGRESS_PCT) VALUES (?,?,?,?,0)", "task-s" + bid.hashCode() + "a", bid, "영업", "대기");
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, PROGRESS_PCT) VALUES (?,?,?,?,0)", "task-s" + bid.hashCode() + "b", bid, "전산", "대기");
    }

    @Test
    public void 개설해도_작업이_없고_옛_사전준비_승인도_작업을_만들지_않는다() throws Exception {
        String bid = opened(INST);
        // 178 — 개설 때 작업이 생기지 않는다(작업 생성 = 제안서 담당자 배정 승인)
        assertEquals("IN_PROGRESS", state(bid));
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='PLAN_SUBMIT'", bid));
        makeReady(bid);
        long req = planReq(bid, MEMBER2);   // 옛 대기 요청 호환
        assertEquals(200, decide(HEAD, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("WRITING", state(bid));
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 중단한_건의_작업은_작업함_목록에서_숨기고_행은_남긴다() throws Exception {
        String bid = opened(INST);
        seedTasks(bid);
        assertEquals(2, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", bid));
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());
        assertEquals("CANCELLED", state(bid));
        assertEquals(2, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", bid));   // 행 보존
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS T WHERE T.BID_CASE_ID=? AND NOT EXISTS "
                + "(SELECT 1 FROM BID_PREP P WHERE P.BID_CASE_ID = T.BID_CASE_ID AND P.STATE_CD = 'CANCELLED')", bid));   // 목록 조건과 같은 식
    }

    @Test
    public void 중단한_건의_작업은_쓰기와_결재가_409_PREP_CANCELLED로_막히고_결재함에서_빠진다() throws Exception {   // 12-11 security
        String bid = opened(INST);
        seedTasks(bid);
        String tid = jdbc.queryForObject("SELECT TASK_ID FROM TASKS WHERE BID_CASE_ID=? AND TEAM='영업'", String.class, bid);
        jdbc.update("UPDATE TASKS SET STATUS=? WHERE TASK_ID=?", com.kbstar.kgi.ggreport.web.support.Teams.SUBMITTED_STATUS, tid);
        flushCache();
        assertTrue(getAs("/approvals", LEAD).getResponse().getContentAsString(StandardCharsets.UTF_8).contains(tid));   // 중단 전에는 결재함에 있다
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());

        MvcResult draft = mockMvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/tasks/" + tid + "/draft")
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"x\"}").header("X-User-Id", "dave"), MEMBER2)).andReturn();
        assertEquals(409, draft.getResponse().getStatus());
        assertEquals("PREP_CANCELLED", json(draft).path("detail").path("code").asText());
        MvcResult up = mockMvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/tasks/" + tid + "/files")
                .file(new org.springframework.mock.web.MockMultipartFile("file", "a.txt", "text/plain", "x".getBytes()))
                .header("X-User-Id", "dave"), MEMBER2)).andReturn();
        assertEquals(409, up.getResponse().getStatus());
        MvcResult appr = postJson("/tasks/" + tid + "/approve", LEAD, "{\"approved\":true}");
        assertEquals(409, appr.getResponse().getStatus());   // 결재 경로도 같은 검사(TaskCommandService.approve)
        assertFalse(getAs("/approvals", LEAD).getResponse().getContentAsString(StandardCharsets.UTF_8).contains(tid));
    }

    @Test
    public void 기획승인_회수와_반려는_진행_상태로_되돌린다() throws Exception {
        String bid = opened(INST);
        makeReady(bid);
        long r1 = planReq(bid, MEMBER2);
        assertEquals(200, postJson("/approval-requests/" + r1 + "/cancel", MEMBER2, "").getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
        long r2 = planReq(bid, MEMBER2);
        assertEquals(400, decide(HEAD, r2, "REJECT", null).getResponse().getStatus());
        assertEquals(200, decide(HEAD, r2, "REJECT", "자료 보완 필요").getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='PLAN_WITHDRAW'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='PLAN_REJECT'", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", bid));   // 178 — 반려·회수는 작업을 만들지도 지우지도 않는다
    }

    // ── 중단 ─────────────────────────────────────────────────────────

    @Test
    public void 중단은_개설_뒤_영업팀장만_사유가_필요하다() throws Exception {
        String bid = confirm(MEMBER, INST);
        String path = "/bidcases/" + bid + "/prep/cancel";
        assertEquals(409, postJson(path, LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());   // 개설 전은 확정 취소를 쓴다
        long req = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, decide(LEAD, req, "APPROVE", null).getResponse().getStatus());

        assertEquals(403, postJson(path, MEMBER2, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());
        assertEquals(403, postJson(path, HEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());
        assertEquals(400, postJson(path, LEAD, "{\"reason\":\"\"}").getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
        assertEquals(404, postJson(path, LEAD2, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());   // 다른 팀 팀장 — 건부터 없다(사용자 11-27)
        assertEquals("IN_PROGRESS", state(bid));
        assertEquals(200, postJson(path, LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());
        assertEquals("CANCELLED", state(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='CANCEL' AND REASON IS NOT NULL", bid));

        // 담당 해제(사용자 결정 ③): 활성 배정 0, 해제자·시각 기록, 배정 이력 RELEASE, 변경 신청 무효화용 GROUP_VER 증가
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND EMP_NO=? AND ACTIVE_YN=0 AND RELEASED_BY=? AND RELEASED_AT IS NOT NULL",
                bid, MEMBER2, LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGN_LOG WHERE BID_CASE_ID=? AND ACTION_CD='RELEASE' AND TARGET_EMP_NO=? AND ACTOR_EMP_NO=?",
                bid, MEMBER2, LEAD));
        assertEquals(2, count("SELECT GROUP_VER FROM BID_ASSIGN_CASE WHERE BID_CASE_ID=?", bid));
        // 쓰기 권한 회수 — 옛 담당자는 체크·작성하기 403, 읽기만 가능(표시명 '중단(미참여)'), 영업팀장·영업부장도 읽기(같은 팀 확정자(비팀장)도 184 이력 열람으로 읽기 — 717행, 다른 팀 팀장·디자이너는 404 — 718·719행)
        assertEquals(403, postJson("/bidcases/" + bid + "/prep/tasks/T1/check", MEMBER2, "").getResponse().getStatus());
        assertEquals(403, postJson("/bidcases/" + bid + "/prep/start-writing", MEMBER2, "").getResponse().getStatus());
        MvcResult old = getAs("/bidcases/" + bid + "/prep", MEMBER2);
        assertEquals(200, old.getResponse().getStatus());
        assertEquals("CANCELLED", json(old).path("state_cd").asText());
        assertEquals("중단(미참여)", json(old).path("state_name").asText());
        assertFalse(json(old).path("viewer").path("is_assignee").asBoolean());
        assertEquals(0, json(old).path("assignees").size());
        assertEquals(200, getAs("/bidcases/" + bid + "/prep/history", MEMBER2).getResponse().getStatus());
        assertEquals(200, getAs("/bidcases/" + bid + "/prep", LEAD).getResponse().getStatus());
        assertEquals(200, getAs("/bidcases/" + bid + "/prep", HEAD).getResponse().getStatus());
        // 184 이력 열람: 같은 팀 영업(확정자·비팀장)은 끝난 건을 읽기 전용으로 읽는다(이전 404). 다른 팀 팀장·디자이너는 여전히 404
        assertEquals(200, getAs("/bidcases/" + bid + "/prep", MEMBER).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/" + bid + "/prep", LEAD2).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/" + bid + "/prep", DESIGNER).getResponse().getStatus());

        // 개설 뒤 중단된 건은 같은 건으로 되살리지 않는다 — 건을 지정하면 409 PREP_ABORTED, 기관만 지정하면 새 건
        MvcResult named = postJson("/preps", MEMBER, "{\"institution_id\":\"" + INST + "\",\"bid_case_id\":\"" + bid + "\"}");
        assertEquals(409, named.getResponse().getStatus());
        assertEquals("PREP_ABORTED", json(named).path("detail").path("code").asText());
        String fresh = confirm(MEMBER, INST);
        assertFalse(fresh.equals(bid));
        assertEquals("CANCELLED", state(bid));
    }

    // ── 목록·이력 ────────────────────────────────────────────────────

    @Test
    public void 목록은_기관명_상태_진척_담당자_이름만_보여주고_영업팀과_디자이너가_본다() throws Exception {
        assertEquals(401, getAs("/preps", null).getResponse().getStatus());
        assertEquals(200, getAs("/preps", DESIGNER).getResponse().getStatus());   // 입찰 현황판 보기(사용자 결정 2026-11-17)
        assertEquals(403, getAs("/preps", ADMIN).getResponse().getStatus());
        String bid = opened(INST);
        for (String emp : new String[]{MEMBER, HEAD}) {   // 담당이 아니어도 목록은 본다
            MvcResult r = getAs("/preps", emp);
            assertEquals(200, r.getResponse().getStatus());
            JsonNode item = null;
            for (JsonNode n : json(r)) {
                if (bid.equals(n.path("bid_case_id").asText())) {
                    item = n;
                }
            }
            assertNotNull(item);
            assertFalse(item.path("institution_name").asText().isEmpty());
            assertEquals("IN_PROGRESS", item.path("state_cd").asText());
            assertEquals(4, item.path("progress").path("total").asInt());
            assertEquals("윤서준", item.path("assignee_names").get(0).asText());
            assertFalse(item.has("tasks"));
            assertFalse(item.has("assignees"));
            assertFalse(item.has("confirmed_by"));
        }
    }

    @Test
    public void 디자이너는_목록만_보고_담당이_아닌_건의_상세는_404_쓰기는_403() throws Exception {
        String bid = opened(INST);
        JsonNode item = listItem(json(getAs("/preps", DESIGNER)), bid);
        assertNotNull(item);
        assertEquals("IN_PROGRESS", item.path("state_cd").asText());
        assertFalse(item.path("can_view").asBoolean());
        assertFalse(item.has("tasks"));
        assertFalse(item.has("confirmed_by"));
        assertEquals(404, getAs("/bidcases/" + bid + "/prep", DESIGNER).getResponse().getStatus());   // 담당이 아니면 상세 404(담당자면 열람은 그대로 — 단 디자이너는 담당 지정이 막혀 있다)
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/history", DESIGNER).getResponse().getStatus());
        assertEquals(403, postJson("/preps", DESIGNER, "{\"institution_id\":\"" + INST + "\"}").getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH='/preps' AND HTTP_METHOD='GET'", DESIGNER));   // 목록 GET 은 거부 기록이 없다
    }

    @Test
    public void 이력은_담당자와_영업부장이_보고_비담당은_404() throws Exception {
        String bid = opened(INST);
        MvcResult r = getAs("/bidcases/" + bid + "/prep/history", MEMBER2);
        assertEquals(200, r.getResponse().getStatus());
        String events = json(r).toString();
        assertTrue(events, events.contains("CONFIRM") && events.contains("OPEN_SUBMIT") && events.contains("OPEN_APPROVE"));
        assertTrue(json(r).get(0).has("emp_verified"));
        assertEquals(200, getAs("/bidcases/" + bid + "/prep/history", HEAD).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/history", MEMBER).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/history", DESIGNER).getResponse().getStatus());
    }

    // ── 옛 최초 배정 경로(B2) ────────────────────────────────────────

    @Test
    public void 옛_흐름_스위치가_닫히면_팀장_직접_최초_배정은_막힌다() throws Exception {
        String res = mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"institution_id\":\"" + INST + "\"}").header("X-User-Id", "dave"))
                .andReturn().getResponse().getContentAsString();
        String bc = om.readTree(res).path("bid_case_id").asText();
        legacy.setOpenForTest(false);
        try {
            MvcResult r = postJson("/bidcases/" + bc + "/assignments", LEAD, "{\"emp_nos\":" + arr(MEMBER) + "}");
            assertEquals(403, r.getResponse().getStatus());
            assertEquals("LEGACY_CLOSED", json(r).path("detail").path("code").asText());
            assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=?", bc));
        } finally {
            legacy.setOpenForTest(true);
        }
        assertEquals(201, postJson("/bidcases/" + bc + "/assignments", LEAD, "{\"emp_nos\":" + arr(MEMBER) + "}")
                .getResponse().getStatus());   // 열림이면 옛 동작 그대로
    }

    // ── NEXT 70 후속(qa P2-1~P2-6·P3, security F3·F4·F5·F8, 사용자 결정 ①~④) ─────────────

    /** 옛 흐름(공고 반입)으로 생긴 사전준비 행 없는 입찰 건을 만든다. */
    private String legacyCase(String inst) throws Exception {
        MvcResult r = mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"" + inst + "\"}").header("X-User-Id", "dave")).andReturn();
        String bc = json(r).path("bid_case_id").asText();
        assertFalse(r.getResponse().getContentAsString(), bc.isEmpty());
        return bc;
    }

    private MvcResult confirmWith(String emp, String inst, String bid) throws Exception {
        return postJson("/preps", emp, "{\"institution_id\":\"" + inst + "\",\"bid_case_id\":\"" + bid + "\"}");
    }

    private static JsonNode task(JsonNode view, String cd) {
        for (JsonNode t : view.path("tasks")) {
            if (cd.equals(t.path("task_cd").asText())) {
                return t;
            }
        }
        return null;
    }

    @Test
    public void 기획승인_승인은_오케스트레이터_5번_게이트를_건드리지_않는다() throws Exception {   // 사용자 결정 ① · qa P2-1
        String bid = opened(INST);
        makeReady(bid);
        String now = Times.nowIso();
        jdbc.update("INSERT INTO ORCH_RUN (RUN_ID, INSTITUTION_ID, STATUS, CURRENT_NODE, PENDING_GATE,"
                        + " ACTIVE_INSTITUTION_ID, CREATED_AT, UPDATED_AT) VALUES (?,?,?,?,?,?,?,?)",
                "prep-gate-run", INST, "PENDING_APPROVAL", "rfi", "기획승인", INST, now, now);
        long req = planReq(bid, MEMBER2);
        assertEquals(200, decide(HEAD, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("WRITING", state(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='PLAN_APPROVE'", bid));
        assertEquals("PENDING_APPROVAL", jdbc.queryForObject("SELECT STATUS FROM ORCH_RUN WHERE RUN_ID=?", String.class, "prep-gate-run"));
        assertEquals("기획승인", jdbc.queryForObject("SELECT PENDING_GATE FROM ORCH_RUN WHERE RUN_ID=?", String.class, "prep-gate-run"));
    }

    @Test
    public void 작성_가능_뒤_필수_과제가_풀리면_작성하기가_다시_막힌다() throws Exception {   // qa P2-2
        String bid = opened(INST);
        makeReady(bid);
        long req = planReq(bid, MEMBER2);
        assertEquals(200, decide(HEAD, req, "APPROVE", null).getResponse().getStatus());
        // 승인은 바로 작성 중이 되므로, 승인 전부터 있던 작성 가능 건(기존 데이터)을 흉내 낸다
        jdbc.update("DELETE FROM TASKS WHERE BID_CASE_ID=?", bid);
        jdbc.update("UPDATE BID_PREP SET STATE_CD='WRITABLE' WHERE BID_CASE_ID=?", bid);
        flushCache();
        MvcResult before = getAs("/bidcases/" + bid + "/prep", MEMBER2);
        assertTrue(json(before).path("viewer").path("can_start_writing").asBoolean());

        jdbc.update("UPDATE BID_PREP_TASK SET REF_ATTACH_ID = NULL WHERE BID_CASE_ID = ? AND TASK_CD = 'T3'", bid);   // 확정본 지정이 풀림
        flushCache();
        MvcResult after = getAs("/bidcases/" + bid + "/prep", MEMBER2);
        assertEquals(200, after.getResponse().getStatus());
        assertFalse(json(after).path("viewer").path("can_start_writing").asBoolean());
        assertFalse(json(after).path("plan_approval_ready").asBoolean());
        MvcResult blocked = postJson("/bidcases/" + bid + "/prep/start-writing", MEMBER2, "");
        assertEquals(409, blocked.getResponse().getStatus());
        assertEquals("NOT_READY", json(blocked).path("detail").path("code").asText());
        assertEquals("WRITABLE", state(bid));
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 이사회_자료_확정이면_T5가_자동_완료되고_부결이어도_완료_꼬리표만_붙으며_재작성_요구로_풀리면_자동_미완료() throws Exception {   // qa §6-1 · 사용자 결정 ④
        String bid = opened(INST);
        confirmSummary(bid);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/tasks/T1/check", MEMBER2, "").getResponse().getStatus());
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/tasks/T2/check", MEMBER2, "").getResponse().getStatus());
        String now = Times.nowIso();
        setT3Confirmed(bid);
        jdbc.update("INSERT INTO BOARD_MATERIAL (BID_CASE_ID, INSTITUTION_ID, BOARD_YEAR, STATUS_CD, RESULT_CD, FORM_ID, FORM_VER, CUR_SNAP,"
                        + " CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, INST, 2026, "CONFIRMED", "REJECTED", "default_doc", 0, 0, MEMBER2, now, MEMBER2, now);
        flushCache();

        JsonNode v = json(getAs("/bidcases/" + bid + "/prep", MEMBER2));
        JsonNode t5 = task(v, "T5");
        assertNotNull(t5);
        assertEquals("DONE", t5.path("state").asText());                  // 부결이어도 확정이면 완료
        assertTrue(t5.path("done_by").isNull());                          // 시스템 판정
        assertEquals("REJECTED", v.path("board_result").asText());
        assertEquals("부결", v.path("board_result_name").asText());
        assertTrue(v.path("plan_approval_ready").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='AUTO_DONE' AND TASK_CD='T5' AND ACTOR_EMP_NO IS NULL", bid));

        jdbc.update("UPDATE BOARD_MATERIAL SET STATUS_CD = 'DRAFT', RESULT_CD = NULL WHERE BID_CASE_ID = ?", bid);   // 영업부장 재작성 요구
        flushCache();
        JsonNode w = json(getAs("/bidcases/" + bid + "/prep", MEMBER2));
        assertEquals("TODO", task(w, "T5").path("state").asText());
        assertTrue(w.path("board_result").isNull());
        assertFalse(w.path("plan_approval_ready").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='AUTO_UNDONE' AND TASK_CD='T5'", bid));
    }

    @Test
    public void 사전준비_건에는_스위치와_무관하게_직접_배정이_409이고_개설_승인은_그대로_된다() throws Exception {   // qa P2-3
        String bid = confirm(MEMBER, INST);
        String path = "/bidcases/" + bid + "/assignments";
        MvcResult open = postJson(path, LEAD, "{\"emp_nos\":" + arr(MEMBER) + "}");
        assertEquals(409, open.getResponse().getStatus());
        assertEquals("PREP_CASE", json(open).path("detail").path("code").asText());
        legacy.setOpenForTest(false);
        try {
            MvcResult closed = postJson(path, LEAD, "{\"emp_nos\":" + arr(MEMBER) + "}");
            assertEquals(409, closed.getResponse().getStatus());   // 닫힘이어도 LEGACY_CLOSED(403)가 아니라 같은 409
            assertEquals("PREP_CASE", json(closed).path("detail").path("code").asText());
        } finally {
            legacy.setOpenForTest(true);
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=?", bid));
        long req = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, decide(LEAD, req, "APPROVE", null).getResponse().getStatus());   // 막다른 길이 없다
        assertEquals("IN_PROGRESS", state(bid));
    }

    @Test
    public void 확정에_건을_지정하는_경로_다른_기관_404_이미_확정_409_정상_201과_새_건_없음() throws Exception {   // qa §6-4
        String other = legacyCase("dobong");
        assertEquals(404, confirmWith(MEMBER, INST, other).getResponse().getStatus());
        assertEquals(404, confirmWith(MEMBER, INST, "no-such-case").getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=?", INST));

        String lc = legacyCase(INST);
        int cases = count("SELECT COUNT(*) FROM BID_CASES WHERE INSTITUTION_ID=?", INST);
        MvcResult ok = confirmWith(MEMBER, INST, lc);
        assertEquals(201, ok.getResponse().getStatus());
        assertEquals(lc, json(ok).path("bid_case_id").asText());
        assertFalse(json(ok).path("revived").asBoolean());
        assertEquals(cases, count("SELECT COUNT(*) FROM BID_CASES WHERE INSTITUTION_ID=?", INST));   // 새 건이 생기지 않는다
        assertEquals("CONFIRMED", state(lc));

        MvcResult again = confirmWith(LEAD, INST, lc);   // 이미 확정된 건
        assertEquals(409, again.getResponse().getStatus());
        assertEquals("PREP_ALREADY_ACTIVE", json(again).path("detail").path("code").asText());
    }

    @Test
    public void 옛_직접_배정의_머리_행이_있는_건은_확정할_수_없다() throws Exception {   // security F8
        String lc = legacyCase(INST);
        assertEquals(201, postJson("/bidcases/" + lc + "/assignments", LEAD, "{\"emp_nos\":" + arr(MEMBER) + "}").getResponse().getStatus());
        MvcResult r = confirmWith(MEMBER, INST, lc);
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("ASSIGNED_ALREADY", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE BID_CASE_ID=?", lc));
    }

    @Test
    public void 중단은_기획승인_중과_개설_대기에서는_409_작성_가능과_작성_중에서는_200_사유에_개인정보면_422() throws Exception {   // qa §6-5
        String bid = opened(INST);
        makeReady(bid);
        long req = planReq(bid, MEMBER2);
        String path = "/bidcases/" + bid + "/prep/cancel";
        MvcResult pending = postJson(path, LEAD, "{\"reason\":\"미참여 결정\"}");
        assertEquals(409, pending.getResponse().getStatus());
        assertEquals("PLAN_PENDING", json(pending).path("detail").path("code").asText());
        assertEquals("APPROVAL_PENDING", state(bid));
        assertEquals(200, decide(HEAD, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("WRITING", state(bid));   // 승인은 바로 작성 중
        jdbc.update("UPDATE BID_PREP SET STATE_CD='WRITABLE' WHERE BID_CASE_ID=?", bid);   // 작성 가능(기존 건)에서 중단하는 경로를 유지
        flushCache();
        assertEquals(422, postJson(path, LEAD, "{\"reason\":\"연락처 010-1234-5678\"}").getResponse().getStatus());
        assertEquals("WRITABLE", state(bid));
        assertEquals(200, postJson(path, LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());   // 작성 가능에서 중단
        assertEquals("CANCELLED", state(bid));

        String b2 = confirm(MEMBER, INST);   // 개설 대기에서는 중단이 아니라 회수
        openReq(b2, MEMBER, MEMBER2);
        assertEquals(409, postJson("/bidcases/" + b2 + "/prep/cancel", LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());
        assertEquals("OPEN_PENDING", state(b2));

        String b3 = opened("dobong");   // 작성 중에서 중단
        makeReady(b3);
        long r3 = planReq(b3, MEMBER2);
        assertEquals(200, decide(HEAD, r3, "APPROVE", null).getResponse().getStatus());
        assertEquals("WRITING", state(b3));
        assertEquals(404, postJson("/bidcases/" + b3 + "/prep/cancel", LEAD2, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());   // 다른 팀 팀장(11-27)
        assertEquals("WRITING", state(b3));
        assertEquals(200, postJson("/bidcases/" + b3 + "/prep/cancel", LEAD, "{\"reason\":\"미참여 결정\"}").getResponse().getStatus());
        assertEquals("CANCELLED", state(b3));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", b3));
        assertEquals(0, count("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?", b3));   // 178 — 배정 없이 개설·승인만 한 건은 작업이 없다
    }

    // ── NEXT 70 화면 후속(열람 범위·지명자 이름·완료 조건·상태명, 사용자 결정 2026-11-11) ─────

    private static JsonNode listItem(JsonNode list, String bid) {
        for (JsonNode n : list) {
            if (bid.equals(n.path("bid_case_id").asText())) {
                return n;
            }
        }
        return null;
    }

    @Test
    public void 확정됨_상세와_이력은_영업팀_전원이_보고_목록_can_view가_맞다() throws Exception {
        String bid = confirm(MEMBER, INST);
        for (String emp : new String[]{MEMBER, MEMBER2, LEAD, LEAD2, HEAD}) {
            MvcResult r = getAs("/bidcases/" + bid + "/prep", emp);
            assertEquals(emp, 200, r.getResponse().getStatus());
            assertEquals("CONFIRMED", json(r).path("state_cd").asText());
            assertEquals(emp, 200, getAs("/bidcases/" + bid + "/prep/history", emp).getResponse().getStatus());
            assertTrue(emp, listItem(json(getAs("/preps", emp)), bid).path("can_view").asBoolean());
        }
        assertEquals(404, getAs("/bidcases/" + bid + "/prep", DESIGNER).getResponse().getStatus());   // 영업팀이 아니면 그대로 404
        // 확정됨이 아닌 건(개설 대기 신청자 아님·진행 중 비담당)은 can_view=false
        String other = opened("dobong");
        assertFalse(listItem(json(getAs("/preps", MEMBER)), other).path("can_view").asBoolean());
        assertTrue(listItem(json(getAs("/preps", MEMBER2)), other).path("can_view").asBoolean());   // 담당자
        assertTrue(listItem(json(getAs("/preps", HEAD)), other).path("can_view").asBoolean());
    }

    @Test
    public void 개설_대기는_신청자가_읽기_전용으로_보고_지명자_이름과_의견이_상세와_결재함에_실린다() throws Exception {
        String bid = confirm(MEMBER, INST);
        MvcResult sub = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER,
                "{\"emp_nos\":" + arr(MEMBER2) + ",\"comment\":\"가상 의견 문구\"}");
        assertEquals(sub.getResponse().getContentAsString(), 201, sub.getResponse().getStatus());
        long req = json(sub).path("req_id").asLong();

        MvcResult mine = getAs("/bidcases/" + bid + "/prep", MEMBER);   // 신청자
        assertEquals(200, mine.getResponse().getStatus());
        JsonNode v = json(mine);
        assertEquals("OPEN_PENDING", v.path("state_cd").asText());
        assertTrue(v.path("viewer").path("can_withdraw_open").asBoolean());
        assertFalse(v.path("viewer").path("can_request_open").asBoolean());   // 이미 신청 중
        assertFalse(v.path("viewer").path("can_upload").asBoolean());
        JsonNode open = v.path("open_request");
        assertEquals(req, open.path("req_id").asLong());
        assertEquals("PENDING", open.path("status").asText());
        assertEquals(MEMBER, open.path("requester").path("emp_no").asText());
        assertEquals("가상 의견 문구", open.path("comment").asText());
        assertEquals(1, open.path("nominees").size());
        assertEquals(MEMBER2, open.path("nominees").get(0).path("emp_no").asText());
        assertEquals("윤서준", open.path("nominees").get(0).path("name").asText());
        assertTrue(open.path("nominees").get(0).has("position"));
        assertTrue(v.path("plan_request").isNull());
        assertTrue(listItem(json(getAs("/preps", MEMBER)), bid).path("can_view").asBoolean());
        assertEquals(200, getAs("/bidcases/" + bid + "/prep/history", MEMBER).getResponse().getStatus());

        // 신청자가 아닌 사람: 지명자·다른 영업팀원은 그대로 404, 영업팀장(승인 판단용)·영업부장은 200 이지만 회수 버튼은 없다
        assertEquals(404, getAs("/bidcases/" + bid + "/prep", MEMBER2).getResponse().getStatus());
        assertFalse(listItem(json(getAs("/preps", MEMBER2)), bid).path("can_view").asBoolean());
        MvcResult lead = getAs("/bidcases/" + bid + "/prep", LEAD);   // 사용자 결정 2026-11-11
        assertEquals(200, lead.getResponse().getStatus());
        assertEquals("OPEN_PENDING", json(lead).path("state_cd").asText());
        assertFalse(json(lead).path("viewer").path("can_withdraw_open").asBoolean());
        assertFalse(json(lead).path("viewer").path("can_upload").asBoolean());
        assertFalse(json(lead).path("viewer").path("is_assignee").asBoolean());
        assertEquals(200, getAs("/bidcases/" + bid + "/prep/history", LEAD).getResponse().getStatus());
        assertTrue(listItem(json(getAs("/preps", LEAD)), bid).path("can_view").asBoolean());
        assertEquals(403, postJson("/bidcases/" + bid + "/prep/tasks/T1/check", LEAD, "").getResponse().getStatus());
        MvcResult head = getAs("/bidcases/" + bid + "/prep", HEAD);
        assertEquals(200, head.getResponse().getStatus());
        assertFalse(json(head).path("viewer").path("can_withdraw_open").asBoolean());

        // 결재함 카드: 결재자(영업팀장)가 받은 요청에 지명자 이름·직위
        MvcResult inbox = mockMvc.perform(as(get("/approval-requests").param("box", "inbox"), LEAD)).andReturn();
        JsonNode card = null;
        for (JsonNode n : json(inbox).path("items")) {
            if (n.path("req_id").asLong() == req) {
                card = n;
            }
        }
        assertNotNull(card);
        assertEquals("BID_OPEN", card.path("req_type").asText());
        assertEquals("윤서준", card.path("nominees").get(0).path("name").asText());
        assertTrue(card.path("nominees").get(0).has("position"));
        assertEquals("가상 의견 문구", card.path("payload").path("comment").asText());

        // 회수하면 확정됨으로 돌아가 영업팀 전원이 다시 본다
        assertEquals(200, postJson("/approval-requests/" + req + "/cancel", MEMBER, "").getResponse().getStatus());
        assertEquals("CONFIRMED", state(bid));
        assertEquals(200, getAs("/bidcases/" + bid + "/prep", MEMBER2).getResponse().getStatus());
    }

    private static String body(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** 반려·회수로 끝난 지난 개설 신청 — 신청자·영업팀장·영업부장은 지명자·의견·사유를 보고, 그 밖은 past_open_requests 요약만(사용자 결정 2026-11-11). */
    @Test
    public void 반려된_지난_개설_신청의_지명자_의견_사유는_신청자와_팀장_부장만_보고_나머지는_요약만() throws Exception {
        String bid = confirm(MEMBER, INST);
        jdbc.update("UPDATE USERS SET ROLE = '영업팀' WHERE EMP_NO = ?", DESIGNER);   // 제3 영업팀원(지명자도 신청자도 아님)
        flushCache();
        MvcResult sub = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER,
                "{\"emp_nos\":" + arr(MEMBER2) + ",\"comment\":\"가상 의견 문구\"}");
        assertEquals(body(sub), 201, sub.getResponse().getStatus());
        long req = json(sub).path("req_id").asLong();
        assertEquals(200, decide(LEAD, req, "REJECT", "지명 재검토").getResponse().getStatus());
        assertEquals("CONFIRMED", state(bid));

        for (String emp : new String[]{MEMBER, LEAD, LEAD2, HEAD}) {   // 신청자·팀장·부장
            JsonNode v = json(getAs("/bidcases/" + bid + "/prep", emp));
            assertEquals(emp, req, v.path("open_request").path("req_id").asLong());
            assertEquals(emp, "REJECTED", v.path("open_request").path("status").asText());
            assertEquals(emp, MEMBER2, v.path("open_request").path("nominees").get(0).path("emp_no").asText());
            assertEquals(emp, "가상 의견 문구", v.path("open_request").path("comment").asText());
            assertEquals(emp, 1, v.path("past_open_requests").path("count").asInt());
            assertEquals(emp, "REJECTED", v.path("past_open_requests").path("last_status").asText());
            boolean found = false;
            for (JsonNode h : json(getAs("/bidcases/" + bid + "/prep/history", emp))) {
                if ("OPEN_REJECT".equals(h.path("event_cd").asText())) {
                    assertEquals(emp, "지명 재검토", h.path("reason").asText());
                    found = true;
                }
            }
            assertTrue(emp, found);
        }
        for (String emp : new String[]{MEMBER2, DESIGNER}) {   // 지명자 본인·제3 팀원
            MvcResult d = getAs("/bidcases/" + bid + "/prep", emp);
            assertEquals(200, d.getResponse().getStatus());
            JsonNode v = json(d);
            assertTrue(emp, v.path("open_request").isNull());
            assertEquals(emp, 1, v.path("past_open_requests").path("count").asInt());
            assertEquals(emp, "REJECTED", v.path("past_open_requests").path("last_status").asText());
            assertFalse(emp, body(d).contains("가상 의견 문구"));
            assertFalse(emp, body(d).contains("윤서준"));
            MvcResult h = getAs("/bidcases/" + bid + "/prep/history", emp);
            assertEquals(200, h.getResponse().getStatus());
            assertFalse(emp, body(h).contains("지명 재검토"));
            boolean found = false;
            for (JsonNode x : json(h)) {
                if ("OPEN_REJECT".equals(x.path("event_cd").asText())) {
                    assertTrue(emp, x.path("reason").isNull());
                    found = true;
                }
            }
            assertTrue(emp, found);
        }
        // 감사 원본은 그대로
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='OPEN_REJECT' AND REASON='지명 재검토'", bid));
    }

    @Test
    public void 회수된_지난_개설_신청도_같은_범위로_가리고_여러_번이면_센다() throws Exception {
        String bid = confirm(MEMBER, INST);
        long r1 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, postJson("/approval-requests/" + r1 + "/cancel", MEMBER, "").getResponse().getStatus());
        MvcResult mine = getAs("/bidcases/" + bid + "/prep", MEMBER);
        assertEquals("CANCELLED", json(mine).path("open_request").path("status").asText());
        assertEquals(MEMBER2, json(mine).path("open_request").path("nominees").get(0).path("emp_no").asText());
        assertEquals("WITHDRAWN", json(mine).path("past_open_requests").path("last_status").asText());

        MvcResult other = getAs("/bidcases/" + bid + "/prep", MEMBER2);
        assertTrue(json(other).path("open_request").isNull());
        assertEquals(1, json(other).path("past_open_requests").path("count").asInt());
        assertEquals("WITHDRAWN", json(other).path("past_open_requests").path("last_status").asText());

        long r2 = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, decide(LEAD, r2, "REJECT", "지명 재검토").getResponse().getStatus());
        JsonNode again = json(getAs("/bidcases/" + bid + "/prep", MEMBER2));
        assertEquals(2, again.path("past_open_requests").path("count").asInt());
        assertEquals("REJECTED", again.path("past_open_requests").path("last_status").asText());
        assertFalse(body(getAs("/bidcases/" + bid + "/prep/history", MEMBER2)).contains("지명 재검토"));
        assertEquals(200, getAs("/bidcases/" + bid + "/prep/history", LEAD).getResponse().getStatus());
    }

    @Test
    public void 상태명_사전준비_중_과제별_완료_조건_업무_언어_꺼진_이유_목록_입찰예상일() throws Exception {
        String bid = opened(INST);
        JsonNode v = json(getAs("/bidcases/" + bid + "/prep", MEMBER2));
        assertEquals("사전준비 중", v.path("state_name").asText());
        assertEquals("다 마쳤으면 [완료로 표시]를 누르세요.", task(v, "T1").path("done_rule").asText());
        assertEquals("다 마쳤으면 [완료로 표시]를 누르세요.", task(v, "T2").path("done_rule").asText());
        assertEquals("수익성 분석표를 올리고 확정본으로 지정하면 완료됩니다.", task(v, "T3").path("done_rule").asText());
        assertEquals("RFP 붙임서류를 1개 이상 올리면 완료됩니다.", task(v, "T4").path("done_rule").asText());
        assertEquals("이사회 자료가 확정되면 완료됩니다(부결이어도 완료).", task(v, "T5").path("done_rule").asText());
        assertEquals("대본을 마치면 [완료로 표시]를 누르세요.", task(v, "T6").path("done_rule").asText());
        for (JsonNode t : v.path("tasks")) {
            assertFalse(t.path("disabled_reason").asText(), t.path("disabled_reason").asText().contains("전제"));
        }
        JsonNode item = listItem(json(getAs("/preps", MEMBER2)), bid);
        assertEquals("사전준비 중", item.path("state_name").asText());
        assertTrue(item.has("bid_expected_date"));   // 값이 없으면 null
        jdbc.update("UPDATE INSTITUTIONS SET CONTRACT_END = ? WHERE INSTITUTION_ID = ?", "2027-03-31", INST);
        flushCache();
        assertEquals("2027-03-31", listItem(json(getAs("/preps", MEMBER2)), bid).path("bid_expected_date").asText());
    }

    @Test
    public void 과제_코드가_형식_밖이면_404이고_감사_칸에는_남기지_않으며_역할_검사가_건_조회보다_먼저다() throws Exception {   // security F4·F5, qa §6-13
        String bid = opened(INST);
        String longCd = "AAAAAAAAAAAAAAAAAAAAAAAAA";   // 25자
        assertEquals(404, postJson("/bidcases/" + bid + "/prep/tasks/" + longCd + "/check", MEMBER2, "").getResponse().getStatus());
        assertEquals(404, postJson("/bidcases/" + bid + "/prep/tasks/t1/uncheck", MEMBER2, "").getResponse().getStatus());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND OUTCOME='HIDDEN' AND TASK_CD IS NULL", bid));

        // 없는 건과 있는 건이 같은 403 — 역할·담당 검사가 먼저
        String none = "/bidcases/no-such-case/prep/";
        assertEquals(403, postJson("/bidcases/no-such-case/prep/open-requests", DESIGNER, "{\"emp_nos\":" + arr(MEMBER2) + "}").getResponse().getStatus());
        assertEquals(403, postJson(none + "tasks/T1/check", MEMBER, "").getResponse().getStatus());
        assertEquals(403, postJson(none + "tasks/T1/check", HEAD, "").getResponse().getStatus());
        assertEquals(403, postJson(none + "plan-approval-requests", MEMBER, "").getResponse().getStatus());
        assertEquals(403, postJson(none + "start-writing", MEMBER, "").getResponse().getStatus());
        assertEquals(403, postJson("/bidcases/" + bid + "/prep/open-requests", DESIGNER, "{\"emp_nos\":" + arr(MEMBER2) + "}").getResponse().getStatus());
        assertEquals(403, postJson(none + "start-writing", MEMBER2, "").getResponse().getStatus());   // 없는 건에는 담당자가 없다 — 담당이 아니면 403
    }

    // ── NEXT 70: 이력 사유 가림 확장·결재 앞단 확인(2026-11-15, backend-dev 설계) ───────────────

    private JsonNode eventRow(String bid, String emp, String event) throws Exception {
        MvcResult h = getAs("/bidcases/" + bid + "/prep/history", emp);
        assertEquals(emp, 200, h.getResponse().getStatus());
        for (JsonNode x : json(h)) {
            if (event.equals(x.path("event_cd").asText())) {
                return x;
            }
        }
        return null;
    }

    @Test
    public void 확정_취소_사유는_취소한_사람_확정자_팀장_부장만_보고_되살린_건의_다른_팀원은_못_본다() throws Exception {
        String bid = confirm(MEMBER, INST);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/unconfirm", LEAD, "{\"reason\":\"가상 보류 사유\"}").getResponse().getStatus());
        jdbc.update("UPDATE USERS SET ROLE = '영업팀' WHERE EMP_NO = ?", DESIGNER);
        flushCache();
        assertEquals(bid, confirm(MEMBER2, INST));   // 개설 전 취소 건은 같은 건으로 되살아나 영업팀 전원이 이력을 본다
        for (String emp : new String[]{MEMBER, LEAD, LEAD2, HEAD}) {   // 확정자·취소자(팀장)·팀장·부장
            assertEquals(emp, "가상 보류 사유", eventRow(bid, emp, "UNCONFIRM").path("reason").asText());
        }
        for (String emp : new String[]{MEMBER2, DESIGNER}) {   // 되살린 사람·제3 팀원
            JsonNode x = eventRow(bid, emp, "UNCONFIRM");
            assertNotNull(emp, x);
            assertTrue(emp, x.path("reason").isNull());
            assertFalse(emp, body(getAs("/bidcases/" + bid + "/prep/history", emp)).contains("가상 보류 사유"));
        }
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='UNCONFIRM' AND REASON='가상 보류 사유'", bid));
    }

    @Test
    public void 양식_확정_취소_사유는_취소한_사람_양식_확정자_팀장_부장만_보고_다른_팀원은_못_본다() throws Exception {   // NEXT 100 S2 · 049 의 FORM_UNCONFIRM 공개 범위(행은 직접 넣는다)
        String bid = confirm(MEMBER, INST);   // 확정됨 — 영업팀 전원이 이력을 본다
        String at = "2026-11-19T10:00:00+09:00";
        jdbc.update("INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, TASK_CD, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT) VALUES (?, 'FORM_CONFIRM', 'IN_PROGRESS', 'IN_PROGRESS', 'T1', ?, 0, ?)", bid, MEMBER, at);
        jdbc.update("INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, TASK_CD, REASON, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT) VALUES (?, 'FORM_UNCONFIRM', 'IN_PROGRESS', 'IN_PROGRESS', 'T1', '가상 양식 취소 사유', ?, 0, ?)", bid, LEAD, at);
        flushCache();
        for (String emp : new String[]{MEMBER, LEAD, LEAD2, HEAD}) {   // 양식 확정자·취소자(팀장)·팀장·부장
            assertEquals(emp, "가상 양식 취소 사유", eventRow(bid, emp, "FORM_UNCONFIRM").path("reason").asText());
        }
        JsonNode other = eventRow(bid, MEMBER2, "FORM_UNCONFIRM");   // 무관한 영업팀원
        assertNotNull(other);
        assertTrue(other.path("reason").isNull());
        assertFalse(body(getAs("/bidcases/" + bid + "/prep/history", MEMBER2)).contains("가상 양식 취소 사유"));
    }

    /** T3(사용자 11-27): 팀장은 자기 팀 건만 상세·이력·첨부·양식을 본다. 건의 팀 = 담당자의 팀(확정자가 아니다). 확정됨은 영업팀 전원 열람 유지. */
    @Test
    public void 팀장은_자기_팀_건만_상세_첨부_양식을_보고_건의_팀은_담당자의_팀이다() throws Exception {
        String bid = opened(INST);   // 담당 MEMBER2 — 팀 LEAD
        String[] tails = {"/prep", "/prep/history", "/prep/attachments", "/prep/forms/INST_SUMMARY"};
        for (String t : tails) {
            assertEquals(t, 200, getAs("/bidcases/" + bid + t, LEAD).getResponse().getStatus());
            assertEquals(t, 404, getAs("/bidcases/" + bid + t, LEAD2).getResponse().getStatus());   // 다른 팀 팀장은 열람 자체가 없다
        }
        assertTrue(listItem(json(getAs("/preps", LEAD)), bid).path("can_view").asBoolean());
        assertFalse(listItem(json(getAs("/preps", LEAD2)), bid).path("can_view").asBoolean());

        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO=? WHERE EMP_NO=?", LEAD2, MEMBER2);   // 담당자가 다른 팀으로 이동(수동 지정 유지)
        flushCache();
        for (String t : tails) {
            assertEquals(t, 200, getAs("/bidcases/" + bid + t, LEAD2).getResponse().getStatus());
            assertEquals(t, 404, getAs("/bidcases/" + bid + t, LEAD).getResponse().getStatus());   // 확정자 MEMBER 는 LEAD 팀이지만 건은 담당자의 팀
        }
        assertEquals(200, getAs("/bidcases/" + bid + "/prep", HEAD).getResponse().getStatus());

        String c = confirm(MEMBER, "dobong");   // 확정됨 — 영업팀 전원 열람 유지
        assertEquals(200, getAs("/bidcases/" + c + "/prep", LEAD2).getResponse().getStatus());
        assertEquals(200, getAs("/bidcases/" + c + "/prep", LEAD).getResponse().getStatus());
    }

    /** N5(사용자 11-27): 팀장 자격 행위(확정 취소·중단·양식 확정 취소)는 자기 팀 건만 — 다른 팀 팀장은 확정 취소 403·중단 404·양식 확정 취소 403, 단추 값도 false. */
    @Test
    public void 다른_팀_팀장은_확정_취소_중단_양식_확정_취소를_못_한다() throws Exception {
        String bid = confirm(MEMBER, INST);
        MvcResult un = postJson("/bidcases/" + bid + "/prep/unconfirm", LEAD2, "{\"reason\":\"다른 팀 취소\"}");
        assertEquals(body(un), 403, un.getResponse().getStatus());
        assertEquals("CONFIRMED", state(bid));
        assertFalse(json(getAs("/bidcases/" + bid + "/prep", LEAD2)).path("viewer").path("can_unconfirm").asBoolean());
        assertTrue(json(getAs("/bidcases/" + bid + "/prep", LEAD)).path("viewer").path("can_unconfirm").asBoolean());

        String b2 = opened("dobong");
        assertEquals(404, postJson("/bidcases/" + b2 + "/prep/cancel", LEAD2, "{\"reason\":\"다른 팀 중단\"}").getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(b2));
        assertEquals(403, postJson("/bidcases/" + b2 + "/prep/forms/INST_SUMMARY/unconfirm", LEAD2, "{\"reason\":\"다른 팀 취소\"}").getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='FORM_UNCONFIRM'", b2));
    }

    @Test
    public void 중단_사유는_영업팀장_영업부장과_옛_담당자가_본다() throws Exception {
        String bid = opened(INST);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"가상 중단 사유\"}").getResponse().getStatus());
        // 옛 담당자(MEMBER2)도 본다 — 사용자 답 2026-11-15 ⓐ 보여 주기(Q-2026-11-15-05)
        for (String emp : new String[]{LEAD, HEAD, MEMBER2}) {
            assertEquals(emp, "가상 중단 사유", eventRow(bid, emp, "CANCEL").path("reason").asText());
        }
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/history", LEAD2).getResponse().getStatus());   // 다른 팀 팀장은 열람 자체가 없다(사용자 11-27)
        // 184(제안 준비이력.md 16행) — 끝난 건은 같은 팀 영업이 읽기 전용으로 본다(사유 포함). 시드 011: 영업팀 전원 → 이 팀. 다른 팀(위)·영업 밖은 그대로 404
        assertEquals("가상 중단 사유", eventRow(bid, MEMBER, "CANCEL").path("reason").asText());
    }

    @Test
    public void 사전준비_승인_반려_의견은_신청자_팀장_부장만_보고_공동_담당자는_못_본다() throws Exception {
        jdbc.update("UPDATE USERS SET ROLE = '영업팀' WHERE EMP_NO = ?", DESIGNER);
        flushCache();
        String bid = confirm(MEMBER, INST);
        long open = openReq(bid, MEMBER, MEMBER2, DESIGNER);
        assertEquals(200, decide(LEAD, open, "APPROVE", null).getResponse().getStatus());
        makeReady(bid);
        long plan = planReq(bid, MEMBER2);
        assertEquals(200, decide(HEAD, plan, "REJECT", "가상 보완 의견").getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
        for (String emp : new String[]{MEMBER2, LEAD, HEAD}) {   // 신청자·팀장·부장
            assertEquals(emp, "가상 보완 의견", eventRow(bid, emp, "PLAN_REJECT").path("reason").asText());
        }
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/history", LEAD2).getResponse().getStatus());   // 다른 팀 팀장은 열람 자체가 없다(사용자 11-27)
        JsonNode co = eventRow(bid, DESIGNER, "PLAN_REJECT");   // 공동 담당자(신청자 아님) — 열린 질문 1 답에 따라 바뀜
        assertNotNull(co);
        assertTrue(co.path("reason").isNull());
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/history", MEMBER).getResponse().getStatus());
    }

    @Test
    public void 결재_앞단_비활성_403과_서비스_403은_접근이력_DENIED와_BID_PREP_ACT에_남고_401은_ACT에_없다() throws Exception {
        String bid = confirm(MEMBER, INST);
        long r1 = openReq(bid, MEMBER, MEMBER2);
        String decidePath = "/approval-requests/" + r1 + "/decide";
        String cancelPath = "/approval-requests/" + r1 + "/cancel";
        jdbc.update("UPDATE USERS SET STATUS='LOCKED' WHERE EMP_NO=?", LEAD);
        flushCache();
        MvcResult r = postUi(decidePath, LEAD, decision("APPROVE", null), "approvals_inbox", "approve");
        assertEquals(403, r.getResponse().getStatus());
        assertTrue(body(r).contains("사용할 수 없는 계정입니다."));
        assertEquals("OPEN_PENDING", state(bid));
        assertEquals(1, act(bid, "OPEN_APPROVE", "DENIED", LEAD, "approvals_inbox", "approve", 1, "OPEN_PENDING"));
        assertEquals(1, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=? AND STATUS_CODE=403", LEAD, decidePath));
        // 서비스가 낸 403(남의 신청 회수)도 접근 이력 DENIED — 전에는 일반 API 줄이었다
        assertEquals(403, postUi(cancelPath, ADMIN, "", "approvals_mine", "cancel_request").getResponse().getStatus());
        assertEquals(1, act(bid, "OPEN_WITHDRAW", "DENIED", ADMIN, "approvals_mine", "cancel_request", 1, "OPEN_PENDING"));
        assertEquals(1, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=? AND STATUS_CODE=403", ADMIN, cancelPath));
        // 사번 없는 401 — 접근 이력에만
        assertEquals(401, postUi(decidePath, null, decision("APPROVE", null), "approvals_inbox", "approve").getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTOR_EMP_NO IS NULL", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO IS NULL AND REQ_PATH=? AND STATUS_CODE=401", decidePath));
    }

    // ── NEXT 70 하: PrepController 감사를 ApprovalLine audited 틀에 맞춤(2026-11-15) ───────────────

    private int confirmActs(String emp, String outcome) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID='NONE' AND ACTION_CD='CONFIRM' AND OUTCOME=?"
                + " AND ACTOR_EMP_NO=? AND STATE_CD='NONE'", outcome, emp);
    }

    @Test
    public void 제안_확정_실패는_BID_PREP_ACT에_DENIED_HIDDEN_INVALID_BLOCKED로_남고_401은_ACT에_없다() throws Exception {
        String body = "{\"institution_id\":\"" + INST + "\"}";
        int anon = count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='CONFIRM' AND ACTOR_EMP_NO IS NULL");
        int d0 = confirmActs(DESIGNER, "DENIED"), h0 = confirmActs(HEAD, "DENIED");
        int hu0 = act(NO_CASE_ID, "CONFIRM", "DENIED", HEAD, "bid_board", "confirm", 1, NO_CASE_ID);
        int m0 = confirmActs(MEMBER, "HIDDEN"), i0 = confirmActs(MEMBER, "INVALID"), l0 = confirmActs(LEAD, "BLOCKED");
        assertEquals(401, postUi("/preps", null, body, "bid_board", "confirm").getResponse().getStatus());
        assertEquals(anon, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='CONFIRM' AND ACTOR_EMP_NO IS NULL"));
        assertEquals(403, postUi("/preps", DESIGNER, body, "bid_board", "confirm").getResponse().getStatus());
        assertEquals(403, postUi("/preps", HEAD, body, "bid_board", "confirm").getResponse().getStatus());
        assertEquals(d0 + 1, confirmActs(DESIGNER, "DENIED"));
        assertEquals(h0 + 1, confirmActs(HEAD, "DENIED"));
        assertEquals(hu0 + 1, act(NO_CASE_ID, "CONFIRM", "DENIED", HEAD, "bid_board", "confirm", 1, NO_CASE_ID));   // 화면·버튼까지
        assertEquals(404, postJson("/preps", MEMBER, "{\"institution_id\":\"no-such-inst\"}").getResponse().getStatus());
        assertEquals(404, confirmWith(MEMBER, INST, "bad id!").getResponse().getStatus());   // 형식 밖 bid → NONE
        assertEquals(m0 + 2, confirmActs(MEMBER, "HIDDEN"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID='bad id!'"));
        assertEquals(400, postJson("/preps", MEMBER, "{\"institution_id\":\"\"}").getResponse().getStatus());
        assertEquals(i0 + 1, confirmActs(MEMBER, "INVALID"));
        String bid = confirm(MEMBER, INST);
        assertEquals(409, postJson("/preps", LEAD, body).getResponse().getStatus());           // 건 미지정 → NONE
        assertEquals(l0 + 1, confirmActs(LEAD, "BLOCKED"));
        assertEquals(409, postUi("/preps", LEAD, "{\"institution_id\":\"" + INST + "\",\"bid_case_id\":\"" + bid + "\"}",
                "bid_board", "confirm").getResponse().getStatus());                                // 건 지정 → 그 건·직전 상태
        assertEquals(1, act(bid, "CONFIRM", "BLOCKED", LEAD, "bid_board", "confirm", 1, "CONFIRMED"));
    }

    // ── NEXT 114: 제안 확정은 결재가 끝난 올해 목표 기관만(사용자 11-25 0시) ─────────────────────────

    private void goalRow(String inst, int no, int rev, String action, String kind, Integer year, String watchEmp) {
        jdbc.update("INSERT INTO INST_BID_TARGET (INSTITUTION_ID, TARGET_NO, REV_NO, ACTION_CD, KIND_CD, TARGET_YEAR, TAG_CD, EDITOR_EMP_NO, EDITOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, WATCH_EMP_NO) VALUES (?,?,?,?,?,?,'NEW','3918264','1대리',0,'bid_board','seed',1,"
                + "'2026-11-25T00:00:00+09:00',?)", inst, no, rev, action, kind, year, watchEmp);
    }

    private void assertNotGoal(MvcResult r) throws Exception {
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("NOT_GOAL_TARGET", json(r).path("detail").path("code").asText());
        assertFalse(body(r).contains("jongno"));   // 문구에 기관 id 없음
    }

    @Test
    public void 올해_목표_기관이_아니면_제안_확정은_409_NOT_GOAL_TARGET이고_건이_생기지_않으며_자동_이월_목표는_확정된다() throws Exception {
        final String inst = "jongno";   // @Before 바탕에 없는 기관
        final int y = TestGoals.thisYear();
        final String body = "{\"institution_id\":\"" + inst + "\"}";
        int cases = count("SELECT COUNT(*) FROM BID_CASES WHERE INSTITUTION_ID=?", inst);
        int blocked0 = act(NO_CASE_ID, "CONFIRM", "BLOCKED", MEMBER, "bid_board", "confirm", 1, NO_CASE_ID);
        int log0 = count("SELECT COUNT(*) FROM ACCESS_LOG WHERE REQ_PATH='/preps' AND EMP_NO=? AND DETAIL='prep confirm 409 NOT_GOAL_TARGET'", MEMBER);
        assertNotGoal(postUi("/preps", MEMBER, body, "bid_board", "confirm"));                       // 기록 없음
        goalRow(inst, 1, 1, "SAVE", "WATCH", null, MEMBER);
        assertNotGoal(postUi("/preps", MEMBER, body, "bid_board", "confirm"));                       // 본인 관심(♥)만
        goalRow(inst, 2, 1, "SAVE", "GOAL", y - 1, null);
        goalRow(inst, 3, 1, "SAVE", "GOAL", y + 1, null);
        goalRow(inst, 4, 1, "SAVE", "GOAL", y, null);
        goalRow(inst, 4, 2, "CANCEL", "GOAL", y, null);
        assertNotGoal(postUi("/preps", MEMBER, body, "bid_board", "confirm"));                       // 지난해·내년·뺀 올해 목표
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID=?", inst));
        assertEquals(cases, count("SELECT COUNT(*) FROM BID_CASES WHERE INSTITUTION_ID=?", inst));
        assertEquals(blocked0 + 3, act(NO_CASE_ID, "CONFIRM", "BLOCKED", MEMBER, "bid_board", "confirm", 1, NO_CASE_ID));
        assertEquals(log0 + 3, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE REQ_PATH='/preps' AND EMP_NO=? AND DETAIL='prep confirm 409 NOT_GOAL_TARGET'", MEMBER));
        goalRow(inst, 5, 1, "CARRY", "GOAL", y, null);                                               // 자동 이월 올해 목표
        assertEquals(201, postUi("/preps", MEMBER, body, "bid_board", "confirm").getResponse().getStatus());
    }

    @Test
    public void 제안_확정의_화면_값은_입찰_현황판만_유효하고_지도_팝업_공고_현황은_UNKNOWN으로_남는다() throws Exception {
        String bid = confirm(MEMBER, INST);
        String body = "{\"institution_id\":\"" + INST + "\",\"bid_case_id\":\"" + bid + "\"}";
        assertEquals(409, postUi("/preps", LEAD, body, "map_popover", "confirm").getResponse().getStatus());
        assertEquals(409, postUi("/preps", LEAD, body, "bid_notice", "confirm").getResponse().getStatus());
        assertEquals(2, act(bid, "CONFIRM", "BLOCKED", LEAD, "UNKNOWN", "confirm", 0, "CONFIRMED"));
        assertEquals(409, postUi("/preps", LEAD, body, "bid_board", "confirm").getResponse().getStatus());
        assertEquals(1, act(bid, "CONFIRM", "BLOCKED", LEAD, "bid_board", "confirm", 1, "CONFIRMED"));
    }

    @Test
    public void 입찰_현황판_제안_확정의_403_실패_감사는_화면_버튼이_bid_board_confirm으로_남는다() throws Exception {
        String body = "{\"institution_id\":\"" + INST + "\"}";
        int d0 = act(NO_CASE_ID, "CONFIRM", "DENIED", DESIGNER, "bid_board", "confirm", 1, "NONE");
        int u0 = count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='CONFIRM' AND OUTCOME='DENIED' AND ACTOR_EMP_NO=? AND SCREEN_ID='UNKNOWN'", DESIGNER);
        assertEquals(403, postUi("/preps", DESIGNER, body, "bid_board", "confirm").getResponse().getStatus());
        assertEquals(d0 + 1, act(NO_CASE_ID, "CONFIRM", "DENIED", DESIGNER, "bid_board", "confirm", 1, "NONE"));
        assertEquals(u0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='CONFIRM' AND OUTCOME='DENIED' AND ACTOR_EMP_NO=? AND SCREEN_ID='UNKNOWN'", DESIGNER));
    }

    private static final String NO_CASE_ID = "NONE";

    @Test
    public void 비활성_사용자의_건_행위_403은_BID_PREP_ACT에_DENIED로_남고_401은_ACT에_없다() throws Exception {
        String bid = opened(INST);
        String path = "/bidcases/" + bid + "/prep/tasks/T1/check";
        jdbc.update("UPDATE USERS SET STATUS='LOCKED' WHERE EMP_NO=?", MEMBER2);
        flushCache();
        MvcResult r = postUi(path, MEMBER2, "", "prep_detail", "check");
        assertEquals(403, r.getResponse().getStatus());
        assertTrue(body(r).contains("사용할 수 없는 계정입니다."));                               // 응답 본문 그대로
        assertEquals(1, act(bid, "CHECK", "DENIED", MEMBER2, "prep_detail", "check", 1, "IN_PROGRESS"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='CHECK' AND OUTCOME='DENIED' AND TASK_CD='T1'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=? AND STATUS_CODE=403", MEMBER2, path));
        int locked0 = confirmActs(MEMBER2, "DENIED");
        assertEquals(403, postJson("/preps", MEMBER2, "{\"institution_id\":\"dobong\"}").getResponse().getStatus());
        assertEquals(locked0 + 1, confirmActs(MEMBER2, "DENIED"));                                // 확정 앞단 403 도 NONE 으로
        assertEquals(401, postUi(path, null, "", "prep_detail", "check").getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTOR_EMP_NO IS NULL", bid));
        assertEquals("IN_PROGRESS", state(bid));
    }

    // ── 승인할 팀장 = 같은 팀 팀장만(사용자 11-23, Q-2026-11-20-01) ──

    @Test
    public void 승인할_팀장이_다른_팀_팀장이면_400_APPROVER_INVALID_이고_요청이_생기지_않는다() throws Exception {
        String bid = confirm(MEMBER, INST);
        String path = "/bidcases/" + bid + "/prep/open-requests";
        int before = count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='BID_OPEN'");
        MvcResult bad = postJson(path, MEMBER, "{\"emp_nos\":" + arr(MEMBER2) + ",\"approver_emp_no\":\"" + LEAD2 + "\"}");
        assertEquals(400, bad.getResponse().getStatus());
        assertEquals("APPROVER_INVALID", json(bad).path("detail").path("code").asText());
        assertEquals(before, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='BID_OPEN'"));
        assertEquals("CONFIRMED", state(bid));
        MvcResult ok = postJson(path, MEMBER, "{\"emp_nos\":" + arr(MEMBER2) + ",\"approver_emp_no\":\"" + LEAD + "\"}");
        assertEquals(ok.getResponse().getContentAsString(), 201, ok.getResponse().getStatus());
        assertEquals(LEAD, json(ok).path("steps").get(0).path("approver_emp_no").asText());
        assertFalse(inInbox(LEAD2, json(ok).path("req_id").asLong()));
    }

    @Test
    public void 결재선의_팀장이_비활성이거나_결재선에_팀장이_없으면_다른_팀_팀장으로_넘기지_않고_409_TEAM_NOT_RESOLVED() throws Exception {
        String bid = confirm(MEMBER, INST);
        String path = "/bidcases/" + bid + "/prep/open-requests";
        int before = count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='BID_OPEN'");
        jdbc.update("UPDATE USERS SET STATUS='LOCKED' WHERE EMP_NO=?", LEAD);   // 남은 활성 영업팀장 = LEAD2 하나
        flushCache();
        MvcResult r = postJson(path, MEMBER, "{\"emp_nos\":" + arr(MEMBER2) + "}");
        // 11-27: 지명자 팀 검사(확정자의 팀을 못 정하면 409)가 결재자 계산보다 먼저다 — 예전 400 APPROVER_NOT_RESOLVED 가 이 코드로 앞당겨졌다
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("TEAM_NOT_RESOLVED", json(r).path("detail").path("code").asText());
        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO=NULL WHERE EMP_NO=?", MEMBER);
        flushCache();
        MvcResult none = postJson(path, MEMBER, "{\"emp_nos\":" + arr(MEMBER2) + "}");   // 결재선이 비어도 유일한 활성 팀장(LEAD2)으로 넘기지 않는다(security 11-23)
        assertEquals(409, none.getResponse().getStatus());
        assertEquals("TEAM_NOT_RESOLVED", json(none).path("detail").path("code").asText());
        assertEquals(before, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='BID_OPEN'"));
        assertEquals("CONFIRMED", state(bid));
    }

    @Test
    public void 결재자가_자동_지정이면_같은_팀을_보장할_수_없어_409_TEAM_NOT_RESOLVED() throws Exception {
        String bid = confirm(MEMBER, INST);
        jdbc.update("UPDATE USERS SET APPROVER_MANUAL=0 WHERE EMP_NO=?", MEMBER);   // 결재선은 LEAD 그대로, 방식만 자동(사용자 11-23 밤 ⓐ)
        flushCache();
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":" + arr(MEMBER2) + "}");
        assertEquals(409, r.getResponse().getStatus());   // 11-27: 팀 검사가 결재자 계산보다 먼저라 400 APPROVER_NOT_RESOLVED 에서 앞당겨짐
        assertEquals("TEAM_NOT_RESOLVED", json(r).path("detail").path("code").asText());
        assertEquals("CONFIRMED", state(bid));
    }

    @Test
    public void 개설_신청_뒤_확정자가_다른_팀이_되면_승인하면_409_ASSIGNEE_TEAM_CHANGED이고_배정되지_않는다() throws Exception {   // security 하-2
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);   // 같은 팀 지명
        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO=? WHERE EMP_NO=?", LEAD2, MEMBER);   // 신청 뒤 확정자만 다른 팀으로 — 지명자는 옛 팀
        flushCache();
        MvcResult r = decide(LEAD, req, "APPROVE", null);
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("ASSIGNEE_TEAM_CHANGED", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 신청_뒤_팀장이_바뀐_대기_건은_승인하면_409_APPROVER_TEAM_MISMATCH() throws Exception {
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);   // 결재 단계 = LEAD
        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO=? WHERE EMP_NO IN (?, ?)", LEAD2, MEMBER, MEMBER2);   // 신청 뒤 확정자·지명자가 함께 팀 이동(지명자가 확정자 팀 밖이면 먼저 ASSIGNEE_TEAM_CHANGED)
        flushCache();
        assertEquals(403, decide(LEAD2, req, "APPROVE", null).getResponse().getStatus());   // 새 팀장도 결재 단계가 아니다
        MvcResult r = decide(LEAD, req, "APPROVE", null);   // 한 트랜잭션 시험이라 이 뒤로는 단언하지 않는다
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("APPROVER_TEAM_MISMATCH", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=?", bid));
    }

    // ── 개설 신청 대결 = 팀장이 등록한 같은 팀 수석차장만(사용자 11-23 밤) ──

    private static final String SENIOR = "2189346";   // 임도현(영업팀 차장, 결재선 LEAD 수동) — 시험 안에서 수석차장으로 올린다

    private void position(String emp, String title) throws Exception {
        jdbc.update("UPDATE USERS SET POSITION_TITLE=? WHERE EMP_NO=?", title, emp);
        flushCache();
    }

    private MvcResult deputize(String principal, String deputy, int fromDays, int toDays) throws Exception {
        LocalDate today = LocalDate.parse(Times.todayKst());
        return postJson("/approval-deputies", principal, "{\"deputy_emp_no\":\"" + deputy + "\",\"start_date\":\""
                + today.plusDays(fromDays) + "\",\"end_date\":\"" + today.plusDays(toDays) + "\",\"reason\":\"출장\"}");
    }

    @Test
    public void 팀장이_등록한_같은_팀_수석차장은_기간_안에_개설_신청을_대신_승인하고_대결로_남는다() throws Exception {
        position(SENIOR, "수석차장");
        MvcResult dep = deputize(LEAD, SENIOR, 0, 3);
        assertEquals(200, dep.getResponse().getStatus());
        assertTrue(json(dep).path("warning").isNull());
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);
        assertTrue(inInbox(SENIOR, req));
        MvcResult r = decide(SENIOR, req, "APPROVE", null);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode s0 = json(r).path("steps").get(0);
        assertEquals(LEAD, s0.path("approver_emp_no").asText());      // 원 결재자
        assertEquals(SENIOR, s0.path("acted_by").asText());           // 실제 처리자
        assertTrue(s0.path("acted_as_deputy").asBoolean());
        assertEquals("IN_PROGRESS", state(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 대결_기간_밖이면_수석차장도_개설_신청을_승인할_수_없다() throws Exception {
        position(SENIOR, "수석차장");
        assertEquals(200, deputize(LEAD, SENIOR, 1, 3).getResponse().getStatus());   // 내일부터
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);
        assertFalse(inInbox(SENIOR, req));
        assertEquals(403, decide(SENIOR, req, "APPROVE", null).getResponse().getStatus());
        LocalDate today = LocalDate.parse(Times.todayKst());
        jdbc.update("UPDATE APPROVAL_DEPUTY SET START_DATE=?, END_DATE=? WHERE PRINCIPAL_EMP_NO=? AND DEPUTY_EMP_NO=?",
                today.minusDays(5).toString(), today.minusDays(1).toString(), LEAD, SENIOR);   // 이미 끝난 지정(자동 해제)
        flushCache();
        assertEquals(403, decide(SENIOR, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("OPEN_PENDING", state(bid));
    }

    @Test
    public void 차장을_대결자로_두면_지정은_경고만_하고_개설_신청_승인은_403() throws Exception {
        MvcResult dep = deputize(LEAD, SENIOR, 0, 3);   // 시드 그대로 차장
        assertEquals(200, dep.getResponse().getStatus());
        assertTrue(json(dep).path("warning").asText().contains("수석차장"));
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);
        assertFalse(inInbox(SENIOR, req));
        assertEquals(403, decide(SENIOR, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("OPEN_PENDING", state(bid));
    }

    @Test
    public void 신청자가_수석차장이어도_팀장이_등록한_수석차장_대결자가_승인한다() throws Exception {
        position(MEMBER, "수석차장");
        position(SENIOR, "수석차장");
        assertEquals(200, deputize(LEAD, SENIOR, 0, 3).getResponse().getStatus());
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);
        MvcResult r = decide(SENIOR, req, "APPROVE", null);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
    }

    @Test
    public void 다른_팀_팀장의_대결자나_다른_팀_수석차장은_개설_신청을_승인할_수_없다() throws Exception {
        position(SENIOR, "수석차장");
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);   // 결재 단계 = LEAD
        assertEquals(200, deputize(LEAD2, SENIOR, 0, 3).getResponse().getStatus());   // 다른 팀 팀장의 대결자
        assertEquals(403, decide(SENIOR, req, "APPROVE", null).getResponse().getStatus());
        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO=? WHERE EMP_NO=?", LEAD2, SENIOR);   // 수석차장이 다른 팀 소속
        flushCache();
        assertEquals(200, deputize(LEAD, SENIOR, 0, 3).getResponse().getStatus());
        assertFalse(inInbox(SENIOR, req));
        assertEquals(403, decide(SENIOR, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("OPEN_PENDING", state(bid));
    }

    @Test
    public void 같은_직급_영업팀장_대결자는_개설_신청을_승인할_수_없다() throws Exception {
        assertEquals(200, deputize(LEAD, LEAD2, 0, 3).getResponse().getStatus());   // 권한 신청 등 다른 결재는 대결 가능(ApprovalLineApiTest)
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);
        assertFalse(inInbox(LEAD2, req));
        assertEquals(403, decide(LEAD2, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("OPEN_PENDING", state(bid));
    }

    @Test
    public void 지명된_수석차장은_그_개설_신청을_대결_승인할_수_없다() throws Exception {
        position(SENIOR, "수석차장");
        assertEquals(200, deputize(LEAD, SENIOR, 0, 3).getResponse().getStatus());
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, SENIOR);
        assertFalse(inInbox(SENIOR, req));
        assertEquals(403, decide(SENIOR, req, "APPROVE", null).getResponse().getStatus());
        assertEquals("OPEN_PENDING", state(bid));
    }

    @Test
    public void 관리자가_대신_등록한_대결_지정으로는_개설_신청을_승인할_수_없다() throws Exception {
        position(SENIOR, "수석차장");
        LocalDate today = LocalDate.parse(Times.todayKst());
        MvcResult dep = postJson("/approval-deputies", ADMIN, "{\"principal_emp_no\":\"" + LEAD + "\",\"deputy_emp_no\":\"" + SENIOR
                + "\",\"start_date\":\"" + today + "\",\"end_date\":\"" + today.plusDays(3) + "\",\"reason\":\"출장\"}");
        assertEquals(dep.getResponse().getContentAsString(), 200, dep.getResponse().getStatus());   // 지정 자체는 된다(다른 결재 대결용)
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);
        assertFalse(inInbox(SENIOR, req));
        assertEquals(403, decide(SENIOR, req, "APPROVE", null).getResponse().getStatus());   // 팀장 본인이 등록한 지정만(security 11-24)
        assertEquals("OPEN_PENDING", state(bid));
    }
}
