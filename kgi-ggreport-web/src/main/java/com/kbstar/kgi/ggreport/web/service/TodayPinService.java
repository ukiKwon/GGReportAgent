package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.TodayPin;
import com.kbstar.kgi.ggreport.web.mapper.TodayPinMapper;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 시작화면 '오늘 할 일' 별(고정, 사용자 12-14) — 사용자당 최대 {@link #MAX}건. 개인 표시 설정이라 감사 표(BID_PREP_ACT)에는 남기지 않는다.
 * ⚠️ @Transactional 을 붙이지 않는다 — 동시 요청의 DuplicateKeyException 을 잡아도 바깥 트랜잭션이 rollback-only 가 되지 않게
 *    (TodayTaskService 머리말 S7 과 같은 함정). 최대 건수는 DB 의 UK_UTP_SLOT(EMP_NO, SLOT_NO)가 지킨다.
 * ⚠️ 사번은 X-Emp-No 자기신고다 — 별은 업무 결과·권한에 영향이 없는 개인 설정이라 위험이 낮을 뿐, 사칭 방지가 아니다.
 */
@Service
public class TodayPinService {

    private static final Logger LOG = LoggerFactory.getLogger(TodayPinService.class);
    public static final int MAX = 3;
    static final String FULL = "별은 최대 3건까지 달 수 있습니다. 다른 별을 먼저 빼 주세요.";

    private final TodayPinMapper mapper;

    public TodayPinService(TodayPinMapper mapper) { this.mapper = mapper; }

    /** 읽기 — 실패하면 빈 목록(별 없이 오늘 할 일은 계속 나간다, 500 금지). 먼저 단 순서대로 건 번호. */
    public List<String> pinsOf(String empNo) {
        try {
            List<String> out = new ArrayList<String>();
            for (TodayPin p : mapper.selectByEmp(empNo)) { out.add(p.getBidCaseId()); }
            return out;
        } catch (RuntimeException e) {
            LOG.warn("오늘 할 일 별을 읽지 못했다: cause={}", e.getClass().getSimpleName());
            return Collections.<String>emptyList();
        }
    }

    /**
     * 켜기. visible = 지금 내 오늘 할 일에 보이는 건 번호 집합. 반환: 켜진 뒤의 유효 별 목록(순서).
     * 이미 단 건은 시각을 바꾸지 않는다(먼저 단 순서 유지). 끝난·안 보이는 건의 별은 '칸이 모자랄 때만' 지운다(security 12-14 — load 가 일부 실패해도 유효한 별이 지워지지 않게).
     */
    public List<String> pin(String empNo, String bid, Set<String> visible) {
        if (!visible.contains(bid)) { throw new ApiException(404, "해당 건을 찾을 수 없습니다."); }   // 존재 여부·권한을 구분해 알리지 않는다
        List<TodayPin> rows = mapper.selectByEmp(empNo);
        List<String> stale = new ArrayList<String>();
        Set<Integer> liveSlots = new HashSet<Integer>(), allSlots = new HashSet<Integer>();
        boolean mine = false;
        int live = 0;
        for (TodayPin p : rows) {
            allSlots.add(p.getSlotNo());
            if (!visible.contains(p.getBidCaseId())) { stale.add(p.getBidCaseId()); continue; }
            live++;
            liveSlots.add(p.getSlotNo());
            if (p.getBidCaseId().equals(bid)) { mine = true; }
        }
        if (!mine) {
            if (live >= MAX) { throw new ApiException(409, FULL); }
            Set<Integer> used = allSlots;
            if (!stale.isEmpty() && rows.size() >= MAX) {   // 칸이 모자라는 경우에만 지난 별을 치운다
                mapper.deletePins(empNo, stale);
                used = liveSlots;
            }
            int slot = 1;
            while (used.contains(slot)) { slot++; }
            try {
                mapper.insertPin(empNo, bid, slot, Times.nowIso());
            } catch (DuplicateKeyException e) {   // 동시 요청 — (a) 같은 건이 이미 들어갔으면 성공, (b) 칸이 먼저 찼으면 한도
                if (!containsBid(mapper.selectByEmp(empNo), bid)) { throw new ApiException(409, FULL); }
            }
        }
        return validOrder(mapper.selectByEmp(empNo), visible);
    }

    /** 끄기 — 없어도 성공(멱등). */
    public List<String> unpin(String empNo, String bid, Set<String> visible) {
        mapper.deletePin(empNo, bid);
        return validOrder(mapper.selectByEmp(empNo), visible);
    }

    private static boolean containsBid(List<TodayPin> rows, String bid) {
        for (TodayPin p : rows) { if (p.getBidCaseId().equals(bid)) { return true; } }
        return false;
    }

    private static List<String> validOrder(List<TodayPin> rows, Set<String> visible) {
        List<String> out = new ArrayList<String>();
        for (TodayPin p : rows) { if (visible.contains(p.getBidCaseId())) { out.add(p.getBidCaseId()); } }
        return out;
    }
}
