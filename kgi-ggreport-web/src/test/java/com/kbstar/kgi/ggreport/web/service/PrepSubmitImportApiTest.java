package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 133 2차 ③ 제출서류 '공고에서 가져오기'(083) — 권한 순서(404→403→409→400)·가져오기 흐름·base_run_id 겹침·BUSY·결과 코드·원문 줄·감사·이력.
 * 공고(NOTICE)는 합성 hwpx·pdf 를 올리기 끝점으로 올린다(디스크 파일 포함). 시험 자료는 모양만 본뜬 합성 글이다 — 견본 원문 없음.
 * 시험 트랜잭션이 하나라 서비스가 던진 오류 앞에서 쓴 행은 롤백되지 않는다 — 실패 케이스는 그 앞에서 쓴 것이 없는 순서로만 단언한다.
 * JdbcTemplate 으로 값을 바꾼 뒤에는 MyBatis 1차 캐시를 비운다(flushCache). ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙이지 사칭 방지가 아니다.
 * 개인정보 재검사(저장 직전 fail-closed)는 SubmitDocRulesTest 가 고정한다(올리기 검사가 번호가 든 파일을 막아 여기서는 끝에서 끝까지 만들 수 없다).
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepSubmitImportApiTest {

    private static final String LEAD = "5047192";
    private static final String LEAD2 = "5640327";
    private static final String HEAD = "2674805";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String INST = "nowon";
    private static final String INST2 = "dobong";
    private static final ObjectMapper OM = new ObjectMapper();

    /** 사학형을 본뜬 합성 줄 — 서류 9개, 안내 2개(참조 1·주의 1). */
    private static final String[] NOTICE_LINES = {
            "□ 제출서류(입찰공고문 참조)",
            "○ 사업자등록증 사본 1부",
            "○ 법인등기부등본 1부(법인인 경우)",
            "○ 제안서 및 PT자료: 전체본 및 요약본 각 12부, USB 1부",
            "○ 인감증명서 1부 [서식 3호]",
            "○ 위임장 1부",
            "○ 서약서 1부",
            "○ 신용평가보고서 1부",
            "○ 납세증명서 1부",
            "○ 입찰참가신청서 1부",
            "※ 서류는 모두 원본 대조필",
            "□ 기타 사항"};

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    @Autowired private PrepSubmitImportService importer;

    @Before public void 옛_개설_신청_켜기() { openApproval.setForTest(true); }
    @After public void 옛_개설_신청_끄기() { openApproval.setForTest(false); }

    @Before
    public void 올해_목표_바탕() {
        TestGoals.seedThisYear(jdbc, INST);
        TestGoals.seedThisYear(jdbc, INST2);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String emp) {
        return emp == null ? b : b.header("X-Emp-No", emp);
    }

    private MvcResult sendJson(MockHttpServletRequestBuilder b, String emp, String button, String body) throws Exception {
        return mockMvc.perform(as(b.contentType(MediaType.APPLICATION_JSON).content(body), emp)
                .header("X-Screen-Id", "prep_detail").header("X-Button-Id", button)).andReturn();
    }

    private MvcResult send(MockHttpServletRequestBuilder b, String emp, String button) throws Exception {
        return mockMvc.perform(as(b, emp).header("X-Screen-Id", "prep_detail").header("X-Button-Id", button)).andReturn();
    }

    private static JsonNode json(MvcResult r) throws Exception {
        return OM.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String code(JsonNode body) {
        return body.path("detail").path("code").asText();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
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

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private String opened(String inst) throws Exception {
        MvcResult c = postJson("/preps", MEMBER, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(text(c), 201, c.getResponse().getStatus());
        String bid = json(c).path("bid_case_id").asText();
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":" + arr(MEMBER2) + "}");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        long req = json(r).path("req_id").asLong();
        MvcResult d = postJson("/approval-requests/" + req + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}");
        assertEquals(text(d), 200, d.getResponse().getStatus());
        return bid;
    }

    /** 담당자 = MEMBER2 한 명. */
    private String opened() throws Exception {
        return opened(INST);
    }

    private static String sd(String bid) {
        return "/bidcases/" + bid + "/prep/submit-docs";
    }

    private MvcResult imp(String bid, String emp, String body) throws Exception {
        return sendJson(post(sd(bid) + "/import"), emp, "sd_import", body);
    }

    private static String body(String trigger, Object base) {
        return "{\"trigger\":\"" + trigger + "\",\"base_run_id\":" + base + "}";
    }

    private JsonNode impOk(String bid, String trigger, long base) throws Exception {
        MvcResult r = imp(bid, MEMBER2, body(trigger, base));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
    }

    private JsonNode list(String bid, String emp) throws Exception {
        MvcResult r = send(get(sd(bid)), emp, "sd_open");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
    }

    private MvcResult lines(String bid, String emp, String runId) throws Exception {
        return send(get(sd(bid) + "/import/" + runId + "/lines"), emp, "sd_source");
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

    /** 줄마다 문단 하나인 합성 hwpx. */
    private static byte[] hwpx(String... lines) throws Exception {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><hs:sec xmlns:hs=\"http://www.hancom.co.kr/hwpml/2011/section\""
                + " xmlns:hp=\"http://www.hancom.co.kr/hwpml/2011/paragraph\">");
        for (String l : lines) {
            sb.append("<hp:p><hp:run><hp:t>").append(l).append("</hp:t></hp:run></hp:p>");
        }
        sb.append("</hs:sec>");
        return zip(new String[]{"mimetype", "Contents/section0.xml"}, new String[]{"application/hwp+zip", sb.toString()});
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

    private long uploadNotice(String bid, String name, byte[] data) throws Exception {
        MvcResult r = mockMvc.perform(as(multipart("/bidcases/" + bid + "/prep/attachments")
                .file(new MockMultipartFile("file", name, "application/octet-stream", data)).param("task_cd", "NOTICE"), MEMBER2)).andReturn();
        assertEquals(text(r), 201, r.getResponse().getStatus());
        return json(r).path("attach_id").asLong();
    }

    private int runs(String bid) {
        return count("SELECT COUNT(*) FROM BID_PREP_DOC_IMPORT WHERE BID_CASE_ID=?", bid);
    }

    private int alive(String bid) {
        return count("SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=? AND VALID_YN=1", bid);
    }

    private int act(String bid, String action, String outcome) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=?", bid, action, outcome);
    }

    private int logs(String bid, String event) {
        return count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD=?", bid, event);
    }

    private long lastRun(String bid) {
        return jdbc.queryForObject("SELECT MAX(RUN_ID) FROM BID_PREP_DOC_IMPORT WHERE BID_CASE_ID=?", Long.class, bid);
    }

    private static JsonNode byName(JsonNode added, String name) {
        for (JsonNode it : added) {
            if (name.equals(it.path("name").asText())) {
                return it;
            }
        }
        throw new AssertionError("가져온 서류가 없다: " + name);
    }

    // ── 권한 순서·입력 ───────────────────────────────────────────────

    @Test
    public void 권한_순서는_404_403_409_400이고_쓰기와_기록이_없다() throws Exception {
        String bid = opened();
        String ok = body("MANUAL", 0);
        assertEquals(403, imp(bid, LEAD, ok).getResponse().getStatus());           // 열람은 되지만 담당이 아닌 같은 팀 영업팀장
        assertEquals(403, imp(bid, LEAD, "{}").getResponse().getStatus());          // 403 이 400 보다 먼저
        assertEquals(404, imp(bid, LEAD2, ok).getResponse().getStatus());           // 다른 팀 영업팀장 — 건이 없는 것처럼
        assertEquals(404, imp(bid, MEMBER, ok).getResponse().getStatus());          // 담당이 아닌 영업팀원
        assertEquals(404, imp("NOPE-1", MEMBER2, ok).getResponse().getStatus());    // 없는 건
        assertEquals(401, postJson(sd(bid) + "/import", null, ok).getResponse().getStatus());
        assertEquals(0, runs(bid));
        assertEquals(0, alive(bid));
        assertTrue(act(bid, "SD_IMPORT", "DENIED") >= 1);
        assertTrue(act(bid, "SD_IMPORT", "HIDDEN") >= 1);
    }

    @Test
    public void 입력_오류는_400이고_기록이_없다() throws Exception {
        String bid = opened();
        String[] bad = {"{}", body("X", 0), body("manual", 0), "{\"trigger\":\"MANUAL\"}", "{\"trigger\":\"MANUAL\",\"base_run_id\":\"1\"}",
                body("MANUAL", -1), body("MANUAL", "1.5"), body("MANUAL", "true")};
        for (String b : bad) {
            MvcResult r = imp(bid, MEMBER2, b);
            assertEquals(b + text(r), 400, r.getResponse().getStatus());
            assertEquals(b, "BAD_VALUE", code(json(r)));
        }
        assertEquals(0, runs(bid));
        assertEquals(0, alive(bid));
    }

    @Test
    public void 상태가_쓰기_상태_밖이면_409이고_400보다_먼저다() throws Exception {
        String bid = opened();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = ? WHERE BID_CASE_ID = ?", "CONFIRMED", bid);
        flushCache();
        MvcResult r = imp(bid, MEMBER2, "{}");
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("STATE_CHANGED", code(json(r)));
        assertEquals(0, runs(bid));
    }

    // ── 공고가 없을 때 ───────────────────────────────────────────────

    @Test
    public void 공고가_없으면_수동은_NO_NOTICE_기록_한_줄이고_자동은_아무것도_쓰지_않는다() throws Exception {
        String bid = opened();
        JsonNode a = impOk(bid, "AUTO", 0);
        assertFalse(a.path("ran").asBoolean());
        assertEquals(0, runs(bid));
        assertEquals(1, act(bid, "SD_IMPORT", "OK"));   // 읽지 않았어도 감사는 남는다
        JsonNode m = impOk(bid, "MANUAL", 0);
        assertTrue(m.path("ran").asBoolean());
        assertEquals(0, m.path("added").size());
        assertEquals("NO_NOTICE", m.path("import").path("last_run").path("result").asText());
        assertEquals("NO_NOTICE", m.path("import").path("reason_now").asText());
        assertEquals(1, runs(bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_DOC_IMPORT WHERE BID_CASE_ID=? AND ATTACH_ID IS NULL AND RESULT_CD='NO_NOTICE'", bid));
        assertEquals(0, alive(bid));
        assertEquals(1, logs(bid, "DOC_IMPORT"));
    }

    // ── 가져오기 흐름 ────────────────────────────────────────────────

    @Test
    public void 합성_hwpx_공고를_자동으로_가져오고_겹치기_다시하기를_막는다() throws Exception {
        String bid = opened();
        long attach = uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));

        JsonNode mine = list(bid, MEMBER2).path("import");
        assertEquals(0, mine.path("base_run_id").asInt());
        assertEquals(1, mine.path("notice_count").asInt());
        assertTrue(mine.path("auto_ready").asBoolean());
        assertFalse(list(bid, LEAD).path("import").path("auto_ready").asBoolean());   // 보기만 하는 사람은 자동으로 시키지 않는다
        assertFalse(list(bid, LEAD).path("can_edit").asBoolean());
        assertEquals(1, list(bid, HEAD).path("import").path("notice_count").asInt());

        MvcResult r = imp(bid, MEMBER2, body("AUTO", 0));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode v = json(r);
        assertTrue(v.path("ran").asBoolean());
        JsonNode added = v.path("added");
        assertEquals(text(r), 9, added.size());
        for (JsonNode it : added) {
            assertEquals("REQ", it.path("kind_cd").asText());
            assertEquals("EXTRACT", it.path("src_cd").asText());
            assertEquals(attach, it.path("src_attach_id").asLong());
            assertFalse(it.path("copies_text").isNull());
            assertTrue(it.path("src_line").asInt() > 1);
        }
        assertEquals("1부", byName(added, "사업자등록증 사본").path("copies_text").asText());
        assertEquals("법인인 경우", byName(added, "법인등기부등본").path("memo").asText());
        assertEquals("[서식 3호]", byName(added, "인감증명서").path("form_note").asText());
        assertEquals("전체본 및 요약본 각 12부, USB 1부", byName(added, "제안서 및 PT자료").path("copies_text").asText());
        assertEquals(9, v.path("summary").path("listed").asInt());
        assertEquals(0, v.path("skipped_pii").asInt());
        assertFalse("응답에 사번이 없다", text(r).contains(MEMBER2));
        assertEquals(9, alive(bid));
        assertEquals(9, logs(bid, "DOC_ADD"));
        assertEquals(1, logs(bid, "DOC_IMPORT"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_IMPORT' AND OUTCOME='OK' AND SCREEN_ID='prep_detail'"
                + " AND BUTTON_ID='sd_import' AND UI_VALID=1 AND TASK_CD='SUBMIT'", bid));
        long run1 = lastRun(bid);
        int linesRun1 = count("SELECT COUNT(*) FROM BID_PREP_DOC_SRC WHERE RUN_ID=? AND ROW_KIND='L'", run1);
        assertTrue(linesRun1 > 9);
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_DOC_SRC WHERE RUN_ID=? AND ROW_KIND='N'", run1));
        assertEquals(9, count("SELECT COUNT(DISTINCT ITEM_ID) FROM BID_PREP_DOC_SRC WHERE RUN_ID=? AND ROW_KIND='L' AND ITEM_ID IS NOT NULL", run1));
        assertEquals(1, count("SELECT FILES_TRIED FROM BID_PREP_DOC_IMPORT WHERE RUN_ID=?", run1));
        assertEquals(run1, v.path("import").path("base_run_id").asLong());   // base_run_id = 마지막 RUN_ID(IDENTITY — 시험 사이에 되감기지 않는다)
        assertEquals(2, v.path("import").path("notes").size());

        // 같은 화면이 같은 번호(0)로 또 보내면 한 번만 들어간다
        MvcResult dup = imp(bid, MEMBER2, body("AUTO", 0));
        assertEquals(text(dup), 409, dup.getResponse().getStatus());
        assertEquals("STALE_IMPORT", code(json(dup)));
        assertEquals(run1, json(dup).path("detail").path("base_run_id").asLong());
        assertEquals(9, alive(bid));
        assertEquals(1, runs(bid));

        // 이미 성공했으면 자동은 다시 읽지 않는다
        assertFalse(impOk(bid, "AUTO", run1).path("ran").asBoolean());
        assertEquals(1, runs(bid));

        // 수동으로 같은 파일을 다시 — 같은 이름은 모두 건너뛰고, 같은 첨부라 원문 줄(L)은 다시 쓰지 않는다(안내 N 은 쓴다)
        JsonNode again = impOk(bid, "MANUAL", run1);
        assertTrue(again.path("ran").asBoolean());
        assertEquals(0, again.path("added").size());
        assertEquals(9, again.path("import").path("last_run").path("skipped_same").asInt());
        assertEquals(2, runs(bid));
        long run2 = lastRun(bid);
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_SRC WHERE RUN_ID=? AND ROW_KIND='L'", run2));
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_DOC_SRC WHERE RUN_ID=? AND ROW_KIND='N'", run2));
        assertEquals(1, count("SELECT FILES_TRIED FROM BID_PREP_DOC_IMPORT WHERE RUN_ID=?", run2));   // 기억한 결과를 고쳐 쓰지 않는다
        assertEquals(2, again.path("import").path("notes").size());
        assertEquals(9, alive(bid));

        // 원문 줄 — 첫 회의 줄을 그대로, 줄이 없는 둘째 회는 같은 첨부의 앞선 회 줄을 보여 준다
        MvcResult l1 = lines(bid, MEMBER2, String.valueOf(run1));
        assertEquals(text(l1), 200, l1.getResponse().getStatus());
        JsonNode rows = json(l1).path("lines");
        assertEquals(linesRun1, rows.size());
        assertEquals("TITLE", rows.get(0).path("role").asText());
        assertEquals(1, rows.get(0).path("line_no").asInt());
        assertEquals(linesRun1, json(lines(bid, MEMBER2, String.valueOf(run2))).path("lines").size());
        assertEquals(200, lines(bid, LEAD, String.valueOf(run1)).getResponse().getStatus());
        assertEquals(200, lines(bid, HEAD, String.valueOf(run1)).getResponse().getStatus());
        assertEquals(404, lines(bid, LEAD2, String.valueOf(run1)).getResponse().getStatus());
        assertEquals(404, lines(bid, MEMBER, String.valueOf(run1)).getResponse().getStatus());
        assertEquals(404, lines(bid, MEMBER2, "abc").getResponse().getStatus());
        assertEquals(404, lines(bid, MEMBER2, "999999999").getResponse().getStatus());
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_SOURCE_READ' AND OUTCOME='OK'"
                + " AND BUTTON_ID='sd_source' AND UI_VALID=1", bid) >= 4);

        // 가져온 뒤 새 공고가 올라오면 알린다(자동은 다시 시키지 않는다)
        uploadNotice(bid, "정정 공고.hwpx", hwpx("□ 정정 사항", "○ 서류가"));
        JsonNode after = list(bid, MEMBER2).path("import");
        assertTrue(after.path("new_notice").asBoolean());
        assertFalse(after.path("auto_ready").asBoolean());
        assertEquals(2, after.path("notice_count").asInt());
    }

    @Test
    public void 같은_이름이라도_묶음이_다르면_들어가고_같은_묶음이면_건너뛴다() throws Exception {
        String bid = opened();
        uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        MvcResult m = sendJson(post(sd(bid) + "/items"), MEMBER2, "sd_add", "{\"lines\":\"사업자등록증 사본\",\"kind_cd\":\"REQ\"}");
        assertEquals(text(m), 201, m.getResponse().getStatus());
        JsonNode v = impOk(bid, "MANUAL", 0);   // 목록이 비어 있지 않아도 수동은 읽는다
        assertEquals(8, v.path("added").size());
        assertEquals(1, v.path("import").path("last_run").path("skipped_same").asInt());
        assertEquals(9, alive(bid));

        String bid2 = opened(INST2);
        uploadNotice(bid2, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        MvcResult g = sendJson(post(sd(bid2) + "/items"), MEMBER2, "sd_add",
                "{\"lines\":\"사업자등록증 사본\",\"kind_cd\":\"REQ\",\"group_name\":\"다른 묶음\"}");
        assertEquals(text(g), 201, g.getResponse().getStatus());
        assertEquals("다른 묶음", json(g).path("added").get(0).path("group_name").asText());
        JsonNode w = impOk(bid2, "MANUAL", 0);
        assertEquals(9, w.path("added").size());   // 묶음이 달라 같은 이름이 아니다
        assertEquals(0, w.path("import").path("last_run").path("skipped_same").asInt());
        assertEquals(10, alive(bid2));
    }

    @Test
    public void 읽는_자리가_차_있으면_409_BUSY이고_기록은_없고_실패_감사가_남는다() throws Exception {
        String bid = opened();
        uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        assertTrue(importer.gate().tryAcquire());
        try {
            MvcResult r = imp(bid, MEMBER2, body("MANUAL", 0));
            assertEquals(text(r), 409, r.getResponse().getStatus());
            assertEquals("BUSY", code(json(r)));
        } finally {
            importer.gate().release();
        }
        assertEquals(0, runs(bid));
        assertEquals(1, act(bid, "SD_IMPORT", "BLOCKED"));
        assertEquals(1, importer.gate().availablePermits());
        assertEquals(9, impOk(bid, "MANUAL", 0).path("added").size());   // 자리가 풀리면 된다
    }

    // ── 결과 코드 ────────────────────────────────────────────────────

    @Test
    public void 제출서류_구역이_없는_공고는_NO_SECTION이다() throws Exception {
        String bid = opened();
        uploadNotice(bid, "일반 공고.hwpx", hwpx("□ 일반 사항", "○ 서류가"));
        JsonNode v = impOk(bid, "MANUAL", 0);
        assertEquals("NO_SECTION", v.path("import").path("last_run").path("result").asText());
        assertEquals(0, v.path("added").size());
        assertEquals(0, alive(bid));
        assertEquals(0, v.path("import").path("notes").size());
    }

    @Test
    public void 개인정보_검사를_못_한_공고는_열지_않고_PII_UNCHECKED이다() throws Exception {
        String bid = opened();
        long id = uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        jdbc.update("UPDATE BID_PREP_ATTACH SET PII_STATE='UNCHECKED' WHERE ATTACH_ID=?", id);
        flushCache();
        JsonNode v = impOk(bid, "MANUAL", 0);
        assertEquals("PII_UNCHECKED", v.path("import").path("last_run").path("result").asText());
        assertEquals(0, v.path("added").size());
        assertEquals(0, alive(bid));
    }

    @Test
    public void 글자_없는_영문_PDF는_NO_TEXT_PDF이다() throws Exception {
        String bid = opened();
        uploadNotice(bid, "scan.pdf", pdf("Business registration certificate copy"));
        JsonNode v = impOk(bid, "MANUAL", 0);
        assertEquals("NO_TEXT_PDF", v.path("import").path("last_run").path("result").asText());
        assertEquals(0, alive(bid));
    }

    @Test
    public void 보관_파일이_없으면_READ_FAILED이고_기억하지_않아_고치면_바로_읽힌다() throws Exception {
        String bid = opened();
        long id = uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        String key = jdbc.queryForObject("SELECT STORE_KEY FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, id);
        java.nio.file.Path p = Paths.get("target/prep-attach-test").toAbsolutePath().resolve(key);
        byte[] saved = Files.readAllBytes(p);
        Files.delete(p);
        JsonNode v = impOk(bid, "MANUAL", 0);
        assertEquals("READ_FAILED", v.path("import").path("last_run").path("result").asText());
        assertEquals(0, alive(bid));
        Files.write(p, saved);
        JsonNode w = impOk(bid, "MANUAL", lastRun(bid));
        assertEquals(9, w.path("added").size());   // 실패는 기억하지 않는다
    }

    @Test
    public void hwp_공고_행은_읽지_않는다_사용자_결정() throws Exception {
        String bid = opened();
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, "NOTICE", "가상.hwp", "hwp", 10, "0000000000000000000000000000000000000000000000000000000000000000",
                String.format("%032x", 0x5e000001L), "CHECKED", 1, MEMBER2, Times.nowIso(), 0);
        flushCache();
        JsonNode v = impOk(bid, "MANUAL", 0);
        assertEquals("READ_FAILED", v.path("import").path("last_run").path("result").asText());
        assertEquals(0, alive(bid));
    }

    @Test
    public void 기억한_결과는_복사해서_쓴다() {
        PrepSubmitImportService.Outcome o = new PrepSubmitImportService.Outcome(PrepSubmitImportService.OK, 7L, null, false, true);
        o.tried = 2;
        PrepSubmitImportService.Outcome c = o.copy();
        c.tried = 5;
        assertEquals(2, o.tried);
        assertEquals(5, c.tried);
        assertEquals(PrepSubmitImportService.OK, c.result);
        assertEquals(Long.valueOf(7L), c.attachId);
        assertNull(c.parsed);
    }
}
