package com.kbstar.kgi.ggreport.web.support;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 결재 유형 카탈로그. 원칙: <b>기능을 쓰는 것은 결재하지 않고, 확정·신청만 결재한다</b>
 * (예: 이사회 자료를 올려 작성하는 것은 기능, 최종으로 확정하는 것은 결재).
 *
 * <p>{@code submittable} 인 유형만 지금 상신할 수 있다. 나머지는 해당 기능(이사회 자료·과제 매칭·제출)이
 * 구현될 때 상신 버튼과 후처리를 붙인다 — 결재선 설계만 여기 적어 둔다.
 */
public final class ApprovalTypes {

    private ApprovalTypes() {
    }

    public static final String PERM_REQUEST = "PERM_REQUEST";
    public static final String ASSIGNEE_CHANGE = "ASSIGNEE_CHANGE";
    public static final String BOARD_SUBMIT = "BOARD_SUBMIT";
    /** 사전준비 개설 신청(NEXT 70) — 11-25부터 새 상신 없음(PrepOpenApprovalSwitch), 남은 건만 처리. 승인되면 지명자가 담당자로 배정되고 사전준비가 시작된다. */
    public static final String BID_OPEN = "BID_OPEN";
    /** 사전준비 승인(NEXT 70) — 영업부장 고정. 진행 현황 5번 게이트(기획승인)와는 별개 승인이다(사용자 11-11 ①, 이름 구분 11-13). */
    public static final String PREP_APPROVAL = "PREP_APPROVAL";
    /** 목표 기관 변경(NEXT 105) — 팀원 → 영업팀장, 영업팀장 → 영업부장. 영업부장은 결재선 밖이어도 반려·취소 가능(사용자 11-20 ③). */
    public static final String TARGET_CHANGE = "TARGET_CHANGE";

    /** 제안서 담당자 배정(사용자 12-07, 092) — 개설 팀이 전산팀원·전산팀장·디자이너를 붙이는 요청. 결재자 = 대상의 팀장(전산팀장 대상은 직속 상위 부장). */
    public static final String PROPOSAL_ASSIGN = "PROPOSAL_ASSIGN";
    /** 제안서 담당자의 구간(1 제안 사전준비·3 협약 및 사후관리) 열람 요청(092) — 결재자 = 그 건 영업팀장. */
    public static final String CASE_VIEW = "CASE_VIEW";
    /** 제안팀 담당 변경(사용자 12-08) — 전산·디자이너 담당이 1명 이상인 건에서 같은 부서 담당·팀장이 요청, 그 부서 팀장이 결재(팀장이 바뀌는 대상이면 그 위). 지정 결재자 본인만. */
    public static final String PROPOSAL_TEAM_CHANGE = "PROPOSAL_TEAM_CHANGE";
    /** 제안서 [제출] 영업팀장 확인(사용자 12-07) — 담당 영업 → 같은 팀 영업팀장(영업팀장이 올리거나 담당에 있으면 영업부장) · 대결 불가. 사전준비 유형(isPrep)으로 감사한다. */
    public static final String PREP_LEAD_CHECK = "PREP_LEAD_CHECK";
    /** 확정 취소(팀장 확인 해제, 사용자 12-07) — 승인된 제안서 [제출](PREP_LEAD_CHECK)을 되돌린다. 결재선·대결 불가는 PREP_LEAD_CHECK 와 같다. 기존 unconfirm(제안 확정 취소)과 다른 것. */
    public static final String PREP_LEAD_REOPEN = "PREP_LEAD_REOPEN";
    /** 팀장 확인 계열 — 건 선잠금·역할 판정·결재함 표시를 함께 쓴다. */
    public static final Set<String> LEAD =
            Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(PREP_LEAD_CHECK, PREP_LEAD_REOPEN)));

    /**
     * '지정 결재자 본인만' 승인하는 동의형 유형(직급 규칙 면제 — 대결·관리자 취소 없음). 판정은 ApprovalRequestService.eligibility 한 곳이다.
     * 승인 시 결재자·대상·요청자·건 상태를 다시 확인한다(ProposalAssignService.applyConsent).
     */
    public static final Set<String> CONSENT =
            Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(PROPOSAL_ASSIGN, CASE_VIEW, PROPOSAL_TEAM_CHANGE)));

    /** 대결 승인을 허용하지 않는 유형 — 결재자 본인만 승인한다(019 담당자 변경). 기존 유형 동작은 그대로다. */
    public static final Set<String> NO_PROXY =
            Collections.unmodifiableSet(new HashSet<String>(
                    Arrays.asList(ASSIGNEE_CHANGE, BOARD_SUBMIT, BID_OPEN, PREP_APPROVAL, TARGET_CHANGE, PROPOSAL_ASSIGN, CASE_VIEW, PREP_LEAD_CHECK, PREP_LEAD_REOPEN,
                            PROPOSAL_TEAM_CHANGE)));

    /**
     * NO_PROXY 중 좁은 대결만 여는 유형 — 개설 신청뿐: 원 결재자(신청자의 같은 팀 영업팀장)가 대결 지정으로 미리 등록한
     * 같은 팀 수석차장 이상, 등록 기간 안(사용자 11-23 밤). 판정은 PrepService.mayDeputizeOpen 한 곳. 다른 유형의 대결 규칙은 그대로다.
     */
    public static final Set<String> LEAD_DEPUTY_ONLY =
            Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(BID_OPEN)));

    /** 사전준비(NEXT 70)가 쓰는 유형 — 영업팀 내부 정보라 관리자 전체 목록·타인 취소에서 제외한다. */
    public static boolean isPrep(String key) {
        return BID_OPEN.equals(key) || PREP_APPROVAL.equals(key) || PREP_LEAD_CHECK.equals(key) || PREP_LEAD_REOPEN.equals(key);
    }

    /** 영업팀 내부 정보 — 관리자 전체 목록·관리자 취소에서 제외(S7: 판정은 이 한 곳). */
    public static boolean isTeamInternal(String key) {
        return ASSIGNEE_CHANGE.equals(key) || BOARD_SUBMIT.equals(key) || isPrep(key) || TARGET_CHANGE.equals(key)
                || CONSENT.contains(key);
    }

    public static final class Type {
        private final String key;
        private final String label;
        private final boolean submittable;
        private final String line;

        Type(String key, String label, boolean submittable, String line) {
            this.key = key;
            this.label = label;
            this.submittable = submittable;
            this.line = line;
        }

        public String getKey() { return key; }
        public String getLabel() { return label; }
        public boolean isSubmittable() { return submittable; }
        public String getLine() { return line; }
    }

    public static final List<Type> ALL = Collections.unmodifiableList(Arrays.asList(
            new Type(PERM_REQUEST, "권한 신청", true,
                    "신청자 → 상위 결재자(팀장) → (시스템 관리·결재 권한이 포함되면) 시스템 관리자 확인"),
            new Type("MATCH_MEMBERS", "과제 매칭 — 멤버 구성", false,
                    "요청 팀 → 상대 부서장(부서장 부재 시 팀장급 대결 가능)"),
            new Type("FINAL_SUBMIT", "최종 확인·제출 확정", false, "팀장 → 부장"),
            new Type(ASSIGNEE_CHANGE, "담당자 변경", true,
                    "담당자(또는 영업팀장) → 영업팀장 (영업팀장이 관련되면 영업부장) · 대결 불가"),
            new Type(BOARD_SUBMIT, "이사회 자료 제출", true,
                    "담당자 → 영업팀장 (영업팀장이 관련되면 영업부장) · 대결 불가"),
            new Type(BID_OPEN, "사전준비 개설 신청", true,
                    "신청자 → 영업팀장 (신청자·지명자 중 영업팀장이 있으면 영업부장) · 일반 대결 불가 — 팀장이 등록한 같은 팀 수석차장 이상만 대결"),
            new Type(PREP_APPROVAL, "사전준비 승인", true,
                    "담당자 → 영업부장 · 대결 불가"),
            new Type(TARGET_CHANGE, "목표 기관 변경", true,
                    "영업팀원 → 영업팀장 (영업팀장이 올리면 영업부장) · 대결 불가 · 여러 기관 한 번에 · 영업부장은 결재 없이 바로 반영"),
            new Type(PROPOSAL_ASSIGN, "제안서 담당자 배정", true,
                    "개설 영업팀 → 대상의 팀장 (전산팀장 대상은 직속 상위 부장, 디자이너는 그 영업팀장) · 지정 결재자 본인만 · 대결 불가"),
            new Type(CASE_VIEW, "제안서 구간 열람 요청", true,
                    "제안서 담당자 → 그 건 영업팀장 · 구간별(1 사전준비·3 협약 및 사후관리) · 지정 결재자 본인만 · 대결 불가"),
            new Type(PREP_LEAD_CHECK, "제안서 제출 팀장 확인", true,
                    "담당 영업 → 같은 팀 영업팀장 (영업팀장이 올리거나 담당에 있으면 영업부장) · 대결 불가"),
            new Type(PREP_LEAD_REOPEN, "확정 취소(팀장 확인 해제)", true,
                    "담당 영업 → 같은 팀 영업팀장 (영업팀장이 올리거나 담당에 있으면 영업부장) · 대결 불가"),
            new Type(PROPOSAL_TEAM_CHANGE, "제안팀 담당 변경", true,
                    "같은 부서 담당·팀장 → 그 부서 팀장 (전산팀장·디자이너는 기존 결재자 규칙, 팀장이 바뀌는 대상이면 그 위) · 지정 결재자 본인만 · 대결 불가")));

    public static Type find(String key) {
        for (Type t : ALL) {
            if (t.getKey().equals(key)) {
                return t;
            }
        }
        return null;
    }
}
