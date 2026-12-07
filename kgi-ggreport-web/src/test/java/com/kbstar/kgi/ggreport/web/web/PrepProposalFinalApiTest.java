package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.TaskFiles;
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
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 148 2차 — 상세(GET /bidcases/{id}/prep)의 {@code proposal_final}: 디자이너 작업이 최종완료(영업부장 최종 결재까지 끝)일 때만 그 작업 폴더의 파일이 행으로 나온다.
 * 열람 허가자에게는 빈 배열, 응답에 사번 키·값이 없다. 준비·도우미는 ProposalViewGrantApiTest 와 같다(복사 — 그 파일은 고치지 않는다).
 * 작업 폴더는 테스트 설정의 output-root 아래에 만들고 @After 에서 지운다. 등장인물: 김영업 3918264(담당 영업)·강팀장 5047192(영업팀장)·권전산 4482971(IT)·오전산 6295038(IT 팀장).
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepProposalFinalApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String IT = "4482971";
    private static final String IT_LEAD = "6295038";
    private static final String INST = "nowon";
    private static final String TID = "task-pf-final-1";
    private static final String FILE_NAME = "제안서_최종.pptx";
    private static final String APPROVER = "표부장";
    private static final String LOGGED = "2026-12-07T10:20:30+09:00";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private BidTargetSettings settings;
    @Autowired private AppProperties properties;
    private final ObjectMapper om = new ObjectMapper();

    private String bid;
    private String instName;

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
        settings.setApprovalSkip(false);
        flushCache();
        MvcResult r = postJson("/preps", SALES, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        instName = jdbc.queryForObject("SELECT NAME_KO FROM INSTITUTIONS WHERE INSTITUTION_ID = ?", String.class, INST);
        flushCache();
    }

    @After
    public void 정리() {
        settings.setApprovalSkip(false);
        try {
            File dir = TaskFiles.taskDir(properties.getOutputRoot(), instName, TID);
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    f.delete();
                }
            }
            dir.delete();
        } catch (RuntimeException ignore) {
            // 준비 단계에서 실패해 instName 이 없을 수 있다
        }
    }

    // ── 도우미(ProposalViewGrantApiTest 방식 복사) ─────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String body(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    private int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private long created(MvcResult r) throws Exception {
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        return json(r).path("req_id").asLong();
    }

    private MvcResult decide(long id, String emp, String decision) throws Exception {
        return postJson("/approval-requests/" + id + "/decide", emp, "{\"decision\":\"" + decision + "\",\"comment\":\"\"}");
    }

    // ── 이 시험의 도우미 ─────────────────────────────────────────────

    private String prepPath() {
        return "/bidcases/" + bid + "/prep";
    }

    /** 디자이너 작업 한 건 + 작업 폴더에 파일 1개. */
    private void designTask(String statusValue) throws Exception {
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE, FINAL_APPROVER) VALUES (?,?,?,?,?,?)",
                TID, bid, "디자이너", statusValue, "박디자이너", APPROVER);
        TaskFiles.save(properties.getOutputRoot(), instName, TID, FILE_NAME, "pf".getBytes(StandardCharsets.UTF_8));
    }

    private void dsnFinalAct() {
        jdbc.update("INSERT INTO BID_PREP_ACT (BID_CASE_ID, ACTION_CD, OUTCOME, STATE_CD, SCREEN_ID, BUTTON_ID, LOGGED_AT) VALUES (?,?,?,?,?,?,?)",
                bid, "DSN_FINAL", "OK", "IN_PROGRESS", "DESIGN_REVIEW", "DSN_FINAL", LOGGED);
    }

    private JsonNode detailAsSales() throws Exception {
        MvcResult d = getAs(prepPath(), SALES);
        assertEquals(body(d), 200, status(d));
        return json(d);
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void 최종완료면_확정본_1행() throws Exception {
        designTask("최종완료");
        dsnFinalAct();
        JsonNode pf = detailAsSales().path("proposal_final");
        assertTrue(pf.isArray());
        assertEquals(1, pf.size());
        JsonNode row = pf.get(0);
        assertEquals(FILE_NAME, row.path("name").asText());
        assertEquals("pptx", row.path("kind").asText());
        assertEquals(LOGGED, row.path("approved_at").asText());
        assertEquals(APPROVER, row.path("approver_name").asText());
        assertEquals(TID, row.path("task_id").asText());
        assertFalse(row.toString(), row.has("emp_no") || row.has("approver_emp_no"));
    }

    @Test
    public void 최종완료_전_상태는_빈_배열() throws Exception {
        designTask("1차완료");
        dsnFinalAct();
        JsonNode pf = detailAsSales().path("proposal_final");
        assertTrue(pf.isArray());
        assertEquals(0, pf.size());
        jdbc.update("UPDATE TASKS SET STATUS = '2차완료' WHERE TASK_ID = ?", TID);
        flushCache();
        pf = detailAsSales().path("proposal_final");
        assertTrue(pf.isArray());
        assertEquals(0, pf.size());
    }

    @Test
    public void 결재_기록_없는_최종완료는_시각_null() throws Exception {
        designTask("최종완료");
        JsonNode pf = detailAsSales().path("proposal_final");
        assertEquals(1, pf.size());
        assertTrue(pf.get(0).path("approved_at").isNull());
        assertEquals(APPROVER, pf.get(0).path("approver_name").asText());
    }

    @Test
    public void 열람_허가자는_빈_배열_사번_없음() throws Exception {
        designTask("최종완료");
        dsnFinalAct();
        long aid = created(postJson("/bidcases/" + bid + "/proposal-assignees/requests", SALES, "{\"emp_no\":\"" + IT + "\"}"));
        assertEquals(200, status(decide(aid, IT_LEAD, "APPROVE")));
        long vid = created(postJson("/bidcases/" + bid + "/view-requests", IT, "{\"section_cd\":\"PREP\"}"));
        assertEquals(200, status(decide(vid, LEAD, "APPROVE")));
        MvcResult d = getAs(prepPath(), IT);
        assertEquals(body(d), 200, status(d));
        JsonNode o = json(d);
        assertEquals("PROPOSAL_GRANT_PREP", o.path("view_basis").asText());
        assertTrue(o.path("proposal_final").isArray());
        assertEquals(0, o.path("proposal_final").size());
        String text = body(d);
        assertFalse(text, text.contains(SALES));
        assertFalse(text, text.contains(LEAD));
        assertFalse(text, text.contains(FILE_NAME));
    }
}
