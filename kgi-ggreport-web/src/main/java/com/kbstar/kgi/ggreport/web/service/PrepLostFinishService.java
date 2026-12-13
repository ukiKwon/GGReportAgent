package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepLostFinish;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepLostFinishMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 결과발표 '탈락' 마무리(사용자 12-13 밤 ⓐ) — 담당이 탈락을 고르고 확인 창을 확인하면 기록 1줄 + 그 건 팀장에게 쪽지.
 * 건 닫기(중단 LOST_END, 팀장)와 별개다 — 상태·담당 배정·목표 연결을 바꾸지 않는다. 사유는 받지 않는다.
 * 유효 = 결과발표 현재 개정이 LOST 이고 그 개정 번호에 마무리 줄이 있음(계산, 108 헤더). 결과를 바꾸면 자동 무효(줄은 남김).
 * '-' 범위 = 결과발표 뒤 14칸(COLS) — 칸에 '대상 아님'을 써넣지 않는다(화면이 lost_finished 로 그린다).
 * ⚠️ X-Emp-No 자기신고 위의 업무 규칙이다(사칭 방지 아님). finish() 는 PrepBoardService.save 트랜잭션 안(건 행 잠금 뒤)에서만 부른다.
 */
@Service
public class PrepLostFinishService {

    public static final String ACT_FINISH = "LOST_FINISH", ACT_SAME = "LOST_FINISH_SAME", ACT_VOID = "LOST_FINISH_VOID";
    public static final String BUTTON = "lost_finish";
    /** 결과발표 뒤 단계(PrepBoardColumns 순서) — 우선협상·협약서·협약체결품의 6·사후 관리 5·협약식. */
    public static final List<String> COLS = Collections.unmodifiableList(Arrays.asList(
            "PRIORITY_NEGO", "AGREE_LEGAL",
            "CONTRACT_AUDIT", "CONTRACT_MONITOR", "CONTRACT_STRATEGY", "CONTRACT_PROPERTY", "CONTRACT_LEGAL", "CONTRACT_BRANCH",
            "ATM", "KB_CARD", "IT_BUILD", "VIP", "RATE_APPROVAL",
            "CEREMONY"));

    /** 12-14 — 마무리된 건의 협약식(일시·장소·협약 일자) 저장을 막을 때의 409 LOST_FINISHED 문구(EventScheduleService·PrepPlanService 공용). */
    public static final String CEREMONY_BLOCKED_MSG = "탈락으로 마무리한 건이라 협약식을 적지 않습니다. 결과발표를 바꾸면 다시 적을 수 있습니다.";

    private final PrepLostFinishMapper mapper;
    private final PrepBoardMapper boards;
    private final PrepMapper preps;
    private final BidAssignmentService assignments;
    private final SysUserMapper users;
    private final NotificationCommandService notes;

    public PrepLostFinishService(PrepLostFinishMapper mapper, PrepBoardMapper boards, PrepMapper preps,
                                 BidAssignmentService assignments, SysUserMapper users, NotificationCommandService notes) {
        this.mapper = mapper; this.boards = boards; this.preps = preps;
        this.assignments = assignments; this.users = users; this.notes = notes;
    }

    public boolean isFinished(String bid) {
        return bid != null && mapper.selectValidOne(bid) != null;
    }

    public Set<String> finishedCaseIds() {
        return new HashSet<String>(mapper.selectValidCaseIds());
    }

    public boolean existsForRev(String bid, int revNo) {
        return mapper.countForRev(bid, revNo) > 0;
    }

    /** 상세 응답 lost_finish — mayFinish: 활성 담당 + 목표 건 + 체크 가능 상태(호출한 쪽이 정함). */
    public Map<String, Object> view(String bid, boolean mayFinish) {
        PrepLostFinish f = mapper.selectValidOne(bid);
        PrepBoardCheck r = boards.selectCurrentOne(bid, "RESULT");
        boolean lost = r != null && PrepStage5.R_LOST.equals(r.getMarkCd());
        Map<String, Object> v = new LinkedHashMap<String, Object>();
        v.put("finished", f != null);
        v.put("finished_on", f == null ? null : PrepBoardService.kstDate(f.getFinishedAt()));
        v.put("by_name", f == null ? null : f.getActorName());
        v.put("can_finish", mayFinish && lost && f == null);   // 옛 탈락 건(마무리 없이 탈락만 저장) — 같은 PUT 에 finish_lost 로 마무리
        return v;
    }

    /** 결과발표 개정 resultRev(LOST)에 마무리. 이미 있으면 same(쪽지 없음). */
    Result finish(SysUser me, Actor actor, BoardUiIds.Ui ui, BidPrep p, int resultRev) {
        String bid = p.getBidCaseId();
        if (existsForRev(bid, resultRev)) {
            return new Result(true, 0, false);
        }
        Set<String> to = leadsToNotify(me, p);
        boolean unresolved = to.isEmpty() && !assignments.leadsCaseTeam(me, p);   // 누른 사람이 그 건 팀장이면 0통이어도 정상
        PrepLostFinish f = new PrepLostFinish();
        f.setBidCaseId(bid); f.setResultRevNo(resultRev);
        f.setActorEmpNo(me.getEmpNo()); f.setActorName(PrepBoardService.actorName(me));
        f.setEmpVerified(BoardMaterialService.verified(actor));
        f.setScreenId(ui.getScreen()); f.setButtonId(ui.getButton()); f.setUiValid(ui.isValid() ? 1 : 0);
        f.setNotifiedCnt(to.size());
        f.setFinishedAt(Times.nowIso());
        try {
            mapper.insertFinish(f);
        } catch (DuplicateKeyException e) {   // 건 행 잠금을 지나친 동시 마무리의 마지막 방어선
            return new Result(true, 0, false);
        }
        String inst = preps.selectInstitutionNameByBid(bid);
        String who = me.getName() == null || me.getName().trim().isEmpty() ? "담당자" : me.getName().trim();   // 사번으로 대체하지 않는다(security 12-13)
        String subj = BidSubjects.label(preps.selectBidSubject(bid));   // 입찰 대상 표시 이름(금고·자금관리·법인카드 등) — 없으면 기관명만
        String body = "[탈락 마무리] " + who + "님이 '" + (inst == null ? "" : inst) + (subj == null ? "" : " · " + subj)
                + "' 제안 준비를 탈락으로 마쳤습니다. 기관 상세 오른쪽 위 [탈락 건 종료…]로 건을 닫아 주세요.";
        for (String emp : to) {
            notes.create(emp, PrepService.KIND_START_NOTICE, body, null, null, null, null, me.getName());   // institution_id 를 싣지 않는다(타임라인에 섞이지 않게, 시작 알림과 같은 방식)
        }
        return new Result(false, to.size(), unresolved);
    }

    /** 그 건 팀장 — 활성 담당마다 (영업팀장이면 본인(활성일 때만), 아니면 수동 결재선의 같은 팀 팀장) 중 abort 권한 기준(leadsCaseTeam)을 통과한 사람. 본인 제외. */
    private Set<String> leadsToNotify(SysUser me, BidPrep p) {
        Set<String> to = new LinkedHashSet<String>();
        for (String e : assignments.activeEmpNos(p.getBidCaseId())) {
            SysUser u = users.selectByEmpNo(e);
            if (u == null) { continue; }
            boolean lead = BidAssignmentService.LEAD_ROLE.equals(u.getRole() == null ? "" : u.getRole().trim());
            SysUser l = lead ? (ApproverRules.active(u) ? u : null) : assignments.sameTeamLead(u);   // 비활성 팀장에게는 보내지 않는다(security 12-13)
            if (l != null && assignments.leadsCaseTeam(l, p)) { to.add(l.getEmpNo()); }
        }
        to.remove(me.getEmpNo());
        return to;
    }

    public static final class Result {
        private final boolean same;
        private final int notified;
        private final boolean unresolved;
        Result(boolean same, int notified, boolean unresolved) { this.same = same; this.notified = notified; this.unresolved = unresolved; }
        public boolean isSame() { return same; }
        public int getNotified() { return notified; }
        public boolean isUnresolved() { return unresolved; }
    }
}
