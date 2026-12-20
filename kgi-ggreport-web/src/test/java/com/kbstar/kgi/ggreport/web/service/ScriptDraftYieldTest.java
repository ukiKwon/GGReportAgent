package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.llm.OllamaProperties;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 아카이브 AI 가 대본 초안에 자리를 양보하는 규칙(security N-7) — 대본 초안이 BUSY 를 받으면 90초 동안 아카이브 AI 는 관문을 잡지 않는다.
 * reserve·tryGateOnly 는 협력 객체를 쓰지 않으므로 null 로 만든다.
 */
public class ScriptDraftYieldTest {

    private static ScriptDraftService svc() {
        return new ScriptDraftService(null, null, null, null, new OllamaProperties());
    }

    @Test
    public void 대본_초안이_자리를_못_잡으면_아카이브_AI는_양보하고_자리를_잡으면_양보가_풀린다() {
        ScriptDraftService s = svc();
        assertTrue("아무도 안 기다리면 아카이브가 잡는다", s.tryGateOnly());
        s.release();

        assertNull(s.reserve("1111111"));                       // 대본 초안이 관문을 잡고 있다
        assertEquals("BUSY", s.reserve("2222222"));             // 다른 사람의 초안이 BUSY — 기다리는 사람이 생겼다
        s.release();
        assertFalse("방금 BUSY 가 있었으니 90초 창 안에서는 아카이브가 잡지 않는다", s.tryGateOnly());

        assertNull("대본 초안은 그대로 잡을 수 있다", s.reserve("3333333"));
        s.release();
        assertTrue("대본 초안이 자리를 잡으면 창이 지워진다", s.tryGateOnly());
        s.release();
    }
}
