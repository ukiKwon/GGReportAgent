package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 제안서 작성 구간 4단계 재편(12-07) — 첨부 종류 PROP_APPR('제안서 품의 자료', 3단계) 추가.
 * 2단계는 자동 연계라 올리는 종류가 없다 — PROP_FINAL 은 모르는 종류(400 BAD_VALUE)다.
 * 준비·도우미는 ProposalViewGrantApiTest(L01 가상 조직·건 A 진행 중·assignDone)와 PrepAttachApiTest·PrepRatePreApiTest(mark·upload·docx) 방식을 복사했다.
 * 등장인물: 김영업 3918264(담당 영업)·강팀장 5047192(영업팀장)·박디자이너 7130526(담당자로 배정되는 디자이너).
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepAttachProposalKindsApiTest {

    private static final String SALES = "3918264";
    private static final String LEAD = "5047192";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";
    private static final String KIND = "PROP_APPR";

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
        MvcResult r = postJson("/preps", SALES, "{\"institution_id\":\"" + INST + "\"}");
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

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(get(path).header("X-Emp-No", emp)).andReturn();
    }

    private long created(MvcResult r) throws Exception {
        assertEquals(body(r), 201, status(r));
        return json(r).path("req_id").asLong();
    }

    private MvcResult decide(long id, String emp, String decision) throws Exception {
        return postJson("/approval-requests/" + id + "/decide", emp, "{\"decision\":\"" + decision + "\",\"comment\":\"\"}");
    }

    private void assignDone(String target, String approver) throws Exception {
        long id = created(postJson("/bidcases/" + bid + "/proposal-assignees/requests", SALES, "{\"emp_no\":\"" + target + "\"}"));
        assertEquals(200, status(decide(id, approver, "APPROVE")));
    }

    private static byte[] docx(String paragraph) throws Exception {
        try (XWPFDocument d = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            d.createParagraph().createRun().setText(paragraph);
            d.write(out);
            return out.toByteArray();
        }
    }

    private static byte[] pdf(String text) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(PDType1Font.HELVETICA, 12);
                cs.newLineAtOffset(50, 700);
                cs.showText(text);
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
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

    private String listPath() {
        return "/bidcases/" + bid + "/prep/attachments";
    }

    private String contentPath(long id) {
        return listPath() + "/" + id + "/content";
    }

    private int attachRows() {
        return count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid);
    }

    private JsonNode row(JsonNode list, long id) {
        for (JsonNode n : list) {
            if (n.path("attach_id").asLong() == id) {
                return n;
            }
        }
        return null;
    }

    /** PrepRatePreApiTest.mark 와 같다 — 끝난 건(탈락)으로 만든다. */
    private void closeCase() {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RESULT', 1, 'LOST', NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, Times.todayKst(), SALES, Times.nowIso());
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void 영업_담당이_품의_자료를_올리면_201_목록에_보인다() throws Exception {
        MvcResult r = upload(SALES, KIND, "품의 자료.docx", docx("가상 품의 자료"));
        assertEquals(body(r), 201, status(r));
        long id = json(r).path("attach_id").asLong();
        assertEquals(KIND, jdbc.queryForObject("SELECT TASK_CD FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
        MvcResult list = getAs(listPath(), SALES);
        assertEquals(body(list), 200, status(list));
        JsonNode one = row(json(list), id);
        assertTrue(body(list), one != null);
        assertEquals(KIND, one.path("task_cd").asText());
        assertTrue(one.path("valid").asBoolean());
    }

    @Test
    public void 감사에_새_TASK_CD가_남는다() throws Exception {
        long id = uploaded(SALES, KIND, "품의 자료.docx", docx("가상 품의 자료"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ATTACH_UPLOAD' AND OUTCOME='OK' AND TASK_CD=?", bid, KIND));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_ADD' AND TASK_CD=? AND ATTACH_ID=?", bid, KIND, id));
    }

    @Test
    public void 담당이_아니면_올리기_403() throws Exception {
        assertEquals(403, status(upload(LEAD, KIND, "품의 자료.docx", docx("가상"))));
        assertEquals(0, attachRows());
    }

    @Test
    public void 목록_열람_규칙은_그대로_담당과_팀장만_200이고_무관_사용자는_404() throws Exception {
        long id = uploaded(SALES, KIND, "품의 자료.docx", docx("가상 품의 자료"));
        assertEquals(200, status(getAs(contentPath(id), SALES)));
        assertEquals(404, status(getAs(listPath(), DESIGNER)));
        assertEquals(404, status(getAs(contentPath(id), DESIGNER)));
    }

    @Test
    public void 전산_디자이너_담당자는_올리기_403_목록_404() throws Exception {
        long id = uploaded(SALES, KIND, "품의 자료.docx", docx("가상 품의 자료"));
        assignDone(DESIGNER, LEAD);
        assertEquals(403, status(upload(DESIGNER, KIND, "x.docx", docx("가상"))));
        assertEquals(1, attachRows());
        assertEquals(404, status(getAs(listPath(), DESIGNER)));
        assertEquals(404, status(getAs(contentPath(id), DESIGNER)));
    }

    @Test
    public void 끝난_건은_올리기_409_CASE_CLOSED() throws Exception {
        closeCase();
        MvcResult r = upload(SALES, KIND, "품의 자료.docx", docx("가상"));
        assertEquals(body(r), 409, status(r));
        assertTrue(body(r), body(r).contains("CASE_CLOSED"));
        assertEquals(0, attachRows());
    }

    @Test
    public void 무효_처리는_담당이_하고_이력이_남으며_끝난_건에서는_409_CASE_CLOSED() throws Exception {
        long id = uploaded(SALES, KIND, "품의 자료.docx", docx("가상 1"));
        long id2 = uploaded(SALES, KIND, "품의 자료2.docx", docx("가상 2"));
        MvcResult v = postJson(listPath() + "/" + id + "/void", SALES, "{\"reason\":\"잘못 올림\"}");
        assertEquals(body(v), 200, status(v));
        assertFalse(row(json(getAs(listPath(), SALES)), id).path("valid").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_VOID' AND TASK_CD=? AND ATTACH_ID=?", bid, KIND, id));
        closeCase();
        MvcResult closed = postJson(listPath() + "/" + id2 + "/void", SALES, "{\"reason\":\"끝난 뒤\"}");
        assertEquals(body(closed), 409, status(closed));
        assertTrue(body(closed), body(closed).contains("CASE_CLOSED"));
        assertTrue(row(json(getAs(listPath(), SALES)), id2).path("valid").asBoolean());
    }

    @Test
    public void 공고_추출에_섞이지_않는다() throws Exception {
        uploaded(SALES, KIND, "품의 자료.pdf", pdf("proposal approval material"));
        String path = "/bidcases/" + bid + "/prep/notice-scoring";
        MvcResult r = getAs(path, SALES);
        assertEquals(body(r), 200, status(r));
        assertEquals(0, json(r).path("files").asInt());
        assertEquals("NO_FILE", json(r).path("reason").asText());
        uploaded(SALES, "NOTICE", "공고.pdf", pdf("notice text"));
        assertEquals(1, json(getAs(path, SALES)).path("files").asInt());   // 품의 자료는 세어지지 않고 공고만 센다
    }

    @Test
    public void 모르는_종류는_400_BAD_VALUE_2단계_PROP_FINAL도_올리는_종류가_아니다() throws Exception {
        assertEquals(400, status(upload(SALES, "PROP_X", "x.docx", docx("가상"))));
        MvcResult r = upload(SALES, "PROP_FINAL", "x.docx", docx("가상"));
        assertEquals(body(r), 400, status(r));
        assertTrue(body(r), body(r).contains("BAD_VALUE"));
        assertEquals(0, attachRows());
    }
}
