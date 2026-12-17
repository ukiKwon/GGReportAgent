package com.kbstar.kgi.ggreport.web.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;

/** 로컬 시연 작업함의 명시적 활성화 설정. 업무 권한 설정으로 사용하지 않는다. */
@Component
public class DemoTaskBoardSettings {
    @Value("${ggreport.demo.task-board.enabled:false}")
    private boolean enabled;
    @Value("${ggreport.demo.task-board.emp-no:}")
    private String empNo = "";
    @Value("${spring.datasource.url:}")
    private String url = "";
    @Value("${spring.datasource.jndi-name:}")
    private String jndi = "";
    @Value("${spring.datasource.hikari.jdbc-url:}")
    private String hikariUrl = "";
    @Value("${spring.datasource.tomcat.url:}")
    private String tomcatUrl = "";

    public boolean isEnabled() { return enabled; }
    public String getEmpNo() { return empNo; }
    public void setEnabled(boolean v) { enabled = v; }
    public void setEmpNo(String v) { empNo = v; }

    @PostConstruct
    public void validate() {
        validate(enabled, empNo, jndi, url);
        if (enabled && (!hikariUrl.isEmpty() || !tomcatUrl.isEmpty())) {
            throw new IllegalStateException("시연 작업함은 별도 데이터소스 URL 재정의를 허용하지 않습니다.");
        }
    }

    static void validate(boolean on, String emp, String jndi, String url) {
        if (!on) return;
        if (emp == null || !emp.matches("[0-9]{7}") || !local(jndi, url)) {
            throw new IllegalStateException("시연 작업함은 사번 7자리와 로컬 전용 데이터소스 설정이 필요합니다.");
        }
    }

    static boolean local(String jndi, String url) {
        if (jndi != null && !jndi.trim().isEmpty()) return false;
        if (url == null) return false;
        if (url.startsWith("jdbc:h2:mem:")) {
            return url.matches("jdbc:h2:mem:[A-Za-z0-9_-]+(;(?i:MODE=Oracle|DB_CLOSE_DELAY=-1|DATABASE_TO_UPPER=true|DB_CLOSE_ON_EXIT=FALSE))*");
        }
        if (!url.startsWith("jdbc:mysql://")) return false;
        try {
            URI u = new URI(url.substring(5));
            String host = u.getHost();
            boolean localHost = "localhost".equals(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
            // Authority도 확인해 빈 포트와 포트 0, 범위 밖 포트를 허용하지 않는다.
            String authority = u.getRawAuthority();
            String suffix = localHost ? authority.substring(host.length()) : "";
            boolean port = suffix.isEmpty() || (suffix.matches(":[0-9]+") && u.getPort() >= 1 && u.getPort() <= 65535);
            return localHost && port && u.getUserInfo() == null && u.getFragment() == null
                    && u.getRawPath() != null && u.getRawPath().matches("/[A-Za-z0-9_-]+")
                    && benignQuery(u.getRawQuery());
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean benignQuery(String query) {
        if (query == null) return true;
        if (query.isEmpty() || query.contains("%")) return false;
        Set<String> seen = new HashSet<String>();
        for (String part : query.split("&", -1)) {
            String[] pair = part.split("=", -1);
            if (pair.length != 2 || !seen.add(pair[0])) return false;
            String key = pair[0], value = pair[1];
            if ("characterEncoding".equals(key)) {
                if (!("UTF-8".equals(value) || "utf8".equals(value))) return false;
            } else if ("serverTimezone".equals(key)) {
                if (!("Asia/Seoul".equals(value) || "UTC".equals(value))) return false;
            } else if ("useUnicode".equals(key) || "useSSL".equals(key) || "allowPublicKeyRetrieval".equals(key)) {
                if (!("true".equals(value) || "false".equals(value))) return false;
            } else {
                return false;
            }
        }
        return true;
    }
}
