package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrepAttach;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepIn;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.NoticeText;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.ArrayList;
import java.util.Arrays;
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

/**
 * 제출서류 '공고에서 가져오기'(NEXT 133 2차, 사용자 12-01~02). 공고(NOTICE) 첨부만 읽는다 — 유효한 것 중 최근 것부터 많아야 3개, 처음으로 서류가 나온 파일 1개를 쓴다.
 * 12-12 변경: 화면이 열릴 때 자동으로 전부 넣던 것을 없앴다 — 후보 보기(GET, 저장 없음) → 고른 것만 반영(POST trigger SELECTED, 번호만 받는다). AUTO 는 받아도 읽지도 넣지도 않는다(감사만).
 * 순서: ①열람 404 ②활성 담당자 403 ③상태 409(guardWrite) → 입력 400 → [AUTO 는 여기서 끝] → 파일 읽기(서버 전체 한 번에 1건, 못 잡으면 409 BUSY,
 * 15초 상한) → PrepSubmitDocService.applyImport(건 잠금 · base_run_id 재확인 409 STALE_IMPORT · 읽은 결과 대조 · 저장 직전 개인정보 재검사 · 같은 이름 건너뜀 · 한도 409 · 저장 · 이력 · 감사 한 트랜잭션).
 * 파일을 읽는 동안 DB 트랜잭션·건 잠금을 잡지 않는다. 결과는 첨부 번호+해시로 50건 기억(첨부는 바뀌지 않는다) — 기억한 결과는 복사해서 쓴다. 로그에 파일 이름·본문을 싣지 않는다.
 * hwp 는 읽지 않는다(사용자 결정: hwp 는 올리지 않는다, security 12-01) — 개인정보 검사(PII_STATE=CHECKED)를 지난 hwpx·docx·pdf 만 연다.
 */
@Service
public class PrepSubmitImportService {

    static final String NOTICE = "NOTICE";
    /** AUTO = 받아도 아무것도 하지 않는다(옛 화면 호환). MANUAL(전부 가져오기)은 없앴다(12-12) — 옛 기록(083)의 AUTO·MANUAL 값은 그대로 읽는다. */
    static final String AUTO = "AUTO", SELECTED = "SELECTED";
    static final String OK = "OK", NO_NOTICE = "NO_NOTICE", PII_UNCHECKED = "PII_UNCHECKED",
            NO_TEXT_PDF = "NO_TEXT_PDF", NO_SECTION = "NO_SECTION", READ_FAILED = "READ_FAILED";
    /** 후보 보기 응답의 status. */
    static final String ST_READY = "READY", ST_READING = "READING", ST_NONE = "NONE", ST_FAILED = "FAILED";
    static final int MAX_FILES = 3;
    static final long PARSE_MS = 15_000L;
    static final double MIN_HANGUL = 0.15;   // pdf 의 한글 음절 ÷ 보이는 글자가 이 값 미만이면 '글자 없는 PDF'(Type3 글꼴·스캔)
    private static final Set<String> EXTS = new HashSet<>(Arrays.asList("hwpx", "docx", "pdf"));

    /** 읽은 결과. skip = AUTO 인데 필요 없어 읽지 않음. 기억장치에 든 것은 고치지 않는다 — 꺼낼 때 copy(). */
    static final class Outcome {
        final String result;
        final Long attachId;
        final SubmitDocRules.Parsed parsed;
        final boolean skip;
        final boolean cacheable;
        int tried;

        Outcome(String result, Long attachId, SubmitDocRules.Parsed parsed, boolean skip, boolean cacheable) {
            this.result = result;
            this.attachId = attachId;
            this.parsed = parsed;
            this.skip = skip;
            this.cacheable = cacheable;
        }

        static Outcome skip() {
            return new Outcome(null, null, null, true, false);
        }

        /** 얕은 복사 — parsed 는 읽기 전용으로만 쓴다(저장 직전 검사도 새 목록을 만든다). tried 같은 칸은 복사본에서만 고친다. */
        Outcome copy() {
            Outcome o = new Outcome(result, attachId, parsed, skip, cacheable);
            o.tried = tried;
            return o;
        }
    }

    private final PrepSubmitDocService docs;
    private final PrepMapper mapper;
    private final PrepAttachService attach;
    private final ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "submit-import");
        t.setDaemon(true);
        return t;
    });
    private final Semaphore gate = new Semaphore(1);
    private final Map<String, Outcome> cache = new LinkedHashMap<String, Outcome>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Outcome> e) {
            return size() > 50;
        }
    };
    private final Map<String, Pre> pre = new LinkedHashMap<String, Pre>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Pre> e) {
            return size() > 200;
        }
    };
    private volatile boolean prefetchAsync = true;
    private long parseMs = PARSE_MS;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(PrepSubmitImportService.class);

    public PrepSubmitImportService(PrepSubmitDocService docs, PrepMapper mapper, PrepAttachService attach) {
        this.docs = docs;
        this.mapper = mapper;
        this.attach = attach;
        docs.candInfo(this::candInfoOf);
    }

    /**
     * 목록의 import 블록용 — 미리 읽은 후보의 상태·수(cand_status·cand_count). 파일을 읽지 않고 잠그지 않는다. 미리 읽은 결과가 없거나 공고가 바뀌었으면 NONE·0
     * (보기를 누르면 그 자리에서 읽는다). 수는 개인정보 재검사(screen)를 지난 후보 수.
     */
    Object[] candInfoOf(String bid, Long noticeMax) {
        Pre p = preGet(bid);
        if (noticeMax == null || p == null) {
            return new Object[]{ST_NONE, 0};
        }
        if (ST_READING.equals(p.state)) {
            return new Object[]{ST_READING, 0};
        }
        if (p.oc == null || p.noticeMax == null || !p.noticeMax.equals(noticeMax)) {
            return new Object[]{ST_NONE, 0};
        }
        if (READ_FAILED.equals(p.oc.result)) {
            return new Object[]{ST_FAILED, 0};
        }
        int n = !OK.equals(p.oc.result) || p.oc.parsed == null ? 0
                : SubmitDocRules.screen(p.oc.parsed, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1_000L)).docs.size();
        return new Object[]{ST_READY, n};
    }

    void parseMs(long ms) {
        this.parseMs = ms;   // 시험용
    }

    Semaphore gate() {
        return gate;   // 시험용 — 잡아 두면 409 BUSY
    }

    public Map<String, Object> runImport(SysUser me, Actor actor, String bid, PrepIn.DocImport in, BoardUiIds.Ui ui) {
        docs.guardWrite(me, bid);
        if (in == null) {
            throw PrepSubmitDocService.bad("요청 내용이 비어 있습니다.");
        }
        String trigger = in.getTrigger() == null ? "" : in.getTrigger().trim();
        if (!AUTO.equals(trigger) && !SELECTED.equals(trigger)) {
            throw PrepSubmitDocService.bad("가져오기 방식(trigger)은 SELECTED 입니다.");
        }
        long baseRun = baseRun(in.getBaseRunId());
        List<BidPrepAttach> cands = noticeCandidates(mapper.selectAttachList(bid));
        Long noticeMax = cands.isEmpty() ? null : cands.get(0).getAttachId();
        if (AUTO.equals(trigger)) {   // A2 — 읽지도 넣지도 않는다(옛 화면 호환, 감사만)
            return docs.applyImport(me, actor, bid, trigger, baseRun, noticeMax, Outcome.skip(), null, ui);
        }
        Selection sel = Selection.parse(in);   // 400 — 파일을 읽기 전에 끝낸다
        Outcome oc = cands.isEmpty() ? new Outcome(NO_NOTICE, null, null, false, false) : outcomeFor(bid, cands);
        return docs.applyImport(me, actor, bid, trigger, baseRun, noticeMax, oc, sel, ui);
    }

    /**
     * 후보 보기 — 저장 없음. 열람 404 → 담당 403 → 상태 409(guardWrite) → 결재 잠금 409 LEAD_LOCKED(security C1) → 미리 읽어 둔 결과.
     * 미리 읽는 중이면 status=READING(파일을 읽지 않고 바로 돌려준다). 미리 읽은 결과가 없거나 공고가 바뀌었으면 그 자리에서 읽는다(BUSY 409·15초 상한).
     * status: READY(후보를 돌려줌 — 결과 코드는 result) · READING · NONE(공고 없음) · FAILED(읽지 못함).
     */
    public Map<String, Object> candidates(SysUser me, String bid) {
        docs.guardWrite(me, bid);
        docs.requireNotLeadLocked(bid);
        List<BidPrepAttach> cands = noticeCandidates(mapper.selectAttachList(bid));
        if (cands.isEmpty()) {
            return docs.candidateView(bid, new Outcome(NO_NOTICE, null, null, false, false), ST_NONE);
        }
        Pre p = preGet(bid);
        if (p != null && ST_READING.equals(p.state)) {
            return docs.candidateView(bid, new Outcome(null, null, null, false, false), ST_READING);
        }
        Outcome oc = outcomeFor(bid, cands);
        return docs.candidateView(bid, oc, READ_FAILED.equals(oc.result) ? ST_FAILED : ST_READY);
    }

    // ── 미리 읽기(12-12 — 공고를 올릴 때 서버가 후보를 읽어 둔다. 목록에는 넣지 않는다) ──

    /** 건마다 마지막으로 미리 읽은 결과. 저장 장소는 서버 메모리(최근 200건) — 재기동·다른 서버에서는 비어 있고, 그때는 보기·반영 때 그 자리에서 읽는다. */
    static final class Pre {
        final String state;
        final Long noticeMax;   // 읽을 때 본 가장 새 공고 첨부 번호 — 바뀌었으면 쓰지 않는다
        final Outcome oc;

        Pre(String state, Long noticeMax, Outcome oc) {
            this.state = state;
            this.noticeMax = noticeMax;
            this.oc = oc;
        }
    }

    private Pre preGet(String bid) {
        synchronized (pre) {
            return pre.get(bid);
        }
    }

    private void prePut(String bid, Pre p) {
        synchronized (pre) {
            if (p == null) pre.remove(bid);
            else pre.put(bid, p);
        }
    }

    /** 미리 읽은 결과가 지금 공고와 맞으면 그것(복사), 아니면 그 자리에서 읽고 기억한다. 미리 읽는 중이면 읽는 자리가 차 있어 409 BUSY. */
    private Outcome outcomeFor(String bid, List<BidPrepAttach> cands) {
        Pre p = preGet(bid);
        if (p != null && ST_READY.equals(p.state) && p.oc != null && p.noticeMax != null && p.noticeMax.equals(cands.get(0).getAttachId())
                && (p.oc.attachId == null || containsAttach(cands, p.oc.attachId))) {
            return p.oc.copy();
        }
        Outcome oc = read(cands);
        if (oc.cacheable) {
            prePut(bid, new Pre(ST_READY, cands.get(0).getAttachId(), oc.copy()));
        }
        return oc;
    }

    private static boolean containsAttach(List<BidPrepAttach> cands, Long id) {
        for (BidPrepAttach a : cands) {
            if (a.getAttachId().equals(id)) return true;
        }
        return false;
    }

    /** 시험용 — true(기본)면 미리 읽기를 읽기 전용 스레드에서, false 면 부른 스레드에서 끝낸다. */
    void prefetchAsync(boolean async) {
        this.prefetchAsync = async;
    }

    /** 시험용 — 미리 읽은 결과를 비운다. */
    void prefetchClear() {
        synchronized (pre) {
            pre.clear();
        }
    }

    /** 공고(NOTICE)가 저장되고 개인정보 검사를 통과한 뒤(커밋 뒤) 호출 — 올리기 응답을 막지 않는다. 실패해도 올리기는 이미 끝났다(로그에 예외 종류만). */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNoticeStored(NoticeStored e) {
        try {
            prefetch(e.getBidCaseId());
        } catch (RuntimeException ex) {
            LOG.warn("제출서류 후보 미리 읽기 시작 실패: cause={}", ex.getClass().getSimpleName());
        }
    }

    /**
     * 그 건의 공고를 읽어 후보를 기억한다. 읽는 자리(gate)를 못 잡으면 건너뛴다(보기 때 그 자리에서 읽는다). 읽는 동안 status=READING.
     * 15초 상한·읽기 규칙(PII 검사 통과 파일만, 최근 3개)은 보기 때 읽는 것과 같다.
     */
    void prefetch(String bid) {
        if (!gate.tryAcquire()) {
            return;
        }
        prePut(bid, new Pre(ST_READING, null, null));
        Runnable job = () -> {
            Pre done = null;
            try {
                List<BidPrepAttach> cands = noticeCandidates(mapper.selectAttachList(bid));
                if (!cands.isEmpty()) {
                    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(parseMs);
                    Outcome oc = readAll(cands, deadline);
                    if (oc.cacheable) {
                        done = new Pre(ST_READY, cands.get(0).getAttachId(), oc);
                    }
                }
            } catch (RuntimeException ex) {
                LOG.warn("제출서류 후보 미리 읽기 실패: cause={}", ex.getClass().getSimpleName());
            } finally {
                prePut(bid, done);   // 못 읽었으면 비운다 — 보기 때 다시 읽는다
                gate.release();
            }
        };
        if (!prefetchAsync) {
            job.run();
            return;
        }
        try {
            pool.submit(job);
        } catch (RejectedExecutionException e) {
            prePut(bid, null);
            gate.release();
        }
    }

    /** 반영 요청 본문 — 번호만 받는다(이름은 받지 않는다, 모르는 키는 DTO 가 무시). 값·내부 정보를 오류 문구에 싣지 않는다. */
    static final class Selection {
        private static final java.util.regex.Pattern LIST_KEY = java.util.regex.Pattern.compile("[0-9a-f]{16}");
        final long attachId;
        final String listKey;
        final List<Integer> nos;

        private Selection(long a, String k, List<Integer> n) {
            attachId = a;
            listKey = k;
            nos = n;
        }

        static Selection parse(PrepIn.DocImport in) {
            Object a = in.getAttachId();
            if (!((a instanceof Integer || a instanceof Long) && ((Number) a).longValue() >= 1)) throw badSel();
            String k = in.getListKey() == null ? "" : in.getListKey().trim();
            if (!LIST_KEY.matcher(k).matches()) throw badSel();   // C3 — 16자리 소문자 16진수만
            List<Object> raw = in.getCandidates();
            if (raw == null || raw.isEmpty() || raw.size() > PrepSubmitDocService.MAX_ROWS) throw badSel();
            Set<Integer> seen = new java.util.LinkedHashSet<>();
            for (Object o : raw) {
                if (!(o instanceof Integer) || (Integer) o < 0 || (Integer) o > 999 || !seen.add((Integer) o)) throw badSel();
            }
            return new Selection(((Number) a).longValue(), k, new ArrayList<>(seen));
        }

        private static ApiException badSel() {
            return PrepSubmitDocService.bad("반영할 서류를 다시 고른 뒤 눌러 주세요.");
        }
    }

    /** 유효한 NOTICE — 최근(번호 큰) 것부터. */
    static List<BidPrepAttach> noticeCandidates(List<BidPrepAttach> all) {
        List<BidPrepAttach> out = new ArrayList<>();
        if (all != null) {
            for (BidPrepAttach a : all) {
                if (a.getValidYn() == 1 && NOTICE.equals(a.getTaskCd())) out.add(a);
            }
        }
        out.sort((x, y) -> Long.compare(y.getAttachId(), x.getAttachId()));
        return out;
    }

    private Outcome read(List<BidPrepAttach> cands) {
        if (!gate.tryAcquire()) throw busy();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(parseMs);
        AtomicBoolean claimed = new AtomicBoolean(false);
        Future<Outcome> f;
        try {
            f = pool.submit(() -> {
                if (!claimed.compareAndSet(false, true)) return null;
                try {
                    return readAll(cands, deadline);
                } finally {
                    gate.release();
                }
            });
        } catch (RejectedExecutionException e) {
            gate.release();
            throw busy();
        }
        try {
            Outcome o = f.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            return o == null ? new Outcome(READ_FAILED, cands.get(0).getAttachId(), null, false, false) : o;
        } catch (TimeoutException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            f.cancel(true);
            if (claimed.compareAndSet(false, true)) gate.release();
            Outcome o = new Outcome(READ_FAILED, cands.get(0).getAttachId(), null, false, false);
            o.tried = 1;
            return o;
        } catch (ExecutionException e) {
            return new Outcome(READ_FAILED, cands.get(0).getAttachId(), null, false, false);
        }
    }

    private Outcome readAll(List<BidPrepAttach> cands, long dl) {
        Outcome first = null;
        int tried = 0;
        for (BidPrepAttach a : cands) {
            if (tried >= MAX_FILES) break;
            tried++;
            Outcome o = readOne(a, dl);   // 항상 새 복사본 — 기억장치의 것을 고치지 않는다
            if (OK.equals(o.result)) {
                o.tried = tried;
                return o;
            }
            if (first == null) first = o;
            if (System.nanoTime() - dl > 0) break;
        }
        first.tried = tried;
        return first;
    }

    private Outcome readOne(BidPrepAttach a, long dl) {
        String ext = a.getExtCd() == null ? "" : a.getExtCd();
        Long id = a.getAttachId();
        if (!EXTS.contains(ext) || a.getSizeBytes() > PrepAttachService.MAX_FILE_BYTES) return new Outcome(READ_FAILED, id, null, false, true);
        if (!"CHECKED".equals(a.getPiiState())) return new Outcome(PII_UNCHECKED, id, null, false, true);   // 검사 못 한 파일은 열지도 않는다
        String key = id + ":" + a.getSha256();
        synchronized (cache) {
            Outcome hit = cache.get(key);
            if (hit != null) return hit.copy();
        }
        byte[] data = attach.readVerified(a);   // 없음·해시 불일치면 null(기억하지 않음 — 고치면 바로 읽힌다)
        if (data == null) return new Outcome(READ_FAILED, id, null, false, false);
        Outcome o = parse(ext, data, id, dl);
        if (o.cacheable) {
            synchronized (cache) {
                cache.put(key, o);
            }
            return o.copy();
        }
        return o;
    }

    static Outcome parse(String ext, byte[] data, Long id, long dl) {
        NoticeText.Result r = NoticeText.extractParagraphs(ext, data, dl);
        String st = r.getStatus();
        if (NoticeText.SCANNED.equals(st)) return new Outcome(NO_TEXT_PDF, id, null, false, true);
        if (NoticeText.TIMEOUT.equals(st)) return new Outcome(READ_FAILED, id, null, false, false);
        if (!NoticeText.OK.equals(st)) return new Outcome(READ_FAILED, id, null, false, true);
        if ("pdf".equals(ext) && r.getHangulRatio() >= 0 && r.getHangulRatio() < MIN_HANGUL) return new Outcome(NO_TEXT_PDF, id, null, false, true);
        List<SubmitDocRules.Line> lines = new ArrayList<>(r.getLines().size());
        for (int i = 0; i < r.getLines().size(); i++) {
            lines.add(new SubmitDocRules.Line(r.getLines().get(i), i < r.getPages().size() ? r.getPages().get(i) : 0));
        }
        try {
            SubmitDocRules.Parsed p = SubmitDocRules.parse(lines, dl);
            return p.found && p.live() > 0 ? new Outcome(OK, id, p, false, true) : new Outcome(NO_SECTION, id, p, false, true);
        } catch (SubmitDocRules.Late e) {
            return new Outcome(READ_FAILED, id, null, false, false);
        }
    }

    private static long baseRun(Object raw) {
        if (raw instanceof Integer || raw instanceof Long) {
            long v = ((Number) raw).longValue();
            if (v >= 0) return v;
        }
        throw PrepSubmitDocService.bad("화면이 본 가져오기 번호(base_run_id)가 필요합니다. 새로 고친 뒤 다시 시도하세요.");
    }

    private static ApiException busy() {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", "BUSY");
        d.put("message", "다른 공고 가져오기가 진행 중입니다. 잠시 뒤 다시 누르세요.");
        return ApiException.withDetail(409, d);
    }
}
