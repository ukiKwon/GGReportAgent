package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.PrepOpenApprovalSwitch;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Plugin;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * NEXT 184 ① — 끝난 건 이력 열람 판정(historyReadable)이 건마다 질의를 하지 않는지 '질의 수'로 잰다(시간이 아니라 결정적인 수).
 * MyBatis 인터셉터가 켜져 있는 동안(ThreadLocal) 매퍼 문장 id 별 호출 수를 센다. 꺼져 있으면 아무 일도 하지 않는다.
 * M0 = 측정 출력만(항상 통과, 패치 전 기준값 기록용). M1 = 패치 뒤 회귀 고정(패치 전에는 실패하는 것이 정상).
 * 시험 사번: 영업팀 1대리 3918264(같은 팀 윤서준 3361829 담당 건은 비담당), 영업팀장 5047192.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class HistoryQueryCountTest {

    private static final String LEAD = "5047192";
    private static final String MEMBER = "3918264";
    private static final String MEMBER2 = "3361829";
    private static final String[] FIRST = {"nowon", "dobong", "gwangjin"};
    private static final String[] MORE = {"mapo", "guro", "jongno", "seocho"};

    /** 켜져 있을 때만 센다(시험 스레드 한정). */
    static final ThreadLocal<Map<String, Integer>> COUNTS = new ThreadLocal<Map<String, Integer>>();

    @Intercepts({
            @Signature(type = Executor.class, method = "query", args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}),
            @Signature(type = Executor.class, method = "query", args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class, CacheKey.class, BoundSql.class})
    })
    public static class CountingInterceptor implements Interceptor {
        @Override
        public Object intercept(Invocation inv) throws Throwable {
            Map<String, Integer> m = COUNTS.get();
            if (m != null) {
                String id = ((MappedStatement) inv.getArgs()[0]).getId();
                Integer n = m.get(id);
                m.put(id, n == null ? 1 : n + 1);
            }
            return inv.proceed();
        }

        @Override
        public Object plugin(Object target) { return Plugin.wrap(target, this); }

        @Override
        public void setProperties(Properties properties) { }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PrepOpenApprovalSwitch openApproval;
    @Autowired private SqlSessionFactory sqlSessionFactory;
    private final ObjectMapper om = new ObjectMapper();

    @Before
    public void 준비() {
        org.apache.ibatis.session.Configuration c = sqlSessionFactory.getConfiguration();
        boolean has = false;
        for (Interceptor i : c.getInterceptors()) {
            if (i instanceof CountingInterceptor) { has = true; }
        }
        if (!has) { c.addInterceptor(new CountingInterceptor()); }
        openApproval.setForTest(true);
        for (String s : FIRST) { TestGoals.seedThisYear(jdbc, s); }
        for (String s : MORE) { TestGoals.seedThisYear(jdbc, s); }
    }

    @After
    public void 정리() {
        COUNTS.remove();
        openApproval.setForTest(false);
    }

    // ── 도우미(CaseHistoryApiTest 와 같은 방식) ──

    private static String text(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult postJson(String path, String emp, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body).header("X-Emp-No", emp)).andReturn();
    }

    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private String confirm(String inst) throws Exception {
        MvcResult r = postJson("/preps", MEMBER, "{\"institution_id\":\"" + inst + "\"}");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        return om.readTree(text(r)).path("bid_case_id").asText();
    }

    private String opened(String inst) throws Exception {
        String bid = confirm(inst);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/open-requests", MEMBER, "{\"emp_nos\":[\"" + MEMBER2 + "\"]}");
        assertEquals(text(r), 201, r.getResponse().getStatus());
        long req = om.readTree(text(r)).path("req_id").asLong();
        MvcResult d = postJson("/approval-requests/" + req + "/decide", LEAD, "{\"decision\":\"APPROVE\",\"comment\":null}");
        assertEquals(text(d), 200, d.getResponse().getStatus());
        return bid;
    }

    private String stopped(String inst) throws Exception {
        String bid = opened(inst);
        MvcResult r = postJson("/bidcases/" + bid + "/prep/cancel", LEAD, "{\"reason\":\"가상 중단 사유\"}");
        assertEquals(text(r), 200, r.getResponse().getStatus());
        return bid;
    }

    private void lost(String bid) throws Exception {
        jdbc.update("INSERT INTO BID_PREP_CHECK (BID_CASE_ID, COL_CD, REV_NO, MARK_CD, PREV_MARK_CD, MARK_DATE, ACTOR_EMP_NO, ACTOR_NAME,"
                + " EMP_VERIFIED, SCREEN_ID, BUTTON_ID, UI_VALID, SAVED_AT) VALUES (?, 'RESULT', 1, 'LOST', NULL, ?, ?, 'x', 0, 'prep_detail', 'x', 0, ?)",
                bid, java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).toString(), MEMBER2, "2026-12-07T00:00:00+09:00");
        flushCache();
    }

    private void 첫_시드() throws Exception {
        stopped(FIRST[0]);
        String lost = opened(FIRST[1]);
        lost(lost);
        opened(FIRST[2]);   // 진행 중 — 3918264 에게는 비담당
    }

    private void 더_넣기() throws Exception {
        for (String s : MORE) { stopped(s); }
    }

    /** 한 경로를 3918264 로 열고 문장 id 별 호출 수를 돌려준다. */
    private Map<String, Integer> measure(String path) throws Exception {
        Map<String, Integer> m = new HashMap<String, Integer>();
        COUNTS.set(m);
        try {
            MvcResult r = mockMvc.perform(get(path).header("X-Emp-No", MEMBER)
                    .header("X-Screen-Id", "prep_board").header("X-Button-Id", "open")).andReturn();
            assertEquals(text(r), 200, r.getResponse().getStatus());
        } finally {
            COUNTS.remove();
        }
        return m;
    }

    private static int total(Map<String, Integer> m) {
        int t = 0;
        for (Integer v : m.values()) { t += v; }
        return t;
    }

    private static int of(Map<String, Integer> m, String suffix) {
        int t = 0;
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            if (e.getKey().endsWith(suffix)) { t += e.getValue(); }
        }
        return t;
    }

    private static final String[] PATHS = {"/prep-board?include_ended=true&scope=team", "/preps"};

    @Test
    public void M0_측정_출력() throws Exception {
        첫_시드();
        Map<String, Map<String, Integer>> before = new HashMap<String, Map<String, Integer>>();
        for (String p : PATHS) { before.put(p, measure(p)); }
        더_넣기();
        for (String p : PATHS) {
            Map<String, Integer> b = before.get(p), a = measure(p);
            System.out.println("[184-①] " + p + " 앞: 전체=" + total(b) + " selectStageMarksOf=" + of(b, ".selectStageMarksOf")
                    + " SysUserMapper.selectAll=" + of(b, "SysUserMapper.selectAll")
                    + " | 끝난 건 4개 더한 뒤: 전체=" + total(a) + " selectStageMarksOf=" + of(a, ".selectStageMarksOf")
                    + " SysUserMapper.selectAll=" + of(a, "SysUserMapper.selectAll")
                    + " | 건당 증가=" + ((total(a) - total(b)) / 4.0));
        }
    }

    @Test
    public void M1_목록은_건마다_끝남_판정_질의를_하지_않는다() throws Exception {
        첫_시드();
        Map<String, Map<String, Integer>> before = new HashMap<String, Map<String, Integer>>();
        for (String p : PATHS) { before.put(p, measure(p)); }
        더_넣기();
        for (String p : PATHS) {
            Map<String, Integer> b = before.get(p), a = measure(p);
            assertEquals(p + " selectStageMarksOf", 0, of(a, ".selectStageMarksOf"));
            assertEquals(p + " 전체 USERS 읽기는 건 수와 무관", of(b, "SysUserMapper.selectAll"), of(a, "SysUserMapper.selectAll"));
        }
    }
}
