package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.EventSchedIn;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.web.ApiException;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * NEXT 147·151 — 행사(5종) 규칙의 순수 함수 자리(DB 없음).
 * 행사 = 금리승인(FIN_COMMITTEE)·출연금심의위원회·이사회·제안 발표(PT)·협약식.
 * 옛 행사 RATE_PRE('금리 승인')는 12-09 에 단계에서 빠졌고 12-11 사용자 결정으로 일정에서도 숨긴다 — DB 기록(BID_EVENT_SCHED·BID_PREP_PLAN)은 남긴다.
 * 예정일의 정본은 BID_PREP_PLAN(EVENT) — 여기서는 읽은 값을 판정만 한다.
 * ② — 시각·장소·참석(대표·본부장 네 값 UNSET/ATTEND/ABSENT/PENDING(대기),부장 = 상태 + 부서 목록)·메모 검증, 쓰기 권한(canEdit), 내 참석(myAttend), 미기입 쪽지 단계.
 * ④ — 예정 날짜 입력(validateDate, plan_base_rev 가 있을 때만). 날짜는 팀장 확인 잠금(148)의 예외(사용자 12-07).
 * ⚠️ 사번은 X-Emp-No 자기신고 — execViewer·canEdit 는 업무 규칙(실수 방지)이지 사칭 방지가 아니다.
 */
final class EventSchedules {

    static final String PT = "PT", CEREMONY = "CEREMONY";
    /** 행사 코드(PrepSteps.ORDER 순서). */
    static final List<String> EVENTS = Collections.unmodifiableList(Arrays.asList(
            PrepSteps.FIN_COMMITTEE, PrepSteps.BIZ_COMMITTEE, PrepSteps.BOARD, PT, CEREMONY));
    /** 판정·개최일을 stagesView 에서 읽는 행사(위원회 2·이사회). */
    static final List<String> STAGE_EVENTS = Collections.unmodifiableList(Arrays.asList(
            PrepSteps.FIN_COMMITTEE, PrepSteps.BIZ_COMMITTEE, PrepSteps.BOARD));
    /** 쪽지 본문용 이름(서버 값만 — security F4). frontend exechome.js 26행과 같은 이름. */
    static final Map<String, String> LABEL;

    static final String ST_SCHEDULED = "SCHEDULED", ST_TBD = "TBD", ST_UNSET = "UNSET", ST_PAST = "PAST", ST_CANCELLED = "CANCELLED";
    static final String ATTEND_UNSET = "UNSET", ATTEND = "ATTEND", ABSENT = "ABSENT", PENDING = "PENDING";
    static final List<String> ATTEND_CODES = Collections.unmodifiableList(Arrays.asList(ATTEND_UNSET, ATTEND, ABSENT, PENDING));
    private static final String BAD_ATTEND_MSG = "참석은 참석·불참·대기·설정 안 됨 중 하나여야 합니다.";
    static final int DEFAULT_BACK_DAYS = 31, DEFAULT_AHEAD_DAYS = 120, MAX_RANGE_DAYS = 366;
    static final int PLACE_MAX = 100, MEMO_MAX = 500, DEPT_MAX = 10;
    private static final int RAW_TEXT_CAP = 5000, RAW_LIST_CAP = 50;
    static final String REMIND_D7 = "D7", REMIND_D3 = "D3";
    static final String CH_TIME = "TIME", CH_PLACE = "PLACE", CH_CEO = "ATTEND_CEO", CH_EXEC = "ATTEND_EXEC", CH_DEPT = "ATTEND_DEPT", CH_MEMO = "MEMO";
    private static final String DAY = "\\d{4}-\\d{2}-\\d{2}";
    private static final Pattern TIME = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");
    private static final Pattern DEPT_CD = Pattern.compile("[A-Za-z0-9_]{1,30}");
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String BAD_RANGE = "BAD_RANGE";
    private static final String BAD_RANGE_MSG = "조회 기간이 올바르지 않습니다. 시작일과 종료일(yyyy-MM-dd)을 함께, 366일 이내로 보내 주세요.";

    static {
        Map<String, String> l = new LinkedHashMap<String, String>();
        l.put(PrepSteps.FIN_COMMITTEE, "금리승인");   // 12-09·12-11 사용자 — 표시명만. 코드 FIN_COMMITTEE·협의대상 PRICE_COMMITTEE 그대로
        l.put(PrepSteps.BIZ_COMMITTEE, "출연금심의위원회");
        l.put(PrepSteps.BOARD, "이사회");
        l.put(PT, "제안 발표");
        l.put(CEREMONY, "협약식");
        LABEL = Collections.unmodifiableMap(l);
    }

    private EventSchedules() { }

    static boolean isEventStep(String step) { return step != null && EVENTS.contains(step); }

    /** 경로 값 → 행사 코드(정확히 일치할 때만, 아니면 null — 원문을 쓰지 않는다). */
    static String eventOf(String raw) { return raw != null && EVENTS.contains(raw) ? raw : null; }

    /** 감사 TASK_CD(최대 17자, 20자 안). */
    static String auditTask(String ev) { return "EVS_" + ev; }

    /** 시작화면 탭 대상 — ACTIVE 이고 대표(직위 정확히 '대표')·본부장·영업부장. 그 밖(영업팀·영업팀장·대표 아닌 임원·잠긴 계정)은 false. */
    static boolean execViewer(SysUser u) {
        if (u == null || !"ACTIVE".equals(u.getStatus())) { return false; }
        return OrgScope.isCeo(u) || OrgScope.isExecHead(u) || BidAssignmentService.HEAD_ROLE.equals(role(u));
    }

    /** 쓰기 후보 역할 — ACTIVE·임원 아님·영업팀/영업팀장/영업부장(사용자 12-07: 대표·본부장은 보기만, security F1 남은 배정 경로 차단). */
    static boolean mayWriteRole(SysUser u) {
        if (u == null || !"ACTIVE".equals(u.getStatus()) || OrgScope.isExecRole(u)) { return false; }
        String r = role(u);
        return BidAssignmentService.MEMBER_ROLE.equals(r) || BidAssignmentService.LEAD_ROLE.equals(r) || BidAssignmentService.HEAD_ROLE.equals(r);
    }

    /**
     * 12-13 '부장' — 영업부장 + 기관IT 부장(역할 전산팀장 ∧ 부장급 ApproverRules.level ≥ 2 — OrgScope.reach 의 IT 부장 판정과 같은 근거).
     * ACTIVE·임원 아님. IT 팀장(팀장급)·대표 아닌 임원·잠긴 계정은 false. ⚠️ X-Emp-No 자기신고 — 업무 규칙이지 사칭 방지가 아니다.
     */
    static boolean deptHeadRole(SysUser u) {
        if (u == null || !"ACTIVE".equals(u.getStatus()) || OrgScope.isExecRole(u)) { return false; }
        String r = role(u);
        return BidAssignmentService.HEAD_ROLE.equals(r)
                || (OrgScope.IT_LEAD_ROLE.equals(r) && ApproverRules.level(u) >= 2);
    }

    /**
     * 12-13 사용자 — 모든 부장과 본부장은 대표와 같은 행사 목록(전체 목표 건)을 본다. 자기 범위 밖 줄은 칸 제한(in_scope=false).
     * 상세·요약·통째 저장 권한은 넓히지 않는다. 조직 표가 깨진(BROKEN) 동안은 대표도 자기 건만이라 넓히지 않는다(fail-closed).
     * 본부장 = OrgScope.isExecHead(ACTIVE·임원·본부장 직위·DEPT_HEAD 등급 — 대표 아님).
     */
    static boolean sharedEventViewer(SysUser u, OrgScope.Reach reach) {
        return (deptHeadRole(u) || OrgScope.isExecHead(u)) && reach != null && reach.mode != OrgScope.Mode.BROKEN;
    }

    /** 행사 일정 관리 목록을 볼 수 있는 사람 — 영업 계열 + 시작화면 대상(대표·본부장은 can_edit=false 로 보기만) + 12-13 기관IT 부장. */
    static boolean manageViewer(SysUser u) { return mayWriteRole(u) || execViewer(u) || deptHeadRole(u); }

    /**
     * 그 건의 행사를 고칠 수 있는가(사용자 12-07: 담당 영업·그 팀 영업팀장·그 부서 영업부장).
     * 부장은 headLike 가 아니라 DEPT 를 명시(security F2) — 소속 꺼짐(ALL)·BROKEN(SELF) 부장은 담당일 때만.
     * caseInReach = BidAssignmentService.inReach(건, reach) 결과. active = 그 건 활성 담당 사번.
     */
    static boolean canEdit(SysUser me, OrgScope.Reach reach, boolean caseInReach, Set<String> active) {
        if (!mayWriteRole(me)) { return false; }
        if (active.contains(me.getEmpNo())) { return true; }
        if (reach == null) { return false; }
        String r = role(me);
        if (BidAssignmentService.LEAD_ROLE.equals(r) && reach.kind == OrgScope.Kind.TEAM && reach.team != null) {
            for (String e : active) {
                if (reach.team.contains(e)) { return true; }
            }
            return false;
        }
        return BidAssignmentService.HEAD_ROLE.equals(r) && reach.kind == OrgScope.Kind.DEPT && caseInReach;
    }

    /** 내 참석 — 대표 = 대표 칸, 본부장 = 본부장 칸, 영업부장 = 내 부서가 목록에 있으면 ATTEND(없으면 부장 칸이 UNSET·PENDING 일 때 그 값, 그 밖 ABSENT). 그 밖 null. */
    static String myAttend(SysUser me, String ceo, String exec, String dept, List<String> deptCds, String myDept) {
        if (OrgScope.isCeo(me)) { return ceo; }
        if (OrgScope.isExecHead(me)) { return exec; }
        if (deptHeadRole(me)) {
            if (myDept != null && deptCds.contains(myDept)) { return ATTEND; }
            return ATTEND_UNSET.equals(dept) || PENDING.equals(dept) ? dept : ABSENT;
        }
        return null;
    }

    /** 12-08 — 본인 참석 칸 이름(응답 attend_field). 12-12 영업부장 = DEPT_HEAD(내 부서를 부장 칸 부서 목록에 넣고 빼기). */
    static final String FIELD_CEO = "CEO", FIELD_EXEC_HEAD = "EXEC_HEAD", FIELD_DEPT_HEAD = "DEPT_HEAD";

    /**
     * 내 참석 칸 — 대표(OrgScope.isCeo) = CEO, 본부장(isExecHead) = EXEC_HEAD, ACTIVE 영업부장 = DEPT_HEAD, 그 밖 null.
     * 서버 직위 판정(역할·결재 등급·직위)이고 화면이 보낸 칸 이름은 받지 않는다.
     * DEPT_HEAD 는 칸 이름일 뿐 — 그 건을 고칠 수 있는지는 canEdit·deptAttendListed 가 따로 본다(사용자 12-12 '부장도 참석 대상').
     * ⚠️ X-Emp-No 자기신고 — 업무 규칙이지 사칭 방지가 아니다.
     */
    static String myAttendField(SysUser u) {
        if (OrgScope.isCeo(u)) { return FIELD_CEO; }
        if (OrgScope.isExecHead(u)) { return FIELD_EXEC_HEAD; }
        if (deptHeadRole(u)) {
            return FIELD_DEPT_HEAD;
        }
        return null;
    }

    /**
     * 12-12 부장 '내 부서' — 범위 밖 참석 줄 경로: 소속 켜짐 DEPT 부장이고, 부장 칸이 ATTEND 이며 목록에 내 부서가 있다.
     * (ExecHomeService.attendExtra 가 그 줄을 싣는 조건과 같다 — 이 경로로는 사실상 빼기만 된다.)
     */
    static boolean deptAttendListed(OrgScope.Reach reach, String myDept, String deptCd, List<String> cds) {
        return myDept != null && reach != null && reach.kind == OrgScope.Kind.DEPT && reach.mode == OrgScope.Mode.ON
                && ATTEND.equals(deptCd) && cds != null && cds.contains(myDept);
    }

    /** 12-12 부장 '내 부서' 참석 값 — 참석·불참만(대기·미선택은 부서 목록 모델에 없다). 입력값을 되풀이하지 않는다. */
    static String deptAttendRequired(String raw) {
        if (!ATTEND.equals(raw) && !ABSENT.equals(raw)) {
            throw coded(400, "BAD_ATTEND", "부장 참석은 참석·불참 중 하나를 골라 주세요.");
        }
        return raw;
    }

    /** 12-12 부서 코드 모양(통째 저장과 같은 규칙) — 서버가 정한 myDept 도 ATTEND 로 넣기 전에 검사한다(security S2). */
    static boolean validDeptCd(String cd) { return cd != null && DEPT_CD.matcher(cd).matches(); }

    /** 12-12 부장 '내 부서' 병합 — ATTEND = 내 부서를 더함(이미 10개면 400 BAD_DEPT), ABSENT = 뺌. 다른 부서·순서는 그대로. */
    static List<String> mergeMyDept(List<String> cur, String myDept, String attend) {
        List<String> out = new ArrayList<String>(cur);
        if (ATTEND.equals(attend)) {
            if (!out.contains(myDept)) {
                if (out.size() >= DEPT_MAX) { throw badDept(); }
                out.add(myDept);
            }
        } else {
            out.remove(myDept);
        }
        return out;
    }

    /** 병합 뒤 부장 칸 코드 — 부서가 있으면 ATTEND, 없으면 ABSENT('참석 ⇔ 부서 1개 이상' 규칙 유지). */
    static String deptCodeOf(List<String> cds) { return cds.isEmpty() ? ABSENT : ATTEND; }

    /** '내 참석' 값 — 미선택은 초기 표시이며 저장할 수 없다. */
    static String attendRequired(String raw) {
        if (raw == null || ATTEND_UNSET.equals(raw) || !ATTEND_CODES.contains(raw)) {
            throw coded(400, "BAD_ATTEND", "참석·불참·대기 중 하나를 골라 주세요.");
        }
        return raw;
    }

    /** PT·협약식은 현황표의 명시적인 비대상 표시를 따른다. */
    static boolean nonTargetMark(String event, String mark) {
        return (PT.equals(event) || CEREMONY.equals(event)) && PrepBoardService.NA.equals(mark);
    }

    /** '입찰 및 협약 완료된 건' = 협약 완료 + 미선정(사용자 12-07). */
    static boolean completed(String caseStatus) {
        return PrepStage5.ST_CONTRACTED.equals(caseStatus) || PrepStage5.ST_DROPPED.equals(caseStatus);
    }

    /** 앞 10자리가 yyyy-MM-dd 면 그 값, 아니면 null(원문을 내보내지 않는다). */
    static String ymd(String s) {
        if (s == null || s.length() < 10) { return null; }
        String d = s.substring(0, 10);
        return d.matches(DAY) ? d : null;
    }

    /** 저장 시각(UTC ISO, Times.nowIso) → KST 날짜. 형식 밖이면 앞 10자리. */
    static String kstDay(String iso) {
        if (iso == null) { return null; }
        try {
            return OffsetDateTime.parse(iso).atZoneSameInstant(KST).toLocalDate().toString();
        } catch (DateTimeParseException e) {
            return ymd(iso);
        }
    }

    /** 화면 '수정일자' — 시각·장소·참석·메모 개정과 예정일(plan) 개정 중 늦은 날(KST). 둘 다 없으면 null. */
    static String modifiedOn(String schedSavedAt, String planSavedAt) {
        String a = kstDay(schedSavedAt), b = kstDay(planSavedAt);
        if (a == null) { return b; }
        if (b == null) { return a; }
        return a.compareTo(b) >= 0 ? a : b;
    }

    /**
     * 조회 기간 {from, to}. 둘 다 없으면 오늘−31일 ~ 오늘+120일. 하나만 있으면 400.
     * 엄격한 yyyy-MM-dd(2026-02-30 거부·앞뒤 공백 거부), from ≤ to, 간격 366일 이하. 오류 문구에 입력값을 싣지 않는다(security F10).
     */
    static String[] range(String fromRaw, String toRaw, String today) {
        if (fromRaw == null && toRaw == null) {
            LocalDate t = LocalDate.parse(today);
            return new String[]{t.minusDays(DEFAULT_BACK_DAYS).toString(), t.plusDays(DEFAULT_AHEAD_DAYS).toString()};
        }
        if (fromRaw == null || toRaw == null) { throw badRange(); }
        LocalDate f = day(fromRaw), t = day(toRaw);
        if (f == null || t == null || f.isAfter(t) || ChronoUnit.DAYS.between(f, t) > MAX_RANGE_DAYS) { throw badRange(); }
        return new String[]{f.toString(), t.toString()};
    }

    private static LocalDate day(String raw) {
        if (!raw.matches(DAY)) { return null; }
        try {
            return LocalDate.parse(raw);   // ISO_LOCAL_DATE = STRICT
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** 행 상태 — 미선정 건의 지나지 않은 행사는 CANCELLED, 날짜 없음은 TBD(미정 체크)/UNSET, 그 밖 PAST/SCHEDULED. */
    static String eventStatus(String date, boolean tbd, String today, String caseStatus) {
        boolean past = date != null && date.compareTo(today) < 0;
        if (!past && PrepStage5.ST_DROPPED.equals(caseStatus)) { return ST_CANCELLED; }
        if (date == null) { return tbd ? ST_TBD : ST_UNSET; }
        return past ? ST_PAST : ST_SCHEDULED;
    }

    /** 날짜 없는 행을 보일지 — 위원회·이사회는'대상'으로 고른 단계이거나 미정 체크일 때만. PT·협약식은 날짜가 생기기 전에는 보이지 않는다(미정 행 쏟아짐 방지, 팀 결정). */
    static boolean undatedVisible(String step, String holdCd, boolean tbd) {
        if (PT.equals(step) || CEREMONY.equals(step)) { return false; }
        return tbd || PrepSteps.H_TARGET.equals(holdCd);
    }

    /** 오늘 이후(오늘 포함) 가장 이른 행사 {코드, 날짜} — 없으면 null. dates = 행사 → yyyy-MM-dd(대상 아님 단계는 호출자가 뺀다). */
    static String[] nextEvent(Map<String, String> dates, String today) {
        String[] best = null;
        for (String ev : EVENTS) {
            String d = dates.get(ev);
            if (d != null && d.compareTo(today) >= 0 && (best == null || d.compareTo(best[1]) < 0)) {
                best = new String[]{ev, d};
            }
        }
        return best;
    }

    // ── ② 입력 검증 ──────────────────────────────────────────────────

    /** 검증을 마친 값. */
    static final class Input {
        final String startTime, place, memo, ceo, exec, dept;
        final List<String> deptCds;

        Input(String startTime, String place, String memo, String ceo, String exec, String dept, List<String> deptCds) {
            this.startTime = startTime;
            this.place = place;
            this.memo = memo;
            this.ceo = ceo;
            this.exec = exec;
            this.dept = dept;
            this.deptCds = deptCds;
        }
    }

    static int requiredRevision(EventSchedIn in) {
        if (in == null) { throw coded(400, "BAD_VALUE", "저장할 값이 없습니다."); }
        Integer base = in.getBaseRev();
        if (base == null || base.intValue() < 0) { throw coded(400, "BAD_VALUE", "base_rev가 필요합니다."); }
        return base.intValue();
    }

    /** 통째 바꾸기 입력 검증. 오류 문구에 입력값을 싣지 않는다(F10). */
    static Input validate(EventSchedIn in, Collection<String> deptOptions) {
        String time = normTime(in.getStartTime());
        String place = normPlace(in.getPlace());
        String memo = normMemo(in.getMemo());
        String ceo = attendCd(in.getAttendCeo());
        String exec = attendCd(in.getAttendExecHead());
        String dept = attendCd(in.getAttendDeptHead());
        List<String> cds = deptCds(in.getAttendDeptCds(), deptOptions);
        boolean attend = ATTEND.equals(dept);
        if (attend && cds.isEmpty() || !attend && !cds.isEmpty()) {
            throw coded(400, "BAD_ATTEND", "부장 참석이면 부서를 하나 이상 고르고, 참석이 아니면 부서를 비워 주세요.");
        }
        return new Input(time, place, memo, ceo, exec, dept, cds);
    }

    /**
     * 12-11 기관 상세 PT 저장 — 시각·장소·날짜만 입력을 따르고 참석·메모는 현재 개정 값을 그대로 둔다(통째 바꾸기가 남의 칸을 지우지 않게).
     * 클라이언트가 보낸 참석·메모는 버린다. 시각·장소는 여전히 통째(한쪽만 보내면 다른 쪽이 비워진다 — 프런트는 항상 둘 다 보낸다).
     */
    static EventSchedIn keepOthers(EventSchedIn in, EventSched cur) {
        EventSchedIn o = new EventSchedIn();
        o.setBaseRev(in.getBaseRev());
        o.setStartTime(in.getStartTime());
        o.setPlace(in.getPlace());
        o.setPlanBaseRev(in.getPlanBaseRev());
        o.setPlanDate(in.getPlanDate());
        o.setTbd(in.getTbd());
        if (cur != null) {
            o.setAttendCeo(cur.getAttendCeoCd());
            o.setAttendExecHead(cur.getAttendExecCd());
            o.setAttendDeptHead(cur.getAttendDeptCd());
            o.setAttendDeptCds(splitCds(cur.getAttendDeptCds()));
            o.setMemo(cur.getMemo());
        }
        return o;
    }

    /** 12-14 기관 상세 세 단계 시각 저장 — 참석·메모에 더해 장소도 현재 개정 값을 지킨다(시각만 입력을 따른다). */
    static EventSchedIn keepOthers(EventSchedIn in, EventSched cur, boolean keepPlace) {
        EventSchedIn o = keepOthers(in, cur);
        if (keepPlace) { o.setPlace(cur == null ? null : cur.getPlace()); }
        return o;
    }

    static String normTime(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) { return null; }
        if (!TIME.matcher(s).matches()) { throw coded(400, "BAD_TIME", "시작 시각은 00:00~23:59(HH:mm)로 적어 주세요."); }
        return s;
    }

    /** NFKC 뒤 앞뒤 공백 제거, 제어·서식(양방향·폭 없는 문자)·줄/문단 구분 문자 거부, 100자(코드 포인트) 이하. */
    static String normPlace(String raw) {
        if (raw == null) { return null; }
        if (raw.length() > RAW_TEXT_CAP) { throw badPlace(); }
        String s = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim();
        if (s.isEmpty()) { return null; }
        if (hasBadChar(s, false) || s.codePointCount(0, s.length()) > PLACE_MAX) { throw badPlace(); }
        return s;
    }

    /** 줄바꿈(\n)만 허용하고 그 밖 제어·서식 문자는 거부, 500자 이하. 원문 모양을 지키려고 NFKC 는 하지 않는다. */
    static String normMemo(String raw) {
        if (raw == null) { return null; }
        if (raw.length() > RAW_TEXT_CAP) { throw badMemo(); }
        String s = raw.replace("\r\n", "\n").trim();
        if (s.isEmpty()) { return null; }
        if (hasBadChar(s, true) || s.codePointCount(0, s.length()) > MEMO_MAX) { throw badMemo(); }
        return s;
    }

    static boolean hasBadChar(String s, boolean allowNewline) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (allowNewline && cp == '\n') { continue; }
            int t = Character.getType(cp);
            if (t == Character.CONTROL || t == Character.FORMAT || t == Character.LINE_SEPARATOR
                    || t == Character.PARAGRAPH_SEPARATOR || t == Character.SURROGATE) {
                return true;
            }
        }
        return false;
    }

    static String attendCd(String raw) {
        if (raw == null) { return ATTEND_UNSET; }
        if (!ATTEND_CODES.contains(raw)) { throw coded(400, "BAD_ATTEND", BAD_ATTEND_MSG); }
        return raw;
    }

    /** 부서 코드 — 저장 가능한 부서 목록 안, 겹침은 하나로, 최대 10. */
    static List<String> deptCds(List<String> raw, Collection<String> options) {
        if (raw == null || raw.isEmpty()) { return Collections.emptyList(); }
        if (raw.size() > RAW_LIST_CAP) { throw badDept(); }
        Set<String> out = new LinkedHashSet<String>();
        for (String r : raw) {
            String c = r == null ? "" : r.trim();
            if (!DEPT_CD.matcher(c).matches() || !options.contains(c)) { throw badDept(); }
            out.add(c);
        }
        if (out.size() > DEPT_MAX) { throw badDept(); }
        return new ArrayList<String>(out);
    }

    static List<String> splitCds(String s) {
        if (s == null || s.trim().isEmpty()) { return Collections.emptyList(); }
        List<String> out = new ArrayList<String>();
        for (String p : s.split(",")) {
            String c = p.trim();
            if (!c.isEmpty() && !out.contains(c)) { out.add(c); }
        }
        return out;
    }

    static String joinCds(List<String> cds) {
        return cds == null || cds.isEmpty() ? null : String.join(",", cds);
    }

    /** 현재 개정과 입력의 다른 칸(고정 순서, 쉼표). 같으면 "". 부서는 집합으로 비교(순서만 바뀐 것은 변경 아님). */
    static String changed(EventSched cur, Input v) {
        List<String> ch = new ArrayList<String>();
        if (!eq(cur == null ? null : cur.getStartTime(), v.startTime)) { ch.add(CH_TIME); }
        if (!eq(cur == null ? null : cur.getPlace(), v.place)) { ch.add(CH_PLACE); }
        if (!eq(cur == null ? ATTEND_UNSET : cur.getAttendCeoCd(), v.ceo)) { ch.add(CH_CEO); }
        if (!eq(cur == null ? ATTEND_UNSET : cur.getAttendExecCd(), v.exec)) { ch.add(CH_EXEC); }
        if (!eq(cur == null ? ATTEND_UNSET : cur.getAttendDeptCd(), v.dept)
                || !new HashSet<String>(splitCds(cur == null ? null : cur.getAttendDeptCds())).equals(new HashSet<String>(v.deptCds))) {
            ch.add(CH_DEPT);
        }
        if (!eq(cur == null ? null : cur.getMemo(), v.memo)) { ch.add(CH_MEMO); }
        return String.join(",", ch);
    }

    // ── ④ 예정 날짜 입력 ─────────────────────────────────────────────

    /** 예정 날짜 입력 — touch=false 면 날짜를 건드리지 않는다. */
    static final class DateIn {
        final boolean touch, tbd;
        final String date;
        final int baseRev;

        DateIn(boolean touch, String date, boolean tbd, int baseRev) {
            this.touch = touch;
            this.date = date;
            this.tbd = tbd;
            this.baseRev = baseRev;
        }
    }

    static final DateIn NO_DATE = new DateIn(false, null, false, -1);

    private static final Set<String> NOT_DATE_WORDS = new HashSet<String>(Arrays.asList(
            "update", "validate", "candidate", "mandate", "outdate", "backdate", "antedate", "accommodate"));

    /**
     * 날짜로 보이는 키인가 — camelCase·구분자(_ - . 공백)로 낱말을 나눠 낱말이 date/dates 이거나 date 로 시작·끝나면 true.
     * 'update'·'updated_by'·'validate' 같은 낱말 속 우연한 date 는 아니다(NEXT 190 ①). 예: event_date, eventDate, planDate, startdate, date_from.
     */
    static boolean isDateKey(String key) {
        if (key == null) { return false; }
        String spaced = key.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(java.util.Locale.ROOT);
        for (String t : spaced.split("[^a-z0-9]+")) {
            if (t.isEmpty() || NOT_DATE_WORDS.contains(t)) { continue; }
            if (t.equals("date") || t.equals("dates") || t.startsWith("date") && !t.equals("dated") || t.endsWith("date")) { return true; }
        }
        return false;
    }

    /**
     * plan-dates PUT 과 같은 규칙: 미정은 세 단계(위원회 2·이사회)만, 미정이면 날짜 비움, 날짜는 PrepPlanService.parseDate(엄격·1년 전~3년 뒤).
     * plan_base_rev 가 있으면 날짜가 있거나 tbd=true 여야 한다 — 날짜 키 누락으로 정본이 지워지지 않게(security S2, 지우기는 기관 상세에서). 입력값을 되풀이하지 않는다.
     */
    static DateIn validateDate(EventSchedIn in, String ev) {
        if (in == null) { return NO_DATE; }
        if (in.isUnknownOverflow()) { throw coded(400, "BAD_VALUE", "알 수 없는 항목이 너무 많습니다."); }
        for (String k : in.getUnknownKeys()) {
            if (isDateKey(k)) {
                throw coded(400, "UNKNOWN_DATE_KEY", "예정 날짜는 plan_date와 plan_base_rev로 보내 주세요.");   // 보낸 키·값은 되풀이하지 않는다
            }
        }
        if (in.getPlanBaseRev() == null) { return NO_DATE; }
        int base = in.getPlanBaseRev().intValue();
        if (base < 0) { throw coded(400, "BAD_VALUE", "plan_base_rev가 올바르지 않습니다."); }
        boolean tbd = Boolean.TRUE.equals(in.getTbd());
        if (tbd && !PrepSteps.isStageStep(ev)) { throw coded(400, "TBD_NOT_ALLOWED", "이 행사는 미정을 고를 수 없습니다."); }
        String date = PrepPlanService.parseDate(in.getPlanDate());
        if (tbd && date != null) { throw coded(400, "BAD_VALUE", "미정이면 날짜를 비워야 합니다."); }
        if (!tbd && date == null) { throw coded(400, "DATE_REQUIRED", "예정 날짜를 적어 주세요. 날짜를 지우는 것은 기관 상세에서 합니다."); }
        return new DateIn(true, date, tbd, base);
    }

    // ── ② 미기입 쪽지 ────────────────────────────────────────────────

    /** 남은 날 → 단계: 0~3 D3, 4~7 D7, 그 밖 null(처음 훑는 날이 이미 D-2 면 D3 만). */
    static String remindStage(long days) {
        if (days < 0 || days > 7) { return null; }
        return days <= 3 ? REMIND_D3 : REMIND_D7;
    }

    /** 미기입 = 시각 또는 장소가 비었다(사용자 12-07 '시각·장소가 비면'). 참석은 보지 않는다. */
    static boolean missing(EventSched es) {
        return es == null || es.getStartTime() == null || es.getPlace() == null;
    }

    // ── 공통 ───────────────────────────────────────────────────────

    static ApiException badRange() { return coded(400, BAD_RANGE, BAD_RANGE_MSG); }

    private static ApiException badPlace() { return coded(400, "BAD_PLACE", "장소는 줄바꿈·제어 문자 없이 100자 이내로 적어 주세요."); }

    private static ApiException badMemo() { return coded(400, "BAD_MEMO", "메모는 제어 문자 없이 500자 이내로 적어 주세요."); }

    private static ApiException badDept() { return coded(400, "BAD_DEPT", "부장 참석 부서는 목록에서 10개 이내로 골라 주세요."); }

    static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }

    private static boolean eq(String a, String b) { return a == null ? b == null : a.equals(b); }

    private static String role(SysUser u) { return u.getRole() == null ? "" : u.getRole().trim(); }
}
