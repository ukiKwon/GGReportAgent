package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 12-11 제안발표(PT) 자료 — pptx 검사와 PT 종류의 포함 개체(OLE)·외부 연결 거부(security 중-1·중-2·하-2).
 * 모든 zip 은 코드로 만든다(가상 글만). 기존 종류(pt=false)의 docx 는 바뀌지 않는다.
 */
public class PrepAttachInspectorPptxTest {

    private static final String NS_CT = "http://schemas.openxmlformats.org/package/2006/content-types";
    private static final String MAIN = "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml";
    private static final String SHOW = "application/vnd.openxmlformats-officedocument.presentationml.slideshow.main+xml";
    private static final String OLE_CT = "application/vnd.openxmlformats-officedocument.oleObject";
    private static final String NS_REL = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String REL_IMAGE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/image";
    private static final String REL_LINK = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink";

    private static String types(String presentationCt, String extra) {
        return "<Types xmlns=\"" + NS_CT + "\"><Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/ppt/presentation.xml\" ContentType=\"" + presentationCt + "\"/>" + extra + "</Types>";
    }

    private static ExtCheckFixtures.Zip pptx(String ct) throws Exception {
        return new ExtCheckFixtures.Zip().add("[Content_Types].xml", ct)
                .add("ppt/presentation.xml", "<presentation/>")
                .add("ppt/slides/slide1.xml", "<sld><t>가상 발표 슬라이드 본문</t></sld>");
    }

    private static ExtCheckFixtures.Zip okPptx() throws Exception {
        return pptx(types(MAIN, ""));
    }

    private static ExtCheckFixtures.Zip docx() throws Exception {
        return new ExtCheckFixtures.Zip().add("[Content_Types].xml", "<Types xmlns=\"" + NS_CT + "\"/>")
                .add("word/document.xml", "<w><t>가상 발표 대본 본문</t></w>");
    }

    private static String rels(String type, String target, boolean external) {
        return "<Relationships xmlns=\"" + NS_REL + "\"><Relationship Id=\"rId1\" Type=\"" + type + "\" Target=\"" + target + "\""
                + (external ? " TargetMode=\"External\"" : "") + "/></Relationships>";
    }

    private static String code(String ext, byte[] zip, boolean pt) {
        try {
            PrepAttachInspector.inspect(ext, zip, pt);
            fail("거절되어야 한다");
            return null;
        } catch (ApiException e) {
            assertEquals(400, e.getStatus());
            return (String) ((Map<?, ?>) e.getDetailObject()).get("code");
        }
    }

    @Test
    public void 평범한_pptx는_통과하고_글이_있어_CHECKED() throws Exception {
        PrepAttachInspector.Result r = PrepAttachInspector.inspect("pptx", okPptx().bytes(), true);
        assertNotNull(r);
        assertTrue(r.checked);
    }

    @Test
    public void 확장자_목록은_PT_종류만_pptx를_받는다() {
        PrepAttachInspector.requireAllowedExt("pptx", "PT_DOC");
        PrepAttachInspector.requireAllowedExt("pptx", "PT_SCRIPT");
        PrepAttachInspector.requireAllowedExt("pdf", "PT_DOC");
        PrepAttachInspector.requireAllowedExt("docx", "PT_SCRIPT");
        for (String task : new String[]{"T3", "T4", "PROP_APPR", "NOTICE", "RATE_PRE", null}) {
            try {
                PrepAttachInspector.requireAllowedExt("pptx", task);
                fail("pptx 가 " + task + " 에 열렸다");
            } catch (ApiException e) {
                assertEquals(400, e.getStatus());
            }
        }
        for (String ext : new String[]{"xlsx", "hwpx", "ppt", "pptm", "ppsx"}) {
            try {
                PrepAttachInspector.requireAllowedExt(ext, "PT_DOC");
                fail(ext + " 가 PT_DOC 에 열렸다");
            } catch (ApiException e) {
                assertEquals(400, e.getStatus());
            }
        }
    }

    @Test
    public void 슬라이드쇼_콘텐츠_타입_pptx는_FORMAT_MISMATCH() throws Exception {
        assertEquals("FORMAT_MISMATCH", code("pptx", pptx(types(SHOW, "")).bytes(), true));
    }

    @Test
    public void 쓰지_않는_부품에_주_형식_Override를_덧붙인_ppsx도_FORMAT_MISMATCH() throws Exception {
        String extra = "<Override PartName=\"/ppt/other.xml\" ContentType=\"" + MAIN + "\"/>";
        assertEquals("FORMAT_MISMATCH", code("pptx", pptx(types(SHOW, extra)).bytes(), true));
        // presentation.xml 의 Override 가 아예 없는 경우도 같다
        byte[] none = new ExtCheckFixtures.Zip().add("[Content_Types].xml",
                "<Types xmlns=\"" + NS_CT + "\"><Override PartName=\"/ppt/other.xml\" ContentType=\"" + MAIN + "\"/></Types>")
                .add("ppt/presentation.xml", "<presentation/>").bytes();
        assertEquals("FORMAT_MISMATCH", code("pptx", none, true));
    }

    @Test
    public void 매크로_pptx는_ACTIVE_CONTENT() throws Exception {
        assertEquals("ACTIVE_CONTENT", code("pptx",
                pptx(types("application/vnd.ms-powerpoint.presentation.macroEnabled.main+xml", "")).bytes(), true));
        assertEquals("ACTIVE_CONTENT", code("pptx", okPptx().add("ppt/vbaProject.bin", "x").bytes(), true));
    }

    @Test
    public void embeddings_폴더의_bin은_ACTIVE_CONTENT_내부_xlsx는_통과하되_UNCHECKED() throws Exception {
        assertEquals("ACTIVE_CONTENT", code("pptx", okPptx().add("ppt/embeddings/x.bin", "x").bytes(), true));
        PrepAttachInspector.Result r = PrepAttachInspector.inspect("pptx", okPptx().add("ppt/embeddings/Sheet.XLSX", "x").bytes(), true);
        assertFalse("포함된 문서는 안쪽을 검사하지 못하므로 검사 못 함", r.checked);
    }

    @Test
    public void 다른_경로의_bin이라도_콘텐츠_타입에_oleObject가_있으면_ACTIVE_CONTENT() throws Exception {
        String extra = "<Default Extension=\"bin\" ContentType=\"" + OLE_CT + "\"/>";
        byte[] zip = pptx(types(MAIN, extra)).add("ppt/foo/o.bin", "x").bytes();
        assertEquals("ACTIVE_CONTENT", code("pptx", zip, true));
    }

    @Test
    public void PT_종류의_docx에_word_embeddings_bin이_있으면_ACTIVE_CONTENT() throws Exception {
        byte[] zip = docx().add("word/embeddings/oleObject1.bin", "x").bytes();
        assertEquals("ACTIVE_CONTENT", code("docx", zip, true));
        // 기존 종류(pt=false)의 docx 는 이 검사를 받지 않는다 — 동작이 바뀌지 않는다
        assertNotNull(PrepAttachInspector.inspect("docx", zip, false));
        assertNotNull(PrepAttachInspector.inspect("docx", zip));
        // PT 종류의 평범한 docx 는 통과
        assertTrue(PrepAttachInspector.inspect("docx", docx().bytes(), true).checked);
    }

    @Test
    public void 외부_그림_연결은_ACTIVE_CONTENT_하이퍼링크와_내부_연결은_통과() throws Exception {
        byte[] ext = okPptx().add("ppt/slides/_rels/slide1.xml.rels", rels(REL_IMAGE, "file://host/share/a.png", true)).bytes();
        assertEquals("ACTIVE_CONTENT", code("pptx", ext, true));
        byte[] docxExt = docx().add("word/_rels/document.xml.rels", rels(REL_IMAGE, "file://host/share/a.png", true)).bytes();
        assertEquals("ACTIVE_CONTENT", code("docx", docxExt, true));
        byte[] link = okPptx().add("ppt/slides/_rels/slide1.xml.rels", rels(REL_LINK, "https://example.invalid/", true)).bytes();
        assertNotNull(PrepAttachInspector.inspect("pptx", link, true));
        byte[] inner = okPptx().add("ppt/slides/_rels/slide1.xml.rels", rels(REL_IMAGE, "../media/image1.png", false)).bytes();
        assertNotNull(PrepAttachInspector.inspect("pptx", inner, true));
        // 기존 종류의 docx 는 외부 연결 검사를 받지 않는다
        assertNotNull(PrepAttachInspector.inspect("docx", docxExt, false));
    }

    @Test
    public void 슬라이드_글의_주민번호는_PII_BLOCKED_422() throws Exception {
        byte[] zip = pptx(types(MAIN, "")).add("ppt/slides/slide2.xml", "<sld><t>가상 900101-1234567</t></sld>").bytes();
        try {
            PrepAttachInspector.inspect("pptx", zip, true);
            fail("차단되어야 한다");
        } catch (ApiException e) {
            assertEquals(422, e.getStatus());
        }
    }
}
