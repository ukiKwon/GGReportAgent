package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.ExtCheck;
import com.kbstar.kgi.ggreport.web.mapper.ExtCheckMapper;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepPlanDate;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepPlanMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 092 2단계 읽기 끝점 — 구간 권한({@code /access}), 제안서 작업 공간({@code /proposal-workspace}), 내 담당 건 목록({@code /me/proposal-cases}).
 *
 * <p>작업 공간은 PrepService.view·detail 을 쓰지 않고 <b>전용 매퍼 쿼리</b>(허용 목록 IN)로 구간별 칸·계획만 읽는다. 권한이 NONE 인 구간의 키는
 * 응답에 아예 만들지 않는다(최상위 prep·after 키 부재). 응답 전에 감사 PW_VIEW 를 쓴다 — 실패하면 예외(500)라 데이터가 나가지 않는다(사번·사유 없음).
 * 사전준비 열람 규칙은 PrepService.requireVisible 을 호출만 한다(수정 없음).
 * ⚠️ 사번은 X-Emp-No 자기신고 — 업무 규칙이지 사칭 방지가 아니다.
 */
@Service
public class ProposalWorkspaceService {

    public static final String ACT_ACCESS = "PA_ACCESS", ACT_WORKSPACE = "PW_VIEW", ACT_CASES = "PA_CASES";
    private static final String BID_PATTERN = "[A-Za-z0-9._-]{1,64}";
    private static final String NONE = "NONE";
    private static final Map<String, String> MARK_NAMES;

    static {
        Map<String, String> n = new LinkedHashMap<String, String>();
        n.put("DONE", "완료");
        n.put("IN_PROGRESS", "진행");
        n.put("NA", "대상 아님");
        n.put(NONE, "시작 전");
        MARK_NAMES = Collections.unmodifiableMap(n);
    }

    private final ItAssignMapper items;
    private final PrepMapper prepMapper;
    private final PrepService prep;
    private final ProposalAccess access;
    private final PrepAudit audit;
    private final ExtCheckMapper extChecks;   // 공고 제출 마감일 읽기만(PrepBoardService.noticeDeadlines 와 같은 원천·같은 엄격 검사)

    private final PrepPlanMapper plans;   // 수기 공고 마감일 읽기만
    private final NoticeRoundService rounds;   // 12-16 공고 상태 기록 담당 마감(제출 마감 병합)

    public ProposalWorkspaceService(ItAssignMapper items, PrepMapper prepMapper, PrepService prep, ProposalAccess access, PrepAudit audit,
                                    ExtCheckMapper extChecks, PrepPlanMapper plans, NoticeRoundService rounds) {
        this.rounds = rounds;
        this.plans = plans;
        this.extChecks = extChecks;
        this.items = items;
        this.prepMapper = prepMapper;
        this.prep = prep;
        this.access = access;
        this.audit = audit;
    }

    // ── GET /bidcases/{id}/access ───────────────────────────────────────

    /** 로그인 사용자의 구간 권한. 건이 없거나 관계없는 호출자(관심 건의 바깥 사람 포함)는 404(존재 은닉). */
    @Transactional(readOnly = true)
    public Map<String, Object> access(SysUser me, String bid) {
        BidPrep p = validBid(bid) ? prepMapper.selectPrep(bid) : null;
        if (p == null) {
            throw ApiException.notFound("bid case not found");
        }
        Map<String, Object> acc = access.accessOf(me, p, salesCanSee(me, bid));
        if (acc == null) {
            throw ApiException.notFound("bid case not found");
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("access", acc);
        return out;
    }

    // ── GET /bidcases/{id}/proposal-workspace ───────────────────────────

    /** 제안서 담당자(활성 배정 ∧ 요청마다 처음부터 판정)만. 그 밖은 404. */
    @Transactional
    public Map<String, Object> workspace(SysUser me, String bid, Actor actor, BoardUiIds.Ui ui) {
        BidPrep p = validBid(bid) ? items.selectCaseHead(bid) : null;   // 목표(GOAL) 건만
        if (p == null || !access.proposalAssignee(me, p)) {
            throw ApiException.notFound("bid case not found");
        }
        Map<String, Object> acc = access.accessOf(me, p, false);
        if (acc == null) {
            throw ApiException.notFound("bid case not found");
        }
        boolean grantPrep = access.viewGrant(me, p, ProposalAccess.SEC_PREP);
        boolean grantAfter = access.viewGrant(me, p, ProposalAccess.SEC_AFTER);
        audit.record(bid, ACT_WORKSPACE, "OK", p.getStateCd(), "PROPOSAL_ASSIGNEE", actor, ui);   // 응답 전 — 실패하면 500

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("bid_case_id", bid);
        out.put("institution_name", p.getInstitutionName());
        out.put("state_cd", p.getStateCd());
        out.put("state_name", PrepService.boardStateName(p));
        out.put("access", acc);
        out.put("proposal", block(bid, p, ProposalAccess.Sec.PROPOSAL, true));
        if (grantPrep) {
            out.put("prep", block(bid, p, ProposalAccess.Sec.PREP, false));
        }
        if (grantAfter) {
            out.put("after", block(bid, p, ProposalAccess.Sec.AFTER, false));
        }
        return out;
    }

    /** 한 구간의 칸(+계획). 허용 목록은 PrepBoardColumns·PrepSteps 에서 secOf 로 거르고, 읽어 온 행도 다시 secOf 로 거른다. */
    private Map<String, Object> block(String bid, BidPrep p, ProposalAccess.Sec sec, boolean withPlans) {
        List<PrepBoardColumns.Col> cols = new ArrayList<PrepBoardColumns.Col>();
        List<String> colCds = new ArrayList<String>();
        for (PrepBoardColumns.Col c : PrepBoardColumns.SHOWN) {
            if (ProposalAccess.secOf(c.cd) == sec) {
                cols.add(c);
                colCds.add(c.cd);
            }
        }
        Map<String, PrepBoardCheck> ck = new HashMap<String, PrepBoardCheck>();
        if (!colCds.isEmpty()) {
            for (PrepBoardCheck c : items.selectChecksOfCols(bid, colCds)) {
                if (ProposalAccess.secOf(c.getColCd()) == sec) {
                    ck.put(c.getColCd(), c);
                }
            }
        }
        boolean designFinal = colCds.contains("PROPOSAL")
                && ProposalFinals.confirmed(items, bid);   // NEXT 196
        List<Map<String, Object>> cells = new ArrayList<Map<String, Object>>();
        for (PrepBoardColumns.Col c : cols) {
            String mark;
            String date = null;
            if ("PROPOSAL".equals(c.cd)) {
                mark = designFinal ? "DONE" : PrepService.writeOpen(p.getStateCd()) ? "IN_PROGRESS" : NONE;
            } else {
                PrepBoardCheck row = ck.get(c.cd);
                mark = row == null || row.getMarkCd() == null ? NONE : row.getMarkCd();
                date = row == null || NONE.equals(mark) ? null : row.getMarkDate();
            }
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("col_cd", c.cd);
            m.put("label", c.label);
            m.put("group_cd", c.group);
            m.put("mark_cd", mark);
            m.put("mark_name", MARK_NAMES.containsKey(mark) ? MARK_NAMES.get(mark) : mark);
            m.put("mark_date", date);
            m.put("writable", sec == ProposalAccess.Sec.PROPOSAL && ProposalAccess.PROPOSAL_WRITE_COLS.contains(c.cd));
            cells.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("section_cd", sec.name());
        out.put("cells", cells);
        if (withPlans) {
            List<String> steps = new ArrayList<String>();
            for (String s : PrepSteps.ORDER) {
                if (ProposalAccess.secOf(s) == sec && PrepSteps.planKind(s) != null) {
                    steps.add(s);
                }
            }
            Map<String, PrepPlanDate> pl = new HashMap<String, PrepPlanDate>();
            if (!steps.isEmpty()) {
                for (PrepPlanDate d : items.selectPlansOfSteps(bid, steps)) {
                    if (ProposalAccess.secOf(d.getStepCd()) == sec) {
                        pl.put(d.getStepCd(), d);
                    }
                }
            }
            List<Map<String, Object>> plans = new ArrayList<Map<String, Object>>();
            for (String s : steps) {
                PrepPlanDate d = pl.get(s);
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("step_cd", s);
                m.put("label", stepLabel(s));
                m.put("kind_cd", PrepSteps.planKind(s));
                m.put("plan_date", d == null ? null : d.getPlanDate());
                m.put("date_tbd", d != null && d.getDateTbdYn() == 1);
                m.put("writable", ProposalAccess.PROPOSAL_PLAN_STEPS.contains(s));
                plans.add(m);
            }
            out.put("plans", plans);
        }
        return out;
    }

    private static String stepLabel(String stepCd) {
        String g = PrepBoardColumns.GROUPS.get(stepCd);
        if (g != null) {
            return g;
        }
        PrepBoardColumns.Col c = PrepBoardColumns.byCode(stepCd);
        return c == null ? stepCd : c.label;
    }

    // ── GET /me/proposal-cases ──────────────────────────────────────────

    /**
     * 내가 지금 제안서 담당자(활성 배정 ∧ 목표 건 ∧ 진행 상태 ∧ 역할·소속 일치)인 건 목록. 건마다 처음부터 판정한다. 기관명·상태 이름은 싣고 사번은 싣지 않는다.
     * 정렬 assigned_at 내림차순(같으면 건 번호). access 는 요약(basis·sections)만.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> myCases(SysUser me) {
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        List<String> mine = items.selectActiveCasesOfAny(me.getEmpNo());
        Map<String, String> due = mine.isEmpty() ? Collections.<String, String>emptyMap() : noticeDeadlines();
        Map<String, String> manual = mine.isEmpty() ? Collections.<String, String>emptyMap() : SubmitDue.manualByCase(plans);
        Map<String, String> record = mine.isEmpty() ? Collections.<String, String>emptyMap() : rounds.recordEndByInstitution();
        for (String bid : mine) {
            BidPrep p = items.selectCaseHead(bid);
            if (p == null || !access.proposalAssignee(me, p)) {
                continue;
            }
            Map<String, Object> acc = access.accessOf(me, p, false);
            if (acc == null) {
                continue;
            }
            Map<String, Object> summary = new LinkedHashMap<String, Object>();
            summary.put("basis", acc.get("basis"));
            summary.put("sections", acc.get("sections"));
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("bid_case_id", bid);
            m.put("institution_id", p.getInstitutionId());
            m.put("institution_name", p.getInstitutionName());
            SubmitDue sd = SubmitDue.of(p.getBidSubjectCd(), p.getInstitutionId() == null ? null : due.get(p.getInstitutionId()),
                    p.getInstitutionId() == null ? null : SubmitDue.recordFor(p.getStateCd(), record.get(p.getInstitutionId())), manual.get(bid));
            m.put("proposal_due_date", sd == null ? null : sd.date);   // 공식 제출 마감(수기 → 기록 → 공고, YYYY-MM-DD), 없으면 null
            m.put("state_name", PrepService.boardStateName(p));
            m.put("origin_cd", p.getOriginCd());
            m.put("kind_cd", items.selectActiveKind(bid, me.getEmpNo()));
            m.put("assigned_at", items.selectAssignedAtAny(bid, me.getEmpNo()));
            m.put("access", summary);
            rows.add(m);
        }
        Collections.sort(rows, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                String x = (String) a.get("assigned_at"), y = (String) b.get("assigned_at");
                x = x == null ? "" : x;
                y = y == null ? "" : y;
                int c = y.compareTo(x);
                return c != 0 ? c : ((String) a.get("bid_case_id")).compareTo((String) b.get("bid_case_id"));
            }
        });
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("items", rows);
        return out;
    }

    // ── 내부 ───────────────────────────────────────────────────────────

    /** 기관 → 공고 제출 마감일(YYYY-MM-DD). 형식이 틀린 값은 버린다(원문을 내보내지 않는다). */
    private Map<String, String> noticeDeadlines() {
        Map<String, String> m = new HashMap<String, String>();
        for (ExtCheck c : extChecks.selectLatestNoticeDeadlines()) {
            String d = c.getDeadlineAt() == null ? "" : c.getDeadlineAt().trim();
            if (c.getInstitutionId() == null || d.isEmpty()) {
                continue;
            }
            try {
                m.put(c.getInstitutionId(), LocalDate.parse(d).toString());
            } catch (DateTimeParseException e) {
                // 형식 밖 — 버린다
            }
        }
        return m;
    }

    /** 기존 사전준비 열람 규칙(canSee)을 예외 없이 묻는다 — 404 예외를 삼키면 공유 트랜잭션이 rollback-only 가 되어 500 이 난다. */
    private boolean salesCanSee(SysUser me, String bid) {
        return prep.canSeeCase(me, bid);
    }

    private static boolean validBid(String bid) {
        return bid != null && bid.matches(BID_PATTERN);
    }
}
