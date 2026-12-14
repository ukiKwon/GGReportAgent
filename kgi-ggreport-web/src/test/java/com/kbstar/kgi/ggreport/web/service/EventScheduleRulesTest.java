package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.EventSchedIn;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * NEXT 151 커밋 ② 순수 규칙(스프링 없음) — 입력 검증(security F10), 쓰기 권한(canEdit, F1·F2), 내 참석, 쪽지 단계, 바뀐 칸, 수정일자, 쪽지 본문(F4).
 * 사용자·사번은 모두 가상.
 */
public class EventScheduleRulesTest {

    private static final Set<String> NONE = Collections.<String>emptySet();
    private static final List<String> OPTIONS = Arrays.asList("D_INST_SALES", "D_INST_IT", "D_INST_BIZ");

    private static SysUser user(String emp, String role, String pos, String grade, String status) {
        SysUser u = new SysUser();
        u.setEmpNo(emp);
        u.setRole(role);
        u.setPositionTitle(pos);
        u.setApprovalGrade(grade);
        u.setStatus(status);
        return u;
    }

    private static SysUser member(String emp) { return user(emp, BidAssignmentService.MEMBER_ROLE, "대리", "NONE", "ACTIVE"); }

    private static SysUser lead(String emp) { return user(emp, BidAssignmentService.LEAD_ROLE, "팀장", "TEAM_LEAD", "ACTIVE"); }

    private static SysUser head(String emp) { return user(emp, BidAssignmentService.HEAD_ROLE, "부장", "DEPT_HEAD", "ACTIVE"); }

    private static Set<String> set(String... v) { return new HashSet<String>(Arrays.asList(v)); }

    private static OrgScope.Reach teamReach(String... team) {
        return new OrgScope.Reach(OrgScope.Kind.TEAM, OrgScope.Mode.ON, set(team), set("D1"), set(), Collections.<String>emptySet(), null, null);
    }

    private static OrgScope.Reach deptReach(String dept) {
        return new OrgScope.Reach(OrgScope.Kind.DEPT, OrgScope.Mode.ON, null, set(dept), set(), Collections.<String>emptySet(), null, null);
    }

    private static OrgScope.Reach allReach() {
        return new OrgScope.Reach(OrgScope.Kind.ALL, OrgScope.Mode.OFF, null, null, null, Collections.<String>emptySet(), null, null);
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) { sb.append(c); }
        return sb.toString();
    }

    private static void expectCode(String code, Runnable r) {
        try {
            r.run();
            fail("400 " + code + " 이어야 한다");
        } catch (ApiException e) {
            assertEquals(400, e.getStatus());
            Map<?, ?> d = (Map<?, ?>) e.getDetailObject();
            assertEquals(code, d.get("code"));
        }
    }

    private static EventSchedIn in(String dept, String... cds) {
        EventSchedIn i = new EventSchedIn();
        i.setBaseRev(0);
        i.setAttendDeptHead(dept);
        i.setAttendDeptCds(cds == null ? null : Arrays.asList(cds));
        return i;
    }

    @Test
    public void 시각은_HH_mm_24시만() {
        assertEquals("09:30", EventSchedules.normTime("09:30"));
        assertEquals("00:00", EventSchedules.normTime("00:00"));
        assertEquals("23:59", EventSchedules.normTime(" 23:59 "));
        for (final String bad : new String[]{"24:00", "9:00", "12:60", "0930", "09:30:00"}) {
            expectCode("BAD_TIME", new Runnable() { public void run() { EventSchedules.normTime(bad); } });
        }
        assertNull(EventSchedules.normTime("  "));
        assertNull(EventSchedules.normTime(null));
    }

    @Test
    public void 장소는_제어_양방향_폭없는_문자와_100자_초과를_거부한다() {
        String rlo = "본점" + (char) 0x202E + "회의실";   // 오른쪽→왼쪽 덮어쓰기(양방향 서식 문자)
        String zwsp = "본점" + (char) 0x200B + "회의실";  // 폭 없는 공백
        for (final String bad : new String[]{rlo, zwsp, "줄\n바꿈", "탭\t문자", repeat('가', 101)}) {
            expectCode("BAD_PLACE", new Runnable() { public void run() { EventSchedules.normPlace(bad); } });
        }
        assertEquals(100, EventSchedules.normPlace(repeat('가', 100)).length());
        assertEquals("본점 회의실", EventSchedules.normPlace("  본점 회의실 "));
        assertNull(EventSchedules.normPlace("   "));
        assertNull(EventSchedules.normPlace(null));
    }

    @Test
    public void 메모는_줄바꿈만_허용하고_500자_이하() {
        assertEquals("첫 줄\n둘째 줄", EventSchedules.normMemo("첫 줄\n둘째 줄"));
        assertEquals("첫 줄\n둘째 줄", EventSchedules.normMemo("첫 줄\r\n둘째 줄"));
        assertEquals(500, EventSchedules.normMemo(repeat('가', 500)).length());
        expectCode("BAD_MEMO", new Runnable() { public void run() { EventSchedules.normMemo("가\u0007나"); } });
        expectCode("BAD_MEMO", new Runnable() { public void run() { EventSchedules.normMemo(repeat('가', 501)); } });
        assertNull(EventSchedules.normMemo(" \n "));
    }

    @Test
    public void 참석_코드와_부서_목록_규칙() {
        expectCode("BAD_ATTEND", new Runnable() { public void run() { EventSchedules.validate(in("YES"), OPTIONS); } });
        expectCode("BAD_ATTEND", new Runnable() { public void run() { EventSchedules.validate(in("ATTEND"), OPTIONS); } });
        expectCode("BAD_ATTEND", new Runnable() { public void run() { EventSchedules.validate(in("ABSENT", "D_INST_SALES"), OPTIONS); } });
        expectCode("BAD_ATTEND", new Runnable() { public void run() { EventSchedules.validate(in("UNSET", "D_INST_SALES"), OPTIONS); } });
        expectCode("BAD_DEPT", new Runnable() { public void run() { EventSchedules.validate(in("ATTEND", "NOPE"), OPTIONS); } });
        EventSchedules.Input ok = EventSchedules.validate(in("ATTEND", "D_INST_SALES", "D_INST_SALES"), OPTIONS);
        assertEquals(1, ok.deptCds.size());
        assertEquals("UNSET", ok.ceo);
        EventSchedIn noBase = in("UNSET");
        noBase.setBaseRev(null);
        final EventSchedIn nb = noBase;
        expectCode("BAD_VALUE", new Runnable() { public void run() { EventSchedules.requiredRevision(nb); } });
        expectCode("BAD_VALUE", new Runnable() { public void run() { EventSchedules.requiredRevision(null); } });
    }

    @Test
    public void 고칠_수_있는_사람은_담당_같은_팀_팀장_같은_부서_부장뿐() {
        // 담당 팀원은 T, 비담당 팀원은 F
        assertTrue(EventSchedules.canEdit(member("T1"), teamReach("T1", "T2"), true, set("T1")));
        assertFalse(EventSchedules.canEdit(member("T2"), teamReach("T1", "T2"), true, set("T1")));
        // 팀에 담당이 있는 팀장 T, 없는 팀장 F
        assertTrue(EventSchedules.canEdit(lead("L1"), teamReach("L1", "T1"), true, set("T1")));
        assertFalse(EventSchedules.canEdit(lead("L1"), teamReach("L1", "T1"), true, set("X9")));
        assertTrue(EventSchedules.canEdit(lead("L1"), teamReach("L1", "T1"), true, set("L1")));   // 팀장 본인이 담당
        // DEPT 부장은 건이 범위 안이면 T, 밖이면 F
        assertTrue(EventSchedules.canEdit(head("H1"), deptReach("D1"), true, NONE));
        assertFalse(EventSchedules.canEdit(head("H1"), deptReach("D1"), false, NONE));
        // 소속 꺼짐(ALL) 부장은 담당일 때만(security F2)
        assertFalse(EventSchedules.canEdit(head("H1"), allReach(), true, NONE));
        assertTrue(EventSchedules.canEdit(head("H1"), allReach(), true, set("H1")));
        // 대표·본부장은 담당으로 남아 있어도 F(security F1)
        SysUser ceo = user("C1", "임원", "대표", "EXECUTIVE", "ACTIVE");
        SysUser exec = user("E1", "임원", "본부장", "DEPT_HEAD", "ACTIVE");
        assertFalse(EventSchedules.canEdit(ceo, allReach(), true, set("C1")));
        assertFalse(EventSchedules.canEdit(exec, deptReach("D1"), true, set("E1")));
        // 전산팀장은 담당이어도 F
        assertFalse(EventSchedules.canEdit(user("I1", "전산팀장", "부장", "DEPT_HEAD", "ACTIVE"), teamReach("I1"), true, set("I1")));
        // 잠긴 계정은 담당이어도 F
        assertFalse(EventSchedules.canEdit(user("T1", BidAssignmentService.MEMBER_ROLE, "대리", "NONE", "LOCKED"), teamReach("T1"), true, set("T1")));
        assertFalse(EventSchedules.canEdit(null, teamReach("T1"), true, set("T1")));
        assertFalse(EventSchedules.canEdit(member("T1"), null, true, NONE));
    }

    private static EventSchedIn dateIn(Integer planBase, String date, Boolean tbd) {
        EventSchedIn i = new EventSchedIn();
        i.setBaseRev(0);
        i.setPlanBaseRev(planBase);
        i.setPlanDate(date);
        i.setTbd(tbd);
        return i;
    }

    private static void expectDateCode(final String code, final EventSchedIn in, final String ev) {
        expectCode(code, new Runnable() { public void run() { EventSchedules.validateDate(in, ev); } });
    }

    @Test
    public void 날짜는_plan_base_rev가_없으면_건드리지_않는다() {
        assertFalse(EventSchedules.validateDate(dateIn(null, "2030-01-01", null), "PT").touch);
        assertFalse(EventSchedules.validateDate(null, "PT").touch);
        EventSchedules.DateIn d = EventSchedules.validateDate(dateIn(2, EventScheduleRulesTest.today(5), null), "PT");
        assertTrue(d.touch);
        assertEquals(2, d.baseRev);
        assertEquals(EventScheduleRulesTest.today(5), d.date);
        assertFalse(d.tbd);
    }

    private static String today(int plus) {
        return java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).plusDays(plus).toString();
    }

    @Test
    public void 날짜_입력_오류는_400_코드로_거부한다() {
        expectDateCode("BAD_VALUE", dateIn(-1, today(5), null), "PT");                 // plan_base_rev 음수
        expectDateCode("TBD_NOT_ALLOWED", dateIn(0, null, Boolean.TRUE), "PT");         // 미정은 세 단계만
        expectDateCode("TBD_NOT_ALLOWED", dateIn(0, null, Boolean.TRUE), "RATE_PRE");
        expectDateCode("TBD_NOT_ALLOWED", dateIn(0, null, Boolean.TRUE), "CEREMONY");
        expectDateCode("BAD_VALUE", dateIn(0, today(5), Boolean.TRUE), "BOARD");        // 미정 + 날짜
        expectDateCode("BAD_DATE", dateIn(0, "2026-02-30", null), "PT");
        expectDateCode("BAD_DATE", dateIn(0, "abc", null), "PT");
    }

    @Test
    public void update_키는_날짜_검사로_막히지_않는다() {
        for (String k : new String[]{"update", "updated_by", "updatedBy", "validate", "candidate", "mandate", "memo2"}) {
            EventSchedIn in = dateIn(null, null, null);
            in.putUnknown(k, "x");
            assertFalse(k, EventSchedules.isDateKey(k));
            assertFalse(k, EventSchedules.validateDate(in, "PT").touch);
        }
    }

    @Test
    public void 진짜_날짜_키는_여전히_검사한다() {
        for (String k : new String[]{"date", "event_date", "eventDate", "EventDate", "planDate2", "startdate", "date_from", "dates", "plan-date", "DATE"}) {
            assertTrue(k, EventSchedules.isDateKey(k));
            EventSchedIn in = dateIn(null, null, null);
            in.putUnknown(k, "2030-01-01");
            expectDateCode("UNKNOWN_DATE_KEY", in, "PT");
        }
    }

    @Test
    public void 알_수_없는_키는_이름만_보관하고_50개_상한을_넘으면_400() {
        EventSchedIn in = dateIn(null, null, null);
        for (int i = 0; i < EventSchedIn.UNKNOWN_KEYS_MAX; i++) { in.putUnknown("x" + i, "v"); }
        assertEquals(EventSchedIn.UNKNOWN_KEYS_MAX, in.getUnknownKeys().size());
        in.putUnknown("x0", "again");                                   // 같은 키는 상한에 걸리지 않는다
        assertFalse(in.isUnknownOverflow());
        assertFalse(EventSchedules.validateDate(in, "PT").touch);
        in.putUnknown("one_more", "v");
        assertTrue(in.isUnknownOverflow());
        assertEquals(EventSchedIn.UNKNOWN_KEYS_MAX, in.getUnknownKeys().size());
        expectDateCode("BAD_VALUE", in, "PT");
    }

    @Test
    public void 날짜를_지우는_입력은_DATE_REQUIRED_미정만_날짜_없이_통과() {
        expectDateCode("DATE_REQUIRED", dateIn(0, null, null), "PT");       // plan_date 키 누락(S2)
        expectDateCode("DATE_REQUIRED", dateIn(0, "  ", Boolean.FALSE), "BOARD");
        for (String ev : new String[]{"FIN_COMMITTEE", "BIZ_COMMITTEE", "BOARD"}) {
            EventSchedules.DateIn d = EventSchedules.validateDate(dateIn(0, "", Boolean.TRUE), ev);
            assertTrue(d.touch);
            assertTrue(d.tbd);
            assertNull(d.date);
        }
    }

    @Test
    public void 쓰기_후보_역할과_관리_목록_열람_대상() {
        assertTrue(EventSchedules.mayWriteRole(member("T1")));
        assertTrue(EventSchedules.mayWriteRole(lead("L1")));
        assertTrue(EventSchedules.mayWriteRole(head("H1")));
        assertFalse(EventSchedules.mayWriteRole(user("C1", "임원", "대표", "EXECUTIVE", "ACTIVE")));
        assertFalse(EventSchedules.mayWriteRole(user("E1", "임원", "본부장", "DEPT_HEAD", "ACTIVE")));
        assertFalse(EventSchedules.mayWriteRole(user("T1", BidAssignmentService.MEMBER_ROLE, "대리", "NONE", "LOCKED")));
        assertFalse(EventSchedules.mayWriteRole(null));
        assertTrue(EventSchedules.manageViewer(user("C1", "임원", "대표", "EXECUTIVE", "ACTIVE")));
        assertTrue(EventSchedules.manageViewer(user("E1", "임원", "본부장", "DEPT_HEAD", "ACTIVE")));
        assertTrue(EventSchedules.manageViewer(member("T1")));
        // 12-13 — 기관IT 부장(전산팀장 ∧ 부장급)은 영업부장처럼 열람 대상. IT 팀장·잠긴 IT 부장은 아니다.
        assertTrue(EventSchedules.manageViewer(user("I1", "전산팀장", "부장", "DEPT_HEAD", "ACTIVE")));
        assertFalse(EventSchedules.manageViewer(user("I2", "전산팀장", "팀장", "TEAM_LEAD", "ACTIVE")));
        assertFalse(EventSchedules.manageViewer(user("I3", "전산팀장", "부장", "DEPT_HEAD", "LOCKED")));
    }

    @Test
    public void 부장_판정은_영업부장과_IT_부장만_그_밖은_아니다() {
        assertTrue(EventSchedules.deptHeadRole(head("H1")));
        assertTrue(EventSchedules.deptHeadRole(user("I1", "전산팀장", "부장", "DEPT_HEAD", "ACTIVE")));
        assertFalse(EventSchedules.deptHeadRole(user("I2", "전산팀장", "팀장", "TEAM_LEAD", "ACTIVE")));
        assertFalse(EventSchedules.deptHeadRole(user("H2", BidAssignmentService.HEAD_ROLE, "부장", "DEPT_HEAD", "LOCKED")));
        assertFalse(EventSchedules.deptHeadRole(user("E1", "임원", "본부장", "DEPT_HEAD", "ACTIVE")));
        assertFalse(EventSchedules.deptHeadRole(lead("L1")));
        assertFalse(EventSchedules.deptHeadRole(member("T1")));
        assertFalse(EventSchedules.deptHeadRole(null));
        assertEquals("DEPT_HEAD", EventSchedules.myAttendField(user("I1", "전산팀장", "부장", "DEPT_HEAD", "ACTIVE")));
        assertNull(EventSchedules.myAttendField(user("I2", "전산팀장", "팀장", "TEAM_LEAD", "ACTIVE")));
    }

    @Test
    public void 공유_목록은_부장_IT부장_본부장에게만_그리고_BROKEN_이면_닫힌다() {
        SysUser exec = user("E1", "임원", "본부장", "DEPT_HEAD", "ACTIVE");
        SysUser ceo = user("C1", "임원", "대표", "EXECUTIVE", "ACTIVE");
        SysUser it = user("I1", "전산팀장", "부장", "DEPT_HEAD", "ACTIVE");
        OrgScope.Reach on = deptReach("D1");
        OrgScope.Reach broken = new OrgScope.Reach(OrgScope.Kind.SELF, OrgScope.Mode.BROKEN, null, Collections.<String>emptySet(), Collections.<String>emptySet(), Collections.<String>emptySet(), null, null);
        assertTrue(EventSchedules.sharedEventViewer(head("H1"), on));
        assertTrue(EventSchedules.sharedEventViewer(it, on));
        assertTrue(EventSchedules.sharedEventViewer(exec, on));
        assertFalse("대표는 이미 전체 범위라 공유 스위치 대상이 아니다", EventSchedules.sharedEventViewer(ceo, on));
        assertFalse(EventSchedules.sharedEventViewer(lead("L1"), on));
        assertFalse(EventSchedules.sharedEventViewer(member("T1"), on));
        assertFalse(EventSchedules.sharedEventViewer(user("E2", "임원", "본부장", "DEPT_HEAD", "LOCKED"), on));
        assertFalse(EventSchedules.sharedEventViewer(head("H1"), broken));
        assertFalse(EventSchedules.sharedEventViewer(exec, broken));
        assertFalse(EventSchedules.sharedEventViewer(head("H1"), null));
    }

    @Test
    public void 내_참석은_대표_본부장_칸과_부장_부서로_정한다() {
        SysUser ceo = user("C1", "임원", "대표", "EXECUTIVE", "ACTIVE");
        SysUser exec = user("E1", "임원", "본부장", "DEPT_HEAD", "ACTIVE");
        List<String> none = Collections.<String>emptyList();
        assertEquals("ATTEND", EventSchedules.myAttend(ceo, "ATTEND", "ABSENT", "UNSET", none, null));
        assertEquals("ABSENT", EventSchedules.myAttend(exec, "ATTEND", "ABSENT", "UNSET", none, null));
        SysUser h = head("H1");
        assertEquals("ATTEND", EventSchedules.myAttend(h, "UNSET", "UNSET", "ATTEND", Arrays.asList("D1"), "D1"));
        assertEquals("ABSENT", EventSchedules.myAttend(h, "UNSET", "UNSET", "ATTEND", Arrays.asList("D2"), "D1"));
        assertEquals("UNSET", EventSchedules.myAttend(h, "UNSET", "UNSET", "UNSET", none, "D1"));
        assertEquals("ABSENT", EventSchedules.myAttend(h, "UNSET", "UNSET", "ABSENT", none, "D1"));
        assertNull(EventSchedules.myAttend(member("T1"), "ATTEND", "ATTEND", "ATTEND", Arrays.asList("D1"), "D1"));
    }

    @Test
    public void 부장_내_부서_참석_칸_이름은_활성_영업부장만_DEPT_HEAD() {
        assertEquals("DEPT_HEAD", EventSchedules.myAttendField(head("H1")));
        assertNull(EventSchedules.myAttendField(member("T1")));
        assertNull(EventSchedules.myAttendField(lead("L1")));
        assertNull(EventSchedules.myAttendField(user("H2", BidAssignmentService.HEAD_ROLE, "부장", "DEPT_HEAD", "LOCKED")));
        assertNull(EventSchedules.myAttendField(null));
    }

    @Test
    public void 부장_내_부서_병합과_칸_코드() {
        assertEquals(Arrays.asList("A", "B"), EventSchedules.mergeMyDept(Arrays.asList("A"), "B", "ATTEND"));
        assertEquals(Arrays.asList("A"), EventSchedules.mergeMyDept(Arrays.asList("A", "B"), "B", "ABSENT"));
        assertEquals(Arrays.asList("A"), EventSchedules.mergeMyDept(Arrays.asList("A"), "B", "ABSENT"));
        assertEquals(Arrays.asList("A", "B"), EventSchedules.mergeMyDept(Arrays.asList("A", "B"), "B", "ATTEND"));
        final List<String> ten = Arrays.asList("A1", "A2", "A3", "A4", "A5", "A6", "A7", "A8", "A9", "A10");
        expectCode("BAD_DEPT", new Runnable() { public void run() { EventSchedules.mergeMyDept(ten, "B", "ATTEND"); } });
        assertEquals("ABSENT", EventSchedules.deptCodeOf(Collections.<String>emptyList()));
        assertEquals("ATTEND", EventSchedules.deptCodeOf(Arrays.asList("A")));
    }

    @Test
    public void 부장_참석_값은_참석_불참만_입력값을_되풀이하지_않는다() {
        assertEquals("ATTEND", EventSchedules.deptAttendRequired("ATTEND"));
        assertEquals("ABSENT", EventSchedules.deptAttendRequired("ABSENT"));
        for (final String bad : new String[]{"PENDING", "UNSET", null, "XYZ_SECRET"}) {
            try {
                EventSchedules.deptAttendRequired(bad);
                fail("400 BAD_ATTEND 이어야 한다");
            } catch (ApiException e) {
                assertEquals(400, e.getStatus());
                assertFalse(String.valueOf(e.getDetailObject()).contains("XYZ_SECRET"));
            }
        }
    }

    @Test
    public void 부장_범위_밖_줄_조건과_부서_코드_모양() {
        List<String> cds = Arrays.asList("D1", "D2");
        assertTrue(EventSchedules.deptAttendListed(deptReach("D1"), "D1", "ATTEND", cds));
        assertFalse(EventSchedules.deptAttendListed(null, "D1", "ATTEND", cds));
        assertFalse(EventSchedules.deptAttendListed(allReach(), "D1", "ATTEND", cds));
        assertFalse(EventSchedules.deptAttendListed(teamReach("T1"), "D1", "ATTEND", cds));
        assertFalse(EventSchedules.deptAttendListed(deptReach("D1"), "D1", "ABSENT", cds));
        assertFalse(EventSchedules.deptAttendListed(deptReach("D1"), "D9", "ATTEND", cds));
        assertFalse(EventSchedules.deptAttendListed(deptReach("D1"), null, "ATTEND", cds));
        assertTrue(EventSchedules.validDeptCd("D_INST_SALES"));
        assertFalse(EventSchedules.validDeptCd("D,X"));
        assertFalse(EventSchedules.validDeptCd("D-X"));
        assertFalse(EventSchedules.validDeptCd(null));
    }

    @Test
    public void 쪽지_단계는_0_3일_D3_4_7일_D7() {
        assertNull(EventSchedules.remindStage(-1));
        assertEquals("D3", EventSchedules.remindStage(0));
        assertEquals("D3", EventSchedules.remindStage(3));
        assertEquals("D7", EventSchedules.remindStage(4));
        assertEquals("D7", EventSchedules.remindStage(7));
        assertNull(EventSchedules.remindStage(8));
    }

    @Test
    public void 바뀐_칸은_고정_순서이고_부서_순서만_바뀐_것은_변경이_아니다() {
        List<String> noCds = Collections.<String>emptyList();
        EventSchedules.Input blank = new EventSchedules.Input(null, null, null, "UNSET", "UNSET", "UNSET", noCds);
        assertEquals("", EventSchedules.changed(null, blank));
        EventSchedules.Input timeOnly = new EventSchedules.Input("14:00", null, null, "UNSET", "UNSET", "UNSET", noCds);
        assertEquals("TIME", EventSchedules.changed(null, timeOnly));
        EventSchedules.Input many = new EventSchedules.Input("14:00", "본점", "메모", "ATTEND", "ABSENT", "UNSET", noCds);
        assertEquals("TIME,PLACE,ATTEND_CEO,ATTEND_EXEC,MEMO", EventSchedules.changed(null, many));
        EventSched cur = new EventSched();
        cur.setAttendCeoCd("UNSET");
        cur.setAttendExecCd("UNSET");
        cur.setAttendDeptCd("ATTEND");
        cur.setAttendDeptCds("A,B");
        EventSchedules.Input reordered = new EventSchedules.Input(null, null, null, "UNSET", "UNSET", "ATTEND", Arrays.asList("B", "A"));
        assertEquals("", EventSchedules.changed(cur, reordered));
        EventSchedules.Input other = new EventSchedules.Input(null, null, null, "UNSET", "UNSET", "ATTEND", Arrays.asList("A", "C"));
        assertEquals("ATTEND_DEPT", EventSchedules.changed(cur, other));
    }

    @Test
    public void 수정일자는_KST_날짜이고_늦은_쪽() {
        assertEquals("2026-12-07", EventSchedules.modifiedOn("2026-12-06T16:00:00.000000+00:00", null));
        assertEquals("2026-12-07", EventSchedules.modifiedOn(null, "2026-12-06T16:00:00.000000+00:00"));
        assertEquals("2026-12-07", EventSchedules.modifiedOn("2026-12-06T16:00:00.000000+00:00", "2026-12-01T00:00:00.000000+00:00"));
        assertEquals("2026-12-07", EventSchedules.modifiedOn("2026-12-01T00:00:00.000000+00:00", "2026-12-06T16:00:00.000000+00:00"));
        assertNull(EventSchedules.modifiedOn(null, null));
    }

    @Test
    public void 훑기_본문에_장소_메모가_없다() {
        EventRemindService.Due d = new EventRemindService.Due();
        d.inst = "가상기관";
        d.ev = "PT";
        d.date = "2026-12-12";
        d.days = 5;
        String b = EventRemindService.body(d);
        assertTrue(b, b.contains("제안 발표"));
        assertTrue(b, b.contains("D-5"));
        assertTrue(b, b.contains("2026-12-12"));
        assertTrue(b, b.startsWith("[행사 일정 미기입] '가상기관'의 제안 발표(2026-12-12, D-5)"));
        d.days = 0;
        assertTrue(EventRemindService.body(d).contains("오늘"));
        assertEquals("ntf-evr-".length() + 32, EventRemindService.noteId("b", "PT", "2026-12-12", "D7", "1000001").length());
    }

    @Test
    public void 가격결정위원회_단계의_행사_이름은_금리승인이다() {   // 12-09·12-11 사용자 — 코드 FIN_COMMITTEE 는 그대로
        assertEquals("금리승인", EventSchedules.LABEL.get(PrepSteps.FIN_COMMITTEE));
        EventRemindService.Due d = new EventRemindService.Due();
        d.inst = "가상기관";
        d.ev = PrepSteps.FIN_COMMITTEE;
        d.date = "2026-12-12";
        d.days = 3;
        String b = EventRemindService.body(d);
        assertTrue(b, b.startsWith("[행사 일정 미기입] '가상기관'의 금리승인(2026-12-12, D-3)"));
        assertFalse(b, b.contains("가격결정위원회"));
    }
}
