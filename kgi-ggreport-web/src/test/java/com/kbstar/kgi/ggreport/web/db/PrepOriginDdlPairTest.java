package com.kbstar.kgi.ggreport.web.db;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 078 제안 준비 건 출처 칸(사용자 12-01 Q-2026-12-01-06) DDL 쌍 — 더한 칸 이름 집합 같음, INSERT 3줄 글자 그대로 같음,
 * 기존 행 불변, 시험 스키마 순서(077 다음), 번호 겹침 없음. 파일만 읽는다. 작업 디렉터리는 kgi-ggreport-web/ 여야 한다.
 */
public class PrepOriginDdlPairTest {

    private static final Path DB = Paths.get("src/main/resources/db");
    private static final String FILE = "078_prep_origin.sql";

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

    /** ADD 뒤의 칸 이름들 — Oracle 은 ALTER 한 문장에 한 칸, MySQL 은 ADD COLUMN 여러 개(ADD KEY 는 제외). */
    private static Set<String> added(String d) throws IOException {
        Set<String> out = new HashSet<String>();
        Matcher m = Pattern.compile("ADD (?:COLUMN )?\\(?\\s*(ORIGIN_[A-Z_]+)").matcher(code(d));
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
    public void 더한_칸_두_개가_양쪽에_같다() throws IOException {
        Set<String> want = new HashSet<String>(Arrays.asList("ORIGIN_CD", "ORIGIN_EMP_NO"));
        assertEquals(want, added("oracle"));
        assertEquals(want, added("mysql"));
    }

    @Test
    public void 기본값은_GOAL이고_NOT_NULL이다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            String c = code(d).replaceAll("\\s+", " ");
            assertTrue(d, c.contains("ORIGIN_CD") && c.contains("DEFAULT 'GOAL'") && c.contains("NOT NULL"));
        }
    }

    @Test
    public void 코드_세_줄이_양쪽에_글자_그대로_같다() throws IOException {
        List<String> o = inserts("oracle");
        assertEquals(3, o.size());
        assertEquals(o, inserts("mysql"));
        assertTrue(o.get(0), o.get(0).contains("'PREP_ORIGIN', 'GOAL'"));
        assertTrue(o.get(1), o.get(1).contains("'PREP_ORIGIN', 'WATCH'"));
        assertTrue(o.get(2), o.get(2).contains("'PREP_EVENT', 'WATCH_TO_GOAL'") && o.get(2).contains(", 31, "));
    }

    @Test
    public void 기존_행을_바꾸거나_지우는_문장이_없다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            String c = code(d);
            assertFalse(d + " UPDATE", c.contains("UPDATE "));
            assertFalse(d + " DELETE", c.contains("DELETE "));
            assertFalse(d + " DROP", c.contains("DROP "));
        }
    }

    @Test
    public void 시험_스키마_목록에서_077_다음에_078이_있다() throws IOException {
        String p = new String(Files.readAllBytes(Paths.get("src/test/resources/application.properties")), StandardCharsets.UTF_8);
        int a = p.indexOf("077_prep_plan_date.sql");
        int b = p.indexOf("078_prep_origin.sql");
        assertTrue(a > 0 && b > a);
    }

    @Test
    public void 번호_078로_시작하는_파일은_양쪽에_하나씩이다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            int n = 0;
            try (java.util.stream.Stream<Path> s = Files.list(DB.resolve(d))) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    if (p.getFileName().toString().startsWith("078_")) {
                        n++;
                    }
                }
            }
            assertEquals(d, 1, n);
        }
    }
}
