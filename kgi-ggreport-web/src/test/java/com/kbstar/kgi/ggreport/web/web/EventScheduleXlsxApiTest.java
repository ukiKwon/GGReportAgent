package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 12-12 GET /event-schedules/xlsx — 같은 권한·보는 범위, 화면과 같은 줄 수, 거르기 파라미터, 파일 이름·헤더, 접근 감사.
 * 준비는 EventScheduleApiTest 와 같다(L01 가상 시드, 조직 켬, 건 A 진행 중, 1대리 담당). ⚠️ X-Emp-No 는 자기신고다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class EventScheduleXlsxApiTest {

    private static final String CEO = "1290574";
    private static final String SALES = "3918264";
    private static final String IT_HEAD = "6731049";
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
        MvcResult p = mockMvc.perform(put("/bidcases/" + bid + "/prep/plan-dates/PT").contentType(MediaType.APPLICATION_JSON)
                .content("{\"plan_date\":\"" + today(10) + "\",\"base_rev\":0}").header("X-Emp-No", SALES)).andReturn();
        assertEquals("준비: PT 계획일 " + p.getResponse().getContentAsString(), 200, p.getResponse().getStatus());
    }

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private static String today(int plus) {
        return LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(plus).toString();
    }

    private MvcResult xlsx(String emp, String query) throws Exception {
        return mockMvc.perform(get("/event-schedules/xlsx" + query).header("X-Emp-No", emp)
                .header("X-Screen-Id", "event_sched").header("X-Button-Id", "excel_down")).andReturn();
    }

    private static XSSFSheet sheet(MvcResult r) throws Exception {
        return new XSSFWorkbook(new ByteArrayInputStream(r.getResponse().getContentAsByteArray())).getSheetAt(0);
    }

    /** 몸통의 행사 줄 수 — 5행(머리 아래)부터, 행사 칸(C)에 값이 있는 줄(묶음 줄·빈 줄 제외). */
    private static int dataRows(XSSFSheet sh, String eventName) {
        int n = 0;
        for (int r = 5; r <= sh.getLastRowNum(); r++) {
            Row row = sh.getRow(r);
            Cell c = row == null ? null : row.getCell(2);
            if (c != null && c.getCellType() == CellType.STRING && !c.getStringCellValue().isEmpty()) {
                if (eventName != null) { assertEquals(eventName, c.getStringCellValue()); }
                n++;
            }
        }
        return n;
    }

    @Test
    public void 영업_담당은_파일을_받고_이름과_헤더가_맞다() throws Exception {
        MvcResult r = xlsx(SALES, "");
        assertEquals(200, r.getResponse().getStatus());
        assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
        assertTrue(r.getResponse().getContentType().startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        String cd = r.getResponse().getHeader("Content-Disposition");
        String enc = "%EC%A3%BC%EC%9A%94%EC%9D%BC%EC%A0%95_" + today(0) + ".xlsx";   // 주요일정_<오늘>.xlsx
        assertTrue(cd, cd.startsWith("attachment;") && cd.contains("filename*=UTF-8''" + enc));
        XSSFSheet sh = sheet(r);
        assertEquals("주요 일정", sh.getRow(0).getCell(0).getStringCellValue());
        String meta = sh.getRow(1).getCell(0).getStringCellValue();
        assertTrue(meta, meta.startsWith("조회 기간 ") && !meta.contains("보는 범위"));
        assertEquals(today(0) + " 기준", sh.getRow(1).getCell(7).getStringCellValue());
        assertTrue("준비한 PT 줄이 있다", dataRows(sh, null) >= 1);
    }

    @Test
    public void 화면_목록과_같은_줄_수_그리고_거르기_파라미터가_반영된다() throws Exception {
        JsonNode list = om.readTree(mockMvc.perform(get("/event-schedules").header("X-Emp-No", SALES)
                .header("X-Screen-Id", "event_sched").header("X-Button-Id", "tab_open")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        int all = 0, pt = 0;
        for (JsonNode n : list.path("rows")) {
            if ("RATE_PRE".equals(n.path("event_cd").asText())) { continue; }
            all++;
            if ("PT".equals(n.path("event_cd").asText())) { pt++; }
        }
        assertTrue(pt >= 1);
        assertEquals("거르기 없음 = 목록 줄 수", all, dataRows(sheet(xlsx(SALES, "")), null));
        assertEquals("kind=PT", pt, dataRows(sheet(xlsx(SALES, "?kind=PT&dir=desc")), "제안발표(PT)"));
        assertEquals("지난 행사 제외는 미래 PT 를 남긴다", pt, dataRows(sheet(xlsx(SALES, "?kind=PT&past_ex=1")), "제안발표(PT)"));
        assertEquals("참석 행사만(내 참석 없음)이면 PT 가 빠진다", 0, dataRows(sheet(xlsx(SALES, "?kind=PT&mine=1")), null));
        XSSFSheet empty = sheet(xlsx(SALES, "?kind=PT&mine=1"));
        assertEquals("0건이면 머리 + 빈 행 1줄", 5, empty.getLastRowNum());
        assertTrue(empty.getRow(1).getCell(0).getStringCellValue().endsWith("행사 0건"));
        // 조회 기간
        String far = "?from=" + today(100) + "&to=" + today(110);
        XSSFSheet out = sheet(xlsx(SALES, far));
        assertTrue(out.getRow(1).getCell(0).getStringCellValue().startsWith("조회 기간 " + today(100) + " ~ " + today(110)));
        assertEquals("기간 밖이면 날짜 있는 PT 가 빠진다", 0, dataRows(sheet(xlsx(SALES, far + "&kind=PT")), null));
    }

    @Test
    public void 볼_수_없는_사람은_403이고_파일이_없다() throws Exception {
        // 12-13 — IT 부장은 이제 볼 수 있다. 볼 수 없는 사람 = 같은 사번을 IT 팀장(팀장급)으로 낮춘 경우
        jdbc.update("UPDATE USERS SET POSITION_TITLE = '팀장', APPROVAL_GRADE = 'TEAM_LEAD' WHERE EMP_NO = ?", IT_HEAD);
        flushCache();
        MvcResult r = xlsx(IT_HEAD, "");
        assertEquals(403, r.getResponse().getStatus());
        assertFalse(r.getResponse().getContentType() != null && r.getResponse().getContentType().contains("spreadsheetml"));
        // 목록과 같은 판정 — 목록이 403 인 사람은 파일도 403
        assertEquals(403, mockMvc.perform(get("/event-schedules").header("X-Emp-No", IT_HEAD)
                .header("X-Screen-Id", "event_sched").header("X-Button-Id", "tab_open")).andReturn().getResponse().getStatus());
    }

    @Test
    public void 모르는_종류와_방향은_400() throws Exception {
        assertEquals(400, xlsx(SALES, "?kind=NOPE").getResponse().getStatus());
        assertEquals(400, xlsx(SALES, "?dir=sideways").getResponse().getStatus());
        assertEquals(400, xlsx(SALES, "?from=2026-13-01&to=2026-12-01").getResponse().getStatus());
    }

    @Test
    public void S8_다른_부서_부장도_받고_다른_부서_건이_담당_칸_비어_들어간다() throws Exception {
        // 3806152 = 다른 부서(기관사업부) 부장 — 준비한 건의 부서는 기관영업부라 범위 밖이다
        MvcResult r = xlsx("3806152", "");
        assertEquals(200, r.getResponse().getStatus());
        XSSFSheet sh = sheet(r);
        assertTrue("범위 밖 PT 줄이 파일에 있다", dataRows(sh, null) >= 1);
        // 담당 칸은 비어 있다 — 몸통의 어느 칸에도 담당 이름('1대리' 등 시드 이름)이 없다
        for (int rr = 5; rr <= sh.getLastRowNum(); rr++) {
            Row row = sh.getRow(rr);
            if (row == null) { continue; }
            for (int cc = 0; cc < row.getLastCellNum(); cc++) {
                Cell c = row.getCell(cc);
                if (c != null && c.getCellType() == CellType.STRING) {
                    assertFalse("담당 이름이 새면 안 된다", c.getStringCellValue().contains("대리"));
                }
            }
        }
        assertEquals(200, xlsx(IT_HEAD, "").getResponse().getStatus());   // IT 부장도 받는다
    }

    @Test
    public void F1_조직_꺼짐이면_IT_부장_파일에_담당_이름이_없다() throws Exception {
        jdbc.update("UPDATE COMMON_CODE SET ENABLED = 0 WHERE CODE_GROUP = 'ORG_MODE' AND CODE = 'ENFORCE'");
        flushCache();
        MvcResult r = xlsx(IT_HEAD, "");
        assertEquals(200, r.getResponse().getStatus());
        XSSFSheet sh = sheet(r);
        for (int rr = 5; rr <= sh.getLastRowNum(); rr++) {
            Row row = sh.getRow(rr);
            if (row == null) { continue; }
            for (int cc = 0; cc < row.getLastCellNum(); cc++) {
                Cell c = row.getCell(cc);
                if (c != null && c.getCellType() == CellType.STRING) {
                    assertFalse("꺼짐에서도 담당 이름이 새면 안 된다", c.getStringCellValue().contains("대리"));
                }
            }
        }
    }

    @Test
    public void 대표도_받고_감사가_남는다() throws Exception {
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_LIST' AND ACTOR_EMP_NO = ?", Integer.class, CEO).intValue();
        assertEquals(200, xlsx(CEO, "").getResponse().getStatus());
        int after = jdbc.queryForObject("SELECT COUNT(*) FROM BID_PREP_ACT WHERE ACTION_CD = 'EVSCHED_LIST' AND ACTOR_EMP_NO = ?", Integer.class, CEO).intValue();
        assertEquals(before + 1, after);
    }
}
