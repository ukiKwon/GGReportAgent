package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 71 사전준비 첨부 원본 보관(025) + T3 확정본 지정 + NEXT 70 N1(중단 시 담당 해제를 한 문장으로, 중단된 건의 담당자 변경 승인 409).
 * 시드: 영업팀 1대리 3918264·윤서준 3361829, 영업팀장 2과장 5047192, 영업부장 3부장 2674805, 디자이너 7130526, 관리자 8203417.
 * 테스트 파일은 실행 중에 만든다(POI·pdfbox). 저장 폴더는 target/prep-attach-test — 트랜잭션이 되돌아가면 서비스가 파일도 지운다.
 * 테스트 트랜잭션이 하나라 서비스가 던진 오류 앞에서 쓴 행은 롤백되지 않는다 — 실패 케이스는 그 앞에서 쓴 것이 없는 순서로만 단언한다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepAttachApiTest {

    private static final String LEAD = "5047192";
    private static final String HEAD = "2674805";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String M3 = "7742059";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    @Autowired private BidTargetSettings settings;
    private final ObjectMapper om = new ObjectMapper();

    @Before public void 옛_개설_신청_켜기() { openApproval.setForTest(true); }   // 옛 흐름·남은 대기 건 처리를 본다 — 새 흐름은 PrepStartApiTest
    @After public void 옛_개설_신청_끄기() { openApproval.setForTest(false); settings.setApprovalSkip(false); }

    @Before
    public void 올해_목표_바탕() {   // NEXT 114 — 제안 확정은 올해 목표 기관만. 시험 트랜잭션 안이라 끝나면 롤백된다
        TestGoals.seedThisYear(jdbc, INST);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String emp) {
        return emp == null ? b : b.header("X-Emp-No", emp);
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String arr(String... x) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < x.length; i++) {
            sb.append(i == 0 ? "" : ",").append('"').append(x[i]).append('"');
        }
        return sb.append("]").toString();
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(as(post(path).contentType(MediaType.APPLICATION_JSON).content(body), emp)).andReturn();
    }

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(as(get(path), emp)).andReturn();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private String state(String bid) {
        return jdbc.queryForObject("SELECT STATE_CD FROM BID_PREP WHERE BID_CASE_ID=?", String.class, bid);
    }

    /** JdbcTemplate 으로 값을 바꾼 뒤 MyBatis 1차 캐시를 비운다(MyBatis 쓰기 한 번). */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private String confirm(String emp, String inst) throws Exception {
        MvcResult r = postJson("/preps", emp, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        return json(r).path("bid_case_id").asText();
    }

    private long openReq(String bid, String emp, String... nominees) throws Exception {
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", emp, "{\"emp_nos\":" + arr(nominees) + "}");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        return json(r).path("req_id").asLong();
    }

    private MvcResult decide(String emp, long id, String decision) throws Exception {
        return postJson("/approval-requests/" + id + "/decide", emp, "{\"decision\":\"" + decision + "\",\"comment\":null}");
    }

    /** 확정(1대리) → 개설 신청(윤서준 지명) → 영업팀장 승인. 담당자는 윤서준이다. */
    private String opened() throws Exception {
        String bid = confirm(MEMBER, INST);
        long req = openReq(bid, MEMBER, MEMBER2);
        assertEquals(200, decide(LEAD, req, "APPROVE").getResponse().getStatus());
        assertEquals("IN_PROGRESS", state(bid));
        return bid;
    }

    private MvcResult upload(String bid, String emp, String task, String name, byte[] data) throws Exception {
        MockHttpServletRequestBuilder b = multipart("/bidcases/" + bid + "/prep/attachments")
                .file(new MockMultipartFile("file", name, "application/octet-stream", data));
        if (task != null) {
            b = b.param("task_cd", task);
        }
        return mockMvc.perform(as(b, emp)).andReturn();
    }

    private long uploaded(String bid, String emp, String task, String name, byte[] data) throws Exception {
        MvcResult r = upload(bid, emp, task, name, data);
        assertEquals(text(r), 201, r.getResponse().getStatus());
        return json(r).path("attach_id").asLong();
    }

    private static String code(JsonNode body) {
        return body.path("detail").path("code").asText();
    }

    private static String contentPath(String bid, Object id) {
        return "/bidcases/" + bid + "/prep/attachments/" + id + "/content";
    }

    private static JsonNode task(JsonNode view, String cd) {
        for (JsonNode t : view.path("tasks")) {
            if (cd.equals(t.path("task_cd").asText())) {
                return t;
            }
        }
        return null;
    }

    // ── 테스트 파일(실행 중 생성) ────────────────────────────────────

    private static byte[] xlsx(String cellText) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.createSheet("분석").createRow(0).createCell(0).setCellValue(cellText);
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static byte[] docx(String paragraph) throws Exception {
        try (XWPFDocument d = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            d.createParagraph().createRun().setText(paragraph);
            d.write(out);
            return out.toByteArray();
        }
    }

    /** 글자가 든 PDF(영문 — 기본 글꼴). text 가 null 이면 글자 없는 빈 쪽(스캔 PDF 대용). */
    private static byte[] pdf(String text, boolean withJs) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            if (text != null) {
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(PDType1Font.HELVETICA, 12);
                    cs.newLineAtOffset(50, 700);
                    cs.showText(text);
                    cs.endText();
                }
            }
            if (withJs) {
                doc.getDocumentCatalog().setOpenAction(new PDActionJavaScript("app.alert('x');"));
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] zip(String[] names, String[] contents) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            for (int i = 0; i < names.length; i++) {
                z.putNextEntry(new ZipEntry(names[i]));
                z.write(contents[i].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return bo.toByteArray();
    }

    private static byte[] hwpx(String body) throws Exception {
        return zip(new String[]{"mimetype", "Contents/section0.xml"},
                new String[]{"application/hwp+zip", "<?xml version=\"1.0\" encoding=\"UTF-8\"?><sec><p>" + body + "</p></sec>"});
    }

    /** NEXT 121 하-3 — 평가표 읽기 감사는 prep_detail/scoring_read. 옛 화면 prep_detail/refresh 도 유효, 다른 화면 짝은 UNKNOWN. */
    @Test
    public void 선정_평가표_읽기_감사는_전용_버튼_이름으로_남는다() throws Exception {
        String bid = opened();
        String path = "/bidcases/" + bid + "/prep/notice-scoring";
        String[][] cases = {{"prep_detail", "scoring_read"}, {"prep_detail", "refresh"}, {"prep_list", "scoring_read"}};
        for (String[] c : cases) {
            MvcResult r = mockMvc.perform(as(get(path).header("X-Screen-Id", c[0]).header("X-Button-Id", c[1]), MEMBER2)).andReturn();
            assertEquals(200, r.getResponse().getStatus());   // 공고 원본 없음(NO_FILE)도 200
        }
        String q = "SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SCORING_READ' AND OUTCOME='OK'"
                + " AND SCREEN_ID=? AND BUTTON_ID=? AND UI_VALID=?";
        assertEquals(1, count(q, bid, "prep_detail", "scoring_read", 1));
        assertEquals(1, count(q, bid, "prep_detail", "refresh", 1));
        assertEquals(1, count(q, bid, "prep_list", "UNKNOWN", 0));
    }

    // ── 올리기 ───────────────────────────────────────────────────────

    @Test
    public void 업로드_성공_xlsx_pdf_hwpx는_서버_키_이름으로_저장되고_목록에_보인다() throws Exception {
        String bid = opened();
        byte[] sheet = xlsx("수익성 분석 가상 값 100");
        MvcResult r = upload(bid, MEMBER2, "T3", "수익성 분석표.xlsx", sheet);
        assertEquals(text(r), 201, r.getResponse().getStatus());
        JsonNode v = json(r);
        long id = v.path("attach_id").asLong();
        assertEquals("T3", v.path("task_cd").asText());
        assertEquals("xlsx", v.path("ext").asText());
        assertEquals(sheet.length, v.path("size_bytes").asLong());
        assertEquals(64, v.path("sha256").asText().length());
        assertFalse(v.path("pii").path("blocked").asBoolean());
        assertTrue(v.path("pii").path("checked").asBoolean());
        assertEquals(0, v.path("pii").path("warnings").size());

        String key = jdbc.queryForObject("SELECT STORE_KEY FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id);
        assertTrue(key, key.matches("[0-9a-f]{32}"));   // 서버가 만든 이름 — 원래 이름·기관명이 없다
        assertTrue(Files.isRegularFile(Paths.get("target/prep-attach-test").toAbsolutePath().resolve(key)));
        assertEquals("수익성 분석표.xlsx", jdbc.queryForObject("SELECT ORIG_NAME FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
        assertEquals(MEMBER2, jdbc.queryForObject("SELECT UPLOADED_BY FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_ADD' AND ATTACH_ID=?", bid, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ATTACH_UPLOAD' AND OUTCOME='OK' AND ATTACH_ID=?", bid, id));

        long pdfId = uploaded(bid, MEMBER2, "T4", "붙임서류.pdf", pdf("Attached document for the proposal review", false));
        long hwpxId = uploaded(bid, MEMBER2, "T4", "공고문.hwpx", hwpx("가상 공고 내용"));
        long docxId = uploaded(bid, MEMBER2, "T4", "설명서.docx", docx("가상 설명"));

        for (String emp : new String[]{MEMBER2, HEAD}) {
            MvcResult list = getAs("/bidcases/" + bid + "/prep/attachments", emp);
            assertEquals(200, list.getResponse().getStatus());
            assertEquals(4, json(list).size());
            assertEquals(id, json(list).get(0).path("attach_id").asLong());
            assertEquals("수익성 분석표.xlsx", json(list).get(0).path("name").asText());
            assertTrue(json(list).get(0).path("valid").asBoolean());
            assertFalse(json(list).get(0).path("confirmed").asBoolean());
            assertEquals(MEMBER2, json(list).get(0).path("uploaded_by").path("emp_no").asText());
            assertFalse(json(list).get(0).path("emp_verified").asBoolean());   // 헤더 자기신고
            assertEquals(Arrays.asList(id, pdfId, hwpxId, docxId),
                    Arrays.asList(json(list).get(0).path("attach_id").asLong(), json(list).get(1).path("attach_id").asLong(),
                            json(list).get(2).path("attach_id").asLong(), json(list).get(3).path("attach_id").asLong()));
        }
        // 상세의 can_upload 는 활성 담당자에게만 켜진다
        assertTrue(json(getAs("/bidcases/" + bid + "/prep", MEMBER2)).path("viewer").path("can_upload").asBoolean());
        assertFalse(json(getAs("/bidcases/" + bid + "/prep", HEAD)).path("viewer").path("can_upload").asBoolean());
    }

    @Test
    public void HWP는_거부한다_확장자든_머리말이든() throws Exception {
        String bid = opened();
        byte[] ole = new byte[]{(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1, 0, 0, 0, 0};
        MvcResult byExt = upload(bid, MEMBER2, "T4", "공고.hwp", ole);
        assertEquals(400, byExt.getResponse().getStatus());
        assertEquals("UNSUPPORTED_FORMAT", code(json(byExt)));
        MvcResult byMagic = upload(bid, MEMBER2, "T4", "공고.docx", ole);   // 확장자만 바꾼 HWP
        assertEquals(400, byMagic.getResponse().getStatus());
        assertEquals("UNSUPPORTED_FORMAT", code(json(byMagic)));
        for (String name : new String[]{"a.xlsm", "a.docm", "a.xls", "a.doc", "a.zip", "a.exe", "noext"}) {
            MvcResult r = upload(bid, MEMBER2, "T4", name, xlsx("x"));
            assertEquals(name, 400, r.getResponse().getStatus());
            assertEquals(name, "UNSUPPORTED_FORMAT", code(json(r)));
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 확장자_위장은_400() throws Exception {
        String bid = opened();
        MvcResult pdfAsXlsx = upload(bid, MEMBER2, "T3", "a.xlsx", pdf("Hello proposal", false));
        assertEquals(400, pdfAsXlsx.getResponse().getStatus());
        assertEquals("FORMAT_MISMATCH", code(json(pdfAsXlsx)));
        MvcResult xlsxAsPdf = upload(bid, MEMBER2, "T3", "a.pdf", xlsx("x"));
        assertEquals(400, xlsxAsPdf.getResponse().getStatus());
        assertEquals("FORMAT_MISMATCH", code(json(xlsxAsPdf)));
        MvcResult docxAsXlsx = upload(bid, MEMBER2, "T3", "a.xlsx", docx("x"));   // zip 이지만 통합문서 구조가 아님
        assertEquals(400, docxAsXlsx.getResponse().getStatus());
        assertEquals("FORMAT_MISMATCH", code(json(docxAsXlsx)));
        MvcResult textAsDocx = upload(bid, MEMBER2, "T3", "a.docx", "그냥 글자".getBytes(StandardCharsets.UTF_8));
        assertEquals(400, textAsDocx.getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 매크로_ActiveX_PDF_스크립트는_400() throws Exception {
        String bid = opened();
        MvcResult vba = upload(bid, MEMBER2, "T3", "a.docx",
                zip(new String[]{"word/document.xml", "word/vbaProject.bin"}, new String[]{"<w:document xmlns:w=\"x\"/>", "binary"}));
        assertEquals(400, vba.getResponse().getStatus());
        assertEquals("ACTIVE_CONTENT", code(json(vba)));
        MvcResult activex = upload(bid, MEMBER2, "T3", "a.xlsx",
                zip(new String[]{"xl/workbook.xml", "xl/activeX/activeX1.xml"}, new String[]{"<workbook/>", "<ax/>"}));
        assertEquals(400, activex.getResponse().getStatus());
        assertEquals("ACTIVE_CONTENT", code(json(activex)));
        MvcResult macroType = upload(bid, MEMBER2, "T3", "a.docx",
                zip(new String[]{"[Content_Types].xml", "word/document.xml"},
                        new String[]{"<Types><Override ContentType=\"application/vnd.ms-word.document.macroEnabled.main+xml\"/></Types>", "<d/>"}));
        assertEquals(400, macroType.getResponse().getStatus());
        assertEquals("ACTIVE_CONTENT", code(json(macroType)));
        MvcResult js = upload(bid, MEMBER2, "T4", "a.pdf", pdf("Contract summary page", true));
        assertEquals(400, js.getResponse().getStatus());
        assertEquals("ACTIVE_CONTENT", code(json(js)));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 주민번호_외국인등록_카드번호는_422이고_종류와_건수만_알린다() throws Exception {
        String bid = opened();
        MvcResult rrn = upload(bid, MEMBER2, "T3", "a.xlsx", xlsx("담당 900101-1234567"));
        assertEquals(422, rrn.getResponse().getStatus());
        assertEquals("PII_BLOCKED", code(json(rrn)));
        assertEquals("주민등록번호", json(rrn).path("detail").path("kinds").get(0).path("kind").asText());
        assertEquals(1, json(rrn).path("detail").path("kinds").get(0).path("count").asInt());
        assertFalse(text(rrn), text(rrn).contains("1234567"));   // 값은 응답에 없다

        MvcResult both = upload(bid, MEMBER2, "T3", "b.xlsx", xlsx("900101-1234567 / 4111-1111-1111-1111"));
        assertEquals(422, both.getResponse().getStatus());
        assertEquals(2, json(both).path("detail").path("kinds").size());
        assertFalse(text(both), text(both).contains("4111"));

        MvcResult foreign = upload(bid, MEMBER2, "T3", "c.docx", docx("외국인 900101-5234567"));
        assertEquals(422, foreign.getResponse().getStatus());
        assertEquals("외국인등록번호", json(foreign).path("detail").path("kinds").get(0).path("kind").asText());

        MvcResult inPdf = upload(bid, MEMBER2, "T4", "d.pdf", pdf("Resident 900101-1234567", false));
        assertEquals(422, inPdf.getResponse().getStatus());
        MvcResult inHwpx = upload(bid, MEMBER2, "T4", "e.hwpx", hwpx("주민 900101-1234567"));
        assertEquals(422, inHwpx.getResponse().getStatus());
        MvcResult inName = upload(bid, MEMBER2, "T3", "900101-1234567.xlsx", xlsx("x"));   // 이름도 DB 에 남으므로 같은 검사
        assertEquals(422, inName.getResponse().getStatus());

        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));   // 저장하지 않았다
        assertEquals(6, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ATTACH_UPLOAD' AND OUTCOME='INVALID'", bid));
    }

    @Test
    public void 이메일_전화는_경고하고_저장하며_종류_건수만_남긴다() throws Exception {
        String bid = opened();
        MvcResult r = upload(bid, MEMBER2, "T3", "연락처.xlsx", xlsx("담당 kim@example.com, 010-2345-6789"));
        assertEquals(text(r), 201, r.getResponse().getStatus());
        JsonNode w = json(r).path("pii").path("warnings");
        assertEquals(2, w.size());
        String kinds = w.toString();
        assertTrue(kinds, kinds.contains("이메일") && kinds.contains("휴대폰"));
        assertFalse(text(r), text(r).contains("kim@example.com"));
        assertFalse(text(r), text(r).contains("2345-6789"));
        long id = json(r).path("attach_id").asLong();
        String note = jdbc.queryForObject("SELECT PII_NOTE FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id);
        assertTrue(note, note.contains("이메일 1") && note.contains("휴대폰 1"));
        assertFalse(note, note.contains("kim"));
        assertEquals("CHECKED", jdbc.queryForObject("SELECT PII_STATE FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
        MvcResult list = getAs("/bidcases/" + bid + "/prep/attachments", MEMBER2);
        assertTrue(json(list).get(0).path("pii_note").asText().contains("이메일 1"));
    }

    @Test
    public void 글자가_없는_스캔_PDF는_검사_못_함으로_저장된다() throws Exception {
        String bid = opened();
        MvcResult r = upload(bid, MEMBER2, "T4", "스캔본.pdf", pdf(null, false));
        assertEquals(text(r), 201, r.getResponse().getStatus());
        assertFalse(json(r).path("pii").path("checked").asBoolean());
        long id = json(r).path("attach_id").asLong();
        assertEquals("UNCHECKED", jdbc.queryForObject("SELECT PII_STATE FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
        assertEquals("UNCHECKED", json(getAs("/bidcases/" + bid + "/prep/attachments", HEAD)).get(0).path("pii_state").asText());
    }

    /** 단계 자료 3종(입찰공고 원본·이사회 추가 자료·이사회 결과 문서)도 같은 규칙으로 올리고 목록에 종류가 실린다(사용자 2026-11-25). */
    @Test
    public void 단계_자료_3종_올리기_목록에_종류() throws Exception {
        String bid = opened();
        uploaded(bid, MEMBER2, "NOTICE", "공고문.pdf", pdf("Public notice for the treasury bank selection", false));
        uploaded(bid, MEMBER2, "BOARD_ADD", "추가자료.docx", docx("가상 설명"));
        uploaded(bid, MEMBER2, "BOARD_RES", "결과통보.pdf", pdf("Board resolution result summary", false));
        JsonNode list = json(getAs("/bidcases/" + bid + "/prep/attachments", MEMBER2));
        java.util.Set<String> kinds = new java.util.TreeSet<>();
        for (JsonNode n : list) {
            kinds.add(n.path("task_cd").asText());
            assertFalse(n.path("confirmed").asBoolean());   // 확정본 지정은 T3 만
        }
        assertEquals("[BOARD_ADD, BOARD_RES, NOTICE]", kinds.toString());
        assertEquals(400, upload(bid, MEMBER2, "BOARD", "a.pdf", pdf("x y z", false)).getResponse().getStatus());   // 목록에 없는 종류
        assertEquals(403, upload(bid, MEMBER, "NOTICE", "a.pdf", pdf("x y z", false)).getResponse().getStatus());   // 담당자만
    }

    /** 선정 평가표 옮겨 오기(사용자 2026-11-25): HWPX 는 표 구조 그대로, 머리 줄에 '배점'이 든 표만. LLM 없음. */
    @Test
    public void 선정_평가표를_공고_원본_HWPX에서_글자_그대로_옮긴다() throws Exception {
        String bid = opened();
        String path = "/bidcases/" + bid + "/prep/notice-scoring";
        JsonNode none = json(getAs(path, MEMBER2));
        assertFalse(none.path("found").asBoolean());
        assertEquals("NO_FILE", none.path("reason").asText());
        uploaded(bid, MEMBER2, "NOTICE", "안내문.hwpx", hwpx("가상 공고 내용, 배점은 별표와 같다"));   // 표가 없는 파일
        assertEquals("NOT_FOUND", json(getAs(path, MEMBER2)).path("reason").asText());
        String tc = "<hp:tc><hp:subList><hp:p><hp:run><hp:t>%s</hp:t></hp:run></hp:p></hp:subList></hp:tc>";
        String two = "<hp:tc><hp:subList><hp:p><hp:run><hp:t>가. 신용평가</hp:t></hp:run></hp:p><hp:p><hp:run><hp:t>나. 재무구조</hp:t></hp:run></hp:p></hp:subList></hp:tc>";
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hs:sec xmlns:hs=\"http://www.hancom.co.kr/hwpml/2011/section\" xmlns:hp=\"http://www.hancom.co.kr/hwpml/2011/paragraph\">"
                + "<hp:p><hp:run><hp:tbl><hp:tr>" + String.format(tc, "구분") + String.format(tc, "내용") + "</hp:tr><hp:tr>" + String.format(tc, "기간") + String.format(tc, "4년") + "</hp:tr><hp:tr>"
                + String.format(tc, "비고") + String.format(tc, "없음") + "</hp:tr></hp:tbl></hp:run></hp:p>"
                + "<hp:p><hp:run><hp:tbl><hp:tr>" + String.format(tc, "항   목") + String.format(tc, "세 부 항 목") + String.format(tc, "배 점") + "</hp:tr>"
                + "<hp:tr>" + String.format(tc, "계") + String.format(tc, "") + String.format(tc, "100") + "</hp:tr>"
                + "<hp:tr>" + String.format(tc, "1. 신용도 및 재무구조") + two + String.format(tc, "(5) (15)") + "</hp:tr>"
                + "</hp:tbl></hp:run></hp:p></hs:sec>";
        long id = uploaded(bid, MEMBER2, "NOTICE", "금고 지정 공고.hwpx",
                zip(new String[]{"mimetype", "Contents/section0.xml"}, new String[]{"application/hwp+zip", xml}));
        JsonNode t = json(getAs(path, HEAD));   // 영업부장도 본다
        assertTrue(t.toString(), t.path("found").asBoolean());
        assertEquals("TABLE", t.path("kind").asText());
        assertEquals(id, t.path("attach_id").asLong());
        assertEquals("금고 지정 공고.hwpx", t.path("file").asText());
        assertEquals(100, t.path("total").asInt());
        assertEquals(3, t.path("rows").size());
        assertEquals("배 점", t.path("rows").get(0).get(2).asText());
        assertEquals("가. 신용평가\n나. 재무구조", t.path("rows").get(2).get(1).asText());   // 칸 안의 문단은 줄바꿈
        assertEquals(404, getAs(path, MEMBER).getResponse().getStatus());   // 담당이 아닌 영업팀원
        // 병합 복원 추가 필드(NEXT 113 ④) — 기존 필드는 위에서 그대로 확인했다
        assertEquals(3, t.path("row_count").asInt());
        assertEquals(3, t.path("col_count").asInt());
        assertEquals(9, t.path("cells").size());
        assertEquals("배 점", t.path("cells").get(2).path("text").asText());
        assertEquals(1, t.path("cells").get(2).path("rs").asInt());
        assertEquals(1, t.path("candidate_count").asInt());
        assertEquals(0, t.path("table").asInt());
        assertEquals(1, t.path("candidate_heads").size());
        assertEquals(200, getAs(path + "?table=0", HEAD).getResponse().getStatus());
        assertEquals(400, getAs(path + "?table=1", HEAD).getResponse().getStatus());   // 후보 수 이상
        assertEquals(400, getAs(path + "?table=-1", HEAD).getResponse().getStatus());
        assertEquals(400, getAs(path + "?table=x", HEAD).getResponse().getStatus());
    }

    /** 디스크 파일 없이 SUBMIT 첨부 행만 넣는다 — 11-29 로 새로 올릴 수는 없지만 1차에 쌓인 행은 남아 있을 수 있다. */
    private long insertSubmitRow(String bid, String name, long keySeed) throws Exception {
        String key = String.format("%032x", keySeed);
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, "SUBMIT", name, "pdf", 10, "0000000000000000000000000000000000000000000000000000000000000000", key, "CHECKED", 1, MEMBER2, Times.nowIso(), 0);
        flushCache();
        return jdbc.queryForObject("SELECT ATTACH_ID FROM BID_PREP_ATTACH WHERE STORE_KEY=?", Long.class, key);
    }

    // upload_kindSubmit_rejected — 11-29: 제출서류는 파일 올리기가 없다. SUBMIT 은 새로 받지 않고, 남은 SUBMIT 행은 확정본이 될 수 없다
    @Test
    public void 제출서류_종류_SUBMIT은_새로_올릴_수_없고_남은_SUBMIT_파일은_확정본이_될_수_없다() throws Exception {
        String bid = opened();
        MvcResult r = upload(bid, MEMBER2, "SUBMIT", "사업자등록증.pdf", pdf("Business registration certificate copy", false));
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("BAD_VALUE", code(json(r)));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
        long id = insertSubmitRow(bid, "옛제출서류.pdf", 0x5a000001L);
        JsonNode list = json(getAs("/bidcases/" + bid + "/prep/attachments", MEMBER2));
        assertEquals(1, list.size());
        assertEquals("SUBMIT", list.get(0).path("task_cd").asText());   // 남은 행은 일반 목록에 그대로 보인다
        assertFalse(list.get(0).path("confirmed").asBoolean());
        MvcResult t3 = mockMvc.perform(as(put("/bidcases/" + bid + "/prep/tasks/T3/confirmed-file")
                .contentType(MediaType.APPLICATION_JSON).content("{\"attach_id\":" + id + "}"), MEMBER2)).andReturn();
        assertEquals(409, t3.getResponse().getStatus());   // SUBMIT 은 T3 확정본이 될 수 없다
        assertEquals("ATTACH_NOT_ELIGIBLE", code(json(t3)));
    }

    // scoring_ignoresSubmitFiles — 최근 SUBMIT 6개가 있어도 예전 T4 평가표를 찾는다(후보는 NOTICE·T4 최근 5개)
    @Test
    public void 제출서류_파일은_선정_평가표_후보에서_빠진다() throws Exception {
        String bid = opened();
        String tc = "<hp:tc><hp:subList><hp:p><hp:run><hp:t>%s</hp:t></hp:run></hp:p></hp:subList></hp:tc>";
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hs:sec xmlns:hs=\"http://www.hancom.co.kr/hwpml/2011/section\" xmlns:hp=\"http://www.hancom.co.kr/hwpml/2011/paragraph\">"
                + "<hp:p><hp:run><hp:tbl><hp:tr>" + String.format(tc, "구분") + String.format(tc, "내용") + "</hp:tr><hp:tr>" + String.format(tc, "기간") + String.format(tc, "4년") + "</hp:tr><hp:tr>"
                + String.format(tc, "비고") + String.format(tc, "없음") + "</hp:tr></hp:tbl></hp:run></hp:p>"
                + "<hp:p><hp:run><hp:tbl><hp:tr>" + String.format(tc, "항   목") + String.format(tc, "세 부 항 목") + String.format(tc, "배 점") + "</hp:tr>"
                + "<hp:tr>" + String.format(tc, "계") + String.format(tc, "") + String.format(tc, "100") + "</hp:tr>"
                + "<hp:tr>" + String.format(tc, "1. 신용도 및 재무구조") + String.format(tc, "가. 신용평가") + String.format(tc, "(5) (15)") + "</hp:tr>"
                + "</hp:tbl></hp:run></hp:p></hs:sec>";
        long t4 = uploaded(bid, MEMBER2, "T4", "공고 붙임.hwpx",
                zip(new String[]{"mimetype", "Contents/section0.xml"}, new String[]{"application/hwp+zip", xml}));
        for (int i = 0; i < 6; i++) {
            insertSubmitRow(bid, "제출" + i + ".pdf", 0x5a000010L + i);   // 올리기 끝점이 없어져 행을 직접 넣는다(디스크 파일 없음)
        }
        JsonNode t = json(getAs("/bidcases/" + bid + "/prep/notice-scoring", MEMBER2));
        assertTrue(t.toString(), t.path("found").asBoolean());
        assertEquals(t4, t.path("attach_id").asLong());
        assertEquals(1, t.path("files").asInt());   // 살펴본 후보는 T4 하나뿐 — SUBMIT 은 세지 않는다
    }

    /** 담당자 변경(사용자 12-08 → 12-22): 목표 건도 같은 팀이면 결재 없이 바로 반영하고 지정된 사람·팀장에게 쪽지. 현재 담당자·영업팀장만. */
    @Test
    public void 같은_팀_담당자_변경은_결재_없이_바로_반영되고_쪽지가_간다() throws Exception {
        String bid = opened();   // 담당자 = 윤서준(MEMBER2)
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        assertEquals(403, postJson(path, DESIGNER, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"인사 이동\"}").getResponse().getStatus());
        assertEquals(404, postJson(path, MEMBER, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"인사 이동\"}").getResponse().getStatus());   // 담당이 아닌 영업팀원 — 건이 없는 것처럼 숨긴다
        assertEquals(400, postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + "}").getResponse().getStatus());   // 사유 필수
        assertEquals(400, postJson(path, MEMBER2, "{\"remove_emp_nos\":" + arr(MEMBER2) + ",\"reason\":\"혼자 빠짐\"}").getResponse().getStatus());   // 한 명은 남아야
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        MvcResult off = postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"함께 맡음\",\"skip_approval\":true}");
        assertEquals(text(off), 403, off.getResponse().getStatus());
        assertEquals("APPROVAL_SKIP_OFF", code(json(off)));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='ASSIGNEE_CHANGE' AND REQUESTER_EMP_NO=? AND STATUS='PENDING'", MEMBER2));
        MvcResult ok = postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"함께 맡음\"}");
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        JsonNode o = json(ok);
        assertEquals("DIRECT", o.path("mode").asText());   // 12-22 — 같은 팀이면 결재 없이 바로
        assertTrue(o.path("can_view").asBoolean());
        assertEquals(0, o.path("req_id").asLong());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='ASSIGNEE_CHANGE' AND REQUESTER_EMP_NO=?", MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGN_LOG WHERE BID_CASE_ID=? AND ACTION_CD='ADD' AND TARGET_EMP_NO=? AND REQ_ID IS NULL AND ACTOR_EMP_NO=?", bid, MEMBER, MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ASSIGNEE_CHANGE' AND OUTCOME='OK' AND TASK_CD='DIRECT_TEAM'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=? AND CONTENT LIKE '[담당자 변경]%'", MEMBER));   // 지정된 사람
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=? AND CONTENT LIKE '[담당자 변경]%'", LEAD));     // 그 팀 영업팀장
        assertEquals(0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=? AND CONTENT LIKE '[담당자 변경]%'", MEMBER2));   // 요청자 본인은 제외
        JsonNode viewer = json(getAs("/bidcases/" + bid + "/prep", MEMBER2)).path("viewer");
        assertEquals("DIRECT", viewer.path("assignee_change_mode").asText());
        assertFalse(viewer.path("assignee_change_skip_available").asBoolean());
        // 이어서 새 담당자가 옛 담당자를 빼는 요청 — 역시 바로 반영되고 한 명 남는다
        MvcResult rm = postJson(path, MEMBER, "{\"remove_emp_nos\":" + arr(MEMBER2) + ",\"reason\":\"업무 조정\"}");
        assertEquals(text(rm), 200, rm.getResponse().getStatus());
        assertEquals("DIRECT", json(rm).path("mode").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=? AND CONTENT LIKE '[담당자 변경]%'", MEMBER2));   // 빠진 사람
        assertEquals(403, upload(bid, MEMBER2, "NOTICE", "a.pdf", pdf("x y z", false)).getResponse().getStatus());   // 빠진 사람은 더 올리지 못한다
    }

    /** 사용자 12-22(A안): 영업팀장이 관련돼도 같은 팀이면 결재 없이 바로 반영한다. */
    @Test
    public void 팀장_자기_추가도_같은_팀이면_바로_반영된다() throws Exception {
        String bid = opened();   // 담당자 = 윤서준(MEMBER2), LEAD 는 담당이 아닌 같은 팀 팀장
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        MvcResult ok = postJson(path, LEAD, "{\"add_emp_nos\":" + arr(LEAD) + ",\"reason\":\"직접 맡음\"}");
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        assertEquals("DIRECT", json(ok).path("mode").asText());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='ASSIGNEE_CHANGE' AND REQUESTER_EMP_NO=?", LEAD));
    }

    /** 사용자 12-22: 다른 팀 담당이 섞인 목표 건은 종전대로 결재형 — 요청 행·결재선이 생기고 viewer 도 APPROVAL. */
    @Test
    public void 다른_팀_담당이_섞인_건의_담당자_변경은_결재형이다() throws Exception {
        String lead2 = "5640327";
        String bid = opened();   // 담당자 = 윤서준(MEMBER2)
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?,?,1,?,?)", bid, lead2, LEAD, Times.nowIso());
        flushCache();
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        MvcResult r = postJson(path, MEMBER2, "{\"remove_emp_nos\":" + arr(lead2) + ",\"reason\":\"다른 팀 정리\"}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("APPROVAL", json(r).path("mode").asText());
        long id = json(r).path("req_id").asLong();
        assertEquals(1, count("SELECT COUNT(*) FROM APPROVAL_STEP WHERE REQ_ID=? AND APPROVER_EMP_NO=?", id, HEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1 AND EMP_NO=?", bid, lead2));   // 승인 전에는 그대로
        assertEquals("APPROVAL", json(getAs("/bidcases/" + bid + "/prep", MEMBER2)).path("viewer").path("assignee_change_mode").asText());
        // 결재 대기 중에는 같은 팀 즉시형이든 아니든 새 요청이 막힌다
        MvcResult again = postJson(path, MEMBER2, "{\"remove_emp_nos\":" + arr(lead2) + ",\"reason\":\"다시\"}");
        assertEquals(text(again), 409, again.getResponse().getStatus());
        assertEquals(200, decide(HEAD, id, "APPROVE").getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1 AND EMP_NO=?", bid, lead2));
    }

    private void logLineChange(String target, String item, String at) {
        jdbc.update("INSERT INTO PERM_CHANGE_LOG (CHANGED_AT, ACTOR_EMP_NO, TARGET_EMP_NO, ITEM, BEFORE_VALUE, AFTER_VALUE) VALUES (?,?,?,?,?,?)",
                at, "8203417", target, item, LEAD, LEAD);
    }

    /** NEXT 232 j(security 12-23): 마지막 담당 변경 뒤 결재선이 바뀐 사람이 끼면 같은 팀이어도 결재형. */
    @Test
    public void 담당_변경_뒤_결재선이_바뀌면_같은_팀이어도_결재형이다() throws Exception {
        String bid = opened();   // 담당자 = 윤서준(MEMBER2)
        logLineChange(MEMBER2, "user:APPROVER", Times.nowIso());
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        MvcResult r = postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"함께 맡음\"}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("APPROVAL", json(r).path("mode").asText());
        assertTrue(json(r).path("req_id").asLong() > 0);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));   // 승인 전에는 그대로
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ASSIGNEE_CHANGE' AND OUTCOME='OK' AND TASK_CD='DIRECT_TEAM'", bid));
        assertEquals("APPROVAL", json(getAs("/bidcases/" + bid + "/prep", MEMBER2)).path("viewer").path("assignee_change_mode").asText());
    }

    /** 변경 기록이 마지막 담당 변경보다 앞서면 그대로 즉시형. */
    @Test
    public void 결재선_변경이_담당_변경보다_오래되면_즉시형이다() throws Exception {
        String bid = opened();
        logLineChange(MEMBER2, "user:APPROVER", "2000-01-01T00:00:00.000000+00:00");
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        MvcResult r = postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"함께 맡음\"}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("DIRECT", json(r).path("mode").asText());
    }

    /** 체인 중간 사람(P2)의 변경 기록도 잡는다. */
    @Test
    public void 결재_체인_중간_사람의_변경_기록도_결재형으로_보낸다() throws Exception {
        String bid = opened();
        logLineChange(LEAD, "user:ROLE", Times.nowIso());   // 체인 끝 영업팀장의 역할 변경 기록
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        MvcResult r = postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"함께 맡음\"}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("APPROVAL", json(r).path("mode").asText());
    }

    /** 시각 표기가 다른(+09:00) 기준 시각도 UTC 로 바꿔 비교한다 — 문자열 비교로 즉시형으로 새지 않는다. */
    @Test
    public void 기준_시각_표기가_달라도_UTC로_맞춰_비교한다() throws Exception {
        String bid = opened();
        // 담당 변경 시각을 +09:00 표기(실제 순간: 2026-12-23T00:00Z)로, 결재선 변경 기록을 그 1시간 뒤 UTC 로 둔다
        jdbc.update("UPDATE BID_ASSIGN_CASE SET UPDATED_AT=? WHERE BID_CASE_ID=?", "2026-12-23T09:00:00+09:00", bid);
        logLineChange(MEMBER2, "user:APPROVER", "2026-12-23T01:00:00.000000+00:00");
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        MvcResult r = postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"함께 맡음\"}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals("APPROVAL", json(r).path("mode").asText());
    }

    /** 사용자 12-22: 같은 팀 즉시형도 결과 인원(1~10명)·이미 담당·다른 팀 추가 검사는 그대로다. */
    @Test
    public void 같은_팀_즉시_변경도_인원_중복_다른_팀_검사를_지난다() throws Exception {
        String bid = opened();   // 담당자 = 윤서준(MEMBER2) 한 명
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        assertEquals(400, postJson(path, MEMBER2, "{\"remove_emp_nos\":" + arr(MEMBER2) + ",\"reason\":\"혼자 빠짐\"}").getResponse().getStatus());   // 결과 0명
        assertEquals(200, postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"함께 맡음\"}").getResponse().getStatus());
        MvcResult dup = postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"다시 추가\"}");
        assertEquals(text(dup), 400, dup.getResponse().getStatus());   // 이미 담당자
        assertEquals(2, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        MvcResult other = postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr("5640327") + ",\"reason\":\"다른 팀\"}");
        assertEquals(text(other), 400, other.getResponse().getStatus());
        assertEquals("ASSIGNEE_OTHER_TEAM", code(json(other)));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ASSIGNEE_CHANGE' AND OUTCOME='OK'", bid));   // 성공 줄은 1건뿐
    }

    /** security 재검토(cb705c6e) 권고 + 12-08: 팀장이 자기 추가 + 전원 해제를 시연 건너뛰기로 해도 이력이 결재 번호·결재자와 남는다(12-11 — 쪽지도 실제 승인과 같다). */
    @Test
    public void 팀장이_자기_추가와_전원_해제를_건너뛰기로_하면_이력이_결재_번호와_남는다() throws Exception {
        String bid = opened();   // 담당자 = 윤서준(MEMBER2) 한 명, LEAD 는 담당이 아닌 같은 팀 팀장
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        settings.setApprovalSkip(true);
        int notes0 = count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림'");
        int head0 = count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=?", HEAD);
        MvcResult ok = postJson(path, LEAD, "{\"add_emp_nos\":" + arr(LEAD) + ",\"remove_emp_nos\":" + arr(MEMBER2) + ",\"reason\":\"팀장이 직접 맡음\",\"skip_approval\":true}");
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        JsonNode o = json(ok);
        assertEquals("DIRECT", o.path("mode").asText());   // 12-22 — 같은 팀이면 skip 값을 무시하고 바로 반영
        assertEquals(1, o.path("assignee_count").asInt());
        assertTrue(o.path("can_view").asBoolean());
        assertEquals(0, o.path("req_id").asLong());
        assertEquals(1, o.path("added_count").asInt());
        assertEquals(1, o.path("removed_count").asInt());
        assertEquals(0, count("SELECT COUNT(*) FROM APPROVAL_REQUEST WHERE REQ_TYPE='ASSIGNEE_CHANGE' AND REQUESTER_EMP_NO=?", LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1 AND EMP_NO=?", bid, LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGN_LOG WHERE BID_CASE_ID=? AND ACTION_CD='RELEASE' AND TARGET_EMP_NO=? AND REQ_ID IS NULL AND ACTOR_EMP_NO=?", bid, MEMBER2, LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGN_LOG WHERE BID_CASE_ID=? AND ACTION_CD='ADD' AND TARGET_EMP_NO=? AND REQ_ID IS NULL AND ACTOR_EMP_NO=?", bid, LEAD, LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ASSIGNEE_CHANGE' AND OUTCOME='OK' AND TASK_CD='DIRECT_TEAM'", bid));
        // 쪽지: 빠진 MEMBER2 에게만 1통(요청자 LEAD 는 자기 팀장이자 요청자라 제외), 영업부장에게는 없다
        assertEquals(notes0 + 1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림'"));
        assertEquals(1, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=? AND CONTENT LIKE '[담당자 변경]%'", MEMBER2));
        assertEquals(head0, count("SELECT COUNT(*) FROM NOTIFICATIONS WHERE KIND='사전준비알림' AND RECIPIENT=?", HEAD));
    }

    /** 사용자 12-22: 같은 팀에 결재 대기 중인 옛 담당자 변경이 있으면 즉시형도 409 이고 담당은 그대로(같은 건 두 요청 방지). */
    @Test
    public void 결재_대기_중인_변경이_있으면_같은_팀_즉시_변경도_409다() throws Exception {
        String lead2 = "5640327";
        String bid = opened();
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?,?,1,?,?)", bid, lead2, LEAD, Times.nowIso());
        flushCache();
        assertEquals(200, postJson(path, MEMBER2, "{\"remove_emp_nos\":" + arr(lead2) + ",\"reason\":\"결재 요청\"}").getResponse().getStatus());   // 결재형 PENDING 1건
        jdbc.update("UPDATE BID_ASSIGNMENT SET ACTIVE_YN=0 WHERE BID_CASE_ID=? AND EMP_NO=?", bid, lead2);   // 담당을 다시 한 팀으로 돌려 즉시형 판정이 서게 한다
        flushCache();
        MvcResult r = postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"함께 맡음\"}");
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
    }

    /** security 재검토(cb705c6e) 권고 + 사용자 11-27: 다른 팀 영업팀장(11부부장 5640327, 이 건 담당자의 결재선 밖)의 자기 추가는 404(열람부터 없다, canSee 가 403 보다 먼저)이고 담당은 그대로. */
    @Test
    public void 다른_팀_팀장의_자기_추가는_404_존재_은닉() throws Exception {
        String lead2 = "5640327";
        String bid = opened();   // 담당자 = 윤서준(MEMBER2), 팀장 = 2과장(LEAD)
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        MvcResult r = postJson(path, lead2, "{\"add_emp_nos\":" + arr(lead2) + ",\"reason\":\"다른 팀 팀장\"}");
        assertEquals(text(r), 404, r.getResponse().getStatus());   // 11-27: 다른 팀 건은 열람부터 없다
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1 AND EMP_NO=?", bid, lead2));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ASSIGNEE_CHANGE' AND OUTCOME='OK'", bid));
    }

    /** N3(사용자 11-27 '다른 팀 사람을 담당자로 지정하는 건 막아'): 추가 대상은 지금 담당들의 팀 안에서만 — 밖이면 400 ASSIGNEE_OTHER_TEAM, 이미 섞인 건에서 빼기는 막지 않는다. */
    @Test
    public void 담당자_추가는_지금_담당들의_팀_밖이면_400이고_빼기는_막지_않는다() throws Exception {
        String lead2 = "5640327";
        String bid = opened();   // 담당자 = 윤서준(MEMBER2), 팀 = LEAD
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        MvcResult r = postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(lead2) + ",\"reason\":\"다른 팀 팀장 추가\"}");
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("ASSIGNEE_OTHER_TEAM", code(json(r)));
        assertFalse(text(r), text(r).contains(lead2));   // 오류에 사번을 싣지 않는다
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ASSIGNEE_CHANGE' AND OUTCOME='OK'", bid));
        // 이미 다른 팀 사람이 담당으로 섞인 건(옛 자료) — 그 사람을 빼는 변경은 허용
        jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?,?,1,?,?)", bid, lead2, LEAD, Times.nowIso());
        flushCache();
        settings.setApprovalSkip(true);
        MvcResult rm = postJson(path, MEMBER2, "{\"remove_emp_nos\":" + arr(lead2) + ",\"reason\":\"다른 팀 정리\",\"skip_approval\":true}");
        assertEquals(text(rm), 200, rm.getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1 AND EMP_NO=?", bid, lead2));
    }

    /** security 하-3(사용자 11-27): 다른 팀 팀장의 첨부 삭제는 404(없는 건과 같은 응답) — 건이 있다는 것도 알리지 않는다. 같은 팀 팀장은 200. */
    @Test
    public void 다른_팀_팀장의_첨부_삭제는_404이고_첨부는_그대로다() throws Exception {
        String lead2 = "5640327";
        String bid = opened();
        long a1 = uploaded(bid, MEMBER2, "T4", "붙임1.pdf", pdf("First attached document pages", false));
        String base = "/bidcases/" + bid + "/prep/attachments/";
        MvcResult other = postJson(base + a1 + "/void", lead2, "{\"reason\":\"다른 팀 정리\"}");
        assertEquals(text(other), 404, other.getResponse().getStatus());
        assertEquals(1, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", a1));
        MvcResult none = postJson("/bidcases/no-such-case/prep/attachments/" + a1 + "/void", lead2, "{\"reason\":\"다른 팀 정리\"}");
        assertEquals(404, none.getResponse().getStatus());
        assertEquals(text(none), text(other));   // 없는 건과 같은 응답 바이트
        assertEquals(200, postJson(base + a1 + "/void", LEAD, "{\"reason\":\"같은 팀 정리\"}").getResponse().getStatus());
        assertEquals(0, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", a1));
    }

    @Test
    public void 업로드_입력_검사_과제_코드_파일_없음_이름() throws Exception {
        String bid = opened();
        byte[] sheet = xlsx("x");
        assertEquals(400, upload(bid, MEMBER2, "T1", "a.xlsx", sheet).getResponse().getStatus());   // T3·T4 만
        assertEquals(400, upload(bid, MEMBER2, null, "a.xlsx", sheet).getResponse().getStatus());
        assertEquals(400, upload(bid, MEMBER2, "T3", ".hidden.xlsx", sheet).getResponse().getStatus());
        assertEquals(400, upload(bid, MEMBER2, "T3", "긴이름" + new String(new char[201]).replace('\0', 'a') + ".xlsx", sheet).getResponse().getStatus());
        MvcResult noFile = mockMvc.perform(as(multipart("/bidcases/" + bid + "/prep/attachments").param("task_cd", "T3"), MEMBER2)).andReturn();
        assertEquals(400, noFile.getResponse().getStatus());
        // 경로 부분은 떼고 이름만 남긴다
        long id = uploaded(bid, MEMBER2, "T3", "C:\\폴더\\..\\내표.xlsx", sheet);
        assertEquals("내표.xlsx", jdbc.queryForObject("SELECT ORIG_NAME FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 건당_50개를_넘으면_409_ATTACH_LIMIT() throws Exception {
        String bid = opened();
        for (int i = 0; i < 50; i++) {
            jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                            + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                    bid, "T4", "가상" + i + ".pdf", "pdf", 10, "0000000000000000000000000000000000000000000000000000000000000000",
                    String.format("%032x", i + 1), "CHECKED", i % 2, MEMBER2, Times.nowIso(), 0);   // 무효 처리된 것도 센다
        }
        flushCache();
        MvcResult r = upload(bid, MEMBER2, "T3", "a.xlsx", xlsx("x"));
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("ATTACH_LIMIT", code(json(r)));
        assertEquals(50, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 건당_합계_300MB를_넘으면_409() throws Exception {
        String bid = opened();
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, "T4", "큰파일.pdf", "pdf", 300L * 1024 * 1024, "0000000000000000000000000000000000000000000000000000000000000000",
                String.format("%032x", 999), "CHECKED", 1, MEMBER2, Times.nowIso(), 0);
        flushCache();
        MvcResult r = upload(bid, MEMBER2, "T3", "a.xlsx", xlsx("x"));
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("ATTACH_LIMIT", code(json(r)));
    }

    // ── 권한·감사·내려받기 ───────────────────────────────────────────

    @Test
    public void 비담당은_업로드_403_내려받기와_목록은_404이고_감사가_남는다() throws Exception {
        String bid = opened();
        byte[] sheet = xlsx("비공개 분석");
        long id = uploaded(bid, MEMBER2, "T3", "분석.xlsx", sheet);

        MvcResult up = upload(bid, MEMBER, "T3", "x.xlsx", sheet);   // 담당이 아닌 영업팀원
        assertEquals(403, up.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTOR_EMP_NO=? AND ACTION_CD='ATTACH_UPLOAD' AND OUTCOME='DENIED'", bid, MEMBER));
        assertEquals(403, upload(bid, HEAD, "T3", "x.xlsx", sheet).getResponse().getStatus());   // 영업부장은 읽기 전용
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));

        MvcResult hidden = getAs(contentPath(bid, id), MEMBER);
        MvcResult none = getAs(contentPath("no-such-case", id), MEMBER);
        assertEquals(404, hidden.getResponse().getStatus());
        assertEquals(404, none.getResponse().getStatus());
        assertEquals(text(none), text(hidden));   // 없는 건과 같은 응답 바이트
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTOR_EMP_NO=? AND ACTION_CD='ATTACH_DOWNLOAD' AND OUTCOME='HIDDEN' AND ATTACH_ID=?", bid, MEMBER, id));
        assertEquals(404, getAs(contentPath(bid, id), DESIGNER).getResponse().getStatus());
        // 영업팀장은 담당이 아니어도 목록·내려받기 200, 쓰기(업로드·체크)는 403(사용자 결정 2026-11-11)
        assertEquals(200, getAs(contentPath(bid, id), LEAD).getResponse().getStatus());
        assertEquals(200, getAs("/bidcases/" + bid + "/prep/attachments", LEAD).getResponse().getStatus());
        assertEquals(403, upload(bid, LEAD, "T3", "x.xlsx", sheet).getResponse().getStatus());
        assertEquals(403, postJson("/bidcases/" + bid + "/prep/tasks/T1/check", LEAD, "").getResponse().getStatus());
        assertEquals(404, getAs("/bidcases/" + bid + "/prep/attachments", MEMBER).getResponse().getStatus());
        assertEquals(401, getAs(contentPath(bid, id), null).getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTOR_EMP_NO=? AND ACTION_CD='ATTACH_LIST' AND OUTCOME='HIDDEN'", bid, MEMBER));
    }

    @Test
    public void 영업부장과_담당자는_내려받기_200이고_no_store_헤더와_감사_기록이_있다() throws Exception {
        String bid = opened();
        byte[] sheet = xlsx("수익성 분석 가상 값 200");
        long id = uploaded(bid, MEMBER2, "T3", "수익성 분석표 2차.xlsx", sheet);
        for (String emp : new String[]{HEAD, MEMBER2}) {
            MvcResult r = getAs(contentPath(bid, id), emp);
            assertEquals(200, r.getResponse().getStatus());
            assertArrayEquals(sheet, r.getResponse().getContentAsByteArray());
            assertEquals("no-store", r.getResponse().getHeader("Cache-Control"));
            assertEquals("application/octet-stream", r.getResponse().getContentType());
            String cd = r.getResponse().getHeader("Content-Disposition");
            assertNotNull(cd);
            assertTrue(cd, cd.startsWith("attachment; filename*=UTF-8''"));
            assertTrue(cd, cd.contains(URLEncoder.encode("수익성", "UTF-8")));
            assertTrue(cd, cd.contains("%20"));   // 공백
            assertFalse(cd, cd.contains("수익성"));   // 원문 한글이 헤더에 그대로 나가지 않는다
            assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTOR_EMP_NO=? AND ACTION_CD='ATTACH_DOWNLOAD' AND OUTCOME='OK' AND ATTACH_ID=?", bid, emp, id));
        }
        // 숫자가 아닌 번호·없는 번호는 담당자에게도 404, 감사에는 번호 없이 HIDDEN
        assertEquals(404, getAs(contentPath(bid, "abc"), MEMBER2).getResponse().getStatus());
        assertEquals(404, getAs(contentPath(bid, id + 1000), MEMBER2).getResponse().getStatus());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTOR_EMP_NO=? AND ACTION_CD='ATTACH_DOWNLOAD' AND OUTCOME='HIDDEN'", bid, MEMBER2));
    }

    @Test
    public void 디스크_파일이_바뀌면_내려받기는_500이고_내용을_내보내지_않는다() throws Exception {
        String bid = opened();
        long id = uploaded(bid, MEMBER2, "T3", "분석.xlsx", xlsx("원본"));
        String key = jdbc.queryForObject("SELECT STORE_KEY FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id);
        Files.write(Paths.get("target/prep-attach-test").toAbsolutePath().resolve(key), "tampered".getBytes(StandardCharsets.UTF_8));
        MvcResult r = getAs(contentPath(bid, id), HEAD);
        assertEquals(500, r.getResponse().getStatus());
        assertFalse(text(r), text(r).contains("tampered"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ATTACH_DOWNLOAD' AND OUTCOME='ERROR'", bid));
    }

    // ── T3 확정본 지정·해제·무효 처리 ────────────────────────────────

    @Test
    public void 확정본_지정이면_T3가_완료되고_무효_처리는_409이며_해제하면_미완료로_돌아온다() throws Exception {
        String bid = opened();
        byte[] sheet = xlsx("수익성 분석 확정본");
        long id = uploaded(bid, MEMBER2, "T3", "확정본.xlsx", sheet);
        long t4 = uploaded(bid, MEMBER2, "T4", "붙임.pdf", pdf("Attached pages for the proposal", false));
        String path = "/bidcases/" + bid + "/prep/tasks/T3/confirmed-file";

        JsonNode before = json(getAs("/bidcases/" + bid + "/prep", MEMBER2));
        assertEquals("TODO", task(before, "T3").path("state").asText());

        // 지정 권한·대상 검사
        assertEquals(403, mockMvc.perform(as(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"attach_id\":" + id + "}"), MEMBER))
                .andReturn().getResponse().getStatus());
        assertEquals(403, mockMvc.perform(as(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"attach_id\":" + id + "}"), HEAD))
                .andReturn().getResponse().getStatus());
        MvcResult wrongTask = mockMvc.perform(as(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"attach_id\":" + t4 + "}"), MEMBER2)).andReturn();
        assertEquals(409, wrongTask.getResponse().getStatus());
        assertEquals("ATTACH_NOT_ELIGIBLE", code(json(wrongTask)));
        assertEquals(409, mockMvc.perform(as(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"attach_id\":" + (id + 5000) + "}"), MEMBER2))
                .andReturn().getResponse().getStatus());
        assertEquals(400, mockMvc.perform(as(put(path).contentType(MediaType.APPLICATION_JSON).content("{}"), MEMBER2))
                .andReturn().getResponse().getStatus());

        MvcResult set = mockMvc.perform(as(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"attach_id\":" + id + "}"), MEMBER2)).andReturn();
        assertEquals(text(set), 200, set.getResponse().getStatus());
        JsonNode t3 = task(json(set), "T3");
        assertEquals("DONE", t3.path("state").asText());   // 확정본 지정 = T3 완료
        assertEquals(id, t3.path("confirmed_attach_id").asLong());
        assertTrue(t3.path("done_by").isNull());           // 시스템 판정
        assertEquals("TODO", task(json(set), "T5").path("state").asText());   // 선행 T3 이 끝나 T5 가 열린다
        assertEquals(64, jdbc.queryForObject("SELECT REF_SHA256 FROM BID_PREP_TASK WHERE BID_CASE_ID=? AND TASK_CD='T3'", String.class, bid).length());
        assertEquals(jdbc.queryForObject("SELECT SHA256 FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id),
                jdbc.queryForObject("SELECT REF_SHA256 FROM BID_PREP_TASK WHERE BID_CASE_ID=? AND TASK_CD='T3'", String.class, bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='T3_SET' AND ATTACH_ID=? AND FROM_ATTACH_ID IS NULL", bid, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='AUTO_DONE' AND TASK_CD='T3'", bid));
        assertTrue(json(getAs("/bidcases/" + bid + "/prep/attachments", HEAD)).get(0).path("confirmed").asBoolean());

        // 확정본은 무효 처리할 수 없다
        MvcResult inUse = postJson("/bidcases/" + bid + "/prep/attachments/" + id + "/void", MEMBER2, "{\"reason\":\"잘못 올림\"}");
        assertEquals(409, inUse.getResponse().getStatus());
        assertEquals("ATTACH_IN_USE", code(json(inUse)));
        assertEquals(1, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id));

        // 해제하면 T3 는 미완료
        MvcResult clear = mockMvc.perform(as(delete(path), MEMBER2)).andReturn();
        assertEquals(text(clear), 200, clear.getResponse().getStatus());
        assertEquals("TODO", task(json(clear), "T3").path("state").asText());
        assertTrue(task(json(clear), "T3").path("confirmed_attach_id").isNull());
        assertEquals(0, count("SELECT DONE_YN FROM BID_PREP_TASK WHERE BID_CASE_ID=? AND TASK_CD='T3'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='T3_CLEAR' AND FROM_ATTACH_ID=?", bid, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='AUTO_UNDONE' AND TASK_CD='T3'", bid));
        assertEquals(409, mockMvc.perform(as(delete(path), MEMBER2)).andReturn().getResponse().getStatus());   // 이미 해제됨

        // 해제된 뒤에는 무효 처리 가능(올린 사람만), 무효가 된 첨부는 다시 지정할 수 없다
        assertEquals(403, postJson("/bidcases/" + bid + "/prep/attachments/" + id + "/void", MEMBER, "{\"reason\":\"x\"}").getResponse().getStatus());
        assertEquals(400, postJson("/bidcases/" + bid + "/prep/attachments/" + id + "/void", MEMBER2, "{\"reason\":\"" + repeat("가", 201) + "\"}").getResponse().getStatus());   // 201자 거부 유지
        assertEquals(422, postJson("/bidcases/" + bid + "/prep/attachments/" + id + "/void", MEMBER2, "{\"reason\":\"연락처 010-1234-5678\"}").getResponse().getStatus());
        assertEquals(1, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id));   // 거부된 요청은 삭제하지 않았다
        MvcResult voided = postJson("/bidcases/" + bid + "/prep/attachments/" + id + "/void", MEMBER2, "{\"reason\":\"잘못 올림\"}");
        assertEquals(text(voided), 200, voided.getResponse().getStatus());
        assertEquals(0, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id));
        assertEquals(MEMBER2, jdbc.queryForObject("SELECT VOIDED_BY FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_VOID' AND ATTACH_ID=?", bid, id));
        assertEquals(409, postJson("/bidcases/" + bid + "/prep/attachments/" + id + "/void", MEMBER2, "{\"reason\":\"또\"}").getResponse().getStatus());
        MvcResult reuse = mockMvc.perform(as(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"attach_id\":" + id + "}"), MEMBER2)).andReturn();
        assertEquals(409, reuse.getResponse().getStatus());
        assertEquals("ATTACH_NOT_ELIGIBLE", code(json(reuse)));
        // 원본은 남는다 — 무효 처리된 파일도 내려받을 수 있다(물리 삭제 없음)
        assertArrayEquals(sheet, getAs(contentPath(bid, id), HEAD).getResponse().getContentAsByteArray());
        assertFalse(json(getAs("/bidcases/" + bid + "/prep/attachments", HEAD)).get(0).path("valid").asBoolean());
        // 지정·해제·무효 처리 모두 감사 표에 첨부 번호와 함께 남았다
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='T3_SET' AND OUTCOME='OK' AND ATTACH_ID=?", bid, id));
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ATTACH_VOID' AND OUTCOME='BLOCKED' AND ATTACH_ID=?", bid, id));   // 확정본 거부 + 이미 무효
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='ATTACH_VOID' AND OUTCOME='OK' AND ATTACH_ID=?", bid, id));
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append(s);
        }
        return b.toString();
    }

    @Test
    public void 사유_없이_삭제해도_200이고_이력_사유는_사유_없음이다() throws Exception {
        String bid = opened();
        String base = "/bidcases/" + bid + "/prep/attachments/";
        long a1 = uploaded(bid, MEMBER2, "T4", "붙임1.pdf", pdf("First attached document pages", false));
        long a2 = uploaded(bid, MEMBER2, "T4", "붙임2.pdf", pdf("Second attached document pages", false));
        long a3 = uploaded(bid, MEMBER2, "T4", "붙임3.pdf", pdf("Third attached document pages", false));

        MvcResult empty = postJson(base + a1 + "/void", MEMBER2, "{\"reason\":\"\"}");
        assertEquals(text(empty), 200, empty.getResponse().getStatus());
        MvcResult blank = postJson(base + a2 + "/void", MEMBER2, "{\"reason\":\"   \"}");
        assertEquals(text(blank), 200, blank.getResponse().getStatus());
        MvcResult noKey = postJson(base + a3 + "/void", MEMBER2, "{}");
        assertEquals(text(noKey), 200, noKey.getResponse().getStatus());
        for (long id : new long[]{a1, a2, a3}) {
            assertEquals(0, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id));
            assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_VOID' AND ATTACH_ID=? AND REASON='(사유 없음)'", bid, id));
        }
    }

    @Test
    public void 본문이_아예_없는_삭제도_200이고_이력_사유는_사유_없음이다() throws Exception {
        String bid = opened();
        long id = uploaded(bid, MEMBER2, "T4", "붙임1.pdf", pdf("First attached document pages", false));
        MvcResult r = mockMvc.perform(as(post("/bidcases/" + bid + "/prep/attachments/" + id + "/void"), MEMBER2)).andReturn();   // 본문·Content-Type 없음
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(0, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_VOID' AND ATTACH_ID=? AND REASON='(사유 없음)'", bid, id));
    }

    @Test
    public void 정확히_200자_사유로_삭제하면_200이고_그대로_저장된다() throws Exception {
        String bid = opened();
        long id = uploaded(bid, MEMBER2, "T4", "붙임1.pdf", pdf("First attached document pages", false));
        String reason = repeat("가", 200);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/attachments/" + id + "/void", MEMBER2, "{\"reason\":\"" + reason + "\"}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(0, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_VOID' AND ATTACH_ID=? AND REASON=?", bid, id, reason));
    }

    @Test
    public void 삭제_권한이_없으면_403_메시지는_삭제로_안내하고_무효라는_말은_없다() throws Exception {
        String bid = opened();
        long id = uploaded(bid, MEMBER2, "T4", "붙임1.pdf", pdf("First attached document pages", false));
        MvcResult r = postJson("/bidcases/" + bid + "/prep/attachments/" + id + "/void", MEMBER, "{}");   // 담당 아닌 영업팀원
        assertEquals(403, r.getResponse().getStatus());
        String body = text(r);
        assertTrue(body, body.contains("삭제"));
        assertFalse(body, body.contains("무효"));
        assertEquals(1, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id));
    }

    /** 4단계 [다음] 창의 [지정하고 넘어가기] — 감사 버튼은 prep_detail/next_t3_set. 다른 화면 짝·허용 밖 id 는 UNKNOWN·ui_valid=0. */
    @Test
    public void 확정본_지정_감사에_next_t3_set_버튼이_그대로_남는다() throws Exception {
        String bid = opened();
        long id = uploaded(bid, MEMBER2, "T3", "확정본.xlsx", xlsx("분석"));
        String path = "/bidcases/" + bid + "/prep/tasks/T3/confirmed-file";
        String body = "{\"attach_id\":" + id + "}";
        String[][] cases = {{"prep_detail", "next_t3_set"}, {"prep_list", "next_t3_set"}, {"prep_detail", "bogus_btn"}, {"prep_detail", "t3_set"}};
        for (String[] c : cases) {
            MvcResult set = mockMvc.perform(as(put(path).contentType(MediaType.APPLICATION_JSON).content(body)
                    .header("X-Screen-Id", c[0]).header("X-Button-Id", c[1]), MEMBER2)).andReturn();
            assertEquals(text(set), 200, set.getResponse().getStatus());
            MvcResult clear = mockMvc.perform(as(delete(path), MEMBER2)).andReturn();
            assertEquals(text(clear), 200, clear.getResponse().getStatus());
        }
        String q = "SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='T3_SET' AND OUTCOME='OK'"
                + " AND SCREEN_ID=? AND BUTTON_ID=? AND UI_VALID=? AND ATTACH_ID=?";
        assertEquals(1, count(q, bid, "prep_detail", "next_t3_set", 1, id));
        assertEquals(1, count(q, bid, "prep_list", "UNKNOWN", 0, id));      // next_t3_set 은 prep_detail 에서만 유효
        assertEquals(1, count(q, bid, "prep_detail", "UNKNOWN", 0, id));    // 허용 목록 밖 id 는 원문을 저장하지 않는다
        assertEquals(1, count(q, bid, "prep_detail", "t3_set", 1, id));     // 기존 동작 유지
    }

    @Test
    public void 확정본_첨부가_나중에_무효가_되면_T3는_읽을_때_자동_미완료() throws Exception {
        String bid = opened();
        long id = uploaded(bid, MEMBER2, "T3", "확정본.xlsx", xlsx("분석"));
        MvcResult set = mockMvc.perform(as(put("/bidcases/" + bid + "/prep/tasks/T3/confirmed-file")
                .contentType(MediaType.APPLICATION_JSON).content("{\"attach_id\":" + id + "}"), MEMBER2)).andReturn();
        assertEquals(200, set.getResponse().getStatus());
        jdbc.update("UPDATE BID_PREP_ATTACH SET VALID_YN = 0, VOIDED_BY = ?, VOIDED_AT = ? WHERE ATTACH_ID = ?", MEMBER2, Times.nowIso(), id);
        flushCache();
        JsonNode v = json(getAs("/bidcases/" + bid + "/prep", MEMBER2));
        assertEquals("TODO", task(v, "T3").path("state").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='AUTO_UNDONE' AND TASK_CD='T3'", bid));
    }

    @Test
    public void 개설_전에는_담당자가_없어_확정본_지정과_업로드는_403() throws Exception {
        String bid = confirm(MEMBER, INST);   // 개설 전 — 담당자도 과제 행도 없다
        assertEquals(403, mockMvc.perform(as(put("/bidcases/" + bid + "/prep/tasks/T3/confirmed-file")
                .contentType(MediaType.APPLICATION_JSON).content("{\"attach_id\":1}"), MEMBER2)).andReturn().getResponse().getStatus());
        assertEquals(403, upload(bid, MEMBER2, "T3", "a.xlsx", xlsx("x")).getResponse().getStatus());
    }

    @Test
    public void 무효_처리는_올린_담당자나_영업팀장이_하고_다른_담당자와_비담당_팀원은_403_확정본은_팀장도_409() throws Exception {   // 사용자 결정 2026-11-11
        String bid = confirm(MEMBER, INST);
        long open = openReq(bid, MEMBER, MEMBER2, M3);
        assertEquals(200, decide(LEAD, open, "APPROVE").getResponse().getStatus());
        long a1 = uploaded(bid, MEMBER2, "T4", "붙임1.pdf", pdf("First attached document pages", false));
        long a2 = uploaded(bid, MEMBER2, "T4", "붙임2.pdf", pdf("Second attached document pages", false));
        long t3 = uploaded(bid, MEMBER2, "T3", "확정본.xlsx", xlsx("분석"));
        String base = "/bidcases/" + bid + "/prep/attachments/";

        assertEquals(403, postJson(base + a1 + "/void", MEMBER, "{\"reason\":\"정리\"}").getResponse().getStatus());   // 담당 아닌 영업팀원
        assertEquals(403, postJson(base + a1 + "/void", M3, "{\"reason\":\"정리\"}").getResponse().getStatus());       // 담당자지만 올린 사람이 아님
        assertEquals(403, postJson(base + a1 + "/void", HEAD, "{\"reason\":\"정리\"}").getResponse().getStatus());     // 영업부장은 읽기 전용
        assertEquals(1, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", a1));

        MvcResult byLead = postJson(base + a1 + "/void", LEAD, "{\"reason\":\"중복 자료 정리\"}");   // 영업팀장(담당 아님)
        assertEquals(text(byLead), 200, byLead.getResponse().getStatus());
        assertEquals(0, count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", a1));
        assertEquals(LEAD, jdbc.queryForObject("SELECT VOIDED_BY FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, a1));
        MvcResult byUploader = postJson(base + a2 + "/void", MEMBER2, "{\"reason\":\"잘못 올림\"}");   // 올린 담당자
        assertEquals(text(byUploader), 200, byUploader.getResponse().getStatus());

        MvcResult set = mockMvc.perform(as(put("/bidcases/" + bid + "/prep/tasks/T3/confirmed-file")
                .contentType(MediaType.APPLICATION_JSON).content("{\"attach_id\":" + t3 + "}"), MEMBER2)).andReturn();
        assertEquals(200, set.getResponse().getStatus());
        MvcResult inUse = postJson(base + t3 + "/void", LEAD, "{\"reason\":\"교체\"}");
        assertEquals(409, inUse.getResponse().getStatus());
        assertEquals("ATTACH_IN_USE", code(json(inUse)));
    }

    // ── N1 ───────────────────────────────────────────────────────────

    @Test
    public void 중단은_담당자를_한_문장으로_전부_해제하고_중단된_건의_담당자_변경_승인은_409_PREP_CANCELLED() throws Exception {
        String bid = confirm(MEMBER, INST);
        long open = openReq(bid, MEMBER, MEMBER2, M3);
        assertEquals(200, decide(LEAD, open, "APPROVE").getResponse().getStatus());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));

        // 담당자 변경 신청(영업팀장 상신 → 영업부장 결재)이 대기 중일 때 중단된다
        MvcResult change = postJson("/approval-requests/assignee-change", LEAD,
                "{\"bid_case_id\":\"" + bid + "\",\"add_emp_nos\":" + arr(MEMBER) + ",\"remove_emp_nos\":[],\"reason\":\"인력 조정\"}");
        assertEquals(text(change), 201, change.getResponse().getStatus());
        long changeReq = json(change).path("req_id").asLong();

        MvcResult abort = postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"미참여 결정\"}");
        assertEquals(text(abort), 200, abort.getResponse().getStatus());
        assertEquals("CANCELLED", state(bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        assertEquals(2, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=0 AND RELEASED_BY=?", bid, LEAD));
        assertEquals(2, count("SELECT COUNT(*) FROM BID_ASSIGN_LOG WHERE BID_CASE_ID=? AND ACTION_CD='RELEASE' AND ACTOR_EMP_NO=? AND REASON='중단으로 담당 해제'", bid, LEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGN_LOG WHERE BID_CASE_ID=? AND ACTION_CD='RELEASE' AND TARGET_EMP_NO=?", bid, MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_ASSIGN_LOG WHERE BID_CASE_ID=? AND ACTION_CD='RELEASE' AND TARGET_EMP_NO=?", bid, M3));

        // 그 뒤의 변경 승인은 승인째 거부된다 — 배정이 다시 생기지 않는다
        MvcResult approve = decide(HEAD, changeReq, "APPROVE");
        assertEquals(text(approve), 409, approve.getResponse().getStatus());
        assertEquals("PREP_CANCELLED", code(json(approve)));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND ACTIVE_YN=1", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_ASSIGNMENT WHERE BID_CASE_ID=? AND EMP_NO=?", bid, MEMBER));
    }
}
