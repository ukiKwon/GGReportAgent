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

    private static ArchiveSettings ofVerified(boolean requireVerified, String ds, String jndi) {
        ArchiveSettings s = new ArchiveSettings();
        ReflectionTestUtils.setField(s, "requireVerified", requireVerified);
        ReflectionTestUtils.setField(s, "datasourceUrl", ds);
        ReflectionTestUtils.setField(s, "jndiName", jndi);
        ReflectionTestUtils.setField(s, "minIntervalMs", 2000L);
        s.check();
        return s;
    }

    @Test
    public void 내부망_신호에서는_require_verified_false_여도_강제로_true() {
        assertTrue(ofVerified(false, "jdbc:oracle:thin:@h:1521/s", "").isRequireVerified());
        assertTrue(ofVerified(false, "jdbc:mysql://localhost/x", "java:/jdbc/x").isRequireVerified());
        assertTrue(ofVerified(false, "", "").isRequireVerified());
        assertTrue(ofVerified(false, null, null).isRequireVerified());
        assertTrue(ofVerified(true, "jdbc:oracle:thin:@h:1521/s", "").isRequireVerified());
    }

    @Test
    public void 로컬_MySQL_H2에서는_require_verified_false_가_그대로_통한다() {
        assertFalse(ofVerified(false, "jdbc:mysql://localhost:3306/x", "").isRequireVerified());
        assertFalse(ofVerified(false, "jdbc:h2:mem:t", "").isRequireVerified());
        assertTrue(ofVerified(true, "jdbc:h2:mem:t", "").isRequireVerified());
    }

    private static ArchiveSettings ofGate(boolean historyGate, String ds, String jndi) {
        ArchiveSettings s = new ArchiveSettings();
        ReflectionTestUtils.setField(s, "historyGate", historyGate);
        ReflectionTestUtils.setField(s, "datasourceUrl", ds);
        ReflectionTestUtils.setField(s, "jndiName", jndi);
        ReflectionTestUtils.setField(s, "minIntervalMs", 2000L);
        s.check();
        return s;
    }

    @Test
    public void 내부망_신호에서는_history_gate_false_여도_강제로_true_security_M2() {
        assertTrue(ofGate(false, "jdbc:oracle:thin:@h:1521/s", "").isHistoryGate());
        assertTrue(ofGate(false, "jdbc:mysql://localhost/x", "java:/jdbc/x").isHistoryGate());
        assertTrue(ofGate(false, "", "").isHistoryGate());
        assertTrue(ofGate(false, null, null).isHistoryGate());
        assertTrue(ofGate(true, "jdbc:oracle:thin:@h:1521/s", "").isHistoryGate());
    }

    @Test
    public void 로컬_MySQL_H2에서는_history_gate_false_가_그대로_통한다() {
        assertFalse(ofGate(false, "jdbc:mysql://localhost:3306/x", "").isHistoryGate());
        assertFalse(ofGate(false, "jdbc:h2:mem:t", "").isHistoryGate());
        assertTrue(ofGate(true, "jdbc:h2:mem:t", "").isHistoryGate());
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
    public void keep_alive는_꼴이_맞을_때만_쓰고_num_predict는_범위로_조이며_예열은_llm이_켜졌을_때만_된다() {
        ArchiveSettings s = new ArchiveSettings();
        assertEquals("", s.getLlmKeepAlive());
        ReflectionTestUtils.setField(s, "llmKeepAlive", "30m");
        assertEquals("30m", s.getLlmKeepAlive());
        ReflectionTestUtils.setField(s, "llmKeepAlive", "abc");
        assertEquals("", s.getLlmKeepAlive());
        ReflectionTestUtils.setField(s, "llmKeepAlive", "-1m");
        assertEquals("-1m", s.getLlmKeepAlive());
        ReflectionTestUtils.setField(s, "llmNumPredict", 10);
        assertEquals(64, s.getLlmNumPredict());
        ReflectionTestUtils.setField(s, "llmNumPredict", 5000);
        assertEquals(1024, s.getLlmNumPredict());
        ReflectionTestUtils.setField(s, "llmNumPredict", 0);
        assertEquals(0, s.getLlmNumPredict());
        ReflectionTestUtils.setField(s, "llmWarmup", true);
        assertFalse("llm 이 꺼져 있으면 예열도 없다", s.isLlmWarmup());
        ReflectionTestUtils.setField(s, "llm", true);
        assertTrue(s.isLlmWarmup());
        ReflectionTestUtils.setField(s, "clarify", true);
        assertTrue(s.isClarify());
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
