package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * security F6(12-13) — 공유 목록의 건 상한(ExecHomeService.caseCap)은 범위 안 건을 먼저 담고 남는 자리만큼 범위 밖 건에 적용한다.
 * 상한을 낮춰야 해서 ExecHomeService 와 같은 패키지에 둔다(끝나면 되돌린다). 준비·등장인물은 CalendarApiTest 와 같다(모두 가상).
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class ExecHomeCapApiTest {

    private static final String HEAD = "2674805";         // 영업부장 D_INST_SALES
    private static final String HEAD_OTHER = "3806152";   // 영업부장 D_INST_BIZ
    private static final String SALES = "3918264";
    private static final String INST = "nowon";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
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
        bid = om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
    }

    @After
    public void 상한_복원() {
        ExecHomeService.caseCap = ExecHomeService.CASE_CAP;
    }

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    @Test
    public void 건_상한은_범위_안_건을_먼저_담고_범위_밖_건에만_적용된다() throws Exception {
        String day = LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(10).toString();
        MvcResult p = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + day + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(p.getResponse().getContentAsString(), 200, p.getResponse().getStatus());
        // 더 새로운 범위 밖 진행 건(다른 기관, 기관사업부 부장이 확정) — 예전에는 이 건이 상한 자리를 먼저 차지했다
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES ('f6-other', 'dobong')");
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, UPDATED_BY, UPDATED_AT)"
                + " VALUES ('f6-other', 'dobong', 'IN_PROGRESS', ?, '2099-01-01T00:00:00+09:00', ?, '2099-01-01T00:00:00+09:00')", HEAD_OTHER, HEAD_OTHER);
        flushCache();
        ExecHomeService.caseCap = 1;
        MvcResult r = mockMvc.perform(get("/event-schedules").header("X-Emp-No", HEAD)
                .header("X-Screen-Id", "event_sched").header("X-Button-Id", "tab_open")).andReturn();
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode b = om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertTrue("상한에 닿아 잘렸다고 알려야 한다", b.path("truncated").asBoolean());
        JsonNode mine = null;
        for (JsonNode n : b.path("rows")) {
            if (bid.equals(n.path("bid_case_id").asText()) && "PT".equals(n.path("event_cd").asText())) { mine = n; }
            assertTrue("상한 1 이면 범위 밖 건은 자리가 없다", !"f6-other".equals(n.path("bid_case_id").asText()));
        }
        assertNotNull("자기 부서 건이 범위 밖 건에 밀리면 안 된다", mine);
        assertTrue(mine.path("in_scope").asBoolean());
    }
}
