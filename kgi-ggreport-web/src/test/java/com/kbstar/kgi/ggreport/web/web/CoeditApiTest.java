package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.config.BidTargetSettings;
import com.kbstar.kgi.ggreport.web.config.BoardWriteLimitFilter;
import com.kbstar.kgi.ggreport.web.service.AccessLogService;
import com.kbstar.kgi.ggreport.web.service.CoeditHealth;
import com.kbstar.kgi.ggreport.web.service.CoeditService;
import com.kbstar.kgi.ggreport.web.support.CoeditTokens;
import com.kbstar.kgi.ggreport.web.support.OnlyOfficeJwt;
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
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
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
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 웹에서 함께 고치기(OnlyOffice Docs 연결, 12-22) — 편집기 설정·파일 제공·저장 콜백.
 * 준비·도우미는 PrepRevApiTest 를 복사했다. 문서 서버는 없다 — 헬스체크는 setForced, 내려받기는 setFetcher 로 바꿔 끼운다.
 * 설정 키는 런타임에 켰다 끈다(시험 설정 파일은 그대로 — 컨텍스트가 갈라지지 않게). 비밀값은 시험용 가짜 문자열이다.
 * JWT 비밀 없이 켜는 시험은 allow-no-jwt=true 로만 켠다(기본 준비). ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class CoeditApiTest {

    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String M3 = "7742059";
    private static final String DESIGNER = "7130526";
    private static final String LEAD = "5047192";   // 같은 팀 영업팀장 — 열람만(담당 아님). 200 이 아니면 이 시험의 view 확인을 다른 열람자로 바꾼다
    private static final String INST = "nowon";
    private static final String DOC = "http://docs.test:8701";
    private static final String APP = "http://app.test:8080";
    private static final String JWT = "test-jwt-not-real";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private BidTargetSettings settings;
    @Autowired private AppProperties appProps;
    @Autowired private CoeditService coedit;
    @Autowired private CoeditHealth health;
    @Autowired private CoeditTokens tokens;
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
        AppProperties.OnlyOffice o = appProps.getOnlyoffice();
        o.setEnabled(true);
        o.setDocServerUrl(DOC);
        o.setAppBaseUrl(APP);
        o.setJwtSecret("");
        o.setAllowNoJwt(true);   // 비밀 없이 켜는 시험은 예외 키로만
        o.setLinkSecret("test-link-secret-not-real");
        health.setForced(true);
        coedit.setFetcher((uri, max) -> docxU("웹에서 고친 내용"));
    }

    @After
    public void 원복() {
        AppProperties.OnlyOffice o = appProps.getOnlyoffice();
        o.setEnabled(false);
        o.setDocServerUrl("");
        o.setAppBaseUrl("");
        o.setJwtSecret("");
        o.setLinkSecret("");
        o.setAllowNoJwt(false);
        health.setForced(null);
        coedit.setFetcher(null);
        appProps.setPrepRevEnabled(true);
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

    private String code(MvcResult r) throws Exception {
        return json(r).path("detail").path("code").asText();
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

    private static byte[] docxU(String t) {
        try { return docx(t); } catch (Exception e) { throw new RuntimeException(e); }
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

    private long uploaded(String emp, String task, String text) throws Exception {
        MvcResult r = mockMvc.perform(multipart(listPath())
                .file(new MockMultipartFile("file", "문서.docx", "application/octet-stream", docx(text)))
                .param("task_cd", task).header("X-Emp-No", emp)).andReturn();
        assertEquals(body(r), 201, status(r));
        return json(r).path("attach_id").asLong();
    }

    private long revUploaded(String emp, long revOf, String baseRev, String text) throws Exception {
        MockHttpServletRequestBuilder b = multipart(listPath())
                .file(new MockMultipartFile("file", "문서.docx", "application/octet-stream", docx(text)))
                .param("rev_of", String.valueOf(revOf)).param("base_rev", baseRev).header("X-Emp-No", emp);
        MvcResult r = mockMvc.perform(b).andReturn();
        assertEquals(body(r), 201, status(r));
        return json(r).path("attach_id").asLong();
    }

    private MvcResult confirmPut(long id, String emp) throws Exception {
        return mockMvc.perform(put(listPath() + "/" + id + "/confirmed").header("X-Emp-No", emp)).andReturn();
    }

    private JsonNode row(JsonNode list, long id) {
        for (JsonNode n : list) {
            if (n.path("attach_id").asLong() == id) {
                return n;
            }
        }
        return null;
    }

    private String cfgPath(long id) {
        return listPath() + "/" + id + "/coedit-config";
    }

    private JsonNode cfg(long id, String emp) throws Exception {
        MvcResult r = getAs(cfgPath(id), emp);
        assertEquals(body(r), 200, status(r));
        return json(r);
    }

    private String pathOf(String abs) {
        assertTrue(abs, abs.startsWith(APP));
        return abs.substring(APP.length());
    }

    private String keyOf(JsonNode cfg) {
        return cfg.path("config").path("document").path("key").asText();
    }

    private String cbPathOf(JsonNode cfg) {
        return pathOf(cfg.path("config").path("editorConfig").path("callbackUrl").asText());
    }

    private MvcResult cb(String path, String json) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private String cbBody(String key, int st, String url, String... users) {
        StringBuilder u = new StringBuilder();
        for (String s : users) {
            u.append(u.length() == 0 ? "" : ",").append('"').append(s).append('"');
        }
        return "{\"key\":\"" + key + "\",\"status\":" + st + ",\"url\":\"" + url + "\",\"filetype\":\"docx\",\"users\":[" + u + "]}";
    }

    private int attachCount() {
        return count("SELECT COUNT(*) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid);
    }

    private int actCount(String action, String outcome) {
        return count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD=? AND OUTCOME=?", bid, action, outcome);
    }

    // ── 시험 ─────────────────────────────────────────────────────────

    @Test
    public void 꺼짐이면_404_목록에_coedit_키도_없다() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        appProps.getOnlyoffice().setEnabled(false);
        MvcResult r = getAs(cfgPath(id), MEMBER);
        assertEquals(body(r), 404, status(r));
        assertEquals("FEATURE_OFF", code(r));
        assertEquals(404, status(mockMvc.perform(get("/coedit/file/" + id + "?t=x")).andReturn()));
        MvcResult c = cb("/coedit/callback/" + id + "?t=x", "{}");
        assertEquals(404, status(c));
        assertEquals(1, json(c).path("error").asInt());
        JsonNode one = row(json(getAs(listPath(), MEMBER)), id);
        assertNotNull(one);
        assertFalse("꺼짐이면 키가 없다 — 화면은 단추를 숨긴다", one.has("coedit"));
        assertFalse("꺼짐이면 문서 서버를 부르지 않고 false", health.isUp());
    }

    @Test
    public void JWT_비밀이_없으면_allow_no_jwt_없이는_꺼진다() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        AppProperties.OnlyOffice o = appProps.getOnlyoffice();
        o.setAllowNoJwt(false);   // enabled=true·주소 있음·비밀 없음
        assertFalse(CoeditService.configured(appProps));
        MvcResult r = getAs(cfgPath(id), MEMBER);
        assertEquals(body(r), 404, status(r));
        assertEquals("FEATURE_OFF", code(r));
        assertFalse(row(json(getAs(listPath(), MEMBER)), id).has("coedit"));
        o.setJwtSecret(JWT);   // 비밀이 있으면 예외 키 없이도 켜진다
        assertTrue(CoeditService.configured(appProps));
        assertEquals("edit", cfg(id, MEMBER).path("mode").asText());
    }

    @Test
    public void 목록_신호는_docx_xlsx_판_종류이고_문서_서버가_살아_있을_때만_true() throws Exception {
        long fin = uploaded(MEMBER, "FIN_DOC", "재무");
        long notice = uploaded(MEMBER, "NOTICE", "공고");
        JsonNode list = json(getAs(listPath(), MEMBER));
        assertTrue(row(list, fin).path("coedit").asBoolean());
        assertTrue(row(list, notice).has("coedit"));   // 켜짐 — 키는 있고 값은 false
        assertFalse(row(list, notice).path("coedit").asBoolean());
        health.setForced(false);   // 문서 서버가 안 닿는다
        JsonNode down = row(json(getAs(listPath(), MEMBER)), fin);
        assertTrue("키는 있고 false — 단추만 숨는다", down.has("coedit"));
        assertFalse(down.path("coedit").asBoolean());
        MvcResult r = getAs(cfgPath(fin), MEMBER);
        assertEquals(body(r), 503, status(r));
        assertEquals("COEDIT_UNAVAILABLE", code(r));
        assertFalse(body(r), body(r).contains("docs.test"));   // 주소를 응답에 싣지 않는다
    }

    @Test
    public void 담당자는_edit_같은_판은_같은_키() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        JsonNode a = cfg(id, MEMBER);
        assertEquals("edit", a.path("mode").asText());
        JsonNode c = a.path("config");
        assertEquals("word", c.path("documentType").asText());
        assertEquals("docx", c.path("document").path("fileType").asText());
        assertTrue(keyOf(a), keyOf(a).matches("gg-" + id + "-1-[0-9a-f]{12}"));
        assertEquals(MEMBER, c.path("editorConfig").path("user").path("id").asText());
        assertTrue(c.path("editorConfig").path("callbackUrl").asText().startsWith(APP + "/coedit/callback/" + id + "?t="));
        assertTrue(c.path("document").path("url").asText().startsWith(APP + "/coedit/file/" + id + "?t="));
        assertFalse("JWT 비밀이 없으면 서명 토큰이 없다", c.has("token"));
        assertEquals(keyOf(a), keyOf(cfg(id, MEMBER2)));
        assertEquals(2, actCount("COEDIT_OPEN", "OK"));   // MEMBER 1번 + MEMBER2 1번
    }

    @Test
    public void 열람자는_view_비담당_열람불가는_404() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        JsonNode v = cfg(id, LEAD);
        assertEquals("view", v.path("mode").asText());
        assertFalse(v.path("config").path("editorConfig").has("callbackUrl"));
        assertFalse(v.path("config").path("document").path("permissions").path("edit").asBoolean());
        assertEquals(404, status(getAs(cfgPath(id), DESIGNER)));
        int m3 = status(getAs(cfgPath(id), M3));
        assertTrue("비담당 영업은 열람 규칙에 따라 200(view) 또는 404", m3 == 404 || "view".equals(cfg(id, M3).path("mode").asText()));
    }

    @Test
    public void 확정본은_view_옛판은_409() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        MvcResult cr = confirmPut(id, MEMBER);
        assertEquals(body(cr), 200, status(cr));
        assertEquals("view", cfg(id, MEMBER).path("mode").asText());
        long id2 = uploaded(MEMBER, "BIZ_DOC", "사업1");
        long id3 = revUploaded(MEMBER, id2, "1", "사업2");
        MvcResult old = getAs(cfgPath(id2), MEMBER);
        assertEquals(body(old), 409, status(old));
        assertEquals("ATTACH_NOT_ELIGIBLE", code(old));
        assertEquals("edit", cfg(id3, MEMBER).path("mode").asText());
    }

    @Test
    public void 파일_링크는_사번_없이_그_첨부_1개만_만료와_용도_확인() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        long other = uploaded(MEMBER, "BIZ_DOC", "다른 문서");
        JsonNode a = cfg(id, MEMBER);
        String url = pathOf(a.path("config").path("document").path("url").asText());
        MvcResult ok = mockMvc.perform(get(url)).andReturn();
        assertEquals(200, status(ok));
        assertEquals(jdbc.queryForObject("SELECT SIZE_BYTES FROM BID_PREP_ATTACH WHERE ATTACH_ID=?", Long.class, id).longValue(),
                ok.getResponse().getContentAsByteArray().length);
        assertEquals("no-store", ok.getResponse().getHeader("Cache-Control"));
        assertEquals(1, actCount("COEDIT_FILE", "OK"));
        String t = url.substring(url.indexOf("?t=") + 3);
        String bad = t.substring(0, t.length() - 1) + (t.endsWith("A") ? "B" : "A");
        assertEquals(403, status(mockMvc.perform(get("/coedit/file/" + id + "?t=" + bad)).andReturn()));
        assertEquals("다른 첨부 번호에는 쓸 수 없다", 403, status(mockMvc.perform(get("/coedit/file/" + other + "?t=" + t)).andReturn()));
        String expired = tokens.issueUntil(CoeditTokens.FILE, bid, id, MEMBER, 1L);
        assertEquals(403, status(mockMvc.perform(get("/coedit/file/" + id + "?t=" + expired)).andReturn()));
        String cbTok = tokens.issue(CoeditTokens.CALLBACK, bid, id, MEMBER, 600);
        assertEquals("콜백용 링크로 파일을 받을 수 없다", 403, status(mockMvc.perform(get("/coedit/file/" + id + "?t=" + cbTok)).andReturn()));
        assertEquals(403, status(mockMvc.perform(get("/coedit/file/" + id)).andReturn()));
    }

    @Test
    public void 콜백_status2는_새_판_하나_재전송은_건너뛴다() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        JsonNode a = cfg(id, MEMBER);
        String path = cbPathOf(a);
        String req = cbBody(keyOf(a), 2, DOC + "/cache/files/x/output.docx", MEMBER);
        int before = attachCount();
        MvcResult r = cb(path, req);
        assertEquals(body(r), 200, status(r));
        assertEquals(0, json(r).path("error").asInt());
        assertEquals(before + 1, attachCount());
        assertEquals(2, count("SELECT MAX(REV_NO) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
        assertEquals(MEMBER, jdbc.queryForObject("SELECT UPLOADED_BY FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND REV_NO=2", String.class, bid));
        assertEquals(0, count("SELECT UPLOADED_VERIFIED FROM BID_PREP_ATTACH WHERE BID_CASE_ID=? AND REV_NO=2", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='REV_UPLOAD' AND REASON='COEDIT'", bid));
        assertEquals(1, actCount("COEDIT_SAVE", "OK"));
        MvcResult again = cb(path, req);   // 문서 서버가 같은 내용을 다시 보냄
        assertEquals(0, json(again).path("error").asInt());
        assertEquals("같은 내용이면 새 판을 만들지 않는다", before + 1, attachCount());
    }

    @Test
    public void 콜백_허용밖_주소는_저장하지_않는다() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        JsonNode a = cfg(id, MEMBER);
        int before = attachCount();
        for (String u : new String[] {"http://evil.test/x", "http://docs.test:9999/x", "http://u@docs.test:8701/x", "file:///etc/passwd"}) {
            MvcResult r = cb(cbPathOf(a), cbBody(keyOf(a), 2, u, MEMBER));
            assertEquals(u, 200, status(r));
            assertEquals(u, 1, json(r).path("error").asInt());
        }
        assertEquals(before, attachCount());
        assertEquals(4, actCount("COEDIT_SAVE", "INVALID"));
    }

    @Test
    public void 콜백_status1_4는_할_일_없음() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        JsonNode a = cfg(id, MEMBER);
        int before = attachCount();
        for (int st : new int[] {1, 4}) {
            MvcResult r = cb(cbPathOf(a), cbBody(keyOf(a), st, DOC + "/x", MEMBER));
            assertEquals(0, json(r).path("error").asInt());
        }
        assertEquals(before, attachCount());
        assertEquals(0, count("SELECT COUNT(*) FROM BID_PREP_ACT WHERE BID_CASE_ID=? AND ACTION_CD='COEDIT_SAVE'", bid));
    }

    @Test
    public void 콜백_JWT_켜면_서명된_본문만() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        appProps.getOnlyoffice().setJwtSecret(JWT);
        JsonNode a = cfg(id, MEMBER);
        assertTrue("설정에 서명 토큰이 있다", a.path("config").has("token"));
        String path = cbPathOf(a);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", keyOf(a));
        m.put("status", 2);
        m.put("url", DOC + "/cache/files/x/output.docx");
        m.put("filetype", "docx");
        m.put("users", Arrays.asList(MEMBER));
        int before = attachCount();
        MvcResult none = cb(path, om.writeValueAsString(m));
        assertEquals("토큰 없는 본문은 거부", 403, status(none));
        assertEquals(before, attachCount());
        Map<String, Object> signed = new LinkedHashMap<>(m);
        signed.put("token", OnlyOfficeJwt.sign(m, "wrong-secret-not-real"));
        assertEquals(403, status(cb(path, om.writeValueAsString(signed))));
        signed.put("token", OnlyOfficeJwt.sign(m, JWT));
        MvcResult ok = cb(path, om.writeValueAsString(signed));
        assertEquals(body(ok), 200, status(ok));
        assertEquals(0, json(ok).path("error").asInt());
        assertEquals(before + 1, attachCount());
        // Authorization: Bearer 방식 — payload 아래에 본문
        coedit.setFetcher((uri, max) -> docxU("웹에서 또 고친 내용"));
        JsonNode a2 = cfg(count("SELECT MAX(ATTACH_ID) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid), MEMBER);
        Map<String, Object> m2 = new LinkedHashMap<>(m);
        m2.put("key", keyOf(a2));
        Map<String, Object> wrap = new LinkedHashMap<>();
        wrap.put("payload", m2);
        MvcResult bearer = mockMvc.perform(post(cbPathOf(a2)).contentType(MediaType.APPLICATION_JSON).content("{}")
                .header("Authorization", "Bearer " + OnlyOfficeJwt.sign(wrap, JWT))).andReturn();
        assertEquals(body(bearer), 200, status(bearer));
        assertEquals(0, json(bearer).path("error").asInt());
        assertEquals(before + 2, attachCount());
    }

    @Test
    public void 설정_서명에는_만료가_들어_있다() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        appProps.getOnlyoffice().setJwtSecret(JWT);
        JsonNode a = cfg(id, MEMBER);
        String token = a.path("config").path("token").asText();
        JsonNode payload = om.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        long now = System.currentTimeMillis() / 1000L;
        long exp = payload.path("exp").asLong();
        assertTrue("exp 가 지금보다 뒤", exp > now);
        assertTrue("exp 는 콜백 TTL(24시간) 안", exp <= now + 24 * 3600L + 5);
        assertFalse("브라우저에 가는 config 자체에는 exp 키를 넣지 않는다", a.path("config").has("exp"));
        assertNotNull(OnlyOfficeJwt.verify(token, JWT));
    }

    @Test
    public void 설정_토큰을_콜백_본문으로_되쓰면_거부() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        appProps.getOnlyoffice().setJwtSecret(JWT);
        JsonNode a = cfg(id, MEMBER);
        String cfgToken = a.path("config").path("token").asText();   // 서명은 맞지만 key·status 가 없는 본문
        int before = attachCount();
        Map<String, Object> reuse = new LinkedHashMap<>();
        reuse.put("token", cfgToken);
        MvcResult r = cb(cbPathOf(a), om.writeValueAsString(reuse));
        assertEquals(body(r), 403, status(r));
        MvcResult bearer = mockMvc.perform(post(cbPathOf(a)).contentType(MediaType.APPLICATION_JSON).content("{}")
                .header("Authorization", "Bearer " + cfgToken)).andReturn();
        assertEquals(403, status(bearer));
        assertEquals(before, attachCount());
    }

    @Test
    public void 콜백_편집자가_담당자가_아니면_저장하지_않는다() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        JsonNode a = cfg(id, MEMBER);
        int before = attachCount();
        MvcResult r = cb(cbPathOf(a), cbBody(keyOf(a), 2, DOC + "/x", M3));
        assertEquals(1, json(r).path("error").asInt());
        assertEquals(before, attachCount());
        assertEquals(1, actCount("COEDIT_SAVE", "DENIED"));
    }

    @Test
    public void 낡은_판에서_열었어도_저장은_새_판_COEDIT_FORCED() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        JsonNode a = cfg(id, MEMBER);   // rev1 로 연다
        revUploaded(MEMBER2, id, "1", "다른 사람이 올린 판2");
        MvcResult r = cb(cbPathOf(a), cbBody(keyOf(a), 2, DOC + "/x", MEMBER));
        assertEquals(body(r), 0, json(r).path("error").asInt());
        assertEquals(3, count("SELECT MAX(REV_NO) FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?", bid));
        assertEquals(1, count("SELECT COUNT(*) FROM BID_PREP_LOG WHERE BID_CASE_ID=? AND EVENT_CD='REV_UPLOAD' AND REASON='COEDIT_FORCED'", bid));
    }

    @Test
    public void 콜백_키가_다르면_거부() throws Exception {
        long id = uploaded(MEMBER, "FIN_DOC", "판1");
        JsonNode a = cfg(id, MEMBER);
        int before = attachCount();
        MvcResult r = cb(cbPathOf(a), cbBody("gg-1-1-000000000000", 2, DOC + "/x", MEMBER));
        assertEquals(1, json(r).path("error").asInt());
        assertEquals(before, attachCount());
        assertEquals(1, actCount("COEDIT_SAVE", "INVALID"));
    }

    @Test
    public void 콜백_본문은_256KB까지() throws Exception {
        BoardWriteLimitFilter f = new BoardWriteLimitFilter(org.mockito.Mockito.mock(AccessLogService.class), 5);
        MockHttpServletRequest big = new MockHttpServletRequest("POST", "/coedit/callback/12");
        big.setContent(new byte[300 * 1024]);
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        f.doFilter(big, res, chain);
        assertEquals(413, res.getStatus());
        assertNull("거부된 요청은 다음 단계로 넘어가지 않는다", chain.getRequest());
        MockHttpServletRequest small = new MockHttpServletRequest("POST", "/coedit/callback/12");
        small.setContent(new byte[2 * 1024]);
        MockHttpServletResponse res2 = new MockHttpServletResponse();
        MockFilterChain chain2 = new MockFilterChain();
        f.doFilter(small, res2, chain2);
        assertEquals(200, res2.getStatus());
        assertNotNull(chain2.getRequest());
    }
}
