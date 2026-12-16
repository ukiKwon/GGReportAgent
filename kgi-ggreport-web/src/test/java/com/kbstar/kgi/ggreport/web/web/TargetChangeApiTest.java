package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 목표 기관 변경 결재·자동 이월·협약 개시일(NEXT 105, 056). 사람: 영업 3918264 1대리 · 영업팀장 5047192 · 영업부장 2674805(HEAD)·1473958(HEAD2)
 * · 다른 영업팀장 5640327 · 전산 4482971 · 디자이너 7130526. 기관 jongno·jung·jungnang·mapo·nowon.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class TargetChangeApiTest {
    private static final String SALES = "3918264", LEAD = "5047192", LEAD2 = "5640327", HEAD = "2674805", HEAD2 = "1473958",
            IT = "4482971", DESIGNER = "7130526";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private BidTargetSettings settings;

    @Before public void 스위치_켬() {   // 코드 기본값은 둘 다 true — 이 시험은 켠 상태가 바탕(명시)
        settings.setApprovalRequired(true);
        settings.setCarryEnabled(true);
        settings.setApprovalSkip(false);   // NEXT 140
        // 12-16 — 팀 미배정 영업 직원은 목표 지정 불가(GoalTeamScope). 시험 기관은 모두 지자체 → 지자체팀 배정(롤백으로 원복). 부장은 제한 없음
        com.kbstar.kgi.ggreport.web.support.TestTeams.assignLocal(jdbc, SALES, LEAD, LEAD2);
    }
    @After public void 설정_복구() {
        settings.setApprovalSkip(false);   // NEXT 140
        settings.setApprovalRequired(true);
        settings.setCarryEnabled(true);
        settings.setCarryDefaultStart(java.time.MonthDay.of(1, 1));
    }

    private static int y() { return Integer.parseInt(Times.todayKst().substring(0, 4)); }

    private MvcResult send(String emp, String path, String screen, String button, Object content) throws Exception {
        MockHttpServletRequestBuilder b = post(path).contentType(MediaType.APPLICATION_JSON).content(content == null ? "" : JSON.writeValueAsString(content));
        if (emp != null) b = b.header(Actor.HEADER, emp);
        if (screen != null) b = b.header("X-Screen-Id", screen);
        if (button != null) b = b.header("X-Button-Id", button);
        return mockMvc.perform(b).andReturn();
    }
    private MvcResult change(String emp, Object content) throws Exception { return send(emp, "/bid-targets/changes", "bid_board", "submit_target_change", content); }
    private MvcResult decide(String emp, long id, String decision, String comment) throws Exception {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("decision", decision); if (comment != null) m.put("comment", comment);
        return send(emp, "/approval-requests/" + id + "/decide", "approvals_inbox", "APPROVE".equals(decision) ? "approve" : "reject", m);
    }
    private MvcResult cancelReq(String emp, long id) throws Exception { return send(emp, "/approval-requests/" + id + "/cancel", "approvals_inbox", "cancel_request", null); }
    private MvcResult getAs(String emp, String url) throws Exception {
        MockHttpServletRequestBuilder b = get(url); if (emp != null) b = b.header(Actor.HEADER, emp); return mockMvc.perform(b).andReturn();
    }
    private static JsonNode json(MvcResult r) throws Exception { return JSON.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)); }
    private static int status(MvcResult r) { return r.getResponse().getStatus(); }
    private static String raw(MvcResult r) throws Exception { return r.getResponse().getContentAsString(StandardCharsets.UTF_8); }
    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }
    private void userPerm(String emp, String menu, int view, int edit) {
        jdbc.update("DELETE FROM USER_MENU_PERMS WHERE EMP_NO=? AND MENU_KEY=?", emp, menu);
        jdbc.update("INSERT INTO USER_MENU_PERMS (EMP_NO, MENU_KEY, CAN_VIEW, CAN_WRITE, CAN_EDIT, CAN_APPROVE, UPDATED_AT)"
                + " VALUES (?,?,?,0,?,0,'2026-11-17T00:00:00+00:00')", emp, menu, view, edit);
    }

    private static Map<String, Object> item(String inst, String op, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("institution_id", inst); m.put("op_cd", op);
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
    private static Map<String, Object> req(String reason, Map<String, Object>... items) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        if (reason != null) m.put("reason", reason);
        List<Object> l = new ArrayList<Object>();
        for (Map<String, Object> it : items) l.add(it);
        m.put("items", l);
        return m;
    }

    private void target(String inst, int no, int rev, String action, String kind, Integer year, String reason) {
        jdbc.update("INSERT INTO INST_BID_TARGET (INSTITUTION_ID, TARGET_NO, REV_NO, ACTION_CD, KIND_CD, TARGET_YEAR, TAG_CD, MEMO, OWNER_EMP_NO, OWNER_NAME,"
                + " CANCEL_REASON_CD, CANCEL_REASON_ETC, EDITOR_EMP_NO, EDITOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT, WATCH_EMP_NO)"
                + " VALUES (?,?,?,?,?,?,'NEW',NULL,NULL,NULL,?,NULL,'3918264','1대리',0,'bid_board','seed',1,'2026-11-18T00:00:00+09:00',?)",
                inst, no, rev, action, kind, year, reason, "WATCH".equals(kind) ? SALES : null);   // 061 — 관심 행은 주인 필수(시험 관심 = 1대리 것)
    }
    private void line(String inst, int no, String bank, String from) {
        jdbc.update("INSERT INTO INST_BANK_CONTRACT (INSTITUTION_ID, CONTRACT_NO, REV_NO, ACTION_CD, ORIGIN_CD, RANK_CD, BANK_CD, TERM_FROM, TERM_TO,"
                + " SRC_KIND, CHECKED_DATE, OVERLAP_CONFIRMED, EDITOR_EMP_NO, EDITOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT)"
                + " VALUES (?,?,1,'SAVE','MANUAL','FIRST',?,?,?,'STAFF','2026-11-18',0,'3918264','1대리',0,'bank_contract','seed',1,'2026-11-18T00:00:00+09:00')",
                inst, no, bank, from, (y() + 3) + "-12-31");
    }
    /** jung 올해 목표 · jungnang 올해 목표 · mapo 올해 목표 · nowon 관심 — 일괄 5종 시험의 바탕. */
    private void baseSeed() {
        final int Y = y();
        target("jung", 1, 1, "SAVE", "GOAL", Y, null);
        target("jungnang", 1, 1, "SAVE", "GOAL", Y, null);
        target("mapo", 1, 1, "SAVE", "GOAL", Y, null);
        target("nowon", 1, 1, "SAVE", "WATCH", null, null);
    }
    @SuppressWarnings("unchecked")
    private Map<String, Object> fiveOps(String reason) {
        final int Y = y();
        return req(reason,
                item("jongno", "ADD", "tag_cd", "NEW", "target_year", Y),
                item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "RETAIN"),
                item("jungnang", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED"),
                item("mapo", "TO_WATCH", "target_no", 1, "base_rev_no", 1),
                item("nowon", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", Y + 1));
    }
    private long submitFive() throws Exception {
        MvcResult r = change(SALES, fiveOps("올해 전략 조정"));
        assertEquals(raw(r), 200, status(r));
        return json(r).path("request").path("req_id").asLong();
    }

    // ===== NEXT 125 S2 — qa/security 검토 반영 시험 =====

    private static Map<String, Object> kv(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
    private static String code(MvcResult r) throws Exception { return json(r).path("detail").path("code").asText(); }

    @Test public void 이미_목표인_기관의_같은_연도_대상_ADD는_409이고_기존_내용을_보존한다() throws Exception {
        baseSeed();
        final int Y = y();
        jdbc.update("UPDATE INST_BID_TARGET SET MEMO=? WHERE INSTITUTION_ID='jung' AND TARGET_NO=1 AND REV_NO=1", "기존 목표 메모");
        MvcResult dup = change(SALES, req("기존 목표 재요청", item("jung", "ADD", "target_year", Y, "tag_cd", "NEW", "memo", "중복 요청 메모")));
        assertEquals(409, status(dup));
        assertEquals("DUP_TARGET", code(dup));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung'"));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND TARGET_NO=1 AND REV_NO=1 AND TARGET_YEAR=? AND ACTION_CD='SAVE' AND MEMO='기존 목표 메모'", Y));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM WHERE INSTITUTION_ID='jung'"));
    }

    /** qa P2-1 — 내 TO_WATCH 결재 중에는 [관심 추가] 단건 저장도 409 CHANGE_PENDING(승인 때 ALREADY_WATCH 로 막히지 않게). */
    @Test public void 내_TO_WATCH_결재_중_관심_추가_단건_저장은_409_행_수_그대로() throws Exception {
        baseSeed();
        userPerm(SALES, "map", 1, 1);
        assertEquals(200, status(change(SALES, req("관심으로", item("mapo", "TO_WATCH", "target_no", 1, "base_rev_no", 1)))));
        int before = count("SELECT COUNT(*) FROM INST_BID_TARGET");
        MvcResult w = send(SALES, "/institutions/mapo/bid-targets", "bid_board", "add_watch_target", kv("kind_cd", "WATCH", "tag_cd", "NEW"));
        assertEquals(raw(w), 409, status(w)); assertEquals("CHANGE_PENDING", code(w));
        assertEquals(before, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
    }

    /** SLOT_PENDING(스위치 꺼짐) — T1 연도 Y→Y+1 상신 뒤 같은 칸(Y+1) ADD 는 409(latest null), 다른 칸(Y+2)은 통과, 첫 요청 승인은 200. */
    @Test public void 연도_바꾸기_결재_중_같은_칸_ADD는_SLOT_PENDING_다른_칸은_통과_승인_200() throws Exception {
        baseSeed();
        final int Y = y();
        MvcResult r1 = change(SALES, req("연도 조정", item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y + 1, "tag_cd", "NEW")));
        assertEquals(raw(r1), 200, status(r1));
        long id = json(r1).path("request").path("req_id").asLong();
        MvcResult slot = change(SALES, req("넣기", item("jung", "ADD", "tag_cd", "NEW", "target_year", Y + 1)));
        assertEquals(raw(slot), 409, status(slot)); assertEquals("SLOT_PENDING", code(slot));
        assertTrue(json(slot).path("detail").path("latest").isNull());
        MvcResult other = change(SALES, req("넣기", item("jung", "ADD", "tag_cd", "NEW", "target_year", Y + 2)));
        assertEquals(raw(other), 200, status(other));
        MvcResult ok = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(ok), 200, status(ok));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND TARGET_NO=1 AND REV_NO=2 AND TARGET_YEAR=?", Y + 1));
    }

    private void pairSeed() {   // 스위치 켬 시험 바탕: jung 올해 1금고(T1)·2금고(T2)
        final int Y = y();
        target("jung", 1, 1, "SAVE", "GOAL", Y, null);
        target("jung", 2, 1, "SAVE", "GOAL", Y, null);
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='FIRST' WHERE INSTITUTION_ID='jung' AND TARGET_NO=1");
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='SECOND' WHERE INSTITUTION_ID='jung' AND TARGET_NO=2");
    }

    /** 건 단위 잠금(스위치 켬) — T1 결재 중이어도 같은 기관 T2 메모는 201, T1 메모는 409 CHANGE_PENDING. */
    @Test public void 건_단위_잠금_T1_결재_중_T2는_201_T1은_409() throws Exception {
        settings.setMultiSubject(true);
        try {
            pairSeed();
            userPerm(SALES, "map", 1, 1);
            final int Y = y();
            assertEquals(200, status(change(SALES, req("뺌", item("jung", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")))));
            MvcResult t2 = send(SALES, "/institutions/jung/bid-targets", "bid_board", "change_target_tag", single("target_no", 2, "base_rev_no", 1, "target_year", Y, "tag_cd", "RETAIN"));
            assertEquals(raw(t2), 201, status(t2));
            MvcResult t1 = send(SALES, "/institutions/jung/bid-targets", "bid_board", "change_target_tag", single("target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "RETAIN"));
            assertEquals(raw(t1), 409, status(t1)); assertEquals("CHANGE_PENDING", code(t1));
        } finally {
            settings.setMultiSubject(false);
        }
    }

    /** qa P2-2 — 스위치 켬: 한 요청에 같은 기관을 관심으로 두 번 옮기면 400 DUP_WATCH(관심은 사람마다 기관당 1개). */
    @Test public void 같은_요청_안_같은_기관_TO_WATCH_두_건은_400() throws Exception {
        settings.setMultiSubject(true);
        try {
            pairSeed();
            MvcResult r = change(SALES, req("관심으로", item("jung", "TO_WATCH", "target_no", 1, "base_rev_no", 1), item("jung", "TO_WATCH", "target_no", 2, "base_rev_no", 1)));
            assertEquals(raw(r), 400, status(r)); assertEquals("DUP_WATCH", code(r));
            assertEquals(2, json(r).path("detail").path("item_no").asInt());
            assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM"));
        } finally {
            settings.setMultiSubject(false);
        }
    }

    /** security ④ — 목표→관심·빼기 REV 는 공고 연결을 비우고 대상은 MAIN_BANK(금고 방식은 남긴다 — 063 팀 정본). */
    @Test public void TO_WATCH_와_CANCEL_행은_BID_CASE_ID를_비우고_대상은_MAIN_BANK() throws Exception {
        baseSeed();
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID='bt-test-case', BID_SUBJECT_CD='CORP_CARD' WHERE INSTITUTION_ID='jung' AND TARGET_NO=1");
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID='bt-test-case-2' WHERE INSTITUTION_ID='mapo' AND TARGET_NO=1");
        Map<String, Object> toWatch = kv("base_rev_no", 1, "to_kind_cd", "WATCH");
        MvcResult w = send(HEAD, "/institutions/jung/bid-targets/1/move", "bid_board", "move_to_watch", toWatch);
        assertEquals(raw(w), 201, status(w));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2 AND KIND_CD='WATCH'"
                + " AND BID_CASE_ID IS NULL AND BID_SUBJECT_CD='MAIN_BANK'"));
        MvcResult c = send(HEAD, "/institutions/mapo/bid-targets/1/cancel", "bid_board", "cancel_bid_target", kv("base_rev_no", 1, "cancel_reason_cd", "DROPPED"));
        assertEquals(raw(c), 201, status(c));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='mapo' AND REV_NO=2 AND ACTION_CD='CANCEL' AND BID_CASE_ID IS NULL"));
    }

    /** 결재 승인으로 반영된 TO_WATCH·CANCEL 도 연결을 비운다. */
    @Test public void 결재_승인된_TO_WATCH_CANCEL도_BID_CASE_ID를_비운다() throws Exception {
        baseSeed();
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID='bt-test-case' WHERE INSTITUTION_ID='mapo' AND TARGET_NO=1");
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID='bt-test-case-2' WHERE INSTITUTION_ID='jungnang' AND TARGET_NO=1");
        MvcResult r = change(SALES, req("정리", item("mapo", "TO_WATCH", "target_no", 1, "base_rev_no", 1),
                item("jungnang", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")));
        assertEquals(raw(r), 200, status(r));
        assertEquals(200, status(decide(LEAD, json(r).path("request").path("req_id").asLong(), "APPROVE", null)));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='mapo' AND REV_NO=2 AND KIND_CD='WATCH' AND BID_CASE_ID IS NULL AND BID_SUBJECT_CD='MAIN_BANK'"));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jungnang' AND REV_NO=2 AND ACTION_CD='CANCEL' AND BID_CASE_ID IS NULL"));
    }

    /** ITEM_NO=1 조인 — 두 기관 요청 승인 뒤 2번 항목 기관의 이력 줄도 요청자 이름이 나오고 줄이 중복되지 않는다. */
    @Test public void 두_기관_요청의_2번_항목_기관도_요청자_이름이_나오고_줄이_중복되지_않는다() throws Exception {
        baseSeed();
        userPerm(SALES, "map", 1, 1);
        MvcResult r = change(SALES, req("두 곳 정리",
                item("jung", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED"),
                item("mapo", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")));
        assertEquals(raw(r), 200, status(r));
        assertEquals(200, status(decide(LEAD, json(r).path("request").path("req_id").asLong(), "APPROVE", null)));
        JsonNode items = json(getAs(SALES, "/institutions/mapo/bid-targets/history")).path("items");
        assertEquals(2, items.size());
        boolean named = false;
        for (JsonNode it : items) if ("CANCEL".equals(it.path("action_cd").asText()) && "1대리".equals(it.path("requested_by_name").asText())) named = true;
        assertTrue(named);
    }

    /** security — 미정→값에서 이어진 공고 순위가 이미 있고 다르면 409 RANK_MISMATCH(단건·일괄), 같으면 통과. */
    @Test public void 미정에서_값으로_공고_순위와_다르면_409_RANK_MISMATCH() throws Exception {
        baseSeed();
        userPerm(SALES, "map", 1, 1);
        final int Y = y();
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES ('rm-case', 'jung')");
        jdbc.update("UPDATE BID_CASES SET BID_RANK_CD='SECOND' WHERE BID_CASE_ID='rm-case'");
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, UPDATED_BY, UPDATED_AT)"
                + " VALUES ('rm-case', 'jung', 'CONFIRMED', '3918264', '2026-11-16T00:00:00+09:00', '3918264', '2026-11-16T00:00:00+09:00')");
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID='rm-case' WHERE INSTITUTION_ID='jung' AND TARGET_NO=1");
        MvcResult s = send(SALES, "/institutions/jung/bid-targets", "bid_board", "set_target_aim_rank",
                single("target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "NEW", "aim_rank_cd", "FIRST"));
        assertEquals(raw(s), 409, status(s)); assertEquals("RANK_MISMATCH", code(s));
        MvcResult b = send(SALES, "/bid-targets/changes", "bid_board", "save_target_values",
                req(null, item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "NEW", "aim_rank_cd", "FIRST")));
        assertEquals(raw(b), 409, status(b)); assertEquals("RANK_MISMATCH", code(b));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2"));
        MvcResult ok = send(SALES, "/institutions/jung/bid-targets", "bid_board", "set_target_aim_rank",
                single("target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "NEW", "aim_rank_cd", "SECOND"));
        assertEquals(raw(ok), 201, status(ok));
    }

    /** 팀 결정 — 입찰 건에 이어진 목표의 연도 바꾸기는 409 YEAR_LINKED(단건·결재 상신·승인 모두). */
    @Test public void 이어진_목표의_연도_바꾸기는_409_YEAR_LINKED_단건_상신_승인() throws Exception {
        baseSeed();
        userPerm(SALES, "map", 1, 1);
        final int Y = y();
        // 승인 시점 검사: 연결 전에 상신 → 연결 → 승인
        MvcResult pending = change(SALES, req("연도 조정", item("mapo", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y + 1, "tag_cd", "NEW")));
        assertEquals(raw(pending), 200, status(pending));
        long id = json(pending).path("request").path("req_id").asLong();
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID='yl-case' WHERE INSTITUTION_ID='mapo' AND TARGET_NO=1");
        MvcResult ap = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(ap), 409, status(ap)); assertEquals("YEAR_LINKED", code(ap));
        // 단건·상신
        jdbc.update("UPDATE INST_BID_TARGET SET BID_CASE_ID='yl-case-2' WHERE INSTITUTION_ID='jung' AND TARGET_NO=1");
        MvcResult s = send(SALES, "/institutions/jung/bid-targets", "bid_board", "goal_next_year", single("target_no", 1, "base_rev_no", 1, "target_year", Y + 1, "tag_cd", "NEW"));
        assertEquals(raw(s), 409, status(s)); assertEquals("YEAR_LINKED", code(s));
        MvcResult b = change(SALES, req("연도 조정", item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y + 1, "tag_cd", "NEW")));
        assertEquals(raw(b), 409, status(b)); assertEquals("YEAR_LINKED", code(b));
        assertEquals(1, json(b).path("detail").path("item_no").asInt());
        // 연도를 안 바꾸는 고치기(메모·구분)는 연결돼 있어도 통과
        MvcResult tag = send(SALES, "/institutions/jung/bid-targets", "bid_board", "change_target_tag", single("target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "RETAIN"));
        assertEquals(raw(tag), 201, status(tag));
    }

    private MvcResult confirmPrep(String emp, String inst) throws Exception {
        Map<String, Object> m = new LinkedHashMap<String, Object>(); m.put("institution_id", inst);
        return send(emp, "/preps", "bid_board", "confirm", m);
    }
    private static boolean hasInst(JsonNode arr, String inst) {
        for (JsonNode n : arr) if (inst.equals(n.path("institution_id").asText())) return true;
        return false;
    }

    @Test public void 목표_넣기_결재_중이면_제안_확정은_409_GOAL_CHANGE_PENDING_목록_pending_goal_items에_보이고_승인되면_201() throws Exception {
        final int Y = y();
        MvcResult r1 = change(SALES, req("올해 목표로", item("jongno", "ADD", "tag_cd", "NEW", "target_year", Y)));
        assertEquals(raw(r1), 200, status(r1));
        long id = json(r1).path("request").path("req_id").asLong();
        for (String emp : new String[]{SALES, HEAD}) {   // 팀 공유 — 영업부장도 같은 목록
            JsonNode l = json(getAs(emp, "/bid-targets?year=" + Y));
            assertFalse(hasInst(l.path("items"), "jongno"));
            assertTrue(emp, hasInst(l.path("pending_goal_items"), "jongno"));
        }
        JsonNode p = json(getAs(HEAD, "/bid-targets?year=" + Y)).path("pending_goal_items").get(0);
        assertEquals(4, p.size());                        // institution_id·target_year + NEXT 125 건 단위 bid_subject_cd·aim_rank_cd (요청자·사유·번호 없음)
        assertEquals("MAIN_BANK", p.path("bid_subject_cd").asText());
        assertEquals(Y, p.path("target_year").asInt());
        assertFalse(hasInst(json(getAs(SALES, "/bid-targets?year=" + (Y + 1))).path("pending_goal_items"), "jongno"));
        MvcResult c = confirmPrep(SALES, "jongno");
        assertEquals(raw(c), 409, status(c));
        assertEquals("GOAL_CHANGE_PENDING", json(c).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP WHERE INSTITUTION_ID='jongno'"));
        assertEquals(200, status(decide(LEAD, id, "APPROVE", null)));
        assertFalse(hasInst(json(getAs(SALES, "/bid-targets?year=" + Y)).path("pending_goal_items"), "jongno"));
        assertEquals(201, status(confirmPrep(SALES, "jongno")));
    }

    @Test public void 올해_목표에_빼기_결재가_걸리면_GOAL_CHANGE_PENDING_관심_목표_옮기기_결재도_같고_내년_넣기만_있으면_NOT_GOAL_TARGET() throws Exception {
        final int Y = y();
        target("jung", 1, 1, "SAVE", "GOAL", Y, null);
        assertEquals(200, status(change(SALES, req("뺌", item("jung", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")))));
        MvcResult a = confirmPrep(SALES, "jung");
        assertEquals(409, status(a)); assertEquals("GOAL_CHANGE_PENDING", json(a).path("detail").path("code").asText());
        target("jongno", 1, 1, "SAVE", "WATCH", null, null);   // 1대리 관심(061 — 주인 = SALES)
        assertEquals(200, status(change(SALES, req("목표로", item("jongno", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", Y)))));
        assertTrue(hasInst(json(getAs(SALES, "/bid-targets?year=" + Y)).path("pending_goal_items"), "jongno"));
        MvcResult b = confirmPrep(SALES, "jongno");
        assertEquals(409, status(b)); assertEquals("GOAL_CHANGE_PENDING", json(b).path("detail").path("code").asText());
        assertEquals(200, status(change(SALES, req("내년", item("mapo", "ADD", "tag_cd", "NEW", "target_year", Y + 1)))));
        MvcResult c = confirmPrep(SALES, "mapo");
        assertEquals(409, status(c)); assertEquals("NOT_GOAL_TARGET", json(c).path("detail").path("code").asText());
    }

    @Test public void 영업부장이_바로_넣은_올해_목표는_곧바로_제안_확정된다() throws Exception {
        MvcResult r = change(HEAD, req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", y())));
        assertEquals(raw(r), 200, status(r));
        assertEquals("DIRECT", json(r).path("mode").asText());
        assertEquals(201, status(confirmPrep(SALES, "jongno")));
    }

    @Test public void 영업팀원의_단건_목표_쓰기는_403_APPROVAL_REQUIRED_관심은_바로() throws Exception {
        userPerm(HEAD, "map", 1, 1);
        Map<String, Object> goal = new LinkedHashMap<String, Object>();
        goal.put("target_year", y()); goal.put("tag_cd", "NEW");
        MvcResult r = send(SALES, "/institutions/jongno/bid-targets", "bid_board", "add_bid_target", goal);
        assertEquals(403, status(r));
        assertEquals("APPROVAL_REQUIRED", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=?", SALES, "/institutions/jongno/bid-targets") >= 1);
        Map<String, Object> watch = new LinkedHashMap<String, Object>();
        watch.put("kind_cd", "WATCH"); watch.put("tag_cd", "NEW");
        assertEquals(201, status(send(SALES, "/institutions/jongno/bid-targets", "bid_board", "add_watch_target", watch)));
        assertEquals(201, status(send(HEAD, "/institutions/jung/bid-targets", "bid_board", "add_bid_target", goal)));
    }

    @Test public void 스위치를_켠_상태에서_영업팀장의_단건_목표_넣기도_403_APPROVAL_REQUIRED() throws Exception {
        userPerm(LEAD, "map", 1, 1);
        Map<String, Object> goal = new LinkedHashMap<String, Object>();
        goal.put("target_year", y()); goal.put("tag_cd", "NEW");
        MvcResult r = send(LEAD, "/institutions/jongno/bid-targets", "bid_board", "add_bid_target", goal);
        assertEquals(raw(r), 403, status(r));
        assertEquals("APPROVAL_REQUIRED", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
    }

    /** NEXT 125 건 단위 잠금(1737 ② 표 '결재 중 잠금', 사용자 11-26 ③): 결재 중인 목표 ADD 는 그 칸(연도·대상)만 막는다. 새 관심 기록은 목표 칸이 아니라 기관 단위로 막지 않는다. */
    @Test public void 영업부장_반려_뒤_그_기관_관심_기록_저장은_201_결재_중에도_막히지_않는다() throws Exception {
        userPerm(SALES, "map", 1, 1);
        final int Y = y();
        MvcResult r1 = change(SALES, req("반려 시험", item("jongno", "ADD", "tag_cd", "NEW", "target_year", Y)));
        assertEquals(raw(r1), 200, status(r1));
        long id = json(r1).path("request").path("req_id").asLong();
        Map<String, Object> watch = new LinkedHashMap<String, Object>();
        watch.put("kind_cd", "WATCH"); watch.put("tag_cd", "NEW");
        MvcResult w = send(SALES, "/institutions/jongno/bid-targets", "bid_board", "add_watch_target", watch);
        assertEquals(raw(w), 201, status(w));   // 결재 중(목표 ADD)이어도 새 관심 기록은 통과(건 단위 잠금)
        assertEquals(200, status(decide(HEAD2, id, "REJECT", "보류")));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND KIND_CD='WATCH'"));
        MvcResult again = send(SALES, "/institutions/jongno/bid-targets", "bid_board", "add_watch_target", watch);
        assertEquals(409, status(again));   // 관심은 사람마다 기관당 1개(ALREADY_WATCH) — 잠금과 무관한 기존 규칙
        assertEquals("ALREADY_WATCH", json(again).path("detail").path("code").asText());
    }

    @Test public void TO_GOAL_승인은_MOVE_행_KIND_GOAL_결재번호를_남긴다() throws Exception {
        baseSeed();
        final int Y = y();
        MvcResult r = change(SALES, req("관심을 목표로", item("nowon", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", Y + 1)));
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='nowon' AND TARGET_NO=1 AND REV_NO=2"
                + " AND ACTION_CD='MOVE' AND KIND_CD='GOAL' AND TARGET_YEAR=? AND APPROVAL_REQ_ID=?", Y + 1, id));
    }

    @Test public void 일괄_5종_상신은_결재를_만들고_목표_표는_그대로() throws Exception {
        baseSeed();
        int before = count("SELECT COUNT(*) FROM INST_BID_TARGET");
        MvcResult r = change(SALES, fiveOps("올해 전략 조정"));
        assertEquals(raw(r), 200, status(r));
        JsonNode j = json(r);
        assertEquals("APPROVAL", j.path("mode").asText());
        assertEquals("TARGET_CHANGE", j.path("request").path("req_type").asText());
        assertEquals(LEAD, j.path("request").path("steps").get(0).path("approver_emp_no").asText());
        assertEquals("올해 전략 조정", j.path("request").path("payload").path("reason").asText());
        assertFalse(j.path("request").path("payload").toString().contains("memo"));
        assertEquals(5, j.path("request").path("target_items").size());
        assertEquals(before, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
        assertEquals(5, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM WHERE REQUESTER_NAME='1대리'"));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE ACT_CD='SUBMIT' AND SCREEN_ID='bid_board'"
                + " AND BUTTON_ID='submit_target_change' AND UI_VALID=1 AND ACTOR_EMP_NO=?", SALES));
        assertEquals("bid-target change mode=approval n=5 req=" + j.path("request").path("req_id").asLong(),
                jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='POST' ORDER BY LOG_ID DESC", String.class).get(0));
    }

    @Test @SuppressWarnings("unchecked")
    public void 입력_오류는_400_422_409_404이고_요청_행이_남지_않는다() throws Exception {
        baseSeed();
        final int Y = y();
        assertEquals(400, status(change(SALES, req("사유"))));   // 0개
        List<Map<String, Object>> many = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 21; i++) many.add(item("jongno", "ADD", "tag_cd", "NEW"));
        assertEquals(400, status(change(SALES, req("사유", many.toArray(new Map[0])))));
        MvcResult dup = change(SALES, req("사유", item("jongno", "ADD", "tag_cd", "NEW"), item("jongno", "ADD", "tag_cd", "NEW")));
        assertEquals(400, status(dup)); assertEquals(2, json(dup).path("detail").path("item_no").asInt());
        assertEquals(400, status(change(SALES, req("사유", item("jongno", "XX")))));
        assertEquals(400, status(change(SALES, req("사유", item("jongno", "ADD", "target_no", 1)))));
        assertEquals(400, status(change(SALES, req("사유", item("jung", "CANCEL", "target_no", 1, "base_rev_no", 1, "tag_cd", "NEW")))));
        assertEquals(400, status(change(SALES, req("사유", item("jung", "TO_WATCH", "target_no", 1, "base_rev_no", 1, "target_year", Y)))));
        assertEquals(400, status(change(SALES, req(null, item("jongno", "ADD", "tag_cd", "NEW")))));   // 사유 없음
        MvcResult pii = change(SALES, req("전화 010-1234-5678", item("jongno", "ADD", "tag_cd", "NEW")));
        assertEquals(422, status(pii)); assertFalse(raw(pii).contains("1234-5678"));
        assertEquals(400, status(change(SALES, req("사유", item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "NEW")))));   // 바뀐 내용 없음
        assertEquals(404, status(change(SALES, req("사유", item("zzz", "ADD", "tag_cd", "NEW")))));
        MvcResult stale = change(SALES, req("사유", item("jung", "EDIT", "target_no", 1, "base_rev_no", 9, "target_year", Y, "tag_cd", "RETAIN")));
        assertEquals(409, status(stale)); assertEquals("STALE", json(stale).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM"));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT"));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));
    }

    @Test public void 결재_중인_기관은_모든_쓰기가_409_CHANGE_PENDING() throws Exception {
        baseSeed();
        userPerm(HEAD, "map", 1, 1);
        submitFive();
        MvcResult again = change(SALES, req("또", item("jung", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "WRONG")));
        assertEquals(409, status(again)); assertEquals("CHANGE_PENDING", json(again).path("detail").path("code").asText());
        Map<String, Object> watchEdit = new LinkedHashMap<String, Object>();
        watchEdit.put("target_no", 1); watchEdit.put("base_rev_no", 1); watchEdit.put("kind_cd", "WATCH"); watchEdit.put("tag_cd", "RETAIN");
        MvcResult w = send(SALES, "/institutions/nowon/bid-targets", "bid_board", "edit_bid_target", watchEdit);
        assertEquals(409, status(w)); assertEquals("CHANGE_PENDING", json(w).path("detail").path("code").asText());
        Map<String, Object> goalEdit = new LinkedHashMap<String, Object>();
        goalEdit.put("target_no", 1); goalEdit.put("base_rev_no", 1); goalEdit.put("target_year", y()); goalEdit.put("tag_cd", "RETAIN");
        assertEquals(409, status(send(HEAD, "/institutions/jung/bid-targets", "bid_board", "edit_bid_target", goalEdit)));
        JsonNode sales = null, designer = null;
        for (JsonNode it : json(getAs(SALES, "/bid-targets")).path("items")) if ("jung".equals(it.path("institution_id").asText())) sales = it;
        for (JsonNode it : json(getAs(DESIGNER, "/bid-targets")).path("items")) if ("jung".equals(it.path("institution_id").asText())) designer = it;
        assertTrue(sales.path("change_pending").asBoolean());
        assertEquals("1대리", sales.path("change_pending_info").path("requested_by_name").asText());
        assertTrue(designer.path("change_pending").asBoolean());
        assertFalse(designer.has("change_pending_info"));
    }

    private void prep(String caseId, String inst, String state) {
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, UPDATED_BY, UPDATED_AT)"
                + " VALUES (?, ?, ?, '3918264', '2026-11-16T00:00:00+09:00', '3918264', '2026-11-16T00:00:00+09:00')", caseId, inst, state);
    }

    @Test public void 진행_중_제안_준비가_있으면_CANCEL_TO_WATCH_상신은_409_PREP_ACTIVE_중단된_건만_있으면_통과() throws Exception {
        baseSeed();
        prep("tc-prep-1", "jungnang", "IN_PROGRESS");
        prep("tc-prep-2", "mapo", "WRITING");
        MvcResult c = change(SALES, req("뺌", item("jungnang", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")));
        assertEquals(raw(c), 409, status(c));
        assertEquals("PREP_ACTIVE", json(c).path("detail").path("code").asText());
        assertEquals("jungnang", json(c).path("detail").path("institution_ids").get(0).asText());
        assertEquals("tc-prep-1", json(c).path("detail").path("bid_case_ids").get(0).asText());
        MvcResult w = change(SALES, req("관심", item("mapo", "TO_WATCH", "target_no", 1, "base_rev_no", 1)));
        assertEquals(raw(w), 409, status(w));
        assertEquals("PREP_ACTIVE", json(w).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM"));
        // 일괄 — 한 곳만 막혀도 전체 거부(기존 관례, 항목 번호가 따라온다)
        MvcResult mixed = change(SALES, req("섞음", item("jung", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED"),
                item("jungnang", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")));
        assertEquals(409, status(mixed));
        assertEquals(2, json(mixed).path("detail").path("item_no").asInt());
        // 중단(CANCELLED)·종결 건만 있으면 통과
        jdbc.update("UPDATE BID_PREP SET STATE_CD='CANCELLED' WHERE BID_CASE_ID='tc-prep-1'");
        assertEquals(200, status(change(SALES, req("뺌", item("jungnang", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")))));
    }

    @Test public void 결재_승인_시점에도_진행_중_제안_준비가_있으면_409_PREP_ACTIVE_하나도_반영_안_됨() throws Exception {
        baseSeed();
        MvcResult r = change(SALES, req("뺌", item("jungnang", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")));
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        prep("tc-prep-3", "jungnang", "CONFIRMED");   // 요청 뒤 준비가 시작됨
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 409, status(d));
        assertEquals("PREP_ACTIVE", json(d).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE APPROVAL_REQ_ID IS NOT NULL"));
        assertEquals("PENDING", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID=?", String.class, id));
        assertEquals("요청 뒤 이 기관의 제안 준비가 시작되어 반영할 수 없습니다. 반려하고, 담당이 제안 준비를 정리한 뒤 다시 요청하게 해 주세요.",
                json(d).path("detail").path("message").asText());   // 결재자용 문장
    }

    @Test public void 결재_승인_시점_TO_WATCH도_409_PREP_ACTIVE_결재자용_문장_요청은_PENDING_유지() throws Exception {
        baseSeed();
        MvcResult r = change(SALES, req("관심", item("mapo", "TO_WATCH", "target_no", 1, "base_rev_no", 1)));
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        prep("tc-prep-5", "mapo", "WRITING");   // 요청 뒤 준비가 시작됨
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 409, status(d));
        assertEquals("PREP_ACTIVE", json(d).path("detail").path("code").asText());
        assertTrue(json(d).path("detail").path("message").asText().startsWith("요청 뒤 이 기관의 제안 준비가 시작되어"));
        assertEquals("PENDING", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID=?", String.class, id));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE APPROVAL_REQ_ID IS NOT NULL"));
    }

    @Test public void 제안_준비_OPEN_PENDING_APPROVAL_PENDING_상태도_CANCEL_상신을_막는다() throws Exception {
        baseSeed();
        prep("tc-prep-6", "jungnang", "OPEN_PENDING");
        prep("tc-prep-7", "mapo", "APPROVAL_PENDING");
        MvcResult a = change(SALES, req("뺌", item("jungnang", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")));
        assertEquals(raw(a), 409, status(a));
        assertEquals("PREP_ACTIVE", json(a).path("detail").path("code").asText());
        MvcResult b = change(SALES, req("뺌", item("mapo", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")));
        assertEquals(raw(b), 409, status(b));
        assertEquals("PREP_ACTIVE", json(b).path("detail").path("code").asText());
    }

    @Test public void 관심_기록_빼기는_제안_준비가_진행_중이어도_성공() throws Exception {
        baseSeed();
        prep("tc-prep-8", "nowon", "IN_PROGRESS");
        MvcResult off = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/institutions/nowon/my-watch")
                .header(Actor.HEADER, SALES).header("X-Screen-Id", "map_popover").header("X-Button-Id", "toggle_watch_heart")).andReturn();
        assertEquals(raw(off), 200, status(off));
        assertTrue(json(off).path("changed").asBoolean());
    }

    @Test public void 영업부장_바로_반영과_단건_빼기_옮기기도_진행_중_제안_준비가_있으면_409_PREP_ACTIVE() throws Exception {
        baseSeed();
        prep("tc-prep-4", "jung", "WRITABLE");
        MvcResult bulk = change(HEAD, req("뺌", item("jung", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")));
        assertEquals(raw(bulk), 409, status(bulk));
        assertEquals("PREP_ACTIVE", json(bulk).path("detail").path("code").asText());
        Map<String, Object> c = new LinkedHashMap<String, Object>(); c.put("base_rev_no", 1); c.put("cancel_reason_cd", "DROPPED");
        MvcResult one = send(HEAD, "/institutions/jung/bid-targets/1/cancel", "bid_board", "cancel_bid_target", c);
        assertEquals(409, status(one));
        assertEquals("PREP_ACTIVE", json(one).path("detail").path("code").asText());
        Map<String, Object> mv = new LinkedHashMap<String, Object>(); mv.put("base_rev_no", 1); mv.put("to_kind_cd", "WATCH");
        MvcResult move = send(HEAD, "/institutions/jung/bid-targets/1/move", "bid_board", "move_to_watch", mv);
        assertEquals(409, status(move));
        assertEquals("PREP_ACTIVE", json(move).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO>1"));
    }

    @Test public void 영업팀장_승인은_5건_반영_감사_잠금_풀림() throws Exception {
        baseSeed();
        long id = submitFive();
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals("APPROVED", json(d).path("status").asText());
        assertEquals("목표 기관 변경 반영: 5건", json(d).path("result_note").asText());
        assertEquals(5, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE APPROVAL_REQ_ID=? AND EDITOR_EMP_NO=? AND SCREEN_ID='approvals_inbox'", id, LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='APPROVE' AND ACTOR_BASIS='LINE'", id));
        JsonNode h = json(getAs(SALES, "/institutions/jongno/bid-targets/history")).path("items").get(0);
        assertEquals("1대리", h.path("requested_by_name").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM x JOIN APPROVAL_REQUEST r ON r.REQ_ID=x.REQ_ID WHERE r.STATUS='PENDING'"));
    }

    @Test public void 승인_전_기록이_바뀌면_409_ITEM_CHANGED_하나도_반영_안_됨() throws Exception {
        baseSeed();
        long id = submitFive();
        target("jung", 1, 2, "SAVE", "GOAL", y(), null);   // 결재 중에 끼어든 REV
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(409, status(d));
        assertEquals("ITEM_CHANGED", json(d).path("detail").path("code").asText());
        assertTrue(json(d).path("detail").has("item_no"));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE APPROVAL_REQ_ID IS NOT NULL"));
        assertEquals("PENDING", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID=?", String.class, id));
    }

    @Test public void 요청자가_비활성이면_409_REQUESTER_INACTIVE() throws Exception {
        baseSeed();
        long id = submitFive();
        jdbc.update("UPDATE USERS SET STATUS='RETIRED' WHERE EMP_NO=?", SALES);
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(409, status(d));
        assertEquals("REQUESTER_INACTIVE", json(d).path("detail").path("code").asText());
    }

    @Test public void 태그_수의계약_ADD_EDIT_승인은_반영_모르는_태그와_REGAIN_은_400() throws Exception {   // 072
        baseSeed();
        final int Y = y();
        assertEquals(400, status(change(SALES, req("사유", item("jongno", "ADD", "tag_cd", "ZZ", "target_year", Y)))));
        assertEquals(400, status(change(SALES, req("사유", item("jongno", "ADD", "tag_cd", "REGAIN", "target_year", Y)))));   // 072 — 사용 안 함
        MvcResult r = change(SALES, req("수의계약",
                item("jongno", "ADD", "tag_cd", "NEW_PRIVATE", "target_year", Y),
                item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "RETAIN_PRIVATE")));
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND TAG_CD='NEW_PRIVATE'"));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2 AND TAG_CD='RETAIN_PRIVATE'"));
    }

    @Test public void 결재_대기_중_옛_REGAIN_은_승인_때_NEW_로_반영_문서는_그대로_변경_없음으로_보인다() throws Exception {   // 072 security 3
        baseSeed();
        final int Y = y();
        jdbc.update("UPDATE COMMON_CODE SET ENABLED=1 WHERE CODE_GROUP='TARGET_TAG' AND CODE='REGAIN'");   // 072 전에 올린 요청을 흉내
        long id;
        try {
            MvcResult r = change(SALES, req("072 전 요청", item("jongno", "ADD", "tag_cd", "REGAIN", "target_year", Y)));
            assertEquals(raw(r), 200, status(r));
            id = json(r).path("request").path("req_id").asLong();
        } finally {
            jdbc.update("UPDATE COMMON_CODE SET ENABLED=0 WHERE CODE_GROUP='TARGET_TAG' AND CODE='REGAIN'");   // 072 상태로 복구
        }
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM WHERE TAG_CD='REGAIN'"));
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND TAG_CD='NEW'"));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE TAG_CD='REGAIN'"));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM WHERE TAG_CD='REGAIN'"));   // 요청 항목(문서)은 고치지 않는다
    }

    @Test public void 결재_문서_이전_요청_구분_비교는_옛_REGAIN_을_NEW_로_같게_본다() throws Exception {   // 072 security 3 — 서버 판정 tag_changed
        baseSeed();
        jdbc.update("UPDATE COMMON_CODE SET ENABLED=1 WHERE CODE_GROUP='TARGET_TAG' AND CODE='REGAIN'");
        try {
            jdbc.update("UPDATE INST_BID_TARGET SET TAG_CD='NEW' WHERE INSTITUTION_ID='jung' AND TARGET_NO=1");   // 072 가 기준 REV 를 NEW 로 바꾼 뒤 모습
            MvcResult r = change(SALES, req("연도만", item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", y() + 1, "tag_cd", "REGAIN")));
            assertEquals(raw(r), 200, status(r));
            JsonNode it = json(r).path("request").path("target_items").get(0);
            assertFalse(raw(r), it.path("tag_changed").asBoolean());
            assertEquals(it.path("before").path("tag_name").asText(), it.path("tag_name").asText());
        } finally {
            jdbc.update("UPDATE COMMON_CODE SET ENABLED=0 WHERE CODE_GROUP='TARGET_TAG' AND CODE='REGAIN'");
        }
    }

    @Test public void 옛_REGAIN_요청_이름에_이관_표시() throws Exception {   // 072
        baseSeed();
        jdbc.update("UPDATE COMMON_CODE SET ENABLED=1 WHERE CODE_GROUP='TARGET_TAG' AND CODE='REGAIN'");   // 072 전에 올린 요청을 흉내
        try {
            MvcResult r = change(SALES, req("옛 요청", item("jongno", "ADD", "tag_cd", "REGAIN", "target_year", y())));   // 새 기관 ADD — 기준 REV 없음이라 524행 조건 밖, 525행 분기
            assertEquals(raw(r), 200, status(r));
            JsonNode it = json(r).path("request").path("target_items").get(0);
            String name = it.path("tag_name").asText();
            assertTrue(raw(r), name.endsWith(" (예전 '되찾기 도전', 지금은 신규 입찰)"));
        } finally {
            jdbc.update("UPDATE COMMON_CODE SET ENABLED=0 WHERE CODE_GROUP='TARGET_TAG' AND CODE='REGAIN'");   // 072 상태로 복구
        }
    }

    private void noBidRoundJongno() {
        jdbc.update("INSERT INTO NOTICE_ROUND (INSTITUTION_ID, ROUND_SEQ, SOURCE_CD, ANCHOR_LAST_BID, OPENED_AT, OPENED_BY)"
                + " VALUES ('jongno', 1, 'INST_DATA', NULL, '2026-01-01T00:00:00+09:00', '3918264')");
        jdbc.update("INSERT INTO NOTICE_ROUND_LOG (INSTITUTION_ID, ROUND_SEQ, REV_NO, STATUS_CD, HANDLER_EMP_NO, HANDLER_NAME, SCREEN_ID, BUTTON_ID, HANDLED_AT)"
                + " VALUES ('jongno', 1, 1, 'NO_BID', '3918264', '1대리', 'bid_notice', 'save', ?)", Times.todayKst() + "T09:00:00+09:00");
        jdbc.update("UPDATE NOTICE_ROUND SET CLOSED_AT='2026-11-17T00:00:00+09:00', CLOSE_REASON_CD='NO_BID', CLOSED_BY='3918264'"
                + " WHERE INSTITUTION_ID='jongno' AND ROUND_SEQ=1");
    }

    @Test public void 수의계약_ADD는_입찰_없음이어도_통과_요청_항목에_경고_NO_BID_PRIVATE_입찰은_409() throws Exception {   // 072 security 4
        noBidRoundJongno();
        final int Y = y();
        MvcResult bad = change(SALES, req("사유", item("jongno", "ADD", "tag_cd", "NEW", "target_year", Y)));
        assertEquals(409, status(bad));
        MvcResult r = change(SALES, req("수의계약", item("jongno", "ADD", "tag_cd", "NEW_PRIVATE", "target_year", Y)));
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM WHERE REQ_ID=? AND WARN_CD='NO_BID_PRIVATE' AND TAG_CD='NEW_PRIVATE'", id));
        assertEquals("NO_BID_PRIVATE", json(r).path("request").path("target_items").get(0).path("warn_cd").asText());
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND TAG_CD='NEW_PRIVATE'"));
    }

    @Test public void TO_GOAL_요청_항목에_관심_행의_지금_구분이_스냅샷으로_남는다() throws Exception {   // 072 security 4
        baseSeed();
        jdbc.update("UPDATE INST_BID_TARGET SET TAG_CD='RETAIN_PRIVATE' WHERE INSTITUTION_ID='nowon' AND TARGET_NO=1");
        MvcResult r = change(SALES, req("올해 목표로", item("nowon", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", y() + 1)));
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM WHERE REQ_ID=? AND TAG_CD='RETAIN_PRIVATE'", id));
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='nowon' AND REV_NO=2 AND KIND_CD='GOAL' AND TAG_CD='RETAIN_PRIVATE'"));   // 반영은 행의 구분을 그대로 잇는다
    }

    @Test public void TO_GOAL_올해_수의계약_관심행은_입찰_없음이어도_경고_NO_BID_PRIVATE() throws Exception {   // 072 qa P2 — warnFor(:268)·승인 closedCheck(:435)
        baseSeed();
        target("jongno", 1, 1, "SAVE", "WATCH", null, null);
        jdbc.update("UPDATE INST_BID_TARGET SET TAG_CD='NEW_PRIVATE' WHERE INSTITUTION_ID='jongno' AND TARGET_NO=1");
        noBidRoundJongno();
        final int Y = y();
        MvcResult r = change(SALES, req("올해 목표로", item("jongno", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", Y)));
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM WHERE REQ_ID=? AND WARN_CD='NO_BID_PRIVATE' AND TAG_CD='NEW_PRIVATE'", id));
        assertEquals("NO_BID_PRIVATE", json(r).path("request").path("target_items").get(0).path("warn_cd").asText());
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND REV_NO=2 AND KIND_CD='GOAL' AND TARGET_YEAR=? AND TAG_CD='NEW_PRIVATE'", Y));
    }

    @Test public void TO_GOAL_올해_입찰_구분_관심행은_입찰_없음이면_상신도_승인도_409_INST_BID_CLOSED() throws Exception {   // 072 qa P2
        baseSeed();
        target("jongno", 1, 1, "SAVE", "WATCH", null, null);   // 구분 NEW(입찰)
        final int Y = y();
        // 상신 단계 — 입찰 없음 근거가 있으면 막힌다
        noBidRoundJongno();
        MvcResult bad = change(SALES, req("올해 목표로", item("jongno", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", Y)));
        assertEquals(raw(bad), 409, status(bad));
        assertEquals("INST_BID_CLOSED", code(bad));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));
        // 승인 단계 — 근거가 없을 때 상신해 두고, 그 뒤 입찰 없음 회차가 생기면 승인에서 막힌다
        jdbc.update("DELETE FROM NOTICE_ROUND_LOG WHERE INSTITUTION_ID='jongno'");
        jdbc.update("DELETE FROM NOTICE_ROUND WHERE INSTITUTION_ID='jongno'");
        MvcResult ok = change(SALES, req("올해 목표로", item("jongno", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", Y)));
        assertEquals(raw(ok), 200, status(ok));
        long id = json(ok).path("request").path("req_id").asLong();
        noBidRoundJongno();
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 409, status(d));
        assertEquals("INST_BID_CLOSED", code(d));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND REV_NO=2"));
    }

    @SuppressWarnings("unchecked")
    @Test public void 일괄_EDIT_같은해_수의계약에서_입찰로_되돌리면_409_상신도_승인도() throws Exception {   // 072 qa P2 — planItem(:240-243)·승인 재검사(:412-414)
        baseSeed();
        target("jongno", 1, 1, "SAVE", "GOAL", y(), null);
        jdbc.update("UPDATE INST_BID_TARGET SET TAG_CD='NEW_PRIVATE' WHERE INSTITUTION_ID='jongno' AND TARGET_NO=1");
        final int Y = y();
        Map<String, Object> flip = item("jongno", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "NEW");
        Map<String, Object> cancel = item("jung", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED");   // 섞어서 결재로 보낸다(구분만 고치기는 바로 반영이라 승인이 없다)
        // 상신 단계
        noBidRoundJongno();
        MvcResult bad = change(SALES, req("정리", flip, cancel));
        assertEquals(raw(bad), 409, status(bad));
        assertEquals("INST_BID_CLOSED", code(bad));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));
        MvcResult badDirect = change(SALES, req(null, flip));   // 바로 반영 경로도 같은 검사
        assertEquals(raw(badDirect), 409, status(badDirect));
        assertEquals("INST_BID_CLOSED", code(badDirect));
        // 승인 단계
        jdbc.update("DELETE FROM NOTICE_ROUND_LOG WHERE INSTITUTION_ID='jongno'");
        jdbc.update("DELETE FROM NOTICE_ROUND WHERE INSTITUTION_ID='jongno'");
        MvcResult ok = change(SALES, req("정리", flip, cancel));
        assertEquals(raw(ok), 200, status(ok));
        assertEquals("APPROVAL", json(ok).path("mode").asText());
        long id = json(ok).path("request").path("req_id").asLong();
        noBidRoundJongno();
        int before = count("SELECT COUNT(*) FROM INST_BID_TARGET");
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 409, status(d));
        assertEquals("INST_BID_CLOSED", code(d));
        assertEquals(before, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
    }

    // ---- NEXT 114 — 구분·메모만 고치기는 결재 없이 ----

    private Map<String, Object> single(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("target_no", 1); m.put("base_rev_no", 1);
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test public void 구분만_단건은_결재_없이_201_VALUE_EDIT_이력_남김() throws Exception {
        baseSeed();
        MvcResult r = send(SALES, "/institutions/jung/bid-targets", "bid_board", "change_target_tag", single("target_year", y(), "tag_cd", "RETAIN"));
        assertEquals(raw(r), 201, status(r));
        assertEquals("DIRECT", json(r).path("mode").asText());
        assertEquals("VALUE_EDIT", json(r).path("direct_basis").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND TARGET_NO=1 AND REV_NO=2 AND TAG_CD='RETAIN'"
                + " AND EDITOR_EMP_NO=? AND BUTTON_ID='change_target_tag' AND UI_VALID=1 AND APPROVAL_REQ_ID IS NULL", SALES));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST"));
        assertEquals("bid-target save no=1 rev=2 basis=value",
                jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='POST' ORDER BY LOG_ID DESC", String.class).get(0));
    }

    @Test public void 메모만_단건은_결재_없이_201_수정자_이름_남김() throws Exception {
        baseSeed();
        MvcResult r = send(SALES, "/institutions/jung/bid-targets", "bid_board", "edit_bid_target", single("target_year", y(), "tag_cd", "NEW", "memo", "설명회 참석"));
        assertEquals(raw(r), 201, status(r));
        assertEquals("VALUE_EDIT", json(r).path("direct_basis").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2 AND MEMO='설명회 참석'"
                + " AND EDITOR_NAME='1대리' AND APPROVAL_REQ_ID IS NULL"));
    }

    @Test public void 연도_또는_주_담당_변경_단건은_403_APPROVAL_REQUIRED() throws Exception {
        baseSeed();
        MvcResult a = send(SALES, "/institutions/jung/bid-targets", "bid_board", "edit_bid_target", single("target_year", y() + 1, "tag_cd", "NEW"));
        assertEquals(raw(a), 403, status(a));
        assertEquals("APPROVAL_REQUIRED", json(a).path("detail").path("code").asText());
        MvcResult b = send(SALES, "/institutions/jung/bid-targets", "bid_board", "edit_bid_target", single("target_year", y(), "tag_cd", "NEW", "owner_emp_no", LEAD));
        assertEquals(raw(b), 403, status(b));
        assertEquals("APPROVAL_REQUIRED", json(b).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2"));
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=?", SALES, "/institutions/jung/bid-targets") >= 1);
    }

    @Test public void 지난해_목표_구분_고치기는_403_APPROVAL_REQUIRED() throws Exception {
        baseSeed();
        jdbc.update("UPDATE INST_BID_TARGET SET TARGET_YEAR=? WHERE INSTITUTION_ID='jung' AND TARGET_NO=1", y() - 1);   // 시드를 지난해 목표로
        MvcResult r = send(SALES, "/institutions/jung/bid-targets", "bid_board", "change_target_tag", single("target_year", y() - 1, "tag_cd", "RETAIN"));
        assertEquals(raw(r), 403, status(r));
        assertEquals("APPROVAL_REQUIRED", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2"));
    }

    @Test public void 결재_중이면_구분_고치기도_409_CHANGE_PENDING_단건_일괄_모두() throws Exception {
        baseSeed();
        submitFive();
        MvcResult s = send(SALES, "/institutions/jung/bid-targets", "bid_board", "change_target_tag", single("target_year", y(), "tag_cd", "RETAIN_PRIVATE"));   // 072 — REGAIN 은 사용 안 함이라 400 이 먼저 나간다
        assertEquals(409, status(s)); assertEquals("CHANGE_PENDING", json(s).path("detail").path("code").asText());
        MvcResult b = send(SALES, "/bid-targets/changes", "bid_board", "save_target_values",
                req(null, item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", y(), "tag_cd", "RETAIN_PRIVATE")));
        assertEquals(409, status(b)); assertEquals("CHANGE_PENDING", json(b).path("detail").path("code").asText());
        assertEquals(1, json(b).path("detail").path("item_no").asInt());
    }

    @Test public void 일괄_구분_메모만은_사유_없이_바로_save_target_values() throws Exception {
        baseSeed();
        final int Y = y();
        MvcResult r = send(SALES, "/bid-targets/changes", "bid_board", "save_target_values",
                req(null, item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "RETAIN"),
                        item("jungnang", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "NEW", "memo", "메모")));
        assertEquals(raw(r), 200, status(r));
        assertEquals("DIRECT", json(r).path("mode").asText());
        assertEquals("VALUE_EDIT", json(r).path("direct_basis").asText());
        assertEquals(2, json(r).path("applied").asInt());
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));
        assertEquals(2, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE REV_NO=2 AND BUTTON_ID='save_target_values' AND UI_VALID=1 AND APPROVAL_REQ_ID IS NULL"));
        assertEquals("bid-target change mode=direct n=2 basis=value",
                jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='POST' ORDER BY LOG_ID DESC", String.class).get(0));
    }

    @Test public void 일괄_섞임은_사유_없으면_400_있으면_결재() throws Exception {
        baseSeed();
        final int Y = y();
        Map<String, Object> e = item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "RETAIN");
        Map<String, Object> c = item("jungnang", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED");
        assertEquals(400, status(change(SALES, req(null, e, c))));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));
        MvcResult r = change(SALES, req("정리", e, c));
        assertEquals(raw(r), 200, status(r));
        assertEquals("APPROVAL", json(r).path("mode").asText());
    }

    @Test public void 일괄_연도_변경_EDIT는_사유_없으면_400() throws Exception {
        baseSeed();
        MvcResult r = change(SALES, req(null, item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", y() + 1, "tag_cd", "NEW")));
        assertEquals(raw(r), 400, status(r));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE REV_NO=2"));
    }

    // ---- NEXT 114 · 063 — '금고 방식'(TARGET_AIM_RANK) : 고르기·바꾸기·지우기는 구분처럼 결재 없이 바로 + REV 이력 ----

    private static final String AIM_BTN = "set_target_aim_rank";
    private MvcResult aimSingle(String emp, String inst, Object... kv) throws Exception {
        return send(emp, "/institutions/" + inst + "/bid-targets", "bid_board", AIM_BTN, single(kv));
    }
    private String lastPostDetail() {
        return jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='POST' ORDER BY LOG_ID DESC", String.class).get(0);
    }

    @Test public void 금고_방식_고르기_바꾸기_지우기는_결재_없이_201_이력과_접근기록에는_종류만() throws Exception {
        baseSeed();
        final int Y = y();
        MvcResult r1 = aimSingle(SALES, "jung", "target_year", Y, "tag_cd", "NEW", "aim_rank_cd", "FIRST");
        assertEquals(raw(r1), 201, status(r1));
        assertEquals("VALUE_EDIT", json(r1).path("direct_basis").asText());
        assertEquals("FIRST", json(r1).path("aim_edit").asText());
        assertEquals("1금고", json(r1).path("item").path("aim_rank_name").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND TARGET_NO=1 AND REV_NO=2 AND AIM_RANK_CD='FIRST'"
                + " AND BUTTON_ID='set_target_aim_rank' AND UI_VALID=1 AND APPROVAL_REQ_ID IS NULL AND EDITOR_EMP_NO=?", SALES));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST"));
        assertEquals("bid-target save no=1 rev=2 basis=value aim=first", lastPostDetail());
        MvcResult r2 = aimSingle(SALES, "jung", "base_rev_no", 2, "target_year", Y, "tag_cd", "NEW", "aim_rank_cd", "SECOND");   // 바꾸기
        assertEquals(raw(r2), 201, status(r2));
        assertEquals("bid-target save no=1 rev=3 basis=value aim=change", lastPostDetail());
        MvcResult r3 = aimSingle(SALES, "jung", "base_rev_no", 3, "target_year", Y, "tag_cd", "NEW", "aim_rank_cd", "");            // 지우기
        assertEquals(raw(r3), 201, status(r3));
        assertEquals("bid-target save no=1 rev=4 basis=value aim=clear", lastPostDetail());
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=4 AND AIM_RANK_CD IS NULL"));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST"));
        assertEquals(400, status(aimSingle(SALES, "jung", "base_rev_no", 4, "target_year", Y, "tag_cd", "NEW", "aim_rank_cd", "THIRD")));   // 코드표 밖
    }

    @Test public void 일괄_금고_방식도_사유_없이_바로_set_target_aim_rank() throws Exception {
        baseSeed();
        MvcResult r = send(SALES, "/bid-targets/changes", "bid_board", AIM_BTN,
                req(null, item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", y(), "tag_cd", "NEW", "aim_rank_cd", "SINGLE")));
        assertEquals(raw(r), 200, status(r));
        assertEquals("DIRECT", json(r).path("mode").asText());
        assertEquals("VALUE_EDIT", json(r).path("direct_basis").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2 AND AIM_RANK_CD='SINGLE'"
                + " AND BUTTON_ID='set_target_aim_rank' AND UI_VALID=1 AND APPROVAL_REQ_ID IS NULL"));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));
        assertEquals("bid-target change mode=direct n=1 basis=value aim=1", lastPostDetail());
    }

    @Test public void 목표로_처음_넣을_때_금고_방식이_있으면_400_단건_일괄() throws Exception {
        final int Y = y();
        Map<String, Object> b = new LinkedHashMap<String, Object>();
        b.put("target_year", Y); b.put("tag_cd", "NEW"); b.put("aim_rank_cd", "FIRST");
        MvcResult s = send(HEAD, "/institutions/jongno/bid-targets", "bid_board", "add_bid_target", b);   // 영업부장이어도(역할과 무관)
        assertEquals(raw(s), 400, status(s));
        MvcResult t = send(SALES, "/institutions/jongno/bid-targets", "bid_board", "add_bid_target", b);   // 팀원도 403 보다 400 이 먼저
        assertEquals(raw(t), 400, status(t));
        MvcResult c = change(HEAD, req("새 목표", item("jongno", "ADD", "tag_cd", "NEW", "target_year", Y, "aim_rank_cd", "FIRST")));
        assertEquals(raw(c), 400, status(c));
        assertEquals(1, json(c).path("detail").path("item_no").asInt());
        MvcResult a = change(SALES, req("새 목표", item("jongno", "ADD", "tag_cd", "NEW", "target_year", Y, "aim_rank_cd", "FIRST")));
        assertEquals(raw(a), 400, status(a));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM"));
        // 빈 값("")은 '비움'이라 통과한다
        MvcResult ok = change(HEAD, req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", Y, "aim_rank_cd", "")));
        assertEquals(raw(ok), 200, status(ok));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND REV_NO=1 AND AIM_RANK_CD IS NULL"));
    }

    @Test public void 목표로_넣을_때_구분을_비우면_NULL_영업부장_바로_일괄_결재_승인_모두() throws Exception {
        final int Y = y();
        MvcResult h = change(HEAD, req(null, item("jongno", "ADD", "target_year", Y)));   // 영업부장 바로 — 구분 없음
        assertEquals(raw(h), 200, status(h));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND REV_NO=1 AND TAG_CD IS NULL"));
        MvcResult r = change(SALES, req("새 목표", item("jung", "ADD", "target_year", Y, "tag_cd", "")));   // 팀원 결재 — 빈 값도 구분 없음
        assertEquals(raw(r), 200, status(r));
        assertEquals("APPROVAL", json(r).path("mode").asText());
        long id = json(r).path("request").path("req_id").asLong();
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM WHERE REQ_ID=? AND TAG_CD IS NULL AND AIM_RANK_CD IS NULL", id));
        assertTrue(json(r).path("request").path("target_items").get(0).path("tag_name").isNull());
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=1 AND TAG_CD IS NULL AND APPROVAL_REQ_ID=?", id));
        JsonNode items = json(getAs(SALES, "/bid-targets")).path("items");
        boolean found = false;
        for (JsonNode n : items) if ("jung".equals(n.path("institution_id").asText())) { found = true; assertTrue(n.path("tag_cd").isNull()); }
        assertTrue(found);
    }

    @Test public void 결재_EDIT_주_담당_변경을_승인해도_금고_방식은_유지() throws Exception {
        baseSeed();
        final int Y = y();
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='FIRST' WHERE INSTITUTION_ID='jung' AND TARGET_NO=1");
        MvcResult r = change(SALES, req("담당 변경", item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "NEW", "owner_emp_no", LEAD)));
        assertEquals(raw(r), 200, status(r));
        assertEquals("APPROVAL", json(r).path("mode").asText());
        long id = json(r).path("request").path("req_id").asLong();
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM WHERE REQ_ID=? AND AIM_RANK_CD='FIRST'", id));   // 요청 때 값이 실린다
        JsonNode card = json(r).path("request").path("target_items").get(0);
        assertEquals("1금고", card.path("before").path("aim_rank_name").asText());
        assertEquals("1금고", card.path("aim_rank_name").asText());
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2 AND AIM_RANK_CD='FIRST'"
                + " AND OWNER_EMP_NO=? AND APPROVAL_REQ_ID=?", LEAD, id));
    }

    @Test public void 결재_카드의_TO_WATCH_이후_금고_방식은_이전_값() throws Exception {
        baseSeed();
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='SECOND' WHERE INSTITUTION_ID='mapo' AND TARGET_NO=1");
        MvcResult r = change(SALES, req("관심으로", item("mapo", "TO_WATCH", "target_no", 1, "base_rev_no", 1)));
        assertEquals(raw(r), 200, status(r));
        JsonNode card = json(r).path("request").path("target_items").get(0);
        assertEquals("2금고", card.path("before").path("aim_rank_name").asText());
        assertEquals("2금고", card.path("aim_rank_name").asText());   // '이후'가 비어 보이지 않는다(실제 반영도 그대로 둠)
    }

    @Test public void 지난해_목표의_금고_방식만_고쳐도_403_APPROVAL_REQUIRED() throws Exception {
        baseSeed();
        final int Y = y();
        jdbc.update("UPDATE INST_BID_TARGET SET TARGET_YEAR=? WHERE INSTITUTION_ID='jung' AND TARGET_NO=1", Y - 1);
        MvcResult r = aimSingle(SALES, "jung", "target_year", Y - 1, "tag_cd", "NEW", "aim_rank_cd", "FIRST");
        assertEquals(raw(r), 403, status(r));
        assertEquals("APPROVAL_REQUIRED", json(r).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2"));
        JsonNode items = json(getAs(SALES, "/bid-targets?year=" + (Y - 1))).path("items");
        assertEquals("APPROVAL", items.get(0).path("aim_mode").asText());
    }

    @Test public void 관심_줄에_금고_방식은_400_결재_중이면_409() throws Exception {
        baseSeed();
        MvcResult w = aimSingle(SALES, "nowon", "tag_cd", "NEW", "aim_rank_cd", "FIRST");
        assertEquals(raw(w), 400, status(w));
        submitFive();
        MvcResult p = aimSingle(SALES, "jung", "target_year", y(), "tag_cd", "NEW", "aim_rank_cd", "FIRST");
        assertEquals(raw(p), 409, status(p));
        assertEquals("CHANGE_PENDING", json(p).path("detail").path("code").asText());
    }

    @Test public void 메모와_금고_방식을_보내지_않으면_지금_값을_잇고_빈_문자열이면_지운다() throws Exception {
        baseSeed();
        final int Y = y();
        jdbc.update("UPDATE INST_BID_TARGET SET MEMO='옛 메모', AIM_RANK_CD='FIRST' WHERE INSTITUTION_ID='jung' AND TARGET_NO=1");
        MvcResult r = send(SALES, "/institutions/jung/bid-targets", "bid_board", "change_target_tag", single("target_year", Y, "tag_cd", "RETAIN"));
        assertEquals(raw(r), 201, status(r));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2 AND TAG_CD='RETAIN' AND MEMO='옛 메모' AND AIM_RANK_CD='FIRST'"));
        MvcResult c = send(SALES, "/institutions/jung/bid-targets", "bid_board", "edit_bid_target", single("base_rev_no", 2, "target_year", Y, "tag_cd", "RETAIN", "memo", ""));
        assertEquals(raw(c), 201, status(c));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=3 AND MEMO IS NULL AND AIM_RANK_CD='FIRST'"));
        // 일괄도 같다
        jdbc.update("UPDATE INST_BID_TARGET SET MEMO='옛2', AIM_RANK_CD='SINGLE' WHERE INSTITUTION_ID='jungnang' AND TARGET_NO=1");
        MvcResult b = send(SALES, "/bid-targets/changes", "bid_board", "save_target_values",
                req(null, item("jungnang", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "RETAIN")));
        assertEquals(raw(b), 200, status(b));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jungnang' AND REV_NO=2 AND MEMO='옛2' AND AIM_RANK_CD='SINGLE'"));
    }

    @Test public void 목록에_금고_방식_칸과_모드_코드표() throws Exception {
        baseSeed();
        JsonNode j = json(getAs(SALES, "/bid-targets"));
        JsonNode first = j.path("items").get(0);
        assertTrue(first.has("aim_rank_cd")); assertTrue(first.path("aim_rank_cd").isNull());
        assertTrue(first.path("aim_rank_name").isNull());
        assertEquals("DIRECT", first.path("aim_mode").asText());
        assertEquals(5, j.path("codes").path("aim_ranks").size());
        assertEquals("FIRST", j.path("codes").path("aim_ranks").get(0).path("code").asText());
        assertEquals("1금고", j.path("codes").path("aim_ranks").get(0).path("name").asText());
        assertEquals("주거래", j.path("codes").path("aim_ranks").get(3).path("name").asText());
        assertEquals("기타", j.path("codes").path("aim_ranks").get(4).path("name").asText());
        assertEquals("OTHER", j.path("codes").path("aim_ranks").get(4).path("code").asText());
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='SINGLE' WHERE INSTITUTION_ID='jung' AND TARGET_NO=1");
        for (JsonNode n : json(getAs(SALES, "/bid-targets")).path("items")) {
            if ("jung".equals(n.path("institution_id").asText())) assertEquals("단수금고", n.path("aim_rank_name").asText());
        }
        JsonNode d = json(getAs(DESIGNER, "/bid-targets")).path("items").get(0);
        assertTrue(d.path("aim_mode").isNull());   // 쓰기 자격 없음
    }

    @Test public void 목표를_관심으로_옮겼다_돌아와도_금고_방식을_이어받는다() throws Exception {
        baseSeed();
        final int Y = y();
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='MAIN_BANK' WHERE INSTITUTION_ID='jung' AND TARGET_NO=1");
        Map<String, Object> toWatch = new LinkedHashMap<String, Object>(); toWatch.put("base_rev_no", 1); toWatch.put("to_kind_cd", "WATCH");
        MvcResult w = send(HEAD, "/institutions/jung/bid-targets/1/move", "bid_board", "move_to_watch", toWatch);
        assertEquals(raw(w), 201, status(w));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2 AND KIND_CD='WATCH' AND AIM_RANK_CD='MAIN_BANK'"));
        Map<String, Object> toGoal = new LinkedHashMap<String, Object>(); toGoal.put("base_rev_no", 2); toGoal.put("to_kind_cd", "GOAL"); toGoal.put("target_year", Y);
        MvcResult g = send(HEAD, "/institutions/jung/bid-targets/1/move", "bid_board", "move_to_goal", toGoal);
        assertEquals(raw(g), 201, status(g));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=3 AND KIND_CD='GOAL' AND AIM_RANK_CD='MAIN_BANK'"));
    }

    @Test public void 결재로_승인된_TO_WATCH_TO_GOAL도_금고_방식을_이어받는다() throws Exception {
        baseSeed();
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='SECOND' WHERE INSTITUTION_ID='mapo' AND TARGET_NO=1");    // 목표 → 관심
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='SINGLE' WHERE INSTITUTION_ID='nowon' AND TARGET_NO=1");   // 관심 → 목표(옮겨 오며 이어받은 값을 흉내)
        long id = submitFive();
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='mapo' AND REV_NO=2 AND KIND_CD='WATCH'"
                + " AND AIM_RANK_CD='SECOND' AND APPROVAL_REQ_ID=?", id));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='nowon' AND REV_NO=2 AND KIND_CD='GOAL'"
                + " AND AIM_RANK_CD='SINGLE' AND APPROVAL_REQ_ID=?", id));
    }

    @Test public void 자동_이월은_관심_이월만_금고_방식을_이어받는다() throws Exception {
        final int Y = y();
        target("jongno", 1, 1, "SAVE", "GOAL", Y - 1, null);   // 약정 없음(미달성) → 이월 없음
        target("mapo", 1, 1, "SAVE", "GOAL", Y - 1, null);
        line("mapo", 1, "B03", Y + "-01-01");                  // 다른 은행 약정 → 관심으로 이월
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='FIRST' WHERE INSTITUTION_ID='jongno' AND TARGET_NO=1");
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='SECOND' WHERE INSTITUTION_ID='mapo' AND TARGET_NO=1");
        MvcResult c = send(SALES, "/bid-targets/carry", "bid_board", "carry_targets", null);
        assertEquals(raw(c), 200, status(c));
        assertEquals(1, json(c).path("carried").asInt());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND TARGET_NO=2"));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='mapo' AND TARGET_NO=2 AND REV_NO=1"
                + " AND ACTION_CD='CARRY' AND KIND_CD='WATCH' AND AIM_RANK_CD='SECOND'"));
    }

    @Test public void 결재_카드에_금고_방식_바뀜이_이전_이후로_실리고_승인되면_반영된다() throws Exception {
        baseSeed();
        final int Y = y();
        jdbc.update("UPDATE INST_BID_TARGET SET AIM_RANK_CD='FIRST' WHERE INSTITUTION_ID='jung' AND TARGET_NO=1");
        MvcResult r = change(SALES, req("담당과 금고 방식 변경",
                item("jung", "EDIT", "target_no", 1, "base_rev_no", 1, "target_year", Y, "tag_cd", "NEW", "owner_emp_no", LEAD, "aim_rank_cd", "SECOND")));
        assertEquals(raw(r), 200, status(r));
        assertEquals("APPROVAL", json(r).path("mode").asText());   // 주 담당이 섞였으니 결재
        long id = json(r).path("request").path("req_id").asLong();
        JsonNode card = json(r).path("request").path("target_items").get(0);
        assertEquals("FIRST", card.path("before").path("aim_rank_cd").asText());
        assertEquals("1금고", card.path("before").path("aim_rank_name").asText());
        assertEquals("SECOND", card.path("aim_rank_cd").asText());
        assertEquals("2금고", card.path("aim_rank_name").asText());
        assertEquals(200, status(decide(LEAD, id, "APPROVE", null)));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2 AND AIM_RANK_CD='SECOND'"
                + " AND OWNER_EMP_NO=? AND APPROVAL_REQ_ID=?", LEAD, id));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='APPROVE'", id));   // 누가 승인했는지 감사 행(기존 경로 그대로)
    }

    @Test public void 코드표_금고_방식_이름은_4자_이하_92px_칸_가정() throws Exception {
        baseSeed();
        JsonNode names = json(getAs(SALES, "/bid-targets")).path("codes").path("aim_ranks");
        assertEquals(5, names.size());
        for (JsonNode n : names) {
            String nm = n.path("name").asText();
            assertTrue(nm, nm.codePointCount(0, nm.length()) <= 4);   // 서버는 길이를 제한하지 않는다 — 시드가 4자 이하임을 고정(화면 칸 폭 가정)
        }
    }

    @Test public void 디자이너는_구분_고치기_403_목록의_value_edit_mode() throws Exception {
        baseSeed();
        MvcResult d = send(DESIGNER, "/institutions/jung/bid-targets", "bid_board", "change_target_tag", single("target_year", y(), "tag_cd", "RETAIN"));
        assertEquals(403, status(d));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND REV_NO=2"));
        assertEquals("DIRECT", json(getAs(SALES, "/bid-targets")).path("value_edit_mode").asText());
        assertTrue(json(getAs(DESIGNER, "/bid-targets")).path("value_edit_mode").isNull());
    }

    @Test public void 팀장_상신은_영업부장_결재_부장은_바로_반영() throws Exception {
        userPerm(HEAD, "map", 1, 1);
        final int Y = y();
        MvcResult r = change(LEAD, req("팀장 요청", item("jongno", "ADD", "tag_cd", "NEW", "target_year", Y)));
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        assertEquals(HEAD, json(r).path("request").path("steps").get(0).path("approver_emp_no").asText());
        assertEquals(403, status(decide(LEAD2, id, "APPROVE", null)));
        assertEquals(200, status(decide(HEAD, id, "APPROVE", null)));
        MvcResult direct = change(HEAD, req(null, item("jung", "ADD", "tag_cd", "NEW", "target_year", Y)));
        assertEquals(raw(direct), 200, status(direct));
        assertEquals("DIRECT", json(direct).path("mode").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jung' AND BUTTON_ID='submit_target_change' AND EDITOR_EMP_NO=?", HEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"));   // 부장 바로 반영은 요청을 만들지 않는다
    }

    @Test public void 전산_관리자는_목표_변경_요청을_취소할_수_없다() throws Exception {
        baseSeed();
        long id = submitFive();
        assertEquals(403, status(cancelReq(IT, id)));
        assertEquals("PENDING", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID=?", String.class, id));
    }

    @Test public void 결재선_밖_영업부장은_반려와_취소만_할_수_있다() throws Exception {
        final int Y = y();
        target("mapo", 1, 1, "SAVE", "GOAL", Y, null);
        MvcResult r1 = change(SALES, req("보류 시험", item("jongno", "ADD", "tag_cd", "NEW", "target_year", Y)));
        long id1 = json(r1).path("request").path("req_id").asLong();
        MvcResult r2 = change(SALES, req("취소 시험", item("mapo", "ADD", "tag_cd", "NEW", "target_year", Y + 1)));
        long id2 = json(r2).path("request").path("req_id").asLong();
        boolean inInbox = false;
        for (JsonNode it : json(getAs(HEAD2, "/approval-requests?box=inbox")).path("items")) if (it.path("req_id").asLong() == id1) inInbox = true;
        assertTrue(inInbox);
        assertEquals(403, status(decide(HEAD2, id2, "APPROVE", null)));
        MvcResult rej = decide(HEAD2, id1, "REJECT", "보류");
        assertEquals(raw(rej), 200, status(rej));
        assertEquals("REJECTED", json(rej).path("status").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='REJECT' AND ACTOR_BASIS='HEAD' AND ACTOR_EMP_NO=?", id1, HEAD2));
        MvcResult c = cancelReq(HEAD2, id2);
        assertEquals(raw(c), 200, status(c));
        assertEquals("영업부장이 취소", json(c).path("result_note").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='CANCEL' AND ACTOR_BASIS='HEAD'", id2));
        // 반려·취소 뒤 같은 기관 다시 요청
        assertEquals(200, status(change(SALES, req("다시", item("jongno", "ADD", "tag_cd", "NEW", "target_year", Y)))));
    }

    @Test public void 요청자_본인_취소는_REQUESTER_근거() throws Exception {
        baseSeed();
        long id = submitFive();
        assertEquals(200, status(cancelReq(SALES, id)));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='CANCEL' AND ACTOR_BASIS='REQUESTER'", id));
    }

    @Test public void 자동_이월과_자동_취소() throws Exception {
        final int Y = y();
        target("jongno", 1, 1, "SAVE", "GOAL", Y - 1, null);   // 미달성 — 이월 없음(11-26)
        target("jung", 1, 1, "SAVE", "GOAL", Y - 1, null);
        line("jung", 1, "B02", Y + "-01-01");
        target("mapo", 1, 1, "SAVE", "GOAL", Y - 1, null);
        line("mapo", 1, "B03", Y + "-01-01");
        target("nowon", 1, 1, "SAVE", "GOAL", Y - 1, null);
        target("nowon", 2, 1, "SAVE", "GOAL", Y, null);
        assertEquals(1, json(getAs(SALES, "/bid-targets")).path("carry_due").asInt());   // mapo 하나
        assertEquals(0, json(getAs(DESIGNER, "/bid-targets")).path("carry_due").asInt());
        MvcResult c = send(SALES, "/bid-targets/carry", "bid_board", "carry_targets", null);
        assertEquals(raw(c), 200, status(c));
        assertEquals(1, json(c).path("carried").asInt()); assertEquals(0, json(c).path("revoked").asInt());
        assertEquals("bid-target carry carried=1 revoked=0 skipped=0",
                jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='POST' ORDER BY LOG_ID DESC", String.class).get(0));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND TARGET_NO=2"));   // 미달성 → 다음 해 목표 없음
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='mapo' AND TARGET_NO=2 AND KIND_CD='WATCH'"
                + " AND TARGET_YEAR IS NULL AND ACTION_CD='CARRY' AND CARRY_BASIS_CD='FAIL' AND WATCH_EMP_NO='3918264' AND BUTTON_ID='carry_targets'"));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID IN ('jung') AND TARGET_NO=2"));
        MvcResult again = send(SALES, "/bid-targets/carry", "bid_board", "carry_targets", null);
        assertEquals(0, json(again).path("carried").asInt());
        // 판정이 바뀌면(국민은행 약정 등록 — 같은 시작일·더 큰 번호가 이긴다) 손 안 탄 관심 이월을 거둔다
        line("mapo", 2, "B02", Y + "-01-01");
        assertEquals(1, json(getAs(SALES, "/bid-targets")).path("carry_due").asInt());
        MvcResult rv = send(SALES, "/bid-targets/carry", "bid_board", "carry_targets", null);
        assertEquals(1, json(rv).path("revoked").asInt()); assertEquals(0, json(rv).path("carried").asInt());
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='mapo' AND TARGET_NO=2 AND REV_NO=2"
                + " AND ACTION_CD='CANCEL' AND CANCEL_REASON_CD='CARRY_REVOKED'"));
        assertEquals(0, json(getAs(SALES, "/bid-targets")).path("carry_due").asInt());
    }

    @Test public void 결재_중인_기관은_이월을_건너뛴다() throws Exception {
        final int Y = y();
        target("jongno", 1, 1, "SAVE", "GOAL", Y - 1, null);
        line("jongno", 1, "B03", Y + "-01-01");   // 결재가 없으면 관심 이월 후보(미달성 이월은 11-26 폐지)
        target("jung", 1, 1, "SAVE", "GOAL", Y, null);
        MvcResult r = change(SALES, req("대기", item("jongno", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")));
        assertEquals(raw(r), 200, status(r));
        assertEquals(0, json(getAs(SALES, "/bid-targets")).path("carry_due").asInt());
        MvcResult c = send(SALES, "/bid-targets/carry", "bid_board", "carry_targets", null);
        assertEquals(0, json(c).path("carried").asInt());
    }

    @Test public void 이월을_끄면_409_CARRY_DISABLED_디자이너는_403() throws Exception {
        settings.setCarryEnabled(false);
        MvcResult c = send(SALES, "/bid-targets/carry", "bid_board", "carry_targets", null);
        assertEquals(409, status(c)); assertEquals("CARRY_DISABLED", json(c).path("detail").path("code").asText());
        assertEquals(403, status(send(DESIGNER, "/bid-targets/carry", "bid_board", "carry_targets", null)));
    }

    @Test public void 결재_스위치를_끄면_영업팀원도_바로_쓴다() throws Exception {
        settings.setApprovalRequired(false);
        Map<String, Object> goal = new LinkedHashMap<String, Object>();
        goal.put("target_year", y()); goal.put("tag_cd", "NEW");
        assertEquals(201, status(send(SALES, "/institutions/jongno/bid-targets", "bid_board", "add_bid_target", goal)));
    }

    @Test public void 협약_개시일_저장_검증_판정_기준일() throws Exception {
        final int Y = y();
        final String D = Y + "-03-01";
        target("jongno", 1, 1, "SAVE", "GOAL", Y - 1, null);
        Map<String, Object> b = new LinkedHashMap<String, Object>();
        b.put("target_year", Y - 1); b.put("term_start", D); b.put("base_rev_no", 0);
        MvcResult r = send(SALES, "/institutions/jongno/bid-terms", "bid_board", "set_term_start", b);
        assertEquals(raw(r), 201, status(r));
        assertEquals("bid-target term rev=1", jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='POST' ORDER BY LOG_ID DESC", String.class).get(0));
        // 약정 없음(미달성)은 이월 후보가 아니다(11-26)
        assertEquals(0, json(getAs(SALES, "/bid-targets")).path("carry_due").asInt());
        // 같은 날 시작 다른 은행 약정 = 개시일 전이면 보류, 뒤이면 관심 이월 후보
        line("jongno", 1, "B03", D);
        boolean due = !LocalDate.parse(Times.todayKst()).isBefore(LocalDate.parse(D));
        assertEquals(due ? 1 : 0, json(getAs(SALES, "/bid-targets")).path("carry_due").asInt());
        // 같은 날 시작 국민은행 약정(번호 큰 쪽이 이김) = 그 목표 연도 달성 → 이월 없음
        line("jongno", 2, "B02", D);
        assertEquals(0, json(getAs(SALES, "/bid-targets")).path("carry_due").asInt());
        MvcResult list = getAs(DESIGNER, "/bid-targets?year=" + (Y - 1));
        JsonNode it = json(list).path("items").get(0);
        assertEquals(D, it.path("term_start").asText());
        assertEquals(D, it.path("judge_from").asText());
        assertFalse(it.path("judge_from_assumed").asBoolean());
        assertFalse(raw(list).contains(SALES));
        // 검증
        b.put("term_start", "2030/03/01");
        assertEquals(400, status(send(SALES, "/institutions/jongno/bid-terms", "bid_board", "set_term_start", b)));
        b.put("term_start", (Y + 1) + "-01-01"); b.put("base_rev_no", 1);
        assertEquals(400, status(send(SALES, "/institutions/jongno/bid-terms", "bid_board", "set_term_start", b)));
        b.put("term_start", D); b.put("base_rev_no", 5);
        MvcResult stale = send(SALES, "/institutions/jongno/bid-terms", "bid_board", "set_term_start", b);
        assertEquals(409, status(stale)); assertEquals("STALE", json(stale).path("detail").path("code").asText());
        b.put("base_rev_no", 1);
        MvcResult same = send(SALES, "/institutions/jongno/bid-terms", "bid_board", "set_term_start", b);
        assertEquals(200, status(same)); assertEquals("NO_CHANGE", json(same).path("code").asText());
        b.put("term_start", "");
        assertEquals(201, status(send(SALES, "/institutions/jongno/bid-terms", "bid_board", "set_term_start", b)));
        assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TERM WHERE INSTITUTION_ID='jongno' AND REV_NO=2 AND ACTION_CD='CANCEL' AND TERM_START IS NULL"));
        assertEquals(403, status(send(DESIGNER, "/institutions/jongno/bid-terms", "bid_board", "set_term_start", b)));
        Map<String, Object> noYear = new LinkedHashMap<String, Object>();
        noYear.put("term_start", D);
        assertEquals(400, status(send(SALES, "/institutions/jongno/bid-terms", "bid_board", "set_term_start", noYear)));
    }

    @Test public void 일괄_본문_40KB는_413() throws Exception {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 40000; i++) sb.append('가');
        MvcResult r = change(SALES, req(sb.toString(), item("jongno", "ADD", "tag_cd", "NEW")));
        assertEquals(413, status(r));
        assertEquals("BODY_TOO_LARGE", json(r).path("detail").path("code").asText());
    }

    /** 061 security 중-1 — 남의 관심 기록은 REV 가 틀려도 STALE(latest 에 남의 이름)이 아니라 403 이고 latest 가 없다. 승인 쪽(replan)도 같은 검사. */
    @Test public void 남의_관심에_TO_GOAL은_틀린_REV여도_403_NOT_WATCH_OWNER_latest_없음() throws Exception {
        baseSeed();   // nowon 관심 = 1대리(SALES) 것
        final int Y = y();
        MvcResult bad = change(LEAD, req("남의 관심", item("nowon", "TO_GOAL", "target_no", 1, "base_rev_no", 9, "target_year", Y + 1)));
        assertEquals(raw(bad), 403, status(bad));
        assertEquals("NOT_WATCH_OWNER", json(bad).path("detail").path("code").asText());
        assertTrue(json(bad).path("detail").path("latest").isNull());
        assertFalse(raw(bad).contains("1대리"));
        MvcResult ok = change(LEAD, req("남의 관심", item("nowon", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", Y + 1)));
        assertEquals(403, status(ok));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ITEM"));
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=?", LEAD, "/bid-targets/changes") >= 1);
        // 주인은 같은 요청이 통과한다(결재 요청 200)
        assertEquals(200, status(change(SALES, req("내 관심", item("nowon", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", Y + 1)))));
    }

    /** 061 security 하-1 — 결재 중인 항목의 바로 그 관심 기록을 ♥ 로 끄면 409 CHANGE_PENDING(승인 때 ITEM_CHANGED 로 요청이 끼어 남지 않게). */
    @Test public void 결재_중인_관심을_하트로_끄면_409_CHANGE_PENDING() throws Exception {
        baseSeed();
        final int Y = y();
        assertEquals(200, status(change(SALES, req("관심을 목표로", item("nowon", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", Y + 1)))));
        MvcResult off = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/institutions/nowon/my-watch")
                .header(Actor.HEADER, SALES).header("X-Screen-Id", "map_popover").header("X-Button-Id", "toggle_watch_heart")).andReturn();
        assertEquals(raw(off), 409, status(off));
        assertEquals("CHANGE_PENDING", json(off).path("detail").path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='nowon' AND REV_NO=2"));
    }

    /** NEXT 117 P3-a — 내가 올린 TO_WATCH 결재가 진행 중이면 같은 기관 ♥ 켬은 409 CHANGE_PENDING(승인 때 ALREADY_WATCH 로 막히지 않게). */
    @Test public void 내_TO_WATCH_결재_중_하트_켬은_409_CHANGE_PENDING() throws Exception {
        baseSeed();
        assertEquals(200, status(change(SALES, req("목표를 관심으로", item("mapo", "TO_WATCH", "target_no", 1, "base_rev_no", 1)))));
        MvcResult on = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/institutions/mapo/my-watch")
                .header(Actor.HEADER, SALES).header("X-Screen-Id", "map_popover").header("X-Button-Id", "toggle_watch_heart")).andReturn();
        assertEquals(raw(on), 409, status(on));
        assertEquals("CHANGE_PENDING", json(on).path("detail").path("code").asText());
    }

    /** NEXT 117 시험 공백 1 — TO_WATCH 승인 결과의 관심 주인은 요청자(결재자 아님). */
    @Test public void TO_WATCH_승인_관심_주인은_요청자() throws Exception {
        baseSeed();
        MvcResult r = change(SALES, req("목표를 관심으로", item("mapo", "TO_WATCH", "target_no", 1, "base_rev_no", 1)));
        assertEquals(raw(r), 200, status(r));
        long id = json(r).path("request").path("req_id").asLong();
        MvcResult d = decide(LEAD, id, "APPROVE", null);
        assertEquals(raw(d), 200, status(d));
        assertEquals(SALES, jdbc.queryForObject("SELECT WATCH_EMP_NO FROM INST_BID_TARGET WHERE INSTITUTION_ID='mapo' AND TARGET_NO=1 AND REV_NO=2"
                + " AND ACTION_CD='MOVE' AND KIND_CD='WATCH'", String.class));
    }

    // ===== NEXT 140 — 시연 '결재 건너뛰기'(skip_approval) S1~S14 =====

    private static final String SKIP_BTN = "submit_target_change_skip";
    private MvcResult skip(String emp, Map<String, Object> body) throws Exception {
        body.put("skip_approval", true);
        return send(emp, "/bid-targets/changes", "map_popover", SKIP_BTN, body);
    }
    private int reqRows() { return count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='TARGET_CHANGE'"); }
    private JsonNode itemOf(MvcResult list, String inst) throws Exception {
        for (JsonNode it : json(list).path("items")) if (inst.equals(it.path("institution_id").asText())) return it;
        return null;
    }
    @SuppressWarnings("unchecked")
    private long skipAddSales() throws Exception {
        MvcResult r = skip(SALES, req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
        assertEquals(raw(r), 200, status(r));
        return json(r).path("request").path("req_id").asLong();
    }

    @Test @SuppressWarnings("unchecked")
    public void S1_스위치_끔이면_403_APPROVAL_SKIP_OFF_행_변화_없음_DENIED_기록() throws Exception {
        settings.setApprovalSkip(false);
        try {
            int reqs = count("SELECT COUNT(*) FROM APPROVAL_REQUEST"), tg = count("SELECT COUNT(*) FROM INST_BID_TARGET");
            MvcResult r = skip(SALES, req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
            assertEquals(raw(r), 403, status(r));
            assertEquals("APPROVAL_SKIP_OFF", code(r));
            assertEquals(reqs, count("SELECT COUNT(*) FROM APPROVAL_REQUEST"));
            assertEquals(tg, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
            assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=?", SALES, "/bid-targets/changes") >= 1);
        } finally { settings.setApprovalSkip(false); }
    }

    @Test
    public void S2_S3_영업_ADD_건너뛰기는_AUTO_승인_결재자_이름_기록_시연_표시_감사_2행() throws Exception {
        settings.setApprovalSkip(true);
        try {
            MvcResult r = skip(SALES, req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
            assertEquals(raw(r), 200, status(r));
            assertEquals("AUTO", json(r).path("mode").asText());
            assertTrue(json(r).path("approval_skip").asBoolean());
            assertEquals(1, json(r).path("applied").asInt());
            long id = json(r).path("request").path("req_id").asLong();
            assertEquals("APPROVED", jdbc.queryForObject("SELECT STATUS FROM APPROVAL_REQUEST WHERE REQ_ID=?", String.class, id));
            assertTrue(jdbc.queryForObject("SELECT TITLE FROM APPROVAL_REQUEST WHERE REQ_ID=?", String.class, id).startsWith("[시연 자동 승인] "));
            assertEquals(LEAD, jdbc.queryForObject("SELECT APPROVER_EMP_NO FROM APPROVAL_STEP WHERE REQ_ID=?", String.class, id));
            assertEquals(LEAD, jdbc.queryForObject("SELECT ACTED_BY FROM APPROVAL_STEP WHERE REQ_ID=?", String.class, id));   // 12-07 — 처리자 = 실제 결재자
            assertEquals(0, count("SELECT ACTED_AS_DEPUTY FROM APPROVAL_STEP WHERE REQ_ID=?", id));
            assertTrue(jdbc.queryForObject("SELECT COMMENT_TEXT FROM APPROVAL_STEP WHERE REQ_ID=?", String.class, id).contains("시연 자동 승인 — 결재 건너뛰기로 처리했습니다"));
            // S3 — 목표 행·감사 2행
            assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='jongno' AND KIND_CD='GOAL' AND EDITOR_EMP_NO=? AND APPROVAL_REQ_ID=?", LEAD, id));
            assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='SUBMIT' AND ACTOR_BASIS='REQUESTER' AND ACTOR_EMP_NO=?"
                    + " AND SCREEN_ID='map_popover' AND BUTTON_ID=? AND UI_VALID=1", id, SALES, SKIP_BTN));
            assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='APPROVE' AND ACTOR_BASIS='DEMO_SKIP' AND ACTOR_EMP_NO=? AND EMP_VERIFIED=0"
                    + " AND SCREEN_ID='map_popover' AND BUTTON_ID=? AND UI_VALID=1", id, LEAD, SKIP_BTN));
            assertEquals(2, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=?", id));
            // S4 — 접근 이력
            String d = lastPostDetail();
            assertTrue(d, d.contains("mode=auto") && d.contains("skip=1") && d.contains("req="));
            assertFalse(d, d.contains(SALES));
        } finally { settings.setApprovalSkip(false); }
    }

    @Test
    public void S5_영업팀장_건너뛰기는_결재자_부장_처리자_부장() throws Exception {
        settings.setApprovalSkip(true);
        try {
            MvcResult r = skip(LEAD, req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
            assertEquals(raw(r), 200, status(r));
            assertEquals("AUTO", json(r).path("mode").asText());
            long id = json(r).path("request").path("req_id").asLong();
            assertEquals(HEAD, jdbc.queryForObject("SELECT APPROVER_EMP_NO FROM APPROVAL_STEP WHERE REQ_ID=?", String.class, id));
            assertEquals(HEAD, jdbc.queryForObject("SELECT ACTED_BY FROM APPROVAL_STEP WHERE REQ_ID=?", String.class, id));
        } finally { settings.setApprovalSkip(false); }
    }

    @Test
    public void S6_영업부장은_400_APPROVAL_SKIP_NOT_NEEDED_행_변화_없음() throws Exception {
        settings.setApprovalSkip(true);
        try {
            int tg = count("SELECT COUNT(*) FROM INST_BID_TARGET");
            MvcResult r = skip(HEAD, req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
            assertEquals(raw(r), 400, status(r));
            assertEquals("APPROVAL_SKIP_NOT_NEEDED", code(r));
            assertEquals(0, reqRows());
            assertEquals(tg, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
        } finally { settings.setApprovalSkip(false); }
    }

    @Test
    public void S7_ADD_TO_GOAL_밖_동작이_섞이면_400_APPROVAL_SKIP_OPS_item_no() throws Exception {
        baseSeed();
        settings.setApprovalSkip(true);
        try {
            int tg = count("SELECT COUNT(*) FROM INST_BID_TARGET");
            MvcResult r = skip(SALES, req(null,
                    item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1),
                    item("jungnang", "CANCEL", "target_no", 1, "base_rev_no", 1, "cancel_reason_cd", "DROPPED")));
            assertEquals(raw(r), 400, status(r));
            assertEquals("APPROVAL_SKIP_OPS", code(r));
            assertEquals(2, json(r).path("detail").path("item_no").asInt());
            assertEquals(0, reqRows());
            assertEquals(tg, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
        } finally { settings.setApprovalSkip(false); }
    }

    @Test
    public void S8_관심_TO_GOAL_건너뛰기는_AUTO_MOVE_GOAL_행() throws Exception {
        baseSeed();
        settings.setApprovalSkip(true);
        try {
            MvcResult r = skip(SALES, req(null, item("nowon", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", y() + 1)));
            assertEquals(raw(r), 200, status(r));
            assertEquals("AUTO", json(r).path("mode").asText());
            long id = json(r).path("request").path("req_id").asLong();
            assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID='nowon' AND TARGET_NO=1 AND REV_NO=2 AND ACTION_CD='MOVE'"
                    + " AND KIND_CD='GOAL' AND APPROVAL_REQ_ID=?", id));
        } finally { settings.setApprovalSkip(false); }
    }

    @Test
    public void S9_S10_신청자_결재함에는_자동_승인_꼬리표_팀장_결재함과_팀장_쪽지는_없고_신청자는_결재결과() throws Exception {
        settings.setApprovalSkip(true);
        try {
            int notes = count("SELECT COUNT(*) FROM NOTIFICATIONS");
            int leadNotes = count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=?", LEAD);
            long id = skipAddSales();
            JsonNode mine = null;
            for (JsonNode it : json(getAs(SALES, "/approval-requests?box=mine")).path("items")) if (it.path("req_id").asLong() == id) mine = it;
            assertNotNull(mine);
            assertTrue(mine.path("auto_approved").asBoolean());
            assertTrue(mine.path("steps").get(0).path("approver_name").asText().contains("시연 자동 승인"));
            assertEquals(LEAD, mine.path("steps").get(0).path("acted_by").asText());
            for (JsonNode it : json(getAs(LEAD, "/approval-requests?box=inbox")).path("items")) assertNotEquals(id, it.path("req_id").asLong());
            assertEquals(notes + 1, count("SELECT COUNT(*) FROM NOTIFICATIONS"));   // 12-11 — 신청자 결재결과 1통
            assertEquals(leadNotes, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=?", LEAD));
            assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=? AND KIND='결재결과' AND CONTENT LIKE '%[시연 자동 승인]%' AND SENDER=(SELECT NAME FROM USERS WHERE EMP_NO=?)", SALES, LEAD));
        } finally { settings.setApprovalSkip(false); }
    }

    @Test
    public void S11_목표_목록은_시연_표시_두_칸을_싣는다_영업만_체크_가능() throws Exception {
        settings.setApprovalSkip(false);
        JsonNode off = json(getAs(SALES, "/bid-targets"));
        assertFalse(off.path("approval_skip_on").asBoolean());
        assertFalse(off.path("approval_skip_available").asBoolean());
        settings.setApprovalSkip(true);
        try {
            JsonNode s = json(getAs(SALES, "/bid-targets"));
            assertTrue(s.path("approval_skip_on").asBoolean());
            assertTrue(s.path("approval_skip_available").asBoolean());
            assertFalse(json(getAs(HEAD, "/bid-targets")).path("approval_skip_available").asBoolean());      // DIRECT
            JsonNode d = json(getAs(DESIGNER, "/bid-targets"));
            assertTrue(d.path("approval_skip_on").asBoolean());
            assertFalse(d.path("approval_skip_available").asBoolean());                                      // 쓰기 자격 없음
        } finally { settings.setApprovalSkip(false); }
    }

    @Test @SuppressWarnings("unchecked")
    public void S12_같은_기관에_결재_중_요청이_있으면_건너뛰기도_409_우회_없음() throws Exception {
        settings.setApprovalSkip(true);
        try {
            MvcResult first = change(SALES, req("먼저 넣기", item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
            assertEquals(raw(first), 200, status(first));
            int reqs = reqRows(), tg = count("SELECT COUNT(*) FROM INST_BID_TARGET");
            MvcResult r = skip(SALES, req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
            assertEquals(raw(r), 409, status(r));
            assertEquals(reqs, reqRows());
            assertEquals(tg, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
        } finally { settings.setApprovalSkip(false); }
    }

    @Test @SuppressWarnings("unchecked")
    public void S13_skip_approval_false_는_지금과_같은_결재_요청_사유_없으면_400() throws Exception {
        settings.setApprovalSkip(true);
        try {
            Map<String, Object> noReason = req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1));
            noReason.put("skip_approval", false);
            MvcResult bad = send(SALES, "/bid-targets/changes", "bid_board", "submit_target_change", noReason);
            assertEquals(raw(bad), 400, status(bad));
            Map<String, Object> ok = req("사유 있음", item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1));
            ok.put("skip_approval", false);
            MvcResult r = send(SALES, "/bid-targets/changes", "bid_board", "submit_target_change", ok);
            assertEquals(raw(r), 200, status(r));
            assertEquals("APPROVAL", json(r).path("mode").asText());
        } finally { settings.setApprovalSkip(false); }
    }

    @Test
    public void S15_건너뛰기여도_결재자를_못_정하면_400_APPROVER_NOT_RESOLVED_행_변화_없음() throws Exception {
        settings.setApprovalSkip(true);
        try {
            jdbc.update("UPDATE USERS SET STATUS='LOCKED' WHERE EMP_NO IN (?,?)", LEAD, LEAD2);   // 영업팀장 활성 0명
            mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"institution_id\":\"nowon\"}").header("X-User-Id", "dave")).andReturn();   // 사용자 캐시 비우기(다른 시험 관례)
            int tg = count("SELECT COUNT(*) FROM INST_BID_TARGET"), reqs = count("SELECT COUNT(*) FROM APPROVAL_REQUEST");
            MvcResult r = skip(SALES, req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
            assertEquals(raw(r), 400, status(r));
            assertEquals("APPROVER_NOT_RESOLVED", code(r));
            assertEquals(reqs, count("SELECT COUNT(*) FROM APPROVAL_REQUEST"));
            assertEquals(0, reqRows());
            assertEquals(tg, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
        } finally { settings.setApprovalSkip(false); }
    }

    @Test
    public void S16_건너뛰기여도_남의_관심_TO_GOAL은_403_NOT_WATCH_OWNER_행_변화_없음() throws Exception {
        baseSeed();   // nowon 관심 = 1대리(SALES) 것
        settings.setApprovalSkip(true);
        try {
            int tg = count("SELECT COUNT(*) FROM INST_BID_TARGET"), reqs = count("SELECT COUNT(*) FROM APPROVAL_REQUEST");
            MvcResult r = skip(LEAD, req(null, item("nowon", "TO_GOAL", "target_no", 1, "base_rev_no", 1, "target_year", y() + 1)));
            assertEquals(raw(r), 403, status(r));
            assertEquals("NOT_WATCH_OWNER", code(r));
            assertEquals(reqs, count("SELECT COUNT(*) FROM APPROVAL_REQUEST"));
            assertEquals(tg, count("SELECT COUNT(*) FROM INST_BID_TARGET"));
        } finally { settings.setApprovalSkip(false); }
    }

    @Test @SuppressWarnings("unchecked")
    public void S14_건너뛰기여도_사유에_개인정보가_있으면_422() throws Exception {
        settings.setApprovalSkip(true);
        try {
            MvcResult r = skip(SALES, req("전화 010-1234-5678", item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
            assertEquals(raw(r), 422, status(r));
            assertFalse(raw(r).contains("1234-5678"));
            assertEquals(0, reqRows());
        } finally { settings.setApprovalSkip(false); }
    }

    /** 사용자 12-07 — 건너뛰기 기록은 실제 결재자 이름, 누른 사람은 SUBMIT 행·접근 이력. */
    @Test
    public void S17_건너뛰기_기록은_결재자_이름_누른_사람은_SUBMIT_행() throws Exception {
        settings.setApprovalSkip(true);
        try {
            MvcResult r = skip(SALES, req(null, item("jongno", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
            assertEquals(raw(r), 200, status(r));
            assertEquals("AUTO", json(r).path("mode").asText());
            long id = json(r).path("request").path("req_id").asLong();
            String leadName = jdbc.queryForObject("SELECT NAME FROM USERS WHERE EMP_NO=?", String.class, LEAD);
            assertEquals(LEAD, jdbc.queryForObject("SELECT ACTED_BY FROM APPROVAL_STEP WHERE REQ_ID=?", String.class, id));
            assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='APPROVE' AND ACTOR_BASIS='DEMO_SKIP'"
                    + " AND ACTOR_EMP_NO=? AND ACTOR_NAME=? AND EMP_VERIFIED=0 AND BUTTON_ID=?", id, LEAD, leadName, SKIP_BTN));
            assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='SUBMIT' AND ACTOR_EMP_NO=?", id, SALES));
            JsonNode req = json(r).path("request");
            assertEquals(leadName, req.path("steps").get(0).path("acted_by_name").asText());
            assertTrue(req.path("auto_approved").asBoolean());
            assertEquals(SALES, jdbc.queryForList("SELECT EMP_NO FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='POST' ORDER BY LOG_ID DESC", String.class).get(0));
            assertFalse(lastPostDetail().contains(LEAD));
        } finally { settings.setApprovalSkip(false); }
    }

    @Test
    public void S18_일반_승인과_구분된다() throws Exception {
        settings.setApprovalSkip(true);
        try {
            MvcResult n = change(SALES, req("일반 상신", item("mapo", "ADD", "tag_cd", "NEW", "target_year", y() + 1)));
            assertEquals(raw(n), 200, status(n));
            long normal = json(n).path("request").path("req_id").asLong();
            MvcResult d = decide(LEAD, normal, "APPROVE", null);
            assertEquals(raw(d), 200, status(d));
            long auto = skipAddSales();
            assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='APPROVE' AND ACTOR_BASIS='LINE'", normal));
            assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACTOR_BASIS='DEMO_SKIP'", normal));
            assertEquals(0, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACTOR_BASIS='LINE'", auto));
            assertEquals(1, count("SELECT COUNT(*) FROM INST_BID_TARGET_REQ_ACT WHERE REQ_ID=? AND ACT_CD='APPROVE' AND ACTOR_BASIS='DEMO_SKIP'", auto));
            for (JsonNode it : json(getAs(SALES, "/approval-requests?box=mine")).path("items")) {
                long rid = it.path("req_id").asLong();
                if (rid == normal) assertFalse(it.path("auto_approved").asBoolean());
                if (rid == auto) assertTrue(it.path("auto_approved").asBoolean());
            }
        } finally { settings.setApprovalSkip(false); }
    }
}
