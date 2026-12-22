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
 * (12-11 샘플 7건 보강) 글머리 기호 '․ ‧ ･ ▸ ► ❍ ॰ ㅇ'(급 6)·'❏ ❑'(급 2). 제목이 글머리 기호면 제목 다음 첫 '다른' 기호를 자식 급으로 본다(중랑형 '- 제출서류' 아래 '․').
 * 쉼표로 끝난 서류 줄 다음의 머리 없는 줄은 이어진 서류 줄. 머리 규칙으로 서류가 0이면 표 칸 줄('n부'·서류 이름 끝말, 2개 이상)로 한 번 더 본다(수치모델형).
 * 장 제목(Ⅰ·제n장) 구역 안에 서류가 나오는 제목이 또 있으면 바깥 장 제목은 고르지 않는다(강원형). 목차 줄·'※' 줄은 제목이 아니다. '신청서류'도 제목 낱말.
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
        int stop;                               // 구역이 끝난 줄 번호(0부터, 그 줄은 구역 밖)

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
            {Pattern.compile("^[□■◆◇▣\\u274F\\u2751]\\s*"), 2},
            {Pattern.compile("^" + HAN + "\\s*\\.\\s*"), 2},
            {Pattern.compile("^\\(\\s*\\d{1,2}\\s*\\)\\s*"), 3},
            {Pattern.compile("^\\d{1,2}\\s*\\)\\s*"), 4},
            {Pattern.compile("^\\(\\s*" + HAN + "\\s*\\)\\s*"), 4},
            {Pattern.compile("^" + HAN + "\\s*\\)\\s*"), 4},
            {Pattern.compile("^[\\u2460-\\u2473]\\s*"), 5},
            {Pattern.compile("^[○◦●·•▪▶▷◎∙ㆍ・\\u2024\\u2027\\uFF65\\u25B8\\u25BA\\u274D\\u0970\\u3147]\\s*"), 6},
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
    // ④ 글자에 붙은 쪽번호 '…제출방법18'도 목차
    private static final Pattern TOC_TAIL = Pattern.compile("(?:[.·…‥ㆍ・\\-]{3,}|\\s|(?<=[가-힣)]))\\s*\\d{1,3}\\s*(?:p|P|쪽)?\\s*$");
    // ③ 문장 끝('…신청합니다.')·서식 붙임 머리는 제목이 아니다
    private static final Pattern SENTENCE_END = Pattern.compile("(?:합니다|하십시오|하시오|한다|없다|바랍니다|야\\s*함|할\\s*것)\\s*[.。]?$");
    private static final Pattern NON_TITLE_LEAD = Pattern.compile("^(?:붙임|별첨|별지|첨부)\\s*(?:제\\s*)?[\\d:：.]");
    // ② 쪽번호 줄 '- 2 -', 지참 안내
    private static final Pattern PAGE_NO = Pattern.compile("^[-‐–—―\\u2011]\\s*\\d{1,3}\\s*[-‐–—―\\u2011]$");
    private static final Pattern CARRY = Pattern.compile("지참(?:함|할것|하여야함|바람)?[.。]?$");
    // ⑤ 표 칸형 조건 칸
    private static final Pattern COND_CELL = Pattern.compile("^(?:해당시|해당시제출|필요시|해당자|해당하는경우)$");
    private static final Pattern AGENT_ONE = Pattern.compile("^대리인(?:제출시|접수시)$");
    private static final Pattern AGENT_TAIL = Pattern.compile("^(?:제출시|접수시)$");
    private static final Pattern DOC_TAIL = Pattern.compile(
            "(?:신청서|제안서|요약서|확인서|증명서|증명원|등본|초본|사본|각서|동의서|서약서|위임장|인감계|재무제표|계획서|명세서|자료|증빙서류)$");
    private static final Pattern CELL_FORM = Pattern.compile("^제\\s*\\d{1,2}(?:\\s*-\\s*\\d{1,2})?\\s*호$");
    static final int CELL_MIN = 2;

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
        if (!sq.contains("제출서류") && !sq.contains("구비서류") && !sq.contains("신청서류")) return false;
        return titleShape(t);
    }

    /** 약한 제목(기획 12-22 판정 2) — 핵심 낱말 제목이 하나도 서류를 못 낸 공고에서만 2차로 본다. '입찰서류 제출'·'첨부서류'. */
    static boolean isWeakTitle(String t) {
        String sq = squeeze(t);
        if (!sq.contains("입찰서류제출") && !sq.contains("첨부서류")) return false;
        return titleShape(t);
    }

    /** 제목 모양 공통 — 주의 문구·목차 줄·붙임 머리·문장 끝·부수(괄호 밖)가 있는 줄은 제목이 아니다. */
    private static boolean titleShape(String t) {
        if (t.startsWith("※") || t.startsWith("☞") || t.startsWith("*") || t.startsWith("＊")) return false;   // 주의 문구(중랑형 '※ 제출서류 밀봉 … 지참')
        if (TOC_TAIL.matcher(t).find()) return false;                // 목차 줄('… ------ 10'·'… 15p'·'…방법18')
        if (NON_TITLE_LEAD.matcher(t).find() || SENTENCE_END.matcher(t).find()) return false;   // '붙임 1.…'·'…신청합니다.'
        if (ANY_COPIES.matcher(t.replaceAll("\\([^()]*\\)", "")).find()) return false;           // '2. …제출서류 각 1부'(서식 붙임 칸) — 괄호 안 부수는 허용
        String sq = squeeze(t);
        return head(t) != null ? sq.length() <= TITLE_HEAD_MAX : sq.length() <= TITLE_PLAIN_MAX;
    }

    /** @throws Late 마감을 넘기면(일부 결과를 내지 않는다). */
    static Parsed parse(List<Line> lines, long deadlineNanos) {
        Map<Integer, Boolean> piiMemo = new HashMap<>();
        Parsed best = pick(lines, deadlineNanos, piiMemo, false);
        if (best == null) best = pick(lines, deadlineNanos, piiMemo, true);   // 핵심 제목이 서류를 못 냈을 때만 '입찰서류 제출'·'첨부서류'
        if (best == null) return new Parsed();
        best.found = true;
        dedupe(best);
        return best;
    }

    private static Parsed pick(List<Line> lines, long deadlineNanos, Map<Integer, Boolean> piiMemo, boolean weak) {
        List<Parsed> got = new ArrayList<>();
        List<int[]> at = new ArrayList<>();                      // {제목 줄 번호, 머리 급(없으면 9)}
        for (int i = 0; i < lines.size() && got.size() < MAX_TITLES; i++) {
            if (System.nanoTime() - deadlineNanos > 0) throw new Late();
            String tt = lines.get(i).text.trim();
            if (!(weak ? isWeakTitle(tt) : isTitle(tt))) continue;
            Head th = head(tt);
            got.add(section(lines, i, deadlineNanos, piiMemo));
            at.add(new int[]{i, th == null ? 9 : th.rank});
        }
        Parsed best = null;
        for (int a = 0; a < got.size(); a++) {
            Parsed p = got.get(a);
            if (p.live() == 0 || wrapsInner(a, got, at)) continue;
            if (best == null || p.live() > best.live()) best = p;   // 같으면 앞 제목(기존과 같음)
        }
        return best;
    }

    /** 장 제목(급 0: Ⅰ·제n장) 구역 안에 서류가 나오는 제목이 또 있으면 바깥 장 제목은 고르지 않는다 — 작성 지침 문장까지 서류로 세지 않게(강원형). */
    private static boolean wrapsInner(int a, List<Parsed> got, List<int[]> at) {
        if (at.get(a)[1] != 0) return false;
        int from = at.get(a)[0], to = got.get(a).stop;
        for (int b = 0; b < got.size(); b++) {
            int i = at.get(b)[0];
            if (b != a && i > from && i < to && got.get(b).live() > 0) return true;
        }
        return false;
    }

    private static Parsed section(List<Line> lines, int ti, long dl, Map<Integer, Boolean> piiMemo) {
        Parsed p = new Parsed();
        Line tl = lines.get(ti);
        String tt = tl.text.trim();
        Scope scope = new Scope(head(tt), tt);
        addTitle(p, tl, tt, ti);
        String group = null;
        Note caution = null;
        int longRun = 0;
        List<Doc> last = null;                  // 바로 앞 서류 줄이 만든 서류
        List<Doc> parent = null;
        String parentName = null;
        boolean parentDone = false;
        boolean parentReal = false;             // 부모 줄에 부수가 있어 진짜 서류(대시 줄이 부모를 지우지 않는다)
        boolean comma = false;                  // 바로 앞 서류 줄이 쉼표로 끝났다(중랑형 ': 각서 1부, …,' 다음 줄)
        int end = Math.min(lines.size(), ti + 1 + MAX_SECTION_LINES);
        p.stop = end;
        for (int j = ti + 1; j < end; j++) {
            if (System.nanoTime() - dl > 0) throw new Late();
            Line ln = lines.get(j);
            String t = ln.text.trim();
            if (t.isEmpty()) continue;
            int no = j + 1;
            boolean cont = comma;
            comma = false;
            if (pii(t, j, dl, piiMemo)) {
                p.src.add(new Src(no, ln.page, PII, null));
                continue;
            }
            if (PAGE_NO.matcher(t).matches()) {      // 쪽번호 '- 2 -' — 하위 줄도 구역 끝도 아니다
                p.src.add(new Src(no, ln.page, OTHER, t));
                comma = cont;                        // 쪽 넘김이 쉼표 이어짐을 끊지 않게
                continue;
            }
            int cellAt = cellSplit(t);
            if (cellAt > 0) {                   // 표 칸이 한 줄로 붙음 — '앞 글자(묶음 이름표) + ○ 항목'. 주의 이어짐이 아니라 새 항목
                String lead = t.substring(0, cellAt).trim();
                p.src.add(new Src(no, ln.page, GROUP, lead));
                group = cut(NoticeText.tidy(new StringBuilder(stripParen(lead))), FIELD_MAX);
                t = t.substring(cellAt).trim();
                caution = null;
                longRun = 0;
                parentName = null;
                last = null;
            }
            if (t.startsWith("※") || t.startsWith("☞")) {
                caution = new Note(CAUTION, cut(t.substring(1).trim(), NOTE_MAX), no);
                p.notes.add(caution);
                p.src.add(new Src(no, ln.page, CAUTION, t));
                longRun = 0;
                continue;
            }
            Head h = head(t);
            if (h != null && scope.ends(h, t, true)) {
                p.stop = j;
                break;
            }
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
                    if (parentReal) {
                        // 부수가 붙은 진짜 서류 아래 대시 줄 — 부모는 지우지 않는다(서울 ⑦ 형제 묶음 머리, 인천 USB·지참)
                        if (CARRY.matcher(squeeze(body)).find()) {                // '…지참' 안내는 서류가 아니다
                            p.notes.add(new Note(CAUTION, cut(body, NOTE_MAX), no));
                            p.src.add(new Src(no, ln.page, CAUTION, t));
                            continue;
                        }
                        if (made.size() == 1 && isGroupHead(made.get(0)) && nextNumbered(lines, j + 1, end)) {
                            group = cut(made.get(0).name, FIELD_MAX);              // '- 사업부서 … 서류 (⑧~⑩)' = 뒤 번호 서류들의 묶음 이름
                            p.src.add(new Src(no, ln.page, GROUP, t));
                            parentName = null;
                            last = null;
                            continue;
                        }
                    } else if (!made.isEmpty()) {                                  // 서류가 0건이면 부모를 지우지 않는다
                        if (!parentDone) {
                            drop(p, parent);
                            parentDone = true;
                        }
                        for (Doc d : made) d.name = cut(parentName + " - " + d.name, NAME_MAX);
                    }
                } else {
                    boolean numbered = h.rank >= 3 && h.rank <= 5;
                    parent = made;
                    parentName = numbered && made.size() == 1 ? made.get(0).name : null;
                    parentReal = numbered && ANY_COPIES.matcher(t).find();
                    parentDone = false;
                }
                last = made;
                add(p, made, new Src(no, ln.page, ITEM, t));
                comma = endsComma(t);
                continue;
            }
            if (cont && last != null && !last.isEmpty() && !t.startsWith("(") && !t.startsWith(":") && !t.startsWith("：") && !isRef(t)) {
                List<Doc> made = items(t, group, t, no, ln.page, p);
                if (!made.isEmpty()) {
                    caution = null;
                    longRun = 0;
                    last = made;
                    add(p, made, new Src(no, ln.page, ITEM, t));
                    comma = endsComma(t);
                    continue;
                }
            }
            if ((t.startsWith(":") || t.startsWith("：")) && last != null && !last.isEmpty()) {
                group = cut(last.get(0).name, FIELD_MAX);
                drop(p, last);
                List<Doc> made = items(t.substring(1).trim(), group, t, no, ln.page, p);
                last = made;
                parentName = null;
                add(p, made, new Src(no, ln.page, ITEM, t));
                comma = endsComma(t);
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
            if (squeeze(t).length() <= GROUP_MAX && groupAhead(lines, j, end, scope)) {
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
            if (squeeze(t).length() > LONG_LINE && ++longRun >= 2) {
                p.stop = j;
                break;
            }
            p.src.add(new Src(no, ln.page, OTHER, t));
        }
        return p.live() == 0 ? cells(lines, ti, p.stop, dl, piiMemo, p) : p;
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

    /** 구역 끝 판정. 제목이 글머리 기호(급 6·7)면 기호 사이 높낮이가 문서마다 달라서, 제목 다음 첫 '다른' 기호 머리를 자식 급으로 정한다. 번호·□·장 머리(급<6)와 제목과 같은 기호에서는 끝난다. */
    static final class Scope {
        final int endRank;
        final boolean bullet;
        final char titleMark;
        int kidRank = -1;
        char kidMark;

        Scope(Head th, String tt) {
            endRank = th == null ? 2 : th.rank;
            bullet = th != null && th.rank >= 6;
            titleMark = bullet ? mark(tt) : 0;
        }

        /** commit=false 면 엿보기만(자식 급을 정하지 않는다). */
        boolean ends(Head h, String t, boolean commit) {
            if (!bullet) return h.rank <= endRank;                 // 기존 규칙
            if (h.rank < 6) return true;
            char m = mark(t);
            if (m == titleMark) return true;                        // 제목과 같은 기호 = 형제
            if (kidRank < 0) {
                if (commit) {
                    kidRank = h.rank;
                    kidMark = m;
                }
                return false;
            }
            return m != kidMark && h.rank <= kidRank;               // 자식 기호는 서류 줄, 다른 기호(같거나 높은 급)는 끝
        }
    }

    /** 줄머리 기호 — 대시류는 한 기호로 본다. */
    static char mark(String t) {
        char c = t.isEmpty() ? 0 : t.charAt(0);
        return "-‐–—―".indexOf(c) >= 0 ? '-' : c;
    }

    private static void addTitle(Parsed p, Line tl, String tt, int ti) {
        p.src.add(new Src(ti + 1, tl.page, TITLE, tt));
        Matcher tm = PAREN.matcher(tt);
        while (tm.find()) {
            String in = tm.group(1).replaceFirst("^[※☞]\\s*", "").trim();
            if (!in.isEmpty()) p.notes.add(new Note(squeeze(in).contains("참조") ? REF : CAUTION, cut(in, NOTE_MAX), ti + 1));
        }
    }

    static boolean endsComma(String t) {
        String s = t.trim();
        return s.endsWith(",") || s.endsWith("，");
    }

    /** 표 칸 줄 서류 — 머리 없음 · 괄호 뺀 4~40자 · ('n부'로 끝남 또는 서류 이름 끝말) · 참조 줄 아님. */
    static boolean cellDoc(String t) {
        if (head(t) != null || t.startsWith("(") || t.startsWith(":") || t.startsWith("：")) return false;
        String bare = squeeze(t.replaceAll("\\([^()]*\\)", ""));
        if (bare.length() < 4 || bare.length() > 40 || !WORDY.matcher(bare).find() || isRef(t)) return false;
        return TAIL_COPIES.matcher(t).find() || DOC_TAIL.matcher(bare).find();
    }

    /** 머리 규칙으로 서류가 0인 제목에서만 — 표로 된 목록(수치모델형: hwpx 칸이 한 줄씩). '제n호' 칸은 바로 앞 서류의 서식. CELL_MIN 미만이면 버린다. */
    private static Parsed cells(List<Line> lines, int ti, int stop, long dl, Map<Integer, Boolean> piiMemo, Parsed base) {
        Parsed p = new Parsed();
        Line tl = lines.get(ti);
        addTitle(p, tl, tl.text.trim(), ti);
        p.stop = stop;
        boolean prevDoc = false;
        Doc lastDoc = null;                 // 바로 앞 서류(서식 칸을 지나도 유지) — 뒤따르는 '해당 시' 칸을 비고로 붙인다
        String pendingCond = null;          // 앞선 구분 칸('대리인 / 제출시')이 뒤 서류에 거는 조건
        int condLeft = 0;                   // 그 조건을 붙일 서류 수 상한(구분 칸 범위를 모르므로 3건)
        for (int j = ti + 1; j < stop; j++) {
            if (System.nanoTime() - dl > 0) throw new Late();
            Line ln = lines.get(j);
            String t = ln.text.trim();
            if (t.isEmpty()) continue;
            int no = j + 1;
            if (pii(t, j, dl, piiMemo)) {
                p.src.add(new Src(no, ln.page, PII, null));
                prevDoc = false;
                lastDoc = null;
                continue;
            }
            if (t.startsWith("※") || t.startsWith("☞")) {
                p.notes.add(new Note(CAUTION, cut(t.substring(1).trim(), NOTE_MAX), no));
                p.src.add(new Src(no, ln.page, CAUTION, t));
                prevDoc = false;
                lastDoc = null;
                pendingCond = null;
                continue;
            }
            if (prevDoc && !p.docs.isEmpty() && CELL_FORM.matcher(squeeze(t)).matches()) {
                Doc d = p.docs.get(p.docs.size() - 1);
                d.form = joinCut(d.form, t, " ");
                p.src.add(new Src(no, ln.page, FORM, t));
                prevDoc = false;                 // lastDoc 은 유지(서식 칸 뒤에 조건 칸이 온다)
                continue;
            }
            String sq = squeeze(t);
            if (lastDoc != null && COND_CELL.matcher(sq).matches()) {       // 비고 칸 '해당 시' → 앞 서류의 조건
                lastDoc.memo = joinCut(lastDoc.memo, t, "; ");
                p.src.add(new Src(no, ln.page, MEMO, t));
                prevDoc = false;
                lastDoc = null;
                continue;
            }
            if (AGENT_ONE.matcher(sq).matches()) {                           // 구분 칸 '대리인제출시' → 뒤 서류의 조건
                pendingCond = cut(t, FIELD_MAX);
                condLeft = 3;
                p.src.add(new Src(no, ln.page, MEMO, t));
                prevDoc = false;
                lastDoc = null;
                continue;
            }
            if ("대리인".equals(sq)) {                                        // 두 줄로 갈린 구분 칸 '대리인' + '제출시'
                int k = nextNonEmpty(lines, j + 1, stop);
                if (k >= 0 && AGENT_TAIL.matcher(squeeze(lines.get(k).text)).matches()) {
                    pendingCond = "대리인 " + squeeze(lines.get(k).text);
                    condLeft = 3;
                    p.src.add(new Src(no, ln.page, MEMO, t));
                    p.src.add(new Src(k + 1, lines.get(k).page, MEMO, lines.get(k).text.trim()));
                    j = k;
                    prevDoc = false;
                    lastDoc = null;
                    continue;
                }
            }
            if (cellDoc(t)) {
                List<Doc> made = items(t, null, t, no, ln.page, p);
                if (!made.isEmpty()) {
                    if (pendingCond != null && condLeft > 0) {
                        for (Doc d : made) d.memo = joinCut(d.memo, pendingCond, "; ");
                        condLeft--;
                    }
                    add(p, made, new Src(no, ln.page, ITEM, t));
                    prevDoc = true;
                    lastDoc = made.get(made.size() - 1);
                    continue;
                }
            }
            p.src.add(new Src(no, ln.page, OTHER, t));
            prevDoc = false;
            lastDoc = null;
        }
        return p.live() >= CELL_MIN ? p : base;
    }

    /** 앞뒤 공백과 감싼 괄호 한 겹을 뺀다. */
    private static String stripParen(String s) {
        String r = s.trim();
        if (r.startsWith("(") && r.endsWith(")") && r.length() >= 2) r = r.substring(1, r.length() - 1).trim();
        return r;
    }

    /**
     * 줄머리가 아닌 자리에 글머리 ○●◦ 가 처음 나오고 그 앞 글자(괄호 뺀)가 2~12자이며 글머리·숫자머리·※ 로 시작하지 않으면 그 위치, 아니면 -1.
     * 표 칸이 PDF 에서 한 줄로 붙은 모양('제안서○ 제안서 및 발표자료 각1부.')을 [묶음 이름표 + 항목 줄]로 나누는 데 쓴다.
     */
    static int cellSplit(String t) {
        int at = -1;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '○' || c == '●' || c == '◦') {
                at = i;
                break;
            }
        }
        if (at <= 0 || t.substring(at + 1).trim().isEmpty()) return -1;
        String lead = t.substring(0, at).trim();
        if (lead.isEmpty() || lead.startsWith("※") || lead.startsWith("☞") || head(lead) != null) return -1;
        String bare = stripParen(lead);
        if (bare.startsWith("※") || head(bare) != null || !WORDY.matcher(bare).find()) return -1;
        int n = bare.length();
        return n >= 2 && n <= 12 ? at : -1;
    }

    private static boolean groupAhead(List<Line> lines, int j, int end, Scope scope) {
        int shorts = 0;
        for (int k = j; k < end && shorts <= 3; k++) {
            String u = lines.get(k).text.trim();
            if (u.isEmpty()) continue;
            if (k == j && u.startsWith("(")) return false;          // '(' 줄은 묶음을 시작하지 않는다(이어진 비고)
            Head h = head(u);
            if (h != null) return shorts >= 1 && !scope.ends(h, u, false);
            if (u.startsWith("※") || squeeze(u).length() > GROUP_MAX) return false;
            shorts++;
        }
        return false;
    }

    /** 대시 줄이 만든 서류 한 건이 '…서류' 로 끝나는 짧은 이름 + 부수·서식 없음 = 형제 묶음 머리. */
    private static boolean isGroupHead(Doc d) {
        return d.copies == null && d.form == null && d.name.length() <= 30 && squeeze(d.name).endsWith("서류");
    }

    /** from 이후 첫 비지 않은 줄이 번호 머리(급 3~5)인가 — 묶음 머리 뒤에는 번호 서류가 이어진다. */
    private static boolean nextNumbered(List<Line> lines, int from, int end) {
        for (int k = from; k < end; k++) {
            String u = lines.get(k).text.trim();
            if (u.isEmpty()) continue;
            Head h = head(u);
            return h != null && h.rank >= 3 && h.rank <= 5;
        }
        return false;
    }

    private static int nextNonEmpty(List<Line> lines, int from, int stop) {
        for (int k = from; k < stop; k++) {
            if (!lines.get(k).text.trim().isEmpty()) return k;
        }
        return -1;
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
