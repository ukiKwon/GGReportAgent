package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** NEXT 196 — 제안서 확정본 담당 순수 판정(위에서부터 처음 맞는 줄). DB·서버 없음. */
public class ProposalFinalsTest {

    @Test
    public void 영업_최종완료면_늘_SALES() {
        assertEquals("SALES", ProposalFinals.owner("최종완료", "2차완료", 1, 1));
        assertEquals("SALES", ProposalFinals.owner("최종완료", null, 0, 0));
    }

    @Test
    public void 디자이너_최종완료면_DESIGNER() {
        assertEquals("DESIGNER", ProposalFinals.owner("2차완료", "최종완료", 0, 1));
    }

    @Test
    public void 활성_디자이너_배정이_있으면_DESIGNER() {
        assertEquals("DESIGNER", ProposalFinals.owner(null, null, 1, 1));
        assertEquals("DESIGNER", ProposalFinals.owner("2차완료", "작성중", 2, 2));
    }

    @Test
    public void 배정_이력이_없으면_디자이너_1차완료여도_SALES() {
        assertEquals("SALES", ProposalFinals.owner(null, "1차완료", 0, 0));
        assertEquals("SALES", ProposalFinals.owner(null, "2차완료", 0, 0));
    }

    @Test
    public void 배정이_풀렸어도_이력이_있고_검토_중이면_DESIGNER() {
        assertEquals("DESIGNER", ProposalFinals.owner(null, "1차완료", 0, 1));
        assertEquals("DESIGNER", ProposalFinals.owner(null, "2차완료", 0, 1));
        assertEquals("SALES", ProposalFinals.owner(null, "작성중", 0, 1));
    }

    @Test
    public void 표시용_3인자는_이력_있음으로_본다() {
        assertEquals("DESIGNER", ProposalFinals.owner(null, "1차완료", 0));
        assertEquals("SALES", ProposalFinals.owner(null, null, 0));
        assertEquals("SALES", ProposalFinals.owner("최종완료", "2차완료", 1));
    }

    @Test
    public void 최종완료_작업_판정은_영업과_디자이너_팀만() {
        assertTrue(ProposalFinals.isFinalTask("디자이너", "최종완료"));
        assertTrue(ProposalFinals.isFinalTask("영업", "최종완료"));
        assertFalse(ProposalFinals.isFinalTask("영업", "2차완료"));
        assertFalse(ProposalFinals.isFinalTask("IT", "최종완료"));
    }
}
