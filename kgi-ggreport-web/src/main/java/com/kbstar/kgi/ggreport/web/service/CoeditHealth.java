package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.AppProperties;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 문서 서버 살아 있음 확인 — GET {doc-server-url}/healthcheck 가 'true' 면 켜짐. 짧은 타임아웃(1~2초)·결과 30~60초 기억.
 * 스위치가 꺼졌거나 주소가 없으면 네트워크를 부르지 않고 false. 꺼져 있으면 목록 coedit=false(단추 숨김), 편집기 설정 503 COEDIT_UNAVAILABLE.
 * 기존 [고친 파일 올리기]는 그대로. 리다이렉트를 따르지 않고 시스템 프록시를 쓰지 않는다. 주소·응답은 로그에 남기지 않는다(상태 변화만 INFO 한 줄).
 */
@Component
public class CoeditHealth {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(CoeditHealth.class);
    private final AppProperties props;
    private volatile long checkedAt;
    private volatile boolean up;
    private volatile Boolean forced;

    public CoeditHealth(AppProperties props) {
        this.props = props;
    }

    public boolean isUp() {
        if (!CoeditService.configured(props)) {
            return false;   // 스위치 꺼짐·주소 없음 — 문서 서버를 부르지 않는다
        }
        Boolean f = forced;
        if (f != null) {
            return f.booleanValue();
        }
        long ttl = Math.max(30, Math.min(60, props.getOnlyoffice().getHealthCacheSeconds())) * 1000L;
        if (System.currentTimeMillis() - checkedAt < ttl) {
            return up;
        }
        synchronized (this) {
            if (System.currentTimeMillis() - checkedAt < ttl) {
                return up;
            }
            boolean now = probe();
            if (now != up) {
                LOG.info("coedit doc server {}", now ? "up" : "down");
            }
            up = now;
            checkedAt = System.currentTimeMillis();
            return up;
        }
    }

    /** 시험용 — true/false 로 고정, null 이면 실제 확인으로 되돌린다. */
    public void setForced(Boolean v) {
        forced = v;
        checkedAt = 0;
    }

    private boolean probe() {
        String base = CoeditService.trimUrl(props.getOnlyoffice().getDocServerUrl());
        if (base == null) {
            return false;
        }
        int t = Math.max(1000, Math.min(2000, props.getOnlyoffice().getHealthTimeoutMs()));
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + "/healthcheck").openConnection(Proxy.NO_PROXY);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(t);
            c.setReadTimeout(t);
            c.setUseCaches(false);
            if (c.getResponseCode() != 200) {
                return false;
            }
            byte[] buf = new byte[16];
            int n;
            try (InputStream in = c.getInputStream()) {
                n = in.read(buf);
            }
            return n > 0 && new String(buf, 0, n, StandardCharsets.US_ASCII).trim().equalsIgnoreCase("true");
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }
}
