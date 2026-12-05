package com.kbstar.kgi.ggreport.web.db;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 091 위원회 승인안(사용자 12-05) DDL 쌍 — 표 3개의 칸 이름이 양쪽에 같고, 외래키·행 변경·IDENTITY 가 없고,
 * 시험 스키마 순서(087 다음 091)와 번호 겹침 없음. 파일만 읽는다(PrepStageFactDateDdlPairTest 방식). 작업 디렉터리는 kgi-ggreport-web/ 여야 한다.
 */
public class PrepCmtSheetDdlPairTest {

    private static final Path DB = Paths.get("src/main/resources/db");
    private static final String FILE = "091_prep_cmt_sheet.sql";
    private static final List<String> TABLES = Arrays.asList("BID_PREP_CMT_SET", "BID_PREP_CMT_ROW", "BID_PREP_CMT_MEMO");

    private static String code(String d) throws IOException {
        Path f = DB.resolve(d).resolve(FILE);
        assertTrue(f + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.exists(f));
        StringBuilder b = new StringBuilder();
        for (String l : Files.readAllLines(f, StandardCharsets.UTF_8)) {
            b.append(l.replaceAll("--.*", "")).append('\n');   // 주석 제거
        }
        return b.toString();
    }

    private static Map<String, List<String>> columns(String d) throws IOException {
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        Matcher m = Pattern.compile("CREATE TABLE (\\w+) \\((.*?)\\n\\)", Pattern.DOTALL).matcher(code(d));
        while (m.find()) {
            List<String> cols = new ArrayList<String>();
            for (String line : m.group(2).split("\\n")) {
                String t = line.trim();
                if (t.isEmpty()) { continue; }
                String first = t.split("\\s+")[0];
                if (first.equals("CONSTRAINT") || first.equals("PRIMARY") || first.equals("KEY") || first.equals("INDEX")) { continue; }
                cols.add(first);
            }
            out.put(m.group(1), cols);
        }
        return out;
    }

    @Test
    public void 표_셋의_칸_이름이_양쪽에_같다() throws IOException {
        Map<String, List<String>> o = columns("oracle");
        Map<String, List<String>> y = columns("mysql");
        assertEquals(TABLES, new ArrayList<String>(o.keySet()));
        assertEquals(TABLES, new ArrayList<String>(y.keySet()));
        for (String t : TABLES) {
            assertEquals(t, o.get(t), y.get(t));
            assertTrue(t, o.get(t).size() > 3);
        }
    }

    @Test
    public void 외래키_행_변경_자동_번호가_없다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            String c = code(d);
            for (String bad : new String[]{"FOREIGN", "UPDATE ", "DELETE ", "DROP ", "INSERT ", "IDENTITY", "AUTO_INCREMENT"}) {
                assertFalse(d + " " + bad, c.contains(bad));
            }
        }
    }

    @Test
    public void 시험_스키마_목록에서_087_다음에_091이_있다() throws IOException {
        String p = new String(Files.readAllBytes(Paths.get("src/test/resources/application.properties")), StandardCharsets.UTF_8);
        int a = p.indexOf("087_prep_stage_fact_date.sql");
        int b = p.indexOf("091_prep_cmt_sheet.sql");
        assertTrue(a > 0 && b > a);
    }

    @Test
    public void 번호_091로_시작하는_파일은_양쪽에_하나씩이다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            int n = 0;
            try (java.util.stream.Stream<Path> s = Files.list(DB.resolve(d))) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    if (p.getFileName().toString().startsWith("091_")) {
                        n++;
                    }
                }
            }
            assertEquals(d, 1, n);
        }
    }
}
