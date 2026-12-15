package com.kbstar.kgi.ggreport.web.docout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 사전준비 과제 T1 '기관 정보 요약' 양식의 칸 지도(NEXT 100 S2, DB 049) — 순수 상수다(web 계층을 모른다).
 * 칸의 종류: FACT 는 서버가 원본(기관 기본 정보·기관장·금고 약정)에서만 채우고 사람이 이 양식에서 고치지 못한다(원 화면에서 고친다).
 * TEXT·LIST·TABLE 은 사람이 쓰는 칸이다. 필수·한도·고치는 화면(fixScreen)이 여기 한 곳에 있다.
 * 칸 지도를 바꾸면 {@link #TPL_VER} 을 올린다(옛 판은 그 판의 TPL_VER 로 읽는다).
 */
public final class InstSummaryTpl {

    public static final String FORM_CD = "INST_SUMMARY";
    public static final String TASK_CD = "T1";
    /**
     * 2: 'effect'(당행 기대효과) 추가. 1 판은 effect 가 없고 빈 목록으로 읽는다.
     * 3: 샘플 두 쪽(NEXT 113 ④) — 'head_title'(현황 표 첫 칸 직함)·'scoring'(2쪽 평가 기준표, tables.scoring) 추가,
     *    mmda_basis 줄이 {text,note}(서술 줄 각주), biz 줄이 {text,bold}. 옛 판의 문자열 줄은 읽을 때 같은 모양으로 올린다(저장본은 그대로).
     * off_keys(최상위, 선택): 뺀 칸. 없으면 빠진 칸 없음 — TPL_VER 는 올리지 않는다(칸 지도 불변). 출력은 RENDER_VER 4 판부터 적용한다.
     */
    public static final int TPL_VER = 3;
    /** 정규 JSON(UTF-8) 상한 — 넘으면 저장하지 않는다(400 CONTENT_TOO_LARGE). */
    public static final int MAX_CONTENT_BYTES = 120 * 1024;
    /** 양식당 판 상한 — 넘으면 409 TOO_MANY_VERSIONS(security 11-20 중-3: 같은 내용 재저장은 판을 만들지 않지만 건당 총량도 막는다). */
    public static final int MAX_VERSIONS = 500;

    public static final int MAX_BIZ_ROWS = 40;
    public static final int MAX_FUND_ROWS = 10;
    public static final int MAX_LIST_ITEMS = 10;
    public static final int MAX_NOTE = 100;
    /** 2쪽 평가 기준표(tables.scoring) 상한 — ScoringTable 의 읽기 상한(행 200·열 12)과 같다. 칸 글자는 줄바꿈 허용. */
    public static final int MAX_SCORING_ROWS = 200;
    public static final int MAX_SCORING_COLS = 12;
    public static final int MAX_SCORING_CELL = 500;
    public static final int MAX_SCORING_TABLE_INDEX = 19;

    public enum Kind { FACT, TEXT, LIST, TABLE }

    public static final class Key {
        private final String key;
        private final Kind kind;
        private final String label;
        private final boolean required;
        private final int maxLen;
        private final int maxItems;
        private final String fixScreen;

        Key(String key, Kind kind, String label, boolean required, int maxLen, int maxItems, String fixScreen) {
            this.key = key;
            this.kind = kind;
            this.label = label;
            this.required = required;
            this.maxLen = maxLen;
            this.maxItems = maxItems;
            this.fixScreen = fixScreen;
        }

        public String getKey() { return key; }
        public Kind getKind() { return kind; }
        public String getLabel() { return label; }
        public boolean isRequired() { return required; }
        public int getMaxLen() { return maxLen; }
        public int getMaxItems() { return maxItems; }
        public String getFixScreen() { return fixScreen; }
    }

    public static final List<Key> KEYS;
    private static final Map<String, Key> BY_KEY;

    static {
        List<Key> k = new ArrayList<Key>();
        k.add(new Key("inst_name", Kind.FACT, "기관명", true, 0, 0, "inst_edit"));
        k.add(new Key("inst_type", Kind.FACT, "기관 형태", false, 0, 0, "inst_edit"));
        k.add(new Key("head_name", Kind.FACT, "기관장", true, 0, 0, "head_card"));   // 기관장 기능이 꺼져 있으면 서비스가 필수에서 뺀다
        k.add(new Key("current_bank", Kind.FACT, "현 거래 은행", false, 0, 0, "bank_contract"));
        k.add(new Key("bid_kind", Kind.TEXT, "공고명(입찰 종류)", true, 40, 0, null));
        k.add(new Key("head_title", Kind.TEXT, "기관장 직함(현황 표 첫 칸 머리, 비면 '기관장')", false, 20, 0, null));
        k.add(new Key("budget", Kind.TEXT, "예산", false, 60, 0, null));
        k.add(new Key("staff", Kind.TEXT, "임직원 수", false, 40, 0, null));
        k.add(new Key("supervisor", Kind.TEXT, "주무기관", false, 60, 0, null));
        k.add(new Key("address", Kind.TEXT, "소재지", false, 100, 0, null));
        k.add(new Key("org_note", Kind.TEXT, "조직현황", false, 300, 0, null));
        k.add(new Key("overview", Kind.LIST, "추진 배경(현황)", true, 300, MAX_LIST_ITEMS, null));
        k.add(new Key("mmda_basis", Kind.LIST, "MMDA 예상 평잔 산정 기준", false, 300, MAX_LIST_ITEMS, null));
        k.add(new Key("competition", Kind.LIST, "경쟁은행 동향 및 중점 제안 사항", false, 300, MAX_LIST_ITEMS, null));
        k.add(new Key("effect", Kind.LIST, "당행 기대효과", false, 300, MAX_LIST_ITEMS, null));
        k.add(new Key("biz", Kind.TABLE, "기관 주요 사업", false, 0, MAX_BIZ_ROWS, null));
        k.add(new Key("fund", Kind.TABLE, "예산 운영 방식", false, 0, MAX_FUND_ROWS, null));
        k.add(new Key("years", Kind.TABLE, "연도별 예상 평잔·자금수익", false, 0, 0, null));
        k.add(new Key("scoring", Kind.TABLE, "선정 평가 기준표(2쪽)", false, 0, 0, null));
        KEYS = Collections.unmodifiableList(k);
        Map<String, Key> m = new LinkedHashMap<String, Key>();
        for (Key x : KEYS) {
            m.put(x.key, x);
        }
        BY_KEY = Collections.unmodifiableMap(m);
    }

    private InstSummaryTpl() {
    }

    /** 칸 키 → 칸. 모르는 키면 null. */
    public static Key of(String key) {
        return key == null ? null : BY_KEY.get(key);
    }

    public static List<Key> keysOf(Kind kind) {
        List<Key> out = new ArrayList<Key>();
        for (Key x : KEYS) {
            if (x.kind == kind) {
                out.add(x);
            }
        }
        return out;
    }

    /** 빼기 불가 칸 — 기관명·공고명·기관장·추진 배경(+ 기관장 직함은 기관장을 따라간다). 사용자 12-14. */
    private static final Set<String> OFF_FIXED = Collections.unmodifiableSet(new LinkedHashSet<String>(
            java.util.Arrays.asList("inst_name", "bid_kind", "head_name", "head_title", "overview")));

    public static boolean isOffable(String key) {
        return of(key) != null && !OFF_FIXED.contains(key);
    }

    /** 판 내용의 off_keys → 뺄 수 있는 알려진 칸만(칸 지도 순서). 없거나 모양이 틀리면 빈 집합 — 옛 판 호환. */
    public static Set<String> offKeysOf(com.fasterxml.jackson.databind.JsonNode content) {
        Set<String> raw = new java.util.HashSet<String>();
        com.fasterxml.jackson.databind.JsonNode n = content == null ? null : content.path("off_keys");
        if (n != null && n.isArray()) {
            for (com.fasterxml.jackson.databind.JsonNode e : n) {
                if (e.isTextual() && isOffable(e.asText())) {
                    raw.add(e.asText());
                }
            }
        }
        Set<String> out = new LinkedHashSet<String>();
        for (Key k : KEYS) {
            if (raw.contains(k.key)) {
                out.add(k.key);
            }
        }
        return out;
    }

    /** 양식(12-15) — 판 내용 최상위 layout. 없거나 모르는 값이면 BASIC(옛 판 호환). TPL_VER 불변, 출력은 RENDER_VER 5 판부터. */
    public static final String LAYOUT_BASIC = "BASIC";
    public static final String LAYOUT_BG_EFFECT = "BG_EFFECT";
    /** 코드 → 화면 이름(순서 고정). */
    public static final Map<String, String> LAYOUTS;

    static {
        Map<String, String> l = new LinkedHashMap<String, String>();
        l.put(LAYOUT_BASIC, "양식 1");       // 추진 배경 · 기타 사항
        l.put(LAYOUT_BG_EFFECT, "양식 2");   // 추진 배경 · 기대효과
        LAYOUTS = Collections.unmodifiableMap(l);
    }

    public static boolean isLayout(String s) {
        return s != null && LAYOUTS.containsKey(s);
    }

    public static String layoutOf(com.fasterxml.jackson.databind.JsonNode content) {
        com.fasterxml.jackson.databind.JsonNode n = content == null ? null : content.path("layout");
        return n != null && n.isTextual() && isLayout(n.asText()) ? n.asText() : LAYOUT_BASIC;
    }

    /** 서버가 원본에서만 채우는 칸의 키(순서 고정). */
    public static Set<String> factKeys() {
        Set<String> out = new LinkedHashSet<String>();
        for (Key x : keysOf(Kind.FACT)) {
            out.add(x.key);
        }
        return Collections.unmodifiableSet(out);
    }
}
