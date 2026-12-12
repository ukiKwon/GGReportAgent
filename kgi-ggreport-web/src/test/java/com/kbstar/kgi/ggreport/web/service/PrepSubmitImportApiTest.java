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

    /** 미리 읽기는 커밋 뒤에만 도는데 이 시험은 트랜잭션이 하나라 저절로는 돌지 않는다 — 시험이 직접 prefetch 를 부르고, 그때는 부른 스레드에서 끝나게 한다. */
    @Before public void 미리_읽기_초기화() { importer.prefetchClear(); importer.prefetchAsync(false); }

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

    private MvcResult cand(String bid, String emp) throws Exception {
        return send(get(sd(bid) + "/import/candidates"), emp, "sd_candidates");
    }

    private JsonNode candOk(String bid) throws Exception {
        MvcResult r = cand(bid, MEMBER2);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
    }

    /** SELECTED 본문 — 후보 보기 응답의 base_run_id·attach_id·list_key 와 고른 번호. */
    private static String sel(JsonNode c, int... nos) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nos.length; i++) {
            sb.append(i == 0 ? "" : ",").append(nos[i]);
        }
        return "{\"trigger\":\"SELECTED\",\"base_run_id\":" + c.path("base_run_id").asLong() + ",\"attach_id\":" + c.path("attach_id").asLong()
                + ",\"list_key\":\"" + c.path("list_key").asText() + "\",\"candidates\":[" + sb + "]}";
    }

    private static int no(JsonNode c, String namePart) {
        for (JsonNode x : c.path("candidates")) {
            if (x.path("doc_name").asText().contains(namePart)) {
                return x.path("cand_no").asInt();
            }
        }
        throw new AssertionError("후보가 없다: " + namePart);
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
        String ok = "{\"trigger\":\"SELECTED\",\"base_run_id\":0,\"attach_id\":1,\"list_key\":\"0123456789abcdef\",\"candidates\":[0]}";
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
    public void 후보_보기_권한_순서는_404_403_409이고_읽기_권한자에게_후보가_새지_않는다() throws Exception {
        String bid = opened();
        uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        assertEquals(403, cand(bid, LEAD).getResponse().getStatus());      // 같은 팀 영업팀장 — 읽기 권한자
        assertEquals(403, cand(bid, HEAD).getResponse().getStatus());      // 영업부장
        assertEquals(404, cand(bid, LEAD2).getResponse().getStatus());     // 다른 팀
        assertEquals(404, cand(bid, MEMBER).getResponse().getStatus());    // 담당이 아닌 팀원
        assertEquals(404, cand("NOPE-1", MEMBER2).getResponse().getStatus());
        assertEquals(401, cand(bid, null).getResponse().getStatus());
        assertFalse(text(cand(bid, LEAD)).contains("사업자등록증"));
        assertEquals(0, runs(bid));
        assertEquals(0, alive(bid));
        assertTrue(act(bid, "SD_CANDIDATES", "DENIED") >= 1);
        jdbc.update("UPDATE BID_PREP SET STATE_CD = ? WHERE BID_CASE_ID = ?", "CONFIRMED", bid);
        flushCache();
        MvcResult s = cand(bid, MEMBER2);
        assertEquals(text(s), 409, s.getResponse().getStatus());
        assertEquals("STATE_CHANGED", code(json(s)));
    }

    @Test
    public void 입력_오류는_400이고_기록이_없다() throws Exception {
        String bid = opened();
        String[] bad = {"{}", body("X", 0), body("manual", 0), body("MANUAL", 0), "{\"trigger\":\"SELECTED\"}",
                "{\"trigger\":\"SELECTED\",\"base_run_id\":\"1\"}", body("SELECTED", -1), body("SELECTED", "1.5"), body("SELECTED", "true")};
        for (String b : bad) {
            MvcResult r = imp(bid, MEMBER2, b);
            assertEquals(b + text(r), 400, r.getResponse().getStatus());
            assertEquals(b, "BAD_VALUE", code(json(r)));
        }
        // 고른 것(SELECTED) 본문 검사 — 첨부 번호·list_key(16자리 16진수)·번호 배열. 오류 문구에 값을 싣지 않는다
        String k = "\"list_key\":\"0123456789abcdef\"";
        String[] badSel = {
                "\"attach_id\":0," + k + ",\"candidates\":[0]", "\"attach_id\":\"1\"," + k + ",\"candidates\":[0]", "\"attach_id\":1.5," + k + ",\"candidates\":[0]",
                "\"attach_id\":1,\"list_key\":\"\",\"candidates\":[0]", "\"attach_id\":1,\"list_key\":\"XYZ\",\"candidates\":[0]",
                "\"attach_id\":1,\"list_key\":\"0123456789ABCDEF\",\"candidates\":[0]", "\"attach_id\":1,\"list_key\":\"0123456789abcdef0\",\"candidates\":[0]",
                "\"attach_id\":1," + k + ",\"candidates\":[]", "\"attach_id\":1," + k, "\"attach_id\":1," + k + ",\"candidates\":[0,0]",
                "\"attach_id\":1," + k + ",\"candidates\":[-1]", "\"attach_id\":1," + k + ",\"candidates\":[1000]", "\"attach_id\":1," + k + ",\"candidates\":[\"1\"]",
                "\"attach_id\":1," + k + ",\"candidates\":[1.5]", "\"attach_id\":1," + k + ",\"candidates\":[true]"};
        for (String s : badSel) {
            MvcResult r = imp(bid, MEMBER2, "{\"trigger\":\"SELECTED\",\"base_run_id\":0," + s + "}");
            assertEquals(s + text(r), 400, r.getResponse().getStatus());
            assertEquals(s, "BAD_VALUE", code(json(r)));
            assertFalse(text(r), text(r).contains("0123456789"));
        }
        assertEquals(0, runs(bid));
        assertEquals(0, alive(bid));
        assertEquals(0, logs(bid, "DOC_IMPORT"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_SRC s JOIN BID_PREP_DOC_IMPORT r ON r.RUN_ID=s.RUN_ID WHERE r.BID_CASE_ID=?", bid));
        assertTrue(act(bid, "SD_IMPORT", "INVALID") >= 1);   // 400 은 감사 INVALID 줄이 남는다(항목·회차·이력은 0)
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
    public void 공고가_없으면_후보는_NONE이고_자동은_아무것도_쓰지_않고_반영은_409이다() throws Exception {
        String bid = opened();
        JsonNode a = impOk(bid, "AUTO", 0);
        assertFalse(a.path("ran").asBoolean());
        assertEquals(0, runs(bid));
        assertEquals(1, act(bid, "SD_IMPORT", "OK"));   // 읽지 않았어도 감사는 남는다
        JsonNode c = candOk(bid);
        assertEquals("NONE", c.path("status").asText());
        assertEquals("NO_NOTICE", c.path("result").asText());
        assertEquals(0, c.path("candidates").size());
        assertTrue(c.path("list_key").isNull());
        assertEquals(1, act(bid, "SD_CANDIDATES", "OK"));
        assertEquals("NO_NOTICE", list(bid, MEMBER2).path("import").path("reason_now").asText());
        assertFalse(list(bid, MEMBER2).path("import").path("can_import").asBoolean());
        MvcResult r = imp(bid, MEMBER2, "{\"trigger\":\"SELECTED\",\"base_run_id\":0,\"attach_id\":1,\"list_key\":\"0123456789abcdef\",\"candidates\":[0]}");
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("STALE_IMPORT", code(json(r)));
        assertEquals(0, runs(bid));
        assertEquals(0, alive(bid));
        assertEquals(0, logs(bid, "DOC_IMPORT"));
    }

    // ── 가져오기 흐름 ────────────────────────────────────────────────

    @Test
    public void 후보를_보고_고른_것만_반영하고_겹치기_다시하기를_막는다() throws Exception {
        String bid = opened();
        long attach = uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));

        JsonNode mine = list(bid, MEMBER2).path("import");
        assertEquals(0, mine.path("base_run_id").asInt());
        assertEquals(1, mine.path("notice_count").asInt());
        assertFalse("자동 가져오기는 없다", mine.path("auto_ready").asBoolean());
        assertTrue(mine.path("can_import").asBoolean());
        assertFalse(list(bid, LEAD).path("import").path("can_import").asBoolean());   // 보기만 하는 사람은 시작할 수 없다
        assertFalse(list(bid, LEAD).path("can_edit").asBoolean());
        assertEquals(1, list(bid, HEAD).path("import").path("notice_count").asInt());

        // 후보 보기 — 저장 없음(미리 읽은 것이 없으면 그 자리에서 읽는다)
        MvcResult cr = cand(bid, MEMBER2);
        assertEquals(text(cr), 200, cr.getResponse().getStatus());
        JsonNode c = json(cr);
        assertEquals("READY", c.path("status").asText());
        assertEquals("OK", c.path("result").asText());
        assertEquals(attach, c.path("attach_id").asLong());
        assertTrue(c.path("list_key").asText().matches("[0-9a-f]{16}"));
        assertEquals(text(cr), 9, c.path("candidates").size());
        for (JsonNode x : c.path("candidates")) {
            assertEquals("NONE", x.path("exists").asText());
            assertTrue(x.path("exists_item_id").isNull());
        }
        assertEquals("1부", c.path("candidates").get(no(c, "사업자등록증")).path("copies_text").asText());
        assertEquals(2, c.path("notes").size());
        assertEquals(50, c.path("limits").path("can_add").asInt());
        assertFalse("응답에 사번이 없다", text(cr).contains(MEMBER2));
        assertEquals(0, runs(bid));
        assertEquals(0, alive(bid));
        assertEquals(0, logs(bid, "DOC_ADD"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_CANDIDATES' AND OUTCOME='OK' AND SCREEN_ID='prep_detail'"
                + " AND BUTTON_ID='sd_candidates' AND UI_VALID=1 AND TASK_CD='SUBMIT' AND ATTACH_ID=?", bid, attach));

        // 반영 — 요청에 이름을 보내도 무시하고 번호로만 꺼낸다
        int n1 = no(c, "사업자등록증"), n2 = no(c, "인감증명서");
        String body = sel(c, n1, n2).replace("\"candidates\"", "\"doc_name\":\"가짜 서류\",\"candidates\"");
        MvcResult r = imp(bid, MEMBER2, body);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode v = json(r);
        assertTrue(v.path("ran").asBoolean());
        JsonNode added = v.path("added");
        assertEquals(text(r), 2, added.size());
        for (JsonNode it : added) {
            assertEquals("REQ", it.path("kind_cd").asText());
            assertEquals("EXTRACT", it.path("src_cd").asText());
            assertEquals(attach, it.path("src_attach_id").asLong());
            assertTrue(it.path("src_line").asInt() > 1);
        }
        assertEquals("1부", byName(added, "사업자등록증 사본").path("copies_text").asText());
        assertEquals("[서식 3호]", byName(added, "인감증명서").path("form_note").asText());
        assertFalse(text(r).contains("가짜 서류"));
        assertEquals(2, v.path("summary").path("listed").asInt());
        assertEquals(0, v.path("skipped_pii").asInt());
        assertEquals(0, v.path("skipped_same").asInt());
        assertFalse("응답에 사번이 없다", text(r).contains(MEMBER2));
        assertEquals(2, alive(bid));
        assertEquals(2, logs(bid, "DOC_ADD"));
        assertEquals(1, logs(bid, "DOC_IMPORT"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_IMPORT' AND OUTCOME='OK' AND SCREEN_ID='prep_detail'"
                + " AND BUTTON_ID='sd_import' AND UI_VALID=1 AND TASK_CD='SUBMIT'", bid));
        long run1 = lastRun(bid);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_DOC_IMPORT WHERE RUN_ID=? AND TRIGGER_CD='SELECTED' AND ADDED_CNT=2 AND RESULT_CD='OK'", run1));
        int linesRun1 = count("SELECT COUNT(*) FROM BID_PREP_DOC_SRC WHERE RUN_ID=? AND ROW_KIND='L'", run1);
        assertTrue(linesRun1 > 9);
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_DOC_SRC WHERE RUN_ID=? AND ROW_KIND='N'", run1));
        assertEquals(2, count("SELECT COUNT(DISTINCT ITEM_ID) FROM BID_PREP_DOC_SRC WHERE RUN_ID=? AND ROW_KIND='L' AND ITEM_ID IS NOT NULL", run1));
        assertEquals(run1, v.path("import").path("base_run_id").asLong());   // base_run_id = 마지막 RUN_ID(IDENTITY — 시험 사이에 되감기지 않는다)

        // 같은 화면이 같은 번호(0)로 또 보내면 한 번만 들어간다
        MvcResult dup = imp(bid, MEMBER2, body);
        assertEquals(text(dup), 409, dup.getResponse().getStatus());
        assertEquals("STALE_IMPORT", code(json(dup)));
        assertEquals(run1, json(dup).path("detail").path("base_run_id").asLong());
        assertEquals(2, alive(bid));
        assertEquals(1, runs(bid));

        // 자동(AUTO)은 읽지도 넣지도 않는다
        assertFalse(impOk(bid, "AUTO", run1).path("ran").asBoolean());
        assertEquals(1, runs(bid));
        assertEquals(2, alive(bid));

        // 다시 보면 이미 넣은 두 개는 LIVE(목록에 있음) — 미사용으로 옮기면 UNUSED, 되살리지 않고 건너뛴다
        JsonNode c2 = candOk(bid);
        assertEquals(9, c2.path("candidates").size());
        JsonNode live = c2.path("candidates").get(no(c2, "사업자등록증"));
        assertEquals("LIVE", live.path("exists").asText());
        long itemId = live.path("exists_item_id").asLong();
        assertTrue(added.get(0).path("item_id").asLong() == itemId || added.get(1).path("item_id").asLong() == itemId);
        assertEquals(48, c2.path("limits").path("can_add").asInt());
        int rev = jdbc.queryForObject("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", Integer.class, itemId);
        MvcResult un = sendJson(post(sd(bid) + "/items/" + itemId + "/unuse"), MEMBER2, "sd_unuse", "{\"base_rev\":" + rev + "}");
        assertEquals(text(un), 200, un.getResponse().getStatus());
        JsonNode un0 = list(bid, MEMBER2).path("unused_items").get(0);
        assertTrue(un0.has("unused_by_system"));
        assertFalse("사람이 옮겼으면 false", un0.path("unused_by_system").asBoolean());
        assertFalse("이름·사번은 어디에도 싣지 않는다", un0.has("unused_by_name") || un0.toString().contains(MEMBER2));
        assertFalse("미사용이 아닌 항목은 늘 false", list(bid, MEMBER2).path("items").get(0).path("unused_by_system").asBoolean());
        jdbc.update("UPDATE BID_PREP_DOC_ITEM SET UNUSED_BY = NULL WHERE ITEM_ID=?", itemId);   // 103 일괄 정리가 옮긴 모습
        flushCache();
        assertTrue(list(bid, MEMBER2).path("unused_items").get(0).path("unused_by_system").asBoolean());
        JsonNode c3 = candOk(bid);
        assertEquals("UNUSED", c3.path("candidates").get(no(c3, "사업자등록증")).path("exists").asText());
        JsonNode skip = json(imp(bid, MEMBER2, sel(c3, no(c3, "사업자등록증"), no(c3, "위임장"))));
        assertEquals(1, skip.path("added").size());
        assertEquals(1, skip.path("skipped_same").asInt());
        assertEquals(1, count("SELECT UNUSED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", itemId));   // 미사용 서류는 되살아나지 않는다

        // 원문 줄 — 첫 회의 줄을 그대로
        MvcResult l1 = lines(bid, MEMBER2, String.valueOf(run1));
        assertEquals(text(l1), 200, l1.getResponse().getStatus());
        JsonNode rows = json(l1).path("lines");
        assertEquals(linesRun1, rows.size());
        assertEquals("TITLE", rows.get(0).path("role").asText());
        assertEquals(1, rows.get(0).path("line_no").asInt());
        assertEquals(200, lines(bid, LEAD, String.valueOf(run1)).getResponse().getStatus());
        assertEquals(200, lines(bid, HEAD, String.valueOf(run1)).getResponse().getStatus());
        assertEquals(404, lines(bid, LEAD2, String.valueOf(run1)).getResponse().getStatus());
        assertEquals(404, lines(bid, MEMBER, String.valueOf(run1)).getResponse().getStatus());
        assertEquals(404, lines(bid, MEMBER2, "abc").getResponse().getStatus());
        assertEquals(404, lines(bid, MEMBER2, "999999999").getResponse().getStatus());
        assertTrue(count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_SOURCE_READ' AND OUTCOME='OK'"
                + " AND BUTTON_ID='sd_source' AND UI_VALID=1", bid) >= 3);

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
        JsonNode c = candOk(bid);
        assertEquals("LIVE", c.path("candidates").get(no(c, "사업자등록증")).path("exists").asText());
        int all[] = new int[9];
        for (int i = 0; i < 9; i++) {
            all[i] = c.path("candidates").get(i).path("cand_no").asInt();
        }
        JsonNode v = json(imp(bid, MEMBER2, sel(c, all)));   // 모두 골라도 이미 있는 이름은 건너뛴다
        assertEquals(8, v.path("added").size());
        assertEquals(1, v.path("skipped_same").asInt());
        assertEquals(9, alive(bid));

        String bid2 = opened(INST2);
        uploadNotice(bid2, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        MvcResult g = sendJson(post(sd(bid2) + "/items"), MEMBER2, "sd_add",
                "{\"lines\":\"사업자등록증 사본\",\"kind_cd\":\"REQ\",\"group_name\":\"다른 묶음\"}");
        assertEquals(text(g), 201, g.getResponse().getStatus());
        assertEquals("다른 묶음", json(g).path("added").get(0).path("group_name").asText());
        JsonNode c2 = candOk(bid2);
        assertEquals("NONE", c2.path("candidates").get(no(c2, "사업자등록증")).path("exists").asText());   // 묶음이 달라 같은 이름이 아니다
        JsonNode w = json(imp(bid2, MEMBER2, sel(c2, all)));
        assertEquals(9, w.path("added").size());
        assertEquals(0, w.path("skipped_same").asInt());
        assertEquals(10, alive(bid2));
    }

    @Test
    public void 읽는_자리가_차_있으면_409_BUSY이고_기록은_없고_실패_감사가_남는다() throws Exception {
        String bid = opened();
        uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        JsonNode c = candOk(bid);   // 키·번호는 먼저 받아 둔다(이 호출이 미리 읽은 결과를 남긴다)
        importer.prefetchClear();
        assertTrue(importer.gate().tryAcquire());
        try {
            MvcResult r = imp(bid, MEMBER2, sel(c, 0));
            assertEquals(text(r), 409, r.getResponse().getStatus());
            assertEquals("BUSY", code(json(r)));
            MvcResult q = cand(bid, MEMBER2);
            assertEquals(text(q), 409, q.getResponse().getStatus());
            assertEquals("BUSY", code(json(q)));
        } finally {
            importer.gate().release();
        }
        assertEquals(0, runs(bid));
        assertEquals(1, act(bid, "SD_IMPORT", "BLOCKED"));
        assertEquals(1, act(bid, "SD_CANDIDATES", "BLOCKED"));
        assertEquals(1, importer.gate().availablePermits());
        assertEquals(1, json(imp(bid, MEMBER2, sel(c, 0))).path("added").size());   // 자리가 풀리면 된다
    }

    // ── 미리 읽기(공고를 올릴 때 읽어 둔다) ─────────────────────────────────

    @Test
    public void 미리_읽어_두면_후보_보기는_파일을_다시_읽지_않고_공고가_바뀌면_다시_읽는다() throws Exception {
        String bid = opened();
        long a1 = uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        assertEquals("NONE", list(bid, MEMBER2).path("import").path("cand_status").asText());   // 아직 미리 읽지 않았다
        importer.prefetch(bid);   // 올리기 커밋 뒤에 도는 것과 같은 일 — 부른 스레드에서 끝낸다
        JsonNode ib = list(bid, MEMBER2).path("import");
        assertEquals("READY", ib.path("cand_status").asText());   // 목록은 파일을 읽지 않고 미리 읽은 상태·수만 알린다
        assertEquals(9, ib.path("cand_count").asInt());
        // 읽는 자리를 잡아 둬도 보기는 미리 읽은 결과를 바로 돌려준다(BUSY 가 아니다 = 파일을 읽지 않았다)
        assertTrue(importer.gate().tryAcquire());
        JsonNode c;
        try {
            c = candOk(bid);
        } finally {
            importer.gate().release();
        }
        assertEquals("READY", c.path("status").asText());
        assertEquals(9, c.path("candidates").size());
        assertEquals(a1, c.path("attach_id").asLong());
        assertEquals(0, alive(bid));
        assertEquals(0, runs(bid));
        assertEquals(1, json(imp(bid, MEMBER2, sel(c, no(c, "위임장")))).path("added").size());   // 반영도 같은 결과·list_key 로 대조한다

        // 더 새 공고가 올라오면 미리 읽은 것은 쓰지 않는다 — 그 자리에서 읽는다(읽는 자리가 차 있으면 BUSY)
        long a2 = uploadNotice(bid, "정정 공고.hwpx", hwpx("□ 제출서류", "○ 서약서 1부", "□ 기타"));
        assertTrue(importer.gate().tryAcquire());
        try {
            assertEquals(409, cand(bid, MEMBER2).getResponse().getStatus());
        } finally {
            importer.gate().release();
        }
        JsonNode c2 = candOk(bid);
        assertEquals(a2, c2.path("attach_id").asLong());
        assertEquals(1, c2.path("candidates").size());
    }

    @Test
    public void 미리_읽는_중이면_READING이고_파일을_읽지_않으며_끝나면_비운다() throws Exception {
        String bid = opened();
        uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        importer.prefetchAsync(true);
        // 읽는 자리를 먼저 잡으면 미리 읽기는 건너뛴다(보기 때 읽는다)
        assertTrue(importer.gate().tryAcquire());
        importer.prefetch(bid);
        importer.gate().release();
        assertEquals("READY", candOk(bid).path("status").asText());   // 미리 읽은 것이 없었으므로 그 자리에서 읽었다
        importer.prefetchClear();
        // 비동기 읽기를 시작하면 끝날 때까지 READING(또는 이미 끝난 READY)이다 — 둘 중 하나여야 하고 BUSY 로 터지지 않는다
        importer.prefetch(bid);
        String st = candOk(bid).path("status").asText();
        assertTrue(st, "READING".equals(st) || "READY".equals(st));
        for (int i = 0; i < 100 && importer.gate().availablePermits() == 0; i++) {
            Thread.sleep(50);
        }
        assertEquals(1, importer.gate().availablePermits());
        assertEquals("READY", candOk(bid).path("status").asText());
    }

    @Test
    public void 한도를_넘기면_409_ITEM_LIMIT이고_아무것도_쓰지_않는다() throws Exception {
        String bid = opened();
        uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        StringBuilder lines = new StringBuilder();
        for (int i = 1; i <= 49; i++) {
            lines.append(i == 1 ? "" : "\\n").append("직접 적은 서류 ").append((char) ('가' + i % 10)).append(i);
        }
        MvcResult m = sendJson(post(sd(bid) + "/items"), MEMBER2, "sd_add", "{\"lines\":\"" + lines + "\",\"kind_cd\":\"REQ\"}");
        assertEquals(text(m), 201, m.getResponse().getStatus());
        assertEquals(49, alive(bid));
        JsonNode c = candOk(bid);
        assertEquals(1, c.path("limits").path("can_add").asInt());
        MvcResult r = imp(bid, MEMBER2, sel(c, 0, 1));
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("ITEM_LIMIT", code(json(r)));
        assertEquals(1, json(r).path("detail").path("can_add").asInt());
        assertEquals(49, alive(bid));
        assertEquals(0, runs(bid));
        assertEquals(0, logs(bid, "DOC_IMPORT"));
        assertEquals(1, json(imp(bid, MEMBER2, sel(c, 0))).path("added").size());   // 한 개는 들어간다
        assertEquals(50, alive(bid));
    }

    @Test
    public void 반영은_list_key_첨부_번호_범위_밖_번호를_대조한다() throws Exception {
        String bid = opened();
        long attach = uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        JsonNode c = candOk(bid);
        String k = c.path("list_key").asText();
        long base = c.path("base_run_id").asLong();
        String badKey = k.substring(0, 15) + (k.charAt(15) == '0' ? '1' : '0');
        MvcResult r1 = imp(bid, MEMBER2, "{\"trigger\":\"SELECTED\",\"base_run_id\":" + base + ",\"attach_id\":" + attach + ",\"list_key\":\"" + badKey + "\",\"candidates\":[0]}");
        assertEquals(text(r1), 409, r1.getResponse().getStatus());
        assertEquals("STALE_IMPORT", code(json(r1)));
        MvcResult r2 = imp(bid, MEMBER2, "{\"trigger\":\"SELECTED\",\"base_run_id\":" + base + ",\"attach_id\":" + (attach + 1) + ",\"list_key\":\"" + k + "\",\"candidates\":[0]}");
        assertEquals(text(r2), 409, r2.getResponse().getStatus());
        MvcResult r3 = imp(bid, MEMBER2, sel(c, 500));   // 번호가 파일 안에 없다
        assertEquals(text(r3), 400, r3.getResponse().getStatus());
        assertEquals("BAD_VALUE", code(json(r3)));
        assertFalse(text(r3).contains("500"));
        assertEquals(0, runs(bid));
        assertEquals(0, alive(bid));
        assertEquals(0, logs(bid, "DOC_ADD"));
    }

    // ── 결과 코드 ────────────────────────────────────────────────────

    @Test
    public void 제출서류_구역이_없는_공고는_NO_SECTION이다() throws Exception {
        String bid = opened();
        uploadNotice(bid, "일반 공고.hwpx", hwpx("□ 일반 사항", "○ 서류가"));
        JsonNode v = candOk(bid);
        assertEquals("NO_SECTION", v.path("result").asText());
        assertEquals("READY", v.path("status").asText());
        assertEquals(0, v.path("candidates").size());
        assertEquals(0, v.path("notes").size());
        assertTrue(v.path("list_key").isNull());
        assertEquals(0, alive(bid));
        assertEquals(0, runs(bid));
    }

    @Test
    public void 개인정보_검사를_못_한_공고는_열지_않고_PII_UNCHECKED이다() throws Exception {
        String bid = opened();
        long id = uploadNotice(bid, "가상 공고.hwpx", hwpx(NOTICE_LINES));
        jdbc.update("UPDATE BID_PREP_ATTACH SET PII_STATE='UNCHECKED' WHERE ATTACH_ID=?", id);
        flushCache();
        JsonNode v = candOk(bid);
        assertEquals("PII_UNCHECKED", v.path("result").asText());
        assertEquals(0, v.path("candidates").size());
        assertEquals(0, alive(bid));
        assertEquals(0, runs(bid));
    }

    @Test
    public void 글자_없는_영문_PDF는_NO_TEXT_PDF이다() throws Exception {
        String bid = opened();
        uploadNotice(bid, "scan.pdf", pdf("Business registration certificate copy"));
        JsonNode v = candOk(bid);
        assertEquals("NO_TEXT_PDF", v.path("result").asText());
        assertEquals(0, v.path("candidates").size());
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
        JsonNode v = candOk(bid);
        assertEquals("READ_FAILED", v.path("result").asText());
        assertEquals("FAILED", v.path("status").asText());
        assertEquals(0, alive(bid));
        Files.write(p, saved);
        JsonNode w = candOk(bid);
        assertEquals("READY", w.path("status").asText());
        assertEquals(9, w.path("candidates").size());   // 실패는 기억하지 않는다
    }

    @Test
    public void hwp_공고_행은_읽지_않는다_사용자_결정() throws Exception {
        String bid = opened();
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, "NOTICE", "가상.hwp", "hwp", 10, "0000000000000000000000000000000000000000000000000000000000000000",
                String.format("%032x", 0x5e000001L), "CHECKED", 1, MEMBER2, Times.nowIso(), 0);
        flushCache();
        JsonNode v = candOk(bid);
        assertEquals("READ_FAILED", v.path("result").asText());
        assertEquals(0, v.path("candidates").size());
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
