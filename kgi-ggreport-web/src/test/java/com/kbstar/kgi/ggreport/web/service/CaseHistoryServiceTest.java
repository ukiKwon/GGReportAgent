package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** NEXT 184 이력 화면 — 서버 판정의 순수 단위 시험(DB 없음). 같은 패키지라 package-private 정적 함수를 직접 부른다. */
public class CaseHistoryServiceTest {

    private static Map<String, String> marks(String... kv) {
        Map<String, String> m = new HashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) { m.put(kv[i], kv[i + 1]); }
        return m;
    }

    // ── 끝난 종류 ──────────────────────────────────────────────

    @Test
    public void endedStatus_개설_뒤_중단은_STOPPED() {
        assertEquals(PrepStage5.ST_STOPPED, CaseHistoryService.endedStatus("CANCELLED", "2026-12-01T00:00:00+09:00", marks()));
    }

    @Test
    public void endedStatus_개설_전_종료는_마지막_종료_사건이_CANCEL_이면_중단_UNCONFIRM_이면_제외() {   // 기획 12-14 ①
        assertEquals(PrepStage5.ST_STOPPED, CaseHistoryService.endedStatus("CANCELLED", null, marks(), "CANCEL"));
        assertNull(CaseHistoryService.endedStatus("CANCELLED", null, marks(), "UNCONFIRM"));
        assertNull(CaseHistoryService.endedStatus("CANCELLED", null, marks(), null));   // 사건을 모르면 닫힌 쪽(fail-closed)
        assertNull(CaseHistoryService.endedStatus("CANCELLED", null, marks()));
    }

    @Test
    public void endedStatus_탈락_협약완료_협약무산_진행중() {
        assertEquals(PrepStage5.ST_DROPPED, CaseHistoryService.endedStatus("WRITING", "x", marks("RESULT", "LOST")));   // 종료 전 탈락(상태는 활성)
        assertEquals(PrepStage5.ST_CONTRACTED, CaseHistoryService.endedStatus("WRITING", "x", marks("CEREMONY", "DONE")));
        assertEquals(PrepStage5.ST_UNSIGNED, CaseHistoryService.endedStatus("CANCELLED", "x", marks("RESULT", "WON")));
        assertNull(CaseHistoryService.endedStatus("WRITING", "x", marks()));
        assertNull(CaseHistoryService.endedStatus("IN_PROGRESS", "x", null));
    }

    // ── 탭·범위 ───────────────────────────────────────────────

    private static int statusOf(Runnable r) {
        try {
            r.run();
        } catch (ApiException e) {
            return e.getStatus();
        }
        return 200;
    }

    @Test
    public void resolveTab_역할별() {
        assertEquals("prep", CaseHistoryService.resolveTab(CaseHistoryService.V_MEMBER, null));
        assertEquals("work", CaseHistoryService.resolveTab(CaseHistoryService.V_EXT, null));
        assertEquals("work", CaseHistoryService.resolveTab(CaseHistoryService.V_EXT, "work"));
        assertEquals("prep", CaseHistoryService.resolveTab(CaseHistoryService.V_LEAD, "prep"));
        assertEquals(400, statusOf(() -> CaseHistoryService.resolveTab(CaseHistoryService.V_MEMBER, "x")));
        assertEquals(403, statusOf(() -> CaseHistoryService.resolveTab(CaseHistoryService.V_EXT, "prep")));
    }

    @Test
    public void resolveScope_조직_켜짐() {
        assertEquals("team", CaseHistoryService.resolveScope(CaseHistoryService.V_MEMBER, null, true));
        assertEquals(403, statusOf(() -> CaseHistoryService.resolveScope(CaseHistoryService.V_MEMBER, "dept", true)));
        assertEquals("team", CaseHistoryService.resolveScope(CaseHistoryService.V_LEAD, null, true));
        assertEquals("dept", CaseHistoryService.resolveScope(CaseHistoryService.V_LEAD, "dept", true));
        assertEquals("dept", CaseHistoryService.resolveScope(CaseHistoryService.V_HEAD, "team", true));   // 부장은 team 을 보내도 dept
        assertEquals("assigned", CaseHistoryService.resolveScope(CaseHistoryService.V_EXT, null, true));
        assertEquals(400, statusOf(() -> CaseHistoryService.resolveScope(CaseHistoryService.V_EXT, "team", true)));
        assertEquals(400, statusOf(() -> CaseHistoryService.resolveScope(CaseHistoryService.V_LEAD, "x", true)));
    }

    @Test
    public void resolveScope_조직_꺼짐이면_영업팀장도_team_만() {   // security S1
        assertEquals("team", CaseHistoryService.resolveScope(CaseHistoryService.V_LEAD, null, false));
        assertEquals("team", CaseHistoryService.resolveScope(CaseHistoryService.V_LEAD, "team", false));
        assertEquals(403, statusOf(() -> CaseHistoryService.resolveScope(CaseHistoryService.V_LEAD, "dept", false)));
        assertEquals(Collections.singletonList("team"), CaseHistoryService.scopeOptions(CaseHistoryService.V_LEAD, false));
        assertEquals(Arrays.asList("team", "dept"), CaseHistoryService.scopeOptions(CaseHistoryService.V_LEAD, true));
        assertEquals(Collections.singletonList("dept"), CaseHistoryService.scopeOptions(CaseHistoryService.V_HEAD, false));
        assertEquals(Collections.singletonList("assigned"), CaseHistoryService.scopeOptions(CaseHistoryService.V_EXT, true));
    }

    // ── 감사 값·정렬 ───────────────────────────────────────────

    @Test
    public void auditTag_허용_값일_때만() {
        assertEquals("PREP_TEAM", CaseHistoryService.auditTag("prep", "team"));
        assertEquals("WORK_ASSIGNED", CaseHistoryService.auditTag("work", "assigned"));
        assertEquals("PREP_DEPT", CaseHistoryService.auditTag("prep", "dept"));
        assertNull(CaseHistoryService.auditTag("x", "team"));
        assertNull(CaseHistoryService.auditTag("prep", "../a"));
        assertNull(CaseHistoryService.auditTag(null, "team"));
    }

    @Test
    public void auditRows_건_번호와_상태만() {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("bid_case_id", "b1");
        row.put("state_cd", "CANCELLED");
        row.put("reason", "가상 사유");
        Map<String, Object> out = new HashMap<String, Object>();
        out.put("rows", Collections.singletonList(row));
        List<String[]> r = CaseHistoryService.auditRows(out);
        assertEquals(1, r.size());
        assertEquals("b1", r.get(0)[0]);
        assertEquals("CANCELLED", r.get(0)[1]);
        assertTrue(CaseHistoryService.auditRows(null).isEmpty());
    }

    private static Map<String, Object> r(String bid, String endedOn) {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("bid_case_id", bid);
        m.put("ended_on", endedOn);
        return m;
    }

    @Test
    public void ROW_ORDER_끝난_날_최근_순_없으면_맨_뒤() {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>(Arrays.asList(
                r("a", "2026-01-01"), r("b", null), r("c", "2026-12-01"), r("d", "2026-12-01")));
        Collections.sort(l, CaseHistoryService.ROW_ORDER);
        assertEquals("d", l.get(0).get("bid_case_id"));   // 같은 날은 건 번호 내림차순
        assertEquals("c", l.get(1).get("bid_case_id"));
        assertEquals("a", l.get(2).get("bid_case_id"));
        assertEquals("b", l.get(3).get("bid_case_id"));
        try {
            CaseHistoryService.resolveTab(CaseHistoryService.V_MEMBER, "zzz");
            fail();
        } catch (ApiException e) {
            assertTrue(e.getStatus() == 400);
        }
    }
}
