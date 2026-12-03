package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.MinutesSettings;
import com.kbstar.kgi.ggreport.web.domain.BoardMinutes;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.BoardMinutesMapper;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * NEXT 140 C2a S2 — 관심 기관 건 회의록은 ♥ 주인·활성 담당이 아니면 부장·팀장·개인 공개·관리자 모두 NONE(fail-closed).
 * 관문 판정(BoardAccess.watchDecide)을 대역으로 고정해 BoardMinutesAccess.decide 의 순서만 본다.
 * 'Q 미답 — 관리자 감사 열람 남길지 기획 결정 대기': 답이 나면 관리자 단언을 바꾼다.
 */
public class BoardMinutesAccessWatchTest {

    private static final String BID = "bid-watch-1";

    private static SysUser user(String emp, String role) {
        SysUser u = new SysUser();
        u.setEmpNo(emp);
        u.setRole(role);
        u.setStatus("ACTIVE");
        return u;
    }

    private static BoardMinutes head() {
        BoardMinutes h = new BoardMinutes();
        h.setMinutesId(1L);
        h.setBidCaseId(BID);
        h.setCreatedBy("3361829");
        return h;
    }

    private BoardMinutesAccess access(Boolean watch, boolean admin) {
        return access(watch, admin, 1);   // 개인 공개가 있어도 관심 건이면 막힌다
    }

    private BoardMinutesAccess access(Boolean watch, boolean admin, int grantCount) {
        BoardAccess board = mock(BoardAccess.class);
        when(board.watchDecide(anyString(), anyString())).thenReturn(watch);
        when(board.inOrgReach(any(), any())).thenReturn(true);
        when(board.canReadCase(anyString(), anyString())).thenReturn(true);
        when(board.canWriteCase(anyString(), anyString())).thenReturn(true);
        BoardMinutesMapper mapper = mock(BoardMinutesMapper.class);
        when(mapper.countGrant(anyLong(), anyString(), anyString())).thenReturn(grantCount);
        PermissionService perms = mock(PermissionService.class);
        when(perms.canAdmin(anyString())).thenReturn(admin);
        MinutesSettings settings = mock(MinutesSettings.class);
        when(settings.getUploaderDays()).thenReturn(30);
        return new BoardMinutesAccess(board, mapper, perms, settings);
    }

    @Test
    public void 관심_건_회의록은_부장_팀장_등록자_개인공개_관리자_모두_NONE() {
        BoardMinutesAccess a = access(Boolean.FALSE, true);
        BoardMinutes h = head();
        for (SysUser u : new SysUser[] {
                user("2674805", BidAssignmentService.HEAD_ROLE),
                user("5047192", BidAssignmentService.LEAD_ROLE),
                user("3361829", BidAssignmentService.MEMBER_ROLE),   // 등록자(createdBy) — 관문이 FALSE 면 UPLOADER 도 막힌다
                user("9990001", "관리자")}) {
            BoardMinutesAccess.Decision d = a.decide(u, h);
            assertEquals(u.getEmpNo(), BoardMinutesAccess.Via.NONE, d.via);
            assertEquals(u.getEmpNo(), false, d.view);
        }
    }

    @Test
    public void 관심_건_아님_null_이면_기존_규칙_그대로_관리자는_감사_열람() {
        BoardMinutesAccess a = access(null, true, 0);   // 개인 공개 없음 — 있으면 GRANTEE 가 ADMIN 보다 먼저(기존 순서)
        assertEquals(BoardMinutesAccess.Via.ADMIN, a.decide(user("9990001", "관리자"), head()).via);
        assertEquals(BoardMinutesAccess.Via.HEAD, a.decide(user("2674805", BidAssignmentService.HEAD_ROLE), head()).via);
    }

    @Test
    public void 관문이_TRUE_주인_담당이면_기존_규칙을_탄다() {
        BoardMinutesAccess a = access(Boolean.TRUE, false);
        assertEquals(BoardMinutesAccess.Via.HEAD, a.decide(user("2674805", BidAssignmentService.HEAD_ROLE), head()).via);
    }
}
