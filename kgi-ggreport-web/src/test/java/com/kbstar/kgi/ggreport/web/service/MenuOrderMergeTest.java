package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.support.MenuOrderCatalog;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 저장된 순서 + 지금 카탈로그 → 유효 순서(스프링 없이). 새 항목은 기본 위치, 없어진 id 는 무시, 구현이 준비중보다 앞. 카탈로그 검증(R2)도 본다. */
public class MenuOrderMergeTest {

    private static String json(String ids, String tiers) {
        return "{\"version\":1,\"groups\":[{\"id\":\"g\",\"title\":\"t\",\"default_ids\":" + ids + ",\"tier\":" + tiers + "}]}";
    }

    private static MenuOrderCatalog.Group g(String ids, String tiers) {
        MenuOrderCatalog c = MenuOrderCatalog.fromJson(json(ids, tiers));
        assertTrue(c.isEnabled());
        return c.group("g");
    }

    private static List<String> l(String... s) {
        return Arrays.asList(s);
    }

    @Test
    public void 저장이_없으면_기본_순서다() {
        MenuOrderCatalog.Group g = g("[\"a\",\"b\",\"c\"]", "{\"a\":\"IMPL\",\"b\":\"IMPL\",\"c\":\"SOON\"}");
        assertEquals(l("a", "b", "c"), MenuOrderService.merge(g, Collections.<String>emptyList()));
        assertEquals(l("a", "b", "c"), MenuOrderService.merge(g, null));
    }

    @Test
    public void 저장_순서가_그대로_나온다() {
        MenuOrderCatalog.Group g = g("[\"a\",\"b\",\"c\"]", "{\"a\":\"IMPL\",\"b\":\"IMPL\",\"c\":\"SOON\"}");
        assertEquals(l("b", "a", "c"), MenuOrderService.merge(g, l("b", "a", "c")));
    }

    @Test
    public void 카탈로그에_새_항목이_생기면_기본_위치에_남는다() {
        // 저장 당시 [b, a] 였고 지금 카탈로그는 a, n(새 구현 항목), b — a·b 가 차지하던 자리(0, 2)만 저장 순서로 채운다
        MenuOrderCatalog.Group g = g("[\"a\",\"n\",\"b\"]", "{\"a\":\"IMPL\",\"n\":\"IMPL\",\"b\":\"IMPL\"}");
        assertEquals(l("b", "n", "a"), MenuOrderService.merge(g, l("b", "a")));
    }

    @Test
    public void 새_준비중_항목은_구현_뒤로_간다() {
        MenuOrderCatalog.Group g = g("[\"a\",\"b\",\"s\",\"t\"]", "{\"a\":\"IMPL\",\"b\":\"IMPL\",\"s\":\"SOON\",\"t\":\"SOON\"}");
        assertEquals(l("b", "a", "s", "t"), MenuOrderService.merge(g, l("b", "a")));   // s·t 는 저장 뒤에 생긴 항목 — 기본 위치
        assertEquals(l("b", "a", "t", "s"), MenuOrderService.merge(g, l("b", "a", "t", "s")));
    }

    @Test
    public void 카탈로그에서_없어진_id는_무시한다() {
        MenuOrderCatalog.Group g = g("[\"a\",\"b\"]", "{\"a\":\"IMPL\",\"b\":\"IMPL\"}");
        assertEquals(l("b", "a"), MenuOrderService.merge(g, l("gone", "b", "a", "gone2")));
        assertEquals(l("a", "b"), MenuOrderService.merge(g, l("gone")));
    }

    @Test
    public void 저장된_순서가_구현_준비중_경계를_넘으면_안정_분할로_바로잡는다() {
        // 카탈로그가 바뀌어 저장 당시 구현이던 b 가 준비중이 된 경우(b 를 앞에 두고 저장했어도 구현 a 가 앞)
        MenuOrderCatalog.Group g = g("[\"a\",\"b\"]", "{\"a\":\"IMPL\",\"b\":\"SOON\"}");
        assertEquals(l("a", "b"), MenuOrderService.merge(g, l("b", "a")));
    }

    @Test
    public void 위치_표기는_기본_순서_기준_1부터다() {
        MenuOrderCatalog.Group g = g("[\"a\",\"b\",\"c\"]", "{\"a\":\"IMPL\",\"b\":\"IMPL\",\"c\":\"IMPL\"}");
        assertEquals("2,3,1", MenuOrderService.positions(g, l("b", "c", "a")));
    }

    // ── 실제 카탈로그(menu-order-catalog.json)와 검증 규칙(R2) ──

    @Test
    public void 실제_카탈로그는_켜져_있고_7개_묶음이다() {
        MenuOrderCatalog c = new MenuOrderCatalog();
        assertTrue(c.isEnabled());
        assertEquals(3, c.getVersion());
        assertEquals("v3:", c.versionTag());
        assertEquals(7, c.groups().size());
        assertNotNull(c.group("relate"));
        assertNull(c.group("sys"));
        assertNull(c.group("plan"));
        assertNull(c.group("scan.inst"));   // 12-06 없어진 묶음
        assertNotNull(c.group("plan.relate"));
        assertEquals("soon:이사회 자료", c.group("plan.relate").getDefaultIds().get(0));
        assertEquals(3, c.group("scan.notice").getDefaultIds().size());   // 12-12 옛 지도('map')가 입찰 공고로 옮겨 옴
        assertEquals("map", c.group("scan.notice").getDefaultIds().get(1));
        assertTrue(c.group("scan.notice").isImpl("map"));
        assertFalse(c.group("scan.notice").isImpl("soon:공고 자동 수집"));
        assertEquals("soon:협약 성과 관리", c.group("relate").getDefaultIds().get(0));
        assertTrue(c.group("relate").isImpl("soon:협약 성과 관리"));
        assertFalse(c.group("relate").isImpl("soon:협약 이력"));
    }

    @Test
    public void 잘못된_카탈로그는_서버를_멈추지_않고_기능만_끈다() {
        assertFalse(MenuOrderCatalog.fromJson("not json").isEnabled());
        assertFalse(MenuOrderCatalog.fromJson(null).isEnabled());
        assertFalse(MenuOrderCatalog.fromJson(json("[\"a\",\"a\"]", "{\"a\":\"IMPL\"}")).isEnabled());                      // id 중복
        assertFalse(MenuOrderCatalog.fromJson(json("[\"a\"]", "{\"a\":\"MAYBE\"}")).isEnabled());                           // 등급 값
        assertFalse(MenuOrderCatalog.fromJson(json("[\"a\",\"b\"]", "{\"a\":\"IMPL\"}")).isEnabled());                      // 등급 빠짐
        assertFalse(MenuOrderCatalog.fromJson(json("[\"a\",\"b\"]", "{\"a\":\"SOON\",\"b\":\"IMPL\"}")).isEnabled());       // 기본 순서가 준비중 → 구현
        MenuOrderCatalog off = MenuOrderCatalog.fromJson("not json");
        assertEquals(0, off.groups().size());
        assertNull(off.group("g"));
    }
}
