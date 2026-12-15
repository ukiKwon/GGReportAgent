package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BankContractCode;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepAttach;
import com.kbstar.kgi.ggreport.web.domain.BidPrepDocImport;
import com.kbstar.kgi.ggreport.web.domain.BidPrepDocItem;
import com.kbstar.kgi.ggreport.web.domain.BidPrepDocSrc;
import com.kbstar.kgi.ggreport.web.domain.PrepDocCount;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepIn;
import com.kbstar.kgi.ggreport.web.mapper.PrepDocMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.NoticeText;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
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

    /** 준비 목록(미사용 제외) 한도 — 사용자가 보는 n/m 의 한도. 추가·가져오기·되돌리기 모두 이 한도를 지킨다. */
    static final int MAX_ITEMS = 50;
    /** 미사용까지 포함한 전체 행(VALID_YN=1) 하드캡(security 12-03) — 미사용 칸을 쌓아 한도를 피하는 일을 막는다. */
    static final int MAX_ROWS = 100;
    static final int MAX_LINES_CHARS = 8000;
    static final int NAME_MAX = 100;
    static final int MEMO_MAX = 100;
    static final int REASON_MAX = 200;
    static final int COPIES_TEXT_MAX = 100;   // 083 COPIES_TEXT
    static final int GROUP_MAX = 100;         // 083 GROUP_NAME
    static final String SRC_MANUAL = "MANUAL";
    static final String SRC_EXTRACT = "EXTRACT";   // 공고에서 가져옴(083)
    /** 저장 직전 개인정보 재검사 한도(security 12-01) — 건 잠금을 오래 잡지 않게. 넘기면 남은 글은 걸린 것으로 본다(fail-closed). */
    private static final long SCREEN_MS = 5_000L;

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
    private final PrepLeadLock leadLock;       // 12-11 ⑬ⓑ — [제안 준비완료] 결재 뒤 제출서류 쓰기 잠금
    private final ProposalAccess proposalAccess;   // 150 3단계 — 제안서 담당자의 제출서류 읽기 열람만

    /** 미리 읽은 후보의 상태·수(PrepSubmitImportService 가 등록 — 순환 의존을 피한다). 파일을 읽지 않는다. 반환 {status, count}. */
    private volatile java.util.function.BiFunction<String, Long, Object[]> candInfo;

    void candInfo(java.util.function.BiFunction<String, Long, Object[]> f) {
        this.candInfo = f;
    }

    public PrepSubmitDocService(PrepMapper mapper, PrepDocMapper docs, BidAssignmentService assignments,
                                PrepAttachService attach, PrepAudit audit, ProposalAccess proposalAccess, PrepLeadLock leadLock) {
        this.leadLock = leadLock;
        this.mapper = mapper;
        this.docs = docs;
        this.assignments = assignments;
        this.attach = attach;
        this.audit = audit;
        this.proposalAccess = proposalAccess;
    }

    /**
     * 제출서류 열람(읽기 전용) — 기존 규칙(attach.requireViewer) 또는 150 3단계 제안서 담당자(제출서류는 2 제안서 작성 구간). 없거나 못 보면 404.
     * 반환 null = 기존 영업 경로, 그 밖 = 제안서 담당자로 통과한 view_basis(PROPOSAL_ASSIGNEE · 12-14 끝난 건 같은 팀 PROPOSAL_HISTORY — BID_ASSIGNMENT 활성 담당에도 있는 사람은 기존 경로가 먼저다).
     * 쓰기 관문(guardWrite·lockWrite)은 이 판정을 쓰지 않는다 — 담당자 쓰기는 404.
     */
    private String requireDocViewer(SysUser me, String bidCaseId) {
        if (ProposalAccess.isProposalRole(me) && !assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.selectPrep(bidCaseId);
            if (p != null && proposalAccess.proposalAssignee(me, p)) {
                return "PROPOSAL_ASSIGNEE";
            }
            if (p != null && proposalAccess.historyAssignee(me, p)) {   // 12-14 — 같은 팀 옛 제안서 담당: 목록 읽기만(쓰기 관문은 이 판정을 쓰지 않는다)
                return "PROPOSAL_HISTORY";
            }
            if (p != null && proposalAccess.itLeadViewer(me, p)) {   // 12-15 — 전산팀장이 팀원의 진행 중 건: 목록 읽기만(import 는 null)
                return "PROPOSAL_TEAM";
            }
            throw ApiException.notFound("prep not found");
        }
        attach.requireViewer(me, bidCaseId);
        return null;
    }

    // ── 목록(읽기) ───────────────────────────────────────────────────────

    /** 목록 — 열람 규칙은 첨부 목록과 같다(담당자·자기 팀 영업팀장·영업부장, 그 밖은 404). 감사는 컨트롤러 run 이 응답 전에 남긴다. */
    @Transactional(readOnly = true)
    public Map<String, Object> list(SysUser me, String bidCaseId) {
        String via = requireDocViewer(me, bidCaseId);
        boolean viaProposal = via != null;
        BidPrep p = mapper.selectPrep(bidCaseId);
        boolean assignee = assignments.isActiveAssignee(bidCaseId, me.getEmpNo());
        boolean stateOk = p != null && PrepService.TASK_STATES.contains(p.getStateCd());
        Snap s = snap(bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("bid_case_id", bidCaseId);
        out.put("can_edit", assignee && stateOk);
        out.put("can_check", assignee && stateOk);   // 150 — 준비됨 체크는 영업 담당만(제안서 담당자는 읽기만)
        out.put("edit_block", !assignee ? "NOT_ASSIGNEE" : !stateOk ? "STATE" : null);
        out.put("items", s.items);
        out.put("unused_items", s.unused);   // 084 — 목록 아래 접힌 미사용 서류
        out.put("summary", s.summary);
        out.put("limits", s.limits);
        out.put("na_reasons", naReasonChoices());   // 고를 수 있는 해당 없음 사유(켜진 것만, SORT_NO 순)
        out.put("import", viaProposal ? null : importBlock(bidCaseId, assignee && stateOk));   // 공고에서 가져오기(083) — 열람 권한자 모두에게 보이고 auto_ready 는 can_edit 일 때만 true. 제안서 담당자에게는 공고 파일 안내를 내지 않는다
        if (viaProposal) {
            out.put("view_basis", via);   // 컨트롤러가 접근 이력에 via=proposal 을 남기는 근거
        }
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
        String copiesText = copiesText(in.getCopiesText());
        if (copiesText != null) {
            copies = null;   // 부수 원문이 있으면 정수 칸은 쓰지 않는다(둘이 어긋나지 않게)
        }
        String groupName = oneLine(BoardMaterialService.checkedText(in.getGroupName(), GROUP_MAX, "묶음", false), "묶음");
        String memo = memo(in.getMemo());
        String state = lockWrite(me, bidCaseId);
        List<BidPrepDocItem> cur = docs.selectItemsForUpdate(bidCaseId);
        requireRoom(cur, names.size());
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
            it.setCopiesText(copiesText);
            it.setGroupName(groupName);
            it.setMemo(memo);
            it.setNaReasonCd(naReason);
            it.setSrcCd(SRC_MANUAL);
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
        String copiesText = copiesText(in.getCopiesText());
        if (copiesText != null) {
            copies = null;   // 부수 원문이 있으면 정수 칸은 쓰지 않는다
        }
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
        requireNotUnused(target);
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
        if (!Objects.equals(copies, target.getCopies()) || !Objects.equals(copiesText, target.getCopiesText())) {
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
            if (docs.updateItem(bidCaseId, id, baseRev, name, kind, naReason, copies, copiesText, memo, targetSort, uncheck, me.getEmpNo(), verified, now) != 1) {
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

    // ── 미사용으로·준비 서류로 올리기(4) — 지우기 대신(사용자 12-01~02, 084) ───────────────

    /**
     * 미사용으로(unused=true)·준비 서류로 올리기(false) — 지우기 대신. base_rev 필수. 예전 /delete 끝점은 없앴다(DOC_DEL 이력은 그대로 남는다).
     * 순서: ①열람 404 ②활성 담당자 403 ③상태 409 → 번호 404 → 입력 400 → 건 잠금 → 항목 FOR UPDATE(없으면 404) → base_rev 409 STALE.
     * 값이 이미 그렇다면 쓰지 않고 성공 감사만(체크와 같은 규칙). 체크값(CHECKED_YN)·위치(SORT_NO)·묶음은 그대로 — 되돌리면 그대로 돌아온다.
     * 되돌릴 때 준비 목록 한도(50)를 넘으면 409 ITEM_LIMIT. 첨부·옛 짝 행(BID_PREP_DOC_LINK)은 건드리지 않는다.
     * 응답 {item, summary}.
     */
    @Transactional
    public Map<String, Object> setUnused(SysUser me, Actor actor, String bidCaseId, String itemIdRaw, PrepIn.DocDelete in,
                                         boolean unused, BoardUiIds.Ui ui) {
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
        if ((target.getUnusedYn() == 1) != unused) {
            if (!unused) {
                requireRoomActive(cur, 1);   // 되돌리면 준비 목록이 늘어난다 — 50개 한도
            }
            String now = Times.nowIso();
            int verified = BoardMaterialService.verified(actor);
            if (docs.updateUnused(bidCaseId, id, baseRev, unused ? 1 : 0, me.getEmpNo(), verified, now) != 1) {
                BidPrepDocItem again = docs.selectItem(bidCaseId, id);
                throw stale(again == null ? baseRev : again.getRevNo());
            }
            log(bidCaseId, unused ? "DOC_UNUSE" : "DOC_RESTORE", state, null, "#" + id + " " + target.getDocName(), me, verified, now);
        }
        audit.record(bidCaseId, unused ? "SD_ITEM_UNUSE" : "SD_ITEM_RESTORE", "OK", state, "SUBMIT", null, actor, ui);
        Snap s = snap(bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("item", s.byId.get(id));
        out.put("summary", s.summary);
        out.put("limits", s.limits);
        return out;
    }

    /** 미사용 서류는 고치거나 체크할 수 없다 — 먼저 '준비 서류로 올리기'. 409 UNUSED(문구에 서류 이름을 싣지 않는다). */
    private static void requireNotUnused(BidPrepDocItem it) {
        if (it.getUnusedYn() == 1) {
            throw coded(409, "UNUSED", "미사용 서류는 먼저 '준비 서류로 올리기'를 누르세요.");
        }
    }

    /** 준비 목록(미사용 제외) 개수. */
    static int activeCount(List<BidPrepDocItem> cur) {
        int n = 0;
        for (BidPrepDocItem it : cur) {
            if (it.getUnusedYn() == 0) {
                n++;
            }
        }
        return n;
    }

    /** 추가 add 개를 넣을 자리가 있는지 — 준비 목록 50(MAX_ITEMS)과 미사용 포함 전체 100(MAX_ROWS) 둘 다. 넘으면 409 ITEM_LIMIT. */
    private static void requireRoom(List<BidPrepDocItem> cur, int add) {
        int active = activeCount(cur);
        if (active + add > MAX_ITEMS || cur.size() + add > MAX_ROWS) {
            throw itemLimit(cur, active);
        }
    }

    /** 되돌리기용 — 전체 행 수는 그대로이므로 준비 목록 한도만 본다. */
    private static void requireRoomActive(List<BidPrepDocItem> cur, int add) {
        int active = activeCount(cur);
        if (active + add > MAX_ITEMS) {
            throw itemLimit(cur, active);
        }
    }

    private static ApiException itemLimit(List<BidPrepDocItem> cur, int active) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", "ITEM_LIMIT");
        d.put("message", "제출서류는 한 건에 " + MAX_ITEMS + "개까지 적을 수 있습니다(미사용 서류를 합쳐 " + MAX_ROWS + "개까지).");
        d.put("max", MAX_ITEMS);
        d.put("current", active);
        d.put("can_add", Math.max(0, Math.min(MAX_ITEMS - active, MAX_ROWS - cur.size())));
        return ApiException.withDetail(409, d);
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
        requireNotUnused(target);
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

    // ── 공고에서 가져오기(083, NEXT 133 2차) ──────────────────────────────

    /**
     * 후보 목록 지문 — 첨부 번호 + 서류 위치별 key·dropped 의 SHA-256 앞 16자리(16진수). 후보 보기와 반영이 같은 번호를 보는지 확인하는 일관성 표지다 —
     * 비밀값이 아니고 누구나 다시 계산할 수 있다. 위변조를 막는 것은 서버가 자기가 읽은 결과에서 이름을 꺼내는 것이다.
     */
    static String listKey(Long attachId, SubmitDocRules.Parsed p) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            md.update(String.valueOf(attachId).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            for (SubmitDocRules.Doc d : p.docs) {
                md.update((byte) 0);
                md.update(SubmitDocRules.key(d.group, d.name).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                md.update((byte) (d.dropped ? 1 : 0));
            }
            byte[] h = md.digest();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 결재 잠금(제안 준비완료 확인 결재) 중이면 409 LEAD_LOCKED — 후보 보기도 같은 규칙(권한 판정 뒤). 읽기 전용이 아닌 짧은 트랜잭션(건 행 잠금 읽기). */
    @Transactional
    public void requireNotLeadLocked(String bidCaseId) {
        leadLock.require(bidCaseId);
    }

    /**
     * 후보 보기 응답(저장 없음). <b>권한 검사가 없다 — 부르는 쪽(PrepSubmitImportService.candidates)이 guardWrite 를 먼저 해야 한다</b>(security C4, 그래서 package-private).
     * 후보 단계에서도 SubmitDocRules.screen 을 거친다 — 걸린 서류는 빼고 수만(skipped_pii), PII 안내는 뺀다. 같은 이름 판정은 key(같은 묶음 안): LIVE(준비 목록) 가 UNUSED(미사용) 보다 먼저.
     * status: READY · READING · NONE · FAILED(PrepSubmitImportService.ST_*). READING 이면 oc 는 비어 있다.
     */
    @Transactional(readOnly = true)
    Map<String, Object> candidateView(String bidCaseId, PrepSubmitImportService.Outcome oc, String status) {
        List<BidPrepDocItem> cur = docs.selectItems(bidCaseId);
        Map<String, BidPrepDocItem> have = new HashMap<>();
        for (BidPrepDocItem it : cur) {
            String k = SubmitDocRules.key(it.getGroupName(), it.getDocName());
            BidPrepDocItem o = have.get(k);
            if (o == null || (o.getUnusedYn() == 1 && it.getUnusedYn() == 0)) {
                have.put(k, it);
            }
        }
        boolean ok = PrepSubmitImportService.OK.equals(oc.result) && oc.parsed != null;
        SubmitDocRules.Screened sc = ok ? SubmitDocRules.screen(oc.parsed, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(SCREEN_MS)) : null;
        List<Map<String, Object>> cands = new ArrayList<>();
        List<Map<String, Object>> notes = new ArrayList<>();
        if (sc != null) {
            Map<SubmitDocRules.Doc, Integer> pos = new IdentityHashMap<>();
            for (int i = 0; i < oc.parsed.docs.size(); i++) {
                pos.put(oc.parsed.docs.get(i), i);
            }
            for (SubmitDocRules.Doc d : sc.docs) {
                BidPrepDocItem ex = have.get(SubmitDocRules.key(d.group, d.name));
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("cand_no", pos.get(d));
                m.put("group_name", d.group);
                m.put("doc_name", d.name);
                m.put("copies_text", d.copies);
                m.put("memo", d.memo);
                m.put("form_note", d.form);
                m.put("src_page", d.page > 0 ? d.page : null);
                m.put("src_line", d.line);
                m.put("src_note", NoticeText.cut(d.raw == null ? "" : d.raw, NoticeText.MAX_LINE));
                m.put("exists", ex == null ? "NONE" : ex.getUnusedYn() == 1 ? "UNUSED" : "LIVE");
                m.put("exists_item_id", ex == null ? null : ex.getItemId());
                cands.add(m);
            }
            for (SubmitDocRules.Note n : sc.notes) {
                if (SubmitDocRules.PII.equals(n.kind) || n.text == null) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("kind", n.kind);
                m.put("text", NoticeText.cut(n.text, 300));
                notes.add(m);
            }
        }
        BidPrepDocImport last = docs.selectLastRun(bidCaseId);
        int active = activeCount(cur);
        Map<String, Object> lim = new LinkedHashMap<>();
        lim.put("max_items", MAX_ITEMS);
        lim.put("items_left", Math.max(0, MAX_ITEMS - active));
        lim.put("max_rows", MAX_ROWS);
        lim.put("rows_left", Math.max(0, MAX_ROWS - cur.size()));
        lim.put("can_add", Math.max(0, Math.min(MAX_ITEMS - active, MAX_ROWS - cur.size())));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", status);
        out.put("base_run_id", last == null ? 0 : last.getRunId());
        out.put("attach_id", oc.attachId);
        out.put("source_name", sourceName(bidCaseId, oc.attachId));
        out.put("list_key", ok ? listKey(oc.attachId, oc.parsed) : null);
        out.put("result", oc.result);
        out.put("tried", oc.tried);
        out.put("candidates", cands);
        out.put("skipped_pii", sc == null ? 0 : sc.piiSkipped);
        out.put("skipped_same_in_file", ok ? oc.parsed.dupInFile : 0);
        out.put("limits", lim);
        out.put("notes", notes);
        return out;
    }

    /** 공고 파일의 보일 이름(importBlock 의 source_files 와 같은 safeName). 없으면 null. */
    private String sourceName(String bidCaseId, Long attachId) {
        if (attachId == null) {
            return null;
        }
        for (BidPrepAttach a : mapper.selectAttachList(bidCaseId)) {
            if (attachId.equals(a.getAttachId())) {
                return AttachNoticeBasisSource.safeName(a.getOrigName());
            }
        }
        return null;
    }

    /**
     * 가져오기 저장(같은 트랜잭션: 항목·기록·원문 줄·이력·감사). 첫 문장이 건 잠금 — 그 뒤 읽기는 최신(security C8).
     * base_run_id 가 지금 마지막 가져오기 번호와 다르면 409 STALE_IMPORT(두 사람이 동시에 눌러도 한 번만 들어간다).
     * AUTO(12-12 이후)는 아무것도 읽지도 넣지도 않는다 — 감사 OK 한 줄만(옛 화면 호환). SELECTED 는 후보 보기가 준 (attach_id·list_key·cand_no)만 받고,
     * 읽은 결과의 첨부 번호·list_key 가 다르거나 공고가 그 사이 무효가 됐으면 409 STALE_IMPORT, 번호가 범위 밖이거나 파일 안 중복으로 버려진 것이면 400.
     * <b>저장 직전 개인정보 재검사(security 12-01, fail-closed)</b>: 저장할 글 전부를 SubmitDocRules.screen 으로 다시 본다 — 서류 칸에서 걸리면 그 서류는 넣지 않고(skipped_pii),
     * 원문 줄·안내에서 걸리면 글을 NULL 로 두고 역할을 PII 로 바꾼다.
     * 같은 이름(SubmitDocRules.key — 같은 묶음 안) 은 건너뛴다(미사용 서류도 '이미 있음', 되살리지 않는다). 이름을 뺀 반영 수가 준비 목록 50개(미사용 제외)·미사용 포함 100개를 넘으면
     * 아무것도 쓰지 않고 409 ITEM_LIMIT(G1). 기본 구분 REQ. 원문 줄(L)은 넣은 서류가 있을 때만 쓴다(안내 N 은 늘 쓴다).
     */
    @Transactional
    public Map<String, Object> applyImport(SysUser me, Actor actor, String bidCaseId, String trigger, long baseRun, Long noticeMax,
                                           PrepSubmitImportService.Outcome oc, PrepSubmitImportService.Selection sel, BoardUiIds.Ui ui) {
        String state = lockWrite(me, bidCaseId);
        List<BidPrepDocImport> runs = docs.selectRunsForUpdate(bidCaseId);   // RUN_ID 내림차순
        long lastRun = runs.isEmpty() ? 0 : runs.get(0).getRunId();
        if (lastRun != baseRun) {
            throw staleImport(lastRun);
        }
        if (PrepSubmitImportService.AUTO.equals(trigger)) {   // A2 — 쓰기 없음, 감사만
            audit.record(bidCaseId, "SD_IMPORT", "OK", state, "SUBMIT", null, actor, ui);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ran", false);
            out.put("import", importBlock(bidCaseId, true));
            return out;
        }
        List<BidPrepDocItem> cur = docs.selectItemsForUpdate(bidCaseId);
        // 읽은 결과가 후보 보기 때와 같은 것인지 — 아니면 409(번호가 다른 서류를 가리킬 수 없다)
        if (!PrepSubmitImportService.OK.equals(oc.result) || oc.parsed == null || oc.attachId == null
                || oc.attachId.longValue() != sel.attachId || !stillNotice(bidCaseId, oc.attachId)
                || !sel.listKey.equals(listKey(oc.attachId, oc.parsed))) {
            throw staleImport(lastRun);
        }
        String now = Times.nowIso();
        int verified = BoardMaterialService.verified(actor);
        SubmitDocRules.Screened sc = SubmitDocRules.screen(oc.parsed, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(SCREEN_MS));
        Map<SubmitDocRules.Doc, Integer> pos = new IdentityHashMap<>();
        for (int i = 0; i < oc.parsed.docs.size(); i++) {
            pos.put(oc.parsed.docs.get(i), i);
        }
        Map<Integer, SubmitDocRules.Doc> passed = new HashMap<>();
        for (SubmitDocRules.Doc d : sc.docs) {
            passed.put(pos.get(d), d);
        }
        Set<String> have = new HashSet<>();
        for (BidPrepDocItem it : cur) {
            have.add(SubmitDocRules.key(it.getGroupName(), it.getDocName()));
        }
        List<SubmitDocRules.Doc> add = new ArrayList<>();
        int same = 0, piiSkipped = 0;
        for (Integer no : sel.nos) {
            if (no >= oc.parsed.docs.size() || oc.parsed.docs.get(no).dropped) {
                throw bad("반영할 서류를 다시 고른 뒤 눌러 주세요.");   // 400 — 값을 싣지 않는다
            }
            SubmitDocRules.Doc d = passed.get(no);
            if (d == null) {   // 후보 보기 뒤 재검사에 걸림 — 넣지 않는다
                piiSkipped++;
                continue;
            }
            if (!have.add(SubmitDocRules.key(d.group, d.name))) {   // 이미 있음·미사용에 있음
                same++;
                continue;
            }
            add.add(d);
        }
        requireRoom(cur, add.size());   // G1 — 넘으면 409 ITEM_LIMIT, 아직 아무것도 쓰지 않았다
        int limit = 0;
        boolean skipLines = add.isEmpty();
        BidPrepDocImport run = new BidPrepDocImport();
        run.setBidCaseId(bidCaseId);
        run.setTriggerCd(trigger);
        run.setResultCd(oc.result);
        run.setAttachId(oc.attachId);
        run.setNoticeMaxId(noticeMax);
        run.setFilesTried(oc.tried);
        run.setAddedCnt(add.size());
        run.setSkipSameCnt(same);
        run.setSkipLimitCnt(limit);
        run.setNoteCnt(sc == null ? 0 : sc.liveNotes());
        run.setRunBy(me.getEmpNo());
        run.setRunAt(now);
        run.setRunVerified(verified);
        docs.insertRun(run);
        Map<SubmitDocRules.Doc, Long> ids = new IdentityHashMap<>();
        int sort = cur.size();
        for (SubmitDocRules.Doc d : add) {
            BidPrepDocItem it = new BidPrepDocItem();
            it.setBidCaseId(bidCaseId);
            it.setSortNo(++sort);
            it.setDocName(d.name);
            it.setKindCd(KIND_REQ);
            it.setCopiesText(d.copies);
            it.setMemo(d.memo);
            it.setFormNote(d.form);
            it.setGroupName(d.group);
            it.setSrcCd(SRC_EXTRACT);
            it.setSrcNote(d.raw);
            it.setSrcAttachId(oc.attachId);
            it.setSrcPage(d.page > 0 ? d.page : null);
            it.setSrcLine(d.line);
            it.setSrcRunId(run.getRunId());
            it.setCreatedBy(me.getEmpNo());
            it.setCreatedAt(now);
            it.setCreatedVerified(verified);
            docs.insertItem(it);
            ids.put(d, it.getItemId());
            log(bidCaseId, "DOC_ADD", state, oc.attachId, "#" + it.getItemId() + " " + d.name + " (공고에서 가져옴)", me, verified, now);
        }
        if (sc != null) {
            saveSource(run.getRunId(), sc, ids, !skipLines);
        }
        log(bidCaseId, "DOC_IMPORT", state, oc.attachId, "가져오기 #" + run.getRunId() + " " + oc.result + ", 넣음 " + add.size()
                + ", 같은 이름 " + same + (limit > 0 ? ", 한도 " + limit : "") + (piiSkipped > 0 ? ", 개인정보 의심 " + piiSkipped : ""), me, verified, now);
        audit.record(bidCaseId, "SD_IMPORT", "OK", state, "SUBMIT", oc.attachId, actor, ui);   // 같은 트랜잭션(C6)
        Snap s = snap(bidCaseId);
        List<Map<String, Object>> added = new ArrayList<>();
        for (SubmitDocRules.Doc d : add) {
            added.add(s.byId.get(ids.get(d)));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ran", true);
        out.put("added", added);
        out.put("skipped_same", same);        // 이미 목록·미사용에 있어 넣지 않은 수
        out.put("skipped_pii", piiSkipped);   // 개인정보로 보여 넣지 않은 서류 수(이름·값은 싣지 않는다)
        out.put("summary", s.summary);
        out.put("limits", s.limits);
        out.put("import", importBlock(bidCaseId, true));
        return out;
    }

    /**
     * 원문 줄(L)·안내(N) 저장(선택지 R2, security 권장). screen 을 지난 목록만 받는다 — 걸린 줄은 text 가 NULL·역할 PII. withLines=false 면 N 만.
     * 글을 한 번 더 PII 로 걸러 쓰지 않아도 되도록 text 는 이미 걸러져 있고, 여기서는 길이만 자른다.
     */
    private void saveSource(long runId, SubmitDocRules.Screened sc, Map<SubmitDocRules.Doc, Long> ids, boolean withLines) {
        int seq = 0;
        if (withLines) {
            for (SubmitDocRules.Src s : sc.src) {
                Long item = null;
                for (SubmitDocRules.Doc d : s.docs) {
                    if (ids.containsKey(d)) {
                        item = ids.get(d);
                        break;
                    }
                }
                String text = SubmitDocRules.PII.equals(s.role) || s.text == null ? null : NoticeText.cut(s.text, NoticeText.MAX_LINE);
                docs.insertSrc(runId, ++seq, "L", s.line, s.page > 0 ? s.page : null, s.role, text, item);
            }
        }
        for (SubmitDocRules.Note n : sc.notes) {
            String text = SubmitDocRules.PII.equals(n.kind) || n.text == null ? null : NoticeText.cut(n.text, 300);
            docs.insertSrc(runId, ++seq, "N", n.line, null, n.kind, text, null);
        }
    }

    private boolean stillNotice(String bidCaseId, Long attachId) {
        for (BidPrepAttach a : mapper.selectAttachList(bidCaseId)) {
            if (attachId.equals(a.getAttachId())) {
                return a.getValidYn() == 1 && PrepSubmitImportService.NOTICE.equals(a.getTaskCd());
            }
        }
        return false;
    }

    /**
     * 원문 줄(L) 읽기(R2) — 열람 규칙은 목록과 같다(그 밖 404). 번호가 숫자가 아니거나 그 건의 회가 아니거나 줄이 없으면 404.
     * 응답 {lines:[{seq, line_no, page, role, text, item_id}]} — 개인정보로 보인 줄은 text=null. 읽기 감사는 컨트롤러 run 이 응답 전에 남긴다.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> sourceLines(SysUser me, String bidCaseId, String runIdRaw) {
        attach.requireViewer(me, bidCaseId);
        Long runId = PrepAttachService.parseId(runIdRaw);
        List<BidPrepDocSrc> rows = runId == null ? Collections.<BidPrepDocSrc>emptyList() : docs.selectSrcLines(bidCaseId, runId);
        if (rows.isEmpty()) {
            throw ApiException.notFound("import lines not found");
        }
        List<Map<String, Object>> lines = new ArrayList<>();
        for (BidPrepDocSrc r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("seq", r.getSeqNo());
            m.put("line_no", r.getSrcLine());
            m.put("page", r.getSrcPage());
            m.put("role", r.getRoleCd());
            m.put("text", r.getLineText());
            m.put("item_id", r.getItemId());
            lines.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("run_id", runId);
        out.put("lines", lines);
        return out;
    }

    /**
     * 목록·가져오기 응답의 import 블록 — base_run_id(마지막 가져오기 번호, 없으면 0), last_run, notice_count, new_notice, auto_ready(can_edit 일 때만), reason_now,
     * notes(가장 최근 OK 가져오기의 안내·주의 문구), source_files({attach_id → 보일 이름}). 누가 눌렀는지(run_by)는 싣지 않는다(이력·감사에만).
     */
    Map<String, Object> importBlock(String bidCaseId, boolean canEdit) {
        List<BidPrepAttach> notices = PrepSubmitImportService.noticeCandidates(mapper.selectAttachList(bidCaseId));
        Long noticeMax = notices.isEmpty() ? null : notices.get(0).getAttachId();
        BidPrepDocImport last = docs.selectLastRun(bidCaseId);
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("base_run_id", last == null ? 0 : last.getRunId());
        if (last == null) {
            b.put("last_run", null);
        } else {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("run_id", last.getRunId());
            r.put("run_at", last.getRunAt());
            r.put("trigger", last.getTriggerCd());
            r.put("result", last.getResultCd());
            r.put("attach_id", last.getAttachId());
            r.put("added", last.getAddedCnt());
            r.put("skipped_same", last.getSkipSameCnt());
            r.put("skipped_limit", last.getSkipLimitCnt());
            b.put("last_run", r);
        }
        b.put("notice_count", notices.size());
        long seen = last == null || last.getNoticeMaxId() == null ? 0 : last.getNoticeMaxId();
        b.put("new_notice", last != null && noticeMax != null && noticeMax > seen);
        b.put("auto_ready", false);   // 12-12 자동 가져오기 중단 — 옛 화면용으로 키만 남긴다(다음 배포에서 삭제)
        java.util.function.BiFunction<String, Long, Object[]> ci = candInfo;
        Object[] info = ci == null ? null : ci.apply(bidCaseId, noticeMax);
        b.put("cand_status", info == null ? PrepSubmitImportService.ST_NONE : info[0]);   // 미리 읽은 후보의 상태(파일을 읽지 않는다) — READY·READING·NONE·FAILED
        b.put("cand_count", info == null ? 0 : info[1]);                                   // 후보 수(개인정보 재검사를 지난 것)
        String lockReason = canEdit ? leadLock.reasonOfView(bidCaseId) : null;
        b.put("can_import", canEdit && noticeMax != null && lockReason == null);   // 후보 보기·반영을 시작할 수 있나(결재 잠금 중이면 false)
        b.put("block_reason", lockReason == null ? null : PrepLeadLock.CODE);        // 'LEAD_LOCKED' | null — 화면이 못 하는 이유를 구분
        b.put("lock_reason", lockReason);                                            // CHECK_PENDING·CHECKED·REOPEN_PENDING | null
        b.put("reason_now", noticeMax == null ? PrepSubmitImportService.NO_NOTICE : null);
        List<Map<String, Object>> notes = new ArrayList<>();
        for (BidPrepDocSrc n : docs.selectLatestOkNotes(bidCaseId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", n.getRoleCd());
            m.put("text", n.getLineText());
            notes.add(m);
        }
        b.put("notes", notes);
        Map<String, String> files = new LinkedHashMap<>();
        for (BidPrepAttach a : mapper.selectAttachList(bidCaseId)) {
            if (PrepSubmitImportService.NOTICE.equals(a.getTaskCd())) {
                files.put(String.valueOf(a.getAttachId()), AttachNoticeBasisSource.safeName(a.getOrigName()));
            }
        }
        b.put("source_files", files);
        return b;
    }

    private static ApiException staleImport(long currentRun) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", "STALE_IMPORT");
        d.put("message", "그사이 다른 담당자가 공고에서 가져왔거나 공고 파일이 바뀌었습니다. 새로 고친 뒤 확인하세요.");
        d.put("base_run_id", currentRun);
        return ApiException.withDetail(409, d);
    }

    // ── 공통 ─────────────────────────────────────────────────────────────

    /** 쓰기 앞단(잠금 전) — ①열람 404 ②활성 담당자 403 ③상태 409 (security C3). 다음은 항목·첨부 404. */
    public void guardWrite(SysUser me, String bidCaseId) {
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
        leadLock.require(bidCaseId);   // 12-11 ⑬ⓑ — 담당(403) 판정 뒤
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

    /** 부수 원문 — 100자, 한 줄, 개인정보 422(checkedText). 비면 null. */
    private static String copiesText(String raw) {
        return oneLine(BoardMaterialService.checkedText(raw, COPIES_TEXT_MAX, "부수", false), "부수");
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
        List<Map<String, Object>> unused = new ArrayList<>();   // 084 — 미사용 서류(집계·items 에서 뺀 것)
        Map<String, Object> summary = new LinkedHashMap<>();
        Map<String, Object> limits = new LinkedHashMap<>();
    }

    /** 준비됨 판정 — 항목이 살아 있고 미사용이 아니고 체크됨. PrepDocMapper.xml selectDocCounts/selectDocCount 의 REQ_READY 와 같은 식이다(한쪽만 바꾸지 않는다). */
    static boolean isReady(BidPrepDocItem it) {
        return it != null && it.getValidYn() == 1 && it.getUnusedYn() == 0 && it.getCheckedYn() == 1;
    }

    private Snap snap(String bidCaseId) {
        Snap s = new Snap();
        List<BidPrepDocItem> items = docs.selectItems(bidCaseId);
        Map<String, String> reasonNames = null;   // 저장된 사유가 있을 때만 한 번 읽는다(꺼진 코드 포함)
        int reqTotal = 0, reqReady = 0, optTotal = 0, optReady = 0, naTotal = 0;
        for (int i = 0; i < items.size(); i++) {
            BidPrepDocItem it = items.get(i);
            boolean ready = isReady(it);
            boolean isUnused = it.getUnusedYn() == 1;
            String status = KIND_NA.equals(it.getKindCd()) ? "NA" : ready ? "READY" : KIND_REQ.equals(it.getKindCd()) ? "MISSING" : "EMPTY";
            if (isUnused) {
                // 미사용은 n/m·구분별 수에서 뺀다(084). 체크값은 그대로 두고 보이기만 한다.
            } else if (KIND_REQ.equals(it.getKindCd())) {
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
            m.put("copies_text", it.getCopiesText() != null ? it.getCopiesText() : it.getCopies() == null ? null : it.getCopies() + "부");
            m.put("form_note", it.getFormNote());
            m.put("group_name", it.getGroupName());
            m.put("memo", it.getMemo());
            m.put("src_cd", it.getSrcCd());
            m.put("src_attach_id", it.getSrcAttachId());
            m.put("src_page", it.getSrcPage());
            m.put("src_line", it.getSrcLine());
            m.put("src_run_id", it.getSrcRunId());
            m.put("rev_no", it.getRevNo());
            m.put("status", status);
            m.put("checked", it.getCheckedYn() == 1);
            m.put("unused", isUnused);
            // 12-12 — 시스템 일괄 정리(103)로 옮겼으면 true(미사용이면서 UNUSED_BY NULL). 사람 이름·사번은 싣지 않는다(사용자 11-29 결정 유지)
            m.put("unused_by_system", isUnused && it.getUnusedBy() == null);
            // 체크한 사람·시각은 싣지 않는다(사용자 11-29 밤) — DB CHECKED_*·이력 DOC_CHECK/UNCHECK·감사 SD_ITEM_CHECK 에만 남는다. 미사용 처리한 사람·시각도 같다(UNUSED_*·이력·감사).
            if (isUnused) {
                s.unused.add(m);   // position 은 미사용을 포함한 번호 그대로(고정)
            } else {
                s.items.add(m);
            }
            s.byId.put(it.getItemId(), m);
        }
        s.summary.put("listed", s.items.size());
        s.summary.put("unused_total", s.unused.size());
        s.summary.put("req_total", reqTotal);
        s.summary.put("req_ready", reqReady);
        s.summary.put("opt_total", optTotal);
        s.summary.put("opt_ready", optReady);
        s.summary.put("na_total", naTotal);
        s.summary.put("all_ready", reqTotal >= 1 && reqReady == reqTotal);
        s.limits.put("max_items", MAX_ITEMS);
        s.limits.put("items_left", Math.max(0, MAX_ITEMS - s.items.size()));   // 준비 목록(미사용 제외) 기준
        s.limits.put("max_rows", MAX_ROWS);                                     // 미사용 포함 전체 행 하드캡
        s.limits.put("rows_left", Math.max(0, MAX_ROWS - items.size()));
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

    static ApiException bad(String message) {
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
