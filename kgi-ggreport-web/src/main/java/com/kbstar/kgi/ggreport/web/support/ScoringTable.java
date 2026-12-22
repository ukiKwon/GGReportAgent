package com.kbstar.kgi.ggreport.web.support;

import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 공고문·제안요청서(RFP)에서 '선정 평가표'(평가항목·배점 표)를 <b>글자 그대로</b> 옮겨 온다(사용자 결정 2026-11-25 — LLM 없이).
 *
 * <ul>
 *   <li><b>HWPX</b> — 파일 안에 표 구조(hp:tbl › hp:tr › hp:tc)가 그대로 있다. 머리 줄에 '배점'이 든 첫 표를 행·칸 그대로 옮긴다
 *       ({@link Result#kind} = {@code TABLE}). 칸 안의 문단은 줄바꿈으로 잇는다.</li>
 *   <li><b>PDF</b> — 글자 층을 읽는다(pdfbox). '배점'이 든 줄부터 그 쪽 끝까지를 줄 단위로 옮긴다({@code LINES} — 칸 구분은 없다).
 *       글자 층이 없는 스캔 PDF 는 읽지 못한다(이 서버에는 그림 글자 인식기가 없다).</li>
 * </ul>
 *
 * <p>값을 고치거나 해석하지 않는다 — 합계 검산용으로 '계' 줄의 숫자만 {@link Result#total} 에 따로 싣는다. 못 찾으면 {@code null}.
 * 입력은 올리기 검사(PrepAttachInspector — ZipGuard·쪽 수·시간 상한)를 지난 보관 파일이다. 여기서도 읽는 양에 상한을 둔다.</p>
 */
public final class ScoringTable {

    static final int MAX_ROWS = 200;
    static final int MAX_COLS = 12;
    static final int MAX_CELL = 2000;
    static final int MAX_LINES = 120;
    static final int MAX_PDF_PAGES = 200;
    private static final int SECTION_MAX = 60 * 1024 * 1024;
    private static final String KEY = "배점";
    private static final Pattern NUM = Pattern.compile("(\\d{1,4})");
    private static final Pattern PDF_SENTENCE = Pattern.compile("에서|에따라|따라서|하여|에게|합산|산출|(?:함|음|됨)$");
    private static final Pattern LINE_TOTAL = Pattern.compile("^(?:합\\s*계|총\\s*계|총\\s*점|계)\\s*[|:：]?\\s*(\\d{1,4})(?![\\d,])");

    private ScoringTable() {
    }

    public static final int MAX_CANDIDATES = 20;
    private static final int MAX_HEAD = 80;

    /** 병합을 복원한 칸 하나 — r·c 는 0부터의 행·열 위치, rs·cs 는 합친 줄·칸 수(병합이 없으면 1). */
    public static final class Cell {
        private final int r;
        private final int c;
        private final int rs;
        private final int cs;
        private final String text;

        Cell(int r, int c, int rs, int cs, String text) {
            this.r = r;
            this.c = c;
            this.rs = rs;
            this.cs = cs;
            this.text = text;
        }

        public int getR() { return r; }
        public int getC() { return c; }
        public int getRs() { return rs; }
        public int getCs() { return cs; }
        public String getText() { return text; }
    }

    /** 옮겨 온 표. kind TABLE = 행·칸 그대로, LINES = 줄마다 한 칸. page 는 PDF 쪽 번호(1부터, HWPX 는 0). */
    public static final class Result {
        private final String kind;
        private final List<List<String>> rows;
        private final Integer total;
        private final int page;
        // HWPX 병합 복원(TABLE 만 — LINES 는 cells null)
        private List<Cell> cells;
        private int rowCount;
        private int colCount;
        private int tableIndex;
        private int candidateCount;
        private List<String> candidateHeads;
        private boolean outOfRange;

        Result(String kind, List<List<String>> rows, Integer total, int page) {
            this.kind = kind;
            this.rows = rows;
            this.total = total;
            this.page = page;
        }

        public String getKind() { return kind; }
        public List<List<String>> getRows() { return rows; }
        public Integer getTotal() { return total; }
        public int getPage() { return page; }
        public List<Cell> getCells() { return cells; }
        public int getRowCount() { return rowCount; }
        public int getColCount() { return colCount; }
        public int getTableIndex() { return tableIndex; }
        public int getCandidateCount() { return candidateCount; }
        public List<String> getCandidateHeads() { return candidateHeads; }
        /** 고른 표 번호가 후보 수를 넘었다 — 호출자가 400 으로 돌려준다. */
        public boolean isOutOfRange() { return outOfRange; }
    }

    /** 구역에서 모은 표 하나(내부용). */
    private static final class Tbl {
        final List<List<String>> rows = new ArrayList<>();
        final List<Cell> cells = new ArrayList<>();
        int rowCount;
        int colCount;
    }

    /** 파싱 시간 상한(초) — 넘기면 그 파일은 건너뛴다. 일꾼은 2개뿐이라 한꺼번에 몰려도 서버 일꾼을 다 쓰지 않는다. */
    static final int TIMEOUT_SECONDS = 15;
    private static final java.util.concurrent.ExecutorService POOL = java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "scoring-table");
        t.setDaemon(true);
        return t;
    });

    /** 시간 상한 안에서 읽은 결과. timedOut 이면 result 는 뜻이 없다. */
    public static final class Timed {
        private final Result result;
        private final boolean timedOut;

        Timed(Result result, boolean timedOut) {
            this.result = result;
            this.timedOut = timedOut;
        }

        public Result getResult() { return result; }
        public boolean isTimedOut() { return timedOut; }
    }

    /** {@link #extract} 를 시간 상한({@link #TIMEOUT_SECONDS}) 안에서 돌린다. 넘기면 작업을 끊고 timedOut. */
    public static Timed extractTimed(String ext, byte[] data) {
        return extractTimed(ext, data, 0);
    }

    /** table = 머리에 '배점'이 든 후보 표 중 고를 번호(0부터, HWPX 만 뜻이 있다). */
    public static Timed extractTimed(String ext, byte[] data, int table) {
        java.util.concurrent.Future<Result> f = POOL.submit(() -> extract(ext, data, table));
        try {
            return new Timed(f.get(TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS), false);
        } catch (java.util.concurrent.TimeoutException e) {
            f.cancel(true);
            return new Timed(null, true);
        } catch (java.util.concurrent.ExecutionException e) {
            return new Timed(null, false);   // 읽기 실패 — 표 없음으로 본다
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            f.cancel(true);
            return new Timed(null, true);
        }
    }

    /** 확장자(ext: hwpx·pdf)에 맞는 방법으로 읽는다. 그 밖의 형식·못 찾음·읽기 실패는 null. */
    public static Result extract(String ext, byte[] data) {
        return extract(ext, data, 0);
    }

    public static Result extract(String ext, byte[] data, int table) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        try {
            if ("hwpx".equals(e)) {
                return fromHwpx(data, table);
            }
            if ("pdf".equals(e)) {
                return fromPdf(data);
            }
        } catch (IOException | XMLStreamException | RuntimeException ex) {
            return null;   // 깨진 파일 — 못 읽음으로 본다(원인은 싣지 않는다)
        }
        return null;
    }

    static String squeeze(String s) {
        return s == null ? "" : s.replaceAll("[\\s\\u00a0\\u3000]+", "");
    }

    // ── HWPX ────────────────────────────────────────────────────────────

    static Result fromHwpx(byte[] data) throws IOException, XMLStreamException {
        return fromHwpx(data, 0);
    }

    static Result fromHwpx(byte[] data, int table) throws IOException, XMLStreamException {
        List<Tbl> found = new ArrayList<>();
        XMLInputFactory f = XMLInputFactory.newInstance();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        byte[] buf = new byte[8192];
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                String n = e.getName().replace('\\', '/').toLowerCase(Locale.ROOT);
                if (!n.startsWith("contents/section") || !n.endsWith(".xml")) {
                    continue;
                }
                ByteArrayOutputStream xml = new ByteArrayOutputStream();
                int r;
                while ((r = in.read(buf)) > 0) {
                    if (xml.size() + r > SECTION_MAX) {
                        return null;
                    }
                    xml.write(buf, 0, r);
                }
                scoringTables(f, xml.toByteArray(), found);
                if (found.size() >= MAX_CANDIDATES) {
                    break;
                }
            }
        }
        return choose(found, table);
    }

    /** 후보 표 중 table 번째(넘치면 마지막 + outOfRange). 후보가 없으면 null. HWPX 용. */
    private static Result choose(List<Tbl> found, int table) {
        if (found.isEmpty()) {
            return null;
        }
        List<String> heads = new ArrayList<>();
        for (Tbl t : found) {
            heads.add(headOf(t.rows));
        }
        int pick = table < 0 ? 0 : table;
        Tbl t = found.get(Math.min(pick, found.size() - 1));
        Result res = new Result("TABLE", t.rows, totalOf(t.rows), 0);
        res.cells = t.cells;
        res.rowCount = t.rowCount;
        res.colCount = t.colCount;
        res.tableIndex = Math.min(pick, found.size() - 1);
        res.candidateCount = found.size();
        res.candidateHeads = heads;
        res.outOfRange = pick >= found.size();
        return res;
    }

    /** 후보 식별용 — 머리 두 줄의 글자를 한 줄로(줄바꿈은 공백). */
    private static String headOf(List<List<String>> rows) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(2, rows.size()); i++) {
            for (String c : rows.get(i)) {
                String s = c.replaceAll("[\\s\\u00a0\\u3000]+", " ").trim();
                if (!s.isEmpty()) {
                    b.append(b.length() > 0 ? " | " : "").append(s);
                }
            }
        }
        return b.length() > MAX_HEAD ? b.substring(0, MAX_HEAD) : b.toString();
    }

    private static int intAttr(XMLStreamReader r, String name, int dflt) {
        String v = r.getAttributeValue(null, name);
        if (v == null) {
            return dflt;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return dflt;
        }
    }

    /** 구역 XML 에서 머리 두 줄 안에 '배점' 칸이 있는 바깥 표를 모두(후보 상한까지) out 에 더한다. 표 안의 표는 그 칸의 글자로 합친다. */
    private static void scoringTables(XMLInputFactory f, byte[] xml, List<Tbl> out) throws XMLStreamException {
        XMLStreamReader r = f.createXMLStreamReader(new ByteArrayInputStream(xml));
        try {
            int depth = 0;                       // 표 중첩 깊이
            Tbl tbl = null;
            List<List<String>> rows = null;
            List<String> row = null;
            StringBuilder cell = null;
            boolean inText = false;
            int rowIdx = -1;
            int colCursor = 0;
            int cr = -1;
            int cc = -1;
            int crs = 1;
            int ccs = 1;
            while (r.hasNext()) {
                int ev = r.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    String name = r.getLocalName();
                    if ("tbl".equals(name)) {
                        depth++;
                        if (depth == 1) {
                            tbl = new Tbl();
                            rows = tbl.rows;
                            rowIdx = -1;
                        }
                    } else if (depth == 1 && "tr".equals(name)) {
                        row = new ArrayList<>();
                        rowIdx++;
                        colCursor = 0;
                    } else if (depth == 1 && "tc".equals(name)) {
                        cell = new StringBuilder();
                        cr = -1;
                        cc = -1;
                        crs = 1;
                        ccs = 1;
                    } else if (depth == 1 && cell != null && "cellAddr".equals(name)) {
                        cc = intAttr(r, "colAddr", -1);
                        cr = intAttr(r, "rowAddr", -1);
                    } else if (depth == 1 && cell != null && "cellSpan".equals(name)) {
                        ccs = Math.max(1, Math.min(MAX_COLS, intAttr(r, "colSpan", 1)));
                        crs = Math.max(1, Math.min(MAX_ROWS, intAttr(r, "rowSpan", 1)));
                    } else if (depth >= 1 && "t".equals(name)) {
                        inText = true;
                    }
                } else if ((ev == XMLStreamConstants.CHARACTERS || ev == XMLStreamConstants.CDATA) && inText && cell != null) {
                    if (cell.length() < MAX_CELL) {
                        cell.append(r.getText());
                    }
                } else if (ev == XMLStreamConstants.END_ELEMENT) {
                    String name = r.getLocalName();
                    if ("t".equals(name)) {
                        inText = false;
                    } else if ("p".equals(name) && cell != null && cell.length() > 0 && cell.charAt(cell.length() - 1) != '\n') {
                        cell.append('\n');       // 칸 안의 문단 경계
                    } else if (depth == 1 && "tc".equals(name) && row != null && cell != null) {
                        String text = cell.toString().trim();
                        if (row.size() < MAX_COLS) {
                            row.add(text);
                        }
                        int rr = cr >= 0 ? cr : rowIdx;
                        int c0 = cc >= 0 ? cc : colCursor;
                        colCursor = (int) Math.min((long) MAX_COLS, (long) c0 + ccs);
                        if (rr >= 0 && c0 >= 0 && rr < MAX_ROWS && c0 < MAX_COLS && tbl != null && tbl.cells.size() < MAX_ROWS * MAX_COLS) {
                            int rs = Math.min(crs, MAX_ROWS - rr);
                            int cs = Math.min(ccs, MAX_COLS - c0);
                            tbl.cells.add(new Cell(rr, c0, rs, cs, text));
                            tbl.rowCount = Math.max(tbl.rowCount, rr + rs);
                            tbl.colCount = Math.max(tbl.colCount, c0 + cs);
                        }
                        cell = null;
                    } else if (depth == 1 && "tr".equals(name) && rows != null && row != null) {
                        if (rows.size() < MAX_ROWS) {
                            rows.add(row);
                        }
                        row = null;
                    } else if ("tbl".equals(name)) {
                        depth--;
                        if (depth == 0) {
                            if (rows != null && tbl != null && isScoring(rows)) {
                                out.add(tbl);
                                if (out.size() >= MAX_CANDIDATES) {
                                    return;
                                }
                            }
                            rows = null;
                            tbl = null;
                        }
                    }
                }
            }
        } finally {
            r.close();
        }
    }

    private static boolean isScoring(List<List<String>> rows) {
        if (rows.size() < 3) {
            return false;
        }
        for (int i = 0; i < Math.min(2, rows.size()); i++) {
            for (String c : rows.get(i)) {
                String s = squeeze(c);
                if (s.length() <= 12 && s.contains(KEY)) {   // 머리 칸('배점'·'배점(점)') — 본문 문장 속의 '배점'은 아니다
                    return true;
                }
            }
        }
        return false;
    }

    /** '계'·'합계'·'총점' 줄의 첫 숫자. 없으면 null. */
    static Integer totalOf(List<List<String>> rows) {
        for (List<String> row : rows) {
            boolean sum = false;
            for (String c : row) {
                String s = squeeze(c);
                if ("계".equals(s) || "합계".equals(s) || "총점".equals(s) || "총계".equals(s)) {
                    sum = true;
                }
            }
            if (!sum) {
                continue;
            }
            for (String c : row) {
                Matcher m = NUM.matcher(squeeze(c));
                if (m.matches()) {
                    return Integer.valueOf(m.group(1));
                }
            }
        }
        return null;
    }

    // ── PDF ─────────────────────────────────────────────────────────────

    static Result fromPdf(byte[] data) throws IOException {
        try (PDDocument doc = PDDocument.load(new ByteArrayInputStream(data), MemoryUsageSetting.setupTempFileOnly())) {
            PDFTextStripper st = new PDFTextStripper();
            st.setSortByPosition(true);
            int pages = Math.min(doc.getNumberOfPages(), MAX_PDF_PAGES);
            List<String[]> all = new ArrayList<>();
            for (int p = 1; p <= pages; p++) {
                st.setStartPage(p);
                st.setEndPage(p);
                all.add(bounded(st.getText(doc).split("\\r?\\n")));
            }
            return fromPageLines(all);
        }
    }

    /** PDF 한 줄의 길이 상한 — NoticeText.MAX_LINE 수준(공백 접은 뒤). 배점표 줄은 이보다 훨씬 짧다. */
    static final int MAX_PDF_LINE = NoticeText.MAX_LINE;

    /**
     * ReDoS 완화(NEXT 164, security 12-11 4절) — 정규식(SCORE_ROW·TRAIL_NUM·isToc)에 넘기기 전에 줄마다 공백(NBSP·전각 포함)을
     * 한 칸으로 접고 앞 MAX_PDF_LINE 자로 자른다. 줄 수는 그대로(빈 줄도 남긴다).
     */
    static String[] bounded(String[] lines) {
        String[] out = new String[lines.length];
        for (int i = 0; i < lines.length; i++) {
            String s = lines[i].replaceAll("[\\s\\u00a0\\u3000]+", " ").trim();
            out[i] = s.length() > MAX_PDF_LINE ? s.substring(0, MAX_PDF_LINE) : s;
        }
        return out;
    }

    /**
     * 쪽별 줄에서 배점표를 찾는다. 우선순위 — ①열 이름이 2개 이상 든 머리 줄 ②'숫자+정량/정성'으로 끝나는 줄이 연달아 나오는 곳
     * ③(약한 머리) '배점'과 '항목'·'평가'가 든 짧은 줄. 한 단계를 모든 쪽에서 본 뒤에야 다음 단계로 간다(앞 쪽의 약한 후보가
     * 뒤 쪽의 진짜 표를 가리지 않게). 목차 줄·문장형 줄은 어느 단계에서도 시작점이 아니다.
     */
    static Result fromPageLines(List<String[]> pages) {
        for (int tier = 0; tier < 3; tier++) {
            for (int p = 0; p < pages.size(); p++) {
                String[] lines = pages.get(p);
                int from = tocEnd(lines);
                while (from < lines.length) {
                    int at = tier == 0 ? strongHeadAt(lines, from) : tier == 1 ? scoreRunAt(lines, from) : weakHeadAt(lines, from);
                    if (at < 0) {
                        break;
                    }
                    Result r = linesResult(pages, p, at);
                    if (r != null) {
                        return r;
                    }
                    from = at + 1;   // 배점 줄이 모자란 후보는 버리고 같은 쪽의 다음 후보를 본다
                }
            }
        }
        return null;
    }

    /** 배점 줄 — 끝이 숫자, 숫자+정량/정성(+원문자), '(N점)', '소 계 N'·'계 N'. 목차 줄은 아니다. */
    private static boolean isScoreLine(String t) {
        return !isToc(t) && (SCORE_ROW.matcher(t).find() || TRAIL_NUM.matcher(t).find());
    }

    /** 쪽 앞부분 목차 끝(배타) — 점선·'----'+쪽번호 줄이 둘 이상이면 마지막 그런 줄까지가 목차. 아니면 0. */
    static int tocEnd(String[] lines) {
        int n = 0;
        int last = -1;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (isToc(t) && TOC_PAGE_NO.matcher(t).find()) {
                n++;
                last = i;
            }
        }
        return n >= 2 ? last + 1 : 0;
    }

    private static Result linesResult(List<String[]> pages, int p, int at) {
        String[] lines = pages.get(p);
        int end = endOf(lines, at);
        List<List<String>> rows = new ArrayList<>();
        addRows(rows, lines, at, end);
        // 쪽 끝까지 이어졌고 다음 쪽 첫 줄들도 배점 줄이면 다음 쪽으로 이어 붙인다(최대 3쪽)
        int q = p;
        while (end == lines.length && q + 1 < pages.size() && q - p < 3 && rows.size() < MAX_LINES) {
            String[] next = pages.get(q + 1);
            int seen = 0;
            int hit = 0;
            for (int i = 0; i < next.length && seen < 4; i++) {
                String t = next[i].trim();
                if (t.isEmpty()) {
                    continue;
                }
                seen++;
                if (isScoreLine(t)) {
                    hit++;
                }
            }
            if (hit < 2) {
                break;
            }
            q++;
            lines = next;
            end = endOf(lines, -1, 3);
            addRows(rows, lines, 0, end);
        }
        lines = pages.get(p);
        int page = p + 1;
        int scored = 0;
        for (List<String> r : rows) {
            if (isScoreLine(r.get(0))) {
                scored++;
            }
        }
        if (rows.size() < 3 || scored < 3) {
            return null;
        }
        StringBuilder hint = new StringBuilder();   // 머리 앞 두 줄 — '(정량 50점 + 정성 50점)' 같은 제목 속 합
        int back = 0;
        for (int i = at - 1; i >= 0 && back < 2; i--) {
            if (!lines[i].trim().isEmpty()) {
                hint.insert(0, lines[i].trim() + " ");
                back++;
            }
        }
        hint.append(lines[at].trim());
        return new Result("LINES", rows, totalOfLines(rows, hint.toString()), page);
    }

    private static void addRows(List<List<String>> rows, String[] lines, int from, int end) {
        for (int i = from; i < end && rows.size() < MAX_LINES; i++) {
            String t = lines[i].trim();
            if (t.isEmpty()) {
                continue;
            }
            List<String> one = new ArrayList<>();
            one.add(t.length() > MAX_CELL ? t.substring(0, MAX_CELL) : t);
            rows.add(one);
        }
    }

    private static final Pattern TOC_PAGE_NO = Pattern.compile("\\d\\s*$");
    private static final String[] HEAD_COLS = {"평가부문", "평가항목", "세부", "배점", "비고", "평가방법", "평가요소", "평가내용"};
    private static final Pattern TOC_LINE = Pattern.compile("-{3,}|\\.{3,}|…|·{3,}|ㆍ{3,}");
    private static final Pattern SCORE_ROW = Pattern.compile("\\d(?:\\.\\d+)?\\s*(?:정량|정성)\\S{0,3}\\s*$");
    private static final Pattern TRAIL_NUM = Pattern.compile(
            "(?:\\d(?:\\.\\d+)?\\s*(?:점\\)?|(?:정량|정성)\\S{0,3})?|\\(\\s*\\d{1,3}(?:\\.\\d+)?\\s*\\))\\s*$");
    /** ④ 점선 없는 목차 줄 — 번호 머리 + 글 + 글자 뒤 쪽번호('6. 제안서 평가항목 및 세부 평가기준 12'). 표 머리 후보에서만 뺀다. */
    private static final Pattern PLAIN_TOC = Pattern.compile(
            "^(?:\\d{1,2}\\s*\\.|[Ⅰ-Ⅻ]+\\s*\\.?|[가-하]\\s*\\.|제\\s*\\d{1,2}\\s*[장절])\\s*\\S.*[가-힣)\\]]\\s*\\d{1,3}$");
    /** ⑥-c 표 뒤 딸린 표 제목 — '참고1 …', '□ …평가기준·득점·환산·감점·산출'. */
    private static final Pattern SIDE_TABLE = Pattern.compile(
            "^참고\\s*\\d{1,2}(?!\\d)|^[□■◆◇▣\\u274F\\u2751]\\s*\\S.*(?:평가\\s*기준|세부\\s*평가|득점|환산|감점|산출|기준표)");
    private static final Pattern DIGIT_TITLE = Pattern.compile("^(\\d{1,2})\\s*\\.(?!\\d)");
    /** ⑥-d 줄 끝 합계 칸 — '… 계량 5 | 총점 100'. 줄 중간 '합계'(부문 합계)는 인정하지 않는다. */
    private static final Pattern END_TOTAL = Pattern.compile(
            "(?:\\|\\s*(?:합\\s*계|총\\s*계|총\\s*점)|\\s(?:총\\s*계|총\\s*점))\\s*[:：]?\\s*(\\d{1,4})\\s*$");
    private static final Pattern TITLE = Pattern.compile("^(?:[가-하]\\.|\\d{1,2}\\.|[Ⅰ-Ⅻ]+\\.?\\s)\\s*\\S.*");
    private static final Pattern BOX_TITLE = Pattern.compile("^[<《【].*");
    private static final Pattern SUB_PAREN_START = Pattern.compile("^\\(\\s*(\\d{1,3})\\s*점\\s*\\)");
    /** 칸 끝의 '(N점)' — 앞이 칸 시작이나 공백일 때만(글자에 붙은 '결과(3점)'은 세부 배점). */
    private static final Pattern SUB_PAREN_END = Pattern.compile("(?:^|\\s)\\(\\s*(\\d{1,3})\\s*점\\s*\\)\\s*$");
    private static final Pattern SUB_SOGYE = Pattern.compile("소\\s*계\\s*[|:：]?\\s*(\\d{1,3})\\s*$");
    private static final Pattern HEAD_SUM = Pattern.compile("(?:정량|정성)?\\s*(\\d{1,3})\\s*점\\s*\\+\\s*(?:정량|정성)?\\s*(\\d{1,3})\\s*점");

    /** 목차 줄 — 점선·'----'·'……' 뒤에 쪽번호가 붙는 줄. */
    private static boolean isToc(String raw) {
        return TOC_LINE.matcher(raw).find();
    }

    /** 열 이름(평가부문·평가항목·세부·배점·비고·평가방법…)이 한 줄에 둘 이상 — 진짜 표 머리 줄. 문장·목차 줄은 아니다. */
    static int strongHeadAt(String[] lines) {
        return strongHeadAt(lines, 0);
    }

    private static boolean isPlainToc(String raw) {
        return PLAIN_TOC.matcher(raw.trim()).find();
    }

    static int strongHeadAt(String[] lines, int from) {
        for (int i = from; i < lines.length; i++) {
            if (isToc(lines[i]) || isPlainToc(lines[i])) {
                continue;
            }
            String s = squeeze(lines[i]);
            if (s.length() > 60 || PDF_SENTENCE.matcher(s).find()) {
                continue;
            }
            int n = 0;
            for (String c : HEAD_COLS) {
                if (s.contains(c)) {
                    n++;
                }
            }
            if (n >= 2) {
                return i;
            }
        }
        return -1;
    }

    /** '숫자+정량/정성'으로 끝나는 줄이 이어서 다섯 줄 안에 셋 이상인 첫 줄. */
    static int scoreRunAt(String[] lines) {
        return scoreRunAt(lines, 0);
    }

    static int scoreRunAt(String[] lines, int from) {
        for (int i = from; i < lines.length; i++) {
            if (!SCORE_ROW.matcher(lines[i].trim()).find() || isToc(lines[i])) {
                continue;
            }
            int hit = 0;
            int seen = 0;
            for (int j = i; j < lines.length && seen < 5; j++) {
                String t = lines[j].trim();
                if (t.isEmpty()) {
                    continue;
                }
                seen++;
                if (SCORE_ROW.matcher(t).find()) {
                    hit++;
                }
            }
            if (hit >= 3) {
                return i;
            }
        }
        return -1;
    }

    /** 약한 머리 — '배점'과 '항목'·'평가'가 든 40자 이하 줄. 문장('배점한도'·…에서·…에 따라·…함)·목차 줄은 아니다. */
    private static int weakHeadAt(String[] lines) {
        return weakHeadAt(lines, 0);
    }

    private static int weakHeadAt(String[] lines, int from) {
        for (int i = from; i < lines.length; i++) {
            String s = squeeze(lines[i]);
            if (s.contains(KEY) && s.length() <= 40 && (s.contains("항목") || s.contains("평가"))
                    && !s.contains("배점한도") && !isToc(lines[i]) && !isPlainToc(lines[i]) && !PDF_SENTENCE.matcher(s).find()) {
                return i;
            }
        }
        return -1;
    }

    /** 쪽 안의 표 시작 줄 — 열 이름 머리 줄, 없으면 약한 머리. 없으면 -1. (정량/정성 줄 연속은 {@link #fromPageLines}에서 따로 본다.) */
    static int headAt(String[] lines) {
        int s = strongHeadAt(lines);
        return s >= 0 ? s : weakHeadAt(lines);
    }

    /**
     * 표 끝(배타) — 머리 뒤 배점 줄이 셋 이상 나온 다음, 점수로 끝나지 않는 새 장 제목('다. …'·'6. …'·'Ⅳ …')이나
     * '&lt;…&gt;' 상자 제목이 나오면 거기서 끝. 없으면 쪽 끝.
     */
    static int endOf(String[] lines, int at) {
        return endOf(lines, at, 0);
    }

    /** 이어지는 쪽에서는 앞 쪽에서 센 배점 줄 수를 {@code scored0}으로 넘긴다. */
    static int endOf(String[] lines, int at, int scored0) {
        int scored = scored0;
        int lastNo = -1;                              // 표 안에서 마지막으로 본 '1.' 꼴 큰 제목 번호
        for (int i = at + 1; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.isEmpty()) {
                continue;
            }
            Matcher dn = DIGIT_TITLE.matcher(t);
            int no = dn.find() ? Integer.parseInt(dn.group(1)) : -1;
            if (scored >= 3 && !isToc(t)) {
                boolean trail = TRAIL_NUM.matcher(t).find();
                if (BOX_TITLE.matcher(t).matches()) {
                    return i;
                }
                if (!trail && SIDE_TABLE.matcher(t).find()) {      // '참고1 …'·'□ …평가기준'
                    return i;
                }
                if (TITLE.matcher(t).matches() && !trail) {
                    // 같은 표 안 큰 제목의 다음 번호('2.'→'3. 시민이용 편의성')이고 곧 배점 줄이 이어지면 표 안이다
                    boolean sequel = no > 0 && lastNo > 0 && no == lastNo + 1 && scoreAhead(lines, i);
                    if (!sequel) {
                        return i;
                    }
                }
            }
            if (no > 0) {
                lastNo = no;
            }
            if (SCORE_ROW.matcher(t).find() || TRAIL_NUM.matcher(t).find()) {
                scored++;
            }
        }
        return lines.length;
    }

    private static boolean scoreAhead(String[] lines, int i) {
        int seen = 0;
        for (int k = i + 1; k < lines.length && seen < 3; k++) {
            String u = lines[k].trim();
            if (u.isEmpty()) {
                continue;
            }
            seen++;
            if (!isToc(u) && (SCORE_ROW.matcher(u).find() || TRAIL_NUM.matcher(u).find())) {
                return true;
            }
        }
        return false;
    }

    /** LINES 합계 — '계 100'·'합 계 | 100' 처럼 합계 낱말로 시작하는 줄의 첫 숫자. 없으면 null(검산용, 값을 고치지 않는다). */
    static Integer totalOfLines(List<List<String>> rows) {
        return totalOfLines(rows, null);
    }

    /**
     * 합계 줄이 없으면 부문 소계('소 계 20'·줄 앞뒤의 '(16점)')의 합을 쓰되, 머리 근처 '(정량 50점 + 정성 50점)'의 합과 같거나
     * (소계가 둘 이상이고) 합이 100일 때만 — 근거가 약하면 null.
     */
    static Integer totalOfLines(List<List<String>> rows, String hint) {
        int subs = 0;
        int sum = 0;
        for (List<String> r : rows) {
            if (r.isEmpty()) continue;
            String t = r.get(0).trim();
            Matcher m = LINE_TOTAL.matcher(t);
            if (m.find()) return Integer.valueOf(m.group(1));
            Matcher e = END_TOTAL.matcher(t);
            if (e.find()) return Integer.valueOf(e.group(1));
            Matcher a =SUB_SOGYE.matcher(t);
            if (a.find()) {
                subs++;
                sum += Integer.parseInt(a.group(1));
                continue;
            }
            // 줄 앞 '(16점)', 줄 끝 '(20점)', ' | (20점)' 칸 꼴 — 칸마다 하나. 글자에 붙은 세부 '(3점)'은 제외
            for (String cell : t.split("\\|")) {
                String c = cell.trim();
                Matcher b = SUB_PAREN_START.matcher(c);
                boolean hit = b.find();
                if (!hit) {
                    b = SUB_PAREN_END.matcher(c);
                    hit = b.find();
                }
                if (hit) {
                    subs++;
                    sum += Integer.parseInt(b.group(1));
                }
            }
        }
        Integer head = null;
        if (hint != null) {
            Matcher h = HEAD_SUM.matcher(hint);
            if (h.find()) head = Integer.valueOf(Integer.parseInt(h.group(1)) + Integer.parseInt(h.group(2)));
        }
        if (subs >= 1 && head != null && sum == head.intValue()) return head;
        if (subs >= 2 && sum == 100) return Integer.valueOf(100);
        return null;
    }
}
