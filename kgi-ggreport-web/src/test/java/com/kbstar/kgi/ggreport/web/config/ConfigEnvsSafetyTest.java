package com.kbstar.kgi.ggreport.web.config;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.junit.Assert.*;

/** NEXT 140 — 시연 '결재 건너뛰기'가 운영·검증·개발·로컬 설정 사본에서 켜지지 않게 고정(out-local 만 켬). 코드 기본값도 꺼짐. */
public class ConfigEnvsSafetyTest {
    private static final String KEY = "ggreport.bid-target.approval-skip.enabled";

    @Test public void 데이터소스_가드_네_경우() {
        assertFalse("꺼짐", BidTargetSettings.forbidden(false, "java:/jdbc/x", "jdbc:oracle:thin:@h:1521/s"));
        assertFalse("켬+MySQL", BidTargetSettings.forbidden(true, "", "jdbc:mysql://localhost:3306/db"));
        assertFalse("켬+값 없음", BidTargetSettings.forbidden(true, null, null));
        assertTrue("켬+JNDI", BidTargetSettings.forbidden(true, "java:/jdbc/x", ""));
        assertTrue("켬+Oracle", BidTargetSettings.forbidden(true, "", "jdbc:oracle:thin:@h:1521/s"));
    }

    @Test public void 가드는_기동을_거부하고_메시지에_값을_싣지_않는다() {
        BidTargetSettings s = new BidTargetSettings(true, true, "01-01");
        s.setApprovalSkip(true);
        org.springframework.test.util.ReflectionTestUtils.setField(s, "datasourceUrl", "jdbc:oracle:thin:@secret-host:1521/svc");
        try { s.warnIfApprovalSkip(); fail("기동 거부여야 한다"); }
        catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("ggreport.bid-target.approval-skip.enabled"));
            assertFalse(e.getMessage().contains("secret-host"));
        }
    }

    @Test public void 운영_검증_개발_로컬_out_local_설정은_결재_건너뛰기가_꺼져_있다() throws IOException {
        for (String env : new String[]{"prod", "stg", "dev", "local", "out-local"}) {
            String v = load(env).getProperty(KEY);
            assertTrue(env + " 설정의 " + KEY + " 는 비우거나 false 여야 한다", v == null || "false".equalsIgnoreCase(v.trim()));
        }
    }

    @Test public void 코드_기본값은_꺼짐() {
        assertFalse(new BidTargetSettings(true, true, "01-01").isApprovalSkip());
    }

    @Test public void 로그인_목록_스위치는_모든_설정_사본에서_꺼져_있다() throws IOException {
        String key = "ggreport.login.directory.enabled";
        for (String env : new String[]{"prod", "stg", "dev", "local", "out-local"}) {
            String v = load(env).getProperty(key);
            assertTrue(env + " 설정의 " + key + " 는 비우거나 false 여야 한다", v == null || v.trim().isEmpty() || "false".equalsIgnoreCase(v.trim()));
        }
    }

    @Test public void 로그인_목록_코드_기본값은_꺼짐() {
        assertFalse(new LoginDirectorySettings().isEnabled());
    }

    private static Properties load(String env) throws IOException {
        File f = new File("config-envs/" + env + "/application.properties");   // surefire 작업 폴더 = kgi-ggreport-web
        assertTrue("설정 사본 없음: " + env, f.isFile());
        Properties p = new Properties();
        try (Reader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) { p.load(r); }
        return p;
    }
}
