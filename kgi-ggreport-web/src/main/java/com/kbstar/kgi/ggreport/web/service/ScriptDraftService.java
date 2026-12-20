package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.llm.LlmCallException;
import com.kbstar.kgi.ggreport.web.llm.LlmException;
import com.kbstar.kgi.ggreport.web.llm.LlmModelUnavailableException;
import com.kbstar.kgi.ggreport.web.llm.LlmRequest;
import com.kbstar.kgi.ggreport.web.llm.LlmResponse;
import com.kbstar.kgi.ggreport.web.llm.OllamaGuard;
import com.kbstar.kgi.ggreport.web.llm.OllamaLlmClient;
import com.kbstar.kgi.ggreport.web.llm.OllamaProperties;
import com.kbstar.kgi.ggreport.web.support.Pii;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 발표 대본 '보고 전 사전 설명'·'기대효과' 2칸 AI 초안(NEXT 129 ⑤, 이 PC 시범, 사용자 11-26 A-1). 저장하지 않는다.
 * 순서: prepare(404 → 403 비담당 → 409 상태 → 503 꺼짐 → 근거 읽기) → reserve(동시 1건·사번별 쿨다운) → [컨트롤러가 보내기 전 감사] → call → release.
 * 사용 범위 = BoardAccess.canViewCase(그 건 활성 담당 영업 ∪ 활성 영업부장) ∧ TASK_STATES(사용자 A-4). ⚠️ 사번은 X-Emp-No 자기신고 — 업무 규칙이지 사칭 방지가 아니다.
 * 근거 없는 칸은 묻지 않고 비운다. 응답의 숫자가 그 칸의 허용 숫자 집합에 없으면 그 칸을 비운다(가짜 값 차단). 개인정보 패턴이 나오면 비운다.
 * 칸 맨 앞의 인사·호칭은 떼어 낸다(규칙 9를 어긴 실측, 사용자 11-30 ⓐ). intro 의 기간 표현 연도가 공고의 약정·지정·계약 기간 시작·끝 연도와 다르면 PERIOD_MISMATCH 로 비운다(11-30 ⓑ).
 * LLM 실패(LlmException 외 RuntimeException 포함)는 예외가 아니라 200 EMPTY + 사유 코드. 트랜잭션 없음 — 입력은 ScriptDraftBasisReader 의 읽기 전용 트랜잭션에서 읽고, 끝난 뒤 LLM 을 부른다.
 * <p>한계(숫자 검사): 출력은 NFKC 로 정규화한 뒤 아라비아 숫자만 허용 집합과 대조한다. 한글 수사·단위("삼억", "이십 퍼센트")나 단위를 바꿔 쓴 표현
 * ("1억"→"10,000만")은 이 검사로 못 잡는다 — 사람이 확인하는 초안이라는 전제(화면 문구)에 기댄다.
 */
@Service
public class ScriptDraftService {

    private static final Logger LOG = LoggerFactory.getLogger(ScriptDraftService.class);
    public static final List<String> FIELDS = Collections.unmodifiableList(Arrays.asList("intro", "effect"));
    static final int MAX_LINES = 12;
    static final int MAX_LINE = 300;
    static final int MAX_TOTAL = 1000;
    private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]+)?");
    /** 문장 끝 — 한글·닫는 괄호·따옴표 뒤의 . ! ? 다음 공백. "2027. 1. 1." 같은 날짜(숫자 뒤 점)는 나누지 않는다. */
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[가-힣)\\]」』\"'”’][.!?])\\s+");
    /** 숫자와 단위 사이 공백 — "2028 년" → "2028년"(qwen 실측). 공백만 지운다 — NUMBER_UNIT 이 공백을 이미 허용하므로 숫자 검사 결과는 같다.
     *  뜻이 갈리는 단위(회·위·등급)는 넣지 않는다. */
    private static final Pattern NUM_SPACE_UNIT = Pattern.compile(
            "([0-9]) (%p|%|개월|억원|만원|천원|억|년|월|일|원|점|명|개|곳|건|배)");
    /** 숫자 + 바로 뒤 단위(공고 숫자는 (숫자, 단위) 쌍으로만 옮길 수 있다 — security 중-3). 긴 단위가 앞. */
    private static final Pattern NUMBER_UNIT = Pattern.compile(
            "([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]+)?) ?(%p|%|퍼센트|개월|억원|억|만원|천원|원|점|년|월|일|개|명|곳|건|회|배|위|등급)?");
    /** 2027. 1. 1. / 2030.12 / 2030-12-31 — 1900·2000년대 연도로 시작하는 날짜만(소수 '1234.5' 와 구분). */
    private static final Pattern DATE = Pattern.compile("((?:19|20)[0-9]{2}) ?[.\\-/] ?([0-9]{1,2})(?: ?[.\\-/] ?([0-9]{1,2}))?");
    /** 칸 맨 앞 인사 — "안녕하십니까." 등. 줄(문장) 시작에서만. */
    private static final Pattern GREET_HELLO = Pattern.compile("^(?:안녕하십니까|안녕하세요|안녕하셨습니까)[\\s.!?,]*");
    /** "존경하는 이사회 여러분," "존경하는 이사님 여러분께" — '존경하는'으로 시작하고 두 낱말 안에 호칭이 와야 한다. */
    private static final Pattern GREET_CALL = Pattern.compile(
            "^존경하(?:는|옵는)\\s*(?:[가-힣]{1,8}\\s*){0,2}(?:여러분|이사님|위원님|이사장님|의장님)들?(?:께서|께)?(?=[\\s,!.]|$)[\\s,!.]*");
    /** '존경하는' 없는 호칭 — 쉼표·느낌표가 바로 따라올 때만("이사회 여러분의 판단" 같은 본문은 남긴다). */
    private static final Pattern GREET_CALL_BARE = Pattern.compile(
            "^(?:이사회|이사님들?|위원님들?)\\s*(?:위원\\s*)?여러분(?:께)?\\s*[,!][\\s,!]*");
    /** 호칭을 뗀 나머지가 이것뿐이면 그 문장도 인사다 — "존경하는 이사님 여러분께 말씀드립니다." */
    private static final Pattern GREET_TAIL = Pattern.compile(
            "^(?:말씀|보고|인사)(?:을|를)?\\s*(?:드립니다|드리겠습니다|올립니다|올리겠습니다)[.!]?$");
    /** 공고 줄에서 기간을 찾을 줄의 표지. */
    private static final Pattern PERIOD_KEY = Pattern.compile("(?:약정|지정|계약|금고|운영)\\s*기간");
    /** 연도 범위 — "2028. 1. 1. ~ 2032. 12. 31." "2028년 1월 1일부터 2032년 12월 31일까지" "2028~2032".
     *  사이에 다른 4자리 연도가 끼면 범위로 보지 않는다("2026년 공고 … 2028년부터 2032년까지" → 2028~2032 만).
     *  ASCII '-' 는 날짜 구분자와 겹쳐 범위 기호로 쓰지 않는다. 끝 연도 뒤가 수량 단위면 연도가 아니다("1950~2000명"). */
    private static final Pattern YEAR_RANGE = Pattern.compile(
            "(?<![0-9,.])((?:19|20)[0-9]{2})(?![0-9])\\s*(?:년|[.\\-/])?"
            + "(?:(?!(?:19|20)[0-9]{2})[^~∼〜\\n]){0,15}?\\s*(?:~|∼|〜|–|—|부터)\\s*"
            + "((?:19|20)[0-9]{2})(?![0-9]|\\s*(?:명|원|억|만|천|개|%|점|건|곳|배|회))");
    /** 한쪽 끝만 쓴 기간 — 같은 문장에 PERIOD_CUE 가 있을 때만 본다. */
    private static final Pattern YEAR_FROM = Pattern.compile("(?<![0-9,.])((?:19|20)[0-9]{2})년(?:\\s*[0-9]{1,2}월)?(?:\\s*[0-9]{1,2}일)?\\s*부터");
    private static final Pattern YEAR_UNTIL = Pattern.compile("(?<![0-9,.])((?:19|20)[0-9]{2})년(?:\\s*[0-9]{1,2}월)?(?:\\s*[0-9]{1,2}일)?\\s*까지");
    /** '단기간'·'장기간' 의 '기간' 은 기간 낱말로 보지 않는다. */
    private static final Pattern PERIOD_CUE = Pattern.compile("(?<![단장])기간|[0-9]개월|[0-9]년\\s*(?:간|동안)");
    /** 내부 자료 속 단독 연도(수량 단위가 붙은 숫자는 제외). */
    private static final Pattern YEAR_ANY = Pattern.compile(
            "(?<![0-9,.])((?:19|20)[0-9]{2})(?![0-9]|\\s*(?:명|원|억|만|천|개|%|점|건|곳|배|회))");
    static final int CTX_DEFAULT = 4096;         // num-ctx 미설정 시 보수적으로 가정(Ollama 기본 창은 버전마다 다르다 — 이 PC 값 미확인)
    static final int OUT_RESERVE = 900;           // 출력 2칸×400자 ≈ 500토큰 + JSON·여유
    static final double TOKENS_PER_CHAR = 0.75;   // 한글 실측 0.63 에 여유

    public static final class Plan {
        final ScriptDraftBasisReader.Basis basis;
        final Set<String> ask;
        final ScriptDraftPrompt.Facts facts;   // ask 가 비면 null
        final String prompt;
        /** 공고 줄을 다 덜어 내도 창을 넘는다 — LLM 을 부르지 않는다(security 하-5). */
        boolean tooLong;
        /** 화면이 고른 모델(허용 목록 문자열). null = 설정 기본 모델. */
        String model;

        Plan(ScriptDraftBasisReader.Basis basis, Set<String> ask, ScriptDraftPrompt.Facts facts, String prompt) {
            this.basis = basis;
            this.ask = ask;
            this.facts = facts;
            this.prompt = prompt;
        }

        public boolean isEmpty() { return ask.isEmpty(); }
        public boolean isTooLong() { return tooLong; }
        public String getModel() { return model; }
        public ScriptDraftBasisReader.Basis getBasis() { return basis; }

        /** 공고 파일의 줄이 프롬프트에 실리면 그 첨부 번호 — 보내기 전 BID_PREP_ACT SCRIPT_AI_NOTICE 대상. 요약서 배점만이면 null. */
        public Long noticeAttachSent() {
            return facts != null && !facts.notice.isEmpty() && basis.noticeFileLines > 0 ? basis.noticeAttachId : null;
        }

        /** 확정 이사회 자료의 숫자가 프롬프트에 실리는가 — 보내기 전 BOARD_MATERIAL_ACT 대상(security 하-3). */
        public boolean sendsConfirmedBoard() {
            return facts != null && facts.boardSent && basis.boardConfirmed && basis.boardId != null;
        }
    }

    public static final class Result {
        final String state;
        final String reason;
        final Map<String, String> fields;
        final Map<String, String> emptyReasons;
        final Plan plan;
        final String model;
        final long ms;
        final boolean llmCalled;

        Result(String state, String reason, Map<String, String> fields, Map<String, String> emptyReasons,
               Plan plan, String model, long ms, boolean llmCalled) {
            this.state = state;
            this.reason = reason;
            this.fields = fields;
            this.emptyReasons = emptyReasons;
            this.plan = plan;
            this.model = model;
            this.ms = ms;
            this.llmCalled = llmCalled;
        }

        public String getState() { return state; }
        public String getReason() { return reason; }
        public long getMs() { return ms; }
        /** LLM 에 실제로 보냈는가 — 접근 이력 DETAIL 의 llm=Y|N 용(BUSY·자리 못 잡음·BASIS_CHANGED 는 N). */
        public boolean isLlmCalled() { return llmCalled; }

        /** BID_PREP_ACT 결과 — 답을 받았으면 OK(일부 칸이 비어도), 부르지 않았으면 BLOCKED, 호출 실패는 ERROR. */
        public String outcome() {
            if ("OK".equals(state) || "ALL_BLANKED".equals(reason)) return "OK";
            if ("NO_BASIS".equals(reason) || "BUSY".equals(reason) || "COOLDOWN".equals(reason) || "TOO_LONG".equals(reason)) return "BLOCKED";
            return "ERROR";
        }

        /** 확정 전 자료 기준인가 — 프롬프트에 실은 자료 중 확정 아닌 것이 있으면 true(사용자 A-2, 화면 표시용). */
        public boolean draftBasis() {
            ScriptDraftPrompt.Facts f = plan.facts;
            ScriptDraftBasisReader.Basis b = plan.basis;
            return f != null && ((f.boardSent && !b.boardConfirmed) || (f.summarySent && !b.summaryConfirmed));
        }

        public Map<String, Object> toMap() {
            ScriptDraftPrompt.Facts f = plan.facts;
            ScriptDraftBasisReader.Basis b = plan.basis;
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("state", state);
            m.put("reason", reason);
            m.put("fields", fields);
            m.put("empty_reasons", emptyReasons);
            Map<String, Object> bs = new LinkedHashMap<String, Object>();
            bs.put("board", f != null && f.boardSent ? (b.boardConfirmed ? "CONFIRMED" : "CURRENT") : "NONE");
            bs.put("summary", f != null && f.summarySent ? (b.summaryConfirmed ? "CONFIRMED" : "CURRENT") : "NONE");
            String nCode = f == null ? "NOT_SENT" : b.noticeFileLines > 0 ? "USED"
                    : b.noticeStatus == null ? "NONE" : NoticeBasis.OK.equals(b.noticeStatus) ? NoticeBasis.NOTHING_FOUND : b.noticeStatus;
            bs.put("notice", nCode);
            if ("USED".equals(nCode)) {
                Map<String, Object> nf = new LinkedHashMap<String, Object>();
                nf.put("attach_id", b.noticeAttachId);
                nf.put("name", b.noticeFileName);      // null 이면 화면은 '공고 파일'
                nf.put("kind", b.noticeKind);          // NOTICE | T4
                bs.put("notice_file", nf);
                bs.put("notice_parts", new ArrayList<String>(b.noticeParts));
            } else {
                bs.put("notice_file", null);
                bs.put("notice_parts", Collections.<String>emptyList());
            }
            bs.put("notice_scoring", f == null ? "NONE" : !b.scoring.isEmpty() ? "SUMMARY"
                    : (b.noticeScoringFromFile && b.noticeFileLines > 0) ? "FILE" : "NONE");
            bs.put("notice_trimmed", b.noticeTrimmed);
            bs.put("draft", draftBasis());
            m.put("basis", bs);
            m.put("model", model);
            m.put("elapsed_ms", ms);
            m.put("ai_draft", true);
            return m;
        }
    }

    private final PrepService prep;
    private final BoardAccess boardAccess;
    private final ScriptDraftBasisReader reader;
    private final ObjectProvider<OllamaLlmClient> ollama;
    private final ObjectProvider<NoticeBasisSource> notices;   // null 이거나 빈이 없으면 공고 자료 없이(OFF)
    private final int numCtx;
    private final long cooldownNs;
    private final Semaphore gate = new Semaphore(1);
    private final ConcurrentHashMap<String, Long> lastStart = new ConcurrentHashMap<String, Long>();
    /** 대본 초안이 자리를 못 잡은 시각 — 이 뒤 ARCHIVE_YIELD_NS 동안 아카이브 AI 는 관문을 잡지 않는다(security N-7). 메모리 값, 재기동하면 사라진다. */
    private volatile Long draftWantedAt;
    static final long ARCHIVE_YIELD_NS = 90_000_000_000L;

    @Autowired
    public ScriptDraftService(PrepService prep, BoardAccess boardAccess, ScriptDraftBasisReader reader,
                              ObjectProvider<OllamaLlmClient> ollama, OllamaProperties props,
                              ObjectProvider<NoticeBasisSource> notices) {
        this.prep = prep;
        this.boardAccess = boardAccess;
        this.reader = reader;
        this.ollama = ollama;
        this.notices = notices;
        this.numCtx = props.getNumCtx();
        this.cooldownNs = Math.max(0, props.getCooldownSeconds()) * 1_000_000_000L;
    }

    /** 공고 자료 없이 — 공고 읽기를 쓰지 않는 호출·시험용. */
    public ScriptDraftService(PrepService prep, BoardAccess boardAccess, ScriptDraftBasisReader reader,
                              ObjectProvider<OllamaLlmClient> ollama, OllamaProperties props) {
        this(prep, boardAccess, reader, ollama, props, null);
    }

    public Plan prepare(SysUser me, String bid) {
        return prepare(me, bid, null);
    }

    /** amountMode — 대본 Word 와 같은 승인 금액 기준(비움=TOTAL, EXCL_IT, 그 밖은 400 amount_mode). 404 → 403 → 400(기준) → 409 → 503. */
    public Plan prepare(SysUser me, String bid, String amountMode) {
        return prepare(me, bid, amountMode, null);
    }

    /** model — 비우면 설정 기본. 그 밖은 허용 목록 완전 일치만(아니면 400 BAD_VALUE key=model). 404 → 403 → 400(기준) → 409 → 503 → 400(모델). */
    public Plan prepare(SysUser me, String bid, String amountMode, String model) {
        BidPrep p = prep.requireVisible(me, bid);                                  // 404 — 존재 은닉이 먼저
        if (!boardAccess.canViewCase(me.getEmpNo(), p.getBidCaseId())) {
            throw coded(403, "SCRIPT_DRAFT_NOT_ALLOWED", "AI 초안은 이 건의 담당 영업과 영업부장만 만들 수 있습니다.");
        }
        String mode = PrepScriptService.amountMode(amountMode);                    // 400 BAD_VALUE(amount_mode) — 403 다음
        if (!PrepService.TASK_STATES.contains(p.getStateCd())) {
            throw coded(409, "SCRIPT_DRAFT_STATE", "지금 상태의 건에서는 AI 초안을 만들 수 없습니다.");
        }
        OllamaLlmClient c = ollama.getIfAvailable();
        if (c == null || c.state() != OllamaGuard.State.READY) {
            throw coded(503, "LLM_OFF", "이 PC에서 AI 초안 기능이 꺼져 있습니다.");
        }
        String chosen = null;
        if (model != null && !model.trim().isEmpty()) {
            chosen = c.resolve(model);                                             // 허용 목록의 문자열 — 입력값을 쓰지 않는다
            if (chosen == null) {
                throw badModel();
            }
        }
        ScriptDraftBasisReader.Basis b = reader.read(me, p);                    // 읽기 전용 트랜잭션은 여기서 끝난다
        NoticeBasis nb;
        NoticeBasisSource src = notices == null ? null : notices.getIfAvailable();
        try {
            nb = src == null ? NoticeBasis.of(NoticeBasis.OFF) : src.read(me, p, !b.scoring.isEmpty());   // 트랜잭션 밖 — 파일 파싱 동안 DB 연결을 잡지 않는다
        } catch (RuntimeException e) {
            LOG.warn("공고 자료를 읽지 못했다 — 공고 없이 만든다: cause={}", e.getClass().getSimpleName());
            nb = NoticeBasis.of(NoticeBasis.ERROR);
        }
        ScriptDraftBasisReader.addNotice(b, nb);
        Set<String> ask = askable(b);
        if (ask.isEmpty()) {
            Plan none = new Plan(b, ask, null, null);
            none.model = chosen;
            return none;
        }
        ScriptDraftPrompt.Facts f = ScriptDraftPrompt.facts(b, ask, mode);
        String prompt = ScriptDraftPrompt.build(f, ask);
        int maxChars = maxPromptChars(numCtx);
        boolean tooLong = false;
        if (prompt.length() > maxChars && !b.notice.isEmpty()) {                  // 창을 넘으면 Ollama 가 앞(규칙)부터 자른다 — 공고 줄을 덜어 맞춘다
            ScriptDraftBasisReader.trimNotice(b, prompt.length() - maxChars);
            f = ScriptDraftPrompt.facts(b, ask, mode);
            prompt = ScriptDraftPrompt.build(f, ask);
            tooLong = prompt.length() > maxChars;                                 // 다 덜어 내도 넘으면 부르지 않는다(security 하-5)
        }
        Plan plan = new Plan(b, ask, f, prompt);
        plan.tooLong = tooLong;
        plan.model = chosen;
        return plan;
    }

    /** 프롬프트 글자 상한 = (창 − 출력 예약) / 토큰당 글자. num-ctx 0(미설정)이면 4,096 으로 본다. */
    static int maxPromptChars(int numCtx) {
        int ctx = numCtx > 0 ? numCtx : CTX_DEFAULT;
        return (int) ((ctx - OUT_RESERVE) / TOKENS_PER_CHAR);
    }

    /** 자리 잡기 — null 이면 잡았다(반드시 release). 아니면 BUSY|COOLDOWN(감사 쓰기·LLM 호출 전에 판정). */
    public String reserve(String empNo) {
        long now = System.nanoTime();
        Long last = lastStart.get(empNo);
        if (cooldownNs > 0 && last != null && now - last < cooldownNs) return "COOLDOWN";
        if (!gate.tryAcquire()) {
            draftWantedAt = Long.valueOf(now);
            return "BUSY";
        }
        draftWantedAt = null;
        lastStart.put(empNo, now);
        if (lastStart.size() > 256) {
            lastStart.entrySet().removeIf(e -> now - e.getValue() >= cooldownNs);
        }
        return null;
    }

    public void release() { gate.release(); }

    /**
     * 아카이브 AI(ArchiveLlm)용 — 대본 초안과 <b>같은 동시 1건 관문</b>만 잡는다. 사번 쿨다운은 호출자 몫이다(security M-6 — reserve 의 60초 쿨다운을
     * 같이 쓰면 질문 하나가 그 사람의 대본 초안·다음 질문을 60초 막는다). true 면 반드시 {@link #release()}.
     */
    public boolean tryGateOnly() {
        Long w = draftWantedAt;
        if (w != null && System.nanoTime() - w.longValue() < ARCHIVE_YIELD_NS) {
            return false;   // 방금 대본 초안이 BUSY 를 받았다 — 다시 시도할 틈을 준다
        }
        return gate.tryAcquire();
    }

    public Result skipped(Plan plan, String reason) { return empty(plan, reason, false, 0L); }

    public Result call(Plan plan) {
        OllamaLlmClient c = ollama.getIfAvailable();
        long t0 = System.nanoTime();
        if (c == null) return empty(plan, "LLM_ERROR", false, 0L);
        LlmResponse<ScriptDraftOut> r;
        try {
            LlmRequest<ScriptDraftOut> q = LlmRequest.of(plan.prompt, ScriptDraftOut.class);
            r = plan.model == null ? c.draft(q) : c.draft(plan.model, q);
        } catch (LlmException e) {
            String why = reasonOf(e);
            return empty(plan, why, !"BUSY".equals(why), (System.nanoTime() - t0) / 1_000_000L);
        } catch (RuntimeException e) {          // LlmException 이 아닌 예외도 감사 줄이 ERROR 로 남게 — 로그는 예외 클래스 이름만(메시지·주소 없음)
            LOG.warn("AI 초안 호출 중 예상 밖 예외: cause={}", e.getClass().getSimpleName());
            return empty(plan, "LLM_ERROR", true, (System.nanoTime() - t0) / 1_000_000L);
        }
        return finish(plan, r.getValue(), r.getModel(), (System.nanoTime() - t0) / 1_000_000L);
    }

    static Set<String> askable(ScriptDraftBasisReader.Basis b) {
        Set<String> s = new LinkedHashSet<String>();
        if (b.instName != null && (!b.overview.isEmpty() || b.supervisor != null || b.staff != null
                || b.budget != null || b.currentBank != null || !b.competition.isEmpty() || !b.notice.isEmpty())) s.add("intro");
        if (!b.effect.isEmpty() || !b.competition.isEmpty()) s.add("effect");   // 이사회 숫자만으로는 묻지 않는다
        return s;
    }

    static Result finish(Plan plan, ScriptDraftOut out, String model, long ms) {
        Map<String, String> fields = new LinkedHashMap<String, String>();
        Map<String, String> why = new LinkedHashMap<String, String>();
        boolean any = false;
        for (String k : FIELDS) {
            String v = "";
            String reason;
            if (!plan.ask.contains(k)) {
                reason = "NO_BASIS";
            } else {
                String s = tidy(out == null ? null : out.get(k));
                if (s.isEmpty()) reason = "EMPTY_OUTPUT";
                else if (!numbersAllowed(s, plan.facts.allowed.get(k), "intro".equals(k) ? plan.facts.noticePairs : null)) reason = "NUMBER_NOT_IN_BASIS";
                else if ("intro".equals(k) && !periodMatches(s, plan.facts.periodStarts, plan.facts.periodEnds, plan.facts.rangePairs, plan.facts.internalYears)) reason = "PERIOD_MISMATCH";
                else if (piiFound(s)) reason = "PII";
                else { v = s; reason = null; any = true; }
            }
            fields.put(k, v);
            if (reason != null) why.put(k, reason);
        }
        return new Result(any ? "OK" : "EMPTY", any ? null : "ALL_BLANKED", fields, why, plan, model, ms, true);
    }

    private static Result empty(Plan plan, String reason, boolean called, long ms) {
        Map<String, String> fields = new LinkedHashMap<String, String>();
        Map<String, String> why = new LinkedHashMap<String, String>();
        for (String k : FIELDS) {
            fields.put(k, "");
            why.put(k, reason);
        }
        return new Result("EMPTY", reason, fields, why, plan, null, ms, called);
    }

    /** 개인정보 패턴(Pii.scan + 유선전화·가림 변형까지 보는 Pii.scanExternal). 검사가 마감을 넘기면 안전하게 '있음'으로 본다. */
    static boolean piiFound(String s) {
        try {
            return !Pii.scan(s).isEmpty() || !Pii.scanExternal(s).isEmpty();
        } catch (Pii.ScanTimeoutException e) {
            return true;
        }
    }

    /**
     * 줄바꿈만 남기고 제어문자 제거 → 12줄·줄당 300자·합계 1,000자(PrepScriptService.lines 와 같은 상한 — 넘으면 자른다).
     * 문장 단위로 줄을 나누고 넘치는 문장부터 버린다(문장 중간에서 자르지 않음). 숫자·단위 사이 공백은 지운다.
     * 먼저 NFKC 로 정규화한다 — 전각 숫자(１２３)가 숫자 검사를 비껴가지 못하게(정규화 '뒤' 검사).
     * 칸 맨 앞의 인사·호칭(stripGreeting)은 길이 계산 전에 뗀다.
     */
    static String tidy(String raw) {
        if (raw == null) return "";
        String norm = Normalizer.normalize(raw, Normalizer.Form.NFKC).replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < norm.length(); ) {
            int cp = norm.codePointAt(i);
            i += Character.charCount(cp);
            int t = Character.getType(cp);
            boolean bad = cp != '\n' && (t == Character.CONTROL || t == Character.FORMAT || t == Character.SURROGATE
                    || t == Character.LINE_SEPARATOR || t == Character.PARAGRAPH_SEPARATOR || t == Character.PRIVATE_USE
                    || t == Character.UNASSIGNED || (cp >= 0x2066 && cp <= 0x2069) || cp == 0x061C);
            clean.appendCodePoint(bad ? ' ' : cp);
        }
        // 한 문장 = 한 줄(대본 줄 규칙: 줄당 300자). 문장 중간에서 자르지 않는다 — 300자를 넘는 문장이나
        // 합계 1,000자를 넘기게 하는 문장이 나오면 그 문장부터 버린다(실측: exaone 한 문단이 300자에서 잘림).
        List<String> lines = new ArrayList<String>();
        int total = 0;
        boolean lead = true;   // 칸 맨 앞 — 인사가 아닌 첫 문장이 나올 때까지만 인사를 뗀다
        outer:
        for (String part : clean.toString().split("\n", -1)) {
            String s = NUM_SPACE_UNIT.matcher(part.replaceAll("[ \\t]+", " ").trim()).replaceAll("$1$2");
            if (s.isEmpty()) continue;
            for (String sent : SENTENCE_END.split(s)) {
                String t = sent.trim();
                if (lead) t = stripGreeting(t);
                if (t.isEmpty()) continue;
                lead = false;
                if (t.length() > MAX_LINE || total + t.length() > MAX_TOTAL) break outer;
                lines.add(t);
                total += t.length();
                if (lines.size() >= MAX_LINES) break outer;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String s : lines) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(s);
        }
        return sb.toString();
    }

    /** 문장 앞의 인사·호칭을 뗀다(최대 3겹). 나머지가 '말씀드립니다.' 같은 인사 꼬리뿐이면 빈 문자열. */
    static String stripGreeting(String t) {
        String s = t;
        for (int i = 0; i < 3 && !s.isEmpty(); i++) {
            Matcher h = GREET_HELLO.matcher(s);
            if (h.lookingAt()) { s = s.substring(h.end()).trim(); continue; }
            int end = callEnd(s);
            if (end < 0) break;
            String rest = s.substring(end).trim();
            s = GREET_TAIL.matcher(rest).matches() ? "" : rest;
        }
        return s;
    }

    private static int callEnd(String s) {
        Matcher a = GREET_CALL.matcher(s);
        if (a.lookingAt()) return a.end();
        Matcher b = GREET_CALL_BARE.matcher(s);
        return b.lookingAt() ? b.end() : -1;
    }

    /** 공고 줄(약정·지정·계약 기간 표지가 있는 줄만)의 연도 범위를 시작·끝 연도 집합에 모은다. 여러 범위는 합친다. */
    static void collectNoticePeriod(String line, Set<String> starts, Set<String> ends) {
        if (line == null) return;
        String s = Normalizer.normalize(line, Normalizer.Form.NFKC);
        if (!PERIOD_KEY.matcher(s).find()) return;
        Matcher r = YEAR_RANGE.matcher(s);
        while (r.find()) {
            starts.add(r.group(1));
            ends.add(r.group(2));
        }
    }

    /**
     * intro 의 기간 표현이 공고 기간과 맞는가. 공고에 기간이 없으면(starts 비어 있음) 검사하지 않는다.
     * 양 끝 범위는 늘 본다(시작∈starts, 끝∈ends). 한쪽 끝("N년부터"·"N년까지")은 같은 문장에 기간 낱말(기간·N개월·N년간)이 있을 때만 본다.
     * 범위가 아닌 연도("2026년 공고")는 보지 않는다. s 는 tidy 뒤 글(한 줄 한 문장).
     */
    static boolean periodMatches(String s, Set<String> starts, Set<String> ends) {
        return periodMatches(s, starts, ends, Collections.<String>emptySet(), Collections.<String>emptySet());
    }

    /** 내부 자료(추진 배경·현 거래 은행·경쟁은행 동향 등)의 연도 범위("시작|끝" 쌍)와 단독 연도를 모은다. */
    static void collectInternalYears(String text, Set<String> rangePairs, Set<String> years) {
        if (text == null) return;
        String s = Normalizer.normalize(text, Normalizer.Form.NFKC);
        Matcher r = YEAR_RANGE.matcher(s);
        while (r.find()) rangePairs.add(r.group(1) + "|" + r.group(2));
        Matcher y = YEAR_ANY.matcher(s);
        while (y.find()) years.add(y.group(1));
    }

    /**
     * 범위(양 끝)는 공고 기간(시작∈starts, 끝∈ends)이거나 내부 자료의 범위 쌍(rangePairs)에 있을 때만 통과한다 —
     * 한쪽 연도가 내부 자료에 홀로 있다는 것만으로는 통과시키지 않는다.
     * 한쪽 끝("N년부터"·"N년까지", 기간 낱말이 있는 문장)은 공고 시작·끝 연도이거나 내부 자료에 나온 연도(years)면 통과한다.
     */
    static boolean periodMatches(String s, Set<String> starts, Set<String> ends, Set<String> rangePairs, Set<String> years) {
        if (starts == null || starts.isEmpty()) return true;
        for (String sent : s.split("\n")) {
            Matcher r = YEAR_RANGE.matcher(sent);
            while (r.find()) {
                boolean notice = starts.contains(r.group(1)) && ends.contains(r.group(2));
                if (!notice && !rangePairs.contains(r.group(1) + "|" + r.group(2))) return false;
            }
            if (!PERIOD_CUE.matcher(sent).find()) continue;
            Matcher a = YEAR_FROM.matcher(sent);
            while (a.find()) if (!starts.contains(a.group(1)) && !years.contains(a.group(1))) return false;
            Matcher z = YEAR_UNTIL.matcher(sent);
            while (z.find()) if (!ends.contains(z.group(1)) && !years.contains(z.group(1))) return false;
        }
        return true;
    }

    /** 칸별 허용 숫자 집합에 글 속 숫자를 모은다(ScriptDraftPrompt 가 쓴다). */
    static void collect(String s, Set<String> out) {
        Matcher m = NUMBER.matcher(s);
        while (m.find()) {
            String n = norm(m.group());
            if (n != null) out.add(n);
        }
    }

    static boolean numbersAllowed(String s, Set<String> allowed) {
        Matcher m = NUMBER.matcher(s);
        while (m.find()) {
            String n = norm(m.group());
            if (n == null || !allowed.contains(n)) return false;
        }
        return true;
    }

    /**
     * 공고 숫자까지 보는 검사 — 글 속 숫자는 허용 집합에 있거나, 바로 뒤 단위와 함께 공고 (숫자|단위) 쌍에 있어야 한다.
     * noticePairs 가 null(effect 칸)이면 공고 숫자는 허용하지 않는다 — 허용 집합에 없으면 칸을 비운다.
     */
    static boolean numbersAllowed(String s, Set<String> allowed, Set<String> noticePairs) {
        Matcher m = NUMBER_UNIT.matcher(s);
        while (m.find()) {
            String n = norm(m.group(1));
            if (n == null) return false;
            if (allowed.contains(n)) continue;
            String u = unit(m.group(2));
            if (noticePairs != null && u != null && noticePairs.contains(n + "|" + u)) continue;
            return false;
        }
        return true;
    }

    /**
     * 공고 줄용 — 숫자와 바로 뒤 단위를 "숫자|단위" 쌍으로 모은다. 날짜(2027. 1. 1., 2030.12)는 년·월·일 쌍으로 쪼갠다
     * ("2030년 12월"로 옮겨도 통과). '[평가 배점]' 줄의 단위 없는 숫자는 점으로 본다. 단위가 없는 숫자는 모으지 않는다.
     */
    static void collectNoticePairs(String s, Set<String> out) {
        boolean scoring = s.startsWith("[평가 배점]");
        Matcher d = DATE.matcher(s);
        while (d.find()) {
            addPair(out, d.group(1), "년");
            addPair(out, d.group(2), "월");
            if (d.group(3) != null) addPair(out, d.group(3), "일");
        }
        Matcher m = NUMBER_UNIT.matcher(s);
        while (m.find()) {
            String u = unit(m.group(2));
            if (u == null && scoring) u = "점";
            if (u != null) addPair(out, m.group(1), u);
        }
    }

    private static void addPair(Set<String> out, String num, String unit) {
        String n = norm(num);
        if (n != null) out.add(n + "|" + unit);
    }

    /** 같은 뜻의 단위를 하나로 — 퍼센트=%, 억=억원, 만=만원. 단위가 없으면 null. */
    private static String unit(String raw) {
        if (raw == null) return null;
        if ("퍼센트".equals(raw)) return "%";
        if ("억".equals(raw)) return "억원";
        return raw;
    }

    static String norm(String raw) {
        try {
            return new BigDecimal(raw.replace(",", "")).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String reasonOf(LlmException e) {
        if (e instanceof LlmModelUnavailableException) return "MODEL_MISSING";
        if (e instanceof LlmCallException) {
            String c = ((LlmCallException) e).getCode();
            if (LlmCallException.BUSY.equals(c)) return "BUSY";
            if (LlmCallException.TIMEOUT.equals(c)) return "TIMEOUT";
            if (LlmCallException.UNREACHABLE.equals(c)) return "UNREACHABLE";
            if (LlmCallException.BAD_OUTPUT.equals(c) || LlmCallException.TRUNCATED.equals(c)) return "BAD_OUTPUT";
        }
        return "LLM_ERROR";
    }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }

    private static ApiException badModel() {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", "BAD_VALUE");
        d.put("message", "고를 수 없는 AI 모델입니다.");      // 입력값을 되돌려 싣지 않는다
        d.put("key", "model");
        return ApiException.withDetail(400, d);
    }
}
