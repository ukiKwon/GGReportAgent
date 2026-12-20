package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 12-20 PT 담당자 — GET·POST /bidcases/{id}/prep/pt-owners, POST …/pt-owners/remove (화면 prep_detail · 버튼 pt_owner_open·pt_owner_add·pt_owner_del).
 * 준비는 PrepPresentationSaveApiTest 와 같다(L01 가상 시드, 조직 켬, 건 진행 중, 3918264 담당).
 * 고정하는 것: ① 담당 영업만 바꾼다(팀장·부장·대표·디자이너 403) ② 후보 = 담당자 추가 후보 규칙의 합집합(전산팀·전산팀장 포함) − 임원·부장(영업·전산)·마스터 운영 계정(12-20 밤)
 * ③ 검증·409 순서 ④ 로그·감사(성공 열람 포함, F3) ⑤ 기관 상세·주요 일정 응답 키 ⑥ 접근 이력에 사번·이름 없음.
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PtOwnerApiTest {

    private static final String CEO = "1290574";
    private static final String EXEC_HEAD = "1473958";
    private static final String HEAD = "2674805";
    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String DESIGNER = "7130526";
    private static final String IT_MEMBER = "4482971";   // 전산팀 — 기본 격자에서 시스템 관리 메뉴가 켜져 있어도 후보다(12-20 밤 사용자 결정)
    private static final String IT_LEAD = "6295038";     // 전산팀장 — 시스템 관리 권한을 받아도 후보로 남는다
    private static final String IT_HEAD = "6731049";     // 전산 부장 C(역할 전산팀장·DEPT_HEAD) — 부장은 후보에서 제외
    private static final String ADMIN = "8203417";       // '마스터' 운영 계정(역할 전산팀) — 후보에서 제외(설정 ggreport.pt-owner.exclude-emp-nos 기본값)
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
        flushCache();
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(text(r));
    }

    private String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args).intValue();
    }

    private static String day(int plus) {
        return LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(plus).toString();
    }

    private static String arr(String... emps) {
        StringBuilder sb = new StringBuilder("{\"emp_nos\":[");
        for (int i = 0; i < emps.length; i++) { sb.append(i > 0 ? "," : "").append('"').append(emps[i]).append('"'); }
        return sb.append("]}").toString();
    }

    private MvcResult req(MockHttpServletRequestBuilder b, String emp, String body, String screen, String button) throws Exception {
        b = b.header("X-Emp-No", emp);
        if (body != null) { b = b.contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8").content(body.getBytes(StandardCharsets.UTF_8)); }
        if (screen != null) { b = b.header("X-Screen-Id", screen); }
        if (button != null) { b = b.header("X-Button-Id", button); }
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult add(String emp, String body) throws Exception {
        return req(post("/bidcases/" + bid + "/prep/pt-owners"), emp, body, "prep_detail", "pt_owner_add");
    }

    private MvcResult remove(String emp, String empNo) throws Exception {
        return req(post("/bidcases/" + bid + "/prep/pt-owners/remove"), emp, "{\"emp_no\":\"" + empNo + "\"}", "prep_detail", "pt_owner_del");
    }

    private MvcResult view(String emp) throws Exception {
        return req(get("/bidcases/" + bid + "/prep/pt-owners"), emp, null, "prep_detail", "pt_owner_open");
    }

    private String code(MvcResult r) throws Exception {
        return json(r).path("detail").path("code").asText();
    }

    private int active() {
        return count("SELECT COUNT(*) FROM BID_PT_OWNER WHERE BID_CASE_ID = ? AND ACTIVE_YN = 1", bid);
    }

    private int logs() {
        return count("SELECT COUNT(*) FROM BID_PT_OWNER_LOG WHERE BID_CASE_ID = ?", bid);
    }

    private int acts(String action, String outcome) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = ? AND OUTCOME = ? AND BID_CASE_ID = ?", action, outcome, bid);
    }

    private boolean has(JsonNode list, String emp) {
        for (JsonNode n : list) { if (emp.equals(n.path("emp_no").asText())) { return true; } }
        return false;
    }

    private void planPt() throws Exception {
        MvcResult pd = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + day(10) + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(text(pd), 200, pd.getResponse().getStatus());
    }

    private void insertCheck(String col, String mark) {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, mark, Times.todayKst(), SALES, Times.nowIso());
    }

    // ── 추가·빼기 ────────────────────────────────────────────────────

    @Test
    public void 담당_영업이_추가하면_명단_로그_감사가_남고_같은_본문을_다시_보내면_변화_없다() throws Exception {
        MvcResult r = add(SALES, arr(DESIGNER, LEAD));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode b = json(r);
        assertEquals(2, b.path("added").asInt());
        assertEquals(2, b.path("owners").size());
        assertTrue(has(b.path("owners"), DESIGNER) && has(b.path("owners"), LEAD));
        assertTrue("org_label 키가 있다", b.path("owners").get(0).has("org_label"));
        assertEquals(2, active());
        assertEquals(2, logs());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PT_OWNER_LOG WHERE BID_CASE_ID = ? AND ACTION_CD = 'PT_OWNER_ADD' AND ACTOR_EMP_NO = ? "
                + "AND SCREEN_ID = 'prep_detail' AND BUTTON_ID = 'pt_owner_add' AND UI_VALID = 1", bid, SALES));
        assertEquals(1, acts("PT_OWNER_ADD", "OK"));
        MvcResult again = add(SALES, arr(DESIGNER, LEAD));
        assertEquals(text(again), 200, again.getResponse().getStatus());
        assertEquals(0, json(again).path("added").asInt());
        assertEquals(2, logs());
        assertEquals(1, acts("PT_OWNER_SAME", "OK"));
    }

    @Test
    public void 담당이_아닌_사람은_모두_403이고_감사에_DENIED가_남으며_쓰기는_없다() throws Exception {
        for (String emp : new String[]{LEAD, HEAD, EXEC_HEAD, CEO, DESIGNER}) {
            MvcResult r = add(emp, arr(DESIGNER));
            assertEquals(emp + " " + text(r), 403, r.getResponse().getStatus());
            assertEquals("PT 담당자는 이 건의 담당 영업만 바꿀 수 있습니다.", json(r).path("detail").asText());
            assertEquals(403, view(emp).getResponse().getStatus());
        }
        assertEquals(0, active());
        assertEquals(0, logs());
        assertTrue(acts("PT_OWNER_ADD", "DENIED") > 0);
        // 없는 건·형식 밖 건 번호도 같은 403(존재 은닉)
        MvcResult none = req(post("/bidcases/no-such-bid/prep/pt-owners"), SALES, arr(DESIGNER), "prep_detail", "pt_owner_add");
        assertEquals(403, none.getResponse().getStatus());
    }

    @Test
    public void 화면_식별_머리가_없으면_400() throws Exception {
        MvcResult r = req(post("/bidcases/" + bid + "/prep/pt-owners"), SALES, arr(DESIGNER), null, null);
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("UI_ID_REQUIRED", code(r));
        assertEquals(0, active());
    }

    @Test
    public void 값_검증은_400_BAD_VALUE() throws Exception {
        assertEquals("BAD_VALUE", code(add(SALES, "{\"emp_nos\":[]}")));
        assertEquals("BAD_VALUE", code(add(SALES, arr("1000001", "1000002", "1000003", "1000004", "1000005", "1000006", "1000007",
                "1000008", "1000009", "1000010", "1000011"))));
        assertEquals("BAD_VALUE", code(add(SALES, arr("ab!"))));
        assertEquals("BAD_VALUE", code(add(SALES, "{}")));
        assertEquals(400, add(SALES, "{}").getResponse().getStatus());
        assertEquals(0, active());
    }

    @Test
    public void 고를_수_없는_사람은_400_BAD_TARGET이고_아무것도_쓰지_않는다() throws Exception {
        jdbc.update("UPDATE USERS SET STATUS = 'LOCKED' WHERE EMP_NO = '9164830'");
        assertEquals("L01 시드에 전산 부장 C", 1, count("SELECT COUNT(*) FROM USERS WHERE EMP_NO = ? AND APPROVAL_GRADE = 'DEPT_HEAD'", IT_HEAD));
        flushCache();
        // 임원·없는 사번·잠긴 계정·영업부장·전산 부장 C(부장은 모두 제외)·마스터 8203417(역할이 전산팀이어도 운영 계정이라 제외)
        for (String bad : new String[]{CEO, EXEC_HEAD, "0000000", "9164830", HEAD, IT_HEAD, ADMIN}) {
            MvcResult r = add(SALES, arr(DESIGNER, bad));
            assertEquals(bad + " " + text(r), 400, r.getResponse().getStatus());
            assertEquals(bad, "BAD_TARGET", code(r));
            assertEquals(bad, 0, active());
        }
    }

    @Test
    public void 한_건에_최대_10명_넘으면_409_TOO_MANY() throws Exception {
        for (int i = 1; i <= 9; i++) {
            jdbc.update("INSERT INTO BID_PT_OWNER (BID_CASE_ID, EMP_NO, ACTIVE_YN, ADDED_BY, ADDED_AT) VALUES (?, ?, 1, ?, ?)",
                    bid, "900000" + i, SALES, "2026-12-04T00:00:00+09:00");
        }
        MvcResult r = add(SALES, arr(DESIGNER, LEAD));
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("TOO_MANY", code(r));
        assertEquals(9, active());
    }

    @Test
    public void 빼면_비활성이_되고_다시_빼면_404_다시_추가하면_같은_행이_되살아난다() throws Exception {
        assertEquals(200, add(SALES, arr(DESIGNER)).getResponse().getStatus());
        MvcResult r = remove(SALES, DESIGNER);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(0, json(r).path("owners").size());
        assertEquals(0, active());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PT_OWNER_LOG WHERE BID_CASE_ID = ? AND ACTION_CD = 'PT_OWNER_DEL' AND TARGET_EMP_NO = ?", bid, DESIGNER));
        assertEquals(1, acts("PT_OWNER_DEL", "OK"));
        assertEquals(404, remove(SALES, DESIGNER).getResponse().getStatus());
        assertEquals(200, add(SALES, arr(DESIGNER)).getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PT_OWNER WHERE BID_CASE_ID = ? AND EMP_NO = ?", bid, DESIGNER));
        assertEquals(1, active());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PT_OWNER WHERE BID_CASE_ID = ? AND EMP_NO = ? AND REMOVED_BY IS NOT NULL", bid, DESIGNER));
    }

    @Test
    public void 진행_중이_아니거나_끝난_건이거나_PT가_대상_아님이면_409() throws Exception {
        insertCheck("PT", "NA");
        MvcResult na = add(SALES, arr(DESIGNER));
        assertEquals(text(na), 409, na.getResponse().getStatus());
        assertEquals("STAGE_NON_TARGET", code(na));
        jdbc.update("DELETE FROM BID_PREP_CHECK WHERE BID_CASE_ID = ?", bid);
        insertCheck("RESULT", "LOST");
        MvcResult closed = add(SALES, arr(DESIGNER));
        assertEquals(text(closed), 409, closed.getResponse().getStatus());
        assertEquals("CASE_CLOSED", code(closed));
        jdbc.update("DELETE FROM BID_PREP_CHECK WHERE BID_CASE_ID = ?", bid);
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'CONFIRMED' WHERE BID_CASE_ID = ?", bid);
        MvcResult st = add(SALES, arr(DESIGNER));
        assertEquals(text(st), 409, st.getResponse().getStatus());
        assertEquals("STATE_CHANGED", code(st));
        assertEquals(0, active());
    }

    // ── 창(후보) ─────────────────────────────────────────────────────

    @Test
    public void 후보는_담당자_추가_후보_규칙의_합집합에서_임원_관리자_이미_담당을_뺀_사람이다() throws Exception {
        assertEquals(200, add(SALES, arr(LEAD)).getResponse().getStatus());
        MvcResult r = view(SALES);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode b = json(r);
        assertTrue(b.path("can_edit").asBoolean());
        assertEquals(10, b.path("max").asInt());
        assertTrue("명단에 이미 담당", has(b.path("owners"), LEAD));
        JsonNode cand = b.path("candidates");
        assertFalse("이미 담당은 후보에 없다", has(cand, LEAD));
        assertTrue("디자이너는 후보", has(cand, DESIGNER));
        assertTrue("영업팀은 후보", has(cand, "9164830"));
        assertFalse("대표", has(cand, CEO));
        assertFalse("본부장", has(cand, EXEC_HEAD));
        assertFalse("영업부장은 기존 후보 규칙 밖", has(cand, HEAD));
        assertTrue("전산팀은 관리자 메뉴가 있어도 후보다(12-20 밤 사용자 결정)", has(cand, IT_MEMBER));
        assertTrue("전산팀장도 후보", has(cand, IT_LEAD));
        assertFalse("마스터 운영 계정은 후보가 아니다", has(cand, ADMIN));
        assertFalse("전산 부장 C 는 후보가 아니다", has(cand, IT_HEAD));
        for (JsonNode n : cand) { assertTrue(n.has("org_label")); }
        // 시스템 관리 권한을 받아도 전산팀장은 후보로 남고 추가된다
        MvcResult g = mockMvc.perform(put("/sysadmin/perms/" + IT_LEAD).contentType(MediaType.APPLICATION_JSON)
                .content("{\"changes\":[{\"menu\":\"admin\",\"view\":true}]}").header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(text(g), 200, g.getResponse().getStatus());
        assertTrue("관리자 권한을 받아도 전산팀장은 후보", has(json(view(SALES)).path("candidates"), IT_LEAD));
        MvcResult okIt = add(SALES, arr(IT_LEAD, IT_MEMBER));
        assertEquals(text(okIt), 200, okIt.getResponse().getStatus());
        // 후보 역할이 아닌 ADMIN 역할 계정도 후보에 없다(security F1)
        jdbc.update("UPDATE USERS SET ROLE = 'ADMIN' WHERE EMP_NO = ?", ADMIN);
        flushCache();
        assertFalse("ADMIN 역할 계정은 후보에 없다", has(json(view(SALES)).path("candidates"), ADMIN));
        assertEquals("BAD_TARGET", code(add(SALES, arr(ADMIN))));
        // 성공 열람도 감사에 남는다(F3), 거절은 DENIED
        assertTrue(acts("PT_OWNER_VIEW", "OK") >= 2);
        assertEquals(403, view(LEAD).getResponse().getStatus());
        assertEquals(1, acts("PT_OWNER_VIEW", "DENIED"));
    }

    // ── 기관 상세·주요 일정 ──────────────────────────────────────────

    private JsonNode detailAs(String emp) throws Exception {
        MvcResult d = mockMvc.perform(get("/bidcases/" + bid + "/prep").header("X-Emp-No", emp)).andReturn();
        assertEquals(text(d), 200, d.getResponse().getStatus());
        return json(d);
    }

    @Test
    public void 기관_상세는_이름과_편집_가능_여부를_주고_대상_아님이면_편집을_끈다() throws Exception {
        assertEquals(200, add(SALES, arr(DESIGNER)).getResponse().getStatus());
        JsonNode s = detailAs(SALES);
        assertEquals("ok", s.path("pt_owners_state").asText());
        assertEquals(1, s.path("pt_owners").size());
        assertEquals(DESIGNER, s.path("pt_owners").get(0).path("emp_no").asText());
        assertTrue(s.path("pt_owners").get(0).has("org_label"));
        assertTrue(s.path("can_edit_pt_owners").asBoolean());
        JsonNode h = detailAs(HEAD);   // 부장은 이름은 보되 바꾸는 단추는 없다
        assertEquals(1, h.path("pt_owners").size());
        assertFalse(h.path("can_edit_pt_owners").asBoolean());
        insertCheck("PT", "NA");
        assertFalse("PT 가 대상 아님이면 단추를 끈다", detailAs(SALES).path("can_edit_pt_owners").asBoolean());
        jdbc.update("DELETE FROM BID_PREP_CHECK WHERE BID_CASE_ID = ?", bid);
        insertCheck("RESULT", "LOST");
        assertFalse("끝난 건이면 단추를 끈다", detailAs(SALES).path("can_edit_pt_owners").asBoolean());
    }

    @Test
    public void 주요_일정_PT_줄에만_이름이_실리고_칸_제한_줄은_비어_있다() throws Exception {
        planPt();
        assertEquals(200, add(SALES, arr(DESIGNER, LEAD)).getResponse().getStatus());
        MvcResult r = req(get("/event-schedules"), SALES, null, "event_sched", "tab_open");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode body = json(r);
        assertEquals("ok", body.path("pt_owner_state").asText());
        JsonNode pt = null;
        List<JsonNode> others = new ArrayList<JsonNode>();
        for (JsonNode n : body.path("rows")) {
            if (!bid.equals(n.path("bid_case_id").asText())) { continue; }
            if ("PT".equals(n.path("event_cd").asText())) { pt = n; } else { others.add(n); }
        }
        assertNotNull(pt);
        assertEquals(2, pt.path("pt_owner_names").size());
        for (JsonNode o : others) { assertEquals(0, o.path("pt_owner_names").size()); }
        // 대표 행사표(보기만)에도 이름
        MvcResult c = req(get("/event-schedules"), CEO, null, "event_sched", "tab_open");
        JsonNode cpt = null;
        for (JsonNode n : json(c).path("rows")) { if (bid.equals(n.path("bid_case_id").asText()) && "PT".equals(n.path("event_cd").asText())) { cpt = n; } }
        assertNotNull(cpt);
        assertEquals(2, cpt.path("pt_owner_names").size());
        // 본부장 범위 밖 건 = 칸 제한 줄 — 이름 없음
        jdbc.update("UPDATE BID_CASE_DEPT SET DEPT_CD = 'D_INST_BIZ' WHERE BID_CASE_ID = ?", bid);
        flushCache();
        JsonNode lim = null;
        for (JsonNode n : json(req(get("/event-schedules"), EXEC_HEAD, null, "event_sched", "tab_open")).path("rows")) {
            if (bid.equals(n.path("bid_case_id").asText()) && "PT".equals(n.path("event_cd").asText())) { lim = n; }
        }
        assertNotNull(lim);
        assertFalse(lim.path("in_scope").asBoolean());
        assertEquals(0, lim.path("pt_owner_names").size());
    }

    @Test
    public void 접근_이력에는_사번과_이름이_없다() throws Exception {
        assertEquals(200, add(SALES, arr(DESIGNER, LEAD)).getResponse().getStatus());
        assertEquals(200, view(SALES).getResponse().getStatus());
        assertEquals(200, remove(SALES, LEAD).getResponse().getStatus());
        List<String> details = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE DETAIL LIKE ?", String.class, "pt-owner % case=" + bid + "%");
        assertTrue(details.size() >= 3);
        for (String d : details) {
            assertFalse(d, d.contains(DESIGNER) || d.contains(LEAD) || d.contains("대리") || d.contains("팀장"));
            assertTrue(d, d.contains("case=" + bid));
        }
    }
}
