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
 *   <li>{@code llm}: Ollama 실시간 답(이번 단계 범위 밖 — 켜져도 {@code LLM_OFF} 로 발췌 답으로 대체).</li>
 *   <li>{@code require-verified}: true 면 앞단 인증이 넘긴 사번({@code getRemoteUser})일 때만 쓴다 — X-Emp-No 자기신고는 403 VERIFIED_REQUIRED(security 권장 10).
 *       내부망 신호에서는 false 로 설정돼 있어도 <b>강제로 true</b>(security N-1) — false 는 MySQL·H2 로컬·시연 PC 에서만 통한다.</li>
 *   <li>{@code min-interval-ms}: 같은 사번의 검색 최소 간격. 넘기면 429(security L-2). 0 이면 끔.</li>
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
    @Value("${spring.datasource.url:}")
    private String datasourceUrl;
    @Value("${spring.datasource.jndi-name:}")
    private String jndiName;

    @PostConstruct
    void check() {
        minIntervalMs = Math.max(0L, Math.min(60_000L, minIntervalMs));
        if (!requireVerified && internalEnv(datasourceUrl, jndiName)) {
            // security N-1: 운영(내부망 신호)에 require-verified=false 가 실수로 들어와도 true 로 취급한다 — 시연 PC(MySQL·H2)만 false 가능.
            requireVerified = true;
            log.warn("archive require-verified=false ignored: internal environment forces true");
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
}
