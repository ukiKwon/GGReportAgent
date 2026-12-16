package com.kbstar.kgi.ggreport.web.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.annotation.PostConstruct;
import java.time.MonthDay;
import java.time.format.DateTimeParseException;

/**
 * 목표 기관 결재·자동 이월(NEXT 105) 운영 설정. 코드 기본값이 있어 키가 없어도 기동한다.
 * approval.enabled=false → 영업 계열 전원이 결재 없이 바로 바꾼다(되돌리기 스위치). carry.enabled=false → 자동 이월 끔.
 * carry.default-start = RFP 협약 개시일 기록이 없을 때 목표 연도 다음 해의 이 날(MM-DD)을 개시일로 본다.
 */
@Component
public class BidTargetSettings {
    private volatile boolean approvalRequired;
    private volatile boolean carryEnabled;
    private volatile MonthDay carryDefaultStart;

    // 코드 기본값은 둘 다 true — 화면(NEXT 105)이 일괄 요청·이월을 붙였다. 끄려면 ggreport.bid-target.approval.enabled=false · carry.enabled=false(되돌리기 스위치).
    // (화면 적용 커밋에서 true 로 바꿨다. 값은 로컬 config로 덮을 수 있다.)
    public BidTargetSettings(@Value("${ggreport.bid-target.approval.enabled:true}") boolean approvalRequired,
                             @Value("${ggreport.bid-target.carry.enabled:true}") boolean carryEnabled,
                             @Value("${ggreport.bid-target.carry.default-start:01-01}") String carryDefaultStart) {
        this.approvalRequired = approvalRequired;
        this.carryEnabled = carryEnabled;
        this.carryDefaultStart = parse(carryDefaultStart);
    }

    static MonthDay parse(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (!s.matches("[0-9]{2}-[0-9]{2}")) throw new IllegalStateException("ggreport.bid-target.carry.default-start must be MM-DD");
        try { return MonthDay.parse("--" + s); }
        catch (DateTimeParseException e) { throw new IllegalStateException("ggreport.bid-target.carry.default-start must be a valid MM-DD"); }
    }

    private volatile boolean multiSubject;

    /**
     * NEXT 125 — true 면 MAIN_BANK 밖 입찰 대상 목표 건 만들기와 1금고+2금고 두 건 함께 두기를 허용한다. 기본 false(S2 서버만 먼저 배포해도 옛 화면과 같은 모습).
     * 6e 확정 연결(target_no)·화면이 준비된 뒤 켠다. 생성자는 그대로 둔다(손으로 만드는 시험이 깨지지 않게).
     */
    @Value("${ggreport.bid-target.multi-subject:false}")
    public void setMultiSubject(boolean v) { multiSubject = v; }
    public boolean isMultiSubject() { return multiSubject; }

    private static final Logger LOG = LoggerFactory.getLogger(BidTargetSettings.class);
    private volatile boolean approvalSkip;

    /**
     * NEXT 140(사용자 12-02, Q-2026-12-01-14) — 시험·시연용 '결재 건너뛰기'. 기본 꺼짐. 켜져 있을 때만 결재가 필요한 영업 계열이
     * 목표 넣기(ADD)·관심→목표(TO_GOAL) 요청에 skip_approval=true 를 보내면 상신 + 같은 트랜잭션 즉시 승인(감사 근거 DEMO_SKIP).
     * prod·stg·dev·local 설정 사본은 false — ConfigEnvsSafetyTest 가 지킨다. 운영 배포 전 코드 제거 대상. ⚠️ 사번은 X-Emp-No 자기신고.
     */
    @Value("${ggreport.bid-target.approval-skip.enabled:false}")
    public void setApprovalSkip(boolean v) { approvalSkip = v; }   // 시험도 이 setter 로 바꾸고 @After 에서 false 로 되돌린다
    public boolean isApprovalSkip() { return approvalSkip; }

    @Value("${spring.datasource.jndi-name:}")
    private String datasourceJndi = "";
    @Value("${spring.datasource.url:}")
    private String datasourceUrl = "";

    /** 켬 + 운영·내부망 데이터소스(JNDI 지정 또는 jdbc:oracle URL)이면 true — 기동 거부 대상. 값은 어디에도 싣지 않는다. */
    static boolean forbidden(boolean on, String jndi, String url) {
        if (!on) return false;
        boolean hasJndi = jndi != null && !jndi.trim().isEmpty();
        boolean oracle = url != null && url.trim().toLowerCase(java.util.Locale.ROOT).startsWith("jdbc:oracle");
        return hasJndi || oracle;
    }

    @PostConstruct
    void warnIfApprovalSkip() {
        if (forbidden(approvalSkip, datasourceJndi, datasourceUrl)) {
            throw new IllegalStateException("운영·내부망 데이터소스에서는 ggreport.bid-target.approval-skip.enabled 를 켤 수 없다 — 이 키를 false 로 두거나 지우고 다시 기동할 것");
        }
        if (approvalSkip) {
            LOG.warn("ggreport.bid-target.approval-skip.enabled=true — 시연용 '결재 건너뛰기'가 켜져 있다(목표 넣기 결재를 요청자가 자동 승인 처리). 운영 서버면 즉시 끄고 재기동할 것");
        }
    }

    private volatile boolean teamScope = true;

    /** 사용자 12-16 — 기관 종류 기준 목표 지정 팀 검사. 끄면 옛 동작(팀 무관). 키가 없으면 켬. */
    @Value("${ggreport.bid-target.team-scope.enabled:true}")
    public void setTeamScope(boolean v) { teamScope = v; }   // 시험도 이 setter 로 바꾸고 finally 에서 true 로 되돌린다
    public boolean isTeamScope() { return teamScope; }

    public boolean isApprovalRequired() { return approvalRequired; }
    public boolean isCarryEnabled() { return carryEnabled; }

    /** 개시일 기록이 없을 때 목표 연도 Y 의 판정일 = (Y+1)년 이 날(기본 1월 1일 — 금고 약정은 보통 입찰 다음 해 1월 개시). */
    public MonthDay getCarryDefaultStart() { return carryDefaultStart; }
    /** "MM-DD" */
    public String defaultStartText() { return carryDefaultStart.toString().substring(2); }

    /** 시험용 — 바꾼 시험은 finally 에서 되돌린다(컨텍스트 하나 공유). */
    public void setApprovalRequired(boolean v) { approvalRequired = v; }
    public void setCarryEnabled(boolean v) { carryEnabled = v; }
    public void setCarryDefaultStart(MonthDay v) { carryDefaultStart = v; }
}
