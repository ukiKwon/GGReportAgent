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
 * 084 제출서류 미사용(NEXT 133 2차) DDL 쌍 — 더한 칸 이름 목록(순서 포함)이 양쪽에 같고, 코드 2줄이 글자 그대로 같고,
 * 기존 행을 바꾸거나 지우지 않고, 시험 스키마 순서(083 다음 084)와 번호 겹침 없음. 파일만 읽는다(PrepDocImportDdlPairTest 방식).
 * 작업 디렉터리는 kgi-ggreport-web/ 여야 한다.
 */
public class PrepDocUnusedDdlPairTest {

    private static final Path DB = Paths.get("src/main/resources/db");
    private static final String FILE = "084_prep_doc_unused.sql";

    private static final List<String> ITEM_ADDED = Arrays.asList("UNUSED_YN", "UNUSED_BY", "UNUSED_AT", "UNUSED_VERIFIED");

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

    private static List<String> added(String d) throws IOException {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile("ALTER TABLE BID_PREP_DOC_ITEM ADD (?:COLUMN )?\\(?([A-Z_]+)").matcher(code(d));
        while (m.find()) {
            out.add(m.group(1));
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
    public void ALTER로_더한_항목_칸_네_개가_순서까지_양쪽에_같다() throws IOException {
        assertEquals(ITEM_ADDED, added("oracle"));
        assertEquals(ITEM_ADDED, added("mysql"));
    }

    @Test
    public void 코드_두_줄이_양쪽에_글자_그대로_같다() throws IOException {
        List<String> o = inserts("oracle");
        assertEquals(2, o.size());
        assertEquals(o, inserts("mysql"));
        assertTrue(o.get(0), o.get(0).contains("'PREP_EVENT', 'DOC_UNUSE'") && o.get(0).contains(", 51, "));
        assertTrue(o.get(1), o.get(1).contains("'PREP_EVENT', 'DOC_RESTORE'") && o.get(1).contains(", 52, "));
    }

    @Test
    public void 새_표를_만들거나_기존_행을_바꾸거나_지우는_문장이_없다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            String c = code(d);
            assertFalse(d + " CREATE", c.contains("CREATE "));
            assertFalse(d + " UPDATE", c.contains("UPDATE "));
            assertFalse(d + " DELETE", c.contains("DELETE "));
            assertFalse(d + " DROP", c.contains("DROP "));
            assertFalse(d + " TRUNCATE", c.contains("TRUNCATE "));
        }
    }

    @Test
    public void 시험_스키마_목록에서_083_다음에_084가_있다() throws IOException {
        String p = new String(Files.readAllBytes(Paths.get("src/test/resources/application.properties")), StandardCharsets.UTF_8);
        int a = p.indexOf("083_prep_doc_import.sql");
        int b = p.indexOf("084_prep_doc_unused.sql");
        assertTrue(a > 0 && b > a);
    }

    @Test
    public void 번호_084로_시작하는_파일은_양쪽에_하나씩이다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            int n = 0;
            try (java.util.stream.Stream<Path> s = Files.list(DB.resolve(d))) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    if (p.getFileName().toString().startsWith("084_")) {
                        n++;
                    }
                }
            }
            assertEquals(d, 1, n);
        }
    }
}
