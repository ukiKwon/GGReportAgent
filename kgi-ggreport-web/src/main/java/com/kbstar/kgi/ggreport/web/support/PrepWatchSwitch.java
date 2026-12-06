package com.kbstar.kgi.ggreport.web.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * NEXT 140 C2b — 관심 기관(♥)에서 제안 준비(제안 확정·사전준비 시작)를 열 수 있는가. 기본 꺼짐.
 * 꺼져 있어도 열람 관문(WatchGate)·통계 필터는 늘 켜져 있다 — 이 스위치는 새 관심 건을 만드는 길(확정·시작)만 연다/닫는다.
 * 꺼진 서버에서는 POST /preps/watch 가 409 WATCH_PREP_OFF, 관심 건의 사전준비 시작도 409 WATCH_PREP_OFF.
 * 시험 컨텍스트는 하나로 캐시되므로 속성이 아니라 {@link #setForTest} 로 바꾼다(PrepOpenApprovalSwitch 와 같은 틀).
 */
@Component
public class PrepWatchSwitch {

    private static final Logger LOG = LoggerFactory.getLogger(PrepWatchSwitch.class);

    private final boolean property;
    private volatile Boolean forTest;

    public PrepWatchSwitch(@Value("${ggreport.prep.watch.enabled:false}") boolean property) {
        // C3'-3 — 관심→목표 전환 연결이 들어와 설정값을 그대로 따른다(security W2 막음 해제)
        if (property) {
            LOG.warn("ggreport.prep.watch.enabled=true — 관심 기관 제안 준비가 열려 있다");
        }
        this.property = property;
    }

    public boolean isOn() {
        Boolean t = forTest;
        return t != null ? t.booleanValue() : property;
    }

    /** 시험 전용. null = 속성값으로 되돌린다. 바꾼 시험은 반드시 @After 에서 null 로 되돌린다. */
    public void setForTest(Boolean v) { this.forTest = v; }
}
