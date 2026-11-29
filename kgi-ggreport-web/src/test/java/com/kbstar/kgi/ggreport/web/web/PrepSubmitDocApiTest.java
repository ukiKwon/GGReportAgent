package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * NEXT 133 11단계 제출서류 1차 서버(069~071) — 목록·추가·수정·삭제·서류별 올리기·짝 바꾸기·권한 순서·감사·이력 공개 범위.
 * 시드: 영업팀원 3918264·3361829·7742059·2189346 의 팀장 5047192, 팀원 없는 다른 팀 영업팀장 5640327, 영업부장 2674805, 디자이너 7130526.
 * 시험 트랜잭션이 하나라 서비스가 던진 오류 앞에서 쓴 행은 롤백되지 않는다 — 실패 케이스는 그 앞에서 쓴 것이 없는 순서로만 단언한다.
 * 파일 짝 시험은 BID_PREP_ATTACH 행을 직접 넣는다(디스크 파일 없음). 직접 넣은 뒤에는 MyBatis 캐시를 비운다(flushCache).
 * ⚠️ X-Emp-No 는 자기신고다 — 여기서 고정하는 것은 업무 규칙이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepSubmitDocApiTest {

    private static final String LEAD = "5047192";
    private static final String LEAD2 = "5640327";
    private static final String HEAD = "2674805";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String M3 = "7742059";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";
    private static final String INST2 = "dobong";
    private static final String ZERO_SHA = "0000000000000000000000000000000000000000000000000000000000000000";
    private static final ObjectMapper OM = new ObjectMapper();

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    private int seq = 0;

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

    private static MockHttpServletRequestBuilder ui(MockHttpServletRequestBuilder b, String screen, String button) {
        MockHttpServletRequestBuilder r = b;
        if (screen != null) {
            r = r.header("X-Screen-Id", screen);
        }
        if (button != null) {
            r = r.header("X-Button-Id", button);
        }
        return r;
    }

    private MvcResult send(MockHttpServletRequestBuilder b, String emp, String button) throws Exception {
        return mockMvc.perform(ui(as(b, emp), "prep_detail", button)).andReturn();
    }

    private MvcResult sendJson(MockHttpServletRequestBuilder b, String emp, String button, String body) throws Exception {
        return send(b.contentType(MediaType.APPLICATION_JSON).content(body), emp, button);
    }

    private JsonNode json(MvcResult r) throws Exception {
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

    private MvcResult getAs(String path, String emp) throws Exception {
        return mockMvc.perform(as(get(path), emp)).andReturn();
    }

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private String confirm(String emp, String inst) throws Exception {
        MvcResult r = postJson("/preps", emp, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        return json(r).path("bid_case_id").asText();
    }

    private String opened(String inst, String... nominees) throws Exception {
        String bid = confirm(MEMBER, inst);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":" + arr(nominees) + "}");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        long req = json(r).path("req_id").asLong();
        MvcResult d = postJson("/approval-requests/" + req + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}");
        assertEquals(text(d), 200, d.getResponse().getStatus());
        return bid;
    }

    /** 담당자 = 윤서준(MEMBER2) 한 명. */
    private String opened() throws Exception {
        return opened(INST, MEMBER2);
    }

    /** 담당자 = 윤서준(MEMBER2)·M3 두 명. */
    private String opened2() throws Exception {
        return opened(INST, MEMBER2, M3);
    }

    private static String sd(String bid) {
        return "/bidcases/" + bid + "/prep/submit-docs";
    }

    private MvcResult getList(String bid, String emp) throws Exception {
        return send(get(sd(bid)), emp, "sd_open");
    }

    private JsonNode list(String bid, String emp) throws Exception {
        MvcResult r = getList(bid, emp);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
    }

    private MvcResult addRaw(String bid, String emp, String body) throws Exception {
        return sendJson(post(sd(bid) + "/items"), emp, "sd_add", body);
    }

    private MvcResult add(String bid, String emp, String lines, String kind) throws Exception {
        return addRaw(bid, emp, OM.createObjectNode().put("lines", lines).put("kind_cd", kind).toString());
    }

    private long[] addOk(String bid, String lines, String kind) throws Exception {
        MvcResult r = add(bid, MEMBER2, lines, kind);
        assertEquals(text(r), 201, r.getResponse().getStatus());
        JsonNode a = json(r).path("added");
        long[] ids = new long[a.size()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = a.get(i).path("item_id").asLong();
        }
        return ids;
    }

    private long addOne(String bid, String name, String kind) throws Exception {
        return addOk(bid, name, kind)[0];
    }

    private static String editBody(Integer baseRev, String name, String kind, Integer copies, String memo, Integer position) {
        ObjectNode n = OM.createObjectNode();
        if (baseRev != null) {
            n.put("base_rev", baseRev.intValue());
        }
        n.put("name", name);
        n.put("kind_cd", kind);
        if (copies == null) {
            n.putNull("copies");
        } else {
            n.put("copies", copies.intValue());
        }
        n.put("memo", memo);
        if (position != null) {
            n.put("position", position.intValue());
        }
        return n.toString();
    }

    private MvcResult editRaw(String bid, String emp, Object id, String body) throws Exception {
        return sendJson(put(sd(bid) + "/items/" + id), emp, "sd_edit", body);
    }

    private MvcResult edit(String bid, Object id, int rev, String name, String kind) throws Exception {
        return editRaw(bid, MEMBER2, id, editBody(rev, name, kind, null, null, null));
    }

    private MvcResult delRaw(String bid, String emp, Object id, String body) throws Exception {
        return sendJson(post(sd(bid) + "/items/" + id + "/delete"), emp, "sd_del", body);
    }

    private JsonNode delOk(String bid, String emp, Object id, int rev) throws Exception {
        MvcResult r = delRaw(bid, emp, id, "{\"base_rev\":" + rev + "}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
    }

    private static String linkBody(long attachId, long... itemIds) {
        ObjectNode n = OM.createObjectNode();
        n.put("attach_id", attachId);
        ArrayNode a = n.putArray("item_ids");
        for (long x : itemIds) {
            a.add(x);
        }
        return n.toString();
    }

    private MvcResult linkRaw(String bid, String emp, String body) throws Exception {
        return sendJson(put(sd(bid) + "/links"), emp, "sd_link", body);
    }

    private void linkOk(String bid, long attachId, long... itemIds) throws Exception {
        MvcResult r = linkRaw(bid, MEMBER2, linkBody(attachId, itemIds));
        assertEquals(text(r), 200, r.getResponse().getStatus());
    }

    private MvcResult uploadTo(String bid, String emp, Object itemId, String name, byte[] data) throws Exception {
        MockHttpServletRequestBuilder b = multipart(sd(bid) + "/items/" + itemId + "/files")
                .file(new MockMultipartFile("file", name, "application/octet-stream", data));
        return send(b, emp, "sd_upload");
    }

    private MvcResult uploadPlain(String bid, String emp, String task, String name, byte[] data) throws Exception {
        return mockMvc.perform(as(multipart("/bidcases/" + bid + "/prep/attachments")
                .file(new MockMultipartFile("file", name, "application/octet-stream", data)).param("task_cd", task), emp)).andReturn();
    }

    /** 디스크 파일 없이 첨부 행만 넣는다(짝·삭제 규칙 시험용). */
    private long fakeAttach(String bid, String task, String uploader) throws Exception {
        seq++;
        String key = String.format("%032x", 0x5d000000L + seq);
        jdbc.update("INSERT INTO BID_PREP_ATTACH (BID_CASE_ID, TASK_CD, ORIG_NAME, EXT_CD, SIZE_BYTES, SHA256, STORE_KEY, PII_STATE,"
                        + " VALID_YN, UPLOADED_BY, UPLOADED_AT, UPLOADED_VERIFIED) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                bid, task, "가상서류" + seq + ".pdf", "pdf", 10, ZERO_SHA, key, "CHECKED", 1, uploader, Times.nowIso(), 0);
        flushCache();
        return jdbc.queryForObject("SELECT ATTACH_ID FROM BID_PREP_ATTACH WHERE STORE_KEY=?", Long.class, key);
    }

    private void setState(String bid, String state) throws Exception {
        jdbc.update("UPDATE BID_PREP SET STATE_CD = ? WHERE BID_CASE_ID = ?", state, bid);
        flushCache();
    }

    private static JsonNode itemOf(JsonNode listBody, long id) {
        for (JsonNode it : listBody.path("items")) {
            if (it.path("item_id").asLong() == id) {
                return it;
            }
        }
        throw new AssertionError("목록에 항목이 없다: " + id);
    }

    private static List<String> names(JsonNode listBody) {
        List<String> out = new ArrayList<String>();
        for (JsonNode it : listBody.path("items")) {
            out.add(it.path("name").asText());
        }
        return out;
    }

    private int act(String bid, String action, String outcome) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=?", bid, action, outcome);
    }

    private int actBy(String bid, String action, String outcome, String emp) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=? AND ACTOR_EMP_NO=?", bid, action, outcome, emp);
    }

    private int aliveItems(String bid) {
        return count("SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=? AND VALID_YN=1", bid);
    }

    private int attachValid(long id) {
        return count("SELECT VALID_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id);
    }

    private static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append(s);
        }
        return b.toString();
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

    private static byte[] xlsx(String cellText) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.createSheet("자료").createRow(0).createCell(0).setCellValue(cellText);
            wb.write(out);
            return out.toByteArray();
        }
    }

    private List<JsonNode> events(String bid, String emp, String event) throws Exception {
        MvcResult h = getAs("/bidcases/" + bid + "/prep/history", emp);
        assertEquals(emp, 200, h.getResponse().getStatus());
        List<JsonNode> out = new ArrayList<JsonNode>();
        for (JsonNode x : json(h)) {
            if (event.equals(x.path("event_cd").asText())) {
                out.add(x);
            }
        }
        return out;
    }

    // ── 목록(읽기) ───────────────────────────────────────────────────

    // list_empty_hasListedZero
    @Test
    public void 목록이_비어_있으면_listed_0이고_담당자는_can_edit_true다() throws Exception {
        String bid = opened();
        MvcResult r = getList(bid, MEMBER2);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode v = json(r);
        assertEquals(bid, v.path("bid_case_id").asText());
        assertTrue(v.path("can_edit").asBoolean());
        assertTrue(v.path("edit_block").isNull());
        assertEquals(0, v.path("items").size());
        assertEquals(0, v.path("unlinked_files").size());
        JsonNode s = v.path("summary");
        for (String k : new String[]{"listed", "req_total", "req_ready", "opt_total", "opt_ready", "na_total"}) {
            assertTrue(k, s.path(k).isNumber());
            assertEquals(k, 0, s.path(k).asInt());
        }
        assertFalse(s.path("all_ready").asBoolean());
        assertEquals(50, v.path("limits").path("max_items").asInt());
        assertEquals(50, v.path("limits").path("items_left").asInt());
        assertEquals(50, v.path("limits").path("attach_max").asInt());
        assertEquals(50, v.path("limits").path("attach_left").asInt());
        assertEquals(300, v.path("limits").path("attach_mb_left").asInt());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_LIST' AND OUTCOME='OK'"
                + " AND SCREEN_ID='prep_detail' AND BUTTON_ID='sd_open' AND UI_VALID=1", bid));
    }

    // 항목 없는 건 — 상세 submit_docs 가 null 이 아니라 0·0·0 (집계가 깨지면 방어 코드가 null 로 삼키므로 이 단언이 필요하다)
    @Test
    public void 항목이_없는_건의_상세_submit_docs는_null이_아니라_0_0_0이다() throws Exception {
        String bid = opened();
        for (String emp : new String[]{MEMBER2, HEAD, LEAD}) {
            JsonNode d = json(getAs("/bidcases/" + bid + "/prep", emp)).path("submit_docs");
            assertFalse(emp, d.isNull() || d.isMissingNode());
            assertEquals(emp, 0, d.path("listed").asInt());
            assertEquals(emp, 0, d.path("req_total").asInt());
            assertEquals(emp, 0, d.path("req_ready").asInt());
            assertTrue(emp, d.path("listed").isNumber());
        }
    }

    @Test
    public void 상세_submit_docs는_숫자만_싣고_서류_이름은_싣지_않는다() throws Exception {
        String bid = opened();
        long[] ids = addOk(bid, "비밀스러운이름A\n비밀스러운이름B", "REQ");
        addOne(bid, "비밀스러운이름C", "OPT");
        linkOk(bid, fakeAttach(bid, "SUBMIT", MEMBER2), ids[0]);
        for (String emp : new String[]{MEMBER2, HEAD, LEAD}) {
            MvcResult r = getAs("/bidcases/" + bid + "/prep", emp);
            assertEquals(200, r.getResponse().getStatus());
            JsonNode d = json(r).path("submit_docs");
            assertEquals(emp, 3, d.path("listed").asInt());
            assertEquals(emp, 2, d.path("req_total").asInt());
            assertEquals(emp, 1, d.path("req_ready").asInt());
            assertFalse(emp, text(r).contains("비밀스러운이름"));
        }
    }

    @Test
    public void 목록_항목은_위치_이름_구분_상태_파일_삭제_미리보기_키를_갖는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "사업자등록증 사본", "REQ");
        JsonNode it = itemOf(list(bid, MEMBER2), id);
        assertEquals(1, it.path("position").asInt());
        assertEquals("사업자등록증 사본", it.path("name").asText());
        assertEquals("REQ", it.path("kind_cd").asText());
        assertTrue(it.path("copies").isNull());
        assertTrue(it.path("memo").isNull());
        assertEquals("MANUAL", it.path("src_cd").asText());
        assertEquals(1, it.path("rev_no").asInt());
        assertEquals("MISSING", it.path("status").asText());
        assertTrue(it.path("files").isArray());
        assertEquals(0, it.path("files").size());
        assertEquals(0, it.path("voided_files").size());
        assertEquals(0, it.path("del_void_count").asInt());
        assertEquals(0, it.path("del_keep_count").asInt());
    }

    // list_ownTeamLead_200_canEditFalse
    @Test
    public void 자기_팀_팀장은_목록을_보지만_고칠_수_없다() throws Exception {
        String bid = opened();
        JsonNode v = list(bid, LEAD);
        assertFalse(v.path("can_edit").asBoolean());
        assertEquals("NOT_ASSIGNEE", v.path("edit_block").asText());
    }

    // list_head_200
    @Test
    public void 영업부장은_목록을_보지만_고칠_수_없다() throws Exception {
        String bid = opened();
        JsonNode v = list(bid, HEAD);
        assertFalse(v.path("can_edit").asBoolean());
        assertEquals("NOT_ASSIGNEE", v.path("edit_block").asText());
    }

    // list_otherTeamLead_404 / list_stranger_404
    @Test
    public void 다른_팀_팀장과_무관한_사람은_목록이_404이고_없는_건과_같은_응답이다() throws Exception {
        String bid = opened();
        addOne(bid, "서류", "REQ");
        MvcResult none = getList("no-such-case", LEAD2);
        for (String emp : new String[]{LEAD2, MEMBER, DESIGNER}) {
            MvcResult r = getList(bid, emp);
            assertEquals(emp, 404, r.getResponse().getStatus());
            assertEquals(emp, text(getList("no-such-case", emp)), text(r));
        }
        assertEquals(404, none.getResponse().getStatus());
        assertEquals(1, actBy(bid, "SD_LIST", "HIDDEN", LEAD2));
        assertEquals(401, getList(bid, null).getResponse().getStatus());
    }

    // ── 추가 ─────────────────────────────────────────────────────────

    // add_stripsNumbering
    @Test
    public void 추가는_줄_앞_번호와_불릿을_떼고_빈_줄은_건너뛴다() throws Exception {
        String bid = opened();
        MvcResult r = add(bid, MEMBER2, "1. 사업자등록증 사본\n② 법인 인감증명서\n가) 사용인감계\n\n- 서약서", "REQ");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        JsonNode a = json(r).path("added");
        assertEquals(4, a.size());
        String[] want = {"사업자등록증 사본", "법인 인감증명서", "사용인감계", "서약서"};
        long prev = 0;
        for (int i = 0; i < 4; i++) {
            assertEquals(want[i], a.get(i).path("name").asText());
            assertEquals(i + 1, a.get(i).path("position").asInt());
            assertEquals("REQ", a.get(i).path("kind_cd").asText());
            assertEquals("MISSING", a.get(i).path("status").asText());
            assertTrue(a.get(i).path("item_id").asLong() > prev);
            prev = a.get(i).path("item_id").asLong();
        }
        assertEquals(4, json(r).path("summary").path("req_total").asInt());
        assertEquals(46, json(r).path("limits").path("items_left").asInt());
        assertEquals(Arrays.asList(1, 2, 3, 4), jdbc.queryForList("SELECT SORT_NO FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=? ORDER BY SORT_NO", Integer.class, bid));
        assertEquals(4, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_ADD'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_ADD' AND REASON=?", bid, "#" + a.get(0).path("item_id").asLong() + " 사업자등록증 사본"));
        assertEquals(4, count("SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=? AND CREATED_BY=? AND CREATED_VERIFIED=0 AND VALID_YN=1 AND REV_NO=1", bid, MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_ITEM_ADD' AND OUTCOME='OK'", bid));   // 성공 줄은 한 번만(서비스가 쓴다)
    }

    @Test
    public void 번호는_한_번만_떼고_숫자_뒤에_점이_있어도_소수나_연도는_자르지_않는다() throws Exception {
        String bid = opened();
        // 본체 수정(11-29): 숫자 뒤 [.)] 다음에 숫자가 오면 번호로 보지 않는다 — '1.5배 이행보증서' 는 그대로
        MvcResult r = add(bid, MEMBER2, "1. 2. 사본\n2024 감사보고서\n(3) 위임장\n4) 확약서\n1.5배 이행보증서", "REQ");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        JsonNode a = json(r).path("added");
        assertEquals("2. 사본", a.get(0).path("name").asText());
        assertEquals("2024 감사보고서", a.get(1).path("name").asText());
        assertEquals("위임장", a.get(2).path("name").asText());
        assertEquals("확약서", a.get(3).path("name").asText());
        assertEquals("1.5배 이행보증서", a.get(4).path("name").asText());
    }

    // add_hangulFirstCharKept
    @Test
    public void 한글_첫_글자는_가나다_기호가_아니면_남는다() throws Exception {
        String bid = opened();
        MvcResult r = add(bid, MEMBER2, "주) ○○ 확약서\n가나다라 협약서", "OPT");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        assertEquals("주) ○○ 확약서", json(r).path("added").get(0).path("name").asText());
        assertEquals("가나다라 협약서", json(r).path("added").get(1).path("name").asText());
    }

    @Test
    public void 가린_주민번호가_든_이름은_받는다() throws Exception {
        String bid = opened();
        MvcResult r = add(bid, MEMBER2, "신분증 사본 800101-1****** 가림", "REQ");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        assertEquals("신분증 사본 800101-1****** 가림", json(r).path("added").get(0).path("name").asText());
    }

    @Test
    public void 같은_이름도_여러_번_적을_수_있다() throws Exception {
        String bid = opened();
        MvcResult r = add(bid, MEMBER2, "서식 1\n서식 1", "REQ");
        assertEquals(201, r.getResponse().getStatus());
        assertEquals(2, aliveItems(bid));
    }

    // add_lineTooLong_400_withLine
    @Test
    public void 줄이_100자를_넘으면_400이고_원문_기준_줄_번호가_실린다() throws Exception {
        String bid = opened();
        MvcResult r = add(bid, MEMBER2, "서류1\n\n" + repeat("가", 101), "REQ");
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("BAD_VALUE", code(json(r)));
        assertEquals(3, json(r).path("detail").path("line").asInt());
        assertEquals(0, aliveItems(bid));
        assertEquals(1, act(bid, "SD_ITEM_ADD", "INVALID"));
        MvcResult ok = add(bid, MEMBER2, repeat("나", 100), "REQ");   // 정확히 100자는 통과
        assertEquals(text(ok), 201, ok.getResponse().getStatus());
    }

    // add_pii_422_noValueInBody
    @Test
    public void 주민번호_형식이_든_줄은_422이고_응답에_값이_없다() throws Exception {
        String bid = opened();
        MvcResult r = add(bid, MEMBER2, "서류A\n주민 900101-1234567 사본", "REQ");
        assertEquals(text(r), 422, r.getResponse().getStatus());
        assertEquals("PII_DETECTED", code(json(r)));
        assertEquals(2, json(r).path("detail").path("line").asInt());
        String body = text(r);
        assertFalse(body, body.contains("900101") || body.contains("1234567") || body.contains("주민"));
        assertEquals(0, aliveItems(bid));
    }

    // add_controlChar_400
    @Test
    public void 방향_서식_문자가_든_줄은_400이다() throws Exception {
        String bid = opened();
        MvcResult r = add(bid, MEMBER2, "서류A\n‮위장서류", "REQ");
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals(2, json(r).path("detail").path("line").asInt());
        assertEquals(0, aliveItems(bid));
    }

    @Test
    public void 서류_이름이_없거나_번호만_있거나_글이_너무_길면_400이다() throws Exception {
        String bid = opened();
        assertEquals(400, add(bid, MEMBER2, "   \n  ", "REQ").getResponse().getStatus());
        assertEquals(400, add(bid, MEMBER2, "1.\n- ", "REQ").getResponse().getStatus());
        assertEquals(400, addRaw(bid, MEMBER2, "{\"kind_cd\":\"REQ\"}").getResponse().getStatus());
        assertEquals(400, add(bid, MEMBER2, repeat("a", 8001), "REQ").getResponse().getStatus());
        assertEquals(400, addRaw(bid, MEMBER2, "{}").getResponse().getStatus());
        assertEquals(0, aliveItems(bid));
    }

    // add_overLimit_409_ITEM_LIMIT · ⑨ 50개 경계
    @Test
    public void 항목은_50개까지고_넘으면_409_ITEM_LIMIT과_더_넣을_수_있는_수를_알린다() throws Exception {
        String bid = opened();
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= 48; i++) {
            b.append(i == 1 ? "" : "\n").append("서류").append(i < 10 ? "0" : "").append(i);
        }
        assertEquals(201, add(bid, MEMBER2, b.toString(), "REQ").getResponse().getStatus());
        MvcResult over = add(bid, MEMBER2, "가나\n나다\n다라", "REQ");
        assertEquals(text(over), 409, over.getResponse().getStatus());
        JsonNode d = json(over).path("detail");
        assertEquals("ITEM_LIMIT", d.path("code").asText());
        assertEquals(50, d.path("max").asInt());
        assertEquals(48, d.path("current").asInt());
        assertEquals(2, d.path("can_add").asInt());
        assertEquals(48, aliveItems(bid));
        MvcResult fit = add(bid, MEMBER2, "마지막1\n마지막2", "OPT");
        assertEquals(text(fit), 201, fit.getResponse().getStatus());
        assertEquals(0, json(fit).path("limits").path("items_left").asInt());
        assertEquals(50, aliveItems(bid));
        MvcResult full = add(bid, MEMBER2, "하나 더", "REQ");
        assertEquals(409, full.getResponse().getStatus());
        assertEquals(0, json(full).path("detail").path("can_add").asInt());
        assertEquals(50, aliveItems(bid));
    }

    @Test
    public void 한_번에_51줄이면_409다() throws Exception {
        String bid = opened();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 51; i++) {
            b.append(i == 0 ? "" : "\n").append("서류").append((char) ('A' + (i % 26))).append(i);
        }
        MvcResult r = add(bid, MEMBER2, b.toString(), "REQ");
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("ITEM_LIMIT", code(json(r)));
        assertEquals(50, json(r).path("detail").path("can_add").asInt());
        assertEquals(0, aliveItems(bid));
    }

    // add_badKind_400
    @Test
    public void 구분은_REQ_OPT_NA만_받는다() throws Exception {
        String bid = opened();
        for (String k : new String[]{"XXX", "req", ""}) {
            assertEquals(k, 400, add(bid, MEMBER2, "서류", k).getResponse().getStatus());
        }
        assertEquals(400, addRaw(bid, MEMBER2, "{\"lines\":\"서류\"}").getResponse().getStatus());
        assertEquals(0, aliveItems(bid));
        for (String k : new String[]{"REQ", "OPT", "NA"}) {
            assertEquals(k, 201, add(bid, MEMBER2, "서류" + k, k).getResponse().getStatus());
        }
    }

    // add_copies_0_400 / add_copies_100_400
    @Test
    public void 부수는_정수_1에서_99만_받고_소수_문자열_불리언은_400이다() throws Exception {
        String bid = opened();
        for (String c : new String[]{"0", "100", "-1", "3.5", "\"3\"", "true", "5000000000", "[1]"}) {
            MvcResult r = addRaw(bid, MEMBER2, "{\"lines\":\"서류\",\"kind_cd\":\"REQ\",\"copies\":" + c + "}");
            assertEquals(c + " " + text(r), 400, r.getResponse().getStatus());
        }
        assertEquals(0, aliveItems(bid));
        for (String c : new String[]{"1", "99", "null"}) {
            MvcResult r = addRaw(bid, MEMBER2, "{\"lines\":\"서류" + c + "\",\"kind_cd\":\"REQ\",\"copies\":" + c + "}");
            assertEquals(c + " " + text(r), 201, r.getResponse().getStatus());
        }
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=? AND COPIES=99", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=? AND COPIES IS NULL", bid));
    }

    // add_memoNewline_400
    @Test
    public void 비고는_한_줄_100자_이하_개인정보_없음이다() throws Exception {
        String bid = opened();
        String pre = "{\"lines\":\"서류\",\"kind_cd\":\"REQ\",\"memo\":";
        assertEquals(400, addRaw(bid, MEMBER2, pre + "\"a\\nb\"}").getResponse().getStatus());
        assertEquals(400, addRaw(bid, MEMBER2, pre + "\"" + repeat("가", 101) + "\"}").getResponse().getStatus());
        MvcResult pii = addRaw(bid, MEMBER2, pre + "\"010-1234-5678\"}");
        assertEquals(422, pii.getResponse().getStatus());
        assertFalse(json(pii).path("detail").has("line"));
        assertFalse(text(pii).contains("5678"));
        assertEquals(0, aliveItems(bid));
        MvcResult ok = addRaw(bid, MEMBER2, pre + "\"원본 지참\"}");
        assertEquals(text(ok), 201, ok.getResponse().getStatus());
        assertEquals("원본 지참", json(ok).path("added").get(0).path("memo").asText());
        MvcResult blank = addRaw(bid, MEMBER2, pre + "\"   \"}");
        assertEquals(201, blank.getResponse().getStatus());
        assertTrue(json(blank).path("added").get(0).path("memo").isNull());
    }

    // add_nonAssignee_403_actDenied
    @Test
    public void 영업부장의_추가는_403이고_DENIED로_남는다() throws Exception {
        String bid = opened();
        assertEquals(403, add(bid, HEAD, "서류", "REQ").getResponse().getStatus());
        assertEquals(1, actBy(bid, "SD_ITEM_ADD", "DENIED", HEAD));
        assertEquals(0, aliveItems(bid));
    }

    // add_ownTeamLead_403_denied
    @Test
    public void 자기_팀_팀장의_추가는_403이다_보이는_건의_금지() throws Exception {
        String bid = opened();
        assertEquals(403, add(bid, LEAD, "서류", "REQ").getResponse().getStatus());
        assertEquals(1, actBy(bid, "SD_ITEM_ADD", "DENIED", LEAD));
        assertEquals(0, aliveItems(bid));
    }

    // add_otherTeamLead_404_hidden
    @Test
    public void 다른_팀_팀장과_무관한_사람의_추가는_404이고_HIDDEN으로_남는다() throws Exception {
        String bid = opened();
        MvcResult none = add("no-such-case", LEAD2, "서류", "REQ");
        for (String emp : new String[]{LEAD2, MEMBER, DESIGNER}) {
            MvcResult r = add(bid, emp, "서류", "REQ");
            assertEquals(emp, 404, r.getResponse().getStatus());
            assertEquals(emp, text(add("no-such-case", emp, "서류", "REQ")), text(r));
        }
        assertEquals(404, none.getResponse().getStatus());
        assertEquals(1, actBy(bid, "SD_ITEM_ADD", "HIDDEN", LEAD2));
        assertEquals(0, aliveItems(bid));
        assertEquals(401, add(bid, null, "서류", "REQ").getResponse().getStatus());
    }

    @Test
    public void 쓰기_끝점_다섯_개는_같은_순서로_막힌다_부장과_팀장은_403_다른_팀_팀장과_무관한_사람은_404() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        byte[] data = pdf("Blocked upload sample document");
        for (String emp : new String[]{HEAD, LEAD, LEAD2, MEMBER, DESIGNER}) {
            int expect = HEAD.equals(emp) || LEAD.equals(emp) ? 403 : 404;
            assertEquals(emp + " add", expect, add(bid, emp, "새 서류", "REQ").getResponse().getStatus());
            assertEquals(emp + " edit", expect, editRaw(bid, emp, id, editBody(1, "바꿈", "REQ", null, null, null)).getResponse().getStatus());
            assertEquals(emp + " delete", expect, delRaw(bid, emp, id, "{\"base_rev\":1}").getResponse().getStatus());
            assertEquals(emp + " link", expect, linkRaw(bid, emp, linkBody(f, id)).getResponse().getStatus());
            assertEquals(emp + " upload", expect, uploadTo(bid, emp, id, "a.pdf", data).getResponse().getStatus());
        }
        assertEquals(1, aliveItems(bid));
        assertEquals("서류", jdbc.queryForObject("SELECT DOC_NAME FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
        assertEquals(1, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE BID_CASE_ID=?", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 담당자가_바뀌면_옛_담당자는_못_고치고_새_담당자가_옛_항목을_고친다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "옛 담당이 적은 서류", "REQ");
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        assertEquals(200, postJson(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"함께 맡음\"}").getResponse().getStatus());
        assertEquals(200, postJson(path, MEMBER, "{\"remove_emp_nos\":" + arr(MEMBER2) + ",\"reason\":\"업무 조정\"}").getResponse().getStatus());
        assertEquals(404, add(bid, MEMBER2, "새 서류", "REQ").getResponse().getStatus());
        MvcResult r = editRaw(bid, MEMBER, id, editBody(1, "새 담당이 고친 서류", "REQ", null, null, null));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(MEMBER, jdbc.queryForObject("SELECT UPDATED_BY FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
        assertEquals(MEMBER2, jdbc.queryForObject("SELECT CREATED_BY FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
    }

    // ── 수정·위치 ────────────────────────────────────────────────────

    // edit_stale_409
    @Test
    public void 낡은_base_rev의_수정은_409_STALE이고_현재_rev_no를_알린다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "사업자등록증", "REQ");
        MvcResult ok = edit(bid, id, 1, "사업자등록증 사본", "REQ");
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        assertEquals(2, json(ok).path("item").path("rev_no").asInt());
        MvcResult stale = edit(bid, id, 1, "다른이름", "REQ");
        assertEquals(text(stale), 409, stale.getResponse().getStatus());
        assertEquals("STALE", code(json(stale)));
        assertEquals(2, json(stale).path("detail").path("rev_no").asInt());
        assertFalse(text(stale).contains("다른이름"));
        assertEquals("사업자등록증 사본", jdbc.queryForObject("SELECT DOC_NAME FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
        assertEquals(400, editRaw(bid, MEMBER2, id, "{\"name\":\"x\",\"kind_cd\":\"REQ\"}").getResponse().getStatus());   // base_rev 없음
        assertEquals(400, edit(bid, id, 0, "x", "REQ").getResponse().getStatus());
    }

    // edit_position_reorders · ⑧ 위치 연속성
    @Test
    public void 위치를_바꾸면_순서가_다시_매겨지고_1에서_N까지_연속이며_다른_항목의_rev는_그대로다() throws Exception {
        String bid = opened();
        long[] ids = addOk(bid, "서류A\n서류B\n서류C\n서류D", "REQ");
        MvcResult r = editRaw(bid, MEMBER2, ids[3], editBody(1, "서류D", "REQ", null, null, 1));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(1, json(r).path("item").path("position").asInt());
        assertEquals(Arrays.asList("서류D", "서류A", "서류B", "서류C"), names(list(bid, MEMBER2)));
        assertEquals(Arrays.asList(1, 2, 3, 4), jdbc.queryForList("SELECT SORT_NO FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=? ORDER BY SORT_NO", Integer.class, bid));
        assertEquals(2, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", ids[3]));
        for (int i = 0; i < 3; i++) {
            assertEquals(1, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", ids[i]));
        }
        assertEquals("#" + ids[3] + " 바뀐 칸: 위치",
                jdbc.queryForObject("SELECT REASON FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_EDIT'", String.class, bid));
        // 다시 맨 뒤로
        assertEquals(200, editRaw(bid, MEMBER2, ids[3], editBody(2, "서류D", "REQ", null, null, 4)).getResponse().getStatus());
        assertEquals(Arrays.asList("서류A", "서류B", "서류C", "서류D"), names(list(bid, MEMBER2)));
        assertEquals(Arrays.asList(1, 2, 3, 4), jdbc.queryForList("SELECT SORT_NO FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=? ORDER BY SORT_NO", Integer.class, bid));
        // 범위 밖은 400, 아무것도 바뀌지 않는다
        assertEquals(400, editRaw(bid, MEMBER2, ids[0], editBody(1, "서류A", "REQ", null, null, 5)).getResponse().getStatus());
        assertEquals(400, editRaw(bid, MEMBER2, ids[0], editBody(1, "서류A", "REQ", null, null, 0)).getResponse().getStatus());
        assertEquals(Arrays.asList("서류A", "서류B", "서류C", "서류D"), names(list(bid, MEMBER2)));
        // position 을 안 보내면 위치 유지
        MvcResult keep = editRaw(bid, MEMBER2, ids[1], editBody(1, "서류B", "REQ", null, "비고만", null));
        assertEquals(text(keep), 200, keep.getResponse().getStatus());
        assertEquals(2, json(keep).path("item").path("position").asInt());
        assertEquals(Arrays.asList("서류A", "서류B", "서류C", "서류D"), names(list(bid, MEMBER2)));
    }

    // ⑦ 바뀐 것 없는 수정
    @Test
    public void 바뀐_칸이_없는_수정은_200이고_rev_이력_없이_감사만_남는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류A", "REQ");
        MvcResult r = edit(bid, id, 1, "서류A", "REQ");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(1, json(r).path("item").path("rev_no").asInt());
        assertEquals(1, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        assertNull(jdbc.queryForObject("SELECT UPDATED_BY FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_EDIT'", bid));
        assertEquals(1, act(bid, "SD_ITEM_EDIT", "OK"));
    }

    @Test
    public void 수정_이력_사유는_바뀐_칸_뒤에_이름이_바뀌면_옛_이름과_새_이름을_싣는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "옛이름", "REQ");
        assertEquals(200, editRaw(bid, MEMBER2, id, editBody(1, "새이름", "OPT", null, null, null)).getResponse().getStatus());
        String reason = jdbc.queryForList("SELECT REASON FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_EDIT' ORDER BY LOG_ID DESC", String.class, bid).get(0);
        assertTrue(reason, reason.startsWith("#" + id + " 바뀐 칸: 이름·구분"));
        assertTrue(reason, reason.endsWith("이름: 옛이름→새이름"));
        assertEquals(200, editRaw(bid, MEMBER2, id, editBody(2, "새이름", "OPT", 3, "참고", null)).getResponse().getStatus());
        String only = jdbc.queryForList("SELECT REASON FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_EDIT' ORDER BY LOG_ID DESC", String.class, bid).get(0);
        assertEquals("#" + id + " 바뀐 칸: 부수·비고", only);
        assertFalse(only.contains("→"));
        assertEquals(3, count("SELECT COPIES FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    // edit_nameNewline_400
    @Test
    public void 수정_입력_검사_이름_줄바꿈_빈_이름_구분_부수_개인정보() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류A", "REQ");
        assertEquals(400, editRaw(bid, MEMBER2, id, editBody(1, "a\nb", "REQ", null, null, null)).getResponse().getStatus());
        assertEquals(400, editRaw(bid, MEMBER2, id, editBody(1, "  ", "REQ", null, null, null)).getResponse().getStatus());
        assertEquals(400, editRaw(bid, MEMBER2, id, editBody(1, "서류A", "ZZ", null, null, null)).getResponse().getStatus());
        assertEquals(400, editRaw(bid, MEMBER2, id, editBody(1, "서류A", "REQ", 0, null, null)).getResponse().getStatus());
        assertEquals(400, editRaw(bid, MEMBER2, id, editBody(1, "서류A", "REQ", null, "a\nb", null)).getResponse().getStatus());
        MvcResult pii = editRaw(bid, MEMBER2, id, editBody(1, "주민 900101-1234567", "REQ", null, null, null));
        assertEquals(422, pii.getResponse().getStatus());
        assertFalse(text(pii).contains("1234567"));
        assertEquals("서류A", jdbc.queryForObject("SELECT DOC_NAME FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
        assertEquals(1, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    // edit_otherCaseItem_404 / edit_nonNumericId_404
    @Test
    public void 다른_건_항목과_숫자가_아닌_번호는_404다() throws Exception {
        String bid = opened();
        String other = opened(INST2, MEMBER2);
        long mine = addOne(bid, "내 서류", "REQ");
        long theirs = addOne(other, "다른 건 서류", "REQ");
        String body = editBody(1, "바꿈", "REQ", null, null, null);
        assertEquals(404, editRaw(bid, MEMBER2, theirs, body).getResponse().getStatus());
        assertEquals(404, delRaw(bid, MEMBER2, theirs, "{\"base_rev\":1}").getResponse().getStatus());
        assertEquals(404, uploadTo(bid, MEMBER2, theirs, "a.pdf", pdf("Other case item upload")).getResponse().getStatus());
        for (String bad : new String[]{"abc", "-1", "1x", "999999999"}) {
            assertEquals(bad, 404, editRaw(bid, MEMBER2, bad, body).getResponse().getStatus());
            assertEquals(bad, 404, delRaw(bid, MEMBER2, bad, "{\"base_rev\":1}").getResponse().getStatus());
            assertEquals(bad, 404, uploadTo(bid, MEMBER2, bad, "a.pdf", pdf("Bad id upload")).getResponse().getStatus());
        }
        assertEquals("다른 건 서류", jdbc.queryForObject("SELECT DOC_NAME FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, theirs));
        assertEquals("내 서류", jdbc.queryForObject("SELECT DOC_NAME FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, mine));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID IN (?, ?)", bid, other));
    }

    // ── 삭제 ─────────────────────────────────────────────────────────

    // delete_stale_409
    @Test
    public void 낡은_base_rev의_삭제는_409이고_base_rev가_없으면_400이다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류A", "REQ");
        assertEquals(200, edit(bid, id, 1, "서류A2", "REQ").getResponse().getStatus());
        MvcResult stale = delRaw(bid, MEMBER2, id, "{\"base_rev\":1}");
        assertEquals(409, stale.getResponse().getStatus());
        assertEquals("STALE", code(json(stale)));
        assertEquals(2, json(stale).path("detail").path("rev_no").asInt());
        assertEquals(400, delRaw(bid, MEMBER2, id, "{}").getResponse().getStatus());
        assertEquals(400, delRaw(bid, MEMBER2, id, "{\"base_rev\":0}").getResponse().getStatus());
        assertEquals(1, aliveItems(bid));
    }

    @Test
    public void 삭제하면_남은_항목_위치가_다시_매겨지고_응답에_서류_이름이_없다() throws Exception {
        String bid = opened();
        long[] ids = addOk(bid, "삭제될서류\n서류B\n서류C", "REQ");
        JsonNode d = delOk(bid, MEMBER2, ids[0], 1);
        assertEquals(ids[0], d.path("item_id").asLong());
        assertEquals(0, d.path("voided_files").asInt());
        assertEquals(0, d.path("unlinked_files").asInt());
        assertEquals(2, d.path("summary").path("listed").asInt());
        assertEquals(Arrays.asList("서류B", "서류C"), names(list(bid, MEMBER2)));
        assertEquals(Arrays.asList(1, 2), jdbc.queryForList("SELECT SORT_NO FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=? AND VALID_YN=1 ORDER BY SORT_NO", Integer.class, bid));
        assertEquals(0, count("SELECT VALID_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", ids[0]));   // 행은 남는다
        assertEquals(MEMBER2, jdbc.queryForObject("SELECT DELETED_BY FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, ids[0]));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_DEL' AND REASON=?", bid, "#" + ids[0] + " 삭제될서류"));
        assertFalse(d.toString().contains("삭제될서류"));
        assertEquals(404, delRaw(bid, MEMBER2, ids[0], "{\"base_rev\":1}").getResponse().getStatus());   // 이미 삭제됨
    }

    // delete_voidsOwnOnlyFiles_keepsOthers
    @Test
    public void 서류를_지우면_내가_올린_이_서류_전용_SUBMIT_파일만_함께_삭제된다() throws Exception {
        String bid = opened2();
        long x = addOne(bid, "서류X", "REQ");
        long y = addOne(bid, "서류Y", "REQ");
        long f1 = fakeAttach(bid, "SUBMIT", MEMBER2);   // X 전용, 내 것 -> 삭제
        long f2 = fakeAttach(bid, "SUBMIT", M3);        // X 전용, 남의 것 -> 남음
        long f3 = fakeAttach(bid, "SUBMIT", MEMBER2);   // X·Y 공용 -> 남음
        long f4 = fakeAttach(bid, "T4", MEMBER2);       // T4 -> 남음
        linkOk(bid, f1, x);
        linkOk(bid, f2, x);
        linkOk(bid, f3, x, y);
        linkOk(bid, f4, x);
        JsonNode pre = itemOf(list(bid, MEMBER2), x);
        assertEquals(1, pre.path("del_void_count").asInt());
        assertEquals(3, pre.path("del_keep_count").asInt());
        JsonNode d = delOk(bid, MEMBER2, x, 1);
        assertEquals(1, d.path("voided_files").asInt());
        assertEquals(3, d.path("unlinked_files").asInt());
        assertEquals(0, attachValid(f1));
        assertEquals(MEMBER2, jdbc.queryForObject("SELECT VOIDED_BY FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, f1));
        assertEquals(1, attachValid(f2));
        assertEquals(1, attachValid(f3));
        assertEquals(1, attachValid(f4));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_VOID'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_VOID' AND ATTACH_ID=? AND REASON=?", bid, f1, "제출서류 #" + x + " 삭제로 함께 삭제"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE ITEM_ID=? AND VALID_YN=1", x));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE ITEM_ID=? AND ATTACH_ID=? AND VALID_YN=1", y, f3));
        JsonNode after = list(bid, MEMBER2);
        assertEquals(1, after.path("items").size());
        assertEquals(1, after.path("items").get(0).path("position").asInt());
        assertEquals("READY", after.path("items").get(0).path("status").asText());
        assertEquals(1, after.path("unlinked_files").size());   // f2 만 — f4(T4)는 분류 안 됨에 넣지 않는다
        assertEquals(f2, after.path("unlinked_files").get(0).path("attach_id").asLong());
    }

    // ③ 공유 파일 순차 삭제
    @Test
    public void 두_서류에_붙은_파일은_첫_서류를_지울_때_살고_마지막_서류를_지울_때_무효가_된다() throws Exception {
        String bid = opened();
        long x = addOne(bid, "서류X", "REQ");
        long y = addOne(bid, "서류Y", "REQ");
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        linkOk(bid, f, x, y);
        JsonNode first = delOk(bid, MEMBER2, x, 1);
        assertEquals(0, first.path("voided_files").asInt());
        assertEquals(1, first.path("unlinked_files").asInt());
        assertEquals(1, attachValid(f));
        assertEquals("READY", itemOf(list(bid, MEMBER2), y).path("status").asText());
        JsonNode second = delOk(bid, MEMBER2, y, 1);
        assertEquals(1, second.path("voided_files").asInt());
        assertEquals(0, attachValid(f));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_VOID' AND ATTACH_ID=?", bid, f));
        assertEquals(0, list(bid, MEMBER2).path("unlinked_files").size());
    }

    // delete_doesNotVoidT4
    @Test
    public void 서류를_지워도_T4_파일은_무효가_되지_않고_짝만_풀린다() throws Exception {
        String bid = opened();
        long x = addOne(bid, "서류X", "REQ");
        long t4 = fakeAttach(bid, "T4", MEMBER2);
        linkOk(bid, t4, x);
        assertEquals("READY", itemOf(list(bid, MEMBER2), x).path("status").asText());   // T4 도 준비됨으로 센다
        JsonNode d = delOk(bid, MEMBER2, x, 1);
        assertEquals(0, d.path("voided_files").asInt());
        assertEquals(1, d.path("unlinked_files").asInt());
        assertEquals(1, attachValid(t4));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_VOID'", bid));
        assertEquals(0, list(bid, MEMBER2).path("unlinked_files").size());   // T4 는 분류 안 됨에 넣지 않는다
    }

    // delete_leadAssignee_keepsOthersFiles
    @Test
    public void 팀장이_담당자로_서류를_지워도_남이_올린_파일은_무효가_되지_않는다() throws Exception {
        String bid = opened();
        MvcResult self = postJson("/bidcases/" + bid + "/prep/assignees/change", LEAD,
                "{\"add_emp_nos\":" + arr(LEAD) + ",\"reason\":\"직접 맡음\"}");
        assertEquals(text(self), 200, self.getResponse().getStatus());
        long x = addOne(bid, "서류X", "REQ");
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        linkOk(bid, f, x);
        JsonNode pre = itemOf(list(bid, LEAD), x);
        assertEquals(0, pre.path("del_void_count").asInt());
        assertEquals(1, pre.path("del_keep_count").asInt());
        JsonNode d = delOk(bid, LEAD, x, 1);
        assertEquals(0, d.path("voided_files").asInt());
        assertEquals(1, d.path("unlinked_files").asInt());
        assertEquals(1, attachValid(f));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_VOID'", bid));
    }

    // ── 서류별 올리기 ────────────────────────────────────────────────

    // upload_toItem_linksAndReady
    @Test
    public void 서류별_올리기는_SUBMIT으로_저장하고_짝을_만들어_준비됨이_된다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "사업자등록증 사본", "REQ");
        MvcResult r = uploadTo(bid, MEMBER2, id, "사업자등록증.pdf", pdf("Business registration certificate copy"));
        assertEquals(text(r), 201, r.getResponse().getStatus());
        JsonNode v = json(r);
        long attachId = v.path("attach_id").asLong();
        assertEquals("SUBMIT", v.path("task_cd").asText());
        assertEquals(id, v.path("item_id").asLong());
        assertTrue(v.path("link_id").asLong() > 0);
        assertTrue(v.path("pii").path("checked").asBoolean());
        assertEquals("READY", v.path("item").path("status").asText());
        assertEquals(1, v.path("item").path("files").size());
        assertEquals(1, v.path("summary").path("req_ready").asInt());
        assertTrue(v.path("summary").path("all_ready").asBoolean());
        assertEquals("SUBMIT", jdbc.queryForObject("SELECT TASK_CD FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", String.class, attachId));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_LINK' AND ATTACH_ID=?", bid, attachId));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_UPLOAD' AND OUTCOME='OK' AND ATTACH_ID=?", bid, attachId));
        JsonNode l = list(bid, MEMBER2);
        assertEquals(v.path("link_id").asLong(), itemOf(l, id).path("files").get(0).path("link_id").asLong());
        assertEquals("사업자등록증.pdf", itemOf(l, id).path("files").get(0).path("name").asText());
        assertEquals(0, l.path("unlinked_files").size());
        assertEquals(49, l.path("limits").path("attach_left").asInt());
    }

    // upload_piiBlocked_422_noAttachNoLink
    @Test
    public void 개인정보_차단_파일은_422이고_첨부도_짝도_남지_않는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        MvcResult r = uploadTo(bid, MEMBER2, id, "a.xlsx", xlsx("담당 900101-1234567"));
        assertEquals(text(r), 422, r.getResponse().getStatus());
        assertEquals("PII_BLOCKED", code(json(r)));
        assertFalse(text(r).contains("1234567"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE BID_CASE_ID=?", bid));
        assertEquals(1, act(bid, "SD_UPLOAD", "INVALID"));
        assertEquals("MISSING", itemOf(list(bid, MEMBER2), id).path("status").asText());
    }

    // upload_toDeletedItem_404
    @Test
    public void 삭제된_서류에_올리면_404이고_첨부가_남지_않는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        delOk(bid, MEMBER2, id, 1);
        assertEquals(404, uploadTo(bid, MEMBER2, id, "a.pdf", pdf("Upload to deleted item")).getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 파일이_없으면_400이다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        MvcResult r = send(multipart(sd(bid) + "/items/" + id + "/files"), MEMBER2, "sd_upload");
        assertEquals(400, r.getResponse().getStatus());
    }

    // void_attach_dropsReady
    @Test
    public void 짝지은_파일을_기존_삭제로_지우면_MISSING이_되고_삭제한_파일_목록에_보인다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        linkOk(bid, f, id);
        assertEquals("READY", itemOf(list(bid, MEMBER2), id).path("status").asText());
        MvcResult v = postJson("/bidcases/" + bid + "/prep/attachments/" + f + "/void", MEMBER2, "{}");
        assertEquals(text(v), 200, v.getResponse().getStatus());
        JsonNode l = list(bid, MEMBER2);
        JsonNode it = itemOf(l, id);
        assertEquals("MISSING", it.path("status").asText());
        assertEquals(0, it.path("files").size());
        assertEquals(1, it.path("voided_files").size());
        assertEquals(0, l.path("summary").path("req_ready").asInt());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE ITEM_ID=? AND VALID_YN=1", id));   // 짝은 남는다
        assertEquals(0, l.path("unlinked_files").size());
    }

    // ⑭ 기존 끝점으로 SUBMIT 올리기 → 분류 안 됨
    @Test
    public void 기존_올리기_끝점으로_SUBMIT을_올리면_분류_안_됨에_한_개_보이고_준비됨에는_안_센다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        MvcResult r = uploadPlain(bid, MEMBER2, "SUBMIT", "묶음.pdf", pdf("Bundled submission documents"));
        assertEquals(text(r), 201, r.getResponse().getStatus());
        long f = json(r).path("attach_id").asLong();
        JsonNode l = list(bid, MEMBER2);
        assertEquals(1, l.path("unlinked_files").size());
        assertEquals(f, l.path("unlinked_files").get(0).path("attach_id").asLong());
        assertEquals("MISSING", itemOf(l, id).path("status").asText());
        assertEquals(0, l.path("summary").path("req_ready").asInt());
        linkOk(bid, f, id);
        JsonNode l2 = list(bid, MEMBER2);
        assertEquals(0, l2.path("unlinked_files").size());
        assertEquals("READY", itemOf(l2, id).path("status").asText());
    }

    // ── 짝 바꾸기 ────────────────────────────────────────────────────

    // link_replace
    @Test
    public void 한_파일을_두_서류에_붙이고_빈_배열로_풀고_다시_붙인다() throws Exception {
        String bid = opened();
        long[] ids = addOk(bid, "서류X\n서류Y", "REQ");
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        MvcResult r = linkRaw(bid, MEMBER2, linkBody(f, ids[0], ids[1]));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(f, json(r).path("attach_id").asLong());
        assertEquals(2, json(r).path("item_ids").size());
        JsonNode l = list(bid, MEMBER2);
        assertEquals("READY", itemOf(l, ids[0]).path("status").asText());
        assertEquals("READY", itemOf(l, ids[1]).path("status").asText());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_LINK'", bid));
        linkOk(bid, f);
        JsonNode l2 = list(bid, MEMBER2);
        assertEquals("MISSING", itemOf(l2, ids[0]).path("status").asText());
        assertEquals(1, l2.path("unlinked_files").size());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_UNLINK'", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE ATTACH_ID=? AND VALID_YN=1", f));
        linkOk(bid, f, ids[0]);
        linkOk(bid, f, ids[0]);   // 그대로인 짝은 건드리지 않는다
        assertEquals(3, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_LINK'", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE ATTACH_ID=? AND VALID_YN=1", f));
        assertEquals(4, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_LINK' AND OUTCOME='OK' AND ATTACH_ID=?", bid, f));
    }

    // link_voidedAttach_409_LINK_BAD
    @Test
    public void 삭제한_파일은_짝지을_수_없다_409_LINK_BAD() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        assertEquals(200, postJson("/bidcases/" + bid + "/prep/attachments/" + f + "/void", MEMBER2, "{}").getResponse().getStatus());
        MvcResult r = linkRaw(bid, MEMBER2, linkBody(f, id));
        assertEquals(text(r), 409, r.getResponse().getStatus());
        assertEquals("LINK_BAD", code(json(r)));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE BID_CASE_ID=?", bid));
    }

    // link_noticeAttach_409_LINK_BAD · ⑬ 종류 막기
    @Test
    public void 제출서류나_T4가_아닌_종류의_첨부는_409_LINK_BAD다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        for (String kind : new String[]{"NOTICE", "T3", "BOARD_ADD", "BOARD_RES"}) {
            long f = fakeAttach(bid, kind, MEMBER2);
            MvcResult r = linkRaw(bid, MEMBER2, linkBody(f, id));
            assertEquals(kind + " " + text(r), 409, r.getResponse().getStatus());
            assertEquals(kind, "LINK_BAD", code(json(r)));
        }
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void T4_첨부는_짝지을_수_있고_준비됨으로_세지만_분류_안_됨에는_안_나온다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        long t4 = fakeAttach(bid, "T4", MEMBER2);
        linkOk(bid, t4, id);
        JsonNode l = list(bid, MEMBER2);
        assertEquals("READY", itemOf(l, id).path("status").asText());
        assertEquals("T4", itemOf(l, id).path("files").get(0).path("task_cd").asText());
        linkOk(bid, t4);
        assertEquals(0, list(bid, MEMBER2).path("unlinked_files").size());
    }

    @Test
    public void 짝_바꾸기_입력_검사는_400이다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        assertEquals(400, linkRaw(bid, MEMBER2, linkBody(f, id, id)).getResponse().getStatus());
        assertEquals(400, linkRaw(bid, MEMBER2, linkBody(f, 0)).getResponse().getStatus());
        assertEquals(400, linkRaw(bid, MEMBER2, linkBody(f, -1)).getResponse().getStatus());
        assertEquals(400, linkRaw(bid, MEMBER2, "{\"attach_id\":" + f + "}").getResponse().getStatus());
        assertEquals(400, linkRaw(bid, MEMBER2, "{\"item_ids\":[" + id + "]}").getResponse().getStatus());
        assertEquals(400, linkRaw(bid, MEMBER2, linkBody(0, id)).getResponse().getStatus());
        long[] many = new long[51];
        for (int i = 0; i < many.length; i++) {
            many[i] = id + i + 1;
        }
        assertEquals(400, linkRaw(bid, MEMBER2, linkBody(f, many)).getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 삭제된_서류에_짝을_지으면_409_LINK_BAD다() throws Exception {
        String bid = opened();
        long x = addOne(bid, "서류X", "REQ");
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        delOk(bid, MEMBER2, x, 1);
        MvcResult r = linkRaw(bid, MEMBER2, linkBody(f, x));
        assertEquals(409, r.getResponse().getStatus());
        assertEquals("LINK_BAD", code(json(r)));
    }

    // link_otherCaseAttach_404
    @Test
    public void 다른_건의_첨부로_짝을_지으면_404다() throws Exception {
        String bid = opened();
        String other = opened(INST2, MEMBER2);
        long mine = addOne(bid, "내 서류", "REQ");
        long foreign = fakeAttach(other, "SUBMIT", MEMBER2);
        MvcResult r = linkRaw(bid, MEMBER2, linkBody(foreign, mine));
        assertEquals(text(r), 404, r.getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE ATTACH_ID=?", foreign));
    }

    // link_otherCaseItem_404
    @Test
    public void 다른_건의_서류로_짝을_지으면_404다() throws Exception {
        String bid = opened();
        String other = opened(INST2, MEMBER2);
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        long foreign = addOne(other, "다른 건 서류", "REQ");
        MvcResult r = linkRaw(bid, MEMBER2, linkBody(f, foreign));
        assertEquals(text(r), 404, r.getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE ITEM_ID=?", foreign));
    }

    // ── 상태 ─────────────────────────────────────────────────────────

    // cancelledCase_writes409_readOk · ⑫ 상태
    @Test
    public void 확정됨이나_확정_취소_상태에서는_쓰기가_409이고_읽기는_되며_can_edit이_false다() throws Exception {
        String[] states = {"CONFIRMED", "CANCELLED"};
        for (int si = 0; si < states.length; si++) {
            String st = states[si];
            String bid = si == 0 ? opened() : opened(INST2, MEMBER2);   // 기관당 활성 건은 하나 — 둘째는 다른 기관
            long id = addOne(bid, "서류", "REQ");
            long f = fakeAttach(bid, "SUBMIT", MEMBER2);
            setState(bid, st);
            MvcResult a = add(bid, MEMBER2, "새 서류", "REQ");
            assertEquals(st + text(a), 409, a.getResponse().getStatus());
            assertEquals(st, "STATE_CHANGED", code(json(a)));
            assertEquals(st, 409, edit(bid, id, 1, "바꿈", "REQ").getResponse().getStatus());
            assertEquals(st, 409, delRaw(bid, MEMBER2, id, "{\"base_rev\":1}").getResponse().getStatus());
            assertEquals(st, 409, linkRaw(bid, MEMBER2, linkBody(f, id)).getResponse().getStatus());
            assertEquals(st, 409, uploadTo(bid, MEMBER2, id, "a.pdf", pdf("State blocked upload")).getResponse().getStatus());
            assertEquals(st, 1, aliveItems(bid));
            assertEquals(st, 0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE BID_CASE_ID=?", bid));
            assertEquals(st, 1, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
            assertEquals(st, 1, act(bid, "SD_ITEM_ADD", "BLOCKED"));
            JsonNode l = list(bid, MEMBER2);
            assertFalse(st, l.path("can_edit").asBoolean());
            assertEquals(st, "STATE", l.path("edit_block").asText());
            assertEquals(st, 1, l.path("items").size());
        }
    }

    // ── 집계 ─────────────────────────────────────────────────────────

    // na_excludedFromDenominator / opt_countedSeparately
    @Test
    public void 해당_없음은_분모에서_빠지고_선택은_따로_센다() throws Exception {
        String bid = opened();
        long[] req = addOk(bid, "필수1\n필수2", "REQ");
        long opt = addOne(bid, "선택1", "OPT");
        long na = addOne(bid, "해당없음1", "NA");
        linkOk(bid, fakeAttach(bid, "SUBMIT", MEMBER2), req[0]);
        linkOk(bid, fakeAttach(bid, "SUBMIT", MEMBER2), opt);
        linkOk(bid, fakeAttach(bid, "SUBMIT", MEMBER2), na);
        JsonNode l = list(bid, MEMBER2);
        JsonNode s = l.path("summary");
        assertEquals(4, s.path("listed").asInt());
        assertEquals(2, s.path("req_total").asInt());
        assertEquals(1, s.path("req_ready").asInt());
        assertEquals(1, s.path("opt_total").asInt());
        assertEquals(1, s.path("opt_ready").asInt());
        assertEquals(1, s.path("na_total").asInt());
        assertFalse(s.path("all_ready").asBoolean());
        assertEquals("READY", itemOf(l, req[0]).path("status").asText());
        assertEquals("MISSING", itemOf(l, req[1]).path("status").asText());
        assertEquals("READY", itemOf(l, opt).path("status").asText());
        assertEquals("NA", itemOf(l, na).path("status").asText());   // 파일이 있어도 해당 없음
        linkOk(bid, fakeAttach(bid, "SUBMIT", MEMBER2), req[1]);
        assertTrue(list(bid, MEMBER2).path("summary").path("all_ready").asBoolean());
        long opt2 = addOne(bid, "선택2", "OPT");
        JsonNode l2 = list(bid, MEMBER2);
        assertEquals("EMPTY", itemOf(l2, opt2).path("status").asText());
        assertEquals(2, l2.path("summary").path("opt_total").asInt());
        assertEquals(1, l2.path("summary").path("opt_ready").asInt());
        assertTrue(l2.path("summary").path("all_ready").asBoolean());   // 선택 서류는 분모가 아니다
    }

    // reqZero_listedPositive
    @Test
    public void 필수가_하나도_없으면_listed는_양수이고_req_total은_0이며_all_ready는_false다() throws Exception {
        String bid = opened();
        addOne(bid, "선택1", "OPT");
        addOne(bid, "해당없음1", "NA");
        JsonNode s = list(bid, MEMBER2).path("summary");
        assertEquals(2, s.path("listed").asInt());
        assertEquals(0, s.path("req_total").asInt());
        assertEquals(0, s.path("req_ready").asInt());
        assertFalse(s.path("all_ready").asBoolean());
    }

    // ── 감사 ─────────────────────────────────────────────────────────

    // audit_screenButton_valid
    @Test
    public void 끝점마다_자기_버튼이_화면_prep_detail과_함께_유효로_남는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");                    // sd_add
        list(bid, MEMBER2);                                       // sd_open
        assertEquals(200, edit(bid, id, 1, "서류2", "REQ").getResponse().getStatus());   // sd_edit
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        linkOk(bid, f, id);                                       // sd_link
        MvcResult up = uploadTo(bid, MEMBER2, id, "a.pdf", pdf("Audit upload document"));   // sd_upload
        assertEquals(text(up), 201, up.getResponse().getStatus());
        long up1 = json(up).path("attach_id").asLong();
        delOk(bid, MEMBER2, id, 2);                               // sd_del
        String q = "SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME='OK' AND SCREEN_ID='prep_detail'"
                + " AND BUTTON_ID=? AND UI_VALID=1 AND TASK_CD='SUBMIT' AND ACTOR_EMP_NO=?";
        assertEquals(1, count(q, bid, "SD_ITEM_ADD", "sd_add", MEMBER2));
        assertEquals(1, count(q, bid, "SD_LIST", "sd_open", MEMBER2));
        assertEquals(1, count(q, bid, "SD_ITEM_EDIT", "sd_edit", MEMBER2));
        assertEquals(1, count(q, bid, "SD_LINK", "sd_link", MEMBER2));
        assertEquals(1, count(q, bid, "SD_UPLOAD", "sd_upload", MEMBER2));
        assertEquals(1, count(q, bid, "SD_ITEM_DEL", "sd_del", MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_LINK' AND ATTACH_ID=?", bid, f));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_UPLOAD' AND ATTACH_ID=?", bid, up1));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD LIKE 'SD_ITEM%' AND ATTACH_ID IS NOT NULL", bid));
    }

    // audit_wrongButton_unknown · ⑥ 버튼 짝 어긋남
    @Test
    public void 버튼_짝이_어긋나도_요청은_성공하고_감사는_UNKNOWN_무효로_남는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        String q = "SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME='OK' AND SCREEN_ID=? AND BUTTON_ID='UNKNOWN' AND UI_VALID=0";
        // 수정 끝점에 sd_add
        MvcResult e = mockMvc.perform(as(put(sd(bid) + "/items/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(editBody(1, "서류2", "REQ", null, null, null)).header("X-Screen-Id", "prep_detail").header("X-Button-Id", "sd_add"), MEMBER2)).andReturn();
        assertEquals(text(e), 200, e.getResponse().getStatus());
        assertEquals(1, count(q, bid, "SD_ITEM_EDIT", "prep_detail"));
        // 다른 화면 짝 · 일반 첨부 버튼 · 허용 밖 화면 · 머리글 없음
        MvcResult a1 = mockMvc.perform(as(post(sd(bid) + "/items").contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\":\"서류3\",\"kind_cd\":\"REQ\"}").header("X-Screen-Id", "prep_detail").header("X-Button-Id", "attach_upload"), MEMBER2)).andReturn();
        assertEquals(201, a1.getResponse().getStatus());
        assertEquals(1, count(q, bid, "SD_ITEM_ADD", "prep_detail"));
        MvcResult a2 = mockMvc.perform(as(post(sd(bid) + "/items").contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\":\"서류4\",\"kind_cd\":\"REQ\"}").header("X-Screen-Id", "prep_list").header("X-Button-Id", "sd_add"), MEMBER2)).andReturn();
        assertEquals(201, a2.getResponse().getStatus());
        assertEquals(1, count(q, bid, "SD_ITEM_ADD", "prep_list"));
        MvcResult a3 = mockMvc.perform(as(post(sd(bid) + "/items").contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\":\"서류5\",\"kind_cd\":\"REQ\"}").header("X-Screen-Id", "evil\tscreen").header("X-Button-Id", "sd_add"), MEMBER2)).andReturn();
        assertEquals(201, a3.getResponse().getStatus());
        MvcResult a4 = postJson(sd(bid) + "/items", MEMBER2, "{\"lines\":\"서류6\",\"kind_cd\":\"REQ\"}");
        assertEquals(201, a4.getResponse().getStatus());
        assertEquals(2, count(q, bid, "SD_ITEM_ADD", "UNKNOWN"));
        // 읽기 끝점의 옛 호환(refresh)은 없다
        MvcResult g = mockMvc.perform(as(get(sd(bid)).header("X-Screen-Id", "prep_detail").header("X-Button-Id", "refresh"), MEMBER2)).andReturn();
        assertEquals(200, g.getResponse().getStatus());
        assertEquals(1, count(q, bid, "SD_LIST", "prep_detail"));
    }

    // accessLog_noBodyValues
    @Test
    public void 접근_이력에는_서류_이름이_없다() throws Exception {
        String bid = opened();
        MvcResult r = add(bid, MEMBER2, "접근이력에없어야할이름", "REQ");
        assertEquals(201, r.getResponse().getStatus());
        String detail = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='POST' AND REQ_PATH=? ORDER BY LOG_ID DESC",
                String.class, sd(bid) + "/items").get(0);
        assertTrue(detail, detail.startsWith("prep case=" + bid));
        assertTrue(detail, detail.endsWith("code=SD_ITEM_ADD"));
        assertFalse(detail, detail.contains("접근이력에없어야할이름"));
    }

    // ── 이력 공개 범위 ───────────────────────────────────────────────

    // history_docReason_visibleToAssignee
    @Test
    public void 제출서류_이력_사유는_담당자와_팀장_부장에게_보인다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "옛이름", "REQ");
        assertEquals(200, edit(bid, id, 1, "새이름", "REQ").getResponse().getStatus());
        for (String emp : new String[]{MEMBER2, LEAD, HEAD}) {
            List<JsonNode> add = events(bid, emp, "DOC_ADD");
            assertEquals(emp, 1, add.size());
            assertEquals(emp, "#" + id + " 옛이름", add.get(0).path("reason").asText());
            assertEquals(emp, "제출서류 추가", add.get(0).path("event_name").asText());
            assertEquals(emp, "SUBMIT", add.get(0).path("task_cd").asText());
            List<JsonNode> ed = events(bid, emp, "DOC_EDIT");
            assertEquals(emp, 1, ed.size());
            assertTrue(emp, ed.get(0).path("reason").asText().endsWith("이름: 옛이름→새이름"));
        }
    }

    // history_docReason_hiddenFromConfirmedStateMember
    @Test
    public void 확정됨_상태의_담당_아닌_영업팀원에게는_제출서류_사유가_가려진다() throws Exception {
        String bid = confirm(MEMBER, INST);   // 확정됨 — 영업팀 전원이 이력을 본다
        String at = "2026-11-29T10:00:00+09:00";
        jdbc.update("INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, TASK_CD, REASON, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)"
                + " VALUES (?, 'DOC_ADD', 'IN_PROGRESS', 'IN_PROGRESS', 'SUBMIT', '#1 가상제출서류이름', ?, 0, ?)", bid, MEMBER2, at);
        flushCache();
        for (String emp : new String[]{MEMBER, MEMBER2}) {
            MvcResult h = getAs("/bidcases/" + bid + "/prep/history", emp);
            assertEquals(emp, 200, h.getResponse().getStatus());
            assertFalse(emp, text(h).contains("가상제출서류이름"));
            List<JsonNode> ev = events(bid, emp, "DOC_ADD");
            assertEquals(emp, 1, ev.size());
            assertTrue(emp, ev.get(0).path("reason").isNull());
        }
        for (String emp : new String[]{LEAD, HEAD}) {
            assertEquals(emp, "#1 가상제출서류이름", events(bid, emp, "DOC_ADD").get(0).path("reason").asText());
        }
    }
}
