package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 시연 예시 답 파일(archive-demo-answers*.json) 형식 검사 — 틀리면 이 기능만 끈다. DB·스프링 없음. */
public class ArchiveDemoAnswersTest {

    private static String item(String preset, String question, String sentences) {
        return "{\"version\":1,\"items\":[{\"preset_id\":\"" + preset + "\",\"question\":\"" + question
                + "\",\"sentences\":" + sentences + "}]}";
    }

    private static final String OK_SENT = "[{\"text\":\"기준금리는 2.35% 입니다.\",\"cites\":[{\"kind\":\"MEMO\",\"institution_id\":\"nowon\","
            + "\"contains\":\"기준금리 2.35% 가산\"}]}]";

    private static void bad(String json) {
        try {
            ArchiveDemoAnswers.parse(json);
            fail("형식 오류여야 한다: " + json);
        } catch (IllegalArgumentException expected) {
            assertTrue("고정 문구만(입력을 되풀이하지 않는다)", expected.getMessage() != null && !expected.getMessage().contains("기준금리"));
        }
    }

    @Test
    public void 정본_파일은_비어_있고_읽힌다() throws Exception {
        InputStream in = getClass().getResourceAsStream("/archive-demo-answers.json");
        String s = new String(readAll(in), StandardCharsets.UTF_8);
        assertEquals(0, ArchiveDemoAnswers.parse(s).size());
    }

    @Test
    public void 시험용_파일은_질문_하나와_문장_하나를_가진다() throws Exception {
        InputStream in = getClass().getResourceAsStream("/archive-demo-answers-test.json");
        List<ArchiveDemoAnswers.Item> items = ArchiveDemoAnswers.parse(new String(readAll(in), StandardCharsets.UTF_8));
        assertEquals(1, items.size());
        assertEquals("Q1", items.get(0).presetId);
        assertEquals(1, items.get(0).sentences.size());
        assertEquals("nowon", items.get(0).sentences.get(0).cites.get(0).institutionId);
    }

    @Test
    public void 올바른_형식은_읽힌다_기관_칸은_생략할_수_있다() {
        List<ArchiveDemoAnswers.Item> items = ArchiveDemoAnswers.parse(item("Q12", "질문", OK_SENT.replace("\"institution_id\":\"nowon\",", "")));
        assertEquals("Q12", items.get(0).presetId);
        assertNull(items.get(0).sentences.get(0).cites.get(0).institutionId);
    }

    @Test
    public void 버전_번호_질문_번호_형식이_틀리면_거부한다() {
        bad(item("Q1", "질문", OK_SENT).replace("\"version\":1", "\"version\":2"));
        bad(item("A1", "질문", OK_SENT));
        bad(item("Q123", "질문", OK_SENT));
        bad("{\"version\":1}");
        bad("not json");
        bad("[]");
    }

    @Test
    public void 질문이_비었거나_문장이_없거나_너무_많으면_거부한다() {
        bad(item("Q1", "", OK_SENT));
        bad(item("Q1", "질문", "[]"));
        StringBuilder six = new StringBuilder("[");
        for (int i = 0; i < 6; i++) {
            six.append(i == 0 ? "" : ",").append(OK_SENT, 1, OK_SENT.length() - 1);
        }
        bad(item("Q1", "질문", six.append("]").toString()));
    }

    @Test
    public void 인용_종류_문구_길이_기관_형식이_틀리면_거부한다() {
        bad(item("Q1", "질문", OK_SENT.replace("MEMO", "OTHER")));
        bad(item("Q1", "질문", OK_SENT.replace("기준금리 2.35% 가산", "짧은 문구")));          // 8자 미만
        bad(item("Q1", "질문", OK_SENT.replace("nowon", "no won")));
        bad(item("Q1", "질문", OK_SENT.replace("\"cites\":[{", "\"cites\":[]").replace("\"kind\":\"MEMO\",\"institution_id\":\"no", "")));
    }

    @Test
    public void 같은_질문_번호가_두_번_나오면_거부한다() {
        String one = "{\"preset_id\":\"Q1\",\"question\":\"질문\",\"sentences\":" + OK_SENT + "}";
        bad("{\"version\":1,\"items\":[" + one + "," + one + "]}");
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
        }
        in.close();
        return b.toByteArray();
    }
}
