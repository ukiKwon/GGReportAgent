package com.kbstar.kgi.ggreport.web.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;

/**
 * 로그인 화면의 사용자 목록({@code GET /auth/directory}) 스위치. 기본 꺼짐.
 * 인증 없는 사용자 목록 노출이라 내부망 신호(JNDI·Oracle 등)에서는 켜도 강제로 끈다 — ArchiveSettings 와 같은 신호.
 */
@Component
public class LoginDirectorySettings {

    private static final Logger log = LoggerFactory.getLogger(LoginDirectorySettings.class);

    @Value("${ggreport.login.directory.enabled:false}")
    private volatile boolean enabled;
    @Value("${spring.datasource.url:}")
    private String datasourceUrl;
    @Value("${spring.datasource.jndi-name:}")
    private String jndiName;

    @PostConstruct
    void check() {
        if (enabled && ArchiveSettings.internalEnv(datasourceUrl, jndiName)) {
            enabled = false;
            log.warn("login directory forced off: internal environment");
        }
    }

    public boolean isEnabled() { return enabled; }

    /** 시험용. */
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
}
