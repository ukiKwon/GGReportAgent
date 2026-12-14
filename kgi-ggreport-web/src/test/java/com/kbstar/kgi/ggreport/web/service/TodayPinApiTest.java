package com.kbstar.kgi.ggreport.web.service;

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
import org.springframework.dao.DataIntegrityViolationException;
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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * '오늘 할 일' 별(111, 사용자 12-14) — PUT·DELETE /me/today-pins/{건 번호} 와 GET /me/today-tasks 의 별 앞세우기.
 * 준비는 TodayTaskApiTest 와 같다(건 A 하나, 1대리 3918264 담당, 강팀장 5047192 영업팀장, 3부장 2674805 영업부장). 모두 가상.
 * 한계: 클래스가 @Transactional 이라 스레드 동시 요청(4건 동시)은 못 본다 — 대신 DB 칸 유니크(UK_UTP_SLOT)를 SQL 로 직접 확인한다.
 * 건이 하나뿐이라 3건 상한(409)·여러 별 순서는 이 시험에서 못 본다(후속: 건 여럿을 만드는 시드가 필요).
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class TodayPinApiTest {

    private static final String HEAD = "2674805";
    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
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
        assertEquals(text(r), 201, r.getResponse().getStatus());
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("DELETE FROM BID_PREP_TASK WHERE BID_CASE_ID = ?", bid);
        flushCache();
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception { return om.readTree(text(r)); }

    private static String text(MvcResult r) throws Exception { return r.getResponse().getContentAsString(StandardCharsets.UTF_8); }

    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args).intValue(); }

    private MvcResult send(boolean on, String emp, String id) throws Exception {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b = on ? put("/me/today-pins/{id}", id) : delete("/me/today-pins/{id}", id);
        if (emp != null) { b = b.header("X-Emp-No", emp); }
        return mockMvc.perform(b.header("X-Screen-Id", "home_portal")).andReturn();
    }

    private JsonNode tasks(String emp) throws Exception {
        MvcResult r = mockMvc.perform(get("/me/today-tasks").header("X-Emp-No", emp).header("X-Screen-Id", "home_portal").header("X-Button-Id", "home_enter")).andReturn();
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
    }

    private JsonNode lineOf(JsonNode body) {
        for (JsonNode n : body.path("items")) { if (bid.equals(n.path("bid_case_id").asText())) { return n; } }
        return null;
    }

    private void insertPin(String emp, String id, int slot, String at) {
        jdbc.update("INSERT INTO USER_TODAY_PIN (EMP_NO, BID_CASE_ID, SLOT_NO, PINNED_AT) VALUES (?, ?, ?, ?)", emp, id, slot, at);
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void 별을_켜면_응답과_오늘_할_일_줄에_반영되고_건수는_그대로다() throws Exception {
        JsonNode before = tasks(SALES);
        assertEquals(3, before.path("pin_max").asInt());
        assertEquals(0, before.path("pin_n").asInt());
        assertFalse(lineOf(before).path("pinned").asBoolean());
        assertTrue(lineOf(before).path("pin_order").isNull());

        MvcResult r = send(true, SALES, bid);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(String.valueOf(r.getResponse().getHeader("Cache-Control")).contains("no-store"));
        JsonNode b = json(r);
        assertEquals(bid, b.path("bid_case_id").asText());
        assertTrue(b.path("pinned").asBoolean());
        assertEquals(1, b.path("pin_n").asInt());
        assertEquals(3, b.path("pin_max").asInt());
        assertEquals(bid, b.path("pin_ids").get(0).asText());
        assertFalse("응답에 사번이 실렸다", text(r).contains(SALES));

        JsonNode after = tasks(SALES);
        assertEquals(bid, after.path("items").get(0).path("bid_case_id").asText());
        assertTrue(lineOf(after).path("pinned").asBoolean());
        assertEquals(1, lineOf(after).path("pin_order").asInt());
        assertEquals(1, after.path("pin_n").asInt());
        assertEquals(before.path("total").asInt(), after.path("total").asInt());
        assertEquals(before.path("overdue_n").asInt(), after.path("overdue_n").asInt());
        assertEquals("개인 표시 설정 — 감사 표에 남기지 않는다", 0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD LIKE 'TODAY_PIN%'"));
    }

    @Test
    public void 이미_단_건을_다시_켜도_성공이고_시각은_그대로_끄기는_없어도_성공이다() throws Exception {
        assertEquals(200, send(true, SALES, bid).getResponse().getStatus());
        String at = jdbc.queryForObject("SELECT PINNED_AT FROM USER_TODAY_PIN WHERE EMP_NO = ?", String.class, SALES);
        MvcResult again = send(true, SALES, bid);
        assertEquals(text(again), 200, again.getResponse().getStatus());
        assertEquals(at, jdbc.queryForObject("SELECT PINNED_AT FROM USER_TODAY_PIN WHERE EMP_NO = ?", String.class, SALES));
        assertEquals(1, count("SELECT COUNT(*) FROM USER_TODAY_PIN WHERE EMP_NO = ?", SALES));

        MvcResult off = send(false, SALES, bid);
        assertEquals(text(off), 200, off.getResponse().getStatus());
        assertFalse(json(off).path("pinned").asBoolean());
        assertEquals(0, json(off).path("pin_n").asInt());
        assertEquals(200, send(false, SALES, bid).getResponse().getStatus());   // 없는 별 끄기도 성공
        assertFalse(lineOf(tasks(SALES)).path("pinned").asBoolean());
    }

    @Test
    public void 안_보이는_건은_404_형식이_틀린_건_번호는_400이고_입력을_되돌려_보내지_않는다() throws Exception {
        MvcResult nf = send(true, SALES, "nope-1");
        assertEquals(404, nf.getResponse().getStatus());
        assertFalse(text(nf).contains("nope-1"));
        StringBuilder long65 = new StringBuilder();
        for (int i = 0; i < 65; i++) { long65.append('a'); }
        for (String bad : new String[]{"a b", long65.toString(), "a<b>"}) {
            MvcResult r = send(true, SALES, bad);
            assertEquals(bad, 400, r.getResponse().getStatus());
            assertFalse(text(r).contains(bad));
        }
        assertEquals(0, count("SELECT COUNT(*) FROM USER_TODAY_PIN"));
        assertEquals("점이 든 건 번호는 형식 검사를 통과해 404(보이지 않음)", 404, send(true, SALES, "a.b").getResponse().getStatus());
    }

    @Test
    public void 사번이_없으면_401_보이는_건이_없는_역할은_404다() throws Exception {
        assertEquals(401, send(true, null, bid).getResponse().getStatus());
        assertEquals(401, send(false, null, bid).getResponse().getStatus());
        assertEquals("영업부장은 오늘 할 일이 비어 별을 달 건이 없다", 404, send(true, HEAD, bid).getResponse().getStatus());
        assertEquals(200, send(false, HEAD, bid).getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM USER_TODAY_PIN"));
    }

    @Test
    public void 별은_사용자마다_따로다() throws Exception {
        assertEquals(200, send(true, SALES, bid).getResponse().getStatus());
        JsonNode lead = tasks(LEAD);
        assertNotNull(lineOf(lead));
        assertFalse("팀장 화면에 팀원의 별이 보이면 안 된다", lineOf(lead).path("pinned").asBoolean());
        assertEquals(0, lead.path("pin_n").asInt());
        assertEquals(200, send(true, LEAD, bid).getResponse().getStatus());
        assertEquals(200, send(false, LEAD, bid).getResponse().getStatus());
        assertTrue("팀장이 풀어도 팀원의 별은 남는다", lineOf(tasks(SALES)).path("pinned").asBoolean());
    }

    @Test
    public void 끝났거나_안_보이는_건의_별은_읽을_때_무시하고_칸이_모자랄_때만_치운다() throws Exception {
        insertPin(SALES, "gone-1", 1, "2026-12-01T00:00:00+09:00");
        insertPin(SALES, "gone-2", 2, "2026-12-01T00:00:01+09:00");
        JsonNode b = tasks(SALES);
        assertEquals("줄에 없는 별은 세지 않는다", 0, b.path("pin_n").asInt());
        assertEquals(2, count("SELECT COUNT(*) FROM USER_TODAY_PIN WHERE EMP_NO = ?", SALES));   // 읽기는 지우지 않는다
        assertEquals(200, send(true, SALES, bid).getResponse().getStatus());
        assertEquals("칸이 남으면 지난 별을 지우지 않는다", 3, count("SELECT COUNT(*) FROM USER_TODAY_PIN WHERE EMP_NO = ?", SALES));
        assertEquals("지난 별이 차지한 1·2칸은 피해 3칸을 받는다", 3, count("SELECT SLOT_NO FROM USER_TODAY_PIN WHERE EMP_NO = ? AND BID_CASE_ID = ?", SALES, bid));

        send(false, SALES, bid);
        insertPin(SALES, "gone-3", 3, "2026-12-01T00:00:02+09:00");   // 이제 지난 별 3줄로 칸이 가득
        assertEquals(200, send(true, SALES, bid).getResponse().getStatus());
        assertEquals("칸이 모자라면 지난 별을 치우고 켠다", 1, count("SELECT COUNT(*) FROM USER_TODAY_PIN WHERE EMP_NO = ?", SALES));
        assertTrue(lineOf(tasks(SALES)).path("pinned").asBoolean());
    }

    @Test
    public void 칸_번호_유니크가_같은_사용자의_4번째_행과_같은_칸_중복을_막는다() {
        insertPin(SALES, "x1", 1, "2026-12-01T00:00:00+09:00");
        insertPin(SALES, "x2", 2, "2026-12-01T00:00:01+09:00");
        insertPin(SALES, "x3", 3, "2026-12-01T00:00:02+09:00");
        try {
            insertPin(SALES, "x4", 3, "2026-12-01T00:00:03+09:00");
            fail("같은 사용자·같은 칸은 못 들어간다");
        } catch (DataIntegrityViolationException expected) { /* UK_UTP_SLOT */ }
        insertPin(LEAD, "x1", 1, "2026-12-01T00:00:00+09:00");   // 다른 사용자는 같은 칸·같은 건 가능
    }
}
