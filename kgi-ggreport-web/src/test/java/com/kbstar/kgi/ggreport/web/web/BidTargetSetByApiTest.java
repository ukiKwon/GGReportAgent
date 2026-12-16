package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.TestTeams;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 사용자 12-16 — GET /bid-targets 목표 줄의 설정 팀·부서(set_by_dept_name·set_by_team_name·set_by_own_team).
 * 설정한 사람 = 결재 요청자(결재 없으면 그 REV 입력자). 팀·부서를 모르면 세 값 모두 null. 사번은 싣지 않는다. 가상 값만.
 * 시드 목표의 입력자를 시험 안에서 바꿔 판정한다(롤백으로 원복). ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class BidTargetSetByApiTest {
    private static final String LOCAL_USER = "3918264";    // 지자체팀으로 배정
    private static final String PUBLIC_USER = "3361829";   // 공공기관팀으로 배정
    private static final String INST = "nowon";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;

    @Before public void 바탕() {
        TestTeams.assign(jdbc, TestTeams.LOCAL, LOCAL_USER);
        TestTeams.assign(jdbc, TestTeams.PUBLIC, PUBLIC_USER);
        TestGoals.seedThisYear(jdbc, INST);
    }

    /** 올해 목표 줄의 입력자를 바꾸고 결재 연결을 뗀다(입력자 판정 경로). */
    private void setEditor(String emp) {
        jdbc.update("UPDATE INST_BID_TARGET SET EDITOR_EMP_NO=?, APPROVAL_REQ_ID=NULL WHERE INSTITUTION_ID=? AND KIND_CD='GOAL' AND TARGET_YEAR=?",
                emp, INST, TestGoals.thisYear());
    }

    private JsonNode itemAs(String emp) throws Exception {
        MvcResult r = mockMvc.perform(get("/bid-targets").header(Actor.HEADER, emp)).andReturn();
        String body = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(body, 200, r.getResponse().getStatus());
        for (JsonNode it : JSON.readTree(body).path("items")) {
            if (INST.equals(it.path("institution_id").asText())) return it;
        }
        fail("목표 줄이 없다: " + INST);
        return null;
    }

    @Test public void a_다른_팀이_설정한_목표는_팀_부서_이름과_own_team_false() throws Exception {
        setEditor(PUBLIC_USER);
        JsonNode it = itemAs(LOCAL_USER);
        assertEquals("공공기관팀", it.path("set_by_team_name").asText());
        assertEquals("SETTER", it.path("set_by_basis").asText());
        String dept = jdbc.queryForObject("SELECT UNIT_NAME FROM ORG_UNIT WHERE UNIT_CD=(SELECT PARENT_CD FROM ORG_UNIT WHERE UNIT_CD=?)",
                String.class, TestTeams.PUBLIC);
        assertEquals(dept, it.path("set_by_dept_name").asText());
        assertTrue(it.path("set_by_own_team").isBoolean());
        assertFalse(it.path("set_by_own_team").asBoolean());
    }

    @Test public void b_같은_팀이_설정했으면_own_team_true() throws Exception {
        setEditor(PUBLIC_USER);
        JsonNode it = itemAs(PUBLIC_USER);
        assertEquals("공공기관팀", it.path("set_by_team_name").asText());
        assertTrue(it.path("set_by_own_team").asBoolean());
    }

    @Test public void c_USERS에_없는_시드_입력자는_세_값_모두_null() throws Exception {
        setEditor("0000000");
        TestTeams.setInstType(jdbc, INST, "");   // 12-16 — 종류가 있으면 소관 팀으로 환산되므로 종류를 비워 '미상'을 만든다(e·f 가 환산을 본다)
        JsonNode it = itemAs(LOCAL_USER);
        assertTrue(it.has("set_by_team_name") && it.path("set_by_team_name").isNull());
        assertTrue(it.has("set_by_dept_name") && it.path("set_by_dept_name").isNull());
        assertTrue(it.has("set_by_own_team") && it.path("set_by_own_team").isNull());
    }

    @Test public void d_설정자가_폐기된_팀이면_알_수_없음_null() throws Exception {
        setEditor(PUBLIC_USER);
        jdbc.update("UPDATE ORG_UNIT SET ENABLED=0 WHERE UNIT_CD=?", TestTeams.PUBLIC);   // 롤백으로 원복
        TestTeams.setInstType(jdbc, INST, "");   // 종류를 비워 소관 팀 환산을 막는다
        JsonNode it = itemAs(LOCAL_USER);
        assertTrue(it.path("set_by_team_name").isNull());
        assertTrue(it.path("set_by_own_team").isNull());
    }

    @Test public void e_설정_팀을_모르는_지자체_기관_목표는_지자체팀_부서로_보인다() throws Exception {
        setEditor("0000000");   // 부장이 결재 없이 정했거나 사번 미상 — 설정 팀 불명
        String dept = jdbc.queryForObject("SELECT UNIT_NAME FROM ORG_UNIT WHERE UNIT_CD=(SELECT PARENT_CD FROM ORG_UNIT WHERE UNIT_CD=?)",
                String.class, TestTeams.LOCAL);
        JsonNode mine = itemAs(LOCAL_USER);
        assertEquals("지자체팀", mine.path("set_by_team_name").asText());
        assertEquals("TYPE_OWNER", mine.path("set_by_basis").asText());
        assertEquals(dept, mine.path("set_by_dept_name").asText());
        assertTrue(mine.path("set_by_own_team").asBoolean());
        JsonNode other = itemAs(PUBLIC_USER);
        assertEquals("지자체팀", other.path("set_by_team_name").asText());
        assertTrue(other.path("set_by_own_team").isBoolean());
        assertFalse(other.path("set_by_own_team").asBoolean());
    }

    @Test public void f_종류가_빈_기관_목표는_설정_팀_미상_null() throws Exception {
        setEditor("0000000");
        TestTeams.setInstType(jdbc, INST, "");
        JsonNode it = itemAs(LOCAL_USER);
        assertTrue(it.path("set_by_team_name").isNull());
        assertTrue(it.path("set_by_dept_name").isNull());
        assertTrue(it.path("set_by_own_team").isNull());
    }

    @Test public void g_종류가_소관_표_밖이면_미상_null() throws Exception {
        setEditor("0000000");
        TestTeams.setInstType(jdbc, INST, "자치구");
        JsonNode it = itemAs(LOCAL_USER);
        assertTrue(it.path("set_by_team_name").isNull());
        assertTrue(it.path("set_by_own_team").isNull());
    }
}
