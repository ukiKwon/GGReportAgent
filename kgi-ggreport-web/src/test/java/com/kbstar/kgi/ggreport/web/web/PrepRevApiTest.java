package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 첨부 판(版) 이력 + 5·6·7단계 문서 확정본(123, 사용자 12-22 [함께 작성하기] 최소 범위).
 * 준비·도우미는 PrepAttachProposalKindsApiTest 방식을 복사했다(L01 가상 조직·건 A 진행 중). 시험 설정에서 ggreport.prep-rev-enabled=true.
 * 등장인물: 1대리 3918264(담당 영업)·2번째 담당 3361829·비담당 영업 7742059·디자이너 7130526(열람 불가).
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class PrepRevApiTest {

    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String M3 = "7742059";
    private static final String DESIGNER = "7130526";
    private static final String INST = "nowon";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private BidTargetSettings settings;
    @Autowired private AppProperties appProps;
    private final ObjectMapper om = new ObjectMapper();

    private String bid;

    @Before
    public void 준비() throws Exception {
        appProps.setPrepRevEnabled(true);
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
        MvcResult r = postJson("/preps", MEMBER, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(body(r), 201, status(r));
        bid = json(r).path("bid_case_id").asText();
        jdbc.update("UPDATE BID_PREP SET STATE_CD = 'IN_PROGRESS' WHERE BID_CASE_ID = ?", bid);
        jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID, GROUP_VER, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, 1, ?, ?, ?, ?)",
                bid, MEMBER, "2026-12-04T00:00:00+09:00", MEMBER, "2026-12-04T00:00:00+09:00");
        for (String emp : new String[] {MEMBER, MEMBER2}) {
            jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID, EMP_NO, ACTIVE_YN, ASSIGNED_BY, ASSIGNED_AT) VALUES (?, ?, 1, ?, ?)",
                    bid, emp, MEMBER, "2026-12-04T00:00:00+09:00");
        }
        flushCache();
    }

    @After
    public void 스위치_복원() {
        appProps.setPrepRevEnabled(true);   // 시험 설정 기본값 — 10번이 끈 것을 되돌린다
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

    /** 오류 본문은 {"detail": {code, message, ...}} 로 온다. */
    private String code(MvcResult r) throws Exception {
        return json(r).path("detail").path("code").asText();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args).intValue();
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, String emp) {
        return b.header("X-Emp-No", emp);
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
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

    private String listPath() {
        return "/bidcases/" + bid + "/prep/attachments";
    }

    private MvcResult upload(String emp, String task, String text) throws Exception {
        return mockMvc.perform(multipart(listPath())
                .file(new MockMultipartFile("file", "문서.docx", "application/octet-stream", docx(text)))
                .param("task_cd", task).header("X-Emp-No", emp)).andReturn();
    }

    private long uploaded(String emp, String task, String text) throws Exception {
        MvcResult r = upload(emp, task, text);
        assertEquals(body(r), 201, status(r));
        return json(r).path("attach_id").asLong();
    }

    private MvcResult uploadRev(String emp, long revOf, String baseRev, String force, String text) throws Exception {
        MockHttpServletRequestBuilder b = multipart(listPath())
                .file(new MockMultipartFile("file", "문서.docx", "application/octet-stream", docx(text)))
                .param("rev_of", String.valueOf(revOf)).header("X-Emp-No", emp);
        if (baseRev != null) {
            b.param("base_rev", baseRev);
        }
        if (force != null) {
            b.param("force", force);
        }
        return mockMvc.perform(b).andReturn();
    }

    private long revUploaded(String emp, long revOf, String baseRev, String text) throws Exception {
        MvcResult r = uploadRev(emp, revOf, baseRev, null, text);
        assertEquals(body(r), 201, status(r));
        return json(r).path("attach_id").asLong();
    }

    private MvcResult confirmPut(long id, String emp) throws Exception {
        return mockMvc.perform(as(put(listPath() + "/" + id + "/confirmed"), emp)).andReturn();
    }

    private MvcResult confirmDelete(long id, String emp) throws Exception {
        return mockMvc.perform(as(delete(listPath() + "/" + id + "/confirmed"), emp)).andReturn();
    }

    private JsonNode row(JsonNode list, long id) {
        for (JsonNode n : list) {
            if (n.path("attach_id").asLong() == id) {
                return n;
            }
        }
        return null;
    }

    private int superseded(long id) {
        return count("SELECT SUPERSEDED_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id);
    }

    /** 과제 행(T3)이 없으면 만든다 — T3 확정본 지정(기존 끝점)을 시험하기 위해. */
    private void ensureT3Task() throws Exception {
        if (count("SELECT COUNT(*) FROM BID_PREP_TASK WHERE BID_CASE_ID=? AND TASK_CD='T3'", bid) == 0) {
            jdbc.update("INSERT INTO BID_PREP_TASK (BID_CASE_ID, TASK_CD, SORT_NO, KIND_CD, JUDGE_CD, DONE_YN) VALUES (?, 'T3', 3, 'REQUIRED', 'MANUAL', 0)", bid);
        }
        flushCache();
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void rev_upload_creates_rev2_and_supersedes() throws Exception {
        MvcResult r1 = upload(MEMBER, "FIN_DOC", "판1");
        assertEquals(body(r1), 201, status(r1));
        long id1 = json(r1).path("attach_id").asLong();
        assertEquals(1, json(r1).path("rev_no").asInt());
        MvcResult r2 = uploadRev(MEMBER, id1, "1", null, "판2");
        assertEquals(body(r2), 201, status(r2));
        long id2 = json(r2).path("attach_id").asLong();
        assertEquals(2, json(r2).path("rev_no").asInt());
        assertEquals(id1, json(r2).path("root_attach_id").asLong());
        assertEquals(id1, json(r2).path("superseded_attach_id").asLong());
        assertFalse(json(r2).path("forced").asBoolean());
        assertEquals(1, superseded(id1));
        assertEquals(0, superseded(id2));
        assertEquals(id1, jdbc.queryForObject("SELECT ROOT_ATTACH_ID FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", Long.class, id2).longValue());
        assertEquals(2, count("SELECT REV_NO FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id2));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='REV_UPLOAD' AND ATTACH_ID=? AND FROM_ATTACH_ID=?", bid, id2, id1));
    }

    @Test
    public void list_hides_superseded() throws Exception {
        for (String kind : new String[] {"T3", "FIN_DOC", "BIZ_DOC", "BOARD_ADD"}) {
            long id1 = uploaded(MEMBER, kind, kind + " 판1");
            long id2 = revUploaded(MEMBER, id1, "1", kind + " 판2");
            JsonNode list = json(getAs(listPath(), MEMBER));
            assertTrue(kind, row(list, id1) == null);
            JsonNode one = row(list, id2);
            assertTrue(kind, one != null);
            assertEquals(kind, 2, one.path("rev_no").asInt());
            assertFalse(kind, one.path("superseded").asBoolean());
        }
    }

    @Test
    public void stale_base_rev_409_with_latest_info() throws Exception {
        long id1 = uploaded(MEMBER, "FIN_DOC", "판1");
        revUploaded(MEMBER, id1, "1", "판2");
        int before = count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid);
        MvcResult r = uploadRev(MEMBER2, id1, "1", null, "판3");
        assertEquals(body(r), 409, status(r));
        assertEquals("REV_STALE", code(r));
        JsonNode d = json(r).path("detail");
        assertEquals(2, d.path("latest_rev").asInt());
        assertFalse(d.path("uploaded_by_name").asText().isEmpty());
        assertFalse(d.path("uploaded_at").asText().isEmpty());
        assertFalse(body(r), body(r).contains("emp_no"));
        assertEquals(before, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void stale_with_force_uploads_next_rev() throws Exception {
        long id1 = uploaded(MEMBER, "FIN_DOC", "판1");
        long id2 = revUploaded(MEMBER, id1, "1", "판2");
        MvcResult r = uploadRev(MEMBER2, id1, "1", "true", "판3");
        assertEquals(body(r), 201, status(r));
        assertEquals(3, json(r).path("rev_no").asInt());
        assertTrue(json(r).path("forced").asBoolean());
        assertEquals(1, superseded(id2));
    }

    @Test
    public void revisions_list_and_old_rev_download() throws Exception {
        long id1 = uploaded(MEMBER, "FIN_DOC", "판1");
        long id2 = revUploaded(MEMBER, id1, "1", "판2");
        MvcResult r = getAs(listPath() + "/" + id2 + "/revisions", MEMBER);
        assertEquals(body(r), 200, status(r));
        JsonNode a = json(r);
        assertEquals(2, a.size());
        assertEquals(id2, a.get(0).path("attach_id").asLong());
        assertFalse(a.get(0).path("superseded").asBoolean());
        assertEquals(id1, a.get(1).path("attach_id").asLong());
        assertTrue(a.get(1).path("superseded").asBoolean());
        MvcResult old = getAs(listPath() + "/" + id1 + "/content", MEMBER);
        assertEquals(200, status(old));
        assertTrue(old.getResponse().getContentAsByteArray().length > 0);
        assertEquals(jdbc.queryForObject("SELECT SIZE_BYTES FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", Long.class, id1).longValue(),
                old.getResponse().getContentAsByteArray().length);
        assertEquals(404, status(getAs(listPath() + "/" + id2 + "/revisions", DESIGNER)));
    }

    @Test
    public void confirm_doc_flag_moves_and_logs() throws Exception {
        long a = uploaded(MEMBER, "BIZ_DOC", "문서 A");
        long b = uploaded(MEMBER, "BIZ_DOC", "문서 B");
        MvcResult ra = confirmPut(a, MEMBER);
        assertEquals(body(ra), 200, status(ra));
        assertTrue(json(ra).path("confirmed").asBoolean());
        assertTrue(row(json(getAs(listPath(), MEMBER)), a).path("confirmed").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_CONFIRM' AND ATTACH_ID=?", bid, a));
        assertEquals(200, status(confirmPut(b, MEMBER)));
        JsonNode list = json(getAs(listPath(), MEMBER));
        assertFalse(row(list, a).path("confirmed").asBoolean());
        assertTrue(row(list, b).path("confirmed").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_CONFIRM' AND ATTACH_ID=? AND FROM_ATTACH_ID=?", bid, b, a));
        // 옛 판 확정 시도 — c1 → c2 로 올린 뒤 c1(옛 판)
        long c1 = uploaded(MEMBER, "FIN_DOC", "문서 C1");
        revUploaded(MEMBER, c1, "1", "문서 C2");
        MvcResult old = confirmPut(c1, MEMBER);
        assertEquals(body(old), 409, status(old));
        assertEquals("ATTACH_NOT_ELIGIBLE", code(old));
        // 해제
        MvcResult del = confirmDelete(b, MEMBER);
        assertEquals(body(del), 200, status(del));
        assertFalse(json(del).path("confirmed").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='ATTACH_UNCONFIRM' AND ATTACH_ID=?", bid, b));
        MvcResult again = confirmDelete(b, MEMBER);
        assertEquals(body(again), 409, status(again));
        assertEquals("STATE_CHANGED", code(again));
    }

    @Test
    public void confirmed_doc_blocks_new_rev_and_void_until_cleared() throws Exception {
        long id = uploaded(MEMBER, "BOARD_ADD", "추가 자료");
        assertEquals(200, status(confirmPut(id, MEMBER)));
        MvcResult up = uploadRev(MEMBER, id, "1", null, "새 판");
        assertEquals(body(up), 409, status(up));
        assertEquals("ATTACH_IN_USE", code(up));
        MvcResult v = postJson(listPath() + "/" + id + "/void", MEMBER, "{\"reason\":\"교체\"}");
        assertEquals(body(v), 409, status(v));
        assertEquals("ATTACH_IN_USE", code(v));
        assertEquals(200, status(confirmDelete(id, MEMBER)));
        MvcResult ok = uploadRev(MEMBER, id, "1", null, "새 판");
        assertEquals(body(ok), 201, status(ok));
    }

    @Test
    public void t3_rev_flow_with_existing_confirmed_file() throws Exception {
        ensureT3Task();
        String t3Path = "/bidcases/" + bid + "/prep/tasks/T3/confirmed-file";
        long id1 = uploaded(MEMBER, "T3", "T3 판1");
        MvcResult set = mockMvc.perform(as(put(t3Path).contentType(MediaType.APPLICATION_JSON)
                .content("{\"attach_id\":" + id1 + "}"), MEMBER)).andReturn();
        assertEquals(body(set), 200, status(set));
        MvcResult blocked = uploadRev(MEMBER, id1, "1", null, "T3 판2");
        assertEquals(body(blocked), 409, status(blocked));
        assertEquals("ATTACH_IN_USE", code(blocked));
        assertEquals(200, status(mockMvc.perform(as(delete(t3Path), MEMBER)).andReturn()));
        long id2 = revUploaded(MEMBER, id1, "1", "T3 판2");
        MvcResult oldSet = mockMvc.perform(as(put(t3Path).contentType(MediaType.APPLICATION_JSON)
                .content("{\"attach_id\":" + id1 + "}"), MEMBER)).andReturn();
        assertEquals(body(oldSet), 409, status(oldSet));
        assertEquals("ATTACH_NOT_ELIGIBLE", code(oldSet));
        MvcResult newSet = mockMvc.perform(as(put(t3Path).contentType(MediaType.APPLICATION_JSON)
                .content("{\"attach_id\":" + id2 + "}"), MEMBER)).andReturn();
        assertEquals(body(newSet), 200, status(newSet));
    }

    @Test
    public void guards_403_400_409_404() throws Exception {
        long fin = uploaded(MEMBER, "FIN_DOC", "판1");
        assertEquals(403, status(uploadRev(M3, fin, "1", null, "x")));
        MvcResult noBase = uploadRev(MEMBER, fin, null, null, "x");
        assertEquals(body(noBase), 400, status(noBase));
        assertEquals("BAD_VALUE", code(noBase));
        MvcResult zero = uploadRev(MEMBER, fin, "0", null, "x");
        assertEquals(body(zero), 400, status(zero));
        assertEquals("BAD_VALUE", code(zero));
        long notice = uploaded(MEMBER, "NOTICE", "공고");
        MvcResult nk = uploadRev(MEMBER, notice, "1", null, "x");
        assertEquals(body(nk), 409, status(nk));
        assertEquals("ATTACH_NOT_ELIGIBLE", code(nk));
        assertEquals(409, status(uploadRev(MEMBER, 999999L, "1", null, "x")));
        long res = uploaded(MEMBER, "BIZ_RES", "결과");
        MvcResult rr = confirmPut(res, MEMBER);
        assertEquals(body(rr), 409, status(rr));
        assertEquals("ATTACH_NOT_ELIGIBLE", code(rr));
    }

    @Test
    public void switch_off_list_rows_have_no_rev_keys() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        appProps.setPrepRevEnabled(false);
        MvcResult r = getAs(listPath(), MEMBER);
        assertEquals(body(r), 200, status(r));
        JsonNode one = row(json(r), id);
        assertTrue(one != null);
        assertFalse(one.has("rev_no"));
        assertFalse(one.has("root_attach_id"));
        assertFalse(one.has("superseded"));
        assertTrue(one.has("confirmed"));
    }

    @Test
    public void base_rev_greater_than_latest_is_400() throws Exception {
        long id1 = uploaded(MEMBER, "FIN_DOC", "판1");
        int before = count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid);
        MvcResult r = uploadRev(MEMBER, id1, "5", null, "판2");
        assertEquals(body(r), 400, status(r));
        assertEquals("BAD_VALUE", code(r));
        assertEquals(before, count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
    }

    @Test
    public void force_upload_log_reason_is_forced() throws Exception {
        long id1 = uploaded(MEMBER, "FIN_DOC", "판1");
        long id2 = revUploaded(MEMBER, id1, "1", "판2");
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='REV_UPLOAD' AND ATTACH_ID=? AND REASON IS NOT NULL", bid, id2));
        MvcResult r = uploadRev(MEMBER2, id1, "1", "true", "판3");
        assertEquals(body(r), 201, status(r));
        long id3 = json(r).path("attach_id").asLong();
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='REV_UPLOAD' AND ATTACH_ID=? AND REASON='FORCED'", bid, id3));
    }

    @Test
    public void other_case_attach_id_is_not_reachable_from_this_case() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "다른 건 문서");
        jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID, INSTITUTION_ID, STATE_CD, CONFIRMED_BY, CONFIRMED_AT, UPDATED_BY, UPDATED_AT)"
                + " VALUES ('rev-test-case-b', 'jongno', 'IN_PROGRESS', ?, '2026-12-04T00:00:00+09:00', ?, '2026-12-04T00:00:00+09:00')", MEMBER, MEMBER);
        jdbc.update("UPDATE BID_PREP_ATTACH SET BID_CASE_ID = 'rev-test-case-b' WHERE ATTACH_ID = ?", id);   // 이 첨부는 이제 건 B 소속
        flushCache();
        MvcResult rev = uploadRev(MEMBER, id, "1", null, "x");
        assertEquals(body(rev), 409, status(rev));
        assertEquals("ATTACH_NOT_ELIGIBLE", code(rev));
        assertEquals(404, status(getAs(listPath() + "/" + id + "/revisions", MEMBER)));
        assertEquals(404, status(confirmPut(id, MEMBER)));
        assertEquals(404, status(confirmDelete(id, MEMBER)));
    }

    @Test
    public void non_assignee_confirm_put_delete_403() throws Exception {
        long id = uploaded(MEMBER, "BIZ_DOC", "문서");
        assertEquals(403, status(confirmPut(id, M3)));
        assertEquals(200, status(confirmPut(id, MEMBER)));
        assertEquals(403, status(confirmDelete(id, M3)));
        assertEquals(1, count("SELECT CONFIRMED_YN FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", id));
    }

    @Test
    public void switch_off_returns_404_feature_off() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        appProps.setPrepRevEnabled(false);
        MvcResult up = uploadRev(MEMBER, id, "1", null, "판2");
        assertEquals(body(up), 404, status(up));
        assertEquals("FEATURE_OFF", code(up));
        MvcResult rv = getAs(listPath() + "/" + id + "/revisions", MEMBER);
        assertEquals(404, status(rv));
        assertEquals("FEATURE_OFF", code(rv));
        MvcResult cf = confirmPut(id, MEMBER);
        assertEquals(404, status(cf));
        assertEquals("FEATURE_OFF", code(cf));
    }
}
