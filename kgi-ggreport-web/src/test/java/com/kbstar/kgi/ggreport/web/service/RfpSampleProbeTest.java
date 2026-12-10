package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.support.NoticeText;
import com.kbstar.kgi.ggreport.web.support.ScoringTable;
import kr.dogfoot.hwplib.object.HWPFile;
import kr.dogfoot.hwplib.reader.HWPReader;
import kr.dogfoot.hwplib.tool.textextractor.TextExtractMethod;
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
import java.util.Arrays;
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

    private static final String FONT = "C:/Windows/Fonts/malgun.ttf";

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
                if ("hwp".equals(ext)) {
                    try {
                        bytes = hwpToPdf(bytes);
                        Files.write(out.resolve(name + ".pdf"), bytes);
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
                        ScoringTable.Timed t0r = ScoringTable.extractTimed(useExt, bytes, 0);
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
                            ScoringTable.Timed tr = t == 0 ? t0r : ScoringTable.extractTimed(useExt, bytes, t);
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

    private static byte[] hwpToPdf(byte[] hwpBytes) throws Exception {
        File tmp = File.createTempFile("rfpprobe", ".hwp");
        String text;
        try {
            Files.write(tmp.toPath(), hwpBytes);
            HWPFile hwp = HWPReader.fromFile(tmp.getAbsolutePath());
            text = TextExtractor.extract(hwp, TextExtractMethod.InsertControlTextBetweenParagraphText);
        } finally {
            tmp.delete();
        }
        if (text == null) text = "";
        List<String> lines = Arrays.asList(text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1));
        if (!"false".equalsIgnoreCase(System.getProperty("rfp.join"))) {
            lines = joinShort(lines);
        }
        return textPdf(lines);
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

    private static byte[] textPdf(List<String> lines) throws Exception {
        final float size = 10f, lead = 14f, margin = 40f;
        try (PDDocument doc = new PDDocument()) {
            PDFont font = PDType0Font.load(doc, new File(FONT));
            float width = PDRectangle.A4.getWidth() - margin * 2;
            Map<Character, Float> wcache = new HashMap<>();
            PDPageContentStream cs = null;
            float y = 0;
            for (String line : lines) {
                for (String seg : wrap(font, clean(font, line), size, width, wcache)) {
                    if (cs == null || y < margin) {
                        if (cs != null) cs.close();
                        PDPage page = new PDPage(PDRectangle.A4);
                        doc.addPage(page);
                        cs = new PDPageContentStream(doc, page);
                        y = PDRectangle.A4.getHeight() - margin;
                    }
                    if (!seg.isEmpty()) {
                        cs.beginText();
                        cs.setFont(font, size);
                        cs.newLineAtOffset(margin, y);
                        cs.showText(seg);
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
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            doc.save(bo);
            return bo.toByteArray();
        }
    }

    /** 제어 문자는 공백으로, 글꼴에 없는 글자는 '?' 로. */
    private static String clean(PDFont font, String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7f) c = ' ';
            if (Character.isSurrogate(c)) c = '?';
            try {
                font.getStringWidth(String.valueOf(c));
                sb.append(c);
            } catch (Exception e) {
                sb.append('?');
            }
        }
        return sb.toString();
    }

    private static List<String> wrap(PDFont font, String s, float size, float max, Map<Character, Float> cache) throws Exception {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        float w = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            Float cw = cache.get(c);
            if (cw == null) {
                cw = font.getStringWidth(String.valueOf(c)) / 1000f * size;
                cache.put(c, cw);
            }
            if (w + cw > max && cur.length() > 0) {
                out.add(cur.toString());
                cur.setLength(0);
                w = 0;
            }
            cur.append(c);
            w += cw;
        }
        out.add(cur.toString());
        return out;
    }
}
