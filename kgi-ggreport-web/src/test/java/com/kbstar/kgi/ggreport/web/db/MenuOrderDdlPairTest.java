package com.kbstar.kgi.ggreport.web.db;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
 * 074 MENU_ORDER_HEAD · MENU_ORDER(사이드바 메뉴 순서) DDL 쌍 — 표 이름·열 이름 집합 같음, 외래키 없음, MySQL utf8mb4, 시험 스키마 목록에 072 다음.
 * 파일만 읽는다(PrepDocDdlPairTest 방식). 작업 디렉터리는 kgi-ggreport-web/ 여야 한다.
 */
public class MenuOrderDdlPairTest {

    private static final Path DB = Paths.get("src/main/resources/db");
    private static final String F = "074_menu_order.sql";

    private static List<String> lines(String d) throws IOException {
        Path f = DB.resolve(d).resolve(F);
        assertTrue(f + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.exists(f));
        return Files.readAllLines(f, StandardCharsets.UTF_8);
    }

    private static String code(String d) throws IOException {
        StringBuilder b = new StringBuilder();
        for (String l : lines(d)) {
            b.append(l.replaceAll("--.*", "")).append('\n');
        }
        return b.toString();
    }

    private static Set<String> columns(String d, String table) throws IOException {
        Set<String> out = new HashSet<String>();
        Set<String> skip = new HashSet<String>(Arrays.asList("PRIMARY", "KEY", "CONSTRAINT", "UNIQUE", "INDEX", "FOREIGN", "CHECK"));
        Pattern word = Pattern.compile("^([A-Z][A-Z0-9_]*)\\b.*");
        boolean in = false;
        for (String raw : lines(d)) {
            String line = raw.trim();
            if (line.startsWith("CREATE TABLE " + table + " (")) { in = true; continue; }
            if (!in) continue;
            if (line.startsWith(")")) break;
            Matcher m = word.matcher(line);
            if (m.matches() && !skip.contains(m.group(1))) out.add(m.group(1));
        }
        return out;
    }

    private static Set<String> tables(String d) throws IOException {
        Set<String> out = new HashSet<String>();
        Matcher m = Pattern.compile("CREATE TABLE ([A-Z0-9_]+)").matcher(code(d));
        while (m.find()) out.add(m.group(1));
        return out;
    }

    @Test
    public void 표_두_개의_이름과_열_이름이_양쪽에_같다() throws IOException {
        Set<String> want = new HashSet<String>(Arrays.asList("MENU_ORDER", "MENU_ORDER_HEAD"));
        assertEquals(want, tables("oracle"));
        assertEquals(want, tables("mysql"));
        Set<String> item = columns("oracle", "MENU_ORDER");
        assertEquals(new HashSet<String>(Arrays.asList("GROUP_ID", "ITEM_ID", "SORT_NO")), item);
        assertEquals(item, columns("mysql", "MENU_ORDER"));
        Set<String> head = columns("oracle", "MENU_ORDER_HEAD");
        assertEquals(new HashSet<String>(Arrays.asList("GROUP_ID", "REV", "UPDATED_AT", "UPDATED_BY")), head);
        assertEquals(head, columns("mysql", "MENU_ORDER_HEAD"));
    }

    @Test
    public void 외래키가_없고_MySQL은_utf8mb4다_Oracle은_11g에_없는_문법을_안_쓴다() throws IOException {
        for (String d : new String[]{"oracle", "mysql"}) {
            String c = code(d);
            assertFalse(d, c.contains("FOREIGN KEY"));
            assertFalse(d, c.contains("REFERENCES"));
            assertFalse(d, c.contains("IDENTITY"));
            assertFalse(d, c.contains("MERGE"));
        }
        assertTrue(code("mysql").contains("utf8mb4"));
    }

    @Test
    public void 시험_스키마_목록에_072_다음으로_074가_있다() throws IOException {
        String p = new String(Files.readAllBytes(Paths.get("src/test/resources/application.properties")), StandardCharsets.UTF_8);
        int a = p.indexOf("classpath:db/oracle/072_target_tag_four.sql");
        int b = p.indexOf("classpath:db/oracle/074_menu_order.sql");
        assertTrue(a > 0 && b > a);
    }
}
