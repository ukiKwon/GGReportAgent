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
        // C3 커밋 때 이 막음을 푼다 — C3(관심→목표 전환 TO_GOAL 연결 이전)가 들어오기 전에는 설정이 true여도 켜지지 않는다(security W2)
        if (property) {
            LOG.error("C3 적용 전이라 관심 기관 제안 준비 스위치를 켤 수 없다 — 무시하고 꺼짐");
        }
        this.property = false;
    }

    public boolean isOn() {
        Boolean t = forTest;
        return t != null ? t.booleanValue() : property;
    }

    /** 시험 전용. null = 속성값으로 되돌린다. 바꾼 시험은 반드시 @After 에서 null 로 되돌린다. */
    public void setForTest(Boolean v) { this.forTest = v; }
}
