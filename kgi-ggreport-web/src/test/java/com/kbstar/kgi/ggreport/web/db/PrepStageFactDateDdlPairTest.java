package com.kbstar.kgi.ggreport.web.db;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 087 BID_PREP_STAGE.FACT_DATE(NEXT 145 금리 승인일) DDL 쌍 — 양쪽 모두 BID_PREP_STAGE 에 FACT_DATE 한 칸을 NULL 허용으로 더한다(NOT NULL·DEFAULT 없음),
 * 외래키·CHECK·DROP·UPDATE·DELETE 없음, 시험 스키마 목록에서 079 뒤, 번호 087 파일은 양쪽에 하나씩. 파일만 읽는다. 작업 디렉터리는 kgi-ggreport-web/ 여야 한다.
 * 079 파일과 PrepStageDdlPairTest(079 CREATE 의 18칸)는 건드리지 않는다.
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

    @Test
    public void FACT_DATE_한_칸을_NULL_허용으로_양쪽에_더한다() throws IOException {
        assertTrue(code("oracle").contains("ALTER TABLE BID_PREP_STAGE ADD (FACT_DATE VARCHAR2(10 CHAR));"));
        assertTrue(code("mysql").contains("ALTER TABLE BID_PREP_STAGE ADD COLUMN FACT_DATE VARCHAR(10) NULL;"));
        for (String d : new String[]{"oracle", "mysql"}) {
            String c = code(d);
            assertEquals(d, 1, c.split("ALTER TABLE", -1).length - 1);
            assertFalse(d + " NOT NULL", c.contains("NOT NULL"));
            assertFalse(d + " DEFAULT", c.contains("DEFAULT"));
        }
    }

    @Test
    public void 방언_규칙을_지킨다_외래키_CHECK_고치거나_지우는_문장_없음() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            String c = code(d);
            assertFalse(d + " FOREIGN KEY", c.contains("FOREIGN KEY"));
            assertFalse(d + " CHECK", c.contains("CHECK ("));
            assertFalse(d + " UPDATE", c.contains("UPDATE "));
            assertFalse(d + " DELETE", c.contains("DELETE "));
            assertFalse(d + " DROP", c.contains("DROP "));
        }
        assertTrue(code("mysql").contains("SET NAMES utf8mb4;"));
    }

    @Test
    public void 시험_스키마_목록에서_079_다음에_087이_있다() throws IOException {
        String p = new String(Files.readAllBytes(Paths.get("src/test/resources/application.properties")), StandardCharsets.UTF_8);
        int a = p.indexOf("079_prep_stage_hold.sql");
        int b = p.indexOf("087_prep_stage_fact_date.sql");
        assertTrue(a > 0 && b > a);
    }

    @Test
    public void 번호_087로_시작하는_파일은_양쪽에_하나씩이다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            int n = 0;
            try (java.util.stream.Stream<Path> s = Files.list(DB.resolve(d))) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    if (p.getFileName().toString().startsWith("087_")) { n++; }
                }
            }
            assertEquals(d, 1, n);
        }
    }
}
