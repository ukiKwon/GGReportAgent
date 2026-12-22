package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 아카이브 AI 작업 보관소 — 메모리 상한(100)·만료(5분)·예외 변환·풀 넘침. 시험 데이터는 모두 가상이다. */
public class ArchiveAiJobsTest {

    private static Callable<ArchiveAiJobs.Result> done() {
        return new Callable<ArchiveAiJobs.Result>() {
            @Override
            public ArchiveAiJobs.Result call() {
                return new ArchiveAiJobs.Result("DONE", null, "m", null, false);
            }
        };
    }

    @Test
    public void 백한_건을_넘기면_가장_오래된_것부터_밀린다() {
        ArchiveAiJobs jobs = new ArchiveAiJobs();
        jobs.setSyncForTest(true);
        for (int i = 0; i < ArchiveAiJobs.MAX + 1; i++) {
            jobs.submit("q" + i, "3361829", done());
        }
        assertEquals(ArchiveAiJobs.MAX, jobs.size());
        assertNull("가장 오래된 q0 은 밀려난다", jobs.get("q0"));
        assertNotNull(jobs.get("q1"));
        assertNotNull(jobs.get("q" + ArchiveAiJobs.MAX));
        jobs.shutdown();
    }

    @Test
    public void 오분이_지나면_조회가_없음으로_답한다() {
        ArchiveAiJobs jobs = new ArchiveAiJobs();
        jobs.setSyncForTest(true);
        jobs.submit("old", "3361829", done());
        jobs.submit("new", "3361829", done());
        jobs.get("old").createdMs = System.currentTimeMillis() - ArchiveAiJobs.TTL_MS - 1000L;
        assertNull(jobs.get("old"));
        assertNotNull(jobs.get("new"));
        jobs.shutdown();
    }

    @Test
    public void 작업이_예외를_던지면_LLM_ERROR로_끝난다() {
        ArchiveAiJobs jobs = new ArchiveAiJobs();
        jobs.setSyncForTest(true);
        jobs.submit("boom", "3361829", new Callable<ArchiveAiJobs.Result>() {
            @Override
            public ArchiveAiJobs.Result call() {
                throw new IllegalStateException("내부 정보");
            }
        });
        ArchiveAiJobs.Result r = jobs.get("boom").result;
        assertEquals("FAILED", r.status);
        assertEquals("LLM_ERROR", r.reason);
        jobs.shutdown();
    }

    @Test
    public void 풀이_넘치면_바로_LLM_BUSY로_끝난다() throws Exception {
        ArchiveAiJobs jobs = new ArchiveAiJobs();
        final Object gate = new Object();
        Callable<ArchiveAiJobs.Result> blocked = new Callable<ArchiveAiJobs.Result>() {
            @Override
            public ArchiveAiJobs.Result call() throws Exception {
                synchronized (gate) {
                    gate.wait(5000L);
                }
                return new ArchiveAiJobs.Result("DONE", null, "m", null, false);
            }
        };
        for (int i = 0; i < 7; i++) {   // 스레드 2 + 대기 4 = 6 건까지 받는다
            jobs.submit("b" + i, "3361829", blocked);
        }
        assertEquals("LLM_BUSY", jobs.get("b6").result.reason);
        synchronized (gate) {
            gate.notifyAll();
        }
        jobs.shutdown();
    }

    private static Callable<ArchiveAiJobs.Result> throwing() {
        return new Callable<ArchiveAiJobs.Result>() {
            @Override
            public ArchiveAiJobs.Result call() {
                throw new IllegalStateException("내부 정보");
            }
        };
    }

    @Test
    public void 작업_예외면_실패_감사를_한_번_부르고_감사가_실패해도_던지지_않으며_성공이면_부르지_않는다() {
        final List<String> seen = Collections.synchronizedList(new ArrayList<String>());
        ArchiveAiJobs jobs = new ArchiveAiJobs();
        jobs.setSyncForTest(true);
        jobs.submit("boom", "3361829", throwing(), r -> seen.add(r));
        assertEquals(Collections.singletonList("LLM_ERROR"), seen);
        jobs.submit("boom2", "3361829", throwing(), r -> { throw new IllegalStateException("가상 DB 오류"); });
        assertEquals("LLM_ERROR", jobs.get("boom2").result.reason);
        jobs.submit("ok", "3361829", done(), r -> seen.add(r));
        assertEquals(1, seen.size());
        jobs.shutdown();
    }

    @Test
    public void 상세_단계에서_예외가_나면_먼저_낸_요약은_DONE으로_남고_상세만_FAILED이며_실패_감사는_부르지_않는다() {
        final List<String> seen = Collections.synchronizedList(new ArrayList<String>());
        ArchiveAiJobs jobs = new ArchiveAiJobs();
        jobs.setSyncForTest(true);
        jobs.submitStaged("st", "3361829", new ArchiveAiJobs.Staged() {
            @Override
            public ArchiveAiJobs.Result call(java.util.function.Consumer<ArchiveAiJobs.Result> publish) {
                publish.accept(new ArchiveAiJobs.Result("DONE", null, "m", Collections.<Object>singletonList("요약"), false).withDetail("PENDING", null, null));
                throw new IllegalStateException("내부 정보");
            }
        }, r -> seen.add(r));
        ArchiveAiJobs.Result r = jobs.get("st").result;
        assertEquals("요약은 지킨다", "DONE", r.status);
        assertEquals(1, r.sentences.size());
        assertEquals("FAILED", r.detailStatus);
        assertNull(r.details);
        assertTrue("요약이 나간 뒤의 예외는 실패 감사를 남기지 않는다", seen.isEmpty());
        // 아무것도 내놓기 전의 예외는 기존대로 LLM_ERROR + 실패 감사
        jobs.submitStaged("st2", "3361829", new ArchiveAiJobs.Staged() {
            @Override
            public ArchiveAiJobs.Result call(java.util.function.Consumer<ArchiveAiJobs.Result> publish) {
                throw new IllegalStateException("내부 정보");
            }
        }, r2 -> seen.add(r2));
        assertEquals("FAILED", jobs.get("st2").result.status);
        assertNull(jobs.get("st2").result.detailStatus);
        assertEquals(Collections.singletonList("LLM_ERROR"), seen);
        jobs.shutdown();
    }

    @Test
    public void 풀이_넘치면_LLM_BUSY_실패_감사를_부르고_감사_예외는_삼킨다() throws Exception {
        final List<String> seen = Collections.synchronizedList(new ArrayList<String>());
        ArchiveAiJobs jobs = new ArchiveAiJobs();
        final Object gate = new Object();
        Callable<ArchiveAiJobs.Result> blocked = new Callable<ArchiveAiJobs.Result>() {
            @Override
            public ArchiveAiJobs.Result call() throws Exception {
                synchronized (gate) {
                    gate.wait(5000L);
                }
                return new ArchiveAiJobs.Result("DONE", null, "m", null, false);
            }
        };
        for (int i = 0; i < 6; i++) {
            jobs.submit("b" + i, "3361829", blocked);
        }
        jobs.submit("b6", "3361829", blocked, r -> seen.add(r));
        assertTrue(seen.contains("LLM_BUSY"));   // 거부는 부른 스레드에서 바로 — 결정적
        jobs.submit("b7", "3361829", blocked, r -> { throw new IllegalStateException("가상 DB 오류"); });
        assertEquals("LLM_BUSY", jobs.get("b7").result.reason);
        synchronized (gate) {
            gate.notifyAll();
        }
        jobs.shutdown();
    }
}
