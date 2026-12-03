package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import org.junit.Assume;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 조직 개편 U2c — 기관 단위 화면(건 상세·워크플로 현황·목표 바로 반영·수동 결재자)의 부서 범위. 틀은 OrgScopeApiTest 와 같다.
 * 건 A = 노원(기관영업부), 건 B = 도봉(기관사업부, 부서 기록 없는 도봉 건은 백필). 공용 기관 = 건이 하나도 없는 기관.
 * security S1(건은 있는데 부서를 모름 = 아무 부서도 아님, BROKEN 은 공용도 숨김)·S6(꺼짐에서도 대표 아닌 임원은 거름)을 함께 본다.
 * ⚠️ X-Emp-No 는 자기신고다 — 이 시험이 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class InstScopeApiTest {

    private static final String HEAD_A = "2674805";
    private static final String HEAD_B = "3806152";
    private static final String EXEC = "1473958";
    private static final String CEO = "1290574";
    private static final String LEAD_A = "5047192";
    private static final String LEAD_B = "4159283";
    private static final String MEMBER_A = "3918264";
    private static final String MEMBER_B = "9164830";
    private static final String IT_LEAD = "6295038";
    private static final String ADMIN = "8203417";
    private static final String INST_A = "nowon";
    private static final String INST_B = "dobong";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    private final ObjectMapper om = new ObjectMapper();

    private String bidA;
    private String bidB;

    @Before
    public void 준비_시드_켜기_두_건() throws Exception {
        TestGoals.seedThisYear(jdbc, INST_A);
        TestGoals.seedThisYear(jdbc, INST_B);
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
        setEnforce(1);
        flushCache();
        bidA = confirm(MEMBER_A, INST_A);
        bidB = confirm(MEMBER_B, INST_B);
        // 도봉의 기록 없는 옛 건을 백필한다(안 하면 도봉이 다시 기관영업부 기관이 된다)
        jdbc.update("INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT) SELECT b.BID_CASE_ID,'D_INST_BIZ','BF_MANUAL',NULL,'2026-12-04T00:00:00+09:00'"
                + " FROM BID_CASES b WHERE b.INSTITUTION_ID='dobong' AND NOT EXISTS (SELECT 1 FROM BID_CASE_DEPT d WHERE d.BID_CASE_ID=b.BID_CASE_ID)");
        flushCache();
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void setEnforce(int v) {
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = ? WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'", v);
    }

    /** jongno 로 POST — dobong 으로 하면 기록 없는 옛 건이 생긴다. */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"jongno\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private int status(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn().getResponse().getStatus();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)
                .header("X-Screen-Id", "bid_board").header("X-Button-Id", path.endsWith("/cancel") ? "cancel_bid_target" : "submit_target_change")).andReturn();
    }

    private String confirm(String emp, String inst) throws Exception {
        MvcResult r = postJson("/preps", emp, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        return json(r).path("bid_case_id").asText();
    }

    private Set<String> overviewIds(String emp, Set<String> mineOut) throws Exception {
        MvcResult r = getAs("/workflow/overview", emp);
        assertEquals(emp + " " + r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode j = json(r);
        Set<String> ids = new HashSet<String>();
        for (JsonNode n : j.path("items")) {
            ids.add(n.path("institution_id").asText());
        }
        if (mineOut != null) {
            for (JsonNode n : j.path("mine")) {
                mineOut.add(n.asText());
            }
        }
        return ids;
    }

    private Set<String> overviewIds(String emp) throws Exception {
        return overviewIds(emp, null);
    }

    /** 건이 하나도 없는 기관(공용). 없으면 시험을 건너뛴다. */
    private String publicInst() {
        List<String> l = jdbc.queryForList("SELECT i.INSTITUTION_ID FROM INSTITUTIONS i WHERE NOT EXISTS"
                + " (SELECT 1 FROM BID_CASES b WHERE b.INSTITUTION_ID=i.INSTITUTION_ID) ORDER BY 1", String.class);
        Assume.assumeFalse(l.isEmpty());
        return l.get(0);
    }

    private Map<String, Object> liveGoal(String inst) {
        List<Map<String, Object>> l = jdbc.queryForList("SELECT b.TARGET_NO AS TNO, b.REV_NO AS RNO FROM INST_BID_TARGET b WHERE b.INSTITUTION_ID=? AND b.KIND_CD='GOAL'"
                + " AND b.ACTION_CD<>'CANCEL' AND NOT EXISTS (SELECT 1 FROM INST_BID_TARGET n WHERE n.INSTITUTION_ID=b.INSTITUTION_ID AND n.TARGET_NO=b.TARGET_NO AND n.REV_NO>b.REV_NO)"
                + " ORDER BY b.TARGET_NO", inst);
        assertFalse(l.isEmpty());
        return l.get(0);
    }

    private int revCount(String inst) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM INST_BID_TARGET WHERE INSTITUTION_ID=?", Integer.class, inst).intValue();
    }

    private MvcResult cancel(String emp, String inst) throws Exception {
        Map<String, Object> g = liveGoal(inst);
        return postJson("/institutions/" + inst + "/bid-targets/" + g.get("TNO") + "/cancel", emp,
                "{\"base_rev_no\":" + g.get("RNO") + ",\"cancel_reason_cd\":\"DROPPED\"}");
    }

    private MvcResult addNextYear(String emp, String inst) throws Exception {
        return postJson("/bid-targets/changes", emp, "{\"reason\":\"시험\",\"items\":[{\"institution_id\":\"" + inst
                + "\",\"op_cd\":\"ADD\",\"tag_cd\":\"NEW\",\"target_year\":" + (TestGoals.thisYear() + 1) + "}]}");
    }

    private String code(MvcResult r) throws Exception {
        return json(r).path("detail").path("code").asText();
    }

    private MvcResult setApprover(String target) throws Exception {
        return mockMvc.perform(put("/sysadmin/users/" + MEMBER_B + "/approver").contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"MANUAL\",\"approver_emp_no\":\"" + target + "\"}").header("X-Emp-No", ADMIN)).andReturn();
    }

    private String approverState(String emp) throws Exception {
        MvcResult r = getAs("/sysadmin/users", ADMIN);
        assertEquals(200, r.getResponse().getStatus());
        for (JsonNode u : json(r).path("users")) {
            if (emp.equals(u.path("emp_no").asText())) {
                return u.path("approver_state").asText();
            }
        }
        return null;
    }

    // ── 1·2 건 상세 ──────────────────────────────────────────────────

    @Test
    public void 켜짐_다른_부서_건_상세는_404_같은_부서_대표_확정자_전산은_200() throws Exception {
        String p = "/bidcases/" + bidB;
        assertEquals(404, status(p, HEAD_A));
        assertEquals(200, status(p, HEAD_B));
        assertEquals(200, status(p, CEO));
        assertEquals(404, status(p, EXEC));
        assertEquals(200, status(p, MEMBER_B));
        assertEquals(404, status(p, MEMBER_A));
        assertEquals(200, status(p, IT_LEAD));
        assertEquals(200, status("/bidcases/" + bidA, EXEC));
    }

    @Test
    public void 꺼짐_상세는_오늘과_같다_대표_아닌_임원만_404_S6() throws Exception {
        setEnforce(0);
        flushCache();
        String p = "/bidcases/" + bidB;
        assertEquals(200, status(p, HEAD_A));
        assertEquals(200, status(p, MEMBER_A));
        assertEquals(404, status(p, EXEC));   // S6 — OrgScope M1 과 같게 꺼짐에서도 본부장은 '제한 없음'이 아니다
    }

    // ── 3·4 현황 ─────────────────────────────────────────────────────

    @Test
    public void 켜짐_현황은_내_부서_기관과_공용_기관만() throws Exception {
        String pub = publicInst();
        Set<String> a = overviewIds(HEAD_A);
        assertTrue(a.contains(INST_A));
        assertFalse(a.contains(INST_B));
        assertTrue(a.contains(pub));
        Set<String> mineA = new HashSet<String>();
        overviewIds(HEAD_A, mineA);
        assertTrue(a.containsAll(mineA));
        Set<String> b = overviewIds(HEAD_B);
        assertTrue(b.contains(INST_B));
        assertFalse(b.contains(INST_A));
        assertTrue(b.contains(pub));
        Set<String> ceo = overviewIds(CEO);
        assertTrue(ceo.contains(INST_A) && ceo.contains(INST_B));
        Set<String> exec = overviewIds(EXEC);
        assertTrue(exec.contains(INST_A));
        assertFalse(exec.contains(INST_B));
        Set<String> it = overviewIds(IT_LEAD);
        assertTrue(it.contains(INST_A) && it.contains(INST_B));
    }

    @Test
    public void 꺼짐_현황은_전_기관_대표_아닌_임원만_거른다() throws Exception {
        setEnforce(0);
        flushCache();
        int all = jdbc.queryForObject("SELECT COUNT(*) FROM INSTITUTIONS", Integer.class).intValue();
        Set<String> a = overviewIds(HEAD_A);
        assertTrue(a.contains(INST_B));
        assertEquals(all, a.size());
        Set<String> exec = overviewIds(EXEC);   // S6 — 건이 있는 기관은 숨긴다(상세 404 와 같은 기준)
        assertFalse(exec.contains(INST_A));
        assertFalse(exec.contains(INST_B));
    }

    // ── 5·6·7 바로 반영 ──────────────────────────────────────────────

    @Test
    public void 켜짐_다른_부서_기관_목표_빼기는_403_OUT_OF_DEPT_같은_부서는_범위_통과() throws Exception {
        int before = revCount(INST_A);
        MvcResult r = cancel(HEAD_B, INST_A);
        assertEquals(r.getResponse().getContentAsString(), 403, r.getResponse().getStatus());
        assertEquals("OUT_OF_DEPT", code(r));
        JsonNode latest = json(r).path("detail").path("latest");
        assertTrue(latest.isMissingNode() || latest.isNull());
        assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=?", Integer.class, HEAD_B).intValue() >= 1);
        assertEquals(before, revCount(INST_A));
        MvcResult ok = cancel(HEAD_A, INST_A);   // 범위는 통과, 제안 준비 중이라 409
        assertEquals(ok.getResponse().getContentAsString(), 409, ok.getResponse().getStatus());
        assertEquals("PREP_ACTIVE", code(ok));
    }

    @Test
    public void 켜짐_일괄_바로_반영도_다른_부서_기관은_403_공용_기관은_통과() throws Exception {
        MvcResult b = addNextYear(HEAD_B, INST_A);
        assertEquals(b.getResponse().getContentAsString(), 403, b.getResponse().getStatus());
        assertEquals("OUT_OF_DEPT", code(b));
        MvcResult a = addNextYear(HEAD_A, INST_A);
        assertEquals(a.getResponse().getContentAsString(), 200, a.getResponse().getStatus());
        assertEquals("DIRECT", json(a).path("mode").asText());
        MvcResult pub = addNextYear(HEAD_B, publicInst());
        assertEquals(pub.getResponse().getContentAsString(), 200, pub.getResponse().getStatus());
        assertEquals("DIRECT", json(pub).path("mode").asText());
    }

    @Test
    public void 꺼짐_바로_반영은_부서와_무관_오늘과_같다() throws Exception {
        setEnforce(0);
        flushCache();
        MvcResult c = cancel(HEAD_B, INST_A);
        assertEquals(c.getResponse().getContentAsString(), 409, c.getResponse().getStatus());
        assertEquals("PREP_ACTIVE", code(c));
        MvcResult a = addNextYear(HEAD_B, INST_A);
        assertEquals(a.getResponse().getContentAsString(), 200, a.getResponse().getStatus());
        assertEquals("DIRECT", json(a).path("mode").asText());
    }

    // ── 8·9·10 수동 결재자 ───────────────────────────────────────────

    @Test
    public void 켜짐_수동_결재자는_같은_팀_팀장_또는_같은_부서_부장만() throws Exception {
        assertEquals(400, setApprover(LEAD_A).getResponse().getStatus());   // 다른 팀 팀장
        assertEquals(400, setApprover(HEAD_A).getResponse().getStatus());   // 다른 부서 부장
        MvcResult lead = setApprover(LEAD_B);
        assertEquals(lead.getResponse().getContentAsString(), 200, lead.getResponse().getStatus());
        MvcResult head = setApprover(HEAD_B);
        assertEquals(head.getResponse().getContentAsString(), 200, head.getResponse().getStatus());
    }

    @Test
    public void 꺼짐_수동_결재자는_옛_규칙_다른_팀_팀장도_가능() throws Exception {
        setEnforce(0);
        flushCache();
        MvcResult r = setApprover(LEAD_A);
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
    }

    @Test
    public void 켜짐_목록은_다른_부서_수동_결재자를_MANUAL_INVALID_꺼짐이면_MANUAL_OK() throws Exception {
        jdbc.update("UPDATE USERS SET APPROVER_EMP_NO='5047192', APPROVER_MANUAL=1 WHERE EMP_NO=?", MEMBER_B);
        flushCache();
        assertEquals("MANUAL_INVALID", approverState(MEMBER_B));
        setEnforce(0);
        flushCache();
        assertEquals("MANUAL_OK", approverState(MEMBER_B));
    }

    // ── S1 BROKEN·부서를 모르는 건 ───────────────────────────────────

    @Test
    public void S1_BROKEN이면_현황은_공용_기관도_숨기고_바로_반영은_403() throws Exception {
        String pub = publicInst();
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_LEVEL = 'DEPT'");
        flushCache();
        Set<String> a = overviewIds(HEAD_A);
        assertFalse(a.contains(INST_B));
        assertFalse(a.contains(pub));   // 공용이어도 BROKEN 에서는 숨김
        assertFalse(a.contains(INST_A) && a.contains(INST_B));
        MvcResult r = addNextYear(HEAD_A, INST_A);
        assertEquals(r.getResponse().getContentAsString(), 403, r.getResponse().getStatus());
        assertEquals("OUT_OF_DEPT", code(r));
        MvcResult pr = addNextYear(HEAD_A, pub);
        assertEquals(pr.getResponse().getContentAsString(), 403, pr.getResponse().getStatus());
    }

    @Test
    public void S1_켜짐인데_담당_부서가_없으면_기록_없는_건만_가진_기관은_숨기고_바로_반영도_403() throws Exception {
        String pub = publicInst();
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", "bc-s1-" + System.nanoTime() % 100000000, pub);   // 부서 기록 없는 건
        jdbc.update("UPDATE ORG_UNIT SET WORKFLOW_OWNER = 0");
        flushCache();
        assertFalse(overviewIds(HEAD_A).contains(pub));
        assertFalse(overviewIds(HEAD_B).contains(pub));
        assertTrue(overviewIds(CEO).contains(pub));   // 대표는 거르지 않는다
        MvcResult a = addNextYear(HEAD_A, pub);
        assertEquals(a.getResponse().getContentAsString(), 403, a.getResponse().getStatus());
        assertEquals("OUT_OF_DEPT", code(a));
        MvcResult b = addNextYear(HEAD_B, pub);
        assertEquals(b.getResponse().getContentAsString(), 403, b.getResponse().getStatus());
    }
}
