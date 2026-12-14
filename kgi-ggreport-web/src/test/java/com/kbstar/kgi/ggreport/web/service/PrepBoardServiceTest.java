package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepTask;
import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepBoardIn;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.PrepBoardUiIds;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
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
    private PrepPlanMapper plans;
    private PrepService prepSvc;
    private EventSchedReader events;
    private PrepMeetingDates meetings;
    private PrepSubmitService submits;
    private PrepLostFinishService lostFinish;
    private SysUser me;
    private BoardUiIds.Ui ui;

    @Before
    public void setUp() {
        preps = mock(PrepMapper.class);
        mapper = mock(PrepBoardMapper.class);
        assignments = mock(BidAssignmentService.class);
        audit = mock(PrepAudit.class);
        links = mock(TargetLinkService.class);
        plans = mock(PrepPlanMapper.class);
        prepSvc = mock(PrepService.class);
        events = mock(EventSchedReader.class);
        meetings = mock(PrepMeetingDates.class);
        submits = mock(PrepSubmitService.class);
        lostFinish = mock(PrepLostFinishService.class);
        svc =new PrepBoardService(preps, mapper, prepSvc, assignments,
                mock(NoticeRoundService.class), audit, mock(ExtCheckMapper.class), mock(com.kbstar.kgi.ggreport.web.mapper.PrepDocMapper.class), links, mock(PrepStageService.class),
                submits, plans, events, meetings, mock(PrepLeadLock.class), lostFinish);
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

    // 시나리오 ⑮ 후속 — detailFirst 4인수: 상세 단계 state 가 DONE 이면 표 칸도 완료
    @Test
    public void detailFirstDoneStateOverridesEmptyMark() {
        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        ck.put("FIN_COMMITTEE", markRow(BID, "FIN_COMMITTEE", 3, "NONE"));
        Map<String, String> states = new HashMap<String, String>();
        states.put(BID + "|FIN_COMMITTEE", "DONE");
        Map<String, PrepBoardCheck> out = PrepBoardService.detailFirst(BID, ck, Collections.<String, String>emptyMap(), states);
        assertEquals("DONE", out.get("FIN_COMMITTEE").getMarkCd());
        assertEquals(3, out.get("FIN_COMMITTEE").getRevNo());
        assertNull(out.get("FIN_COMMITTEE").getMarkDate());
        assertEquals("NONE", ck.get("FIN_COMMITTEE").getMarkCd());   // 저장 값(원본 맵)은 그대로
    }

    @Test
    public void detailFirstDoneStateWithDoneMarkIsUnchanged() {
        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        ck.put("BIZ_COMMITTEE", markRow(BID, "BIZ_COMMITTEE", 2, "DONE"));
        Map<String, String> states = new HashMap<String, String>();
        states.put(BID + "|BIZ_COMMITTEE", "DONE");
        Map<String, PrepBoardCheck> out = PrepBoardService.detailFirst(BID, ck, Collections.<String, String>emptyMap(), states);
        assertTrue(out == ck);
    }

    @Test
    public void detailFirstThreeArgsStillAppliesNonTargetHold() {
        Map<String, String> holds = new HashMap<String, String>();
        holds.put(BID + "|FIN_COMMITTEE", PrepSteps.H_NON_TARGET);
        Map<String, PrepBoardCheck> out = PrepBoardService.detailFirst(BID, new HashMap<String, PrepBoardCheck>(), holds);
        assertEquals("NA", out.get("FIN_COMMITTEE").getMarkCd());
    }

    @Test
    public void detailFirstOpenStateDoesNotOverrideDoneMark() {
        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        ck.put("FIN_COMMITTEE", markRow(BID, "FIN_COMMITTEE", 1, "DONE"));
        Map<String, String> states = new HashMap<String, String>();
        states.put(BID + "|FIN_COMMITTEE", "OPEN");
        Map<String, PrepBoardCheck> out = PrepBoardService.detailFirst(BID, ck, Collections.<String, String>emptyMap(), states);
        assertTrue(out == ck);
        assertEquals("DONE", out.get("FIN_COMMITTEE").getMarkCd());
    }

    private static Map<String, PrepBoardCheck> one(String col, String mark) {
        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        ck.put(col, markRow(BID, col, 4, mark));
        return ck;
    }

    private static Map<String, String> kv(String k, String v) {
        Map<String, String> m = new HashMap<String, String>();
        m.put(k, v);
        return m;
    }

    // 12-12 대시보드 진행 표시 — 보고서 4절 1~5
    @Test
    public void detailFirstTargetOpenWithEmptyMarkIsInProgress() {
        Map<String, PrepBoardCheck> ck = one("BIZ_COMMITTEE", "NONE");
        Map<String, PrepBoardCheck> out = PrepBoardService.detailFirst(BID, ck, kv(BID + "|BIZ_COMMITTEE", PrepSteps.H_TARGET), kv(BID + "|BIZ_COMMITTEE", "OPEN"));
        assertEquals("IN_PROGRESS", out.get("BIZ_COMMITTEE").getMarkCd());
        assertEquals(4, out.get("BIZ_COMMITTEE").getRevNo());
        assertEquals("NONE", ck.get("BIZ_COMMITTEE").getMarkCd());   // 원본 불변
    }

    @Test
    public void detailFirstTargetOpenWithNoMarkRowIsInProgress() {
        Map<String, PrepBoardCheck> out = PrepBoardService.detailFirst(BID, new HashMap<String, PrepBoardCheck>(),
                kv(BID + "|FIN_COMMITTEE", PrepSteps.H_TARGET), kv(BID + "|FIN_COMMITTEE", "OPEN"));
        assertEquals("IN_PROGRESS", out.get("FIN_COMMITTEE").getMarkCd());
        assertEquals(0, out.get("FIN_COMMITTEE").getRevNo());
    }

    @Test
    public void detailFirstTargetOpenWithNaMarkIsInProgress() {
        Map<String, PrepBoardCheck> out = PrepBoardService.detailFirst(BID, one("FIN_COMMITTEE", "NA"),
                kv(BID + "|FIN_COMMITTEE", PrepSteps.H_TARGET), kv(BID + "|FIN_COMMITTEE", "OPEN"));
        assertEquals("IN_PROGRESS", out.get("FIN_COMMITTEE").getMarkCd());
    }

    @Test
    public void detailFirstUnknownHoldOrNoStateKeepsMark() {
        Map<String, PrepBoardCheck> ck = one("FIN_COMMITTEE", "NONE");
        assertTrue(PrepBoardService.detailFirst(BID, ck, kv(BID + "|FIN_COMMITTEE", PrepSteps.H_UNKNOWN), kv(BID + "|FIN_COMMITTEE", "OPEN")) == ck);
        assertTrue(PrepBoardService.detailFirst(BID, ck, Collections.<String, String>emptyMap(), kv(BID + "|FIN_COMMITTEE", "OPEN")) == ck);
        assertTrue(PrepBoardService.detailFirst(BID, ck, kv(BID + "|FIN_COMMITTEE", PrepSteps.H_TARGET)) == ck);   // 3인수: states 없음
    }

    @Test
    public void detailFirstTargetOpenKeepsDoneAndInProgressMarks() {
        Map<String, PrepBoardCheck> d = one("FIN_COMMITTEE", "DONE");
        assertTrue(PrepBoardService.detailFirst(BID, d, kv(BID + "|FIN_COMMITTEE", PrepSteps.H_TARGET), kv(BID + "|FIN_COMMITTEE", "OPEN")) == d);
        Map<String, PrepBoardCheck> p = one("FIN_COMMITTEE", "IN_PROGRESS");
        assertTrue(PrepBoardService.detailFirst(BID, p, kv(BID + "|FIN_COMMITTEE", PrepSteps.H_TARGET), kv(BID + "|FIN_COMMITTEE", "OPEN")) == p);
    }

    @Test
    public void detailFirstNonTargetStillNaEvenIfOpen() {
        Map<String, PrepBoardCheck> out = PrepBoardService.detailFirst(BID, one("FIN_COMMITTEE", "IN_PROGRESS"),
                kv(BID + "|FIN_COMMITTEE", PrepSteps.H_NON_TARGET), kv(BID + "|FIN_COMMITTEE", "OPEN"));
        assertEquals("NA", out.get("FIN_COMMITTEE").getMarkCd());
    }

    // PT — 발표 날짜·시각·장소(PrepSteps.detailProgress 의 ptOk 와 같은 기준)
    @Test
    public void ptFirstAnyOneIsInProgressAllThreeIsDone() {
        Map<String, PrepBoardCheck> ck = one("PT", "NONE");
        assertEquals("IN_PROGRESS", PrepBoardService.ptFirst(BID, ck, "2026-12-20", null, null).get("PT").getMarkCd());
        assertEquals("IN_PROGRESS", PrepBoardService.ptFirst(BID, ck, null, "14:00", null).get("PT").getMarkCd());
        assertEquals("IN_PROGRESS", PrepBoardService.ptFirst(BID, ck, null, null, "본점").get("PT").getMarkCd());
        PrepBoardCheck done = PrepBoardService.ptFirst(BID, ck, "2026-12-20", "14:00", "본점").get("PT");
        assertEquals("DONE", done.getMarkCd());
        assertEquals(4, done.getRevNo());
        assertEquals("NONE", ck.get("PT").getMarkCd());   // 원본 불변
        assertEquals("IN_PROGRESS", PrepBoardService.ptFirst(BID, new HashMap<String, PrepBoardCheck>(), "2026-12-20", "", "  ").get("PT").getMarkCd());
    }

    @Test
    public void ptFirstKeepsAheadMarksAndEmptyFacts() {
        Map<String, PrepBoardCheck> none = one("PT", "NONE");
        assertTrue(PrepBoardService.ptFirst(BID, none, null, " ", null) == none);   // 아무것도 없으면 그대로
        Map<String, PrepBoardCheck> d = one("PT", "DONE");
        assertTrue(PrepBoardService.ptFirst(BID, d, null, null, null) == d);
        assertTrue(PrepBoardService.ptFirst(BID, d, "2026-12-20", "14:00", "본점") == d);
        Map<String, PrepBoardCheck> na = one("PT", "NA");
        assertTrue(PrepBoardService.ptFirst(BID, na, "2026-12-20", "14:00", "본점") == na);
        Map<String, PrepBoardCheck> prog = one("PT", "IN_PROGRESS");
        assertTrue(PrepBoardService.ptFirst(BID, prog, "2026-12-20", null, null) == prog);
        assertEquals("DONE", PrepBoardService.ptFirst(BID, prog, "2026-12-20", "14:00", "본점").get("PT").getMarkCd());   // 셋이 다 차면 진행 손 표시도 완료로
    }

    @Test
    public void boardStagePicksStateAndHoldOnly() {
        Map<String, Object> stage = new HashMap<String, Object>();
        stage.put("state", "OPEN"); stage.put("hold_cd", "TARGET"); stage.put("sections", new HashMap<String, Object>());
        Map<String, Object> out = PrepBoardService.boardStage(stage);
        assertEquals(2, out.size());
        assertEquals("OPEN", out.get("state"));
        assertEquals("TARGET", out.get("hold_cd"));
        assertNull(PrepBoardService.boardStage(null));
        assertNull(PrepBoardService.boardStage("x"));
    }

    // 기관 정보 분석 — T2 만 끝난 일부 완료는 진행, T1 완료·대상 아님은 그대로
    @Test
    public void instAnalysisPartiallyDoneIsInProgress() {
        BidPrep p = new BidPrep();
        p.setStateCd("IN_PROGRESS");
        List<BidPrepTask> ts = new ArrayList<BidPrepTask>();
        Map<String, String> st = new HashMap<String, String>();
        st.put("T1", "TODO"); st.put("T2", "DONE");
        assertEquals("IN_PROGRESS", PrepBoardService.autoCell("INST_ANALYSIS", p, ts, st, false).get("mark_cd"));
        st.put("T2", "TODO");
        assertEquals("NONE", PrepBoardService.autoCell("INST_ANALYSIS", p, ts, st, false).get("mark_cd"));
        st.put("T1", "NOT_APPLICABLE"); st.put("T2", "DONE");
        assertEquals("NA", PrepBoardService.autoCell("INST_ANALYSIS", p, ts, st, false).get("mark_cd"));
    }

    /** C1 설정— 건 BID 가 기관 I1 의 진행 중 건이고 결과발표가 LOST(끝남), 같은 기관에 다른 건 B2 가 있다. */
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
    public void ULF_finish_lost인데_확정_취소_결재_중이면_409_REOPEN_PENDING이고_마무리를_부르지_않는다() {
        c1Setup();
        when(submits.hasReopenPendingLocked(BID)).thenReturn(true);
        PrepBoardIn.Check in = body("LOST", 1);
        in.setFinishLost(Boolean.TRUE);
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", in);
            fail("409 가 나와야 한다");
        } catch (ApiException e) {
            assertEquals(409, e.getStatus());
            assertEquals("REOPEN_PENDING", code(e));
        }
        verify(lostFinish, never()).finish(any(SysUser.class), any(Actor.class), any(BoardUiIds.Ui.class), any(BidPrep.class), org.mockito.ArgumentMatchers.anyInt());
        verify(mapper, never()).insertCheck(any(PrepBoardCheck.class));
    }

    private static PrepBoardIn.Check finishIn(String mark, int base) {
        PrepBoardIn.Check in = body(mark, base);
        in.setFinishLost(Boolean.TRUE);
        return in;
    }

    /** 목표 건 행 — save 가 selectPrep 으로 읽어 마무리에 넘긴다(null 이면 any(BidPrep.class) 가 맞지 않는다). */
    private void goalCase() {
        BidPrep g = new BidPrep();
        g.setBidCaseId(BID);
        g.setOriginCd(WatchGate.GOAL);
        when(preps.selectPrep(BID)).thenReturn(g);
    }

    private void verifyFinishNever() {
        verify(lostFinish, never()).finish(any(SysUser.class), any(Actor.class), any(BoardUiIds.Ui.class), any(BidPrep.class), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    public void ULF2_마무리는_상태_관문_뒤에_있다_진행할_수_없는_상태면_409_STATE_CHANGED고_마무리를_부르지_않는다() {
        c1Setup();
        BidPrep lk = new BidPrep();
        lk.setInstitutionId("I1");
        lk.setStateCd("WAITING_SOMETHING");   // CHECK_STATES 밖
        when(preps.lockPrep(BID)).thenReturn(lk);
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", finishIn("LOST", 1));
            fail("409 가 나와야 한다");
        } catch (ApiException e) {
            assertEquals(409, e.getStatus());
            assertEquals("STATE_CHANGED", code(e));
        }
        verifyFinishNever();
        verify(mapper, never()).insertCheck(any(PrepBoardCheck.class));
    }

    @Test
    public void ULF3_마무리는_개정_번호_관문_뒤에_있다_base_rev가_어긋나면_409_STALE_CHECK고_마무리를_부르지_않는다() {
        c1Setup();   // 현재 RESULT 개정 1
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", finishIn("LOST", 0));
            fail("409 가 나와야 한다");
        } catch (ApiException e) {
            assertEquals(409, e.getStatus());
            assertEquals("STALE_CHECK", code(e));
        }
        verifyFinishNever();
        verify(mapper, never()).insertCheck(any(PrepBoardCheck.class));
    }

    @Test
    public void ULF4_관문을_모두_지나면_마무리를_저장한_개정_번호로_한_번_부른다() {
        c1Setup();   // 현재 LOST 개정 1 — 같은 값 쓰기라 새 개정은 없고 개정 1 에 마무리
        goalCase();
        when(lostFinish.finish(any(SysUser.class), any(Actor.class), any(BoardUiIds.Ui.class), any(BidPrep.class), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(new PrepLostFinishService.Result(false, 1, false));
        Map<String, Object> out = svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", finishIn("LOST", 1));
        verify(lostFinish).finish(any(SysUser.class), any(Actor.class), any(BoardUiIds.Ui.class), any(BidPrep.class), eq(1));
        assertEquals(Integer.valueOf(1), out.get("notified_count"));
    }

    /**
     * 원자성(qa P3-2). DB 롤백은 @Transactional 시험 트랜잭션 안에서 볼 수 없고 @SpyBean 은 AppTest 의 단일 컨텍스트 규칙을 깨므로,
     * 롤백이 일어나는 두 조건을 따로 고정한다 — ⓐ마무리(쪽지)에서 난 예외를 save 가 삼키지 않고 성공 감사를 남기지 않는다, ⓑ save 가 @Transactional.
     */
    @Test
    public void ATOM1_마무리에서_예외가_나면_save도_예외로_끝나고_마무리_성공_감사를_남기지_않는다() {
        c1Setup();
        goalCase();
        when(lostFinish.finish(any(SysUser.class), any(Actor.class), any(BoardUiIds.Ui.class), any(BidPrep.class), org.mockito.ArgumentMatchers.anyInt()))
                .thenThrow(new IllegalStateException("쪽지 실패"));
        try {
            svc.save(me, Actor.claimed("3361829"), ui, BID, "RESULT", finishIn("LOST", 1));
            fail("예외가 밖으로 나와야 한다(삼키면 트랜잭션이 롤백되지 않는다)");
        } catch (IllegalStateException e) {
            assertEquals("쪽지 실패", e.getMessage());
        }
        verify(audit, never()).record(anyString(), eq(PrepLostFinishService.ACT_FINISH), anyString(), anyString(), anyString(), any(Actor.class), any(BoardUiIds.Ui.class));
        verify(audit, never()).record(anyString(), eq(PrepLostFinishService.ACT_SAME), anyString(), anyString(), anyString(), any(Actor.class), any(BoardUiIds.Ui.class));
    }

    @Test
    public void ATOM2_save는_트랜잭션_안에서_돈다() throws Exception {
        java.lang.reflect.Method m = PrepBoardService.class.getMethod("save", SysUser.class, Actor.class, BoardUiIds.Ui.class,
                String.class, String.class, PrepBoardIn.Check.class);
        org.springframework.transaction.annotation.Transactional t = m.getAnnotation(org.springframework.transaction.annotation.Transactional.class);
        assertNotNull(t);
        assertFalse(t.readOnly());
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
        assertEquals(32, PrepBoardColumns.ALL.size());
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

    // ── 148 S2 제안 준비 현황 재료(proposal_prep) — today=2026-12-08, soon=3 ──────────────────
    private static final String TODAY = "2026-12-08";

    private static String cs(boolean done, boolean active, String due, int soon) {
        return PrepBoardService.cellState(done, active, due, TODAY, soon);
    }

    @Test
    public void S2_U1_U10_칸_상태_계산() {
        assertEquals("DONE", cs(true, true, "2020-01-01", 3));            // U1 완료가 우선
        assertEquals("NONE", cs(false, false, "2026-12-01", 3));          // U2 시작 전은 지연 아님
        assertEquals("PROGRESS", cs(false, true, null, 3));               // U3
        assertEquals("OVERDUE", cs(false, true, "2026-12-07", 3));        // U4
        assertEquals("DUE_SOON", cs(false, true, "2026-12-08", 3));       // U5 당일
        assertEquals("DUE_SOON", cs(false, true, "2026-12-11", 3));       // U6 정확히 3일 뒤
        assertEquals("PROGRESS", cs(false, true, "2026-12-12", 3));       // U7
        assertEquals("PROGRESS", cs(false, true, "2026-13-45", 3));       // U8 파싱 실패
        assertEquals("PROGRESS", cs(false, true, "2026-12-09", 0));       // U9
        assertEquals("DUE_SOON", cs(false, true, "2026-12-08", 0));       // U10
    }

    private static BidPrep prepOf(String state) {
        BidPrep p = new BidPrep();
        p.setBidCaseId(BID);
        p.setStateCd(state);
        return p;
    }

    private static PrepPlanDate planRow(String step, String date, int tbd) {
        PrepPlanDate d = new PrepPlanDate();
        d.setBidCaseId(BID);
        d.setStepCd(step);
        d.setPlanDate(date);
        d.setDateTbdYn(tbd);
        return d;
    }

    private static Map<String, PrepPlanDate> planOf(PrepPlanDate... rows) {
        Map<String, PrepPlanDate> m = new HashMap<String, PrepPlanDate>();
        for (PrepPlanDate d : rows) { m.put(d.getBidCaseId() + "|" + d.getStepCd(), d); }
        return m;
    }

    private static PrepDocCount docCount(int total, int ready) {
        PrepDocCount c = new PrepDocCount();
        c.setBidCaseId(BID);
        c.setReqTotal(total);
        c.setReqReady(ready);
        return c;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> sub(Map<String, Object> pp, String key) {
        return (Map<String, Object>) pp.get(key);
    }

    private static Map<String, Object> pp(String state, Map<String, PrepBoardCheck> ck, boolean reopen, Map<String, PrepDocCount> docCounts,
                                          Map<String, PrepPlanDate> planOf, Map<String, EventSched> ev, boolean canView, boolean known) {
        return PrepBoardService.proposalPrep(prepOf(state), ck, false, reopen, null, false, docCounts,
                Collections.<String, Integer>emptyMap(), planOf, ev, canView, known, TODAY, 3, null, null);
    }

    @Test
    public void S2_U11_U12_내부_마감_없음과_미정() {
        Map<String, PrepBoardCheck> none = Collections.<String, PrepBoardCheck>emptyMap();
        Map<String, Object> a = pp("WRITING", none, false, Collections.<String, PrepDocCount>emptyMap(),
                Collections.<String, PrepPlanDate>emptyMap(), Collections.<String, EventSched>emptyMap(), true, true);
        assertNull(a.get("due_internal"));                                // U11
        assertEquals(Boolean.FALSE, a.get("due_internal_tbd"));
        Map<String, Object> b = pp("WRITING", none, false, Collections.<String, PrepDocCount>emptyMap(),
                planOf(planRow("PROPOSAL", null, 1)), Collections.<String, EventSched>emptyMap(), true, true);
        assertNull(b.get("due_internal"));                                // U12
        assertEquals(Boolean.TRUE, b.get("due_internal_tbd"));
        assertEquals("PROGRESS", sub(b, "proposal").get("state"));        // 미정이면 임박·지연 없음
    }

    @Test
    public void S2_U13_U15_구비서류_완료_판정() {
        Map<String, PrepBoardCheck> none = Collections.<String, PrepBoardCheck>emptyMap();
        Map<String, PrepPlanDate> noPlan = Collections.<String, PrepPlanDate>emptyMap();
        Map<String, EventSched> noEv = Collections.<String, EventSched>emptyMap();
        Map<String, Object> a = pp("WRITING", none, false, null, noPlan, noEv, true, true);   // U13 읽기 실패
        assertNull(sub(a, "docs").get("ready"));
        assertNull(sub(a, "docs").get("total"));
        assertEquals(Boolean.FALSE, sub(a, "docs").get("done"));
        Map<String, PrepDocCount> zero = new HashMap<String, PrepDocCount>();
        zero.put(BID, docCount(0, 0));
        assertEquals(Boolean.FALSE, sub(pp("WRITING", none, false, zero, noPlan, noEv, true, true), "docs").get("done"));   // U14
        Map<String, PrepDocCount> full = new HashMap<String, PrepDocCount>();
        full.put(BID, docCount(2, 2));
        assertEquals(Boolean.TRUE, sub(pp("WRITING", none, false, full, noPlan, noEv, true, true), "docs").get("done"));   // U15
    }

    @Test
    public void S2_U16_확정_취소_대기는_제출_상태_REOPEN_PENDING이고_칸_상태는_DONE() {
        PrepBoardCheck c = new PrepBoardCheck();
        c.setBidCaseId(BID);
        c.setColCd(PrepSubmitLedger.COL);
        c.setMarkCd("DONE");
        c.setMarkDate("2026-12-08");
        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        ck.put(PrepSubmitLedger.COL, c);
        Map<String, Object> out = pp("WRITING", ck, true, Collections.<String, PrepDocCount>emptyMap(),
                Collections.<String, PrepPlanDate>emptyMap(), Collections.<String, EventSched>emptyMap(), true, true);
        assertEquals("REOPEN_PENDING", sub(out, "submit").get("status"));
        assertEquals("DONE", sub(out, "submit").get("state"));
        assertEquals(Boolean.TRUE, sub(out, "submit").get("reopen_pending"));
        assertEquals("2026-12-08", sub(out, "submit").get("approved_on"));
        assertEquals("DONE", c.getMarkCd());                              // 입력을 건드리지 않는다
    }

    @Test
    public void S2_U17_상세를_못_여는_줄은_PT_시각_장소만_가린다() {
        EventSched e = new EventSched();
        e.setBidCaseId(BID);
        e.setEventCd("PT");
        e.setStartTime("14:00");
        e.setPlace("본점 회의실");
        Map<String, EventSched> ev = new HashMap<String, EventSched>();
        ev.put(BID + "|PT", e);
        Map<String, PrepPlanDate> plan = planOf(planRow("PT", "2026-12-20", 0));
        Map<String, PrepBoardCheck> none = Collections.<String, PrepBoardCheck>emptyMap();
        Map<String, Object> hidden = pp("WRITING", none, false, Collections.<String, PrepDocCount>emptyMap(), plan, ev, false, true);
        assertNull(sub(hidden, "pt").get("time"));
        assertNull(sub(hidden, "pt").get("place"));
        assertEquals("2026-12-20", sub(hidden, "pt").get("date"));
        Map<String, Object> shown = pp("WRITING", none, false, Collections.<String, PrepDocCount>emptyMap(), plan, ev, true, true);
        assertEquals("14:00", sub(shown, "pt").get("time"));
        assertEquals("본점 회의실", sub(shown, "pt").get("place"));
    }

    @Test
    public void S2_U18_일정_읽기_실패면_known_false이고_품의_건수_읽기_실패면_count_null() {
        Map<String, Object> out = pp("WRITING", Collections.<String, PrepBoardCheck>emptyMap(), false, null,
                Collections.<String, PrepPlanDate>emptyMap(), Collections.<String, EventSched>emptyMap(), true, false);
        assertEquals(Boolean.FALSE, out.get("known"));
        assertEquals(Integer.valueOf(0), sub(out, "appr").get("count"));   // known 과 무관 — 건수는 품의 질의 성공 여부만 따른다
        Map<String, Object> noCnt = PrepBoardService.proposalPrep(prepOf("WRITING"), Collections.<String, PrepBoardCheck>emptyMap(), false, false,
                null, false, Collections.<String, PrepDocCount>emptyMap(), null,
                Collections.<String, PrepPlanDate>emptyMap(), Collections.<String, EventSched>emptyMap(), true, true, TODAY, 3, null, null);
        assertEquals(Boolean.TRUE, noCnt.get("known"));
        assertNull(sub(noCnt, "appr").get("count"));
        assertEquals("PROGRESS", sub(noCnt, "appr").get("state"));
    }

    private static PrepBoardCheck check(String col, String mark, String date) {
        PrepBoardCheck c = new PrepBoardCheck();
        c.setBidCaseId(BID);
        c.setColCd(col);
        c.setMarkCd(mark);
        c.setMarkDate(date);
        return c;
    }

    private static Map<String, Object> ppFull(String state, Map<String, PrepBoardCheck> ck, boolean pending, Map<String, PrepDocCount> docCounts,
                                              Map<String, Integer> apprCnt, Map<String, PrepPlanDate> planOf, boolean canView) {
        return PrepBoardService.proposalPrep(prepOf(state), ck, pending, false, "2026-12-01", false, docCounts, apprCnt, planOf,
                Collections.<String, EventSched>emptyMap(), canView, true, TODAY, 3, null, null);
    }

    @Test
    public void S2_F1_서류_숫자를_못_읽으면_docs_state는_PROGRESS이고_숫자는_null() {
        Map<String, PrepBoardCheck> none = Collections.<String, PrepBoardCheck>emptyMap();
        Map<String, PrepPlanDate> late = planOf(planRow("PROPOSAL", "2026-12-01", 0));   // 내부 마감 지남
        Map<String, Object> out = ppFull("WRITING", none, false, null, Collections.<String, Integer>emptyMap(), late, true);
        assertEquals("PROGRESS", sub(out, "docs").get("state"));         // 모름 = 칠하지 않음(OVERDUE 아님)
        assertNull(sub(out, "docs").get("ready"));
        assertNull(sub(out, "docs").get("total"));
        assertEquals("OVERDUE", sub(out, "proposal").get("state"));      // 다른 칸은 그대로
    }

    @Test
    public void S2_F2_결과가_난_건과_시작_전은_지연이_칠해지지_않는다() {
        Map<String, PrepPlanDate> late = planOf(planRow("PROPOSAL", "2026-12-01", 0));
        Map<String, PrepDocCount> docs = Collections.<String, PrepDocCount>emptyMap();
        Map<String, Integer> cnt = Collections.<String, Integer>emptyMap();
        Map<String, PrepBoardCheck> lost = new HashMap<String, PrepBoardCheck>();
        lost.put("RESULT", check("RESULT", "LOST", "2026-12-05"));
        Map<String, Object> a = ppFull("WRITING", lost, false, docs, cnt, late, true);
        assertEquals("NONE", sub(a, "proposal").get("state"));
        assertEquals("NONE", sub(a, "docs").get("state"));
        assertEquals("NONE", sub(a, "appr").get("state"));
        assertEquals("NONE", sub(a, "submit").get("state"));
        Map<String, PrepBoardCheck> contracted = new HashMap<String, PrepBoardCheck>();
        contracted.put("CEREMONY", check("CEREMONY", "DONE", "2026-12-05"));
        assertEquals("NONE", sub(ppFull("WRITING", contracted, false, docs, cnt, late, true), "docs").get("state"));
        // active=false 경로(시작 전·취소) — 지연 없음
        Map<String, PrepBoardCheck> none = Collections.<String, PrepBoardCheck>emptyMap();
        Map<String, Object> pre = ppFull("CONFIRMED", none, false, docs, cnt, late, true);
        assertEquals("NONE", sub(pre, "proposal").get("state"));
        assertEquals("NONE", sub(pre, "docs").get("state"));
        assertEquals("NONE", sub(pre, "appr").get("state"));
        assertEquals("NONE", sub(pre, "submit").get("state"));
        assertEquals(Boolean.FALSE, sub(pre, "proposal").get("started"));
    }

    @Test
    public void S2_F3_제출_칸_상태는_기관_제출_마감_기준이고_세_칸은_내부_마감_기준이다() {
        Map<String, PrepBoardCheck> inProg = new HashMap<String, PrepBoardCheck>();
        inProg.put(PrepSubmitLedger.COL, check(PrepSubmitLedger.COL, "NONE", null));
        // 결재 중(PENDING) + 기관 마감 어제, 내부 마감은 한참 뒤 → 제출 칸만 OVERDUE
        Map<String, Object> over = ppNotice(inProg, true, "2026-12-07", "2026-12-30");
        assertEquals("PENDING", sub(over, "submit").get("status"));
        assertEquals("OVERDUE", sub(over, "submit").get("state"));
        assertEquals("2026-12-07", sub(over, "submit").get("due_notice"));
        assertEquals("PROGRESS", sub(over, "proposal").get("state"));
        // 기관 마감 3일 뒤 → DUE_SOON, 4일 뒤 → PROGRESS(내부 마감이 지났어도)
        assertEquals("DUE_SOON", sub(ppNotice(inProg, true, "2026-12-11", "2026-12-30"), "submit").get("state"));
        Map<String, Object> later = ppNotice(inProg, true, "2026-12-12", "2026-12-07");
        assertEquals("PROGRESS", sub(later, "submit").get("state"));
        assertEquals("OVERDUE", sub(later, "proposal").get("state"));
        assertEquals("OVERDUE", sub(later, "docs").get("state"));
        assertEquals("OVERDUE", sub(later, "appr").get("state"));
    }

    @Test
    public void S2_F5_기관_마감이_없으면_제출_칸은_PROGRESS이고_시각이_붙으면_날짜로_비교한다() {
        Map<String, PrepBoardCheck> none = Collections.<String, PrepBoardCheck>emptyMap();
        Map<String, Object> noNotice = ppNotice(none, false, null, "2026-12-07");   // 주금고가 아닌 건 등
        assertEquals("PROGRESS", sub(noNotice, "submit").get("state"));
        assertNull(sub(noNotice, "submit").get("due_notice"));
        assertEquals("OVERDUE", sub(noNotice, "proposal").get("state"));
        // 오늘 마감(시각 포함)은 지남이 아니라 임박
        assertEquals("DUE_SOON", sub(ppNotice(none, false, TODAY + "T00:00:00+09:00", null), "submit").get("state"));
        assertEquals("OVERDUE", sub(ppNotice(none, false, "2026-12-07 18:00", null), "submit").get("state"));
    }

    private static Map<String, Object> ppNotice(Map<String, PrepBoardCheck> ck, boolean pending, String dueNotice, String dueInternal) {
        return PrepBoardService.proposalPrep(prepOf("WRITING"), ck, pending, false, dueNotice, false,
                Collections.<String, PrepDocCount>emptyMap(), Collections.<String, Integer>emptyMap(),
                dueInternal == null ? Collections.<String, PrepPlanDate>emptyMap() : planOf(planRow("PROPOSAL", dueInternal, 0)),
                Collections.<String, EventSched>emptyMap(), true, true, TODAY, 3, null, null);
    }

    @Test
    public void S2_P3_제출_완료_줄은_제출일과_승인일을_싣고_상세를_못_여는_줄은_제출일을_비운다() {
        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        ck.put(PrepSubmitLedger.COL, check(PrepSubmitLedger.COL, "DONE", "2026-12-06"));
        ck.put(PrepSubmitLedger.DATE_COL, check(PrepSubmitLedger.DATE_COL, "DONE", "2026-12-05"));
        Map<String, PrepDocCount> docs = Collections.<String, PrepDocCount>emptyMap();
        Map<String, Integer> cnt = new HashMap<String, Integer>();
        cnt.put(BID, Integer.valueOf(2));
        Map<String, PrepPlanDate> plan = planOf(planRow("PROPOSAL", "2026-12-20", 0), planRow("PT", "2026-12-21", 0));
        Map<String, Object> shown = ppFull("WRITING", ck, false, docs, cnt, plan, true);
        assertEquals("DONE", sub(shown, "submit").get("state"));
        assertEquals("2026-12-06", sub(shown, "submit").get("approved_on"));
        assertEquals("2026-12-05", sub(shown, "submit").get("submitted_on"));
        assertEquals(Integer.valueOf(2), sub(shown, "appr").get("count"));
        assertEquals("2026-12-20", shown.get("due_internal"));
        Map<String, Object> hidden = ppFull("WRITING", ck, false, docs, cnt, plan, false);
        assertNull(sub(hidden, "submit").get("submitted_on"));
        assertNull(sub(hidden, "appr").get("count"));
        assertNull(hidden.get("due_internal"));
        assertEquals(Boolean.FALSE, hidden.get("due_internal_tbd"));
        assertEquals("2026-12-21", sub(hidden, "pt").get("date"));         // 날짜는 유지
        assertEquals("DONE", sub(hidden, "submit").get("state"));          // 상태는 유지
        assertEquals("2026-12-06", sub(hidden, "submit").get("approved_on"));
    }

    @Test
    public void S2_F4_제출을_마친_건은_내부_마감이_지나도_세_칸이_DONE이고_done_값은_사실대로다() {
        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        ck.put(PrepSubmitLedger.COL, check(PrepSubmitLedger.COL, "DONE", "2026-12-06"));
        Map<String, PrepPlanDate> late = planOf(planRow("PROPOSAL", "2026-12-01", 0));
        Map<String, Object> out = ppFull("WRITING", ck, false, Collections.<String, PrepDocCount>emptyMap(),
                Collections.<String, Integer>emptyMap(), late, true);
        for (String key : new String[] {"proposal", "docs", "appr", "submit"}) {
            assertEquals(key, "DONE", sub(out, key).get("state"));
        }
        assertEquals(Boolean.FALSE, sub(out, "proposal").get("done"));
        assertEquals(Boolean.FALSE, sub(out, "docs").get("done"));
        assertEquals(Boolean.FALSE, sub(out, "appr").get("done"));
        // 확정 취소 대기 + 서류 숫자를 못 읽음 — 제출 칸과 같이 DONE
        Map<String, Object> reopen = pp("WRITING", ck, true, null, late, Collections.<String, EventSched>emptyMap(), true, true);
        assertEquals("REOPEN_PENDING", sub(reopen, "submit").get("status"));
        for (String key : new String[] {"proposal", "docs", "appr", "submit"}) {
            assertEquals(key, "DONE", sub(reopen, key).get("state"));
        }
    }

    // ── list() 단위 — 질의별 실패, hideNames, 상세를 못 여는 진행 줄 ──────────────────
    private SysUser leadUser() {
        SysUser lead = new SysUser();
        lead.setEmpNo("3361829");
        lead.setName("윤서준");
        lead.setRole(BidAssignmentService.MEMBER_ROLE);
        return lead;
    }

    private BidPrep goalPrep(String state) {
        BidPrep p = prepOf(state);
        p.setOriginCd("GOAL");
        return p;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> onlyPrep(Map<String, Object> out) {
        List<Map<String, Object>> rows = (List<Map<String, Object>>) out.get("rows");
        assertEquals(1, rows.size());
        return (Map<String, Object>) rows.get(0).get("proposal_prep");
    }

    private void stubBoard(String state, boolean canView) {
        when(preps.selectList()).thenReturn(Collections.singletonList(goalPrep(state)));
        when(prepSvc.boardCanSee(any(SysUser.class), any(BidPrep.class))).thenReturn(canView);
        // canView 는 reach 가 null 이어도 4인자를 부른다 — reach·hp 는 null 일 수 있어 any() (타입 지정 any(X.class)는 null 을 안 받는다)
        when(prepSvc.boardCanSee(any(SysUser.class), any(BidPrep.class), any(), any())).thenReturn(canView);
        when(plans.selectCurrentBySteps(anyList())).thenReturn(Collections.<PrepPlanDate>emptyList());
        when(events.currentAll()).thenReturn(Collections.<String, EventSched>emptyMap());
        when(preps.selectValidAttachCountsByTask("PROP_APPR")).thenReturn(Collections.<com.kbstar.kgi.ggreport.web.domain.PrepCaseAgg>emptyList());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void S2_A8_일정_질의가_실패해도_목록은_나오고_proposal_prep_known_false() {
        stubBoard("WRITING", true);
        when(plans.selectCurrentBySteps(anyList())).thenThrow(new DataRetrievalFailureException("fail"));
        Map<String, Object> out = svc.list(leadUser(), false, "dept");
        Map<String, Object> pr = onlyPrep(out);
        assertNotNull(pr);
        assertEquals(Boolean.FALSE, pr.get("known"));
        assertEquals(Integer.valueOf(0), sub(pr, "appr").get("count"));   // 품의 질의는 살아 있다
        assertEquals(3, out.get("due_soon_days"));
        assertNotNull(((List<Map<String, Object>>) out.get("rows")).get(0).get("cells"));   // 다른 키는 그대로
    }

    @Test
    public void S2_A8b_행사_질의만_실패해도_나머지는_살아_있다() {
        stubBoard("WRITING", true);
        when(events.currentAll()).thenThrow(new IllegalStateException("fail"));   // RuntimeException 전반을 잡는다
        Map<String, Object> pr = onlyPrep(svc.list(leadUser(), false, "dept"));
        assertEquals(Boolean.TRUE, pr.get("known"));
        assertEquals(Integer.valueOf(0), sub(pr, "appr").get("count"));
        assertNull(sub(pr, "pt").get("time"));
    }

    @Test
    public void S2_A8c_품의_건수_질의만_실패하면_appr_count만_null이다() {
        stubBoard("WRITING", true);
        when(preps.selectValidAttachCountsByTask("PROP_APPR")).thenThrow(new DataRetrievalFailureException("fail"));
        Map<String, Object> pr = onlyPrep(svc.list(leadUser(), false, "dept"));
        assertEquals(Boolean.TRUE, pr.get("known"));
        assertNull(sub(pr, "appr").get("count"));
        assertEquals(Boolean.FALSE, sub(pr, "appr").get("done"));
    }

    @Test
    public void S2_P3_이름을_가리는_줄은_proposal_prep이_통째_null이다() {
        stubBoard("CANCELLED", false);   // 끝난 건 + 상세를 못 연다 → hideNames
        assertNull(onlyPrep(svc.list(leadUser(), true, "dept")));
    }

    @Test
    public void S2_P3_상세를_못_여는_진행_줄은_시각_장소_내부_마감_건수를_비우고_날짜는_남긴다() {
        stubBoard("WRITING", false);
        when(plans.selectCurrentBySteps(anyList())).thenReturn(java.util.Arrays.asList(
                planRow("PT", "2026-12-20", 0), planRow("PROPOSAL", "2026-12-18", 0)));
        EventSched e = new EventSched();
        e.setBidCaseId(BID);
        e.setEventCd("PT");
        e.setStartTime("14:00");
        e.setPlace("본점 회의실");
        Map<String, EventSched> ev = new HashMap<String, EventSched>();
        ev.put(BID + "|PT", e);
        when(events.currentAll()).thenReturn(ev);
        com.kbstar.kgi.ggreport.web.domain.PrepCaseAgg agg = new com.kbstar.kgi.ggreport.web.domain.PrepCaseAgg();
        agg.setBidCaseId(BID);
        agg.setCnt(3);
        when(preps.selectValidAttachCountsByTask("PROP_APPR")).thenReturn(Collections.singletonList(agg));
        Map<String, Object> pr = onlyPrep(svc.list(leadUser(), false, "dept"));
        assertNotNull(pr);                                                  // 진행 줄은 통째 null 아님
        assertNull(sub(pr, "pt").get("time"));
        assertNull(sub(pr, "pt").get("place"));
        assertEquals("2026-12-20", sub(pr, "pt").get("date"));
        assertNull(pr.get("due_internal"));
        assertNull(sub(pr, "appr").get("count"));
        assertNull(sub(pr, "submit").get("submitted_on"));
        assertEquals(Boolean.TRUE, sub(pr, "appr").get("done"));            // 상태는 유지
    }

    // ── 12-08 날짜 칸(due_cells) ──
    private static Map<String, PrepMeetingDates.Meeting> mtOf(String step, PrepMeetingDates.Meeting m) {
        Map<String, PrepMeetingDates.Meeting> x = new HashMap<String, PrepMeetingDates.Meeting>();
        x.put(step, m);
        return x;
    }

    private static Map<String, Object> due(String state, Map<String, PrepBoardCheck> ck, Map<String, PrepPlanDate> plan,
                                           Map<String, PrepMeetingDates.Meeting> mt, java.util.Set<String> done, boolean canView, String col) {
        Map<String, Object> out = PrepBoardService.proposalPrep(prepOf(state), ck, false, false, null, false,
                Collections.<String, PrepDocCount>emptyMap(), Collections.<String, Integer>emptyMap(), plan,
                Collections.<String, EventSched>emptyMap(), canView, true, TODAY, 3, mt, done);
        return sub(sub(out, "due_cells"), col);
    }

    @Test
    public void DC1_작성_전에도_위원회_날짜로_판정하고_완료_대상아님_미정을_구분한다() {
        Map<String, PrepBoardCheck> none = Collections.<String, PrepBoardCheck>emptyMap();
        Map<String, PrepPlanDate> np = Collections.<String, PrepPlanDate>emptyMap();
        java.util.Set<String> nd = Collections.<String>emptySet();
        Map<String, PrepMeetingDates.Meeting> late = mtOf("FIN_COMMITTEE", new PrepMeetingDates.Meeting("2026-12-07", false, 1, false, null));
        assertEquals("OVERDUE", due("IN_PROGRESS", none, np, late, nd, true, "FIN_COMMITTEE").get("state"));
        assertEquals("DUE_SOON", due("CONFIRMED", none, np, mtOf("FIN_COMMITTEE", new PrepMeetingDates.Meeting("2026-12-11", false, 1, false, null)), nd, true, "FIN_COMMITTEE").get("state"));
        assertEquals("NONE", due("CANCELLED", none, np, late, nd, true, "FIN_COMMITTEE").get("state"));
        assertEquals("DONE", due("WRITING", none, np, late, Collections.singleton(BID + "|FIN_COMMITTEE"), true, "FIN_COMMITTEE").get("state"));
        assertEquals("NONE", due("WRITING", none, np, late, null, true, "FIN_COMMITTEE").get("state"));   // 완료 읽기 실패
        Map<String, Object> na = due("WRITING", none, np, mtOf("FIN_COMMITTEE", new PrepMeetingDates.Meeting(null, false, 1, false, null, true)), nd, true, "FIN_COMMITTEE");
        assertEquals("NA", na.get("state"));
        assertNull(na.get("date"));
        Map<String, Object> tbd = due("WRITING", none, np, mtOf("FIN_COMMITTEE", new PrepMeetingDates.Meeting(null, true, 1, false, null)), nd, true, "FIN_COMMITTEE");
        assertEquals(Boolean.TRUE, tbd.get("tbd"));
        assertEquals("NONE", tbd.get("state"));
    }

    @Test
    public void DC2_이사회_세_칸은_칸마다_판정하고_자료_날짜는_상세를_못_여는_줄에_싣지_않는다() {
        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        ck.put("BOARD_AUDIT", check("BOARD_AUDIT", "DONE", "2026-12-01"));
        ck.put("BOARD_COMPLIANCE", check("BOARD_COMPLIANCE", "NA", "2026-12-01"));
        Map<String, PrepPlanDate> np = Collections.<String, PrepPlanDate>emptyMap();
        java.util.Set<String> nd = Collections.<String>emptySet();
        Map<String, PrepMeetingDates.Meeting> mt = mtOf("BOARD", new PrepMeetingDates.Meeting("2026-12-07", false, 0, true, null));
        assertEquals("OVERDUE", due("WRITING", ck, np, mt, nd, true, "BOARD_SECRETARIAT").get("state"));
        assertEquals("DONE", due("WRITING", ck, np, mt, nd, true, "BOARD_AUDIT").get("state"));
        assertNull(due("WRITING", ck, np, mt, nd, true, "BOARD_COMPLIANCE").get("date"));
        Map<String, Object> hidden = due("WRITING", ck, np, mt, nd, false, "BOARD_SECRETARIAT");
        assertNull(hidden.get("date"));
        assertEquals("NONE", hidden.get("state"));
    }

    @Test
    public void DC3_결과_발표_뒤_협약식은_판정하고_협약_완료_건은_칠하지_않는다() {
        Map<String, PrepPlanDate> plan = planOf(planRow("CEREMONY", "2026-12-07", 0), planRow("PT", "2026-12-07", 0));
        java.util.Set<String> nd = Collections.<String>emptySet();
        Map<String, PrepBoardCheck> won = new HashMap<String, PrepBoardCheck>();
        won.put("RESULT", check("RESULT", "WON", "2026-12-01"));
        assertEquals("OVERDUE", due("WRITING", won, plan, null, nd, true, "CEREMONY").get("state"));
        won.put("CEREMONY", check("CEREMONY", "DONE", "2026-12-07"));
        assertEquals("DONE", due("WRITING", won, plan, null, nd, true, "CEREMONY").get("state"));
        assertEquals("NONE", due("WRITING", won, plan, null, nd, true, "PT").get("state"));
    }

    @Test
    public void DC4_개최일_읽기가_실패해도_목록은_나오고_known_false() {
        stubBoard("WRITING", true);
        when(meetings.resolve(any())).thenThrow(new DataRetrievalFailureException("fail"));
        Map<String, Object> pr = onlyPrep(svc.list(leadUser(), false, "dept"));
        assertEquals(Boolean.FALSE, pr.get("known"));
        assertEquals("NONE", sub(sub(pr, "due_cells"), "FIN_COMMITTEE").get("state"));
    }
}
