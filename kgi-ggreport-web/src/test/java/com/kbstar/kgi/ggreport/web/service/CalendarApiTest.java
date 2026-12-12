package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kbstar.kgi.ggreport.web.AppTest;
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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 152 — GET /me/calendar(머리 띠 [주요 일정] 달력). 준비는 ExecHomeApiTest 와 같다(L01 가상 시드, 조직 켬, 건 A 진행 중, 1대리 담당, 부서 D_INST_SALES).
 * 줄 상한(itemCap)을 낮춰야 해서 CalendarService 와 같은 패키지에 둔다(package-private 값, 끝나면 되돌린다).
 * 등장인물(모두 가상): 9대표 1290574 · 10본부장 1473958(본부장) · 3부장 2674805(영업부장 D_INST_SALES) · 12부장 3806152(영업부장 D_INST_BIZ) ·
 * 1대리 3918264(담당) · 윤서준 3361829(영업팀, 같은 팀) · 강팀장 5047192(영업팀장) · 13팀장 4159283(영업팀장, 다른 팀) ·
 * 5대리 4482971(전산팀 — 관리자 메뉴 기본) · 4사원 7130526 · 7대리 1857403(예산팀).
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class CalendarApiTest {

    private static final String CEO = "1290574";
    private static final String EXEC_HEAD = "1473958";
    private static final String HEAD = "2674805";
    private static final String HEAD_OTHER = "3806152";
    private static final String SALES = "3918264";
    private static final String MATE = "3361829";
    private static final String LEAD = "5047192";
    private static final String OTHER_LEAD = "4159283";
    private static final String IT = "4482971";
    private static final String DESIGNER = "7130526";
    private static final String FIN = "1857403";
    private static final String INST = "nowon";
    private static final String PLACE = "본점 대회의실";
    private static final Pattern EMP7 = Pattern.compile("(?<![0-9])[0-9]{7}(?![0-9])");

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    private final ObjectMapper om = new ObjectMapper();

    private String bid;
    private String day;     // 오늘 + 10일 — PT·이사회 계획일
    private String month;   // day 가 든 달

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
        MvcResult r = mockMvc.perform(post("/preps").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"" + INST + "\"}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
        assertEquals("준비: 건 부서가 확정자(1대리)의 부서여야 한다", "D_INST_SALES",
                jdbc.queryForObject("SELECT DEPT_CD FROM BID_CASE_DEPT WHERE BID_CASE_ID = ?", String.class, bid));
        day = today(10);
        month = day.substring(0, 7);
        planStep("PT", day, 0);
        planStep("BOARD", day, 0);
    }

    @After
    public void 상한_복원() {
        CalendarService.itemCap = CalendarService.ITEM_CAP;
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args).intValue();
    }

    private static String today(int plus) {
        return LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(plus).toString();
    }

    /** 단계 계획일 저장(영업 담당). PT 는 일반, 이사회는 화면·버튼(prep_detail/plan_set)이 유효해야 한다. */
    private void planStep(String step, String date, int base) throws Exception {
        MvcResult r = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/" + step).contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + date + "\",\"base_rev\":" + base + "}").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", "plan_set")).andReturn();
        assertEquals("준비: " + step + " 계획일 저장 " + text(r), 200, r.getResponse().getStatus());
    }

    /** 행사 시각·장소 저장(영업 담당) — 달력의 장소·시각 노출 범위를 보려고 쓴다. */
    private void saveEvent(String ev) throws Exception {
        ObjectNode n = om.createObjectNode();
        n.put("start_time", "14:00");
        n.put("place", PLACE);
        n.put("attend_ceo", "ATTEND");
        n.put("attend_exec_head", "UNSET");
        n.put("attend_dept_head", "ATTEND");
        ArrayNode a = n.putArray("attend_dept_cds");
        a.add("D_INST_SALES");
        n.put("memo", "가상 메모");
        n.put("base_rev", 0);
        MvcResult r = mockMvc.perform(put("/bidcases/" + bid + "/events/" + ev).contentType(MediaType.APPLICATION_JSON)
                .characterEncoding("UTF-8").content(n.toString().getBytes(StandardCharsets.UTF_8))
                .header("X-Emp-No", SALES).header("X-Screen-Id", "event_sched").header("X-Button-Id", "edit_save")).andReturn();
        assertEquals("준비: 행사 일정 저장 " + text(r), 200, r.getResponse().getStatus());
    }

    private MvcResult cal(String emp, String query) throws Exception {
        return cal(emp, query, "cal_open");
    }

    private MvcResult cal(String emp, String query, String button) throws Exception {
        return mockMvc.perform(get("/me/calendar" + (query == null || query.isEmpty() ? "" : "?" + query))
                .header("X-Emp-No", emp).header("X-Screen-Id", "hdr_calendar").header("X-Button-Id", button)).andReturn();
    }

    /** 200 이어야 하는 읽기 — 본문 JSON. */
    private JsonNode ok(String emp, String query) throws Exception {
        MvcResult r = cal(emp, query);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
    }

    private static JsonNode eventOf(JsonNode body, String bidCaseId, String ev) {
        for (JsonNode n : body.path("events")) {
            if (bidCaseId.equals(n.path("bid_case_id").asText()) && ev.equals(n.path("event_cd").asText())) {
                return n;
            }
        }
        return null;
    }

    private boolean has(JsonNode body, String ev) {
        return eventOf(body, bid, ev) != null;
    }

    private boolean hasBid(JsonNode body) {
        for (JsonNode n : body.path("events")) { if (bid.equals(n.path("bid_case_id").asText())) { return true; } }
        for (JsonNode n : body.path("deadlines")) { if (bid.equals(n.path("bid_case_id").asText())) { return true; } }
        return false;
    }

    private static void assertNoEmpNo(String body) {
        for (String e : new String[]{CEO, EXEC_HEAD, HEAD, HEAD_OTHER, SALES, MATE, LEAD, OTHER_LEAD, IT, DESIGNER, FIN}) {
            assertFalse("응답에 사번이 실렸다", body.contains(e));
        }
        String s = body.replaceAll("\"(bid_case_id|institution_id)\":\"[^\"]*\"", "");
        assertFalse("응답에 7자리 숫자가 있다", EMP7.matcher(s).find());
    }

    private void assignActive(String emp, String kind) {
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, ?, 1, ?, ?)",
                bid, emp, kind, SALES, "2026-12-07T00:00:00+09:00");
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void 공고가_없으면_수기_마감일이_제출_마감으로_manual_근거와_함께_실린다() throws Exception {
        planStep("FINAL_SUBMIT_DUE", day, 0);
        JsonNode due = null;
        for (JsonNode n : ok(SALES, "month=" + month).path("deadlines")) {
            if (bid.equals(n.path("bid_case_id").asText())) { due = n.path("submit_deadline"); }
        }
        assertNotNull(due);
        assertEquals(day, due.path("date").asText());
        assertEquals("manual", due.path("basis").asText());
    }

    @Test
    public void 영업팀원은_기본으로_내_담당_건을_보고_사번없이_no_store_감사가_남는다() throws Exception {
        MvcResult r = cal(SALES, "month=" + month);
        String body = text(r);
        assertEquals(body, 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(r);
        assertEquals("MINE", b.path("view").path("cd").asText());
        assertEquals("mine", b.path("view").path("scope").asText());
        assertEquals(2, b.path("view").path("scope_options").size());
        assertEquals(month, b.path("month").asText());
        assertTrue(has(b, "PT"));
        assertTrue(has(b, "BOARD"));
        assertEquals(day, eventOf(b, bid, "PT").path("plan_date").asText());
        assertFalse("기관 번호가 실렸다", body.contains("\"institution_id\""));
        assertFalse("담당 이름이 실렸다", body.contains("assignee"));
        assertFalse("메모가 실렸다", body.contains("\"memo\""));
        assertNoEmpNo(body);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'MAIN_CAL_LIST' AND OUTCOME = 'OK' AND TASK_CD = 'CAL_MINE' AND ACTOR_EMP_NO = ?"
                + " AND SCREEN_ID = 'hdr_calendar' AND BUTTON_ID = 'cal_open' AND UI_VALID = 1", SALES));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'MAIN_CAL_ROW' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?"
                + " AND SCREEN_ID = 'hdr_calendar' AND BUTTON_ID = 'cal_open' AND UI_VALID = 1", bid, SALES));
    }

    @Test
    public void 같은_팀원은_기본에서_안보이고_팀_일정으로_보인다() throws Exception {
        assertFalse(hasBid(ok(MATE, "month=" + month)));
        JsonNode team = ok(MATE, "month=" + month + "&scope=team");
        assertEquals("TEAM", team.path("view").path("cd").asText());
        assertTrue(has(team, "PT"));
    }

    @Test
    public void 팀장은_자기_팀_건을_보고_다른_팀_팀장은_못본다() throws Exception {
        JsonNode lead = ok(LEAD, "month=" + month);
        assertEquals("TEAM", lead.path("view").path("cd").asText());
        assertEquals(0, lead.path("view").path("scope_options").size());
        assertTrue(has(lead, "PT"));
        assertFalse(hasBid(ok(OTHER_LEAD, "month=" + month)));
    }

    @Test
    public void 대표_본부장_같은부서_부장은_보고_다른부서_부장은_못본다() throws Exception {
        JsonNode ceo = ok(CEO, "month=" + month);
        assertEquals("ALL", ceo.path("view").path("cd").asText());
        assertTrue(has(ceo, "PT"));
        JsonNode exec = ok(EXEC_HEAD, "month=" + month);
        assertEquals("MULTI", exec.path("view").path("cd").asText());
        assertTrue(has(exec, "PT"));
        JsonNode head = ok(HEAD, "month=" + month);
        assertEquals("DEPT", head.path("view").path("cd").asText());
        assertTrue(has(head, "PT"));
        JsonNode other = ok(HEAD_OTHER, "month=" + month);
        assertEquals("DEPT", other.path("view").path("cd").asText());
        assertFalse(hasBid(other));
    }

    @Test
    public void 재무는_가격결정위원회와_이사회만_보고_마감은_없고_장소_시각은_null() throws Exception {
        saveEvent("BOARD");
        JsonNode fin = ok(FIN, "month=" + month);
        assertEquals("FINANCE", fin.path("view").path("cd").asText());
        assertFalse(fin.path("view").path("deadlines").asBoolean());
        assertTrue(has(fin, "BOARD"));
        assertFalse(has(fin, "PT"));
        assertEquals(0, fin.path("deadlines").size());
        JsonNode board = eventOf(fin, bid, "BOARD");
        assertTrue("security L2 — 재무에게 장소가 나가면 안 된다", board.path("place").isNull());
        assertTrue("security L2 — 재무에게 시각이 나가면 안 된다", board.path("start_time").isNull());
        JsonNode sales = eventOf(ok(SALES, "month=" + month), bid, "BOARD");
        assertEquals("영업 범위에는 장소가 실린다", PLACE, sales.path("place").asText());
        assertEquals("14:00", sales.path("start_time").asText());
    }

    @Test
    public void 디자이너는_배정_건의_제안발표만_보고_이사회는_허가_뒤에_보인다() throws Exception {
        saveEvent("PT");
        saveEvent("BOARD");
        JsonNode before = ok(DESIGNER, "month=" + month);
        assertEquals("ASSIGNED", before.path("view").path("cd").asText());
        assertEquals(0, before.path("events").size());
        assignActive(DESIGNER, "DS");
        flushCache();
        JsonNode assigned = ok(DESIGNER, "month=" + month);
        assertTrue(has(assigned, "PT"));
        assertFalse("허가 전 이사회는 가려진다", has(assigned, "BOARD"));
        assertTrue(assigned.path("view").path("section_limited").asBoolean());
        assertEquals("제안 발표(PT)의 장소는 담당자에게 실린다", PLACE, eventOf(assigned, bid, "PT").path("place").asText());
        jdbc.update("INSERT INTO BID_PROPOSAL_REQ (REQ_ID, BID_CASE_ID, KIND_CD, SECTION_CD, SUBJECT_EMP_NO, REQUESTER_EMP_NO, APPROVER_EMP_NO, STATUS_CD, OPEN_KEY, CREATED_AT)"
                + " VALUES (990001, ?, 'VIEW', 'PREP', ?, ?, ?, 'APPROVED', NULL, ?)", bid, DESIGNER, DESIGNER, LEAD, "2026-12-07T00:00:00+09:00");
        JsonNode granted = ok(DESIGNER, "month=" + month);
        JsonNode board = eventOf(granted, bid, "BOARD");
        assertNotNull("승인된 1구간 열람 뒤에는 이사회 날짜가 보인다", board);
        assertTrue("security L2 — 제안 발표가 아닌 행사의 장소는 담당자에게 null", board.path("place").isNull());
    }

    @Test
    public void 관리자_전산은_전체를_보되_자기_배정_건은_구간을_가린다() throws Exception {
        JsonNode all = ok(IT, "month=" + month);
        assertEquals("ADMIN", all.path("view").path("cd").asText());
        assertTrue(has(all, "PT"));
        assertTrue(has(all, "BOARD"));
        assertFalse(all.path("view").path("section_limited").asBoolean());
        assignActive(IT, "IT");
        flushCache();
        JsonNode limited = ok(IT, "month=" + month);
        assertEquals("ADMIN", limited.path("view").path("cd").asText());
        assertTrue(has(limited, "PT"));
        assertFalse("자기 배정 건의 이사회는 가려진다", has(limited, "BOARD"));
        assertTrue(limited.path("view").path("section_limited").asBoolean());
    }

    @Test
    public void 관리자_전산에게_역할과_다른_종류의_활성_줄이_있어도_그_건_이사회는_가려진다() throws Exception {
        assignActive(IT, "DS");   // 종류 불일치 — proposalAssignee 는 거짓이지만 활성 배정 줄이 있으면 가린다(security L1)
        flushCache();
        JsonNode b = ok(IT, "month=" + month);
        assertEquals("ADMIN", b.path("view").path("cd").asText());
        assertTrue(has(b, "PT"));
        assertFalse(has(b, "BOARD"));
        assertTrue(b.path("view").path("section_limited").asBoolean());
    }

    @Test
    public void 관심_건은_누구에게도_안보인다() throws Exception {
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        for (String emp : new String[]{CEO, IT, FIN, SALES, HEAD}) {
            assertFalse(emp, hasBid(ok(emp, "month=" + month)));
        }
    }

    @Test
    public void 소속_BROKEN이면_영업은_내건만_그밖은_빈달력() throws Exception {
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_LEVEL = 'DEPT'");
        flushCache();
        JsonNode sales = ok(SALES, "month=" + month);
        assertEquals("MINE", sales.path("view").path("cd").asText());
        assertTrue(has(sales, "PT"));
        JsonNode lead = ok(LEAD, "month=" + month);
        assertEquals("MINE", lead.path("view").path("cd").asText());
        assertEquals(0, lead.path("view").path("scope_options").size());
        assertFalse(hasBid(lead));
        JsonNode ceo = ok(CEO, "month=" + month);
        assertEquals("SELF", ceo.path("view").path("cd").asText());
        assertEquals(0, ceo.path("events").size());
        assertEquals("NONE", ok(IT, "month=" + month).path("view").path("cd").asText());
        assertEquals("NONE", ok(FIN, "month=" + month).path("view").path("cd").asText());
    }

    @Test
    public void 달_밖_날짜는_빠지고_다음달로_옮기면_보인다() throws Exception {
        String next = LocalDate.parse(day).plusMonths(1).withDayOfMonth(15).toString();
        planStep("PT", next, 1);
        assertFalse("달 밖의 PT 는 빠진다", has(ok(SALES, "month=" + month), "PT"));
        JsonNode n = ok(SALES, "month=" + next.substring(0, 7));
        assertTrue(has(n, "PT"));
        assertEquals(next, eventOf(n, bid, "PT").path("plan_date").asText());
    }

    @Test
    public void 잘못된_달과_범위는_400이고_INVALID_감사() throws Exception {
        MvcResult m = cal(SALES, "month=2026-13");
        assertEquals(400, m.getResponse().getStatus());
        assertEquals("BAD_MONTH", json(m).path("detail").path("code").asText());
        assertFalse("입력을 되풀이했다", text(m).contains("2026-13"));
        MvcResult s = cal(SALES, "month=" + month + "&scope=dept");
        assertEquals(400, s.getResponse().getStatus());
        assertEquals("BAD_SCOPE", json(s).path("detail").path("code").asText());
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'MAIN_CAL_LIST' AND OUTCOME = 'INVALID' AND ACTOR_EMP_NO = ?", SALES) >= 2);
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'MAIN_CAL_ROW' AND ACTOR_EMP_NO = ?", SALES));
    }

    @Test
    public void 미등록_사번은_403_DENIED_감사_사번없음은_401() throws Exception {
        assertEquals(403, cal("0000001", "month=" + month).getResponse().getStatus());
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'MAIN_CAL_LIST' AND OUTCOME = 'DENIED' AND ACTOR_EMP_NO = ?", "0000001") >= 1);
        MvcResult noEmp = mockMvc.perform(get("/me/calendar?month=" + month)
                .header("X-Screen-Id", "hdr_calendar").header("X-Button-Id", "cal_open")).andReturn();
        assertEquals(401, noEmp.getResponse().getStatus());
    }

    @Test
    public void 범위가_없는_역할은_빈_달력_200() throws Exception {
        jdbc.update("UPDATE USERS SET ROLE = '임원', POSITION_TITLE = '부장' WHERE EMP_NO = ?", HEAD_OTHER);
        flushCache();
        JsonNode b = ok(HEAD_OTHER, "month=" + month);
        assertEquals("NONE", b.path("view").path("cd").asText());
        assertEquals(0, b.path("events").size());
        assertEquals(0, b.path("deadlines").size());
    }

    @Test
    public void 화면_버튼이_허용_밖이면_UNKNOWN으로_남는다() throws Exception {
        MvcResult r = cal(SALES, "month=" + month, "hack");
        assertEquals(200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'MAIN_CAL_LIST' AND ACTOR_EMP_NO = ? AND BUTTON_ID = 'UNKNOWN' AND UI_VALID = 0", SALES));
    }

    /** security M1 — 줄 상한에서 잘려도 응답에 실린 건은 모두 감사에 남는다(마지막으로 실린 건 포함). */
    @Test
    public void 줄_상한에서_잘려도_응답에_실린_건은_모두_감사에_있다() throws Exception {
        CalendarService.itemCap = 1;
        JsonNode b = ok(CEO, "month=" + month);
        assertTrue("상한에 닿아 잘렸다고 알려야 한다", b.path("truncated").asBoolean());
        assertEquals("상한 1 이면 실린 줄은 1개", 1, b.path("events").size() + b.path("deadlines").size());
        Set<String> carried = new HashSet<String>();
        for (JsonNode n : b.path("events")) { carried.add(n.path("bid_case_id").asText()); }
        for (JsonNode n : b.path("deadlines")) { carried.add(n.path("bid_case_id").asText()); }
        assertFalse(carried.isEmpty());
        for (String id : carried) {
            String state = jdbc.queryForObject("SELECT STATE_CD FROM BID_PREP WHERE BID_CASE_ID = ?", String.class, id);
            if (PrepBoardService.AUDIT_ROW_STATES.contains(state)) {
                assertEquals("실린 건의 감사가 빠졌다: " + id, 1,
                        count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'MAIN_CAL_ROW' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", id, CEO));
            }
        }
        assertNull(b.path("view").path("scope").textValue());
    }
}
