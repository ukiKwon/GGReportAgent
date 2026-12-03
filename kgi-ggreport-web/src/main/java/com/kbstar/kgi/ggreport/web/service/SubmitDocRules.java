package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.support.NoticeText;
import com.kbstar.kgi.ggreport.web.support.Pii;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 공고 원문 줄 → 제출서류 목록(NEXT 133 2차, planner 2026-12-01_1057 4절). 규칙 기반·결정적(같은 입력 → 같은 출력), LLM 없음, 원문 조각만 쓴다(지어내지 않음).
 * 제목 = '제출서류'·'구비서류'가 든 줄(번호 머리 + 40자 이하, 또는 머리 없이 30자 이하). 후보 중 서류가 가장 많이 나오는 것을 고른다.
 * 끝 = 제목과 같거나 높은 급의 머리, 기호 없는 긴 줄 2개 연속, 60줄. 서류 줄 = 제목보다 낮은 급의 머리. 쉼표로만 나눈다(괄호 안 제외, '및' 은 나누지 않음).
 * 부수는 원문 그대로. 참조 줄('기타 …서류', 괄호 밖 '참조·지정하는·요구하는', '⇒')은 안내로. '※'·'☞' 줄과 이어지는 줄은 주의 문구로.
 * 머리 없는 짧은 줄(20자 이하)이 서류 줄 앞에 오면 묶음 이름(여러 줄이면 합침). 번호 줄 아래 '-' 줄은 '부모 - 하위'. ':' 로 시작하는 줄은 앞 서류를 묶음으로 바꾼다.
 * 같은 이름(띄어쓰기·괄호 기호 무시)은 같은 묶음 안에서만 한 번.
 *
 * <p>개인정보(security 12-01, fail-closed): 파싱 중에는 줄 단위로 걸러내지만(Pii.scanExternalDeep) 묶음 이름으로 합친 다음 줄·제목 줄과 제목 괄호·여러 줄을 합친 글은
 * 줄 단위 검사를 지나가므로, <b>저장 직전에</b> {@link #screen} 이 저장할 글 전부(서류 칸·원문 줄·안내)를 scanExternalDeep + scanLoose 로 다시 본다.
 * 서류 칸에서 걸리면 그 서류는 넣지 않고(piiSkipped), 원문 줄·안내에서 걸리면 글을 NULL 로 두고 역할을 PII 로 바꾼다.
 */
final class SubmitDocRules {

    static final int MAX_TITLES = 20, MAX_SECTION_LINES = 60, MAX_DOCS = 50;
    static final int TITLE_HEAD_MAX = 40, TITLE_PLAIN_MAX = 30, GROUP_MAX = 20, LONG_LINE = 40;
    static final int NAME_MAX = 100, FIELD_MAX = 100, NOTE_MAX = 300, RAW_MAX = 200;
    static final int DASH = 7;

    static final String TITLE = "TITLE", GROUP = "GROUP", ITEM = "ITEM", PARENT = "PARENT", FORM = "FORM", MEMO = "MEMO",
            CAUTION = "CAUTION", REF = "REF", OTHER = "OTHER", PII = "PII";

    static final class Line {
        final String text;
        final int page;

        Line(String text, int page) {
            this.text = text == null ? "" : text;
            this.page = page;
        }
    }

    static final class Doc {
        String name, copies, memo, form, group, raw;
        int line, page;
        boolean dropped;
    }

    static final class Note {
        final String kind;
        String text;
        final int line;

        Note(String kind, String text, int line) {
            this.kind = kind;
            this.text = text;
            this.line = line;
        }
    }

    static final class Src {
        final int line, page;
        String role;
        final String text;
        List<Doc> docs = Collections.emptyList();

        Src(int line, int page, String role, String text) {
            this.line = line;
            this.page = page;
            this.role = role;
            this.text = text;
        }
    }

    static final class Parsed {
        final List<Doc> docs = new ArrayList<>();
        final List<Note> notes = new ArrayList<>();
        final List<Src> src = new ArrayList<>();
        boolean found;
        int dupInFile, tooLong;

        int live() {
            int n = 0;
            for (Doc d : docs) {
                if (!d.dropped) n++;
            }
            return n;
        }
    }

    /** 저장 직전 검사를 지난 모습 — Parsed 는 고치지 않고(읽기 결과는 기억장치에 공유된다) 새 목록을 만든다. */
    static final class Screened {
        final List<Doc> docs = new ArrayList<>();      // 저장할 서류(원래 순서)
        final List<Src> src = new ArrayList<>();       // 걸린 줄은 role=PII·text=null
        final List<Note> notes = new ArrayList<>();    // 걸린 안내는 kind=PII·text=null
        int piiSkipped;                                // 개인정보로 보여 넣지 않은 서류 수
        int liveNotes() {
            int n = 0;
            for (Note x : notes) {
                if (!PII.equals(x.kind)) n++;
            }
            return n;
        }
    }

    static final class Late extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Late() {
            super(null, null, false, false);
        }
    }

    private static final String HAN = "[가나다라마바사아자차카타파하]";
    private static final Object[][] HEADS = {
            {Pattern.compile("^[ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ]{1,4}\\s*[.)]?\\s*"), 0},
            {Pattern.compile("^제\\s*\\d{1,2}\\s*[장절]\\s*"), 0},
            {Pattern.compile("^\\d{1,2}\\s*\\.(?!\\d)\\s*"), 1},
            {Pattern.compile("^[□■◆◇▣]\\s*"), 2},
            {Pattern.compile("^" + HAN + "\\s*\\.\\s*"), 2},
            {Pattern.compile("^\\(\\s*\\d{1,2}\\s*\\)\\s*"), 3},
            {Pattern.compile("^\\d{1,2}\\s*\\)\\s*"), 4},
            {Pattern.compile("^\\(\\s*" + HAN + "\\s*\\)\\s*"), 4},
            {Pattern.compile("^" + HAN + "\\s*\\)\\s*"), 4},
            {Pattern.compile("^[\\u2460-\\u2473]\\s*"), 5},
            {Pattern.compile("^[○◦●·•▪▶▷◎∙ㆍ・]\\s*"), 6},
            {Pattern.compile("^[-‐–—―]\\s*"), DASH},
    };
    private static final Pattern FORM_RX = Pattern.compile(
            "\\[\\s*(?:서식|별지|별첨|양식)\\s*(?:제\\s*)?\\d{1,2}\\s*호?\\s*(?:서식)?\\s*\\]"
                    + "|\\(\\s*(?:붙임|별지|별첨|서식|양식)\\s*(?:제\\s*)?\\d{1,2}\\s*호?\\s*(?:서식)?\\s*\\)"
                    + "|<\\s*(?:서식|별지|양식)\\s*\\d{1,2}\\s*>");
    private static final Pattern TAIL_COPIES = Pattern.compile("((?:각\\s*)?\\d{1,3}\\s*부)\\s*\\.?\\s*(?:\\(([^()]*)\\))?\\s*\\.?\\s*$");
    private static final Pattern PIECE_COPIES = Pattern.compile("((?:각\\s*)?\\d{1,3}\\s*부)\\s*\\.?\\s*$");
    private static final Pattern ANY_COPIES = Pattern.compile("\\d{1,3}\\s*부");
    private static final Pattern LEAD_PAREN = Pattern.compile("^\\(([^()]{1,60})\\)\\s*");
    private static final Pattern TRAIL_PAREN = Pattern.compile("\\(([^()]{1,60})\\)\\s*\\.?\\s*$");
    private static final Pattern PAREN = Pattern.compile("\\(([^()]{1,80})\\)");
    private static final Pattern WORDY = Pattern.compile("[가-힣A-Za-z]");

    private SubmitDocRules() {
    }

    static final class Head {
        final int rank, len;

        Head(int r, int l) {
            rank = r;
            len = l;
        }
    }

    static Head head(String t) {
        for (Object[] h : HEADS) {
            Matcher m = ((Pattern) h[0]).matcher(t);
            if (m.find()) return new Head((Integer) h[1], m.end());
        }
        return null;
    }

    static boolean isTitle(String t) {
        String sq = squeeze(t);
        if (!sq.contains("제출서류") && !sq.contains("구비서류")) return false;
        return head(t) != null ? sq.length() <= TITLE_HEAD_MAX : sq.length() <= TITLE_PLAIN_MAX;
    }

    /** @throws Late 마감을 넘기면(일부 결과를 내지 않는다). */
    static Parsed parse(List<Line> lines, long deadlineNanos) {
        Map<Integer, Boolean> piiMemo = new HashMap<>();
        Parsed best = null;
        int titles = 0;
        for (int i = 0; i < lines.size() && titles < MAX_TITLES; i++) {
            if (System.nanoTime() - deadlineNanos > 0) throw new Late();
            if (!isTitle(lines.get(i).text.trim())) continue;
            titles++;
            Parsed p = section(lines, i, deadlineNanos, piiMemo);
            if (p.live() > (best == null ? 0 : best.live())) best = p;
        }
        if (best == null) return new Parsed();
        best.found = true;
        dedupe(best);
        return best;
    }

    private static Parsed section(List<Line> lines, int ti, long dl, Map<Integer, Boolean> piiMemo) {
        Parsed p = new Parsed();
        Line tl = lines.get(ti);
        String tt = tl.text.trim();
        Head th = head(tt);
        int endRank = th == null ? 2 : th.rank;
        p.src.add(new Src(ti + 1, tl.page, TITLE, tt));
        Matcher tm = PAREN.matcher(tt);
        while (tm.find()) {
            String in = tm.group(1).replaceFirst("^[※☞]\\s*", "").trim();
            if (!in.isEmpty()) p.notes.add(new Note(squeeze(in).contains("참조") ? REF : CAUTION, cut(in, NOTE_MAX), ti + 1));
        }
        String group = null;
        Note caution = null;
        int longRun = 0;
        List<Doc> last = null;                  // 바로 앞 서류 줄이 만든 서류
        List<Doc> parent = null;
        String parentName = null;
        boolean parentDone = false;
        int end = Math.min(lines.size(), ti + 1 + MAX_SECTION_LINES);
        for (int j = ti + 1; j < end; j++) {
            if (System.nanoTime() - dl > 0) throw new Late();
            Line ln = lines.get(j);
            String t = ln.text.trim();
            if (t.isEmpty()) continue;
            int no = j + 1;
            if (pii(t, j, dl, piiMemo)) {
                p.src.add(new Src(no, ln.page, PII, null));
                continue;
            }
            if (t.startsWith("※") || t.startsWith("☞")) {
                caution = new Note(CAUTION, cut(t.substring(1).trim(), NOTE_MAX), no);
                p.notes.add(caution);
                p.src.add(new Src(no, ln.page, CAUTION, t));
                longRun = 0;
                continue;
            }
            Head h = head(t);
            if (h != null && h.rank <= endRank) break;
            if (h != null) {
                caution = null;
                longRun = 0;
                String body = t.substring(h.len).trim();
                if (body.isEmpty()) {
                    p.src.add(new Src(no, ln.page, OTHER, t));
                    continue;
                }
                if (isRef(body)) {
                    p.notes.add(new Note(REF, cut(body, NOTE_MAX), no));
                    p.src.add(new Src(no, ln.page, REF, t));
                    continue;
                }
                List<Doc> made = items(body, group, t, no, ln.page, p);
                if (h.rank == DASH && parentName != null) {
                    if (!parentDone) {
                        drop(p, parent);
                        parentDone = true;
                    }
                    for (Doc d : made) d.name = cut(parentName + " - " + d.name, NAME_MAX);
                } else {
                    boolean numbered = h.rank >= 3 && h.rank <= 5;
                    parent = made;
                    parentName = numbered && made.size() == 1 ? made.get(0).name : null;
                    parentDone = false;
                }
                last = made;
                add(p, made, new Src(no, ln.page, ITEM, t));
                continue;
            }
            if ((t.startsWith(":") || t.startsWith("：")) && last != null && !last.isEmpty()) {
                group = cut(last.get(0).name, FIELD_MAX);
                drop(p, last);
                List<Doc> made = items(t.substring(1).trim(), group, t, no, ln.page, p);
                last = made;
                parentName = null;
                add(p, made, new Src(no, ln.page, ITEM, t));
                continue;
            }
            if (isFormOnly(t) && last != null && !last.isEmpty()) {
                Doc d = last.get(last.size() - 1);
                d.form = joinCut(d.form, forms(t), " ");
                p.src.add(new Src(no, ln.page, FORM, t));
                continue;
            }
            if (t.startsWith("(") && last != null && !last.isEmpty()) {
                Doc d = last.get(last.size() - 1);
                List<String> fs = new ArrayList<>();
                String rest = takeForms(t, fs);
                if (!fs.isEmpty()) d.form = joinCut(d.form, String.join(" ", fs), " ");
                rest = rest.trim().replaceAll("^\\((.*)\\)$", "$1").trim();
                if (!rest.isEmpty()) d.memo = joinCut(d.memo, rest, "; ");
                p.src.add(new Src(no, ln.page, MEMO, t));
                continue;
            }
            if (isRef(t)) {
                p.notes.add(new Note(REF, cut(t, NOTE_MAX), no));
                p.src.add(new Src(no, ln.page, REF, t));
                continue;
            }
            if (squeeze(t).length() <= GROUP_MAX && groupAhead(lines, j, end, endRank)) {
                StringBuilder g = new StringBuilder(t);
                p.src.add(new Src(no, ln.page, GROUP, t));
                int k = j + 1;
                while (k < end) {
                    String u = lines.get(k).text.trim();
                    if (u.isEmpty()) {
                        k++;
                        continue;
                    }
                    if (head(u) != null || squeeze(u).length() > GROUP_MAX || u.startsWith("※")) break;
                    g.append(u.startsWith("(") ? "" : " ").append(u);
                    p.src.add(new Src(k + 1, lines.get(k).page, GROUP, u));
                    k++;
                }
                group = cut(NoticeText.tidy(g), FIELD_MAX);
                j = k - 1;
                caution = null;
                longRun = 0;
                parentName = null;
                last = null;
                continue;
            }
            if (caution != null) {
                caution.text = cut(caution.text + " " + t, NOTE_MAX);
                p.src.add(new Src(no, ln.page, CAUTION, t));
                continue;
            }
            if (squeeze(t).length() > LONG_LINE && ++longRun >= 2) break;
            p.src.add(new Src(no, ln.page, OTHER, t));
        }
        return p;
    }

    /** 서류 줄 본문 → 서류(쉼표로 나눔). 부수·서식·비고를 떼어 낸다. */
    static List<Doc> items(String body, String group, String raw, int no, int page, Parsed p) {
        String s = body.trim();
        String leadMemo = null;
        Matcher lm = LEAD_PAREN.matcher(s);
        if (lm.find() && !FORM_RX.matcher(lm.group()).find()) {
            leadMemo = lm.group(1).trim();
            s = s.substring(lm.end());
        }
        List<String> lineForms = new ArrayList<>();
        s = takeTrailingForms(s, lineForms);
        String lineCopies = null, tailMemo = null;
        int colon = indexOutside(s, ':', '：');
        if (colon > 0 && ANY_COPIES.matcher(s.substring(colon + 1)).find()) {
            lineCopies = trimDot(s.substring(colon + 1).trim());
            s = s.substring(0, colon);
        } else {
            Matcher cm = TAIL_COPIES.matcher(s);
            if (cm.find()) {
                String paren = cm.group(2);
                if (paren != null && (paren.contains("원본") || paren.contains("사본"))) {
                    lineCopies = cm.group(1) + "(" + paren + ")";
                } else {
                    lineCopies = cm.group(1);
                    tailMemo = paren == null || paren.trim().isEmpty() ? null : paren.trim();
                }
                s = s.substring(0, cm.start());
            }
        }
        s = takeTrailingForms(trimDot(s.trim()), lineForms);
        List<String> pieces = splitComma(s);
        List<Doc> out = new ArrayList<>();
        for (int i = 0; i < pieces.size(); i++) {
            String pc = pieces.get(i).trim();
            List<String> fs = new ArrayList<>();
            pc = takeForms(pc, fs);
            String copies = lineCopies, memo = null;
            Matcher pm = PIECE_COPIES.matcher(pc);
            if (pm.find() && pm.start() > 0) {
                copies = pm.group(1);
                pc = pc.substring(0, pm.start());
            }
            Matcher tp = TRAIL_PAREN.matcher(pc.trim());
            if (tp.find() && tp.start() > 0) {
                memo = tp.group(1).trim();
                pc = pc.trim().substring(0, tp.start());
            }
            String name = trimDot(pc.replaceAll("\\s+", " ").trim());
            if (name.isEmpty() || !WORDY.matcher(name).find()) continue;
            if (name.length() > NAME_MAX) {
                p.tooLong++;
                continue;
            }
            Doc d = new Doc();
            d.name = name;
            d.copies = cut(copies, FIELD_MAX);
            String m = i == 0 ? leadMemo : null;
            m = joinCut(m, memo, "; ");
            m = joinCut(m, tailMemo, "; ");
            d.memo = cut(m, FIELD_MAX);
            if (i == pieces.size() - 1) fs.addAll(lineForms);
            d.form = fs.isEmpty() ? null : cut(String.join(" ", fs), FIELD_MAX);
            d.group = group;
            d.raw = cut(raw, RAW_MAX);
            d.line = no;
            d.page = page;
            out.add(d);
        }
        return out;
    }

    // ── 저장 직전 검사(fail-closed) ──

    /**
     * 저장할 글 전부를 Pii.scanExternalDeep + scanLoose 로 다시 본다. 마감을 넘기면 걸린 것으로 본다(fail-closed).
     * ① 서류: name·copies·memo·form·group·raw 중 하나라도 걸리면 그 서류는 넣지 않는다(piiSkipped).
     * ② 원문 줄(L): 걸리면 text=null·role=PII. 묶음 이름·주의 문구처럼 여러 줄을 합친 글은 같은 역할로 이어진 줄을 합쳐서도 보고, 걸리면 그 줄 모두를 가린다.
     * ③ 안내(N): 걸리면 text=null·kind=PII. Parsed 는 고치지 않는다.
     */
    static Screened screen(Parsed p, long deadlineNanos) {
        Screened s = new Screened();
        for (Doc d : p.docs) {
            if (d.dropped) continue;
            if (hit(d.name, deadlineNanos) || hit(d.copies, deadlineNanos) || hit(d.memo, deadlineNanos)
                    || hit(d.form, deadlineNanos) || hit(d.group, deadlineNanos) || hit(d.raw, deadlineNanos)) {
                s.piiSkipped++;
                continue;
            }
            s.docs.add(d);
        }
        int n = p.src.size();
        boolean[] bad = new boolean[n];
        for (int i = 0; i < n; i++) {
            Src o = p.src.get(i);
            bad[i] = PII.equals(o.role) || hit(o.text, deadlineNanos);
        }
        // 묶음 이름·주의 문구는 여러 줄을 합쳐 쓴다 — 같은 역할로 이어진 줄을 합친 글에서 걸리면 그 줄 모두를 가린다(번호가 줄 경계에서 이어지는 경우)
        for (int i = 0; i < n; i++) {
            String role = p.src.get(i).role;
            if (!GROUP.equals(role) && !CAUTION.equals(role)) continue;
            int j = i;
            StringBuilder joined = new StringBuilder(p.src.get(i).text == null ? "" : p.src.get(i).text);
            while (j + 1 < n && role.equals(p.src.get(j + 1).role)) {
                j++;
                String t = p.src.get(j).text;
                joined.append(' ').append(t == null ? "" : t);
            }
            if (j > i && hit(joined.toString(), deadlineNanos)) {
                for (int k = i; k <= j; k++) bad[k] = true;
            }
            i = j;
        }
        for (int i = 0; i < n; i++) {
            Src o = p.src.get(i);
            Src c = new Src(o.line, o.page, bad[i] ? PII : o.role, bad[i] ? null : o.text);
            c.docs = o.docs;
            s.src.add(c);
        }
        for (Note o : p.notes) {
            s.notes.add(hit(o.text, deadlineNanos) ? new Note(PII, null, o.line) : o);
        }
        return s;
    }

    /** 개인정보 모양이 있으면 true — 서류 칸·원문 줄·안내가 같은 기준을 쓴다. 검사가 마감을 넘기면 true(fail-closed). */
    static boolean hit(String text, long deadlineNanos) {
        if (text == null || text.isEmpty()) return false;
        try {
            return !Pii.scanExternalDeep(text, deadlineNanos).isEmpty() || !Pii.scanLoose(text).isEmpty();
        } catch (Pii.ScanTimeoutException e) {
            return true;
        }
    }

    // ── 도우미 ──
    private static boolean groupAhead(List<Line> lines, int j, int end, int endRank) {
        int shorts = 0;
        for (int k = j; k < end && shorts <= 3; k++) {
            String u = lines.get(k).text.trim();
            if (u.isEmpty()) continue;
            if (k == j && u.startsWith("(")) return false;          // '(' 줄은 묶음을 시작하지 않는다(이어진 비고)
            Head h = head(u);
            if (h != null) return shorts >= 1 && h.rank > endRank;
            if (u.startsWith("※") || squeeze(u).length() > GROUP_MAX) return false;
            shorts++;
        }
        return false;
    }

    static boolean isRef(String s) {
        String out = squeeze(s.replaceAll("\\([^()]*\\)", "")).replaceAll("[.。]+$", "");
        return (out.startsWith("기타") && out.endsWith("서류")) || out.contains("참조") || out.contains("지정하는")
                || out.contains("요구하는") || out.contains("⇒");
    }

    private static boolean isFormOnly(String t) {
        return FORM_RX.matcher(t).find() && FORM_RX.matcher(t).replaceAll("").replaceAll("[\\s.,]", "").isEmpty();
    }

    private static String forms(String t) {
        List<String> fs = new ArrayList<>();
        takeForms(t, fs);
        return String.join(" ", fs);
    }

    private static String takeForms(String s, List<String> into) {
        Matcher m = FORM_RX.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String f = m.group().trim();
            into.add(f.startsWith("(") ? f.substring(1, f.length() - 1).trim() : f);
            m.appendReplacement(sb, " ");
        }
        m.appendTail(sb);
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private static String takeTrailingForms(String s, List<String> into) {
        String t = s.trim();
        while (true) {
            Matcher m = FORM_RX.matcher(t);
            int at = -1, endAt = -1;
            while (m.find()) {
                at = m.start();
                endAt = m.end();
            }
            if (at < 0 || !t.substring(endAt).replaceAll("[\\s.]", "").isEmpty()) return t;
            String f = t.substring(at, endAt).trim();
            into.add(0, f.startsWith("(") ? f.substring(1, f.length() - 1).trim() : f);
            t = trimDot(t.substring(0, at).trim());
        }
    }

    private static int indexOutside(String s, char a, char b) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(' || c == '[' || c == '「') depth++;
            else if ((c == ')' || c == ']' || c == '」') && depth > 0) depth--;
            else if (depth == 0 && (c == a || c == b)) return i;
        }
        return -1;
    }

    static List<String> splitComma(String s) {
        List<String> out = new ArrayList<>();
        int depth = 0, from = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(' || c == '[' || c == '「') depth++;
            else if ((c == ')' || c == ']' || c == '」') && depth > 0) depth--;
            else if (depth == 0 && (c == ',' || c == '，')) {
                out.add(s.substring(from, i));
                from = i + 1;
            }
        }
        out.add(s.substring(from));
        return out;
    }

    private static void add(Parsed p, List<Doc> made, Src src) {
        for (Doc d : made) {
            if (p.live() < MAX_DOCS) p.docs.add(d);
            else d.dropped = true;
        }
        src.docs = made;
        p.src.add(src);
    }

    private static void drop(Parsed p, List<Doc> docs) {
        if (docs == null) return;
        for (Doc d : docs) d.dropped = true;
        for (Src s : p.src) {
            if (s.docs == docs) s.role = PARENT;
        }
    }

    private static void dedupe(Parsed p) {
        Set<String> seen = new HashSet<>();
        for (Doc d : p.docs) {
            if (d.dropped) continue;
            if (!seen.add(key(d.group, d.name))) {
                d.dropped = true;
                p.dupInFile++;
            }
        }
    }

    /** 같은 이름 판정 열쇠 — 묶음 + 이름, 띄어쓰기·괄호 기호·가운뎃점·마침표 무시. 같은 묶음 안에서만 겹친다. */
    static String key(String group, String name) {
        return norm(group) + "\u0000" + norm(name);
    }

    static String norm(String s) {
        return s == null ? "" : squeeze(s).replaceAll("[()\\[\\]{}「」『』<>〈〉.,·ㆍ・∙\\-‐–—]", "").toLowerCase(Locale.ROOT);
    }

    private static boolean pii(String t, int j, long dl, Map<Integer, Boolean> memo) {
        Boolean b = memo.get(j);
        if (b != null) return b;
        try {
            b = !Pii.scanExternalDeep(t, dl).isEmpty();
        } catch (Pii.ScanTimeoutException e) {
            throw new Late();
        }
        memo.put(j, b);
        return b;
    }

    static String squeeze(String s) {
        return s == null ? "" : s.replaceAll("[\\s\\u00a0\\u3000]+", "");
    }

    private static String trimDot(String s) {
        return s == null ? null : s.replaceAll("[\\s.。]+$", "").trim();
    }

    private static String cut(String s, int n) {
        return s == null ? null : NoticeText.cut(s.trim(), n);
    }

    private static String joinCut(String a, String b, String sep) {
        if (b == null || b.isEmpty()) return a;
        return a == null || a.isEmpty() ? cut(b, FIELD_MAX) : cut(a + sep + b, FIELD_MAX);
    }
}
