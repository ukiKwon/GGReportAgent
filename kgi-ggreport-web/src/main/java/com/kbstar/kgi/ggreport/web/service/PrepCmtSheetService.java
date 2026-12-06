package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PrepCmtMemo;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtRow;
import com.kbstar.kgi.ggreport.web.domain.PrepCmtSet;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepCmtSheetIn;
import com.kbstar.kgi.ggreport.web.mapper.PrepCmtMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 위원회 구획 2 '승인안'(사용자 12-05, DB 091) — 가격결정위원회 금리 승인 · 출연금심의위원회 금액 승인 · 금리 승인 단계(RATE_PRE, 12-06)의 세트·행·메모 쓰기.
 * 순서(단계 구획 끝점과 같다): {@link PrepWriteGate#open}(403 → BID_PREP 잠금 → 409 STATE_CHANGED → 409 CASE_CLOSED) → 단계 404(위원회 밖) →
 * 본문 400/422(seen_memo_no 포함) → 세트 404 SHEET_NOT_FOUND(없음·지움) → 409 STALE_SHEET → 개최 여부 409(STAGE_NON_TARGET·HOLD_UNKNOWN) →
 * (생성만) 개최일자 없음 409 PLAN_REQUIRED → (저장·삭제만) 남의 새 메모 409 MEMO_UNSEEN(사용자 12-06) →
 * 같은 값 saved:false(STAGE_SAME) → 한도 409 → INSERT(PK 중복도 409) + 감사(같은 트랜잭션).
 * 세 표 모두 추가 전용: 저장·삭제는 새 개정(삭제 = DELETED_YN 1, 행·메모 보존), 메모는 쌓기만. 권한은 단계 쓰기 권한(활성 담당) 그대로 — 단 메모만 그 건을 읽는 자기 팀 영업팀장도 쓴다(사용자 12-06, {@link PrepService#leadMemoReader}).
 * 감사·접근 이력에 이름·숫자·메모 글을 싣지 않는다(누가·언제·어느 세트는 개정 표에 남는다). ⚠️ 사번·화면·버튼은 자기신고다.
 */
@Service
public class PrepCmtSheetService {
    public static final String ACT_ADD = "SHEET_ADD", ACT_SAVE = "SHEET_SAVE", ACT_DEL = "SHEET_DEL", ACT_MEMO = "SHEET_MEMO_ADD";
    static final String CH_CREATE = "CREATE", CH_SAVE = "SAVE", CH_DELETE = "DELETE";
    static final int MAX_LIVE_SETS = 20, MAX_SET_NO = 9999, MAX_MEMOS = 300;

    private final PrepWriteGate gate;
    private final PrepStageService stages;
    private final PrepCmtMapper sheets;
    private final PrepAudit audit;

    private final PrepService prep;   // 메모 끝점의 팀장 허용 판정(leadMemoReader) — 새 규칙 없이 상세 열람 판정을 쓴다

    public PrepCmtSheetService(PrepWriteGate gate, PrepStageService stages, PrepCmtMapper sheets, PrepAudit audit, PrepService prep) {
        this.gate = gate; this.stages = stages; this.sheets = sheets; this.audit = audit; this.prep = prep;
    }

    /** POST …/stages/{위원회}/sheets — 새 승인안(첫 [저장]). */
    @Transactional
    public Map<String, Object> create(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, PrepCmtSheetIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = cmtStep(stepRaw);
        PrepCmtSheet.Parsed p = PrepCmtSheet.parse(PrepCmtSheet.kindOf(step), in);
        stages.requireCmtTarget(bidCaseId, step, g.marks);
        stages.requireCmtPlan(bidCaseId, step);   // qa P3-2 — 위원회는 개최일자(날짜·미정) 저장 전에는 만들지 않는다(409 PLAN_REQUIRED). 금리 승인(RATE_PRE)은 적용하지 않는다(사용자 12-06)
        int live = 0, max = 0;
        for (PrepCmtSet s : sheets.selectCurrentSets(bidCaseId, step)) {
            if (s.getDeletedYn() == 0) { live++; }
            max = Math.max(max, s.getSetNo());
        }
        if (live >= MAX_LIVE_SETS || max >= MAX_SET_NO) {
            throw PrepWriteGate.coded(409, "TOO_MANY_SHEETS", "승인안을 더 만들지 못했습니다. 한 단계에 " + MAX_LIVE_SETS + "개까지 만들 수 있습니다.");
        }
        PrepCmtSet n = rev(bidCaseId, step, max + 1, 1, CH_CREATE, p.name, 0, p.rows.size(), me, actor, ui);
        write(n, p.rows);
        audit.record(bidCaseId, ACT_ADD, "OK", g.state, PrepStageService.taskTag(step), actor, ui);
        return out(bidCaseId, step, true, n.getSetNo(), n.getRevNo(), n.getSavedAt(), g);
    }

    /** PUT …/sheets/{set_no} — 이름 + 행 전체 교체. 같은 값이면 저장하지 않는다. */
    @Transactional
    public Map<String, Object> save(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, String setNoRaw, PrepCmtSheetIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = cmtStep(stepRaw);
        PrepCmtSheet.Parsed p = PrepCmtSheet.parse(PrepCmtSheet.kindOf(step), in);
        int base = baseOf(in);
        int seen = PrepCmtSheet.seenMemoNo(in);
        PrepCmtSet cur = live(bidCaseId, step, setNoRaw);
        if (cur.getRevNo() != base) { throw stale(); }
        stages.requireCmtTarget(bidCaseId, step, g.marks);
        requireMemosSeen(bidCaseId, step, cur.getSetNo(), seen, me);
        String task = PrepStageService.taskTag(step);
        if (cur.getSetName().equals(p.name)
                && PrepCmtSheet.sameRows(sheets.selectRowsOf(bidCaseId, step, cur.getSetNo(), cur.getRevNo()), p.rows)) {
            audit.record(bidCaseId, PrepStageService.ACT_SAME, "OK", g.state, task, actor, ui);
            return out(bidCaseId, step, false, cur.getSetNo(), cur.getRevNo(), cur.getSavedAt(), g);
        }
        PrepCmtSet n = rev(bidCaseId, step, cur.getSetNo(), cur.getRevNo() + 1, CH_SAVE, p.name, 0, p.rows.size(), me, actor, ui);
        write(n, p.rows);
        audit.record(bidCaseId, ACT_SAVE, "OK", g.state, task, actor, ui);
        return out(bidCaseId, step, true, n.getSetNo(), n.getRevNo(), n.getSavedAt(), g);
    }

    /** POST …/sheets/{set_no}/delete — 소프트 삭제(새 개정 DELETED_YN 1). 이전 개정의 행과 메모는 남는다. */
    @Transactional
    public Map<String, Object> delete(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, String setNoRaw, PrepCmtSheetIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId);
        String step = cmtStep(stepRaw);
        int base = baseOf(in);
        int seen = PrepCmtSheet.seenMemoNo(in);
        PrepCmtSet cur = live(bidCaseId, step, setNoRaw);
        if (cur.getRevNo() != base) { throw stale(); }
        stages.requireCmtTarget(bidCaseId, step, g.marks);
        requireMemosSeen(bidCaseId, step, cur.getSetNo(), seen, me);
        PrepCmtSet n = rev(bidCaseId, step, cur.getSetNo(), cur.getRevNo() + 1, CH_DELETE, cur.getSetName(), 1, 0, me, actor, ui);
        write(n, Collections.<PrepCmtRow>emptyList());
        audit.record(bidCaseId, ACT_DEL, "OK", g.state, PrepStageService.taskTag(step), actor, ui);
        return out(bidCaseId, step, true, n.getSetNo(), n.getRevNo(), n.getSavedAt(), g);
    }

    /**
     * POST …/sheets/{set_no}/memos — 메모 쌓기(수정·삭제 없음). 작성자·시각은 서버가 적는다.
     * 쓸 수 있는 사람(사용자 12-06): 활성 담당자 + 그 건을 읽는 자기 팀 영업팀장({@link PrepService#leadMemoReader}). 그 밖은 담당 아님과 같은 403.
     * 팀장이 쓴 메모도 같은 SHEET_MEMO_ADD 로 남고 작성자는 팀장 사번·이름이다. 새 메모 확인(MEMO_UNSEEN)은 저장·삭제에만 걸려 여기엔 없다.
     */
    @Transactional
    public Map<String, Object> memo(SysUser me, Actor actor, BoardUiIds.Ui ui, String bidCaseId, String stepRaw, String setNoRaw, PrepCmtSheetIn in) {
        PrepWriteGate.Opened g = gate.open(me, bidCaseId, new PrepWriteGate.ExtraWriter() {
            public boolean allowed(SysUser who, String bid) { return prep.leadMemoReader(who, bid); }
        });
        String step = cmtStep(stepRaw);
        String text = PrepCmtSheet.memo(in == null ? null : in.getText());
        PrepCmtSet cur = live(bidCaseId, step, setNoRaw);
        stages.requireCmtTarget(bidCaseId, step, g.marks);
        Integer last = sheets.selectMaxMemoNo(bidCaseId, step, cur.getSetNo());
        int no = (last == null ? 0 : last.intValue()) + 1;
        if (no > MAX_MEMOS) { throw PrepWriteGate.coded(409, "TOO_MANY_MEMOS", "메모를 남기지 못했습니다. 승인안 하나에 " + MAX_MEMOS + "개까지 남길 수 있습니다."); }
        PrepCmtMemo m = new PrepCmtMemo();
        m.setBidCaseId(bidCaseId); m.setStepCd(step); m.setSetNo(cur.getSetNo()); m.setMemoNo(no); m.setMemoText(text);
        m.setActorEmpNo(me.getEmpNo()); m.setActorName(PrepBoardService.actorName(me));
        m.setEmpVerified(BoardMaterialService.verified(actor));
        m.setScreenId(ui.getScreen()); m.setButtonId(ui.getButton()); m.setUiValid(ui.isValid() ? 1 : 0);
        m.setSavedAt(Times.nowIso());
        try { sheets.insertMemo(m); } catch (DuplicateKeyException e) { throw stale(); }
        audit.record(bidCaseId, ACT_MEMO, "OK", g.state, PrepStageService.taskTag(step), actor, ui);
        Map<String, Object> o = out(bidCaseId, step, true, cur.getSetNo(), cur.getRevNo(), m.getSavedAt(), g);
        o.put("memo_no", no);
        return o;
    }

    private static String cmtStep(String raw) {
        String step = PrepSteps.byCode(raw);
        if (PrepCmtSheet.kindOf(step) == null) { throw ApiException.notFound("stage step not found"); }
        return step;
    }

    private static int baseOf(PrepCmtSheetIn in) {
        Integer b = in == null ? null : in.getBaseRev();
        if (b == null || b.intValue() < 1) { throw PrepWriteGate.coded(400, "BAD_VALUE", "base_rev가 필요합니다."); }
        return b.intValue();
    }

    /**
     * 새 메모 확인(사용자 12-06, planner 12-06 ①+② — 저장·삭제 둘 다) — 화면이 본 번호(seen)보다 큰 메모 중 남이 쓴 것이 있으면
     * 쓰지 않고 409 MEMO_UNSEEN(새 메모 최신 먼저 + max_memo_no). 자기 메모는 세지 않는다. STALE_SHEET·대상 검사 뒤에 부른다.
     * 감사는 컨트롤러가 409 → BLOCKED 한 줄(메모 글은 남기지 않는다). ⚠️ 작성자 구분은 자기신고 사번 기준이다.
     */
    private void requireMemosSeen(String bid, String step, int setNo, int seen, SysUser me) {
        String emp = me.getEmpNo() == null ? "" : me.getEmpNo();
        List<PrepCmtMemo> fresh = sheets.selectUnseenMemos(bid, step, setNo, seen, emp);
        if (fresh == null || fresh.isEmpty()) { return; }
        Integer max = sheets.selectMaxMemoNo(bid, step, setNo);
        throw PrepCmtSheet.memoUnseen(fresh, max == null ? 0 : max.intValue());
    }

    /** 지우지 않은 세트의 현재 개정 — 형식 밖·없음·지움은 모두 같은 404. */
    private PrepCmtSet live(String bid, String step, String raw) {
        String s = raw == null ? "" : raw.trim();
        if (!s.matches("[0-9]{1,4}")) { throw notFound(); }
        PrepCmtSet cur = sheets.selectCurrentSet(bid, step, Integer.parseInt(s));
        if (cur == null || cur.getDeletedYn() != 0) { throw notFound(); }
        return cur;
    }

    private static PrepCmtSet rev(String bid, String step, int setNo, int revNo, String change, String name, int deleted, int rowCnt,
                                  SysUser me, Actor actor, BoardUiIds.Ui ui) {
        PrepCmtSet n = new PrepCmtSet();
        n.setBidCaseId(bid); n.setStepCd(step); n.setSetNo(setNo); n.setRevNo(revNo); n.setChangeCd(change);
        n.setSetName(name); n.setDeletedYn(deleted); n.setRowCnt(rowCnt);
        n.setActorEmpNo(me.getEmpNo()); n.setActorName(PrepBoardService.actorName(me));
        n.setEmpVerified(BoardMaterialService.verified(actor));
        n.setScreenId(ui.getScreen()); n.setButtonId(ui.getButton()); n.setUiValid(ui.isValid() ? 1 : 0);
        n.setSavedAt(Times.nowIso());
        return n;
    }

    private void write(PrepCmtSet n, List<PrepCmtRow> rows) {
        try {
            sheets.insertSet(n);
            int i = 0;
            for (PrepCmtRow r : rows) {
                i++;
                r.setBidCaseId(n.getBidCaseId()); r.setStepCd(n.getStepCd()); r.setSetNo(n.getSetNo()); r.setRevNo(n.getRevNo()); r.setRowNo(i);
                sheets.insertRow(r);
            }
        } catch (DuplicateKeyException e) { throw stale(); }
    }

    /** 응답 — 저장 뒤 그 단계의 상세 모습(stage, sheets 포함). 사번은 싣지 않는다. */
    private Map<String, Object> out(String bid, String step, boolean saved, int setNo, int setRev, String savedAt, PrepWriteGate.Opened g) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("bid_case_id", bid); m.put("step_cd", step); m.put("saved", saved);
        m.put("set_no", setNo); m.put("set_rev", setRev); m.put("saved_at", savedAt);
        m.put("stage", stages.stageAfterWrite(bid, step, g.marks, g.assignee));   // 팀장이 쓴 메모 뒤에는 can_edit=false(can_memo=true)
        return m;
    }

    private static ApiException stale() { return PrepWriteGate.coded(409, "STALE_SHEET", "다른 사람이 먼저 바꿨습니다. 새로 고친 뒤 다시 시도하세요."); }

    private static ApiException notFound() { return PrepWriteGate.coded(404, "SHEET_NOT_FOUND", "승인안을 찾을 수 없습니다. 새로 고친 뒤 다시 시도하세요."); }
}
