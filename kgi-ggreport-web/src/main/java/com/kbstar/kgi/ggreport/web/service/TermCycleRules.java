package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.kbstar.kgi.ggreport.web.domain.BankContract;
import com.kbstar.kgi.ggreport.web.support.Pii;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * 협약 주기(NEXT 171, 사용자 12-12) — 금고 약정 회차로 예측하고 직접 값과 합쳐 '쓸 주기'를 정한다. DB 없이 시험한다.
 * 예측 = 039 최신 유효(SAVE) 줄 중 시작·끝이 모두 읽히는 줄을 순위 묶음(1금고·단수 → 2금고 → 순위 없음·공동)의 첫 묶음에서 골라
 *   같은 기간은 한 회차로 세고, 회차별 약정 기간(개월)의 평균을 년으로 반올림(x.5 올림). 6개월 미만·20년 초과는 오입력으로 보고 뺀다.
 * 쓸 주기 순서 = 직접 값 > 예측 > 기관 자료 TERM > 없음. TERM 은 출처 미확인이라 예측 아래(planner 12-12) —
 *   data-auditor 가 출처를 확인하면 RECORD_ABOVE_ESTIMATE 를 true 로(화면규칙 73행 '출처 있는 자료값' 자리).
 * 'AI 추측'은 화면 표시명일 뿐 규칙 계산이다(00_공통 124행 — 운영 AI 끄기 대상 아님). 오류 문구에 입력값을 싣지 않는다.
 */
final class TermCycleRules {

    static final int YEARS_MIN = 1, YEARS_MAX = 10;
    static final int ROUND_MONTHS_MIN = 6, ROUND_MONTHS_MAX = 240;
    static final int CYCLE_MAX = 20;   // NoticeDueRules.expected 의 상한과 같다
    static final int REASON_MAX = 100;
    static final boolean RECORD_ABOVE_ESTIMATE = false;
    static final String SRC_MANUAL = "manual", SRC_ESTIMATE = "estimate", SRC_RECORD = "record", SRC_NONE = "none";
    static final String ACTION_SAVE = "SAVE", ACTION_RESET = "RESET";
    static final String YEARS_MSG = "협약 주기는 1~10년 사이의 정수로 적으세요.";
    static final String REASON_REQUIRED = "근거를 한 줄 적으세요(공고 번호·조례·기관 확인 등).";
    static final String REASON_CHAR = "근거에 쓸 수 없는 문자가 있습니다. 한 줄로 적으세요.";
    static final String REASON_PII = "근거에 주민등록번호·전화번호 같은 개인정보를 적을 수 없습니다.";
    static final String REASON_PERSON = "근거에 사람 이름과 직함을 적지 마세요. 부서 이름으로 적으세요.";
    private static final Pattern TERM = Pattern.compile("\\d{4}(-\\d{2}(-\\d{2})?)?");
    private static final List<List<String>> RANK_GROUPS = Collections.unmodifiableList(Arrays.asList(
            Arrays.asList("FIRST", "SINGLE"), Collections.singletonList("SECOND"), Arrays.asList("NONE", "JOINT")));
    private static final String[] GROUP_NAMES = {"first", "second", "other"};

    private TermCycleRules() {
    }

    static final class Round {
        final String from;
        final String to;
        final int months;

        Round(String from, String to, int months) {
            this.from = from;
            this.to = to;
            this.months = months;
        }
    }

    static final class Estimate {
        final List<Round> rounds;
        final double avgYears;
        final int years;
        final String rankGroup;

        Estimate(List<Round> rounds, double avgYears, int years, String rankGroup) {
            this.rounds = rounds;
            this.avgYears = avgYears;
            this.years = years;
            this.rankGroup = rankGroup;
        }
    }

    static final class Effective {
        final Integer years;
        final String source;

        Effective(Integer years, String source) {
            this.years = years;
            this.source = source;
        }

        boolean estimated() {
            return SRC_ESTIMATE.equals(source);
        }
    }

    /** 한 줄의 약정 기간 → 회차. 읽을 수 없거나 끝이 시작보다 앞이거나 기간이 6개월 미만·20년 초과면 null. */
    static Round round(String from, String to) {
        String f = from == null ? null : from.trim();
        String t = to == null ? null : to.trim();
        if (f == null || t == null || !TERM.matcher(f).matches() || !TERM.matcher(t).matches()) {
            return null;
        }
        try {
            LocalDate s = BankContractRules.start(f);
            LocalDate e = BankContractRules.end(t);
            if (e.isBefore(s)) {
                return null;
            }
            long m = ChronoUnit.MONTHS.between(s, e.plusDays(1));   // 2015-01-01~2018-12-31 = 48
            if (m < ROUND_MONTHS_MIN || m > ROUND_MONTHS_MAX) {
                return null;
            }
            return new Round(f, t, (int) m);
        } catch (RuntimeException ex) {   // 없는 날짜 등 — 회차로 세지 않는다
            return null;
        }
    }

    /** 예측. 쓸 수 있는 회차가 하나도 없으면 null(근거 없는 값을 만들지 않는다 — 화면 '미확인'). */
    static Estimate estimate(List<BankContract> lines) {
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        for (int g = 0; g < RANK_GROUPS.size(); g++) {
            Map<String, Round> uniq = new TreeMap<String, Round>();   // 시작일·끝일 순, 같은 기간은 하나(공동 지정 여러 은행 등)
            for (BankContract c : lines) {
                if (c == null || !RANK_GROUPS.get(g).contains(c.getRankCd())) {
                    continue;
                }
                Round r = round(c.getTermFrom(), c.getTermTo());
                if (r != null) {
                    uniq.put(BankContractRules.start(r.from) + "|" + BankContractRules.end(r.to), r);
                }
            }
            if (uniq.isEmpty()) {
                continue;
            }
            long sum = 0;
            for (Round r : uniq.values()) {
                sum += r.months;
            }
            double avg = sum / (12.0 * uniq.size());
            int years = (int) Math.min(CYCLE_MAX, Math.max(1, Math.floor(avg + 0.5)));
            return new Estimate(new ArrayList<Round>(uniq.values()), Math.round(avg * 10) / 10.0, years, GROUP_NAMES[g]);
        }
        return null;
    }

    /** 쓸 주기 — 직접 값 > (예측 | 기관 자료 TERM, RECORD_ABOVE_ESTIMATE 로 순서) > 없음. TERM 은 1~20 일 때만. */
    static Effective resolve(Integer manual, Estimate est, Integer record) {
        if (manual != null) {
            return new Effective(manual, SRC_MANUAL);
        }
        Integer rec = record != null && record >= 1 && record <= CYCLE_MAX ? record : null;
        if (RECORD_ABOVE_ESTIMATE && rec != null) {
            return new Effective(rec, SRC_RECORD);
        }
        if (est != null) {
            return new Effective(est.years, SRC_ESTIMATE);
        }
        if (rec != null) {
            return new Effective(rec, SRC_RECORD);
        }
        return new Effective(null, SRC_NONE);
    }

    /** 본문의 term_years 노드 — JSON 정수만 받는다(3.9·"5"·true 는 400, 값을 깎지 않는다). */
    static int years(JsonNode node) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToInt()) {
            throw NoticeRoundRules.bad("term_years", YEARS_MSG);
        }
        return years(Integer.valueOf(node.intValue()));
    }

    static int years(Integer raw) {
        if (raw == null || raw < YEARS_MIN || raw > YEARS_MAX) {
            throw NoticeRoundRules.bad("term_years", YEARS_MSG);
        }
        return raw;
    }

    /** 한 줄 100자(코드 포인트), 제어·서식·줄 구분 문자 거부, 개인정보·사람 이름+직함 거부. 비면 required 일 때 400, 아니면 null. */
    static String reason(String raw, boolean required) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) {
            if (required) {
                throw NoticeRoundRules.bad("reason", REASON_REQUIRED);
            }
            return null;
        }
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            int ty = Character.getType(cp);
            if (Character.isISOControl(cp) || ty == Character.FORMAT || ty == Character.LINE_SEPARATOR
                    || ty == Character.PARAGRAPH_SEPARATOR || ty == Character.SURROGATE) {
                throw NoticeRoundRules.bad("reason", REASON_CHAR);
            }
        }
        int n = s.codePointCount(0, s.length());
        if (n > REASON_MAX) {
            throw NoticeRoundRules.bad("reason", "근거는 100자까지 적을 수 있습니다(지금 " + n + "자).");
        }
        boolean pii;
        try {
            pii = !Pii.scanLoose(s).isEmpty() || !Pii.scanExternal(s).isEmpty();
        } catch (Pii.ScanTimeoutException e) {
            pii = true;   // 100자라 사실상 오지 않는다 — 확인하지 못하면 받지 않는다
        }
        if (pii) {
            throw NoticeRoundRules.bad("reason", REASON_PII);
        }
        if (BankContractRules.hasPersonName(s)) {
            throw NoticeRoundRules.bad("reason", REASON_PERSON);
        }
        return s;
    }
}
