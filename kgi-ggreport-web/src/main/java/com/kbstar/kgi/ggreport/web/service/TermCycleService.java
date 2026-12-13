package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BankContract;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.TermCycleInst;
import com.kbstar.kgi.ggreport.web.domain.TermCycleRow;
import com.kbstar.kgi.ggreport.web.dto.TermCycleIn;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.TermCycleMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.apache.ibatis.session.RowBounds;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 협약 주기(NEXT 171, 사용자 12-12) — 예측(화면 'AI 추측', 039 에서 계산·저장 안 함) + 담당자 직접 값(106, 추가 전용).
 * 저장 자격 = 기관 레코드 수정 권한 AND 영업 계열(PUT /institutions 와 같은 MenuGuard.requireInstitutionEditSales). 결재 없음.
 * 고침·되돌리기는 기관 행 FOR UPDATE 로 직렬화하고, 화면이 본 REV(base_rev_no)와 다르면 409 STALE.
 * ⚠️ 수정자는 Actor(X-Emp-No 자기신고일 수 있음)로만 채운다 — 응답 emp_verified=false 가 그 표시. 사번은 응답에 싣지 않는다.
 */
@Service
public class TermCycleService {

    static final int HISTORY_MAX = 50;
    static final int LINES_MAX = 20000;

    private final TermCycleMapper mapper;
    private final SysUserMapper users;
    private final PermissionService permissions;

    public TermCycleService(TermCycleMapper mapper, SysUserMapper users, PermissionService permissions) {
        this.mapper = mapper;
        this.users = users;
        this.permissions = permissions;
    }

    /** 응답 can_edit 와 컨트롤러 문지기(requireInstitutionEditSales)가 같은 규칙. ⚠️ 자기신고 위의 업무 규칙. */
    @Transactional(readOnly = true)
    public boolean canEdit(String empNo) {
        if (empNo == null || !permissions.canEditInstitution(empNo)) {
            return false;
        }
        SysUser u = users.selectByEmpNo(empNo);
        return u != null && HeadRules.isSales(u.getRole());
    }

    /** 전 기관 직접 값·예측 묶음 — NoticeDueService 와 summary 가 같이 쓴다(호출자 트랜잭션 안에서 읽기만). */
    static final class Bulk {
        final Map<String, Integer> manual = new HashMap<String, Integer>();
        final Map<String, TermCycleRules.Estimate> estimates = new HashMap<String, TermCycleRules.Estimate>();
        boolean truncated;
    }

    Bulk bulk() {
        Bulk b = new Bulk();
        for (TermCycleRow r : mapper.selectManualAll()) {
            b.manual.put(r.getInstitutionId(), r.getTermYears());
        }
        List<BankContract> lines = mapper.selectLinesAll(new RowBounds(0, LINES_MAX + 1));
        b.truncated = lines.size() > LINES_MAX;
        Map<String, List<BankContract>> by = new LinkedHashMap<String, List<BankContract>>();
        for (BankContract c : lines) {
            List<BankContract> l = by.get(c.getInstitutionId());
            if (l == null) {
                l = new ArrayList<BankContract>();
                by.put(c.getInstitutionId(), l);
            }
            l.add(c);
        }
        if (b.truncated && !by.isEmpty()) {   // 상한을 넘으면 마지막 기관 묶음은 잘렸을 수 있어 뺀다(bankSummary 와 같은 이유)
            String last = null;
            for (String k : by.keySet()) {
                last = k;
            }
            by.remove(last);
        }
        for (Map.Entry<String, List<BankContract>> e : by.entrySet()) {
            TermCycleRules.Estimate est = TermCycleRules.estimate(e.getValue());
            if (est != null) {
                b.estimates.put(e.getKey(), est);
            }
        }
        return b;
    }

    static TermCycleRules.Effective effective(Bulk b, String inst, Integer record) {
        return TermCycleRules.resolve(b.manual.get(inst), b.estimates.get(inst), record);
    }

    /** 지도·D-day·경과용 — 직접 값 또는 예측이 있는 기관만. 없는 기관은 화면이 기관 자료 TERM(rec.term)을 그대로 쓴다. */
    @Transactional(readOnly = true)
    public Map<String, Object> summary() {
        Bulk b = bulk();
        Map<String, Integer> records = new HashMap<String, Integer>();
        for (TermCycleInst i : mapper.selectTermsAll()) {
            records.put(i.getInstitutionId(), i.getTerm());
        }
        Set<String> ids = new TreeSet<String>(b.manual.keySet());
        ids.addAll(b.estimates.keySet());
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (String id : ids) {
            TermCycleRules.Effective e = effective(b, id, records.get(id));
            TermCycleRules.Estimate est = b.estimates.get(id);
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("institution_id", id);
            m.put("term_years", e.years);
            m.put("source", e.source);
            m.put("is_estimated", e.estimated());
            m.put("round_count", est == null ? 0 : est.rounds.size());
            items.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("items", items);
        out.put("truncated", b.truncated);
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(String instRaw, String empNo) {
        String inst = requireInstId(instRaw);
        TermCycleInst ref = mapper.selectInstitution(inst);
        if (ref == null) {
            throw ApiException.notFound("institution not found");
        }
        Map<String, Object> out = view(inst, ref, mapper.selectLatest(inst), TermCycleRules.estimate(mapper.selectLines(inst)));
        out.put("can_edit", canEdit(empNo));
        List<TermCycleRow> hist = mapper.selectHistory(inst, new RowBounds(0, HISTORY_MAX + 1));
        boolean truncated = hist.size() > HISTORY_MAX;
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        for (TermCycleRow r : truncated ? hist.subList(0, HISTORY_MAX) : hist) {
            items.add(historyView(r));
        }
        out.put("history", items);
        out.put("history_truncated", truncated);
        return out;
    }

    /** 직접 고침. 호출 전에 컨트롤러가 requireInstitutionEditSales 를 지난다. 같은 값·같은 근거면 NO_CHANGE(행 없음). */
    @Transactional
    public Map<String, Object> save(String instRaw, TermCycleIn in, Actor actor, BoardUiIds.Ui ui) {
        String inst = requireInstId(instRaw);
        if (in == null) {
            throw NoticeRoundRules.bad("body", NoticeRoundRules.FORMAT);
        }
        int years = TermCycleRules.years(in.getTermYears());
        String reason = TermCycleRules.reason(in.getReason(), true);
        int base = base(in);
        // ⚠️ 첫 DB 문장은 기관 행 잠금(MySQL RR 첫 일관 읽기 — BankContractService.save 와 같은 이유). 위에 SELECT 를 끼우지 않는다.
        TermCycleInst ref = mapper.lockInstitution(inst);
        if (ref == null) {
            throw ApiException.notFound("institution not found");
        }
        TermCycleRow cur = mapper.selectLatest(inst);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base) {
            throw conflict("STALE", "다른 사람이 먼저 고쳤습니다. 최신 값을 확인하고 다시 저장하세요.", cur);
        }
        Integer manual = manualOf(cur);
        if (manual != null && manual == years && reason.equals(cur.getReason())) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("saved", false);
            out.put("code", "NO_CHANGE");
            out.put("rev_no", curRev);
            return out;
        }
        TermCycleRules.Estimate est = TermCycleRules.estimate(mapper.selectLines(inst));
        TermCycleRow row = newRow(inst, curRev + 1, TermCycleRules.ACTION_SAVE, years, manual, est, reason);
        insert(row, actor, ui);
        Map<String, Object> out = view(inst, ref, row, est);
        out.put("saved", true);
        return out;
    }

    /** 예측값으로 되돌리기 — 직접 값이 없으면 409 NO_MANUAL. 근거는 선택. */
    @Transactional
    public Map<String, Object> reset(String instRaw, TermCycleIn in, Actor actor, BoardUiIds.Ui ui) {
        String inst = requireInstId(instRaw);
        if (in == null) {
            throw NoticeRoundRules.bad("body", NoticeRoundRules.FORMAT);
        }
        String reason = TermCycleRules.reason(in.getReason(), false);
        int base = base(in);
        TermCycleInst ref = mapper.lockInstitution(inst);   // 첫 DB 문장
        if (ref == null) {
            throw ApiException.notFound("institution not found");
        }
        TermCycleRow cur = mapper.selectLatest(inst);
        int curRev = cur == null ? 0 : cur.getRevNo();
        if (curRev != base) {
            throw conflict("STALE", "다른 사람이 먼저 고쳤습니다. 최신 값을 확인하고 다시 저장하세요.", cur);
        }
        Integer manual = manualOf(cur);
        if (manual == null) {
            throw conflict("NO_MANUAL", "직접 고친 협약 주기가 없습니다. 화면을 새로 불러오세요.", cur);
        }
        TermCycleRules.Estimate est = TermCycleRules.estimate(mapper.selectLines(inst));
        TermCycleRow row = newRow(inst, curRev + 1, TermCycleRules.ACTION_RESET, null, manual, est, reason);
        insert(row, actor, ui);
        Map<String, Object> out = view(inst, ref, row, est);
        out.put("saved", true);
        return out;
    }

    private static int base(TermCycleIn in) {
        Integer b = in.getBaseRevNo();
        if (b == null || b < 0) {
            throw NoticeRoundRules.bad("base_rev_no", NoticeRoundRules.FORMAT);
        }
        return b;
    }

    private static TermCycleRow newRow(String inst, int rev, String action, Integer years, Integer prev,
                                       TermCycleRules.Estimate est, String reason) {
        TermCycleRow r = new TermCycleRow();
        r.setInstitutionId(inst);
        r.setRevNo(rev);
        r.setActionCd(action);
        r.setTermYears(years);
        r.setPrevTermYears(prev);
        r.setEstYears(est == null ? null : est.years);
        r.setReason(reason);
        return r;
    }

    private void insert(TermCycleRow row, Actor actor, BoardUiIds.Ui ui) {
        SysUser me = users.selectByEmpNo(actor.getEmpNo());
        if (me == null || !HeadRules.isSales(me.getRole())) {   // 컨트롤러가 막는다(방어)
            throw new ApiException(403, "이 기능을 쓸 권한이 없습니다.");
        }
        row.setEditorEmpNo(actor.getEmpNo());
        row.setEditorName(me.getName());
        row.setEmpVerified(actor.isVerified() ? 1 : 0);
        row.setScreenId(ui.getScreen());
        row.setButtonId(ui.getButton());
        row.setUiValid(ui.isValid() ? 1 : 0);
        row.setSavedAt(Times.nowIso());
        try {
            mapper.insertRow(row);
        } catch (DuplicateKeyException e) {   // 잠금이 있어 정상 경로에선 오지 않는다 — PK 가 마지막 방어선
            throw conflict("STALE", "다른 사람이 먼저 고쳤습니다. 최신 값을 확인하고 다시 저장하세요.", null);
        }
    }

    private static Integer manualOf(TermCycleRow r) {
        return r != null && TermCycleRules.ACTION_SAVE.equals(r.getActionCd()) ? r.getTermYears() : null;
    }

    /** 화면용. 사번·화면·버튼·UI_VALID 는 내보내지 않는다(감사 전용). */
    private static Map<String, Object> view(String inst, TermCycleInst ref, TermCycleRow latest, TermCycleRules.Estimate est) {
        Integer manual = manualOf(latest);
        TermCycleRules.Effective e = TermCycleRules.resolve(manual, est, ref.getTerm());
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("institution_id", inst);
        m.put("term_years", e.years);
        m.put("source", e.source);               // manual | estimate | record | none
        m.put("is_estimated", e.estimated());    // true = 화면 'AI 추측' 태그
        m.put("rev_no", latest == null ? 0 : latest.getRevNo());
        if (manual == null) {
            m.put("manual", null);
        } else {
            Map<String, Object> mm = new LinkedHashMap<String, Object>();
            mm.put("term_years", manual);
            mm.put("reason", latest.getReason());
            mm.put("editor_name", latest.getEditorName());
            mm.put("emp_verified", latest.getEmpVerified() == 1);
            mm.put("saved_at", latest.getSavedAt());
            m.put("manual", mm);
        }
        if (est == null) {
            m.put("estimate", null);
        } else {
            Map<String, Object> em = new LinkedHashMap<String, Object>();
            em.put("term_years", est.years);
            em.put("avg_years", est.avgYears);
            em.put("round_count", est.rounds.size());
            em.put("rank_group", est.rankGroup);   // first | second | other
            List<Map<String, Object>> rs = new ArrayList<Map<String, Object>>();
            for (TermCycleRules.Round r : est.rounds) {
                Map<String, Object> rm = new LinkedHashMap<String, Object>();
                rm.put("term_from", r.from);
                rm.put("term_to", r.to);
                rm.put("years", Math.round(r.months / 12.0 * 10) / 10.0);
                rs.add(rm);
            }
            em.put("rounds", rs);
            m.put("estimate", em);
        }
        m.put("record_term", ref.getTerm());
        return m;
    }

    private static Map<String, Object> historyView(TermCycleRow r) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("rev_no", r.getRevNo());
        m.put("action_cd", r.getActionCd());
        m.put("term_years", r.getTermYears());
        m.put("prev_term_years", r.getPrevTermYears());
        m.put("est_years", r.getEstYears());
        m.put("reason", r.getReason() == null ? "" : r.getReason());
        m.put("editor_name", r.getEditorName());
        m.put("emp_verified", r.getEmpVerified() == 1);
        m.put("saved_at", r.getSavedAt());
        return m;
    }

    private static String requireInstId(String raw) {
        if (!InstitutionHeadService.validInstId(raw)) {
            throw ApiException.notFound("institution not found");
        }
        return raw;
    }

    private static ApiException conflict(String code, String message, TermCycleRow cur) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        Map<String, Object> latest = null;
        if (cur != null) {
            latest = new LinkedHashMap<String, Object>();
            latest.put("rev_no", cur.getRevNo());
            latest.put("action_cd", cur.getActionCd());
            latest.put("editor_name", cur.getEditorName());
            latest.put("saved_at", cur.getSavedAt());
        }
        d.put("latest", latest);
        return ApiException.withDetail(409, d);
    }
}
