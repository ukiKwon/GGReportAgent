package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.AppTest;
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 팀 작업 1차 결재의 건 범위(security F6 12-11). 시드(009·L01, 가상): 이영업 5047192(기관영업부 영업팀장) · 강법원 4159283(기관사업부 영업팀장) ·
 * 6295038(지자체 전산팀장) · 8892046(법원 전산팀장). ⚠️ X-Emp-No 는 자기신고 — 고정하는 것은 업무 규칙이다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class TaskApproveScopeApiTest {

    private static final String LEAD = "5047192", BIZ_LEAD = "4159283", IT_LEAD = "6295038", IT_COURT_LEAD = "8892046";
    private static final String HEAD = "2674805";   // 기관영업부 = 옛 기관 워크플로 담당 부서의 부장(legacyHead)

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;

    private String bid;
    private String sales;
    private String it;
    private String design;

    @Before
    public void 제출된_작업() {
        String k = UUID.randomUUID().toString().substring(0, 8);
        bid = "bc-as-" + k;
        sales = "task-as-s-" + k;
        it = "task-as-i-" + k;
        design = "task-as-d-" + k;
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", bid, "nowon");
        task(sales, "영업", "김영업");
        task(it, "전산", "권전산");
        task(design, "디자이너", "박디자이너");
    }

    // ── 도우미 ──────────────────────────────────────────────────────

    private void task(String id, String team, String assignee) {
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE) VALUES (?,?,?,?,?)", id, bid, team, "1차완료", assignee);
    }

    private void orgOn() {
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        jdbc.update("INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT) VALUES (?, 'D_INST_BIZ', 'BF_MANUAL', NULL, '2026-12-11T00:00:00+09:00')", bid);
    }

    private int approve(String taskId, String emp, boolean ok) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post("/tasks/" + taskId + "/approve")
                .header("X-User-Id", "web-user").header("X-Emp-No", emp)
                .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":" + ok + ",\"comment\":\"표 보완\"}"))
                .andReturn().getResponse().getStatus();
    }

    private String value(String column, String id) {
        return jdbc.queryForObject("SELECT " + column + " FROM TASKS WHERE TASK_ID=?", String.class, id);
    }

    private int count(String sql, Object... a) {
        return jdbc.queryForObject(sql, Integer.class, a);
    }

    // ── 시험 ────────────────────────────────────────────────────────

    @Test
    public void 꺼짐이면_영업팀장_결재는_그대로() throws Exception {
        assertEquals(200, approve(sales, LEAD, true));
        assertEquals("2차완료", value("STATUS", sales));
    }

    @Test
    public void 켜짐_건_부서_밖_영업팀장은_승인도_반려도_403이고_아무것도_안_바뀐다() throws Exception {
        orgOn();
        int notes = count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=?", "김영업");
        assertEquals(403, approve(sales, LEAD, true));
        assertEquals(403, approve(sales, LEAD, false));
        assertEquals("1차완료", value("STATUS", sales));
        assertNull(value("LAST_DECISION_CD", sales));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD IN ('TASK_APPROVE','TASK_REJECT') AND OUTCOME='OK'", bid));
        assertEquals(notes, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE RECIPIENT=?", "김영업"));
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=? AND STATUS_CODE=403",
                LEAD, "/tasks/" + sales + "/approve") >= 2);
    }

    @Test
    public void 켜짐_건_부서의_영업팀장은_승인한다() throws Exception {
        orgOn();
        assertEquals(200, approve(sales, BIZ_LEAD, true));
        assertEquals("2차완료", value("STATUS", sales));
        assertEquals(BIZ_LEAD, value("LAST_DECIDED_BY", sales));
    }

    @Test
    public void 켜짐_건_부서_밖_영업팀장은_디자이너_1차도_403() throws Exception {
        orgOn();
        assertEquals(403, approve(design, LEAD, true));
        assertEquals("1차완료", value("STATUS", design));
    }

    @Test
    public void 켜짐_전산팀장은_담당이_내_팀원일_때만() throws Exception {
        orgOn();
        assertEquals(403, approve(it, IT_COURT_LEAD, true));
        assertEquals("1차완료", value("STATUS", it));
        assertEquals(200, approve(it, IT_LEAD, true));
    }

    @Test
    public void 켜짐_범위_밖_전산팀장은_반려도_403이고_상태가_그대로다() throws Exception {
        orgOn();
        assertEquals(403, approve(it, IT_COURT_LEAD, false));
        assertEquals("1차완료", value("STATUS", it));
        assertNull(value("LAST_DECISION_CD", it));
    }

    @Test
    public void 켜짐_영업부장은_디자이너_2차완료를_최종_결재한다() throws Exception {
        orgOn();
        jdbc.update("UPDATE TASKS SET STATUS='2차완료' WHERE TASK_ID=?", design);
        assertEquals(200, approve(design, HEAD, true));
        assertEquals("최종완료", value("STATUS", design));
    }

    @Test
    public void 켜짐_전산팀장은_활성_IT_배정자가_내_팀원이면_승인한다() throws Exception {
        orgOn();
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?,?,?,1,?,?)",
                bid, "6513840", "IT", IT_COURT_LEAD, "2026-12-11T00:00:00+09:00");
        assertEquals(200, approve(it, IT_COURT_LEAD, true));
    }
}
