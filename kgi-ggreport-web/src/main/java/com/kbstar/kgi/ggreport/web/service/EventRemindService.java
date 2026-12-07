package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.EventRemind;
import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardRef;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.PrepStage;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.EventScheduleMapper;
import com.kbstar.kgi.ggreport.web.mapper.NotificationMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepStageMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * NEXT 151 ② — 행사 미기입 안내 쪽지(사용자 12-07: 변경 쪽지는 없고 이것만). 예정일이 7일 안(D7: 4~7일, D3: 0~3일)인데 시각·장소가 비면 활성 담당 영업에게 1회씩.
 * <ul>
 *   <li>스케줄러 없음(WAS 에서 앱이 스레드를 만들지 않음) — 요청 때 JVM 마다 gap 초에 한 번(NoticeDueService 와 같은 틀). 부르는 곳: /me/notice-due, /event-schedules GET. /exec-home 은 부르지 않는다(security F9).</li>
 *   <li>1회 = (건, 행사, 예정일, 단계) — BID_EVENT_REMIND PK 를 먼저 차지하고 보낸다(여러 WAS·동시 요청 포함). 쪽지 아이디도 해시로 정해 PK 가 받는 사람마다 1통을 지킨다.</li>
 *   <li>날짜가 바뀌면 새 날짜로 다시 대상. 끝난 건·대상 아님·미정·관심 건은 빠진다. 받는 사람이 없으면(담당 없음·비활성·임원이 된 담당) 차지하지 않고 다음 훑기에 다시.</li>
 *   <li>받는 사람은 쓰기 후보 역할(영업팀·영업팀장·영업부장)만 — 담당이었다가 임원이 된 사람에게는 가지 않는다(security N2).</li>
 *   <li>스위치 {@code ggreport.event-sched.notify.enabled} 기본 <b>꺼짐</b> — 켜는 것은 사용자 결정.</li>
 * </ul>
 * ⚠️ 본문·받는 사람은 서버 값만(장소·메모 같은 자유 글을 싣지 않는다 — security F4). 사번은 X-Emp-No 자기신고 위의 업무 규칙이다.
 */
@Service
public class EventRemindService {

    private static final Logger LOG = LoggerFactory.getLogger(EventRemindService.class);

    static final String KIND = "행사일정";
    static final String NOTE_PREFIX = "ntf-evr-";
    static final int SEND_CAP = 30;

    private final PrepMapper preps;
    private final PrepPlanMapper plans;
    private final PrepStageMapper stages;
    private final PrepMeetingDates meetings;
    private final PrepBoardMapper board;
    private final EventScheduleMapper mapper;
    private final SysUserMapper users;
    private final NotificationMapper notifications;
    private final NotificationCommandService notes;
    private final AtomicLong lastSweep = new AtomicLong(0L);

    @Value("${ggreport.event-sched.notify.enabled:false}")
    private boolean notifyEnabled;
    @Value("${ggreport.event-sched.sweep-gap-seconds:600}")
    private long gapSeconds;

    public EventRemindService(PrepMapper preps, PrepPlanMapper plans, PrepStageMapper stages, PrepMeetingDates meetings,
                              PrepBoardMapper board, EventScheduleMapper mapper, SysUserMapper users,
                              NotificationMapper notifications, NotificationCommandService notes) {
        this.preps = preps;
        this.plans = plans;
        this.stages = stages;
        this.meetings = meetings;
        this.board = board;
        this.mapper = mapper;
        this.users = users;
        this.notifications = notifications;
        this.notes = notes;
    }

    static final class Due {
        String bid, inst, ev, date, stage;
        long days;
        List<String> to = new ArrayList<String>();
    }

    public boolean sweepGate() {
        if (!notifyEnabled) { return false; }
        long now = System.currentTimeMillis(), last = lastSweep.get();
        return now - last >= gapSeconds * 1000L && lastSweep.compareAndSet(last, now);
    }

    public int sweepNow() {
        return sweep(Times.todayKst());
    }

    /** 대상 판정 — 목표·진행 중(CHECK_STATES)·끝나지 않은 건의 행사 중 남은 날 0~7, 시각 또는 장소가 빈 것. */
    List<Due> evaluate(String today) {
        LocalDate t = LocalDate.parse(today);
        Map<String, Map<String, String>> marks = new HashMap<String, Map<String, String>>();
        for (PrepBoardCheck k : preps.selectStageMarks()) {
            Map<String, String> mk = marks.get(k.getBidCaseId());
            if (mk == null) { mk = new HashMap<String, String>(); marks.put(k.getBidCaseId(), mk); }
            mk.put(k.getColCd(), k.getMarkCd());
        }
        List<BidPrep> cases = new ArrayList<BidPrep>();
        Set<String> ids = new LinkedHashSet<String>();
        for (BidPrep p : preps.selectList()) {
            if (!WatchGate.isGoal(p) || !PrepBoardService.CHECK_STATES.contains(p.getStateCd())) { continue; }
            Map<String, String> mk = marks.containsKey(p.getBidCaseId()) ? marks.get(p.getBidCaseId()) : Collections.<String, String>emptyMap();
            if (PrepStage5.isFinal(mk)) { continue; }
            cases.add(p);
            ids.add(p.getBidCaseId());
        }
        if (ids.isEmpty()) { return Collections.emptyList(); }
        Map<String, Map<String, PrepMeetingDates.Meeting>> mt = meetings.resolve(ids);
        Map<String, Map<String, PrepPlanDate>> plan = new HashMap<String, Map<String, PrepPlanDate>>();
        for (PrepPlanDate d : plans.selectCurrentAll()) {
            if (!ids.contains(d.getBidCaseId())) { continue; }
            Map<String, PrepPlanDate> m = plan.get(d.getBidCaseId());
            if (m == null) { m = new HashMap<String, PrepPlanDate>(); plan.put(d.getBidCaseId(), m); }
            m.put(d.getStepCd(), d);
        }
        Set<String> rateOff = new HashSet<String>();
        for (PrepStage s : stages.selectCurrentAll()) {
            if (PrepSteps.RATE_PRE.equals(s.getStepCd()) && ids.contains(s.getBidCaseId()) && PrepStageService.isExplicitNonTarget(s)) {
                rateOff.add(s.getBidCaseId());
            }
        }
        Map<String, EventSched> sched = new HashMap<String, EventSched>();
        for (EventSched s : mapper.selectCurrentAll()) { sched.put(EventSchedReader.key(s.getBidCaseId(), s.getEventCd()), s); }
        Map<String, List<String>> asg = new HashMap<String, List<String>>();
        for (PrepBoardRef a : board.selectActiveAssignees()) {
            if (!ids.contains(a.getBidCaseId()) || a.getEmpNo() == null) { continue; }
            List<String> l = asg.get(a.getBidCaseId());
            if (l == null) { l = new ArrayList<String>(); asg.put(a.getBidCaseId(), l); }
            if (!l.contains(a.getEmpNo())) { l.add(a.getEmpNo()); }
        }
        List<Due> out = new ArrayList<Due>();
        for (BidPrep p : cases) {
            String bid = p.getBidCaseId();
            Map<String, String> mk = marks.containsKey(bid) ? marks.get(bid) : Collections.<String, String>emptyMap();
            for (String ev : EventSchedules.EVENTS) {
                if (EventSchedules.CEREMONY.equals(ev) && PrepBoardService.NA.equals(mk.get(EventSchedules.CEREMONY))) { continue; }
                String date = dateOf(ev, bid, mt, plan, rateOff);
                if (date == null) { continue; }
                long days;
                try {
                    days = ChronoUnit.DAYS.between(t, LocalDate.parse(date));
                } catch (DateTimeParseException e) {
                    continue;
                }
                String stage = EventSchedules.remindStage(days);
                if (stage == null || !EventSchedules.missing(sched.get(EventSchedReader.key(bid, ev)))) { continue; }
                Due d = new Due();
                d.bid = bid;
                d.inst = p.getInstitutionName();
                d.ev = ev;
                d.date = date;
                d.stage = stage;
                d.days = days;
                if (asg.containsKey(bid)) { d.to.addAll(asg.get(bid)); }
                out.add(d);
            }
        }
        return out;
    }

    private static String dateOf(String ev, String bid, Map<String, Map<String, PrepMeetingDates.Meeting>> mt,
                                 Map<String, Map<String, PrepPlanDate>> plan, Set<String> rateOff) {
        if (PrepSteps.MEETING_STEPS.contains(ev)) {
            Map<String, PrepMeetingDates.Meeting> m = mt.get(bid);
            PrepMeetingDates.Meeting x = m == null ? null : m.get(ev);
            return x == null || x.tbd || x.nonTarget ? null : EventSchedules.ymd(x.date);
        }
        if (PrepSteps.RATE_PRE.equals(ev) && rateOff.contains(bid)) { return null; }
        Map<String, PrepPlanDate> pl = plan.get(bid);
        PrepPlanDate d = pl == null ? null : pl.get(ev);
        return d == null ? null : EventSchedules.ymd(d.getPlanDate());
    }

    /**
     * 훑기 — 최대 SEND_CAP 통. (건·행사·예정일·단계)를 먼저 차지(BID_EVENT_REMIND)한 뒤 받는 사람마다 1통.
     * 건별 실패는 삼키되 warn 으로 남기고(본문·사번·기관명 제외) 끝에 요약 info. 밖에 트랜잭션이 없으면 문장마다 자기 커밋이다.
     */
    public int sweep(String today) {
        Map<String, SysUser> byEmp = new HashMap<String, SysUser>();
        for (SysUser u : users.selectAll()) { byEmp.put(u.getEmpNo(), u); }
        int sent = 0, dup = 0, fail = 0, noOne = 0, claimed = 0;
        for (Due d : evaluate(today)) {
            if (sent >= SEND_CAP) { break; }
            List<String> to = new ArrayList<String>();
            for (String e : d.to) {
                SysUser u = byEmp.get(e);
                if (u != null && EventSchedules.mayWriteRole(u)) { to.add(e); }   // N2 — ACTIVE 이고 임원이 아닌 영업 계열만(담당이었다가 임원이 된 사람 제외)
            }
            if (to.isEmpty()) {
                noOne++;   // 담당 없음·비활성·임원이 된 담당 — 차지하지 않고 다음 훑기에 다시
                continue;
            }
            try {
                if (mapper.countRemind(d.bid, d.ev, d.date, d.stage) > 0) {
                    dup++;
                    continue;
                }
                EventRemind r = new EventRemind();
                r.setBidCaseId(d.bid);
                r.setEventCd(d.ev);
                r.setEventDate(d.date);
                r.setStageCd(d.stage);
                r.setSentCount(to.size());
                r.setSentAt(Times.nowIso());
                mapper.insertRemind(r);
                claimed++;
            } catch (DuplicateKeyException e) {   // 동시 요청·다른 WAS 가 먼저 차지
                dup++;
                continue;
            } catch (RuntimeException e) {
                fail++;
                LOG.warn("event-remind claim fail {}", e.getClass().getSimpleName());
                continue;
            }
            String body = body(d);
            for (String emp : to) {
                String id = noteId(d.bid, d.ev, d.date, d.stage, emp);
                try {
                    if (notifications.selectById(id) != null) {
                        dup++;
                        continue;
                    }
                    notes.createFixed(id, emp, KIND, body);
                    sent++;
                } catch (DuplicateKeyException e) {
                    dup++;
                } catch (RuntimeException e) {
                    fail++;
                    LOG.warn("event-remind item fail {}", e.getClass().getSimpleName());
                }
            }
        }
        LOG.info("event-remind sweep claimed={} sent={} dup={} fail={} noone={}", claimed, sent, dup, fail, noOne);
        return sent;
    }

    /** 본문 — 서버 값만(기관명·행사 이름·예정일·남은 날). 장소·메모·사람 이름은 싣지 않는다. */
    static String body(Due d) {
        String label = EventSchedules.LABEL.containsKey(d.ev) ? EventSchedules.LABEL.get(d.ev) : "행사";
        String left = d.days == 0 ? "오늘" : "D-" + d.days;
        return "[행사 일정 미기입] '" + (d.inst == null ? "" : d.inst) + "'의 " + label + "(" + d.date + ", " + left
                + ") 시작 시각 또는 장소가 비어 있습니다. [영업추진 준비 › 일정관리 › 행사 일정 관리]에서 적어 주세요.";
    }

    /** 1통 키 = (건, 행사, 예정일, 단계, 받는 사람) → 쪽지 아이디(40자, NOTIFICATIONS PK 64자 안). */
    static String noteId(String bid, String ev, String date, String stage, String emp) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256")
                    .digest((bid + "|" + ev + "|" + date + "|" + stage + "|" + emp).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(NOTE_PREFIX);
            for (int i = 0; i < 16; i++) { sb.append(String.format("%02x", h[i] & 0xff)); }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
