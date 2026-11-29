package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.MenuOrderHead;
import com.kbstar.kgi.ggreport.web.domain.MenuOrderItem;
import com.kbstar.kgi.ggreport.web.domain.PermChange;
import com.kbstar.kgi.ggreport.web.mapper.MenuOrderMapper;
import com.kbstar.kgi.ggreport.web.mapper.PermChangeLogMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.MenuOrderCatalog;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationAdapter;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 사이드바 메뉴 순서(전사 공통) — 조회는 누구나, 저장·되돌리기는 관리자만(컨트롤러가 {@code AdminGuard} 를 먼저).
 *
 * <p>규칙: 같은 묶음 안 항목끼리만, 준비중(SOON)은 구현(IMPL) 위로 못 간다, 코드에 없는 id 는 무시·새 항목은 기본 위치,
 * 저장 전 묶음 머리를 {@code FOR UPDATE} 로 잠그고 요청 rev 와 같을 때만 쓴다(다르면 409),
 * 오류 메시지·이력에 입력 원문을 싣지 않는다, 이력 값은 카탈로그 판 번호 접두 + 기본 순서 기준 위치('v1:2,1,3' / 'v1:DEFAULT').
 * ⚠️ 권한이 아니라 배치만 바꾼다 — 무엇이 보이는지는 건드리지 않는다.
 */
@Service
public class MenuOrderService {

    static final long CACHE_MS = 30000L;
    static final String DEFAULT_MARK = "DEFAULT";

    private final MenuOrderMapper mapper;
    private final PermChangeLogMapper changeLog;
    private final MenuOrderCatalog catalog;

    private volatile Snapshot cache;
    private final AtomicLong generation = new AtomicLong();

    public MenuOrderService(MenuOrderMapper mapper, PermChangeLogMapper changeLog, MenuOrderCatalog catalog) {
        this.mapper = mapper;
        this.changeLog = changeLog;
        this.catalog = catalog;
    }

    /** 읽기 캐시(30초, 저장 때 비움) — 조회는 인증 없이 화면마다 불린다(security R1). */
    private static final class Snapshot {
        final long at;
        final Map<String, List<String>> stored;
        final Map<String, Integer> revs;

        Snapshot(long at, Map<String, List<String>> stored, Map<String, Integer> revs) {
            this.at = at;
            this.stored = stored;
            this.revs = revs;
        }
    }

    // ── 조회 ──────────────────────────────────────────────────────────────

    /** {@code GET /menu-order} 본문. 카탈로그가 꺼져 있으면 groups 가 빈 배열(화면은 코드 기본 순서). */
    public Map<String, Object> list() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        List<Object> groups = new ArrayList<Object>();
        if (catalog.isEnabled()) {
            Snapshot s = snapshot();
            for (MenuOrderCatalog.Group g : catalog.groups()) {
                List<String> stored = s.stored.get(g.getId());
                Integer rev = s.revs.get(g.getId());
                groups.add(view(g, stored == null ? new ArrayList<String>() : stored, rev == null ? 0 : rev));
            }
        }
        out.put("catalog_version", catalog.getVersion());
        out.put("groups", groups);
        return out;
    }

    private Snapshot snapshot() {
        Snapshot s = cache;
        long now = System.currentTimeMillis();
        if (s != null && now - s.at < CACHE_MS) {
            return s;
        }
        long gen = generation.get();
        Map<String, List<String>> stored = new HashMap<String, List<String>>();
        for (MenuOrderItem it : mapper.selectAllItems()) {
            List<String> l = stored.get(it.getGroupId());
            if (l == null) {
                l = new ArrayList<String>();
                stored.put(it.getGroupId(), l);
            }
            l.add(it.getItemId());
        }
        Map<String, Integer> revs = new HashMap<String, Integer>();
        for (MenuOrderHead h : mapper.selectAllHeads()) {
            revs.put(h.getGroupId(), h.getRev());
        }
        Snapshot fresh = new Snapshot(now, stored, revs);
        if (generation.get() == gen) {   // 읽는 사이에 저장이 있었으면 캐시에 넣지 않는다
            cache = fresh;
        }
        return fresh;
    }

    private void invalidate() {
        generation.incrementAndGet();
        cache = null;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {   // 커밋·롤백이 끝난 뒤에도 한 번 더(그 사이 다른 요청이 옛 값을 채웠을 수 있다)
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronizationAdapter() {
                @Override
                public void afterCompletion(int status) {
                    generation.incrementAndGet();
                    cache = null;
                }
            });
        }
    }

    private Map<String, Object> view(MenuOrderCatalog.Group g, List<String> stored, int rev) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("group_id", g.getId());
        m.put("default_ids", g.getDefaultIds());
        m.put("item_ids", merge(g, stored));
        m.put("custom", !stored.isEmpty());
        m.put("rev", rev);
        return m;
    }

    /**
     * 저장된 순서 + 지금 카탈로그 → 유효 순서(서버가 합친다).
     * 카탈로그에 없는 저장 id 는 버리고, 기본 순서에서 저장된 항목이 차지하던 자리만 저장 순서로 채운다(새 항목은 기본 위치에 남는다).
     * 마지막에 IMPL 을 앞으로 안정 분할한다.
     */
    public static List<String> merge(MenuOrderCatalog.Group g, List<String> stored) {
        List<String> def = g.getDefaultIds();
        List<String> valid = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        if (stored != null) {
            for (String id : stored) {
                if (id != null && g.contains(id) && seen.add(id)) {
                    valid.add(id);
                }
            }
        }
        List<String> out = new ArrayList<String>(def);
        int k = 0;
        for (int i = 0; i < out.size(); i++) {
            if (seen.contains(def.get(i))) {
                out.set(i, valid.get(k++));
            }
        }
        List<String> impl = new ArrayList<String>();
        List<String> soon = new ArrayList<String>();
        for (String id : out) {
            (g.isImpl(id) ? impl : soon).add(id);
        }
        impl.addAll(soon);
        return impl;
    }

    // ── 저장 · 되돌리기 ───────────────────────────────────────────────────

    /** {@code PUT /menu-order/{group_id}} — 호출 전에 관리자 확인이 끝나 있어야 한다. */
    @Transactional
    public Map<String, Object> put(String groupId, List<String> ids, Integer rev, Actor actor, BoardUiIds.Ui ui) {
        MenuOrderCatalog.Group g = group(groupId);
        checkRev(rev);
        validate(g, ids);
        int cur = lockedRev(g, rev);
        List<String> stored = mapper.selectItemIds(g.getId());
        boolean wasCustom = !stored.isEmpty();
        List<String> eff = merge(g, stored);
        boolean toDefault = ids.equals(g.getDefaultIds());
        if (toDefault ? !wasCustom : ids.equals(eff)) {
            return view(g, stored, cur);   // 바뀐 것이 없다 — 이력·판 번호 변화 없음
        }
        write(g, toDefault ? new ArrayList<String>() : ids, cur, actor);
        logChange(g, wasCustom ? positions(g, eff) : DEFAULT_MARK, toDefault ? DEFAULT_MARK : positions(g, ids), actor, ui);
        invalidate();
        return view(g, toDefault ? new ArrayList<String>() : new ArrayList<String>(ids), cur + 1);
    }

    /** {@code DELETE /menu-order/{group_id}?rev=} — 코드 기본 순서로 복원. */
    @Transactional
    public Map<String, Object> reset(String groupId, Integer rev, Actor actor, BoardUiIds.Ui ui) {
        MenuOrderCatalog.Group g = group(groupId);
        checkRev(rev);
        int cur = lockedRev(g, rev);
        List<String> stored = mapper.selectItemIds(g.getId());
        if (stored.isEmpty()) {
            return view(g, stored, cur);   // 이미 기본이다
        }
        List<String> eff = merge(g, stored);
        write(g, new ArrayList<String>(), cur, actor);
        logChange(g, positions(g, eff), DEFAULT_MARK, actor, ui);
        invalidate();
        return view(g, new ArrayList<String>(), cur + 1);
    }

    /** 삭제 → 삽입 + 판 번호 올림. 동시 첫 저장의 PK 중복은 409 로 바꾼다(예외가 밖으로 나가 이력까지 함께 되돌아간다). */
    private void write(MenuOrderCatalog.Group g, List<String> items, int curRev, Actor actor) {
        String now = Times.nowIso();
        String by = actor == null ? null : actor.getEmpNo();
        try {
            if (curRev == 0) {   // 머리 행은 REV 1 로 만들어지므로 0 = 머리 행 없음(저장한 적 없음)
                mapper.insertHead(g.getId(), 1, now, by);
            } else {
                mapper.bumpHead(g.getId(), now, by);
            }
            mapper.deleteItems(g.getId());
            for (int i = 0; i < items.size(); i++) {
                mapper.insertItem(g.getId(), items.get(i), i + 1);
            }
        } catch (DuplicateKeyException e) {
            throw stale();
        } catch (PessimisticLockingFailureException e) {   // 교착(DeadlockLoser)·잠금 대기 초과(CannotAcquireLock) — REPEATABLE READ 첫 저장 경합
            throw stale();
        }
    }

    private void logChange(MenuOrderCatalog.Group g, String before, String after, Actor actor, BoardUiIds.Ui ui) {
        String tag = catalog.versionTag();
        PermChange c = PermChangeRows.of(actor, ui, null, "menu_order:" + g.getId(),
                tag + before, tag + after, Times.nowIso());   // 대상(사번·역할)은 둘 다 NULL = 전 직원 공통 설정
        changeLog.insert(c);
    }

    /** 기본 순서 기준 위치(1부터) 쉼표 목록 — 한글 id 가 이력에 들어가지 않고 200자 안에 든다. */
    static String positions(MenuOrderCatalog.Group g, List<String> order) {
        StringBuilder b = new StringBuilder();
        for (String id : order) {
            if (b.length() > 0) {
                b.append(',');
            }
            b.append(g.getDefaultIds().indexOf(id) + 1);
        }
        return b.toString();
    }

    // ── 검증 (메시지에 입력 원문을 싣지 않는다 — security C5) ────────────────

    private MenuOrderCatalog.Group group(String groupId) {
        if (!catalog.isEnabled()) {
            throw new ApiException(503, "메뉴 순서 기능을 지금 쓸 수 없습니다. 기본 순서로 보입니다.");
        }
        MenuOrderCatalog.Group g = catalog.group(groupId);
        if (g == null) {
            throw ApiException.badRequest("순서를 바꿀 수 없는 묶음입니다.");
        }
        return g;
    }

    private static void checkRev(Integer rev) {
        if (rev == null || rev < 0) {
            throw ApiException.badRequest("rev(불러온 판 번호)가 필요합니다. 다시 불러온 뒤 하세요.");
        }
    }

    private static void validate(MenuOrderCatalog.Group g, List<String> ids) {
        if (ids == null) {
            throw ApiException.badRequest("항목 순서 목록이 필요합니다.");
        }
        if (ids.size() > MenuOrderCatalog.MAX_ITEMS) {
            throw ApiException.badRequest("항목이 너무 많습니다.");
        }
        Set<String> seen = new HashSet<String>();
        for (String id : ids) {
            if (id == null || !g.contains(id)) {
                throw ApiException.badRequest("이 묶음에 없는 항목이 있습니다.");
            }
            if (!seen.add(id)) {
                throw ApiException.badRequest("같은 항목이 두 번 들어 있습니다.");
            }
        }
        if (seen.size() != g.getDefaultIds().size()) {
            throw ApiException.badRequest("묶음의 모든 항목이 한 번씩 들어 있어야 합니다.");
        }
        boolean soonSeen = false;
        for (String id : ids) {
            if (g.isImpl(id)) {
                if (soonSeen) {
                    throw ApiException.badRequest("준비중 항목은 구현된 항목보다 앞으로 옮길 수 없습니다.");
                }
            } else {
                soonSeen = true;
            }
        }
    }

    /** 묶음 머리를 잠그고 판 번호가 요청과 같은지 직접 비교한다(지운 행 수로 짐작하지 않는다, security C4). 현재 판 번호를 돌려준다. */
    private int lockedRev(MenuOrderCatalog.Group g, int rev) {
        Integer cur;
        try {
            cur = mapper.lockRev(g.getId());
        } catch (PessimisticLockingFailureException e) {   // 잠금 경합의 패자 — 다른 관리자가 먼저 바꾼 것과 같게 409
            throw stale();
        }
        int c = cur == null ? 0 : cur;
        if (c != rev) {
            throw stale();
        }
        return c;
    }

    private static ApiException stale() {
        return new ApiException(409, "다른 관리자가 먼저 바꿨습니다. 다시 불러온 뒤 하세요.");
    }
}
