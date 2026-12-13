package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;

/** 사용자 12-11 '추진 단계' 5값(PrepPhase) — 순수 판정. */
public class PrepPhaseTest {

    private static Map<String, String> marks(String... kv) {
        Map<String, String> m = new HashMap<String, String>();
        for (int i = 0; i < kv.length; i += 2) { m.put(kv[i], kv[i + 1]); }
        return m;
    }

    private static void check(String phase, String sub, String state, Map<String, String> m, boolean pending) {
        assertArrayEquals(new String[]{phase, sub}, PrepPhase.of(state, m, pending));
    }

    @Test
    public void 건이_없거나_작업_전이면_공고_전() {
        check("BEFORE_START", null, null, marks(), false);
        check("BEFORE_START", null, "CONFIRMED", marks(), false);
        check("BEFORE_START", null, "OPEN_PENDING", marks(), false);
    }

    @Test
    public void 준비_내부_승인_제출_이후() {
        check("PREPARING", null, "IN_PROGRESS", marks(), false);
        check("INTERNAL_APPROVAL", null, "IN_PROGRESS", marks("PROPOSAL_SUBMIT", "IN_PROGRESS"), true);
        check("PREPARING", null, "IN_PROGRESS", marks("PROPOSAL_SUBMIT", "IN_PROGRESS"), false);   // 결재 중 요청 없는 옛 '진행'
        check("INTERNAL_APPROVAL", null, "IN_PROGRESS", marks("PROPOSAL_SUBMIT", "DONE"), false);  // 제출일 없음
        check("AFTER_SUBMIT", null, "IN_PROGRESS", marks("PROPOSAL_SUBMIT", "DONE", "SUBMIT_DATE", "DONE"), false);
        check("AFTER_SUBMIT", "PT_DONE", "IN_PROGRESS", marks("PT", "DONE"), false);
    }

    @Test
    public void 결과와_협약_그리고_중단() {
        check("AFTER_SUBMIT", "NOT_CONTRACTED", "IN_PROGRESS", marks("RESULT", "LOST"), false);
        check("AFTER_SUBMIT", "NOT_CONTRACTED", "CANCELLED", marks("RESULT", "LOST"), false);
        check("CONTRACTED", null, "IN_PROGRESS", marks("RESULT", "WON"), false);
        check("CONTRACTED", null, "IN_PROGRESS", marks("CEREMONY", "DONE"), false);
        check(null, null, "CANCELLED", marks("PT", "DONE"), false);
        check(null, null, "CANCELLED", marks("RESULT", "WON"), false);   // 12-13 선정 뒤 중단 = 협약 무산 — 협약 칸에 두지 않는다
        check("CONTRACTED", null, "CANCELLED", marks("CEREMONY", "DONE"), false);
    }
}
