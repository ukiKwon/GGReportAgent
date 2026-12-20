package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 12-20 PT 담당자 경계(security F2) — BID_PT_OWNER 표는 표시 전용이라 권한 판정이 읽지 못해야 한다.
 * ① 소스에서 표 이름 문자열은 PtOwnerMapper.xml(과 db 마이그레이션 SQL)에만 ② PtOwnerMapper 를 주입받는 클래스는 PtOwnerService·PrepService·ExecHomeService 셋뿐.
 * 순수 JUnit(Spring 없음). 후보 기본 조건(baseEligible)의 단위 확인도 함께 한다.
 */
public class PtOwnerBoundaryTest {

    private static final Path MAIN = Paths.get("src/main");
    private static final Set<String> MAPPER_USERS = new HashSet<String>(java.util.Arrays.asList(
            "PtOwnerService.java", "PrepService.java", "ExecHomeService.java"));

    private static List<Path> files() throws IOException {
        try (Stream<Path> s = Files.walk(MAIN)) {
            return s.filter(Files::isRegularFile).collect(Collectors.toList());
        }
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    public void 표_이름은_매퍼_XML과_마이그레이션_SQL에만_있다() throws IOException {
        List<String> bad = new ArrayList<String>();
        for (Path p : files()) {
            String n = p.getFileName().toString();
            if (n.equals("PtOwnerMapper.xml") || n.equals("122_pt_owner.sql")) { continue; }
            if (!(n.endsWith(".java") || n.endsWith(".xml") || n.endsWith(".sql") || n.endsWith(".properties"))) { continue; }
            if (read(p).contains("BID_PT_OWNER")) { bad.add(p.toString()); }
        }
        assertTrue("BID_PT_OWNER 가 허용 밖 파일에 있다: " + bad, bad.isEmpty());
    }

    @Test
    public void PtOwnerMapper_는_세_서비스만_주입받는다() throws IOException {
        List<String> users = new ArrayList<String>();
        for (Path p : files()) {
            String n = p.getFileName().toString();
            if (!n.endsWith(".java") || n.equals("PtOwnerMapper.java")) { continue; }
            if (read(p).contains("PtOwnerMapper")) { users.add(n); }
        }
        assertEquals(users.toString(), MAPPER_USERS, new HashSet<String>(users));
    }

    private static SysUser user(String role, String status) {
        SysUser u = new SysUser();
        u.setEmpNo("1234567");
        u.setRole(role);
        u.setStatus(status);
        return u;
    }

    @Test
    public void 후보_기본_조건은_영업팀_영업팀장_전산_디자이너의_ACTIVE_비임원만() {
        assertTrue(PtOwnerService.baseEligible(user("영업팀", "ACTIVE"), false));
        assertTrue(PtOwnerService.baseEligible(user("영업팀장", "ACTIVE"), false));
        assertTrue(PtOwnerService.baseEligible(user("전산팀", "ACTIVE"), false));
        assertTrue(PtOwnerService.baseEligible(user("디자이너", "ACTIVE"), false));
        assertFalse(PtOwnerService.baseEligible(user("영업팀", "LOCKED"), false));
        assertFalse(PtOwnerService.baseEligible(user("영업팀", "RETIRED"), false));
        assertFalse(PtOwnerService.baseEligible(user("임원", "ACTIVE"), false));
        assertFalse(PtOwnerService.baseEligible(user("영업부장", "ACTIVE"), false));
        assertFalse(PtOwnerService.baseEligible(null, false));
        SysUser itHead = user("전산팀장", "ACTIVE");
        itHead.setApprovalGrade("DEPT_HEAD");
        itHead.setPositionTitle("부장");
        assertFalse("전산 부장은 제외", PtOwnerService.baseEligible(itHead, false));
        SysUser itLead = user("전산팀장", "ACTIVE");
        itLead.setApprovalGrade("TEAM_LEAD");
        itLead.setPositionTitle("과장");
        assertTrue("전산팀장(부장 아님)은 후보", PtOwnerService.baseEligible(itLead, false));
        SysUser master = user("전산팀", "ACTIVE");
        master.setEmpNo("8203417");
        java.util.Set<String> ex = new HashSet<String>(java.util.Arrays.asList("8203417"));
        assertFalse("제외 사번은 후보 아님", PtOwnerService.baseEligible(master, false, ex));
        assertTrue("제외 목록이 비면 후보", PtOwnerService.baseEligible(master, false));
    }
}
