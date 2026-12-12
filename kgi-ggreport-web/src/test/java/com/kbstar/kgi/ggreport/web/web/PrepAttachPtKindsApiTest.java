package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.service.ExtCheckFixtures;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 12-11 제안발표(PT) 발표 자료 첨부 — 종류 PT_DOC '발표용 제안서'·PT_SCRIPT '발표 스크립트'(선택 자료, 여러 파일, 교체 없음).
 * 허용 확장자 pptx·pdf·docx 만(다른 종류에는 pptx 가 열리지 않는다). 올리기는 활성 담당 영업만. 끝난 건·PT 대상 아님은 409.
 * 준비·도우미는 PrepAttachProposalKindsApiTest 방식을 복사했다. 등장인물: 김영업 3918264(담당)·강팀장 5047192(영업팀장)·박디자이너 7130526.
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepAttachPtKindsApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";
    private static final String DOC = "PT_DOC";
    private static final String SCRIPT = "PT_SCRIPT";
    private static final String NS_CT = "http://schemas.openxmlformats.org/package/2006/content-types";
    private static final String MAIN = "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private BidTargetSettings settings;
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
        settings.setApprovalSkip(false);
        flushCache();
        MvcResult r = mockMvc.perform(post("/preps").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"" + INST + "\"}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(body(r), 201, status(r));
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, SALES, "2026-12-04T00:00:00+09:00", SALES, "2026-12-04T00:00:00+09:00");
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                bid, SALES, SALES, "2026-12-04T00:00:00+09:00");
        flushCache();
    }

    @After
    public void 스위치_복원() {
        settings.setApprovalSkip(false);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(body(r));
    }

    private String body(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args).intValue();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    private static byte[] docx(String paragraph) throws Exception {
        try (XWPFDocument d = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            d.createParagraph().createRun().setText(paragraph);
            d.write(out);
            return out.toByteArray();
        }
    }

    private static byte[] pdf() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.save(out);
            return out.toByteArray();
        }
    }

    /** 최소 pptx — [Content_Types].xml(주 부품 Override) + ppt/presentation.xml + 슬라이드 한 장(가상 글). */
    private static ExtCheckFixtures.Zip pptxZip(String text) throws Exception {
        return new ExtCheckFixtures.Zip()
                .add("[Content_Types].xml", "<Types xmlns=\"" + NS_CT + "\"><Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                        + "<Override PartName=\"/ppt/presentation.xml\" ContentType=\"" + MAIN + "\"/></Types>")
                .add("ppt/presentation.xml", "<presentation/>")
                .add("ppt/slides/slide1.xml", "<sld><t>" + text + "</t></sld>");
    }

    private static byte[] pptx(String text) throws Exception {
        return pptxZip(text).bytes();
    }

    private MvcResult upload(String emp, String task, String name, byte[] data) throws Exception {
        return mockMvc.perform(multipart("/bidcases/" + bid + "/prep/attachments")
                .file(new MockMultipartFile("file", name, "application/octet-stream", data))
                .param("task_cd", task).header("X-Emp-No", emp)).andReturn();
    }

    private long uploaded(String emp, String task, String name, byte[] data) throws Exception {
        MvcResult r = upload(emp, task, name, data);
        assertEquals(body(r), 201, status(r));
        return json(r).path("attach_id").asLong();
    }

    private void assertRejected(MvcResult r, int status, String code) throws Exception {
        assertEquals(body(r), status, status(r));
        assertTrue(body(r), body(r).contains(code));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    private String listPath() {
        return "/bidcases/" + bid + "/prep/attachments";
    }

    private JsonNode detailAs(String emp) throws Exception {
        MvcResult d = getAs("/bidcases/" + bid + "/prep", emp);
        assertEquals(body(d), 200, status(d));
        return json(d);
    }

    private void insertCheck(String col, String mark) {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, col, mark, Times.todayKst(), SALES, Times.nowIso());
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void 담당이_발표용_제안서와_스크립트를_올리면_201_여러_파일_개수가_상세에_나온다() throws Exception {
        long id = uploaded(SALES, DOC, "발표용 제안서.pptx", pptx("가상 발표 슬라이드"));
        assertEquals("pptx", jdbc.queryForObject("SELECT EXT_CD FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
        assertEquals(DOC, jdbc.queryForObject("SELECT TASK_CD FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
        uploaded(SALES, DOC, "발표용 제안서2.pdf", pdf());
        uploaded(SALES, SCRIPT, "발표 스크립트.docx", docx("가상 발표 스크립트"));
        JsonNode d = detailAs(SALES);
        assertEquals(2, d.path("pt_doc_count").asInt());
        assertEquals(1, d.path("pt_script_count").asInt());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ATTACH_UPLOAD' AND OUTCOME='OK' AND TASK_CD=?", bid, SCRIPT));
    }

    @Test
    public void 삭제하면_개수가_줄고_다른_담당이_아닌_사람은_403() throws Exception {
        long id = uploaded(SALES, DOC, "발표용 제안서.pptx", pptx("가상"));
        uploaded(SALES, DOC, "발표용 제안서2.pptx", pptx("가상 둘"));
        MvcResult v = mockMvc.perform(post(listPath() + "/" + id + "/void").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"잘못 올림\"}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(body(v), 200, status(v));
        assertEquals(1, detailAs(SALES).path("pt_doc_count").asInt());
        MvcResult other = mockMvc.perform(post(listPath() + "/" + id + "/void").contentType(MediaType.APPLICATION_JSON)
                .content("{}").header("X-Emp-No", DESIGNER)).andReturn();
        assertTrue(body(other), status(other) == 403 || status(other) == 404);
    }

    @Test
    public void PT_종류에_xlsx_hwpx_ppt_pptm_ppsx는_400_UNSUPPORTED_FORMAT() throws Exception {
        for (String name : new String[]{"a.xlsx", "a.hwpx", "a.ppt", "a.pptm", "a.ppsx"}) {
            assertRejected(upload(SALES, DOC, name, pptx("가상")), 400, "UNSUPPORTED_FORMAT");
        }
    }

    @Test
    public void pptx는_다른_종류에_열리지_않는다() throws Exception {
        for (String task : new String[]{"T3", "T4", "PROP_APPR", "NOTICE", "RATE_PRE", "AGREE_DOC"}) {
            assertRejected(upload(SALES, task, "a.pptx", pptx("가상")), 400, "UNSUPPORTED_FORMAT");
        }
    }

    @Test
    public void pptx_이름에_다른_내용은_400_FORMAT_MISMATCH() throws Exception {
        assertRejected(upload(SALES, DOC, "a.pptx", docx("가상")), 400, "FORMAT_MISMATCH");
        assertRejected(upload(SALES, DOC, "b.pptx", pdf()), 400, "FORMAT_MISMATCH");
        byte[] show = new ExtCheckFixtures.Zip()
                .add("[Content_Types].xml", "<Types xmlns=\"" + NS_CT + "\"><Override PartName=\"/ppt/presentation.xml\" ContentType=\""
                        + "application/vnd.openxmlformats-officedocument.presentationml.slideshow.main+xml\"/></Types>")
                .add("ppt/presentation.xml", "<presentation/>").bytes();
        assertRejected(upload(SALES, DOC, "c.pptx", show), 400, "FORMAT_MISMATCH");
    }

    @Test
    public void 포함_개체_외부_연결_매크로가_든_PT_자료는_400_ACTIVE_CONTENT() throws Exception {
        assertRejected(upload(SALES, DOC, "a.pptx", pptxZip("가상").add("ppt/embeddings/x.bin", "x").bytes()), 400, "ACTIVE_CONTENT");
        assertRejected(upload(SALES, DOC, "b.pptx", pptxZip("가상").add("ppt/vbaProject.bin", "x").bytes()), 400, "ACTIVE_CONTENT");
        byte[] extLink = pptxZip("가상").add("ppt/slides/_rels/slide1.xml.rels",
                "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\""
                        + " Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\""
                        + " Target=\"file://host/share/a.png\" TargetMode=\"External\"/></Relationships>").bytes();
        assertRejected(upload(SALES, DOC, "c.pptx", extLink), 400, "ACTIVE_CONTENT");
        byte[] ole = new ExtCheckFixtures.Zip().add("[Content_Types].xml", "<Types xmlns=\"" + NS_CT + "\"/>")
                .add("word/document.xml", "<w><t>가상</t></w>").add("word/embeddings/oleObject1.bin", "x").bytes();
        assertRejected(upload(SALES, SCRIPT, "d.docx", ole), 400, "ACTIVE_CONTENT");
    }

    @Test
    public void 포함된_xlsx는_통과하되_검사_못_함_UNCHECKED() throws Exception {
        long id = uploaded(SALES, DOC, "차트.pptx", pptxZip("가상 차트").add("ppt/embeddings/Microsoft_Excel_Sheet1.xlsx", "x").bytes());
        assertEquals("UNCHECKED", jdbc.queryForObject("SELECT PII_STATE FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
    }

    @Test
    public void 슬라이드_글의_주민번호는_422_PII_BLOCKED_글이_없으면_UNCHECKED() throws Exception {
        MvcResult r = upload(SALES, DOC, "a.pptx", pptx("가상 900101-1234567"));
        assertRejected(r, 422, "PII_BLOCKED");
        assertTrue(!body(r).contains("900101"));
        long id = uploaded(SALES, DOC, "b.pptx", pptx(""));
        assertEquals("UNCHECKED", jdbc.queryForObject("SELECT PII_STATE FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
    }

    @Test
    public void 영업팀장_디자이너는_올리기_403() throws Exception {
        assertEquals(403, status(upload(LEAD, DOC, "a.pptx", pptx("가상"))));
        assertEquals(403, status(upload(DESIGNER, DOC, "a.pptx", pptx("가상"))));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    /** 12-11 협약 자료 — 팀장 확인 잠금의 예외이고 협약식 완료 뒤에도 올린다. 올리기는 활성 담당 영업만. */
    @Test
    public void 협약_자료는_팀장_확인_뒤와_협약식_완료_뒤에도_담당이_올린다() throws Exception {
        insertCheck("PROPOSAL_SUBMIT", "DONE");   // 잠김
        MvcResult locked = upload(SALES, "PROP_APPR", "품의.docx", docx("가상"));
        assertEquals(body(locked), 409, status(locked));
        assertTrue(body(locked), body(locked).contains("LEAD_LOCKED"));
        assertEquals(403, status(upload(LEAD, "AGREE_DOC", "협약.docx", docx("가상"))));
        long first = uploaded(SALES, "AGREE_DOC", "협약.docx", docx("가상 협약 자료"));
        assertEquals(1, detailAs(SALES).path("agree_doc_count").asInt());
        insertCheck("CEREMONY", "DONE");   // 끝난 건
        uploaded(SALES, "AGREE_DOC", "협약2.pdf", pdf());
        MvcResult v = mockMvc.perform(post(listPath() + "/" + first + "/void").contentType(MediaType.APPLICATION_JSON)
                .content("{}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(body(v), 200, status(v));
        assertEquals(1, detailAs(SALES).path("agree_doc_count").asInt());
    }

    /** NEXT 172 P2(팀 결정 A) — 결과발표 '탈락'이면 협약 자료 올리기·삭제 모두 409 CASE_CLOSED. 비대상·미선택은 허용. */
    @Test
    public void 결과발표_탈락이면_협약_자료_올리기_삭제_409_비대상과_미선택은_허용() throws Exception {
        long first = uploaded(SALES, "AGREE_DOC", "협약.docx", docx("가상 협약 자료"));   // 미선택 — 허용
        insertCheck("RESULT", "NA");   // 비대상 — 허용
        uploaded(SALES, "AGREE_DOC", "협약2.pdf", pdf());
        jdbc.update("DELETE FROM BID_PREP_CHECK WHERE BID_CASE_ID=? AND COL_CD='RESULT'", bid);
        insertCheck("RESULT", "LOST");   // 탈락 — 막음
        MvcResult up = upload(SALES, "AGREE_DOC", "협약3.docx", docx("가상"));
        assertEquals(body(up), 409, status(up));
        assertTrue(body(up), body(up).contains("CASE_CLOSED"));
        MvcResult v = mockMvc.perform(post(listPath() + "/" + first + "/void").contentType(MediaType.APPLICATION_JSON)
                .content("{}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(body(v), 409, status(v));
        assertTrue(body(v), body(v).contains("CASE_CLOSED"));
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND TASK_CD='AGREE_DOC' AND VALID_YN=1", bid));
    }

    @Test
    public void PT_대상_아님은_409_STAGE_NON_TARGET_끝난_건은_올리기_삭제_모두_409_CASE_CLOSED() throws Exception {
        long id = uploaded(SALES, DOC, "a.pptx", pptx("가상"));
        insertCheck("PT", "NA");
        MvcResult n = upload(SALES, SCRIPT, "b.docx", docx("가상"));
        assertEquals(body(n), 409, status(n));
        assertTrue(body(n), body(n).contains("STAGE_NON_TARGET"));
        insertCheck("RESULT", "LOST");
        MvcResult c = upload(SALES, DOC, "c.pptx", pptx("가상"));
        assertEquals(body(c), 409, status(c));
        assertTrue(body(c), body(c).contains("CASE_CLOSED"));
        MvcResult v = mockMvc.perform(post(listPath() + "/" + id + "/void").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"끝난 뒤\"}").header("X-Emp-No", SALES)).andReturn();
        assertEquals(body(v), 409, status(v));
        assertTrue(body(v), body(v).contains("CASE_CLOSED"));
    }
}
