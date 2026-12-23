package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.kbstar.kgi.ggreport.web.domain.InstNameRow;
import com.kbstar.kgi.ggreport.web.mapper.ArchiveMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 기관 아카이브 검색(121)의 질문 해석 — 질문 문장 → 기관·기록 종류·기간(사용자 12-20 archive-15: 거르기 칸 없음, '작년'은 묻는 날 KST 기준 전년).
 * 기관은 {@link InstNameMatcher}(정식 이름만 — 약칭 사전 없음, 사용자 11-20). 옛 요청 본문의 거르기 값이 있으면 그 값이 먼저다(하위 호환).
 * 상태는 기관 이름 사전 캐시(10분)뿐이다.
 *
 * <p>⚠️ 해석은 편의 기능이지 권한이 아니다 — 권한은 조각을 모을 때 따로 거른다(해석이 어떻든 권한 밖 기록은 풀에 들어가지 않는다).
 * ATTEND(주요 일정·참석, NEXT 233 1-b)는 질문 낱말로만 켠다 — '전 종류'(kinds 빈 값)·본문 거르기(KINDS)에는 들지 않는다.
 */
@Component
public class ArchiveQueryIntent {

    public static final List<String> KINDS = Collections.unmodifiableList(Arrays.asList("MEMO", "MINUTES", "SELECTION", "PLAN"));
    /** 주요 일정·참석 — 행사별 일정 화면과 같은 판정(ArchiveSearchService.Ctx.attendRows). */
    public static final String ATTEND = "ATTEND";
    /** 저장·이어받기·해석 한 줄이 아는 종류 전부. F_KINDS(121, 40자) 최장 "MEMO,MINUTES,SELECTION,PLAN,ATTEND" = 34자. */
    static final List<String> ALL_KINDS = Collections.unmodifiableList(Arrays.asList("MEMO", "MINUTES", "SELECTION", "PLAN", ATTEND));
    /**
     * 낱말 '일정'은 단순 포함으로 찾지 않는다(security 12-23) — '일정액·일정한·일정하·일정비·일정(공백 있든 없든) 비율·부분·수준·금액·기간·액·량·률'은
     * 행사 일정이 아니다. 이런 질문이 ATTEND 로 바뀌면 이력 확인이 빠지기 때문이다.
     */
    private static final Pattern SCHEDULE_WORD = Pattern.compile("일정(?!액|한|하|비|\\s*(?:비율|부분|수준|금액|기간|액|량|률))");
    static final String QUESTION = "QUESTION";
    static final String FILTER = "FILTER";
    static final String NONE = "NONE";
    /** 앞 질의(같은 대화·내 것·30분 안)의 서버 기록에서 이어받은 값(사용자 12-21). */
    static final String INHERIT = "INHERIT";
    static final int MAX_INST = 3;
    static final int MAX_YEARS = 5;
    private static final long DICT_TTL_MS = 600_000L;

    private static final String[][] KIND_WORDS = {
            {"SELECTION", "선정", "협약", "약정", "낙찰", "유찰", "주거래", "정해졌", "정해진"},   // 단독 '은행'·'금고'는 뺐다 — 거의 모든 질문에 들어가고 은행 이름(신한은행)을 지운다(qa P1-1)
            {"PLAN", "사업계획", "주요사업", "예산", "계획"},
            {"MINUTES", "회의록", "이사회", "발언"},
            {"MEMO", "메모", "의견"},
            {"ATTEND", "참석", "불참", "장소", "협약식", "몇 시", "몇시"}};   // '일정'은 SCHEDULE_WORD 로 따로 찾는다
    /** 앞에서부터 찾고 찾은 자리는 지운다(재작년 ⊃ 작년, 지지난해 ⊃ 지난해, 전년도 ⊃ 전년). */
    private static final String[][] REL = {{"재작년", "-2"}, {"지지난해", "-2"}, {"작년", "-1"}, {"지난해", "-1"},
            {"전년도", "-1"}, {"전년", "-1"}, {"올해", "0"}, {"금년", "0"}, {"이번해", "0"}, {"당해", "0"}};
    private static final Pattern YEAR = Pattern.compile("(20\\d{2})년도?(상반기|하반기)?");
    /** 'N월 M일'(공백 없앤 글) — 앞이 숫자면 금액·연도 꼴이라 제외한다. */
    private static final Pattern MONTH_DAY = Pattern.compile("(?<!\\d)(1[0-2]|0?[1-9])월(3[01]|[12]\\d|0?[1-9])일");
    /** 순위 낱말에서 빼는 말(기간·지시어). */
    private static final Set<String> SOFT_STOP = new HashSet<String>(Arrays.asList("지난번", "최근", "결과", "현황", "어디", "정리", "우리", "금고", "은행", "이유", "내용", "관련", "알려줘", "무엇",
            "그럼", "그러면", "기관", "그기관", "거기", "해당", "그건", "그거", "그것", "이어서", "어때",
            "회차", "직전", "이전", "전회차", "직전회차", "이전회차", "지난회차", "앞회차", "어땠어"));   // 직전 회차 낱말(12-21 사용자: 날짜가 아니라 직전 회차) — 순위 낱말이 못 된다
    /** '지난번'·'그 전 회차'·'직전 회차' — 날짜 기간이 아니라 직전 회차로 읽는다(공백 없앤 글에서 찾는다). */
    private static final String[] PREV_ROUND = {"지난번", "전회차", "지난회차", "앞회차", "직전약정", "그전약정", "이전약정", "직전공고", "이전공고"};   // 후속 질문 지시어('그 기관 메모는?'의 '기관'이 순위 낱말이 되지 않게, 12-21) / 단독 '금고'·'은행'은 이 시스템 거의 모든 질문에 있어 순위 낱말이 못 된다(신한은행 같은 이름은 남는다)

    /** 해석 결과 한 건 — 한 번의 검색 동안만 쓴다. */
    public static final class Intent {
        final List<String> instIds = new ArrayList<String>();
        final List<String> instNames = new ArrayList<String>();
        final List<String> instNorms = new ArrayList<String>();   // 정규화한 일치 글자(순위 낱말에서 뺀다)
        final Set<String> kinds = new LinkedHashSet<String>();    // 비면 전 종류
        final Set<String> kindHits = new HashSet<String>();
        final Set<String> relHits = new HashSet<String>();
        String from;
        String to;
        String periodLabel;
        String instSource = NONE;
        String kindSource = NONE;
        String periodSource = NONE;
        boolean kindsRelaxed;
        boolean browse;
        /** '지난번'·'그 전 회차' — 직전 회차로 이해했다(날짜 기간이 아님). 해석 한 줄에 밝힌다. */
        boolean prevRound;
        /** 기관처럼 보이는 낱말(…공단·공사·재단·원·청)이 있는데 어느 기관과도 맞지 않으면 그 낱말 — 이때는 다른 기관 기록으로 답하지 않는다. */
        String unmatchedInstitution;

        boolean kindOk(String k) {
            return kinds.isEmpty() || kinds.contains(k);
        }

        boolean instOk(String id) {
            return instIds.isEmpty() || (id != null && instIds.contains(id));
        }

        String singleInst() {
            return instIds.size() == 1 ? instIds.get(0) : null;
        }

        boolean fromQuestion() {
            return read(instSource) || read(kindSource);
        }

        /** 해석 한 줄·되묻기에 보일 기관 이름 — 질문·이어받기·고르기로 정해진 것만(본문 거르기 id 의 이름은 내지 않는다). */
        List<String> shownNames() {
            return read(instSource) ? new ArrayList<String>(instNames) : new ArrayList<String>();
        }

        /** 거르기에 쓰는 종류(전 종류면 전부). */
        String kindsCsv() {
            StringBuilder b = new StringBuilder();
            for (String k : ALL_KINDS) {
                if (ATTEND.equals(k) ? kinds.contains(k) : kindOk(k)) {
                    b.append(b.length() == 0 ? "" : ",").append(k);
                }
            }
            return b.toString();
        }

        /** 기록 날짜(yyyy-MM-dd)가 기간 안인가 — 기간이 없으면 참, 날짜가 없으면 거짓. */
        boolean inPeriod(String d) {
            if (from == null && to == null) {
                return true;
            }
            if (d == null || d.length() < 10) {
                return false;
            }
            String x = d.substring(0, 10);
            return (from == null || x.compareTo(from) >= 0) && (to == null || x.compareTo(to) <= 0);
        }

        /** [a,b] 구간이 기간과 겹치는가(a·b 는 null 가능). */
        boolean overlaps(String a, String b) {
            if (from == null && to == null) {
                return true;
            }
            String lo = a == null || a.length() < 10 ? "0000-00-00" : a.substring(0, 10);
            String hi = b == null || b.length() < 10 ? "9999-12-31" : b.substring(0, 10);
            return (to == null || lo.compareTo(to) <= 0) && (from == null || hi.compareTo(from) >= 0);
        }

        public List<String> getInstIds() { return instIds; }
        public Set<String> getKinds() { return kinds; }
        public String getFrom() { return from; }
        public String getTo() { return to; }
        public String getPeriodLabel() { return periodLabel; }
        public boolean isKindsRelaxed() { return kindsRelaxed; }
        public boolean isBrowse() { return browse; }
        public String getInstSource() { return instSource; }
        public String getKindSource() { return kindSource; }
        public String getPeriodSource() { return periodSource; }

        /** 응답 키 'intent' — 기관 이름은 질문에서 읽은 기관일 때만 싣는다(본문으로 준 기관 id 의 이름을 돌려주지 않는다). */
        Map<String, Object> view() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            List<Object> insts = new ArrayList<Object>();
            for (int i = 0; i < instIds.size(); i++) {
                Map<String, Object> e = new LinkedHashMap<String, Object>();
                e.put("institution_id", instIds.get(i));
                e.put("institution_name", read(instSource) && i < instNames.size() ? instNames.get(i) : null);
                insts.add(e);
            }
            m.put("institutions", insts);
            m.put("kinds", new ArrayList<String>(kinds));
            m.put("date_from", from);
            m.put("date_to", to);
            m.put("period_label", periodLabel);
            Map<String, Object> src = new LinkedHashMap<String, Object>();
            src.put("institution", instSource);
            src.put("kinds", kindSource);
            src.put("period", periodSource);
            m.put("source", src);
            m.put("kinds_relaxed", Boolean.valueOf(kindsRelaxed));
            m.put("browse", Boolean.valueOf(browse));
            m.put("prev_round", Boolean.valueOf(prevRound));
            m.put("unmatched_institution", unmatchedInstitution);
            return m;
        }

        /** ANSWER_JSON 에 저장하는 모양 — 기관 id·종류·기간·출처 표시만(이름·질문 글은 넣지 않는다). */
        Map<String, Object> storeView() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("institution_ids", new ArrayList<String>(instIds));
            m.put("kinds", new ArrayList<String>(kinds));
            m.put("date_from", from);
            m.put("date_to", to);
            m.put("period_label", periodLabel);
            Map<String, Object> src = new LinkedHashMap<String, Object>();
            src.put("institution", instSource);
            src.put("kinds", kindSource);
            src.put("period", periodSource);
            m.put("source", src);
            m.put("kinds_relaxed", Boolean.valueOf(kindsRelaxed));
            m.put("browse", Boolean.valueOf(browse));
            m.put("prev_round", Boolean.valueOf(prevRound));
            m.put("unmatched_institution", unmatchedInstitution);
            return m;
        }

        /** 해석 없음 — 예시 질문 목록처럼 전 종류·전 기관·기간 없음이 필요한 곳. */
        static Intent none() {
            return new Intent();
        }
    }

    private final ArchiveMapper mapper;
    private volatile List<InstNameMatcher.Row> rows;
    private volatile long loadedAt;

    public ArchiveQueryIntent(ArchiveMapper mapper) {
        this.mapper = mapper;
    }

    /** body = 옛 요청의 거르기(검증 끝난 값, 칸이 없으면 null). */
    Intent read(String question, LocalDate today, ArchiveSearchService.Filters body) {
        return read(question, today, body, dict());
    }

    static Intent read(String question, LocalDate today, ArchiveSearchService.Filters body, List<InstNameMatcher.Row> dict) {
        Intent it = new Intent();
        String q = question == null ? "" : question;
        String flat = q.replaceAll("\\s+", "");
        // 기관
        if (body != null && body.instId != null) {
            it.instIds.add(body.instId);
            it.instSource = FILTER;
        } else {
            InstNameMatcher.Normalized nz = InstNameMatcher.normalizeWithMap(q);
            for (InstNameMatcher.Found f : InstNameMatcher.build(dict, null, true).scan(nz.text, nz.orig, q)) {
                if (!it.instIds.contains(f.instId) && it.instIds.size() < MAX_INST) {
                    it.instIds.add(f.instId);
                    it.instNorms.add(nz.text.substring(f.start, f.end));
                }
            }
            if (!it.instIds.isEmpty()) {
                it.instSource = QUESTION;
            } else {
                it.unmatchedInstitution = instLike(ArchiveText.tokens(q));
            }
        }
        for (String id : it.instIds) {
            it.instNames.add(nameOf(dict, id));
        }
        // 종류
        if (body != null && body.kinds != null) {
            it.kinds.addAll(body.kinds);
            it.kindSource = FILTER;
        } else {
            String spaced = q.replaceAll("\\s+", " ");   // 낱말 사이 공백을 건너 붙은 글자('...이 사회...')가 종류로 잡히지 않게 — 종류 낱말은 띄어쓰기를 지킨 글에서 찾는다
            String noCeremony = spaced.replace("협약식", " ");   // 행사 '협약식'의 '협약'이 금고 협약(SELECTION)으로 잡히지 않게
            for (String[] row : KIND_WORDS) {
                String src = "SELECTION".equals(row[0]) ? noCeremony : spaced;
                for (int i = 1; i < row.length; i++) {
                    if (src.contains(row[i])) {
                        it.kinds.add(row[0]);
                        it.kindHits.add(row[i]);
                    }
                }
            }
            if (SCHEDULE_WORD.matcher(spaced).find()) {
                it.kinds.add(ATTEND);
                it.kindHits.add("일정");
            }
            if (!it.kinds.isEmpty()) {
                it.kindSource = QUESTION;
            }
        }
        // 기간
        if (body != null && (body.from != null || body.to != null)) {
            it.from = body.from;
            it.to = body.to;
            it.periodSource = FILTER;
        } else {
            period(flat, today, it);
        }
        for (String w : PREV_ROUND) {
            if (flat.contains(w)) {
                it.prevRound = true;
                break;
            }
        }
        return it;
    }

    /** 상대(재작년·작년·올해…) + 절대(2025년, 2025년 상반기). 여럿이면 가장 이른 ~ 가장 늦은. 5년을 넘으면 기간을 쓰지 않는다. */
    static void period(String flat, LocalDate today, Intent it) {
        String work = flat;
        int y = today.getYear();
        String lo = null;
        String hi = null;
        List<String> labels = new ArrayList<String>();
        for (String[] r : REL) {
            int at = relIndex(work, r[0]);
            if (at < 0) {
                continue;
            }
            work = work.substring(0, at) + repeat('_', r[0].length()) + work.substring(at + r[0].length());
            int yy = y + Integer.parseInt(r[1]);
            lo = min(lo, yy + "-01-01");
            hi = max(hi, yy + "-12-31");
            labels.add(r[0] + "(" + yy + ")");
            it.relHits.add(r[0]);
        }
        Matcher m = YEAR.matcher(work);
        while (m.find()) {
            String yy = m.group(1);
            String half = m.group(2);
            String a = "하반기".equals(half) ? yy + "-07-01" : yy + "-01-01";
            String b = "상반기".equals(half) ? yy + "-06-30" : yy + "-12-31";
            lo = min(lo, a);
            hi = max(hi, b);
            labels.add(m.group());
        }
        Matcher md = MONTH_DAY.matcher(work);
        if (md.find()) {
            int yy = y;   // 질문에 연도가 하나뿐이면 그 연도, 없으면 올해
            if (lo != null && lo.substring(0, 4).equals(hi.substring(0, 4))) {
                yy = Integer.parseInt(lo.substring(0, 4));
            }
            try {
                LocalDate d = LocalDate.of(yy, Integer.parseInt(md.group(1)), Integer.parseInt(md.group(2)));
                if (lo == null && d.isAfter(today)) {
                    d = d.minusYears(1);   // 연도 말이 없는 미래 날짜는 작년으로
                }
                lo = d.toString();
                hi = lo;
                labels.clear();
                labels.add(md.group(1) + "월 " + md.group(2) + "일(" + lo + ")");
            } catch (java.time.DateTimeException e) {
                // 2월 30일 같은 값은 날짜로 읽지 않는다
            }
        }
        if (lo == null) {
            return;
        }
        if (LocalDate.parse(hi).isAfter(LocalDate.parse(lo).plusYears(MAX_YEARS))) {
            return;   // 너무 넓으면 기간 없이
        }
        it.from = lo;
        it.to = hi;
        it.periodLabel = String.join("·", labels);
        it.periodSource = QUESTION;
    }

    private static final String[] INST_SUFFIX = {"공단", "공사", "재단", "원", "청"};
    private static final String[] NOT_INST = {"직원", "위원", "의원", "사원", "요원", "조사원", "담당원", "참석원"};

    /** 기관 이름처럼 보이는 첫 낱말 — 3글자 이상이고 공단·공사·재단·원·청(교육청·개발원·진흥원 포함)으로 끝난다. 없으면 null. 직원·위원 같은 흔한 낱말은 아니다. */
    static String instLike(List<String> toks) {
        outer:
        for (String t : toks) {
            if (t.length() < 3 || !t.matches("[^0-9]+")) {   // 숫자가 든 낱말(2000만원)은 기관 이름이 아니다
                continue;
            }
            for (String x : NOT_INST) {
                if (t.endsWith(x)) {
                    continue outer;
                }
            }
            for (String s : INST_SUFFIX) {
                if (t.endsWith(s)) {
                    return t;
                }
            }
        }
        return null;
    }

    /** 상대 기간 낱말의 자리 — '당해'는 '해당해'의 뒷부분이면 건너뛴다(공백 없앤 글이라 낱말 경계를 '앞 글자'로 본다). */
    private static int relIndex(String work, String w) {
        int at = work.indexOf(w);
        while (at >= 0 && "당해".equals(w) && at > 0 && work.charAt(at - 1) == '해') {
            at = work.indexOf(w, at + 1);
        }
        return at;
    }

    /** 연도 낱말(2025·2025년·2025년도·2025년상반기, 조사만 붙은 꼴)인가 — '2000만원' 같은 금액은 아니다. */
    private static boolean isYearToken(String t) {
        return t.matches("20\\d{2}(년도?)?(상반기|하반기)?(은|는|이|가|의|에|도|부터|까지|에는)?");
    }

    /** 'N월'·'M일' 낱말(조사만 붙은 꼴 포함) — 날짜 말이라 순위 낱말이 아니다. '월'·'일'만 있는 낱말은 해당 없음. */
    private static boolean isDateToken(String t) {
        return t.matches("(1[0-2]|0?[1-9])월(은|는|에|의|에는|부터|까지)?|(3[01]|[12]\\d|0?[1-9])일(은|는|에|의|에는|부터|까지)?");
    }

    /** 종류 낱말과 같은 토큰(또는 조사만 붙은 꼴)인가 — '신한은행'처럼 낱말을 포함할 뿐인 토큰은 아니다. */
    private static boolean isKindToken(String t, String w) {
        return t.equals(w) || (t.startsWith(w) && t.length() - w.length() <= 2 && isJosa(t.substring(w.length())));
    }

    private static boolean isJosa(String s) {
        return Arrays.asList("은", "는", "이", "가", "을", "를", "의", "에", "도", "만", "서", "와", "과", "로", "으로", "에서", "나요", "까", "냐", "다").contains(s);
    }

    /** 순위 낱말 = 질문 낱말 − (기관 이름·종류 말·기간 말·SOFT_STOP). */
    static List<String> residual(List<String> toks, Intent it) {
        List<String> out = new ArrayList<String>();
        outer:
        for (String t : toks) {
            if (SOFT_STOP.contains(t) || isYearToken(t) || isDateToken(t) || ArchiveText.isPredicate(t)) {   // 서술어('바뀌었나'·'정해졌나')는 순위·표시 낱말이 아니다
                continue;
            }
            for (String n : it.instNorms) {
                if (t.contains(n) || n.contains(t)) {
                    continue outer;
                }
            }
            for (String w : it.kindHits) {
                if (isKindToken(t, w)) {
                    continue outer;
                }
            }
            for (String w : it.relHits) {
                if (t.contains(w)) {
                    continue outer;
                }
            }
            out.add(t);
        }
        return out;
    }

    /** 종류를 정한 낱말(유찰·선정·사업계획…)과 같은 질문 토큰 — 종류를 넓힐 때 순위 낱말에 되돌려 넣는다(질문 순서 유지). */
    static List<String> kindTokens(List<String> toks, Intent it) {
        List<String> out = new ArrayList<String>();
        for (String t : toks) {
            for (String w : it.kindHits) {
                if (isKindToken(t, w)) {
                    if (!out.contains(t)) {
                        out.add(t);
                    }
                    break;
                }
            }
        }
        return out;
    }

    /** 옛 질의를 다시 열 때— 저장된 해석(ANSWER_JSON.intent)을 응답 모양으로. 이름은 질문에서 읽은 기관일 때만 지금 사전에서 찾는다. */
    Map<String, Object> reopenView(JsonNode st) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        if (st == null || !st.isObject()) {
            return Intent.none().view();
        }
        String instSrc = st.path("source").path("institution").asText(NONE);
        List<Object> insts = new ArrayList<Object>();
        for (JsonNode id : st.path("institution_ids")) {
            Map<String, Object> e = new LinkedHashMap<String, Object>();
            e.put("institution_id", id.asText());
            e.put("institution_name", read(instSrc) ? nameOf(dict(), id.asText()) : null);
            insts.add(e);
        }
        List<String> ks = new ArrayList<String>();
        for (JsonNode k : st.path("kinds")) {
            ks.add(k.asText());
        }
        m.put("institutions", insts);
        m.put("kinds", ks);
        m.put("date_from", st.path("date_from").isNull() ? null : st.path("date_from").asText(null));
        m.put("date_to", st.path("date_to").isNull() ? null : st.path("date_to").asText(null));
        m.put("period_label", st.path("period_label").isNull() ? null : st.path("period_label").asText(null));
        Map<String, Object> src = new LinkedHashMap<String, Object>();
        src.put("institution", instSrc);
        src.put("kinds", st.path("source").path("kinds").asText(NONE));
        src.put("period", st.path("source").path("period").asText(NONE));
        m.put("source", src);
        m.put("kinds_relaxed", Boolean.valueOf(st.path("kinds_relaxed").asBoolean(false)));
        m.put("browse", Boolean.valueOf(st.path("browse").asBoolean(false)));
        m.put("prev_round", Boolean.valueOf(st.path("prev_round").asBoolean(false)));
        m.put("unmatched_institution", st.path("unmatched_institution").isTextual() ? st.path("unmatched_institution").asText() : null);
        return m;
    }

    /** 글 속 시점 낱말(상대: 작년·올해… / 절대: 2025년)의 {자리, 길이, 연도} — AI 답 문장의 시점 검사용(ArchiveLlm). 긴 낱말부터 찾고 찾은 자리는 가린다. */
    static List<int[]> timeWords(String text, int baseYear) {
        List<int[]> out = new ArrayList<int[]>();
        String work = text == null ? "" : text;
        for (String[] r : REL) {
            int at = relIndex(work, r[0]);
            while (at >= 0) {
                out.add(new int[]{at, r[0].length(), baseYear + Integer.parseInt(r[1])});
                work = work.substring(0, at) + repeat('_', r[0].length()) + work.substring(at + r[0].length());
                at = relIndex(work, r[0]);
            }
        }
        Matcher m = YEAR.matcher(work);
        while (m.find()) {
            out.add(new int[]{m.start(), m.end() - m.start(), Integer.parseInt(m.group(1))});
        }
        return out;
    }

    /** 기관 id 의 정식 이름(사전에 없으면 null). */
    String nameOf(String id) {
        return nameOf(dict(), id);
    }

    /** 후속 답으로 기관이 정해진 질문 — 질문에서 종류·기간을 읽고 기관은 이 id 로 채운다(이름이 질문 글에서 다시 안 읽혀도 같다). 사전에 없는 id 면 null. */
    Intent readWithInstitution(String question, LocalDate today, String instId) {
        List<InstNameMatcher.Row> d = dict();
        String name = nameOf(d, instId);
        if (name == null) {
            return null;
        }
        Intent it = read(question, today, null, d);
        it.instIds.clear();
        it.instNames.clear();
        it.instNorms.clear();
        it.instIds.add(instId);
        it.instNames.add(name);
        it.instNorms.add(InstNameMatcher.normalize(name));
        it.instSource = QUESTION;
        it.unmatchedInstitution = null;
        return it;
    }

    private static final Pattern REPLY_TAIL = Pattern.compile("(입니다|이에요|예요|이요|요)?[.!?\\s]*$");

    /**
     * 되물음('어느 기관인가요?')에 대한 답 글이 '기관 하나만' 가리키면 그 기관 id, 아니면 null(새 질문으로 다룬다).
     * 종류·기간 낱말이나 다른 내용어가 있으면 null. 순서: 정식 이름 일치 → 그때 보여 준 후보 이름의 일부(2자 이상, 하나뿐) → 전체 사전 이름의 일부(3자 이상, 하나뿐).
     * 기관을 정할 뿐 권한이 아니다 — 권한은 조각을 모을 때 건다.
     */
    String resolveReply(String reply, LocalDate today, List<String> candIds) {
        List<InstNameMatcher.Row> d = dict();
        String r = REPLY_TAIL.matcher(reply == null ? "" : reply.trim()).replaceFirst("");
        Intent it = read(r, today, null, d);
        if (!it.kinds.isEmpty() || it.from != null || it.to != null || it.instIds.size() > 1) {
            return null;
        }
        List<String> rest = residual(ArchiveText.tokens(r), it);
        if (it.instIds.size() == 1) {
            return rest.isEmpty() ? it.instIds.get(0) : null;
        }
        if (rest.size() != 1) {
            return null;
        }
        String w = InstNameMatcher.normalize(rest.get(0));
        String hit = uniquePartial(d, w, candIds, 2);
        return hit != null ? hit : uniquePartial(d, w, null, 3);
    }

    private static String uniquePartial(List<InstNameMatcher.Row> dict, String w, List<String> within, int min) {
        if (w.length() < min) {
            return null;
        }
        String hit = null;
        for (InstNameMatcher.Row r : dict) {
            if (r.id == null || r.nameKo == null || (within != null && !within.contains(r.id))) {
                continue;
            }
            if (InstNameMatcher.normalize(r.nameKo).contains(w)) {
                if (hit != null && !hit.equals(r.id)) {
                    return null;   // 둘 이상이면 정하지 않는다
                }
                hit = r.id;
            }
        }
        return hit;
    }

    /** 질문에서 읽었거나 앞 질의에서 이어받은 값인가. */
    static boolean read(String src) {
        return QUESTION.equals(src) || INHERIT.equals(src);
    }

    /**
     * 사용자 12-21 이어받기 — st = 앞 질의의 저장 해석(ANSWER_JSON.intent, 서버가 쓴 기록. 요청 값이 아니다). 이번 질문에 빠진 차원만 채운다.
     * 기관: 이번에 기관·못 찾은 기관 낱말이 없고 앞 기관이 1곳일 때. 기간·종류·핵심 낱말: 이번 질문에 새 내용어가 없을 때(shortFollow)만.
     * 값은 형식을 다시 검사한다(기관 id 는 지금 사전에 있어야, 종류는 KINDS, 날짜는 yyyy-MM-dd). 권한이 아니다 — 권한은 풀·이력 판정이 지금 권한으로 다시 건다.
     */
    List<String> inherit(Intent it, JsonNode st, List<String> parentTerms, boolean shortFollow) {
        List<String> dims = new ArrayList<String>();
        if (st == null || !st.isObject()) {
            return dims;
        }
        JsonNode ids = st.path("institution_ids");
        if (it.instIds.isEmpty() && it.unmatchedInstitution == null && ids.isArray() && ids.size() == 1 && ids.get(0).isTextual()) {
            String id = ids.get(0).asText();
            String name = nameOf(dict(), id);
            if (name != null) {
                it.instIds.add(id);
                it.instNames.add(name);
                it.instNorms.add(InstNameMatcher.normalize(name));
                it.instSource = INHERIT;
                dims.add("institution");
            }
        }
        if (!shortFollow || switchedTopic(it, st)) {
            return dims;
        }
        if (it.kinds.isEmpty()) {
            for (JsonNode k : st.path("kinds")) {
                if (k.isTextual() && ALL_KINDS.contains(k.asText())) {
                    it.kinds.add(k.asText());
                }
            }
            if (!it.kinds.isEmpty()) {
                it.kindSource = INHERIT;
                dims.add("kinds");
            }
        }
        if (it.from == null && it.to == null) {
            String f = isoDate(st.path("date_from"));
            String t = isoDate(st.path("date_to"));
            if (f != null || t != null) {
                it.from = f;
                it.to = t;
                it.periodLabel = st.path("period_label").isTextual() ? st.path("period_label").asText() : null;
                it.periodSource = INHERIT;
                dims.add("period");
            }
        }
        if (parentTerms != null && !parentTerms.isEmpty()) {
            dims.add("terms");
        }
        return dims;
    }

    /**
     * 주제 전환(planner 12-22, QA F2): 이번 질문에 기관과 종류가 둘 다 있고 앞 질의의 기관 집합·종류 집합과 둘 다 다르면 새 질문이다.
     * 이 경우 기관 이어받기 다음의 종류·기간·핵심 낱말은 잇지 않는다(둘 중 하나만 바뀌면 잇는다).
     */
    private static boolean switchedTopic(Intent it, JsonNode st) {
        if (it.instIds.isEmpty() || it.kinds.isEmpty()) {
            return false;
        }
        Set<String> prevInst = new HashSet<String>();
        for (JsonNode n : st.path("institution_ids")) {
            if (n.isTextual()) {
                prevInst.add(n.asText());
            }
        }
        Set<String> prevKinds = new HashSet<String>();
        for (JsonNode n : st.path("kinds")) {
            if (n.isTextual()) {
                prevKinds.add(n.asText());
            }
        }
        return !prevInst.equals(new HashSet<String>(it.instIds)) && !prevKinds.equals(new HashSet<String>(it.kinds));
    }

    private static String isoDate(JsonNode n) {
        if (n == null || !n.isTextual() || !n.asText().matches("\\d{4}-\\d{2}-\\d{2}")) {
            return null;
        }
        try {
            return LocalDate.parse(n.asText()).toString();
        } catch (java.time.DateTimeException e) {
            return null;
        }
    }

    /** 되묻기 후보 중 질문 낱말(3자 이상)이 정식 이름 일부인 기관 — 줄임말('국민연금')을 사전 없이 후보 앞으로(사용자 11-20 '정식 이름만' 유지: 고르지 않고 묻는다). */
    Set<String> partialNameHits(List<String> words, Set<String> within) {
        Set<String> out = new HashSet<String>();
        for (String w0 : words == null ? Collections.<String>emptyList() : words) {
            String w = InstNameMatcher.normalize(w0);
            if (w.length() < 3) {
                continue;
            }
            for (InstNameMatcher.Row r : dict()) {
                if (r.id != null && r.nameKo != null && within.contains(r.id) && InstNameMatcher.normalize(r.nameKo).contains(w)) {
                    out.add(r.id);
                }
            }
        }
        return out;
    }

    private static final Map<String, String> KIND_LABEL = new LinkedHashMap<String, String>();
    static {
        KIND_LABEL.put("MEMO", "담당자 메모");
        KIND_LABEL.put("MINUTES", "이사회 회의록");
        KIND_LABEL.put("SELECTION", "금고 협약(협약 은행·약정 기간)");
        KIND_LABEL.put("PLAN", "사업계획");
        KIND_LABEL.put(ATTEND, "주요 일정·참석 현황");
    }

    static String kindsText(java.util.Collection<String> kinds) {
        if (kinds == null || kinds.isEmpty()) {
            return "모든 기록";
        }
        List<String> l = new ArrayList<String>();
        for (String k : ALL_KINDS) {
            if (kinds.contains(k)) {
                l.add(KIND_LABEL.get(k));
            }
        }
        return String.join("·", l);
    }

    /** 기간 → '2025년(작년)'·'2025년 상반기'·'2023년~2025년 전체(질문의 기간 낱말 여럿을 한 구간으로 묶음)'. 없으면 null. */
    static String periodText(String from, String to, String label) {
        if (from == null && to == null) {
            return null;
        }
        String f = from == null ? "" : from;
        String t = to == null ? "" : to;
        String base;
        if (f.length() == 10 && t.length() == 10 && f.startsWith(t.substring(0, 4))) {
            String y = f.substring(0, 4);
            base = f.endsWith("-01-01") && t.endsWith("-12-31") ? y + "년"
                    : f.endsWith("-01-01") && t.endsWith("-06-30") ? y + "년 상반기"
                    : f.endsWith("-07-01") && t.endsWith("-12-31") ? y + "년 하반기" : f + "~" + t;
        } else if (f.length() == 10 && t.length() == 10 && f.endsWith("-01-01") && t.endsWith("-12-31")) {
            base = f.substring(0, 4) + "년~" + t.substring(0, 4) + "년";
        } else {
            base = f + "~" + t;
        }
        if (label != null && label.contains("·")) {
            return base + " 전체(질문의 기간 낱말 여럿을 한 구간으로 묶음)";
        }
        if (label != null) {
            for (String[] r : REL) {
                if (label.startsWith(r[0])) {
                    return base + "(" + r[0] + ")";
                }
            }
        }
        return base;
    }

    /**
     * 사용자 12-21 ① 해석 한 줄 — 서버 규칙으로만 만든다(AI 아님, AI 꺼짐에서도 같다). 값은 질문·이어받기·고르기에서 정해진 것뿐(권한 밖 정보 없음).
     * instCount = 거르기 기관 수(이름을 낼 수 없는 옛 본문 거르기면 '지정한 기관').
     */
    static String interpretation(List<String> names, int instCount, java.util.Collection<String> kinds, String from, String to, String label,
                                 List<String> terms, boolean relaxed, boolean browse) {
        return interpretation(names, instCount, kinds, from, to, label, terms, relaxed, browse, false);
    }

    /** prevRound = '지난번'·'그 전 회차'를 직전 회차로 이해했다 — 한 줄에 그렇게 밝힌다. */
    static String interpretation(List<String> names, int instCount, java.util.Collection<String> kinds, String from, String to, String label,
                                 List<String> terms, boolean relaxed, boolean browse, boolean prevRound) {
        String inst = names != null && !names.isEmpty() ? String.join("·", names) : instCount > 0 ? "지정한 기관" : "볼 수 있는 모든 기관";
        String per = periodText(from, to, label);
        boolean selOnly = kinds != null && kinds.size() == 1 && kinds.contains("SELECTION");
        String s;
        if (selOnly && per != null) {
            s = inst + " · " + per + "에 어느 은행과 금고 협약을 맺고 있었는지(협약 은행·약정 기간)로 이해하고 찾았습니다.";
            if (prevRound) {
                s += " 지난번·그 전 회차는 약정 시작 연도로 회차를 구분해 보입니다.";
            }
        } else {
            List<String> parts = new ArrayList<String>();
            parts.add(inst);
            if (per != null) {
                parts.add(per);
            }
            parts.add(kindsText(kinds));
            if (terms != null && !terms.isEmpty()) {
                parts.add("'" + String.join("·", terms) + "' 관련");
            }
            String body = String.join(" · ", parts);
            if (prevRound) {
                // 직전 회차를 가를 기록이 없어 실제로는 거르지 않는다 — 사실대로 밝힌다(12-21 실화면 점검)
                s = body + " · 직전 회차를 따로 가를 수 없어 전체 기록에서 찾았습니다.";
            } else {
                s = body + euro(body) + " 이해하고 찾았습니다.";
            }
        }
        if (relaxed) {
            s += " (" + kindsText(kinds) + "에서 찾지 못해 모든 기록으로 넓혔습니다)";
        }
        if (browse) {
            s += " 최근 기록부터 보여 드립니다.";
        }
        return s;
    }

    /** 마지막 한글 글자의 받침 — 없으면 -1, 받침 없음 0, 있으면 종성 번호(ㄹ=8). 따옴표·괄호·숫자 뒤는 건너뛴다(숫자 끝이면 -1). */
    private static int lastJong(String s) {
        for (int i = (s == null ? 0 : s.length()) - 1; i >= 0; i--) {
            char ch = s.charAt(i);
            if (ch >= 0xAC00 && ch <= 0xD7A3) {
                return (ch - 0xAC00) % 28;
            }
            if (Character.isLetterOrDigit(ch)) {
                return -1;
            }
        }
        return -1;
    }

    static String euro(String s) {
        int j = lastJong(s);
        return j > 0 && j != 8 ? "으로" : "로";
    }

    static String eulReul(String s) {
        return lastJong(s) > 0 ? "을" : "를";
    }

    /** 은/는 — 받침이 있으면 '은', 없으면(·숫자 끝) '는'. */
    static String eunNeun(String s) {
        return lastJong(s) > 0 ? "은" : "는";
    }

    /** 시험용 — 사전 캐시를 비운다(롤백된 시험 데이터가 캐시에 남지 않게). */
    void resetDictForTest() {
        rows = null;
        loadedAt = 0L;
    }

    private List<InstNameMatcher.Row> dict() {
        long now = System.currentTimeMillis();
        List<InstNameMatcher.Row> r = rows;
        if (r == null || now - loadedAt > DICT_TTL_MS) {
            List<InstNameMatcher.Row> fresh = new ArrayList<InstNameMatcher.Row>();
            for (InstNameRow x : mapper.selectInstitutionNames()) {
                fresh.add(new InstNameMatcher.Row(x.getInstitutionId(), x.getNameKo(), x.getRegionCode()));
            }
            rows = fresh;
            loadedAt = now;
            r = fresh;
        }
        return r;
    }

    private static String nameOf(List<InstNameMatcher.Row> dict, String id) {
        for (InstNameMatcher.Row r : dict) {
            if (r.id != null && r.id.equals(id)) {
                return r.nameKo;
            }
        }
        return null;
    }

    private static String repeat(char c, int n) {
        StringBuilder b = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            b.append(c);
        }
        return b.toString();
    }

    private static String min(String a, String b) {
        return a == null || b.compareTo(a) < 0 ? b : a;
    }

    private static String max(String a, String b) {
        return a == null || b.compareTo(a) > 0 ? b : a;
    }
}
