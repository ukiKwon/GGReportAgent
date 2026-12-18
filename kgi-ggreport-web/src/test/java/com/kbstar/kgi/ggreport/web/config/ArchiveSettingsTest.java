package com.kbstar.kgi.ggreport.web.config;

import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 기관 아카이브 검색(121) 설정 가드 — 내부망 신호에서 예시 답 강제 끔, demo-file 은 classpath: 만(security L-7). 코드 기본값은 꺼짐·인증 필수. */
public class ArchiveSettingsTest {

    private static ArchiveSettings of(boolean demo, String file, String ds, String jndi) {
        ArchiveSettings s = new ArchiveSettings();
        ReflectionTestUtils.setField(s, "demoAnswers", demo);
        ReflectionTestUtils.setField(s, "demoFile", file);
        ReflectionTestUtils.setField(s, "datasourceUrl", ds);
        ReflectionTestUtils.setField(s, "jndiName", jndi);
        ReflectionTestUtils.setField(s, "minIntervalMs", 2000L);
        s.check();
        return s;
    }

    @Test
    public void 로컬_MySQL_H2에서는_예시_답이_켜진다() {
        assertTrue(of(true, "classpath:archive-demo-answers.json", "jdbc:mysql://localhost:3306/x", "").isDemoAnswers());
        assertTrue(of(true, "classpath:archive-demo-answers.json", "jdbc:h2:mem:t", "").isDemoAnswers());
    }

    @Test
    public void Oracle_JNDI_값_없음이면_켜져_있어도_강제로_끈다() {
        assertFalse(of(true, "classpath:a.json", "jdbc:oracle:thin:@h:1521/s", "").isDemoAnswers());
        assertFalse(of(true, "classpath:a.json", "jdbc:mysql://localhost/x", "java:/jdbc/x").isDemoAnswers());
        assertFalse(of(true, "classpath:a.json", "", "").isDemoAnswers());
        assertFalse(of(true, "classpath:a.json", null, null).isDemoAnswers());
    }

    @Test
    public void 예시_파일은_classpath_만_허용한다() {
        assertFalse(of(true, "file:/etc/x.json", "jdbc:h2:mem:t", "").isDemoAnswers());
        assertFalse(of(true, "C:/x.json", "jdbc:h2:mem:t", "").isDemoAnswers());
        assertFalse(of(true, "classpath:../x.json", "jdbc:h2:mem:t", "").isDemoAnswers());
        assertFalse(of(true, "classpath*:a.json", "jdbc:h2:mem:t", "").isDemoAnswers());
        assertFalse(of(true, "classpath:", "jdbc:h2:mem:t", "").isDemoAnswers());
        assertFalse(of(true, null, "jdbc:h2:mem:t", "").isDemoAnswers());
    }

    @Test
    public void 꺼진_채_시작하고_간격은_범위_안으로_조인다() {
        ArchiveSettings s = new ArchiveSettings();
        assertFalse(s.isEnabled());
        assertFalse(s.isLlm());
        ReflectionTestUtils.setField(s, "minIntervalMs", 999_999L);
        s.check();
        assertEquals(60_000L, s.getMinIntervalMs());
        ReflectionTestUtils.setField(s, "minIntervalMs", -5L);
        s.check();
        assertEquals(0L, s.getMinIntervalMs());
    }
}
