package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
 * NEXT 133 11단계 제출서류 서버(069~071·075·076) — 목록·추가·수정·삭제·준비됨 체크(파일 올리기 없음, 사용자 11-29)·권한 순서·감사·이력 공개 범위.
 * 시드: 영업팀원 3918264·3361829·7742059·2189346 의 팀장 5047192, 팀원 없는 다른 팀 영업팀장 5640327, 영업부장 2674805, 디자이너 7130526.
 * 시험 트랜잭션이 하나라 서비스가 던진 오류 앞에서 쓴 행은 롤백되지 않는다 — 실패 케이스는 그 앞에서 쓴 것이 없는 순서로만 단언한다.
 * 남은 첨부·옛 짝 시험은 BID_PREP_ATTACH·BID_PREP_DOC_LINK 행을 직접 넣는다(디스크 파일 없음). 직접 넣은 뒤에는 MyBatis 캐시를 비운다(flushCache).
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
        ObjectNode n = OM.createObjectNode().put("lines", lines).put("kind_cd", kind);
        if ("NA".equals(kind)) {
            n.put("na_reason_cd", "01");
        }
        return addRaw(bid, emp, n.toString());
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
        if ("NA".equals(kind)) {
            n.put("na_reason_cd", "01");
        }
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

    private MvcResult unuseRaw(String bid, String emp, Object id, String body) throws Exception {
        return sendJson(post(sd(bid) + "/items/" + id + "/unuse"), emp, "sd_unuse", body);
    }

    private JsonNode unuseOk(String bid, String emp, Object id, int rev) throws Exception {
        MvcResult r = unuseRaw(bid, emp, id, "{\"base_rev\":" + rev + "}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
    }

    private MvcResult restoreRaw(String bid, String emp, Object id, String body) throws Exception {
        return sendJson(post(sd(bid) + "/items/" + id + "/restore"), emp, "sd_restore", body);
    }

    private JsonNode restoreOk(String bid, String emp, Object id, int rev) throws Exception {
        MvcResult r = restoreRaw(bid, emp, id, "{\"base_rev\":" + rev + "}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
    }

    private MvcResult checkRaw(String bid, String emp, Object id, String body) throws Exception {
        return sendJson(put(sd(bid) + "/items/" + id + "/check"), emp, "sd_check", body);
    }

    private JsonNode checkOk(String bid, long id, int rev, boolean on) throws Exception {
        MvcResult r = checkRaw(bid, MEMBER2, id, "{\"base_rev\":" + rev + ",\"checked\":" + on + "}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return json(r);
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
        assertTrue(v.path("unlinked_files").isMissingNode());
        JsonNode s = v.path("summary");
        for (String k : new String[]{"listed", "req_total", "req_ready", "opt_total", "opt_ready", "na_total"}) {
            assertTrue(k, s.path(k).isNumber());
            assertEquals(k, 0, s.path(k).asInt());
        }
        assertFalse(s.path("all_ready").asBoolean());
        assertEquals(50, v.path("limits").path("max_items").asInt());
        assertEquals(50, v.path("limits").path("items_left").asInt());
        JsonNode rs = v.path("na_reasons");
        assertEquals(2, rs.size());
        assertEquals("01", rs.get(0).path("code").asText());
        assertEquals("제출 예외", rs.get(0).path("name").asText());
        assertEquals("02", rs.get(1).path("code").asText());
        assertEquals("자료 없음", rs.get(1).path("name").asText());
        for (String k : new String[]{"attach_max", "attach_left", "attach_mb_left"}) {
            assertTrue(k, v.path("limits").path(k).isMissingNode());
        }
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
        checkOk(bid, ids[0], 1, true);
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
    public void 목록_항목은_위치_이름_구분_상태_체크_키를_갖고_파일_키는_없다() throws Exception {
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
        assertFalse(it.path("checked").asBoolean());
        for (String k : new String[]{"checked_by", "checked_at", "checked_emp_verified"}) {
            assertTrue(k, it.path(k).isMissingNode());
        }
        assertTrue(it.path("na_reason_cd").isNull());
        assertTrue(it.path("na_reason_name").isNull());
        for (String k : new String[]{"files", "voided_files", "del_void_count", "del_keep_count"}) {
            assertTrue(k, it.path(k).isMissingNode());
        }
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
    public void 쓰기_끝점_네_개는_같은_순서로_막힌다_부장과_팀장은_403_다른_팀_팀장과_무관한_사람은_404() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        for (String emp : new String[]{HEAD, LEAD, LEAD2, MEMBER, DESIGNER}) {
            int expect = HEAD.equals(emp) || LEAD.equals(emp) ? 403 : 404;
            assertEquals(emp + " add", expect, add(bid, emp, "새 서류", "REQ").getResponse().getStatus());
            assertEquals(emp + " edit", expect, editRaw(bid, emp, id, editBody(1, "바꿈", "REQ", null, null, null)).getResponse().getStatus());
            assertEquals(emp + " unuse", expect, unuseRaw(bid, emp, id, "{\"base_rev\":1}").getResponse().getStatus());
            assertEquals(emp + " restore", expect, restoreRaw(bid, emp, id, "{\"base_rev\":1}").getResponse().getStatus());
            assertEquals(emp + " check", expect, checkRaw(bid, emp, id, "{\"base_rev\":1,\"checked\":true}").getResponse().getStatus());
        }
        assertEquals(1, aliveItems(bid));
        assertEquals("서류", jdbc.queryForObject("SELECT DOC_NAME FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
        assertEquals(1, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        assertEquals(0, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    /** 12-08 — 담당자 변경은 팀장 결재(12-22 — 같은 팀이면 바로 반영 DIRECT). 결재형이면 영업팀장이 승인한다. */
    private void changeAndApprove(String path, String emp, String body) throws Exception {
        MvcResult r = postJson(path, emp, body);
        assertEquals(text(r), 200, r.getResponse().getStatus());
        if (!"APPROVAL".equals(json(r).path("mode").asText())) {
            return;
        }
        MvcResult d = postJson("/approval-requests/" + json(r).path("req_id").asLong() + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}");
        assertEquals(text(d), 200, d.getResponse().getStatus());
    }

    @Test
    public void 담당자가_바뀌면_옛_담당자는_못_고치고_새_담당자가_옛_항목을_고친다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "옛 담당이 적은 서류", "REQ");
        String path = "/bidcases/" + bid + "/prep/assignees/change";
        changeAndApprove(path, MEMBER2, "{\"add_emp_nos\":" + arr(MEMBER) + ",\"reason\":\"함께 맡음\"}");
        changeAndApprove(path, MEMBER, "{\"remove_emp_nos\":" + arr(MEMBER2) + ",\"reason\":\"업무 조정\"}");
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

    // 서류 이름이 바뀌면 '준비됨'을 푼다(사용자 결정 ⓐ, security L2) — 구분 등만 바뀌면 유지
    @Test
    public void 체크된_서류의_이름을_바꾸면_체크가_풀리고_rev는_한_번만_오르고_구분만_바꾸면_체크가_유지된다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "옛이름", "REQ");
        JsonNode on = checkOk(bid, id, 1, true).path("item");
        assertTrue(on.path("checked").asBoolean());
        assertEquals(2, on.path("rev_no").asInt());
        // 구분만 바꾸면 체크 유지
        MvcResult kindOnly = editRaw(bid, MEMBER2, id, editBody(2, "옛이름", "OPT", null, null, null));
        assertEquals(text(kindOnly), 200, kindOnly.getResponse().getStatus());
        assertTrue(json(kindOnly).path("item").path("checked").asBoolean());
        assertEquals(3, json(kindOnly).path("item").path("rev_no").asInt());
        // 이름을 바꾸면 체크 해제
        MvcResult r = editRaw(bid, MEMBER2, id, editBody(3, "새이름", "OPT", null, null, null));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        JsonNode item = json(r).path("item");
        assertFalse(item.path("checked").asBoolean());
        assertEquals("EMPTY", item.path("status").asText());   // 앞에서 구분을 선택(OPT)으로 바꿨으므로 체크가 풀리면 EMPTY
        assertEquals(4, item.path("rev_no").asInt());
        assertEquals(0, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        assertEquals(4, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        String reason = jdbc.queryForList("SELECT REASON FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_EDIT' ORDER BY LOG_ID DESC", String.class, bid).get(0);
        assertEquals("#" + id + " 바뀐 칸: 이름, 이름: 옛이름→새이름, 체크 해제", reason);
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
        assertEquals(404, unuseRaw(bid, MEMBER2, theirs, "{\"base_rev\":1}").getResponse().getStatus());
        assertEquals(404, restoreRaw(bid, MEMBER2, theirs, "{\"base_rev\":1}").getResponse().getStatus());
        assertEquals(404, checkRaw(bid, MEMBER2, theirs, "{\"base_rev\":1,\"checked\":true}").getResponse().getStatus());
        for (String bad : new String[]{"abc", "-1", "1x", "999999999"}) {
            assertEquals(bad, 404, editRaw(bid, MEMBER2, bad, body).getResponse().getStatus());
            assertEquals(bad, 404, unuseRaw(bid, MEMBER2, bad, "{\"base_rev\":1}").getResponse().getStatus());
            assertEquals(bad, 404, restoreRaw(bid, MEMBER2, bad, "{\"base_rev\":1}").getResponse().getStatus());
            assertEquals(bad, 404, checkRaw(bid, MEMBER2, bad, "{\"base_rev\":1,\"checked\":true}").getResponse().getStatus());
        }
        assertEquals("다른 건 서류", jdbc.queryForObject("SELECT DOC_NAME FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, theirs));
        assertEquals("내 서류", jdbc.queryForObject("SELECT DOC_NAME FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, mine));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID IN (?, ?)", bid, other));
    }

    // ── 미사용으로·준비 서류로 올리기(084 — 지우기 대신) ─────────────────────────

    @Test
    public void 낡은_base_rev의_미사용은_409이고_base_rev가_없으면_400이다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류A", "REQ");
        assertEquals(200, edit(bid, id, 1, "서류A2", "REQ").getResponse().getStatus());
        for (boolean unuse : new boolean[]{true, false}) {
            MvcResult stale = unuse ? unuseRaw(bid, MEMBER2, id, "{\"base_rev\":1}") : restoreRaw(bid, MEMBER2, id, "{\"base_rev\":1}");
            assertEquals(409, stale.getResponse().getStatus());
            assertEquals("STALE", code(json(stale)));
            assertEquals(2, json(stale).path("detail").path("rev_no").asInt());
            assertEquals(400, (unuse ? unuseRaw(bid, MEMBER2, id, "{}") : restoreRaw(bid, MEMBER2, id, "{}")).getResponse().getStatus());
            assertEquals(400, (unuse ? unuseRaw(bid, MEMBER2, id, "{\"base_rev\":0}") : restoreRaw(bid, MEMBER2, id, "{\"base_rev\":0}")).getResponse().getStatus());
        }
        assertEquals(0, count("SELECT UNUSED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    @Test
    public void 미사용으로_옮기면_집계에서_빠지고_체크값과_위치는_그대로이며_되돌리면_그대로_돌아온다() throws Exception {
        String bid = opened();
        long[] ids = addOk(bid, "미사용될서류\n서류B\n서류C", "REQ");
        checkOk(bid, ids[0], 1, true);                                         // 체크한 뒤 미사용으로 — 체크값은 그대로 둔다
        JsonNode d = unuseOk(bid, MEMBER2, ids[0], 2);
        assertEquals(ids[0], d.path("item").path("item_id").asLong());
        assertTrue(d.path("item").path("unused").asBoolean());
        assertTrue("체크값 유지", d.path("item").path("checked").asBoolean());
        assertEquals(1, d.path("item").path("position").asInt());             // 번호는 미사용을 포함해 고정
        assertEquals(2, d.path("summary").path("listed").asInt());
        assertEquals(2, d.path("summary").path("req_total").asInt());
        assertEquals(0, d.path("summary").path("req_ready").asInt());
        assertEquals(1, d.path("summary").path("unused_total").asInt());
        assertEquals(48, d.path("limits").path("items_left").asInt());
        assertFalse("응답에 사번이 없다", d.toString().contains(MEMBER2));
        JsonNode l = list(bid, MEMBER2);
        assertEquals(Arrays.asList("서류B", "서류C"), names(l));
        assertEquals(1, l.path("unused_items").size());
        assertEquals(ids[0], l.path("unused_items").path(0).path("item_id").asLong());
        assertEquals(Arrays.asList(2, 3), Arrays.asList(l.path("items").path(0).path("position").asInt(), l.path("items").path(1).path("position").asInt()));
        assertEquals(1, count("SELECT VALID_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", ids[0]));   // 행은 그대로 살아 있다
        assertEquals(1, count("SELECT UNUSED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", ids[0]));
        assertEquals(1, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", ids[0]));
        assertEquals(MEMBER2, jdbc.queryForObject("SELECT UNUSED_BY FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, ids[0]));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_UNUSE' AND REASON=?", bid, "#" + ids[0] + " 미사용될서류"));
        assertEquals(1, act(bid, "SD_ITEM_UNUSE", "OK"));
        // 같은 판으로 또 누르면 no-op — 이력은 늘지 않는다(새 base_rev)
        unuseOk(bid, MEMBER2, ids[0], 3);
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_UNUSE'", bid));
        assertEquals(3, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", ids[0]));
        // 낡은 판은 409
        assertEquals(409, unuseRaw(bid, MEMBER2, ids[0], "{\"base_rev\":2}").getResponse().getStatus());
        // 되돌리기 — 원래 자리·체크 그대로
        JsonNode r = restoreOk(bid, MEMBER2, ids[0], 3);
        assertFalse(r.path("item").path("unused").asBoolean());
        assertEquals(1, r.path("item").path("position").asInt());
        assertEquals("READY", r.path("item").path("status").asText());
        assertEquals(3, r.path("summary").path("req_total").asInt());
        assertEquals(1, r.path("summary").path("req_ready").asInt());
        assertEquals(0, r.path("summary").path("unused_total").asInt());
        assertEquals(Arrays.asList("미사용될서류", "서류B", "서류C"), names(list(bid, MEMBER2)));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_RESTORE'", bid));
        assertEquals(1, act(bid, "SD_ITEM_RESTORE", "OK"));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_DEL'", bid));
    }

    @Test
    public void 미사용_서류는_수정과_체크가_409_UNUSED이고_예전_delete_끝점은_없다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        unuseOk(bid, MEMBER2, id, 1);
        MvcResult e = editRaw(bid, MEMBER2, id, editBody(2, "바꿈", "REQ", null, null, null));
        assertEquals(409, e.getResponse().getStatus());
        assertEquals("UNUSED", code(json(e)));
        assertFalse("오류에 새 이름이 없다", text(e).contains("바꿈"));
        MvcResult c = checkRaw(bid, MEMBER2, id, "{\"base_rev\":2,\"checked\":true}");
        assertEquals(409, c.getResponse().getStatus());
        assertEquals("UNUSED", code(json(c)));
        assertEquals(0, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        assertEquals(2, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        // 낡은 판이면 UNUSED 보다 STALE 이 먼저다
        assertEquals("STALE", code(json(editRaw(bid, MEMBER2, id, editBody(1, "바꿈", "REQ", null, null, null)))));
        int s = sendJson(post(sd(bid) + "/items/" + id + "/delete"), MEMBER2, "sd_del", "{\"base_rev\":2}").getResponse().getStatus();
        assertTrue("delete " + s, s == 404 || s == 405);
        assertEquals(1, aliveItems(bid));
        assertEquals(1, count("SELECT VALID_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    @Test
    public void 준비_목록_50개_한도는_미사용을_빼고_세고_미사용_포함_100개가_하드캡이다() throws Exception {
        String bid = opened();
        StringBuilder five = new StringBuilder();
        for (int i = 1; i <= 50; i++) {
            five.append("서류").append(i).append('\n');
        }
        long[] ids = addOk(bid, five.toString(), "REQ");                      // 준비 목록 50 — 가득
        assertEquals(409, add(bid, MEMBER2, "하나더", "REQ").getResponse().getStatus());
        unuseOk(bid, MEMBER2, ids[0], 1);                                     // 미사용으로 옮기면 한 자리가 난다
        assertEquals(1, list(bid, MEMBER2).path("limits").path("items_left").asInt());
        long extra = addOne(bid, "새서류", "REQ");
        assertEquals(0, list(bid, MEMBER2).path("limits").path("items_left").asInt());
        // 가득 찬 준비 목록에는 되돌릴 자리가 없다
        MvcResult full = restoreRaw(bid, MEMBER2, ids[0], "{\"base_rev\":2}");
        assertEquals(409, full.getResponse().getStatus());
        assertEquals("ITEM_LIMIT", code(json(full)));
        assertEquals(1, count("SELECT UNUSED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", ids[0]));
        assertTrue(extra > 0);
        // 미사용을 계속 쌓아도 전체 행은 100개를 넘지 못한다 — 49개를 더 미사용으로 옮기고 채워서 100 에 닿으면 막힌다
        for (int i = 1; i < 50; i++) {
            unuseOk(bid, MEMBER2, ids[i], 1);
        }
        StringBuilder more = new StringBuilder();
        for (int i = 1; i <= 49; i++) {
            more.append("추가").append(i).append('\n');
        }
        long[] more49 = addOk(bid, more.toString(), "REQ");                   // 준비 목록 1 + 49 = 50, 전체 51+49 = 100
        assertEquals(100, aliveItems(bid));
        unuseOk(bid, MEMBER2, more49[0], 1);                                  // 준비 목록 49 — 50 한도에는 한 자리가 남지만 전체 100 은 가득
        MvcResult cap = add(bid, MEMBER2, "백한번째", "REQ");
        assertEquals(409, cap.getResponse().getStatus());
        assertEquals("ITEM_LIMIT", code(json(cap)));
        assertEquals(49, json(cap).path("detail").path("current").asInt());
        assertEquals(0, json(cap).path("detail").path("can_add").asInt());
        assertEquals(100, aliveItems(bid));
        assertEquals(1, list(bid, MEMBER2).path("limits").path("items_left").asInt());   // items_left 는 준비 목록 기준
    }

    // 11-29: 서류를 미사용으로 옮겨도 첨부와 옛 짝 행은 건드리지 않는다 — '서류를_미사용으로_옮겨도_첨부와_옛_짝_행은_그대로다' 시험이 고정한다(아래 '준비됨 체크' 구역).

    // ── 준비됨 체크(사용자 11-29) ─────────────────────────────────────

    @Test
    public void 체크하면_READY가_되고_rev가_오르며_이력과_감사가_남는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "사업자등록증", "REQ");
        JsonNode v = checkOk(bid, id, 1, true);
        JsonNode it = v.path("item");
        assertEquals("READY", it.path("status").asText());
        assertTrue(it.path("checked").asBoolean());
        assertTrue(it.path("checked_by").isMissingNode());
        assertTrue(it.path("checked_at").isMissingNode());
        assertTrue(it.path("checked_emp_verified").isMissingNode());
        assertEquals(2, it.path("rev_no").asInt());
        assertEquals(1, v.path("summary").path("req_ready").asInt());
        assertTrue(it.path("files").isMissingNode());
        assertEquals(1, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        assertEquals(MEMBER2, jdbc.queryForObject("SELECT CHECKED_BY FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_CHECK' AND REASON=?", bid, "#" + id + " 사업자등록증"));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_ITEM_CHECK' AND OUTCOME='OK' AND SCREEN_ID='prep_detail'"
                + " AND BUTTON_ID='sd_check' AND UI_VALID=1 AND TASK_CD='SUBMIT'", bid));
        assertEquals("READY", itemOf(list(bid, MEMBER2), id).path("status").asText());
    }

    @Test
    public void 체크를_풀면_MISSING이고_체크한_사람이_비며_DOC_UNCHECK가_남는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "사업자등록증", "REQ");
        checkOk(bid, id, 1, true);
        JsonNode v = checkOk(bid, id, 2, false);
        JsonNode it = v.path("item");
        assertEquals("MISSING", it.path("status").asText());
        assertFalse(it.path("checked").asBoolean());
        assertTrue(it.path("checked_by").isMissingNode());
        assertTrue(it.path("checked_at").isMissingNode());
        assertTrue(it.path("checked_emp_verified").isMissingNode());
        assertEquals(3, it.path("rev_no").asInt());
        assertEquals(0, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        assertEquals(MEMBER2, jdbc.queryForObject("SELECT CHECKED_BY FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));   // 마지막으로 바꾼 사람
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_UNCHECK'", bid));
    }

    @Test
    public void 같은_값의_체크는_rev와_이력_없이_감사만_남는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        JsonNode v = checkOk(bid, id, 1, false);
        assertEquals(1, v.path("item").path("rev_no").asInt());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD IN ('DOC_CHECK','DOC_UNCHECK')", bid));
        assertEquals(1, act(bid, "SD_ITEM_CHECK", "OK"));
        assertEquals(1, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    @Test
    public void 낡은_base_rev의_체크는_409_STALE이고_현재_rev_no를_알린다() throws Exception {
        String bid = opened2();
        long id = addOne(bid, "서류", "REQ");
        assertEquals(200, edit(bid, id, 1, "새이름", "REQ").getResponse().getStatus());
        MvcResult stale = checkRaw(bid, MEMBER2, id, "{\"base_rev\":1,\"checked\":true}");
        assertEquals(text(stale), 409, stale.getResponse().getStatus());
        assertEquals("STALE", code(json(stale)));
        assertEquals(2, json(stale).path("detail").path("rev_no").asInt());
        assertEquals(0, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        // 담당자 둘 — M3 가 먼저 체크하면 MEMBER2 가 낡은 판으로 해제해도 409
        MvcResult m3 = checkRaw(bid, M3, id, "{\"base_rev\":2,\"checked\":true}");
        assertEquals(text(m3), 200, m3.getResponse().getStatus());
        MvcResult late = checkRaw(bid, MEMBER2, id, "{\"base_rev\":2,\"checked\":false}");
        assertEquals(text(late), 409, late.getResponse().getStatus());
        assertEquals(1, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    @Test
    public void 체크_입력_검사는_400이다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "비밀서류이름", "REQ");
        String[] bodies = {"{}", "{\"checked\":true}", "{\"base_rev\":0,\"checked\":true}", "{\"base_rev\":1}",
                "{\"base_rev\":1,\"checked\":\"true\"}", "{\"base_rev\":1,\"checked\":1}", "{\"base_rev\":1,\"checked\":null}", ""};
        for (String body : bodies) {
            MvcResult r = checkRaw(bid, MEMBER2, id, body);
            assertEquals(body, 400, r.getResponse().getStatus());
            assertEquals(body, "BAD_VALUE", code(json(r)));
            assertFalse(body, text(r).contains("비밀서류이름"));
        }
        assertEquals(0, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
        assertEquals(1, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    @Test
    public void 체크의_권한_순서는_다른_쓰기와_같다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        String body = "{\"base_rev\":1,\"checked\":true}";
        assertEquals(403, checkRaw(bid, HEAD, id, body).getResponse().getStatus());
        assertEquals(403, checkRaw(bid, LEAD, id, body).getResponse().getStatus());
        for (String emp : new String[]{LEAD2, MEMBER, DESIGNER}) {
            assertEquals(emp, 404, checkRaw(bid, emp, id, body).getResponse().getStatus());
        }
        assertEquals(401, checkRaw(bid, null, id, body).getResponse().getStatus());
        assertEquals(1, actBy(bid, "SD_ITEM_CHECK", "DENIED", LEAD));
        assertEquals(1, actBy(bid, "SD_ITEM_CHECK", "HIDDEN", LEAD2));
        assertEquals(0, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    @Test
    public void 예전에_삭제된_항목_체크는_404다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        jdbc.update("UPDATE BID_PREP_DOC_ITEM SET VALID_YN=0, REV_NO=2 WHERE ITEM_ID=?", id);   // 084 앞 /delete 가 남긴 행(지금은 서버가 VALID_YN=0 을 만들지 않는다)
        flushCache();
        assertEquals(404, checkRaw(bid, MEMBER2, id, "{\"base_rev\":2,\"checked\":true}").getResponse().getStatus());
        assertEquals(404, unuseRaw(bid, MEMBER2, id, "{\"base_rev\":2}").getResponse().getStatus());
        assertEquals(404, restoreRaw(bid, MEMBER2, id, "{\"base_rev\":2}").getResponse().getStatus());
    }

    @Test
    public void 해당_없음은_체크해도_NA이고_분모분자에서_빠진다_구분을_바꾸면_저장된_체크가_따라간다() throws Exception {
        String bid = opened();
        long na = addOne(bid, "해당없음서류", "NA");
        JsonNode v = checkOk(bid, na, 1, true);
        assertEquals("NA", v.path("item").path("status").asText());
        assertEquals(1, v.path("summary").path("na_total").asInt());
        assertEquals(0, v.path("summary").path("req_ready").asInt());
        long id = addOne(bid, "구분바꿀서류", "REQ");
        checkOk(bid, id, 1, true);
        assertEquals(200, edit(bid, id, 2, "구분바꿀서류", "OPT").getResponse().getStatus());
        JsonNode l = list(bid, MEMBER2);
        assertEquals("READY", itemOf(l, id).path("status").asText());
        assertEquals(1, l.path("summary").path("opt_ready").asInt());
        assertEquals(0, l.path("summary").path("req_total").asInt());
        assertEquals(200, edit(bid, id, 3, "구분바꿀서류", "NA").getResponse().getStatus());
        assertEquals("NA", itemOf(list(bid, MEMBER2), id).path("status").asText());
    }

    @Test
    public void 서류를_미사용으로_옮겨도_첨부와_옛_짝_행은_그대로다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        long f = fakeAttach(bid, "SUBMIT", MEMBER2);
        jdbc.update("INSERT INTO BID_PREP_DOC_LINK (BID_CASE_ID, ITEM_ID, ATTACH_ID, VALID_YN, LINKED_BY, LINKED_AT, LINKED_VERIFIED) VALUES (?,?,?,1,?,?,0)",
                bid, id, f, MEMBER2, Times.nowIso());
        flushCache();
        assertEquals("MISSING", itemOf(list(bid, MEMBER2), id).path("status").asText());   // 옛 짝은 준비됨이 아니다
        JsonNode d = unuseOk(bid, MEMBER2, id, 1);
        assertEquals(3, d.size());
        assertTrue(d.has("item") && d.has("summary") && d.has("limits"));
        assertEquals(1, attachValid(f));
        assertEquals(1, count("SELECT VALID_YN FROM BID_PREP_DOC_LINK WHERE ITEM_ID=? AND ATTACH_ID=?", id, f));
    }

    @Test
    public void 없앤_올리기와_짝_끝점은_쓰기를_하지_않는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        MockHttpServletRequestBuilder up = multipart(sd(bid) + "/items/" + id + "/files")
                .file(new MockMultipartFile("file", "a.pdf", "application/octet-stream", pdf("Removed endpoint upload sample")));
        int s1 = send(up, MEMBER2, "sd_upload").getResponse().getStatus();
        assertTrue("files " + s1, s1 == 404 || s1 == 405);
        int s2 = sendJson(put(sd(bid) + "/links"), MEMBER2, "sd_link", "{\"attach_id\":1,\"item_ids\":[" + id + "]}").getResponse().getStatus();
        assertTrue("links " + s2, s2 == 404 || s2 == 405);
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_DOC_LINK WHERE BID_CASE_ID=?", bid));
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD IN ('SD_UPLOAD','SD_LINK')", bid));
    }

    @Test
    public void 일반_첨부_끝점은_SUBMIT_종류를_더_받지_않는다() throws Exception {
        String bid = opened();
        MvcResult r = uploadPlain(bid, MEMBER2, "SUBMIT", "묶음.pdf", pdf("Bundled submission documents"));
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void 접근_이력에는_체크한_서류_이름이_없다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "접근이력에없어야할체크이름", "REQ");
        checkOk(bid, id, 1, true);
        String detail = jdbc.queryForList("SELECT DETAIL FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND HTTP_METHOD='PUT' AND REQ_PATH=? ORDER BY LOG_ID DESC",
                String.class, sd(bid) + "/items/" + id + "/check").get(0);
        assertTrue(detail, detail.startsWith("prep case=" + bid));
        assertTrue(detail, detail.endsWith("code=SD_ITEM_CHECK"));
        assertFalse(detail, detail.contains("접근이력에없어야할체크이름"));
    }

    @Test
    public void 버튼_짝이_어긋난_체크도_성공하고_UNKNOWN_무효로_남는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        MvcResult r = mockMvc.perform(as(put(sd(bid) + "/items/" + id + "/check").contentType(MediaType.APPLICATION_JSON)
                .content("{\"base_rev\":1,\"checked\":true}").header("X-Screen-Id", "prep_detail").header("X-Button-Id", "sd_edit"), MEMBER2)).andReturn();
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='SD_ITEM_CHECK' AND OUTCOME='OK'"
                + " AND SCREEN_ID='prep_detail' AND BUTTON_ID='UNKNOWN' AND UI_VALID=0", bid));
    }

    @Test
    public void 체크_이력_사유는_담당자와_팀장_부장에게_보인다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "체크서류", "REQ");
        checkOk(bid, id, 1, true);
        checkOk(bid, id, 2, false);
        for (String emp : new String[]{MEMBER2, LEAD, HEAD}) {
            List<JsonNode> on = events(bid, emp, "DOC_CHECK");
            assertEquals(emp, 1, on.size());
            assertEquals(emp, "#" + id + " 체크서류", on.get(0).path("reason").asText());
            assertEquals(emp, "제출서류 준비 체크", on.get(0).path("event_name").asText());
            List<JsonNode> off = events(bid, emp, "DOC_UNCHECK");
            assertEquals(emp, 1, off.size());
            assertEquals(emp, "제출서류 준비 체크 해제", off.get(0).path("event_name").asText());
        }
    }

    @Test
    public void 확정됨_상태의_담당_아닌_영업팀원에게는_체크_이력_사유가_가려진다() throws Exception {
        String bid = confirm(MEMBER, INST);
        String at = "2026-11-29T10:00:00+09:00";
        jdbc.update("INSERT INTO BID_PREP_LOG (BID_CASE_ID, EVENT_CD, FROM_STATE, TO_STATE, TASK_CD, REASON, ACTOR_EMP_NO, EMP_VERIFIED, LOGGED_AT)"
                + " VALUES (?, 'DOC_CHECK', 'IN_PROGRESS', 'IN_PROGRESS', 'SUBMIT', '#1 가상체크서류이름', ?, 0, ?)", bid, MEMBER2, at);
        flushCache();
        for (String emp : new String[]{MEMBER, MEMBER2}) {
            MvcResult h = getAs("/bidcases/" + bid + "/prep/history", emp);
            assertEquals(emp, 200, h.getResponse().getStatus());
            assertFalse(emp, text(h).contains("가상체크서류이름"));
            List<JsonNode> ev = events(bid, emp, "DOC_CHECK");
            assertEquals(emp, 1, ev.size());
            assertTrue(emp, ev.get(0).path("reason").isNull());
        }
        for (String emp : new String[]{LEAD, HEAD}) {
            assertEquals(emp, "#1 가상체크서류이름", events(bid, emp, "DOC_CHECK").get(0).path("reason").asText());
        }
    }

    // ── 076 해당 없음 사유 ───────────────────────────────────────────

    private String lastEditReason(String bid) {
        return jdbc.queryForList("SELECT REASON FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_EDIT' ORDER BY LOG_ID DESC", String.class, bid).get(0);
    }

    private void setReasonEnabled(String code, int enabled) throws Exception {
        jdbc.update("UPDATE COMMON_CODE SET ENABLED=? WHERE CODE_GROUP='PREP_DOC_NA_REASON' AND CODE=?", enabled, code);
        flushCache();
    }

    private static String naBody(String reasonJson) {
        return "{\"lines\":\"서류\",\"kind_cd\":\"NA\"" + (reasonJson == null ? "" : ",\"na_reason_cd\":" + reasonJson) + "}";
    }

    @Test
    public void 해당_없음_추가는_사유가_필수이고_모르는_코드와_꺼진_코드는_400이다() throws Exception {
        String bid = opened();
        setReasonEnabled("02", 0);
        for (String v : new String[]{null, "\"\"", "\"  \"", "\"99\"", "\"01'--\"", "\"0123456789A\"", "1", "\"02\""}) {
            MvcResult r = addRaw(bid, MEMBER2, naBody(v));
            assertEquals(String.valueOf(v), 400, r.getResponse().getStatus());
            assertEquals(String.valueOf(v), "BAD_VALUE", code(json(r)));
            assertFalse(String.valueOf(v), text(r).contains("99"));
        }
        assertEquals(0, aliveItems(bid));
    }

    // security 12-01 — 형식이 어긋난 값(JSON 불리언·배열·객체·소문자·전각)은 전부 400
    @Test
    public void 사유_코드가_불리언_배열_객체_소문자_전각이면_400이다() throws Exception {
        String bid = opened();
        for (String v : new String[]{"true", "[]", "{}", "\"o1\"", "\"０１\""}) {
            MvcResult r = addRaw(bid, MEMBER2, naBody(v));
            assertEquals(String.valueOf(v), 400, r.getResponse().getStatus());
        }
        assertEquals(0, aliveItems(bid));
        long id = addOne(bid, "서류A", "NA");   // 사유 01 로 한 건 만들고 수정에서도 같은 값들을 막는다
        for (String v : new String[]{"true", "[]", "{}", "\"o1\"", "\"０１\""}) {
            String body = "{\"base_rev\":1,\"name\":\"서류A\",\"kind_cd\":\"NA\",\"na_reason_cd\":" + v + "}";
            assertEquals(String.valueOf(v), 400, editRaw(bid, MEMBER2, id, body).getResponse().getStatus());
        }
        assertEquals(1, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    @Test
    public void 해당_없음이_아닌_서류에_사유를_보내면_400이고_빈_문자열은_받는다() throws Exception {
        String bid = opened();
        MvcResult bad = addRaw(bid, MEMBER2, "{\"lines\":\"서류\",\"kind_cd\":\"REQ\",\"na_reason_cd\":\"01\"}");
        assertEquals(text(bad), 400, bad.getResponse().getStatus());
        assertEquals(0, aliveItems(bid));
        assertEquals(201, addRaw(bid, MEMBER2, "{\"lines\":\"서류1\",\"kind_cd\":\"REQ\",\"na_reason_cd\":\"\"}").getResponse().getStatus());
        assertEquals(201, addRaw(bid, MEMBER2, "{\"lines\":\"서류2\",\"kind_cd\":\"OPT\"}").getResponse().getStatus());
        assertEquals(2, count("SELECT COUNT(*) FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=? AND NA_REASON_CD IS NULL", bid));
    }

    @Test
    public void 해당_없음_추가는_사유_코드와_이름이_목록에_실리고_이력에_코드가_남는다() throws Exception {
        String bid = opened();
        MvcResult r = addRaw(bid, MEMBER2, "{\"lines\":\"서류\",\"kind_cd\":\"NA\",\"na_reason_cd\":\"02\"}");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        JsonNode a = json(r).path("added").get(0);
        long id = a.path("item_id").asLong();
        assertEquals("02", a.path("na_reason_cd").asText());
        assertEquals("자료 없음", a.path("na_reason_name").asText());
        assertEquals("02", jdbc.queryForObject("SELECT NA_REASON_CD FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='DOC_ADD' AND REASON=?", bid, "#" + id + " 서류, 사유: 02"));
    }

    @Test
    public void 코드표에_행을_더하면_서버_수정_없이_고를_수_있다() throws Exception {
        String bid = opened();
        jdbc.update("INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_DOC_NA_REASON', '03', '가상 사유', 3, 1, '2026-11-29T00:00:00+09:00')");
        flushCache();
        JsonNode rs = list(bid, MEMBER2).path("na_reasons");
        assertEquals(3, rs.size());
        assertEquals("03", rs.get(2).path("code").asText());
        assertEquals(201, addRaw(bid, MEMBER2, naBody("\"03\"")).getResponse().getStatus());
    }

    // security 12-01 — 형식에 안 맞는 코드표 행은 고르면 400 이라 고르기 목록에서 뺀다
    @Test
    public void 형식에_안_맞는_코드표_행은_고르기_목록에_없다() throws Exception {
        String bid = opened();
        jdbc.update("INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_DOC_NA_REASON', 'abc', '소문자 코드', 3, 1, '2026-11-29T00:00:00+09:00')");
        jdbc.update("INSERT INTO COMMON_CODE (CODE_GROUP, CODE, CODE_NAME, SORT_NO, ENABLED, UPDATED_AT) VALUES ('PREP_DOC_NA_REASON', 'ABCDEFGHIJK', '열한 자', 4, 1, '2026-11-29T00:00:00+09:00')");
        flushCache();
        JsonNode rs = list(bid, MEMBER2).path("na_reasons");
        assertEquals(2, rs.size());
        assertEquals("01", rs.get(0).path("code").asText());
        assertEquals("02", rs.get(1).path("code").asText());
    }

    @Test
    public void 꺼진_사유는_고르기_목록에서_빠지지만_저장된_항목의_이름은_보인다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "NA");   // 01
        assertEquals(201, addRaw(bid, MEMBER2, "{\"lines\":\"서류B\",\"kind_cd\":\"NA\",\"na_reason_cd\":\"02\"}").getResponse().getStatus());
        setReasonEnabled("02", 0);
        JsonNode l = list(bid, MEMBER2);
        assertEquals(1, l.path("na_reasons").size());
        assertEquals("01", l.path("na_reasons").get(0).path("code").asText());
        JsonNode b = null;
        for (JsonNode it : l.path("items")) {
            if ("서류B".equals(it.path("name").asText())) {
                b = it;
            }
        }
        assertEquals("02", b.path("na_reason_cd").asText());
        assertEquals("자료 없음", b.path("na_reason_name").asText());
        assertEquals("01", itemOf(l, id).path("na_reason_cd").asText());
    }

    @Test
    public void 저장된_사유가_꺼져도_그대로_두는_수정은_되고_꺼진_사유로_바꾸는_수정은_400이다() throws Exception {
        String bid = opened();
        long keep = addOne(bid, "서류A", "NA");
        long other = addOne(bid, "서류B", "NA");
        MvcResult up = editRaw(bid, MEMBER2, keep, "{\"base_rev\":1,\"name\":\"서류A\",\"kind_cd\":\"NA\",\"na_reason_cd\":\"02\"}");
        assertEquals(text(up), 200, up.getResponse().getStatus());
        setReasonEnabled("02", 0);
        MvcResult same = editRaw(bid, MEMBER2, keep, "{\"base_rev\":2,\"name\":\"서류A\",\"kind_cd\":\"NA\",\"na_reason_cd\":\"02\",\"memo\":\"참고\"}");
        assertEquals(text(same), 200, same.getResponse().getStatus());
        assertEquals(3, json(same).path("item").path("rev_no").asInt());
        MvcResult swap = editRaw(bid, MEMBER2, other, "{\"base_rev\":1,\"name\":\"서류B\",\"kind_cd\":\"NA\",\"na_reason_cd\":\"02\"}");
        assertEquals(text(swap), 400, swap.getResponse().getStatus());
        assertEquals("01", jdbc.queryForObject("SELECT NA_REASON_CD FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, other));
    }

    @Test
    public void 구분을_NA에서_바꾸면_사유가_지워지고_이력에_구분_사유가_남는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "NA");
        MvcResult r = editRaw(bid, MEMBER2, id, editBody(1, "서류", "REQ", null, null, null));
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertTrue(json(r).path("item").path("na_reason_cd").isNull());
        assertNull(jdbc.queryForObject("SELECT NA_REASON_CD FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
        assertEquals("#" + id + " 바뀐 칸: 구분·사유, 사유: 01→없음", lastEditReason(bid));
    }

    @Test
    public void 사유만_바꾸면_바뀐_칸_사유로_남고_rev가_오른다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "NA");
        MvcResult r = editRaw(bid, MEMBER2, id, "{\"base_rev\":1,\"name\":\"서류\",\"kind_cd\":\"NA\",\"na_reason_cd\":\"02\"}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        assertEquals(2, json(r).path("item").path("rev_no").asInt());
        assertEquals("#" + id + " 바뀐 칸: 사유, 사유: 01→02", lastEditReason(bid));
    }

    // security 12-01 — 이력 사유는 200자에서 잘린다: 사유 코드가 이름 앞에 와서 긴 이름에도 잘려 나가지 않는다
    @Test
    public void 긴_이름과_사유를_같이_바꿔도_사유_코드는_이력에_남는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, repeat("가", 100), "NA");
        MvcResult r = editRaw(bid, MEMBER2, id, "{\"base_rev\":1,\"name\":\"" + repeat("나", 100) + "\",\"kind_cd\":\"NA\",\"na_reason_cd\":\"02\"}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        String reason = lastEditReason(bid);
        assertTrue(reason, reason.startsWith("#" + id + " 바뀐 칸: 이름·사유, 사유: 01→02, 이름: "));
        assertTrue(reason, reason.codePointCount(0, reason.length()) <= 200);
    }

    @Test
    public void NA로_바꾸면서_사유가_없으면_400이고_아무것도_바뀌지_않는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        MvcResult r = editRaw(bid, MEMBER2, id, "{\"base_rev\":1,\"name\":\"서류\",\"kind_cd\":\"NA\"}");
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("BAD_VALUE", code(json(r)));
        assertEquals("REQ", jdbc.queryForObject("SELECT KIND_CD FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
        assertEquals(1, count("SELECT REV_NO FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
    }

    @Test
    public void 사유가_없는_옛_NA_항목은_사유_미입력으로_보이고_체크는_되며_고치려면_사유가_필요하다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        jdbc.update("UPDATE BID_PREP_DOC_ITEM SET KIND_CD='NA' WHERE ITEM_ID=?", id);   // 076 이전 행 흉내
        flushCache();
        JsonNode it = itemOf(list(bid, MEMBER2), id);
        assertEquals("NA", it.path("kind_cd").asText());
        assertTrue(it.path("na_reason_cd").isNull());
        assertTrue(it.path("na_reason_name").isNull());
        assertEquals(200, checkRaw(bid, MEMBER2, id, "{\"base_rev\":1,\"checked\":true}").getResponse().getStatus());
        MvcResult noReason = editRaw(bid, MEMBER2, id, "{\"base_rev\":2,\"name\":\"서류\",\"kind_cd\":\"NA\",\"memo\":\"참고\"}");
        assertEquals(text(noReason), 400, noReason.getResponse().getStatus());
        MvcResult ok = editRaw(bid, MEMBER2, id, "{\"base_rev\":2,\"name\":\"서류\",\"kind_cd\":\"NA\",\"na_reason_cd\":\"01\"}");
        assertEquals(text(ok), 200, ok.getResponse().getStatus());
        assertTrue(lastEditReason(bid), lastEditReason(bid).contains("사유: 없음→01"));
    }

    @Test
    public void 쓰기_응답_어디에도_체크한_사람이_없다() throws Exception {
        String bid = opened();
        MvcResult a = add(bid, MEMBER2, "서류", "REQ");
        long id = json(a).path("added").get(0).path("item_id").asLong();
        MvcResult c = checkRaw(bid, MEMBER2, id, "{\"base_rev\":1,\"checked\":true}");
        MvcResult e = editRaw(bid, MEMBER2, id, editBody(2, "서류", "OPT", null, null, null));
        MvcResult d = unuseRaw(bid, MEMBER2, id, "{\"base_rev\":3}");
        for (MvcResult r : new MvcResult[]{a, c, e, d}) {
            String t = text(r);
            assertEquals(t, 200 + (r == a ? 1 : 0), r.getResponse().getStatus());
            for (String k : new String[]{"checked_by", "checked_at", "checked_emp_verified"}) {
                assertFalse(k + " " + t, t.contains(k));
            }
        }
        assertEquals(MEMBER2, jdbc.queryForObject("SELECT CHECKED_BY FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", String.class, id));
    }

    // security 12-01 — 영업팀장(열람만)의 목록에도 체크한 사람 키가 없다
    @Test
    public void 영업팀장_목록_응답에도_체크한_사람_키가_없다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "서류", "REQ");
        checkOk(bid, id, 1, true);
        for (String emp : new String[]{LEAD, HEAD}) {
            MvcResult r = getList(bid, emp);
            assertEquals(emp, 200, r.getResponse().getStatus());
            JsonNode it = itemOf(json(r), id);
            assertTrue(emp, it.path("checked").asBoolean());
            for (String k : new String[]{"checked_by", "checked_at", "checked_emp_verified"}) {
                assertTrue(emp + " " + k, it.path(k).isMissingNode());
                assertFalse(emp + " " + k, text(r).contains(k));
            }
        }
    }

    // security 12-01 — 응답에서는 뺐지만 이력(기록)에는 체크한 사람 사번이 남는다(사용자 결정 '이력 표시는 유지')
    @Test
    public void 체크_뒤_이력_응답에는_행위자_사번이_남는다() throws Exception {
        String bid = opened();
        long id = addOne(bid, "체크서류", "REQ");
        checkOk(bid, id, 1, true);
        for (String emp : new String[]{MEMBER2, LEAD, HEAD}) {
            List<JsonNode> on = events(bid, emp, "DOC_CHECK");
            assertEquals(emp, 1, on.size());
            assertEquals(emp, MEMBER2, on.get(0).path("actor_emp_no").asText());
        }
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
            setState(bid, st);
            MvcResult a = add(bid, MEMBER2, "새 서류", "REQ");
            assertEquals(st + text(a), 409, a.getResponse().getStatus());
            assertEquals(st, "STATE_CHANGED", code(json(a)));
            assertEquals(st, 409, edit(bid, id, 1, "바꿈", "REQ").getResponse().getStatus());
            assertEquals(st, 409, unuseRaw(bid, MEMBER2, id, "{\"base_rev\":1}").getResponse().getStatus());
            assertEquals(st, 409, restoreRaw(bid, MEMBER2, id, "{\"base_rev\":1}").getResponse().getStatus());
            assertEquals(st, 409, checkRaw(bid, MEMBER2, id, "{\"base_rev\":1,\"checked\":true}").getResponse().getStatus());
            assertEquals(st, 1, aliveItems(bid));
            assertEquals(st, 0, count("SELECT CHECKED_YN FROM BID_PREP_DOC_ITEM WHERE ITEM_ID=?", id));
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
        checkOk(bid, req[0], 1, true);
        checkOk(bid, opt, 1, true);
        checkOk(bid, na, 1, true);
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
        assertEquals("NA", itemOf(l, na).path("status").asText());   // 체크해도 해당 없음
        checkOk(bid, req[1], 1, true);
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
        checkOk(bid, id, 2, true);                                // sd_check
        unuseOk(bid, MEMBER2, id, 3);                             // sd_unuse
        restoreOk(bid, MEMBER2, id, 4);                           // sd_restore
        String q = "SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME='OK' AND SCREEN_ID='prep_detail'"
                + " AND BUTTON_ID=? AND UI_VALID=1 AND TASK_CD='SUBMIT' AND ACTOR_EMP_NO=?";
        assertEquals(1, count(q, bid, "SD_ITEM_ADD", "sd_add", MEMBER2));
        assertEquals(1, count(q, bid, "SD_LIST", "sd_open", MEMBER2));
        assertEquals(1, count(q, bid, "SD_ITEM_EDIT", "sd_edit", MEMBER2));
        assertEquals(1, count(q, bid, "SD_ITEM_CHECK", "sd_check", MEMBER2));
        assertEquals(1, count(q, bid, "SD_ITEM_UNUSE", "sd_unuse", MEMBER2));
        assertEquals(1, count(q, bid, "SD_ITEM_RESTORE", "sd_restore", MEMBER2));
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
