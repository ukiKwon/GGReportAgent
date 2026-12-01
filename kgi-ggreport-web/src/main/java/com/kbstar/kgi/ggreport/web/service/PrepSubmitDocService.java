package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BankContractCode;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepDocItem;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepIn;
import com.kbstar.kgi.ggreport.web.mapper.PrepDocMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 기관 상세 11단계 '제출서류'(NEXT 133) — 담당 영업이 입찰 건마다 RFP 의 제출서류 목록을 적고(BID_PREP_DOC_ITEM), 서류마다 '준비됨'을 체크한다(075 CHECKED_*).
 *
 * <p>규칙(사용자 11-27·11-29): 이 화면에서는 파일을 올리지 않는다(올리기·짝짓기 끝점 없음, 첨부 종류 SUBMIT 도 새로 받지 않는다 — 이미 있는 SUBMIT 첨부·BID_PREP_DOC_LINK 행은 지우지 않고 읽지도 않는다).
 * 분모(m)는 필수 서류만, n 은 필수 중 체크된 수. 준비됨 판정은 isReady 한 곳 — PrepDocMapper.xml 집계와 같은 식(VALID_YN=1 AND CHECKED_YN=1).
 * 11단계 완료 체크는 현황 표에서 담당 영업이 손으로 한다(이 서비스는 그 체크를 바꾸지 않는다). 부수는 참고 칸. 이름·비고는 checkedText 가 개인정보 422.
 *
 * <p>권한(security 11-29 C3): 열람 = 활성 담당자·자기 팀 영업팀장·영업부장(그 밖은 404). 쓰기 = 활성 담당자만 — 검사 순서는 ①열람(404) ②활성 담당자(403) ③상태(409) ④항목·첨부(404).
 * 같은 건의 모든 쓰기는 BID_PREP 행 FOR UPDATE 로 줄을 세우고(첨부 올리기·삭제와 같은 잠금), 그 뒤 읽기는 잠금 읽기·flushCache 읽기만 쓴다(C8).
 * 성공 감사 줄(BID_PREP_ACT)은 이 서비스가 같은 트랜잭션에서 쓴다(C6 — 감사가 실패하면 쓰기 전체가 되돌아가 500). 이력(BID_PREP_LOG)은 항목 번호 칸이 없어 REASON 에 싣는다.
 * 행을 지우지 않는다 — 삭제·짝 풀기는 VALID_YN=0. 오류 문구에 서류 이름·파일 이름·값을 싣지 않는다.
 * 해당 없음(NA)은 사유 코드 필수(076, COMMON_CODE PREP_DOC_NA_REASON — 코드표 행만 더하면 서버 수정 없이 늘어난다, ENABLED 존중).
 * 체크한 사람·시각은 DB(CHECKED_*)·이력(DOC_CHECK/UNCHECK)·감사에만 남기고 응답에 싣지 않는다(사용자 11-29 밤).
 * ⚠️ 사번은 X-Emp-No 자기신고일 수 있다 — 담당자 검사는 업무 규칙이지 사칭 방지가 아니다(*_VERIFIED 가 사실만 적는다).
 */
@Service
public class PrepSubmitDocService {

    static final int MAX_ITEMS = 50;
    static final int MAX_LINES_CHARS = 8000;
    static final int NAME_MAX = 100;
    static final int MEMO_MAX = 100;
    static final int REASON_MAX = 200;

    static final String KIND_REQ = "REQ";
    static final String KIND_OPT = "OPT";
    static final String KIND_NA = "NA";
    private static final Set<String> KINDS = Collections.unmodifiableSet(new LinkedHashSet<String>(Arrays.asList(KIND_REQ, KIND_OPT, KIND_NA)));

    /** 해당 없음 사유 코드표(076). 새 사유는 이 그룹에 행만 더한다 — CODE 는 칸 길이(10)와 이 형식에 맞아야 한다. */
    static final String NA_REASON_GROUP = "PREP_DOC_NA_REASON";
    static final Pattern NA_REASON_CODE = Pattern.compile("[0-9A-Z_]{1,10}");

    /**
     * 줄 앞 번호·불릿을 한 번만 뗀다(프런트 세기 줄도 같은 식). 한글 가나다 기호는 음절 전체([가-하])가 아니라 14개만(security C7 — '주) ○○' 같은 이름이 잘리지 않게).
     * 번호: 1. · 1) · (1) · ①~⑳ · 가) · - • · * ▪ ○ ● □ ■
     * 숫자 번호 뒤에 숫자가 바로 오면 번호가 아니다('1.5배 이행보증서'는 그대로, qa 11-29 P3-3).
     */
    static final Pattern NUMBERING = Pattern.compile(
            "^(?:\\(?\\d{1,3}[.)](?!\\d)|[\\u2460-\\u2473]|[가나다라마바사아자차카타파하][.)]|[-\\u2022\\u00B7*\\u25AA\\u25CB\\u25CF\\u25A1\\u25A0])\\s*");

    private final PrepMapper mapper;
    private final PrepDocMapper docs;
    private final BidAssignmentService assignments;
    private final PrepAttachService attach;   // 열람 규칙(requireViewer)만 쓴다
    private final PrepAudit audit;

    public PrepSubmitDocService(PrepMapper mapper, PrepDocMapper docs, BidAssignmentService assignments,
                                PrepAttachService attach, PrepAudit audit) {
        this.mapper = mapper;
        this.docs = docs;
        this.assignments = assignments;
        this.attach = attach;
        this.audit = audit;
    }

    // ── 목록(읽기) ───────────────────────────────────────────────────────

    /** 목록 — 열람 규칙은 첨부 목록과 같다(담당자·자기 팀 영업팀장·영업부장, 그 밖은 404). 감사는 컨트롤러 run 이 응답 전에 남긴다. */
    @Transactional(readOnly = true)
    public Map<String, Object> list(SysUser me, String bidCaseId) {
        attach.requireViewer(me, bidCaseId);
        BidPrep p = mapper.selectPrep(bidCaseId);
        boolean assignee = assignments.isActiveAssignee(bidCaseId, me.getEmpNo());
        boolean stateOk = p != null && PrepService.TASK_STATES.contains(p.getStateCd());
        Snap s = snap(bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("bid_case_id", bidCaseId);
        out.put("can_edit", assignee && stateOk);
        out.put("edit_block", !assignee ? "NOT_ASSIGNEE" : !stateOk ? "STATE" : null);
        out.put("items", s.items);
        out.put("summary", s.summary);
        out.put("limits", s.limits);
        out.put("na_reasons", naReasonChoices());   // 고를 수 있는 해당 없음 사유(켜진 것만, SORT_NO 순)
        return out;
    }

    /**
     * 상세 응답에 붙일 숫자 3개 — 상세 열람 규칙은 호출한 쪽(PrepService.detail)이 이미 통과시켰다. 항목이 없으면 0·0·0.
     * 별도 빈·트랜잭션이라 DB 오류(표 미적용 등)면 컨트롤러가 null 로 둔다.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> detailSummary(String bidCaseId) {
        PrepDocCount c = docs.selectDocCount(bidCaseId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("listed", c == null ? 0 : c.getListed());
        m.put("req_total", c == null ? 0 : c.getReqTotal());
        m.put("req_ready", c == null ? 0 : c.getReqReady());
        return m;
    }

    // ── 추가(2) ──────────────────────────────────────────────────────────

    /** 여러 줄 추가 — 줄마다 번호를 떼고 서류 이름 검사(제어문자 400·길이 400·개인정보 422, 오류에는 줄 번호만). 맨 뒤에 붙인다. 성공 감사 SD_ITEM_ADD. */
    @Transactional
    public Map<String, Object> addItems(SysUser me, Actor actor, String bidCaseId, PrepIn.DocAdd in, BoardUiIds.Ui ui) {
        guardWrite(me, bidCaseId);
        if (in == null) {
            throw bad("요청 내용이 비어 있습니다.");
        }
        List<String> names = parseLines(in.getLines());
        String kind = kind(in.getKindCd());
        String naReason = naReasonShape(kind, in.getNaReasonCd());
        if (naReason != null) {
            requireEnabledReason(naReason);
        }
        Integer copies = copies(in.getCopies());
        String memo = memo(in.getMemo());
        String state = lockWrite(me, bidCaseId);
        List<BidPrepDocItem> cur = docs.selectItemsForUpdate(bidCaseId);
        if (cur.size() + names.size() > MAX_ITEMS) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("code", "ITEM_LIMIT");
            d.put("message", "제출서류는 한 건에 " + MAX_ITEMS + "개까지 적을 수 있습니다.");
            d.put("max", MAX_ITEMS);
            d.put("current", cur.size());
            d.put("can_add", Math.max(0, MAX_ITEMS - cur.size()));
            throw ApiException.withDetail(409, d);
        }
        String now = Times.nowIso();
        int verified = BoardMaterialService.verified(actor);
        List<Long> ids = new ArrayList<>();
        int sort = cur.size();
        for (String name : names) {
            BidPrepDocItem it = new BidPrepDocItem();
            it.setBidCaseId(bidCaseId);
            it.setSortNo(++sort);
            it.setDocName(name);
            it.setKindCd(kind);
            it.setCopies(copies);
            it.setMemo(memo);
            it.setNaReasonCd(naReason);
            it.setSrcCd("MANUAL");
            it.setCreatedBy(me.getEmpNo());
            it.setCreatedAt(now);
            it.setCreatedVerified(verified);
            docs.insertItem(it);
            ids.add(it.getItemId());
            log(bidCaseId, "DOC_ADD", state, null, "#" + it.getItemId() + " " + name + (naReason == null ? "" : ", 사유: " + naReason), me, verified, now);
        }
        audit.record(bidCaseId, "SD_ITEM_ADD", "OK", state, "SUBMIT", null, actor, ui);   // 같은 트랜잭션 — 실패하면 추가 전체가 되돌아간다(C6)
        Snap s = snap(bidCaseId);
        List<Map<String, Object>> added = new ArrayList<>();
        for (Long id : ids) {
            added.add(s.byId.get(id));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("added", added);
        out.put("summary", s.summary);
        out.put("limits", s.limits);
        return out;
    }

    // ── 수정·위치(3) ─────────────────────────────────────────────────────

    /**
     * 수정 — 이름·구분·부수·비고·위치(1..N, 없으면 그대로). base_rev 가 지금 판 번호와 다르면 409 STALE(현재 rev_no 동봉).
     * 바뀐 칸이 없으면 쓰지 않고 현재 값을 돌려준다. 이름이 바뀌면 이력 사유에 옛→새 이름을 싣는다(C2). 위치만 바뀐 다른 항목의 REV_NO 는 올리지 않는다.
     * 해당 없음이면 사유 코드 필수 — 지금 저장된 사유는 그사이 꺼졌어도 유지되고, 다른 사유로 바꿀 때만 켜진 코드를 요구한다(TargetChangeService 와 같은 규칙). NA 에서 다른 구분으로 바꾸면 사유는 NULL.
     */
    @Transactional
    public Map<String, Object> editItem(SysUser me, Actor actor, String bidCaseId, String itemIdRaw, PrepIn.DocEdit in, BoardUiIds.Ui ui) {
        guardWrite(me, bidCaseId);
        Long id = PrepAttachService.parseId(itemIdRaw);
        if (id == null) {
            throw ApiException.notFound("item not found");
        }
        if (in == null) {
            throw bad("요청 내용이 비어 있습니다.");
        }
        int baseRev = baseRev(in.getBaseRev());
        String name = oneLine(BoardMaterialService.checkedText(in.getName(), NAME_MAX, "서류 이름", true), "서류 이름");
        String kind = kind(in.getKindCd());
        String naReason = naReasonShape(kind, in.getNaReasonCd());   // 형식·필수 400 — 켜짐 검사는 지금 값을 본 뒤(아래)
        Integer copies = copies(in.getCopies());
        String memo = memo(in.getMemo());
        String state = lockWrite(me, bidCaseId);
        List<BidPrepDocItem> cur = docs.selectItemsForUpdate(bidCaseId);
        int idx = indexOf(cur, id);
        if (idx < 0) {
            throw ApiException.notFound("item not found");
        }
        BidPrepDocItem target = cur.get(idx);
        if (target.getRevNo() != baseRev) {
            throw stale(target.getRevNo());
        }
        if (naReason != null && !naReason.equals(target.getNaReasonCd())) {
            requireEnabledReason(naReason);
        }
        int position = idx + 1;
        if (in.getPosition() != null) {
            if (in.getPosition() < 1 || in.getPosition() > cur.size()) {
                throw bad("위치는 1부터 " + cur.size() + " 사이로 적으세요.");
            }
            position = in.getPosition();
        }
        List<String> changed = new ArrayList<>();
        if (!name.equals(target.getDocName())) {
            changed.add("이름");
        }
        if (!kind.equals(target.getKindCd())) {
            changed.add("구분");
        }
        if (!Objects.equals(naReason, target.getNaReasonCd())) {
            changed.add("사유");
        }
        if (!Objects.equals(copies, target.getCopies())) {
            changed.add("부수");
        }
        if (!Objects.equals(memo, target.getMemo())) {
            changed.add("비고");
        }
        if (position != idx + 1) {
            changed.add("위치");
        }
        if (!changed.isEmpty()) {
            String now = Times.nowIso();
            int verified = BoardMaterialService.verified(actor);
            List<BidPrepDocItem> order = new ArrayList<>(cur);
            order.remove(idx);
            order.add(position - 1, target);
            int targetSort = position;
            for (int i = 0; i < order.size(); i++) {
                BidPrepDocItem o = order.get(i);
                if (!o.getItemId().equals(id) && o.getSortNo() != i + 1) {
                    docs.updateSort(bidCaseId, o.getItemId(), i + 1);
                }
            }
            boolean uncheck = changed.contains("이름") && target.getCheckedYn() == 1;   // 이름이 바뀌면 '준비됨'을 푼다(사용자 결정 ⓐ)
            if (docs.updateItem(bidCaseId, id, baseRev, name, kind, naReason, copies, memo, targetSort, uncheck, me.getEmpNo(), verified, now) != 1) {
                BidPrepDocItem again = docs.selectItem(bidCaseId, id);
                throw stale(again == null ? baseRev : again.getRevNo());
            }
            String reason = "#" + id + " 바뀐 칸: " + String.join("·", changed)
                    + (changed.contains("사유") ? ", 사유: " + orNone(target.getNaReasonCd()) + "→" + orNone(naReason) : "")
                    + (changed.contains("이름") ? ", 이름: " + target.getDocName() + "→" + name : "")
                    + (uncheck ? ", 체크 해제" : "");
            log(bidCaseId, "DOC_EDIT", state, null, reason, me, verified, now);
        }
        audit.record(bidCaseId, "SD_ITEM_EDIT", "OK", state, "SUBMIT", null, actor, ui);
        Snap s = snap(bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("item", s.byId.get(id));
        out.put("summary", s.summary);
        return out;
    }

    // ── 삭제(4) ──────────────────────────────────────────────────────────

    /**
     * 삭제(논리) — base_rev 필수. 첨부·옛 짝 행(BID_PREP_DOC_LINK)은 건드리지 않는다(사용자 11-29: 이 화면에는 파일이 없다).
     * 남은 항목은 1..N 으로 다시 매긴다. 응답 {item_id, summary}.
     */
    @Transactional
    public Map<String, Object> deleteItem(SysUser me, Actor actor, String bidCaseId, String itemIdRaw, PrepIn.DocDelete in, BoardUiIds.Ui ui) {
        guardWrite(me, bidCaseId);
        Long id = PrepAttachService.parseId(itemIdRaw);
        if (id == null) {
            throw ApiException.notFound("item not found");
        }
        if (in == null) {
            throw bad("요청 내용이 비어 있습니다.");
        }
        int baseRev = baseRev(in.getBaseRev());
        String state = lockWrite(me, bidCaseId);
        List<BidPrepDocItem> cur = docs.selectItemsForUpdate(bidCaseId);
        int idx = indexOf(cur, id);
        if (idx < 0) {
            throw ApiException.notFound("item not found");
        }
        BidPrepDocItem target = cur.get(idx);
        if (target.getRevNo() != baseRev) {
            throw stale(target.getRevNo());
        }
        String now = Times.nowIso();
        int verified = BoardMaterialService.verified(actor);
        if (docs.deleteItem(bidCaseId, id, baseRev, me.getEmpNo(), now) != 1) {
            BidPrepDocItem again = docs.selectItem(bidCaseId, id);
            throw stale(again == null ? baseRev : again.getRevNo());
        }
        int sort = 0;
        for (int i = 0; i < cur.size(); i++) {
            if (i == idx) {
                continue;
            }
            BidPrepDocItem o = cur.get(i);
            sort++;
            if (o.getSortNo() != sort) {
                docs.updateSort(bidCaseId, o.getItemId(), sort);
            }
        }
        log(bidCaseId, "DOC_DEL", state, null, "#" + id + " " + target.getDocName(), me, verified, now);
        audit.record(bidCaseId, "SD_ITEM_DEL", "OK", state, "SUBMIT", null, actor, ui);
        Snap s = snap(bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("item_id", id);
        out.put("summary", s.summary);
        return out;
    }

    // ── 준비됨 체크(5) ───────────────────────────────────────────────────

    /**
     * 준비됨 체크·해제(사용자 11-29) — base_rev 필수, checked 는 JSON 불리언만.
     * 순서(C3): ①열람 404 ②활성 담당자 403 ③상태 409 → 번호 404 → 입력 400 → 건 잠금(재확인) → 항목 FOR UPDATE(없거나 삭제·다른 건 404) → base_rev 409 STALE.
     * 값이 그대로면 쓰지 않고(이력 없음) 성공 감사만 남긴다. 바뀌면 REV_NO+1·CHECKED_BY/AT/VERIFIED=지금 사용자, 이력 DOC_CHECK/DOC_UNCHECK(사유 '#번호 이름' — DOC_REASON_EVENTS 로 공개 범위 제한).
     * 성공 감사 SD_ITEM_CHECK 는 같은 트랜잭션(C6). 해당 없음(NA) 항목도 저장은 하지만 status 는 NA 가 우선이고 집계에서 빠진다.
     */
    @Transactional
    public Map<String, Object> checkItem(SysUser me, Actor actor, String bidCaseId, String itemIdRaw, PrepIn.DocCheck in, BoardUiIds.Ui ui) {
        guardWrite(me, bidCaseId);
        Long id = PrepAttachService.parseId(itemIdRaw);
        if (id == null) {
            throw ApiException.notFound("item not found");
        }
        if (in == null) {
            throw bad("요청 내용이 비어 있습니다.");
        }
        int baseRev = baseRev(in.getBaseRev());
        boolean checked = checked(in.getChecked());
        String state = lockWrite(me, bidCaseId);
        BidPrepDocItem target = docs.selectItemForUpdate(bidCaseId, id);   // 살아 있는 이 건 항목만 — 없거나 삭제됐으면 null
        if (target == null) {
            throw ApiException.notFound("item not found");
        }
        if (target.getRevNo() != baseRev) {
            throw stale(target.getRevNo());
        }
        if ((target.getCheckedYn() == 1) != checked) {
            String now = Times.nowIso();
            int verified = BoardMaterialService.verified(actor);
            if (docs.updateCheck(bidCaseId, id, baseRev, checked ? 1 : 0, me.getEmpNo(), verified, now) != 1) {
                BidPrepDocItem again = docs.selectItem(bidCaseId, id);
                throw stale(again == null ? baseRev : again.getRevNo());
            }
            log(bidCaseId, checked ? "DOC_CHECK" : "DOC_UNCHECK", state, null, "#" + id + " " + target.getDocName(), me, verified, now);
        }
        audit.record(bidCaseId, "SD_ITEM_CHECK", "OK", state, "SUBMIT", null, actor, ui);
        Snap s = snap(bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("item", s.byId.get(id));
        out.put("summary", s.summary);
        return out;
    }

    // ── 공통 ─────────────────────────────────────────────────────────────

    /** 쓰기 앞단(잠금 전) — ①열람 404 ②활성 담당자 403 ③상태 409 (security C3). 다음은 항목·첨부 404. */
    private void guardWrite(SysUser me, String bidCaseId) {
        attach.requireViewer(me, bidCaseId);
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 제출서류를 고칠 수 있습니다.");
        }
        BidPrep p = mapper.selectPrep(bidCaseId);
        if (p == null) {
            throw ApiException.notFound("prep not found");
        }
        if (!PrepService.TASK_STATES.contains(p.getStateCd())) {
            throw stateChanged();
        }
    }

    /** 건 행 FOR UPDATE — 같은 건의 첨부 올리기·삭제·T3 지정과 한 줄로 선다. 잠금 뒤 담당자·상태를 다시 본다. 돌려주는 값은 지금 상태(이력·감사용). */
    private String lockWrite(SysUser me, String bidCaseId) {
        String state = mapper.selectStateForUpdate(bidCaseId);
        if (state == null) {
            throw ApiException.notFound("prep not found");
        }
        if (!PrepService.TASK_STATES.contains(state)) {
            throw stateChanged();
        }
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 제출서류를 고칠 수 있습니다.");
        }
        return state;
    }

    private void log(String bidCaseId, String event, String state, Long attachId, String reason, SysUser me, int verified, String now) {
        mapper.insertLogAttach(bidCaseId, event, state, state, "SUBMIT", attachId, null, cut(reason, REASON_MAX),
                me.getEmpNo(), verified, now);
    }

    private static int indexOf(List<BidPrepDocItem> list, Long id) {
        for (int i = 0; i < list.size(); i++) {
            if (id.equals(list.get(i).getItemId())) {
                return i;
            }
        }
        return -1;
    }

    /** 이력 사유 자르기 — 코드포인트 단위(C11): 글자 수 한도(200자)를 넘기면 앞 200 코드포인트만, 서로게이트 쌍을 가르지 않는다. */
    static String cut(String s, int maxCodePoints) {
        if (s == null || s.codePointCount(0, s.length()) <= maxCodePoints) {
            return s;
        }
        return s.substring(0, s.offsetByCodePoints(0, maxCodePoints));
    }

    // ── 입력 검증 ────────────────────────────────────────────────────────

    /** 여러 줄 → 서류 이름 목록. 줄마다 trim → 번호 한 번 떼기 → 이름 검사. 오류 detail 에 원문 기준 줄 번호(line)만 더한다(값은 싣지 않는다). */
    static List<String> parseLines(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw bad("서류 이름을 적으세요.");
        }
        if (raw.length() > MAX_LINES_CHARS) {
            throw bad("한 번에 적을 수 있는 글이 너무 깁니다. 나누어 적어 주세요.");
        }
        String[] parts = raw.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < parts.length; i++) {
            String t = parts[i].trim();
            if (t.isEmpty()) {
                continue;
            }
            String stripped = NUMBERING.matcher(t).replaceFirst("").trim();
            if (stripped.isEmpty()) {
                continue;
            }
            try {
                out.add(BoardMaterialService.checkedText(stripped, NAME_MAX, "서류 이름", true));
            } catch (ApiException e) {
                throw withLine(e, i + 1);
            }
        }
        if (out.isEmpty()) {
            throw bad("서류 이름을 적으세요.");
        }
        return out;
    }

    private static ApiException withLine(ApiException e, int line) {
        Map<String, Object> d = new LinkedHashMap<>();
        Object src = e.getDetailObject();
        if (src instanceof Map) {
            for (Map.Entry<?, ?> en : ((Map<?, ?>) src).entrySet()) {
                d.put(String.valueOf(en.getKey()), en.getValue());
            }
        } else {
            d.put("code", e.getStatus() == 422 ? "PII_DETECTED" : "BAD_VALUE");
            d.put("message", e.getMessage());
        }
        d.put("line", line);
        return ApiException.withDetail(e.getStatus(), d);
    }

    /** 한 줄 칸(이름·비고)은 줄바꿈을 거부한다 — checkedText 는 '\n' 을 허용한다. */
    private static String oneLine(String v, String label) {
        if (v != null && v.indexOf('\n') >= 0) {
            throw bad(label + "에는 줄바꿈을 쓸 수 없습니다.");
        }
        return v;
    }

    private static String memo(String raw) {
        return oneLine(BoardMaterialService.checkedText(raw, MEMO_MAX, "비고", false), "비고");
    }

    private static String kind(String raw) {
        String k = raw == null ? "" : raw.trim();
        if (!KINDS.contains(k)) {
            throw bad("서류 구분을 고르세요(필수·선택·해당 없음).");
        }
        return k;
    }

    /**
     * 해당 없음 사유 — 형식·필수만(켜짐은 requireEnabledReason). 빈 문자열·공백은 '안 보냄'.
     * NA 이면 필수이고 [0-9A-Z_]{1,10}. NA 가 아니면 보내면 400, 안 보내면 null(저장 시 NULL — NA 에서 바꿀 때 지워진다).
     * 오류 문구에 값을 싣지 않는다.
     */
    static String naReasonShape(String kind, String raw) {
        String v = raw == null ? "" : raw.trim();
        if (!KIND_NA.equals(kind)) {
            if (!v.isEmpty()) {
                throw bad("해당 없음이 아닌 서류에는 사유를 고르지 않습니다.");
            }
            return null;
        }
        if (v.isEmpty()) {
            throw bad("해당 없음 사유를 고르세요.");
        }
        if (!NA_REASON_CODE.matcher(v).matches()) {
            throw bad("해당 없음 사유를 목록에서 고르세요.");
        }
        return v;
    }

    /** 새로 고르는 사유는 코드표 PREP_DOC_NA_REASON 의 ENABLED=1 만 — 모르는 코드·꺼진 코드는 400. */
    private void requireEnabledReason(String code) {
        if (docs.countEnabledCode(NA_REASON_GROUP, code) == 0) {
            throw bad("해당 없음 사유를 목록에서 고르세요.");
        }
    }

    private static String orNone(String v) {
        return v == null ? "없음" : v;
    }

    /** 부수 — null 이거나 1~99 정수(JSON 숫자). 소수·문자·불리언·범위 밖은 400. */
    private static Integer copies(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Integer || raw instanceof Long) {
            long v = ((Number) raw).longValue();
            if (v >= 1 && v <= 99) {
                return (int) v;
            }
        }
        throw bad("부수는 1~99 사이 숫자로 적으세요.");
    }

    private static int baseRev(Integer v) {
        if (v == null || v < 1) {
            throw bad("화면이 본 판 번호(base_rev)가 필요합니다. 새로 고친 뒤 다시 시도하세요.");
        }
        return v;
    }

    /** 체크 값 — JSON true/false 만. 문자열 "true"·숫자 1·null 은 400. */
    private static boolean checked(Object raw) {
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        throw bad("체크 값(checked)은 true 또는 false 로 보내세요.");
    }

    // ── 응답 조립 ────────────────────────────────────────────────────────

    /** 목록·쓰기 응답이 같이 쓰는 한 덩이 — 항목 목록·집계·한도. 판정은 isReady 한 곳(집계 SQL 과 같은 규칙). */
    private static final class Snap {
        List<Map<String, Object>> items = new ArrayList<>();
        Map<Long, Map<String, Object>> byId = new HashMap<>();
        Map<String, Object> summary = new LinkedHashMap<>();
        Map<String, Object> limits = new LinkedHashMap<>();
    }

    /** 준비됨 판정 — 항목이 살아 있고 체크됨. PrepDocMapper.xml selectDocCounts/selectDocCount 의 REQ_READY 와 같은 식이다(한쪽만 바꾸지 않는다). */
    static boolean isReady(BidPrepDocItem it) {
        return it != null && it.getValidYn() == 1 && it.getCheckedYn() == 1;
    }

    private Snap snap(String bidCaseId) {
        Snap s = new Snap();
        List<BidPrepDocItem> items = docs.selectItems(bidCaseId);
        Map<String, String> reasonNames = null;   // 저장된 사유가 있을 때만 한 번 읽는다(꺼진 코드 포함)
        int reqTotal = 0, reqReady = 0, optTotal = 0, optReady = 0, naTotal = 0;
        for (int i = 0; i < items.size(); i++) {
            BidPrepDocItem it = items.get(i);
            boolean ready = isReady(it);
            String status = KIND_NA.equals(it.getKindCd()) ? "NA" : ready ? "READY" : KIND_REQ.equals(it.getKindCd()) ? "MISSING" : "EMPTY";
            if (KIND_REQ.equals(it.getKindCd())) {
                reqTotal++;
                if (ready) { reqReady++; }
            } else if (KIND_OPT.equals(it.getKindCd())) {
                optTotal++;
                if (ready) { optReady++; }
            } else {
                naTotal++;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("item_id", it.getItemId());
            m.put("position", i + 1);
            m.put("name", it.getDocName());
            m.put("kind_cd", it.getKindCd());
            String rc = it.getNaReasonCd();
            if (rc != null && reasonNames == null) {
                reasonNames = naReasonNames();
            }
            m.put("na_reason_cd", rc);                                        // NA 인데 null 이면 076 이전 항목 — 화면 '사유 미입력'
            m.put("na_reason_name", rc == null ? null : reasonNames.get(rc)); // 코드표에 없으면 null
            m.put("copies", it.getCopies());
            m.put("memo", it.getMemo());
            m.put("src_cd", it.getSrcCd());
            m.put("rev_no", it.getRevNo());
            m.put("status", status);
            m.put("checked", it.getCheckedYn() == 1);
            // 체크한 사람·시각은 싣지 않는다(사용자 11-29 밤) — DB CHECKED_*·이력 DOC_CHECK/UNCHECK·감사 SD_ITEM_CHECK 에만 남는다.
            s.items.add(m);
            s.byId.put(it.getItemId(), m);
        }
        s.summary.put("listed", items.size());
        s.summary.put("req_total", reqTotal);
        s.summary.put("req_ready", reqReady);
        s.summary.put("opt_total", optTotal);
        s.summary.put("opt_ready", optReady);
        s.summary.put("na_total", naTotal);
        s.summary.put("all_ready", reqTotal >= 1 && reqReady == reqTotal);
        s.limits.put("max_items", MAX_ITEMS);
        s.limits.put("items_left", Math.max(0, MAX_ITEMS - items.size()));
        return s;
    }

    /** 고르기 목록 [{code, name}] — 켜진 것만 SORT_NO 순. 형식([0-9A-Z_]{1,10})에 안 맞는 코드는 고르면 400 이라 뺀다(security 12-01). */
    private List<Map<String, Object>> naReasonChoices() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BankContractCode c : docs.selectCodes(NA_REASON_GROUP)) {
            if (c.getCode() == null || !NA_REASON_CODE.matcher(c.getCode()).matches()) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", c.getCode());
            m.put("name", c.getCodeName());
            out.add(m);
        }
        return out;
    }

    /** 코드 → 표시명(꺼진 코드 포함) — 꺼진 사유로 저장된 옛 항목도 이름이 보이게. */
    private Map<String, String> naReasonNames() {
        Map<String, String> out = new HashMap<>();
        for (BankContractCode c : docs.selectCodeNames(NA_REASON_GROUP)) {
            out.put(c.getCode(), c.getCodeName());
        }
        return out;
    }

    // ── 오류 ─────────────────────────────────────────────────────────────

    private static ApiException bad(String message) {
        return coded(400, "BAD_VALUE", message);
    }

    private static ApiException stateChanged() {
        return coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
    }

    private static ApiException stale(int currentRev) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", "STALE");
        d.put("message", "그사이 다른 담당자가 목록을 바꿨습니다. 새로 고친 뒤 다시 시도하세요.");
        d.put("rev_no", currentRev);
        return ApiException.withDetail(409, d);
    }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }
}
