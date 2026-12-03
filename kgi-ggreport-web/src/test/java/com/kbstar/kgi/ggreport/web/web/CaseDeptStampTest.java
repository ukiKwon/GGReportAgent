package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.service.OrgScope;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 조직 개편 U1(DB 080·081) — 제안 확정 때 건의 부서(BID_CASE_DEPT)를 고정해 기록한다(Q6). 아직 아무도 읽지 않는다(응답 변화 0).
 * 시험 DB 는 081 조직 코드를 싣지만 ENFORCE=0 이라 모드는 OFF 다. 가상 데이터만(시드 영업팀 3918264·영업팀장 5047192).
 * 소속은 시험 안에서 JDBC 로 심고 롤백된다. X-Emp-No 는 자기신고다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class CaseDeptStampTest {

    private static final String MEMBER = "3918264";
    private static final String LEAD = "5047192";
    private static final String INST = "nowon";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private OrgScope org;
    private final ObjectMapper om = new ObjectMapper();

    @Before
    public void 올해_목표_바탕() {
        TestGoals.seedThisYear(jdbc, INST);
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    /** JdbcTemplate 으로 값을 바꾼 뒤 MyBatis 1차 캐시를 비운다(MyBatis 쓰기 한 번) — PrepApiTest 와 같은 방식. */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private void setUnit(String emp, String unitCd) throws Exception {
        jdbc.update("UPDATE USERS SET ORG_UNIT_CD = ? WHERE EMP_NO = ?", unitCd, emp);
        flushCache();
    }

    private String confirm(String emp) throws Exception {
        MvcResult r = postJson("/preps", emp, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        return json(r).path("bid_case_id").asText();
    }

    private List<Map<String, Object>> rows(String bid) {
        return jdbc.queryForList("SELECT DEPT_CD, BASIS_CD, STAMPED_BY FROM BID_CASE_DEPT WHERE BID_CASE_ID = ?", bid);
    }

    @Test
    public void 시험_DB는_081_조직_코드가_있고_스위치는_꺼져_모드는_OFF다() {
        assertEquals(10, jdbc.queryForObject("SELECT COUNT(*) FROM ORG_UNIT", Integer.class).intValue());
        assertEquals(0, jdbc.queryForObject("SELECT ENABLED FROM COMMON_CODE WHERE CODE_GROUP='ORG_MODE' AND CODE='ENFORCE'", Integer.class).intValue());
        assertEquals(OrgScope.Mode.OFF, org.mode());
        assertEquals(false, org.enabled());
    }

    @Test
    public void 확정하면_확정자의_영업_부서가_CREATOR로_기록된다() throws Exception {
        setUnit(MEMBER, "T_SALES_LOCAL");
        String bid = confirm(MEMBER);
        List<Map<String, Object>> r = rows(bid);
        assertEquals(1, r.size());
        assertEquals("D_INST_SALES", r.get(0).get("DEPT_CD"));
        assertEquals("CREATOR", r.get(0).get("BASIS_CD"));
        assertEquals(MEMBER, r.get(0).get("STAMPED_BY"));
    }

    @Test
    public void 확정_뒤_확정자가_부서를_옮겨도_건의_부서는_그대로다() throws Exception {
        setUnit(MEMBER, "T_SALES_LOCAL");
        String bid = confirm(MEMBER);
        setUnit(MEMBER, "T_BIZ_COURT");
        List<Map<String, Object>> r = rows(bid);
        assertEquals(1, r.size());
        assertEquals("D_INST_SALES", r.get(0).get("DEPT_CD"));
        assertEquals("CREATOR", r.get(0).get("BASIS_CD"));
    }

    @Test
    public void 소속이_없는_사람이_확정하면_기록하지_않고_확정은_그대로_된다() throws Exception {
        String bid = confirm(MEMBER);   // ORG_UNIT_CD 는 NULL
        assertEquals(0, rows(bid).size());
        assertEquals("CONFIRMED", jdbc.queryForObject("SELECT STATE_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid));
    }

    @Test
    public void 개설_전_취소_건을_다른_부서_사람이_되살리면_REVIVE로_다시_찍는다() throws Exception {
        setUnit(MEMBER, "T_SALES_LOCAL");
        String bid = confirm(MEMBER);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/unconfirm", MEMBER, "{\"reason\":\"기관 사정으로 보류\"}").getResponse().getStatus());
        assertEquals("D_INST_SALES", rows(bid).get(0).get("DEPT_CD"));   // 취소만으로는 바뀌지 않는다
        setUnit(LEAD, "T_BIZ_COURT");
        MvcResult again = postJson("/preps", LEAD, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(again.getResponse().getContentAsString(), 201, again.getResponse().getStatus());
        assertEquals(bid, json(again).path("bid_case_id").asText());
        assertTrue(json(again).path("revived").asBoolean());
        List<Map<String, Object>> r = rows(bid);
        assertEquals(1, r.size());
        assertEquals("D_INST_BIZ", r.get(0).get("DEPT_CD"));
        assertEquals("REVIVE", r.get(0).get("BASIS_CD"));
        assertEquals(LEAD, r.get(0).get("STAMPED_BY"));
    }

    @Test
    public void 소속_없는_사람이_건_번호를_지정해_되살리면_옛_건_부서를_지운다() throws Exception {
        setUnit(MEMBER, "T_SALES_LOCAL");
        String bid = confirm(MEMBER);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/unconfirm", MEMBER, "{\"reason\":\"기관 사정으로 보류\"}").getResponse().getStatus());
        assertEquals(1, rows(bid).size());   // 취소만으로는 남아 있다
        // LEAD(5047192)는 소속이 없다(ORG_UNIT_CD NULL) — bid_case_id 를 명시한 되살리기(PrepService 명시 경로)
        MvcResult again = postJson("/preps", LEAD, "{\"institution_id\":\"" + INST + "\",\"bid_case_id\":\"" + bid + "\"}");
        assertEquals(again.getResponse().getContentAsString(), 201, again.getResponse().getStatus());
        assertEquals(bid, json(again).path("bid_case_id").asText());
        assertTrue(json(again).path("revived").asBoolean());
        assertEquals(0, rows(bid).size());   // 옛 부서를 남기지 않는다 — 운영 점검 P4(건 부서 없음)가 잡는다
    }

    @Test
    public void 영업_소속이_있는_사람이_건_번호를_지정해_되살리면_REVIVE로_갱신한다() throws Exception {
        setUnit(MEMBER, "T_SALES_LOCAL");
        String bid = confirm(MEMBER);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/unconfirm", MEMBER, "{\"reason\":\"기관 사정으로 보류\"}").getResponse().getStatus());
        setUnit(LEAD, "T_BIZ_COURT");
        MvcResult again = postJson("/preps", LEAD, "{\"institution_id\":\"" + INST + "\",\"bid_case_id\":\"" + bid + "\"}");
        assertEquals(again.getResponse().getContentAsString(), 201, again.getResponse().getStatus());
        List<Map<String, Object>> r = rows(bid);
        assertEquals(1, r.size());
        assertEquals("D_INST_BIZ", r.get(0).get("DEPT_CD"));
        assertEquals("REVIVE", r.get(0).get("BASIS_CD"));
    }

    @Test
    public void deptOf는_영업_소속만_부서를_돌려준다() {
        SysUser sales = new SysUser();
        sales.setOrgFuncCd("SALES");
        sales.setOrgDeptCd("D_INST_SALES");
        assertEquals("D_INST_SALES", OrgScope.deptOf(sales));
        SysUser it = new SysUser();
        it.setOrgFuncCd("IT");
        it.setOrgDeptCd("D_INST_IT");
        assertNull(OrgScope.deptOf(it));
        assertNull(OrgScope.deptOf(new SysUser()));
        assertNull(OrgScope.deptOf(null));
    }

    @Test
    public void 시드_081의_팀은_상위_부서_이름과_이어진다() throws Exception {
        setUnit(MEMBER, "T_SALES_LOCAL");
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT o.UNIT_LEVEL AS LV, pu.UNIT_NAME AS PN FROM USERS u JOIN ORG_UNIT o ON o.UNIT_CD = u.ORG_UNIT_CD "
                        + "JOIN ORG_UNIT pu ON pu.UNIT_CD = o.PARENT_CD WHERE u.EMP_NO = ?", MEMBER);
        assertEquals("TEAM", row.get("LV"));
        assertEquals("기관영업부", row.get("PN"));
    }
}
