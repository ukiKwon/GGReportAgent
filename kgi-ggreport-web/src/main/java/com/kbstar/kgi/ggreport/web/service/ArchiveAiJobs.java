package com.kbstar.kgi.ggreport.web.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 아카이브 AI 문장 작업 보관소 — 질의 id 별로 결과를 메모리에만 둔다(DB 저장 없음). 만료 5분·최대 100건(가장 오래된 것부터 밀어냄).
 * 풀은 스레드 2·대기 4 — 실제 모델 호출은 ArchiveLlm 의 동시 1건 관문이 한 번에 하나로 막는다. 넘치면 즉시 LLM_BUSY 결과.
 */
@Component
public class ArchiveAiJobs {

    private static final Logger LOG = LoggerFactory.getLogger(ArchiveAiJobs.class);
    static final long TTL_MS = 300_000L;
    static final int MAX = 100;

    /** status: DONE·FAILED. sentences 는 응답에 그대로 나갈 모양(text·cite_ids·ai_estimate) — DONE 일 때만. */
    static final class Result {
        final String status;
        final String reason;
        final String model;
        final List<Object> sentences;
        final boolean aiEstimateInputs;
        /** SENTENCES(일반 답의 AI 문장들) | SUMMARY(변경 이유 틀의 '1. 바뀐 이유' 요약 한 줄 — sentences 에 그 한 줄만). */
        final String kind;
        /** 회의록 답의 상세 정리(2단계) 진행 — null(2단계 없음)|PENDING|DONE|FAILED. */
        final String detailStatus;
        /** 상세 정리 항목(text·cite_ids·ai_estimate·topic·who) — detailStatus 가 DONE 일 때만. */
        final List<Object> details;
        /** 상세 정리 실패 사유(응답에는 싣지 않는다). */
        final String detailReason;

        Result(String status, String reason, String model, List<Object> sentences, boolean aiEstimateInputs) {
            this(status, reason, model, sentences, aiEstimateInputs, "SENTENCES");
        }

        Result(String status, String reason, String model, List<Object> sentences, boolean aiEstimateInputs, String kind) {
            this(status, reason, model, sentences, aiEstimateInputs, kind, null, null, null);
        }

        private Result(String status, String reason, String model, List<Object> sentences, boolean aiEstimateInputs, String kind,
                       String detailStatus, List<Object> details, String detailReason) {
            this.status = status;
            this.reason = reason;
            this.model = model;
            this.sentences = sentences;
            this.aiEstimateInputs = aiEstimateInputs;
            this.kind = kind;
            this.detailStatus = detailStatus;
            this.details = details;
            this.detailReason = detailReason;
        }

        /** 같은 요약 결과에 상세 정리 상태만 바꾼 사본. */
        Result withDetail(String st, List<Object> ds, String why) {
            return new Result(status, reason, model, sentences, aiEstimateInputs, kind, st, ds, why);
        }

        static Result fail(String reason) {
            return new Result("FAILED", reason, null, null, false);
        }
    }

    static final class Job {
        final String empNo;
        long createdMs = System.currentTimeMillis();
        volatile Result result;   // null = 진행 중

        Job(String empNo) {
            this.empNo = empNo;
        }
    }

    private final Map<String, Job> jobs = new LinkedHashMap<String, Job>();
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<Runnable>(4), new ThreadFactory() {
                private int n;

                @Override
                public synchronized Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "archive-ai-" + (++n));
                    t.setDaemon(true);
                    return t;
                }
            });

    private volatile boolean syncForTest;

    /** 시험 전용 — true 면 작업을 풀에 보내지 않고 submit 을 부른 스레드에서 바로 실행한다. 운영 코드는 부르지 않는다. */
    public void setSyncForTest(boolean on) {
        this.syncForTest = on;
    }

    /** 작업이 결과 감사 없이 끝났을 때(풀 거부·작업 예외) 부르는 자리. 부르는 쪽(ArchiveAiJobs)이 예외를 삼킨다. */
    interface FailAudit {
        void record(String reason);
    }

    void submit(String queryId, String empNo, final Callable<Result> work) {
        submit(queryId, empNo, work, null);
    }

    /** 작업을 등록하고 풀에 넣는다. 풀이 넘치면 바로 LLM_BUSY, 작업 예외는 LLM_ERROR(본문·메시지 없음) — 두 경우 모두 onFail 로 실패 감사를 남긴다. */
    void submit(String queryId, String empNo, final Callable<Result> work, final FailAudit onFail) {
        submitStaged(queryId, empNo, new Staged() {
            @Override
            public Result call(java.util.function.Consumer<Result> publish) throws Exception {
                return work.call();
            }
        }, onFail);
    }

    /** 2단계 작업 — 첫 결과(요약)를 publish 로 먼저 내놓고 이어서 일한 뒤 최종 결과를 돌려준다. */
    interface Staged {
        Result call(java.util.function.Consumer<Result> publish) throws Exception;
    }

    void submitStaged(String queryId, String empNo, final Staged work, final FailAudit onFail) {
        final Job job = new Job(empNo);
        synchronized (jobs) {
            purge();
            while (jobs.size() >= MAX) {
                Iterator<String> it = jobs.keySet().iterator();
                it.next();
                it.remove();
            }
            jobs.put(queryId, job);
        }
        if (syncForTest) {   // 시험 전용 — 호출 스레드에서 바로 돈다(@Transactional 시험의 같은 트랜잭션 안에서 감사 기록을 볼 수 있게)
            Result r;
            try {
                r = work.call(publisher(job));
            } catch (Exception e) {
                r = failedResult(job, onFail);
            }
            job.result = r;
            return;
        }
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    Result r;
                    try {
                        r = work.call(publisher(job));
                    } catch (Throwable e) {   // Error 계열도 — 요약 DONE 뒤라면 상세를 FAILED 로 표시해 폴링이 멈추지 않게(security F-4)
                        LOG.warn("archive-ai job failed: cause={}", e.getClass().getSimpleName());
                        r = failedResult(job, onFail);
                    }
                    job.result = r;
                }
            });
        } catch (RejectedExecutionException e) {
            job.result = Result.fail("LLM_BUSY");
            audit(onFail, "LLM_BUSY");
        }
    }

    private static java.util.function.Consumer<Result> publisher(final Job job) {
        return new java.util.function.Consumer<Result>() {
            @Override
            public void accept(Result x) {
                job.result = x;
            }
        };
    }

    /**
     * 작업 예외의 결과 — 이미 DONE 을 내놓은 뒤(요약은 나갔다)면 요약을 지키고 상세만 FAILED, 실패 감사도 남기지 않는다.
     * 아무것도 내놓기 전이면 지금까지처럼 LLM_ERROR 결과와 실패 감사.
     */
    private static Result failedResult(Job job, FailAudit onFail) {
        Result prev = job.result;
        if (prev != null && "DONE".equals(prev.status)) {
            return prev.withDetail("FAILED", null, "LLM_ERROR");
        }
        audit(onFail, "LLM_ERROR");
        return Result.fail("LLM_ERROR");
    }

    /** 실패 감사 — 기록이 또 실패해도 예외를 던지지 않는다(클래스 이름만 로그). */
    private static void audit(FailAudit a, String reason) {
        if (a == null) {
            return;
        }
        try {
            a.record(reason);
        } catch (RuntimeException e) {
            LOG.warn("archive-ai fail-audit failed: reason={} cause={}", reason, e.getClass().getSimpleName());
        }
    }

    /** 만료·없음이면 null. 사번 확인은 호출자가 한다. */
    Job get(String queryId) {
        synchronized (jobs) {
            purge();
            return jobs.get(queryId);
        }
    }

    int size() {
        synchronized (jobs) {
            return jobs.size();
        }
    }

    private void purge() {   // jobs 잠금 안에서만 부른다
        long now = System.currentTimeMillis();
        List<String> old = new ArrayList<String>();
        for (Map.Entry<String, Job> e : jobs.entrySet()) {
            if (now - e.getValue().createdMs > TTL_MS) {
                old.add(e.getKey());
            }
        }
        for (String k : old) {
            jobs.remove(k);
        }
    }

    @PreDestroy
    void shutdown() {
        pool.shutdownNow();
    }
}
