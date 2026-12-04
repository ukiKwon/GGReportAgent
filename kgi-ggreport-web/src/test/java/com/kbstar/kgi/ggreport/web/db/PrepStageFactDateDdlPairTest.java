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
 * 087 제시 금리 승인일(NEXT 145 3b) DDL 쌍 — 더한 칸 이름이 양쪽에 같고, 새 표·기존 행 변경·NOT NULL·외래키가 없고,
 * 시험 스키마 순서(079·084 다음 087)와 번호 겹침 없음. 파일만 읽는다(PrepDocUnusedDdlPairTest 방식). 작업 디렉터리는 kgi-ggreport-web/ 여야 한다.
 */
public class PrepStageFactDateDdlPairTest {

    private static final Path DB = Paths.get("src/main/resources/db");
    private static final String FILE = "087_prep_stage_fact_date.sql";

    private static String code(String d) throws IOException {
        Path f = DB.resolve(d).resolve(FILE);
        assertTrue(f + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.exists(f));
        StringBuilder b = new StringBuilder();
        for (String l : Files.readAllLines(f, StandardCharsets.UTF_8)) {
            b.append(l.replaceAll("--.*", "")).append('\n');   // 주석 제거
        }
        return b.toString();
    }

    private static List<String> added(String d) throws IOException {
        List<String> out = new ArrayList<String>();
        Matcher m = Pattern.compile("ALTER TABLE BID_PREP_STAGE ADD (?:COLUMN )?\\(?([A-Z_]+)").matcher(code(d));
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    @Test
    public void ALTER로_더한_칸은_FACT_DATE_하나이고_양쪽에_같다() throws IOException {
        assertEquals(Arrays.asList("FACT_DATE"), added("oracle"));
        assertEquals(Arrays.asList("FACT_DATE"), added("mysql"));
    }

    @Test
    public void 새_표_행_변경_NOT_NULL_외래키가_없다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            String c = code(d);
            for (String bad : new String[]{"NOT NULL", "CREATE ", "UPDATE ", "DELETE ", "DROP ", "INSERT ", "FOREIGN"}) {
                assertFalse(d + " " + bad, c.contains(bad));
            }
        }
    }

    @Test
    public void 시험_스키마_목록에서_079_084_다음에_087이_있다() throws IOException {
        String p = new String(Files.readAllBytes(Paths.get("src/test/resources/application.properties")), StandardCharsets.UTF_8);
        int a = p.indexOf("079_prep_stage_hold.sql");
        int b = p.indexOf("084_prep_doc_unused.sql");
        int c = p.indexOf("087_prep_stage_fact_date.sql");
        assertTrue(a > 0 && b > a && c > b);
    }

    @Test
    public void 번호_087로_시작하는_파일은_양쪽에_하나씩이다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            int n = 0;
            try (java.util.stream.Stream<Path> s = Files.list(DB.resolve(d))) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    if (p.getFileName().toString().startsWith("087_")) {
                        n++;
                    }
                }
            }
            assertEquals(d, 1, n);
        }
    }
}
