package com.kbstar.kgi.ggreport.web.support;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** NEXT 129 ⑤ — 공고 파일(hwpx·docx·pdf) 글 줄 뽑기. 시험 안에서 만든 가상 파일만 쓴다. */
public class NoticeTextTest {

    private static final String HP = "xmlns:hp=\"http://www.hancom.co.kr/hwpml/2011/paragraph\"";
    private static final String W = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";

    private static long dl() {
        return System.nanoTime() + 20_000_000_000L;
    }

    private static byte[] zip(String[] names, String[] bodies) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (int i = 0; i < names.length; i++) {
                z.putNextEntry(new ZipEntry(names[i]));
                z.write(bodies[i].getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static String p(String t) {
        return "<hp:p><hp:run><hp:t>" + t + "</hp:t></hp:run></hp:p>";
    }

    private static String cell(String t) {
        return "<hp:tc><hp:subList><hp:p><hp:run><hp:t>" + t + "</hp:t></hp:run></hp:p></hp:subList></hp:tc>";
    }

    private static String sec(String body) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><hp:sec " + HP + ">" + body + "</hp:sec>";
    }

    @Test
    public void hwpx_문단과_표_행이_줄이_되고_머리말은_빠진다() throws Exception {
        String body = "<hp:header><hp:subList>" + p("머리말 연락처") + "</hp:subList></hp:header>"
                + p("문단 하나") + p("문단 둘")
                + "<hp:p><hp:run><hp:tbl>"
                + "<hp:tr>" + cell("평가항목") + cell("배점") + "</hp:tr>"
                + "<hp:tr>" + cell("금고 관리 능력") + cell("30") + "</hp:tr>"
                + "</hp:tbl></hp:run></hp:p>";
        byte[] data = zip(new String[]{"Contents/section0.xml"}, new String[]{sec(body)});
        NoticeText.Result r = NoticeText.extract("hwpx", data, dl());
        assertEquals(NoticeText.OK, r.getStatus());
        assertEquals(Arrays.asList("문단 하나", "문단 둘", "평가항목 | 배점", "금고 관리 능력 | 30"), r.getLines());
    }

    @Test
    public void hwpx_구역은_번호_순으로_읽는다() throws Exception {
        byte[] data = zip(new String[]{"Contents/section1.xml", "Contents/section0.xml"},
                new String[]{sec(p("둘째 구역")), sec(p("첫째 구역"))});
        NoticeText.Result r = NoticeText.extract("HWPX", data, dl());
        assertEquals(Arrays.asList("첫째 구역", "둘째 구역"), r.getLines());
    }

    @Test
    public void docx도_같은_규칙이고_필드_코드는_빠진다() throws Exception {
        String doc = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document " + W + "><w:body>"
                + "<w:p><w:r><w:t>첫 문단</w:t></w:r><w:r><w:instrText>HYPERLINK secret</w:instrText></w:r></w:p>"
                + "<w:tbl><w:tr><w:tc><w:p><w:r><w:t>항목</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>점수</w:t></w:r></w:p></w:tc></w:tr></w:tbl>"
                + "</w:body></w:document>";
        byte[] data = zip(new String[]{"word/document.xml"}, new String[]{doc});
        NoticeText.Result r = NoticeText.extract("docx", data, dl());
        assertEquals(NoticeText.OK, r.getStatus());
        assertEquals(Arrays.asList("첫 문단", "항목 | 점수"), r.getLines());
    }

    @Test
    public void 지원하지_않는_형식과_깨진_파일() throws Exception {
        assertEquals(NoticeText.UNSUPPORTED, NoticeText.extract("xlsx", new byte[]{1, 2, 3}, dl()).getStatus());
        assertEquals(NoticeText.UNSUPPORTED, NoticeText.extract("hwp", new byte[]{1, 2, 3}, dl()).getStatus());
        assertEquals(NoticeText.UNREADABLE, NoticeText.extract("hwpx", "not a zip".getBytes(StandardCharsets.UTF_8), dl()).getStatus());
        assertEquals(NoticeText.UNREADABLE, NoticeText.extract("pdf", "not a pdf".getBytes(StandardCharsets.UTF_8), dl()).getStatus());
    }

    @Test
    public void 항목이_너무_많거나_한_구역이_너무_크면_TOO_LARGE() throws Exception {
        int n = NoticeText.MAX_ENTRIES + 1;
        String[] names = new String[n];
        String[] bodies = new String[n];
        for (int i = 0; i < n; i++) {
            names[i] = "x" + i + ".txt";
            bodies[i] = "a";
        }
        assertEquals(NoticeText.TOO_LARGE, NoticeText.extract("hwpx", zip(names, bodies), dl()).getStatus());

        StringBuilder big = new StringBuilder((int) NoticeText.ENTRY_MAX + 1024);
        for (long i = 0; i < NoticeText.ENTRY_MAX + 1024; i++) big.append(' ');
        byte[] huge = zip(new String[]{"Contents/section0.xml"}, new String[]{big.toString()});
        assertEquals(NoticeText.TOO_LARGE, NoticeText.extract("hwpx", huge, dl()).getStatus());
    }

    @Test
    public void 고르지_않은_항목도_합계_상한에_걸린다() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("BinData/x.bin"));
            byte[] zeros = new byte[1024 * 1024];
            for (long i = 0; i <= NoticeText.TOTAL_MAX / zeros.length + 1; i++) z.write(zeros);
            z.closeEntry();
            z.putNextEntry(new ZipEntry("Contents/section0.xml"));
            z.write(sec(p("글")).getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        byte[] data = out.toByteArray();
        assertTrue("압축 후 작아야 한다: " + data.length, data.length < 4 * 1024 * 1024);
        assertEquals(NoticeText.TOO_LARGE, NoticeText.extract("hwpx", data, dl()).getStatus());
    }

    @Test
    public void 마감이_지났으면_TIMEOUT()throws Exception {
        byte[] data = zip(new String[]{"Contents/section0.xml"}, new String[]{sec(p("글"))});
        assertEquals(NoticeText.TIMEOUT, NoticeText.extract("hwpx", data, System.nanoTime() - 1).getStatus());
    }

    @Test
    public void DOCTYPE_외부_엔티티는_읽지_않는다() throws Exception {
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE s [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><hp:sec " + HP + ">"
                + "<hp:p><hp:run><hp:t>앞 &e; 뒤</hp:t></hp:run></hp:p></hp:sec>";
        byte[] data = zip(new String[]{"Contents/section0.xml"}, new String[]{xml});
        NoticeText.Result r = NoticeText.extract("hwpx", data, dl());
        for (String line : r.getLines()) {
            assertFalse(line, line.contains("root:"));
        }
    }

    @Test
    public void 방향_문자는_공백이_된다() throws Exception {
        byte[] data = zip(new String[]{"Contents/section0.xml"}, new String[]{sec(p("가" + (char) 0x202E + "나"))});
        NoticeText.Result r = NoticeText.extract("hwpx", data, dl());
        assertEquals(Arrays.asList("가 나"), r.getLines());
    }

    private static byte[] pdf(int pages, boolean text) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                PDPage page = new PDPage();
                doc.addPage(page);
                if (!text) continue;
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(PDType1Font.HELVETICA, 10);
                    cs.setLeading(14f);
                    cs.newLineAtOffset(20, 700);
                    for (int l = 0; l < 3; l++) {
                        cs.showText("Evaluation item " + l + " weight is thirty points and payment terms apply");
                        cs.newLine();
                    }
                    cs.endText();
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    @Test
    public void 문단_모드는_표_칸_안_문단을_합치지_않고_extract는_그대로() throws Exception {
        String body = "<hp:p><hp:run><hp:tbl><hp:tr>"
                + "<hp:tc><hp:subList>" + p("분류 가") + "</hp:subList></hp:tc>"
                + "<hp:tc><hp:subList>" + p("○ 가상서류 갑 1부") + p("○ 가상서류 을 1부") + "</hp:subList></hp:tc>"
                + "</hp:tr></hp:tbl></hp:run></hp:p>";
        byte[] data = zip(new String[]{"Contents/section0.xml"}, new String[]{sec(body)});
        NoticeText.Result old = NoticeText.extract("hwpx", data, dl());
        assertEquals(Arrays.asList("분류 가 | ○ 가상서류 갑 1부 ○ 가상서류 을 1부"), old.getLines());
        assertTrue(old.getPages().isEmpty());
        assertEquals(-1.0, old.getHangulRatio(), 0.0);
        NoticeText.Result r = NoticeText.extractParagraphs("hwpx", data, dl());
        assertEquals(NoticeText.OK, r.getStatus());
        assertEquals(Arrays.asList("분류 가", "○ 가상서류 갑 1부", "○ 가상서류 을 1부"), r.getLines());
        assertEquals(r.getLines().size(), r.getPages().size());
    }

    @Test
    public void 문단_모드_pdf는_쪽_번호와_한글_비율_hwp는_지원_안_함() throws Exception {
        NoticeText.Result r = NoticeText.extractParagraphs("pdf", pdf(2, true), dl());
        assertEquals(NoticeText.OK, r.getStatus());
        assertEquals(r.getLines().size(), r.getPages().size());
        assertEquals(Integer.valueOf(1), r.getPages().get(0));
        assertEquals(Integer.valueOf(2), r.getPages().get(r.getPages().size() - 1));
        assertTrue("영문만 — 한글 비율 낮음: " + r.getHangulRatio(), r.getHangulRatio() >= 0 && r.getHangulRatio() < 0.15);
        assertEquals(NoticeText.SCANNED, NoticeText.extractParagraphs("pdf", pdf(3, false), dl()).getStatus());
        assertEquals(NoticeText.UNSUPPORTED, NoticeText.extractParagraphs("hwp", new byte[]{1, 2, 3}, dl()).getStatus());
    }

    @Test
    public void 글자_없는_pdf는_SCANNED_글자_있는_pdf는_OK() throws Exception {
        assertEquals(NoticeText.SCANNED, NoticeText.extract("pdf", pdf(3, false), dl()).getStatus());
        NoticeText.Result r = NoticeText.extract("pdf", pdf(2, true), dl());
        assertEquals(NoticeText.OK, r.getStatus());
        List<String> lines = r.getLines();
        assertTrue(lines.toString(), lines.size() >= 6);
        assertTrue(lines.get(0).startsWith("Evaluation item 0"));
    }
}
