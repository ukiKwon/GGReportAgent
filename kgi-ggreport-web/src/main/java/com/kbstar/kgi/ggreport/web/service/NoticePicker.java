package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.support.Pii;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 공고 원문 줄 → 6갈래(개요·사업 형태·평가 배점·요구 금융 서비스·거래 조건·제약 요건, 사용자 11-27) 규칙 선택. LLM 없음·결정적(같은 입력 → 같은 출력).
 * 제목 줄(번호·기호로 시작, 40자 이하)이 갈래를 정하고, 제목이 갈래에 안 맞으면 줄의 키워드로 정한다. 서식·별지·붙임·명단 구역은 통째로 건너뛴다.
 * 줄 버림: 한글 없음·4자 미만 · 연락처 낱말(담당·문의·전화·주무관·성명·@·http 등) · '…청장 홍길동' 같은 서명 줄 · Pii.scanExternalDeep(휴대폰·유선·이메일·주민·카드,
 * 글자 사이가 벌어진 번호 포함 — security 하-4) · 위원 명단·이름만 든 표 행(security 중-2, 사용자 11-27 7회차).
 * 구역 제목이 물려준 표 행은 그 갈래 키워드나 숫자가 있을 때만 받는다(명단이 배점 구역으로 새는 길 차단).
 * ⚠️ 사람 이름은 위 규칙에 걸릴 때만 걸러진다 — 한계(사용자가 알고 시범, 사내 AI 로 옮길 때 다시 정함).
 * 갈래별 줄·글자 상한(꼬리표 포함) 합계 27줄·3,600자.
 */
final class NoticePicker {

    static final String OVERVIEW = "OVERVIEW";
    static final String TYPE = "TYPE";
    static final String SCORING = "SCORING";
    static final String SERVICE = "SERVICE";
    static final String TERMS = "TERMS";
    static final String LIMIT = "LIMIT";
    static final List<String> PARTS = Collections.unmodifiableList(Arrays.asList(OVERVIEW, TYPE, SCORING, SERVICE, TERMS, LIMIT));
    static final int MAX_LINES = 27;
    static final int MAX_CHARS = 3_600;

    static final Map<String, String> LABEL = new HashMap<String, String>();
    static final Map<String, int[]> BUDGET = new HashMap<String, int[]>();          // {줄, 글자}
    private static final Map<String, String[]> HEAD_KEYS = new LinkedHashMap<String, String[]>();   // 순서 = 판정 순서
    private static final Map<String, String[]> LINE_KEYS = new LinkedHashMap<String, String[]>();

    static {
        LABEL.put(OVERVIEW, "[개요] ");
        LABEL.put(TYPE, "[사업 형태] ");
        LABEL.put(SCORING, "[평가 배점] ");
        LABEL.put(SERVICE, "[요구 금융 서비스] ");
        LABEL.put(TERMS, "[거래 조건] ");
        LABEL.put(LIMIT, "[제약 요건] ");
        BUDGET.put(OVERVIEW, new int[]{4, 600});
        BUDGET.put(TYPE, new int[]{3, 400});
        BUDGET.put(SCORING, new int[]{8, 900});
        BUDGET.put(SERVICE, new int[]{5, 700});
        BUDGET.put(TERMS, new int[]{4, 600});
        BUDGET.put(LIMIT, new int[]{3, 400});
        HEAD_KEYS.put(SCORING, new String[]{"배점", "평가", "심사", "선정기준"});
        HEAD_KEYS.put(TERMS, new String[]{"금리", "협력사업", "출연", "거래조건"});
        HEAD_KEYS.put(SERVICE, new String[]{"금융서비스", "요구사항", "제안요청", "전산", "서비스"});
        HEAD_KEYS.put(LIMIT, new String[]{"자격", "유의사항", "준수", "제한", "요건"});
        HEAD_KEYS.put(TYPE, new String[]{"업무범위", "취급업무", "금고업무", "사업형태", "금고구성", "지정대상"});
        HEAD_KEYS.put(OVERVIEW, new String[]{"개요", "공고", "목적", "일반사항", "약정기간", "지정기간"});
        LINE_KEYS.put(SCORING, new String[]{"배점", "평가항목", "평가기준", "심사기준", "선정기준"});
        LINE_KEYS.put(TERMS, new String[]{"금리", "이율", "이자", "예금", "대출", "협력사업비", "출연금", "기여금", "지역사회기여", "수수료", "우대", "예치"});
        LINE_KEYS.put(SERVICE, new String[]{"금융서비스", "전자금융", "전산", "시스템", "상품", "편의시설", "출장소", "점포", "atm", "현금자동", "수납", "공과금", "주민편의"});
        LINE_KEYS.put(LIMIT, new String[]{"자격", "제한", "요건", "의무", "금지", "불가", "결격", "배제", "신용등급", "자기자본", "bis", "준수", "실격"});
        LINE_KEYS.put(TYPE, new String[]{"업무범위", "취급업무", "금고업무", "관리업무", "단수금고", "복수금고", "제1금고", "제2금고", "일반회계", "특별회계", "기금", "주거래", "자금관리", "법인카드"});
        LINE_KEYS.put(OVERVIEW, new String[]{"개요", "목적", "약정기간", "지정기간", "계약기간", "선정방법", "선정방식", "금고명", "사업명", "건명", "지정대상", "추진배경"});
    }

    /** 구역 통째 건너뜀 — 서식·별지류 + 명단류(security 중-2 ①). */
    private static final String[] SKIP_HEAD = {"서식", "별지", "별첨", "붙임", "첨부", "제출서류", "신청서", "서약서", "위임장", "확약서", "작성요령", "목차",
            "명단", "위원구성", "위원회구성", "인적사항", "참석자"};
    private static final String[] CONTACT = {"담당", "문의", "연락처", "전화", "팩스", "fax", "tel", "이메일", "e-mail", "email",
            "전자우편", "주무관", "성명", "작성자", "결재", "홈페이지", "http", "www.", "@", "☎"};
    /** 표 행에서 사람 이름과 같이 나오는 직함·소속 낱말(security 중-2 ②). */
    private static final String[] TITLE_WORDS = {"위원", "교수", "국장", "과장", "팀장", "주무관", "소속", "직위", "직급", "직책",
            "구청장", "시장", "군수", "실장", "계장", "박사", "변호사", "회계사", "의원"};
    private static final String SURNAMES = "김이박최정강조윤장임한오서신권황안송류전홍고문양손배백허유남심노하곽성차주우구민나진지엄채원천방공현함변염여추도소석선설마길연위표명기반왕금옥육인맹제모탁국어은편용예경봉사부";
    private static final Pattern NAME_CELL = Pattern.compile("[가-힣]{2,4}");
    private static final Pattern DIGIT = Pattern.compile("[0-9]");
    private static final Pattern HEAD = Pattern.compile(
            "^(?:[0-9]{1,2}\\s*[.)]|\\(\\s*[0-9]{1,2}\\s*\\)|[가-하]\\s*[.)]|\\(\\s*[가-하]\\s*\\)|[ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ]{1,4}\\s*[.)]?"
                    + "|제\\s*[0-9]{1,2}\\s*[장절]|[□■◆◇▣◎●○【\\[<])");
    private static final Pattern ENUM = Pattern.compile(
            "^\\s*(?:[0-9]{1,2}\\s*[.)]|\\(\\s*[0-9]{1,2}\\s*\\)|[가-하]\\s*[.)]|\\(\\s*[가-하]\\s*\\)|[①-⑳]|[ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ]{1,4}\\s*[.)]"
                    + "|[□■◆◇▣◎●○▶▷\\-·•※])\\s*");
    private static final Pattern SIGN = Pattern.compile(
            "(?:구청장|시장|군수|도지사|교육감|이사장|사장|원장|청장|총장|대표이사|위원장)\\s*[가-힣]{2,4}\\s*(?:\\(인\\)|\\(직인\\))?\\s*$");
    private static final Pattern HANGUL = Pattern.compile("[가-힣]");

    static final class Picked {
        final List<String> lines;
        final List<String> parts;
        final boolean scoringFromFile;

        Picked(List<String> lines, List<String> parts, boolean scoringFromFile) {
            this.lines = lines;
            this.parts = parts;
            this.scoringFromFile = scoringFromFile;
        }
    }

    private static final class Late extends RuntimeException {
        private static final long serialVersionUID = 1L;
        Late() { super(null, null, false, false); }
    }

    private NoticePicker() {
    }

    /** @return 마감을 넘기면 null(일부만 고른 결과를 내지 않는다 — 같은 자료면 같은 글). scoringRows 는 ScoringTable 행(없으면 빈 목록). */
    static Picked pick(List<String> raw, List<String> scoringRows, boolean skipScoring, long deadlineNanos) {
        Map<String, List<String>> got = new LinkedHashMap<String, List<String>>();
        Map<String, Integer> used = new HashMap<String, Integer>();
        for (String p : PARTS) {
            got.put(p, new ArrayList<String>());
            used.put(p, 0);
        }
        Set<String> seen = new HashSet<String>();
        boolean fileScoring = !skipScoring && scoringRows != null && !scoringRows.isEmpty();
        try {
            if (fileScoring) {
                for (String r : scoringRows) offer(got, used, seen, SCORING, r, deadlineNanos);
            }
            String section = null;
            boolean skip = false;
            for (String line : raw) {
                if (System.nanoTime() - deadlineNanos > 0) return null;
                String t = line == null ? "" : line.trim();
                String sq = squeeze(t).toLowerCase(Locale.ROOT);
                if (sq.isEmpty()) continue;
                if (sq.length() <= 40 && HEAD.matcher(t).find()) {
                    skip = any(sq, SKIP_HEAD);
                    section = skip ? null : partOf(sq, HEAD_KEYS);
                    if (skip || sq.length() < 12) continue;   // 짧은 제목은 싣지 않는다 — "1. 약정기간: …" 같은 긴 번호 줄은 내용으로도 본다
                }
                if (skip) continue;
                String part = section != null ? section : partOf(sq, LINE_KEYS);
                if (part == null) continue;
                if (SCORING.equals(part) && (skipScoring || fileScoring)) continue;
                // 구역 제목이 물려준 줄(표 행이든 문장이든)은 그 갈래 키워드나 숫자가 있을 때만 — 명단이 구역을 타고 들어오지 않게(security 중-2 ③, Low-2)
                if (section != null && !any(sq, LINE_KEYS.get(part)) && !DIGIT.matcher(t).find()) continue;
                offer(got, used, seen, part, t, deadlineNanos);
            }
        } catch (Late e) {
            return null;
        }
        List<String> lines = new ArrayList<String>();
        List<String> parts = new ArrayList<String>();
        for (String p : PARTS) {
            if (got.get(p).isEmpty()) continue;
            parts.add(p);
            for (String s : got.get(p)) lines.add(LABEL.get(p) + s);
        }
        return new Picked(lines, parts, fileScoring && !got.get(SCORING).isEmpty());
    }

    private static void offer(Map<String, List<String>> got, Map<String, Integer> used, Set<String> seen,
                              String part, String text, long dl) {
        String body = ENUM.matcher(text).replaceFirst("").trim();
        String sq = squeeze(body).toLowerCase(Locale.ROOT);
        if (dropped(body, sq, dl) || !seen.add(sq)) return;
        int[] b = BUDGET.get(part);
        List<String> list = got.get(part);
        int len = LABEL.get(part).length() + body.length();
        if (list.size() >= b[0] || used.get(part) + len > b[1]) return;
        list.add(body);
        used.put(part, used.get(part) + len);
    }

    static boolean dropped(String body, String sq, long dl) {
        if (sq.length() < 4 || !HANGUL.matcher(body).find()) return true;
        if (any(sq, CONTACT)) return true;
        if (SIGN.matcher(body).find()) return true;
        if (rosterRow(body)) return true;
        try {
            return !Pii.scanExternalDeep(body, dl).isEmpty();   // 글자 사이가 벌어진 번호까지(security 하-4)
        } catch (Pii.ScanTimeoutException e) {
            throw new Late();
        }
    }

    /**
     * 위원 명단·이름만 든 줄 — ① 표 행에서 이름처럼 보이는 칸(한글 2~4자, 갈래 키워드·직함 낱말 아님)이 있고 다른 칸에 직함 낱말이 있다.
     * ② 이름만 든 줄(한 칸이거나 모든 칸이 한글 2~4자·숫자 없음)에 흔한 성씨로 시작하는 칸이 있다.
     */
    static boolean rosterRow(String body) {
        String[] raw = body.split("\\|");
        List<String> cells = new ArrayList<String>();
        for (String c : raw) {
            String v = c.trim();
            if (!v.isEmpty()) cells.add(v);
        }
        if (cells.isEmpty()) return false;
        boolean anyName = false;
        boolean allShortHangul = true;
        boolean surnameName = false;
        int nameCells = 0;
        for (String c : cells) {
            String sq = squeeze(c).toLowerCase(Locale.ROOT);
            boolean shortHangul = NAME_CELL.matcher(sq).matches();
            if (!shortHangul) allShortHangul = false;
            boolean nameLike = shortHangul && !any(sq, TITLE_WORDS) && !isKeyword(sq);
            if (nameLike) {
                anyName = true;
                nameCells++;
                if (SURNAMES.indexOf(sq.charAt(0)) >= 0) surnameName = true;
            }
        }
        if (cells.size() >= 2 && anyName) {
            for (String c : cells) {
                String sq = squeeze(c).toLowerCase(Locale.ROOT);
                if (any(sq, TITLE_WORDS)) {
                    return true;
                }
            }
        }
        return allShortHangul && surnameName && nameCells >= 1;
    }

    private static boolean isKeyword(String sq) {
        for (String[] ks : HEAD_KEYS.values()) if (any(sq, ks)) return true;
        for (String[] ks : LINE_KEYS.values()) if (any(sq, ks)) return true;
        return false;
    }

    private static String partOf(String sq, Map<String, String[]> keys) {
        for (Map.Entry<String, String[]> e : keys.entrySet()) {
            if (any(sq, e.getValue())) return e.getKey();
        }
        return null;
    }

    private static boolean any(String sq, String[] words) {
        for (String w : words) if (sq.contains(w)) return true;
        return false;
    }

    static String squeeze(String s) { return s == null ? "" : s.replaceAll("[\\s\\u00a0\\u3000]+", ""); }
}
