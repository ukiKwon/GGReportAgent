package com.kbstar.kgi.ggreport.web.db;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 083 제출서류 '공고에서 가져오기'(NEXT 133 2차) DDL 쌍 — 더한 칸 이름 목록(순서 포함)·새 표 칸 이름 목록이 양쪽에 같다(security 12-01 하: INSERT 블록만 보던 짝 시험을 칸 정의까지),
 * 코드 1줄 글자 그대로 같음, 기존 행 불변, 시험 스키마 순서, 번호 겹침 없음. 파일만 읽는다(PrepDocCheckDdlPairTest 방식). 작업 디렉터리는 kgi-ggreport-web/ 여야 한다.
 */
public class PrepDocImportDdlPairTest {

    private static final Path DB = Paths.get("src/main/resources/db");
    private static final String FILE = "083_prep_doc_import.sql";

    private static final List<String> ITEM_ADDED = Arrays.asList(
            "COPIES_TEXT", "FORM_NOTE", "GROUP_NAME", "SRC_ATTACH_ID", "SRC_PAGE", "SRC_LINE", "SRC_RUN_ID");
    private static final List<String> IMPORT_COLS = Arrays.asList(
            "RUN_ID", "BID_CASE_ID", "TRIGGER_CD", "RESULT_CD", "ATTACH_ID", "NOTICE_MAX_ID", "FILES_TRIED", "ADDED_CNT",
            "SKIP_SAME_CNT", "SKIP_LIMIT_CNT", "NOTE_CNT", "RUN_BY", "RUN_AT", "RUN_VERIFIED");
    private static final List<String> SRC_COLS = Arrays.asList(
            "RUN_ID", "SEQ_NO", "ROW_KIND", "SRC_LINE", "SRC_PAGE", "ROLE_CD", "LINE_TEXT", "ITEM_ID");

    private static List<String> lines(String d) throws IOException {
        Path f = DB.resolve(d).resolve(FILE);
        assertTrue(f + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.exists(f));
        return Files.readAllLines(f, StandardCharsets.UTF_8);
    }

    private static String code(String d) throws IOException {
        StringBuilder b = new StringBuilder();
        for (String l : lines(d)) {
            b.append(l.replaceAll("--.*", "")).append('\n');   // 주석 제거
        }
        return b.toString();
    }

    /** ALTER TABLE BID_PREP_DOC_ITEM ADD [COLUMN] [(]이름 — 나온 순서대로. */
    private static List<String> added(String d) throws IOException {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile("ALTER TABLE BID_PREP_DOC_ITEM ADD (?:COLUMN )?\\(?([A-Z_]+)").matcher(code(d));
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    /** CREATE TABLE 표이름 ( … 줄 처음의 ')' 까지 — 칸 이름(줄 첫 낱말)을 나온 순서대로. 키·인덱스·제약 줄은 뺀다. */
    private static List<String> columns(String d, String table) throws IOException {
        Matcher m = Pattern.compile("CREATE TABLE " + table + " \\(\\s*\\n(.*?)\\n\\)", Pattern.DOTALL).matcher(code(d));
        assertTrue(d + " 에 " + table + " 가 없다", m.find());
        List<String> out = new ArrayList<String>();
        for (String l : m.group(1).split("\\n")) {
            String t = l.trim();
            if (t.isEmpty() || t.startsWith("PRIMARY") || t.startsWith("CONSTRAINT") || t.startsWith("INDEX") || t.startsWith("KEY")) {
                continue;
            }
            Matcher c = Pattern.compile("^([A-Z_]+)\\s").matcher(t);
            assertTrue(d + " " + table + " 칸 줄을 읽지 못했다: " + t, c.find());
            out.add(c.group(1));
        }
        return out;
    }

    private static List<String> inserts(String d) throws IOException {
        List<String> out = new ArrayList<String>();
        for (String l : lines(d)) {
            String t = l.trim();
            if (t.startsWith("INSERT INTO COMMON_CODE")) {
                out.add(t);
            }
        }
        return out;
    }

    @Test
    public void ALTER로_더한_항목_칸_일곱_개가_순서까지_양쪽에_같다() throws IOException {
        assertEquals(ITEM_ADDED, added("oracle"));
        assertEquals(ITEM_ADDED, added("mysql"));
    }

    @Test
    public void 가져오기_기록_표의_칸_이름_목록이_양쪽에_같다() throws IOException {
        assertEquals(IMPORT_COLS, columns("oracle", "BID_PREP_DOC_IMPORT"));
        assertEquals(IMPORT_COLS, columns("mysql", "BID_PREP_DOC_IMPORT"));
    }

    @Test
    public void 원문_줄_표의_칸_이름_목록이_양쪽에_같다() throws IOException {
        assertEquals(SRC_COLS, columns("oracle", "BID_PREP_DOC_SRC"));
        assertEquals(SRC_COLS, columns("mysql", "BID_PREP_DOC_SRC"));
    }

    @Test
    public void 만드는_표는_두_개뿐이고_양쪽에_같다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            List<String> tables = new ArrayList<String>();
            Matcher m = Pattern.compile("CREATE TABLE (\\w+)").matcher(code(d));
            while (m.find()) {
                tables.add(m.group(1));
            }
            assertEquals(d, Arrays.asList("BID_PREP_DOC_IMPORT", "BID_PREP_DOC_SRC"), tables);
        }
    }

    @Test
    public void 코드_한_줄이_양쪽에_글자_그대로_같다() throws IOException {
        List<String> o = inserts("oracle");
        assertEquals(1, o.size());
        assertEquals(o, inserts("mysql"));
        assertTrue(o.get(0), o.get(0).contains("'PREP_EVENT', 'DOC_IMPORT'") && o.get(0).contains(", 50, "));
    }

    @Test
    public void 기존_행을_바꾸거나_지우는_문장이_없다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            String c = code(d);
            assertFalse(d + " UPDATE", c.contains("UPDATE "));
            assertFalse(d + " DELETE", c.contains("DELETE "));
            assertFalse(d + " DROP", c.contains("DROP "));
            assertFalse(d + " TRUNCATE", c.contains("TRUNCATE "));
        }
    }

    @Test
    public void 시험_스키마_목록에서_082_다음에_083이_있다() throws IOException {
        String p = new String(Files.readAllBytes(Paths.get("src/test/resources/application.properties")), StandardCharsets.UTF_8);
        int a = p.indexOf("082_it_assignment.sql");
        int b = p.indexOf("083_prep_doc_import.sql");
        assertTrue(a > 0 && b > a);
    }

    @Test
    public void 번호_083으로_시작하는_파일은_양쪽에_하나씩이다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            int n = 0;
            try (java.util.stream.Stream<Path> s = Files.list(DB.resolve(d))) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    if (p.getFileName().toString().startsWith("083_")) {
                        n++;
                    }
                }
            }
            assertEquals(d, 1, n);
        }
    }
}
