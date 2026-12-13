package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepAttach;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.support.NoticeText;
import com.kbstar.kgi.ggreport.web.support.Pii;
import com.kbstar.kgi.ggreport.web.support.ScoringTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * 공고 자료 = 그 건에 올린 공고 파일을 AI 초안을 누를 때 직접 읽는다(사용자 11-27 답 2). 사람이 적는 칸은 없다.
 * <b>기본 꺼짐</b> — {@code ggreport.llm.ollama.notice-enabled=true} 일 때만 빈이 생긴다(없으면 ScriptDraftService 가 OFF 로 공고 없이 만든다).
 * 후보: 유효(VALID_YN=1) NOTICE(최근 것부터) → T4. 제출서류(SUBMIT)·그 밖의 종류는 읽지 않는다. 많아야 3개를 시도해 처음 읽힌 1개만 쓴다.
 * 개인정보 검사 못 한 파일(PII_STATE≠CHECKED)·hwpx·docx·pdf 밖·30MB 초과는 건너뛴다. 디스크 키는 32자리 16진수·저장 루트 바로 아래만
 * (PrepAttachService.pathOf 와 같은 규칙), 해시 대조.
 * <p>한 번에 한 파일만(security 중-1): 파일을 읽기 '전에' 자리(Semaphore 1)를 잡고, 못 잡으면 파일을 읽지 않고 BUSY 로 돌려준다.
 * 자리는 일꾼이 끝나야 풀린다(15초를 넘겨 포기해도 일꾼이 도는 동안은 다음 요청이 BUSY — 쌓이지 않는다). 시간을 넘긴 파일은 10분간 TIMEOUT 으로 기억한다.
 * 읽은 결과는 첨부 번호+해시로 50건 기억한다(첨부는 바뀌지 않는다). 트랜잭션 밖에서 부른다(ScriptDraftService.prepare).
 * 열람 규칙은 canViewCase(담당 영업·영업부장) — 첨부 열람 규칙(담당자·영업팀장·영업부장)의 부분집합.
 * 로그·감사·접근 이력에 파일 이름·본문을 싣지 않는다(첨부 번호만).
 */
@Service
@Conditional(AttachNoticeBasisSource.NoticeEnabledCondition.class)
public class AttachNoticeBasisSource implements NoticeBasisSource {

    /**
     * notice-enabled 값의 앞뒤 공백·탭을 지운 뒤 비교한다. {@code @ConditionalOnProperty} 는 {@code "true "} 를 true 로 보지 않아
     * (boolean 바인딩인 OllamaProperties.noticeEnabled 와 어긋남) 빈이 안 생겼다. 대소문자는 구분하지 않는다.
     */
    static class NoticeEnabledCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            String v = context.getEnvironment().getProperty("ggreport.llm.ollama.notice-enabled", "");
            return "true".equalsIgnoreCase(v.trim());
        }
    }

    private static final Logger LOG = LoggerFactory.getLogger(AttachNoticeBasisSource.class);
    static final String KIND_NOTICE = "NOTICE";
    static final String KIND_T4 = "T4";
    static final String KIND_SUBMIT = "SUBMIT";   // 11단계 제출서류(PrepAttachService.KIND_SUBMIT) — 공고가 아니므로 읽지 않는다
    static final int MAX_FILES = 3;
    static final long PARSE_MS = 15_000L;
    static final long TIMEOUT_MEMORY_MS = 10L * 60 * 1000;
    static final int MAX_NAME = 100;
    static final int CACHE_ENTRIES = 50;
    private static final Set<String> EXTS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList("hwpx", "docx", "pdf")));
    private static final Pattern STORE_KEY = Pattern.compile("[0-9a-f]{32}");

    private static final class Entry {
        final NoticeBasis value;
        final long expiresNanos;   // 0 = 만료 없음
        Entry(NoticeBasis value, long expiresNanos) {
            this.value = value;
            this.expiresNanos = expiresNanos;
        }
    }

    private final ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "notice-basis");
        t.setDaemon(true);
        return t;
    });
    private final Semaphore gate = new Semaphore(1);
    private final Map<String, AttachNoticeBasisSource.Entry> cache = new LinkedHashMap<String, AttachNoticeBasisSource.Entry>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, AttachNoticeBasisSource.Entry> eldest) {
            return size() > CACHE_ENTRIES;
        }
    };

    private final PrepMapper mapper;
    private final BoardAccess boardAccess;
    private final AppProperties props;
    private long parseMs = PARSE_MS;                       // 시험에서 줄인다
    private long timeoutMemoryMs = TIMEOUT_MEMORY_MS;

    public AttachNoticeBasisSource(PrepMapper mapper, BoardAccess boardAccess, AppProperties props) {
        this.mapper = mapper;
        this.boardAccess = boardAccess;
        this.props = props;
    }

    /** 시험용 — 파일 읽기 시간 상한과 TIMEOUT 기억 시간(밀리초). */
    void limits(long parseMs, long timeoutMemoryMs) {
        this.parseMs = parseMs;
        this.timeoutMemoryMs = timeoutMemoryMs;
    }

    /** 시험용 — 읽기 자리. 잡아 두면 읽기 요청이 BUSY 가 된다. */
    Semaphore gate() { return gate; }

    /** 시험용 — 일꾼을 막아 '시작 전 취소'를 만든다. */
    ExecutorService pool() { return pool; }

    @Override
    public NoticeBasis read(SysUser me, BidPrep p, boolean skipScoring) {
        String bid = p.getBidCaseId();
        if (me == null || !boardAccess.canViewCase(me.getEmpNo(), bid)) {
            return NoticeBasis.of(NoticeBasis.NOT_ALLOWED);   // prepare 가 이미 403 — 이중 방어
        }
        List<BidPrepAttach> cands = new ArrayList<BidPrepAttach>();
        List<BidPrepAttach> all = mapper.selectAttachList(bid);
        if (all != null) {
            for (BidPrepAttach a : all) {
                if (a.getValidYn() != 1 || KIND_SUBMIT.equals(a.getTaskCd())) continue;   // 무효·제출서류는 읽지 않는다
                if (KIND_NOTICE.equals(a.getTaskCd()) || KIND_T4.equals(a.getTaskCd())) cands.add(a);
            }
        }
        if (cands.isEmpty()) return NoticeBasis.of(NoticeBasis.NO_FILE);
        Collections.sort(cands, (x, y) -> {
            int kx = KIND_NOTICE.equals(x.getTaskCd()) ? 0 : 1;
            int ky = KIND_NOTICE.equals(y.getTaskCd()) ? 0 : 1;
            return kx != ky ? kx - ky : Long.compare(y.getAttachId(), x.getAttachId());   // NOTICE 최신 → 다음 → T4 최신
        });
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(parseMs);
        String first = null;
        int tried = 0;
        for (BidPrepAttach a : cands) {
            if (tried++ >= MAX_FILES) break;
            String why = precheck(a);
            if (why == null) {
                NoticeBasis nb = parseCached(a, skipScoring, deadline);
                if (NoticeBasis.OK.equals(nb.getStatus())) return nb;
                why = nb.getStatus();
            }
            if (first == null) first = why;           // 화면에는 가장 앞 후보(최근 공고)의 사유를 보인다
            if (NoticeBasis.TIMEOUT.equals(why) || NoticeBasis.BUSY.equals(why)) break;
        }
        return NoticeBasis.of(first);
    }

    private static String precheck(BidPrepAttach a) {
        if (!"CHECKED".equals(a.getPiiState())) return NoticeBasis.PII_UNCHECKED;
        if (!EXTS.contains(a.getExtCd())) return NoticeBasis.UNSUPPORTED;
        if (a.getSizeBytes() > PrepAttachService.MAX_FILE_BYTES) return NoticeBasis.TOO_LARGE;
        return null;
    }

    private NoticeBasis parseCached(BidPrepAttach a, boolean skipScoring, long deadline) {
        final String key = a.getAttachId() + ":" + a.getSha256() + ":" + (skipScoring ? 1 : 0);
        synchronized (cache) {
            Entry hit = cache.get(key);
            if (hit != null) {
                if (hit.expiresNanos == 0 || System.nanoTime() - hit.expiresNanos < 0) return hit.value;
                cache.remove(key);
            }
        }
        if (!gate.tryAcquire()) return NoticeBasis.of(NoticeBasis.BUSY);      // 파일을 읽기 전에 — 병렬 요청이 메모리를 쌓지 못하게
        long left = deadline - System.nanoTime();
        if (left <= 0) {
            gate.release();
            return NoticeBasis.of(NoticeBasis.TIMEOUT);
        }
        Future<Loaded> f;
        final AtomicBoolean claimed = new AtomicBoolean(false);   // 자리를 푸는 쪽을 하나로 — 일꾼이 시작했으면 일꾼, 시작 전에 취소했으면 요청 쪽
        try {
            f = pool.submit(() -> {
                if (!claimed.compareAndSet(false, true)) return null;   // 시작 전에 취소됨 — 요청 쪽이 자리를 풀었다
                try {
                    return load(a, skipScoring, deadline);
                } finally {
                    gate.release();                                   // 일꾼이 끝나야 풀린다
                }
            });
        } catch (RejectedExecutionException e) {
            gate.release();
            return NoticeBasis.of(NoticeBasis.ERROR);
        }
        Loaded got;
        try {
            got = f.get(left, TimeUnit.NANOSECONDS);
            if (got == null) got = new Loaded(NoticeBasis.of(NoticeBasis.ERROR), false);
        } catch (TimeoutException e) {
            f.cancel(true);
            if (claimed.compareAndSet(false, true)) gate.release();   // 일꾼이 아직 시작 못 했다 — 자리를 여기서 돌려준다(Low-1)
            got = new Loaded(NoticeBasis.of(NoticeBasis.TIMEOUT), true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            f.cancel(true);
            if (claimed.compareAndSet(false, true)) gate.release();
            got = new Loaded(NoticeBasis.of(NoticeBasis.TIMEOUT), true);
        } catch (ExecutionException e) {
            got = new Loaded(NoticeBasis.of(NoticeBasis.UNREADABLE), false);
        }
        NoticeBasis nb = got.nb;
        if (NoticeBasis.TIMEOUT.equals(nb.getStatus())) {            // 같은 파일을 누를 때마다 다시 파지 않게 10분 기억(security 중-1)
            put(key, nb, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMemoryMs));
        } else if (got.cacheable) {                                  // 디스크 문제(없음·해시 불일치)는 기억하지 않는다 — 고치면 바로 읽힌다
            put(key, nb, 0L);
        }
        return nb;
    }

    /** 일꾼의 결과 + 기억해도 되는가. */
    private static final class Loaded {
        final NoticeBasis nb;
        final boolean cacheable;

        Loaded(NoticeBasis nb, boolean cacheable) {
            this.nb = nb;
            this.cacheable = cacheable;
        }
    }

    private void put(String key, NoticeBasis nb, long expiresNanos) {
        synchronized (cache) {
            cache.put(key, new Entry(nb, expiresNanos));
        }
    }

    /** 일꾼에서 돈다 — 파일 읽기·해시 대조·글 뽑기·갈래 고르기. */
    private Loaded load(BidPrepAttach a, boolean skipScoring, long deadline) {
        Path path = pathOf(a.getStoreKey());
        byte[] bytes;
        try {
            if (path == null || !Files.isRegularFile(path)) return new Loaded(NoticeBasis.of(NoticeBasis.FILE_MISSING), false);
            if (Files.size(path) > PrepAttachService.MAX_FILE_BYTES) return new Loaded(NoticeBasis.of(NoticeBasis.TOO_LARGE), false);
            bytes = Files.readAllBytes(path);
        } catch (IOException e) {
            LOG.warn("notice basis read failed id={}", a.getAttachId());
            return new Loaded(NoticeBasis.of(NoticeBasis.UNREADABLE), false);
        }
        if (a.getSha256() == null || !a.getSha256().equals(sha256(bytes))) {
            LOG.warn("notice basis hash mismatch id={}", a.getAttachId());
            return new Loaded(NoticeBasis.of(NoticeBasis.UNREADABLE), false);
        }
        return new Loaded(parse(a, bytes, skipScoring, deadline), true);
    }

    static NoticeBasis parse(BidPrepAttach a, byte[] data, boolean skipScoring, long deadline) {
        NoticeText.Result t = NoticeText.extract(a.getExtCd(), data, deadline);
        if (!NoticeText.OK.equals(t.getStatus())) return NoticeBasis.of(t.getStatus());   // 코드 이름이 같다
        List<String> rows = skipScoring ? Collections.<String>emptyList() : scoringRows(a.getExtCd(), data);
        NoticePicker.Picked pk = NoticePicker.pick(t.getLines(), rows, skipScoring, deadline);
        if (pk == null) return NoticeBasis.of(NoticeBasis.TIMEOUT);
        if (pk.lines.isEmpty()) return NoticeBasis.of(NoticeBasis.NOTHING_FOUND);
        return NoticeBasis.found(a.getAttachId(), safeName(a.getOrigName()), a.getTaskCd(), pk);
    }

    /** ScoringTable 행 → "칸 | 칸 | 칸"(칸 100자). hwpx·pdf 만 — docx 는 키워드 줄로 대신한다. */
    static List<String> scoringRows(String ext, byte[] data) {
        ScoringTable.Result r = ScoringTable.extract(ext, data);   // 이미 일꾼 안(한 번에 하나)
        List<String> out = new ArrayList<String>();
        if (r == null || r.getRows() == null) return out;
        for (List<String> row : r.getRows()) {
            StringBuilder sb = new StringBuilder();
            for (String c : row) {
                String v = NoticeText.tidy(c == null ? "" : c);
                if (v.isEmpty()) continue;
                if (sb.length() > 0) sb.append(" | ");
                sb.append(NoticeText.cut(v, 100));
            }
            if (sb.length() > 0) out.add(NoticeText.cut(sb.toString(), NoticeText.MAX_LINE));
        }
        return out;
    }

    /** 화면 표시용 — 개인정보 모양이 있으면 null(화면은 '공고 파일'로). 이 사용자는 이미 첨부 목록에서 이름을 본다. */
    static String safeName(String name) {
        if (name == null) return null;
        String v = NoticeText.tidy(name);
        if (v.isEmpty()) return null;
        try {
            if (!Pii.scanExternal(v).isEmpty()) return null;
        } catch (Pii.ScanTimeoutException e) {
            return null;
        }
        return NoticeText.cut(v, MAX_NAME);
    }

    private Path pathOf(String key) {
        if (key == null || !STORE_KEY.matcher(key).matches()) return null;
        Path root = Paths.get(props.getPrepAttachDir()).toAbsolutePath().normalize();
        Path p = root.resolve(key).normalize();
        return root.equals(p.getParent()) ? p : null;
    }

    private static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
