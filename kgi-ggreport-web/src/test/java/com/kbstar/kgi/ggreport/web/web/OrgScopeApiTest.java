package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.service.OrgScope;
import com.kbstar.kgi.ggreport.web.support.Menus;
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
import org.springframework.jdbc.datasource.init.ScriptException;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 조직 개편 U2·U2b — 열람 범위가 건의 부서(BID_CASE_DEPT)로 좁혀지는지, 그리고 꺼짐(기본)에서는 옛 규칙 그대로인지.
 * 준비: 가상 계정 시드 db-local/oracle/L01_org_users.sql 을 시험 트랜잭션 안에서 돌리고(롤백됨) 스위치를 켠다(COMMON_CODE ORG_MODE/ENFORCE).
 * 건 A = 김영업(3918264, 지자체팀→기관영업부)이 확정한 노원, 건 B = 하법원(9164830, 법원팀→기관사업부)이 확정한 도봉.
 * 박영업 2674805(기관영업부 부장)·정사업 3806152(기관사업부 부장)·백수아 1473958(본부장, 열람 부서 영업+IT)·김대표 1290574(대표).
 * ⚠️ X-Emp-No 는 자기신고다 — 이 시험이 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class OrgScopeApiTest {

    private static final String HEAD_A = "2674805";
    private static final String HEAD_B = "3806152";
    private static final String EXEC = "1473958";
    private static final String CEO = "1290574";
    private static final String LEAD_A = "5047192";
    private static final String LEAD_B = "4159283";
    private static final String MEMBER_A = "3918264";
    private static final String MEMBER_B = "9164830";
    private static final String ADMIN = "8203417";
    private static final String INST_A = "nowon";
    private static final String INST_B = "dobong";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private OrgScope org;
    private final ObjectMapper om = new ObjectMapper();

    private String bidA;
    private String bidB;

    @Before
    public void 준비_시드_켜기_두_건() throws Exception {
        TestGoals.seedThisYear(jdbc, INST_A);
        TestGoals.seedThisYear(jdbc, INST_B);
        runL01();
        setEnforce(1);
        flushCache();
        bidA = confirm(MEMBER_A, INST_A);
        bidB = confirm(MEMBER_B, INST_B);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void runL01() throws Exception {
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
    }

    private void setEnforce(int v) {
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = ? WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'", v);
    }

    /** JdbcTemplate 으로 값을 바꾼 뒤 MyBatis 1차 캐시를 비운다(MyBatis 쓰기 한 번) — CaseDeptStampTest 와 같은 방식. */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private String confirm(String emp, String inst) throws Exception {
        MvcResult r = postJson("/preps", emp, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        return json(r).path("bid_case_id").asText();
    }

    private Set<String> boardCases(String emp, String query) throws Exception {
        MvcResult r = getAs("/prep-board?" + query, emp);
        assertEquals(emp + " " + r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        Set<String> out = new HashSet<String>();
        for (JsonNode row : json(r).path("rows")) {
            out.add(row.path("bid_case_id").asText());
        }
        return out;
    }

    private Set<String> prepListCases(String emp) throws Exception {
        MvcResult r = getAs("/preps", emp);
        assertEquals(emp, 200, r.getResponse().getStatus());
        Set<String> out = new HashSet<String>();
        for (JsonNode row : json(r)) {
            out.add(row.path("bid_case_id").asText());
        }
        return out;
    }

    private int status(String path, String emp) throws Exception {
        return getAs(path, emp).getResponse().getStatus();
    }

    // ── 모드 ─────────────────────────────────────────────────────────

    @Test
    public void 스위치를_켜면_ON_부서를_모두_끄면_BROKEN_끄면_OFF() throws Exception {
        assertEquals(OrgScope.Mode.ON, org.mode());
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_LEVEL = 'DEPT'");
        assertEquals(OrgScope.Mode.BROKEN, org.mode());
        setEnforce(0);
        assertEquals(OrgScope.Mode.OFF, org.mode());
    }

    @Test
    public void 건의_부서는_확정자의_부서로_고정되어_있다() {
        assertEquals("D_INST_SALES", jdbc.queryForObject("SELECT DEPT_CD FROM BID_CASE_DEPT WHERE BID_CASE_ID=?", String.class, bidA));
        assertEquals("D_INST_BIZ", jdbc.queryForObject("SELECT DEPT_CD FROM BID_CASE_DEPT WHERE BID_CASE_ID=?", String.class, bidB));
    }

    // ── 켜짐: /prep-board ───────────────────────────────────────────

    @Test
    public void 켜짐_prep_board_부서_작업은_건_부서가_내_부서인_건만() throws Exception {
        Set<String> a = boardCases(HEAD_A, "scope=dept");
        assertTrue(a.contains(bidA));
        assertFalse(a.contains(bidB));
        Set<String> b = boardCases(HEAD_B, "scope=dept");
        assertTrue(b.contains(bidB));
        assertFalse(b.contains(bidA));
        Set<String> exec = boardCases(EXEC, "scope=dept");   // 본부장: 열람 부서 = 기관영업부(+IT)
        assertTrue(exec.contains(bidA));
        assertFalse(exec.contains(bidB));
        Set<String> ceo = boardCases(CEO, "scope=dept");     // 대표: 전부
        assertTrue(ceo.contains(bidA));
        assertTrue(ceo.contains(bidB));
    }

    @Test
    public void 켜짐_팀장의_팀_작업과_팀원의_내_작업도_다른_부서_건은_싣지_않는다() throws Exception {
        assertFalse(boardCases(LEAD_A, "scope=team").contains(bidB));
        assertTrue(boardCases(MEMBER_A, "scope=mine").contains(bidA));
        assertFalse(boardCases(MEMBER_A, "scope=dept").contains(bidB));
    }

    // ── 켜짐: 상세·목록 ─────────────────────────────────────────────

    @Test
    public void 켜짐_다른_부서_부장은_상세가_404_대표는_200() throws Exception {
        assertEquals(404, status("/bidcases/" + bidB + "/prep", HEAD_A));
        assertEquals(200, status("/bidcases/" + bidB + "/prep", HEAD_B));
        assertEquals(200, status("/bidcases/" + bidB + "/prep", CEO));
        assertEquals(200, status("/bidcases/" + bidA + "/prep", EXEC));
        assertEquals(404, status("/bidcases/" + bidB + "/prep", EXEC));   // 기관사업부는 본부장의 열람 부서가 아니다
    }

    @Test
    public void 켜짐_확정됨_건은_같은_부서_영업만_본다() throws Exception {
        assertEquals(404, status("/bidcases/" + bidB + "/prep", LEAD_A));   // 다른 부서 팀장
        assertEquals(200, status("/bidcases/" + bidA + "/prep", LEAD_A));   // 같은 부서 팀장
        assertEquals(200, status("/bidcases/" + bidB + "/prep", MEMBER_B));  // 확정자 본인
        assertEquals(404, status("/bidcases/" + bidB + "/prep", MEMBER_A));
    }

    @Test
    public void 켜짐_preps_목록은_내_부서_건과_내_담당_건만() throws Exception {
        Set<String> mine = prepListCases(MEMBER_A);
        assertTrue(mine.contains(bidA));
        assertFalse(mine.contains(bidB));
        Set<String> head = prepListCases(HEAD_B);
        assertTrue(head.contains(bidB));
        assertFalse(head.contains(bidA));
    }

    @Test
    public void 켜짐_배정_조회와_이력은_다른_부서_부장이_404() throws Exception {
        assertEquals(404, status("/bidcases/" + bidB + "/assignments", HEAD_A));
        assertEquals(404, status("/bidcases/" + bidB + "/assignments/history", HEAD_A));
        assertEquals(200, status("/bidcases/" + bidB + "/assignments", HEAD_B));
        assertEquals(200, status("/bidcases/" + bidB + "/assignments", CEO));
        assertEquals(200, status("/bidcases/" + bidB + "/assignments/history", CEO));
    }

    // ── 켜짐: 옛 기관 워크플로 ──────────────────────────────────────

    @Test
    public void 켜짐_결재함은_담당_부서가_아닌_부장의_부장_몫이_비고_역할_표시는_그대로() throws Exception {
        MvcResult r = getAs("/approvals", HEAD_B);
        assertEquals(200, r.getResponse().getStatus());
        assertEquals("영업부장", json(r).path("role").asText());
        assertEquals(0, json(r).path("items").size());
    }

    @Test
    public void 켜짐_게이트_결재는_담당_부서_밖_부장이_403_DENIED() throws Exception {
        MvcResult r = postJson("/institutions/new-deadbeef/checkpoint", HEAD_B, "{\"approved\":true,\"by\":\"영업부장\"}");
        assertEquals(403, r.getResponse().getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND STATUS_CODE=403 AND DETAIL=? AND EMP_NO=?",
                Integer.class, "legacy workflow: other department", HEAD_B).intValue());
        // 담당 부서(기관영업부) 부장은 이 관문을 통과한다(없는 기관이라 403 이 아닌 다른 응답)
        assertNotEquals(403, postJson("/institutions/new-deadbeef/checkpoint", HEAD_A, "{\"approved\":true,\"by\":\"영업부장\"}").getResponse().getStatus());
    }

    // ── BROKEN ─────────────────────────────────────────────────────

    @Test
    public void BROKEN이면_대표도_상세가_404_fail_closed() throws Exception {
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_LEVEL = 'DEPT'");
        flushCache();
        assertEquals(OrgScope.Mode.BROKEN, org.mode());
        assertEquals(404, status("/bidcases/" + bidA + "/prep", CEO));
        assertEquals(404, status("/bidcases/" + bidA + "/prep", HEAD_A));
    }

    // ── 꺼짐: 옛 규칙 그대로 ────────────────────────────────────────

    @Test
    public void 꺼짐은_부장이_전체를_보고_옛_규칙이_그대로다() throws Exception {
        setEnforce(0);
        flushCache();
        assertEquals(OrgScope.Mode.OFF, org.mode());
        Set<String> a = boardCases(HEAD_A, "scope=dept");
        assertTrue(a.contains(bidA));
        assertTrue(a.contains(bidB));
        assertEquals(200, status("/bidcases/" + bidB + "/prep", HEAD_A));
        assertEquals(200, status("/bidcases/" + bidB + "/assignments", HEAD_A));
        assertTrue(prepListCases(MEMBER_A).contains(bidB));   // 확정됨 = 영업팀 전원(옛 규칙)
        assertEquals(200, status("/bidcases/" + bidB + "/prep", LEAD_A));
        assertNotEquals(403, postJson("/institutions/new-deadbeef/checkpoint", HEAD_B, "{\"approved\":true,\"by\":\"영업부장\"}").getResponse().getStatus());
    }

    @Test
    public void 꺼짐에서는_본부장이_영업_계열_조회에_들어오지_못한다() throws Exception {
        setEnforce(0);
        flushCache();
        assertEquals(403, status("/bidcases/" + bidA + "/assignments", EXEC));   // 옛 규칙 = 임원 역할 없음 → 403
    }

    // ── 역할·메뉴 계약 ──────────────────────────────────────────────

    @Test
    public void 임원은_메뉴_격자와_배정_가능_역할에_다르게_나온다() throws Exception {
        assertFalse(Menus.allRoles(null).containsKey("임원"));   // /menus 응답 계약은 그대로
        assertEquals(Boolean.FALSE, Menus.menusFor("임원", null).get("approvals"));   // 결재하지 않는다(Q5)
        assertEquals(Boolean.TRUE, Menus.menusFor("임원", null).get("workflow"));
        MvcResult r = mockMvc.perform(get("/sysadmin/meta").header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(200, r.getResponse().getStatus());
        boolean has = false;
        for (JsonNode n : json(r).path("roles")) {
            has |= "임원".equals(n.asText());
        }
        assertTrue(has);
    }

    // ── 응답 계약: 소속이 있어도 사용자 응답에 org_ 키가 없다 ───────────

    @Test
    public void 사용자_응답에는_org_로_시작하는_키가_없다() throws Exception {
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD = 'T_SALES_LOCAL' WHERE EMP_NO = ?", MEMBER_A);
        flushCache();
        MvcResult list = mockMvc.perform(get("/sysadmin/users").header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(200, list.getResponse().getStatus());
        JsonNode top = json(list);
        assertNoOrgKey(top);
        JsonNode users = top.path("users");
        assertTrue(users.isArray() && users.size() > 0);
        for (JsonNode u : users) {
            assertNoOrgKey(u);
        }
        MvcResult one = mockMvc.perform(put("/sysadmin/users/" + MEMBER_A + "/approver").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"AUTO\"}").header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(one.getResponse().getContentAsString(), 200, one.getResponse().getStatus());
        assertNoOrgKey(json(one));
        MvcResult upd = mockMvc.perform(put("/sysadmin/users/" + MEMBER_A).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"김영업\",\"role\":\"영업팀\",\"position_title\":\"대리\",\"approval_grade\":\"NONE\"}")
                .header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(upd.getResponse().getContentAsString(), 200, upd.getResponse().getStatus());
        assertNoOrgKey(json(upd));
    }

    private static void assertNoOrgKey(JsonNode user) {
        Iterator<String> names = user.fieldNames();
        while (names.hasNext()) {
            String k = names.next();
            assertFalse("org_ 키가 응답에 나가면 안 된다: " + k, k.startsWith("org_"));
        }
    }

    // ── L01 가드 ────────────────────────────────────────────────────

    @Test
    public void L01은_두_번째_실행이면_중복_키로_멈춘다() throws Exception {
        try {
            runL01();   // 이미 @Before 에서 한 번 돌았다 — 새 가상 사번이 있어 가드가 걸린다
            fail("가드가 멈추지 않았다");
        } catch (ScriptException expected) {
            // 중복 키(024 의 기존 행과 같은 키)로 멈춘다 — 기대한 동작
        }
    }
}
