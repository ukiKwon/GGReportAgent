package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 탈락 마무리의 '-' 범위(PrepLostFinishService.COLS)를 칸 정의 순서에 묶는다 — 결과발표 다음 칸부터 끝까지.
 * 칸이 추가·이동하면 이 시험이 깨져 '-' 범위가 어긋나는 것을 잡는다.
 */
public class PrepLostFinishColsTest {

    @Test
    public void COLS는_칸_정의에서_결과발표_다음부터_끝까지와_같다() {
        List<String> all = new ArrayList<String>();
        for (PrepBoardColumns.Col c : PrepBoardColumns.ALL) { all.add(c.cd); }
        int at = all.indexOf("RESULT");
        assertTrue("RESULT 칸이 있어야 한다", at >= 0);
        assertEquals(all.subList(at + 1, all.size()), PrepLostFinishService.COLS);
    }
}
