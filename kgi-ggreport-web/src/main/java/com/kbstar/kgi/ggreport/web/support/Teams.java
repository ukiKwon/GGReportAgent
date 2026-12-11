package com.kbstar.kgi.ggreport.web.support;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 팀 이름 ↔ 쪽지 수신자 이름 — 두 이름 체계 사이의 <b>유일한</b> 변환 자리.
 * Python {@code server/teams.py} 의 이관본이다.
 *
 * <p>{@code TASKS.TEAM} 은 {@code 영업} 인데 그래프의 알림은 {@code 영업팀} 앞으로
 * 간다. 이 어긋남을 화면마다 따로 풀면(예: {@code '영업' + '팀'}) 한쪽만 고쳤을 때
 * 조용히 갈라진다 — 계정 전환기와 디자이너 뷰의 '문의' 버튼이 같은 답을 써야 해서
 * 여기로 모았다.
 *
 * <p>⚠️ <b>아직 안 옮긴 것</b>: {@code compose}/{@code split_role}/
 * {@code positions_for}(프로필 화면이 쓰는 소속×직책 변환). 결재 라우팅
 * ({@code lead_of}·{@code team_of}·{@code is_lead})은 단계 4-②에서 옮겼다.
 */
public final class Teams {

    private Teams() {
    }

    /**
     * 사람이 작성물을 쓰는 3팀. <b>그래프의 역할 목록과 같아야 한다</b> — 참여확정은
     * 이 목록으로 작업을 만들고 5단계는 그래프 쪽 목록으로 만드는데, 이름이 다르면
     * {@code UNIQUE(BID_CASE_ID, TEAM)} 이 못 막아 한 공고에 두 벌이 생긴다
     * (실제로 'IT'와 '전산'이 그랬다).
     */
    public static final List<String> AUTHORING_TEAMS =
            Collections.unmodifiableList(Arrays.asList("영업", "전산", "예산"));

    /**
     * 디자이너 작업 시작·완료·제출의 선행 팀(사용자 12-08) — 담당 영업 작업이 영업팀장 승인(2차완료)이면 된다. 디자이너는 그 영업 확정본으로 작업한다.
     * 재무(예산)·전산 승인은 기다리지 않는다(그 전 규칙은 세 팀 모두 2차완료). AUTHORING_TEAMS 자체는 바꾸지 않는다(역할·참여확정·확정 판단이 쓴다).
     */
    public static final List<String> DESIGN_PREREQ_TEAMS =
            Collections.unmodifiableList(Arrays.asList("영업"));

    /**
     * 작업함(TASKS)에 사람 작업을 만드는 팀 — 영업·전산(사용자 12-08: '예산'팀은 실재하지 않는다).
     * 참여확정·작성 시작·5단계 팬아웃·최종 확정 판단·제안서 취합이 쓴다.
     * {@link #AUTHORING_TEAMS} 는 그대로다 — 예산팀·예산팀장 역할·메뉴(/menus)·결재함이 그 목록에서 나온다.
     */
    public static final List<String> TASK_TEAMS =
            Collections.unmodifiableList(Arrays.asList("영업", "전산"));

    /**
     * 더는 작업을 만들지 않는 옛 팀 값(12-08). 이미 쌓인 TASKS 행은 지우지 않고 작업함 조회에서만 뺀다 —
     * TaskMapper.xml·WorkflowOverviewMapper.xml 이 &lt;bind&gt; 로 이 값을 읽는다. 결재함·id 직접 조회는 거르지 않는다.
     */
    public static final String RETIRED_TASK_TEAM = "예산";

    /**
     * 사람이 아니라 <b>에이전트가 도는 단계</b>의 이름. 이쪽도 {@code TASKS} 행을
     * 갖지만 사람 작성물이 없어, 팀 목록을 그냥 뽑으면 사람 작성물 자리에 섞인다.
     */
    public static final List<String> AGENT_TEAMS =
            Collections.unmodifiableList(Arrays.asList("RFI분석", "취합", "검증"));

    public static final String DESIGNER_TEAM = "디자이너";

    public static final String TEAM_SUFFIX = "팀";
    public static final String LEAD_SUFFIX = "팀장";
    public static final String HEAD_SUFFIX = "부장";

    /** 디자이너는 영업팀 소속(사용자 확정). */
    public static final String DESIGNER_HOME_TEAM = "영업";
    /** 영업부장 — 흐름의 마지막 결재자. */
    public static final String FINAL_APPROVER = DESIGNER_HOME_TEAM + HEAD_SUFFIX;

    /** 영업팀·전산팀·예산팀. */
    public static final List<String> MEMBER_ROLES = withSuffix(AUTHORING_TEAMS, TEAM_SUFFIX);
    /** 영업팀장·전산팀장·예산팀장. */
    public static final List<String> LEAD_ROLES = withSuffix(AUTHORING_TEAMS, LEAD_SUFFIX);

    /**
     * 저장·API·{@code ROLE_MENUS} 가 쓰는 <b>합쳐진 역할 문자열</b> 목록.
     * 소속×직책은 화면에서 고르는 방식이고, 저장은 언제나 이 한 문자열이다 —
     * 둘로 쪼개 저장하면 이미 쌓인 프로필·알림 수신자가 전부 갈라진다.
     */
    public static final List<String> ROLES = allRoles();

    /**
     * 임원 — 대표·본부장(조직 개편 12-02·12-03). 결재하지 않고 보기만 한다(Q5). {@link #ROLES}에는 넣지 않는다 —
     * 알림 수신자·기존 화면 계약을 흔들지 않기 위해서다. 새 계정에 지정할 수 있는 역할은 {@link #ASSIGNABLE_ROLES}.
     */
    public static final String EXEC_ROLE = "임원";

    /** 관리 화면에서 지정할 수 있는 역할 — {@link #ROLES} + 임원. */
    public static final List<String> ASSIGNABLE_ROLES = assignableRoles();

    private static List<String> assignableRoles() {
        List<String> out = new ArrayList<>(ROLES);
        out.add(EXEC_ROLE);
        return Collections.unmodifiableList(out);
    }

    private static List<String> withSuffix(List<String> teams, String suffix) {
        List<String> out = new ArrayList<>();
        for (String team : teams) {
            out.add(team + suffix);
        }
        return Collections.unmodifiableList(out);
    }

    private static List<String> allRoles() {
        List<String> out = new ArrayList<>(MEMBER_ROLES);
        out.addAll(LEAD_ROLES);
        out.add(DESIGNER_TEAM);
        out.add(FINAL_APPROVER);
        return Collections.unmodifiableList(out);
    }

    // ── 작업 상태 ────────────────────────────────────────────────────────────
    // ⚠️ 문자열 그대로가 계약이다. 화면·골든·DB 에 이 값이 그대로 들어 있다.

    /** 아직 담당자가 손보는 중. 제출할 수 있는 상태이기도 하다. */
    public static final List<String> WORKING_STATUSES =
            Collections.unmodifiableList(Arrays.asList("대기", "작성중"));
    /** 담당자가 제출했고 팀장 결재를 기다린다. */
    public static final String SUBMITTED_STATUS = "1차완료";
    /** 팀장 결재까지 끝났다. <b>팀 작업은 여기가 종점</b>이다. */
    public static final String APPROVED_STATUS = "2차완료";
    /** 영업부장의 최종 결재까지 끝났다 — 디자이너 최종본만 여기까지 온다. */
    public static final String FINAL_STATUS = "최종완료";

    public static boolean isWorking(String status) {
        return WORKING_STATUSES.contains(status);
    }

    /** 영업 작업 팀 — [승인 취소] 범위 판정(영업은 건 조직 범위)과 디자이너 알림 문구가 영업을 가르는 데 쓴다. */
    public static final String APPROVAL_LOCK_TEAM = DESIGNER_HOME_TEAM;

    /** [승인 취소]를 지원하는 팀(영업 12-08, 전산 12-11 ⑬). 예산(옛 팀)·디자이너는 아니다. */
    public static final List<String> REOPEN_TEAMS =
            Collections.unmodifiableList(Arrays.asList(DESIGNER_HOME_TEAM, "전산"));

    /**
     * 제출 뒤 잠금(사용자 12-11 ⑬ⓐ) — 사람 작성 팀(영업·전산·옛 예산) 작업은 작성 단계(대기·작성중)가 아니면 파일 올리기·지우기·임시저장을 막는다(409 TASK_LOCKED).
     * 1차완료는 팀장 반려로, 영업·전산 2차완료는 [승인 취소]로 작성중에 돌아온다. 디자이너는 따로(051).
     */
    public static boolean isSubmitLocked(String team, String status) {
        return AUTHORING_TEAMS.contains(team) && !isWorking(status);
    }

    /**
     * 소속(역할) → {@code TASKS.TEAM}. {@code 영업팀}·{@code 영업팀장}·{@code 영업부장}
     * 모두 {@code 영업} 이다.
     *
     * <p>⚠️ <b>접미사를 떼는 순서가 규칙의 전부다</b> — {@code 영업팀장} 에서
     * {@code 팀} 을 먼저 떼면 {@code 영업장} 이라는 없는 팀이 된다. 긴 것부터 본다.
     */
    public static String teamOf(String role) {
        String text = role == null ? "" : role.trim();
        for (String suffix : new String[]{LEAD_SUFFIX, HEAD_SUFFIX, TEAM_SUFFIX}) {
            if (text.endsWith(suffix) && text.length() > suffix.length()) {
                return text.substring(0, text.length() - suffix.length());
            }
        }
        return text;
    }

    /**
     * 영업 계열 역할인가 — 영업팀·영업팀장·영업부장, 그리고 영업팀 소속인 디자이너.
     * 기관 레코드 편집의 '역할 기본' 담당자 범위가 이것이다(사용자 확정 2026-10-30: 영업팀 전원).
     */
    public static boolean isSalesFamily(String role) {
        String text = role == null ? "" : role.trim();
        return DESIGNER_TEAM.equals(text) || DESIGNER_HOME_TEAM.equals(teamOf(text));
    }

    /** 결재 권한이 있는 역할인가. */
    public static boolean isLead(String role) {
        String text = role == null ? "" : role.trim();
        return LEAD_ROLES.contains(text) || FINAL_APPROVER.equals(text);
    }

    /**
     * 그 팀 작업물을 <b>1차로</b> 결재하는 역할.
     *
     * <p><b>디자이너 작업도 영업팀장이 받는다</b>(사용자 확정) — 디자이너는 영업팀
     * 소속이다. 영업부장은 그 뒤에 올라오는 최종본만 본다({@link #FINAL_APPROVER}).
     */
    public static String leadOf(String team) {
        if (AUTHORING_TEAMS.contains(team)) {
            return team + LEAD_SUFFIX;
        }
        if (DESIGNER_TEAM.equals(team)) {
            return DESIGNER_HOME_TEAM + LEAD_SUFFIX;
        }
        return FINAL_APPROVER;
    }

    /** 사람이 글을 쓰는 팀인가. 디자이너가 '문의'할 상대이기도 하다. */
    public static boolean isAuthoringTeam(String team) {
        return !AGENT_TEAMS.contains(team);
    }

    /**
     * 작업의 팀 이름을 <b>그 팀이 실제로 쪽지를 받는 이름</b>으로 바꾼다.
     *
     * <p>아는 팀({@code 영업}·{@code 전산}·{@code 예산})이면 {@code 팀} 접미사가
     * 답이다 — 수신자 목록을 뒤지지 않는다. <b>팀장 역할이 생기면서 이게 필요해졌다</b>:
     * {@code startsWith} 로 아무거나 고르면 {@code 전산} → {@code 전산팀장} 이 걸려,
     * 전산 팀원인 사람이 계정 전환기에 <b>팀장으로</b> 나온다(데모에서 실제로 그랬다).
     *
     * <p>모르는 값(에이전트 단계 이름 등)은 기존 추론을 쓰되 <b>가장 짧은 후보</b>를
     * 고른다 — 긴 쪽은 대개 더 좁은 역할이라 원래 팀과 다른 사람이 된다.
     */
    public static String inboxName(String team, List<String> recipients) {
        if (recipients.contains(team)) {
            return team;
        }
        if (AUTHORING_TEAMS.contains(team)) {
            return team + TEAM_SUFFIX;
        }
        String best = null;
        for (String r : recipients) {
            if (r.equals(team) || !r.startsWith(team)) {
                continue;
            }
            if (best == null || r.length() < best.length()
                    || (r.length() == best.length() && r.compareTo(best) < 0)) {
                best = r;
            }
        }
        return best != null ? best : team;
    }
}
