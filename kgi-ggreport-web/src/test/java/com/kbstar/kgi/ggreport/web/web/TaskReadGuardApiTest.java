package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.support.TaskFiles;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 팀 작업 읽기 끝점의 신원·범위(security F2 12-11). 시드(009·L01, 가상): 김영업 3918264 · 이영업 5047192 · 박영업 2674805(영업부장) ·
 * 권전산 4482971 · 6295038(전산팀장). ⚠️ X-Emp-No 는 자기신고 — 고정하는 것은 업무 규칙이다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class TaskReadGuardApiTest {

    private static final String SALES = "3918264", LEAD = "5047192", HEAD = "2674805", IT_LEAD = "6295038";
    private static final String BIZ_LEAD = "4159283", BIZ_HEAD = "3806152", EXEC_HEAD = "1473958", CEO = "1290574";
    private static final String IT_COURT = "6513840", IT_COURT_LEAD = "8892046", UNKNOWN = "9999990";
    private static final String DESIGNER = "7130526";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private AppProperties properties;

    private String bid;
    private String sales;
    private String it;

    @Before
    public void 건_하나() {
        String k = UUID.randomUUID().toString().substring(0, 8);
        bid = "bc-rg-" + k;
        sales = "task-rg-s-" + k;
        it = "task-rg-i-" + k;
        jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID, INSTITUTION_ID) VALUES (?, ?)", bid, "nowon");
        task(sales, "영업", "김영업");
        task(it, "전산", "권전산");
        jdbc.update("INSERT INTO BID_IT_ASSIGNMENT (BID_CASE_ID, EMP_NO, KIND_CD, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?,?,?,1,?,?)",
                bid, "4482971", "IT", LEAD, "2026-12-11T00:00:00+09:00");
    }

    // ── 도우미 ──────────────────────────────────────────────────────

    private void task(String id, String team, String assignee) {
        jdbc.update("INSERT INTO TASKS (TASK_ID, BID_CASE_ID, TEAM, STATUS, ASSIGNEE) VALUES (?,?,?,?,?)", id, bid, team, "작성중", assignee);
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

    private int get(String path, String emp) throws Exception {
        MockHttpServletRequestBuilder b = MockMvcRequestBuilders.get(path);
        if (emp != null) {
            b.header("X-Emp-No", emp);
        }
        return mockMvc.perform(b).andReturn().getResponse().getStatus();
    }

    private int detail(String taskId, String emp) throws Exception {
        return get("/tasks/" + taskId, emp);
    }

    private int handoff(String taskId, String emp) throws Exception {
        return get("/tasks/" + taskId + "/handoff", emp);
    }

    private int files(String taskId, String emp) throws Exception {
        return get("/tasks/" + taskId + "/files", emp);
    }

    private int deniedRows(String emp) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=? AND STATUS_CODE=403",
                Integer.class, emp, "/tasks/" + sales);
    }

    private int recheck(String path, String emp) throws Exception {
        // 본문 길이를 0 으로 싣는다(브라우저의 본문 없는 POST 와 같다) — 길이가 없으면 BoardWriteLimitFilter 가 411 로 먼저 끊는다.
        MockHttpServletRequestBuilder b = MockMvcRequestBuilders.post(path).content(new byte[0]);
        if (emp != null) {
            b.header("X-Emp-No", emp);
        }
        return mockMvc.perform(b).andReturn().getResponse().getStatus();
    }

    private int deniedRowsAt(String emp, String path) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=? AND STATUS_CODE=403",
                Integer.class, emp, path);
    }

    /** 범위 안 200 을 보려면 실제 파일이 있어야 한다. png 는 본문을 뽑지 않는 형식이라 내용은 아무 바이트나 된다. */
    private File 작업_파일(String taskId, String name) throws Exception {
        String inst = jdbc.queryForObject("SELECT NAME_KO FROM INSTITUTIONS WHERE INSTITUTION_ID = ?", String.class, "nowon");
        File dir = TaskFiles.taskDir(properties.getOutputRoot(), inst, taskId);
        Files.createDirectories(dir.toPath());
        File f = new File(dir, name);
        Files.write(f.toPath(), new byte[]{1, 2, 3});
        return f;
    }

    // ── 시험 ────────────────────────────────────────────────────────

    @Test
    public void 실제_파일_내려받기는_담당_200_attachment_사번_없으면_401_범위_밖_403() throws Exception {
        File f = 작업_파일(sales, "a.png");
        try {
            String path = "/tasks/" + sales + "/files/a.png";
            MockHttpServletResponse ok = mockMvc.perform(MockMvcRequestBuilders.get(path).header("X-Emp-No", SALES))
                    .andReturn().getResponse();
            assertEquals(200, ok.getStatus());
            assertTrue(ok.getHeader("Content-Disposition").startsWith("attachment"));
            assertEquals(401, get(path, null));
            assertEquals(403, get(path, IT_COURT));
        } finally {
            Files.deleteIfExists(f.toPath());
            Files.deleteIfExists(f.getParentFile().toPath());
        }
    }

    @Test
    public void 꺼짐_디자이너_본인은_handoff와_같은_건_영업_파일을_본다() throws Exception {
        String design = "task-rg-d-" + bid.substring("bc-rg-".length());
        task(design, "디자이너", "박디자이너");
        File f = 작업_파일(sales, "a.png");
        try {
            assertEquals(200, handoff(design, DESIGNER));
            assertEquals(200, get("/tasks/" + sales + "/files/a.png", DESIGNER));
        } finally {
            Files.deleteIfExists(f.toPath());
            Files.deleteIfExists(f.getParentFile().toPath());
        }
    }

    @Test
    public void 점검_세_끝점은_사번_없으면_401_없는_작업은_404() throws Exception {
        String summary = "/tasks/" + sales + "/doc-check";
        String file = "/tasks/" + sales + "/files/a.png/doc-check";
        assertEquals(401, get(summary, null));
        assertEquals(401, get(file, null));
        assertEquals(401, get(file + "?with_context=true", null));
        assertEquals(401, recheck(file, null));
        assertEquals(404, get("/tasks/task-rg-none/doc-check", null));
        assertEquals(404, get("/tasks/task-rg-none/files/a.png/doc-check", null));
        assertEquals(404, recheck("/tasks/task-rg-none/files/a.png/doc-check", null));
    }

    @Test
    public void 점검_세_끝점은_범위_밖이면_403_DENIED() throws Exception {
        String summary = "/tasks/" + sales + "/doc-check";
        String file = "/tasks/" + sales + "/files/a.png/doc-check";
        assertEquals(403, get(summary, IT_COURT));
        assertEquals(403, get(file, IT_COURT));   // 파일이 없어도 404 보다 범위 검사가 먼저
        assertEquals(403, get(file + "?with_context=true", IT_COURT));
        assertEquals(403, recheck(file, IT_COURT));
        assertTrue(deniedRowsAt(IT_COURT, summary) >= 1);
        assertTrue(deniedRowsAt(IT_COURT, file) >= 1);
    }

    @Test
    public void 점검_세_끝점은_범위_안이면_200() throws Exception {
        File f = 작업_파일(sales, "a.png");
        try {
            String file = "/tasks/" + sales + "/files/a.png/doc-check";
            assertEquals(200, get("/tasks/" + sales + "/doc-check", SALES));
            assertEquals(200, get(file, SALES));
            assertEquals(200, get(file + "?with_context=true", SALES));
            assertEquals(200, recheck(file, SALES));
        } finally {
            Files.deleteIfExists(f.toPath());
            Files.deleteIfExists(f.getParentFile().toPath());
        }
    }

    @Test
    public void 다시_점검은_읽기_전용_열람자_403_DENIED_담당자_200_12_12() throws Exception {
        File f = 작업_파일(sales, "a.png");
        try {
            String file = "/tasks/" + sales + "/files/a.png/doc-check";
            assertEquals("꺼짐 영업부장은 읽기는 되지만 쓰기 팀원이 아니다", 200, get(file, HEAD));
            assertEquals(403, recheck(file, HEAD));
            assertTrue(deniedRowsAt(HEAD, file) >= 1);
            assertEquals("담당자는 그대로", 200, recheck(file, SALES));
            orgOn();
            assertEquals("켜짐 대표는 읽기만", 200, get(file, CEO));
            assertEquals(403, recheck(file, CEO));
            assertTrue(deniedRowsAt(CEO, file) >= 1);
        } finally {
            Files.deleteIfExists(f.toPath());
            Files.deleteIfExists(f.getParentFile().toPath());
        }
    }

    @Test
    public void 사번_없으면_네_끝점_모두_401_없는_작업은_404() throws Exception {
        assertEquals(401, detail(sales, null));
        assertEquals(401, files(sales, null));
        assertEquals(401, handoff(sales, null));
        assertEquals(401, get("/tasks/" + sales + "/files/a.pptx", null));
        assertEquals(404, detail("task-rg-none", null));
    }

    @Test
    public void 미등록_사번은_403_DENIED() throws Exception {
        assertEquals(403, detail(sales, UNKNOWN));
        assertTrue(deniedRows(UNKNOWN) >= 1);
    }

    @Test
    public void 담당은_같은_건_다른_파트까지_본다() throws Exception {
        assertEquals(200, detail(sales, SALES));
        assertEquals(200, handoff(sales, SALES));
        assertEquals(200, detail(it, SALES));
        assertEquals(200, files(it, SALES));
    }

    @Test
    public void 배정_없는_전산팀원은_403_DENIED() throws Exception {
        assertEquals(403, detail(sales, IT_COURT));
        assertEquals(403, handoff(sales, IT_COURT));
        assertTrue(deniedRows(IT_COURT) >= 1);
    }

    @Test
    public void 꺼짐_영업부장과_결재자인_전산팀장은_본다() throws Exception {
        assertEquals(200, detail(sales, HEAD));
        assertEquals(200, detail(sales, IT_LEAD));
    }

    @Test
    public void 켜짐_영업팀장은_건_부서만() throws Exception {
        orgOn();
        assertEquals(403, detail(sales, LEAD));
        assertEquals(200, detail(sales, BIZ_LEAD));
    }

    @Test
    public void 켜짐_영업부장은_건_부서만() throws Exception {
        orgOn();
        assertEquals(403, detail(sales, HEAD));
        assertEquals(200, detail(sales, BIZ_HEAD));
    }

    @Test
    public void 켜짐_본부장은_IT_근거만이면_전산_작업만_이관패키지는_안_된다() throws Exception {
        orgOn();
        assertEquals(200, detail(it, EXEC_HEAD));
        assertEquals(403, detail(sales, EXEC_HEAD));
        assertEquals(403, handoff(it, EXEC_HEAD));
    }

    @Test
    public void 켜짐_대표는_본다() throws Exception {
        orgOn();
        assertEquals(200, detail(sales, CEO));
        assertEquals(200, handoff(sales, CEO));
    }

    @Test
    public void 켜짐_전산팀장은_자기_팀원_건만() throws Exception {
        orgOn();
        assertEquals(403, detail(it, IT_COURT_LEAD));
        assertEquals(200, detail(it, IT_LEAD));
    }
}
