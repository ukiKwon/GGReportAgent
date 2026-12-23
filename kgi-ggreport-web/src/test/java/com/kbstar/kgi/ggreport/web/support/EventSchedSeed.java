package com.kbstar.kgi.ggreport.web.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 행사 일정 시험 시드 — EventScheduleApiTest 의 준비()·flushCache·planPt·saveOk(+body) 를 그대로 옮긴 공용 도우미(가상 데이터).
 * @Transactional 시험 안에서만 쓴다. 조직 표(L01)와 ORG_MODE=ENFORCE 는 메모리 캐시를 만들므로 시험은 끝에서 flushCache 를 부른다.
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 도우미이지 사칭 방지가 아니다.
 */
public final class EventSchedSeed {
    private static final ObjectMapper OM = new ObjectMapper();
    private static final String SEED_AT = "2026-12-04T00:00:00+09:00";

    private EventSchedSeed() {
    }

    /** 조직 표(L01 가상) 적재 + ORG_MODE ENFORCE 켬 + 캐시 비움 — 정본 준비()의 앞부분. */
    public static void orgOn(JdbcTemplate jdbc, DataSource ds, MockMvc mvc) throws Exception {
        Connection c = DataSourceUtils.getConnection(ds);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, ds);
        }
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        flushCache(mvc);
    }

    public static void flushCache(MockMvc mvc) throws Exception {
        mvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    /** 건 열기 — emp 가 만들고 진행 중으로 올리고 활성 담당으로 둔다(정본 준비()의 뒷부분). bid 를 돌려준다. */
    public static String openCase(MockMvc mvc, JdbcTemplate jdbc, String inst, String emp) throws Exception {
        MvcResult r = mvc.perform(post("/preps").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"" + inst + "\"}").header("X-Emp-No", emp)).andReturn();
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 201, r.getResponse().getStatus());
        String bid = OM.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, emp, SEED_AT, emp, SEED_AT);
        assign(jdbc, bid, emp, emp);
        flushCache(mvc);
        return bid;
    }

    /** 활성 담당 한 줄 더하기. */
    public static void assign(JdbcTemplate jdbc, String bid, String emp, String by) {
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, emp, by, SEED_AT);
    }

    /** 행사 예정일 저장 — 정본 planPt(PT 고정)를 행사 코드 인자로 일반화(개정 0 에서 시작). */
    public static void planDate(MockMvc mvc, String bid, String emp, String ev, String date) throws Exception {
        MvcResult r = mvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/" + ev).contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + date + "\",\"base_rev\":0}").header("X-Emp-No", emp)).andReturn();
        assertEquals("준비: " + ev + " 계획일 저장 " + r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
    }

    /** 행사 일정(시각·장소·참석·메모) 통째 저장 — 정본 body()+putAs(ui=true)+saveOk. base 는 낙관적 개정. */
    public static void saveEvent(MockMvc mvc, String bid, String emp, String ev, String time, String place,
                                 String ceo, String exec, String dept, String[] deptCds, String memo, int base) throws Exception {
        ObjectNode n = OM.createObjectNode();
        n.put("start_time", time);
        n.put("place", place);
        n.put("attend_ceo", ceo);
        n.put("attend_exec_head", exec);
        n.put("attend_dept_head", dept);
        if (deptCds != null) {
            ArrayNode a = n.putArray("attend_dept_cds");
            for (String c : deptCds) {
                a.add(c);
            }
        }
        n.put("memo", memo);
        n.put("base_rev", base);
        MvcResult r = mvc.perform(put("/bidcases/" + bid + "/events/" + ev)
                .contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8")
                .content(n.toString().getBytes(StandardCharsets.UTF_8)).header("X-Emp-No", emp)
                .header("X-Screen-Id", "event_sched").header("X-Button-Id", "edit_save")).andReturn();
        assertEquals("준비: 행사 일정 저장 " + r.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, r.getResponse().getStatus());
    }
}
