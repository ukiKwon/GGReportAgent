package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepAttach;
import com.kbstar.kgi.ggreport.web.domain.BidPrepDocItem;
import com.kbstar.kgi.ggreport.web.domain.BidPrepDocLink;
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
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 기관 상세 11단계 '제출서류'(NEXT 133 1차) — 담당 영업이 입찰 건마다 서류 목록을 직접 적고(항목 BID_PREP_DOC_ITEM), 파일을 서류에 붙인다(짝 BID_PREP_DOC_LINK, 파일은 BID_PREP_ATTACH).
 *
 * <p>규칙(사용자 결정 11-27): 분모(m)는 필수 서류만, 숫자 n/m 은 자동으로 세지만 11단계 완료 체크는 담당 영업이 손으로 한다(이 서비스는 체크를 바꾸지 않는다 — 현황 표 손 체크).
 * 파일이 1개 이상(살아 있는 SUBMIT·T4 첨부)이면 그 서류는 '준비됨'. 부수는 참고 칸. 주민번호 등은 기존 첨부 올리기가 차단한다(파일), 이름·비고는 checkedText 가 422.
 * 파일 종류는 새 코드 SUBMIT — T4 와 섞이면 선정 평가표 후보(NOTICE·T4 최근 5개)가 밀리기 때문이다.
 *
 * <p>권한(security 11-29 C3): 열람 = 활성 담당자·자기 팀 영업팀장·영업부장(그 밖은 404). 쓰기 = 활성 담당자만 — 검사 순서는 ①열람(404) ②활성 담당자(403) ③상태(409) ④항목·첨부(404).
 * 같은 건의 모든 쓰기는 BID_PREP 행 FOR UPDATE 로 줄을 세우고(첨부 올리기·삭제와 같은 잠금), 그 뒤 읽기는 잠금 읽기·flushCache 읽기만 쓴다(C8).
 * 성공 감사 줄(BID_PREP_ACT)은 이 서비스가 같은 트랜잭션에서 쓴다(C6 — 감사가 실패하면 쓰기 전체가 되돌아가 500). 이력(BID_PREP_LOG)은 항목 번호 칸이 없어 REASON 에 싣는다.
 * 행을 지우지 않는다 — 삭제·짝 풀기는 VALID_YN=0. 오류 문구에 서류 이름·파일 이름·값을 싣지 않는다.
 * ⚠️ 사번은 X-Emp-No 자기신고일 수 있다 — 담당자 검사는 업무 규칙이지 사칭 방지가 아니다(*_VERIFIED 가 사실만 적는다).
 */
@Service
public class PrepSubmitDocService {

    static final int MAX_ITEMS = 50;
    static final int MAX_LINES_CHARS = 8000;
    static final int NAME_MAX = 100;
    static final int MEMO_MAX = 100;
    static final int MAX_LINK_IDS = 50;
    static final int REASON_MAX = 200;

    static final String KIND_REQ = "REQ";
    static final String KIND_OPT = "OPT";
    static final String KIND_NA = "NA";
    private static final Set<String> KINDS = Collections.unmodifiableSet(new LinkedHashSet<String>(Arrays.asList(KIND_REQ, KIND_OPT, KIND_NA)));
    /** 서류에 짝지을 수 있는 첨부 종류 — 제출서류 전용 SUBMIT 과, 이미 올려 둔 T4(RFP 붙임서류). */
    private static final Set<String> LINKABLE = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(PrepAttachService.KIND_SUBMIT, "T4")));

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
    private final PrepAttachService attach;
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
        Snap s = snap(me, bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("bid_case_id", bidCaseId);
        out.put("can_edit", assignee && stateOk);
        out.put("edit_block", !assignee ? "NOT_ASSIGNEE" : !stateOk ? "STATE" : null);
        out.put("items", s.items);
        out.put("unlinked_files", s.unlinked);
        out.put("summary", s.summary);
        out.put("limits", s.limits);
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
            it.setSrcCd("MANUAL");
            it.setCreatedBy(me.getEmpNo());
            it.setCreatedAt(now);
            it.setCreatedVerified(verified);
            docs.insertItem(it);
            ids.add(it.getItemId());
            log(bidCaseId, "DOC_ADD", state, null, "#" + it.getItemId() + " " + name, me, verified, now);
        }
        audit.record(bidCaseId, "SD_ITEM_ADD", "OK", state, "SUBMIT", null, actor, ui);   // 같은 트랜잭션 — 실패하면 추가 전체가 되돌아간다(C6)
        Snap s = snap(me, bidCaseId);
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
            if (docs.updateItem(bidCaseId, id, baseRev, name, kind, copies, memo, targetSort, me.getEmpNo(), verified, now) != 1) {
                BidPrepDocItem again = docs.selectItem(bidCaseId, id);
                throw stale(again == null ? baseRev : again.getRevNo());
            }
            String reason = "#" + id + " 바뀐 칸: " + String.join("·", changed)
                    + (changed.contains("이름") ? ", 이름: " + target.getDocName() + "→" + name : "");
            log(bidCaseId, "DOC_EDIT", state, null, reason, me, verified, now);
        }
        audit.record(bidCaseId, "SD_ITEM_EDIT", "OK", state, "SUBMIT", null, actor, ui);
        Snap s = snap(me, bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("item", s.byId.get(id));
        out.put("summary", s.summary);
        return out;
    }

    // ── 삭제(4) ──────────────────────────────────────────────────────────

    /**
     * 삭제(논리) — base_rev 필수. 그 서류의 짝은 모두 풀리고, 그 서류에만 붙은 '내가 올린 SUBMIT 파일'은 함께 삭제(무효 처리)된다.
     * 남이 올린 파일·T4·다른 서류에도 쓰인 파일·확정본은 짝만 풀린다(security C1, 팀장 예외 없음 — 판정은 PrepAttachService.voidAsPartOfItemDelete 가 스스로 한다).
     * 남은 항목은 1..N 으로 다시 매긴다. 응답 voided_files = 함께 삭제한 수, unlinked_files = 짝만 풀려 남은 수.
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
        int voided = 0;
        int kept = 0;
        for (BidPrepDocLink l : docs.selectLinksForUpdate(bidCaseId)) {
            if (!id.equals(l.getItemId())) {
                continue;
            }
            BidPrepAttach a = mapper.selectAttach(bidCaseId, l.getAttachId());
            boolean alive = a != null && a.getValidYn() == 1;
            if (docs.unlink(bidCaseId, l.getLinkId(), me.getEmpNo(), now) != 1) {
                throw stateChanged();
            }
            if (!alive) {
                continue;   // 이미 삭제한 파일 — 센 적 없다
            }
            if (attach.voidAsPartOfItemDelete(me, actor, bidCaseId, l.getAttachId(), id, state)) {
                voided++;
            } else {
                kept++;
            }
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
        Snap s = snap(me, bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("item_id", id);
        out.put("voided_files", voided);
        out.put("unlinked_files", kept);
        out.put("summary", s.summary);
        return out;
    }

    // ── 서류별 올리기(5) ─────────────────────────────────────────────────

    /**
     * 서류별 올리기 — 기존 {@link PrepAttachService#upload}(task SUBMIT)로 파일을 올리고 같은 트랜잭션에서 그 항목에 짝지은다.
     * 순서(C3·C8): 열람 404 → 활성 담당자 403 → 상태 409 → 항목 404(일반 읽기, 잠그지 않는다) → upload(안에서 건 잠금) → 돌아온 뒤 항목을 FOR UPDATE 로 다시 읽어
     * 그 사이 삭제됐으면 409 ITEM_GONE(트랜잭션이 되돌아가 디스크 파일도 지워진다) → 짝·이력·성공 감사 SD_UPLOAD(첨부 번호 포함).
     */
    @Transactional
    public Map<String, Object> uploadToItem(SysUser me, Actor actor, String bidCaseId, String itemIdRaw, MultipartFile file, BoardUiIds.Ui ui) {
        guardWrite(me, bidCaseId);
        Long id = PrepAttachService.parseId(itemIdRaw);
        BidPrepDocItem pre = id == null ? null : docs.selectItem(bidCaseId, id);
        if (pre == null || pre.getValidYn() != 1) {
            throw ApiException.notFound("item not found");
        }
        Map<String, Object> m = attach.upload(me, actor, bidCaseId, PrepAttachService.KIND_SUBMIT, file);   // 이 안에서 건 행을 잠근다
        BidPrepDocItem cur = docs.selectItemForUpdate(bidCaseId, id);
        if (cur == null) {
            throw coded(409, "ITEM_GONE", "올리는 사이 그 서류가 삭제되었습니다. 목록을 새로 고친 뒤 다시 시도하세요.");
        }
        Long attachId = (Long) m.get("attach_id");
        String state = mapper.selectStateForUpdate(bidCaseId);   // 이미 잡은 잠금 — 이력에 쓸 지금 상태
        String now = Times.nowIso();
        int verified = BoardMaterialService.verified(actor);
        BidPrepDocLink l = newLink(bidCaseId, id, attachId, me, verified, now);
        docs.insertLink(l);
        log(bidCaseId, "DOC_LINK", state, attachId, "#" + id, me, verified, now);
        audit.record(bidCaseId, "SD_UPLOAD", "OK", state, "SUBMIT", attachId, actor, ui);
        Snap s = snap(me, bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>(m);
        out.put("item_id", id);
        out.put("link_id", l.getLinkId());
        out.put("item", s.byId.get(id));
        out.put("summary", s.summary);
        return out;
    }

    // ── 한 파일의 서류 짝 바꾸기(6) ─────────────────────────────────────

    /**
     * 한 파일이 붙을 서류 목록을 통째로 바꾼다(빈 배열 = 분류 안 됨). 없어진 짝은 풀고(DOC_UNLINK) 새 짝은 만든다(DOC_LINK), 그대로인 짝은 건드리지 않는다.
     * 첨부는 이 건의 살아 있는 SUBMIT·T4 만(아니면 409 LINK_BAD, 다른 건·없는 번호는 404), 항목은 이 건의 살아 있는 것만(삭제된 항목 409 LINK_BAD, 없는·다른 건 404).
     */
    @Transactional
    public Map<String, Object> setLinks(SysUser me, Actor actor, String bidCaseId, PrepIn.DocLinks in, BoardUiIds.Ui ui) {
        guardWrite(me, bidCaseId);
        if (in == null || in.getAttachId() == null || in.getAttachId() < 1) {
            throw bad("파일 번호를 확인하세요.");
        }
        if (in.getItemIds() == null || in.getItemIds().size() > MAX_LINK_IDS) {
            throw bad("서류 번호는 0~" + MAX_LINK_IDS + "개까지 보낼 수 있습니다.");
        }
        Set<Long> wanted = new LinkedHashSet<>();
        for (Long x : in.getItemIds()) {
            if (x == null || x < 1 || !wanted.add(x)) {
                throw bad("서류 번호가 올바르지 않거나 겹칩니다.");
            }
        }
        Long attachId = in.getAttachId();
        String state = lockWrite(me, bidCaseId);
        BidPrepAttach a = mapper.selectAttach(bidCaseId, attachId);
        if (a == null) {
            throw ApiException.notFound("attachment not found");
        }
        if (a.getValidYn() != 1 || !LINKABLE.contains(a.getTaskCd())) {
            throw linkBad();
        }
        Map<Long, BidPrepDocItem> alive = new HashMap<>();
        for (BidPrepDocItem it : docs.selectItemsForUpdate(bidCaseId)) {
            alive.put(it.getItemId(), it);
        }
        for (Long x : wanted) {
            if (!alive.containsKey(x)) {
                if (docs.selectItem(bidCaseId, x) == null) {
                    throw ApiException.notFound("item not found");
                }
                throw linkBad();   // 삭제된 항목
            }
        }
        String now = Times.nowIso();
        int verified = BoardMaterialService.verified(actor);
        Set<Long> have = new HashSet<>();
        for (BidPrepDocLink l : docs.selectLinksForUpdate(bidCaseId)) {
            if (!attachId.equals(l.getAttachId())) {
                continue;
            }
            if (wanted.contains(l.getItemId()) && have.add(l.getItemId())) {
                continue;   // 그대로
            }
            if (docs.unlink(bidCaseId, l.getLinkId(), me.getEmpNo(), now) == 1) {
                log(bidCaseId, "DOC_UNLINK", state, attachId, "#" + l.getItemId(), me, verified, now);
            }
        }
        for (Long x : wanted) {
            if (have.contains(x)) {
                continue;
            }
            docs.insertLink(newLink(bidCaseId, x, attachId, me, verified, now));
            log(bidCaseId, "DOC_LINK", state, attachId, "#" + x, me, verified, now);
        }
        audit.record(bidCaseId, "SD_LINK", "OK", state, "SUBMIT", attachId, actor, ui);
        Snap s = snap(me, bidCaseId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("attach_id", attachId);
        out.put("item_ids", new ArrayList<>(wanted));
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

    private static BidPrepDocLink newLink(String bidCaseId, Long itemId, Long attachId, SysUser me, int verified, String now) {
        BidPrepDocLink l = new BidPrepDocLink();
        l.setBidCaseId(bidCaseId);
        l.setItemId(itemId);
        l.setAttachId(attachId);
        l.setLinkedBy(me.getEmpNo());
        l.setLinkedAt(now);
        l.setLinkedVerified(verified);
        return l;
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

    // ── 응답 조립 ────────────────────────────────────────────────────────

    /** 목록·쓰기 응답이 같이 쓰는 한 덩이 — 항목 목록(파일 포함)·분류 안 된 파일·집계·한도. 판정은 isReady 한 곳(집계 SQL 과 같은 규칙). */
    private static final class Snap {
        List<Map<String, Object>> items = new ArrayList<>();
        Map<Long, Map<String, Object>> byId = new HashMap<>();
        List<Map<String, Object>> unlinked = new ArrayList<>();
        Map<String, Object> summary = new LinkedHashMap<>();
        Map<String, Object> limits = new LinkedHashMap<>();
    }

    /** 준비됨 판정 — 살아 있는 짝이 가리키는 첨부가 같은 건·살아 있음·SUBMIT 또는 T4. */
    static boolean isReady(BidPrepAttach a, String bidCaseId) {
        return a != null && bidCaseId.equals(a.getBidCaseId()) && a.getValidYn() == 1 && LINKABLE.contains(a.getTaskCd());
    }

    private Snap snap(SysUser me, String bidCaseId) {
        Snap s = new Snap();
        List<BidPrepDocItem> items = docs.selectItems(bidCaseId);
        List<BidPrepDocLink> links = docs.selectLinks(bidCaseId);
        Map<Long, BidPrepAttach> atts = new HashMap<>();
        for (BidPrepAttach a : mapper.selectAttachList(bidCaseId)) {
            atts.put(a.getAttachId(), a);
        }
        Set<Long> aliveIds = new HashSet<>();
        for (BidPrepDocItem it : items) {
            aliveIds.add(it.getItemId());
        }
        Map<Long, List<BidPrepDocLink>> linksOfItem = new HashMap<>();
        Map<Long, Set<Long>> itemsOfAttach = new HashMap<>();
        for (BidPrepDocLink l : links) {
            if (!aliveIds.contains(l.getItemId())) {
                continue;
            }
            List<BidPrepDocLink> ls = linksOfItem.get(l.getItemId());
            if (ls == null) {
                ls = new ArrayList<>();
                linksOfItem.put(l.getItemId(), ls);
            }
            ls.add(l);
            Set<Long> set = itemsOfAttach.get(l.getAttachId());
            if (set == null) {
                set = new HashSet<>();
                itemsOfAttach.put(l.getAttachId(), set);
            }
            set.add(l.getItemId());
        }
        Map<String, String> names = new HashMap<>();
        int reqTotal = 0, reqReady = 0, optTotal = 0, optReady = 0, naTotal = 0;
        for (int i = 0; i < items.size(); i++) {
            BidPrepDocItem it = items.get(i);
            List<BidPrepDocLink> ls = linksOfItem.containsKey(it.getItemId())
                    ? new ArrayList<>(linksOfItem.get(it.getItemId())) : new ArrayList<BidPrepDocLink>();
            Collections.sort(ls, new Comparator<BidPrepDocLink>() {
                @Override
                public int compare(BidPrepDocLink x, BidPrepDocLink y) {
                    return Long.compare(x.getAttachId(), y.getAttachId());
                }
            });
            List<Map<String, Object>> files = new ArrayList<>();
            List<Map<String, Object>> voided = new ArrayList<>();
            int delVoid = 0;
            int delKeep = 0;
            for (BidPrepDocLink l : ls) {
                BidPrepAttach a = atts.get(l.getAttachId());
                if (a == null || !LINKABLE.contains(a.getTaskCd())) {
                    continue;
                }
                Map<String, Object> row = attach.row(a, null, names);
                row.put("link_id", l.getLinkId());
                if (isReady(a, bidCaseId)) {
                    files.add(row);
                    Set<Long> on = itemsOfAttach.get(a.getAttachId());
                    boolean onlyHere = on == null || (on.size() == 1 && on.contains(it.getItemId()));
                    if (PrepAttachService.KIND_SUBMIT.equals(a.getTaskCd()) && me.getEmpNo().equals(a.getUploadedBy()) && onlyHere) {
                        delVoid++;   // 지우면 함께 삭제될 파일(확정본 지정 여부는 삭제 때 다시 본다 — SUBMIT 은 확정본이 될 수 없다)
                    } else {
                        delKeep++;
                    }
                } else {
                    voided.add(row);
                }
            }
            boolean ready = !files.isEmpty();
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
            m.put("copies", it.getCopies());
            m.put("memo", it.getMemo());
            m.put("src_cd", it.getSrcCd());
            m.put("rev_no", it.getRevNo());
            m.put("status", status);
            m.put("files", files);
            m.put("voided_files", voided);
            m.put("del_void_count", delVoid);
            m.put("del_keep_count", delKeep);
            s.items.add(m);
            s.byId.put(it.getItemId(), m);
        }
        List<Long> attachIds = new ArrayList<>(atts.keySet());
        Collections.sort(attachIds);
        for (Long aid : attachIds) {
            BidPrepAttach a = atts.get(aid);
            if (a.getValidYn() == 1 && PrepAttachService.KIND_SUBMIT.equals(a.getTaskCd()) && !itemsOfAttach.containsKey(aid)) {
                s.unlinked.add(attach.row(a, null, names));   // T4 는 넣지 않는다(RFP 붙임서류 본래 용도)
            }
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
        s.limits.put("attach_max", PrepAttachService.MAX_COUNT);
        s.limits.put("attach_left", Math.max(0, PrepAttachService.MAX_COUNT - mapper.countAttach(bidCaseId)));
        s.limits.put("attach_mb_left", Math.max(0L, (PrepAttachService.MAX_TOTAL_BYTES - mapper.sumAttachBytes(bidCaseId)) / (1024L * 1024L)));
        return s;
    }

    // ── 오류 ─────────────────────────────────────────────────────────────

    private static ApiException bad(String message) {
        return coded(400, "BAD_VALUE", message);
    }

    private static ApiException stateChanged() {
        return coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
    }

    private static ApiException linkBad() {
        return coded(409, "LINK_BAD", "이 파일과 서류는 짝지을 수 없습니다. 삭제한 파일·서류이거나 제출서류로 올린 파일이 아닙니다.");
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
