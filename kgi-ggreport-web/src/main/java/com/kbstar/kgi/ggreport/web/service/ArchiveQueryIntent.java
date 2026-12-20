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
 * ATTEND(참석) 종류는 이번 단계에 넣지 않는다.
 */
@Component
public class ArchiveQueryIntent {

    public static final List<String> KINDS = Collections.unmodifiableList(Arrays.asList("MEMO", "MINUTES", "SELECTION", "PLAN"));
    static final String QUESTION = "QUESTION";
    static final String FILTER = "FILTER";
    static final String NONE = "NONE";
    static final int MAX_INST = 3;
    static final int MAX_YEARS = 5;
    private static final long DICT_TTL_MS = 600_000L;

    private static final String[][] KIND_WORDS = {
            {"SELECTION", "선정", "협약", "약정", "낙찰", "유찰", "주거래", "정해졌", "정해진"},   // 단독 '은행'·'금고'는 뺐다 — 거의 모든 질문에 들어가고 은행 이름(신한은행)을 지운다(qa P1-1)
            {"PLAN", "사업계획", "주요사업", "예산", "계획"},
            {"MINUTES", "회의록", "이사회", "발언"},
            {"MEMO", "메모", "의견"}};
    /** 앞에서부터 찾고 찾은 자리는 지운다(재작년 ⊃ 작년, 지지난해 ⊃ 지난해, 전년도 ⊃ 전년). */
    private static final String[][] REL = {{"재작년", "-2"}, {"지지난해", "-2"}, {"작년", "-1"}, {"지난해", "-1"},
            {"전년도", "-1"}, {"전년", "-1"}, {"올해", "0"}, {"금년", "0"}, {"이번해", "0"}, {"당해", "0"}};
    private static final Pattern YEAR = Pattern.compile("(20\\d{2})년도?(상반기|하반기)?");
    /** 순위 낱말에서 빼는 말(기간·지시어). */
    private static final Set<String> SOFT_STOP = new HashSet<String>(Arrays.asList("지난번", "최근", "결과", "현황", "어디", "정리", "우리", "금고", "은행", "이유", "내용", "관련", "알려줘", "무엇"));   // 단독 '금고'·'은행'은 이 시스템 거의 모든 질문에 있어 순위 낱말이 못 된다(신한은행 같은 이름은 남는다)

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
            return QUESTION.equals(instSource) || QUESTION.equals(kindSource);
        }

        /** 거르기에 쓰는 종류(전 종류면 전부). */
        String kindsCsv() {
            StringBuilder b = new StringBuilder();
            for (String k : KINDS) {
                if (kindOk(k)) {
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
                e.put("institution_name", QUESTION.equals(instSource) && i < instNames.size() ? instNames.get(i) : null);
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
            for (String[] row : KIND_WORDS) {
                for (int i = 1; i < row.length; i++) {
                    if (flat.contains(row[i])) {
                        it.kinds.add(row[0]);
                        it.kindHits.add(row[i]);
                    }
                }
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
            if (SOFT_STOP.contains(t) || isYearToken(t)) {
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
            e.put("institution_name", QUESTION.equals(instSrc) ? nameOf(dict(), id.asText()) : null);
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
