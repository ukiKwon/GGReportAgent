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
 * 069 BID_PREP_DOC_ITEM · 070 BID_PREP_DOC_LINK · 071 코드(NEXT 133) DDL 쌍 — 표 이름·열 이름 집합 같음, 외래키 없음, 코드 8줄 같음, 시험 스키마 목록에 번호순.
 * 파일만 읽는다(PrepBoardDdlPairTest 방식). 작업 디렉터리는 kgi-ggreport-web/ 여야 한다.
 */
public class PrepDocDdlPairTest {

    private static final Path DB = Paths.get("src/main/resources/db");
    private static final String ITEM = "069_prep_doc_item.sql";
    private static final String LINK = "070_prep_doc_link.sql";
    private static final String CODES = "071_prep_doc_codes.sql";

    private static List<String> lines(String d, String file) throws IOException {
        Path f = DB.resolve(d).resolve(file);
        assertTrue(f + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.exists(f));
        return Files.readAllLines(f, StandardCharsets.UTF_8);
    }

    private static String code(String d, String file) throws IOException {
        StringBuilder b = new StringBuilder();
        for (String l : lines(d, file)) {
            b.append(l.replaceAll("--.*", "")).append('\n');   // 주석 제거
        }
        return b.toString();
    }

    private static Set<String> columns(String d, String file, String table) throws IOException {
        Set<String> out = new HashSet<String>();
        Set<String> skip = new HashSet<String>(Arrays.asList("PRIMARY", "KEY", "CONSTRAINT", "UNIQUE", "INDEX", "FOREIGN", "CHECK"));
        Pattern word = Pattern.compile("^([A-Z][A-Z0-9_]*)\\b.*");
        boolean in = false;
        for (String raw : lines(d, file)) {
            String line = raw.trim();
            if (line.startsWith("CREATE TABLE " + table + " (")) { in = true; continue; }
            if (!in) continue;
            if (line.startsWith(")")) break;
            Matcher m = word.matcher(line);
            if (m.matches() && !skip.contains(m.group(1))) out.add(m.group(1));
        }
        return out;
    }

    private static Set<String> tables(String d, String file) throws IOException {
        Set<String> out = new HashSet<String>();
        Matcher m = Pattern.compile("CREATE TABLE ([A-Z0-9_]+)").matcher(code(d, file));
        while (m.find()) out.add(m.group(1));
        return out;
    }

    @Test
    public void 항목_표_BID_PREP_DOC_ITEM의_열_19개_이름이_양쪽에_같다() throws IOException {
        assertEquals(new HashSet<String>(Arrays.asList("BID_PREP_DOC_ITEM")), tables("oracle", ITEM));
        assertEquals(tables("oracle", ITEM), tables("mysql", ITEM));
        Set<String> o = columns("oracle", ITEM, "BID_PREP_DOC_ITEM");
        assertEquals(19, o.size());
        assertEquals(o, columns("mysql", ITEM, "BID_PREP_DOC_ITEM"));
        for (String c : new String[]{"ITEM_ID", "BID_CASE_ID", "SORT_NO", "DOC_NAME", "KIND_CD", "VALID_YN", "REV_NO", "DELETED_BY", "DELETED_AT"}) {
            assertTrue(c, o.contains(c));
        }
    }

    @Test
    public void 짝_표_BID_PREP_DOC_LINK의_열_10개_이름이_양쪽에_같다() throws IOException {
        assertEquals(new HashSet<String>(Arrays.asList("BID_PREP_DOC_LINK")), tables("oracle", LINK));
        assertEquals(tables("oracle", LINK), tables("mysql", LINK));
        Set<String> o = columns("oracle", LINK, "BID_PREP_DOC_LINK");
        assertEquals(10, o.size());
        assertEquals(o, columns("mysql", LINK, "BID_PREP_DOC_LINK"));
        for (String c : new String[]{"LINK_ID", "BID_CASE_ID", "ITEM_ID", "ATTACH_ID", "VALID_YN", "UNLINKED_BY", "UNLINKED_AT"}) {
            assertTrue(c, o.contains(c));
        }
    }

    @Test
    public void 외래키가_없고_MySQL은_utf8mb4다() throws IOException {
        for (String f : new String[]{ITEM, LINK}) {
            assertFalse(f, code("oracle", f).contains("FOREIGN KEY"));
            assertFalse(f, code("mysql", f).contains("FOREIGN KEY"));
            assertTrue(f, code("mysql", f).contains("utf8mb4"));
        }
    }

    private static List<String> inserts(String d) throws IOException {
        List<String> out = new ArrayList<String>();
        for (String l : lines(d, CODES)) {
            String t = l.trim();
            if (t.startsWith("INSERT INTO COMMON_CODE")) out.add(t);
        }
        return out;
    }

    @Test
    public void 코드_071의_8줄이_양쪽에_같고_이벤트_5개_종류_3개다() throws IOException {
        List<String> o = inserts("oracle");
        assertEquals(8, o.size());
        assertEquals(o, inserts("mysql"));
        for (String c : new String[]{"DOC_ADD", "DOC_EDIT", "DOC_DEL", "DOC_LINK", "DOC_UNLINK"}) {
            assertTrue(c, code("oracle", CODES).contains("('PREP_EVENT', '" + c + "',"));
        }
        for (String c : new String[]{"REQ", "OPT", "NA"}) {
            assertTrue(c, code("oracle", CODES).contains("('PREP_DOC_KIND', '" + c + "',"));
        }
    }

    @Test
    public void 시험_스키마_목록에_068_다음으로_069_070_071이_번호순으로_있다() throws IOException {
        String p = new String(Files.readAllBytes(Paths.get("src/test/resources/application.properties")), StandardCharsets.UTF_8);
        int a = p.indexOf("classpath:db/oracle/069_prep_doc_item.sql");
        int b = p.indexOf("classpath:db/oracle/070_prep_doc_link.sql");
        int c = p.indexOf("classpath:db/oracle/071_prep_doc_codes.sql");
        assertTrue(a > 0 && b > a && c > b);
    }
}
