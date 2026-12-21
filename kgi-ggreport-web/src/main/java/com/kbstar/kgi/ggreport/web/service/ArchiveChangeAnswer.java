package com.kbstar.kgi.ggreport.web.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 기관 아카이브 — '변경 이유' 질문(바뀌었나·왜·이유 + 금리·출연금·배점 같은 대상 낱말)의 답 틀(사용자 12-21).
 * 답은 '1. 바뀐 이유'(요약 한 줄 + 기록 원문 인용) · '2. 근거'(날짜순 표) 두 절이고, 틀·인용·표는 서버 규칙이 만든다.
 * 요약 한 줄만 AI 가 켜져 있으면 모델이 쓴 문장으로 바뀔 수 있다({@link #applySummary} — 검증 통과분만, 호출자 책임). 다시 열기는 항상 서버 문장.
 *
 * <p>안전: 요약 줄의 숫자는 인용한 기록의 숫자 집합 안에 있어야 한다({@link ArchiveText#grounded}) — 아니면 그 줄만 뺀다(표는 그대로).
 * 이유 문장은 기록 원문 그대로 인용하고 서버가 풀어 쓰지 않는다. 날짜는 이야기 날짜(메모 첫머리 괄호 날짜 — Rec.date), 회의록은 회의일.
 * 상태·DB·권한을 모른다 — 호출자가 권한을 통과한 조각만 넘긴다.
 */
final class ArchiveChangeAnswer {

    static final String FORMAT = "CHANGE_REASON";
    /** 표 행 상한 — 기존 EXTRACT_N(3)으로 자르지 않고 이 유형만 따로 둔다. 넘으면 가장 최근 것부터 이 수만큼. */
    static final int ROWS_MAX = 12;
    static final int QUOTE_MAX = 4;
    private static final int QUOTE_LEN = 240;
    /** 바뀐 행 표지 글자(응답 row.change_label). */
    static final String CHANGE_LABEL = "본안 바뀜";

    /** 변경 표지 — 값이 든 그 문장에 이 중 하나가 있어야 '바뀐 행'. */
    private static final String[] CHANGE_MARKS = {"바꿈", "바꿨", "바꾼", "바꾸", "바뀜", "바뀌", "바뀐", "변경", "조정", "수정", "인상", "인하", "올렸", "내렸"};
    /** 변경이 아닌 문맥 — 이 낱말이 든 문장의 값은 새 값이어도 바뀐 행이 아니다. */
    private static final String[] NOT_CHANGE = {"참고안", "참고", "검토", "거론", "대안", "유지", "예정"};
    /** 예/아니오형 질문의 끝(공백·물음표 뺀 뒤). '왜·이유'가 든 질문은 아니다. */
    private static final String[] YESNO_ENDS = {"거지", "거야", "건가", "바뀌었나", "바뀌었니", "바뀌었어", "바뀌었지", "바꿨나", "변경됐나", "변경되었나", "맞아", "맞나", "맞지", "맞니"};
    private static final String[] GAL_ORDER = {"신청", "승인", "본안", "참고안"};
    private static final Pattern WS = Pattern.compile("\\s+");
    private static final Pattern UNIT_TAIL = Pattern.compile("^(.*?)(%p|%|bp|억원|억|만원|원|점)$");

    /** 변경 낱말 — 이 중 하나가 질문에 있어야 한다. */
    private static final String[] CHANGE_WORDS = {"바뀌", "바뀐", "바꿨", "바꾼", "변경", "조정", "달라", "달랐", "인상", "인하", "올렸", "내렸", "왜", "이유"};
    /** 대상 낱말(핵심 명사) — 질문 낱말이 이 말을 품으면 대상이 있는 것('가산금리' ⊃ '금리'). 없으면 이 틀을 쓰지 않는다. */
    private static final String[] TARGETS = {"금리", "이자율", "출연금", "협력사업비", "배점", "수수료", "한도", "예치금", "가점", "금액", "점수"};
    /** 이유 낱말 — 이 중 하나가 든 문장을 이유로 인용한다. */
    private static final String[] REASON_WORDS = {"견적", "의견", "요청", "협의", "절충", "때문", "따라", "이유", "사유", "반영", "경쟁"};

    private static final Pattern DATE = Pattern.compile("(?<![\\d.\\-])(?:\\d{4}-)?\\d{2}-\\d{2}(?![\\d\\-])");
    private static final String UNIT = "(?:%p|%|bp|억원|억|만원|원|점)";
    private static final Pattern RANGE = Pattern.compile("\\d[\\d,]*(?:\\.\\d+)?\\s*[~∼]\\s*\\d[\\d,]*(?:\\.\\d+)?\\s*" + UNIT);
    private static final Pattern VALUE = Pattern.compile("\\d[\\d,]*(?:\\.\\d+)?\\s*" + UNIT);
    /** 문장 끝 — 소수점('0.13')은 가르지 않는다(마침표 뒤가 공백·끝일 때만). */
    private static final Pattern SENT_SPLIT = Pattern.compile("[.!?]+(?=\\s|$)|\\n+");

    private ArchiveChangeAnswer() {
    }

    // ── 응답 모양(서버 안) ─────────────────────────────────────────────

    static final class Line {
        final String type;   // SUMMARY / QUOTE / NOTE
        final String text;
        final List<String> refs;
        /** 모델이 쓴 문장인가 — 검증을 통과한 요약 한 줄만 참(서버 틀 문장은 거짓). */
        final boolean aiGenerated;

        Line(String type, String text, List<String> refs) {
            this(type, text, refs, false);
        }

        Line(String type, String text, List<String> refs, boolean aiGenerated) {
            this.type = type;
            this.text = text;
            this.refs = refs;
            this.aiGenerated = aiGenerated;
        }
    }

    /** 이 답에 서버가 만든 요약 줄(SUMMARY)이 있는가 — 있어야 모델에 요약을 맡긴다(줄이 없으면 바꿀 것이 없다). */
    static boolean hasSummary(ArchiveSearchService.Ans ans) {
        return summaryIndex(ans) >= 0;
    }

    private static int summaryIndex(ArchiveSearchService.Ans ans) {
        if (ans == null || ans.chg == null) {
            return -1;
        }
        for (int i = 0; i < ans.chg.lines.size(); i++) {
            if ("SUMMARY".equals(ans.chg.lines.get(i).type)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 검증을 통과한 모델 요약으로 서버 요약 줄을 바꾼다 — 절 줄과 평면 sentences(같은 순서로 펼친 것)를 함께 바꾼다. 인용 번호는 모델이 단 것(입력 범위 안, 호출자가 검증).
     * 인용 번호가 비면 바꾸지 않는다. 바꿨으면 true.
     */
    static boolean applySummary(ArchiveSearchService.Ans ans, String text, List<String> refs) {
        int i = summaryIndex(ans);
        if (i < 0 || text == null || text.isEmpty() || refs == null || refs.isEmpty()) {
            return false;
        }
        ans.chg.lines.set(i, new Line("SUMMARY", text, new ArrayList<String>(refs), true));
        ans.sents.set(i, new ArchiveSearchService.Sent(text, new ArrayList<String>(refs)));
        return true;
    }

    static final class Row {
        final Map<String, String> cells;
        final List<String> refs;
        final boolean changed;

        Row(Map<String, String> cells, List<String> refs, boolean changed) {
            this.cells = cells;
            this.refs = refs;
            this.changed = changed;
        }
    }

    static final class Chg {
        final List<Line> lines = new ArrayList<Line>();
        final List<Row> rows = new ArrayList<Row>();
        /** 답에 쓴 기록(날짜 오름차순) — 건수·낱말 표시용. */
        final List<ArchiveSearchService.Rec> used = new ArrayList<ArchiveSearchService.Rec>();
        /** 표 설명 글 — 근거 기록 건수·정렬·굵은 줄 안내. */
        String caption = "";
        /** 표에 행이 없을 때 글. */
        String emptyText = "값이 적힌 근거 기록이 없습니다.";
        /** 해석 줄('○○ 가산금리가 바뀐 이유로 이해하고 찾았습니다.') — 호출자가 기존 칩 문장 대신 낸다. */
        String interp;
    }

    // ── 질문 판정 ──────────────────────────────────────────────────────

    /** 질문에 변경 낱말이 있고 대상 낱말(핵심 명사)이 있으면 그 명사 목록, 아니면 빈 목록(= 이 틀을 쓰지 않는다). */
    static List<String> targetsOf(String question) {
        List<String> out = new ArrayList<String>();
        if (question == null) {
            return out;
        }
        String c = question.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        boolean changed = false;
        for (String w : CHANGE_WORDS) {
            if (c.contains(w)) {
                changed = true;
                break;
            }
        }
        if (!changed) {
            return out;
        }
        for (String t : TARGETS) {
            if (c.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    /** 표시용 대상 이름 — 질문 낱말 중 핵심 명사를 품은 첫 낱말('가산금리'), 없으면 첫 명사. */
    static String labelOf(String question, List<String> targets) {
        for (String t : ArchiveText.tokens(question)) {
            for (String n : targets) {
                if (t.contains(n)) {
                    return t;
                }
            }
        }
        return targets.isEmpty() ? "" : targets.get(0);
    }

    // ── 조립 ───────────────────────────────────────────────────────────

    private static boolean has(String hay, List<String> nouns) {
        if (hay == null) {
            return false;
        }
        String l = hay.toLowerCase(Locale.ROOT);
        for (String n : nouns) {
            if (l.contains(n)) {
                return true;
            }
        }
        return false;
    }

    private static final Comparator<ArchiveSearchService.Rec> BY_DATE_ASC = new Comparator<ArchiveSearchService.Rec>() {
        @Override
        public int compare(ArchiveSearchService.Rec a, ArchiveSearchService.Rec b) {
            String da = a.date == null ? "" : a.date;
            String db = b.date == null ? "" : b.date;
            int c = da.compareTo(db);
            return c != 0 ? c : a.id.compareTo(b.id);
        }
    };

    /** 기록 안에서 언급된 값 하나 — 값 글·갈래 낱말(없으면 null)·범위 여부·그 값이 든 문장. */
    private static final class M {
        final String val;
        final String lab;
        final boolean range;
        final String sent;

        M(String val, String lab, boolean range, String sent) {
            this.val = val;
            this.lab = lab;
            this.range = range;
            this.sent = sent;
        }
    }

    /** 이 기록에서 대상과 함께 언급된 값(문장별). 세트 이름(label)이 대상이면 기록 전체, 아니면 대상 낱말이 든 문장만. 날짜 모양은 값에서 뺀다. */
    private static List<M> mentionsOf(ArchiveSearchService.Rec r, List<String> nouns) {
        List<M> out = new ArrayList<M>();
        String base = DATE.matcher(r.text).replaceAll(" ");
        boolean whole = has(r.label, nouns);
        for (String s : SENT_SPLIT.split(base)) {
            String part = s.trim();
            if (part.isEmpty() || !(whole || has(part, nouns))) {
                continue;
            }
            Matcher rm = RANGE.matcher(part);
            while (rm.find()) {
                out.add(new M(rm.group().replaceAll("\\s+", ""), null, true, part));
            }
            String rest = RANGE.matcher(part).replaceAll(" ");
            Matcher vm = VALUE.matcher(rest);
            while (vm.find()) {
                out.add(new M(vm.group().replaceAll("\\s+", ""), galAround(rest, vm.start(), vm.end()), false, part));
            }
        }
        return out;
    }

    /** 낱말 하나의 갈래(신청·승인·본안·참고안), 아니면 null. 대안·참고는 참고안으로 읽는다. */
    private static String galOf(String w) {
        if (w == null) {
            return null;
        }
        if (w.contains("신청")) {
            return "신청";
        }
        if (w.contains("승인")) {
            return "승인";
        }
        if (w.contains("본안")) {
            return "본안";
        }
        if (w.contains("참고") || w.contains("대안")) {
            return "참고안";
        }
        return null;
    }

    /** 값 바로 앞 두 낱말(가까운 쪽부터) → 바로 뒤 두 낱말 순으로 갈래 낱말을 찾는다. 없으면 null. */
    private static String galAround(String s, int start, int end) {
        String[] before = WS.split(s.substring(0, start).trim());
        for (int k = before.length - 1, c = 0; k >= 0 && c < 2; k--, c++) {
            String g = galOf(before[k]);
            if (g != null) {
                return g;
            }
        }
        String after = s.substring(end);
        int sp = 0;
        while (sp < after.length() && !Character.isWhitespace(after.charAt(sp))) {
            sp++;   // 값에 붙은 조사('로')는 뗀다
        }
        String[] aw = WS.split(after.substring(sp).trim());
        for (int k = 0; k < aw.length && k < 2; k++) {
            String g = galOf(aw[k]);
            if (g != null) {
                return g;
            }
        }
        return null;
    }

    private static boolean hasAny(String s, String[] words) {
        if (s == null) {
            return false;
        }
        for (String w : words) {
            if (s.contains(w)) {
                return true;
            }
        }
        return false;
    }

    /** 예/아니오형 질문('~거지?'·'~바뀌었나'·'~맞아?')인가 — '왜·이유'가 든 질문은 아니다. */
    static boolean yesNoQuestion(String question) {
        if (question == null) {
            return false;
        }
        String c = question.replaceAll("[\\s?？.!]+", "");
        if (c.contains("왜") || c.contains("이유")) {
            return false;
        }
        for (String e : YESNO_ENDS) {
            if (c.endsWith(e)) {
                return true;
            }
        }
        return false;
    }

    /** 이전 값 → 새 값. 단위가 같으면 앞 값의 단위는 뗀다('0.13 → 0.12%p'). */
    private static String arrow(String from, String to) {
        Matcher a = UNIT_TAIL.matcher(from);
        Matcher b = UNIT_TAIL.matcher(to);
        if (a.matches() && b.matches() && a.group(2).equals(b.group(2))) {
            return a.group(1) + " → " + to;
        }
        return from + " → " + to;
    }

    /** 값 칸 — 단일 값 앞에 갈래 낱말(신청→승인→본안→참고안 순), 범위는 '범위 …'. 바뀐 행은 '이전 → 새'. */
    private static String cellOf(List<M> ms, boolean changed, String oldVal, String newVal) {
        if (changed) {
            return arrow(oldVal, newVal);
        }
        LinkedHashMap<String, String> valLab = new LinkedHashMap<String, String>();
        List<String> ranges = new ArrayList<String>();
        for (M m : ms) {
            if (m.range) {
                if (!ranges.contains(m.val)) {
                    ranges.add(m.val);
                }
            } else if (!valLab.containsKey(m.val) || valLab.get(m.val) == null) {
                valLab.put(m.val, m.lab);
            }
        }
        List<String> shown = new ArrayList<String>();
        for (int g = 0; g <= GAL_ORDER.length; g++) {
            for (Map.Entry<String, String> e : valLab.entrySet()) {
                String lab = e.getValue();
                boolean hit = g == GAL_ORDER.length ? lab == null : GAL_ORDER[g].equals(lab);
                if (hit) {
                    shown.add(lab == null ? e.getKey() : lab + " " + e.getKey());
                }
            }
        }
        for (String g : ranges) {
            shown.add("범위 " + g);
        }
        return String.join(", ", shown);
    }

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

    private static String srcOf(ArchiveSearchService.Rec r) {
        String base = "MEMO".equals(r.kind) ? "담당자 메모" : "이사회 회의록";
        return r.label == null || r.label.isEmpty() ? base : base + " · " + r.label;
    }

    private static boolean hasReason(String s) {
        for (String w : REASON_WORDS) {
            if (s.contains(w)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 답 만들기. 쓸 수 있는 기록(메모·회의록 중 대상 낱말이 든 것)이 하나도 없으면 null — 호출자가 기존 답으로 간다.
     * @param cand   권한을 통과한 조각(종류가 섞여도 된다 — 메모·회의록만 쓴다)
     * @param nouns  대상 핵심 명사({@link #targetsOf})
     * @param label  표시 대상 이름({@link #labelOf})
     * @param question 질문 글 — 예/아니오형이면 요약 첫머리가 달라진다(null 이면 아님)
     */
    static ArchiveSearchService.Ans build(List<ArchiveSearchService.Rec> cand, List<String> nouns, String label, String question) {
        if (nouns == null || nouns.isEmpty()) {
            return null;
        }
        List<ArchiveSearchService.Rec> found = new ArrayList<ArchiveSearchService.Rec>();
        for (ArchiveSearchService.Rec r : cand) {
            if (("MEMO".equals(r.kind) || "MINUTES".equals(r.kind)) && r.text != null && !r.text.isEmpty()
                    && (has(r.text, nouns) || has(r.label, nouns))) {
                found.add(r);
            }
        }
        Collections.sort(found, BY_DATE_ASC);
        // 근거에서 값이 비어 있는 기록(폐회 발언·출연금 메모 등)은 표·흐름 둘 다 뺀다. 값 있는 기록이 하나도 없으면 이 틀을 쓰지 않는다.
        List<ArchiveSearchService.Rec> recs = new ArrayList<ArchiveSearchService.Rec>();
        List<List<M>> mss = new ArrayList<List<M>>();
        for (ArchiveSearchService.Rec r : found) {
            List<M> ms = mentionsOf(r, nouns);
            if (!ms.isEmpty()) {
                recs.add(r);
                mss.add(ms);
            }
        }
        if (recs.isEmpty()) {
            return null;
        }
        if (recs.size() > ROWS_MAX) {
            recs = new ArrayList<ArchiveSearchService.Rec>(recs.subList(recs.size() - ROWS_MAX, recs.size()));
            mss = new ArrayList<List<M>>(mss.subList(mss.size() - ROWS_MAX, mss.size()));
        }

        // 값 흐름 — 언급된 값 모두(범위 제외), 날짜순, 처음 나온 순서로 한 번씩.
        int n = recs.size();
        LinkedHashSet<String> seen = new LinkedHashSet<String>();
        Map<String, ArchiveSearchService.Rec> firstRec = new LinkedHashMap<String, ArchiveSearchService.Rec>();
        for (int i = 0; i < n; i++) {
            for (M m : mss.get(i)) {
                if (!m.range && seen.add(m.val)) {
                    firstRec.put(m.val, recs.get(i));
                }
            }
        }
        // 바뀐 행 — 그 기록의 문장에 변경 표지가 있고 그 문장에 새 값(이전 본안과 다른 값)이 있을 때만. 참고안·검토·거론·대안·유지·예정 문맥의 값은 아니다.
        // 이전 본안 = 처음 나온 값, 그 뒤로는 메모의 '신청·승인·본안' 갈래 값과 바뀐 행의 새 값(회의록·문맥 낱말이 든 문장은 본안을 갱신하지 않는다).
        boolean[] changed = new boolean[n];
        String[] oldVal = new String[n];
        String[] newVal = new String[n];
        String prevMain = null;
        boolean anyChanged = false;
        for (int i = 0; i < n; i++) {
            List<M> ms = mss.get(i);
            for (M m : ms) {
                if (!changed[i] && !m.range && prevMain != null && !m.val.equals(prevMain) && !"참고안".equals(m.lab)
                        && hasAny(m.sent, CHANGE_MARKS) && !hasAny(m.sent, NOT_CHANGE)) {
                    changed[i] = true;
                    oldVal[i] = prevMain;
                    newVal[i] = m.val;
                    anyChanged = true;
                }
            }
            if (changed[i]) {
                prevMain = newVal[i];
                continue;
            }
            boolean memo = "MEMO".equals(recs.get(i).kind);
            for (M m : ms) {
                if (m.range || "참고안".equals(m.lab) || hasAny(m.sent, NOT_CHANGE)) {
                    continue;
                }
                boolean main = "본안".equals(m.lab) || "승인".equals(m.lab) || "신청".equals(m.lab);
                if (prevMain == null || (memo && main)) {
                    prevMain = m.val;
                }
            }
        }

        String instName = "";
        for (ArchiveSearchService.Rec r : recs) {
            if (r.instName != null && !r.instName.isEmpty()) {
                instName = r.instName;
                break;
            }
        }
        String target = label == null || label.isEmpty() ? nouns.get(0) : label;
        Chg chg = new Chg();
        chg.used.addAll(recs);

        // 1절 — 요약
        if (seen.size() >= 2) {
            String flow = String.join(" → ", seen);
            String lead = !yesNoQuestion(question) ? "" : anyChanged ? "네. " : "바뀐 기록은 찾지 못했습니다. ";
            String sum = lead + (instName.isEmpty() ? "" : instName + " ") + target + " 값을 날짜순으로 보면 " + flow + "입니다.";
            List<String> refs = new ArrayList<String>();
            List<String> texts = new ArrayList<String>();
            for (ArchiveSearchService.Rec r : firstRec.values()) {
                if (!refs.contains(r.id)) {
                    refs.add(r.id);
                    texts.add(r.text);
                }
            }
            if (ArchiveText.grounded(sum, texts)) {
                chg.lines.add(new Line("SUMMARY", sum, refs));
            }   // 근거 검사에 걸리면 이 줄만 뺀다 — 표는 그대로
            // 바뀐 기록과 그 바로 앞 기록에서 이유 문장을 원문 그대로 인용
            LinkedHashSet<Integer> pick = new LinkedHashSet<Integer>();
            for (int i = 0; i < n; i++) {
                if (changed[i]) {
                    if (i > 0) {
                        pick.add(Integer.valueOf(i - 1));
                    }
                    pick.add(Integer.valueOf(i));
                }
            }
            List<Integer> order = new ArrayList<Integer>(pick);
            Collections.sort(order);
            Set<String> quoted = new LinkedHashSet<String>();
            int quotes = 0;
            for (Integer idx : order) {
                ArchiveSearchService.Rec r = recs.get(idx.intValue());
                for (String s : SENT_SPLIT.split(r.text)) {
                    String t = s.replaceAll("\\s+", " ").trim();
                    if (t.isEmpty() || !hasReason(t) || quotes >= QUOTE_MAX || !quoted.add(t)) {
                        continue;
                    }
                    String body = t.length() > QUOTE_LEN ? t.substring(0, QUOTE_LEN) + "…" : t;
                    String dated = body.startsWith("(") || r.date == null ? body : "(" + r.date + ") " + body;
                    // 출처 종류를 끝에 붙인다 — 작성 역할(팀장 등)은 서버 기록에 없다(Rec.team 은 부서)
                    String text = dated + " (" + ("MEMO".equals(r.kind) ? "담당자 메모" : "이사회 회의록") + ")";
                    chg.lines.add(new Line("QUOTE", text, Collections.singletonList(r.id)));
                    quotes++;
                }
            }
            if (quotes == 0) {
                chg.lines.add(new Line("NOTE", notFoundNote(recs), new ArrayList<String>()));
            }
        } else {
            chg.lines.add(new Line("NOTE", target + " 값이 바뀐 기록은 찾지 못했습니다.", new ArrayList<String>()));
        }

        // 2절 — 근거 표(날짜 오름차순)
        for (int i = 0; i < n; i++) {
            ArchiveSearchService.Rec r = recs.get(i);
            Map<String, String> cells = new LinkedHashMap<String, String>();
            cells.put("date", r.date == null ? "" : r.date);
            cells.put("src", srcOf(r));
            cells.put("value", cellOf(mss.get(i), changed[i], oldVal[i], newVal[i]));
            cells.put("excerpt", ArchiveText.snippet(r.text, nouns));
            chg.rows.add(new Row(cells, Collections.singletonList(r.id), changed[i]));
        }

        // 평면(sentences) — 같은 내용을 펼친다(하위 호환: 절 없이 그리는 화면용)
        List<ArchiveSearchService.Sent> flat = new ArrayList<ArchiveSearchService.Sent>();
        for (Line l : chg.lines) {
            flat.add(new ArchiveSearchService.Sent(l.text, l.refs));
        }
        for (Row r : chg.rows) {
            String val = r.cells.get("value");
            flat.add(new ArchiveSearchService.Sent(r.cells.get("date") + " · " + r.cells.get("src")
                    + (val.isEmpty() ? "" : " · " + val) + " — " + r.cells.get("excerpt"), r.refs));
        }
        chg.caption = "근거 기록 " + n + "건, 오래된 날짜부터." + (anyChanged ? " 굵은 줄이 값이 바뀐 기록입니다." : "");
        chg.interp = (instName.isEmpty() ? "" : instName + " ") + target + (lastJong(target) > 0 ? "이" : "가") + " 바뀐 이유로 이해하고 찾았습니다.";
        ArchiveSearchService.Ans ans = new ArchiveSearchService.Ans("EXTRACT", flat, null);
        ans.chg = chg;
        return ans;
    }

    /** '어디에서 찾았는데 없다' — 찾은 기록의 종류·건수를 사실대로(기록 수는 표에 든 행 수). */
    static String notFoundNote(List<ArchiveSearchService.Rec> recs) {
        int memo = 0;
        int minutes = 0;
        for (ArchiveSearchService.Rec r : recs) {
            if ("MEMO".equals(r.kind)) {
                memo++;
            } else {
                minutes++;
            }
        }
        List<String> where = new ArrayList<String>();
        if (memo > 0) {
            where.add("담당자 메모 " + memo + "건");
        }
        if (minutes > 0) {
            where.add("이사회 회의록 " + minutes + "건");
        }
        return String.join(", ", where) + "에서 찾았으나 바뀐 이유를 적은 기록이 없습니다.";
    }
}
