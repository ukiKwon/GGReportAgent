package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.service.EventSchedReader;
import com.kbstar.kgi.ggreport.web.service.ExecHomeService;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.dao.DataRetrievalFailureException;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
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
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 147 커밋 ① — GET /exec-home/cases · /exec-home/events. 준비는 ProposalAssignApiTest 와 같다(L01 가상 시드, 조직 켬, 건 A 진행 중, 1대리 담당).
 * 등장인물(모두 가상): 9대표 1290574(대표) · 10본부장 1473958(본부장, 지정 D_INST_SALES·D_INST_IT) · 3부장 2674805(영업부장 D_INST_SALES) ·
 * 12부장 3806152(영업부장 D_INST_BIZ) · 1대리 3918264(영업팀, 담당) · 강팀장 5047192(영업팀장).
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class ExecHomeApiTest {

    private static final String CEO = "1290574";
    private static final String EXEC_HEAD = "1473958";
    private static final String HEAD = "2674805";
    private static final String HEAD_OTHER = "3806152";
    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String INST = "nowon";
    private static final Pattern EMP7 = Pattern.compile("(?<![0-9])[0-9]{7}(?![0-9])");

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private ExecHomeService execHome;
    private final ObjectMapper om = new ObjectMapper();

    private String bid;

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
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult getAs(String path, String emp, String screen, String button) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp).header("X-Screen-Id", screen).header("X-Button-Id", button)).andReturn();
    }

    private static JsonNode rowOf(JsonNode body, String bidCaseId, String eventCd) {
        for (JsonNode n : body.path("rows")) {
            if (bidCaseId.equals(n.path("bid_case_id").asText()) && (eventCd == null || eventCd.equals(n.path("event_cd").asText()))) {
                return n;
            }
        }
        return null;
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args).intValue();
    }

    private static String today(int plus) {
        return LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(plus).toString();
    }

    private void planPt(String date) throws Exception {
        MvcResult r = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + date + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals("준비: PT 계획일 저장 " + r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
    }

    /** 사번·7자리 숫자가 응답에 없는지 — 건 번호·기관 번호 값은 빼고 본다(security (c)). */
    private static void assertNoEmpNo(String body) {
        for (String e : new String[]{CEO, EXEC_HEAD, HEAD, HEAD_OTHER, SALES, LEAD}) {
            assertFalse("응답에 사번이 실렸다", body.contains(e));
        }
        String s = body.replaceAll("\"(bid_case_id|institution_id)\":\"[^\"]*\"", "");
        assertFalse("응답에 7자리 숫자가 있다", EMP7.matcher(s).find());
    }

    // ── 기관별 진행 ──────────────────────────────────────────────────

    @Test
    public void 대표는_전체_목표_건을_보고_사번_없이_no_store로_받으며_감사가_남는다() throws Exception {
        MvcResult r = getAs("/exec-home/cases", CEO, "exec_home", "tab_open");
        String body = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(body, 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(r);
        assertEquals("ALL", b.path("scope").path("kind").asText());
        assertTrue(b.path("scope").path("all").asBoolean());
        JsonNode row = rowOf(b, bid, null);
        assertNotNull("대표에게 건이 보여야 한다", row);
        assertEquals("ACTIVE", row.path("case_status").asText());
        assertFalse(row.path("completed").asBoolean());
        assertEquals("12-12 상세와 같은 16단계 기준 — 분모는 늘 16", 16, row.path("steps_applicable").asInt());
        assertTrue(row.path("steps_done").asInt() >= 0 && row.path("steps_done").asInt() <= 16);
        assertEquals(Math.round(row.path("steps_done").asInt() * 100.0 / 16), row.path("pct").asInt());
        assertNoEmpNo(body);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_HOME_ROW' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, CEO));
        assertEquals("exec_home", jdbc.queryForObject("SELECT SCREEN_ID FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_HOME_ROW' AND BID_CASE_ID = ?", String.class, bid));
        assertEquals("tab_open", jdbc.queryForObject("SELECT BUTTON_ID FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_HOME_ROW' AND BID_CASE_ID = ?", String.class, bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_HOME_ROW' AND BID_CASE_ID = ? AND UI_VALID = 1", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_HOME_LIST' AND OUTCOME = 'OK' AND TASK_CD = 'SCOPE_ALL' AND ACTOR_EMP_NO = ?", CEO));
    }

    @Test
    public void 부장은_자기_부서만_본부장은_지정_부서만_본다() throws Exception {
        JsonNode head = json(getAs("/exec-home/cases", HEAD, "exec_home", "tab_open"));
        assertEquals("DEPT", head.path("scope").path("kind").asText());
        assertNotNull(rowOf(head, bid, null));
        MvcResult other = getAs("/exec-home/cases", HEAD_OTHER, "exec_home", "tab_open");
        assertEquals(200, other.getResponse().getStatus());
        assertNull("다른 부서 부장에게는 안 보인다", rowOf(json(other), bid, null));
        JsonNode exec = json(getAs("/exec-home/cases", EXEC_HEAD, "exec_home", "tab_open"));
        assertEquals("MULTI", exec.path("scope").path("kind").asText());
        assertTrue(exec.path("scope").path("dept_names").size() > 0);
        assertNotNull(rowOf(exec, bid, null));
    }

    @Test
    public void 영업_팀원과_팀장은_403이고_거부가_감사에_남는다() throws Exception {
        assertEquals(403, getAs("/exec-home/cases", SALES, "exec_home", "tab_open").getResponse().getStatus());
        assertEquals(403, getAs("/exec-home/cases", LEAD, "exec_home", "tab_open").getResponse().getStatus());
        assertEquals(403, getAs("/exec-home/events", SALES, "exec_events", "events_open").getResponse().getStatus());
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_HOME_LIST' AND OUTCOME = 'DENIED' AND ACTOR_EMP_NO = ?", SALES) >= 1);
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_EVENTS_LIST' AND OUTCOME = 'DENIED' AND ACTOR_EMP_NO = ?", SALES) >= 1);
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_HOME_ROW' AND ACTOR_EMP_NO = ?", SALES));
    }

    @Test
    public void 잠긴_영업부장과_대표가_아닌_임원은_403() throws Exception {
        jdbc.update("UPDATE USERS SET STATUS = 'LOCKED' WHERE EMP_NO = ?", HEAD);
        jdbc.update("UPDATE USERS SET POSITION_TITLE = '전무' WHERE EMP_NO = ?", CEO);
        flushCache();
        assertEquals(403, getAs("/exec-home/cases", HEAD, "exec_home", "tab_open").getResponse().getStatus());
        assertEquals(403, getAs("/exec-home/cases", CEO, "exec_home", "tab_open").getResponse().getStatus());
    }

    @Test
    public void 관심_건은_빠진다() throws Exception {
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD = 'WATCH', ORIGIN_EMP_NO = ? WHERE BID_CASE_ID = ?", SALES, bid);
        flushCache();
        assertNull(rowOf(json(getAs("/exec-home/cases", CEO, "exec_home", "tab_open")), bid, null));
        assertNull(rowOf(json(getAs("/exec-home/events", CEO, "exec_events", "events_open")), bid, null));
    }

    @Test
    public void 공고_마감이_없으면_수기_마감이_제출_마감이고_공고가_들어와도_수기가_우선이며_수기를_비우면_공고다() throws Exception {   // 12-16 순서 반전: 수기 → 기록 → 공고
        MvcResult saved = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/FINAL_SUBMIT_DUE").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + today(9) + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(saved.getResponse().getContentAsString(), 200, saved.getResponse().getStatus());
        JsonNode due = rowOf(json(getAs("/exec-home/cases", CEO, "exec_home", "tab_open")), bid, null).path("submit_deadline");
        assertEquals(today(9), due.path("date").asText());
        assertEquals("manual", due.path("basis").asText());

        jdbc.update("INSERT INTO EXT_CHECK (CHECK_KEY, INSTITUTION_ID, BATCH_ID, CHECK_ID, CHECKED_AT, SOURCE_KIND, SOURCE_SLUG, STATUS_CD,"
                + " DEADLINE_AT, IMPORTED_AT) VALUES (?, ?, 'exec-due-test', 'exec-due', ?, 'notice', 'eminwon', 'found', ?, ?)",
                "ed000000000000000000000000000001", INST, "2026-12-11T07:00:00+09:00", today(20), "2026-12-11T07:00:00+09:00");
        flushCache();
        due = rowOf(json(getAs("/exec-home/cases", CEO, "exec_home", "tab_open")), bid, null).path("submit_deadline");
        assertEquals("직접 입력이 공고보다 앞선다", today(9), due.path("date").asText());
        assertEquals("manual", due.path("basis").asText());

        MvcResult cleared = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/FINAL_SUBMIT_DUE").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":null,\"base_rev\":1}").header("X-Emp-No", SALES)).andReturn();   // 비우기 = 공고 값으로 돌아가기
        assertEquals(cleared.getResponse().getContentAsString(), 200, cleared.getResponse().getStatus());
        flushCache();
        due = rowOf(json(getAs("/exec-home/cases", CEO, "exec_home", "tab_open")), bid, null).path("submit_deadline");
        assertEquals(today(20), due.path("date").asText());
        assertEquals("notice", due.path("basis").asText());
    }

    @Test
    public void 지금_단계는_제안서_1단계를_마친_건만_제안서_구간을_보인다() throws Exception {
        MvcResult saved = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PROPOSAL").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + today(9) + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(saved.getResponse().getContentAsString(), 200, saved.getResponse().getStatus());
        // 12-15 — 작성 담당자 배정은 선택: 작성기한만으로 1단계 완료(담당 없이도 제안서 구간)
        assertEquals("PROPOSAL", rowOf(json(getAs("/exec-home/cases", CEO, "exec_home", "tab_open")), bid, null).path("step_cd").asText());
    }

    private int stepsDone() throws Exception {
        flushCache();
        MvcResult r = getAs("/exec-home/cases", CEO, "exec_home", "tab_open");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        return rowOf(json(r), bid, null).path("steps_done").asInt();
    }

    @Test
    public void 진행률은_제안서_작성_사실_네_개를_켤_때마다_하나씩_늘고_발표_시각_장소_읽기가_실패해도_200이다() throws Exception {
        int base = stepsDone();

        // ① 제안서 1단계 — 작성기한(PROPOSAL)만(12-15: 담당 배정은 선택 — 담당 INSERT 이전에 이미 +1)
        MvcResult saved = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PROPOSAL").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + today(9) + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(saved.getResponse().getContentAsString(), 200, saved.getResponse().getStatus());
        assertEquals("작성기한만으로 1단계(담당 없음)", base + 1, stepsDone());
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, '4482971', 'IT', 1, ?, ?)",
                bid, SALES, "2026-12-07T00:00:00+09:00");
        assertEquals("제안서 1단계(plan)", base + 1, stepsDone());

        // ② 제안서 작성 — 디자이너 최종완료 + 필수 서류 모두 준비
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE) VALUES (?,?,?,?,?)",
                "task-eh-d-" + bid, bid, "디자이너", "최종완료", "4사원");
        for (int sort = 1; sort <= 2; sort++) {
            jdbc.update("INSERT INTO BID_PREP_DOC_ITEM (BID_CASE_ID, SORT_NO, DOC_NAME, KIND_CD, CREATED_BY, CREATED_AT, CHECKED_YN) VALUES (?,?,?,?,?,?,?)",
                    bid, sort, "가상 서류 " + sort, "REQ", SALES, "2026-12-05T00:00:00+09:00", 1);
        }
        assertEquals("제안서 작성(write)", base + 2, stepsDone());

        // ③ 품의 자료 1건 이상
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, "PROP_APPR", "가상.pdf", "pdf", 10, "0000000000000000000000000000000000000000000000000000000000000000",
                "eeeeeeeeeeeeeeeeeeeeeeeeeeeeee01", "CHECKED", 1, SALES, "2026-12-05T00:00:00+09:00", 0);
        assertEquals("품의(appr)", base + 3, stepsDone());

        // ④ 발표 — 계획일 + 시각 + 장소
        planPt(today(10));
        assertEquals("발표 날짜만으로는 아직", base + 3, stepsDone());
        jdbc.update("INSERT INTO BID_EVENT_SCHED (BID_CASE_ID, EVENT_CD, REV_NO, START_TIME, PLACE, ATTEND_CEO_CD, ATTEND_EXEC_CD, ATTEND_DEPT_CD,"
                        + " CHANGED_CD, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?,?,?,?,?,?,?,?,?,?,?,0,?,?,0,?)",
                bid, "PT", 1, "14:00", "가상 회의실", "UNSET", "UNSET", "UNSET", "TIME,PLACE", SALES, "1대리", "event_sched", "event_save", "2026-12-05T00:00:00+09:00");
        assertEquals("발표(pt)", base + 4, stepsDone());

        // F2 — 행사 일정 읽기(currentAll)가 예외를 내도 그 사실만 false 로 두고 200
        // 스프링 빈을 바꾸지 않는다(단일 컨텍스트) — 프록시 뒤 실제 ExecHomeService 의 reader 필드만 던지는 대역으로 바꿨다가 되돌린다.
        Object target = AopTestUtils.getUltimateTargetObject(execHome);
        Object original = ReflectionTestUtils.getField(target, "reader");
        EventSchedReader failing = mock(EventSchedReader.class);
        doThrow(new DataRetrievalFailureException("가상 실패")).when(failing).currentAll();
        try {
            ReflectionTestUtils.setField(target, "reader", failing);
            assertEquals("읽기 실패 시 발표 사실만 빠진다", base + 3, stepsDone());
        } finally {
            ReflectionTestUtils.setField(target, "reader", original);
        }
        assertEquals(base + 4, stepsDone());
    }

    // ── 행사표 ─────────────────────────────────────────────────────

    @Test
    public void 행사표는_계획일을_보이고_참석은_모두_설정_안_됨이며_시각_장소는_비어_있다() throws Exception {
        String d = today(10);
        planPt(d);
        MvcResult r = getAs("/exec-home/events", CEO, "exec_events", "events_open");
        String body = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(body, 200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        JsonNode pt = rowOf(json(r), bid, "PT");
        assertNotNull(pt);
        assertEquals(d, pt.path("plan_date").asText());
        assertEquals("SCHEDULED", pt.path("event_status").asText());
        assertEquals("대표도 자동 참석이 아니다 — 정하지 않으면 설정 안 됨", "UNSET", pt.path("my_attend").asText());
        assertTrue(pt.path("ceo_attends").isMissingNode());
        assertEquals("UNSET", pt.path("attend_ceo").asText());
        assertEquals("UNSET", pt.path("attend_exec_head").asText());
        assertEquals("UNSET", pt.path("attend_dept_head").asText());
        assertTrue(pt.path("start_time").isNull());
        assertTrue(pt.path("place").isNull());
        assertEquals("UNSET", pt.path("attendees_state").asText());
        assertEquals(0, pt.path("attendees").size());
        assertNoEmpNo(body);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_EVENTS_ROW' AND BID_CASE_ID = ? AND ACTOR_EMP_NO = ?", bid, CEO));
        assertEquals("events_open", jdbc.queryForObject("SELECT BUTTON_ID FROM BID_PREP_ACT WHERE ACTION_CD = 'EXEC_EVENTS_ROW' AND BID_CASE_ID = ?", String.class, bid));

        JsonNode headPt = rowOf(json(getAs("/exec-home/events", HEAD, "exec_events", "events_open")), bid, "PT");
        assertNotNull(headPt);
        assertEquals("부장 칸을 정하지 않았으면 설정 안 됨", "UNSET", headPt.path("my_attend").asText());
        // 12-13 — 다른 부서 부장도 대표와 같은 행사 줄을 받는다(범위 밖이라 칸 제한 줄)
        JsonNode otherPt = rowOf(json(getAs("/exec-home/events", HEAD_OTHER, "exec_events", "events_open")), bid, "PT");
        assertNotNull(otherPt);
        assertFalse(otherPt.path("in_scope").asBoolean());
        assertTrue(otherPt.path("institution_id").isNull());

        JsonNode c = rowOf(json(getAs("/exec-home/cases", CEO, "exec_home", "tab_open")), bid, null);
        assertEquals("PT", c.path("next_event").path("event_cd").asText());
        assertEquals(d, c.path("next_event").path("date").asText());
    }

    @Test
    public void 기간이_잘못되면_400이고_입력값을_되풀이하지_않으며_범위_밖은_빠진다() throws Exception {
        planPt(today(10));
        String[] bad = {"?from=2099-01-02&to=2099-01-01", "?from=2099-01-02", "?from=2026-02-30&to=2026-03-01",
                "?from=2026-01-01&to=2027-01-03", "?from=abc&to=2099-01-01"};
        for (String q : bad) {
            MvcResult r = getAs("/exec-home/events" + q, CEO, "exec_events", "refresh");
            String body = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertEquals(q + " " + body, 400, r.getResponse().getStatus());
            assertEquals("BAD_RANGE", json(r).path("detail").path("code").asText());
            assertFalse(body.contains("2099-01-02"));
            assertFalse(body.contains("abc"));
        }
        MvcResult out = getAs("/exec-home/events?from=" + today(20) + "&to=" + today(30), CEO, "exec_events", "refresh");
        assertEquals(200, out.getResponse().getStatus());
        assertNull(rowOf(json(out), bid, "PT"));
        assertEquals(today(20), json(out).path("from").asText());
    }
}
