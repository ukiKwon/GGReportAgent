package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.support.NoticeText;
import com.kbstar.kgi.ggreport.web.support.ScoringTable;
import kr.dogfoot.hwplib.object.HWPFile;
import kr.dogfoot.hwplib.object.bodytext.Section;
import kr.dogfoot.hwplib.object.bodytext.control.Control;
import kr.dogfoot.hwplib.object.bodytext.control.ControlTable;
import kr.dogfoot.hwplib.object.bodytext.control.table.Cell;
import kr.dogfoot.hwplib.object.bodytext.control.table.Row;
import kr.dogfoot.hwplib.object.bodytext.paragraph.Paragraph;
import kr.dogfoot.hwplib.reader.HWPReader;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractMethod;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractOption;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.junit.Assume;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 관찰용 — 실제 RFP 샘플 폴더를 읽어 평가표·제출서류·원문 줄을 파일로 떨군다. 실패시키지 않는다.
 * 실행: mvn.cmd -q -o test -Dtest=RfpSampleProbeTest -Drfp.dir=C:/rfp -Drfp.out=C:/rfp_out
 * -Drfp.dir 이 없으면 건너뛴다. hwp 는 본문 텍스트를 뽑아 A4 텍스트 PDF 로 바꾼 뒤 pdf 로 추출한다.
 * 표 셀 줄 합치기: 연속된 짧은 줄(rfp.joinMax 글자 이하, 기본 24)을 ' | ' 로 이어 한 줄로(rfp.join=false 면 끔).
 */
public class RfpSampleProbeTest {

    private static final String[] FONTS = {"C:/Windows/Fonts/malgun.ttf", "C:/Windows/Fonts/seguisym.ttf"};
    private static final String[] MARKS = {"□", "○", "-", "·"};   // 그릴 수 없는 줄머리 기호에 나타난 차례대로 붙이는 대리 기호
    /** Wingdings 위치로 들어온 사적 영역 기호(추정) — chars.tsv 로 실제 코드를 보고 늘린다. */
    private static final Map<Integer, String> PUA = new HashMap<>();
    static {
        PUA.put(0xF06C, "●"); PUA.put(0xF06E, "■"); PUA.put(0xF06F, "□"); PUA.put(0xF071, "□");
        PUA.put(0xF075, "◆"); PUA.put(0xF0A1, "○"); PUA.put(0xF0A7, "▪"); PUA.put(0xF0B7, "•");
        PUA.put(0xF09F, "•"); PUA.put(0xF0D8, "▶"); PUA.put(0xF0FC, "✓");
    }

    @Test
    public void probe() throws Exception {
        String dir = System.getProperty("rfp.dir");
        Assume.assumeTrue("rfp.dir 없음 - 건너뜀", dir != null && !dir.trim().isEmpty());
        Path in = Paths.get(dir);
        Assume.assumeTrue("rfp.dir 폴더 아님", Files.isDirectory(in));
        String o = System.getProperty("rfp.out");
        Path out = o != null && !o.trim().isEmpty() ? Paths.get(o) : in.toAbsolutePath().resolve("..").resolve("rfp_out").normalize();
        Files.createDirectories(out);

        List<Path> files = new ArrayList<>();
        try (java.util.stream.Stream<Path> s = Files.list(in)) {
            s.filter(Files::isRegularFile).forEach(files::add);
        }
        java.util.Collections.sort(files);

        StringBuilder sum = new StringBuilder();
        sum.append("file\tformat\tconverted\tscoring_found\tkind\trows\ttotal\tcandidates\tsubmit_result\tdocs\tms\terror\n");
        for (Path p : files) {
            String name = p.getFileName().toString();
            String low = name.toLowerCase(Locale.ROOT);
            String ext = low.endsWith(".hwpx") ? "hwpx" : low.endsWith(".hwp") ? "hwp" : low.endsWith(".pdf") ? "pdf" : null;
            if (ext == null) continue;
            long t0 = System.currentTimeMillis();
            String converted = "-", found = "N", kind = "", rows = "", total = "", cand = "", sres = "", sdocs = "", err = "";
            try {
                byte[] bytes = Files.readAllBytes(p);
                String useExt = ext;
                byte[] scoreBytes = bytes;
                if ("hwp".equals(ext)) {
                    try {
                        StringBuilder chars = new StringBuilder("code\tcount\tfirst_line\treplaced_by\n");
                        List<String> hl = hwpLines(bytes);
                        bytes = textPdf(hl, chars);
                        scoreBytes = "false".equalsIgnoreCase(System.getProperty("rfp.join")) ? bytes : textPdf(joinShort(hl), new StringBuilder());
                        Files.write(out.resolve(name + ".pdf"), bytes);
                        Files.write(out.resolve(name + ".scoring.pdf"), scoreBytes);
                        write(out.resolve(name + ".chars.tsv"), chars.toString());
                        useExt = "pdf";
                        converted = "Y";
                    } catch (Throwable e) {
                        converted = "FAIL";
                        err += "convert:" + e + "; ";
                        useExt = null;
                    }
                }
                if (useExt != null) {
                    // (1) 원문 줄
                    try {
                        NoticeText.Result nr = NoticeText.extractParagraphs(useExt, bytes, System.nanoTime() + 30_000_000_000L);
                        StringBuilder sb = new StringBuilder();
                        if (nr != null && nr.getLines() != null) {
                            int i = 0;
                            for (String l : nr.getLines()) sb.append(++i).append('\t').append(l).append('\n');
                        }
                        write(out.resolve(name + ".lines.txt"), sb.toString());
                    } catch (Throwable e) {
                        err += "lines:" + e + "; ";
                    }
                    // (2) 평가표
                    try {
                        StringBuilder sb = new StringBuilder();
                        ScoringTable.Timed t0r = ScoringTable.extractTimed(useExt, scoreBytes, 0);
                        ScoringTable.Result r0 = t0r.getResult();
                        int cc = r0 == null ? 0 : r0.getCandidateCount();
                        sb.append("timed_out=").append(t0r.isTimedOut()).append('\n');
                        sb.append("candidate_count=").append(cc).append('\n');
                        if (r0 != null && r0.getCandidateHeads() != null) {
                            int i = 0;
                            for (String h : r0.getCandidateHeads()) sb.append("candidate_head[").append(i++).append("]=").append(h).append('\n');
                        }
                        int n = Math.min(Math.max(cc, 1), 5);
                        for (int t = 0; t < n; t++) {
                            ScoringTable.Timed tr = t == 0 ? t0r : ScoringTable.extractTimed(useExt, scoreBytes, t);
                            ScoringTable.Result r = tr.getResult();
                            sb.append("\n== table=").append(t).append(" timed_out=").append(tr.isTimedOut()).append('\n');
                            if (r == null) {
                                sb.append("(null)\n");
                                continue;
                            }
                            sb.append("kind=").append(r.getKind()).append(" total=").append(r.getTotal())
                                    .append(" rows=").append(r.getRows() == null ? 0 : r.getRows().size()).append('\n');
                            if (r.getRows() != null) {
                                for (List<String> row : r.getRows()) sb.append(String.join(" | ", row)).append('\n');
                            }
                            if (t == 0) {
                                found = "Y";
                                kind = String.valueOf(r.getKind());
                                rows = String.valueOf(r.getRows() == null ? 0 : r.getRows().size());
                                total = String.valueOf(r.getTotal());
                                cand = String.valueOf(cc);
                            }
                        }
                        if (r0 == null) cand = "0";
                        write(out.resolve(name + ".scoring.txt"), sb.toString());
                    } catch (Throwable e) {
                        err += "scoring:" + e + "; ";
                    }
                    // (3) 제출서류
                    try {
                        PrepSubmitImportService.Outcome oc = PrepSubmitImportService.parse(useExt, bytes, 1L, System.nanoTime() + 30_000_000_000L);
                        StringBuilder sb = new StringBuilder();
                        sres = oc == null ? "null" : String.valueOf(oc.result);
                        sb.append("result=").append(sres).append('\n');
                        if (oc != null && oc.parsed != null) {
                            SubmitDocRules.Parsed pa = oc.parsed;
                            sdocs = String.valueOf(pa.docs.size());
                            sb.append("found=").append(pa.found).append(" docs=").append(pa.docs.size())
                                    .append(" notes=").append(pa.notes.size()).append(" src=").append(pa.src.size()).append('\n');
                            sb.append("\n-- docs (name | copies | form | group | memo | line | page | dropped)\n");
                            for (SubmitDocRules.Doc d : pa.docs) {
                                sb.append(d.name).append(" | ").append(d.copies).append(" | ").append(d.form).append(" | ")
                                        .append(d.group).append(" | ").append(d.memo).append(" | ").append(d.line).append(" | ")
                                        .append(d.page).append(" | ").append(d.dropped).append('\n');
                            }
                            sb.append("\n-- notes (kind | line | text)\n");
                            for (SubmitDocRules.Note nt : pa.notes) {
                                sb.append(nt.kind).append(" | ").append(nt.line).append(" | ").append(nt.text).append('\n');
                            }
                            sb.append("\n-- src (line | page | role | text)\n");
                            for (SubmitDocRules.Src sr : pa.src) {
                                sb.append(sr.line).append(" | ").append(sr.page).append(" | ").append(sr.role).append(" | ").append(sr.text).append('\n');
                            }
                        }
                        write(out.resolve(name + ".submit.txt"), sb.toString());
                    } catch (Throwable e) {
                        err += "submit:" + e + "; ";
                    }
                }
            } catch (Throwable e) {
                err += "file:" + e + "; ";
            }
            long ms = System.currentTimeMillis() - t0;
            sum.append(name).append('\t').append(ext).append('\t').append(converted).append('\t').append(found).append('\t')
                    .append(kind).append('\t').append(rows).append('\t').append(total).append('\t').append(cand).append('\t')
                    .append(sres).append('\t').append(sdocs).append('\t').append(ms).append('\t')
                    .append(err.replace('\t', ' ').replace('\n', ' ')).append('\n');
        }
        write(out.resolve("summary.tsv"), sum.toString());
        System.out.println("RfpSampleProbeTest: " + files.size() + " files, out=" + out);
    }

    private static void write(Path p, String s) throws Exception {
        Files.write(p, s.getBytes(StandardCharsets.UTF_8));
    }

    // ---- hwp -> 텍스트 PDF ----

    private static List<String> hwpLines(byte[] hwpBytes) throws Exception {
        File tmp = File.createTempFile("rfpprobe", ".hwp");
        List<String> raw = null;
        String text = null;
        try {
            Files.write(tmp.toPath(), hwpBytes);
            HWPFile hwp = HWPReader.fromFile(tmp.getAbsolutePath());
            try {
                // 한글→PDF 출력처럼: 문단 글자는 한 줄, 표 한 행은 칸마다 k번째 줄을 공백으로 이어 옆으로 나란히 찍는다.
                raw = new ArrayList<>();
                for (Section sec : hwp.getBodyText().getSectionList()) {
                    paragraphLines(sec.getParagraphs(), raw);
                }
            } catch (Throwable e) {
                raw = null;   // 새 경로가 예외면 기존 TextExtractor 경로로
            }
            if (raw == null) {
                TextExtractOption opt = new TextExtractOption();
                opt.setMethod(TextExtractMethod.InsertControlTextBetweenParagraphText);
                opt.setWithControlChar(false);
                opt.setAppendEndingLF(true);      // 표 칸 문단마다 줄바꿈(섬형 '제안서○ …' 붙음 방지)
                opt.setInsertParaHead(true);      // 자동 문단 번호('1.'·'가.')를 글자로
                text = TextExtractor.extract(hwp, opt);
            }
        } finally {
            tmp.delete();
        }
        if (raw == null) {
            raw = new ArrayList<>();
            for (String l : (text == null ? "" : text).replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) raw.add(l);
        }
        List<String> out = new ArrayList<>();
        for (String l : raw) {
            if (!l.isEmpty() && l.replace("�", "").trim().isEmpty()) continue;   // 깨진 글자뿐인 줄(강원 203~204)
            out.add(l);
        }
        return out;
    }

    /** 문단들 → 줄. 문단 글자 줄 다음에 그 문단의 표 줄(행마다 칸의 k번째 줄을 공백으로 이어 붙임). */
    private static void paragraphLines(Paragraph[] paras, List<String> out) {
        if (paras == null) return;
        for (Paragraph p : paras) {
            if (p == null) continue;
            try {
                String s = p.getNormalString();
                if (s != null) out.add(s.replace("\r\n", "\n").replace('\r', '\n').replace('\n', ' '));
            } catch (Exception e) {
                // 글자를 못 읽는 문단은 건너뜀
            }
            ArrayList<Control> cl = p.getControlList();
            if (cl == null) continue;
            for (Control c : cl) {
                if (!(c instanceof ControlTable)) continue;
                ArrayList<Row> rows = ((ControlTable) c).getRowList();
                if (rows == null) continue;
                for (Row row : rows) {
                    ArrayList<Cell> cells = row.getCellList();
                    if (cells == null) continue;
                    List<List<String>> cols = new ArrayList<>();
                    int max = 0;
                    for (Cell cell : cells) {
                        List<String> cs = new ArrayList<>();
                        if (cell.getParagraphList() != null) paragraphLines(cell.getParagraphList().getParagraphs(), cs);
                        cols.add(cs);
                        max = Math.max(max, cs.size());
                    }
                    for (int k = 0; k < max; k++) {
                        StringBuilder sb = new StringBuilder();
                        for (List<String> cs : cols) {
                            if (k >= cs.size()) continue;
                            String v = cs.get(k).trim();
                            if (v.isEmpty()) continue;
                            if (sb.length() > 0) sb.append(' ');
                            sb.append(v);
                        }
                        if (sb.length() > 0) out.add(sb.toString());
                    }
                }
            }
        }
    }

    /** 연속된 짧은 줄(표 칸으로 보이는 것)을 ' | ' 로 이어 한 줄로 — 최대 12칸. */
    private static List<String> joinShort(List<String> in) {
        int max = Integer.getInteger("rfp.joinMax", 24);
        List<String> out = new ArrayList<>();
        StringBuilder cur = null;
        int cnt = 0;
        for (String raw : in) {
            String l = raw.trim();
            boolean shortLine = !l.isEmpty() && l.length() <= max;
            if (shortLine) {
                if (cur == null) {
                    cur = new StringBuilder(l);
                    cnt = 1;
                } else if (cnt >= 12) {
                    out.add(cur.toString());
                    cur = new StringBuilder(l);
                    cnt = 1;
                } else {
                    cur.append(" | ").append(l);
                    cnt++;
                }
            } else {
                if (cur != null) {
                    out.add(cur.toString());
                    cur = null;
                }
                out.add(raw);
            }
        }
        if (cur != null) out.add(cur.toString());
        return out;
    }

    private static PDFont fontFor(List<PDFont> fonts, Map<Integer, PDFont> pick, int cp) {
        if (pick.containsKey(cp)) return pick.get(cp);
        PDFont hit = null;
        String s = new String(Character.toChars(cp));
        for (PDFont f : fonts) {
            try {
                f.encode(s);
                hit = f;
                break;
            } catch (Exception e) { /* 다음 글꼴 */ }
        }
        pick.put(cp, hit);
        return hit;
    }

    /** 제어 문자는 공백. 그릴 글꼴이 있으면 그대로, 없으면 PUA 표 → 줄머리면 나타난 차례대로 □·○·-·· → 그 밖은 '·'. 바꾼 글자와 원래 '?' 는 seen 에 센다. */
    private static String fix(String s, List<PDFont> fonts, Map<Integer, PDFont> pick, Map<Integer, String> assigned, Map<Integer, int[]> seen, int lineNo) {
        StringBuilder sb = new StringBuilder(s.length());
        boolean lead = true;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp < 0x20 || cp == 0x7f) cp = ' ';
            if (cp == '?') count(seen, cp, lineNo);
            String o;
            if (fontFor(fonts, pick, cp) != null) {
                o = new String(Character.toChars(cp));
            } else {
                count(seen, cp, lineNo);
                String m = PUA.get(cp);
                if (m == null && lead) {
                    m = assigned.get(cp);
                    if (m == null && assigned.size() < MARKS.length) {
                        m = MARKS[assigned.size()];
                        assigned.put(cp, m);
                    }
                }
                o = m != null && fontFor(fonts, pick, m.codePointAt(0)) != null ? m : "·";
            }
            sb.append(o);
            if (cp != ' ') lead = false;
        }
        return sb.toString();
    }

    private static void count(Map<Integer, int[]> seen, int cp, int lineNo) {
        int[] v = seen.get(cp);
        if (v == null) seen.put(cp, new int[]{1, lineNo});
        else v[0]++;
    }

    private static void show(PDPageContentStream cs, List<PDFont> fonts, Map<Integer, PDFont> pick, String s, float size) throws Exception {
        PDFont cur = null;
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            PDFont f = fontFor(fonts, pick, cp);
            if (f != cur && run.length() > 0) {
                cs.setFont(cur, size);
                cs.showText(run.toString());
                run.setLength(0);
            }
            cur = f;
            run.appendCodePoint(cp);
        }
        if (run.length() > 0) {
            cs.setFont(cur, size);
            cs.showText(run.toString());
        }
    }

    private static List<String> wrap(List<PDFont> fonts, Map<Integer, PDFont> pick, String s, float size, float max) throws Exception {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        float w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            float cw = fontFor(fonts, pick, cp).getStringWidth(new String(Character.toChars(cp))) / 1000f * size;
            if (w + cw > max && cur.length() > 0) {
                out.add(cur.toString());
                cur.setLength(0);
                w = 0;
            }
            cur.appendCodePoint(cp);
            w += cw;
        }
        out.add(cur.toString());
        return out;
    }

    private static byte[] textPdf(List<String> lines, StringBuilder chars) throws Exception {
        final float size = 10f, lead = 14f, margin = 40f;
        try (PDDocument doc = new PDDocument()) {
            List<PDFont> fonts = new ArrayList<>();
            for (String f : FONTS) {
                if (new File(f).isFile()) fonts.add(PDType0Font.load(doc, new File(f)));
            }
            Map<Integer, PDFont> pick = new HashMap<>();
            Map<Integer, String> assigned = new HashMap<>();
            Map<Integer, int[]> seen = new java.util.TreeMap<>();
            float width = PDRectangle.A4.getWidth() - margin * 2;
            PDPageContentStream cs = null;
            float y = 0;
            int no = 0;
            for (String line : lines) {
                no++;
                for (String seg : wrap(fonts, pick, fix(line, fonts, pick, assigned, seen, no), size, width)) {
                    if (cs == null || y < margin) {
                        if (cs != null) cs.close();
                        PDPage page = new PDPage(PDRectangle.A4);
                        doc.addPage(page);
                        cs = new PDPageContentStream(doc, page);
                        y = PDRectangle.A4.getHeight() - margin;
                    }
                    if (!seg.isEmpty()) {
                        cs.beginText();
                        cs.newLineAtOffset(margin, y);
                        show(cs, fonts, pick, seg, size);
                        cs.endText();
                    }
                    y -= lead;
                }
            }
            if (cs == null) {
                doc.addPage(new PDPage(PDRectangle.A4));
            } else {
                cs.close();
            }
            for (Map.Entry<Integer, int[]> e : seen.entrySet()) {
                chars.append(String.format("U+%04X\t%d\t%d\t%s%n", e.getKey(), e.getValue()[0], e.getValue()[1],
                        e.getKey() == '?' ? "(원문 ?)" : (PUA.containsKey(e.getKey()) ? PUA.get(e.getKey()) : assigned.getOrDefault(e.getKey(), "·"))));
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            doc.save(bo);
            return bo.toByteArray();
        }
    }
}
