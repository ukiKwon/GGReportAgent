package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.ArchiveAct;
import com.kbstar.kgi.ggreport.web.domain.ArchiveCite;
import com.kbstar.kgi.ggreport.web.domain.ArchiveQuery;
import com.kbstar.kgi.ggreport.web.domain.BoardMinutes;
import com.kbstar.kgi.ggreport.web.mapper.ArchiveMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 기관 아카이브 검색(121)의 모든 기록(질의·인용 표시·행위 감사) — 응답 <b>전에</b> 같은 트랜잭션으로 남긴다. 기록이 실패하면 500 이고 데이터는 나가지 않는다(fail-closed).
 * 발췌가 사용자에게 나가는 모든 경로(검색 응답·내 질문 다시 열기·인용 패널의 앞뒤)가 여기를 지난다 — 회의록이면 BOARD_MINUTES_ACT 에도
 * ARCHIVE_CITE / ARCHIVE_HISTORY / ARCHIVE_OPEN 을 같은 트랜잭션으로 남긴다(security M-2·M-3). AI 모델에 입력으로 보낸 기록은 ARCHIVE_LLM_FEED(security N-3).
 * ⚠️ 사번·화면·버튼은 자기신고다. 질문 글·본문·발췌는 ARCHIVE_ACT·ACCESS_LOG 에 싣지 않는다.
 */
@Service
public class ArchiveRecorder {

    private static final Logger LOG = LoggerFactory.getLogger(ArchiveRecorder.class);

    /** 나간 기록 한 건 — 회의록이면 minutesId·materialId·head·via 도 함께(BOARD_MINUTES_ACT 용). */
    public static final class Shown {
        final String kind;
        final String ref;
        final Long minutesId;
        final Long materialId;
        final BoardMinutes head;
        final BoardMinutesAccess.Via via;

        Shown(String kind, String ref, Long minutesId, Long materialId, BoardMinutes head, BoardMinutesAccess.Via via) {
            this.kind = kind;
            this.ref = ref;
            this.minutesId = minutesId;
            this.materialId = materialId;
            this.head = head;
            this.via = via;
        }

        boolean isMinutes() {
            return minutesId != null;
        }
    }

    private final ArchiveMapper mapper;
    private final BoardMinutesAudit minutesAudit;

    public ArchiveRecorder(ArchiveMapper mapper, BoardMinutesAudit minutesAudit) {
        this.mapper = mapper;
        this.minutesAudit = minutesAudit;
    }

    /**
     * 검색 성공 — 질의·인용·감사 한 트랜잭션. 같은 query_id 가 이미 있으면 DuplicateKeyException(호출자가 새 id 로 한 번 다시).
     * fed = AI 모델에 입력으로 보낸 기록(없으면 빈 목록): 기록마다 ARCHIVE_ACT 'LLM_FEED', 회의록이면 화면에 인용되지 않았어도
     * BOARD_MINUTES_ACT 'ARCHIVE_LLM_FEED'(security N-3). 참조 키만 남기고 본문·프롬프트는 싣지 않는다.
     */
    @Transactional
    public void saveSearch(ArchiveQuery q, List<Shown> shown, List<Shown> fed, Actor actor, BoardUiIds.Ui ui) {
        saveSearch(q, shown, fed, null, actor, ui);
    }

    /** followOf = 이 질의가 답한 직전 되물음 질의 id(없으면 null) — ARCHIVE_ACT 'FOLLOW'(KIND_CD 'QUERY', REF_KEY 에 그 id)로 같은 트랜잭션에 남긴다. */
    @Transactional
    public void saveSearch(ArchiveQuery q, List<Shown> shown, List<Shown> fed, String followOf, Actor actor, BoardUiIds.Ui ui) {
        String now = Times.nowIso();
        mapper.insertQuery(q);
        int n = 0;
        for (Shown s : shown) {
            mapper.insertCite(cite(q.getQueryId(), ++n, s, "SEARCH", now));
        }
        insertAct(q.getQueryId(), null, null, "SEARCH", "OK", actor, ui);
        if (followOf != null) {
            insertAct(q.getQueryId(), "QUERY", followOf, "FOLLOW", "OK", actor, ui);
        }
        for (Shown s : shown) {
            insertAct(q.getQueryId(), s.kind, s.ref, "CITE", "OK", actor, ui);
        }
        auditMinutes(shown, "ARCHIVE_CITE", actor, ui);
        for (Shown s : fed) {
            insertAct(q.getQueryId(), s.kind, s.ref, "LLM_FEED", "OK", actor, ui);
        }
        auditMinutes(fed, "ARCHIVE_LLM_FEED", actor, ui);
    }

    /**
     * AI 작업 결과(발췌 먼저·AI 문장 나중) — 모델에 보낸 기록(LLM_FEED, 회의록이면 ARCHIVE_LLM_FEED)·AI_ANSWER(OK|FAIL)·질의 행의 모드/사유/모델 갱신을 한 트랜잭션으로.
     * mode 는 성공이면 'LLM', 실패면 'EXTRACT' 그대로(사유만 FALLBACK_CD 로). 참조 키만 남기고 문장·프롬프트는 싣지 않는다.
     */
    @Transactional
    public void saveAiOutcome(String queryId, List<Shown> fed, boolean ok, String mode, String fallbackCd, String model,
                              Actor actor, BoardUiIds.Ui ui) {
        int n = mapper.updateQueryAi(queryId, mode, fallbackCd, model == null ? null : model.length() > 100 ? model.substring(0, 100) : model);
        if (n == 0) {
            LOG.warn("archive-ai outcome: query row not updated query={} cd={}", queryId, fallbackCd);   // 질의 id(난수)·사유 코드만 — 질문·문장 없음
        }
        for (Shown s : fed) {
            insertAct(queryId, s.kind, s.ref, "LLM_FEED", "OK", actor, ui);
        }
        auditMinutes(fed, "ARCHIVE_LLM_FEED", actor, ui);
        insertAct(queryId, null, null, "AI_ANSWER", ok ? "OK" : "FAIL", actor, ui);
    }

    /**
     * 회의록 상세 정리(2단계) — 모델에 보낸 기록(LLM_FEED·ARCHIVE_LLM_FEED)과 AI_DETAIL(OK|FAIL)을 한 트랜잭션으로.
     * 질의 행은 건드리지 않는다(1단계가 이미 갱신). 문장·프롬프트는 싣지 않는다. 같은 기록의 LLM_FEED 가 두 행이 되는 것은 실제로 두 번 보냈기 때문이다.
     */
    @Transactional
    public void saveAiDetail(String queryId, List<Shown> fed, boolean ok, Actor actor, BoardUiIds.Ui ui) {
        for (Shown s : fed) {
            insertAct(queryId, s.kind, s.ref, "LLM_FEED", "OK", actor, ui);
        }
        auditMinutes(fed, "ARCHIVE_LLM_FEED", actor, ui);
        insertAct(queryId, null, null, "AI_DETAIL", ok ? "OK" : "FAIL", actor, ui);
    }

    /** 내 질문 다시 열기 — 지금 권한으로 다시 만든 발췌가 나가는 순간. */
    @Transactional
    public void saveHistoryOpen(String queryId, List<Shown> shown, Actor actor, BoardUiIds.Ui ui) {
        String now = Times.nowIso();
        int n = 0;
        for (Shown s : shown) {
            mapper.insertCite(cite(queryId, ++n, s, "HISTORY", now));
        }
        insertAct(queryId, null, null, "HISTORY_OPEN", "OK", actor, ui);
        for (Shown s : shown) {
            insertAct(queryId, s.kind, s.ref, "HISTORY_CITE", "OK", actor, ui);
        }
        auditMinutes(shown, "ARCHIVE_HISTORY", actor, ui);
    }

    /** 인용 패널 — 대상 기록과 앞뒤 기록이 나가는 순간. */
    @Transactional
    public void savePanel(String queryId, Shown target, List<Shown> near, Actor actor, BoardUiIds.Ui ui) {
        insertAct(queryId, target.kind, target.ref, "RECORD_OPEN", "OK", actor, ui);
        for (Shown s : near) {
            insertAct(queryId, s.kind, s.ref, "RECORD_NEAR", "OK", actor, ui);
        }
        List<Shown> all = new java.util.ArrayList<Shown>();
        all.add(target);
        all.addAll(near);
        auditMinutes(all, "ARCHIVE_OPEN", actor, ui);
    }

    /** 볼 수 없거나 없는 기록을 열려 한 시도(404). ref 가 형식 오류면 null. 회의록이면 BOARD_MINUTES_ACT 에도 HIDDEN. */
    @Transactional
    public void savePanelHidden(String kind, String ref, Shown minutes, Actor actor, BoardUiIds.Ui ui) {
        insertAct(null, kind, ref, "RECORD_OPEN", "HIDDEN", actor, ui);
        if (minutes != null && minutes.isMinutes()) {
            minutesAudit.record(new BoardMinutesAudit.Ctx(minutes.minutesId, minutes.materialId, minutes.head), "ARCHIVE_OPEN", "HIDDEN",
                    BoardMinutesAccess.Via.NONE, actor, ui);
        }
    }

    /** 한 줄 행위 기록(목록·거부·입력 오류 등). queryId·kind·ref 는 null 가능. */
    @Transactional
    public void act(String queryId, String kind, String ref, String action, String outcome, Actor actor, BoardUiIds.Ui ui) {
        insertAct(queryId, kind, ref, action, outcome, actor, ui);
    }

    private void auditMinutes(List<Shown> shown, String action, Actor actor, BoardUiIds.Ui ui) {
        Set<Long> done = new HashSet<Long>();
        for (Shown s : shown) {
            if (s.isMinutes() && done.add(s.minutesId)) {
                minutesAudit.record(new BoardMinutesAudit.Ctx(s.minutesId, s.materialId, s.head), action, "OK",
                        s.via == null ? BoardMinutesAccess.Via.NONE : s.via, actor, ui);
            }
        }
    }

    private static ArchiveCite cite(String queryId, int no, Shown s, String shownCd, String now) {
        ArchiveCite c = new ArchiveCite();
        c.setQueryId(queryId);
        c.setCiteNo(no);
        c.setKindCd(s.kind);
        c.setRefKey(s.ref);
        c.setShownCd(shownCd);
        c.setShownAt(now);
        return c;
    }

    private void insertAct(String queryId, String kind, String ref, String action, String outcome, Actor actor, BoardUiIds.Ui ui) {
        ArchiveAct a = new ArchiveAct();
        a.setQueryId(queryId);
        a.setKindCd(kind);
        a.setRefKey(ref);
        a.setActionCd(action);
        a.setOutcome(outcome);
        a.setActorEmpNo(actor != null && actor.isKnown() ? actor.getEmpNo() : null);
        a.setEmpVerified(actor != null && actor.isVerified() ? 1 : 0);
        a.setScreenId(ui.getScreen());
        a.setButtonId(ui.getButton());
        a.setUiValid(ui.isValid() ? 1 : 0);
        a.setLoggedAt(Times.nowIso());
        mapper.insertAct(a);
    }
}
