package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.ArchiveSettings;
import com.kbstar.kgi.ggreport.web.config.MinutesSettings;
import com.kbstar.kgi.ggreport.web.llm.LlmCallException;
import com.kbstar.kgi.ggreport.web.llm.LlmRequest;
import com.kbstar.kgi.ggreport.web.llm.LlmResponse;
import com.kbstar.kgi.ggreport.web.llm.OllamaGuard;
import com.kbstar.kgi.ggreport.web.llm.OllamaLlmClient;
import com.kbstar.kgi.ggreport.web.llm.OllamaProperties;
import com.kbstar.kgi.ggreport.web.service.ArchiveAiJobs;
import com.kbstar.kgi.ggreport.web.service.ArchiveLlm;
import com.kbstar.kgi.ggreport.web.service.ArchiveLlmDetailOut;
import com.kbstar.kgi.ggreport.web.service.ArchiveLlmOut;
import com.kbstar.kgi.ggreport.web.service.ArchiveSearchService;
import com.kbstar.kgi.ggreport.web.service.ScriptDraftService;
import com.kbstar.kgi.ggreport.web.support.EventSchedSeed;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 기관 아카이브 검색(121) — 권한 우선 검색(담당자 메모 091·회의록 047), 인용 패널, 내 질문 기록, 시연 예시 답, 감사(ARCHIVE_ACT·_QUERY_CITE·BOARD_MINUTES_ACT),
 * 입력 검사, 관문(401·403·404·429), 옛 /institutions/{id}/chat 닫기. security 12-18 반영 시나리오(지운 세트 제외·권한 상실 뒤 재열람·질문 가림 등)를 고정한다.
 * 도우미·시드는 PrepCmtSheetApiTest·BoardMinutesApiTest 를 따른다. 시험 데이터는 모두 가상이다. ⚠️ X-Emp-No·X-Screen-Id·X-Button-Id 는 자기신고다 —
 * 여기서 고정하는 것은 업무 규칙·기록 형식이지 사칭 방지가 아니다.
 * 컨텍스트를 쪼개지 않으려고 설정 스위치(archive.enabled 등)는 런타임에 바꿨다가 {@link #끝낸다} 에서 시험 설정 값으로 되돌린다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class ArchiveApiTest {

    private static final String LEAD = "5047192";      // 영업팀장 — 담당 승인
    private static final String LEAD2 = "5640327";     // 비담당(팀 밖) 영업팀장
    private static final String MEMBER = "3918264";    // 영업팀 — 담당 아님
    private static final String MEMBER2 = "3361829";   // 영업팀 — 담당(메모 열람 가능)
    private static final String HEAD = "2674805";      // 영업부장(DEPT_HEAD)
    private static final String ADMIN = "8203417";
    private static final String INST = "nowon";
    private static final String FIN = "FIN_COMMITTEE";
    private static final String MEMO1 = "[시연 가상] 기준금리 2.35% 가산 0.50% 확정 검토 필요";
    private static final String MEMO2 = "[시연 가상] 우대조건 별도 협의 예정";
    private static final String UTTER = "[시연 가상] 출연금 한도 협의는 다음 회의에서 마무리하기로 했습니다";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private ArchiveSettings settings;
    @Autowired private MinutesSettings minutesSettings;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    @Autowired private ArchiveSearchService searchService;
    @Autowired private ArchiveAiJobs aiJobs;
    private final ObjectMapper om = new ObjectMapper();
    private Object originalLlm;          // AI 시험이 searchService.llm 을 바꿔 끼우기 전의 원래 빈(끝낸다 에서 되돌린다)
    private int originalCooldown;
    private OllamaLlmClient aiClient;
    private ScriptDraftService aiDrafts;

    /** 간격 제한 상태는 싱글턴 서비스의 메모리 맵이라 @Transactional 롤백으로 되돌지 않는다 — 시험 사이에 비운다. */
    private void 간격_상태를_비운다() {
        for (String f : new String[]{"lastSearch", "lastPresets", "lastBlockedLog"}) {
            ((java.util.Map<?, ?>) ReflectionTestUtils.getField(searchService, f)).clear();
        }
    }

    @Before
    public void 시작한다() {
        간격_상태를_비운다();
        openApproval.setForTest(true);
        TestGoals.seedThisYear(jdbc, INST);
        ReflectionTestUtils.setField(settings, "enabled", true);
        ReflectionTestUtils.setField(settings, "clarifyAll", false);    // 12-21 새 동작 둘은 옛 시험에서 끈다 — 새 시험(12-21 멀티턴 절)이 안에서 켠다
        ReflectionTestUtils.setField(settings, "historyGate", false);
    }

    @After
    public void 끝낸다() {
        간격_상태를_비운다();
        openApproval.setForTest(false);
        ReflectionTestUtils.setField(settings, "enabled", false);          // 시험 설정 값(옛 /chat 시험을 깨지 않으려고 꺼 둔다)
        ReflectionTestUtils.setField(settings, "requireVerified", false);
        ReflectionTestUtils.setField(settings, "minIntervalMs", 0L);
        ReflectionTestUtils.setField(settings, "llm", false);
        ReflectionTestUtils.setField(settings, "llmAsync", false);
        ReflectionTestUtils.setField(settings, "llmDetail", false);
        aiJobs.setSyncForTest(false);
        if (originalLlm != null) {                                          // AI 시험이 끼운 가짜를 원래 빈으로 되돌린다
            ReflectionTestUtils.setField(searchService, "llm", originalLlm);
            ReflectionTestUtils.setField(settings, "llmCooldownSeconds", originalCooldown);
            originalLlm = null;
        }
        ReflectionTestUtils.setField(settings, "memoCap", 1000);
        ReflectionTestUtils.setField(settings, "clarifyAll", true);     // 코드 기본값으로 되돌린다
        ReflectionTestUtils.setField(settings, "historyGate", true);
        ReflectionTestUtils.setField(settings, "followContext", true);
        ReflectionTestUtils.setField(minutesSettings, "requireVerified", false);
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(text(r));
    }

    private int status(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private String opened() throws Exception {
        MvcResult c = postJson("/preps", MEMBER, "{\"institution_id\":\"" + INST + "\"}");
        assertEquals(201, status(c));
        String bid = json(c).path("bid_case_id").asText();
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":[\"" + MEMBER2 + "\"]}");
        assertEquals(text(r), 201, status(r));
        long req = json(r).path("req_id").asLong();
        assertEquals(200, status(postJson("/approval-requests/" + req + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}")));
        return bid;
    }

    private static String ref(String bid, int memoNo) {
        return "MEMO~" + bid + "~" + FIN + "~1~" + memoNo;
    }

    /** 담당자 메모 두 건이 든 승인안 1번(개정 1). 담당 = MEMBER2. */
    private String memoFixture() throws Exception {
        String bid = opened();
        seedMemos(bid);
        return bid;
    }

    /** 담당자 메모 두 건이 든 승인안 1번(개정 1)을 주어진 건에 붙인다(옛 memoFixture 의 INSERT 를 그대로). */
    private void seedMemos(String bid) {
        jdbc.update("INSERT INTO BID_PREP_CMT_SET (BID_CASE_ID, STEP_CD, SET_NO, REV_NO, CHANGE_CD, SET_NAME, DELETED_YN, ROW_CNT, ACTOR_EMP_NO,"
                + " ACTOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, 1, 'CREATE', '시험 승인안', 0, 0, ?, 'x', 0,"
                + " 'prep_detail', 'x', 0, ?)", bid, FIN, MEMBER2, Times.nowIso());
        memo(bid, 1, MEMO1);
        memo(bid, 2, MEMO2);
    }

    private void memo(String bid, int no, String t) {
        jdbc.update("INSERT INTO BID_PREP_CMT_MEMO (BID_CASE_ID, STEP_CD, SET_NO, MEMO_NO, MEMO_TEXT, ACTOR_EMP_NO, ACTOR_NAME, EMP_VERIFIED,"
                + " SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, ?, ?, ?, '가상 작성자', 0, 'prep_detail', 'x', 0, ?)",
                bid, FIN, no, t, MEMBER2, Times.nowIso());
    }

    /** 승인안 1번을 지운 개정(2)을 더한다 — 화면에서 사라진 세트. */
    private void deleteSet(String bid) {
        jdbc.update("INSERT INTO BID_PREP_CMT_SET (BID_CASE_ID, STEP_CD, SET_NO, REV_NO, CHANGE_CD, SET_NAME, DELETED_YN, ROW_CNT, ACTOR_EMP_NO,"
                + " ACTOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, 2, 'DELETE', '시험 승인안', 1, 0, ?, 'x', 0,"
                + " 'prep_detail', 'x', 0, ?)", bid, FIN, MEMBER2, Times.nowIso());
    }

    /** 회의록 한 건(발언 1 + 소음 발언 1). 만든 사람 = createdBy. */
    private long minutesFixture(String bid, String createdBy) {
        return minutesFixture(bid, createdBy, 990001L);
    }

    /** 자료 번호(MATERIAL_ID)를 고르는 판 — 같은 승인안에 회의록을 둘 이상 둘 때 쓴다(자료 번호가 990001 이 아니면 요약 지문도 달라진다). */
    private long minutesFixture(String bid, String createdBy, long materialId) {
        String now = Times.nowIso();
        String digest = materialId == 990001L ? "dg-" + bid : "dg-" + bid + "-" + materialId;
        jdbc.update("INSERT INTO BOARD_MINUTES (MATERIAL_ID, BID_CASE_ID, INSTITUTION_ID, BOARD_YEAR, MEETING_DATE, TITLE, ENC_TRANSCRIPT, RULE_VER,"
                + " CONTENT_DIGEST, REV_NO, DELETED_YN, CREATED_BY, CREATED_AT, UPDATED_BY, UPDATED_AT) VALUES (?, ?, ?, 2026, '2026-11-05',"
                + " '[시연 가상] 시험 회의록', 'UTF-8', 'm2', ?, 0, 0, ?, ?, ?, ?)", materialId, bid, INST, digest, createdBy, now, createdBy, now);
        long id = jdbc.queryForObject("SELECT MAX(MINUTES_ID) FROM BOARD_MINUTES WHERE BID_CASE_ID = ?", Long.class, bid);
        jdbc.update("INSERT INTO BOARD_MINUTES_UTTER (MINUTES_ID, SEQ_NO, SPEAKER_NO, START_SEC, NOISE_YN, EDITED_YN, BODY) VALUES (?, 1, 1, 5, 0, 0, ?)", id, UTTER);
        jdbc.update("INSERT INTO BOARD_MINUTES_UTTER (MINUTES_ID, SEQ_NO, SPEAKER_NO, START_SEC, NOISE_YN, EDITED_YN, BODY) VALUES (?, 2, 1, 9, 1, 0, ?)",
                id, "소음 줄 출연금 한도");
        return id;
    }

    private void grant(long minutesId, String emp) {
        jdbc.update("INSERT INTO BOARD_MINUTES_SCOPE (MINUTES_ID, GRANT_TYPE, GRANT_VALUE, GRANT_UNTIL, GRANTED_BY, GRANTED_AT) VALUES (?, 'EMP', ?, ?, ?, ?)",
                minutesId, emp, LocalDate.parse(Times.todayKst()).plusDays(30).toString(), HEAD, Times.nowIso());
    }

    private MvcResult search(String emp, String body) throws Exception {
        MockHttpServletRequestBuilder b = post("/archive/search").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Screen-Id", "archive").header("X-Button-Id", "ask");
        if (emp != null) {
            b = b.header("X-Emp-No", emp);
        }
        return mockMvc.perform(b).andReturn();
    }

    private MvcResult read(String path, String emp, String button) throws Exception {
        MockHttpServletRequestBuilder b = get(path).header("X-Screen-Id", "archive").header("X-Button-Id", button);
        if (emp != null) {
            b = b.header("X-Emp-No", emp);
        }
        return mockMvc.perform(b).andReturn();
    }

    private JsonNode searchOk(String emp, String body) throws Exception {
        MvcResult r = search(emp, body);
        assertEquals(text(r), 200, status(r));
        return json(r);
    }

    private static String q(String question, String... kinds) {
        StringBuilder k = new StringBuilder("[");
        for (int i = 0; i < kinds.length; i++) {
            k.append(i == 0 ? "" : ",").append('"').append(kinds[i]).append('"');
        }
        return "{\"question\":\"" + question + "\",\"kinds\":" + k + "]}";
    }

    // ── 담당자 메모 ───────────────────────────────────────────────────

    @Test
    public void 담당자가_메모를_검색하면_발췌_답과_출처가_나오고_감사가_남는다() throws Exception {
        String bid = memoFixture();
        MvcResult res = search(MEMBER2, q("기준금리 확정", "MEMO"));
        assertEquals(text(res), 200, status(res));
        assertEquals("no-store", res.getResponse().getHeader("Cache-Control"));
        JsonNode b = json(res);
        assertEquals("EXTRACT", b.path("answer").path("mode").asText());
        assertFalse(b.path("demo").asBoolean());
        assertEquals(1, b.path("citations").size());
        JsonNode c = b.path("citations").get(0);
        assertEquals("MEMO", c.path("kind").asText());
        assertEquals(ref(bid, 1), c.path("id").asText());
        assertEquals("c1", c.path("cite_id").asText());
        assertEquals(FIN, c.path("stage_cd").asText());
        assertEquals(INST, c.path("institution_id").asText());
        assertTrue(c.path("snippet").asText().contains("2.35%"));
        assertEquals("c1", b.path("answer").path("sentences").get(0).path("cite_ids").get(0).asText());
        assertEquals(2, b.path("counts").path("records").asInt());
        assertEquals(1, b.path("counts").path("matched").asInt());
        assertEquals("AI 설정이 꺼져 있으면 발췌 답에 LLM_OFF(12-21 — 꺼진 줄 모르고 시연하는 일 방지)", "LLM_OFF", b.path("answer").path("fallback_cd").asText());
        String qid = b.path("query_id").asText();
        assertTrue(qid.matches("aq-[0-9a-f]{16}"));

        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='SEARCH' AND OUTCOME='OK' AND ACTOR_EMP_NO=? AND SCREEN_ID='archive'"
                + " AND BUTTON_ID='ask' AND UI_VALID=1 AND QUERY_ID=?", MEMBER2, qid));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='CITE' AND REF_KEY=? AND QUERY_ID=?", ref(bid, 1), qid));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY_CITE WHERE QUERY_ID=? AND SHOWN_CD='SEARCH' AND REF_KEY=?", qid, ref(bid, 1)));
        assertEquals("기준금리 확정", jdbc.queryForObject("SELECT QUESTION FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid));
        assertEquals(0, count("SELECT COUNT(*) FROM ACCESS_LOG WHERE DETAIL LIKE ? OR REQ_PATH LIKE ?", "%기준금리%", "%기준금리%"));   // 질문 글은 접근 이력에 없다
    }

    @Test
    public void 건을_볼_수_없는_사람은_같은_검색에서_빈_결과이고_개수도_작다() throws Exception {
        memoFixture();
        JsonNode a = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        JsonNode b = searchOk(LEAD2, q("기준금리 확정", "MEMO"));
        assertEquals("NOT_FOUND", b.path("answer").path("mode").asText());
        assertEquals(0, b.path("citations").size());
        assertEquals(ArchiveSearchService.NOT_FOUND_MESSAGE, b.path("answer").path("message").asText());
        assertTrue(b.path("counts").path("records").asInt() < a.path("counts").path("records").asInt());
        assertEquals(0, b.path("counts").path("records").asInt());
    }

    @Test
    public void 인용_패널은_같은_세트_앞뒤를_보이고_못_보는_사람은_404다() throws Exception {
        String bid = memoFixture();
        MvcResult ok = read("/archive/records/" + ref(bid, 1), MEMBER2, "cite_open");
        assertEquals(text(ok), 200, status(ok));
        JsonNode b = json(ok);
        assertEquals("MEMO", b.path("kind").asText());
        assertFalse(b.path("confidential").asBoolean());
        assertEquals("시험 승인안", b.path("item_label").asText());
        assertEquals(MEMO1, b.path("record").path("text").asText());
        assertEquals(0, b.path("before").size());
        assertEquals(1, b.path("after").size());
        assertEquals(MEMO2, b.path("after").get(0).path("text").asText());
        assertEquals("prep_detail", b.path("detail_link").path("screen").asText());
        assertEquals(bid, b.path("detail_link").path("bid_case_id").asText());

        MvcResult hidden = read("/archive/records/" + ref(bid, 1), LEAD2, "cite_open");
        assertEquals(404, status(hidden));
        MvcResult missing = read("/archive/records/" + ref(bid, 77), MEMBER2, "cite_open");
        assertEquals(404, status(missing));
        assertEquals(text(hidden), text(missing));   // 없음과 같은 본문 — 존재를 숨긴다
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='RECORD_OPEN' AND OUTCOME='OK' AND REF_KEY=?", ref(bid, 1)));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='RECORD_NEAR' AND OUTCOME='OK' AND REF_KEY=?", ref(bid, 2)));
        assertEquals(2, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='RECORD_OPEN' AND OUTCOME='HIDDEN'"));
    }

    @Test
    public void 형식이_틀린_기록_번호는_404이고_번호는_감사에_남기지_않는다() throws Exception {
        memoFixture();
        String[] bad = {"MEMO~x~FIN_COMMITTEE~1", "MEMO~bc-1~NOPE_STEP~1~1", "MEMO~bc-1~FIN_COMMITTEE~1~12345678901", "MINU~0x1~1",
                "MINU~1~", "xxx", "MEMO~bc 1~FIN_COMMITTEE~1~1"};
        for (String id : bad) {
            assertEquals(id, 404, status(read("/archive/records/" + id.replace(" ", "%20"), MEMBER2, "cite_open")));
        }
        assertEquals(bad.length, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='RECORD_OPEN' AND OUTCOME='HIDDEN' AND REF_KEY IS NULL"));
    }

    @Test
    public void 지운_승인안의_메모는_검색에도_패널에도_나오지_않는다_H1() throws Exception {
        String bid = memoFixture();
        deleteSet(bid);
        JsonNode r = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        assertEquals("NOT_FOUND", r.path("answer").path("mode").asText());
        assertEquals(0, r.path("counts").path("records").asInt());
        assertEquals(404, status(read("/archive/records/" + ref(bid, 1), MEMBER2, "cite_open")));
    }

    @Test
    public void 질문은_저장_전에_개인정보_형태를_가린다_M1() throws Exception {
        memoFixture();
        JsonNode r = searchOk(MEMBER2, q("기준금리 900101-1234567 연락 010-1234-5678 계좌 110-123-456789", "MEMO"));
        String saved = jdbc.queryForObject("SELECT QUESTION FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, r.path("query_id").asText());
        assertFalse(saved.contains("1234567"));
        assertFalse(saved.contains("5678"));
        assertFalse(saved.contains("456789"));
        assertTrue(saved.contains("[가림]"));
        assertTrue(saved.contains("기준금리"));
    }

    // ── 내 질문 기록 ──────────────────────────────────────────────────

    @Test
    public void 내_질문을_다시_열면_발췌를_새로_만들고_저장된_답에는_글이_없다_M1() throws Exception {
        String bid = memoFixture();
        JsonNode first = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        String qid = first.path("query_id").asText();
        String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid);
        assertTrue(stored.contains(ref(bid, 1)));
        assertFalse("문장 글·발췌를 저장하지 않는다", stored.contains("2.35") || stored.contains("시연 가상"));

        MvcResult list = read("/archive/queries", MEMBER2, "history_list");
        assertEquals(200, status(list));
        assertEquals(1, json(list).path("items").size());
        assertEquals(qid, json(list).path("items").get(0).path("query_id").asText());
        assertEquals("EXTRACT", json(list).path("items").get(0).path("mode").asText());
        assertEquals(0, json(read("/archive/queries", LEAD2, "history_list")).path("items").size());   // 내 것만

        MvcResult open = read("/archive/queries/" + qid, MEMBER2, "history_open");
        assertEquals(text(open), 200, status(open));
        JsonNode b = json(open);
        assertEquals("기준금리 확정", b.path("question").asText());
        assertEquals("MEMO", b.path("filters").path("kinds").get(0).asText());
        assertEquals("처음 답의 records·matched·shown 숫자를 복원한다", first.path("counts"), b.path("counts"));
        assertEquals(1, b.path("counts").path("matched").asInt());
        assertEquals(1, b.path("citations").size());
        assertTrue(b.path("citations").get(0).path("snippet").asText().contains("2.35%"));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY_CITE WHERE QUERY_ID=? AND SHOWN_CD='HISTORY'", qid));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='HISTORY_CITE' AND QUERY_ID=? AND REF_KEY=?", qid, ref(bid, 1)));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='HISTORY_OPEN' AND OUTCOME='OK' AND QUERY_ID=? AND BUTTON_ID='history_open'", qid));

        assertEquals("남의 질문은 404", 404, status(read("/archive/queries/" + qid, LEAD2, "history_open")));
        assertEquals(404, status(read("/archive/queries/not-a-query", MEMBER2, "history_open")));
        assertEquals(404, status(read("/archive/queries/aq-" + "0123456789abcdef", MEMBER2, "history_open")));
    }

    private MvcResult hide(String qid, String emp) throws Exception {
        MockHttpServletRequestBuilder b = post("/archive/queries/" + qid + "/hide").header("X-Screen-Id", "archive").header("X-Button-Id", "history_hide");
        if (emp != null) {
            b = b.header("X-Emp-No", emp);
        }
        return mockMvc.perform(b).andReturn();
    }

    @Test
    public void 질문_기록을_지우면_내_목록에서만_숨고_질문_인용_감사_행은_남는다_H1() throws Exception {
        memoFixture();
        String qid = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        int cites = count("SELECT COUNT(*) FROM ARCHIVE_QUERY_CITE WHERE QUERY_ID=?", qid);
        MvcResult h = hide(qid, MEMBER2);
        assertEquals(text(h), 200, status(h));
        assertTrue(json(h).path("hidden").asBoolean());
        assertEquals(qid, json(h).path("query_id").asText());
        assertEquals(0, json(read("/archive/queries", MEMBER2, "history_list")).path("items").size());
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY WHERE QUERY_ID=?", qid));
        assertEquals(cites, count("SELECT COUNT(*) FROM ARCHIVE_QUERY_CITE WHERE QUERY_ID=?", qid));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='HIDE' AND OUTCOME='OK' AND QUERY_ID=? AND ACTOR_EMP_NO=? AND BUTTON_ID='history_hide'", qid, MEMBER2));
        assertEquals("ACT 어디에도 질문 글이 없다", 0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE REF_KEY LIKE '%기준금리%'"));
        // 이미 숨긴 것을 또 지워도 200, 행은 더 쌓이지 않는다
        assertEquals(200, status(hide(qid, MEMBER2)));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='HIDE' AND OUTCOME='OK' AND QUERY_ID=?", qid));
        // 숨긴 질문은 다시 열 수 없다
        assertEquals(404, status(read("/archive/queries/" + qid, MEMBER2, "history_open")));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='HISTORY_OPEN' AND OUTCOME='HIDDEN' AND QUERY_ID=?", qid));
    }

    @Test
    public void 남의_질문_없는_질문_형식_오류는_같은_404이고_내_목록은_그대로다_H2() throws Exception {
        memoFixture();
        String qid = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        assertEquals(404, status(hide(qid, LEAD2)));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='HIDE' AND OUTCOME='HIDDEN' AND QUERY_ID IS NULL AND ACTOR_EMP_NO=?", LEAD2));
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='HIDE' AND OUTCOME='OK'"));
        assertEquals(1, json(read("/archive/queries", MEMBER2, "history_list")).path("items").size());
        assertEquals(404, status(hide("not-a-query", MEMBER2)));
        assertEquals(404, status(hide("aq-0123456789abcdef", MEMBER2)));
    }

    @Test
    public void 질문_두_개_중_하나만_지우면_남은_것만_목록에_나온다_H3() throws Exception {
        memoFixture();
        String a = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        String b = searchOk(MEMBER2, q("출연금 한도", "MEMO")).path("query_id").asText();
        assertEquals(200, status(hide(a, MEMBER2)));
        JsonNode items = json(read("/archive/queries", MEMBER2, "history_list")).path("items");
        assertEquals(1, items.size());
        assertEquals(b, items.get(0).path("query_id").asText());
    }

    @Test
    public void 지우기는_기능이_꺼지면_404_앞단_인증이_필수면_403이다_H4() throws Exception {
        memoFixture();
        String qid = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        assertEquals(401, status(hide(qid, null)));
        ReflectionTestUtils.setField(settings, "requireVerified", true);
        MvcResult v = hide(qid, MEMBER2);
        assertEquals(403, status(v));
        assertEquals("VERIFIED_REQUIRED", json(v).path("detail").path("code").asText());
        ReflectionTestUtils.setField(settings, "requireVerified", false);
        ReflectionTestUtils.setField(settings, "enabled", false);
        assertEquals(404, status(hide(qid, MEMBER2)));
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='HIDE' AND OUTCOME='OK'"));
    }

    @Test
    public void 권한을_잃은_뒤_옛_질문을_열면_그_인용이_걸린_문장은_빠진다() throws Exception {
        String bid = memoFixture();
        String qid = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        deleteSet(bid);   // 승인안이 지워진 뒤
        JsonNode b = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));
        assertEquals("NOT_FOUND", b.path("answer").path("mode").asText());
        assertEquals(0, b.path("citations").size());
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_QUERY_CITE WHERE QUERY_ID=? AND SHOWN_CD='HISTORY'", qid));
    }

    // ── 회의록 ────────────────────────────────────────────────────────

    @Test
    public void 영업부장은_회의록_발언을_인용하고_소음_줄은_빠지며_회의록_감사에도_남는다() throws Exception {
        String bid = memoFixture();
        long id = minutesFixture(bid, HEAD);
        MvcResult res = search(HEAD, q("출연금 한도", "MINUTES"));
        assertEquals(text(res), 200, status(res));
        JsonNode b = json(res);
        assertEquals("EXTRACT", b.path("answer").path("mode").asText());
        assertEquals(1, b.path("citations").size());
        JsonNode c = b.path("citations").get(0);
        assertEquals("MINUTES", c.path("kind").asText());
        assertEquals("MINU~" + id + "~1", c.path("id").asText());
        assertEquals("BOARD", c.path("stage_cd").asText());
        assertTrue(c.path("team").isNull());
        assertEquals("참석자 1", c.path("author").asText());
        assertEquals("2026-11-05", c.path("date").asText());
        assertEquals(1, b.path("counts").path("records").asInt());   // 소음 발언은 센 것에 없다
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_CITE' AND OUTCOME='OK'"
                + " AND VIA_CD='HEAD' AND ACTOR_EMP_NO=? AND SCREEN_ID='archive' AND BUTTON_ID='ask' AND UI_VALID=1", id, HEAD));

        MvcResult panel = read("/archive/records/MINU~" + id + "~1", HEAD, "cite_open");
        assertEquals(text(panel), 200, status(panel));
        assertTrue(json(panel).path("confidential").asBoolean());
        assertEquals("board_minutes", json(panel).path("detail_link").path("screen").asText());
        assertEquals(id, json(panel).path("detail_link").path("minutes_id").asLong());
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_OPEN' AND OUTCOME='OK'", id));
        assertEquals("소음 발언은 패널에서도 없다", 404, status(read("/archive/records/MINU~" + id + "~2", HEAD, "cite_open")));
    }

    @Test
    public void 공개받지_않은_팀원과_관리자는_회의록이_안_보이고_패널은_404다() throws Exception {
        String bid = memoFixture();
        long id = minutesFixture(bid, HEAD);
        for (String emp : new String[]{MEMBER, ADMIN}) {
            JsonNode b = searchOk(emp, q("출연금 한도", "MINUTES"));
            assertEquals(emp, "NOT_FOUND", b.path("answer").path("mode").asText());
            assertEquals(emp, 0, b.path("counts").path("records").asInt());
        }
        assertEquals(404, status(read("/archive/records/MINU~" + id + "~1", MEMBER, "cite_open")));
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_OPEN' AND OUTCOME='HIDDEN'"
                + " AND ACTOR_EMP_NO=?", id, MEMBER));
        assertEquals(0, count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_CITE'", id));
    }

    @Test
    public void 개인_공개를_받으면_보이고_공개가_끊긴_뒤_옛_질문을_열면_빠진다_M2() throws Exception {
        String bid = memoFixture();
        long id = minutesFixture(bid, HEAD);
        grant(id, MEMBER);
        JsonNode first = searchOk(MEMBER, q("출연금 한도", "MINUTES"));
        assertEquals(1, first.path("citations").size());
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_CITE' AND VIA_CD='GRANTEE'", id));
        String qid = first.path("query_id").asText();

        jdbc.update("DELETE FROM BOARD_MINUTES_SCOPE WHERE MINUTES_ID=? AND GRANT_VALUE=?", id, MEMBER);   // 권한 상실
        JsonNode again = json(read("/archive/queries/" + qid, MEMBER, "history_open"));
        assertEquals("NOT_FOUND", again.path("answer").path("mode").asText());
        assertEquals(0, again.path("citations").size());
        assertEquals("재열람이 발췌를 내지 않았으니 HISTORY 감사도 없다", 0,
                count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_HISTORY'", id));
    }

    @Test
    public void 부장이_옛_질문을_다시_열면_회의록_감사에_ARCHIVE_HISTORY가_남는다() throws Exception {
        String bid = memoFixture();
        long id = minutesFixture(bid, HEAD);
        String qid = searchOk(HEAD, q("출연금 한도", "MINUTES")).path("query_id").asText();
        JsonNode b = json(read("/archive/queries/" + qid, HEAD, "history_open"));
        assertEquals(1, b.path("citations").size());
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_HISTORY' AND OUTCOME='OK'", id));
    }

    @Test
    public void 지운_회의록은_부장에게도_검색과_패널에서_빠진다() throws Exception {
        String bid = memoFixture();
        long id = minutesFixture(bid, HEAD);
        jdbc.update("UPDATE BOARD_MINUTES SET DELETED_YN = 1 WHERE MINUTES_ID = ?", id);
        JsonNode b = searchOk(HEAD, q("출연금 한도", "MINUTES"));
        assertEquals("NOT_FOUND", b.path("answer").path("mode").asText());
        assertEquals(404, status(read("/archive/records/MINU~" + id + "~1", HEAD, "cite_open")));
    }

    @Test
    public void 회의록_인증_필수가_켜지면_자기신고_사번에게는_회의록이_빠진다() throws Exception {
        String bid = memoFixture();
        minutesFixture(bid, HEAD);
        ReflectionTestUtils.setField(minutesSettings, "requireVerified", true);
        JsonNode b = searchOk(HEAD, q("출연금 한도", "MINUTES"));
        assertEquals("NOT_FOUND", b.path("answer").path("mode").asText());
        assertEquals(0, b.path("counts").path("records").asInt());
    }

    // ── 시연 예시 답 ──────────────────────────────────────────────────

    @Test
    public void 인용이_모두_보이는_사람에게는_예시_답이_나오고_못_보는_사람에게는_흔적도_없다_L4() throws Exception {
        String bid = memoFixture();
        String body = "{\"question\":\"시험 금리는 얼마였나요?\",\"preset_id\":\"Q1\"}";
        JsonNode a = searchOk(MEMBER2, body);
        assertEquals("DEMO", a.path("answer").path("mode").asText());
        assertTrue(a.path("demo").asBoolean());
        assertTrue(a.path("answer").path("sentences").get(0).path("text").asText().contains("2.35%"));
        assertEquals(ref(bid, 1), a.path("citations").get(0).path("id").asText());
        assertEquals("DEMO", jdbc.queryForObject("SELECT ANSWER_MODE FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, a.path("query_id").asText()));

        MvcResult res = search(LEAD2, body);
        assertEquals(200, status(res));
        JsonNode b = json(res);
        assertFalse(b.path("demo").asBoolean());
        assertEquals("NOT_FOUND", b.path("answer").path("mode").asText());
        assertTrue("응답에는 거부 이유를 싣지 않는다", b.path("answer").path("fallback_cd").isNull());
        assertFalse(text(res).contains("2.35"));
        assertEquals("DB 에는 이유가 남는다", "DEMO_HIDDEN",
                jdbc.queryForObject("SELECT FALLBACK_CD FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, b.path("query_id").asText()));
    }

    @Test
    public void 예시_질문_목록은_인용이_모두_보이는_항목만이다() throws Exception {
        memoFixture();
        JsonNode a = json(read("/archive/presets", MEMBER2, "preset"));
        assertEquals(1, a.path("items").size());
        assertEquals("Q1", a.path("items").get(0).path("preset_id").asText());
        assertEquals("시험 금리는 얼마였나요?", a.path("items").get(0).path("question").asText());
        assertEquals(0, json(read("/archive/presets", LEAD2, "preset")).path("items").size());
    }

    @Test
    public void 예시_답을_다시_열어도_지금_권한으로_다시_판정한다() throws Exception {
        String bid = memoFixture();
        String qid = searchOk(MEMBER2, "{\"question\":\"시험 금리는 얼마였나요?\",\"preset_id\":\"Q1\"}").path("query_id").asText();
        JsonNode ok = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));
        assertEquals("DEMO", ok.path("answer").path("mode").asText());
        assertTrue(ok.path("answer").path("sentences").get(0).path("text").asText().contains("2.35%"));
        deleteSet(bid);
        JsonNode gone = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));
        assertEquals("NOT_FOUND", gone.path("answer").path("mode").asText());
        assertFalse(gone.path("demo").asBoolean());
    }

    @Test
    public void LLM이_켜졌는데_연동이_없으면_발췌_답으로_대체한다() throws Exception {
        memoFixture();
        ReflectionTestUtils.setField(settings, "llm", true);
        JsonNode b = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        assertEquals("EXTRACT", b.path("answer").path("mode").asText());
        assertEquals("LLM_OFF", b.path("answer").path("fallback_cd").asText());
        assertTrue(b.path("answer").path("model").isNull());
    }

    // ── 입력 검사 ─────────────────────────────────────────────────────

    @Test
    public void 잘못된_입력은_400이고_질문은_저장되지_않고_INVALID로_남는다() throws Exception {
        memoFixture();
        String long301 = new String(new char[301]).replace('\0', '가');
        Object[][] cases = {
                {"{\"question\":\"\"}", "BAD_QUESTION"},
                {"{\"question\":\"   \"}", "BAD_QUESTION"},
                {"{\"question\":\"" + long301 + "\"}", "BAD_QUESTION"},
                {"{}", "BAD_QUESTION"},
                {"{\"question\":\"금리\",\"kinds\":[\"X\"]}", "BAD_FILTER"},
                {"{\"question\":\"금리\",\"date_from\":\"2026-13-01\"}", "BAD_FILTER"},
                {"{\"question\":\"금리\",\"date_from\":\"2026-02-30\"}", "BAD_FILTER"},
                {"{\"question\":\"금리\",\"date_from\":\"2026-12-01\",\"date_to\":\"2026-11-01\"}", "BAD_FILTER"},
                {"{\"question\":\"금리\",\"date_from\":\"2020-01-01\",\"date_to\":\"2026-12-01\"}", "BAD_FILTER"},
                {"{\"question\":\"금리\",\"institution_id\":\"no won\"}", "BAD_FILTER"},
                {"{\"question\":\"금리\",\"preset_id\":\"Q123\"}", "BAD_FILTER"},
        };
        for (Object[] c : cases) {
            MvcResult r = search(MEMBER2, (String) c[0]);
            assertEquals(text(r), 400, status(r));
            assertEquals((String) c[0], c[1], json(r).path("detail").path("code").asText());
            assertFalse("입력을 되풀이하지 않는다", text(r).contains("2026-13-01") || text(r).contains("no won"));
        }
        assertEquals(cases.length, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='SEARCH' AND OUTCOME='INVALID' AND ACTOR_EMP_NO=?", MEMBER2));
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_QUERY"));
    }

    @Test
    public void 거르기는_기관과_기간으로_좁힌다() throws Exception {
        memoFixture();
        String today = Times.todayKst();
        JsonNode inRange = searchOk(MEMBER2, "{\"question\":\"기준금리 확정\",\"kinds\":[\"MEMO\"],\"institution_id\":\"" + INST + "\","
                + "\"date_from\":\"" + today + "\",\"date_to\":\"" + today + "\"}");
        assertEquals(1, inRange.path("citations").size());
        JsonNode otherInst = searchOk(MEMBER2, "{\"question\":\"기준금리 확정\",\"institution_id\":\"dobong\"}");
        assertEquals("NOT_FOUND", otherInst.path("answer").path("mode").asText());
        JsonNode old = searchOk(MEMBER2, "{\"question\":\"기준금리 확정\",\"date_from\":\"2020-01-01\",\"date_to\":\"2020-12-31\"}");
        assertEquals("NOT_FOUND", old.path("answer").path("mode").asText());
        assertEquals(0, old.path("counts").path("records").asInt());
    }

    // ── 관문 ──────────────────────────────────────────────────────────

    @Test
    public void 사번이_없으면_401이고_등록되지_않은_사번은_403이며_접근_이력에_DENIED가_남는다() throws Exception {
        assertEquals(401, status(search(null, q("금리"))));
        assertEquals(403, status(search("9999999", q("금리"))));
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND REQ_PATH='/archive/search'") >= 2);
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_QUERY"));
    }

    @Test
    public void 기능이_꺼져_있으면_모든_경로가_404이고_옛_대화_경로가_다시_열린다() throws Exception {
        ReflectionTestUtils.setField(settings, "enabled", false);
        assertEquals(404, status(search(MEMBER2, q("금리"))));
        assertEquals(404, status(read("/archive/presets", MEMBER2, "preset")));
        assertEquals(404, status(read("/archive/queries", MEMBER2, "history_list")));
        assertEquals(404, status(read("/archive/records/MEMO~bc-1~FIN_COMMITTEE~1~1", MEMBER2, "cite_open")));
        assertEquals(404, status(read("/archive/queries/aq-0123456789abcdef", MEMBER2, "history_open")));
        assertEquals("꺼져 있으면 옛 경로는 종전 그대로", 200, status(mockMvc.perform(get("/institutions/jongno/chat")).andReturn()));
    }

    @Test
    public void 기능이_켜지면_옛_기관_대화_경로는_404로_닫힌다_M8() throws Exception {
        assertEquals(404, status(mockMvc.perform(get("/institutions/jongno/chat")).andReturn()));
        MvcResult p = mockMvc.perform(post("/institutions/jongno/chat").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"안녕\"}")).andReturn();
        assertEquals(404, status(p));
        assertFalse(p.getRequest().isAsyncStarted());
    }

    @Test
    public void 앞단_인증이_필수면_자기신고_사번은_전부_403_VERIFIED_REQUIRED다() throws Exception {
        memoFixture();
        ReflectionTestUtils.setField(settings, "requireVerified", true);
        MvcResult s = search(MEMBER2, q("기준금리 확정", "MEMO"));
        assertEquals(403, status(s));
        assertEquals("VERIFIED_REQUIRED", json(s).path("detail").path("code").asText());
        for (String path : new String[]{"/archive/presets", "/archive/queries", "/archive/queries/aq-0123456789abcdef",
                "/archive/records/MEMO~bc-1~FIN_COMMITTEE~1~1"}) {
            MvcResult r = read(path, MEMBER2, "history_list");
            assertEquals(path, 403, status(r));
            assertEquals(path, "VERIFIED_REQUIRED", json(r).path("detail").path("code").asText());
        }
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_QUERY"));
        assertTrue(count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE OUTCOME='DENIED' AND ACTOR_EMP_NO=? AND EMP_VERIFIED=0", MEMBER2) >= 5);
        assertTrue(count("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND REQ_PATH='/archive/search'") >= 1);
    }

    @Test
    public void 같은_사번이_최소_간격_안에_다시_검색하면_429다_L2() throws Exception {
        memoFixture();
        ReflectionTestUtils.setField(settings, "minIntervalMs", 60_000L);
        assertEquals(200, status(search(MEMBER2, q("기준금리 확정", "MEMO"))));
        MvcResult second = search(MEMBER2, q("기준금리 확정", "MEMO"));
        assertEquals(429, status(second));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='SEARCH' AND OUTCOME='BLOCKED' AND ACTOR_EMP_NO=?", MEMBER2));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY WHERE EMP_NO=?", MEMBER2));
        assertEquals("다른 사번은 영향이 없다", 200, status(search(LEAD, q("기준금리 확정", "MEMO"))));
    }

    @Test
    public void 화면_버튼_식별자가_허용_목록_밖이면_UNKNOWN으로_남고_ui_valid는_0이다() throws Exception {
        memoFixture();
        MvcResult r = mockMvc.perform(post("/archive/search").contentType(MediaType.APPLICATION_JSON).content(q("기준금리 확정", "MEMO"))
                .header("X-Emp-No", MEMBER2).header("X-Screen-Id", "evil<script>").header("X-Button-Id", "ask")).andReturn();
        assertEquals(200, status(r));
        String qid = json(r).path("query_id").asText();
        assertEquals("UNKNOWN", jdbc.queryForObject("SELECT SCREEN_ID FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid));
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE QUERY_ID=? AND UI_VALID=1", qid));
        assertNotNull(qid);
    }

    // ── QA 12-18 지적 반영(F1~F13) 시험 ─────────────────────────────────

    @Test
    public void 전산과_디자이너_사번은_메모가_0건이고_기록_패널은_숨겨진다() throws Exception {
        String bid = memoFixture();
        for (String emp : new String[]{"4482971", "7130526"}) {   // 전산팀 대리 · 디자이너
            MvcResult r = search(emp, q("기준금리 확정", "MEMO"));
            if (status(r) == 200) {
                assertEquals(emp, "NOT_FOUND", json(r).path("answer").path("mode").asText());
                assertEquals(emp, 0, json(r).path("counts").path("records").asInt());
                assertEquals(emp, 0, json(r).path("citations").size());
            } else {
                assertEquals(emp, 403, status(r));   // 메뉴 권한이 없으면 관문에서 막힌다 — 어느 쪽이든 메모는 나가지 않는다
            }
            int p = status(read("/archive/records/" + ref(bid, 1), emp, "cite_open"));
            assertTrue(emp + " " + p, p == 404 || p == 403);
        }
    }

    /** security M-1·M-2 — 디자이너가 회의록 열람을 받았고 본문 institution_id(옛 거르기)로 이력 확인을 건너뛰어도, 서버 규칙으로 메모·회의록 답이 없다. */
    @Test
    public void 디자이너는_본문_institution_id_로_회의록을_물어도_답이_없고_열기도_막힌다() throws Exception {
        final String designer = "7130526";
        String bid = memoFixture();
        long id = minutesFixture(bid, HEAD);
        grant(id, designer);   // 회의록 열람 권한 자체는 받았다 — 그래도 제안서 작업 역할은 서버 규칙으로 제외
        for (boolean gate : new boolean[]{true, false}) {
            ReflectionTestUtils.setField(settings, "historyGate", gate);
            ReflectionTestUtils.setField(settings, "clarifyAll", gate);
            for (String body : new String[]{
                    "{\"question\":\"출연금 한도\",\"institution_id\":\"" + INST + "\"}",
                    "{\"question\":\"출연금 한도\",\"institution_id\":\"" + INST + "\",\"kinds\":[\"MINUTES\"]}",
                    "{\"question\":\"기준금리 확정\",\"institution_id\":\"" + INST + "\",\"kinds\":[\"MEMO\"]}"}) {
                간격_상태를_비운다();
                MvcResult r = search(designer, body);
                if (status(r) == 200) {   // 메뉴 권한이 없으면 403 — 어느 쪽이든 답은 나가지 않는다(기존 시험과 같은 허용)
                    JsonNode b = json(r);
                    assertEquals(body, 0, b.path("citations").size());
                    assertEquals(body, 0, b.path("counts").path("records").asInt());
                    String mode = b.path("answer").path("mode").asText();
                    assertTrue(mode, "NOT_FOUND".equals(mode) || "NO_HISTORY".equals(mode));
                } else {
                    assertEquals(403, status(r));
                }
            }
        }
        int p = status(read("/archive/records/MINU~" + id + "~1", designer, "cite_open"));
        assertTrue("" + p, p == 404 || p == 403);
        assertEquals(0, count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_CITE' AND ACTOR_EMP_NO=?", id, designer));
    }

    @Test
    public void 관심_건_비GOAL의_메모는_주인과_담당자에게도_검색과_패널에서_빠진다() throws Exception {
        String bid = memoFixture();
        jdbc.update("UPDATE BID_PREP SET ORIGIN_CD='WATCH', ORIGIN_EMP_NO=? WHERE BID_CASE_ID=?", MEMBER2, bid);   // MEMBER2 = ♥ 주인이자 담당
        for (String emp : new String[]{MEMBER2, MEMBER, LEAD}) {
            JsonNode b = searchOk(emp, q("기준금리 확정", "MEMO"));
            assertEquals(emp, "NOT_FOUND", b.path("answer").path("mode").asText());
            assertEquals(emp, 0, b.path("counts").path("records").asInt());
            assertEquals(emp, 404, status(read("/archive/records/" + ref(bid, 1), emp, "cite_open")));
        }
    }

    @Test
    public void 남의_질의_번호로_연_패널은_질의에_연결하지_않고_내_질의_번호면_연결한다() throws Exception {
        String bid = memoFixture();
        String other = searchOk(LEAD2, q("기준금리 확정", "MEMO")).path("query_id").asText();   // 남의 질의
        MvcResult r = read("/archive/records/" + ref(bid, 1) + "?query_id=" + other, MEMBER2, "cite_open");
        assertEquals(text(r), 200, status(r));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='RECORD_OPEN' AND OUTCOME='OK' AND REF_KEY=? AND QUERY_ID IS NULL",
                ref(bid, 1)));
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE QUERY_ID=? AND ACTION_CD LIKE 'RECORD%'", other));

        String mine = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        assertEquals(200, status(read("/archive/records/" + ref(bid, 1) + "?query_id=" + mine, MEMBER2, "cite_open")));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='RECORD_OPEN' AND OUTCOME='OK' AND QUERY_ID=?", mine));
    }

    @Test
    public void 회의록_요약_항목_MINI_패널도_앞뒤를_보인다() throws Exception {
        String bid = memoFixture();
        long id = minutesFixture(bid, HEAD);
        for (int n = 1; n <= 3; n++) {
            jdbc.update("INSERT INTO BOARD_MINUTES_ITEM (MINUTES_ID, ITEM_NO, KIND_CD, SEG_NO, SECTION_NO, SECTION_TITLE, SORT_NO, BODY, EDITED_YN, DONE_YN)"
                    + " VALUES (?, ?, 'TOPIC', NULL, 1, '요약', ?, ?, 0, 0)", id, n, n, "[시연 가상] 요약 항목 " + n);
        }
        MvcResult res = read("/archive/records/MINI~" + id + "~2", HEAD, "cite_open");
        assertEquals(text(res), 200, status(res));
        JsonNode b = json(res);
        assertEquals("MINI~" + id + "~2", b.path("id").asText());
        assertEquals("MINUTES", b.path("kind").asText());
        assertTrue(b.path("confidential").asBoolean());
        assertEquals("[시연 가상] 요약 항목 2", b.path("record").path("text").asText());
        assertEquals(1, b.path("before").size());
        assertEquals("[시연 가상] 요약 항목 1", b.path("before").get(0).path("text").asText());
        assertEquals(1, b.path("after").size());
        assertEquals("[시연 가상] 요약 항목 3", b.path("after").get(0).path("text").asText());
        assertEquals(404, status(read("/archive/records/MINI~" + id + "~9", HEAD, "cite_open")));
        assertEquals(404, status(read("/archive/records/MINI~" + id + "~2", MEMBER, "cite_open")));   // 공개받지 않은 팀원
    }

    @Test
    public void 메모_상한은_권한을_통과한_기록만_세고_권한_밖_메모는_truncated에_영향이_없다_F3() throws Exception {
        String bid = memoFixture();
        for (int n = 3; n <= 6; n++) {
            memo(bid, n, "[시연 가상] 기준금리 추가 메모 " + n);   // 모두 6건 — MEMBER2 에게만 보인다
        }
        ReflectionTestUtils.setField(settings, "memoCap", 3);
        JsonNode capped = searchOk(MEMBER2, q("기준금리", "MEMO"));
        assertTrue("권한 통과 기록이 상한을 넘으면 truncated", capped.path("truncated").asBoolean());
        assertEquals(3, capped.path("counts").path("records").asInt());

        JsonNode none = searchOk(LEAD2, q("기준금리", "MEMO"));   // 권한 밖 메모 6건 — 상한·truncated 에 영향이 없다
        assertFalse(none.path("truncated").asBoolean());
        assertEquals(0, none.path("counts").path("records").asInt());

        ReflectionTestUtils.setField(settings, "memoCap", 6);   // 딱 상한만큼이면 잘린 것이 아니다
        JsonNode exact = searchOk(MEMBER2, q("기준금리", "MEMO"));
        assertFalse(exact.path("truncated").asBoolean());
        assertEquals(6, exact.path("counts").path("records").asInt());
    }

    @Test
    public void 예시_질문_번호만_맞고_질문이_다르면_예시_답을_내지_않는다_F5() throws Exception {
        memoFixture();
        JsonNode b = searchOk(MEMBER2, "{\"question\":\"기준금리 확정\",\"preset_id\":\"Q1\"}");
        assertFalse(b.path("demo").asBoolean());
        assertEquals("EXTRACT", b.path("answer").path("mode").asText());
    }

    @Test
    public void 예시_답을_다시_열_때_인용_문구가_더는_안_맞으면_예시_답_전체를_뺀다_F4() throws Exception {
        String bid = memoFixture();
        String qid = searchOk(MEMBER2, "{\"question\":\"시험 금리는 얼마였나요?\",\"preset_id\":\"Q1\"}").path("query_id").asText();
        jdbc.update("UPDATE BID_PREP_CMT_MEMO SET MEMO_TEXT=? WHERE BID_CASE_ID=? AND MEMO_NO=1", "[시연 가상] 기준금리 2.35% 로 정정 필요", bid);
        JsonNode b = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));   // 메모는 남아 있지만 contains 문구는 사라졌다
        assertEquals("NOT_FOUND", b.path("answer").path("mode").asText());
        assertFalse(b.path("demo").asBoolean());
        assertEquals(0, b.path("citations").size());
    }

    @Test
    public void 깨진_JSON도_INVALID로_남고_간격_제한을_받는다_F13() throws Exception {
        memoFixture();
        ReflectionTestUtils.setField(settings, "minIntervalMs", 60_000L);
        MvcResult bad = search(MEMBER2, "{\"question\":");
        assertEquals(text(bad), 400, status(bad));
        assertEquals("BAD_QUESTION", json(bad).path("detail").path("code").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='SEARCH' AND OUTCOME='INVALID' AND ACTOR_EMP_NO=?", MEMBER2));
        assertEquals(429, status(search(MEMBER2, "{\"question\":")));   // 같은 사번이 간격 안에 다시 — 429
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_QUERY"));
    }

    @Test
    public void 예시_질문_목록도_간격_제한이_있고_막힌_시도의_감사_기록은_폭주하지_않는다_F8() throws Exception {
        memoFixture();
        ReflectionTestUtils.setField(settings, "minIntervalMs", 60_000L);
        assertEquals(200, status(read("/archive/presets", MEMBER2, "preset")));
        for (int i = 0; i < 3; i++) {
            assertEquals(429, status(read("/archive/presets", MEMBER2, "preset")));
        }
        assertEquals("막힌 시도는 10초에 한 번만 기록한다", 1,
                count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='PRESETS' AND OUTCOME='BLOCKED' AND ACTOR_EMP_NO=?", MEMBER2));
        assertEquals("검색 간격은 별개다", 200, status(search(MEMBER2, q("기준금리 확정", "MEMO"))));
    }

    // ── 3단계: 질문 해석 · 금고 선정(SELECTION)·사업계획(PLAN) 종류 (security P0-1·P0-2·P0-4) ─────────

    private static final String BANK = "가상금융조합";   // 질문 종류 낱말(선정·약정 …)이 들어 있지 않은 이름(단독 '금고'·'은행'은 12-20 부터 종류 낱말이 아니다)
    private static final String PLAN_ITEM = "가상일자리사업";

    private void userPerm(String emp, String menu, int view) {
        jdbc.update("DELETE FROM USER_MENU_PERMS WHERE EMP_NO=? AND MENU_KEY=?", emp, menu);
        jdbc.update("INSERT INTO USER_MENU_PERMS (EMP_NO, MENU_KEY, CAN_VIEW, CAN_WRITE, CAN_EDIT, CAN_APPROVE, UPDATED_AT)"
                + " VALUES (?,?,?,0,0,0,'2026-11-17T00:00:00+00:00')", emp, menu, view);
    }

    /** 금고 약정 한 줄(노원, 계약 91번) — 기사 근거(PRESS)와 [AI 추정] 비고가 든 가상 줄. */
    private void contract(int rev, String action) {
        jdbc.update("INSERT INTO INST_BANK_CONTRACT (INSTITUTION_ID, CONTRACT_NO, REV_NO, ACTION_CD, ORIGIN_CD, RANK_CD, BANK_CD, BANK_NAME_ETC,"
                + " TERM_FROM, TERM_TO, SRC_KIND, SRC_URL, SRC_NO, CHECKED_DATE, NOTE, EDITOR_EMP_NO, EDITOR_NAME, SCREEN_ID, BUTTON_ID, SAVED_AT)"
                + " VALUES ('nowon', 91, ?, ?, 'MANUAL', 'FIRST', 'ETC', ?, '2026-11-24', '2029-11-23', 'PRESS', 'https://example.org/news/1',"
                + " '가상 기사', '2026-11-25', '[AI 추정] 가상 기사 근거', ?, '가상 편집자', 'seed', 'seed', '2026-11-25T00:00:00+09:00')",
                rev, action, BANK, MEMBER);
    }

    private static final String CONTRACT_REF = "SELC~nowon~91~1";

    /** 사업계획 한 항목(노원, 2026~2027 문서) — 만든 항목 번호를 돌려준다. */
    private long plan() {
        jdbc.update("INSERT INTO INST_PLAN_IMPORT (INSTITUTION_ID, ORIGIN_CD, FILE_DATE, FILE_SHA256, FILE_BYTES, ITEM_COUNT, DOC_COUNT, IMPORTED_BY, IMPORTED_AT)"
                + " VALUES (?,?,?,?,?,?,?,?,?)", INST, "IMPORT", "2026-10-30", "00", 1, 1, 1, LEAD, "2026-11-19T00:00:00.000000+00:00");
        long imp = jdbc.queryForObject("SELECT MAX(IMPORT_ID) FROM INST_PLAN_IMPORT WHERE INSTITUTION_ID = ?", Long.class, INST);
        jdbc.update("INSERT INTO INST_PLAN_DOC (IMPORT_ID, INSTITUTION_ID, DOC_SEQ, TITLE, SRC_KIND_CD, PERIOD_FROM, PERIOD_TO, CHECKED_ON, COLLECTOR_AGENT)"
                + " VALUES (?,?,1,'가상 계획','FOUR_YEAR',2026,2027,'2026-10-30','test/1')", imp, INST);
        long doc = jdbc.queryForObject("SELECT MAX(DOC_ID) FROM INST_PLAN_DOC WHERE IMPORT_ID = ?", Long.class, imp);
        jdbc.update("INSERT INTO INST_PLAN_ITEM (DOC_ID, IMPORT_ID, INSTITUTION_ID, ROW_NO, FIELD_NAME, ITEM_NO, ITEM_NAME, CONTENT,"
                + " BUDGET_STATE_CD, CHECK_CD) VALUES (?,?,?,1,'복지','1-1',?,'가상 내용','UNVERIFIED','NOT_CHECKED')", doc, imp, INST, PLAN_ITEM);
        return jdbc.queryForObject("SELECT MAX(ITEM_ID) FROM INST_PLAN_ITEM WHERE IMPORT_ID = ?", Long.class, imp);
    }

    @Test
    public void 질문에서_금고_선정을_읽어_인용하고_기사_근거는_AI_추정이며_답_문장은_저장하지_않는다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        JsonNode b = searchOk(MEMBER2, q("선정 " + BANK));
        assertEquals("EXTRACT", b.path("answer").path("mode").asText());
        JsonNode c = b.path("citations").get(0);
        assertEquals("SELECTION", c.path("kind").asText());
        assertEquals(CONTRACT_REF, c.path("id").asText());
        assertTrue(c.path("ai_estimate").asBoolean());
        assertEquals("https://example.org/news/1", c.path("source_url").asText());
        assertTrue(b.path("answer").path("sentences").get(0).path("ai_estimate").asBoolean());
        assertFalse(b.path("answer").path("ai_generated").asBoolean());
        assertEquals("SELECTION", b.path("intent").path("kinds").get(0).asText());
        assertEquals("QUESTION", b.path("intent").path("source").path("kinds").asText());
        assertEquals("NONE", b.path("intent").path("source").path("period").asText());

        String qid = b.path("query_id").asText();
        String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid);
        assertTrue(stored.contains(CONTRACT_REF));
        assertFalse("답 문장·발췌 글을 저장하지 않는다", stored.contains(BANK) || stored.contains("가상 기사"));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='CITE' AND KIND_CD='SELECTION' AND REF_KEY=? AND QUERY_ID=?", CONTRACT_REF, qid));

        MvcResult panel = read("/archive/records/" + CONTRACT_REF, MEMBER2, "cite_open");
        assertEquals(text(panel), 200, status(panel));
        JsonNode p = json(panel);
        assertEquals("SELECTION", p.path("kind").asText());
        assertFalse(p.path("confidential").asBoolean());
        assertTrue(p.path("ai_estimate").asBoolean());
        assertEquals("inst_detail", p.path("detail_link").path("screen").asText());
        assertEquals("bank_contract", p.path("detail_link").path("section").asText());

        JsonNode again = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));   // 다시 열기 — 해석 결과가 함께 오고 문장은 새로 만든다
        assertEquals("EXTRACT", again.path("answer").path("mode").asText());
        assertEquals("QUESTION", again.path("intent").path("source").path("kinds").asText());
        assertEquals(1, again.path("citations").size());
    }

    @Test
    public void map_권한이_없는_chat_권한자에게는_금고_선정과_사업계획이_풀_패널_옛_질의_어디에도_없다_P0_1() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        long item = plan();
        String qid = searchOk(MEMBER2, q("선정 " + BANK)).path("query_id").asText();   // 권한 있을 때 저장한 질의
        assertEquals(1, searchOk(MEMBER2, q("사업계획 " + PLAN_ITEM)).path("citations").size());
        assertEquals(200, status(read("/archive/records/PLAN~" + item, MEMBER2, "cite_open")));

        userPerm(MEMBER2, "map", 0);   // 권한을 뺀다
        JsonNode s = searchOk(MEMBER2, q("선정 " + BANK));
        assertEquals("NOT_FOUND", s.path("answer").path("mode").asText());
        assertEquals(0, s.path("citations").size());
        assertEquals(0, s.path("counts").path("records").asInt());
        JsonNode p = searchOk(MEMBER2, q("사업계획 " + PLAN_ITEM));
        assertEquals(0, p.path("citations").size());
        assertEquals(404, status(read("/archive/records/" + CONTRACT_REF, MEMBER2, "cite_open")));
        assertEquals(404, status(read("/archive/records/PLAN~" + item, MEMBER2, "cite_open")));

        JsonNode reopened = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));   // 옛 질의 다시 열기 — 인용이 빠진다
        assertEquals("NOT_FOUND", reopened.path("answer").path("mode").asText());
        assertEquals(0, reopened.path("citations").size());
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_QUERY_CITE WHERE QUERY_ID=? AND SHOWN_CD='HISTORY'", qid));
        assertEquals(0, json(read("/archive/presets", MEMBER2, "preset")).path("items").size());   // 예시 질문 목록에도 흔적 없음
    }

    @Test
    public void 금고_줄을_취소한_뒤에는_검색과_패널에서_빠진다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        assertEquals(1, searchOk(MEMBER2, q("선정 " + BANK)).path("citations").size());
        contract(2, "CANCEL");
        assertEquals(0, searchOk(MEMBER2, q("선정 " + BANK)).path("citations").size());
        assertEquals(404, status(read("/archive/records/" + CONTRACT_REF, MEMBER2, "cite_open")));
    }

    @Test
    public void 사업계획은_질문의_기간과_겹칠_때만_모은다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        long item = plan();
        JsonNode hit = searchOk(MEMBER2, q("사업계획 " + PLAN_ITEM));
        assertEquals("PLAN~" + item, hit.path("citations").get(0).path("id").asText());
        JsonNode in2026 = searchOk(MEMBER2, q("2026년 사업계획 " + PLAN_ITEM));
        assertEquals(1, in2026.path("citations").size());
        assertEquals("2026-01-01", in2026.path("intent").path("date_from").asText());
        JsonNode in2020 = searchOk(MEMBER2, q("2020년 사업계획 " + PLAN_ITEM));
        assertEquals("NOT_FOUND", in2020.path("answer").path("mode").asText());
    }

    @Test
    public void kinds가_빈_목록이면_주지_않은_것이고_본문_kinds는_넓히지_않는다_P0_2() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        JsonNode none = searchOk(MEMBER2, "{\"question\":\"" + BANK + " 선정\",\"kinds\":[]}");
        assertEquals("kinds:[] 는 본문에 없음 — 질문에서 읽는다", "QUESTION", none.path("intent").path("source").path("kinds").asText());
        assertEquals(1, none.path("citations").size());

        JsonNode memoOnly = searchOk(MEMBER2, q("선정 " + BANK, "MEMO"));   // 본문이 MEMO 만 — 금고 줄이 있어도 넓히지 않는다
        assertEquals("NOT_FOUND", memoOnly.path("answer").path("mode").asText());
        assertEquals("FILTER", memoOnly.path("intent").path("source").path("kinds").asText());
        assertFalse(memoOnly.path("intent").path("kinds_relaxed").asBoolean());
        assertEquals(0, memoOnly.path("citations").size());
    }

    @Test
    public void 본문_kinds는_네_종류까지이고_모르는_종류_다섯_개는_400이다() throws Exception {
        memoFixture();
        assertEquals(200, status(search(MEMBER2, "{\"question\":\"기준금리\",\"kinds\":[\"MEMO\",\"MINUTES\",\"SELECTION\",\"PLAN\"]}")));
        for (String body : new String[]{
                "{\"question\":\"기준금리\",\"kinds\":[\"MEMO\",\"MINUTES\",\"SELECTION\",\"PLAN\",\"MEMO\"]}",
                "{\"question\":\"기준금리\",\"kinds\":[\"ATTEND\"]}"}) {
            MvcResult r = search(MEMBER2, body);
            assertEquals(body, 400, status(r));
            assertEquals("BAD_FILTER", json(r).path("detail").path("code").asText());
        }
    }

    @Test
    public void 작년은_메모의_이야기_날짜로_거르고_저장한_날은_쓰지_않는다() throws Exception {
        String bid = memoFixture();
        LocalDate lastYear = LocalDate.parse(Times.todayKst()).minusYears(1).withMonth(10).withDayOfMonth(21);
        memo(bid, 3, "(" + lastYear + ") 기준금리 확정 회의 결과 정리");   // 오늘 저장했지만 이야기 날짜는 작년
        JsonNode last = searchOk(MEMBER2, q("작년 기준금리 확정"));
        assertEquals(1, last.path("citations").size());
        assertEquals(ref(bid, 3), last.path("citations").get(0).path("id").asText());
        assertEquals(lastYear.toString(), last.path("citations").get(0).path("date").asText());
        assertEquals(lastYear.getYear() + "-01-01", last.path("intent").path("date_from").asText());
        assertEquals("QUESTION", last.path("intent").path("source").path("period").asText());

        JsonNode thisYear = searchOk(MEMBER2, q("올해 기준금리 확정"));   // 오늘 저장한 메모 1·2 는 올해, 3번은 작년이라 빠진다
        for (JsonNode c : thisYear.path("citations")) {
            assertFalse(ref(bid, 3).equals(c.path("id").asText()));
        }
        assertTrue(thisYear.path("citations").size() >= 1);
    }

    @Test
    public void 낱말이_안_맞아도_종류를_읽었으면_최근_순_보기로_그_범위를_보인다() throws Exception {
        String bid = memoFixture();
        minutesFixture(bid, HEAD);
        JsonNode b = searchOk(HEAD, q("회의록"));
        assertTrue(b.path("intent").path("browse").asBoolean());
        assertEquals("MINUTES", b.path("citations").get(0).path("kind").asText());
        assertEquals("MINUTES", b.path("intent").path("kinds").get(0).asText());
    }

    @Test
    public void 월일_질문은_그_날_회의록의_결정_할일_발언을_함께_보이고_다른_날_기록은_뺀다() throws Exception {
        LocalDate today = LocalDate.parse(Times.todayKst());
        LocalDate day = LocalDate.of(today.getYear(), 12, 9);
        if (day.isAfter(today)) {
            day = day.minusYears(1);   // 연도 말이 없는 미래 날짜는 작년으로 읽는다
        }
        String bid = memoFixture();
        long hit = minutesFixture(bid, HEAD);
        jdbc.update("UPDATE BOARD_MINUTES SET MEETING_DATE=? WHERE MINUTES_ID=?", day.toString(), hit);
        String[][] items = {{"TOPIC", "[시연 가상] 금리 본안 논의"}, {"TODO", "[시연 가상] 금리 본안 0.13%p 위원회 결과를 보고"}, {"OTHER", "[시연 가상] 기타 안건"}};
        for (int n = 0; n < items.length; n++) {
            jdbc.update("INSERT INTO BOARD_MINUTES_ITEM (MINUTES_ID, ITEM_NO, KIND_CD, SEG_NO, SECTION_NO, SECTION_TITLE, SORT_NO, BODY, EDITED_YN, DONE_YN)"
                    + " VALUES (?, ?, ?, NULL, 1, '항목', ?, ?, 0, 0)", hit, n + 1, items[n][0], n + 1, items[n][1]);
        }
        long other = minutesFixture(bid, HEAD, 990002L);   // 다른 날(2026-11-05) 회의록
        JsonNode b = searchOk(HEAD, q("12월 9일 회의록"));
        assertEquals(day.toString(), b.path("intent").path("date_from").asText());
        assertEquals(day.toString(), b.path("intent").path("date_to").asText());
        assertTrue(b.path("intent").path("period_label").asText().contains("12월 9일"));
        assertTrue(b.path("intent").path("browse").asBoolean());
        assertFalse(b.path("intent").path("kinds_relaxed").asBoolean());
        assertTrue("결정·할 일·발언이 3건을 넘게 함께 나온다", b.path("citations").size() > 3);
        boolean todo = false;
        for (JsonNode c : b.path("citations")) {
            String id = c.path("id").asText();
            assertFalse("다른 날 기록은 빠진다", id.endsWith("~" + other) || id.contains("~" + other + "~"));
            todo = todo || id.equals("MINI~" + hit + "~2");
        }
        assertTrue("할 일 항목이 인용에 있다", todo);
    }

    @Test
    public void 날짜_없는_낱말_질문은_여전히_3건에서_자른다() throws Exception {
        String bid = memoFixture();
        for (int n = 3; n <= 6; n++) {
            memo(bid, n, "기준금리 확정 추가 메모 " + n);
        }
        JsonNode b = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        assertFalse(b.path("intent").path("browse").asBoolean());
        assertEquals(3, b.path("citations").size());
    }

    // ── qa 12-20 23시 지적 반영(P1-1·P1-2·P2-3·P3) + 실화면 대조(B·E) ────────────────────

    @Test
    public void 은행_이름_질문은_금고_약정이_아니라_그_이름이_든_메모를_인용한다_P1_1() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        String bid = memoFixture();
        memo(bid, 3, "다른 은행 견적 — 신한은행 금리 0.12 제안");
        JsonNode b = searchOk(MEMBER2, q("신한은행 견적"));
        assertTrue(b.path("citations").size() >= 1);
        assertEquals(ref(bid, 3), b.path("citations").get(0).path("id").asText());
        assertEquals(0, b.path("intent").path("kinds").size());
        assertFalse(b.path("intent").path("browse").asBoolean());
    }

    @Test
    public void 내용어가_있는데_하나도_안_맞으면_찾지_못함이고_넓힌_뒤에도_최근_기록으로_답하지_않는다_P1_2() throws Exception {
        memoFixture();
        JsonNode b = searchOk(MEMBER2, q("메모 가나다라마바"));
        assertEquals("NOT_FOUND", b.path("answer").path("mode").asText());
        assertFalse(b.path("intent").path("browse").asBoolean());
        assertFalse(b.path("intent").path("kinds_relaxed").asBoolean());
        assertEquals(0, b.path("citations").size());
        assertEquals(0, b.path("counts").path("matched").asInt());
        assertEquals(0, b.path("counts").path("shown").asInt());
    }

    @Test
    public void 내용어가_없는_종류_질문은_최근_순_보기이고_matched_는_조건에_든_수_shown_은_보인_수다() throws Exception {
        memoFixture();
        JsonNode b = searchOk(MEMBER2, q("메모"));
        assertTrue(b.path("intent").path("browse").asBoolean());
        assertEquals(b.path("citations").size(), b.path("counts").path("shown").asInt());
        assertTrue(b.path("counts").path("matched").asInt() >= b.path("counts").path("shown").asInt());
        assertTrue(b.path("counts").path("shown").asInt() >= 1);
    }

    @Test
    public void 기관처럼_보이는_낱말이_어느_기관과도_안_맞으면_다른_기록으로_답하지_않고_찾지_못함이다() throws Exception {
        memoFixture();
        JsonNode b = searchOk(MEMBER2, q("가상산업진흥원 메모"));
        assertEquals("NOT_FOUND", b.path("answer").path("mode").asText());
        assertEquals("가상산업진흥원", b.path("intent").path("unmatched_institution").asText());
        assertEquals(0, b.path("citations").size());
        assertEquals(0, b.path("counts").path("shown").asInt());
    }

    @Test
    public void 선정_기록이_없는_기관에_유찰_이유를_물으면_일반_낱말로_넓히지_않고_찾지_못함이다() throws Exception {
        memoFixture();
        JsonNode b = searchOk(MEMBER2, q("유찰 이유"));
        assertEquals("NOT_FOUND", b.path("answer").path("mode").asText());
        assertEquals(0, b.path("citations").size());
        assertFalse(b.path("intent").path("kinds_relaxed").asBoolean());
    }

    @Test
    public void 종류를_넓혔을_때_종류_낱말이_든_메모가_있으면_그_메모를_인용한다() throws Exception {
        String bid = memoFixture();
        memo(bid, 4, "지난 입찰은 응찰 은행이 1곳뿐이라 유찰 처리했다");
        JsonNode b = searchOk(MEMBER2, q("유찰 이유"));
        assertTrue(b.path("citations").size() >= 1);
        assertEquals(ref(bid, 4), b.path("citations").get(0).path("id").asText());
        assertTrue(b.path("intent").path("kinds_relaxed").asBoolean());
    }

    @Test
    public void 못_찾은_기관_낱말은_terms_에_다시_나오지_않는다() throws Exception {
        memoFixture();
        JsonNode b = searchOk(MEMBER2, q("가상산업진흥원 메모"));
        assertEquals("가상산업진흥원", b.path("intent").path("unmatched_institution").asText());
        for (JsonNode t : b.path("intent").path("terms")) {
            assertFalse("가상산업진흥원".equals(t.path("word").asText()));
        }
    }

    @Test
    public void 종류를_정하지_않은_질의는_F_KINDS_가_null이고_읽은_종류는_그_종류만_저장한다_P2_3() throws Exception {
        memoFixture();
        String none = searchOk(MEMBER2, q("기준금리 확정")).path("query_id").asText();
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY WHERE QUERY_ID=? AND F_KINDS IS NULL", none));
        String memo = searchOk(MEMBER2, q("메모 가나다라마바")).path("query_id").asText();   // 넓혀도 못 찾음 — 원래 읽은 종류만
        assertEquals("MEMO", jdbc.queryForObject("SELECT F_KINDS FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, memo));
    }

    @Test
    public void 옛_LLM_기록을_다시_열면_저장된_문장은_쓰지_않고_발췌로_새로_만든다() throws Exception {
        String bid = memoFixture();
        String qid = searchOk(MEMBER2, q("기준금리 확정")).path("query_id").asText();
        jdbc.update("UPDATE ARCHIVE_QUERY SET ANSWER_MODE='LLM', ANSWER_JSON=? WHERE QUERY_ID=?",
                "{\"mode\":\"LLM\",\"sentences\":[{\"refs\":[\"" + ref(bid, 1) + "\"],\"text\":\"비밀문장\"}]}", qid);
        MvcResult r = read("/archive/queries/" + qid, MEMBER2, "history_open");
        assertEquals(text(r), 200, status(r));
        JsonNode again = json(r);
        assertEquals("EXTRACT", again.path("answer").path("mode").asText());
        assertEquals("LLM", again.path("answer").path("reopened_from").asText());
        assertFalse(text(r).contains("비밀문장"));
    }

    @Test
    public void 금액_낱말은_순위_낱말로_남아_그_메모를_찾는다_P3() throws Exception {
        String bid = memoFixture();
        memo(bid, 3, "출연금 2000만원 협의 완료");
        JsonNode b = searchOk(MEMBER2, q("2000만원"));
        assertTrue(b.path("citations").size() >= 1);
        assertEquals(ref(bid, 3), b.path("citations").get(0).path("id").asText());
    }

    // ── AI 답 연결(12-20 23시 설계) — Ollama 는 가짜, ArchiveLlm 은 searchService 에 바꿔 끼운다(@MockBean 은 컨텍스트를 쪼갠다) ─────────────

    @SuppressWarnings("unchecked")
    private void aiOn() {
        originalLlm = ReflectionTestUtils.getField(searchService, "llm");
        originalCooldown = ((Integer) ReflectionTestUtils.getField(settings, "llmCooldownSeconds")).intValue();
        aiClient = mock(OllamaLlmClient.class);
        ObjectProvider<OllamaLlmClient> provider = mock(ObjectProvider.class);
        aiDrafts = mock(ScriptDraftService.class);
        when(provider.getIfAvailable()).thenReturn(aiClient);
        when(aiClient.state()).thenReturn(OllamaGuard.State.READY);
        when(aiDrafts.tryGateOnly()).thenReturn(true);
        ReflectionTestUtils.setField(searchService, "llm", new ArchiveLlm(provider, aiDrafts, settings, new OllamaProperties()));
        ReflectionTestUtils.setField(settings, "llm", true);
        ReflectionTestUtils.setField(settings, "llmCooldownSeconds", 0);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void aiSays(String text, String... sources) {
        ArchiveLlmOut o = new ArchiveLlmOut();
        ArchiveLlmOut.Sentence s = new ArchiveLlmOut.Sentence();
        s.text = text;
        s.sources = Arrays.asList(sources);
        o.sentences = Collections.singletonList(s);
        doReturn(new LlmResponse<ArchiveLlmOut>(o, "test-model", false)).when(aiClient).draft(any());
    }

    private static final String AI_OK = "기준금리는 2.35% 가산 0.50% 로 검토가 필요합니다";

    // ── 발췌 먼저, AI 문장은 나중에(12-22) — llm-async. 시험은 작업을 호출 스레드에서 바로 돌려(@Transactional 시험의 같은 트랜잭션) 폴링 결과를 결정적으로 본다 ──

    private void asyncOn() {
        ReflectionTestUtils.setField(settings, "llmAsync", true);
        aiJobs.setSyncForTest(true);
    }

    @Test
    public void 비동기_AI가_성공하면_첫_응답은_발췌이고_폴링이_AI_문장을_주며_감사가_남는다() throws Exception {
        String bid = memoFixture();
        aiOn();
        asyncOn();
        aiSays(AI_OK, "S1");
        JsonNode b = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        JsonNode a = b.path("answer");
        String qid = b.path("query_id").asText();
        assertEquals("EXTRACT", a.path("mode").asText());
        assertFalse(a.path("ai_generated").asBoolean());
        assertTrue(a.path("ai_pending").asBoolean());
        assertEquals("/archive/answers/" + qid + "/ai", a.path("ai_poll").asText());
        assertTrue(a.path("fallback_cd").isNull());
        assertTrue(a.path("model").isNull());
        assertEquals(ref(bid, 1), b.path("citations").get(0).path("id").asText());

        MvcResult pr = read("/archive/answers/" + qid + "/ai", MEMBER2, "ask");
        assertEquals(text(pr), 200, status(pr));
        assertEquals("no-store", pr.getResponse().getHeader("Cache-Control"));
        JsonNode p = json(pr);
        assertEquals("DONE", p.path("status").asText());
        assertEquals("SENTENCES", p.path("ai").path("kind").asText());
        assertEquals("c1", p.path("ai").path("sentences").get(0).path("cite_ids").get(0).asText());
        assertEquals("test-model", p.path("ai").path("model").asText());
        assertTrue(p.path("fallback_cd").isNull());
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY WHERE QUERY_ID=? AND ANSWER_MODE='LLM' AND MODEL_NAME='test-model'", qid));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND OUTCOME='OK' AND QUERY_ID=? AND REF_KEY=?", qid, ref(bid, 1)));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_ANSWER' AND OUTCOME='OK' AND QUERY_ID=?", qid));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='CITE' AND QUERY_ID=? AND REF_KEY=?", qid, ref(bid, 1)));
        String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid);
        assertFalse("AI 문장 글을 저장하지 않는다", stored.contains("검토가") || stored.contains("\"text\""));
    }

    @Test
    public void 비동기에서_모델을_부를_수_없으면_첫_응답이_LLM_OFF를_알리고_폴링은_404다() throws Exception {
        memoFixture();
        aiOn();
        asyncOn();
        when(aiClient.state()).thenReturn(OllamaGuard.State.OFF);
        JsonNode b = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        assertEquals("EXTRACT", b.path("answer").path("mode").asText());
        assertFalse(b.path("answer").path("ai_pending").asBoolean());
        assertTrue(b.path("answer").path("ai_poll").isNull());
        assertEquals("LLM_OFF", b.path("answer").path("fallback_cd").asText());
        assertEquals(404, status(read("/archive/answers/" + b.path("query_id").asText() + "/ai", MEMBER2, "ask")));
        verify(aiClient, never()).draft(any());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void 비동기_AI가_실패하면_폴링이_사유를_주고_질의_행과_감사에_남는다() throws Exception {
        String bid = memoFixture();
        aiOn();
        asyncOn();
        doThrow(new LlmCallException(LlmCallException.TIMEOUT, 0)).when(aiClient).draft(any());
        JsonNode b = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        String qid = b.path("query_id").asText();
        assertTrue(b.path("answer").path("ai_pending").asBoolean());
        JsonNode p = json(read("/archive/answers/" + qid + "/ai", MEMBER2, "ask"));
        assertEquals("FAILED", p.path("status").asText());
        assertEquals("LLM_TIMEOUT", p.path("fallback_cd").asText());
        assertTrue(p.path("ai").isNull());
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY WHERE QUERY_ID=? AND ANSWER_MODE='EXTRACT' AND FALLBACK_CD='LLM_TIMEOUT'", qid));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_ANSWER' AND OUTCOME='FAIL' AND QUERY_ID=?", qid));
        assertEquals("보낸 입력은 실패해도 남는다", 1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND QUERY_ID=? AND REF_KEY=?", qid, ref(bid, 1)));
        verify(aiDrafts, times(1)).release();
    }

    @Test
    public void 비동기_관문이_차_있으면_LLM_BUSY이고_보낸_입력_기록은_없다() throws Exception {
        memoFixture();
        aiOn();
        asyncOn();
        aiSays(AI_OK, "S1");
        when(aiDrafts.tryGateOnly()).thenReturn(false);
        JsonNode b = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        String qid = b.path("query_id").asText();
        JsonNode p = json(read("/archive/answers/" + qid + "/ai", MEMBER2, "ask"));
        assertEquals("FAILED", p.path("status").asText());
        assertEquals("LLM_BUSY", p.path("fallback_cd").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND QUERY_ID=?", qid));
        verify(aiClient, never()).draft(any());
    }

    // ── 회의록 답의 '2. 상세 내용' AI 주제별 정리(12-22) — llm-detail, 요약 뒤 두 번째 모델 호출 ──

    private static final String MIN_AI_SUMMARY = "협의는 다음 회의에서 마무리하기로 했습니다";

    private void detailOn() {
        ReflectionTestUtils.setField(settings, "llmDetail", true);
    }

    /** 첫 호출은 요약(ArchiveLlmOut), 둘째 호출은 상세(ArchiveLlmDetailOut) — 둘째에 null 을 주면 TIMEOUT 을 던진다. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void aiSaysSummaryThenDetail(ArchiveLlmDetailOut second) {
        ArchiveLlmOut o = new ArchiveLlmOut();
        ArchiveLlmOut.Sentence s = new ArchiveLlmOut.Sentence();
        s.text = MIN_AI_SUMMARY;
        s.sources = Arrays.asList("S1");
        o.sentences = Collections.singletonList(s);
        org.mockito.stubbing.Stubber st = doReturn(new LlmResponse<ArchiveLlmOut>(o, "test-model", false));
        (second == null ? st.doThrow(new LlmCallException(LlmCallException.TIMEOUT, 0))
                : st.doReturn(new LlmResponse<ArchiveLlmDetailOut>(second, "test-model", false))).when(aiClient).draft(any());
    }

    private static ArchiveLlmDetailOut oneDetail() {
        ArchiveLlmDetailOut.Item it = new ArchiveLlmDetailOut.Item();
        it.topic = "한도 협의";
        it.who = "참석자 1";
        it.text = MIN_AI_SUMMARY;
        it.sources = Arrays.asList("S1");
        ArchiveLlmDetailOut d = new ArchiveLlmDetailOut();
        d.details = Collections.singletonList(it);
        return d;
    }

    @Test
    public void 회의록_답은_요약_뒤_상세_정리를_이어_부르고_폴링이_details와_감사를_준다() throws Exception {
        String bid = memoFixture();
        long id = minutesFixture(bid, HEAD);
        aiOn();
        asyncOn();
        detailOn();
        aiSaysSummaryThenDetail(oneDetail());
        JsonNode b = searchOk(HEAD, q("출연금 한도", "MINUTES"));
        String qid = b.path("query_id").asText();
        assertTrue(b.path("answer").path("ai_pending").asBoolean());
        JsonNode p = json(read("/archive/answers/" + qid + "/ai", HEAD, "ask"));
        assertEquals("DONE", p.path("status").asText());
        assertEquals("DONE", p.path("detail_status").asText());
        assertEquals(MIN_AI_SUMMARY, p.path("ai").path("sentences").get(0).path("text").asText());
        JsonNode d = p.path("ai").path("details").get(0);
        assertEquals("c1", d.path("cite_ids").get(0).asText());
        assertEquals("참석자 1", d.path("who").asText());
        assertEquals("한도 협의", d.path("topic").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_DETAIL' AND OUTCOME='OK' AND QUERY_ID=?", qid));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_ANSWER' AND OUTCOME='OK' AND QUERY_ID=?", qid));
        assertEquals("같은 기록을 두 번 보냈으니 LLM_FEED 도 두 행", 2,
                count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND QUERY_ID=? AND REF_KEY=?", qid, "MINU~" + id + "~1"));
        String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid);
        assertFalse("상세 글·주제를 저장하지 않는다", stored.contains("한도 협의") || stored.contains(MIN_AI_SUMMARY));
        verify(aiClient, times(2)).draft(any());
        verify(aiDrafts, times(2)).release();
    }

    @Test
    public void 상세_호출이_실패하면_요약은_남고_detail_status가_FAILED이며_AI_DETAIL_FAIL이_남는다() throws Exception {
        String bid = memoFixture();
        minutesFixture(bid, HEAD);
        aiOn();
        asyncOn();
        detailOn();
        aiSaysSummaryThenDetail(null);
        String qid = searchOk(HEAD, q("출연금 한도", "MINUTES")).path("query_id").asText();
        JsonNode p = json(read("/archive/answers/" + qid + "/ai", HEAD, "ask"));
        assertEquals("DONE", p.path("status").asText());
        assertEquals("FAILED", p.path("detail_status").asText());
        assertEquals(MIN_AI_SUMMARY, p.path("ai").path("sentences").get(0).path("text").asText());
        assertTrue(p.path("ai").path("details").isMissingNode());
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_DETAIL' AND OUTCOME='FAIL' AND QUERY_ID=?", qid));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_ANSWER' AND OUTCOME='OK' AND QUERY_ID=?", qid));
        verify(aiClient, times(2)).draft(any());
    }

    @Test
    public void 메모_답이거나_상세_설정이_꺼져_있으면_상세를_부르지_않는다() throws Exception {
        String bid = memoFixture();
        minutesFixture(bid, HEAD);
        aiOn();
        asyncOn();
        detailOn();
        aiSays(AI_OK, "S1");
        String memoQid = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        JsonNode memo = json(read("/archive/answers/" + memoQid + "/ai", MEMBER2, "ask"));
        assertEquals("DONE", memo.path("status").asText());
        assertTrue("메모 답은 상세를 쓰지 않는다 — 키 자체가 없다", memo.path("detail_status").isMissingNode());
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_DETAIL' AND QUERY_ID=?", memoQid));
        verify(aiClient, times(1)).draft(any());

        ReflectionTestUtils.setField(settings, "llmDetail", false);
        aiSaysSummaryThenDetail(oneDetail());
        String minQid = searchOk(HEAD, q("출연금 한도", "MINUTES")).path("query_id").asText();
        JsonNode min = json(read("/archive/answers/" + minQid + "/ai", HEAD, "ask"));
        assertEquals("DONE", min.path("status").asText());
        assertTrue(min.path("detail_status").isMissingNode());
        assertTrue(min.path("ai").path("details").isMissingNode());
        verify(aiClient, times(2)).draft(any());   // 메모 1 + 회의록 1 — 설정이 꺼지면 둘째 호출이 없다
    }

    @Test
    public void 비동기_폴링은_본인만_보고_없는_것_남의_것_형식_오류는_같은_404이며_헤더가_없으면_401이다() throws Exception {
        memoFixture();
        aiOn();
        asyncOn();
        aiSays(AI_OK, "S1");
        String qid = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        String path = "/archive/answers/" + qid + "/ai";
        assertEquals(200, status(read(path, MEMBER2, "ask")));
        MvcResult other = read(path, LEAD2, "ask");
        assertEquals(404, status(other));
        MvcResult missing = read("/archive/answers/0000000000000000/ai", MEMBER2, "ask");
        assertEquals(404, status(missing));
        assertEquals("남의 것과 없는 것의 응답이 같다", text(missing), text(other));
        assertEquals(404, status(read("/archive/answers/not-a-qid/ai", MEMBER2, "ask")));
        assertEquals(401, status(read(path, null, "ask")));
    }

    @Test
    public void 비동기_AI_문장의_내부_표식은_지우고_칩_번호는_그대로다() throws Exception {
        memoFixture();
        aiOn();
        asyncOn();
        aiSays(AI_OK + " (S1)", "S1");
        String qid = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        JsonNode s = json(read("/archive/answers/" + qid + "/ai", MEMBER2, "ask")).path("ai").path("sentences").get(0);
        assertEquals(AI_OK, s.path("text").asText());
        assertEquals("c1", s.path("cite_ids").get(0).asText());
    }

    @Test
    public void 동기와_비동기_모두_원문에_없는_단정어_문장은_버린다() throws Exception {
        memoFixture();
        aiOn();
        aiSays("기준금리는 2.35% 가산 0.50% 로 승인되었습니다", "S1");   // '승인'은 머리(세트 이름 '시험 승인안')에만 — 서울시교육청 실측형
        JsonNode sync = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        assertEquals("EXTRACT", sync.path("answer").path("mode").asText());
        assertEquals("UNGROUNDED", sync.path("answer").path("fallback_cd").asText());
        간격_상태를_비운다();
        asyncOn();
        String qid = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        JsonNode p = json(read("/archive/answers/" + qid + "/ai", MEMBER2, "ask"));
        assertEquals("FAILED", p.path("status").asText());
        assertEquals("UNGROUNDED", p.path("fallback_cd").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_ANSWER' AND OUTCOME='FAIL' AND QUERY_ID=?", qid));
    }

    @Test
    public void 비동기_작업이_결과_감사_전에_예외를_던지면_LLM_ERROR와_AI_ANSWER_FAIL을_남긴다() throws Exception {
        memoFixture();
        aiOn();
        asyncOn();
        aiSays(AI_OK, "S1");
        when(aiDrafts.tryGateOnly()).thenThrow(new IllegalStateException("가상 내부 오류"));   // run() 의 try 밖 — call() 밖으로 샌다
        String qid = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        MvcResult pr = read("/archive/answers/" + qid + "/ai", MEMBER2, "ask");
        JsonNode p = json(pr);
        assertEquals("FAILED", p.path("status").asText());
        assertEquals("LLM_ERROR", p.path("fallback_cd").asText());
        assertFalse(text(pr).contains("가상 내부 오류"));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY WHERE QUERY_ID=? AND ANSWER_MODE='EXTRACT' AND FALLBACK_CD='LLM_ERROR'", qid));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_ANSWER' AND OUTCOME='FAIL' AND QUERY_ID=?", qid));
        assertEquals("모델에 보내기 전 실패 — 보낸 기록 없음", 0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND QUERY_ID=?", qid));
    }

    @Test
    public void 비동기_폴링은_PENDING이면_접근_이력을_남기지_않고_DONE과_404는_남긴다() throws Exception {
        memoFixture();
        aiOn();
        asyncOn();
        aiSays(AI_OK, "S1");
        String qid = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("query_id").asText();
        String path = "/archive/answers/" + qid + "/ai";
        String sql = "SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='API' AND REQ_PATH=?";
        Object job = ReflectionTestUtils.invokeMethod(aiJobs, "get", qid);
        Object done = ReflectionTestUtils.getField(job, "result");
        ReflectionTestUtils.setField(job, "result", null);   // 진행 중으로 되돌린다
        assertEquals("PENDING", json(read(path, MEMBER2, "ask")).path("status").asText());
        assertEquals("PENDING 폴링은 남기지 않는다", 0, count(sql, path));
        ReflectionTestUtils.setField(job, "result", done);
        assertEquals("DONE", json(read(path, MEMBER2, "ask")).path("status").asText());
        assertEquals(1, count(sql, path));
        String missing = "/archive/answers/0000000000000000/ai";
        int before = count(sql, missing);
        assertEquals(404, status(read(missing, MEMBER2, "ask")));
        assertEquals(before + 1, count(sql, missing));
    }

    @Test
    public void llm_async가_꺼져_있으면_첫_응답이_예전처럼_LLM_답이고_ai_pending은_거짓이다() throws Exception {
        memoFixture();
        aiOn();
        aiSays(AI_OK, "S1");
        JsonNode a = searchOk(MEMBER2, q("기준금리 확정", "MEMO")).path("answer");
        assertEquals("LLM", a.path("mode").asText());
        assertTrue(a.path("ai_generated").asBoolean());
        assertFalse(a.path("ai_pending").asBoolean());
        assertTrue(a.path("ai_poll").isNull());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void AI_답이_검증을_통과하면_LLM_답이고_입력_기록이_남고_문장은_저장되지_않으며_다시_열면_발췌다() throws Exception {
        String bid = memoFixture();
        aiOn();
        aiSays(AI_OK, "S1");
        JsonNode b = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        JsonNode a = b.path("answer");
        assertEquals("LLM", a.path("mode").asText());
        assertTrue(a.path("ai_generated").asBoolean());
        assertEquals("test-model", a.path("model").asText());
        assertTrue(a.path("fallback_cd").isNull());
        assertEquals("c1", a.path("sentences").get(0).path("cite_ids").get(0).asText());
        assertEquals(ref(bid, 1), b.path("citations").get(0).path("id").asText());
        String qid = b.path("query_id").asText();
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY WHERE QUERY_ID=? AND ANSWER_MODE='LLM' AND MODEL_NAME='test-model'", qid));
        assertEquals("모델에 보낸 기록 1줄", 1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND OUTCOME='OK' AND QUERY_ID=? AND REF_KEY=?", qid, ref(bid, 1)));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='CITE' AND QUERY_ID=? AND REF_KEY=?", qid, ref(bid, 1)));
        String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid);
        assertFalse("AI 문장 글을 저장하지 않는다", stored.contains("검토가") || stored.contains("\"text\""));

        ArgumentCaptor<LlmRequest> cap = ArgumentCaptor.forClass(LlmRequest.class);   // 프롬프트 — 지시는 system, 작성자 이름은 보내지 않는다
        verify(aiClient).draft(cap.capture());
        assertTrue(cap.getValue().getSystem().contains("찾지 못했다"));
        assertFalse(cap.getValue().getPrompt().contains("가상 작성자"));

        JsonNode again = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));   // 다시 열기 — 모델을 다시 부르지 않고 발췌로
        assertEquals("EXTRACT", again.path("answer").path("mode").asText());
        assertEquals("LLM", again.path("answer").path("reopened_from").asText());
        assertFalse(again.path("answer").path("ai_generated").asBoolean());
        assertTrue(again.path("answer").path("model").isNull());
        assertFalse(again.toString().contains("검토가"));
        verify(aiClient, times(1)).draft(any());
    }

    @Test
    public void AI_문장의_숫자가_기록과_다르면_발췌_답과_UNGROUNDED이고_보낸_입력은_기록에_남는다() throws Exception {
        String bid = memoFixture();
        aiOn();
        aiSays("기준금리는 3.10% 가산 0.50% 로 검토가 필요합니다", "S1");
        MvcResult r = search(MEMBER2, q("기준금리 확정", "MEMO"));
        JsonNode b = json(r);
        assertEquals("EXTRACT", b.path("answer").path("mode").asText());
        assertEquals("UNGROUNDED", b.path("answer").path("fallback_cd").asText());
        assertTrue(b.path("answer").path("model").isNull());
        assertFalse(text(r).contains("3.10"));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND QUERY_ID=? AND REF_KEY=?", b.path("query_id").asText(), ref(bid, 1)));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void AI가_시간_초과이거나_관문이_차_있으면_발췌_답이고_관문은_해제된다() throws Exception {
        memoFixture();
        aiOn();
        doThrow(new LlmCallException(LlmCallException.TIMEOUT, 0)).when(aiClient).draft(any());
        JsonNode t = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        assertEquals("EXTRACT", t.path("answer").path("mode").asText());
        assertEquals("LLM_TIMEOUT", t.path("answer").path("fallback_cd").asText());
        verify(aiDrafts, times(1)).release();
        assertEquals("보낸 입력은 실패해도 남는다", 1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND QUERY_ID=?", t.path("query_id").asText()));

        when(aiDrafts.tryGateOnly()).thenReturn(false);
        JsonNode busy = searchOk(MEMBER2, q("기준금리 확정", "MEMO"));
        assertEquals("LLM_BUSY", busy.path("answer").path("fallback_cd").asText());
        assertEquals("보내지 않았으니 입력 기록도 없다", 0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND QUERY_ID=?", busy.path("query_id").asText()));
        verify(aiClient, times(1)).draft(any());
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='SEARCH' AND OUTCOME='OK' AND QUERY_ID=?", busy.path("query_id").asText()));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void 찾지_못함과_권한_밖_질문에는_AI를_부르지_않는다() throws Exception {
        memoFixture();
        aiOn();
        aiSays(AI_OK, "S1");
        JsonNode none = searchOk(MEMBER2, q("메모 가나다라마바"));
        assertEquals("NOT_FOUND", none.path("answer").path("mode").asText());
        JsonNode noAuth = searchOk(LEAD2, q("기준금리 확정", "MEMO"));   // 담당이 아니라 메모가 보이지 않는다
        assertEquals("NOT_FOUND", noAuth.path("answer").path("mode").asText());
        verify(aiClient, never()).draft(any());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void AI에_보낸_회의록은_BOARD_MINUTES_ACT에_ARCHIVE_LLM_FEED로_남는다() throws Exception {
        String bid = memoFixture();
        long id = minutesFixture(bid, HEAD);
        aiOn();
        aiSays("출연금 한도 협의는 다음 회의에서 마무리하기로 했습니다", "S1");
        JsonNode b = searchOk(HEAD, q("출연금 한도", "MINUTES"));
        assertEquals("LLM", b.path("answer").path("mode").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_LLM_FEED' AND OUTCOME='OK' AND ACTOR_EMP_NO=?", id, HEAD));
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_CITE' AND OUTCOME='OK'", id));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND QUERY_ID=?", b.path("query_id").asText()));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void 입력만_되고_인용되지_않은_회의록에도_ARCHIVE_LLM_FEED가_남는다_F6() throws Exception {
        String bid = memoFixture();
        long a = minutesFixture(bid, HEAD);
        long b = minutesFixture(bid, HEAD, 990002L);
        aiOn();
        aiSays("출연금 한도 협의는 다음 회의에서 마무리하기로 했습니다", "S1");   // 두 회의록이 모델에 가지만 문장은 S1 하나만 인용한다
        JsonNode r = searchOk(HEAD, q("출연금 한도", "MINUTES"));
        assertEquals("LLM", r.path("answer").path("mode").asText());
        assertEquals(1, r.path("citations").size());
        assertEquals(1, count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_LLM_FEED' AND OUTCOME='OK' AND ACTOR_EMP_NO=?", a, HEAD));
        assertEquals("인용되지 않은 회의록도 입력으로 남는다", 1,
                count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID=? AND ACTION_CD='ARCHIVE_LLM_FEED' AND OUTCOME='OK' AND ACTOR_EMP_NO=?", b, HEAD));
        assertEquals("인용은 한 건뿐", 1,
                count("SELECT COUNT(*) FROM BOARD_MINUTES_ACT WHERE MINUTES_ID IN (?, ?) AND ACTION_CD='ARCHIVE_CITE' AND OUTCOME='OK'", a, b));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void AI가_켜져_있으면_예시_질문도_예시_답_없이_AI_경로를_탄다_A2() throws Exception {
        memoFixture();
        aiOn();   // llm=true
        aiSays(AI_OK, "S1");
        String body = "{\"question\":\"시험 금리는 얼마였나요?\",\"preset_id\":\"Q1\"}";
        JsonNode a = searchOk(MEMBER2, body);
        assertNotEquals("llm=true 이면 예시 답(DEMO)을 쓰지 않는다", "DEMO", a.path("answer").path("mode").asText());
        assertFalse(a.path("demo").asBoolean());
        assertEquals("예시 질문 목록도 비운다", 0, json(read("/archive/presets", MEMBER2, "preset")).path("items").size());
        String qid = a.path("query_id").asText();
        assertNotEquals("다시 열어도 DEMO 가 아니다", "DEMO", json(read("/archive/queries/" + qid, MEMBER2, "history_open")).path("answer").path("mode").asText());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void 낱말_표시는_인용되지_않은_후보_기록까지_보고_다시_열어도_같다_F3() throws Exception {
        String bid = memoFixture();
        memo(bid, 3, "견적 비교표 검토 완료");
        aiOn();
        aiSays(AI_OK, "S1");
        JsonNode b = searchOk(MEMBER2, q("기준금리 확정 견적", "MEMO"));
        assertEquals("LLM", b.path("answer").path("mode").asText());
        assertEquals(1, b.path("citations").size());
        assertEquals(ref(bid, 1), b.path("citations").get(0).path("id").asText());
        assertEquals("인용되지 않은 3번 메모에만 있어도 '있음'", Boolean.TRUE, termHit(b, "견적"));
        JsonNode again = json(read("/archive/queries/" + b.path("query_id").asText(), MEMBER2, "history_open"));
        assertEquals(Boolean.TRUE, termHit(again, "견적"));
    }

    @Test
    public void 금고_선정_문장의_은행_이름이_인용_줄과_다르면_버리고_같으면_통과한다_F1() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        aiOn();
        aiSays("기사 근거 2026-11-24 국민은행으로 확정되었습니다", "S1");   // 기사·근거는 비고에 있고 날짜도 줄에 있지만 은행 이름이 다르다
        JsonNode bad = searchOk(MEMBER2, q("선정 " + BANK));
        assertEquals("EXTRACT", bad.path("answer").path("mode").asText());
        assertEquals("UNGROUNDED", bad.path("answer").path("fallback_cd").asText());

        aiSays("기사 근거 2026-11-24 " + BANK + "으로 확정되었습니다", "S1");
        JsonNode ok = searchOk(MEMBER2, q("선정 " + BANK));
        assertEquals("LLM", ok.path("answer").path("mode").asText());
    }

    @Test
    public void 금고_선정_답은_값_글에_근거할_때만_통과하고_AI_추정_입력이면_표시한다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        aiOn();
        aiSays("가상 기사 근거로 2026-11-24 부터 선정되었습니다", "S1");   // 비고(값 글)의 낱말 2개 이상 + 날짜 근거
        JsonNode ok = searchOk(MEMBER2, q("선정 " + BANK));
        assertEquals("LLM", ok.path("answer").path("mode").asText());
        assertTrue(ok.path("answer").path("ai_estimate_inputs").asBoolean());
        assertEquals(CONTRACT_REF, ok.path("citations").get(0).path("id").asText());

        aiSays("2026-11-24 국민은행으로 확정되었습니다", "S1");   // 날짜 조각만 겹치고 은행은 기록에 없다
        JsonNode bad = searchOk(MEMBER2, q("선정 " + BANK));
        assertEquals("EXTRACT", bad.path("answer").path("mode").asText());
        assertEquals("UNGROUNDED", bad.path("answer").path("fallback_cd").asText());
    }

    @Test
    public void 응답의_terms는_질문의_남은_낱말이_인용_기록에_있는지_알리고_다시_열어도_같다() throws Exception {
        String bid = memoFixture();
        memo(bid, 3, "견적 비교표 검토 완료");
        JsonNode b = searchOk(MEMBER2, q("신한은행 견적"));
        assertEquals(ref(bid, 3), b.path("citations").get(0).path("id").asText());
        assertEquals(Boolean.FALSE, termHit(b, "신한은행"));
        assertEquals(Boolean.TRUE, termHit(b, "견적"));

        JsonNode again = json(read("/archive/queries/" + b.path("query_id").asText(), MEMBER2, "history_open"));
        assertEquals(Boolean.FALSE, termHit(again, "신한은행"));
        assertEquals(Boolean.TRUE, termHit(again, "견적"));
        String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, b.path("query_id").asText());
        assertFalse("낱말 글은 저장하지 않고 자리 번호만 저장한다", stored.contains("신한은행") || stored.contains("견적"));

        JsonNode none = searchOk(MEMBER2, q("메모 가나다라마바"));   // 찾지 못함 — 전부 hit=false
        assertEquals(Boolean.FALSE, termHit(none, "가나다라마바"));
    }

    private static Boolean termHit(JsonNode b, String word) {
        for (JsonNode t : b.path("intent").path("terms")) {
            if (word.equals(t.path("word").asText())) {
                return Boolean.valueOf(t.path("hit").asBoolean());
            }
        }
        throw new AssertionError("terms 에 없는 낱말: " + word);
    }

    @Test
    public void 다시_열기는_금고_선정과_사업계획_문장도_처음_답과_같고_개수를_복원한다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        plan();
        for (String question : new String[]{"선정 " + BANK, "사업계획 " + PLAN_ITEM}) {
            JsonNode first = searchOk(MEMBER2, q(question));
            assertEquals(question, 1, first.path("citations").size());
            String qid = first.path("query_id").asText();
            String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid);
            assertTrue(stored.contains("\"counts\""));
            JsonNode again = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));
            assertEquals(question, first.path("answer").path("sentences").get(0).path("text").asText(),
                    again.path("answer").path("sentences").get(0).path("text").asText());
            assertEquals(question, first.path("counts"), again.path("counts"));
            assertFalse("저장된 JSON 에 문장 글이 없다", stored.contains("가상 내용") || stored.contains(BANK));
            간격_상태를_비운다();
        }
    }

    // ── 12-21: 후속 질문(되묻기 CLARIFY)·시점 머리말 ─────────────────────────────

    /** 다른 기관(도봉)의 금고 약정 한 줄 — 계약 92번. 약정 기간 2026-11-24~2029-11-23. */
    private void contractDobong() {
        jdbc.update("INSERT INTO INST_BANK_CONTRACT (INSTITUTION_ID, CONTRACT_NO, REV_NO, ACTION_CD, ORIGIN_CD, RANK_CD, BANK_CD, BANK_NAME_ETC,"
                + " TERM_FROM, TERM_TO, SRC_KIND, SRC_URL, SRC_NO, CHECKED_DATE, NOTE, EDITOR_EMP_NO, EDITOR_NAME, SCREEN_ID, BUTTON_ID, SAVED_AT)"
                + " VALUES ('dobong', 92, 1, 'SAVE', 'MANUAL', 'FIRST', 'ETC', ?, '2026-11-24', '2029-11-23', 'PRESS', 'https://example.org/news/2',"
                + " '가상 기사', '2026-11-25', '가상 비고', ?, '가상 편집자', 'seed', 'seed', '2026-11-25T00:00:00+09:00')",
                BANK, MEMBER);
    }

    private static String follow(String question, String followOf, String instId) {
        return "{\"question\":\"" + question + "\",\"follow_of\":\"" + followOf + "\""
                + (instId == null ? "" : ",\"follow_institution_id\":\"" + instId + "\"") + "}";
    }

    @Test
    public void 기관_없이_금고_약정만_물으면_권한을_통과한_기관을_되묻고_인용도_건수도_내지_않는다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        contractDobong();
        JsonNode a = searchOk(MEMBER2, q("금고 약정 결과"));
        assertEquals("CLARIFY", a.path("answer").path("mode").asText());
        assertEquals(ArchiveSearchService.CLARIFY_MESSAGE, a.path("answer").path("message").asText());
        assertEquals(0, a.path("answer").path("sentences").size());
        assertEquals(0, a.path("citations").size());
        assertEquals(0, a.path("counts").path("matched").asInt());
        assertEquals("INSTITUTION", a.path("clarify").path("need").asText());
        assertTrue(a.path("clarify").path("candidates").size() >= 2);
        String ids = a.path("clarify").path("candidates").toString();
        assertTrue(ids.contains("\"nowon\"") && ids.contains("\"dobong\""));
        String qid = a.path("query_id").asText();
        assertEquals("CLARIFY", jdbc.queryForObject("SELECT ANSWER_MODE FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid));
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE QUERY_ID=? AND ACTION_CD IN ('CITE','LLM_FEED')", qid));

        간격_상태를_비운다();
        JsonNode list = json(read("/archive/queries", MEMBER2, "history_list"));
        assertEquals("되물음 행은 내 질문 기록에 나오지 않는다", 0, list.path("items").size());
        JsonNode reopened = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));
        assertEquals("CLARIFY", reopened.path("answer").path("mode").asText());
        assertEquals(0, reopened.path("clarify").path("candidates").size());
    }

    @Test
    public void 후속_답으로_기관을_고르면_직전_질문에_기관을_붙여_다시_찾고_이어_답한_기록을_남긴다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        contractDobong();
        JsonNode a = searchOk(MEMBER2, q("금고 약정 결과"));
        String qid = a.path("query_id").asText();
        String picked = a.path("clarify").path("candidates").get(0).path("institution_id").asText();
        String pickedName = a.path("clarify").path("candidates").get(0).path("institution_name").asText();

        간격_상태를_비운다();
        JsonNode b = searchOk(MEMBER2, follow(pickedName, qid, picked));
        assertFalse("CLARIFY".equals(b.path("answer").path("mode").asText()));
        assertEquals(picked, b.path("intent").path("institutions").get(0).path("institution_id").asText());
        assertEquals(qid, b.path("follow_of").asText());
        assertTrue(b.path("question").asText().startsWith(pickedName + " "));
        assertTrue(b.path("question").asText().endsWith("금고 약정 결과"));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='FOLLOW' AND KIND_CD='QUERY' AND REF_KEY=? AND QUERY_ID=?",
                qid, b.path("query_id").asText()));
        assertTrue("고른 기관의 금고 약정 줄이 인용된다", b.path("citations").size() >= 1);
        assertEquals(picked, b.path("citations").get(0).path("institution_id").asText());

        간격_상태를_비운다();   // 이름 글만(단추 없이)으로도 같은 기관이 정해진다
        JsonNode c = searchOk(MEMBER2, follow(pickedName, qid, null));
        assertEquals(picked, c.path("intent").path("institutions").get(0).path("institution_id").asText());
    }

    @Test
    public void 후속_조건이_맞지_않으면_조용히_새_질문으로_다루고_형식이_틀리면_400이다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        userPerm(LEAD2, "map", 1);
        contract(1, "SAVE");
        contractDobong();
        String qid = searchOk(MEMBER2, q("금고 약정 결과")).path("query_id").asText();

        간격_상태를_비운다();
        assertFalse("후보 밖 기관 id 는 이어 붙이지 않는다", searchOk(MEMBER2, follow("노원구", qid, "zzz-none")).has("follow_of"));
        간격_상태를_비운다();
        MvcResult others = search(LEAD2, follow("노원구", qid, "nowon"));   // 12-21 — 남의·없는 질의는 같은 404(존재를 알리지 않는다)
        assertEquals("남의 질의는 404", 404, status(others));
        assertEquals("거절 한 줄(REF_KEY 없음)", 1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='FOLLOW' AND KIND_CD='QUERY'"
                + " AND OUTCOME='HIDDEN' AND REF_KEY IS NULL AND ACTOR_EMP_NO=?", LEAD2));
        간격_상태를_비운다();
        assertFalse("종류·내용어가 든 새 질문은 직전 조건을 섞지 않는다", searchOk(MEMBER2, follow("서울특별시 노원구 메모", qid, null)).has("follow_of"));
        간격_상태를_비운다();
        MvcResult bad = search(MEMBER2, follow("노원구", "x", null));
        assertEquals(400, status(bad));
        assertEquals("BAD_FILTER", json(bad).path("detail").path("code").asText());
    }

    @Test
    public void 내_일반_질의를_follow_of로_보내면_이어_붙이지_않고_거절_행위만_남긴다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        contractDobong();
        String own = searchOk(MEMBER2, q("노원구 금고 약정 결과")).path("query_id").asText();
        assertFalse("CLARIFY".equals(jdbc.queryForObject("SELECT ANSWER_MODE FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, own)));

        간격_상태를_비운다();
        JsonNode r = searchOk(MEMBER2, follow("노원구", own, "nowon"));
        assertFalse("거절은 응답에 드러내지 않는다", r.has("follow_of"));
        assertEquals("거절 한 줄(REF_KEY 없음)", 1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='FOLLOW' AND KIND_CD='QUERY'"
                + " AND OUTCOME='HIDDEN' AND REF_KEY IS NULL AND ACTOR_EMP_NO=?", MEMBER2));
    }

    @Test
    public void 삼십분_지난_되물음에는_이어_붙이지_않고_새_질문으로_다룬다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        contractDobong();
        JsonNode a = searchOk(MEMBER2, q("금고 약정 결과"));
        String qid = a.path("query_id").asText();
        String picked = a.path("clarify").path("candidates").get(0).path("institution_id").asText();
        String pickedName = a.path("clarify").path("candidates").get(0).path("institution_name").asText();
        jdbc.update("UPDATE ARCHIVE_QUERY SET CREATED_AT=? WHERE QUERY_ID=?",
                com.kbstar.kgi.ggreport.web.support.Times.iso(java.time.Instant.now().minus(java.time.Duration.ofMinutes(31))), qid);

        간격_상태를_비운다();
        assertFalse("30분 지난 되물음은 이어 붙이지 않는다", searchOk(MEMBER2, follow(pickedName, qid, picked)).has("follow_of"));
    }

    @Test
    public void map_권한이_없으면_되묻지_않고_후보도_내지_않으며_되묻기를_끄면_예전_동작이다() throws Exception {
        userPerm(MEMBER2, "map", 0);
        contract(1, "SAVE");
        contractDobong();
        JsonNode none = searchOk(MEMBER2, q("금고 약정 결과"));
        assertEquals("NOT_FOUND", none.path("answer").path("mode").asText());
        assertFalse(none.has("clarify"));

        userPerm(MEMBER2, "map", 1);
        ReflectionTestUtils.setField(settings, "clarify", false);
        try {
            간격_상태를_비운다();
            JsonNode off = searchOk(MEMBER2, q("금고 약정 결과"));
            assertFalse("CLARIFY".equals(off.path("answer").path("mode").asText()));
            assertFalse(off.has("clarify"));
        } finally {
            ReflectionTestUtils.setField(settings, "clarify", true);
        }
    }

    @Test
    public void 질문에_기간이_있으면_금고_약정_발췌는_약정_시작_연도를_먼저_밝힌다() throws Exception {
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");   // 약정 2026-11-24 ~ 2029-11-23
        JsonNode b = searchOk(MEMBER2, q("2028년 선정 " + BANK));
        assertEquals("EXTRACT", b.path("answer").path("mode").asText());
        String t = b.path("answer").path("sentences").get(0).path("text").asText();
        assertTrue(t, t.startsWith("2026년 시작 약정 · 2028년에도 유효 — "));
        assertEquals("2026-11-24", b.path("citations").get(0).path("term_from").asText());

        JsonNode inside = searchOk(MEMBER2, q("2026년 선정 " + BANK));   // 시작 연도가 질문 기간 안이면 '에도 유효'를 붙이지 않는다
        String t2 = inside.path("answer").path("sentences").get(0).path("text").asText();
        assertTrue(t2, t2.startsWith("2026년 시작 약정 — "));
    }

    // ── 12-21 멀티턴·모호성(clarify-all · follow-context · history-gate) ─────────────────

    private void gateOn() {
        ReflectionTestUtils.setField(settings, "clarifyAll", true);
        ReflectionTestUtils.setField(settings, "historyGate", true);
    }

    private JsonNode ask(String emp, String question) throws Exception {
        간격_상태를_비운다();
        return searchOk(emp, "{\"question\":\"" + question + "\"}");
    }

    /** 개설 뒤 영업팀장이 중단 — 끝난 건(중단)이 된다. */
    private void stopCase(String bid) throws Exception {
        MvcResult r = postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"가상 중단 사유\"}");
        assertEquals(text(r), 200, status(r));
    }

    private String modeOf(String qid) {
        return jdbc.queryForObject("SELECT ANSWER_MODE FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid);
    }

    @Test
    public void T1_기관_없는_질문은_종류와_상관없이_되묻고_후보가_한_곳이어도_낸다() throws Exception {
        gateOn();
        memoFixture();
        JsonNode a = ask(MEMBER2, "금리");
        assertEquals("CLARIFY", a.path("answer").path("mode").asText());
        assertEquals("NO_INSTITUTION", a.path("clarify").path("reason").asText());
        assertTrue(a.path("clarify").path("candidates").toString().contains("\"" + INST + "\""));
        assertEquals(0, a.path("citations").size());
        assertTrue(a.path("answer").path("interpretation").isNull());
    }

    @Test
    public void T2_기관이_둘_이상이면_질문에_적힌_기관만_되묻는다() throws Exception {
        gateOn();
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 서울특별시 도봉구 메모");
        assertEquals("CLARIFY", a.path("answer").path("mode").asText());
        assertEquals("MULTI_INSTITUTION", a.path("clarify").path("reason").asText());
        assertEquals(2, a.path("clarify").path("candidates").size());
    }

    @Test
    public void T3_못_찾은_기관_이름은_다른_기관_기록으로_답하지_않는다() throws Exception {
        gateOn();
        memoFixture();
        JsonNode a = ask(MEMBER2, "가상산업진흥원 메모");
        assertEquals(0, a.path("citations").size());
        assertTrue("CLARIFY".equals(a.path("answer").path("mode").asText()) || "NOT_FOUND".equals(a.path("answer").path("mode").asText()));
        if (a.has("clarify")) {
            assertEquals("UNMATCHED_INSTITUTION", a.path("clarify").path("reason").asText());
            String rt = a.path("clarify").path("reason_text").asText();
            assertTrue(rt, rt.contains("'과 같은 이름의 기관") && !rt.contains("'와 같은"));
        }
    }

    @Test
    public void T4_진행_중_건만_있는_기관은_막지_않고_답과_알림을_낸다() throws Exception {
        gateOn();
        memoFixture();   // 진행 중 목표 건 — MEMBER2 가 볼 수 있다
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 기준금리 확정");
        assertFalse("NO_HISTORY".equals(a.path("answer").path("mode").asText()));
        assertTrue(a.path("answer").path("notice").asText(), a.path("answer").path("notice").asText().contains("진행 중인 제안이 있습니다."));
        assertFalse(a.path("answer").path("interpretation").isNull());
        assertTrue(a.path("citations").size() >= 1);
    }

    @Test
    public void T4b_아무_건도_없는_기관은_이력_없음이고_인용과_AI_호출이_없다() throws Exception {
        gateOn();
        JsonNode a = ask(MEMBER2, "서울특별시 도봉구 메모");
        assertEquals("NO_HISTORY", a.path("answer").path("mode").asText());
        assertTrue(a.path("answer").path("message").asText().endsWith(ArchiveSearchService.NO_HISTORY_TAIL));
        assertEquals("문구 하나: '○○에서 답할 기록을 찾지 못했습니다.'", "도봉구에서 답할 기록을 찾지 못했습니다.", a.path("answer").path("message").asText());
        assertFalse(a.path("answer").path("message").asText().contains("제안 준비 이력"));
        assertEquals(0, a.path("citations").size());
        assertTrue(a.path("answer").path("notice").isNull());
        assertEquals("NO_HISTORY", modeOf(a.path("query_id").asText()));
        assertEquals(0, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE QUERY_ID=? AND ACTION_CD IN ('CITE','LLM_FEED')", a.path("query_id").asText()));
    }

    @Test
    public void T5_끝난_건_이력이_있으면_알림_없이_답한다() throws Exception {
        gateOn();
        String bid = memoFixture();
        stopCase(bid);
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 기준금리 확정");
        assertFalse("NO_HISTORY".equals(a.path("answer").path("mode").asText()));
        assertTrue(a.path("answer").path("notice").isNull());
    }

    @Test
    public void T6_건을_볼_수_없는_사람은_없음과_같은_문장이다() throws Exception {
        gateOn();
        memoFixture();
        JsonNode other = ask(LEAD2, "서울특별시 노원구 메모");
        assertEquals("NO_HISTORY", other.path("answer").path("mode").asText());
        JsonNode none = ask(LEAD2, "서울특별시 도봉구 메모");
        assertEquals(other.path("answer").path("mode"), none.path("answer").path("mode"));
        assertTrue(other.path("answer").path("message").asText().endsWith(ArchiveSearchService.NO_HISTORY_TAIL));
    }

    /** security N-2 — 본문 institution_id(FILTER) 경로도 이력 확인을 받는다: 건을 볼 수 없는 사람은 NO_HISTORY, 볼 수 있는 사람은 답. */
    @Test
    public void T6b_본문_institution_id_로_물어도_이력_확인을_받는다() throws Exception {
        gateOn();
        memoFixture();
        String body = "{\"question\":\"기준금리 확정\",\"institution_id\":\"" + INST + "\",\"kinds\":[\"MEMO\"]}";
        간격_상태를_비운다();
        JsonNode other = searchOk(LEAD2, body);
        assertEquals("NO_HISTORY", other.path("answer").path("mode").asText());
        assertEquals(0, other.path("citations").size());
        간격_상태를_비운다();
        JsonNode mine = searchOk(MEMBER2, body);
        assertFalse("NO_HISTORY".equals(mine.path("answer").path("mode").asText()));
    }

    @Test
    public void T8_금고_협약만_묻는_질문은_이력_확인을_하지_않고_해석_한_줄에_사실_틀을_밝힌다() throws Exception {
        gateOn();
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");
        int y = LocalDate.parse(Times.todayKst()).getYear() - 1;
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 작년 금고 선정 결과");
        assertFalse("NO_HISTORY".equals(a.path("answer").path("mode").asText()));
        String it = a.path("answer").path("interpretation").asText();
        assertTrue(it, it.contains("에 어느 은행과 금고 협약을 맺고 있었는지"));
        assertTrue(it, it.contains(y + "년(작년)"));
    }

    /** 금고 약정 한 줄(노원, 1금고, 담당자 확인 근거 — [AI 추정] 아님). 계약 번호·기간·은행 이름을 고른다. */
    private void contractAt(int contractNo, int rev, String termFrom, String termTo, String bank) {
        jdbc.update("INSERT INTO INST_BANK_CONTRACT (INSTITUTION_ID, CONTRACT_NO, REV_NO, ACTION_CD, ORIGIN_CD, RANK_CD, BANK_CD, BANK_NAME_ETC,"
                + " TERM_FROM, TERM_TO, SRC_KIND, SRC_URL, SRC_NO, CHECKED_DATE, NOTE, EDITOR_EMP_NO, EDITOR_NAME, SCREEN_ID, BUTTON_ID, SAVED_AT)"
                + " VALUES ('nowon', ?, ?, 'SAVE', 'MANUAL', 'FIRST', 'ETC', ?, ?, ?, 'STAFF', NULL, NULL, '2026-11-25', '가상 비고', ?, '가상 편집자',"
                + " 'seed', 'seed', '2026-11-25T00:00:00+09:00')",
                contractNo, rev, bank, termFrom, termTo, MEMBER);
    }

    private static List<String> sentenceTexts(JsonNode a) {
        List<String> out = new ArrayList<String>();
        for (JsonNode s : a.path("answer").path("sentences")) {
            out.add(s.path("text").asText());
        }
        return out;
    }

    @Test
    public void N2_작년_선정_은행을_묻으면_첫_문장을_서버가_약정_기록으로_쓴다_같은_은행_유지() throws Exception {
        gateOn();
        userPerm(MEMBER2, "map", 1);
        int y = LocalDate.parse(Times.todayKst()).getYear();
        contractAt(92, 1, (y - 3) + "-01-01", (y - 1) + "-12-31", "국민은행");   // 작년을 덮는 약정
        contractAt(93, 1, y + "-01-01", (y + 2) + "-12-31", "국민은행");          // 오늘 유효한 약정 — 같은 은행
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 작년 금고 선정 결과");
        assertEquals("작년 선정 결과는 국민은행이며 현재도 국민은행이 운영 중입니다.", sentenceTexts(a).get(0));
        String cites = a.path("citations").toString();
        assertTrue(cites, cites.contains("SELC~nowon~92~1") && cites.contains("SELC~nowon~93~1"));
    }

    @Test
    public void N2_작년_선정_은행을_묻으면_첫_문장을_서버가_약정_기록으로_쓴다_다른_은행으로_바뀜() throws Exception {
        gateOn();
        userPerm(MEMBER2, "map", 1);
        int y = LocalDate.parse(Times.todayKst()).getYear();
        contractAt(92, 1, (y - 3) + "-01-01", (y - 1) + "-12-31", "국민은행");
        contractAt(93, 1, y + "-01-01", (y + 2) + "-12-31", "우리은행");
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 작년 금고 선정 결과");
        assertEquals("작년 선정 결과는 국민은행이며 현재는 우리은행이 운영 중입니다.", sentenceTexts(a).get(0));
    }

    @Test
    public void N2_작년_기록이_없으면_첫_문장을_만들지_않는다() throws Exception {
        gateOn();
        userPerm(MEMBER2, "map", 1);
        contract(1, "SAVE");   // 올해 시작 약정 하나뿐 — 작년을 덮는 기록 없음
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 작년 금고 선정 결과");
        for (String t : sentenceTexts(a)) {
            assertFalse(t, t.contains("작년 선정 결과는"));
        }
    }

    @Test
    public void T9_후속_질문은_앞_질의의_기관과_낱말을_이어받고_기록한다() throws Exception {
        String q1 = ask(MEMBER2, "서울특별시 노원구 금리").path("query_id").asText();
        간격_상태를_비운다();
        JsonNode b = searchOk(MEMBER2, follow("회의록은", q1, null));
        assertEquals("INHERITED", b.path("follow_status").asText());
        String dims = b.path("inherited").path("dims").toString();
        assertTrue(dims, dims.contains("institution") && dims.contains("terms"));
        assertEquals(INST, b.path("intent").path("institutions").get(0).path("institution_id").asText());
        assertEquals(q1, b.path("follow_of").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='FOLLOW' AND OUTCOME='OK' AND REF_KEY=?", q1));
        String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, b.path("query_id").asText());
        assertTrue(stored.contains("\"inherited\""));
    }

    @Test
    public void T10_기간이_새로_있으면_기간은_잇지_않는다() throws Exception {
        String q1 = ask(MEMBER2, "서울특별시 노원구 금리").path("query_id").asText();
        간격_상태를_비운다();
        JsonNode b = searchOk(MEMBER2, follow("그럼 작년은", q1, null));
        int y = LocalDate.parse(Times.todayKst()).getYear() - 1;
        assertEquals(y + "-01-01", b.path("intent").path("date_from").asText());
        String dims = b.path("inherited").path("dims").toString();
        assertTrue(dims, dims.contains("institution") && !dims.contains("period"));
    }

    @Test
    public void T11_새_내용어가_있으면_기관만_잇는다() throws Exception {
        String q1 = ask(MEMBER2, "서울특별시 노원구 금리").path("query_id").asText();
        간격_상태를_비운다();
        JsonNode b = searchOk(MEMBER2, follow("가산금리 왜 바뀌었나", q1, null));
        assertEquals(1, b.path("inherited").path("dims").size());
        assertEquals("institution", b.path("inherited").path("dims").get(0).asText());
    }

    @Test
    public void T11b_내용어_없이_그_전_회차만_물으면_앞_낱말도_잇고_직전_회차로_이해했다고_밝힌다_서술어는_낱말이_아니다() throws Exception {
        String q1 = ask(MEMBER2, "서울특별시 노원구 금리").path("query_id").asText();
        간격_상태를_비운다();
        JsonNode b = searchOk(MEMBER2, follow("그 전 회차는 어땠나 바뀌었나", q1, null));
        String dims = b.path("inherited").path("dims").toString();
        assertTrue(dims, dims.contains("institution") && dims.contains("terms"));
        assertTrue(b.path("intent").path("prev_round").asBoolean());
        assertTrue(b.path("answer").path("interpretation").asText(), b.path("answer").path("interpretation").asText().contains("직전 회차를 따로 가를 수 없어 전체 기록에서 찾았습니다."));
        String terms = b.path("intent").path("terms").toString();
        assertTrue(terms, terms.contains("금리"));
        assertFalse(terms, terms.contains("바뀌었나") || terms.contains("어땠나"));
        assertTrue("기간으로 읽지 않는다", b.path("intent").path("date_from").isNull());
    }

    @Test
    public void T12_없는_질의_번호는_남의_질의와_같은_404이다() throws Exception {
        MvcResult r = search(MEMBER2, follow("회의록은", "aq-0123456789abcdef", null));
        assertEquals(404, status(r));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='FOLLOW' AND OUTCOME='HIDDEN' AND REF_KEY IS NULL AND ACTOR_EMP_NO=?", MEMBER2));
    }

    @Test
    public void T13_삼십분_지난_앞_질의는_새_질문으로_다루고_만료를_알린다() throws Exception {
        String q1 = ask(MEMBER2, "서울특별시 노원구 금리").path("query_id").asText();
        jdbc.update("UPDATE ARCHIVE_QUERY SET CREATED_AT=? WHERE QUERY_ID=?",
                Times.iso(java.time.Instant.now().minus(java.time.Duration.ofMinutes(31))), q1);
        간격_상태를_비운다();
        JsonNode b = searchOk(MEMBER2, follow("회의록은", q1, null));
        assertEquals("EXPIRED", b.path("follow_status").asText());
        assertFalse(b.has("inherited"));
        assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='FOLLOW' AND OUTCOME='STALE' AND REF_KEY=?", q1));
    }

    @Test
    public void T14_다시_연_대화도_삼십분_안이면_이어받는다() throws Exception {
        String q1 = ask(MEMBER2, "서울특별시 노원구 금리").path("query_id").asText();
        간격_상태를_비운다();
        assertEquals(200, status(read("/archive/queries/" + q1, MEMBER2, "history_open")));
        간격_상태를_비운다();
        assertEquals("INHERITED", searchOk(MEMBER2, follow("회의록은", q1, null)).path("follow_status").asText());
    }

    @Test
    public void T15_이력_없음_질의를_다시_열면_같은_판정과_해석_한_줄이_나온다() throws Exception {
        gateOn();
        JsonNode a = ask(MEMBER2, "서울특별시 도봉구 메모");
        간격_상태를_비운다();
        JsonNode again = json(read("/archive/queries/" + a.path("query_id").asText(), MEMBER2, "history_open"));
        assertEquals("NO_HISTORY", again.path("answer").path("mode").asText());
        assertEquals(a.path("answer").path("message").asText(), again.path("answer").path("message").asText());
        assertFalse(again.path("answer").path("interpretation").isNull());
    }

    @Test
    public void T16_설정을_끄면_옛_동작이다() throws Exception {
        ReflectionTestUtils.setField(settings, "followContext", false);
        String q1 = ask(MEMBER2, "서울특별시 노원구 금리").path("query_id").asText();
        간격_상태를_비운다();
        JsonNode b = searchOk(MEMBER2, follow("회의록은", q1, null));
        assertFalse(b.has("inherited"));
        assertFalse(b.has("follow_of"));
    }

    // ── 12-21 변경 이유 답 틀(CHANGE_REASON: 1. 바뀐 이유 / 2. 근거) — NPS형 값 흐름 0.13 → 0.11 → 0.12 ─────────────

    /** 금리 승인안 세트에 값이 바뀌는 메모 4건(범위 메모 포함). withReason 이 거짓이면 이유 낱말(견적·협의·절충 …)이 든 문장이 하나도 없다. */
    private String changeFixture(boolean withReason) throws Exception {
        String bid = opened();
        jdbc.update("INSERT INTO BID_PREP_CMT_SET (BID_CASE_ID, STEP_CD, SET_NO, REV_NO, CHANGE_CD, SET_NAME, DELETED_YN, ROW_CNT, ACTOR_EMP_NO,"
                + " ACTOR_NAME, EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, ?, 1, 1, 'CREATE', '금리 승인안', 0, 0, ?, 'x', 0,"
                + " 'prep_detail', 'x', 0, ?)", bid, FIN, MEMBER2, Times.nowIso());
        // 저장 순서는 일부러 날짜 순서와 다르게 둔다(이야기 날짜로 정렬하는지 본다)
        memo(bid, 1, "(2026-12-11) " + (withReason ? "부장과 협의해 0.12%p 절충안을 본안으로 바꿈." : "본안을 0.12%p로 바꿈."));
        memo(bid, 2, "(2026-12-01) 승인안 초안 가산금리 0.13%p로 작성.");
        memo(bid, 3, "(2026-12-05) " + (withReason ? "팀장 검토 의견: 기관이 다른 은행 견적을 언급함. " : "팀장 검토: ")
                + "0.11%p 대안은 참고안으로만 두고 본안은 0.13%p 유지.");
        memo(bid, 4, "(2026-11-20) 제시 금리 범위 0.10~0.16%p 사전 심의.");
        return bid;
    }

    private static JsonNode section(JsonNode a, String key) {
        for (JsonNode s : a.path("answer").path("sections")) {
            if (key.equals(s.path("key").asText())) {
                return s;
            }
        }
        return null;
    }

    @Test
    public void C1_변경_이유_질문은_두_절로_답하고_값_흐름은_언급된_값_모두_날짜순이다() throws Exception {
        changeFixture(true);
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
        assertEquals("EXTRACT", a.path("answer").path("mode").asText());
        assertEquals("CHANGE_REASON", a.path("answer").path("format").asText());
        assertEquals(2, a.path("answer").path("sections").size());
        JsonNode reason = section(a, "REASON");
        assertEquals("1. 바뀐 이유", reason.path("title").asText());
        JsonNode lines = reason.path("lines");
        assertEquals("SUMMARY", lines.get(0).path("type").asText());
        String sum = lines.get(0).path("text").asText();
        assertTrue(sum, sum.contains("0.13%p → 0.11%p → 0.12%p"));
        assertFalse("범위값은 흐름에 넣지 않는다", sum.contains("0.10") || sum.contains("0.16"));
        assertEquals(3, lines.get(0).path("cite_ids").size());
        assertFalse(lines.get(0).path("ai_generated").asBoolean());
        StringBuilder quotes = new StringBuilder();
        for (JsonNode l : lines) {
            if ("QUOTE".equals(l.path("type").asText())) {
                quotes.append(l.path("text").asText()).append('\n');
                assertEquals(1, l.path("cite_ids").size());
            }
        }
        assertTrue(quotes.toString(), quotes.toString().contains("기관이 다른 은행 견적을 언급함"));    // 원문 그대로 인용
        assertTrue(quotes.toString(), quotes.toString().contains("부장과 협의해 0.12%p 절충안을 본안으로 바꿈"));
        JsonNode ev = section(a, "EVIDENCE");
        assertEquals("2. 근거", ev.path("title").asText());
        assertEquals(4, ev.path("table").path("columns").size());
        assertEquals("date", ev.path("table").path("columns").get(0).path("key").asText());
        JsonNode rows = ev.path("table").path("rows");
        assertEquals(4, rows.size());
        String[] dates = {"2026-11-20", "2026-12-01", "2026-12-05", "2026-12-11"};
        // 12-21 — '바뀐 행'은 변경 표지가 있는 문장에 새 값이 있는 기록뿐: 12-05(본안 유지·0.11 은 참고안)는 아니고 12-11 만 맞다
        boolean[] changed = {false, false, false, true};
        for (int i = 0; i < 4; i++) {
            assertEquals(dates[i], rows.get(i).path("cells").path("date").asText());
            assertEquals(changed[i], rows.get(i).path("changed").asBoolean());
            assertEquals(changed[i] ? "본안 바뀜" : null, changed[i] ? rows.get(i).path("change_label").asText() : null);
            assertEquals(!changed[i], rows.get(i).path("change_label").isNull());
            assertEquals(1, rows.get(i).path("cite_ids").size());
            assertTrue(rows.get(i).path("cells").path("src").asText().startsWith("담당자 메모"));
        }
        assertEquals("범위 0.10~0.16%p", rows.get(0).path("cells").path("value").asText());
        assertEquals("0.13%p", rows.get(1).path("cells").path("value").asText());
        assertEquals("본안 0.13%p, 참고안 0.11%p", rows.get(2).path("cells").path("value").asText());
        assertEquals("0.13 → 0.12%p", rows.get(3).path("cells").path("value").asText());
        assertEquals("근거 기록 4건, 오래된 날짜부터. 굵은 줄이 값이 바뀐 기록입니다.", ev.path("table").path("caption").asText());
        assertFalse(ev.path("table").path("empty_text").asText().isEmpty());
        assertTrue(a.path("answer").path("interpretation").asText().endsWith("가산금리가 바뀐 이유로 이해하고 찾았습니다."));
        assertTrue(quotes.toString(), quotes.toString().contains("(담당자 메모)"));
        assertEquals(4, a.path("citations").size());   // EXTRACT_N(3) 으로 자르지 않는다
        assertTrue("평면 sentences 도 같은 내용을 펼친다", a.path("answer").path("sentences").size() >= 4 + 2);
        String qid = a.path("query_id").asText();
        assertEquals("EXTRACT", modeOf(qid));
        String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid);
        assertTrue(stored.contains("CHANGE_REASON"));
        assertFalse("답 문장은 기록에 남기지 않는다", stored.contains("견적") || stored.contains("0.11%p"));
    }

    @Test
    public void C2_이유_문장이_없으면_어디서_찾았는데_없다고_사실대로_밝히고_값_흐름과_표는_그대로다() throws Exception {
        changeFixture(false);
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
        assertEquals("CHANGE_REASON", a.path("answer").path("format").asText());
        JsonNode lines = section(a, "REASON").path("lines");
        assertEquals(2, lines.size());
        assertEquals("SUMMARY", lines.get(0).path("type").asText());
        assertTrue(lines.get(0).path("text").asText().contains("0.13%p → 0.11%p → 0.12%p"));
        assertEquals("NOTE", lines.get(1).path("type").asText());
        assertEquals("담당자 메모 4건에서 찾았으나 바뀐 이유를 적은 기록이 없습니다.", lines.get(1).path("text").asText());
        assertEquals(0, lines.get(1).path("cite_ids").size());
        assertEquals(4, section(a, "EVIDENCE").path("table").path("rows").size());
    }

    @Test
    public void C3_값이_하나뿐이면_바뀐_기록을_찾지_못했다고_하고_표는_낸다() throws Exception {
        String bid = changeFixture(false);
        jdbc.update("DELETE FROM BID_PREP_CMT_MEMO WHERE BID_CASE_ID=? AND MEMO_NO IN (1,3)", bid);   // 0.13%p 하나만 남긴다(범위 메모 포함)
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
        assertEquals("CHANGE_REASON", a.path("answer").path("format").asText());
        JsonNode lines = section(a, "REASON").path("lines");
        assertEquals(1, lines.size());
        assertEquals("NOTE", lines.get(0).path("type").asText());
        assertTrue(lines.get(0).path("text").asText().contains("바뀐 기록은 찾지 못했습니다"));
        assertEquals(2, section(a, "EVIDENCE").path("table").path("rows").size());
    }

    @Test
    public void C4_대상_낱말이_없거나_변경_낱말이_없으면_기존_동작이다_설정을_끄면_예전_발췌_답이다() throws Exception {
        changeFixture(true);
        JsonNode noTarget = ask(MEMBER2, "서울특별시 노원구 왜 바뀌었어");
        assertTrue(noTarget.path("answer").path("format").isNull());
        assertTrue(noTarget.path("answer").path("sections").isNull());
        JsonNode noChange = ask(MEMBER2, "서울특별시 노원구 가산금리");
        assertTrue(noChange.path("answer").path("format").isNull());
        assertTrue(noChange.path("answer").path("sentences").size() <= 3);   // 서버 EXTRACT_N(3, package-private)은 시험에서 참조하지 않고 값만 쓴다
        ReflectionTestUtils.setField(settings, "changeFormat", false);
        try {
            JsonNode off = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
            assertTrue(off.path("answer").path("format").isNull());
            assertTrue(off.path("answer").path("sections").isNull());
        } finally {
            ReflectionTestUtils.setField(settings, "changeFormat", true);
        }
    }

    @Test
    public void C5_다시_열면_지금_권한으로_절과_표를_다시_만든다_못_보는_사람은_열_수_없다() throws Exception {
        changeFixture(true);
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
        String qid = a.path("query_id").asText();
        간격_상태를_비운다();
        JsonNode again = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));
        assertEquals("CHANGE_REASON", again.path("answer").path("format").asText());
        assertEquals(4, section(again, "EVIDENCE").path("table").path("rows").size());
        assertTrue(section(again, "REASON").path("lines").get(0).path("text").asText().contains("0.13%p → 0.11%p → 0.12%p"));
        assertEquals("남의 질문은 404", 404, status(read("/archive/queries/" + qid, LEAD2, "history_open")));
        ReflectionTestUtils.setField(settings, "changeFormat", false);   // 끄고 다시 열면 일반 발췌로(문장은 지금 권한으로 새로 만든다)
        try {
            간격_상태를_비운다();
            JsonNode off = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));
            assertTrue(off.path("answer").path("format").isNull());
            assertTrue(off.path("answer").path("sentences").size() >= 1);
        } finally {
            ReflectionTestUtils.setField(settings, "changeFormat", true);
        }
    }

    @Test
    public void C6_권한_밖_사람에게는_표도_요약도_없다() throws Exception {
        changeFixture(true);
        JsonNode other = ask(LEAD2, "서울특별시 노원구 가산금리 왜 바뀌었어");
        assertTrue(other.path("answer").path("format").isNull());
        assertEquals(0, other.path("citations").size());
        assertFalse(other.toString().contains("0.12%p"));
        assertTrue("기록 없음(NOT_FOUND)에는 LLM_OFF 도 붙이지 않는다", other.path("answer").path("fallback_cd").isNull());
    }

    // ── 12-21 최종 — 변경 이유 틀의 '1. 바뀐 이유' 요약 한 줄은 AI 가 켜져 있으면 모델이 쓴다(검증 통과분만) ─────────────

    /** 변경 이유 틀 시험은 입력 기록 4건이 모두 모델 입력에 들어가야 하므로 llm-top 을 잠시 6 으로 둔다. */
    private int topOn() {
        int old = ((Integer) ReflectionTestUtils.getField(settings, "llmTop")).intValue();
        ReflectionTestUtils.setField(settings, "llmTop", 6);
        return old;
    }

    /** 입력 순서(날짜 오름차순): S1 11-20 범위 메모, S2 12-01(0.13%p), S3 12-05(0.11%p·0.13%p), S4 12-11(0.12%p 절충). */
    private static final String AI_SUM = "가산금리는 0.13%p에서 부장과 협의해 0.12%p 절충안으로 바뀌었습니다";

    @Test
    public void C8_AI가_켜져_있고_검증을_통과하면_요약_줄만_모델_문장이고_틀_인용_표는_서버_것이다_다시_열면_서버_요약이다() throws Exception {
        String bid = changeFixture(true);
        int oldTop = topOn();
        try {
            aiOn();
            aiSays(AI_SUM, "S2", "S4");
            JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
            assertEquals("EXTRACT", a.path("answer").path("mode").asText());
            assertEquals("CHANGE_REASON", a.path("answer").path("format").asText());
            assertTrue(a.path("answer").path("ai_generated").asBoolean());
            assertEquals("test-model", a.path("answer").path("model").asText());
            assertTrue(a.path("answer").path("fallback_cd").isNull());
            JsonNode lines = section(a, "REASON").path("lines");
            assertEquals("SUMMARY", lines.get(0).path("type").asText());
            assertEquals(AI_SUM, lines.get(0).path("text").asText());
            assertTrue(lines.get(0).path("ai_generated").asBoolean());
            assertEquals(2, lines.get(0).path("cite_ids").size());
            boolean quote = false;
            for (JsonNode l : lines) {
                if ("QUOTE".equals(l.path("type").asText())) {
                    quote = true;
                    assertFalse("서버가 만든 인용은 AI 표시가 없다", l.path("ai_generated").asBoolean());
                }
            }
            assertTrue(quote);
            assertEquals(4, section(a, "EVIDENCE").path("table").path("rows").size());
            assertEquals("평면 sentences 의 첫 문장도 같은 요약", AI_SUM, a.path("answer").path("sentences").get(0).path("text").asText());
            String qid = a.path("query_id").asText();
            assertEquals("EXTRACT", modeOf(qid));
            assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY WHERE QUERY_ID=? AND MODEL_NAME='test-model' AND FALLBACK_CD IS NULL", qid));
            assertEquals("모델에 보낸 기록 4줄이 감사에 남는다", 4, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND OUTCOME='OK' AND QUERY_ID=?", qid));
            String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid);
            assertFalse("AI 문장은 저장하지 않는다", stored.contains("절충안으로 바뀌었습니다"));
            @SuppressWarnings({"unchecked", "rawtypes"})
            ArgumentCaptor<LlmRequest> cap = ArgumentCaptor.forClass(LlmRequest.class);
            verify(aiClient).draft(cap.capture());
            assertTrue(cap.getValue().getSystem().contains("선정·탈락·확정을 가정하지 않는다"));
            assertFalse(cap.getValue().getPrompt().contains("가상 작성자"));

            간격_상태를_비운다();
            JsonNode again = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));   // 다시 열기 — 저장 문장 없음, 모델도 다시 부르지 않는다
            assertEquals("CHANGE_REASON", again.path("answer").path("format").asText());
            JsonNode s2 = section(again, "REASON").path("lines").get(0);
            assertTrue(s2.path("text").asText().contains("0.13%p → 0.11%p → 0.12%p"));
            assertFalse(s2.path("ai_generated").asBoolean());
            assertFalse(again.path("answer").path("ai_generated").asBoolean());
            assertFalse(again.toString().contains("절충안으로 바뀌었습니다"));
            verify(aiClient, times(1)).draft(any());
        } finally {
            ReflectionTestUtils.setField(settings, "llmTop", oldTop);
        }
    }

    @Test
    public void C9_AI_요약이_검증에_걸리면_요약만_서버_문장으로_되돌리고_UNGROUNDED를_싣고_표는_그대로이며_보낸_기록은_남는다() throws Exception {
        changeFixture(true);
        int oldTop = topOn();
        try {
            aiOn();
            aiSays("가산금리는 0.13%p에서 협의해 0.99%p 절충안으로 바뀌었습니다", "S2", "S4");   // 0.99 는 기록에 없다
            MvcResult r = search(MEMBER2, "{\"question\":\"서울특별시 노원구 가산금리 왜 바뀌었어\"}");
            JsonNode a = json(r);
            assertEquals("CHANGE_REASON", a.path("answer").path("format").asText());
            assertEquals("UNGROUNDED", a.path("answer").path("fallback_cd").asText());
            assertFalse(a.path("answer").path("ai_generated").asBoolean());
            assertTrue(a.path("answer").path("model").isNull());
            JsonNode first = section(a, "REASON").path("lines").get(0);
            assertEquals("SUMMARY", first.path("type").asText());
            assertTrue(first.path("text").asText().contains("0.13%p → 0.11%p → 0.12%p"));
            assertFalse(first.path("ai_generated").asBoolean());
            assertFalse(text(r).contains("0.99"));
            assertEquals(4, section(a, "EVIDENCE").path("table").path("rows").size());
            assertEquals(4, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND QUERY_ID=?", a.path("query_id").asText()));
        } finally {
            ReflectionTestUtils.setField(settings, "llmTop", oldTop);
        }
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void C10_AI가_시간_초과이면_틀_전체가_아니라_요약만_서버_문장이고_사유가_실린다() throws Exception {
        changeFixture(true);
        aiOn();
        doThrow(new LlmCallException(LlmCallException.TIMEOUT, 0)).when(aiClient).draft(any());
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
        assertEquals("CHANGE_REASON", a.path("answer").path("format").asText());
        assertEquals("LLM_TIMEOUT", a.path("answer").path("fallback_cd").asText());
        assertFalse(a.path("answer").path("ai_generated").asBoolean());
        assertTrue(section(a, "REASON").path("lines").get(0).path("text").asText().contains("0.13%p → 0.11%p → 0.12%p"));
        assertEquals(4, section(a, "EVIDENCE").path("table").path("rows").size());
        verify(aiDrafts, times(1)).release();
    }

    @Test
    public void C11_AI가_꺼져_있으면_변경_이유_답에도_LLM_OFF이고_모델을_부르지_않는다() throws Exception {
        changeFixture(true);
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
        assertEquals("CHANGE_REASON", a.path("answer").path("format").asText());
        assertEquals("LLM_OFF", a.path("answer").path("fallback_cd").asText());
        assertFalse(a.path("answer").path("ai_generated").asBoolean());
        assertEquals("LLM_OFF", jdbc.queryForObject("SELECT FALLBACK_CD FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, a.path("query_id").asText()));
    }

    @Test
    public void C12_이력_없음과_기록_없음_답에는_AI를_부르지_않고_LLM_OFF도_붙이지_않는다() throws Exception {
        aiOn();
        JsonNode none = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");   // 기록이 하나도 없다
        assertEquals("NOT_FOUND", none.path("answer").path("mode").asText());
        assertTrue(none.path("answer").path("fallback_cd").isNull());
        verify(aiClient, never()).draft(any());
        ReflectionTestUtils.setField(settings, "llm", false);
        JsonNode off = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
        assertEquals("NOT_FOUND", off.path("answer").path("mode").asText());
        assertTrue("기록 없음에는 LLM_OFF 를 붙이지 않는다", off.path("answer").path("fallback_cd").isNull());
    }

    @Test
    public void C16_비동기_변경_이유는_첫_응답이_서버_요약이고_폴링이_AI_요약_한_줄을_주며_감사가_남는다() throws Exception {
        changeFixture(true);
        int oldTop = topOn();
        try {
            aiOn();
            asyncOn();
            aiSays(AI_SUM, "S2", "S4");
            JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
            String qid = a.path("query_id").asText();
            assertEquals("EXTRACT", a.path("answer").path("mode").asText());
            assertEquals("CHANGE_REASON", a.path("answer").path("format").asText());
            assertTrue(a.path("answer").path("ai_pending").asBoolean());
            assertEquals("/archive/answers/" + qid + "/ai", a.path("answer").path("ai_poll").asText());
            assertFalse(a.path("answer").path("ai_generated").asBoolean());
            assertTrue(a.path("answer").path("model").isNull());
            assertTrue(a.path("answer").path("fallback_cd").isNull());
            JsonNode first = section(a, "REASON").path("lines").get(0);
            assertEquals("SUMMARY", first.path("type").asText());
            assertTrue(first.path("text").asText().contains("0.13%p → 0.11%p → 0.12%p"));
            assertFalse(first.path("ai_generated").asBoolean());
            assertEquals(4, section(a, "EVIDENCE").path("table").path("rows").size());

            JsonNode p = json(read("/archive/answers/" + qid + "/ai", MEMBER2, "ask"));
            assertEquals("DONE", p.path("status").asText());
            assertEquals("SUMMARY", p.path("ai").path("kind").asText());
            assertEquals(AI_SUM, p.path("ai").path("summary").path("text").asText());
            assertEquals(2, p.path("ai").path("summary").path("cite_ids").size());
            assertEquals("test-model", p.path("ai").path("model").asText());
            assertEquals(AI_SUM, p.path("ai").path("sentences").get(0).path("text").asText());
            assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY WHERE QUERY_ID=? AND ANSWER_MODE='EXTRACT' AND MODEL_NAME='test-model' AND FALLBACK_CD IS NULL", qid));
            assertEquals(4, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND OUTCOME='OK' AND QUERY_ID=?", qid));
            assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_ANSWER' AND OUTCOME='OK' AND QUERY_ID=?", qid));
            String stored = jdbc.queryForObject("SELECT ANSWER_JSON FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid);
            assertFalse("AI 문장은 저장하지 않는다", stored.contains("절충안으로 바뀌었습니다"));
            assertEquals(404, status(read("/archive/answers/" + qid + "/ai", LEAD2, "ask")));   // 남의 것은 404

            간격_상태를_비운다();
            JsonNode again = json(read("/archive/queries/" + qid, MEMBER2, "history_open"));   // 다시 열기는 서버 요약, 모델 재호출 없음
            assertFalse(again.toString().contains("절충안으로 바뀌었습니다"));
            verify(aiClient, times(1)).draft(any());
        } finally {
            ReflectionTestUtils.setField(settings, "llmTop", oldTop);
        }
    }

    @Test
    public void C17_비동기_변경_이유에서_AI_요약이_검증에_걸리면_폴링은_UNGROUNDED이고_틀은_그대로이며_보낸_기록과_FAIL이_남는다() throws Exception {
        changeFixture(true);
        int oldTop = topOn();
        try {
            aiOn();
            asyncOn();
            aiSays("가산금리는 0.13%p에서 협의해 0.99%p 절충안으로 바뀌었습니다", "S2", "S4");
            JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
            String qid = a.path("query_id").asText();
            JsonNode p = json(read("/archive/answers/" + qid + "/ai", MEMBER2, "ask"));
            assertEquals("FAILED", p.path("status").asText());
            assertEquals("UNGROUNDED", p.path("fallback_cd").asText());
            assertTrue(p.path("ai").isNull());
            assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY WHERE QUERY_ID=? AND ANSWER_MODE='EXTRACT' AND FALLBACK_CD='UNGROUNDED'", qid));
            assertEquals(4, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='LLM_FEED' AND QUERY_ID=?", qid));
            assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='AI_ANSWER' AND OUTCOME='FAIL' AND QUERY_ID=?", qid));
        } finally {
            ReflectionTestUtils.setField(settings, "llmTop", oldTop);
        }
    }

    @Test
    public void C15_비동기에서_모델을_부를_수_없으면_변경_이유_첫_응답이_LLM_OFF를_알리고_폴링은_404이며_모델을_부르지_않는다() throws Exception {
        changeFixture(true);
        aiOn();
        asyncOn();
        when(aiClient.state()).thenReturn(OllamaGuard.State.OFF);
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");
        assertEquals("CHANGE_REASON", a.path("answer").path("format").asText());
        assertFalse(a.path("answer").path("ai_pending").asBoolean());
        assertTrue(a.path("answer").path("ai_poll").isNull());
        assertEquals("LLM_OFF", a.path("answer").path("fallback_cd").asText());
        assertEquals(404, status(read("/archive/answers/" + a.path("query_id").asText() + "/ai", MEMBER2, "ask")));
        verify(aiClient, never()).draft(any());
    }

    @Test
    public void C7_후속_질문_왜_바뀌었어는_앞_질문의_대상_낱말을_이어받아_같은_틀로_답한다() throws Exception {
        changeFixture(true);
        String q1 = ask(MEMBER2, "서울특별시 노원구 가산금리 바뀐거지").path("query_id").asText();
        간격_상태를_비운다();
        JsonNode b = searchOk(MEMBER2, follow("왜 바뀌었어", q1, null));
        assertEquals("INHERITED", b.path("follow_status").asText());
        assertEquals("CHANGE_REASON", b.path("answer").path("format").asText());
        assertTrue(section(b, "REASON").path("lines").get(0).path("text").asText().contains("0.13%p → 0.11%p → 0.12%p"));
    }

    // ── 12-21 실화면 점검 — NPS형: 12-05 참고안·12-09 할 일(검토)은 바뀐 행이 아니고 12-11 만 바뀐 행, 값 없는 기록은 표에서 뺀다 ─────────────

    @Test
    public void C13_NPS형_예아니오_질문은_네로_시작하고_바뀐_행은_12_11_하나이며_값_없는_기록은_뺀다() throws Exception {
        String bid = changeFixture(true);
        memo(bid, 5, "(2026-12-09) 할 일: 가산금리 0.12%p 반영 검토 예정.");
        memo(bid, 6, "(2026-12-03) 팀장 메모: 가산금리 관련 논의는 다음 주에 이어서 진행.");   // 값이 없다 — 표·흐름에서 빠진다
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 바뀐거지");
        assertEquals("CHANGE_REASON", a.path("answer").path("format").asText());
        JsonNode lines = section(a, "REASON").path("lines");
        String sum = lines.get(0).path("text").asText();
        assertEquals("SUMMARY", lines.get(0).path("type").asText());
        assertTrue(sum, sum.startsWith("네. "));
        assertTrue(sum, sum.contains("0.13%p → 0.11%p → 0.12%p"));
        JsonNode ev = section(a, "EVIDENCE").path("table");
        JsonNode rows = ev.path("rows");
        assertEquals(5, rows.size());
        String[] dates = {"2026-11-20", "2026-12-01", "2026-12-05", "2026-12-09", "2026-12-11"};
        for (int i = 0; i < 5; i++) {
            assertEquals(dates[i], rows.get(i).path("cells").path("date").asText());
            assertEquals(i == 4, rows.get(i).path("changed").asBoolean());
            assertEquals(i != 4, rows.get(i).path("change_label").isNull());
        }
        assertEquals("본안 바뀜", rows.get(4).path("change_label").asText());
        assertEquals("본안 0.13%p, 참고안 0.11%p", rows.get(2).path("cells").path("value").asText());
        assertEquals("0.12%p", rows.get(3).path("cells").path("value").asText());
        assertEquals("0.13 → 0.12%p", rows.get(4).path("cells").path("value").asText());
        assertEquals("근거 기록 5건, 오래된 날짜부터. 굵은 줄이 값이 바뀐 기록입니다.", ev.path("caption").asText());
        // 사유 인용 — 바뀐 행(12-11)과 바로 앞 기록(12-09), 날짜 오름차순, 출처 종류가 끝에 붙는다
        java.util.List<String> q = new java.util.ArrayList<String>();
        for (JsonNode l : lines) {
            if ("QUOTE".equals(l.path("type").asText())) {
                q.add(l.path("text").asText());
            }
        }
        assertEquals(q.toString(), 2, q.size());
        assertTrue(q.get(0), q.get(0).startsWith("(2026-12-09)") && q.get(0).endsWith("(담당자 메모)"));
        assertTrue(q.get(1), q.get(1).contains("부장과 협의해 0.12%p 절충안을 본안으로 바꿈") && q.get(1).endsWith("(담당자 메모)"));
        assertTrue(a.path("answer").path("interpretation").asText().endsWith("가산금리가 바뀐 이유로 이해하고 찾았습니다."));
        assertFalse(a.toString().contains("다음 주에 이어서"));   // 값 없는 기록은 표에도 평면 sentences 에도 없다
    }

    @Test
    public void C14_바뀐_행이_없으면_표식도_뒤_문장도_없고_예아니오_질문은_찾지_못했다로_시작한다() throws Exception {
        String bid = changeFixture(true);
        jdbc.update("DELETE FROM BID_PREP_CMT_MEMO WHERE BID_CASE_ID=? AND MEMO_NO=1", bid);   // 12-11 변경 기록을 뺀다 — 값은 0.13 → 0.11(참고안)뿐
        JsonNode a = ask(MEMBER2, "서울특별시 노원구 가산금리 바뀐거지");
        JsonNode lines = section(a, "REASON").path("lines");
        String sum = lines.get(0).path("text").asText();
        assertTrue(sum, sum.startsWith("바뀐 기록은 찾지 못했습니다. "));
        assertTrue(sum, sum.contains("0.13%p → 0.11%p"));
        JsonNode ev = section(a, "EVIDENCE").path("table");
        assertEquals(3, ev.path("rows").size());
        for (JsonNode r : ev.path("rows")) {
            assertFalse(r.path("changed").asBoolean());
            assertTrue(r.path("change_label").isNull());
        }
        assertEquals("근거 기록 3건, 오래된 날짜부터.", ev.path("caption").asText());
        간격_상태를_비운다();
        JsonNode why = ask(MEMBER2, "서울특별시 노원구 가산금리 왜 바뀌었어");   // '왜' 질문은 예/아니오형이 아니다
        assertFalse(section(why, "REASON").path("lines").get(0).path("text").asText().startsWith("바뀐 기록은"));
    }

    // ── NEXT 233 1b·226 — 일정(ATTEND) API 시험 A·C·D·G·H (시드는 EventSchedSeed = EventScheduleApiTest 의 준비·planPt·saveOk) ──

    private static final String FINANCE = "1857403";     // 예산팀(재무) 가상 사번(009 시드) — 메모·회의록을 읽지 않는 역할(NEXT 226)
    private static final String IT_MEMBER = "4482971";   // 전산팀 대리(L01 T_IT_LOCAL)
    private static final String DESIGNER = "7130526";    // 디자이너(L01 D_INST_SALES)
    private static final String PLACE = "[시연 가상] 시험 대회의실";
    private static final String EVENT_MEMO = "가상 일정 메모 비공개";
    private static final String ATTEND_BODY = "{\"question\":\"일정 장소 알려줘\"}";

    private static String attendDay() {
        return LocalDate.parse(Times.todayKst()).plusDays(10).toString();
    }

    private static String attnKey(String bid) {
        return "ATTN~" + bid + "~PT~" + attendDay().replace("-", "") + "~1";
    }

    /** 영업팀 MEMBER 가 담당인 건 + PT 일정(예정일 오늘+10, 개정 1). 조직 표를 켜므로 시험은 끝에 flushCache 를 부른다(finally). */
    private String attendFixture() throws Exception {
        EventSchedSeed.orgOn(jdbc, dataSource, mockMvc);
        String bid = EventSchedSeed.openCase(mockMvc, jdbc, INST, MEMBER);
        EventSchedSeed.planDate(mockMvc, bid, MEMBER, "PT", attendDay());
        EventSchedSeed.saveEvent(mockMvc, bid, MEMBER, "PT", "14:00", PLACE, "ATTEND", "UNSET", "ATTEND",
                new String[]{"D_INST_SALES", "D_INST_IT"}, EVENT_MEMO, 0);
        return bid;
    }

    private static boolean cited(JsonNode body, String id) {
        for (JsonNode c : body.path("citations")) {
            if (id.equals(c.path("id").asText())) {
                return true;
            }
        }
        return false;
    }

    // A — 일정 질문은 ATTN 조각을 인용하고 감사에 ATTEND 로 남는다
    @Test
    public void 일정_장소_질문은_일정_조각을_인용하고_감사에_ATTEND로_남는다_233_1b_A() throws Exception {
        String bid = attendFixture();
        try {
            MvcResult res = search(MEMBER, ATTEND_BODY);
            assertEquals(text(res), 200, status(res));
            JsonNode b = json(res);
            String key = attnKey(bid);
            assertTrue(text(res), cited(b, key));
            for (JsonNode c : b.path("citations")) {
                if (key.equals(c.path("id").asText())) {
                    assertEquals("ATTEND", c.path("kind").asText());
                }
            }
            assertFalse("일정 메모는 응답에 없다", text(res).contains(EVENT_MEMO));
            String qid = b.path("query_id").asText();
            assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_QUERY_CITE WHERE QUERY_ID=? AND KIND_CD='ATTEND' AND REF_KEY=?", qid, key));
            assertEquals(1, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='CITE' AND REF_KEY=? AND QUERY_ID=?", key, qid));
            assertTrue(jdbc.queryForObject("SELECT F_KINDS FROM ARCHIVE_QUERY WHERE QUERY_ID=?", String.class, qid).contains("ATTEND"));
        } finally {
            EventSchedSeed.flushCache(mockMvc);
        }
    }

    // C — 재무·관리자·전산·디자이너는 일정도 0건(존재를 숨김)
    @Test
    public void 재무_관리자_전산_디자이너는_일정_질문에도_0건이다_233_1b_C() throws Exception {
        String bid = attendFixture();
        try {
            String key = attnKey(bid);
            for (String emp : new String[]{FINANCE, ADMIN, IT_MEMBER, DESIGNER}) {
                간격_상태를_비운다();
                MvcResult r = search(emp, ATTEND_BODY);
                if (status(r) == 200) {
                    JsonNode b = json(r);
                    String mode = b.path("answer").path("mode").asText();
                    assertTrue(emp + " " + mode, "NOT_FOUND".equals(mode) || "NO_HISTORY".equals(mode));
                    assertEquals(emp, 0, b.path("counts").path("records").asInt());
                    assertEquals(emp, 0, b.path("citations").size());
                    assertFalse(emp, text(r).contains("ATTN~"));
                    assertFalse(emp, text(r).contains(PLACE));
                } else {
                    assertTrue(emp + " " + status(r), status(r) == 403 || status(r) == 401);   // 메뉴 권한이 없으면 관문에서 막힌다
                }
                int p = status(read("/archive/records/" + key, emp, "cite_open"));
                assertTrue(emp + " " + p, p == 404 || p == 403);
            }
        } finally {
            EventSchedSeed.flushCache(mockMvc);
        }
    }

    // D — 패널: 볼 수 있는 사람 200 + 화면 링크, 못 보는 사람 404, 형식 오류 404 + REF_KEY 없음
    @Test
    public void 일정_인용_패널은_보는_사람만_열리고_형식이_틀린_키는_번호를_감사에_남기지_않는다_233_1b_D() throws Exception {
        String bid = attendFixture();
        try {
            String key = attnKey(bid);
            MvcResult ok = read("/archive/records/" + key, MEMBER, "cite_open");
            assertEquals(text(ok), 200, status(ok));
            JsonNode b = json(ok);
            assertEquals("ATTEND", b.path("kind").asText());
            assertFalse(b.path("confidential").asBoolean());
            assertEquals("event_schedule", b.path("detail_link").path("screen").asText());
            assertEquals(bid, b.path("detail_link").path("bid_case_id").asText());
            assertFalse(text(ok).contains(EVENT_MEMO));

            MvcResult hidden = read("/archive/records/" + key, FINANCE, "cite_open");
            assertEquals(404, status(hidden));
            assertTrue(count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='RECORD_OPEN' AND OUTCOME='HIDDEN' AND REF_KEY=?", key) >= 1);

            int hiddenBefore = count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='RECORD_OPEN' AND OUTCOME='HIDDEN' AND REF_KEY IS NULL");
            String[] bad = {"ATTN~" + bid + "~PT~20251301~1", "ATTN~" + bid + "~XX~0~1", "ATTN~x~PT~2026~1"};
            for (String id : bad) {
                assertEquals(id, 404, status(read("/archive/records/" + id, MEMBER, "cite_open")));
            }
            assertEquals(hiddenBefore + bad.length, count("SELECT COUNT(*) FROM ARCHIVE_ACT WHERE ACTION_CD='RECORD_OPEN' AND OUTCOME='HIDDEN' AND REF_KEY IS NULL"));
        } finally {
            EventSchedSeed.flushCache(mockMvc);
        }
    }

    // G — 회귀: 종류 없는 기존 질문에는 일정이 섞이지 않고 건수도 같다
    @Test
    public void 종류_낱말이_없는_기존_질문에는_일정_조각이_들지_않는다_233_1b_G() throws Exception {
        String bid = attendFixture();
        try {
            seedMemos(bid);
            JsonNode b = searchOk(MEMBER, "{\"question\":\"기준금리 확정\"}");
            assertFalse(cited(b, attnKey(bid)));
            for (JsonNode c : b.path("citations")) {
                assertNotEquals("ATTEND", c.path("kind").asText());
            }
            assertEquals("메모 두 건만 센다 — 일정 조각은 풀에 들지 않았다", 2, b.path("counts").path("records").asInt());
        } finally {
            EventSchedSeed.flushCache(mockMvc);
        }
    }

    // H — 226: 재무가 그 건의 활성 담당이어도(이력 확인 스위치 꺼짐) 메모·회의록은 0건
    @Test
    public void 재무가_활성_담당이어도_이력_확인이_꺼져_있어도_메모와_회의록은_0건이다_226_H() throws Exception {
        String bid = attendFixture();
        try {
            seedMemos(bid);
            EventSchedSeed.assign(jdbc, bid, FINANCE, MEMBER);
            long minutes = minutesFixture(bid, FINANCE);   // 자기 등록(UPLOADER 경로)도 막혀야 한다
            EventSchedSeed.flushCache(mockMvc);
            ReflectionTestUtils.setField(settings, "historyGate", false);
            JsonNode control = searchOk(MEMBER, "{\"question\":\"기준금리 확정 메모\"}");
            assertTrue("대조: 같은 건을 영업 담당은 메모를 본다(시드가 살아 있다는 증거)", control.path("counts").path("records").asInt() >= 1);
            for (String body : new String[]{"{\"question\":\"기준금리 확정 메모\"}", "{\"question\":\"출연금 한도 회의록\"}"}) {
                간격_상태를_비운다();
                MvcResult r = search(FINANCE, body);
                if (status(r) == 200) {
                    assertEquals(body, "NOT_FOUND", json(r).path("answer").path("mode").asText());
                    assertEquals(body, 0, json(r).path("counts").path("records").asInt());
                    assertEquals(body, 0, json(r).path("citations").size());
                } else {
                    assertEquals(body, 403, status(r));
                }
            }
            int p = status(read("/archive/records/" + ref(bid, 1), FINANCE, "cite_open"));
            assertTrue("" + p, p == 404 || p == 403);
            int q = status(read("/archive/records/MINU~" + minutes + "~1", FINANCE, "cite_open"));
            assertTrue("" + q, q == 404 || q == 403);
        } finally {
            EventSchedSeed.flushCache(mockMvc);
        }
    }
}
