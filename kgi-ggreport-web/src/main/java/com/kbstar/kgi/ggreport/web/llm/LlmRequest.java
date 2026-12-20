package com.kbstar.kgi.ggreport.web.llm;

/**
 * 구조화 출력 1회 호출의 입력. Python {@code structured_llm(schema, temperature)} +
 * 프롬프트 문자열에 대응한다.
 *
 * @param <T> 응답을 담을 타입. Jackson 이 역직렬화할 수 있어야 한다.
 */
public final class LlmRequest<T> {

    private final String prompt;
    private final Class<T> schema;
    private final double temperature;
    private final String system;      // null = system 메시지 없음(예전과 같음)
    private final int deadlineMs;     // 0 = 클라이언트 기본(connect+read)
    private final String keepAlive;   // null = 보내지 않음(Ollama 기본 5분)
    private final int numPredict;     // 0 = 보내지 않음(출력 상한 없음)

    private LlmRequest(String prompt, Class<T> schema, double temperature, String system, int deadlineMs,
                       String keepAlive, int numPredict) {
        this.prompt = prompt;
        this.schema = schema;
        this.temperature = temperature;
        this.system = system;
        this.deadlineMs = deadlineMs;
        this.keepAlive = keepAlive;
        this.numPredict = numPredict;
    }

    /**
     * ⚠️ <b>기본 온도는 0 이다.</b> 파이썬도 그렇고, 2026-08-10 실측에서 기본
     * temperature(0.8)로는 <b>같은 프롬프트·같은 모델인데 실행마다 산출물이 달랐다</b>
     * ({@code qwen3.5:9b} 3회: 2항목/합33 → 10항목/합135 → 21항목/합300).
     * 배점표 추출처럼 숫자가 결과인 작업에서 이건 그대로 오답이 된다.
     */
    public static <T> LlmRequest<T> of(String prompt, Class<T> schema) {
        return new LlmRequest<>(prompt, schema, 0.0, null, 0, null, 0);
    }

    public static <T> LlmRequest<T> of(String prompt, Class<T> schema, double temperature) {
        return new LlmRequest<>(prompt, schema, temperature, null, 0, null, 0);
    }

    /** 지시(system)와 자료(user)를 나눠 보낸다(security M-4). null 이면 예전처럼 user 메시지 하나. */
    public LlmRequest<T> withSystem(String system) {
        return new LlmRequest<>(prompt, schema, temperature, system, deadlineMs, keepAlive, numPredict);
    }

    /** 요청별 전체 마감(ms) — 클라이언트 기본(connect+read)보다 짧을 때만 효과가 있다. 0 이하는 기본. */
    public LlmRequest<T> withDeadlineMs(int ms) {
        return new LlmRequest<>(prompt, schema, temperature, system, Math.max(0, ms), keepAlive, numPredict);
    }

    /** 모델을 메모리에 두는 시간(Ollama keep_alive, 예 "30m"). null 이면 보내지 않는다. 형식 검사는 클라이언트가 한다. */
    public LlmRequest<T> withKeepAlive(String v) {
        return new LlmRequest<>(prompt, schema, temperature, system, deadlineMs, v, numPredict);
    }

    /** 출력 토큰 상한(Ollama options.num_predict). 0 이하는 보내지 않는다. */
    public LlmRequest<T> withNumPredict(int n) {
        return new LlmRequest<>(prompt, schema, temperature, system, deadlineMs, keepAlive, Math.max(0, n));
    }

    public String getKeepAlive() { return keepAlive; }

    public int getNumPredict() { return numPredict; }

    public String getPrompt() { return prompt; }

    public Class<T> getSchema() { return schema; }

    public double getTemperature() { return temperature; }

    public String getSystem() { return system; }

    public int getDeadlineMs() { return deadlineMs; }
}
