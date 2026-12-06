package com.kbstar.kgi.ggreport.web.db;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * NEXT 140 C3'-2 G23(security F2) — INST_BID_TARGET 은 INSERT 전용이다. 승인 반영의 신선도 검사(PrepOriginService.requireFreshTargets)는
 * "행 수가 같으면 일관 읽기 스냅샷이 최신"이라는 전제 위에 있다. 이 표에 UPDATE·DELETE 가 하나라도 생기면 그 검사가 조용히 무력해진다.
 * 스프링 컨텍스트 없이 매퍼 XML 만 읽는다(PrepOriginGuardTest 와 같은 방식). db/ 이관 SQL 은 대상이 아니다.
 */
public class InstBidTargetInsertOnlyTest {

    private static final Path MAPPER = Paths.get("src/main/resources/mapper");

    /** \b 뒤가 밑줄이면 단어 문자라 INST_BID_TARGET_REQ·INST_BID_TARGET_REQ_ITEM 은 걸리지 않는다. */
    private static final Pattern UPDATE = Pattern.compile("\\bUPDATE\\s+INST_BID_TARGET\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELETE = Pattern.compile("\\bDELETE\\s+FROM\\s+INST_BID_TARGET\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern INSERT = Pattern.compile("\\bINSERT\\s+INTO\\s+INST_BID_TARGET\\b", Pattern.CASE_INSENSITIVE);

    private static final String WHY = "INST_BID_TARGET은 INSERT 전용 — requireFreshTargets(140 C3'-2 K5)의 전제. "
            + "UPDATE를 넣으려면 신선도 검사를 REV 최댓값 비교 등으로 바꿔야 한다";

    private static String xml(Path f) throws IOException {
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8).replaceAll("(?s)<!--.*?-->", "");   // 주석 속 예시는 세지 않는다
    }

    private static int count(Pattern p, String s) {
        Matcher m = p.matcher(s);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    @Test
    public void 매퍼에_INST_BID_TARGET_UPDATE_DELETE가_없고_INSERT는_BidTargetMapper_한_곳이다() throws IOException {
        assertTrue(MAPPER + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.isDirectory(MAPPER));
        List<Path> files = new ArrayList<Path>();
        try (java.util.stream.Stream<Path> s = Files.walk(MAPPER)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (p.getFileName().toString().endsWith(".xml")) {
                    files.add(p);
                }
            }
        }
        assertTrue("매퍼 XML 을 찾지 못했다", !files.isEmpty());
        List<String> writers = new ArrayList<String>();
        int inserts = 0;
        for (Path f : files) {
            String body = xml(f);
            String name = f.getFileName().toString();
            assertEquals(WHY + " — UPDATE 발견: " + name, 0, count(UPDATE, body));
            assertEquals(WHY + " — DELETE 발견: " + name, 0, count(DELETE, body));
            int n = count(INSERT, body);
            if (n > 0) {
                writers.add(name + "x" + n);
                inserts += n;
            }
        }
        assertEquals(WHY + " — INSERT 는 BidTargetMapper.xml 한 곳이어야 한다: " + writers, 1, inserts);
        assertEquals(WHY + " — INSERT 위치: " + writers, "[BidTargetMapper.xmlx1]", writers.toString());
    }

    /** G22 — 건 출처(ORIGIN_CD)를 바꾸는 UPDATE 는 PrepMapper.promoteOrigin(WATCH→GOAL 한 방향) 하나뿐. SET 절만 본다(WHERE 의 ORIGIN_CD 조건은 제외). */
    private static final Pattern UPDATE_BLOCK = Pattern.compile("(?is)<update\\b[^>]*>(.*?)</update>");
    private static final Pattern SET_ORIGIN = Pattern.compile("(?i)\\bORIGIN_CD\\s*=");

    @Test
    public void G22_매퍼에서_ORIGIN_CD를_SET하는_UPDATE는_promoteOrigin_하나뿐() throws IOException {
        assertTrue(MAPPER + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.isDirectory(MAPPER));
        List<String> setters = new ArrayList<String>();
        try (java.util.stream.Stream<Path> s = Files.walk(MAPPER)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (!p.getFileName().toString().endsWith(".xml")) {
                    continue;
                }
                Matcher m = UPDATE_BLOCK.matcher(xml(p));
                while (m.find()) {
                    String sql = m.group(1);
                    int w = sql.toUpperCase(java.util.Locale.ROOT).indexOf("WHERE");
                    String setPart = w < 0 ? sql : sql.substring(0, w);
                    if (SET_ORIGIN.matcher(setPart).find()) {
                        setters.add(p.getFileName().toString() + ":" + (setPart.contains("BID_PREP") ? "BID_PREP" : "?")
                                + (sql.contains("'WATCH'") && setPart.contains("'GOAL'") ? ":WATCH->GOAL" : ":other"));
                    }
                }
            }
        }
        assertEquals("ORIGIN_CD 를 SET 하는 UPDATE 는 PrepMapper.xml 의 promoteOrigin(WATCH→GOAL) 하나뿐이어야 한다: " + setters,
                "[PrepMapper.xml:BID_PREP:WATCH->GOAL]", setters.toString());
    }
}
