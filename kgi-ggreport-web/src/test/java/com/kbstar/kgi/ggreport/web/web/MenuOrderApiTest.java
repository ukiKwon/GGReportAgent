package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.AppTest;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 사이드바 메뉴 순서 — {@code GET·PUT·DELETE /menu-order}(074). 설계서 handoff/agents/backend-dev/2026-11-29_2019_a7dacbce.md,
 * 보안 조건 C1~C7·R1~R3(handoff/agents/security/2026-11-29_2022_a07c7550.md).
 * {@code @Transactional} 로 롤백한다 — MENU_ORDER 행이 다른 시험에 남지 않게.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class MenuOrderApiTest {

    private static final String ADMIN = "8203417";        // 마스터(전산팀) — 유일한 관리자 시드
    private static final String SALES_MEMBER = "3918264"; // 관리자 아님

    private static final String NOTICE = "scan.notice";
    private static final String A = "soon:입찰 공고 현황";   // IMPL
    private static final String M = "map";                    // IMPL (12-12 옛 지도 메뉴가 입찰 공고로 이동)
    private static final String C = "soon:공고 자동 수집";   // SOON
    // 순서 바꾸기 시험은 IMPL 2개뿐인 plan.relate 로 한다(scan.notice 도 12-12 부터 IMPL 2 + SOON 1 이지만 저장 행이 없는 쪽을 기준으로 둔다).
    private static final String G = "plan.relate";
    private static final String P = "soon:이사회 자료";      // IMPL
    private static final String Q = "soon:기관 사업계획";    // IMPL
    private static final String H = "soon:제안 준비이력";    // IMPL (184 카탈로그 v4 — plan.relate 맨 뒤)

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;

    private static String body(Integer rev, String... ids) {
        StringBuilder b = new StringBuilder("{\"item_ids\":[");
        for (int i = 0; i < ids.length; i++) {
            b.append(i > 0 ? "," : "").append('"').append(ids[i]).append('"');
        }
        b.append(']');
        if (rev != null) {
            b.append(",\"rev\":").append(rev);
        }
        return b.append('}').toString();
    }

    private ResultActions putAs(String emp, String group, String json) throws Exception {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder r = put("/menu-order/" + group)
                .contentType(MediaType.APPLICATION_JSON).content(json.getBytes("UTF-8"))
                .header("X-Screen-Id", "admin_menus").header("X-Button-Id", "menu_order_save");
        if (emp != null) {
            r.header(Actor.HEADER, emp);
        }
        return mockMvc.perform(r);
    }

    private ResultActions putOk(String group, String json) throws Exception {
        return putAs(ADMIN, group, json);
    }

    private ResultActions del(String emp, String group, String rev) throws Exception {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder r = delete("/menu-order/" + group)
                .header("X-Screen-Id", "admin_menus").header("X-Button-Id", "menu_order_reset");
        if (rev != null) {
            r.param("rev", rev);
        }
        if (emp != null) {
            r.header(Actor.HEADER, emp);
        }
        return mockMvc.perform(r);
    }

    private int logRows(String group) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM PERM_CHANGE_LOG WHERE ITEM = ?", Integer.class, "menu_order:" + group);
    }

    private String logCol(String col, String group) {
        List<String> l = jdbc.queryForList("SELECT " + col + " FROM PERM_CHANGE_LOG WHERE ITEM = ? ORDER BY CHG_ID", String.class, "menu_order:" + group);
        return l.get(l.size() - 1);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    // ── 조회 ──

    @Test
    public void GET은_저장_없으면_기본_순서와_custom_false다() throws Exception {
        mockMvc.perform(get("/menu-order"))   // 사번 없이도 열려 있다(/menus 와 같은 수준)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.catalog_version").value(4))
                .andExpect(jsonPath("$.groups.length()").value(7))
                .andExpect(jsonPath("$.groups[0].group_id").value(NOTICE))
                .andExpect(jsonPath("$.groups[0].custom").value(false))
                .andExpect(jsonPath("$.groups[0].rev").value(0))
                .andExpect(jsonPath("$.groups[0].item_ids[0]").value(A))
                .andExpect(jsonPath("$.groups[0].default_ids.length()").value(3))
                .andExpect(jsonPath("$.groups[0].default_ids[1]").value(M))
                .andExpect(jsonPath("$.groups[0].default_ids[2]").value(C))
                .andExpect(jsonPath("$.groups[0].updated_by").doesNotExist())
                .andExpect(jsonPath("$.groups[1].group_id").value(G))
                .andExpect(jsonPath("$.groups[1].default_ids[0]").value(P))
                .andExpect(jsonPath("$.groups[1].default_ids[1]").value(Q))
                .andExpect(jsonPath("$.groups[1].default_ids[2]").value(H))
                .andExpect(jsonPath("$.groups[?(@.group_id=='scan.inst')]").isEmpty());
    }

    @Test
    public void relate_묶음의_기본_순서는_협약_성과_관리가_맨_앞이다() throws Exception {
        mockMvc.perform(get("/menu-order"))
                .andExpect(jsonPath("$.groups[?(@.group_id=='relate')].default_ids[0]").value("soon:협약 성과 관리"));
    }

    // ── 정상 저장 ──

    @Test
    public void PUT_정상이면_rev가_오르고_이력_1행이_남는다() throws Exception {
        putOk(G, body(0, Q, P, H))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.group_id").value(G))
                .andExpect(jsonPath("$.custom").value(true))
                .andExpect(jsonPath("$.rev").value(1))
                .andExpect(jsonPath("$.item_ids[0]").value(Q))
                .andExpect(jsonPath("$.item_ids[1]").value(P));

        assertEquals(1, logRows(G));
        assertEquals("v4:DEFAULT", logCol("BEFORE_VALUE", G));
        assertEquals("v4:2,1,3", logCol("AFTER_VALUE", G));
        assertNull(logCol("TARGET_EMP_NO", G));
        assertNull(logCol("TARGET_ROLE", G));
        assertEquals("admin_menus", logCol("SCREEN_ID", G));
        assertEquals("menu_order_save", logCol("BUTTON_ID", G));
        assertEquals(ADMIN, logCol("ACTOR_EMP_NO", G));

        mockMvc.perform(get("/menu-order"))   // 모두에게 보인다
                .andExpect(jsonPath("$.groups[1].custom").value(true))
                .andExpect(jsonPath("$.groups[1].rev").value(1))
                .andExpect(jsonPath("$.groups[1].item_ids[0]").value(Q));
    }

    @Test
    public void 두_번째_저장은_이전_순서를_이력에_남기고_rev가_또_오른다() throws Exception {
        putOk(G, body(0, Q, P, H)).andExpect(status().isOk());
        putOk(G, body(1, P, Q, H)).andExpect(status().isOk());   // 기본 순서로 돌아간다 — 이전이 사용자 지정이었으니 이력(C6)

        assertEquals(2, logRows(G));
        assertEquals("v4:2,1,3", logCol("BEFORE_VALUE", G));
        assertEquals("v4:DEFAULT", logCol("AFTER_VALUE", G));
        assertEquals(0, count("MENU_ORDER"));   // 기본이면 행을 두지 않는다
        mockMvc.perform(get("/menu-order"))
                .andExpect(jsonPath("$.groups[1].custom").value(false))
                .andExpect(jsonPath("$.groups[1].rev").value(2));   // 되돌려도 0 으로 돌아가지 않는다(R3)
    }

    @Test
    public void 지금과_같은_순서나_기본과_같은_첫_저장은_행과_이력과_rev가_없다() throws Exception {
        putOk(G, body(0, P, Q, H)).andExpect(status().isOk())
                .andExpect(jsonPath("$.custom").value(false)).andExpect(jsonPath("$.rev").value(0));
        assertEquals(0, count("MENU_ORDER"));
        assertEquals(0, count("MENU_ORDER_HEAD"));
        assertEquals(0, logRows(G));

        putOk(G, body(0, Q, P, H)).andExpect(status().isOk());
        putOk(G, body(1, Q, P, H)).andExpect(status().isOk()).andExpect(jsonPath("$.rev").value(1));   // 지금과 같음 — 이력·rev 변화 없음
        assertEquals(1, logRows(G));
    }

    @Test
    public void scan_notice는_기본_순서_그대로면_저장_없음이고_준비중이_앞서면_400이다() throws Exception {
        putOk(NOTICE, body(0, A, M, C)).andExpect(status().isOk()).andExpect(jsonPath("$.custom").value(false));
        bad(NOTICE, body(0, C, A, M));
        bad(NOTICE, body(0, A, C, M));
    }

    @Test
    public void relate는_준비중_둘의_순서를_바꿀_수_있다() throws Exception {
        putOk("relate", body(0, "soon:협약 성과 관리", "soon:협약 이력", "soon:입찰 결과 등록"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.item_ids[1]").value("soon:협약 이력"));
        assertEquals("v4:1,3,2", logCol("AFTER_VALUE", "relate"));
    }

    // ── 권한 (C1) ──

    @Test
    public void 사번이_없으면_401이고_저장되지_않는다() throws Exception {
        putAs(null, G, body(0, Q, P, H)).andExpect(status().isUnauthorized());
        del(null, NOTICE, "0").andExpect(status().isUnauthorized());
        assertEquals(0, count("MENU_ORDER"));
    }

    @Test
    public void 관리자가_아니면_403이고_DENIED가_남는다() throws Exception {
        putAs(SALES_MEMBER, NOTICE, body(0, C, A, M)).andExpect(status().isForbidden());
        assertEquals(0, count("MENU_ORDER"));
        int denied = jdbc.queryForObject("SELECT COUNT(*) FROM ACCESS_LOG WHERE EVENT_TYPE='DENIED' AND EMP_NO=? AND REQ_PATH=? AND STATUS_CODE=403",
                Integer.class, SALES_MEMBER, "/menu-order/" + NOTICE);
        assertTrue(denied >= 1);
        del(SALES_MEMBER, NOTICE, "0").andExpect(status().isForbidden());
    }

    @Test
    public void 관리자가_아니면_잘못된_본문이나_모르는_묶음도_400이_아니라_403이다() throws Exception {
        putAs(SALES_MEMBER, "없는묶음", "not json").andExpect(status().isForbidden());
        putAs(SALES_MEMBER, "sys", body(0, "x")).andExpect(status().isForbidden());
        del(SALES_MEMBER, "없는묶음", null).andExpect(status().isForbidden());
    }

    // ── 400 (C3·C5) ──

    private void bad(String group, String json) throws Exception {
        putOk(group, json).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").exists());
        assertEquals(0, count("MENU_ORDER"));
    }

    @Test
    public void 모르는_id_다른_묶음_id_중복_빠짐_추가는_400이다() throws Exception {
        bad(NOTICE, body(0, A, M, "zzz"));
        bad(NOTICE, body(0, A, "workflow", C));           // 카탈로그에 없는 id (12-11 제안서 진행 현황 삭제 뒤)
        bad(NOTICE, body(0, A, M, P));                    // 다른 묶음(plan.relate)의 id
        bad(NOTICE, body(0, A, M, M));                    // 중복
        bad(NOTICE, body(0, A, M));                       // 빠짐(준비중 항목)
        bad(NOTICE, body(0, A, C));                       // 빠짐(map)
        bad(NOTICE, body(0, A, M, C, P));                 // 넘침
        bad(NOTICE, "{\"item_ids\":[\"" + A + "\",null],\"rev\":0}");
        bad(NOTICE, "{\"item_ids\":[1,2],\"rev\":0}");
        bad(NOTICE, "{\"rev\":0}");
        bad(NOTICE, "not json");
        bad(NOTICE, "[]");
    }

    @Test
    public void 준비중이_구현_앞으로_가면_400이다() throws Exception {
        bad(NOTICE, body(0, C, A, M));
    }

    @Test
    public void 모르는_묶음과_sys_묶음은_400이다() throws Exception {
        bad("sys", body(0, "admin:users"));
        bad("SCAN.NOTICE", body(0, A, M, C));   // 정확히 같아야 한다 — 대소문자 보정 없음
        bad("scan.inst", body(0, Q));        // 12-06 없어진 묶음
        bad("plan", body(0, "x"));
    }

    @Test
    public void rev가_없거나_형식이_틀리면_400이다() throws Exception {
        bad(G, body(null, Q, P));
        bad(G, "{\"item_ids\":[\"" + Q + "\",\"" + P + "\"],\"rev\":\"0\"}");
        bad(G, body(-1, Q, P));
        bad(G, "{\"item_ids\":[\"" + Q + "\",\"" + P + "\"],\"rev\":1.5}");
        del(ADMIN, NOTICE, null).andExpect(status().isBadRequest());
        del(ADMIN, NOTICE, "abc").andExpect(status().isBadRequest());
        del(ADMIN, NOTICE, "-1").andExpect(status().isBadRequest());
    }

    @Test
    public void 오류_메시지에_입력_원문이_없다() throws Exception {
        String s = putOk(NOTICE, body(0, A, "원문-ZZZ-id")).andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertFalse(s, s.contains("ZZZ"));
        String g = putOk("묶음-QQQ", body(0, A)).andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertFalse(g, g.contains("QQQ"));
        String r = putOk(NOTICE, "{\"item_ids\":[],\"rev\":\"WWW\"}").andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertFalse(r, r.contains("WWW"));
        String d = del(ADMIN, NOTICE, "EEE").andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertFalse(d, d.contains("EEE"));
        assertEquals(0, logRows(NOTICE));
    }

    @Test
    public void 본문이_16KB를_넘으면_413이다() throws Exception {
        StringBuilder big = new StringBuilder("{\"item_ids\":[],\"rev\":0,\"pad\":\"");
        for (int i = 0; i < 20000; i++) {
            big.append('a');
        }
        big.append("\"}");
        putOk(NOTICE, big.toString()).andExpect(status().isPayloadTooLarge());
    }

    // ── 409 (C4) ──

    @Test
    public void rev가_다르면_409이고_저장되지_않는다() throws Exception {
        putOk(G, body(0, Q, P, H)).andExpect(status().isOk());
        putOk(G, body(0, P, Q, H)).andExpect(status().isConflict()).andExpect(jsonPath("$.detail").exists());   // 옛 rev
        putOk(G, body(5, P, Q, H)).andExpect(status().isConflict());
        assertEquals(1, logRows(G));
        assertEquals(1, count("MENU_ORDER_HEAD"));
        assertEquals(3, count("MENU_ORDER"));   // v4 — plan.relate 항목 3개
        del(ADMIN, G, "0").andExpect(status().isConflict());
        assertEquals(3, count("MENU_ORDER"));
    }

    @Test
    public void 저장한_적_없는데_rev가_0이_아니면_409다() throws Exception {
        putOk(G, body(3, Q, P, H)).andExpect(status().isConflict());
        assertEquals(0, count("MENU_ORDER"));
    }

    // ── 되돌리기 ──

    @Test
    public void DELETE는_기본_순서로_복원하고_이력에_DEFAULT를_남긴다() throws Exception {
        putOk(G, body(0, Q, P, H)).andExpect(status().isOk());
        del(ADMIN, G, "1").andExpect(status().isOk())
                .andExpect(jsonPath("$.custom").value(false))
                .andExpect(jsonPath("$.rev").value(2))
                .andExpect(jsonPath("$.item_ids[0]").value(P));
        assertEquals(0, count("MENU_ORDER"));
        assertEquals(2, logRows(G));
        assertEquals("v4:2,1,3", logCol("BEFORE_VALUE", G));
        assertEquals("v4:DEFAULT", logCol("AFTER_VALUE", G));
        assertEquals("menu_order_reset", logCol("BUTTON_ID", G));
    }

    @Test
    public void 이미_기본이면_DELETE는_이력_없이_200이다() throws Exception {
        del(ADMIN, NOTICE, "0").andExpect(status().isOk()).andExpect(jsonPath("$.custom").value(false));
        assertEquals(0, logRows(NOTICE));
        del(ADMIN, "sys", "0").andExpect(status().isBadRequest());
    }

    // ── 묶음끼리 독립 ──

    @Test
    public void 한_묶음_저장은_다른_묶음을_바꾸지_않는다() throws Exception {
        putOk(G, body(0, Q, P, H)).andExpect(status().isOk());
        mockMvc.perform(get("/menu-order"))
                .andExpect(jsonPath("$.groups[?(@.group_id=='scan.notice')].custom").value(false))
                .andExpect(jsonPath("$.groups[?(@.group_id=='scan.notice')].rev").value(0));
        Map<String, Object> head = jdbc.queryForMap("SELECT GROUP_ID, REV FROM MENU_ORDER_HEAD");
        assertEquals(G, head.get("GROUP_ID"));
    }
}
