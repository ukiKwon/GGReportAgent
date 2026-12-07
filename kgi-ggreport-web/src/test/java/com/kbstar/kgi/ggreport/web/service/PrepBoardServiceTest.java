package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepBoardIn;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.PrepBoardUiIds;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 대시보드 서비스 단위 시험(NEXT 102) — 협력 객체는 Mockito. U1 PK 방어선, U2 빈 이름, U3 KST 날짜, U4 잠금 순서, U5 행 순서, U6 열 27칸.
 * 저장 서비스의 호출 순서·예외만 본다 — 실제 SQL 은 PrepBoardApiTest 가 H2 위에서 본다.
 */
public class PrepBoardServiceTest {

    private static final String BID = "BID-1";

    private PrepMapper preps;
    private PrepBoardMapper mapper;
    private BidAssignmentService assignments;
    private PrepAudit audit;
    private PrepBoardService svc;
    private TargetLinkService links;
    private SysUser me;
    private BoardUiIds.Ui ui;

    @Before
    public void setUp() {
        preps = mock(PrepMapper.class);
        mapper = mock(PrepBoardMapper.class);
        assignments = mock(BidAssignmentService.class);
        audit = mock(PrepAudit.class);
        links = mock(TargetLinkService.class);
        svc = new PrepBoardService(preps, mapper, mock(PrepService.class), assignments,
                mock(NoticeRoundService.class), audit, mock(ExtCheckMapper.class), mock(com.kbstar.kgi.ggreport.web.mapper.PrepDocMapper.class), links, mock(PrepStageService.class),
                mock(PrepSubmitService.class));
        me = new SysUser();
        me.setEmpNo("3361829");
        me.setName("윤서준");
        me.setRole("영업팀");
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.addHeader(BoardUiIds.H_SCREEN, "prep_dashboard");
        r.addHeader(BoardUiIds.H_BUTTON, "dash_check");
        ui = PrepBoardUiIds.of(r);
        when(preps.selectStateForUpdate(BID)).thenReturn("IN_PROGRESS");
        when(assignments.isActiveAssignee(BID, "3361829")).thenReturn(true);
    }

    private static PrepBoardIn.Check body(String mark, int base) {
        PrepBoardIn.Check c = new PrepBoardIn.Check();
        c.setMarkCd(mark);
        c.setBaseRev(base);
        return c;
    }

    @Test
    public void U1_INSERT가_PK_중복이면_409_STALE_CHECK이고_성공_감사를_남기지_않는다() {
        when(mapper.selectCurrentOne(BID, "FIN_COMMITTEE")).thenReturn(null);
        when(mapper.insertCheck(any(PrepBoardCheck.class))).thenThrow(new DuplicateKeyException("dup"));
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "FIN_COMMITTEE", body("DONE", 0));
            fail("409 가 나와야 한다");
        } catch (ApiException e) {
            assertEquals(409, e.getStatus());
        }
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString(), any(Actor.class), any(BoardUiIds.Ui.class));
    }

    @Test
    public void U2_이름이_비어_있거나_null이면_사번을_이름_칸에_넣는다() {
        for (String name : new String[]{"", "   ", null}) {
            me.setName(name);
            assertEquals("3361829", PrepBoardService.actorName(me));
        }
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 60; i++) { longName.append('가'); }
        me.setName(longName.toString());
        assertEquals(50, PrepBoardService.actorName(me).length());

        me.setName("");
        when(mapper.selectCurrentOne(BID, "ATM")).thenReturn(null);
        svc.save(me, Actor.claimed("3361829"), ui, BID, "ATM", body("DONE", 0));
        ArgumentCaptor<PrepBoardCheck> cap = ArgumentCaptor.forClass(PrepBoardCheck.class);
        verify(mapper).insertCheck(cap.capture());
        assertEquals("3361829", cap.getValue().getActorName());
    }

    @Test
    public void U3_UTC_시각은_한국_날짜로_바꾸고_읽을_수_없으면_null이다() {
        assertEquals("2026-11-23", PrepBoardService.kstDate("2026-11-22T16:30:00.000000+00:00"));
        assertEquals("2026-11-22", PrepBoardService.kstDate("2026-11-22T14:59:59+00:00"));
        assertNull(PrepBoardService.kstDate("x"));
        assertNull(PrepBoardService.kstDate(null));
        assertNull(PrepBoardService.kstDate("  "));
    }

    @Test
    public void U4_건_행_잠금이_담당_검사보다_먼저_불린다() {
        when(mapper.selectCurrentOne(BID, "ATM")).thenReturn(null);
        svc.save(me, Actor.claimed("3361829"), ui, BID, "ATM", body("DONE", 0));
        InOrder o = inOrder(preps, assignments, mapper);
        o.verify(preps).selectStateForUpdate(BID);
        o.verify(assignments).isActiveAssignee(BID, "3361829");
        o.verify(mapper).selectCurrentOne(BID, "ATM");
    }

    private static PrepBoardCheck markRow(String bid, String col, int rev, String mark) {
        PrepBoardCheck c = new PrepBoardCheck();
        c.setBidCaseId(bid); c.setColCd(col); c.setRevNo(rev); c.setMarkCd(mark);
        return c;
    }

    /** C1 설정 — 건 BID 가 기관 I1 의 진행 중 건이고 결과발표가 LOST(끝남), 같은 기관에 다른 건 B2 가 있다. */
    private void c1Setup() {
        BidPrep lk = new BidPrep();
        lk.setInstitutionId("I1");
        lk.setStateCd("IN_PROGRESS");
        when(preps.lockPrep(BID)).thenReturn(lk);
        when(preps.lockInstitution("I1")).thenReturn("I1");
        when(mapper.selectCurrentOne(BID, "RESULT")).thenReturn(markRow(BID, "RESULT", 1, "LOST"));
        when(preps.selectStageMarksOf(BID)).thenReturn(java.util.Arrays.asList(markRow(BID, "RESULT", 1, "LOST")));
        when(preps.selectActiveCaseIdsByInstitution("I1")).thenReturn(java.util.Arrays.asList(BID, "B2"));
    }

    @Test
    public void C1_끝난_건을_되돌리는데_연결이_없고_같은_기관_같은_대상에_진행_중_건이_있으면_409_REOPEN_BLOCKED이고_저장하지_않는다() {
        c1Setup();
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", body("NONE", 1));
            fail("409 가 나와야 한다");
        } catch (ApiException e) {
            assertEquals(409, e.getStatus());
            assertEquals("REOPEN_BLOCKED", code(e));
        }
        verify(mapper, never()).insertCheck(any(PrepBoardCheck.class));
        InOrder o = inOrder(preps, assignments);
        o.verify(preps).lockPrep(BID);
        o.verify(preps).lockInstitution("I1");
        o.verify(assignments).isActiveAssignee(BID, "3361829");
    }

    private static String code(ApiException e) {
        return String.valueOf(((Map<?, ?>) e.getDetailObject()).get("code"));
    }

    private static com.kbstar.kgi.ggreport.web.domain.BidTarget goal(int no, String subj, String aim) {
        com.kbstar.kgi.ggreport.web.domain.BidTarget t = new com.kbstar.kgi.ggreport.web.domain.BidTarget();
        t.setTargetNo(no); t.setBidSubjectCd(subj); t.setAimRankCd(aim);
        return t;
    }

    private static BidPrep caseOf(String subj, String rank) {
        BidPrep s = new BidPrep();
        s.setBidSubjectCd(subj); s.setBidRankCd(rank);
        return s;
    }

    @Test
    public void C1_탈락_건이_목표에_이어진_채_재공고_건이_연결_없이_있어도_같은_대상이면_409다() {
        c1Setup();
        when(links.goalOfCase("I1", BID)).thenReturn(goal(1, "MAIN_BANK", null));   // B2 는 연결 없음, 둘 다 금고·순위 빈 값
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", body("NONE", 1));
            fail("409 가 나와야 한다");
        } catch (ApiException e) {
            assertEquals("REOPEN_BLOCKED", code(e));
        }
    }

    @Test
    public void C1_다른_진행_중_건이_다른_목표_번호에_이어져_있으면_되돌릴_수_있다() {
        c1Setup();
        when(links.goalOfCase("I1", BID)).thenReturn(goal(1, "MAIN_BANK", "FIRST"));
        when(links.goalOfCase("I1", "B2")).thenReturn(goal(2, "MAIN_BANK", "FIRST"));
        svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", body("NONE", 1));
        verify(mapper).insertCheck(any(PrepBoardCheck.class));
    }

    @Test
    public void C1_같은_대상이라도_순위가_다르면_다른_목표라서_통과하고_기타는_이름이_다르면_통과한다() {
        c1Setup();
        when(preps.selectBidSubject(BID)).thenReturn(caseOf("MAIN_BANK", "FIRST"));
        when(preps.selectBidSubject("B2")).thenReturn(caseOf("MAIN_BANK", "SECOND"));
        svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", body("NONE", 1));
        verify(mapper).insertCheck(any(PrepBoardCheck.class));
    }

    @Test
    public void C1_기타_대상은_이름이_같으면_막고_다르면_통과한다() {
        c1Setup();
        BidPrep a = caseOf("ETC", null); a.setBidSubjectEtc("가상업체");
        BidPrep b = caseOf("ETC", null); b.setBidSubjectEtc("다른업체");
        when(preps.selectBidSubject(BID)).thenReturn(a);
        when(preps.selectBidSubject("B2")).thenReturn(b);
        svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", body("NONE", 1));
        verify(mapper).insertCheck(any(PrepBoardCheck.class));
        b.setBidSubjectEtc("가상업체");
        when(mapper.selectCurrentOne(BID, "RESULT")).thenReturn(markRow(BID, "RESULT", 1, "LOST"));
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", body("NONE", 1));
            fail("409 가 나와야 한다");
        } catch (ApiException e) {
            assertEquals("REOPEN_BLOCKED", code(e));
        }
    }

    @Test
    public void C1_탈락에서_선정으로_정정하는_것도_끝남에서_끝나지_않음이라_막는다() {
        c1Setup();
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", body("WON", 1));
            fail("409 가 나와야 한다");
        } catch (ApiException e) {
            assertEquals("REOPEN_BLOCKED", code(e));
        }
        verify(mapper, never()).insertCheck(any(PrepBoardCheck.class));
    }

    @Test
    public void C1_같은_값_저장은_막지_않는다() {
        c1Setup();
        svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", body("LOST", 1));
        verify(mapper, never()).insertCheck(any(PrepBoardCheck.class));
        verify(audit).record(anyString(), eq("DASH_CHECK_SAME"), anyString(), anyString(), anyString(), any(Actor.class), any(BoardUiIds.Ui.class));
    }

    @Test
    public void C1_취소_건의_결과_저장은_기관을_잠그지_않고_담당이_아니면_403이다() {
        BidPrep lk = new BidPrep();
        lk.setInstitutionId("I1");
        lk.setStateCd("CANCELLED");
        when(preps.lockPrep(BID)).thenReturn(lk);
        when(assignments.isActiveAssignee(BID, "3361829")).thenReturn(false);
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", body("LOST", 0));
            fail("403 이 나와야 한다");
        } catch (ApiException e) {
            assertEquals(403, e.getStatus());
        }
        verify(preps, never()).lockInstitution(anyString());
    }

    @Test
    public void C1_같은_기관의_다른_건이_이미_끝났으면_막지_않는다() {
        c1Setup();
        when(preps.selectStageMarksOf("B2")).thenReturn(java.util.Arrays.asList(markRow("B2", "RESULT", 1, "LOST")));
        svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", body("NONE", 1));
        verify(mapper).insertCheck(any(PrepBoardCheck.class));
    }

    @Test
    public void C1_끝남에_영향이_없는_칸은_기관을_잠그지_않는다() {
        when(mapper.selectCurrentOne(BID, "ATM")).thenReturn(null);
        svc.save(me, Actor.claimed("3361829"), ui, BID, "ATM", body("DONE", 0));
        verify(preps, never()).lockPrep(anyString());
        verify(preps, never()).lockInstitution(anyString());
    }

    @Test
    public void 줄_묶음_열쇠는_이어진_목표_건이_있으면_기관_번호이고_없으면_기관_대상_순위_기타이름이다() {
        BidPrep a = new BidPrep();
        a.setBidCaseId("A"); a.setInstitutionId("I1"); a.setBidSubjectCd("MAIN_BANK"); a.setBidRankCd("FIRST");
        java.util.Map<String, Integer> linked = new java.util.HashMap<String, Integer>();
        assertEquals("I1|MAIN_BANK|FIRST|", PrepBoardService.rowKey(a, linked));
        linked.put("A", 3);
        assertEquals("I1#3", PrepBoardService.rowKey(a, linked));
        BidPrep b = new BidPrep();
        b.setBidCaseId("B"); b.setInstitutionId("I1");   // 대상 없음 = 금고, 순위 없음
        assertEquals("I1|MAIN_BANK||", PrepBoardService.rowKey(b, linked));
        BidPrep c = new BidPrep();
        c.setBidCaseId("C"); c.setInstitutionId("I1"); c.setBidSubjectCd("CORP_CARD"); c.setBidRankCd("SECOND");
        assertFalse(PrepBoardService.rowKey(b, linked).equals(PrepBoardService.rowKey(c, linked)));
    }

    private static BidPrep prep(String name, String due, String confirmedAt) {
        BidPrep p = new BidPrep();
        p.setInstitutionName(name);
        p.setContractEnd(due);
        p.setConfirmedAt(confirmedAt);
        return p;
    }

    @Test
    public void U5_행_순서는_입찰_예정일_오름차순_없으면_맨_뒤_다음_확정_시각_다음_기관_이름이다() {
        BidPrep noDueB = prep("나기관", null, "2026-11-01T00:00:00+00:00");
        BidPrep noDueEmptyA = prep("가기관", "  ", "2026-11-01T00:00:00+00:00");
        BidPrep late = prep("다기관", "2027-03-01", "2026-10-01T00:00:00+00:00");
        BidPrep early = prep("라기관", "2026-12-31", "2026-11-20T00:00:00+00:00");
        BidPrep earlySameDayEarlierConfirm = prep("마기관", "2026-12-31", "2026-11-10T00:00:00+00:00");
        List<BidPrep> rows = new ArrayList<BidPrep>();
        Collections.addAll(rows, noDueB, late, noDueEmptyA, early, earlySameDayEarlierConfirm);
        Collections.sort(rows, PrepBoardService.ROW_ORDER);
        List<String> names = new ArrayList<String>();
        for (BidPrep p : rows) { names.add(p.getInstitutionName()); }
        assertEquals(java.util.Arrays.asList("마기관", "라기관", "다기관", "가기관", "나기관"), names);
    }

    @Test
    public void U6_열은_엑셀_27칸에_제안서_제출을_더한_28칸이고_묶음_머리는_칸이_아니다() {
        assertEquals(29, PrepBoardColumns.ALL.size());
        assertEquals("COMPUTED", PrepBoardColumns.byCode("RATE_PRE").kind);
        assertFalse(PrepBoardColumns.byCode("RATE_PRE").editable());
        assertEquals("적용 금리 확인", PrepBoardColumns.byCode("RATE_APPROVAL").label);
        assertNotNull(PrepBoardColumns.byCode("PROPOSAL_SUBMIT"));
        assertFalse(PrepBoardColumns.byCode("PROPOSAL_SUBMIT").editable());   // 12-07 AUTO
        assertEquals("CK_PROPOSAL_SUBMIT", PrepBoardColumns.auditTask("PROPOSAL_SUBMIT"));   // 감사 TASK_CD(20자) 안
        assertNull(PrepBoardColumns.byCode("BOARD"));          // T5 칸 없음
        assertNull(PrepBoardColumns.byCode("SUBMIT_APPR"));    // 묶음 머리 — 칸 아님
        assertEquals(4, PrepBoardColumns.GROUPS.size());
        assertTrue(PrepBoardColumns.GROUPS.containsKey("BOARD") && PrepBoardColumns.GROUPS.containsKey("SUBMIT_APPR"));
        Map<String, String> g = PrepBoardColumns.GROUPS;
        assertEquals("이사회", g.get("BOARD"));
        assertEquals("사후 관리", g.get("AFTER_CARE"));
        for (String cd : new String[]{"ATM", "KB_CARD", "IT_BUILD", "VIP", "RATE_APPROVAL"}) {
            assertEquals(cd, "AFTER_CARE", PrepBoardColumns.byCode(cd).group);
        }
        assertNull(PrepBoardColumns.byCode("CEREMONY").group);      // 협약식은 묶음 밖
        assertNull(PrepBoardColumns.byCode("AFTER_CARE"));          // 묶음 머리 — 칸 아님
    }

    @Test
    public void U7_대시보드_체크_허용_상태는_개설_승인_이후_4개이고_승인_전_취소면_막힌다() {   // NEXT 102 팀 결정 A
        for (String st : new String[]{"IN_PROGRESS", "APPROVAL_PENDING", "WRITABLE", "WRITING"}) {
            assertTrue(st, PrepBoardService.CHECK_STATES.contains(st));
        }
        for (String st : new String[]{"CONFIRMED", "OPEN_PENDING", "CANCELLED"}) {
            assertFalse(st, PrepBoardService.CHECK_STATES.contains(st));
        }
        assertEquals(4, PrepBoardService.CHECK_STATES.size());
        when(preps.selectStateForUpdate(BID)).thenReturn("CANCELLED");
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "ATM", body("DONE", 0));
            fail("409 가 나와야 한다");
        } catch (ApiException e) {
            assertEquals(409, e.getStatus());
        }
    }

    @Test
    public void U8_목록_감사_대상은_사전준비가_시작된_건이다() {
        Map<String, Object> out = new java.util.LinkedHashMap<String, Object>();
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        for (String[] r : new String[][]{{"A", "WRITABLE"}, {"B", "IN_PROGRESS"}, {"C", "WRITING"}, {"D", "CANCELLED"}, {"E", "CONFIRMED"}, {"F", "OPEN_PENDING"}, {"G", "APPROVAL_PENDING"}}) {
            Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
            m.put("bid_case_id", r[0]);
            m.put("state_cd", r[1]);
            rows.add(m);
        }
        out.put("rows", rows);
        List<String[]> got = PrepBoardService.auditRows(out);
        // 시작 이후 상태(WRITABLE·IN_PROGRESS·WRITING·APPROVAL_PENDING)만 남고 CANCELLED·CONFIRMED·OPEN_PENDING 은 빠진다
        assertEquals(4, got.size());
        assertEquals("A", got.get(0)[0]);
        assertEquals("WRITABLE", got.get(0)[1]);
        assertEquals("B", got.get(1)[0]);
        assertEquals("IN_PROGRESS", got.get(1)[1]);
        assertEquals("C", got.get(2)[0]);
        assertEquals("G", got.get(3)[0]);
        assertEquals("APPROVAL_PENDING", got.get(3)[1]);
        for (String[] g : got) {
            assertFalse(g[0], "D".equals(g[0]) || "E".equals(g[0]) || "F".equals(g[0]));
        }
        assertEquals(0, PrepBoardService.auditRows(null).size());
    }

    @Test
    public void U10_만료_판정은_연_연월을_끝날로_풀고_오늘은_유효_null_깨진_값은_제외다() {
        java.time.LocalDate today = java.time.LocalDate.of(2026, 11, 24);
        assertFalse(PrepBoardService.expired("2026", today));        // 12-31 까지
        assertFalse(PrepBoardService.expired("2026-11", today));     // 11-30 까지
        assertFalse(PrepBoardService.expired("2026-11-24", today));  // 오늘 만료는 유효
        assertTrue(PrepBoardService.expired("2026-11-23", today));
        assertTrue(PrepBoardService.expired("2025", today));
        assertTrue(PrepBoardService.expired("2026-10", today));
        assertTrue(PrepBoardService.expired(null, today));
        assertTrue(PrepBoardService.expired("abc", today));
        assertTrue(PrepBoardService.expired("", today));
        assertFalse(PrepBoardService.expired("2027-02", today));
        assertFalse(PrepBoardService.expired(" 2026 ", today));      // 앞뒤 공백은 잘라서 푼다
        assertTrue(PrepBoardService.expired("2026-02-30", today));   // 없는 날짜 → 파싱 실패 → 제외
        assertTrue(PrepBoardService.expired("2026-13", today));      // 없는 달 → 제외
    }

    @Test
    public void U11_check_block은_상태_먼저_담당_나중이다() {
        assertNull(PrepBoardService.checkBlock("IN_PROGRESS", true));
        assertNull(PrepBoardService.checkBlock("WRITING", true));
        assertEquals("NOT_MINE", PrepBoardService.checkBlock("WRITABLE", false));
        assertEquals("PRE_OPEN", PrepBoardService.checkBlock("CONFIRMED", true));
        assertEquals("PRE_OPEN", PrepBoardService.checkBlock("OPEN_PENDING", false));
        assertEquals("ENDED", PrepBoardService.checkBlock("CANCELLED", true));
        assertEquals("STATE", PrepBoardService.checkBlock("WEIRD", true));
        assertEquals("STATE", PrepBoardService.checkBlock(null, false));
        assertEquals("ENDED", PrepBoardService.checkBlock("CANCELLED", false));    // 담당이 아니어도 상태가 먼저
        assertEquals("PRE_OPEN", PrepBoardService.checkBlock("CONFIRMED", false));
    }

    @Test
    public void U9_공고_마감일이_있는_기관은_그_날짜로_먼저_정렬되고_없으면_약정_만료일이다() {
        BidPrep a = prep("가기관", "2027-06-30", "2026-11-01T00:00:00+00:00");
        a.setInstitutionId("A");
        BidPrep b = prep("나기관", "2027-01-31", "2026-11-01T00:00:00+00:00");
        b.setInstitutionId("B");
        Map<String, String> due = new java.util.HashMap<String, String>();
        due.put("A", "2025-12-10");
        assertEquals("2025-12-10", PrepBoardService.dueOf(a, due));
        assertEquals("2027-01-31", PrepBoardService.dueOf(b, due));
        List<BidPrep> rows = new ArrayList<BidPrep>();
        Collections.addAll(rows, b, a);
        Collections.sort(rows, PrepBoardService.rowOrder(due));
        assertEquals("가기관", rows.get(0).getInstitutionName());
    }

    private static java.util.Set<String> set(String... v) {
        return new java.util.HashSet<String>(java.util.Arrays.asList(v));
    }

    private static BidPrep scoped(String state, String confirmedBy, String openedAt) {
        BidPrep p = new BidPrep();
        p.setStateCd(state);
        p.setConfirmedBy(confirmedBy);
        p.setOpenedAt(openedAt);
        return p;
    }

    /** 요청 U7 — 이 파일에는 U7·U8 이 이미 있어 다음 빈 번호(U12)로 둔다. */
    @Test
    public void U12_범위_판정_조합표_mine_team_dept() {
        java.util.Set<String> none = Collections.<String>emptySet();
        // mine
        assertTrue(PrepBoardService.inScope("mine", scoped("CONFIRMED", "A", null), "A", none, none, null));       // 시작 전 건의 확정자
        assertTrue(PrepBoardService.inScope("mine", scoped("IN_PROGRESS", "X", "t"), "A", set("A"), none, null));   // 활성 담당
        assertTrue(PrepBoardService.inScope("mine", scoped("CANCELLED", "X", "t"), "A", none, set("A"), null));     // 끝난 건 옛 담당
        assertFalse(PrepBoardService.inScope("mine", scoped("IN_PROGRESS", "X", "t"), "A", set("B"), set("A"), null));   // 진행 중 건은 옛 담당 이력 무관
        assertFalse(PrepBoardService.inScope("mine", scoped("IN_PROGRESS", "X", "t"), "A", set("B"), none, null));  // 무관
        // 사용자 11-27(Q-2026-11-27-01): 남이 담당인 건은 확정자의 내 작업이 아니다
        assertFalse(PrepBoardService.inScope("mine", scoped("IN_PROGRESS", "A", "t"), "A", set("B"), none, null));
        assertFalse(PrepBoardService.inScope("mine", scoped("WRITING", "A", "t"), "A", set("B"), none, null));
        assertTrue(PrepBoardService.inScope("mine", scoped("IN_PROGRESS", "A", "t"), "A", set("A", "B"), none, null));   // 확정자가 담당이기도 하면 보인다
        assertTrue(PrepBoardService.inScope("mine", scoped("OPEN_PENDING", "A", null), "A", none, none, null));        // 시작 전
        assertTrue(PrepBoardService.inScope("mine", scoped("CANCELLED", "A", null), "A", none, none, null));           // 시작 전 확정 취소 — 확정자
        assertFalse(PrepBoardService.inScope("mine", scoped("CANCELLED", "A", "t"), "A", none, set("B"), null));       // 시작 뒤 중단 — 확정자만이면 없음
        assertTrue(PrepBoardService.inScope("mine", scoped("CANCELLED", "A", "t"), "A", none, set("A"), null));        // 확정자가 옛 담당이면 있음
        assertFalse(PrepBoardService.inScope("mine", scoped("WEIRD", "A", "t"), "A", none, none, null));               // 모르는 상태는 확정자에게 넓히지 않는다
        // team
        java.util.Set<String> team = set("A", "B");
        // 사용자 11-27 밤: 담당 미정(시작 전) 건은 확정자가 team 집합에 들면 팀 작업에도 싣고, 아니면 싣지 않는다(부서 작업에서 본다)
        assertTrue(PrepBoardService.inScope("team", scoped("CONFIRMED", "A", null), "A", set("A"), none, team));
        assertTrue(PrepBoardService.inScope("team", scoped("OPEN_PENDING", "A", null), "A", set("A"), none, team));
        assertTrue(PrepBoardService.inScope("team", scoped("CONFIRMED", "B", null), "A", none, none, team));        // 확정자가 같은 팀의 다른 사람
        assertFalse(PrepBoardService.inScope("team", scoped("CONFIRMED", "Z", null), "A", none, none, team));       // 확정자가 다른 팀
        assertFalse(PrepBoardService.inScope("team", scoped("OPEN_PENDING", "Z", null), "A", none, none, team));
        assertTrue(PrepBoardService.inScope("team", scoped("CANCELLED", "A", null), "A", none, none, team));        // 시작 전 확정 취소 — 확정자가 팀
        assertFalse(PrepBoardService.inScope("team", scoped("CANCELLED", "Z", null), "A", none, none, team));       // 시작 전 확정 취소 — 확정자가 다른 팀
        assertFalse(PrepBoardService.inScope("team", scoped("CONFIRMED", null, null), "A", none, none, team));      // 확정자 없음
        assertFalse(PrepBoardService.inScope("team", scoped("WEIRD", "A", null), "A", none, none, team));           // 모르는 상태는 확정자가 팀이어도 싣지 않는다
        assertTrue(PrepBoardService.inScope("team", scoped("IN_PROGRESS", "X", "t"), "A", set("B"), none, team));
        assertFalse(PrepBoardService.inScope("team", scoped("IN_PROGRESS", "X", "t"), "A", set("Z"), none, team));
        assertFalse(PrepBoardService.inScope("team", scoped("CANCELLED", "X", null), "A", none, set("B"), team));   // 개설 전 취소 — 옛 담당은 보지 않고 확정자(X, 다른 팀)로만 판정
        assertTrue(PrepBoardService.inScope("team", scoped("CANCELLED", "X", "t"), "A", none, set("B"), team));
        assertFalse(PrepBoardService.inScope("team", scoped("CANCELLED", "X", "t"), "A", none, set("Z"), team));
        // team == null 이면 dept 와 같다
        assertTrue(PrepBoardService.inScope("team", scoped("WRITING", "X", "t"), "A", set("Z"), none, null));
        assertTrue(PrepBoardService.inScope("dept", scoped("WRITABLE", "X", "t"), "A", set("Z"), none, team));
        // 사용자 11-27: 담당 미정(시작 전) 건은 부서 작업에 싣고, 확정자가 팀 사람이면 팀 작업에도 싣는다
        assertTrue(PrepBoardService.inScope("dept", scoped("CONFIRMED", "X", null), "A", none, none, null));
        assertTrue(PrepBoardService.inScope("dept", scoped("OPEN_PENDING", "X", null), "A", none, none, team));
        assertTrue(PrepBoardService.inScope("dept", scoped("CONFIRMED", null, null), "A", none, none, team));       // 확정자 없는 담당 미정 건도 부서 작업에 있다
        assertFalse(PrepBoardService.inScope("mine", scoped("CONFIRMED", null, null), "A", none, none, null));     // mine 은 확정자가 나일 때만 — 확정자 null 은 없다
        assertTrue(PrepBoardService.inScope("dept", scoped("CANCELLED", "X", null), "A", none, none, null));    // 시작 전 확정 취소(안 B)
        assertTrue(PrepBoardService.inScope("dept", scoped("CANCELLED", "X", "t"), "A", none, none, null));     // 시작 뒤 중단(기존)
        assertTrue(PrepBoardService.inScope("team", scoped("CONFIRMED", "X", null), "A", none, none, null));    // 부장의 team(제한 없음) = dept
        assertTrue(PrepBoardService.inScope("team", scoped("CONFIRMED", "A", null), "A", none, none, team));   // 확정자가 팀 사람이면 팀 작업에도 있다
        assertFalse(PrepBoardService.inScope("dept", scoped("WEIRD", "X", null), "A", none, none, null));       // 모르는 상태는 시작 전으로 보지 않는다
        assertFalse(PrepBoardService.inScope("dept", scoped("WEIRD", "X", "t"), "A", none, none, null));            // 모르는 상태
        assertFalse(PrepBoardService.inScope("team", scoped("WEIRD", "X", "t"), "A", set("A"), none, team));
    }

    /** 요청 U8 — 이미 있어 U13 으로 둔다. */
    @Test
    public void U13_범위_해석과_감사_태그() {
        SysUser head = new SysUser(); head.setRole(BidAssignmentService.HEAD_ROLE);
        SysUser lead = new SysUser(); lead.setRole(BidAssignmentService.LEAD_ROLE);
        assertEquals("mine", PrepBoardService.resolveScope(me, null));
        assertEquals("team", PrepBoardService.resolveScope(lead, null));
        assertEquals("dept", PrepBoardService.resolveScope(head, null));
        assertEquals("dept", PrepBoardService.resolveScope(me, "dept"));
        for (String bad : new String[]{"", "Team", "MINE", "all", " mine"}) {
            try {
                PrepBoardService.resolveScope(me, bad);
                fail("400 이 나와야 한다: " + bad);
            } catch (ApiException e) {
                assertEquals(400, e.getStatus());
            }
        }
        assertNull(PrepBoardService.scopeTag("x"));
        assertNull(PrepBoardService.scopeTag(null));
        assertEquals("SCOPE_TEAM", PrepBoardService.scopeTag("team"));
    }
}
