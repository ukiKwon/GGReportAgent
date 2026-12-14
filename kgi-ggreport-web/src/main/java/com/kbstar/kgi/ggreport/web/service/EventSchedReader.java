package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.EventRemind;
import com.kbstar.kgi.ggreport.web.domain.EventSched;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.mapper.EventScheduleMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * NEXT 151 ② — 행사 일정 읽기 전용 잎(leaf) 서비스. 매퍼 2개에만 기대므로 Prep*·ExecHome·EventSchedule 어느 서비스가 주입해도 순환이 없다.
 * ⚠️ 권한 판정이 없다 — 부르는 쪽이 문을 지킨다. 메모·사람·사번을 밖으로 싣는 메서드를 여기 더하지 말 것.
 */
@Service
public class EventSchedReader {

    private final EventScheduleMapper mapper;
    private final PrepPlanMapper plans;

    public EventSchedReader(EventScheduleMapper mapper, PrepPlanMapper plans) {
        this.mapper = mapper;
        this.plans = plans;
    }

    static String key(String bid, String ev) { return bid + "|" + ev; }

    /**
     * 목표 건의 현재 개정 — "건|행사" → 줄.
     * 12-12 noRollbackFor — 부르는 쪽 읽기 트랜잭션(ExecHomeService.cases)에 참여하는 프록시라, 여기서 던진 예외가 바깥 트랜잭션을 rollback-only 로 표시해
     * 호출자가 잡아도 커밋 때 UnexpectedRollbackException(500)이 났다(qa F2). 읽기 전용이라 되돌릴 쓰기가 없고, 예외 자체는 그대로 던진다.
     */
    @Transactional(readOnly = true, noRollbackFor = RuntimeException.class)
    public Map<String, EventSched> currentAll() {
        Map<String, EventSched> m = new HashMap<String, EventSched>();
        for (EventSched s : mapper.selectCurrentAll()) { m.put(key(s.getBidCaseId(), s.getEventCd()), s); }
        return m;
    }

    /** "건|행사|예정일" → 보낸 단계(D7·D3). fromDate 이상만. */
    @Transactional(readOnly = true)
    public Map<String, Set<String>> remindsSince(String fromDate) {
        Map<String, Set<String>> m = new HashMap<String, Set<String>>();
        for (EventRemind r : mapper.selectRemindsSince(fromDate)) {
            String k = key(r.getBidCaseId(), r.getEventCd()) + "|" + r.getEventDate();
            Set<String> s = m.get(k);
            if (s == null) { s = new HashSet<String>(); m.put(k, s); }
            s.add(r.getStageCd());
        }
        return m;
    }

    /**
     * a4(NEXT 148 기관 상세 4단계 '제안 발표') 표시용 — {date, start_time, place}. 날짜 = BID_PREP_PLAN(PT) 현재 값, 시각·장소 = BID_EVENT_SCHED(PT) 현재 값, 없으면 각각 null.
     * ⚠️ 권한 판정 없음 — 부르는 쪽이 이 건 상세를 볼 수 있는지(boardCanSee 등) 먼저 확인한다. 메모·참석은 싣지 않는다.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> presentation(String bidCaseId) {
        return eventAt(bidCaseId, EventSchedules.PT);
    }

    /** 12-11 기관 상세 협약식 — 모양·권한 주의는 presentation 과 같다. */
    @Transactional(readOnly = true)
    public Map<String, Object> ceremony(String bidCaseId) {
        return eventAt(bidCaseId, EventSchedules.CEREMONY);
    }

    /**
     * 12-14 기관 상세 세 단계 — 단계 → {start_time, event_rev}. 시각·개정 번호만(장소·참석·메모 없음).
     * ⚠️ 권한 판정 없음 — 부르는 쪽이 이 건 상세를 볼 수 있는지 확인한다.
     */
    @Transactional(readOnly = true, noRollbackFor = RuntimeException.class)   // 부르는 쪽이 예외를 삼켜도 바깥 트랜잭션이 rollback-only 가 되지 않게
    public Map<String, Map<String, Object>> stageTimes(String bidCaseId) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<String, Map<String, Object>>();
        for (String ev : EventSchedules.STAGE_EVENTS) {
            EventSched s = mapper.selectCurrentOne(bidCaseId, ev);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("start_time", s == null ? null : s.getStartTime());
            m.put("event_rev", s == null ? 0 : s.getRevNo());
            out.put(ev, m);
        }
        return out;
    }

    private Map<String, Object> eventAt(String bidCaseId, String ev) {
        PrepPlanDate d = plans.selectCurrentOne(bidCaseId, ev);
        EventSched s = mapper.selectCurrentOne(bidCaseId, ev);
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("date", d == null ? null : EventSchedules.ymd(d.getPlanDate()));
        m.put("start_time", s == null ? null : s.getStartTime());
        m.put("place", s == null ? null : s.getPlace());
        m.put("base_rev", s == null ? 0 : s.getRevNo());          // 12-11 PUT /prep/presentation base_rev (개정 번호만 — 저장자 이름·시각은 싣지 않는다)
        m.put("plan_base_rev", d == null ? 0 : d.getRevNo());     // PUT plan_base_rev
        return m;
    }
}
