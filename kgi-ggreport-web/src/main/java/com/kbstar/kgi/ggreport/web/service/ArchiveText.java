package com.kbstar.kgi.ggreport.web.service;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 기관 아카이브 검색(121)의 글 도우미 — 질문 쪼개기·순위 점수·발췌·개인정보 형태 가림·숫자 근거 검사. 상태 없음(정적), DB·권한을 모른다.
 *
 * <p>숫자 검사({@link #grounded})는 부분 문자열이 아니라 <b>숫자 집합</b>으로 비교한다(security M-5) — 문장의 "2.35" 가
 * 본문 "12.35" 의 일부라서 통과하는 일이 없다. 한글 수사(일이삼…십백천만억조)가 든 문장은 비교할 수 없으므로 버린다
 * (글자 {@code 구조} 같은 낱말도 걸릴 수 있는 보수적 규칙 — 버려도 발췌 답으로 대체될 뿐이다).
 */
public final class ArchiveText {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");
    public static final int SENTENCE_MAX = 300;

    private static final Pattern SPLIT = Pattern.compile("[^가-힣A-Za-z0-9.%]+");
    private static final Set<String> STOP = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "어떻게", "무엇", "무엇을", "뭐", "언제", "누가", "누구", "왜", "관련", "내용", "기록", "알려", "알려줘", "알려주세요",
            "있나요", "있는지", "있어", "어떤", "어디", "대해", "대한", "해줘", "해주세요", "보여줘", "찾아줘", "무슨", "그리고", "그런",
            "가림", "이름")));   // [가림]·[이름] 가림 표시 자체는 검색어가 아니다(회의록 본문의 가림 표시와 모두 일치해 버린다)
    /** 끝 조사 — 긴 것부터. 한 번만 떼고, 남는 글자가 2자 이상일 때만 뗀다. */
    private static final String[] JOSA = {"에서", "까지", "부터", "으로", "은", "는", "이", "가", "을", "를", "에", "의", "로", "와", "과", "도", "요"};

    private static final Pattern NUM = Pattern.compile("\\d[\\d,]*(?:\\.\\d+)?");
    /** 숫자뿐인 낱말(2026·11·24·2.35%) — 내용어 일치로 세지 않는다. 숫자의 근거는 grounded 가 따로 본다. */
    private static final Pattern NUMERIC_TOKEN = Pattern.compile("[0-9.%]+");
    /**
     * 한글 수사 — 수사 글자 2자 이상이 이어지고 그 안에 단위(십백천만억조)가 하나 이상. 단위만('십억·백만·천만')도, 한글 바로 뒤에 붙은 것('합계이십억원')도 잡는다.
     * 단위 없는 '이사'(이사회)는 잡지 않는다. '조사'·'구조'·'사천' 같은 낱말은 잡힐 수 있다 — 그 경우는 발췌 답으로 대체될 뿐이라 허용한다.
     */
    private static final Pattern KO_NUMERAL = Pattern.compile("(?=[일이삼사오육칠팔구십백천만억조]{2})[일이삼사오육칠팔구십백천만억조]*[십백천만억조][일이삼사오육칠팔구십백천만억조]*");
    /** 날짜 모양(yyyy-MM-dd 또는 MM-dd) — 한 덩어리로 다룬다(날짜 속 30 이 '30억' 근거가 되지 않게). */
    private static final Pattern DATE_LIKE = Pattern.compile("(?<![\\d.\\-])(?:\\d{4}-)?\\d{2}-\\d{2}(?![\\d\\-])");
    private static final char KEEP = (char) 0xE000;   // 사설 영역 글자 — 날짜 자리표시자

    private static final Pattern JUMIN = Pattern.compile("(?<!\\d)\\d{6}[-\\s]?[1-8]\\d{6}(?!\\d)");
    private static final Pattern CARD = Pattern.compile("(?<!\\d)(?:\\d{4}[-\\s]?){3}\\d{4}(?!\\d)");
    private static final Pattern MOBILE = Pattern.compile("(?<!\\d)01[016789][-.\\s/_,~]?\\d{3,4}[-.\\s/_,~]?\\d{4}(?!\\d)");
    private static final Pattern LANDLINE = Pattern.compile("(?<!\\d)0(?:2|[3-6]\\d)[-.\\s/_,~)]?\\s?\\d{3,4}[-.\\s/_,~]\\d{4}(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}");
    private static final Pattern ACCOUNT = Pattern.compile("(?<!\\d)\\d{2,6}[-\\s]\\d{2,6}[-\\s]\\d{2,8}(?:[-\\s]\\d{1,4})?(?!\\d)");
    private static final Pattern LONG_DIGITS = Pattern.compile("(?<![\\d.,])\\d{10,}(?!\\d)");
    public static final String MASK = "[가림]";

    private ArchiveText() {
    }

    // ── 질문 쪼개기·순위 ──

    /** 질문 → 검색 낱말(중복 없음, 소문자). 2자 미만·불용어는 버리고 끝 조사는 한 번만 뗀다. */
    public static List<String> tokens(String question) {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        if (question == null) {
            return new ArrayList<String>(out);
        }
        for (String raw : SPLIT.split(question)) {
            String t = raw;
            while (t.endsWith(".")) {
                t = t.substring(0, t.length() - 1);
            }
            if (t.length() < 2) {
                continue;
            }
            t = t.toLowerCase(Locale.ROOT);
            if (STOP.contains(t)) {
                continue;
            }
            for (String j : JOSA) {
                if (t.endsWith(j) && t.length() - j.length() >= 2) {
                    t = t.substring(0, t.length() - j.length());
                    break;
                }
            }
            if (t.length() >= 2 && !STOP.contains(t)) {
                out.add(t);
            }
        }
        return new ArrayList<String>(out);
    }

    /** 서술어 꼴 낱말(바뀌었나·정해졌나·됐나·바뀌었는지·어땠어) — 순위·표시 낱말이 못 된다(tokens 는 그대로 두고 호출자가 거른다, 저장된 rank_idx 자리 번호 보존). */
    private static final Pattern PREDICATE = Pattern.compile(
            ".*(었나|았나|였나|했나|됐나|졌나|랐나|는지|인지|던지|었어|았어|였어|했어|됐어|졌어|랐어|꿨나|꿨어|거지|었지|았지)|어땠어|어땠나|어땠을까|어떻게됐나");

    public static boolean isPredicate(String token) {
        return token != null && PREDICATE.matcher(token).matches();
    }

    /** 본문에 든 낱말 수(대소문자 무시). */
    public static int score(List<String> tokens, String text) {
        if (tokens == null || tokens.isEmpty() || text == null) {
            return 0;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        int n = 0;
        for (String t : tokens) {
            if (lower.contains(t)) {
                n++;
            }
        }
        return n;
    }

    /**
     * 희귀어 가중(NEXT 233 1d) — 낱말 t 가 든 기록이 df 개(전체 N)면 w = 1 + ln((N+1)/(df+1)). 모두에 든 낱말은 1, 드문 낱말일수록 크다.
     * 순위의 주 키는 든 낱말 수이고 이 값은 같은 수끼리의 동률 깨기에만 쓴다. lows = 소문자로 만든 기록 본문들.
     */
    static Map<String, Double> idfWeights(List<String> tokens, List<String> lows) {
        Map<String, Double> w = new HashMap<String, Double>();
        if (tokens == null) {
            return w;
        }
        int n = lows == null ? 0 : lows.size();
        for (String t : tokens) {
            if (w.containsKey(t)) {
                continue;
            }
            int df = 0;
            if (lows != null) {
                for (String s : lows) {
                    if (s.contains(t)) {
                        df++;
                    }
                }
            }
            w.put(t, Double.valueOf(1.0 + Math.log((n + 1.0) / (df + 1.0))));
        }
        return w;
    }

    /** 본문에 든 낱말의 가중 합(소문자 본문). */
    static double weightedScore(List<String> tokens, Map<String, Double> w, String lower) {
        double s = 0;
        if (tokens == null || lower == null) {
            return s;
        }
        for (String t : tokens) {
            if (lower.contains(t)) {
                Double x = w.get(t);
                s += x == null ? 1.0 : x.doubleValue();
            }
        }
        return s;
    }

    /** 첫 일치 위치의 앞 60자·뒤 100자(자르면 '…'). 일치가 없으면 앞 160자. 줄바꿈·연속 공백은 한 칸으로. */
    public static String snippet(String text, List<String> tokens) {
        if (text == null) {
            return "";
        }
        String s = text.replaceAll("\\s+", " ").trim();
        String lower = s.toLowerCase(Locale.ROOT);
        int hit = -1;
        if (tokens != null) {
            for (String t : tokens) {
                int i = lower.indexOf(t);
                if (i >= 0 && (hit < 0 || i < hit)) {
                    hit = i;
                }
            }
        }
        int from = hit < 0 ? 0 : Math.max(0, hit - 60);
        int to = hit < 0 ? Math.min(s.length(), 160) : Math.min(s.length(), hit + 100);
        String body = s.substring(from, to);
        return (from > 0 ? "…" : "") + body + (to < s.length() ? "…" : "");
    }

    /** 공백·끝 물음표·마침표를 지운 소문자 — 예시 질문 일치 비교용. */
    public static String normalizeQuestion(String q) {
        if (q == null) {
            return "";
        }
        String s = q.replaceAll("\\s+", "");
        while (!s.isEmpty() && (s.endsWith("?") || s.endsWith("？") || s.endsWith("."))) {
            s = s.substring(0, s.length() - 1);
        }
        return s.toLowerCase(Locale.ROOT);
    }

    // ── 개인정보 형태 가림(저장 전 질문) ──

    /** 주민번호·카드·전화·이메일·계좌 형태를 [가림] 으로. 날짜(2026-12-18)·금리(2.35)는 건드리지 않는다. */
    public static String maskPii(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String s = JUMIN.matcher(text).replaceAll(Matcher.quoteReplacement(MASK));
        s = CARD.matcher(s).replaceAll(Matcher.quoteReplacement(MASK));
        s = MOBILE.matcher(s).replaceAll(Matcher.quoteReplacement(MASK));
        s = LANDLINE.matcher(s).replaceAll(Matcher.quoteReplacement(MASK));
        s = EMAIL.matcher(s).replaceAll(Matcher.quoteReplacement(MASK));
        // 날짜 둘이 이어진 글('2026-12-18 2026-12-19')을 계좌로 오인해 가리지 않게 — 날짜 모양은 잠시 자리표시자로 바꿔 둔다
        s = s.replace(KEEP, ' ');
        List<String> dates = new ArrayList<String>();
        Matcher dm = DATE_LIKE.matcher(s);
        StringBuffer held = new StringBuffer();
        while (dm.find()) {
            dates.add(dm.group());
            dm.appendReplacement(held, Matcher.quoteReplacement(String.valueOf(KEEP)));
        }
        dm.appendTail(held);
        s = replaceIfManyDigits(ACCOUNT, held.toString());
        if (!dates.isEmpty()) {
            StringBuilder back = new StringBuilder();
            int k = 0;
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                back.append(ch == KEEP && k < dates.size() ? dates.get(k++) : String.valueOf(ch));
            }
            s = back.toString();
        }
        s = LONG_DIGITS.matcher(s).replaceAll(Matcher.quoteReplacement(MASK));
        return s;
    }

    /** 숫자가 10자리 이상인 일치만 가린다(계좌 형태 — 날짜·짧은 번호는 남긴다). */
    private static String replaceIfManyDigits(Pattern p, String s) {
        Matcher m = p.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String g = m.group();
            int digits = 0;
            for (int i = 0; i < g.length(); i++) {
                if (Character.isDigit(g.charAt(i))) {
                    digits++;
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(digits >= 10 ? MASK : g));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // ── 숫자 근거 검사 ──

    /** 글에서 뽑은 숫자 집합(쉼표 제거). 부분 문자열이 아니라 한 덩어리 숫자 단위다. */
    public static Set<String> numbers(String s) {
        Set<String> out = new HashSet<String>();
        if (s == null) {
            return out;
        }
        // 날짜 모양은 한 덩어리 항목('D'+날짜)으로 담고 숫자 뽑기에서는 뺀다 — 날짜 속 숫자가 다른 숫자의 근거가 되지 않는다
        // '2026년 11월 24일' 같은 한글 날짜는 먼저 yyyy-MM-dd 로 맞춘다(양쪽 글 모두 — 근거가 있는데 버려지지 않게)
        Matcher dm = DATE_LIKE.matcher(normalizeKoDates(s));
        StringBuffer rest = new StringBuffer();
        while (dm.find()) {
            out.add("D" + dm.group());
            dm.appendReplacement(rest, " ");
        }
        dm.appendTail(rest);
        Matcher m = NUM.matcher(rest);
        while (m.find()) {
            out.add(m.group().replace(",", ""));
        }
        return out;
    }

    private static final Pattern KO_DATE = Pattern.compile("(20\\d{2})\\s*년\\s*(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일");

    /** '2026년 11월 24일' → '2026-11-24'. 숫자 근거 비교 전에 양쪽 글에 적용한다. */
    static String normalizeKoDates(String s) {
        if (s == null) {
            return null;
        }
        Matcher m = KO_DATE.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String rep = String.format(Locale.ROOT, "%s-%02d-%02d", m.group(1), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * 문장에 질문 낱말이 아닌 내용어가 인용 본문에 하나 이상 있는가(security M-4). {@code excluded} 는 질문 낱말·해석한 기관 이름·서버 본문 틀의
     * 고정 낱말 등 '빼는 낱말'이다 — 호출자가 합집합으로 넘긴다. 인용 본문이 없으면 거짓.
     */
    public static boolean contentOverlap(String sentence, Collection<String> excluded, Collection<String> citedTexts) {
        return contentOverlap(sentence, excluded, citedTexts, 1);
    }

    /** {@link #contentOverlap(String, Collection, Collection)} 의 일치 수 기준판 — 빼는 낱말을 뺀 내용어가 minHits 개 이상 있어야 참(security N-2). */
    public static boolean contentOverlap(String sentence, Collection<String> excluded, Collection<String> citedTexts, int minHits) {
        if (citedTexts == null || citedTexts.isEmpty()) {
            return false;
        }
        Set<String> q = new HashSet<String>(excluded == null ? Collections.<String>emptyList() : excluded);
        StringBuilder h = new StringBuilder();
        for (String t : citedTexts) {
            h.append(t == null ? "" : t).append('\n');
        }
        String hay = h.toString().toLowerCase(Locale.ROOT);
        int need = Math.max(1, minHits);
        int hits = 0;
        boolean hasNumber = false;
        for (String t : tokens(sentence)) {
            if (NUMERIC_TOKEN.matcher(t).matches()) {   // 날짜 조각·금리 숫자만으로 통과하지 않게
                hasNumber = true;
                continue;
            }
            if (!q.contains(t) && hay.contains(t)) {
                hits++;
            }
        }
        // 숫자가 든 문장은 숫자 검사(grounded)가 근거를 하나 잡아 주므로 내용어 1개가 덜 있어도 된다. 그래도 숫자 아닌 내용어 1개는 있어야 한다.
        return hits >= need || (hasNumber && hits >= Math.max(1, need - 1));
    }

    /** 프롬프트에 넣기 전 정화 — 대괄호는 전각, 구분 표식 '&lt;&lt;'·'&gt;&gt;' 무력화, 제어문자(줄바꿈 제외) 제거, 길이 상한. */
    public static String promptSafe(String s, int max) {
        String t = s == null ? "" : s.replaceAll("[\\p{Cc}&&[^\\n]]", " ")
                .replace('[', '［').replace(']', '］').replace("<<", "« ").replace(">>", " »")
                .replaceAll("\\n{3,}", "\n\n").trim();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }

    private static final Pattern STORY_DATE = Pattern.compile("^\\s*\\((\\d{4}-\\d{2}-\\d{2})\\)");

    /** 메모 본문 첫머리 '(yyyy-MM-dd)' 이야기 날짜. 없거나 달력에 없는 날이면 null. */
    public static String storyDate(String text) {
        Matcher m = STORY_DATE.matcher(text == null ? "" : text);
        if (!m.find()) {
            return null;
        }
        try {
            return java.time.LocalDate.parse(m.group(1)).toString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static boolean hasKoreanNumeral(String s) {
        return s != null && KO_NUMERAL.matcher(s).find();
    }

    /** 한글 수사 꼴 가운데 근거 없는 것이 있는가 — 두 글자 꼴('조사'·'구조'·'백만')이 인용 본문에 글자 그대로 있으면 옮겨 적은 낱말로 본다. 세 글자 이상은 늘 참. */
    static boolean koreanNumeralUngrounded(String s, Collection<String> citedTexts) {
        Matcher m = KO_NUMERAL.matcher(s);
        while (m.find()) {
            String g = m.group();
            if (g.length() != 2) {
                return true;
            }
            int from = m.start();
            while (from > 0 && (Character.isDigit(s.charAt(from - 1)) || (s.charAt(from - 1) == ',' && from > 1 && Character.isDigit(s.charAt(from - 2))))) {
                from--;   // security C3: 숫자가 붙어 있으면 '숫자+수사' 덩어리 전체가 본문에 있어야 한다
            }
            String chunk = s.substring(from, m.end());
            boolean seen = false;
            for (String t : citedTexts) {
                if (t != null && t.contains(chunk)) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                return true;
            }
        }
        return false;
    }

    /**
     * 문장이 인용 본문에 근거하는가 — 300자 이하·인용 1개 이상·한글 수사 없음·문장의 숫자가 모두 인용 본문의 숫자 집합 안에 있음.
     * 숫자가 없는 문장은 숫자 조건을 통과한다(출처 조건만 본다).
     */
    public static boolean grounded(String sentence, Collection<String> citedTexts) {
        if (sentence == null || citedTexts == null || citedTexts.isEmpty()) {
            return false;
        }
        String s = sentence.trim();
        if (s.isEmpty() || s.length() > SENTENCE_MAX || koreanNumeralUngrounded(s, citedTexts)) {
            return false;
        }
        Set<String> have = new HashSet<String>();
        for (String t : citedTexts) {
            have.addAll(numbers(t));
        }
        return have.containsAll(numbers(s));
    }

    // ── 시각 ──

    /** 저장 시각(UTC ISO) → 한국 날짜(yyyy-MM-dd). 읽지 못하면 앞 10자. */
    public static String kstDate(String iso) {
        if (iso == null || iso.isEmpty()) {
            return "";
        }
        try {
            return OffsetDateTime.parse(iso).atZoneSameInstant(KST).toLocalDate().toString();
        } catch (RuntimeException e) {
            return iso.length() >= 10 ? iso.substring(0, 10) : iso;
        }
    }
}
