package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.AppProperties;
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
}
