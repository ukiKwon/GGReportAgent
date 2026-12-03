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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 공고 파일(hwpx·docx·pdf) → 글 줄 목록 — 발표 대본 AI 초안의 공고 자료(NEXT 129 ⑤). 저장하지 않는다.
 * hwpx: Contents/section*.xml(번호 순), docx: word/document.xml 의 t 요소 글자만. 문단(p) 끝 = 한 줄, 표는 칸(tc)을 " | " 로 이어 행(tr) = 한 줄.
 * 머리말·꼬리말·각주·미주·메모는 읽지 않는다(연락처가 자주 든다). pdf: 글자 층(pdfbox, 임시 파일 모드, 앞 200쪽) — 쪽당 평균 글자가
 * PdfText 기준 미만이거나 대체 문자 비율을 넘으면 SCANNED(이 서버에는 그림 글자 인식기가 없다).
 * 상한: zip 항목 2,000개·고른 항목 20MB·합계 80MB, 모은 글자 40만 자, 마감 시각을 넘기면 TIMEOUT. DTD·외부 엔티티 끔.
 * 문단 모드·pdf 쪽/한글 비율은 extractParagraphs(NEXT 133, hwp 는 받지 않는다).
 * 입력은 올리기 검사(ZipGuard·매크로·PDF 능동 내용·쪽 수)를 지나 해시가 맞는 보관 파일이다. 결과는 상태 코드만 — 원인·파일명을 싣지 않는다.
 */
public final class NoticeText {

    public static final String OK = "OK";
    public static final String SCANNED = "SCANNED";
    public static final String UNSUPPORTED = "UNSUPPORTED";
    public static final String UNREADABLE = "UNREADABLE";
    public static final String TOO_LARGE = "TOO_LARGE";
    public static final String TIMEOUT = "TIMEOUT";

    static final int MAX_ENTRIES = 2000;
    static final long ENTRY_MAX = 20L * 1024 * 1024;
    static final long TOTAL_MAX = 80L * 1024 * 1024;
    static final int MAX_PDF_PAGES = 200;
    static final int MAX_CHARS = 400_000;
    public static final int MAX_LINE = 300;
    private static final int MAX_RAW_LINE = 4 * MAX_LINE;
    private static final Pattern SECTION = Pattern.compile("contents/section([0-9]{1,4})\\.xml");
    private static final Set<String> SKIP = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("header", "footer", "footNote", "endNote", "footnote", "endnote", "memo")));

    private NoticeText() {
    }

    public static final class Result {
        private final String status;
        private final List<String> lines;
        private final List<Integer> pages;      // extractParagraphs 만: lines 와 같은 길이(pdf 쪽, 그 밖 0). extract 는 빈 목록
        private final double hangulRatio;       // pdf 만: 한글 음절 ÷ 보이는 글자. 그 밖 -1

        Result(String status, List<String> lines) {
            this(status, lines, Collections.<Integer>emptyList(), -1);
        }

        Result(String status, List<String> lines, List<Integer> pages, double hangulRatio) {
            this.status = status;
            this.lines = Collections.unmodifiableList(lines);
            this.pages = Collections.unmodifiableList(pages);
            this.hangulRatio = hangulRatio;
        }

        public String getStatus() { return status; }
        public List<String> getLines() { return lines; }
        public List<Integer> getPages() { return pages; }
        public double getHangulRatio() { return hangulRatio; }
    }

    private static final class Late extends RuntimeException {
        private static final long serialVersionUID = 1L;
        Late() { super(null, null, false, false); }
    }

    private static final class TooBig extends RuntimeException {
        private static final long serialVersionUID = 1L;
        TooBig() { super(null, null, false, false); }
    }

    /** ext 는 소문자 확장자(BID_PREP_ATTACH.EXT_CD). deadlineNanos 는 System.nanoTime() 기준 절대 마감. */
    public static Result extract(String ext, byte[] data, long deadlineNanos) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        try {
            if ("hwpx".equals(e)) return zip(data, true, false, deadlineNanos);
            if ("docx".equals(e)) return zip(data, false, false, deadlineNanos);
            if ("pdf".equals(e)) return pdf(data, deadlineNanos);
            return status(UNSUPPORTED);
        } catch (Late x) {
            return status(TIMEOUT);
        } catch (TooBig x) {
            return status(TOO_LARGE);
        } catch (IOException | XMLStreamException | RuntimeException x) {
            return status(UNREADABLE);   // 깨진 파일 — 원인은 싣지 않는다
        }
    }

    /**
     * 제출서류 가져오기용(NEXT 133) — 문단마다 한 줄(표 칸 안 문단도 합치지 않는다), pdf 는 쪽 번호·한글 비율.
     * hwp 는 받지 않는다(UNSUPPORTED). 기존 extract 의 동작은 바꾸지 않는다.
     */
    public static Result extractParagraphs(String ext, byte[] data, long deadlineNanos) {
        String e = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
        try {
            if ("hwpx".equals(e)) return zip(data, true, true, deadlineNanos);
            if ("docx".equals(e)) return zip(data, false, true, deadlineNanos);
            if ("pdf".equals(e)) return pdf(data, deadlineNanos);
            return status(UNSUPPORTED);
        } catch (Late x) {
            return status(TIMEOUT);
        } catch (TooBig x) {
            return status(TOO_LARGE);
        } catch (IOException | XMLStreamException | RuntimeException x) {
            return status(UNREADABLE);
        }
    }

    private static Result status(String s) { return new Result(s, Collections.<String>emptyList()); }

    private static void check(long dl) {
        if (System.nanoTime() - dl > 0) throw new Late();
    }

    // ── hwpx·docx ───────────────────────────────────────────────────────

    private static Result zip(byte[] data, boolean hwpx, boolean para, long dl) throws IOException, XMLStreamException {
        check(dl);
        TreeMap<Integer, byte[]> parts = new TreeMap<Integer, byte[]>();
        int entries = 0;
        long total = 0;
        byte[] buf = new byte[8192];
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry z;
            while ((z = in.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) throw new TooBig();
                check(dl);
                String n = z.getName().replace('\\', '/').toLowerCase(Locale.ROOT);
                Integer order = null;
                if (hwpx) {
                    Matcher m = SECTION.matcher(n);
                    if (m.matches()) order = Integer.valueOf(m.group(1));
                } else if ("word/document.xml".equals(n)) {
                    order = 0;
                }
                if (order == null) {
                    // 고르지 않은 항목도 다음 항목으로 넘어갈 때 ZipInputStream 이 끝까지 푼다 — 합계·마감에 넣으며 버린다
                    int d;
                    while ((d = in.read(buf)) > 0) {
                        total += d;
                        if (total > TOTAL_MAX) throw new TooBig();
                        check(dl);
                    }
                    continue;
                }
                ByteArrayOutputStream xml = new ByteArrayOutputStream();
                int r;
                while ((r = in.read(buf)) > 0) {
                    total += r;
                    if (xml.size() + r > ENTRY_MAX || total > TOTAL_MAX) throw new TooBig();
                    xml.write(buf, 0, r);
                }
                parts.put(order, xml.toByteArray());
            }
        }
        if (parts.isEmpty()) return status(UNREADABLE);
        XMLInputFactory f = XMLInputFactory.newInstance();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        Lines out = new Lines();
        for (byte[] xml : parts.values()) {
            if (out.full()) break;
            xmlLines(f, xml, out, dl, para);
        }
        if (out.lines.isEmpty()) return status(UNREADABLE);
        return para ? new Result(OK, out.lines, out.pages, -1) : new Result(OK, out.lines);
    }

    private static void xmlLines(XMLInputFactory f, byte[] xml, Lines out, long dl, boolean para) throws XMLStreamException {
        XMLStreamReader r = f.createXMLStreamReader(new ByteArrayInputStream(xml));
        try {
            int inT = 0;
            int tc = 0;
            int skip = 0;
            int n = 0;
            while (r.hasNext() && !out.full()) {
                int ev = r.next();
                if ((++n & 0x3FF) == 0) check(dl);
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    String ln = r.getLocalName();
                    if (SKIP.contains(ln)) skip++;
                    else if ("t".equals(ln)) inT++;
                    else if ("tc".equals(ln)) tc++;
                    else if (inT > 0 && ("tab".equals(ln) || "lineBreak".equals(ln) || "br".equals(ln))) out.cur.append(' ');
                } else if (ev == XMLStreamConstants.CHARACTERS || ev == XMLStreamConstants.CDATA) {
                    if (inT > 0 && skip == 0 && out.cur.length() < MAX_RAW_LINE) out.cur.append(r.getText());
                } else if (ev == XMLStreamConstants.END_ELEMENT) {
                    String ln = r.getLocalName();
                    if (SKIP.contains(ln)) {
                        if (skip > 0) skip--;
                    } else if ("t".equals(ln)) {
                        if (inT > 0) inT--;
                    } else if (skip > 0) {
                        // 머리말 등 안쪽 — 줄 경계도 만들지 않는다
                    } else if ("p".equals(ln)) {
                        if (tc > 0 && !para) out.cur.append(' '); else out.flush();
                    } else if ("tc".equals(ln)) {
                        if (tc > 0) tc--;
                        if (para) out.flush(); else out.cur.append(" | ");
                    } else if ("tr".equals(ln)) {
                        if (para || tc == 0) out.flush(); else out.cur.append(' ');
                    }
                }
            }
            out.flush();
        } finally {
            r.close();
        }
    }

    // ── pdf ─────────────────────────────────────────────────────────────

    private static Result pdf(byte[] data, long dl) throws IOException {
        try (PDDocument doc = PDDocument.load(new ByteArrayInputStream(data), MemoryUsageSetting.setupTempFileOnly())) {
            if (doc.isEncrypted()) return status(UNREADABLE);
            int pages = Math.min(doc.getNumberOfPages(), MAX_PDF_PAGES);
            if (pages <= 0) return status(UNREADABLE);
            PDFTextStripper st = new PDFTextStripper();
            st.setSortByPosition(true);
            Lines out = new Lines();
            long visible = 0;
            long repl = 0;
            long hangul = 0;
            int read = 0;
            for (int p = 1; p <= pages && !out.full(); p++) {
                check(dl);
                st.setStartPage(p);
                st.setEndPage(p);
                String text = st.getText(doc);
                read++;
                out.page = p;
                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (c == (char) 0xFFFD) repl++;
                    if (!Character.isWhitespace(c)) visible++;
                    if (c >= '가' && c <= '힣') hangul++;
                }
                for (String line : text.split("\\r?\\n")) {
                    out.cur.append(line.length() > MAX_RAW_LINE ? cut(line, MAX_RAW_LINE) : line);
                    out.flush();
                }
            }
            double avg = read == 0 ? 0 : (double) visible / read;
            if (avg < PdfText.MIN_CHARS_PER_PAGE
                    || (visible > 0 && (double) repl / visible > PdfText.MAX_REPLACEMENT_RATIO)) {
                return status(SCANNED);
            }
            return out.lines.isEmpty() ? status(SCANNED)
                    : new Result(OK, out.lines, out.pages, visible == 0 ? 0 : (double) hangul / visible);
        }
    }

    // ── 줄 모으기 ───────────────────────────────────────────────────────

    private static final class Lines {
        final List<String> lines = new ArrayList<String>();
        final List<Integer> pages = new ArrayList<Integer>();
        final StringBuilder cur = new StringBuilder();
        int chars;
        int page;

        boolean full() { return chars >= MAX_CHARS; }

        void flush() {
            String s = tidy(cur);
            cur.setLength(0);
            if (s.isEmpty() || full()) return;
            if (s.length() > MAX_LINE) s = cut(s, MAX_LINE);
            lines.add(s);
            pages.add(page);
            chars += s.length();
        }
    }

    /** 제어·서식(방향 문자 포함)·사설 문자는 공백, 공백 접기, 빈 칸 구분자 접기·양끝 구분자 제거. */
    public static String tidy(CharSequence raw) {
        String s0 = raw.toString();
        StringBuilder sb = new StringBuilder(s0.length());
        for (int i = 0; i < s0.length(); ) {
            int cp = s0.codePointAt(i);
            i += Character.charCount(cp);
            int t = Character.getType(cp);
            boolean bad = t == Character.CONTROL || t == Character.FORMAT || t == Character.SURROGATE
                    || t == Character.LINE_SEPARATOR || t == Character.PARAGRAPH_SEPARATOR
                    || t == Character.PRIVATE_USE || t == Character.UNASSIGNED;
            sb.appendCodePoint(bad ? ' ' : cp);
        }
        String s = sb.toString().replaceAll("[\\s\\u00a0\\u3000]+", " ").trim();
        s = s.replaceAll("(?:\\|\\s*){2,}", "| ");
        s = s.replaceAll("^(?:\\|\\s*)+", "").replaceAll("(?:\\s*\\|)+$", "").trim();
        return s;
    }

    public static String cut(String s, int n) {
        if (s.length() <= n) return s;
        int end = Character.isHighSurrogate(s.charAt(n - 1)) ? n - 1 : n;
        return s.substring(0, end).trim();
    }
}
