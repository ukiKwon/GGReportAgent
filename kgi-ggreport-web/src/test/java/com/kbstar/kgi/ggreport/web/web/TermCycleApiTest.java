package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 협약 주기(106, NEXT 171) API. 사람: 영업팀 3918264 1대리 · 전산팀 4482971(열람만) · 디자이너 7130526. 기관 jongno. */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class TermCycleApiTest {
    private static final String SALES = "3918264", IT = "4482971", DESIGNER = "7130526";
    private static final String PATH = "/institutions/jongno/term-cycle";
    private static final String SAVE = "save_term_cycle", RESET = "reset_term_cycle";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;

    @Before
    public void clean() {
        jdbc.update("UPDATE INSTITUTIONS SET TERM = NULL WHERE INSTITUTION_ID = 'jongno'");
    }

    private static Map<String, Object> body(Object years, String reason, int base) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("term_years", years);
        m.put("reason", reason);
        m.put("base_rev_no", base);
        return m;
    }

    private MvcResult send(String emp, String path, String button, Object content) throws Exception {
        MockHttpServletRequestBuilder b = post(path).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(content));
        if (emp != null) b = b.header(Actor.HEADER, emp);
        b = b.header("X-Screen-Id", "institution_edit");
        if (button != null) b = b.header("X-Button-Id", button);
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult save(String emp, Object content) throws Exception { return send(emp, PATH, SAVE, content); }

    private MvcResult getAs(String emp, String url) throws Exception {
        MockHttpServletRequestBuilder b = get(url);
        if (emp != null) b = b.header(Actor.HEADER, emp);
        return mockMvc.perform(b).andReturn();
    }

    private static JsonNode json(MvcResult r) throws Exception { return JSON.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)); }
    private static int status(MvcResult r) { return r.getResponse().getStatus(); }
    private int rows() { return jdbc.queryForObject("SELECT COUNT(*) FROM INST_TERM_CYCLE WHERE INSTITUTION_ID='jongno'", Integer.class); }

    private String lastDetail() {
        List<String> d = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='POST' ORDER BY LOG_ID DESC", String.class);
        return d.isEmpty() ? null : d.get(0);
    }

    private void contract(int no, String from, String to) {
        jdbc.update("INSERT INTO INST_BANK_CONTRACT (INSTITUTION_ID, CONTRACT_NO, REV_NO, ACTION_CD, ORIGIN_CD, RANK_CD, BANK_CD, TERM_FROM, TERM_TO,"
                + " SRC_KIND, SRC_NO, CHECKED_DATE, EDITOR_EMP_NO, EDITOR_NAME, SCREEN_ID, BUTTON_ID, SAVED_AT)"
                + " VALUES ('jongno', ?, 1, 'SAVE', 'MANUAL', 'FIRST', 'B04', ?, ?, 'DOC_NO', '제2019-1호', '2026-11-25', '3918264', '1대리', 'seed', 'seed',"
                + " '2026-11-25T00:00:00+09:00')", no, from, to);
    }

    @Test
    public void T1_자료가_없으면_none_미확인() throws Exception {
        MvcResult r = getAs(SALES, PATH);
        assertEquals(200, status(r));
        JsonNode j = json(r);
        assertEquals("none", j.path("source").asText());
        assertTrue(j.path("term_years").isNull());
        assertFalse(j.path("is_estimated").asBoolean());
        assertTrue(j.path("estimate").isNull());
        assertEquals(0, j.path("rev_no").asInt());
        assertTrue(j.path("can_edit").asBoolean());
    }

    @Test
    public void T2_약정_회차가_있으면_예측이_기관_자료보다_앞선다() throws Exception {
        contract(1, "2015-01-01", "2018-12-31");
        contract(2, "2019-01-01", "2022-12-31");
        jdbc.update("UPDATE INSTITUTIONS SET TERM = 3 WHERE INSTITUTION_ID = 'jongno'");
        JsonNode j = json(getAs(SALES, PATH));
        assertEquals("estimate", j.path("source").asText());
        assertEquals(4, j.path("term_years").asInt());
        assertTrue(j.path("is_estimated").asBoolean());
        assertEquals(2, j.path("estimate").path("round_count").asInt());
        assertEquals(4.0, j.path("estimate").path("avg_years").asDouble(), 0.0001);
        assertEquals(3, j.path("record_term").asInt());
    }

    @Test
    public void T3_직접_고침은_서버가_수정자를_채우고_근거_글은_접근_이력에_없다() throws Exception {
        contract(1, "2015-01-01", "2018-12-31");
        contract(2, "2019-01-01", "2022-12-31");
        MvcResult r = save(SALES, body(5, "제2026-10호 공고문 확인", 0));
        assertEquals(201, status(r));
        JsonNode j = json(r);
        assertEquals("manual", j.path("source").asText());
        assertFalse(j.path("is_estimated").asBoolean());
        assertEquals("1대리", j.path("manual").path("editor_name").asText());
        assertFalse(j.path("manual").path("emp_verified").asBoolean());
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM INST_TERM_CYCLE WHERE INSTITUTION_ID = 'jongno'");
        assertEquals("3918264", row.get("EDITOR_EMP_NO"));
        assertNull(row.get("PREV_TERM_YEARS"));
        assertEquals(4, ((Number) row.get("EST_YEARS")).intValue());
        assertEquals(1, ((Number) row.get("UI_VALID")).intValue());
        assertEquals("term-cycle save rev=1", lastDetail());
    }

    @Test
    public void T4_같은_값이면_NO_CHANGE_뒤처진_REV는_STALE() throws Exception {
        assertEquals(201, status(save(SALES, body(5, "조례 확인", 0))));
        MvcResult same = save(SALES, body(5, "조례 확인", 1));
        assertEquals(200, status(same));
        assertEquals("NO_CHANGE", json(same).path("code").asText());
        assertEquals(1, rows());
        MvcResult stale = save(SALES, body(6, "조례 확인", 0));
        assertEquals(409, status(stale));
        assertEquals("STALE", json(stale).path("detail").path("code").asText());
        assertEquals(1, rows());
    }

    @Test
    public void T5_본문의_수정자_칸은_무시한다() throws Exception {
        Map<String, Object> b = body(5, "조례 확인", 0);
        b.put("editor_name", "가짜");
        b.put("editor_emp_no", "0000000");
        assertEquals(201, status(save(SALES, b)));
        assertEquals("1대리", jdbc.queryForObject("SELECT EDITOR_NAME FROM INST_TERM_CYCLE WHERE INSTITUTION_ID='jongno'", String.class));
    }

    @Test
    public void T6_예측값으로_되돌리면_새_REV이고_직접_값이_없으면_NO_MANUAL() throws Exception {
        contract(1, "2015-01-01", "2018-12-31");
        assertEquals(201, status(save(SALES, body(5, "조례 확인", 0))));
        Map<String, Object> rb = new LinkedHashMap<String, Object>();
        rb.put("base_rev_no", 1);
        MvcResult r = send(SALES, PATH + "/reset", RESET, rb);
        assertEquals(201, status(r));
        assertEquals("estimate", json(r).path("source").asText());
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM INST_TERM_CYCLE WHERE INSTITUTION_ID='jongno' AND REV_NO = 2");
        assertEquals("RESET", row.get("ACTION_CD"));
        assertEquals(5, ((Number) row.get("PREV_TERM_YEARS")).intValue());
        assertNull(row.get("TERM_YEARS"));
        rb.put("base_rev_no", 2);
        MvcResult again = send(SALES, PATH + "/reset", RESET, rb);
        assertEquals(409, status(again));
        assertEquals("NO_MANUAL", json(again).path("detail").path("code").asText());
    }

    @Test
    public void T7_입력_위반은_400_행을_만들지_않고_입력값을_되돌려주지_않는다() throws Exception {
        Object[][] cases = {
                {0, "조례 확인", "term_years"}, {11, "조례 확인", "term_years"}, {null, "조례 확인", "term_years"},
                {5, "", "reason"}, {5, "담당 010-1234-5678", "reason"}, {5, "홍길동 주무관 통화", "reason"},
                {5, new String(new char[101]).replace('\0', '가'), "reason"},
                {5, "a\nb", "reason"}};
        for (Object[] c : cases) {
            MvcResult r = save(SALES, body(c[0], (String) c[1], 0));
            assertEquals(400, status(r));
            assertEquals(c[2], json(r).path("detail").path("field").asText());
            assertFalse(r.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("1234-5678"));
        }
        assertEquals(0, rows());
    }

    @Test
    public void T8_권한_없는_사람은_403_DENIED_사번이_없으면_401() throws Exception {
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND REQ_PATH = ?", Integer.class, PATH);
        assertEquals(403, status(save(IT, body(5, "조례 확인", 0))));
        assertEquals(before + 1, jdbc.queryForObject("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND REQ_PATH = ?", Integer.class, PATH).intValue());
        assertEquals(403, status(save(DESIGNER, body(5, "조례 확인", 0))));
        assertEquals(401, status(save(null, body(5, "조례 확인", 0))));
        assertEquals(0, rows());
    }

    @Test
    public void T8b_되돌리기_경로도_권한_없으면_403_사번이_없으면_401() throws Exception {
        Map<String, Object> rb = new LinkedHashMap<String, Object>();
        rb.put("base_rev_no", 0);
        assertEquals(403, status(send(IT, PATH + "/reset", RESET, rb)));
        assertEquals(403, status(send(DESIGNER, PATH + "/reset", RESET, rb)));
        assertEquals(401, status(send(null, PATH + "/reset", RESET, rb)));
        assertEquals(0, rows());
    }

    @Test
    public void T8c_근거에_유선전화가_있으면_400_행_없음_입력값을_되돌려주지_않음() throws Exception {
        MvcResult r = save(SALES, body(5, "문의 02-1234-5678", 0));
        assertEquals(400, status(r));
        assertEquals("reason", json(r).path("detail").path("field").asText());
        assertFalse(r.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("1234-5678"));
        assertEquals(0, rows());
    }

    @Test
    public void T8d_term_years_가_정수가_아니면_400_정수_5는_정상() throws Exception {
        Object[] bad = {3.9, "5", true};
        for (Object v : bad) {
            MvcResult r = save(SALES, body(v, "조례 확인", 0));
            assertEquals(String.valueOf(v), 400, status(r));
            assertEquals("term_years", json(r).path("detail").path("field").asText());
        }
        assertEquals(0, rows());
        MvcResult ok = save(SALES, body(5, "조례 확인", 0));
        assertEquals(201, status(ok));
        assertEquals(5, json(ok).path("term_years").asInt());
        assertEquals(1, rows());
    }

    @Test
    public void T9_열람만_되는_사람은_can_edit_거짓() throws Exception {
        MvcResult r = getAs(IT, PATH);
        assertEquals(200, status(r));
        assertFalse(json(r).path("can_edit").asBoolean());
    }

    @Test
    public void T10_요약은_직접_값이나_예측이_있는_기관만_담는다() throws Exception {
        contract(1, "2015-01-01", "2018-12-31");
        contract(2, "2019-01-01", "2022-12-31");
        JsonNode before = json(getAs(SALES, "/term-cycles")).path("items");
        JsonNode mine = null;
        for (JsonNode it : before) if ("jongno".equals(it.path("institution_id").asText())) mine = it;
        assertNotNull(mine);
        assertEquals("estimate", mine.path("source").asText());
        assertEquals(2, mine.path("round_count").asInt());
        assertEquals(201, status(save(SALES, body(5, "조례 확인", 0))));
        mine = null;
        for (JsonNode it : json(getAs(SALES, "/term-cycles")).path("items")) if ("jongno".equals(it.path("institution_id").asText())) mine = it;
        assertNotNull(mine);
        assertEquals("manual", mine.path("source").asText());
    }

    @Test
    public void T11_없는_기관은_404() throws Exception {
        assertEquals(404, status(getAs(SALES, "/institutions/nope-xyz/term-cycle")));
    }

    @Test
    public void T12_버튼_머리글이_없어도_저장되고_UNKNOWN_UI_VALID_0() throws Exception {
        assertEquals(201, status(send(SALES, PATH, null, body(5, "조례 확인", 0))));
        assertEquals("UNKNOWN", jdbc.queryForObject("SELECT BUTTON_ID FROM INST_TERM_CYCLE WHERE INSTITUTION_ID='jongno'", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT UI_VALID FROM INST_TERM_CYCLE WHERE INSTITUTION_ID='jongno'", Integer.class).intValue());
    }
}
