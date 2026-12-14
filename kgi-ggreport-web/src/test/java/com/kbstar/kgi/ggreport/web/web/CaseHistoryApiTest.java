package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.TaskFiles;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 184 이력 화면 서버 — GET /case-history · GET /case-history/work/{bid}[/download] · 이력 경로로 여는 기관 상세(읽기 전용).
 * 시드(PrepApiTest 와 같음): 영업팀 1대리 3918264·윤서준 3361829(같은 팀), 영업팀장 2과장 5047192(그 팀)·11부부장 5640327(다른 팀), 영업부장 3부장 2674805, 관리자 8203417, 디자이너 7130526.
 * 조직 개편 스위치는 시험 기본값(꺼짐)이다 — 이 경우 영업팀장도 team 범위만(security S1). 켜짐 경로(부서 전체)는 CaseHistoryServiceTest 의 순수 판정으로 본다.
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다. 검증된 신원(actor.isVerified)은 MockMvc 의 remoteUser 로 만든다(Actor.of 가 먼저 본다) —
 * [제안서 작업] 탭 성공 경로(H9~H10b)는 시험 설정 output-root(임시 폴더) 아래에 작업 폴더·파일을 만들고 @After 에서 지운다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class CaseHistoryApiTest {

    private static final String LEAD = "5047192";
    private static final String LEAD2 = "5640327";
    private static final String HEAD = "2674805";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String DESIGNER = "7130526";
    private static final String ADMIN = "8203417";   // 역할은 '전산팀'(시스템 관리자 계정) — 설계상 전산 계열이라 [제안서 작업] 탭만 연다
    private static final String BUDGET = "1857403";  // 예산팀(재무) — 이력 화면 403
    private static final String INST = "nowon";
    private static final String INST2 = "dobong";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    @Autowired private AppProperties properties;
    private final ObjectMapper om = new ObjectMapper();
    private final List<String[]> madeDirs = new ArrayList<String[]>();   // {기관명, task_id} — 시험이 만든 작업 폴더
    private int taskSeq;

    @Before public void 옛_개설_신청_켜기() { openApproval.setForTest(true); }
    @After public void 옛_개설_신청_끄기() { openApproval.setForTest(false); }

    @After
    public void 작업_폴더_정리() {
        for (String[] d : madeDirs) {
            try {
                File dir = TaskFiles.taskDir(properties.getOutputRoot(), d[0], d[1]);
                File[] files = dir.listFiles();
                if (files != null) { for (File f : files) { f.delete(); } }
                dir.delete();
            } catch (RuntimeException ignore) {
                // 준비 단계에서 실패했을 수 있다
            }
        }
        madeDirs.clear();
    }

    @Before
    public void 올해_목표_바탕() {
        TestGoals.seedThisYear(jdbc, INST);
        TestGoals.seedThisYear(jdbc, INST2);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String emp) {
        return emp == null ? b : b.header("X-Emp-No", emp);
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), emp)).andReturn();
    }

    private MvcResult putJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(as(put(path).contentType(MediaType.APPLICATION_JSON).content(body), emp)).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(as(get(path), emp)).andReturn();
    }

    /** 이력 화면이 보내는 머리글(case_history/open)을 달고 연다. */
    private MvcResult histGet(String path, String emp) throws Exception {
        return mockMvc.perform(as(get(path).header("X-Screen-Id", "case_history").header("X-Button-Id", "open"), emp)).andReturn();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private String state(String bid) {
        return jdbc.queryForObject("SELECT STATE_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid);
    }

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private static String arr(String... x) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < x.length; i++) {
            sb.append(i == 0 ? "" : ",").append('"').append(x[i]).append('"');
        }
        return sb.append("]").toString();
    }

    private static String today() {
        return LocalDate.now(ZoneId.of("Asia/Seoul")).toString();
    }

    private String confirm(String emp, String inst) throws Exception {
        MvcResult r = postJson("/preps", emp, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        return json(r).path("bid_case_id").asText();
    }

    /** 확정(1대리) → 개설 신청(윤서준 지명) → 영업팀장 승인. 담당자는 윤서준이다. */
    private String opened(String inst) throws Exception {
        String bid = confirm(MEMBER, inst);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":" + arr(MEMBER2) + "}");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        long req = json(r).path("req_id").asLong();
        MvcResult d = postJson("/approval-requests/" + req + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}");
        assertEquals(text(d), 200, d.getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
        return bid;
    }

    /** 개설 뒤 영업팀장이 중단 — 상태 CANCELLED, 옛 담당 윤서준. */
    private String stopped(String inst) throws Exception {
        String bid = opened(inst);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"가상 중단 사유\"}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("CANCELLED", state(bid));
        return bid;
    }

    /** 단계 체크 한 칸을 직접 넣는다(EventAttendApiTest 와 같은 열 구성). */
    private void mark(String bid, String col, String markCd) throws Exception {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, markCd, today(), MEMBER2, "2026-12-07T00:00:00+09:00");
        flushCache();
    }

    /** 개설 전 종료 건 — 확정만 하고 CANCELLED 로 닫은 뒤 마지막 종료 사건을 event(CANCEL|UNCONFIRM)로 남긴다. */
    private String preOpenClosed(String inst, String event) throws Exception {
        String bid = confirm(MEMBER, inst);
        jdbc.update("UPDATE BID_PREP SET STATE_CD='CANCELLED' WHERE BID_CASE_ID=?", bid);
        jdbc.update("INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, REASON, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)"
                + " VALUES (?, ?, 'CONFIRMED', 'CANCELLED', '가상 사유', ?, 0, ?)", bid, event, MEMBER, "2026-12-14T09:00:00+09:00");
        flushCache();
        return bid;
    }

    private static JsonNode row(JsonNode list, String bid) {
        for (JsonNode r : list.path("rows")) {
            if (bid.equals(r.path("bid_case_id").asText())) { return r; }
        }
        return null;
    }

    /** 사번 칸(emp_no · *_emp_no · emp_nos · *_emp_nos)이 값을 갖고 있으면 그 키 이름을 돌려준다(없으면 null). 빈 배열·null 은 값이 아니다. */
    private static String firstEmpNoKey(JsonNode n) {
        if (n.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = n.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                String k = e.getKey();
                boolean empKey = "emp_no".equals(k) || k.endsWith("_emp_no") || "emp_nos".equals(k) || k.endsWith("_emp_nos");
                JsonNode v = e.getValue();
                boolean hasValue = !v.isNull() && !(v.isContainerNode() && v.size() == 0);
                if (empKey && hasValue) { return k; }
                String inner = firstEmpNoKey(e.getValue());
                if (inner != null) { return inner; }
            }
        } else if (n.isArray()) {
            for (JsonNode c : n) {
                String inner = firstEmpNoKey(c);
                if (inner != null) { return inner; }
            }
        }
        return null;
    }

    private int act(String action, String outcome, String emp) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND OUTCOME=? AND ACTOR_EMP_NO=?", action, outcome, emp);
    }

    // ── 목록·상세(같은 팀 영업) ──────────────────────────────────────

    @Test
    public void H1_H2_같은_팀_영업은_중단_건을_목록과_상세로_읽는다() throws Exception {
        String bid = stopped(INST);
        MvcResult r = histGet("/case-history", MEMBER);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode b = json(r);
        assertEquals("prep", b.path("tab").asText());
        assertEquals("team", b.path("scope").asText());
        assertTrue(b.path("team_resolved").asBoolean());
        JsonNode row = row(b, bid);
        assertNotNull("같은 팀 영업의 목록에 중단 건이 있다", row);
        assertEquals("STOPPED", row.path("result_cd").asText());
        assertEquals("중단", row.path("result_name").asText());
        assertEquals("가상 중단 사유", row.path("reason").asText());
        assertEquals("PREP_STOP", row.path("stop_kind").asText());
        assertEquals(today(), row.path("ended_on").asText());
        assertEquals(Integer.valueOf(LocalDate.now(ZoneId.of("Asia/Seoul")).getYear()), Integer.valueOf(row.path("year").asInt()));
        assertTrue(row.path("assignee_names").size() >= 1);
        assertNull("목록 응답에 사번 칸이 없다", firstEmpNoKey(b));
        assertFalse(text(r), text(r).contains(MEMBER2));

        // H12 — 감사: 요약 1줄(TASK_CD 가 서버가 정규화한 PREP_TEAM) + 실린 건마다 1줄
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HIST_LIST' AND OUTCOME='OK' AND BID_CASE_ID='NONE' AND TASK_CD='PREP_TEAM' AND ACTOR_EMP_NO=?", MEMBER));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HIST_LIST_ROW' AND OUTCOME='OK' AND BID_CASE_ID=? AND STATE_CD='CANCELLED' AND ACTOR_EMP_NO=?", bid, MEMBER));

        // H2 — 이력 경로로만 열린 상세(읽기 전용): 200, 사번 가림, 사유 보임, 감사 TASK_CD=VIEW_HISTORY
        MvcResult d = histGet("/bidcases/" + bid + "/prep", MEMBER);
        assertEquals(text(d), 200, d.getResponse().getStatus());
        assertEquals("CASE_HISTORY", json(d).path("view_basis").asText());
        assertNull("S5 — 상세에 사번 값이 없다", firstEmpNoKey(json(d)));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='VIEW' AND OUTCOME='OK' AND BID_CASE_ID=? AND TASK_CD='VIEW_HISTORY' AND SCREEN_ID='case_history' AND UI_VALID=1 AND ACTOR_EMP_NO=?", bid, MEMBER));
        MvcResult h = histGet("/bidcases/" + bid + "/prep/history", MEMBER);
        assertEquals(text(h), 200, h.getResponse().getStatus());
        boolean sawReason = false;
        for (JsonNode e : json(h)) {
            assertTrue("S5 — 이력 줄의 행위자 사번이 가려진다", e.path("actor_emp_no").isNull());
            if ("CANCEL".equals(e.path("event_cd").asText())) { sawReason = "가상 중단 사유".equals(e.path("reason").asText()); }
        }
        assertTrue("이력 열람자도 중단 사유를 본다", sawReason);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HISTORY' AND OUTCOME='OK' AND BID_CASE_ID=? AND TASK_CD='VIEW_HISTORY' AND ACTOR_EMP_NO=?", bid, MEMBER));
    }

    @Test
    public void H3_진행_중_건은_목록에_없고_같은_팀_비담당_상세는_404_그대로다() throws Exception {
        String active = opened(INST);   // 담당 윤서준, 진행 중
        MvcResult r = histGet("/case-history", MEMBER);
        assertEquals(200, r.getResponse().getStatus());
        assertNull(row(json(r), active));
        assertEquals(404, getAs("/bidcases/" + active + "/prep", LEAD2).getResponse().getStatus());   // 다른 팀 팀장
    }

    @Test
    public void 활성_상태인_탈락과_협약_완료_건도_이력에_실린다() throws Exception {
        String dropped = opened(INST);
        mark(dropped, "RESULT", "LOST");
        String contracted = opened(INST2);
        mark(contracted, "CEREMONY", "DONE");
        JsonNode b = json(histGet("/case-history", MEMBER));
        JsonNode d = row(b, dropped), c = row(b, contracted);
        assertNotNull(d);
        assertNotNull(c);
        assertEquals("DROPPED", d.path("result_cd").asText());
        assertEquals(today(), d.path("ended_on").asText());   // 탈락을 고른 날
        assertTrue("종료 전 탈락은 사유가 없다", d.path("reason").isNull());
        assertEquals("CONTRACTED", c.path("result_cd").asText());
        assertEquals(today(), c.path("ended_on").asText());
        assertTrue(c.path("reason").isNull());
        assertEquals(200, histGet("/bidcases/" + contracted + "/prep", MEMBER).getResponse().getStatus());
        assertEquals(200, histGet("/bidcases/" + dropped + "/prep", MEMBER).getResponse().getStatus());
    }

    @Test
    public void 개설_전_제안_준비_중단_CANCEL_은_중단으로_싣고_확정_취소_UNCONFIRM_은_뺀다() throws Exception {   // 기획 12-14 ①
        String cancel = preOpenClosed(INST, "CANCEL");
        String unconfirm = preOpenClosed(INST2, "UNCONFIRM");
        JsonNode b = json(histGet("/case-history", MEMBER));
        JsonNode c = row(b, cancel);
        assertNotNull("개설 전이라도 [제안 준비 중단]으로 닫은 건은 중단", c);
        assertEquals("STOPPED", c.path("result_cd").asText());
        assertNull("확정만 되돌린 건은 이력이 아니다", row(b, unconfirm));
        assertEquals(200, histGet("/bidcases/" + cancel + "/prep", MEMBER).getResponse().getStatus());
    }

    // ── 범위·권한 ─────────────────────────────────────────────────────

    @Test
    public void H4_H5_영업부장은_부서_범위_영업팀장은_조직_꺼짐에서_팀_범위만() throws Exception {
        String bid = stopped(INST);
        JsonNode head = json(histGet("/case-history", HEAD));
        assertEquals("dept", head.path("scope").asText());
        assertEquals("dept", head.path("scope_options").get(0).asText());
        assertEquals(1, head.path("scope_options").size());
        assertNotNull(row(head, bid));

        JsonNode lead = json(histGet("/case-history", LEAD));   // 건의 팀 팀장
        assertEquals("team", lead.path("scope").asText());
        assertEquals("S1 — 조직 꺼짐에서는 team 만", 1, lead.path("scope_options").size());
        assertNotNull(row(lead, bid));
        MvcResult dept = histGet("/case-history?scope=dept", LEAD);
        assertEquals(text(dept), 403, dept.getResponse().getStatus());
        assertEquals("SCOPE_DENIED", json(dept).path("detail").path("code").asText());

        JsonNode other = json(histGet("/case-history", LEAD2));   // 다른 팀 팀장 — 팀 범위에 없다(전사로 열리지 않는다)
        assertNull(row(other, bid));
        assertEquals(404, getAs("/bidcases/" + bid + "/prep", LEAD2).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/history", LEAD2).getResponse().getStatus());
    }

    @Test
    public void H6_잘못된_값과_범위_밖은_코드로_막고_감사에_입력_원문이_없다() throws Exception {
        MvcResult dept = histGet("/case-history?scope=dept", MEMBER);
        assertEquals(403, dept.getResponse().getStatus());
        assertEquals("SCOPE_DENIED", json(dept).path("detail").path("code").asText());
        MvcResult badScope = histGet("/case-history?scope=x", MEMBER);
        assertEquals(400, badScope.getResponse().getStatus());
        assertEquals("BAD_SCOPE", json(badScope).path("detail").path("code").asText());
        MvcResult badTab = histGet("/case-history?tab=x", MEMBER);
        assertEquals(400, badTab.getResponse().getStatus());
        assertEquals("BAD_TAB", json(badTab).path("detail").path("code").asText());
        assertEquals(1, act("HIST_LIST", "DENIED", MEMBER));
        assertEquals(2, act("HIST_LIST", "INVALID", MEMBER));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HIST_LIST' AND ACTOR_EMP_NO=? AND TASK_CD IS NOT NULL", MEMBER));
    }

    @Test
    public void H7_H8_관리자는_403_디자이너는_작업_탭만() throws Exception {
        assertEquals(403, histGet("/case-history", BUDGET).getResponse().getStatus());
        assertEquals(1, act("HIST_LIST", "DENIED", BUDGET));
        MvcResult a = histGet("/case-history", ADMIN);   // 시스템 관리자 계정은 전산팀 역할 = 전산 계열: 작업 탭만, 배정받은 건이 없어 빈 목록
        assertEquals(text(a), 200, a.getResponse().getStatus());
        assertEquals("work", json(a).path("tab").asText());
        assertEquals(0, json(a).path("rows").size());
        assertEquals(403, histGet("/case-history?tab=prep", ADMIN).getResponse().getStatus());
        assertEquals(403, histGet("/case-history?tab=prep", DESIGNER).getResponse().getStatus());
        MvcResult w = histGet("/case-history", DESIGNER);
        assertEquals(text(w), 200, w.getResponse().getStatus());
        assertEquals("work", json(w).path("tab").asText());
        assertEquals("assigned", json(w).path("scope").asText());
        assertEquals(0, json(w).path("rows").size());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HIST_LIST' AND OUTCOME='OK' AND TASK_CD='WORK_ASSIGNED' AND ACTOR_EMP_NO=?", DESIGNER));
    }

    @Test
    public void H11_배정받은_적_없는_디자이너의_작업_상세는_404이고_HIDDEN이_남는다() throws Exception {
        String bid = stopped(INST);
        assertEquals(404, histGet("/case-history/work/" + bid, DESIGNER).getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HIST_WORK_VIEW' AND OUTCOME='HIDDEN' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", bid, DESIGNER));
        assertEquals(404, histGet("/case-history/work/" + bid, MEMBER).getResponse().getStatus());   // 영업도 작업이 없는 건은 404
        assertEquals(404, histGet("/case-history/work/" + bid, ADMIN).getResponse().getStatus());   // 전산 계열이지만 배정받은 적 없음
        assertEquals(403, histGet("/case-history/work/" + bid, BUDGET).getResponse().getStatus());
    }

    @Test
    public void 내려받기_이름이_이상하면_모두_404다() throws Exception {
        String bid = stopped(INST);
        List<String> names = Arrays.asList("../a.pptx", "a/b.pptx", "C:\\a.pptx", "a\u0001b.pptx", "팀파일.pptx", "..", "a.exe");
        for (String n : names) {
            MvcResult r = mockMvc.perform(as(get("/case-history/work/" + bid + "/download").param("name", n), MEMBER)).andReturn();
            assertEquals(n, 404, r.getResponse().getStatus());   // 디자이너 최종본이 아닌 팀 파일·형식 밖 이름·검증 안 된 신원 모두 같은 404
        }
        MvcResult d = mockMvc.perform(as(get("/case-history/work/" + bid + "/download").param("name", "a.pptx"), DESIGNER)).andReturn();
        assertEquals(404, d.getResponse().getStatus());
    }

    // ── [제안서 작업] 탭 성공 경로(qa P2-3) ─────────────────────────────────

    /** 검증된 신원(remoteUser)으로 연다 — Actor.of 가 X-Emp-No 보다 먼저 본다. */
    private MvcResult verifiedGet(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Screen-Id", "case_history").header("X-Button-Id", "open")
                .with(r -> { r.setRemoteUser(emp); return r; })).andReturn();
    }

    /** (건, 팀) 작업 행을 만든다 — 이미 있으면(개설 때 동기화가 만들었을 수 있다) 값만 바꾼다. 돌려주는 값은 실제 task_id. */
    private String upsertTask(String bid, String team, String status, String assignee, String approver) {
        List<String> ids = jdbc.queryForList("SELECT TASK_ID FROM TASKS WHERE BID_CASE_ID = ? AND TEAM = ?", String.class, bid, team);
        if (!ids.isEmpty()) {
            jdbc.update("UPDATE TASKS SET STATUS = ?, ASSIGNEE = ?, FINAL_APPROVER = ? WHERE TASK_ID = ?", status, assignee, approver, ids.get(0));
            return ids.get(0);
        }
        String tid = "task-chw-" + (++taskSeq) + "-" + Math.abs(bid.hashCode() % 100000);
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE, FINAL_APPROVER) VALUES (?,?,?,?,?,?)", tid, bid, team, status, assignee, approver);
        return tid;
    }

    private void putFile(String inst, String tid, String name, String body) throws Exception {
        String instName = jdbc.queryForObject("SELECT NAME_KO FROM INSTITUTIONS WHERE INSTITUTION_ID = ?", String.class, inst);
        madeDirs.add(new String[]{instName, tid});
        TaskFiles.save(properties.getOutputRoot(), instName, tid, name, body.getBytes(StandardCharsets.UTF_8));
    }

    /** 영업·전산·디자이너 3팀 작업 + 디자이너 '최종완료' 폴더에 a.pptx(본문 pf), 영업 폴더에 team.pptx. */
    private void workTasks(String bid, String inst) throws Exception {
        String sales = upsertTask(bid, "영업", "2차완료", "1대리", null);
        upsertTask(bid, "전산", "2차완료", "6과장", null);
        String design = upsertTask(bid, "디자이너", "최종완료", "4사원", "표부장");
        putFile(inst, design, "a.pptx", "pf");
        putFile(inst, sales, "team.pptx", "tm");
        flushCache();
    }

    private void itAssign(String bid, String emp, String kind, int active) throws Exception {
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT, REQ_ID) VALUES (?,?,?,?,?,?,NULL)",
                bid, emp, kind, active, MEMBER, "2026-12-07T00:00:00+09:00");
        flushCache();
    }

    private static JsonNode teamOf(JsonNode detail, String team) {
        for (JsonNode t : detail.path("teams")) {
            if (team.equals(t.path("team").asText())) { return t; }
        }
        return null;
    }

    @Test
    public void H9_작업_탭_영업은_최종본_이름만_보고_검증된_영업만_내려받는다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        MvcResult l = histGet("/case-history?tab=work", MEMBER);
        assertEquals(text(l), 200, l.getResponse().getStatus());
        JsonNode b = json(l);
        assertEquals("work", b.path("tab").asText());
        JsonNode row = row(b, bid);
        assertNotNull("끝난 건 + 3팀 작업이 있으면 영업 목록에 실린다", row);
        assertEquals(3, row.path("work_teams").size());
        assertEquals(1, row.path("final_files").size());
        assertEquals("a.pptx", row.path("final_files").get(0).path("name").asText());
        assertEquals("최종완료", row.path("final_files").get(0).path("status").asText());
        assertFalse("목록에는 내려받기 주소가 없다", text(l).contains("download_url"));
        assertNull(firstEmpNoKey(b));

        // 자기신고(X-Emp-No)만 — 상세는 열리지만 주소가 없고 내려받기는 404
        MvcResult claimed = histGet("/case-history/work/" + bid, MEMBER);
        assertEquals(text(claimed), 200, claimed.getResponse().getStatus());
        assertFalse(text(claimed), text(claimed).contains("download_url"));
        MvcResult claimedDl = histGet("/case-history/work/" + bid + "/download?name=a.pptx", MEMBER);
        assertEquals(404, claimedDl.getResponse().getStatus());

        // 검증된 신원 — 디자이너 최종본에만 주소
        MvcResult d = verifiedGet("/case-history/work/" + bid, MEMBER);
        assertEquals(text(d), 200, d.getResponse().getStatus());
        JsonNode j = json(d);
        assertTrue(j.path("read_only").asBoolean());
        assertEquals(3, j.path("teams").size());
        JsonNode design = teamOf(j, "디자이너");
        assertNotNull(design);
        assertEquals(1, design.path("files").size());
        String url = design.path("files").get(0).path("download_url").asText();
        assertEquals("/case-history/work/" + bid + "/download?name=a.pptx", url);
        assertEquals(url, j.path("final_files").get(0).path("download_url").asText());
        JsonNode sales = teamOf(j, "영업");
        assertNotNull(sales);
        assertTrue("영업에게는 담당자 이름 칸이 있다", sales.has("assignee_name"));
        assertEquals("team.pptx", sales.path("files").get(0).path("name").asText());
        assertFalse("다른 팀 파일은 이름·상태만(링크 없음)", sales.path("files").get(0).has("download_url"));
        assertNull(firstEmpNoKey(j));
        assertEquals("상세 열람마다 1줄(자기신고 1 + 검증 1)", 2, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HIST_WORK_VIEW' AND OUTCOME='OK' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", bid, MEMBER));

        // 내려받기 — 200 · attachment · 본문 · 감사 1줄. 팀 파일·없는 파일은 404
        MvcResult dl = verifiedGet(url, MEMBER);
        assertEquals(200, dl.getResponse().getStatus());
        String cd = String.valueOf(dl.getResponse().getHeader("Content-Disposition"));
        assertTrue(cd, cd.startsWith("attachment") && cd.contains("a.pptx"));
        assertEquals("pf", dl.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HIST_WORK_DOWNLOAD' AND OUTCOME='OK' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", bid, MEMBER));
        assertEquals(404, verifiedGet("/case-history/work/" + bid + "/download?name=team.pptx", MEMBER).getResponse().getStatus());
        assertEquals(404, verifiedGet("/case-history/work/" + bid + "/download?name=none.pptx", MEMBER).getResponse().getStatus());
    }

    @Test
    public void H10_작업_탭_디자이너는_해제된_배정으로도_목록에_있고_이름과_주소와_사유가_없다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        itAssign(bid, DESIGNER, "DS", 0);   // 지금은 해제된 배정(ACTIVE_YN=0)이어도 '배정받았던 건'
        MvcResult l = histGet("/case-history", DESIGNER);
        assertEquals(text(l), 200, l.getResponse().getStatus());
        JsonNode b = json(l);
        assertEquals("work", b.path("tab").asText());
        assertEquals(1, b.path("rows").size());
        JsonNode row = row(b, bid);
        assertNotNull(row);
        assertEquals(0, row.path("assignee_names").size());
        assertTrue(row.path("reason").isNull());
        assertFalse(row.path("can_view_detail").asBoolean());
        assertEquals("a.pptx", row.path("final_files").get(0).path("name").asText());
        assertFalse(text(l).contains("download_url"));

        MvcResult d = verifiedGet("/case-history/work/" + bid, DESIGNER);   // 검증된 신원이어도 전산·디자이너는 주소가 없다
        assertEquals(text(d), 200, d.getResponse().getStatus());
        JsonNode j = json(d);
        assertEquals(3, j.path("teams").size());
        for (JsonNode t : j.path("teams")) {
            assertFalse("사람 이름 칸이 없다: " + t, t.has("assignee_name"));
            assertFalse("사람 이름 칸이 없다: " + t, t.has("approver_name"));
        }
        assertFalse(text(d), text(d).contains("download_url"));
        assertEquals(404, verifiedGet("/case-history/work/" + bid + "/download?name=a.pptx", DESIGNER).getResponse().getStatus());
    }

    @Test
    public void H10b_작업_탭_다른_종류_배정만_있으면_디자이너_목록은_비고_상세는_404다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        itAssign(bid, DESIGNER, "IT", 1);   // 종류가 지금 역할(DS)과 다르다
        JsonNode b = json(histGet("/case-history", DESIGNER));
        assertEquals(0, b.path("rows").size());
        assertEquals(404, histGet("/case-history/work/" + bid, DESIGNER).getResponse().getStatus());
    }

    @Test
    public void H13_활성_상태_탈락_건의_결과를_되돌리면_같은_팀_비담당_상세는_다시_404다() throws Exception {
        String dropped = opened(INST);   // 담당 윤서준, 활성
        mark(dropped, "RESULT", "LOST");
        assertEquals(200, histGet("/bidcases/" + dropped + "/prep", MEMBER).getResponse().getStatus());
        assertNotNull(row(json(histGet("/case-history", MEMBER)), dropped));
        jdbc.update("DELETE FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='RESULT'", dropped);
        flushCache();
        assertEquals(404, histGet("/bidcases/" + dropped + "/prep", MEMBER).getResponse().getStatus());
        assertNull(row(json(histGet("/case-history", MEMBER)), dropped));
    }

    // ── 쓰기 회귀(security S4) — 읽기 열림이 쓰기를 열지 않는다 ─────────────

    private void blocked(String label, MvcResult r, boolean allow404) throws Exception {
        int s = r.getResponse().getStatus();
        boolean ok = s == 403 || s == 409 || (allow404 && s == 404);
        assertTrue(label + " → " + s + " " + text(r), ok);
    }

    /** 한 사람이 한 건에 쓰기를 시도한다. 읽을 수 있는 사람(allow404=false)은 403/409, 못 읽는 사람은 404 도 막힘으로 본다. */
    private void tryWrites(String bid, String emp, boolean allow404) throws Exception {
        String base = "/bidcases/" + bid;
        String who = emp + "@" + bid;
        blocked(who + " board-checks", putJson(base + "/prep/board-checks/PT", emp, "{\"mark_cd\":\"DONE\",\"base_rev\":0}"), allow404);
        blocked(who + " plan-dates", putJson(base + "/prep/plan-dates/PT", emp, "{\"plan_date\":\"" + LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(10) + "\",\"base_rev\":0}"), allow404);
        MockHttpServletRequestBuilder up = multipart(base + "/prep/attachments")
                .file(new MockMultipartFile("file", "a.pdf", "application/octet-stream", "x".getBytes(StandardCharsets.UTF_8)))
                .param("task_cd", "T3");
        blocked(who + " attach upload", mockMvc.perform(as(up, emp)).andReturn(), allow404);
        MvcResult v = postJson(base + "/prep/attachments/1/void", emp, "{\"reason\":\"가상\"}");
        assertFalse(who + " attach void " + text(v), v.getResponse().getStatus() / 100 == 2);
        MvcResult f1 = putJson(base + "/prep/forms/INST_SUMMARY/draft", emp, "{}");
        assertFalse(who + " form draft " + text(f1), f1.getResponse().getStatus() / 100 == 2);
        MvcResult f2 = postJson(base + "/prep/forms/INST_SUMMARY/confirm", emp, "{}");
        assertFalse(who + " form confirm " + text(f2), f2.getResponse().getStatus() / 100 == 2);
        blocked(who + " assignee change", postJson(base + "/prep/assignees/change", emp, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"가상\"}"), allow404);
        blocked(who + " cancel", postJson(base + "/prep/cancel", emp, "{\"reason\":\"가상 중단\"}"), allow404);
        // 값 검증(400)이 권한보다 먼저라 올바른 번호를 보내야 권한 검사까지 닿는다
        blocked(who + " nobid-ack", postJson(base + "/prep/nobid-ack", emp, "{\"round_seq\":1,\"rev_no\":1}"), allow404);
        blocked(who + " event schedule", putJson(base + "/events/PT", emp, "{\"start_time\":\"14:00\",\"place\":\"가상\",\"base_rev\":0}"), allow404);
    }

    @Test
    public void S4_읽기가_열려도_같은_팀_비담당_팀원과_다른_팀_팀장은_쓰기가_모두_막힌다() throws Exception {
        String stopped = stopped(INST);
        String contracted = opened(INST2);   // 상태는 활성(IN_PROGRESS)인 협약 완료 건
        mark(contracted, "CEREMONY", "DONE");
        assertEquals(200, histGet("/bidcases/" + stopped + "/prep", MEMBER).getResponse().getStatus());   // 읽기는 열려 있다
        assertEquals(200, histGet("/bidcases/" + contracted + "/prep", MEMBER).getResponse().getStatus());
        int attach = count("SELECT COUNT(*) FROM BID_PREP_ATTACH");
        int checks = count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE COL_CD='PT'");
        int assignees = count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE ACTIVE_YN=1");
        for (String bid : new String[]{stopped, contracted}) {
            tryWrites(bid, MEMBER, false);   // 같은 팀 비담당 팀원 — 403/409
            tryWrites(bid, LEAD2, true);     // 다른 팀 팀장 — 읽지도 못하므로 404 포함(부서 안 다른 팀 팀장은 조직 켜짐 환경에서 같은 시험을 403/409 로 본다)
        }
        assertEquals("CANCELLED", state(stopped));
        assertEquals("IN_PROGRESS", state(contracted));
        assertEquals(attach, count("SELECT COUNT(*) FROM BID_PREP_ATTACH"));
        assertEquals(checks, count("SELECT COUNT(*) FROM BID_PREP_CHECK WHERE COL_CD='PT'"));
        assertEquals(assignees, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE ACTIVE_YN=1"));
    }

    // ── 첨부·양식 읽기(이력 열람자) ─────────────────────────────────────

    @Test
    public void 이력_열람자는_첨부_목록과_양식을_읽고_다른_팀_팀장은_404다() throws Exception {
        String bid = stopped(INST);
        assertEquals(200, getAs("/bidcases/" + bid + "/prep/attachments", MEMBER).getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/attachments", LEAD2).getResponse().getStatus());
        int form = getAs("/bidcases/" + bid + "/prep/forms/INST_SUMMARY", MEMBER).getResponse().getStatus();
        assertTrue("선택 B — 같은 팀 영업의 양식 읽기는 404 가 아니다: " + form, form != 404);
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/forms/INST_SUMMARY", LEAD2).getResponse().getStatus());
    }

    // ── 184 후속(2026-12-14) — S8·N1·이사회 자료·C1 ──────────────────────────

    private static String repeat(char c, int n) {
        char[] a = new char[n];
        Arrays.fill(a, c);
        return new String(a);
    }

    @Test
    public void S8_개설_전_중단_건은_목록과_상세가_같은_팀_판정이다_옛_배정_행은_보지_않는다() throws Exception {
        String bid = preOpenClosed(INST, "CANCEL");
        jdbc.update("UPDATE BID_PREP SET CONFIRMED_BY=? WHERE BID_CASE_ID=?", LEAD2, bid);   // 확정자 = 다른 팀 팀장
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 0, ?, ?)",
                bid, MEMBER2, LEAD2, "2026-12-01T00:00:00+09:00");   // 옛 배정 행(해제됨) — 같은 팀 윤서준
        flushCache();
        assertNull("S8 — 같은 팀 영업의 목록에 없다(상세가 404 인 줄은 목록에도 없다)", row(json(histGet("/case-history", MEMBER)), bid));
        assertEquals(404, histGet("/bidcases/" + bid + "/prep", MEMBER).getResponse().getStatus());
        assertNotNull("확정자의 팀 팀장은 목록에 있다", row(json(histGet("/case-history", LEAD2)), bid));
        assertEquals(200, histGet("/bidcases/" + bid + "/prep", LEAD2).getResponse().getStatus());
    }

    private void attachRow(String bid, String task, String uploader, boolean voided) throws Exception {
        String sha = repeat('a', 64);
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, task, "가상.pdf", "pdf", 10, sha, repeat('b', 32), "CHECKED", voided ? 0 : 1, uploader, "2026-12-07T00:00:00+09:00", 0);
        if (voided) {
            jdbc.update("UPDATE BID_PREP_ATTACH SET VOIDED_BY=?, VOIDED_AT=? WHERE BID_CASE_ID=?", uploader, "2026-12-08T00:00:00+09:00", bid);
        }
        flushCache();
    }

    @Test
    public void N1_이력_경로로_연_첨부_목록은_올린_사람_사번을_가리고_기존_근거는_그대로다() throws Exception {
        String bid = stopped(INST);
        attachRow(bid, "SUBMIT", MEMBER2, true);
        MvcResult h = getAs("/bidcases/" + bid + "/prep/attachments", MEMBER);   // 같은 팀 영업 — 이력 경로
        assertEquals(text(h), 200, h.getResponse().getStatus());
        JsonNode arr = json(h);
        assertTrue("응답은 배열이다", arr.isArray());
        assertEquals(1, arr.size());
        assertNull("N1 — 사번 칸 값이 없다", firstEmpNoKey(arr));
        assertFalse(text(h), text(h).contains(MEMBER2));
        assertTrue("이름은 남는다", arr.get(0).path("uploaded_by").path("name").isTextual());
        assertTrue(arr.get(0).path("voided_by").path("name").isTextual());
        MvcResult o = getAs("/bidcases/" + bid + "/prep/attachments", LEAD);   // 자기 팀 영업팀장 — 기존 근거, 가리지 않는다
        assertEquals(text(o), 200, o.getResponse().getStatus());
        assertEquals(MEMBER2, json(o).get(0).path("uploaded_by").path("emp_no").asText());

        // 제출서류 목록 — 응답에 사번 칸이 없다(시험으로 지킨다). 경로 /bidcases/{id}/prep/submit-docs, 응답은 객체
        MvcResult s = getAs("/bidcases/" + bid + "/prep/submit-docs", MEMBER);
        if (s.getResponse().getStatus() == 200) {
            assertNull(text(s), firstEmpNoKey(json(s)));
            assertFalse(text(s), text(s).contains(MEMBER2));
        } else {
            assertEquals(text(s), 404, s.getResponse().getStatus());
        }
    }

    // ── 이사회 자료(184-2) ──

    private long boardMaterial(String bid) throws Exception {
        String now = "2026-12-07T00:00:00+09:00";
        jdbc.update("INSERT INTO BOARD_MATERIAL (BID_CASE_ID, INSTITUTION_ID, BOARD_YEAR, STATUS_CD, RESULT_CD, CONFIRMED_SNAP, CONFIRMED_BY, CONFIRMED_AT,"
                        + " FORM_ID, FORM_VER, CUR_SNAP, LAST_SAVED_BY, LAST_SAVED_AT, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT)"
                        + " VALUES (?, ?, 2026, 'CONFIRMED', 'PASSED', 1, ?, ?, 'default_doc', 0, 1, ?, ?, ?, ?, ?, ?)",
                bid, INST, LEAD, now, MEMBER2, now, MEMBER2, now, MEMBER2, now);
        long id = jdbc.queryForObject("SELECT MAX(MATERIAL_ID) FROM BOARD_MATERIAL WHERE BID_CASE_ID=?", Long.class, bid);
        jdbc.update("INSERT INTO BOARD_MATERIAL_SNAP (MATERIAL_ID, SNAP_NO, VALUES_JSON, NOTE, SAVED_BY, SAVED_AT) VALUES (?, 1, ?, NULL, ?, ?)",
                id, "{\"tables\":{}}", MEMBER2, now);
        jdbc.update("INSERT INTO BOARD_MATERIAL_LOG (MATERIAL_ID, EVENT_CD, FROM_STATUS, TO_STATUS, FROM_EMP_NO, TO_EMP_NO, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)"
                + " VALUES (?, 'CONFIRM', 'SUBMITTED', 'CONFIRMED', ?, ?, ?, 0, ?)", id, MEMBER2, MEMBER2, MEMBER2, now);
        flushCache();
        return id;
    }

    private MvcResult boardGet(String path, String emp) throws Exception {
        return mockMvc.perform(as(get(path).header("X-Screen-Id", "board_write").header("X-Button-Id", "confirmed_docx"), emp)).andReturn();
    }

    @Test
    public void 이력_열람자는_이사회_자료를_읽기만_하고_사번이_가려지며_다른_근거는_그대로다() throws Exception {
        String bid = stopped(INST);
        long id = boardMaterial(bid);
        String base = "/board-materials/" + id;

        MvcResult d = getAs(base, MEMBER);
        assertEquals(text(d), 200, d.getResponse().getStatus());
        JsonNode dj = json(d);
        assertEquals("CASE_HISTORY", dj.path("view_basis").asText());
        assertTrue(dj.path("created_by").isNull());
        assertTrue(dj.path("last_saved_by").isNull());
        assertFalse("읽기 전용", dj.path("viewer").path("can_write").asBoolean());
        assertNull(firstEmpNoKey(dj));
        // 같은 규칙을 네 끝점 모두에 건다 — 본문에 사번이 없다
        MvcResult sl = getAs(base + "/snapshots", MEMBER);
        MvcResult sv = getAs(base + "/snapshots/1", MEMBER);
        MvcResult hi = getAs(base + "/history", MEMBER);
        for (MvcResult r : new MvcResult[]{d, sl, sv, hi}) {
            assertEquals(text(r), 200, r.getResponse().getStatus());
            assertFalse("본문에 사번이 없다: " + text(r), text(r).contains(MEMBER2));
        }
        assertEquals(1, json(sl).path("items").size());
        assertTrue(json(sl).path("items").get(0).path("saved_by").isNull());
        assertTrue(json(sv).path("saved_by").isNull());
        assertTrue(json(hi).isArray());
        assertEquals(1, json(hi).size());

        assertEquals("감사 줄(acts)은 넓히지 않는다", 404, getAs(base + "/acts", MEMBER).getResponse().getStatus());
        assertEquals("다른 팀 팀장", 404, getAs(base, LEAD2).getResponse().getStatus());
        MvcResult own = getAs(base, LEAD);   // 자기 팀 영업팀장 — 기존 근거는 가리지 않는다
        assertEquals(text(own), 200, own.getResponse().getStatus());
        assertEquals(MEMBER2, json(own).path("created_by").asText());
        assertTrue(json(own).path("view_basis").isMissingNode());

        // C4 — 확정본 Word 는 열리고 ACT DOWNLOAD OK 가 1줄 남는다(자기신고, 서버 근거 via=HISTORY 는 접근 이력 DETAIL)
        MvcResult docx = boardGet(base + "/confirmed-docx", MEMBER);
        assertEquals(text(docx), 200, docx.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MATERIAL_ACT WHERE MATERIAL_ID=? AND ACTION_CD='DOWNLOAD' AND OUTCOME='OK' AND ACTOR_EMP_NO=?", id, MEMBER));
        List<String> details = jdbc.queryForList(
                "SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND REQ_PATH LIKE '%confirmed-docx' AND DETAIL LIKE '%code=DOWNLOAD%' ORDER BY LOG_ID DESC", String.class);
        assertFalse(details.isEmpty());
        assertTrue(details.get(0), details.get(0).endsWith("via=HISTORY"));
        // 읽기 4곳의 접근 이력 DETAIL 에도 via=HISTORY
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND DETAIL LIKE ? AND DETAIL LIKE '%via=HISTORY'", "board-material id=" + id + " code=VIEW%") >= 1);
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND DETAIL LIKE ? AND DETAIL LIKE '%via=HISTORY'", "board-material id=" + id + " code=HISTORY%") >= 1);

        // 쓰기 회귀 — 이력 열람자의 버전 저장은 403
        MvcResult w = mockMvc.perform(as(post(base + "/snapshots").contentType(MediaType.APPLICATION_JSON)
                .content("{\"base_snap_no\":1,\"tables\":[]}").header("X-Screen-Id", "board_write").header("X-Button-Id", "save_version"), MEMBER)).andReturn();
        assertEquals(text(w), 403, w.getResponse().getStatus());
    }

    @Test
    public void 메모_칸은_이력_상세에서_쓰기가_모두_닫혀_있다() throws Exception {
        String bid = stopped(INST);
        JsonNode d = json(histGet("/bidcases/" + bid + "/prep", MEMBER));
        assertFalse("can_memo 는 하나도 참이 아니다", anyTrue(d, "can_memo"));
    }

    private static boolean anyTrue(JsonNode n, String key) {
        if (n.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = n.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                if (key.equals(e.getKey()) && e.getValue().asBoolean()) { return true; }
                if (anyTrue(e.getValue(), key)) { return true; }
            }
        } else if (n.isArray()) {
            for (JsonNode c : n) { if (anyTrue(c, key)) { return true; } }
        }
        return false;
    }

    // ── C1 목록 감사 묶음 INSERT ──

    @Autowired private PrepAudit prepAudit;

    @Test
    public void C1_목록_감사는_묶음으로_넣어도_줄_수_값_시각이_같다() throws Exception {
        List<String[]> rows = new ArrayList<String[]>();
        for (int i = 0; i < 450; i++) {
            rows.add(new String[]{"C1-" + i, i % 2 == 0 ? "CANCELLED" : null});
        }
        String longId = repeat('z', 70);
        rows.add(new String[]{longId, "IN_PROGRESS"});
        prepAudit.recordList("C1_LIST", "C1_ROW", rows, "PREP_TEAM", Actor.claimed(MEMBER), BoardUiIds.unknown());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='C1_LIST' AND OUTCOME='OK' AND BID_CASE_ID='NONE' AND TASK_CD='PREP_TEAM' AND ACTOR_EMP_NO=?", MEMBER));
        assertEquals(451, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='C1_ROW' AND OUTCOME='OK' AND TASK_CD IS NULL AND ATTACH_ID IS NULL AND ACTOR_EMP_NO=?", MEMBER));
        assertEquals(225, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='C1_ROW' AND STATE_CD='NONE'"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='C1_ROW' AND BID_CASE_ID=?", longId.substring(0, 64)));
        assertEquals(1, count("SELECT COUNT(DISTINCT LOGGED_AT) FROM BID_PREP_ACT WHERE ACTION_CD IN ('C1_LIST','C1_ROW')"));
        prepAudit.recordList("C1_LIST", "C1_ROW", new ArrayList<String[]>(), "PREP_TEAM", Actor.claimed(MEMBER), BoardUiIds.unknown());   // 빈 목록 — 요약 줄만
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='C1_LIST'"));
    }

    // ── [상세 확인] GET /case-history/work/{bid}/detail (2026-12-14, 설계 T1~T18 · 보안 R1~R10) ──

    private static final String D_ACT = "HIST_WORK_DETAIL";

    /** 상세 확인 화면이 보내는 머리글(case_history/detail_view)을 단다. */
    private MvcResult detailGet(String bid, String emp) throws Exception {
        return mockMvc.perform(as(get("/case-history/work/" + bid + "/detail").header("X-Screen-Id", "case_history").header("X-Button-Id", "detail_view"), emp)).andReturn();
    }

    private MvcResult verifiedDetailGet(String bid, String emp) throws Exception {
        return mockMvc.perform(get("/case-history/work/" + bid + "/detail").header("X-Screen-Id", "case_history").header("X-Button-Id", "detail_view")
                .with(r -> { r.setRemoteUser(emp); return r; })).andReturn();
    }

    private static JsonNode deptOf(JsonNode detail, String team) {
        for (JsonNode t : detail.path("depts")) {
            if (team.equals(t.path("team").asText())) { return t; }
        }
        return null;
    }

    /** 응답 전체를 재귀로 돌며 금지 키가 하나라도 있으면 그 키 이름(없으면 null) — security R4. */
    private static String forbiddenKey(JsonNode n) {
        List<String> bad = Arrays.asList("task_id", "me", "turn", "wait_on", "todo", "in_scope", "mine_part", "sha256", "contexts", "context_state", "submit_confirm_needed");   // 결재 사유는 approval 이 5칸뿐인지로 본다(점검 파일의 reason 은 상태 사유라 있다)
        if (n.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = n.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                if (bad.contains(e.getKey())) { return e.getKey(); }
                String inner = forbiddenKey(e.getValue());
                if (inner != null) { return inner; }
            }
        } else if (n.isArray()) {
            for (JsonNode c : n) {
                String inner = forbiddenKey(c);
                if (inner != null) { return inner; }
            }
        }
        return null;
    }

    private void memos(String bid) {
        jdbc.update("UPDATE TASKS SET DRAFT_CONTENT = '영업메모-가상' WHERE BID_CASE_ID = ? AND TEAM = '영업'", bid);
        jdbc.update("UPDATE TASKS SET DRAFT_CONTENT = '전산메모-가상' WHERE BID_CASE_ID = ? AND TEAM = '전산'", bid);
        jdbc.update("UPDATE TASKS SET DRAFT_CONTENT = '디자인메모-가상' WHERE BID_CASE_ID = ? AND TEAM = '디자이너'", bid);
    }

    @Test
    public void D1_영업은_세_팀_전부를_보고_응답에_금지_키가_없고_감사가_남는다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        memos(bid);
        MvcResult r = detailGet(bid, MEMBER);   // 자기신고만
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode j = json(r);
        assertEquals("SALES", j.path("viewer").asText());
        assertTrue(j.path("my_team").isNull());
        assertTrue(j.path("read_only").asBoolean());
        assertEquals(3, j.path("depts").size());
        assertEquals("영업", j.path("depts").get(0).path("team").asText());   // 작업함 DEPTS 순
        for (JsonNode d : j.path("depts")) {
            assertTrue(d.path("own").asBoolean());
            assertTrue("people 은 배열", d.path("people").isArray());
            assertTrue("approval 은 5칸만(사유 없음): " + d, d.path("approval").size() == 5 && d.path("approval").has("by_role"));
            assertFalse("depts 안에는 내려받기 주소가 없다", d.toString().contains("download_url"));
        }
        assertEquals("영업메모-가상", deptOf(j, "영업").path("memo").asText());
        assertEquals("디자인메모-가상", deptOf(j, "디자이너").path("memo").asText());
        assertEquals("team.pptx", deptOf(j, "영업").path("files").get(0).path("name").asText());
        assertEquals("T15 점검 결과는 있고 contexts·sha256 은 없다", 1, deptOf(j, "영업").path("check").path("file_count").asInt());
        assertNull("R4 재귀: " + forbiddenKey(j), forbiddenKey(j));
        assertNull(firstEmpNoKey(j));
        assertFalse("자기신고만이면 주소 없음(T13)", text(r).contains("download_url"));
        assertEquals("T10", 1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND OUTCOME='OK' AND BID_CASE_ID=? AND ACTOR_EMP_NO=? AND TASK_CD='SALES'"
                + " AND BUTTON_ID='detail_view' AND SCREEN_ID='case_history' AND UI_VALID=1", D_ACT, bid, MEMBER));
        assertEquals("T16 접근 이력은 건 번호만", 1, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND DETAIL LIKE ?", "case-history detail case=" + bid + "%"));
        assertEquals("T18 팝업 감사는 따로 남는다", 0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HIST_WORK_VIEW' AND BID_CASE_ID=?", bid));

        MvcResult v = verifiedDetailGet(bid, MEMBER);   // 검증된 신원 — final_files 에만 주소(T13)
        assertEquals(text(v), 200, v.getResponse().getStatus());
        JsonNode vj = json(v);
        assertEquals("/case-history/work/" + bid + "/download?name=a.pptx", vj.path("final_files").get(0).path("download_url").asText());
        for (JsonNode d : vj.path("depts")) { assertFalse(d.toString().contains("download_url")); }
        assertNull(forbiddenKey(vj));
    }

    @Test
    public void D1b_버튼_머리글이_엉뚱하면_UNKNOWN_으로_남고_응답은_그대로다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        MvcResult r = mockMvc.perform(as(get("/case-history/work/" + bid + "/detail").header("X-Screen-Id", "case_history").header("X-Button-Id", "zzz"), MEMBER)).andReturn();
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND OUTCOME='OK' AND BUTTON_ID='UNKNOWN' AND UI_VALID=0 AND BID_CASE_ID=?", D_ACT, bid));
    }

    @Test
    public void D2_옛_디자이너_담당은_자기_팀만_전부_보고_다른_팀은_이름_메모_점검이_비어_있다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        memos(bid);
        itAssign(bid, DESIGNER, "DS", 0);
        MvcResult r = verifiedDetailGet(bid, DESIGNER);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode j = json(r);
        assertEquals("ASSIGNED", j.path("viewer").asText());
        assertEquals("디자이너", j.path("my_team").asText());
        JsonNode mine = deptOf(j, "디자이너");
        assertTrue(mine.path("own").asBoolean());
        assertEquals("디자인메모-가상", mine.path("memo").asText());
        assertFalse(mine.path("check").isNull());
        for (String other : new String[]{"영업", "전산"}) {
            JsonNode d = deptOf(j, other);
            assertFalse(other, d.path("own").asBoolean());
            assertEquals(other, 0, d.path("people").size());
            assertTrue(other, d.path("approval").path("by_name").isNull());
            assertTrue(other, d.path("memo").isNull());
            assertTrue(other, d.path("check").isNull());
            assertFalse(other, d.toString().contains("download_url"));
        }
        assertEquals("다른 팀 파일은 이름·상태만", "team.pptx", deptOf(j, "영업").path("files").get(0).path("name").asText());
        assertTrue(j.path("final_submit").path("by_name").isNull());
        assertFalse("다른 팀 메모 원문이 응답에 없다", text(r).contains("영업메모") || text(r).contains("전산메모"));
        assertFalse("T12 디자이너는 주소가 없다", text(r).contains("download_url"));
        assertNull(forbiddenKey(j));
        assertNull(firstEmpNoKey(j));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND OUTCOME='OK' AND BID_CASE_ID=? AND TASK_CD='ASSIGNED'", D_ACT, bid));
    }

    @Test
    public void D3_옛_전산_담당은_전산_칸만_전부_본다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        memos(bid);
        itAssign(bid, ADMIN, "IT", 0);
        MvcResult r = detailGet(bid, ADMIN);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode j = json(r);
        assertEquals("전산", j.path("my_team").asText());
        assertEquals("전산메모-가상", deptOf(j, "전산").path("memo").asText());
        for (String other : new String[]{"영업", "디자이너"}) {
            JsonNode d = deptOf(j, other);
            assertFalse(other, d.path("own").asBoolean());
            assertTrue(other, d.path("memo").isNull());
            assertTrue(other, d.path("check").isNull());
            assertEquals(other, 0, d.path("people").size());
        }
        assertEquals("디자이너 다른 팀 = 최종본만(이 건은 최종완료라 보임)", "a.pptx", deptOf(j, "디자이너").path("files").get(0).path("name").asText());
        assertFalse(text(r).contains("영업메모") || text(r).contains("디자인메모"));
    }

    @Test
    public void D4_못_보는_건은_모두_같은_404이고_감사에_HIDDEN_이_남는다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        assertEquals("T4 배정받은 적 없는 디자이너", 404, detailGet(bid, DESIGNER).getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND OUTCOME='HIDDEN' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", D_ACT, bid, DESIGNER));
        assertEquals("다른 팀 영업팀장", 404, detailGet(bid, LEAD2).getResponse().getStatus());
        itAssign(bid, DESIGNER, "IT", 1);   // 종류가 다르다
        assertEquals(404, detailGet(bid, DESIGNER).getResponse().getStatus());
        String running = opened(INST2);     // T5 아직 안 끝난 건
        workTasks(running, INST2);
        assertEquals(404, detailGet(running, MEMBER).getResponse().getStatus());
        assertEquals("T9 잘못된 번호", 404, detailGet("x$y", MEMBER).getResponse().getStatus());
        assertEquals(404, detailGet(repeat('a', 65), MEMBER).getResponse().getStatus());
        assertTrue("T9 감사 건 번호는 NONE", count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND BID_CASE_ID='NONE'", D_ACT) >= 1);
    }

    @Test
    public void D4b_개설_전_확정_취소_건은_404다() throws Exception {
        String unconfirmed = preOpenClosed(INST, "UNCONFIRM");   // T6
        assertEquals(404, detailGet(unconfirmed, MEMBER).getResponse().getStatus());
    }

    @Test
    public void D5_재무_관리자는_403_번호_없음은_401_쓰기_방식은_405다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        assertEquals("T7", 403, detailGet(bid, BUDGET).getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND OUTCOME='DENIED' AND ACTOR_EMP_NO=?", D_ACT, BUDGET));
        assertEquals("T8", 401, detailGet(bid, null).getResponse().getStatus());
        String path = "/case-history/work/" + bid + "/detail";
        assertEquals("T14 POST", 405, postJson(path, MEMBER, "{}").getResponse().getStatus());
        assertEquals("T14 PUT", 405, putJson(path, MEMBER, "{}").getResponse().getStatus());
        assertEquals("T14 DELETE", 405, mockMvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path), MEMBER)).andReturn().getResponse().getStatus());
    }

    @Test
    public void D6_중단_건에서_배정이_풀린_옛_디자이너도_열리고_이름은_있거나_빈_목록이다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        itAssign(bid, DESIGNER, "DS", 0);
        MvcResult r = detailGet(bid, DESIGNER);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(deptOf(json(r), "디자이너").path("people").isArray());
        assertNull(forbiddenKey(json(r)));
    }

    @Test
    public void D7_팝업_끝점은_그대로이고_상세_감사와_섞이지_않는다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        MvcResult pop = histGet("/case-history/work/" + bid, MEMBER);   // T18
        assertEquals(text(pop), 200, pop.getResponse().getStatus());
        JsonNode pj = json(pop);
        assertTrue(pj.has("teams") && pj.has("final_files") && !pj.has("depts"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HIST_WORK_VIEW' AND OUTCOME='OK' AND BID_CASE_ID=?", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND BID_CASE_ID=?", D_ACT, bid));
    }

    // ── 184 2단계 ① GET /board-materials/of-case (이력 상세가 이사회 자료 번호를 찾는 길) ──

    private MvcResult ofCase(String bid, String emp) throws Exception {
        return mockMvc.perform(as(get("/board-materials/of-case").param("bid_case_id", bid)
                .header("X-Screen-Id", "case_history").header("X-Button-Id", "board_view"), emp)).andReturn();
    }

    @Test
    public void OC1_끝난_건_자료_있음_같은_팀_영업은_번호를_받고_접근_이력에_via가_남는다() throws Exception {
        String bid = stopped(INST);
        long id = boardMaterial(bid);
        MvcResult r = ofCase(bid, MEMBER);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(id, json(r).path("material_id").asLong());
        assertEquals("CASE_HISTORY", json(r).path("view_basis").asText());
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND DETAIL = 'board-material code=OF_CASE via=HISTORY'") >= 1);
        assertFalse("본문에 사번이 없다", text(r).contains(MEMBER2));
        assertEquals(200, getAs("/board-materials/" + id, MEMBER).getResponse().getStatus());   // 본문은 기존 끝점
        // OC8 — case_history/board_view 머리글로 확정 자료를 읽으면 ACT VIEW 가 이력 화면 이름으로 유효하게 남는다
        MvcResult d = mockMvc.perform(as(get("/board-materials/" + id).header("X-Screen-Id", "case_history").header("X-Button-Id", "board_view"), MEMBER)).andReturn();
        assertEquals(text(d), 200, d.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MATERIAL_ACT WHERE MATERIAL_ID=? AND ACTION_CD='VIEW' AND SCREEN_ID='case_history' AND BUTTON_ID='board_view' AND UI_VALID=1", id));
    }

    @Test
    public void OC2_자기_팀_팀장은_근거_표시_없이_번호를_받고_다른_팀_팀장은_404다() throws Exception {
        String bid = stopped(INST);
        long id = boardMaterial(bid);
        MvcResult own = ofCase(bid, LEAD);
        assertEquals(text(own), 200, own.getResponse().getStatus());
        assertEquals(id, json(own).path("material_id").asLong());
        assertTrue(json(own).path("view_basis").isMissingNode());
        assertEquals(404, ofCase(bid, LEAD2).getResponse().getStatus());
    }

    @Test
    public void OC3_건_번호가_없거나_비었거나_길거나_없는_건이면_404다() throws Exception {
        assertEquals(404, mockMvc.perform(as(get("/board-materials/of-case"), MEMBER)).andReturn().getResponse().getStatus());
        assertEquals(404, ofCase("", MEMBER).getResponse().getStatus());
        assertEquals(404, ofCase("   ", MEMBER).getResponse().getStatus());
        assertEquals(404, ofCase(repeat('z', 65), MEMBER).getResponse().getStatus());
        assertEquals(404, ofCase("NO-SUCH-CASE", MEMBER).getResponse().getStatus());
    }

    @Test
    public void OC4_끝난_건_자료_없음이면_material_id가_null이다() throws Exception {
        String bid = stopped(INST);
        MvcResult r = ofCase(bid, MEMBER);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("material_id").isNull());
    }

    @Test
    public void OC5_진행_중_건은_담당이_아닌_같은_팀_영업에게_404다() throws Exception {
        String bid = opened(INST);   // 담당은 MEMBER2 — MEMBER 는 비담당
        boardMaterial(bid);
        assertEquals(404, ofCase(bid, MEMBER).getResponse().getStatus());
    }

    // ── 보안 R1 보강 — board_view 머리글은 읽기 전용, 쓰기에는 무효 / of-case 404 문구 동일 ──

    private MvcResult boardPostWithUi(String path, String emp, String screen, String button, String body) throws Exception {
        return mockMvc.perform(as(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Screen-Id", screen).header("X-Button-Id", button), emp)).andReturn();
    }

    @Test
    public void OC6_case_history_board_view_머리글로는_이사회_자료_저장이_400_UI_ID_REQUIRED다() throws Exception {
        String bid = stopped(INST);
        long id = boardMaterial(bid);
        for (String emp : new String[]{MEMBER, LEAD}) {
            MvcResult r = boardPostWithUi("/board-materials/" + id + "/snapshots", emp, "case_history", "board_view", "{\"base_snap_no\":1,\"tables\":[]}");
            assertEquals(emp + " " + text(r), 400, r.getResponse().getStatus());
            assertEquals(emp, "UI_ID_REQUIRED", json(r).path("detail").path("code").asText());
        }
        assertEquals("저장되지 않았다", 1, count("SELECT COUNT(*) FROM BOARD_MATERIAL_SNAP WHERE MATERIAL_ID=?", id));
    }

    @Test
    public void OC7_case_history_submit_머리글은_제출_계열_호출에서_무효다() throws Exception {
        String bid = stopped(INST);
        long id = boardMaterial(bid);
        String base = "/board-materials/" + id;
        String[][] calls = {
                {base + "/submit", "{}"},
                {base + "/withdraw", "{}"},
                {base + "/snapshots", "{\"base_snap_no\":1,\"tables\":[]}"},
        };
        for (String[] c : calls) {
            MvcResult r = boardPostWithUi(c[0], MEMBER, "case_history", "submit", c[1]);
            assertEquals(c[0] + " " + text(r), 400, r.getResponse().getStatus());
            assertEquals(c[0], "UI_ID_REQUIRED", json(r).path("detail").path("code").asText());
        }
    }

    @Test
    public void OC9_of_case_404는_다른_팀_팀장_없는_건_65자_모두_본문이_같다() throws Exception {
        String bid = stopped(INST);
        boardMaterial(bid);
        MvcResult otherTeam = ofCase(bid, LEAD2);
        MvcResult missing = ofCase("NO-SUCH-CASE", MEMBER);
        MvcResult tooLong = ofCase(repeat('z', 65), MEMBER);
        assertEquals(404, otherTeam.getResponse().getStatus());
        assertEquals(404, missing.getResponse().getStatus());
        assertEquals(404, tooLong.getResponse().getStatus());
        assertEquals("다른 팀 팀장 = 없는 건", text(missing), text(otherTeam));
        assertEquals("65자 = 없는 건", text(missing), text(tooLong));
    }

    // ── 12-14 b안(NEXT 184 '버튼 노출' 재설계) — 같은 팀 옛 제안서 담당이 [제안서 작업이력 보기]로 2구간만 읽는다(H20~H42) ──
    // 건은 조직 꺼짐에서 먼저 만들고(영업 흐름이 꺼짐 기준이라), 켜짐은 그다음에 쓴다. 가상 사용자는 시험 트랜잭션 안에서만 있다.

    private static final String DS2 = "7130599";    // 디자이너2 — T_SALES_LOCAL (DESIGNER 와 같은 단위로 맞춘다)
    private static final String DS3 = "7130598";    // 디자이너3 — T_BIZ_COURT (다른 단위)
    private static final String IT_L = "6170433";   // 전산팀장(팀 단위) T_IT_LOCAL
    private static final String IT_M = "6170488";   // 전산팀원 T_IT_LOCAL
    private static final String IT_M2 = "6170499";  // 전산팀원 T_IT_COURT(형제 팀)
    private static final String IT_H = "6170400";   // IT 부장(DEPT D_INST_IT, 부장급)
    private static final String IT_D = "6170411";   // DEPT 소속 일반 전산팀원(부장 아님)

    private void insertUser(String emp, String name, String role, String grade, String position, String unit) throws Exception {
        jdbc.update("INSERT INTO USERS (EMP_NO, NAME, ROLE, POSITION_TITLE, APPROVAL_GRADE, STATUS, FAILED_LOGINS, CREATED_AT, UPDATED_AT, ORG_UNIT_CD) "
                + "VALUES (?,?,?,?,?,'ACTIVE',0,'2026-12-14T00:00:00.000000+00:00','2026-12-14T00:00:00.000000+00:00',?)",
                emp, name, role, position, grade, unit);
        flushCache();
    }

    private void setUnit(String emp, String unit) throws Exception {
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD=? WHERE EMP_NO=?", unit, emp);
        flushCache();
    }

    private void orgOn() throws Exception {
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        flushCache();
    }

    private void unitOff(String where) throws Exception {
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE " + where);
        flushCache();
    }

    /** 건 A(끝난 중단 건 + 3팀 작업 + 동료 DS2 의 해제된 DS 배정 — kind 로 종류를 바꾼다). DESIGNER·DS2 는 T_SALES_LOCAL, DS3 은 T_BIZ_COURT. 조직은 아직 꺼짐. */
    private String peerCase(String kind) throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        insertUser(DS2, "가상디자이너2", "디자이너", "NONE", "사원", "T_SALES_LOCAL");
        insertUser(DS3, "가상디자이너3", "디자이너", "NONE", "사원", "T_BIZ_COURT");
        setUnit(DESIGNER, "T_SALES_LOCAL");
        itAssign(bid, DS2, kind, 0);
        return bid;
    }

    private int sc(MvcResult r) {
        return r.getResponse().getStatus();
    }

    /** 다섯 끝점 — 목록·팝업·상세 확인·기관 상세·access·제출서류 목록 — 이 모두 열려 있다. */
    private void assertOpenAll(String bid, String emp) throws Exception {
        JsonNode l = json(histGet("/case-history", emp));
        assertNotNull(emp + " 목록에 있다", row(l, bid));
        assertEquals(emp, 200, sc(histGet("/case-history/work/" + bid, emp)));
        assertEquals(emp, 200, sc(detailGet(bid, emp)));
        assertEquals(emp, 200, sc(histGet("/bidcases/" + bid + "/prep", emp)));
        assertEquals(emp, 200, sc(getAs("/bidcases/" + bid + "/access", emp)));
        assertEquals(emp, 200, sc(getAs("/bidcases/" + bid + "/prep/submit-docs", emp)));
    }

    /** 위 끝점이 모두 닫혀 있다(목록에 없고 나머지는 404). */
    private void assertHiddenAll(String bid, String emp) throws Exception {
        MvcResult l = histGet("/case-history", emp);
        assertEquals(emp, 200, sc(l));
        assertNull(emp + " 목록에 없다", row(json(l), bid));
        assertEquals(emp, 404, sc(histGet("/case-history/work/" + bid, emp)));
        assertEquals(emp, 404, sc(detailGet(bid, emp)));
        assertEquals(emp, 404, sc(histGet("/bidcases/" + bid + "/prep", emp)));
        assertEquals(emp, 404, sc(getAs("/bidcases/" + bid + "/access", emp)));
        assertEquals(emp, 404, sc(getAs("/bidcases/" + bid + "/prep/submit-docs", emp)));
    }

    @Test
    public void H20_본인_해제_배정만으로도_상세는_PROPOSAL_HISTORY로_열리고_이름과_내려받기_단서가_없다() throws Exception {
        String bid = stopped(INST);
        workTasks(bid, INST);
        memos(bid);
        itAssign(bid, DESIGNER, "DS", 0);   // 꺼짐 = 본인만
        MvcResult r = histGet("/bidcases/" + bid + "/prep", DESIGNER);
        assertEquals(text(r), 200, sc(r));
        JsonNode j = json(r);
        assertEquals("PROPOSAL_HISTORY", j.path("view_basis").asText());
        assertEquals(0, j.path("tasks").size());
        assertEquals(0, j.path("stages").size());
        assertEquals(0, j.path("assignees").size());
        assertTrue(j.path("confirmed_by").isNull());
        assertTrue(j.path("case_status").isNull());
        assertNull(firstEmpNoKey(j));
        for (JsonNode f : j.path("proposal_final")) {
            assertTrue(f.path("approver_name").isNull());
            assertTrue(f.path("task_id").isNull());
        }
        for (java.util.Map.Entry<String, JsonNode> e : iterable(j.path("viewer").fields())) {
            if (e.getValue().isBoolean()) { assertFalse("viewer." + e.getKey(), e.getValue().asBoolean()); }
        }
        assertFalse("영업 담당 이름이 없다", text(r).contains("윤서준"));
        assertFalse("확정본 결재자 이름이 없다", text(r).contains("표부장"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='VIEW' AND TASK_CD='VIEW_PROP_HISTORY' AND OUTCOME='OK' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", bid, DESIGNER));
        // H30 — 접근 이력은 ' nobid=E' 로 끝난다(사번·이름 없음)
        assertEquals(1, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND REQ_PATH=? AND DETAIL LIKE '% nobid=E'", "/bidcases/" + bid + "/prep"));
        assertEquals(0, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND REQ_PATH=? AND DETAIL LIKE ?", "/bidcases/" + bid + "/prep", "%" + DESIGNER + "%"));
    }

    private static <T> Iterable<T> iterable(final Iterator<T> it) {
        return new Iterable<T>() { @Override public Iterator<T> iterator() { return it; } };
    }

    @Test
    public void H20b_H20c_협약_완료_건은_해제된_배정이면_PROPOSAL_HISTORY_활성_배정이면_PROPOSAL_ASSIGNEE다() throws Exception {
        String bid = opened(INST);   // 활성 상태(IN_PROGRESS)
        mark(bid, "CEREMONY", "DONE");
        workTasks(bid, INST);
        itAssign(bid, DESIGNER, "DS", 0);
        MvcResult a = histGet("/bidcases/" + bid + "/prep", DESIGNER);
        assertEquals(text(a), 200, sc(a));
        assertEquals("PROPOSAL_HISTORY", json(a).path("view_basis").asText());
        jdbc.update("UPDATE BID_IT_ASSIGNMENT SET ACTIVE_YN=1 WHERE BID_CASE_ID=? AND EMP_NO=?", bid, DESIGNER);
        flushCache();
        MvcResult b = histGet("/bidcases/" + bid + "/prep", DESIGNER);
        assertEquals(text(b), 200, sc(b));
        assertEquals("지금 동작 고정 — 활성 담당은 기존 경로", "PROPOSAL_ASSIGNEE", json(b).path("view_basis").asText());
    }

    @Test
    public void H21_H22_H23_H23b_H24_H28_닫히는_경로() throws Exception {
        // H21 종류가 다른 배정(DS 역할인데 IT 행) / H22 배정 없는 디자이너
        String a = stopped(INST);
        workTasks(a, INST);
        itAssign(a, DESIGNER, "IT", 0);
        assertEquals(404, sc(histGet("/bidcases/" + a + "/prep", DESIGNER)));
        assertEquals(404, sc(getAs("/bidcases/" + a + "/access", DESIGNER)));
        assertEquals(404, sc(getAs("/bidcases/" + a + "/prep/submit-docs", DESIGNER)));
        assertEquals(404, sc(histGet("/bidcases/" + a + "/prep", ADMIN)));   // H22 — 배정받은 적 없는 전산 계열
        // H23 진행 중(끝나지 않은) 건 + 해제된 DS 배정
        String run = opened(INST2);
        workTasks(run, INST2);
        itAssign(run, DESIGNER, "DS", 0);
        assertEquals(404, sc(histGet("/bidcases/" + run + "/prep", DESIGNER)));
        // H13 처럼 결과를 지워 되돌린 건
        mark(run, "RESULT", "LOST");
        assertEquals(200, sc(histGet("/bidcases/" + run + "/prep", DESIGNER)));
        jdbc.update("DELETE FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='RESULT'", run);
        flushCache();
        assertEquals(404, sc(histGet("/bidcases/" + run + "/prep", DESIGNER)));
        // H23b 끝난 건이지만 3팀 작업(TASKS)이 없음
        String noTask = stopped(INST);
        jdbc.update("DELETE FROM TASKS WHERE BID_CASE_ID=?", noTask);
        itAssign(noTask, DESIGNER, "DS", 0);
        assertEquals(404, sc(histGet("/bidcases/" + noTask + "/prep", DESIGNER)));
        // H24 사유·행위자 줄은 계속 닫혀 있다
        String ok = stopped(INST);
        workTasks(ok, INST);
        itAssign(ok, DESIGNER, "DS", 0);
        assertEquals(200, sc(histGet("/bidcases/" + ok + "/prep", DESIGNER)));
        assertEquals(404, sc(getAs("/bidcases/" + ok + "/prep/history", DESIGNER)));
        // H28 비활성 사용자
        jdbc.update("UPDATE USERS SET STATUS='LOCKED' WHERE EMP_NO=?", DESIGNER);
        flushCache();
        assertTrue("비활성이면 열리지 않는다", sc(histGet("/bidcases/" + ok + "/prep", DESIGNER)) != 200);
    }

    @Test
    public void H31_켜짐_같은_단위_디자이너가_맡았던_건은_목록_팝업_상세확인_기관상세_access_제출서류가_모두_열린다() throws Exception {
        String bid = peerCase("DS");
        orgOn();
        MvcResult lr = histGet("/case-history", DESIGNER);
        assertEquals(text(lr), 200, sc(lr));
        JsonNode row = row(json(lr), bid);
        assertNotNull("같은 단위 동료의 건이 목록에 있다", row);
        assertTrue(row.path("can_view_work_stage").asBoolean());
        assertFalse("기관 상세 전체(영업 계열 전용)는 열리지 않는다", row.path("can_view_detail").asBoolean());
        assertOpenAll(bid, DESIGNER);
        JsonNode d = json(detailGet(bid, DESIGNER));
        assertEquals("디자이너", d.path("my_team").asText());
        assertTrue(deptOf(d, "디자이너").path("own").asBoolean());
        assertFalse(deptOf(d, "영업").path("own").asBoolean());
        assertEquals("PROPOSAL_HISTORY", json(histGet("/bidcases/" + bid + "/prep", DESIGNER)).path("view_basis").asText());
        assertEquals("assertOpenAll 의 1회 + 위 1회", 2, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='VIEW' AND TASK_CD='VIEW_PROP_HISTORY' AND OUTCOME='OK' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", bid, DESIGNER));
        // S2 — 본인 배정 행이 없고 동료 행만이라 감사 구분은 TEAM(사번은 싣지 않는다)
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD='HIST_WORK_VIEW' AND OUTCOME='OK' AND TASK_CD='TEAM' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", bid, DESIGNER) >= 1);
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND OUTCOME='OK' AND TASK_CD='TEAM' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", D_ACT, bid, DESIGNER) >= 1);
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD IN ('HIST_WORK_VIEW','HIST_WORK_DETAIL') AND TASK_CD='ASSIGNED' AND BID_CASE_ID=?", bid));
        // 본인 행이 있으면 ASSIGNED
        itAssign(bid, DESIGNER, "DS", 0);
        assertEquals(200, sc(detailGet(bid, DESIGNER)));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD=? AND OUTCOME='OK' AND TASK_CD='ASSIGNED' AND BID_CASE_ID=? AND ACTOR_EMP_NO=?", D_ACT, bid, DESIGNER));
    }

    @Test
    public void H32_H33_H34_H35_H37_H38_범위_밖은_모두_404다() throws Exception {
        // H32 배정자가 다른 단위
        String a = peerCase("DS");
        setUnit(DS2, "T_BIZ_COURT");
        orgOn();
        assertHiddenAll(a, DESIGNER);
        // H37 켜진 뒤 같은 단위로 돌려놓으면 열리고, 다시 다른 단위로 옮기면(지금 조직 기준) 닫힌다
        setUnit(DS2, "T_SALES_LOCAL");
        assertOpenAll(a, DESIGNER);
        setUnit(DS2, "T_BIZ_COURT");
        assertHiddenAll(a, DESIGNER);
        // H34 단위가 사용 중지면 본인만
        setUnit(DS2, "T_SALES_LOCAL");
        unitOff("UNIT_CD='T_SALES_LOCAL'");
        assertHiddenAll(a, DESIGNER);
    }

    @Test
    public void H33_꺼짐은_본인만이라_동료_건은_404다() throws Exception {
        String a = peerCase("DS");   // 조직 꺼짐 그대로
        assertHiddenAll(a, DESIGNER);
        itAssign(a, DESIGNER, "DS", 0);   // 본인 행이 있으면 열린다(옛 규칙)
        assertOpenAll(a, DESIGNER);
    }

    @Test
    public void H35_동료의_배정_종류가_IT면_디자이너에게_404다() throws Exception {
        String a = peerCase("IT");
        orgOn();
        assertHiddenAll(a, DESIGNER);
    }

    @Test
    public void H38_조직이_깨지면_목록은_비고_상세는_404다() throws Exception {
        String a = peerCase("DS");
        orgOn();
        assertOpenAll(a, DESIGNER);
        unitOff("UNIT_LEVEL='DEPT'");   // 사용 중 DEPT 0 = BROKEN
        MvcResult l = histGet("/case-history", DESIGNER);
        assertEquals(text(l), 200, sc(l));
        assertEquals(0, json(l).path("rows").size());
        assertEquals(404, sc(histGet("/bidcases/" + a + "/prep", DESIGNER)));
        assertEquals(404, sc(histGet("/case-history/work/" + a, DESIGNER)));
    }

    @Test
    public void H36_S1_전산_팀과_IT_부장_범위_형제_팀_조건_밖_부서_직원_사용_중지_하위_단위() throws Exception {
        String b = stopped(INST);    // 건 B — T_IT_LOCAL 전산팀원이 맡았던 건
        workTasks(b, INST);
        String c = stopped(INST2);   // 건 C — 형제 팀(T_IT_COURT) 전산팀원이 맡았던 건
        workTasks(c, INST2);
        insertUser(IT_L, "가상전산팀장", "전산팀장", "TEAM_LEAD", "팀장", "T_IT_LOCAL");
        insertUser(IT_M, "가상전산팀원1", "전산팀", "NONE", "사원", "T_IT_LOCAL");
        insertUser(IT_M2, "가상전산팀원2", "전산팀", "NONE", "사원", "T_IT_COURT");
        insertUser(IT_H, "가상전산부장", "전산팀장", "DEPT_HEAD", "부장", "D_INST_IT");
        insertUser(IT_D, "가상전산부서원", "전산팀", "NONE", "사원", "D_INST_IT");
        itAssign(b, IT_M, "IT", 0);
        itAssign(c, IT_M2, "IT", 0);
        orgOn();
        assertOpenAll(b, IT_L);        // 같은 팀 단위 — 전산팀장도 동료
        assertOpenAll(b, IT_M);
        assertHiddenAll(c, IT_L);      // 형제 팀 건은 닫힘
        assertHiddenAll(b, IT_M2);
        assertOpenAll(c, IT_M2);
        assertOpenAll(b, IT_H);        // S1 — IT 부장은 산하 팀 전산팀원 건을 모두 본다
        assertOpenAll(c, IT_H);
        assertHiddenAll(b, IT_D);      // DEPT 소속 일반 전산팀원 — 정확히 같은 단위만이라 하위 팀 건은 404
        assertHiddenAll(c, IT_D);
        unitOff("UNIT_CD='T_IT_COURT'");   // 사용 중지 하위 단위는 부장 묶음에서 빠진다
        assertOpenAll(b, IT_H);
        assertHiddenAll(c, IT_H);
    }

    @Test
    public void H29_버튼이_켜진_행은_상세가_모두_200이다_디자이너_켜짐_전산_켜짐_꺼짐() throws Exception {
        // 디자이너·켜짐
        String a = peerCase("DS");
        String b = stopped(INST2);   // 건 만들기는 조직 꺼짐에서 먼저(켜짐이면 팀 결재선 409)
        workTasks(b, INST2);
        insertUser(IT_M, "가상전산팀원1", "전산팀", "NONE", "사원", "T_IT_LOCAL");
        insertUser(IT_L, "가상전산팀장", "전산팀장", "TEAM_LEAD", "팀장", "T_IT_LOCAL");
        insertUser(IT_H, "가상전산부장", "전산팀장", "DEPT_HEAD", "부장", "D_INST_IT");
        itAssign(b, IT_M, "IT", 0);
        orgOn();
        int shown = 0;
        for (JsonNode r : json(histGet("/case-history", DESIGNER)).path("rows")) {
            if (r.path("can_view_work_stage").asBoolean()) {
                shown++;
                assertEquals(r.path("bid_case_id").asText(), 200, sc(histGet("/bidcases/" + r.path("bid_case_id").asText() + "/prep", DESIGNER)));
            }
        }
        assertTrue("버튼이 켜진 행이 있어야 불변식이 의미가 있다", shown >= 1);
        // 전산·켜짐(IT 부장 포함)
        for (String emp : new String[]{IT_M, IT_L, IT_H}) {
            int n = 0;
            for (JsonNode r : json(histGet("/case-history", emp)).path("rows")) {
                if (r.path("can_view_work_stage").asBoolean()) {
                    n++;
                    assertEquals(emp + " " + r.path("bid_case_id").asText(), 200, sc(histGet("/bidcases/" + r.path("bid_case_id").asText() + "/prep", emp)));
                }
            }
            assertTrue(emp + " 버튼이 켜진 행", n >= 1);
        }
        assertNotNull(a);
    }

    @Test
    public void H29b_꺼짐에서도_본인_행만_목록에_있고_버튼이_켜진_행은_상세가_200이다() throws Exception {
        String own = stopped(INST);
        workTasks(own, INST);
        String other = stopped(INST2);
        workTasks(other, INST2);
        insertUser(IT_M, "가상전산팀원1", "전산팀", "NONE", "사원", "T_IT_LOCAL");
        insertUser(IT_L, "가상전산팀장", "전산팀장", "TEAM_LEAD", "팀장", "T_IT_LOCAL");
        itAssign(own, IT_M, "IT", 0);
        itAssign(other, IT_L, "IT", 0);   // 꺼짐 = 본인만 — IT_M 에게 other 는 없다
        JsonNode l = json(histGet("/case-history", IT_M));
        assertNotNull(row(l, own));
        assertNull(row(l, other));
        for (JsonNode r : l.path("rows")) {
            if (r.path("can_view_work_stage").asBoolean()) {
                assertEquals(200, sc(histGet("/bidcases/" + r.path("bid_case_id").asText() + "/prep", IT_M)));
            }
        }
        assertEquals(404, sc(histGet("/bidcases/" + other + "/prep", IT_M)));
    }

    @Test
    public void H40_이름_가림_그물_탈락_마무리_확정본_결재자_입찰_없음_알림이_실제로_있어도_가려진다() throws Exception {
        // 활성 상태 + 결과 탈락(끝난 종류 DROPPED) + 탈락 마무리 + 확정본 결재자 + 입찰 없음 회차
        String bid = opened(INST);   // 담당 윤서준(MEMBER2), 활성
        mark(bid, "RESULT", "LOST");
        workTasks(bid, INST);
        jdbc.update("INSERT INTO BID_PREP_LOST_FINISH (BID_CASE_ID, RESULT_REV_NO, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, NOTIFIED_CNT, FINISHED_AT)"
                + " VALUES (?, 1, ?, '가상마무리자', 0, 'prep_board', 'lost_finish', 1, 0, ?)", bid, MEMBER2, today() + "T10:00:00+09:00");
        jdbc.update("UPDATE INSTITUTIONS SET LAST_BID = ? WHERE INSTITUTION_ID = ?", "2022-10-18", INST);
        jdbc.update("INSERT INTO NOTICE_ROUND (INSTITUTION_ID, ROUND_SEQ, SOURCE_CD, ANCHOR_LAST_BID, OPENED_AT, OPENED_BY, CLOSED_AT, CLOSE_REASON_CD, CLOSED_BY, CLOSED_LAST_BID)"
                + " VALUES (?, 1, 'INST_DATA', '2022-10-18', '2026-11-18T09:00:00+09:00', ?, ?, 'NO_BID', ?, '2022-10-18')",
                INST, LEAD, today() + "T10:00:00+09:00", LEAD);
        for (int rev = 1; rev <= 2; rev++) {
            jdbc.update("INSERT INTO NOTICE_ROUND_LOG (INSTITUTION_ID, ROUND_SEQ, REV_NO, STATUS_CD, ACTIVE_PREP, SNAP_DUE_CONFIRMED, HANDLER_EMP_NO, HANDLER_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, HANDLED_AT)"
                    + " VALUES (?, 1, ?, ?, 1, 0, ?, '가상기록자', 0, 'bid_notice', 'save_confirmed', 1, ?)",
                    INST, rev, rev == 1 ? "DELAYED" : "NO_BID", LEAD, today() + "T10:00:00+09:00");
        }
        insertUser(DS2, "가상디자이너2", "디자이너", "NONE", "사원", "T_SALES_LOCAL");
        setUnit(DESIGNER, "T_SALES_LOCAL");
        itAssign(bid, DS2, "DS", 0);
        // 시험 데이터가 정말 알림을 만든다는 확인 — 꺼짐에서 활성 담당 영업이 열면 알림이 있다(없으면 아래 null 단정이 아무것도 못 지킨다)
        JsonNode sales = json(histGet("/bidcases/" + bid + "/prep", MEMBER2));
        assertTrue("준비 데이터가 입찰 없음 알림을 만든다: " + sales.path("nobid_notice"), sales.path("nobid_notice").path("applicable").asBoolean());
        orgOn();
        MvcResult r = histGet("/bidcases/" + bid + "/prep", DESIGNER);
        assertEquals(text(r), 200, sc(r));
        JsonNode j = json(r);
        assertEquals("PROPOSAL_HISTORY", j.path("view_basis").asText());
        assertTrue("입찰 없음 알림은 닫힌다", j.path("nobid_notice").isNull());
        assertTrue(j.path("case_status").isNull());
        assertTrue(j.path("stage_name").isNull());
        assertTrue(j.path("end_kind").isNull());
        assertTrue("탈락 마무리 이름이 가려진다", j.path("lost_finish").path("by_name").isNull());
        assertFalse(j.path("lost_finish").path("can_finish").asBoolean());
        for (JsonNode f : j.path("proposal_final")) {
            assertTrue(f.path("approver_name").isNull());
            assertTrue(f.path("task_id").isNull());
        }
        for (java.util.Map.Entry<String, JsonNode> e : iterable(j.path("proposal_submit").fields())) {
            if (e.getValue().isBoolean()) { assertFalse("proposal_submit." + e.getKey(), e.getValue().asBoolean()); }
        }
        String body = text(r);
        for (String name : new String[]{"가상마무리자", "표부장", "윤서준", "가상기록자"}) {
            assertFalse("이름이 샌다: " + name, body.contains(name));
        }
        assertNull(firstEmpNoKey(j));
        assertEquals(0, j.path("assignees").size());
        assertEquals(1, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND REQ_PATH=? AND DETAIL LIKE '% nobid=E'", "/bidcases/" + bid + "/prep"));
    }

    @Test
    public void H41_H42_access는_2구간_읽기만_제출서류는_읽기_전용이고_via가_남는다() throws Exception {
        String a = peerCase("DS");
        orgOn();
        MvcResult ac = getAs("/bidcases/" + a + "/access", DESIGNER);
        assertEquals(text(ac), 200, sc(ac));
        JsonNode aj = json(ac).path("access");   // 응답은 {bid_case_id, access:{basis,sections,…}}
        assertEquals("PROPOSAL_HISTORY", aj.path("basis").asText());
        assertEquals("NONE", aj.path("sections").path("prep").asText());
        assertEquals("READ", aj.path("sections").path("proposal").asText());
        assertEquals("NONE", aj.path("sections").path("after").asText());
        assertTrue(aj.path("view_requests").isNull());
        assertFalse(aj.path("proposal_assign").path("enabled").asBoolean());
        MvcResult sd = getAs("/bidcases/" + a + "/prep/submit-docs", DESIGNER);
        assertEquals(text(sd), 200, sc(sd));
        JsonNode sj = json(sd);
        assertFalse(sj.path("can_edit").asBoolean());
        assertFalse(sj.path("can_check").asBoolean());
        assertTrue(sj.path("import").isNull());
        assertEquals("PROPOSAL_HISTORY", sj.path("view_basis").asText());
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND REQ_PATH=? AND DETAIL LIKE '% via=proposal'", "/bidcases/" + a + "/prep/submit-docs") >= 1);
    }

    @Test
    public void H39_읽기가_열려도_쓰기는_모두_막히고_행_수가_그대로다() throws Exception {
        String a = peerCase("DS");
        orgOn();
        assertEquals(200, sc(histGet("/bidcases/" + a + "/prep", DESIGNER)));
        int attach = count("SELECT COUNT(*) FROM BID_PREP_ATTACH");
        int checks = count("SELECT COUNT(*) FROM BID_PREP_CHECK");
        int assign = count("SELECT COUNT(*) FROM BID_ASSIGNMENT");
        int itAssign = count("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT");
        tryWrites(a, DESIGNER, true);
        assertEquals(404, sc(getAs("/bidcases/" + a + "/proposal-workspace", DESIGNER)));
        assertEquals(404, sc(getAs("/bidcases/" + a + "/prep/history", DESIGNER)));
        assertEquals(404, sc(getAs("/bidcases/" + a + "/prep/attachments", DESIGNER)));
        assertEquals(attach, count("SELECT COUNT(*) FROM BID_PREP_ATTACH"));
        assertEquals(checks, count("SELECT COUNT(*) FROM BID_PREP_CHECK"));
        assertEquals(assign, count("SELECT COUNT(*) FROM BID_ASSIGNMENT"));
        assertEquals(itAssign, count("SELECT COUNT(*) FROM BID_IT_ASSIGNMENT"));
        assertEquals("CANCELLED", state(a));
    }

    @Test
    public void H43_관심_건은_배정_행이_있어도_404다() throws Exception {
        String a = peerCase("DS");
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH' WHERE BID_CASE_ID = ?", a);
        orgOn();
        assertEquals(404, sc(histGet("/bidcases/" + a + "/prep", DESIGNER)));
        assertEquals(404, sc(getAs("/bidcases/" + a + "/access", DESIGNER)));
        assertEquals(404, sc(getAs("/bidcases/" + a + "/prep/submit-docs", DESIGNER)));
        assertEquals(404, sc(histGet("/case-history/work/" + a, DESIGNER)));
        assertNull(row(json(histGet("/case-history", DESIGNER)), a));
    }
}
