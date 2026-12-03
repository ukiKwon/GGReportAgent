package com.kbstar.kgi.ggreport.web.db;

import org.junit.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.file.DirectoryStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 이미 적용된 DB 마이그레이션 SQL 이 바뀌지 않았는지 지킨다.
 * src/test/resources/db-checksums/{mysql,oracle}.sha256 에 적힌 파일마다
 * (UTF-8 로 읽어 CRLF→LF 로 바꾼 뒤) sha256 이 같아야 한다 — tools/db/apply-mysql.mjs 의 checksum() 과 같은 방식.
 * 목록의 가장 큰 번호보다 큰 새 NNN 파일은 검사하지 않는다(새 파일·다른 작업 보호).
 * 가장 큰 번호 이하인데 목록에 없는 파일(목록 갱신 누락)과 같은 폴더 안 번호 중복은 실패로 본다.
 */
public class MigrationChecksumTest {
    private static final Path DB = Paths.get("src/main/resources/db");
    private static final Path LISTS = Paths.get("src/test/resources/db-checksums");
    /** apply-mysql.mjs FILE_RE 와 같은 규칙 */
    private static final Pattern FILE_RE = Pattern.compile("^(\\d{3})_([A-Za-z0-9_]+)\\.sql$");

    static String checksum(byte[] raw) throws NoSuchAlgorithmException {
        String text = new String(raw, StandardCharsets.UTF_8).replace("\r\n", "\n");
        byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    private static void check(String dialect) throws IOException, NoSuchAlgorithmException {
        Path list = LISTS.resolve(dialect + ".sha256");
        assertTrue(list + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.exists(list));
        List<String> problems = new ArrayList<String>();
        int entries = 0;
        Set<String> listed = new HashSet<String>();
        String maxListed = null;
        for (String line : Files.readAllLines(list, StandardCharsets.UTF_8)) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            String[] parts = t.split("\\s+", 2);
            if (parts.length != 2) {
                problems.add(list + " 형식 오류(\"<sha256>  <파일명>\" 이어야 함): " + t);
                continue;
            }
            entries++;
            String expected = parts[0].toLowerCase();
            String name = parts[1].trim();
            if (name.startsWith("*")) name = name.substring(1); // sha256sum 바이너리 표시
            listed.add(name);
            Matcher lm = FILE_RE.matcher(name);
            if (lm.matches() && (maxListed == null || lm.group(1).compareTo(maxListed) > 0)) maxListed = lm.group(1);
            Path f = DB.resolve(dialect).resolve(name);
            if (!Files.exists(f)) {
                problems.add(dialect + "/" + name + " 이 목록에 있으나 파일이 없다 — 이미 적용된 SQL 은 지우거나 이름을 바꾸지 않는다.");
                continue;
            }
            String actual = checksum(Files.readAllBytes(f));
            if (!actual.equals(expected)) {
                problems.add(dialect + "/" + name + " 은 이미 적용된 SQL입니다 — 고치지 말고 새 번호 파일로 추가하세요"
                        + "(apply-mysql이 체크섬 불일치로 멈춤). 의도된 수정이면 DB 기록 정리(apply-mysql --repair-checksum) 후"
                        + " 이 목록 해시를 갱신. (목록 " + expected + ", 현재 " + actual + ")");
            }
        }
        assertTrue(list + " 에 해시 줄이 없다", entries > 0);

        // 폴더 쪽 대조: 번호 중복(전체), 가장 큰 목록 번호 이하인데 목록에 없는 파일(목록 갱신 누락)
        Map<String, String> byVersion = new TreeMap<String, String>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(DB.resolve(dialect))) {
            for (Path p : ds) {
                if (!Files.isRegularFile(p)) continue;
                String fn = p.getFileName().toString();
                Matcher m = FILE_RE.matcher(fn);
                if (!m.matches()) continue;
                String ver = m.group(1);
                String prev = byVersion.get(ver);
                if (prev != null) {
                    String a = prev.compareTo(fn) < 0 ? prev : fn, b = prev.compareTo(fn) < 0 ? fn : prev;
                    problems.add(dialect + "/ 번호 " + ver + " 이 중복입니다: " + a + ", " + b + " — 번호는 파일 하나에만 쓴다(apply-mysql 이 멈춤).");
                } else {
                    byVersion.put(ver, fn);
                }
                if (maxListed != null && ver.compareTo(maxListed) <= 0 && !listed.contains(fn)) {
                    problems.add(dialect + "/" + fn + " 이 해시 목록에 없습니다 — 커밋할 때 db-checksums/" + dialect + ".sha256 에 한 줄 추가");
                }
            }
        }

        if (!problems.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String p : problems) sb.append("\n - ").append(p);
            fail(dialect + " 마이그레이션 체크섬 불일치 " + problems.size() + "건:" + sb);
        }
    }

    @Test
    public void mysql_적용된_마이그레이션은_바뀌지_않았다() throws Exception {
        check("mysql");
    }

    @Test
    public void oracle_적용된_마이그레이션은_바뀌지_않았다() throws Exception {
        check("oracle");
    }

    @Test
    public void 체크섬은_CRLF와_LF를_같게_본다() throws Exception {
        String lf = checksum("a\nb\n".getBytes(StandardCharsets.UTF_8));
        String crlf = checksum("a\r\nb\r\n".getBytes(StandardCharsets.UTF_8));
        assertTrue("CRLF→LF 정규화", lf.equals(crlf));
    }
}
