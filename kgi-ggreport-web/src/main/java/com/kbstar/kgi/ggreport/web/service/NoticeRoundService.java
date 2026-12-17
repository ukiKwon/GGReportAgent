package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.NoticeInstRef;
import com.kbstar.kgi.ggreport.web.domain.NoticeRound;
import com.kbstar.kgi.ggreport.web.domain.NoticeRoundLog;
import com.kbstar.kgi.ggreport.web.domain.NoticeRoundView;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.NoticeRoundIn;
import com.kbstar.kgi.ggreport.web.mapper.NoticeRoundMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.NoticeUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.apache.ibatis.session.RowBounds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 공고 상태 기록(037, NEXT 30 2단계) — 입찰 회차 + 판정 이력(추가 전용).
 * <ul>
 *   <li>회차 키 = 기관 + 회차 순번. 회차 행은 첫 판정 저장 때 생긴다. 기관당 열린 회차 1개 — 기관 행 FOR UPDATE 로 직렬화.</li>
 *   <li>회차 닫힘: 저장 때 서버 DB 의 INSTITUTIONS.LAST_BID 가 ANCHOR_LAST_BID 보다 뒤면 닫고 새 회차에 적는다(화면 값으로 닫지 않는다).</li>
 *   <li>낙관적 잠금: 화면이 본 (round_seq, base_rev_no) 가 지금과 다르면 409(STALE·ROUND_CHANGED).</li>
 *   <li>'공고 종료'·'입찰 없음' + 진행 중 제안 → 버튼이 save_confirmed 가 아니면 409 ACTIVE_PREP_CONFIRM_REQUIRED(막지 않고 확인만 요구).</li>
 *   <li>'입찰 없음(NO_BID, 040)은 이력 INSERT 뒤 같은 트랜잭션에서 그 회차를 닫는다(CLOSE_REASON NO_BID). current() 는 그 회차가 기관의 마지막 회차이고 기관 자료가 넘어가지 않았으면 round_closed=true 로 함께 내보낸다.</li>
 *   <li>저장 자격 = 기관 레코드 수정 권한 AND 영업팀·영업팀장·영업부장({@link #canJudge}) — 컨트롤러 거부와 current() 의 can_edit 가 같은 함수를 쓴다(security 11-16 중-1·중-4).</li>
 * </ul>
 * ⚠️ 처리자는 Actor(X-Emp-No 자기신고일 수 있음)로만 채운다. 경과·미처리·자동 표시는 화면이 계산하고 서버는 스냅샷만 남긴다(planner 11-16 Q-07 ②).
 */
@Service
public class NoticeRoundService {

    private static final Logger LOG = LoggerFactory.getLogger(NoticeRoundService.class);
    static final String NOTE_SENDER = "시스템";
    static final String CLOSE_SOURCE_ADVANCED = "SOURCE_ADVANCED";
    static final String CLOSE_NO_BID = "NO_BID";
    static final String SRC_INST_DATA = "INST_DATA";
    static final int HISTORY_ROUNDS = 20;
    static final int HISTORY_LOGS = 200;

    private final NoticeDeadlineAccess deadlineAccess;
    private final NoticeRoundMapper mapper;
    private final PrepMapper preps;
    private final SysUserMapper users;
    private final PermissionService permissions;
    private final NotificationCommandService notes;   // 12-16 공고 기간 수정 쪽지(활성 담당자에게, 값·의견 없음)

    public NoticeRoundService(NoticeRoundMapper mapper, PrepMapper preps, SysUserMapper users, PermissionService permissions,
                              NotificationCommandService notes, NoticeDeadlineAccess deadlineAccess) {
        this.deadlineAccess = deadlineAccess;
        this.mapper = mapper;
        this.preps = preps;
        this.users = users;
        this.permissions = permissions;
        this.notes = notes;
    }

    /**
     * 공고 상태를 저장할 수 있는 사람인가 — 기관 레코드 수정 권한(map edit)이 있고 역할이 영업팀·영업팀장·영업부장일 때만.
     * 컨트롤러의 403 과 current() 의 can_edit 가 이 함수 하나를 쓴다(화면은 보이는데 서버가 막는 갈림 방지).
     * ⚠️ 사번·역할은 X-Emp-No 자기신고 위의 업무 규칙이다(사칭 방지가 아니다).
     */
    @Transactional(readOnly = true)
    public boolean canJudge(String empNo) {
        if (!permissions.canEditInstitution(empNo)) {
            return false;
        }
        SysUser u = users.selectByEmpNo(empNo);
        return u != null && HeadRules.isSales(u.getRole());
    }

    /** 기관별 지금 회차의 최신 판정(기관 자료가 넘어간 회차는 뺀다 — 화면은 그 기관을 '기록 없음'으로 센다). */
    @Transactional(readOnly = true)
    public Map<String, Object> current(String empNo) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("items", currentItems());
        out.put("can_edit", canJudge(empNo));
        out.put("today", Times.todayKst());
        return out;
    }

    /**
     * current() 의 items — 사번 없이(예상 공고일 알림 판정·훑기용, NEXT 120 ⑥). 판정 규칙은 한 벌이다.
     * ⚠️ 같은 클래스 안에서 부르면 프록시를 거치지 않아 아래 @Transactional 은 효과가 없다 — 바깥(호출하는 서비스·컨트롤러)이 트랜잭션을 잡을 때만 그 안에서 돈다(security C8).
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> currentItems() {
        String today = Times.todayKst();
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        Set<String> seen = new HashSet<String>();
        for (NoticeRoundView v : mapper.selectOpenCurrent()) {
            if (!seen.add(v.getInstitutionId())) {
                continue;   // 열린 회차가 둘(정합성 깨짐, Q10) — 순번 큰 것만
            }
            if (NoticeRoundRules.advanced(v.getAnchorLastBid(), v.getCurLastBid())) {
                continue;
            }
            items.add(currentItem(v, false, today));
        }
        // 040: 입찰 없음으로 닫힌 회차 — 열린 회차가 있는 기관은 위에서 이미 seen 이라 건너뛴다. 기준 = 닫을 때 읽은 LAST_BID(없으면 회차를 열 때 값)
        for (NoticeRoundView v : mapper.selectClosedNoBidCurrent()) {
            if (!seen.add(v.getInstitutionId())) {
                continue;
            }
            String base = v.getClosedLastBid() != null ? v.getClosedLastBid() : v.getAnchorLastBid();
            if (NoticeRoundRules.advanced(base, v.getCurLastBid())) {
                continue;   // 그 뒤로 기관 자료가 다음 회차로 넘어감 — 화면은 '기록 없음'으로 센다
            }
            items.add(currentItem(v, true, today));
        }
        return items;
    }

    /**
     * 기관 → 담당 공고 마감일(날짜일 때만). 열린 회차의 것만 — '입찰 없음'으로 닫힌 회차의 마감은 넘기지 않는다(security 12-16 중-1).
     * 제출 마감 병합(SubmitDue)의 입력이며, 금고 건·진행 중 건에만 붙이는 것은 부르는 쪽(SubmitDue·각 서비스)이 정한다.
     */
    @Transactional(readOnly = true)
    public Map<String, String> recordEndByInstitution() {
        Map<String, String> out = new HashMap<String, String>();
        for (Map<String, Object> it : currentItems()) {
            String e = NoticePeriod.endIfOpen(it);
            if (e != null) {
                out.put(String.valueOf(it.get("institution_id")), e);
            }
        }
        return out;
    }

    /** 기관 하나 — recordEndByInstitution 과 같은 규칙(열린 회차가 있고 기관 자료가 넘어가지 않았을 때만, 닫힌 회차는 null). */
    @Transactional(readOnly = true)
    public String recordEndOf(String inst) {
        if (inst == null) {
            return null;
        }
        NoticeInstRef ref = mapper.selectInstitution(inst);
        if (ref == null) {
            return null;
        }
        List<NoticeRound> opens = mapper.selectOpenRounds(inst);
        if (opens.isEmpty()) {
            return null;
        }
        NoticeRound r = opens.get(0);
        if (NoticeRoundRules.advanced(r.getAnchorLastBid(), ref.getLastBid())) {
            return null;
        }
        NoticeRoundLog l = mapper.selectLatestLog(inst, r.getRoundSeq());
        return l == null ? null : NoticePeriod.end(l.getNoticeEndDate(), l.getNoticeEndTbd());
    }

    private static Map<String, Object> currentItem(NoticeRoundView v, boolean closed, String today) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("institution_id", v.getInstitutionId());
        m.put("round_seq", v.getRoundSeq());
        m.put("rev_no", v.getRevNo());
        m.put("status_cd", v.getStatusCd());
        m.put("handler_name", v.getHandlerName());
        m.put("emp_verified", v.getEmpVerified() == 1);
        m.put("handled_at", v.getHandledAt());
        m.put("round_closed", closed);
        m.put("close_reason_cd", closed ? v.getCloseReasonCd() : null);
        m.put("notice_start_date", v.getNoticeStartDate());             // 12-16 공고 기간(담당 값). null = 비움
        m.put("notice_start_tbd", v.getNoticeStartTbd() == 1);
        m.put("notice_end_date", v.getNoticeEndDate());
        m.put("notice_end_tbd", v.getNoticeEndTbd() == 1);
        m.put("notice_start_kind", NoticePeriod.startKind(v.getStatusCd(), v.getNoticeStartDate(), v.getNoticeStartTbd() == 1, today));   // confirmed|expected|tbd|null — 화면도 이 값을 쓴다(판정 한 벌)
        return m;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> history(String instRaw, String empNo) {
        String inst = requireInstId(instRaw);
        NoticeInstRef ref = mapper.selectInstitution(inst);
        if (ref == null) {
            throw ApiException.notFound("institution not found");
        }
        List<NoticeRoundLog> logs = mapper.selectLogs(inst, new RowBounds(0, HISTORY_LOGS + 1));   // 한 건 더 읽어 넘쳤는지 안다
        boolean truncated = logs.size() > HISTORY_LOGS;
        if (truncated) {
            logs = logs.subList(0, HISTORY_LOGS);
        }
        Map<Integer, List<Map<String, Object>>> byRound = new HashMap<Integer, List<Map<String, Object>>>();
        for (NoticeRoundLog l : logs) {
            List<Map<String, Object>> list = byRound.get(l.getRoundSeq());
            if (list == null) {
                list = new ArrayList<Map<String, Object>>();
                byRound.put(l.getRoundSeq(), list);
            }
            list.add(logView(l));
        }
        List<Map<String, Object>> rounds = new ArrayList<Map<String, Object>>();
        for (NoticeRound r : mapper.selectRounds(inst, new RowBounds(0, HISTORY_ROUNDS))) {
            boolean open = r.getClosedAt() == null;
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("round_seq", r.getRoundSeq());
            m.put("open", open);
            m.put("stale", open && NoticeRoundRules.advanced(r.getAnchorLastBid(), ref.getLastBid()));
            m.put("opened_at", r.getOpenedAt());
            m.put("closed_at", r.getClosedAt());
            m.put("close_reason_cd", r.getCloseReasonCd());
            List<Map<String, Object>> ls = byRound.get(r.getRoundSeq());
            m.put("logs", ls == null ? Collections.<Map<String, Object>>emptyList() : ls);
            rounds.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("can_edit_deadline", canJudge(empNo) && deadlineAccess.canEdit(empNo, inst));
        out.put("institution_id", inst);
        out.put("rounds", rounds);
        out.put("truncated", truncated);
        return out;
    }

    /** 호출 전에 컨트롤러가 requireInstitutionEdit 와 {@link #canJudge} 를 지난다. */
    @Transactional
    public Map<String, Object> save(String instRaw, NoticeRoundIn in, Actor actor, BoardUiIds.Ui ui) {
        String inst = requireInstId(instRaw);
        NoticeRoundRules.Parsed p = NoticeRoundRules.parse(in, LocalDate.parse(Times.todayKst()));
        // ⚠️ 이 트랜잭션의 첫 DB 문장은 기관 행 잠금이다 — 위에 SELECT 를 끼우지 않는다(MySQL RR 첫 일관 읽기, PrepService.confirm 과 같은 이유).
        NoticeInstRef ref = mapper.lockInstitution(inst);
        if (ref == null) {
            throw ApiException.notFound("institution not found");
        }
        String now = Times.nowIso();
        List<NoticeRound> opens = mapper.selectOpenRounds(inst);
        NoticeRound open = opens.isEmpty() ? null : opens.get(0);
        Integer closedSeq = null;
        if (open != null && open.getAnchorLastBid() == null && ref.getLastBid() != null) {
            mapper.fillAnchor(inst, open.getRoundSeq(), ref.getLastBid());   // 빈 기준을 채울 뿐 닫지 않는다(자료가 늦게 채워진 것)
        } else if (open != null && NoticeRoundRules.advanced(open.getAnchorLastBid(), ref.getLastBid())) {
            mapper.closeRound(inst, open.getRoundSeq(), now, CLOSE_SOURCE_ADVANCED, actor.getEmpNo(), ref.getLastBid());
            closedSeq = open.getRoundSeq();
            open = null;
        }
        if (open == null) {   // 입찰 없음으로 닫힌 회차 뒤에는 기관 자료(다음 입찰 예정일)가 넘어갈 때까지 새 회차를 열지 않는다(사용자 11-17). 아직 아무것도 쓰지 않았다.
            List<NoticeRound> lastRound = mapper.selectRounds(inst, new RowBounds(0, 1));
            NoticeRound last = lastRound.isEmpty() ? null : lastRound.get(0);
            if (last != null && last.getClosedAt() != null && CLOSE_NO_BID.equals(last.getCloseReasonCd())) {
                String base = last.getClosedLastBid() != null ? last.getClosedLastBid() : last.getAnchorLastBid();
                if (!NoticeRoundRules.advanced(base, ref.getLastBid())) {
                    throw conflict("NO_BID_CLOSED", "이번 회차는 '입찰 없음'으로 닫혔습니다. 기관 정보에서 다음 입찰 예정일이 바뀌면 새 회차를 적을 수 있습니다.", null);
                }
            }
        }
        Integer curSeq = open == null ? null : open.getRoundSeq();
        NoticeRoundLog cur = curSeq == null ? null : mapper.selectLatestLog(inst, curSeq);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (!Objects.equals(curSeq, p.roundSeq)) {
            throw conflict("ROUND_CHANGED", "회차가 바뀌었거나 다른 사람이 먼저 기록했습니다. 목록을 새로 불러온 뒤 다시 저장하세요.", cur);
        }
        if (curRev != p.baseRev) {
            throw conflict("STALE", "다른 사람이 먼저 기록했습니다. 최신 기록을 확인하고 다시 저장하세요.", cur);
        }
        LocalDate todayDate = LocalDate.parse(Times.todayKst());
        if (p.periodGiven) {
            NoticeRoundRules.checkPeriodRange(p, cur, todayDate);   // 바뀐 날짜만 범위 검사
        } else {
            NoticeRoundRules.carryPeriod(p, cur);                   // 옛 화면 — 직전 값을 잇는다(지우지 않는다)
            NoticeRoundRules.checkClosedStart(p, todayDate);        // 이어 받은 미래 시작일 + '공고 종료' 조합도 막는다
        }
        boolean periodChanged = NoticeRoundRules.periodChanged(cur, p);
        if (cur != null && NoticeRoundRules.sameJudgment(cur, p)) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("saved", false);
            out.put("code", "NO_CHANGE");
            out.put("round_seq", curSeq);
            out.put("rev_no", curRev);
            return out;
        }
        List<String> active = preps.selectActiveMainStatesByInstitution(inst);   // NEXT 125 S3b — 금고 건만
        String activeState = active.isEmpty() ? null : active.get(0);
        // 공고 마감은 진행 중 금고 건의 공식 마감에도 반영된다. 권한 검사 뒤 확인 패턴을 적용한다(문구에 값 없음).
        boolean endChanged = NoticeRoundRules.endChanged(cur, p);
        if (endChanged && !deadlineAccess.canEdit(actor.getEmpNo(), inst)) {
            Map<String, Object> denied = new LinkedHashMap<String, Object>();
            denied.put("code", "NOTICE_DEADLINE_FORBIDDEN");
            denied.put("message", "공고 마감일은 담당 영업 직원과 담당 팀장·부장만 변경할 수 있습니다. 담당자가 없으면 소관 팀에서 변경할 수 있습니다.");
            throw ApiException.withDetail(403, denied);
        }
        boolean ends = NoticeRoundRules.ends(p.status);
        if ((ends || endChanged) && activeState != null && !NoticeUiIds.SAVE_CONFIRMED.equals(ui.getButton())) {
            Map<String, Object> d = new LinkedHashMap<String, Object>();
            d.put("code", "ACTIVE_PREP_CONFIRM_REQUIRED");
            d.put("message", "진행 중인 제안이 있습니다. "
                    + (!ends ? "공고 기간을 수정하려면" : NoticeRoundRules.NO_BID.equals(p.status) ? "입찰 없음으로 기록하려면" : "공고 종료로 기록하려면")
                    + " 확인한 뒤 다시 저장하세요.");
            d.put("prep_state_cd", activeState);
            throw ApiException.withDetail(409, d);
        }
        SysUser me = users.selectByEmpNo(actor.getEmpNo());
        if (me == null || !HeadRules.isSales(me.getRole())) {   // 컨트롤러 canJudge 가 막는다(방어)
            throw new ApiException(403, "이 기능을 쓸 권한이 없습니다.");
        }
        int seq;
        boolean opened = false;
        boolean roundClosed = false;
        try {
            if (curSeq == null) {
                seq = mapper.selectMaxRoundSeq(inst) + 1;
                mapper.insertRound(inst, seq, SRC_INST_DATA, ref.getLastBid(), now, actor.getEmpNo());
                opened = true;
            } else {
                seq = curSeq;
            }
            NoticeRoundLog row = new NoticeRoundLog();
            row.setInstitutionId(inst);
            row.setRoundSeq(seq);
            row.setRevNo(curRev + 1);
            row.setStatusCd(p.status);
            row.setPrevStatusCd(cur == null ? null : cur.getStatusCd());
            row.setOpinion(p.opinion);
            // NEXT_CHECK_DATE·PREV_NEXT_CHECK 는 더 쓰지 않는다(NEXT 171) — 지난 이력 행의 값은 감사 기록이라 그대로 읽어 보인다(logView).
            row.setActivePrep(activeState == null ? 0 : 1);
            row.setActivePrepState(activeState);
            row.setSnapDueDate(p.dueDate);
            row.setSnapDueBasis(p.dueBasis);
            row.setSnapDueConfirmed(p.dueConfirmed);
            row.setSnapAutoKind(p.autoKind);
            row.setSnapAutoDays(p.autoDays);
            row.setSnapLastBid(ref.getLastBid());
            row.setHandlerEmpNo(actor.getEmpNo());
            row.setHandlerName(me.getName());
            row.setEmpVerified(actor.isVerified() ? 1 : 0);
            row.setScreenId(ui.getScreen());
            row.setButtonId(ui.getButton());
            row.setUiValid(ui.isValid() ? 1 : 0);
            row.setHandledAt(now);
            row.setNoticeStartDate(p.startDate);   // 116 공고 기간(12-16)
            row.setNoticeStartTbd(p.startTbd);
            row.setNoticeEndDate(p.endDate);
            row.setNoticeEndTbd(p.endTbd);
            row.setPrevNoticeStartDate(cur == null ? null : cur.getNoticeStartDate());   // 감사: 이전 값
            row.setPrevNoticeStartTbd(cur == null ? 0 : cur.getNoticeStartTbd());
            row.setPrevNoticeEndDate(cur == null ? null : cur.getNoticeEndDate());
            row.setPrevNoticeEndTbd(cur == null ? 0 : cur.getNoticeEndTbd());
            mapper.insertLog(row);
            if (NoticeRoundRules.NO_BID.equals(p.status)) {   // 같은 트랜잭션·같은 기관 잠금 안 — 이력 INSERT 뒤 그 회차를 닫는다
                mapper.closeRound(inst, seq, now, CLOSE_NO_BID, actor.getEmpNo(), ref.getLastBid());
                roundClosed = true;
            }
        } catch (DuplicateKeyException e) {   // 잠금이 있어 정상 경로에선 오지 않는다 — PK 가 마지막 방어선
            throw conflict("STALE", "다른 사람이 먼저 기록했습니다. 최신 기록을 확인하고 다시 저장하세요.", null);
        }
        int notified = endChanged && activeState != null ? notifyActive(inst, me.getName(), actor.getEmpNo()) : 0;
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("saved", true);
        out.put("institution_id", inst);
        out.put("round_seq", seq);
        out.put("rev_no", curRev + 1);
        out.put("round_opened", opened);
        out.put("round_closed", roundClosed);
        out.put("closed_round_seq", closedSeq);
        out.put("status_cd", p.status);
        out.put("notice_start_date", p.startDate);   // 12-16 공고 기간(저장된 값)
        out.put("notice_start_tbd", p.startTbd == 1);
        out.put("notice_end_date", p.endDate);
        out.put("notice_end_tbd", p.endTbd == 1);
        out.put("notice_start_kind", NoticePeriod.startKind(p.status, p.startDate, p.startTbd == 1, Times.todayKst()));
        out.put("period_changed", periodChanged);
        out.put("notified", notified);
        out.put("handler_name", me.getName());
        out.put("emp_verified", actor.isVerified());
        out.put("handled_at", now);
        return out;
    }

    /**
     * 공고 마감이 바뀐 저장 — 그 기관 진행 중 금고 건의 활성 담당자(저장한 본인 제외)에게 쪽지 1통씩. 본문은 '공고 기간 수정됨 · 기관명 · 수정자'뿐 —
     * 날짜·의견 값은 넣지 않는다(security 12-16 상-1 ⓑ). 쪽지 실패가 기록 저장을 막지 않게 건별로 삼키되 warn 으로 남긴다(본문·사번 제외).
     * @return 보낸 수
     */
    private int notifyActive(String inst, String actorName, String actorEmpNo) {
        String instName = mapper.selectInstitutionName(inst);
        String body = "[공고 기간 수정] '" + (instName == null ? "" : instName) + "'의 공고 기간이 수정되었습니다. 수정자: "
                + (actorName == null ? "" : actorName) + ". 기관 상세에서 제출 마감일을 확인해 주세요.";
        int sent = 0;
        for (String emp : mapper.selectActiveMainAssigneeEmpNos(inst)) {
            if (emp == null || emp.equals(actorEmpNo)) {
                continue;
            }
            try {
                notes.create(emp, "쪽지", body, inst, null, null, null, NOTE_SENDER);
                sent++;
            } catch (RuntimeException e) {
                LOG.warn("notice-period note fail {}", e.getClass().getSimpleName());
            }
        }
        return sent;
    }

    private static String requireInstId(String raw) {
        if (!InstitutionHeadService.validInstId(raw)) {
            throw ApiException.notFound("institution not found");
        }
        return raw;
    }

    private static ApiException conflict(String code, String message, NoticeRoundLog cur) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        Map<String, Object> latest = null;
        if (cur != null) {
            latest = new LinkedHashMap<String, Object>();
            latest.put("round_seq", cur.getRoundSeq());
            latest.put("rev_no", cur.getRevNo());
            latest.put("status_cd", cur.getStatusCd());
            latest.put("handler_name", cur.getHandlerName());
            latest.put("handled_at", cur.getHandledAt());
            latest.put("notice_start_date", cur.getNoticeStartDate());   // 12-16 충돌 때 화면이 최신 기간을 보여 줄 수 있게
            latest.put("notice_start_tbd", cur.getNoticeStartTbd() == 1);
            latest.put("notice_end_date", cur.getNoticeEndDate());
            latest.put("notice_end_tbd", cur.getNoticeEndTbd() == 1);
        }
        d.put("latest", latest);
        return ApiException.withDetail(409, d);
    }

    /** 화면용 이력 한 건. 사번·화면·버튼은 내보내지 않는다(감사 전용, design 6-B). */
    private static Map<String, Object> logView(NoticeRoundLog l) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("rev_no", l.getRevNo());
        m.put("status_cd", l.getStatusCd());
        m.put("prev_status_cd", l.getPrevStatusCd());
        m.put("opinion", l.getOpinion() == null ? "" : l.getOpinion());
        m.put("next_check_date", l.getNextCheckDate());
        m.put("prev_next_check_date", l.getPrevNextCheck());
        m.put("active_prep", l.getActivePrep() == 1);
        m.put("handler_name", l.getHandlerName());
        m.put("emp_verified", l.getEmpVerified() == 1);
        m.put("handled_at", l.getHandledAt());
        m.put("notice_start_date", l.getNoticeStartDate());   // 12-16 공고 기간 + 직전 값(사번·화면·버튼은 여전히 내보내지 않는다)
        m.put("notice_start_tbd", l.getNoticeStartTbd() == 1);
        m.put("notice_end_date", l.getNoticeEndDate());
        m.put("notice_end_tbd", l.getNoticeEndTbd() == 1);
        m.put("prev_notice_start_date", l.getPrevNoticeStartDate());
        m.put("prev_notice_start_tbd", l.getPrevNoticeStartTbd() == 1);
        m.put("prev_notice_end_date", l.getPrevNoticeEndDate());
        m.put("prev_notice_end_tbd", l.getPrevNoticeEndTbd() == 1);
        Map<String, Object> s = new LinkedHashMap<String, Object>();
        s.put("due_date", l.getSnapDueDate());
        s.put("due_basis", l.getSnapDueBasis() == null ? null : l.getSnapDueBasis().toLowerCase(Locale.ROOT));
        s.put("due_confirmed", l.getSnapDueConfirmed() == 1);
        s.put("auto_kind", l.getSnapAutoKind() == null ? null : l.getSnapAutoKind().toLowerCase(Locale.ROOT));
        s.put("auto_days", l.getSnapAutoDays());
        m.put("snapshot", s);
        return m;
    }
}
