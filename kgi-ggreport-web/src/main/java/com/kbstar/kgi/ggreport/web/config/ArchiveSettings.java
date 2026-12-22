package com.kbstar.kgi.ggreport.web.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.util.Locale;

/**
 * 기관 아카이브 검색(121) 설정. 코드 기본값은 <b>꺼짐</b>·앞단 인증 필수 — 운영(stg/prod)은 설정 파일에 키를 넣지 않으므로 꺼진 채(모든 /archive 404) 시작한다.
 * 개발축(out-local)만 {@code enabled=true}, {@code require-verified=false} 로 켠다.
 *
 * <ul>
 *   <li>{@code enabled=true} 이면 옛 {@code /institutions/{id}/chat} 은 404 로 닫힌다(권한 검사 없이 대화 전체를 돌려주는 옛 경로 — security M-8).</li>
 *   <li>{@code demo-answers}: 시연 예시 답. 내부망 신호(JNDI·Oracle 등 MySQL·H2 가 아닌 데이터소스 — {@code OllamaGuard} 와 같은 판정)에서는
 *       켜져 있어도 <b>강제로 끈다</b>(security L-7). {@code demo-file} 은 {@code classpath:} 만 허용한다(그 밖은 예시 답을 끈다).</li>
 *   <li>{@code llm}: Ollama 실시간 답(ArchiveLlm). 코드 기본 꺼짐. 켜면 검색이 ArchiveLlm 을 부르고, 실패하면 사유 코드(LLM_OFF·LLM_BUSY·LLM_TIMEOUT·LLM_ERROR·UNGROUNDED)와
 *       함께 발췌 답으로 대체한다(켜기는 P1 조건 N-2~N-6 반영 + security 재검토 뒤). 빈이 없거나 READY 가 아니면 LLM_OFF. 내부망 신호에서는 강제로 끈다.</li>
 *   <li>{@code require-verified}: true 면 앞단 인증이 넘긴 사번({@code getRemoteUser})일 때만 쓴다 — X-Emp-No 자기신고는 403 VERIFIED_REQUIRED(security 권장 10).
 *       내부망 신호에서는 false 로 설정돼 있어도 <b>강제로 true</b>(security N-1) — false 는 MySQL·H2 로컬·시연 PC 에서만 통한다.</li>
 *   <li>{@code llm-keep-alive}: 모델을 메모리에 두는 시간("30m"·"-1m"). 비면 보내지 않는다(Ollama 기본 5분). {@code llm-num-predict}: 출력 토큰 상한(0=없음, 64~1024).
 *       {@code llm-warmup}: 기동 직후 모델 예열 1회(llm 이 켜졌을 때만). {@code clarify}: 기관 없이 금고 약정·사업계획만 물으면 '어느 기관인가요?'로 되묻기(기본 true).</li>
 *   <li>{@code min-interval-ms}:같은 사번의 검색 최소 간격. 넘기면 429(security L-2). 0 이면 끔.</li>
 * </ul>
 */
@Component
public class ArchiveSettings {

    private static final Logger log = LoggerFactory.getLogger(ArchiveSettings.class);

    @Value("${ggreport.archive.enabled:false}")
    private boolean enabled;
    @Value("${ggreport.archive.demo-answers:false}")
    private boolean demoAnswers;
    @Value("${ggreport.archive.llm:false}")
    private boolean llm;
    @Value("${ggreport.archive.demo-file:classpath:archive-demo-answers.json}")
    private String demoFile;
    @Value("${ggreport.archive.require-verified:true}")
    private boolean requireVerified;
    @Value("${ggreport.archive.min-interval-ms:2000}")
    private long minIntervalMs;
    @Value("${ggreport.archive.memo-cap:1000}")
    private int memoCap;
    @Value("${ggreport.archive.plan-cap:3000}")
    private int planCap;
    @Value("${ggreport.archive.llm-model:}")
    private String llmModel;
    @Value("${ggreport.archive.llm-deadline-ms:60000}")
    private int llmDeadlineMs;
    @Value("${ggreport.archive.llm-cooldown-seconds:10}")
    private int llmCooldownSeconds;
    @Value("${ggreport.archive.llm-top:6}")
    private int llmTop;
    @Value("${ggreport.archive.llm-keep-alive:}")
    private String llmKeepAlive;
    @Value("${ggreport.archive.llm-num-predict:0}")
    private int llmNumPredict;
    @Value("${ggreport.archive.llm-warmup:false}")
    private boolean llmWarmup;
    @Value("${ggreport.archive.llm-async:false}")
    private boolean llmAsync;
    @Value("${ggreport.archive.llm-detail:false}")
    private boolean llmDetail;
    @Value("${ggreport.archive.clarify:true}")
    private boolean clarify;
    @Value("${ggreport.archive.clarify-all:true}")
    private boolean clarifyAll;
    @Value("${ggreport.archive.follow-context:true}")
    private boolean followContext;
    /** 코드 기본 켜짐 — 사용자 12-21 답(진행 중 건은 막지 않고 알림). 내부망 신호에서는 false 로 설정돼도 true 로 강제(check). */
    @Value("${ggreport.archive.history-gate:true}")
    private boolean historyGate;
    /** 사용자 12-21 — '바뀐 이유' 질문(변경 낱말 + 대상 낱말)의 답을 '1. 바뀐 이유 / 2. 근거' 틀로 낸다(서버 규칙, AI 없음). 끄면 기존 발췌 답. */
    @Value("${ggreport.archive.change-format:true}")
    private boolean changeFormat;
    @Value("${spring.datasource.url:}")
    private String datasourceUrl;
    @Value("${spring.datasource.jndi-name:}")
    private String jndiName;

    @PostConstruct
    void check() {
        minIntervalMs = Math.max(0L, Math.min(60_000L, minIntervalMs));
        if (llm && internalEnv(datasourceUrl, jndiName)) {
            llm = false;   // 이중 방어 — OllamaGuard 가 이미 내부망 신호에서 Ollama 를 막는다
            log.warn("archive llm forced off: internal environment");
        }
        if (!requireVerified && internalEnv(datasourceUrl, jndiName)) {
            // security N-1: 운영(내부망 신호)에 require-verified=false 가 실수로 들어와도 true 로 취급한다 — 시연 PC(MySQL·H2)만 false 가능.
            requireVerified = true;
            log.warn("archive require-verified=false ignored: internal environment forces true");
        }
        if (!historyGate && internalEnv(datasourceUrl, jndiName)) {
            // security M-2: 메모·회의록 질문의 '제안 준비 이력 확인'(전산·디자이너 제외 포함)은 운영(내부망 신호)에서 끌 수 없다 — require-verified 와 같은 방식.
            historyGate = true;
            log.warn("archive history-gate=false ignored: internal environment forces true");
        }
        if (demoAnswers && internalEnv(datasourceUrl, jndiName)) {
            demoAnswers = false;
            log.warn("archive demo-answers forced off: internal environment");
        }
        if (demoAnswers && !classpathOnly(demoFile)) {
            demoAnswers = false;
            log.warn("archive demo-answers disabled: demo-file must be classpath:");
        }
    }

    /** OllamaGuard 와 같은 내부망 신호 — JNDI 가 있거나 MySQL·H2 데이터소스가 아니면(=Oracle 등) 참. */
    static boolean internalEnv(String datasourceUrl, String jndiName) {
        String ds = datasourceUrl == null ? "" : datasourceUrl.trim().toLowerCase(Locale.ROOT);
        boolean jndi = jndiName != null && !jndiName.trim().isEmpty();
        return jndi || !(ds.startsWith("jdbc:mysql:") || ds.startsWith("jdbc:h2:"));
    }

    static boolean classpathOnly(String file) {
        if (file == null) {
            return false;
        }
        String f = file.trim();
        return f.startsWith("classpath:") && !f.startsWith("classpath*:") && f.length() > "classpath:".length()
                && !f.contains("..") && !f.contains("\\");
    }

    public boolean isEnabled() { return enabled; }
    public boolean isDemoAnswers() { return demoAnswers; }
    public boolean isLlm() { return llm; }
    public String getDemoFile() { return demoFile == null ? "" : demoFile.trim(); }
    public boolean isRequireVerified() { return requireVerified; }
    public long getMinIntervalMs() { return minIntervalMs; }
    /** 검색 한 번에 모으는 메모 수 상한(권한을 통과한 기록 기준). 코드 기본 1000, 설정값은 1~5000 으로 조인다. 시험에서 낮춰 쓴다. */
    public int getMemoCap() { return memoCap <= 0 ? 1000 : Math.min(5000, memoCap); }
    /** 검색 한 번에 모으는 사업계획 항목 수 상한. 코드 기본 3000, 1~10,000 으로 조인다. */
    public int getPlanCap() { return planCap <= 0 ? 3000 : Math.min(10_000, planCap); }
    /** AI 답(ArchiveLlm)에 쓸 모델 — 비면 ollama.model 기본. 허용 목록 밖이면 호출이 LLM_OFF 로 끝난다. */
    public String getLlmModel() { return llmModel == null ? "" : llmModel.trim(); }
    /** AI 호출 한 번의 마감(ms) — 5,000~120,000 으로 조인다(security M-6). */
    public int getLlmDeadlineMs() { return Math.max(5_000, Math.min(120_000, llmDeadlineMs)); }
    /** 같은 사번의 AI 호출 최소 간격(초) — 0~600. 대본 초안의 쿨다운과 따로다. */
    public int getLlmCooldownSeconds() { return Math.max(0, Math.min(600, llmCooldownSeconds)); }
    /** 모델에 보내는 기록 수 — 1~10. */
    public int getLlmTop() { return Math.max(1, Math.min(10, llmTop)); }
    /** 모델을 메모리에 두는 시간(Ollama keep_alive) — "30m"·"2h"·"-1m"(계속) 꼴만. 비었거나 꼴이 틀리면 ""(보내지 않음 = Ollama 기본 5분). */
    public String getLlmKeepAlive() {
        String v = llmKeepAlive == null ? "" : llmKeepAlive.trim();
        return com.kbstar.kgi.ggreport.web.llm.OllamaLlmClient.KEEP_ALIVE.matcher(v).matches() ? v : "";
    }
    /** AI 답 출력 토큰 상한 — 0(보내지 않음) 또는 64~1024. */
    public int getLlmNumPredict() { return llmNumPredict <= 0 ? 0 : Math.max(64, Math.min(1024, llmNumPredict)); }
    /** 서버 기동 직후 모델 예열 1회 — llm 이 꺼졌으면(내부망 신호 포함) 항상 거짓. 코드 기본 꺼짐. */
    public boolean isLlmWarmup() { return llm && llmWarmup; }
    /** 발췌 답을 먼저 주고 AI 문장은 따로 받는다 — llm 이 켜졌을 때만. 코드 기본 꺼짐. */
    public boolean isLlmAsync() { return llm && llmAsync; }
    /** 회의록 답의 '2. 상세 내용' AI 주제별 정리(사용자 12-22) — llm·llm-async 가 함께 켜졌을 때만. 코드 기본 꺼짐. */
    public boolean isLlmDetail() { return llm && llmAsync && llmDetail; }
    /** 기관 없이 금고 약정·사업계획만 물으면 '어느 기관인가요?'로 되묻는다. false 면 예전처럼 최근 순 보기. */
    public boolean isClarify() { return clarify; }
    /** 사용자 12-21 — 기관을 못 정하면(없음·2곳 이상·못 찾은 이름) 기록 종류와 상관없이 되묻는다. clarify 가 꺼지면 함께 꺼진다. */
    public boolean isClarifyAll() { return clarify && clarifyAll; }
    /** 사용자 12-21 — 같은 대화의 앞 질의(내 것·30분 안)에서 기관·기간·종류·핵심 낱말을 이어받는다. 끄면 되묻기 답만 잇는다(옛 동작). */
    public boolean isFollowContext() { return followContext; }
    /** 사용자 12-21 — 메모·회의록 질문은 그 기관의 '제안 준비 이력'(제안 준비이력 화면과 같은 목록·범위)이 있어야 답한다. 코드 기본 켜짐 — 진행 중 목표 건만 있으면 막지 않고 답 + notice. */
    public boolean isHistoryGate() { return historyGate; }
    /** 사용자 12-21 — 변경 이유 질문의 2단 답 틀(CHANGE_REASON). 코드 기본 켜짐, 끄면 예전 발췌 답으로 돌아간다. */
    public boolean isChangeFormat() { return changeFormat; }
}
