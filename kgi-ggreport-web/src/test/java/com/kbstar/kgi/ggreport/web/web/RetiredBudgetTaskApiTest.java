package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.service.BidCaseCommandService;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 12-08 '예산' 작업 폐지 — 새 건에는 만들지 않고, 이미 쌓인 행은 지우지 않은 채 작업함 조회·확정 판단에서만 뺀다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class RetiredBudgetTaskApiTest {

    private static final String HEAD = "2674805";   // 영업부장

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private BidCaseCommandService commands;
    private final ObjectMapper json = new ObjectMapper();

    private String k;
    private String bid;
    private String designerTask;

    @Before
    public void caseWithOldBudgetTask() {
        k = UUID.randomUUID().toString().substring(0, 8);
        bid = "bc-rtd-" + k;
        designerTask = "task-rtd-d-" + k;
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", bid, "nowon");
        task("task-rtd-s-" + k, "영업", "2차완료");
        task("task-rtd-i-" + k, "전산", "2차완료");
        task("task-rtd-b-" + k, "예산", "작성중");
        task(designerTask, "디자이너", "작성중");
    }

    @Test
    public void 새_건에는_영업과_전산_작업만_만든다() {
        String fresh = "bc-rtd-new-" + k;
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", fresh, "nowon");

        assertEquals(2, commands.createTasksForBidCase(fresh).size());

        assertEquals(Arrays.asList("영업", "전산"), jdbc.queryForList(
                "SELECT TEAM FROM TASKS WHERE BID_CASE_ID=? ORDER BY TEAM", String.class, fresh));
    }

    @Test
    public void 옛_예산_작업이_작성중이어도_최종_판단을_막지_않고_그대로_남는다() throws Exception {
        MockHttpServletResponse r = mockMvc.perform(MockMvcRequestBuilders.post("/bidcases/" + bid + "/finalize")
                .header("X-User-Id", "web-user").header("X-Emp-No", HEAD)
                .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":false}"))
                .andReturn().getResponse();

        assertEquals(200, r.getStatus());
        assertEquals("작성중", jdbc.queryForObject(
                "SELECT STATUS FROM TASKS WHERE TASK_ID=?", String.class, "task-rtd-b-" + k));
    }

    @Test
    public void 작업함_조회에는_옛_예산_작업이_나오지_않는다() throws Exception {
        assertEquals(Arrays.asList("디자이너", "영업", "전산"),
                teams(getJson("/bidcases/" + bid, HEAD).path("tasks")));

        assertEquals(0, getJson("/tasks?team=예산", null).size());
        assertTrue(getJson("/tasks?team=영업", null).size() > 0);

        List<String> handoff = teams(getJson("/tasks/" + designerTask + "/handoff", null).path("teams"));
        assertTrue(handoff.contains("영업"));
        assertFalse(handoff.contains("예산"));
    }

    private void task(String id, String team, String status) {
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS) VALUES (?,?,?,?)", id, bid, team, status);
    }

    private JsonNode getJson(String path, String emp) throws Exception {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b = MockMvcRequestBuilders.get(path);
        if (emp != null) {
            b.header("X-Emp-No", emp);
        }
        MockHttpServletResponse r = mockMvc.perform(b).andReturn().getResponse();
        assertEquals(path, 200, r.getStatus());
        return json.readTree(r.getContentAsString(StandardCharsets.UTF_8));
    }

    private static List<String> teams(JsonNode rows) {
        List<String> out = new ArrayList<String>();
        for (JsonNode row : rows) {
            out.add(row.path("team").asText());
        }
        return out;
    }
}
