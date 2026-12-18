package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidCase;
import com.kbstar.kgi.ggreport.web.domain.NoticeDueRow;
import com.kbstar.kgi.ggreport.web.domain.NoticeDueTag;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardRef;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.BidCaseMapper;
import com.kbstar.kgi.ggreport.web.mapper.NoticeDueMapper;
import com.kbstar.kgi.ggreport.web.mapper.NotificationMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.ApproverRules;
import com.kbstar.kgi.ggreport.web.support.Ranks;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;

/**
 * NEXT 120 ⑥ — '예상 공고일 지남' 알림. 담당 시작화면 한 줄({@link #mine}) + 팀장 쪽지 1회({@link #sweep}).
 * <ul>
 *   <li>판정은 서버 한 곳({@link #evaluate}) — 시작화면 줄과 쪽지가 같은 집합이다.</li>
 *   <li>스케줄러는 쓸 수 없다(web.xml: WAS 에서 앱이 스레드를 만들지 않음). 요청이 들어올 때 JVM 마다 gap 초에 한 번 훑는다.</li>
 *   <li>1회 = (건, 예상일). 쪽지 아이디를 그 해시로 정해 PK 가 중복을 막는다(여러 WAS 포함). 보내기 전 selectById 로 먼저 건너뛴다(security C4).</li>
 *   <li>스위치 {@code ggreport.notice-due.notify.enabled} 기본 <b>꺼짐</b>(security C1) — 켜는 것은 사용자 결정.</li>
 * </ul>
 * ⚠️ 사번은 X-Emp-No 자기신고 위의 업무 규칙이다. 쪽지 받는 사람·본문은 서버 값만으로 만든다(호출자 값이 섞이지 않는다).
 */
@Service
public class NoticeDueService {

    @org.springframework.beans.factory.annotation.Autowired private NoticeEstimateService estimates;

    private static final Logger LOG = LoggerFactory.getLogger(NoticeDueService.class);

    static final String KIND = "공고일확인";
    static final int ITEM_CAP = 50, SEND_CAP = 30;

    private final NoticeDueMapper mapper;
    private final BidCaseMapper bidCases;
    private final PrepMapper preps;
    private final PrepBoardMapper board;
    private final NoticeRoundService notices;
    private final SysUserMapper users;
    private final NotificationMapper notifications;
    private final NotificationCommandService notes;
    private final OrgScope org;   // 조직 개편 U2 — 같은 팀 단위 팀장만(켜짐)
    private final TermCycleService terms;   // NEXT 171 — 협약 주기(직접 값 > AI 추측 > 기관 자료)
    private final AtomicLong lastSweep = new AtomicLong(0L);

    @Value("${ggreport.notice-due.notify.enabled:false}")
    private boolean notifyEnabled;
    @Value("${ggreport.notice-due.sweep-gap-seconds:600}")
    private long gapSeconds;

    public NoticeDueService(NoticeDueMapper mapper, BidCaseMapper bidCases, PrepMapper preps, PrepBoardMapper board,
                            NoticeRoundService notices, SysUserMapper users, NotificationMapper notifications,
                            NotificationCommandService notes, OrgScope org, TermCycleService terms) {
        this.org = org;
        this.terms = terms;
        this.mapper = mapper;
        this.bidCases = bidCases;
        this.preps = preps;
        this.board = board;
        this.notices = notices;
        this.users = users;
        this.notifications = notifications;
        this.notes = notes;
    }

    /** 판정 한 줄. */
    static final class Due {
        NoticeDueRow row;
        String due;
        String basis;
        boolean aiCycle;   // NEXT206: 서버 추정 예정일 또는 AI 협약 주기로 계산됨
        long days;
        List<PrepBoardRef> assignees;
    }

    /** 지난 건 전부(담당 구분 없이). 호출하는 쪽(mine)이 읽기 트랜잭션을 잡는다. */
    List<Due> evaluate(String today) {
        Map<String, Map<String, Object>> rec = new HashMap<String, Map<String, Object>>();
        for (Map<String, Object> m : notices.currentItems()) {
            rec.put(String.valueOf(m.get("institution_id")), m);
        }
        Map<String, BidCase> latest = new HashMap<String, BidCase>();
        for (BidCase b : bidCases.selectLatestPerInstitution()) {
            latest.put(b.getInstitutionId(), b);
        }
        Map<String, Map<String, String>> marks = new HashMap<String, Map<String, String>>();
        for (PrepBoardCheck k : preps.selectStageMarks()) {
            Map<String, String> mk = marks.get(k.getBidCaseId());
            if (mk == null) {
                mk = new HashMap<String, String>();
                marks.put(k.getBidCaseId(), mk);
            }
            mk.put(k.getColCd(), k.getMarkCd());
        }
        Map<String, List<PrepBoardRef>> asg = new HashMap<String, List<PrepBoardRef>>();
        for (PrepBoardRef a : board.selectActiveAssignees()) {
            List<PrepBoardRef> l = asg.get(a.getBidCaseId());
            if (l == null) {
                l = new ArrayList<PrepBoardRef>();
                asg.put(a.getBidCaseId(), l);
            }
            l.add(a);
        }
        List<NoticeDueTag> tags = mapper.selectGoalTags();
        TermCycleService.Bulk cycles = terms.bulk();
        Map<String, com.kbstar.kgi.ggreport.web.domain.NoticeEstimate> frozen = estimates == null ? Collections.emptyMap() : estimates.bulk(true);
        List<Due> out = new ArrayList<Due>();
        for (NoticeDueRow r : mapper.selectCandidates()) {
            String subj = r.getBidSubjectCd();
            if (subj != null && !subj.trim().isEmpty() && !BidSubjects.MAIN_BANK.equals(subj.trim())) {
                continue;   // A2 금고만(옛 건이라 값이 없으면 금고로 봄)
            }
            Map<String, String> mk = marks.containsKey(r.getBidCaseId()) ? marks.get(r.getBidCaseId()) : Collections.<String, String>emptyMap();
            if (!PrepStage5.ST_ACTIVE.equals(PrepStage5.status(r.getStateCd(), r.getOpenedAt(), mk))) {
                continue;   // A1
            }
            String st5 = PrepStage5.of(r.getStateCd(), r.getOpenedAt(), mk)[0];
            if (!PrepStage5.BEFORE.equals(st5) && !PrepStage5.PREP.equals(st5)) {
                continue;
            }
            if (BidTargetRules.tagPrivate(tagOf(tags, r))) {
                continue;   // A3 수의계약은 예외(미정은 예외 없음 = 알림 대상)
            }
            TermCycleRules.Effective cyc = TermCycleService.effective(cycles, r.getInstitutionId(), r.getTerm());   // NEXT 171 직접 값 > AI 추측 > 기관 자료
            Map<String, Object> recItem = rec.get(r.getInstitutionId());
            String[] ex = estimates == null ? NoticeDueRules.expected(recItem, today, latest.get(r.getInstitutionId()), r.getContractEnd(), r.getContractEndConfirmed(), r.getLastBid(), cyc.years)
                    : NoticeEstimateService.expected(recItem, today, latest.get(r.getInstitutionId()), r.getContractEnd(), r.getContractEndConfirmed(), frozen.get(r.getInstitutionId()));
            if (ex == null || ex[0].compareTo(today) >= 0) {
                continue;   // A5 같은 날은 아님
            }
            if (NoticeDueRules.recordSettles(recItem, today)) {
                continue;   // A6
            }
            Due d = new Due();
            d.row = r;
            d.due = ex[0];
            d.basis = ex[1];
            d.aiCycle = "estimate".equals(ex[1]) || NoticeDueRules.BASIS_CYCLE.equals(ex[1]) && cyc.estimated();
            d.days = ChronoUnit.DAYS.between(LocalDate.parse(ex[0]), LocalDate.parse(today));
            d.assignees = asg.containsKey(r.getBidCaseId()) ? asg.get(r.getBidCaseId()) : Collections.<PrepBoardRef>emptyList();
            out.add(d);
        }
        return out;
    }

    /** 이어진 목표 행 → 없으면 그 기관의 이어지지 않은 금고 목표가 딱 1개일 때 그 구분 → 그 밖 null(미정 = 예외 없음). */
    static String tagOf(List<NoticeDueTag> tags, NoticeDueRow r) {
        String loose = null;
        int looseN = 0;
        for (NoticeDueTag t : tags) {
            if (r.getBidCaseId().equals(t.getBidCaseId())) {
                return t.getTagCd();
            }
            if (r.getInstitutionId().equals(t.getInstitutionId()) && t.getBidCaseId() == null
                    && (t.getBidSubjectCd() == null || BidSubjects.MAIN_BANK.equals(t.getBidSubjectCd()))) {
                loose = t.getTagCd();
                looseN++;
            }
        }
        return looseN == 1 ? loose : null;
    }

    /** 내 시작화면 줄 — 내가 활성 담당인 건만. 영업 계열이 아니면 403. */
    @Transactional(readOnly = true)
    public Map<String, Object> mine(SysUser me) {
        if (me == null || !HeadRules.isSales(me.getRole())) {
            throw new ApiException(403, "이 기능을 쓸 권한이 없습니다.");
        }
        String today = Times.todayKst();
        // 기관 하나당 한 줄 — 같은 기관의 건이 둘 이상이면 days_over 가 큰 쪽을 남기고 건 수를 센다(evaluate 순서 = 기관·건 번호, 같으면 앞 건).
        Map<String, Due> byInst = new LinkedHashMap<String, Due>();
        Map<String, Integer> caseCount = new HashMap<String, Integer>();
        for (Due d : evaluate(today)) {
            for (PrepBoardRef a : d.assignees) {
                if (me.getEmpNo().equals(a.getEmpNo())) {
                    String inst = d.row.getInstitutionId();
                    Due prev = byInst.get(inst);
                    if (prev == null || d.days > prev.days) {
                        byInst.put(inst, d);
                    }
                    Integer n = caseCount.get(inst);
                    caseCount.put(inst, n == null ? 1 : n + 1);
                    break;
                }
            }
        }
        List<Due> my = new ArrayList<Due>(byInst.values());
        Collections.sort(my, new Comparator<Due>() {
            @Override
            public int compare(Due a, Due b) {
                if (a.days != b.days) {
                    return a.days > b.days ? -1 : 1;
                }
                return String.valueOf(a.row.getInstitutionName()).compareTo(String.valueOf(b.row.getInstitutionName()));
            }
        });
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (Due d : my.subList(0, Math.min(ITEM_CAP, my.size()))) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("bid_case_id", d.row.getBidCaseId());
            m.put("institution_id", d.row.getInstitutionId());
            m.put("institution_name", d.row.getInstitutionName());
            m.put("expected_date", d.due);
            m.put("date_basis", d.basis);
            m.put("date_estimated", d.aiCycle);   // true = 화면 [AI 추측] 태그
            m.put("days_over", d.days);
            m.put("case_count", caseCount.get(d.row.getInstitutionId()));   // 그 기관의 내 진행 건 수(1이면 한 건뿐)
            items.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("today", today);
        out.put("items", items);
        out.put("truncated", my.size() > ITEM_CAP);
        return out;
    }

    /** 훑을 때인가 — 스위치가 켜져 있고 JVM 마다 gap 초가 지났을 때만 true(true 를 준 호출이 시각을 차지한다). */
    public boolean sweepGate() {
        if (!notifyEnabled) {
            return false;
        }
        long now = System.currentTimeMillis(), last = lastSweep.get();
        return now - last >= gapSeconds * 1000L && lastSweep.compareAndSet(last, now);
    }

    /** 게이트를 지나면 훑고 보낸 수를, 아니면 0 을 돌려준다. */
    public int sweepIfDue() {
        return sweepGate() ? sweepNow() : 0;
    }

    /** 게이트 없이 오늘 기준으로 훑는다(컨트롤러가 sweepGate 를 먼저 부른 경우). */
    public int sweepNow() {
        return sweep(Times.todayKst());
    }

    /**
     * 훑기 — 최대 SEND_CAP 통. 건별 실패는 삼키되 warn 으로 남기고(본문·사번·기관명 제외, C2) 끝에 요약 info 를 남긴다.
     * 쓰기는 쪽지 한 줄 INSERT 뿐이라 건마다 자기 커밋이다(밖에 트랜잭션이 없을 때) — 한 건의 실패가 다른 건을 막지 않는다.
     */
    public int sweep(String today) {
        Map<String, SysUser> byEmp = new HashMap<String, SysUser>();
        for (SysUser u : users.selectAll()) {
            byEmp.put(u.getEmpNo(), u);
        }
        int sent = 0, dup = 0, fail = 0, noLead = 0;
        for (Due d : evaluate(today)) {
            if (sent >= SEND_CAP) {
                break;
            }
            SysUser lead = leadFor(d, byEmp);
            if (lead == null) {
                noLead++;   // 본인 담당·팀장 미정·비활성 — 기록 없이 다음 훑기에 다시
                continue;
            }
            String id = NoticeDueRules.noteId(d.row.getBidCaseId(), d.due);
            try {
                if (notifications.selectById(id) != null) {   // C4 이미 보냄 — 넣어 보지 않고 건너뜀(실패 INSERT·일련번호 소모 방지)
                    dup++;
                    continue;
                }
                notes.createFixed(id, lead.getEmpNo(), KIND, body(d));
                sent++;
            } catch (DuplicateKeyException e) {   // C3 동시 요청 경쟁 — 이미 보냄으로만 센다
                dup++;
            } catch (RuntimeException e) {        // 그 밖(다른 무결성 오류 포함)은 실패 — 이 건만 건너뛴다
                fail++;
                LOG.warn("notice-due item fail {}", e.getClass().getSimpleName());
            }
        }
        LOG.info("notice-due sweep sent={} dup={} fail={} nolead={}", sent, dup, fail, noLead);
        return sent;
    }

    /** 받는 팀장 — 표: 담당 중 팀장이 있으면 없음 / 팀원뿐이면 같은 팀 팀장(여럿이면 사번 작은 1명) / 담당 없음이면 확정자(또는 그 팀장). */
    SysUser leadFor(Due d, Map<String, SysUser> byEmp) {
        if (d.assignees.isEmpty()) {
            SysUser c = byEmp.get(d.row.getConfirmedBy());
            if (c == null) {
                return null;
            }
            if (BidAssignmentService.LEAD_ROLE.equals(trim(c.getRole()))) {
                return ApproverRules.active(c) ? c : null;
            }
            return teamLead(c, byEmp);
        }
        Set<String> leads = new TreeSet<String>();
        for (PrepBoardRef a : d.assignees) {
            SysUser u = byEmp.get(a.getEmpNo());
            if (u == null) {
                continue;
            }
            if (BidAssignmentService.LEAD_ROLE.equals(trim(u.getRole()))) {
                return null;   // 팀장이 담당 — 시작화면 줄로 충분
            }
            SysUser l = teamLead(u, byEmp);
            if (l != null) {
                leads.add(l.getEmpNo());
            }
        }
        return leads.isEmpty() ? null : byEmp.get(leads.iterator().next());
    }

    /** BidAssignmentService.sameTeamLead 와 같은 규칙을 byEmp 로(건마다 USERS 를 다시 읽지 않게, C4) — 수동 지정만, 결재선의 첫 영업팀장이 활성·직급 맞을 때만, 아니면 null. */
    SysUser teamLead(SysUser u, Map<String, SysUser> byEmp) {
        if (u.getApproverManual() != 1) {
            return null;
        }
        SysUser line = ApproverRules.firstInChain(u, byEmp, BidAssignmentService.LEAD_ROLE);
        return line != null && ApproverRules.active(line) && Ranks.mayApprove(u, line)
                && (!org.enabled() || ApproverRules.sameTeamUnit(u, line)) ? line : null;   // 켜짐: 같은 팀 단위 팀장만(U2)
    }

    static String body(Due d) {
        List<String> names = new ArrayList<String>();
        for (PrepBoardRef a : d.assignees) {
            if (a.getName() != null) {
                names.add(a.getName());
            }
        }
        String who;
        if (names.isEmpty()) {
            who = "미정";
        } else {
            who = String.join("·", names.subList(0, Math.min(2, names.size())))
                    + (names.size() > 2 ? " 외 " + (names.size() - 2) + "명" : "");
        }
        String how = "cycle".equals(d.basis) ? (d.aiCycle ? ", AI 추측 협약 주기로 계산" : ", 주기 추정")
                : "institution".equals(d.basis) ? ", 협약 종료일로 추정"
                : "estimate".equals(d.basis) ? ", AI 추정"
                : NoticeDueRules.BASIS_RECORD.equals(d.basis) ? ", 담당자가 적은 공고 예정일" : "";
        return "[예상 공고일 확인] '" + (d.row.getInstitutionName() == null ? "" : d.row.getInstitutionName()) + "'의 예상 공고일("
                + d.due + how + ")이 지났습니다. 담당: " + who + ". 공고가 났는지 입찰 공고 현황이나 [영업 추진 준비 › 대시보드]에서 확인해 주세요.";
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
