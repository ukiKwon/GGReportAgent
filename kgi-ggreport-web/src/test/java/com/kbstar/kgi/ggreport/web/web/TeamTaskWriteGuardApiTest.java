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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
 * 세 팀 작업 쓰기 문지기(TeamTaskGate, security 12-08) — 익명·미등록·타 팀·타 담당 거부, 선점, 동명이인, 팀장 담당, 반려 뒤 재제출, 조직 범위.
 * 시드(009, 가상): 김영업 3918264·윤서준 3361829(영업팀) · 이영업 5047192(영업팀장) · 박영업 2674805(영업부장) · 박디자이너 7130526 ·
 * 권전산 4482971(전산팀) · 정예산 1857403·송예린 9381624(예산팀). 조직 켜짐은 L01(하법원 9164830 = 기관사업부 영업팀).
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class TeamTaskWriteGuardApiTest {

    private static final String SALES = "3918264";
    private static final String SALES2 = "3361829";
    private static final String SALES_LEAD = "5047192";
    private static final String SALES_HEAD = "2674805";
    private static final String DESIGNER = "7130526";
    private static final String IT = "4482971";
    private static final String BUD = "1857403";
    private static final String BUD2 = "9381624";
    private static final String UNKNOWN = "9999981";
    private static final String BIZ_MEMBER = "9164830";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;

    private String bid;
    private String sales;
    private String it;
    private String bud;

    @Before
    public void 건과_세_팀_작업() {
        String k = UUID.randomUUID().toString().substring(0, 8);
        bid = "bc-tw-" + k;
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", bid, "nowon");
        sales = "task-tw-s-" + k;
        it = "task-tw-i-" + k;
        bud = "task-tw-b-" + k;
        task(sales, "영업", "대기", null);
        task(it, "전산", "작성중", "권전산");
        task(bud, "예산", "작성중", BUD);
    }

    // ── 도우미 ──────────────────────────────────────────────────────

    private void task(String id, String team, String status, String assignee) {
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE) VALUES (?,?,?,?,?)", id, bid, team, status, assignee);
    }

    private void user(String emp, String name, String role) {
        jdbc.update("INSERT INTO USERS (EMP_NO, NAME, ROLE, POSITION_TITLE, APPROVAL_GRADE, STATUS, FAILED_LOGINS, CREATED_AT, UPDATED_AT) "
                + "VALUES (?, ?, ?, '사원', 'NONE', 'ACTIVE', 0, '2026-12-08T00:00:00.000000+00:00', '2026-12-08T00:00:00.000000+00:00')", emp, name, role);
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String emp) {
        b.header("X-User-Id", "web-user");
        if (emp != null) {
            b.header("X-Emp-No", emp);
        }
        return b;
    }

    private int send(MockHttpServletRequestBuilder b) throws Exception {
        return mockMvc.perform(b).andReturn().getResponse().getStatus();
    }

    private int draft(String taskId, String emp, String by) throws Exception {
        return send(as(MockMvcRequestBuilders.patch("/tasks/" + taskId + "/draft"), emp)
                .contentType(MediaType.APPLICATION_JSON).content("{\"by\":\"" + by + "\",\"content\":\"메모\"}"));
    }

    private int submit(String taskId, String emp, String by) throws Exception {
        return send(as(MockMvcRequestBuilders.post("/tasks/" + taskId + "/submit"), emp)
                .contentType(MediaType.APPLICATION_JSON).content("{\"by\":\"" + by + "\"}"));
    }

    private int upload(String taskId, String emp) throws Exception {
        MockMultipartFile f = new MockMultipartFile("file", "a.pptx", MediaType.APPLICATION_OCTET_STREAM_VALUE, new byte[]{1});
        return send(as(MockMvcRequestBuilders.multipart("/tasks/" + taskId + "/files").file(f).param("by", "김영업"), emp));
    }

    private int remove(String taskId, String emp) throws Exception {
        return send(as(MockMvcRequestBuilders.delete("/tasks/" + taskId + "/files/a.pptx"), emp));
    }

    private int approve(String taskId, String emp, boolean ok) throws Exception {
        return send(as(MockMvcRequestBuilders.post("/tasks/" + taskId + "/approve"), emp)
                .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":" + ok + ",\"comment\":\"보완 부탁드립니다\"}"));
    }

    private String assignee(String id) {
        return jdbc.queryForObject("SELECT ASSIGNEE FROM TASKS WHERE TASK_ID=?", String.class, id);
    }

    private String status(String id) {
        return jdbc.queryForObject("SELECT STATUS FROM TASKS WHERE TASK_ID=?", String.class, id);
    }

    private int count(String sql, Object... a) {
        return jdbc.queryForObject(sql, Integer.class, a);
    }

    private int denied(String emp, String path) {
        return count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=? AND STATUS_CODE=403", emp, path);
    }

    // ── 거부 ────────────────────────────────────────────────────────

    @Test
    public void 사번이_없으면_쓰기_네_가지가_401이고_담당_상태가_그대로다() throws Exception {
        assertEquals(401, draft(sales, null, "김영업"));
        assertEquals(401, upload(sales, null));
        assertEquals(401, remove(sales, null));
        assertEquals(401, submit(bud, null, BUD));
        assertNull("by 만으로 선점되면 안 된다", assignee(sales));
        assertEquals("작성중", status(bud));
    }

    @Test
    public void 미등록_사번은_403이고_DENIED로_남는다() throws Exception {
        assertEquals(403, draft(sales, UNKNOWN, "김영업"));
        assertNull(assignee(sales));
        assertTrue(denied(UNKNOWN, "/tasks/" + sales + "/draft") >= 1);
    }

    @Test
    public void 다른_팀_디자이너_영업부장은_미배정_작업도_선점하지_못한다() throws Exception {
        assertEquals(403, draft(sales, IT, "김영업"));
        assertEquals(403, upload(sales, BUD));
        assertEquals(403, draft(sales, DESIGNER, "김영업"));
        assertEquals("영업부장은 팀 작업 작성자가 아니다", 403, draft(sales, SALES_HEAD, "박영업"));
        assertEquals(403, draft(it, SALES, "권전산"));
        assertNull(assignee(sales));
        assertTrue(denied(IT, "/tasks/" + sales + "/draft") >= 1);
    }

    // ── 선점·담당 본인 ──────────────────────────────────────────────

    @Test
    public void 미배정은_같은_팀_누구나_선점하고_값은_by가_아니라_서버가_정한_이름이다_이후_타_담당은_403() throws Exception {
        assertEquals(200, draft(sales, SALES, "아무개"));
        assertEquals("김영업", assignee(sales));
        assertEquals("작성중", status(sales));
        assertEquals("by 를 담당 이름으로 꾸며도 다른 팀원은 403", 403, draft(sales, SALES2, "김영업"));
        assertEquals("팀장도 팀원 담당 작업은 대신 쓰지 못한다", 403, submit(sales, SALES_LEAD, "김영업"));
        assertEquals(403, remove(sales, SALES2));
        assertEquals("작성중", status(sales));
    }

    @Test
    public void 동명이인이_있으면_선점_값은_사번이다() throws Exception {
        user("9999983", "김영업", "영업팀");
        assertEquals(200, draft(sales, SALES, ""));
        assertEquals(SALES, assignee(sales));
    }

    @Test
    public void 다른_팀에_동명이인이_있으면_선점_값은_사번이고_본인은_계속_쓸_수_있다() throws Exception {
        user("9999984", "김영업", "전산팀");
        assertEquals(200, draft(sales, SALES, ""));
        assertEquals(SALES, assignee(sales));
        assertEquals(200, draft(sales, SALES, ""));
        assertEquals(404, remove(sales, SALES));   // 신원 통과 뒤 '파일 없음'
        assertEquals(403, draft(sales, "9999984", "김영업"));
        assertEquals(200, submit(sales, SALES, ""));
        assertEquals("1차완료", status(sales));
    }

    @Test
    public void 사번_담당은_본인만_제출한다() throws Exception {
        assertEquals(403, submit(bud, BUD2, BUD));
        assertEquals("작성중", status(bud));
        assertEquals(200, submit(bud, BUD, "아무개"));
        assertEquals("1차완료", status(bud));
    }

    @Test
    public void 이름_담당은_전체에서_이름이_하나일_때_본인이다() throws Exception {
        assertEquals(200, draft(it, IT, ""));
        assertEquals(404, remove(it, IT));   // 신원 통과 뒤 '파일 없음' — 디스크에 쓰지 않고 통과를 확인
    }

    @Test
    public void 이름_담당은_같은_팀에_동명이인이_있으면_누구도_본인이_아니다() throws Exception {
        user("9999982", "권전산", "전산팀");
        assertEquals(403, draft(it, IT, "권전산"));
        assertEquals(403, draft(it, "9999982", "권전산"));
    }

    @Test
    public void 이름_담당은_다른_팀에_동명이인이_있어도_본인이_아니다() throws Exception {
        user("9999985", "권전산", "예산팀");
        assertEquals(403, draft(it, IT, "권전산"));
    }

    // ── 정상 흐름 ───────────────────────────────────────────────────

    @Test
    public void 팀장이_담당인_건은_팀장이_쓰고_제출하면_영업부장에게_결재요청이_간다() throws Exception {
        jdbc.update("UPDATE TASKS SET ASSIGNEE='이영업', STATUS='작성중' WHERE TASK_ID=?", sales);
        int before = count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=?", sales, "영업부장");
        assertEquals(200, draft(sales, SALES_LEAD, ""));
        assertEquals(200, submit(sales, SALES_LEAD, ""));
        assertEquals("1차완료", status(sales));
        assertEquals(before + 1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE TASK_ID=? AND RECIPIENT=?", sales, "영업부장"));
    }

    @Test
    public void 반려_뒤_담당이_다시_고쳐_재제출한다() throws Exception {
        jdbc.update("UPDATE TASKS SET ASSIGNEE='김영업', STATUS='작성중' WHERE TASK_ID=?", sales);
        assertEquals(200, submit(sales, SALES, ""));
        assertEquals(200, approve(sales, SALES_LEAD, false));
        assertEquals("작성중", status(sales));
        assertEquals(200, draft(sales, SALES, ""));
        assertEquals(200, submit(sales, SALES, ""));
        assertEquals("1차완료", status(sales));
    }

    @Test
    public void 제출한_영업_전산_작업은_임시저장_업로드_삭제가_409이고_반려되면_다시_열린다() throws Exception {
        jdbc.update("UPDATE TASKS SET ASSIGNEE='김영업', STATUS='작성중' WHERE TASK_ID=?", sales);
        assertEquals(200, submit(sales, SALES, ""));
        assertEquals(409, draft(sales, SALES, ""));
        assertEquals(409, upload(sales, SALES));
        assertEquals("파일 없음(404)보다 잠금이 먼저", 409, remove(sales, SALES));
        assertEquals(200, submit(it, IT, ""));
        assertEquals(409, draft(it, IT, ""));
        assertEquals(409, upload(it, IT));
        assertEquals(409, remove(it, IT));
        assertEquals("1차완료", status(it));
        assertEquals(200, approve(sales, SALES_LEAD, false));
        assertEquals("반려되면 다시 쓸 수 있다", 200, draft(sales, SALES, ""));
    }

    // ── 조직 범위 ───────────────────────────────────────────────────

    @Test
    public void 조직표가_켜지면_영업_작업은_건_부서_사람만_선점하고_전산_예산은_부서를_보지_않는다() throws Exception {
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 1 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        jdbc.update("INSERT INTO BID_CASE_DEPT (BID_CASE_ID, DEPT_CD, BASIS_CD, STAMPED_BY, STAMPED_AT) VALUES (?, 'D_INST_BIZ', 'BF_MANUAL', NULL, '2026-12-08T00:00:00+09:00')", bid);
        assertEquals("다른 부서 영업팀원은 403", 403, draft(sales, SALES, ""));
        assertNull(assignee(sales));
        assertEquals(200, draft(sales, BIZ_MEMBER, ""));
        assertEquals("하법원", assignee(sales));
        assertEquals(200, draft(it, IT, ""));
    }
}
