package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 150 3단계 — 사용자 12-07: 배정된 전산·디자이너 담당자는 '제안서 작성' 구간을 읽기만 한다.
 * 제출서류 목록은 읽을 수 있고(can_edit·can_check 거짓, import 없음), 제출서류 쓰기는 모두 404(기존 열람 관문), 현황 표 칸·계획일은 403(영업 밖 역할).
 * 준비·도우미는 ProposalAssignApiTest 와 같다(복사 — 그 파일은 고치지 않는다). L01 가상 시드, 스위치 켬, 건 A 진행 중.
 * 등장인물: 김영업 3918264(담당 영업)·강팀장 5047192(영업팀장)·권전산 4482971(IT)·오전산 6295038(같은 팀 IT 팀장)·박디자이너 7130526.
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class ProposalReadOnlyApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String IT = "4482971";
    private static final String IT_LEAD = "6295038";
    private static final String DESIGNER = "7130526";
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
        MvcResult r = postJson("/preps", SALES, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
    }

    // ── 도우미(ProposalAssignApiTest 68~145 방식 복사) ───────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult putJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult deleteAs(String path, String emp) throws Exception {
        return mockMvc.perform(delete(path).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    private static boolean nullish(JsonNode n) {
        return n == null || n.isNull() || n.isMissingNode();
    }

    private long created(MvcResult r) throws Exception {
        assertEquals(r.getResponse().getContentAsString(), 201, r.getResponse().getStatus());
        return json(r).path("req_id").asLong();
    }

    private void assignDone(String target, String approver) throws Exception {
        long id = created(postJson("/bidcases/" + bid + "/proposal-assignees/requests", SALES, "{\"emp_no\":\"" + target + "\"}"));
        MvcResult d = postJson("/approval-requests/" + id + "/decide", approver, "{\"decision\":\"APPROVE\",\"comment\":\"\"}");
        assertEquals(d.getResponse().getContentAsString(), 200, d.getResponse().getStatus());
    }

    // ── 이 시험의 도우미 ─────────────────────────────────────────────

    private String sd() {
        return "/bidcases/" + bid + "/prep/submit-docs";
    }

    /** 영업 담당이 서류 한 줄을 추가하고 item_id 를 돌려준다(개정 1). */
    private long salesAddsItem() throws Exception {
        MvcResult r = postJson(sd() + "/items", SALES, "{\"lines\":\"읽기전용시험서류\",\"kind_cd\":\"REQ\"}");
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 201, r.getResponse().getStatus());
        return json(r).path("added").get(0).path("item_id").asLong();
    }

    private int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private int actCount(String action, String outcome) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID = ? AND ACTION_CD = ? AND OUTCOME = ?",
                Integer.class, bid, action, outcome).intValue();
    }

    private static final String MARK_BODY = "{\"mark_cd\":\"DONE\",\"base_rev\":0}";
    private static final String PLAN_BODY = "{\"plan_date\":\"2027-03-15\",\"base_rev\":0}";

    private void assertBoardAndPlanDenied(String emp) throws Exception {
        for (String col : new String[]{"PRESENT_DOC", "SUBMIT_DOCS", "PT", "RESULT"}) {
            assertEquals(col, 403, status(putJson("/bidcases/" + bid + "/prep/board-checks/" + col, emp, MARK_BODY)));
        }
        for (String step : new String[]{"PT", "PROPOSAL", "FIN_COMMITTEE"}) {
            assertEquals(step, 403, status(putJson("/bidcases/" + bid + "/prep/plan-dates/" + step, emp, PLAN_BODY)));
        }
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void 배정된_전산팀원은_제출서류_목록을_읽기만() throws Exception {
        salesAddsItem();
        assignDone(IT, IT_LEAD);
        MvcResult r = getAs(sd(), IT);
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, status(r));
        JsonNode o = json(r);
        assertFalse(o.path("can_edit").asBoolean());
        assertFalse(o.path("can_check").asBoolean());
        assertEquals("NOT_ASSIGNEE", o.path("edit_block").asText());
        assertTrue(nullish(o.path("import")));
        assertEquals("PROPOSAL_ASSIGNEE", o.path("view_basis").asText());
        assertEquals(1, o.path("items").size());
        String detail = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='GET' AND REQ_PATH=? ORDER BY LOG_ID DESC",
                String.class, sd()).get(0);
        assertTrue(detail, detail.endsWith(" via=proposal"));
    }

    @Test
    public void 제출서류_쓰기는_전부_404() throws Exception {
        long item = salesAddsItem();
        assignDone(IT, IT_LEAD);
        assertEquals(404, status(postJson(sd() + "/items", IT, "{\"lines\":\"몰래추가\",\"kind_cd\":\"REQ\"}")));
        assertEquals(404, status(putJson(sd() + "/items/" + item, IT, "{\"base_rev\":1,\"name\":\"몰래수정\"}")));
        assertEquals(404, status(postJson(sd() + "/items/" + item + "/unuse", IT, "{\"base_rev\":1}")));
        assertEquals(404, status(postJson(sd() + "/items/" + item + "/restore", IT, "{\"base_rev\":1}")));
        assertEquals(404, status(putJson(sd() + "/items/" + item + "/check", IT, "{\"base_rev\":1,\"checked\":true}")));
        assertEquals(404, status(postJson(sd() + "/import", IT, "{\"trigger\":\"MANUAL\"}")));
        assertEquals(404, status(getAs(sd() + "/import/1/lines", IT)));
        // 영업이 보는 목록은 그대로 — 추가 1줄, 이름 그대로
        JsonNode list = json(getAs(sd(), SALES));
        assertEquals(1, list.path("items").size());
        assertTrue(list.path("can_edit").asBoolean());
    }

    @Test
    public void 현황표_칸_체크는_어느_칸이든_403() throws Exception {
        assignDone(IT, IT_LEAD);
        for (String col : new String[]{"PRESENT_DOC", "SUBMIT_DOCS", "PT", "RESULT"}) {
            assertEquals(col, 403, status(putJson("/bidcases/" + bid + "/prep/board-checks/" + col, IT, MARK_BODY)));
        }
        assertEquals(4, actCount("DASH_CHECK", "DENIED"));
    }

    @Test
    public void 계획일은_어느_단계든_403() throws Exception {
        assignDone(IT, IT_LEAD);
        for (String step : new String[]{"PT", "PROPOSAL", "FIN_COMMITTEE"}) {
            assertEquals(step, 403, status(putJson("/bidcases/" + bid + "/prep/plan-dates/" + step, IT, PLAN_BODY)));
        }
    }

    @Test
    public void 디자이너도_같다() throws Exception {
        long item = salesAddsItem();
        assignDone(DESIGNER, LEAD);
        MvcResult r = getAs(sd(), DESIGNER);
        assertEquals(r.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, status(r));
        assertFalse(json(r).path("can_edit").asBoolean());
        assertFalse(json(r).path("can_check").asBoolean());
        assertTrue(nullish(json(r).path("import")));
        assertEquals(404, status(postJson(sd() + "/items", DESIGNER, "{\"lines\":\"몰래추가\",\"kind_cd\":\"REQ\"}")));
        assertEquals(404, status(putJson(sd() + "/items/" + item + "/check", DESIGNER, "{\"base_rev\":1,\"checked\":true}")));
        assertBoardAndPlanDenied(DESIGNER);
    }

    @Test
    public void 배정_전_해제_뒤_목록_404() throws Exception {
        assertEquals(404, status(getAs(sd(), IT)));   // 배정 전
        assignDone(IT, IT_LEAD);
        assertEquals(200, status(getAs(sd(), IT)));
        assertEquals(200, status(deleteAs("/bidcases/" + bid + "/proposal-assignees/" + IT, SALES)));
        assertEquals(404, status(getAs(sd(), IT)));   // 해제 뒤
    }

    @Test
    public void 영업_담당은_그대로() throws Exception {
        long item = salesAddsItem();
        assignDone(IT, IT_LEAD);   // 담당자가 있어도 영업 담당의 권한은 그대로
        assertEquals(200, status(putJson("/bidcases/" + bid + "/prep/board-checks/PRESENT_DOC", SALES, MARK_BODY)));
        assertEquals(200, status(putJson("/bidcases/" + bid + "/prep/plan-dates/PT", SALES, PLAN_BODY)));
        MvcResult chk = putJson(sd() + "/items/" + item + "/check", SALES, "{\"base_rev\":1,\"checked\":true}");
        assertEquals(chk.getResponse().getContentAsString(StandardCharsets.UTF_8), 200, status(chk));
        JsonNode list = json(getAs(sd(), SALES));
        assertTrue(list.path("can_edit").asBoolean());
        assertTrue(list.path("can_check").asBoolean());
        assertFalse(list.has("view_basis"));
    }
}
