package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.config.ArchiveSettings;
import com.kbstar.kgi.ggreport.web.config.MinutesSettings;
import com.kbstar.kgi.ggreport.web.domain.ArchiveMemoRow;
import com.kbstar.kgi.ggreport.web.domain.ArchiveQuery;
import com.kbstar.kgi.ggreport.web.domain.BoardMinutes;
import com.kbstar.kgi.ggreport.web.domain.BoardMinutesItem;
import com.kbstar.kgi.ggreport.web.domain.BoardMinutesSpeaker;
import com.kbstar.kgi.ggreport.web.domain.BoardMinutesUtter;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.ArchiveSearchIn;
import com.kbstar.kgi.ggreport.web.mapper.ArchiveMapper;
import com.kbstar.kgi.ggreport.web.mapper.BoardMinutesMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.Ids;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.apache.ibatis.session.RowBounds;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 기관 아카이브 검색(121) — 담당자 메모(091)·이사회 회의록(047)을 <b>권한을 먼저 거른 조각</b>에서만 찾는다. 메서드 전체에 트랜잭션을 걸지 않는다
 * (AI 호출이 생겨도 DB 커넥션을 잡지 않기 위해) — 읽기는 각 서비스·매퍼 호출이, 기록은 {@link ArchiveRecorder} 가 따로 커밋한다.
 *
 * <p>규칙(security 12-18 반영):
 * <ul>
 *   <li>권한 밖 기록은 개수·점수·예시 답·옛 질의 어디에도 들어가지 않는다. 메모는 {@code PrepService.canSeeCase}(건 단위), 회의록은
 *       {@code BoardMinutesAccess.decide(...).view} + 회의록 기능 스위치. 지운 승인안의 메모는 SQL 이 읽지 않는다(H-1).</li>
 *   <li>EXTRACT·DEMO 답은 ANSWER_JSON 에 문장 글을 저장하지 않는다 — 인용 ref·순서만. 다시 열 때 그때의 권한으로 발췌를 새로 만든다(M-1).
 *       질문은 저장 전 주민번호·전화·카드·계좌 형태를 가린다.</li>
 *   <li>발췌가 응답에 실린 모든 기록은 응답 전에 같은 트랜잭션으로 ARCHIVE_QUERY_CITE·ARCHIVE_ACT(회의록이면 BOARD_MINUTES_ACT)에 남긴다(M-2·M-3).</li>
 *   <li>숫자 검사는 숫자 집합 비교({@link ArchiveText#grounded}, M-5). 회의록 머리는 SQL 로 먼저 거르고 상한은 권한 통과 뒤 적용(L-1).</li>
 *   <li>검색은 사번별 최소 간격(기본 2초) 안에 다시 오면 429(L-2). id 는 안전 파싱(L-3). 응답 fallback_cd 의 DEMO_HIDDEN 은 null 로 낸다(L-4).</li>
 * </ul>
 * ⚠️ 사번·화면·버튼은 자기신고다 — 업무 규칙(실수 방지)이지 사칭 방지가 아니다.
 */
@Service
public class ArchiveSearchService {

    static final int QUESTION_MAX = 300;
    static final int RANK_TOP = 8;
    static final int EXTRACT_N = 3;
    static final int NEAR = 3;
    static final int MEMO_PAGE = 200;
    /** 메모 훑기의 안전 천장(권한 거르기 전 행 수) — 상한은 권한을 통과한 수로 세고, 이 천장은 폭주 방지용일 뿐이다(넘으면 truncated). */
    static final int MEMO_SCAN_HARD = 50000;
    static final int MINUTES_PAGE = 50;
    static final int MINUTES_CAP = 50;
    static final int MINUTES_SCAN_MAX = 500;
    static final int HISTORY_CAP = 50;
    static final int PANEL_TEXT_MAX = 3000;
    public static final String NOT_FOUND_MESSAGE = "기록에서 찾지 못했습니다.";

    private static final Pattern PRESET = Pattern.compile("Q[0-9]{1,2}");
    private static final Pattern INST = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern QID = Pattern.compile("aq-[0-9a-f]{8,32}");
    private static final Pattern REF_MEMO = Pattern.compile("MEMO~([A-Za-z0-9_-]{1,64})~([A-Z_]{1,20})~([0-9]{1,9})~([0-9]{1,9})");
    private static final Pattern REF_MIN = Pattern.compile("(MINU|MINI)~([0-9]{1,9})~([0-9]{1,9})");
    private static final Set<String> MEMO_STEPS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            PrepSteps.FIN_COMMITTEE, PrepSteps.BIZ_COMMITTEE, PrepSteps.RATE_PRE)));

    private final ArchiveMapper mapper;
    private final BoardMinutesMapper minutesMapper;
    private final BoardMinutesAccess minutesAccess;
    private final PrepService prep;
    private final ArchiveRecorder recorder;
    private final ArchiveDemoAnswers demo;
    private final ArchiveSettings settings;
    private final MinutesSettings minutesSettings;
    private final ObjectMapper om = new ObjectMapper();
    private final Map<String, Long> lastSearch = new ConcurrentHashMap<String, Long>();
    private final Map<String, Long> lastPresets = new ConcurrentHashMap<String, Long>();
    private final Map<String, Long> lastBlockedLog = new ConcurrentHashMap<String, Long>();
    private static final long BLOCKED_LOG_GAP_MS = 10_000L;

    public ArchiveSearchService(ArchiveMapper mapper, BoardMinutesMapper minutesMapper, BoardMinutesAccess minutesAccess,
                          PrepService prep, ArchiveRecorder recorder, ArchiveDemoAnswers demo,
                          ArchiveSettings settings, MinutesSettings minutesSettings) {
        this.mapper = mapper;
        this.minutesMapper = minutesMapper;
        this.minutesAccess = minutesAccess;
        this.prep = prep;
        this.recorder = recorder;
        this.demo = demo;
        this.settings = settings;
        this.minutesSettings = minutesSettings;
    }

    // ── 내부 모양 ─────────────────────────────────────────────────────────

    /** 권한을 통과한 기록 한 조각(메모 한 건 · 회의록 발언 하나 · 회의록 요약 항목 하나). */
    static final class Rec {
        String id;
        String kind;       // MEMO / MINUTES
        String instId;
        String instName;
        String stage;
        String team;
        String author;
        String date;
        String at;
        String text = "";
        String label;
        String bid;
        String step;
        int setNo;
        int no;            // 메모 번호 · 발언 번호 · 요약 항목 번호
        Long minutesId;
        Long materialId;
        BoardMinutes head;
        BoardMinutesAccess.Via via;
        int score;
    }

    static final class Filters {
        String instId;
        boolean memo = true;
        boolean minutes = true;
        String from;
        String to;

        String kindsCsv() {
            return memo && minutes ? "MEMO,MINUTES" : memo ? "MEMO" : "MINUTES";
        }
    }

    static final class Parsed {
        String question;      // 가린 글
        String presetId;
        Filters f = new Filters();
    }

    static final class Pool {
        final List<Rec> recs = new ArrayList<Rec>();
        boolean truncated;
    }

    static final class Sent {
        final String text;
        final List<String> refs;

        Sent(String text, List<String> refs) {
            this.text = text;
            this.refs = refs;
        }
    }

    static final class Ans {
        final String mode;
        final List<Sent> sents;
        final String presetId;

        Ans(String mode, List<Sent> sents, String presetId) {
            this.mode = mode;
            this.sents = sents;
            this.presetId = presetId;
        }
    }

    static final class Ref {
        String type;       // MEMO / MINU / MINI
        String bid;
        String step;
        int setNo;
        int no;
        long minutesId;

        String id() {
            return "MEMO".equals(type) ? "MEMO~" + bid + "~" + step + "~" + setNo + "~" + no : type + "~" + minutesId + "~" + no;
        }

        String kind() {
            return "MEMO".equals(type) ? "MEMO" : "MINUTES";
        }
    }

    static final class MinutesDoc {
        BoardMinutes head;
        BoardMinutesAccess.Via via;
        final List<Rec> utters = new ArrayList<Rec>();
        final List<Rec> items = new ArrayList<Rec>();
    }

    /** 한 요청 안의 열람 판정 묶음 — 같은 건·회의록을 두 번 판정하지 않는다. */
    final class Ctx {
        final SysUser me;
        final boolean minutesOk;
        private final Map<String, Boolean> see = new HashMap<String, Boolean>();
        private final Map<Long, MinutesDoc> docs = new HashMap<Long, MinutesDoc>();
        private final Map<Long, BoardMinutes> heads = new HashMap<Long, BoardMinutes>();
        private final Map<String, List<Rec>> sets = new HashMap<String, List<Rec>>();

        Ctx(SysUser me, boolean minutesOk) {
            this.me = me;
            this.minutesOk = minutesOk;
        }

        boolean canSee(String bid) {
            Boolean b = see.get(bid);
            if (b == null) {
                b = Boolean.valueOf(prep.canSeeCase(me, bid));
                see.put(bid, b);
            }
            return b.booleanValue();
        }

        /** 한 승인안의 살아 있는 메모(번호 순). 건을 볼 수 없으면 빈 목록. */
        List<Rec> set(String bid, String step, int setNo) {
            String key = bid + "~" + step + "~" + setNo;
            List<Rec> l = sets.get(key);
            if (l == null) {
                l = new ArrayList<Rec>();
                if (MEMO_STEPS.contains(step) && canSee(bid)) {
                    for (ArchiveMemoRow r : mapper.selectSetMemos(bid, step, setNo, new RowBounds(0, 1000))) {
                        l.add(memoRec(r));
                    }
                }
                sets.put(key, l);
            }
            return l;
        }

        /** 회의록 한 건의 열람 가능한 내용 — 못 보면 null(없음·삭제·기능 꺼짐·권한 없음 모두 같다). */
        MinutesDoc minutes(long id) {
            if (docs.containsKey(Long.valueOf(id))) {
                return docs.get(Long.valueOf(id));
            }
            BoardMinutes h = minutesMapper.selectHead(id);
            heads.put(Long.valueOf(id), h);
            MinutesDoc d = null;
            if (h != null && minutesOk) {
                BoardMinutesAccess.Decision dec = minutesAccess.decide(me, h);
                if (dec.view) {
                    d = load(h, dec.via);
                }
            }
            docs.put(Long.valueOf(id), d);
            return d;
        }

        BoardMinutes headOf(long id) {
            return heads.get(Long.valueOf(id));
        }

        MinutesDoc admit(BoardMinutes h, BoardMinutesAccess.Via via) {
            MinutesDoc d = load(h, via);
            docs.put(h.getMinutesId(), d);
            heads.put(h.getMinutesId(), h);
            return d;
        }

        Rec find(Ref r) {
            if (r == null) {
                return null;
            }
            if ("MEMO".equals(r.type)) {
                for (Rec x : set(r.bid, r.step, r.setNo)) {
                    if (x.no == r.no) {
                        return x;
                    }
                }
                return null;
            }
            MinutesDoc d = minutes(r.minutesId);
            if (d == null) {
                return null;
            }
            for (Rec x : "MINU".equals(r.type) ? d.utters : d.items) {
                if (x.no == r.no) {
                    return x;
                }
            }
            return null;
        }

        /** 같은 묶음(승인안·회의록 발언 목록·요약 목록)의 번호 순 목록. 대상이 없으면 null. */
        List<Rec> siblings(Ref r) {
            if ("MEMO".equals(r.type)) {
                return set(r.bid, r.step, r.setNo);
            }
            MinutesDoc d = minutes(r.minutesId);
            return d == null ? null : "MINU".equals(r.type) ? d.utters : d.items;
        }
    }

    // ── 입력 검사 ─────────────────────────────────────────────────────────

    private static ApiException bad(String code, String message) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(400, d);
    }

    private static ApiException notFound() {
        return new ApiException(404, "찾을 수 없습니다.");
    }

    private static String badFilterMessage() {
        return "거르기 조건을 확인해 주세요.";
    }

    private Parsed parse(ArchiveSearchIn in) {
        if (in == null) {
            throw bad("BAD_QUESTION", "질문을 1자 이상 300자 이하로 적어 주세요.");
        }
        String q = in.getQuestion() == null ? "" : in.getQuestion().replaceAll("\\p{Cntrl}", " ").trim();
        if (q.isEmpty() || q.length() > QUESTION_MAX) {
            throw bad("BAD_QUESTION", "질문을 1자 이상 300자 이하로 적어 주세요.");
        }
        Parsed p = new Parsed();
        p.question = ArchiveText.maskPii(q);
        String preset = blankToNull(in.getPresetId());
        if (preset != null && !PRESET.matcher(preset).matches()) {
            throw bad("BAD_FILTER", badFilterMessage());
        }
        p.presetId = preset;
        String inst = blankToNull(in.getInstitutionId());
        if (inst != null && !INST.matcher(inst).matches()) {
            throw bad("BAD_FILTER", badFilterMessage());
        }
        p.f.instId = inst;
        if (in.getKinds() != null && !in.getKinds().isEmpty()) {
            if (in.getKinds().size() > 4) {
                throw bad("BAD_FILTER", badFilterMessage());
            }
            boolean memo = false;
            boolean minutes = false;
            for (String k : in.getKinds()) {
                String v = k == null ? "" : k.trim().toUpperCase(java.util.Locale.ROOT);
                if ("MEMO".equals(v)) {
                    memo = true;
                } else if ("MINUTES".equals(v)) {
                    minutes = true;
                } else {
                    throw bad("BAD_FILTER", badFilterMessage());
                }
            }
            p.f.memo = memo;
            p.f.minutes = minutes;
        }
        LocalDate from = strictDate(in.getDateFrom());
        LocalDate to = strictDate(in.getDateTo());
        if (from != null && to != null && (from.isAfter(to) || to.isAfter(from.plusYears(5)))) {
            throw bad("BAD_FILTER", badFilterMessage());
        }
        p.f.from = from == null ? null : from.toString();
        p.f.to = to == null ? null : to.toString();
        return p;
    }

    private static String blankToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static LocalDate strictDate(String s) {
        String t = blankToNull(s);
        if (t == null) {
            return null;
        }
        if (!DATE.matcher(t).matches()) {
            throw bad("BAD_FILTER", badFilterMessage());
        }
        try {
            return LocalDate.parse(t);
        } catch (DateTimeParseException e) {
            throw bad("BAD_FILTER", badFilterMessage());
        }
    }

    /** 안전 파싱 — 형식이 틀리면 null(호출자가 404). 숫자 칸은 1~9자리뿐이라 int 범위 안이다. */
    static Ref parseRef(String id) {
        if (id == null || id.length() > 200) {
            return null;
        }
        Matcher m = REF_MEMO.matcher(id);
        if (m.matches()) {
            if (!MEMO_STEPS.contains(m.group(2))) {
                return null;
            }
            Ref r = new Ref();
            r.type = "MEMO";
            r.bid = m.group(1);
            r.step = m.group(2);
            r.setNo = Integer.parseInt(m.group(3));
            r.no = Integer.parseInt(m.group(4));
            return r;
        }
        m = REF_MIN.matcher(id);
        if (m.matches()) {
            Ref r = new Ref();
            r.type = m.group(1);
            r.minutesId = Long.parseLong(m.group(2));
            r.no = Integer.parseInt(m.group(3));
            return r;
        }
        return null;
    }

    static String validQid(String s) {
        return s != null && QID.matcher(s).matches() ? s : null;
    }

    private boolean minutesOk(Actor actor) {
        return minutesSettings.isEnabled() && (!minutesSettings.isRequireVerified() || actor.isVerified());
    }

    private void throttle(Actor actor, BoardUiIds.Ui ui) {
        throttle(actor, ui, lastSearch, "SEARCH");
    }

    /** 같은 사번의 같은 동작이 최소 간격 안에 다시 오면 429. 막힌 시도의 ARCHIVE_ACT 기록은 사번·동작마다 10초에 한 번만 남긴다(기록 폭주 방지). */
    private void throttle(Actor actor, BoardUiIds.Ui ui, Map<String, Long> seen, String action) {
        long min = settings.getMinIntervalMs();
        if (min <= 0 || !actor.isKnown()) {
            return;
        }
        final long now = System.currentTimeMillis();
        Long last = seen.put(actor.getEmpNo(), Long.valueOf(now));
        if (seen.size() > 5000) {
            Set<String> old = new HashSet<String>();
            for (Map.Entry<String, Long> e : seen.entrySet()) {
                if (now - e.getValue().longValue() > 60_000L) {
                    old.add(e.getKey());
                }
            }
            seen.keySet().removeAll(old);
        }
        if (last != null && now - last.longValue() < min) {
            String logKey = action + "~" + actor.getEmpNo();
            Long logged = lastBlockedLog.get(logKey);
            if (logged == null || now - logged.longValue() >= BLOCKED_LOG_GAP_MS) {
                lastBlockedLog.put(logKey, Long.valueOf(now));
                if (lastBlockedLog.size() > 5000) {
                    lastBlockedLog.clear();
                }
                recorder.act(null, null, null, action, "BLOCKED", actor, ui);
            }
            throw new ApiException(429, "잠시 후 다시 시도해 주세요.");
        }
    }

    // ── 조각 모으기(권한 먼저) ──────────────────────────────────────────────

    private Rec memoRec(ArchiveMemoRow r) {
        Rec x = new Rec();
        x.kind = "MEMO";
        x.bid = r.getBidCaseId();
        x.step = r.getStepCd();
        x.setNo = r.getSetNo();
        x.no = r.getMemoNo();
        x.id = "MEMO~" + x.bid + "~" + x.step + "~" + x.setNo + "~" + x.no;
        x.instId = r.getInstitutionId();
        x.instName = r.getInstitutionName();
        x.stage = r.getStepCd();
        x.team = r.getAuthorTeam();
        x.author = r.getActorName();
        x.at = r.getSavedAt();
        x.date = ArchiveText.kstDate(r.getSavedAt());
        x.text = r.getMemoText() == null ? "" : r.getMemoText();
        x.label = r.getSetName();
        return x;
    }

    private MinutesDoc load(BoardMinutes h, BoardMinutesAccess.Via via) {
        MinutesDoc d = new MinutesDoc();
        d.head = h;
        d.via = via;
        long id = h.getMinutesId().longValue();
        Map<Integer, String> labels = new HashMap<Integer, String>();
        for (BoardMinutesSpeaker s : minutesMapper.selectSpeakers(id)) {
            labels.put(Integer.valueOf(s.getSpeakerNo()), s.getLabel());
        }
        for (BoardMinutesUtter u : minutesMapper.selectUtters(id)) {
            if (u.getNoiseYn() == 1 || u.getBody() == null || u.getBody().trim().isEmpty()) {
                continue;
            }
            Rec x = minutesRec(h, via, "MINU", u.getSeqNo());
            String label = labels.get(Integer.valueOf(u.getSpeakerNo()));
            x.author = label != null && !label.isEmpty() ? label : "참석자 " + u.getSpeakerNo();
            x.text = u.getBody().trim();
            d.utters.add(x);
        }
        for (BoardMinutesItem it : minutesMapper.selectItems(id)) {
            if (it.getBody() == null || it.getBody().trim().isEmpty()) {
                continue;
            }
            Rec x = minutesRec(h, via, "MINI", it.getItemNo());
            x.text = it.getBody().trim();
            if (it.getSectionTitle() != null && !it.getSectionTitle().isEmpty()) {
                x.label = it.getSectionTitle();
            }
            d.items.add(x);
        }
        return d;
    }

    private static Rec minutesRec(BoardMinutes h, BoardMinutesAccess.Via via, String type, int no) {
        Rec x = new Rec();
        x.kind = "MINUTES";
        x.minutesId = h.getMinutesId();
        x.materialId = h.getMaterialId();
        x.head = h;
        x.via = via;
        x.no = no;
        x.id = type + "~" + h.getMinutesId() + "~" + no;
        x.bid = h.getBidCaseId();
        x.instId = h.getInstitutionId();
        x.instName = h.getInstitutionName();
        x.stage = "BOARD";
        x.team = null;
        x.date = h.getMeetingDate();
        x.at = h.getCreatedAt();
        x.label = h.getTitle();
        return x;
    }

    private Pool buildPool(Ctx c, Filters f) {
        Pool pool = new Pool();
        if (f.memo) {
            String fromAt = f.from == null ? null
                    : Times.iso(LocalDate.parse(f.from).atStartOfDay(ArchiveText.KST).toInstant());
            String toAt = f.to == null ? null
                    : Times.iso(LocalDate.parse(f.to).plusDays(1).atStartOfDay(ArchiveText.KST).toInstant());
            int cap = settings.getMemoCap();
            int offset = 0;
            int scanned = 0;
            int kept = 0;
            boolean stop = false;
            while (!stop) {
                List<ArchiveMemoRow> page = mapper.selectMemos(f.instId, fromAt, toAt, new RowBounds(offset, MEMO_PAGE));
                boolean full = page.size() >= MEMO_PAGE;
                for (ArchiveMemoRow r : page) {
                    scanned++;
                    if (c.canSee(r.getBidCaseId())) {   // 권한 먼저 — 건마다 한 번만 판정한다
                        if (kept >= cap) {              // 상한은 권한을 통과한 기록만 센다 — 권한 밖 기록은 상한·truncated 에 영향이 없다
                            pool.truncated = true;
                            stop = true;
                            break;
                        }
                        pool.recs.add(memoRec(r));
                        kept++;
                    }
                    if (scanned >= MEMO_SCAN_HARD) {    // 폭주 방지 천장
                        pool.truncated = true;
                        stop = true;
                        break;
                    }
                }
                offset += page.size();
                if (!full) {
                    break;
                }
            }
        }
        if (f.minutes && c.minutesOk) {
            boolean viewAll = minutesAccess.isHeadGrade(c.me);   // BoardMinutesService.list 와 같다 — SQL 전체는 부장급만
            List<String> team = viewAll ? null : minutesAccess.listTeamOf(c.me);
            String since = minutesAccess.uploaderSince();
            String today = Times.todayKst();
            int offset = 0;
            int scanned = 0;
            int accepted = 0;
            while (true) {
                List<BoardMinutes> page = mapper.selectMinutesHeads(c.me.getEmpNo(), viewAll, team, since, today, f.instId,
                        f.from, f.to, new RowBounds(offset, MINUTES_PAGE));
                boolean full = page.size() >= MINUTES_PAGE;
                boolean stop = false;
                for (BoardMinutes h : page) {
                    scanned++;
                    BoardMinutesAccess.Decision d = minutesAccess.decide(c.me, h);
                    if (d.view) {
                        if (accepted >= MINUTES_CAP) {   // 상한은 권한 통과 뒤에 센다(L-1)
                            pool.truncated = true;
                            stop = true;
                            break;
                        }
                        accepted++;
                        MinutesDoc doc = c.admit(h, d.via);
                        pool.recs.addAll(doc.utters);
                        pool.recs.addAll(doc.items);
                    }
                    if (scanned >= MINUTES_SCAN_MAX) {
                        pool.truncated = true;
                        stop = true;
                        break;
                    }
                }
                offset += page.size();
                if (stop || !full) {
                    break;
                }
            }
        }
        return pool;
    }

    private static List<Rec> rank(List<Rec> recs, List<String> toks) {
        List<Rec> out = new ArrayList<Rec>();
        for (Rec r : recs) {
            r.score = ArchiveText.score(toks, r.text);
            if (r.score > 0) {
                out.add(r);
            }
        }
        Collections.sort(out, new Comparator<Rec>() {
            @Override
            public int compare(Rec a, Rec b) {
                if (a.score != b.score) {
                    return b.score - a.score;
                }
                String da = a.date == null ? "" : a.date;
                String db = b.date == null ? "" : b.date;
                int c = db.compareTo(da);
                return c != 0 ? c : a.id.compareTo(b.id);
            }
        });
        return out;
    }

    // ── 답 고르기 ─────────────────────────────────────────────────────────

    /** 예시 답의 인용 조건(종류·기관·문구 포함)에 이 기록이 맞는가. */
    private static boolean citeMatches(ArchiveDemoAnswers.Cite c, Rec r) {
        return r.kind.equals(c.kind) && (c.institutionId == null || c.institutionId.equals(r.instId)) && r.text.contains(c.contains);
    }

    /** 시연 예시 답 — 한 문장이라도 인용을 못 찾거나 숫자 검사에 걸리면 null(전체를 버린다). */
    private Ans demoAnswer(ArchiveDemoAnswers.Item it, List<Rec> recs) {
        List<Sent> sents = new ArrayList<Sent>();
        for (ArchiveDemoAnswers.Sentence s : it.sentences) {
            List<String> refs = new ArrayList<String>();
            List<String> texts = new ArrayList<String>();
            for (ArchiveDemoAnswers.Cite c : s.cites) {
                Rec hit = null;
                for (Rec r : recs) {
                    if (citeMatches(c, r)) {
                        hit = r;
                        break;
                    }
                }
                if (hit == null) {
                    return null;
                }
                refs.add(hit.id);
                texts.add(hit.text);
            }
            if (!ArchiveText.grounded(s.text, texts)) {
                return null;
            }
            sents.add(new Sent(s.text, refs));
        }
        return new Ans("DEMO", sents, it.presetId);
    }

    private static Ans extract(List<Rec> matched, List<String> toks) {
        List<Sent> sents = new ArrayList<Sent>();
        for (int i = 0; i < matched.size() && i < EXTRACT_N; i++) {
            Rec r = matched.get(i);
            sents.add(new Sent(ArchiveText.snippet(r.text, toks), Collections.singletonList(r.id)));
        }
        return new Ans("EXTRACT", sents, null);
    }

    // ── 검색 ──────────────────────────────────────────────────────────────

    public Map<String, Object> search(SysUser me, Actor actor, BoardUiIds.Ui ui, ArchiveSearchIn in) {
        long t0 = System.nanoTime();
        throttle(actor, ui);
        Parsed p;
        try {
            p = parse(in);
        } catch (ApiException e) {
            recorder.act(null, null, null, "SEARCH", "INVALID", actor, ui);   // 질문은 남기지 않는다
            throw e;
        }
        Ctx c = new Ctx(me, minutesOk(actor));
        Pool pool = buildPool(c, p.f);
        List<String> toks = ArchiveText.tokens(p.question);
        List<Rec> matched = rank(pool.recs, toks);
        Map<String, Rec> byId = new HashMap<String, Rec>();
        for (Rec r : pool.recs) {
            byId.put(r.id, r);
        }

        String fallback = null;
        Ans ans = null;
        if (demo.available()) {
            ArchiveDemoAnswers.Item it = p.presetId == null ? null : demo.byPreset(p.presetId);
            if (it != null && !ArchiveText.normalizeQuestion(it.question).equals(ArchiveText.normalizeQuestion(p.question))) {
                it = null;   // preset_id 만 맞고 질문이 다르면 예시 답을 내지 않는다 — 질문과 어긋난 답 방지(F5)
            }
            if (it == null) {
                it = demo.byQuestion(p.question);
            }
            if (it != null) {
                ans = demoAnswer(it, pool.recs);
                if (ans == null) {
                    fallback = "DEMO_HIDDEN";   // 권한 없는 사람에게 예시 답이 사실을 흘리지 않게 — 응답에는 null 로 낸다
                }
            }
        }
        if (ans == null && settings.isLlm() && !matched.isEmpty() && fallback == null) {
            fallback = "LLM_OFF";               // ArchiveLlm(Ollama)은 이번 단계 밖 — 발췌 답으로 대체
        }
        if (ans == null && !matched.isEmpty()) {
            ans = extract(matched, toks);
        }
        if (ans == null) {
            ans = new Ans("NOT_FOUND", new ArrayList<Sent>(), null);
        }

        List<Rec> cited = citedOf(ans, byId);
        ArchiveQuery q = new ArchiveQuery();
        q.setQueryId(Ids.archiveQuery());
        q.setEmpNo(me.getEmpNo());
        q.setEmpVerified(actor.isVerified() ? 1 : 0);
        q.setQuestion(p.question);
        q.setInstFilter(p.f.instId);
        q.setKindsFilter(p.f.kindsCsv());
        q.setFromFilter(p.f.from);
        q.setToFilter(p.f.to);
        q.setAnswerMode(ans.mode);
        q.setFallbackCd(fallback);
        q.setAnswerJson(answerJson(ans));
        q.setCiteCnt(cited.size());
        q.setModelName(null);
        q.setElapsedMs((int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - t0) / 1_000_000L));
        q.setScreenId(ui.getScreen());
        q.setButtonId(ui.getButton());
        q.setUiValid(ui.isValid() ? 1 : 0);
        q.setCreatedAt(Times.nowIso());
        List<ArchiveRecorder.Shown> shown = shownOf(cited);
        try {
            recorder.saveSearch(q, shown, actor, ui);
        } catch (DuplicateKeyException e) {   // 16자리 hex 충돌 — 한 번만 새 id 로 다시(L-6)
            q.setQueryId(Ids.archiveQuery());
            recorder.saveSearch(q, shown, actor, ui);
        }

        Map<String, Object> out = view(q.getQueryId(), ans, cited, toks, fallback);
        out.put("counts", map("records", Integer.valueOf(pool.recs.size()), "matched", Integer.valueOf(matched.size())));
        out.put("truncated", Boolean.valueOf(pool.truncated));
        return out;
    }

    private static List<Rec> citedOf(Ans ans, Map<String, Rec> byId) {
        LinkedHashMap<String, Rec> out = new LinkedHashMap<String, Rec>();
        for (Sent s : ans.sents) {
            for (String ref : s.refs) {
                Rec r = byId.get(ref);
                if (r != null) {
                    out.put(ref, r);
                }
            }
        }
        return new ArrayList<Rec>(out.values());
    }

    private static List<ArchiveRecorder.Shown> shownOf(List<Rec> recs) {
        List<ArchiveRecorder.Shown> out = new ArrayList<ArchiveRecorder.Shown>();
        for (Rec r : recs) {
            out.add(shown(r));
        }
        return out;
    }

    private static ArchiveRecorder.Shown shown(Rec r) {
        return new ArchiveRecorder.Shown(r.kind, r.id, r.minutesId, r.materialId, r.head, r.via);
    }

    /** ANSWER_JSON — ref 와 순서만(EXTRACT·DEMO). LLM 답만 문장 글을 담는다(이번 단계에는 LLM 이 없다). */
    private String answerJson(Ans ans) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("mode", ans.mode);
        m.put("preset_id", ans.presetId);
        List<Object> ss = new ArrayList<Object>();
        for (Sent s : ans.sents) {
            Map<String, Object> e = new LinkedHashMap<String, Object>();
            e.put("refs", s.refs);
            if ("LLM".equals(ans.mode)) {
                e.put("text", s.text);
            }
            ss.add(e);
        }
        m.put("sentences", ss);
        try {
            return om.writeValueAsString(m);
        } catch (Exception e) {
            throw new IllegalStateException("answer json");
        }
    }

    private Map<String, Object> view(String queryId, Ans ans, List<Rec> cited, List<String> toks, String fallbackDb) {
        Map<String, String> citeIds = new LinkedHashMap<String, String>();
        List<Object> citations = new ArrayList<Object>();
        for (Rec r : cited) {
            String cid = "c" + (citeIds.size() + 1);
            citeIds.put(r.id, cid);
            Map<String, Object> c = new LinkedHashMap<String, Object>();
            c.put("cite_id", cid);
            c.put("kind", r.kind);
            c.put("id", r.id);
            c.put("date", r.date);
            c.put("at", r.at);
            c.put("author", r.author);
            c.put("team", r.team);
            c.put("snippet", ArchiveText.snippet(r.text, toks));
            c.put("institution_id", r.instId);
            c.put("institution_name", r.instName);
            c.put("stage_cd", r.stage);
            citations.add(c);
        }
        List<Object> sentences = new ArrayList<Object>();
        for (Sent s : ans.sents) {
            List<String> ids = new ArrayList<String>();
            for (String ref : s.refs) {
                String cid = citeIds.get(ref);
                if (cid != null) {
                    ids.add(cid);
                }
            }
            sentences.add(map("text", s.text, "cite_ids", ids));
        }
        Map<String, Object> answer = new LinkedHashMap<String, Object>();
        answer.put("mode", ans.mode);
        answer.put("sentences", sentences);
        answer.put("message", "NOT_FOUND".equals(ans.mode) ? NOT_FOUND_MESSAGE : null);
        answer.put("fallback_cd", "DEMO_HIDDEN".equals(fallbackDb) ? null : fallbackDb);   // L-4 — 거부 이유로 예시 답의 존재를 알리지 않는다
        answer.put("model", null);
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("query_id", queryId);
        out.put("demo", Boolean.valueOf("DEMO".equals(ans.mode)));
        out.put("answer", answer);
        out.put("citations", citations);
        return out;
    }

    // ── 인용 패널 ──────────────────────────────────────────────────────────

    private Map<String, Object> recView(Rec r) {
        String t = r.text.length() > PANEL_TEXT_MAX ? r.text.substring(0, PANEL_TEXT_MAX) + "…" : r.text;
        return map("id", r.id, "text", t, "date", r.date, "at", r.at, "author", r.author, "team", r.team);
    }

    public Map<String, Object> record(SysUser me, Actor actor, BoardUiIds.Ui ui, String rawId, String rawQueryId) {
        Ref ref = parseRef(rawId);
        if (ref == null) {
            recorder.act(null, null, null, "RECORD_OPEN", "HIDDEN", actor, ui);   // 형식 오류 — REF_KEY 는 남기지 않는다
            throw notFound();
        }
        Ctx c = new Ctx(me, minutesOk(actor));
        Rec target = c.find(ref);
        if (target == null) {
            ArchiveRecorder.Shown mh = null;
            if (!"MEMO".equals(ref.type)) {
                BoardMinutes h = c.headOf(ref.minutesId);
                if (h != null) {
                    mh = new ArchiveRecorder.Shown("MINUTES", ref.id(), h.getMinutesId(), h.getMaterialId(), h, BoardMinutesAccess.Via.NONE);
                }
            }
            recorder.savePanelHidden(ref.kind(), ref.id(), mh, actor, ui);
            throw notFound();
        }
        String qid = validQid(rawQueryId);
        if (qid != null && mapper.countMyQuery(qid, me.getEmpNo()) == 0) {
            qid = null;   // 남의 질의·없는 질의에는 연결하지 않는다
        }
        List<Rec> sib = c.siblings(ref);
        int idx = sib == null ? -1 : sib.indexOf(target);
        List<Rec> before = idx < 0 ? new ArrayList<Rec>() : new ArrayList<Rec>(sib.subList(Math.max(0, idx - NEAR), idx));
        List<Rec> after = idx < 0 ? new ArrayList<Rec>()
                : new ArrayList<Rec>(sib.subList(idx + 1, Math.min(sib.size(), idx + 1 + NEAR)));
        List<ArchiveRecorder.Shown> near = new ArrayList<ArchiveRecorder.Shown>();
        for (Rec r : before) {
            near.add(shown(r));
        }
        for (Rec r : after) {
            near.add(shown(r));
        }
        recorder.savePanel(qid, shown(target), near, actor, ui);

        boolean memo = "MEMO".equals(target.kind);
        List<Object> b = new ArrayList<Object>();
        for (Rec r : before) {
            b.add(recView(r));
        }
        List<Object> a = new ArrayList<Object>();
        for (Rec r : after) {
            a.add(recView(r));
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("id", target.id);
        out.put("kind", target.kind);
        out.put("institution_id", target.instId);
        out.put("institution_name", target.instName);
        out.put("bid_case_id", target.bid);
        out.put("stage_cd", target.stage);
        out.put("item_label", target.label);
        out.put("confidential", Boolean.valueOf(!memo));
        out.put("record", recView(target));
        out.put("before", b);
        out.put("after", a);
        out.put("detail_link", memo
                ? map("screen", "prep_detail", "bid_case_id", target.bid, "step_cd", target.step)
                : map("screen", "board_minutes", "minutes_id", target.minutesId));
        return out;
    }

    // ── 내 질문 기록 ───────────────────────────────────────────────────────

    public Map<String, Object> queries(SysUser me, Actor actor, BoardUiIds.Ui ui) {
        List<Object> items = new ArrayList<Object>();
        for (ArchiveQuery q : mapper.selectMyQueries(me.getEmpNo(), new RowBounds(0, HISTORY_CAP))) {
            items.add(map("query_id", q.getQueryId(), "question", q.getQuestion(), "created_at", q.getCreatedAt(),
                    "mode", q.getAnswerMode()));
        }
        recorder.act(null, null, null, "HISTORY_LIST", "OK", actor, ui);
        return map("items", items);
    }

    /** 내 옛 질문을 다시 연다 — 저장된 ref 를 <b>지금 권한으로</b> 다시 판정해 발췌를 새로 만든다(권한을 잃은 문장은 빠진다). */
    public Map<String, Object> query(SysUser me, Actor actor, BoardUiIds.Ui ui, String rawQid) {
        String qid = validQid(rawQid);
        ArchiveQuery q = qid == null ? null : mapper.selectQuery(qid);
        if (q == null || !me.getEmpNo().equals(q.getEmpNo())) {
            recorder.act(qid, null, null, "HISTORY_OPEN", "HIDDEN", actor, ui);
            throw notFound();
        }
        Ctx c = new Ctx(me, minutesOk(actor));
        List<String> toks = ArchiveText.tokens(q.getQuestion());
        Map<String, Rec> byId = new LinkedHashMap<String, Rec>();
        Ans ans = rebuild(c, q, toks, byId);
        List<Rec> cited = citedOf(ans, byId);
        recorder.saveHistoryOpen(qid, shownOf(cited), actor, ui);

        Map<String, Object> out = view(qid, ans, cited, toks, q.getFallbackCd());
        out.put("question", q.getQuestion());
        List<String> kinds = q.getKindsFilter() == null || q.getKindsFilter().isEmpty()
                ? new ArrayList<String>() : Arrays.asList(q.getKindsFilter().split(","));
        out.put("filters", map("institution_id", q.getInstFilter(), "kinds", kinds, "date_from", q.getFromFilter(),
                "date_to", q.getToFilter()));
        // 다시 열기는 검색 풀을 만들지 않는다 — 전체 기록 수(records)는 모르므로 null, matched 는 지금 권한으로 다시 보이는 인용 수다(F6)
        out.put("counts", map("records", null, "matched", Integer.valueOf(cited.size())));
        return out;
    }

    private Ans rebuild(Ctx c, ArchiveQuery q, List<String> toks, Map<String, Rec> byId) {
        Ans none = new Ans("NOT_FOUND", new ArrayList<Sent>(), null);
        JsonNode a;
        try {
            a = q.getAnswerJson() == null ? null : om.readTree(q.getAnswerJson());
        } catch (Exception e) {
            return none;
        }
        if (a == null || !a.path("sentences").isArray()) {
            return none;
        }
        String mode = a.path("mode").asText("");
        List<Sent> kept = new ArrayList<Sent>();
        if ("DEMO".equals(mode)) {
            ArchiveDemoAnswers.Item item = demo.available() ? demo.byPreset(a.path("preset_id").asText(null)) : null;
            JsonNode ss = a.path("sentences");
            if (item == null || item.sentences.size() != ss.size()) {
                return none;
            }
            for (int i = 0; i < ss.size(); i++) {
                List<String> refs = new ArrayList<String>();
                List<String> texts = new ArrayList<String>();
                List<ArchiveDemoAnswers.Cite> cites = item.sentences.get(i).cites;
                if (ss.get(i).path("refs").size() != cites.size()) {
                    return none;   // 저장된 인용 수가 지금 예시 답 틀과 다르면(파일이 바뀜) 전체를 뺀다
                }
                int ci = 0;
                for (JsonNode rn : ss.get(i).path("refs")) {
                    Rec r = c.find(parseRef(rn.asText("")));
                    if (r == null || !citeMatches(cites.get(ci++), r)) {
                        return none;   // 한 문장이라도 못 보게 되거나 인용 조건(종류·기관·문구)에 더는 안 맞으면 예시 답 전체를 뺀다(F4)
                    }
                    byId.put(r.id, r);
                    refs.add(r.id);
                    texts.add(r.text);
                }
                if (!ArchiveText.grounded(item.sentences.get(i).text, texts)) {
                    return none;
                }
                kept.add(new Sent(item.sentences.get(i).text, refs));
            }
            return new Ans("DEMO", kept, item.presetId);
        }
        if (!"EXTRACT".equals(mode) && !"LLM".equals(mode)) {
            return none;
        }
        for (JsonNode s : a.path("sentences")) {
            List<String> refs = new ArrayList<String>();
            List<String> texts = new ArrayList<String>();
            boolean ok = s.path("refs").size() > 0;
            for (JsonNode rn : s.path("refs")) {
                Rec r = c.find(parseRef(rn.asText("")));
                if (r == null) {
                    ok = false;
                    break;
                }
                refs.add(r.id);
                texts.add(r.text);
                byId.put(r.id, r);
            }
            if (!ok) {
                continue;   // 권한을 잃은 문장은 뺀다
            }
            if ("EXTRACT".equals(mode)) {
                kept.add(new Sent(ArchiveText.snippet(byId.get(refs.get(0)).text, toks), refs));
            } else if (ArchiveText.grounded(s.path("text").asText(""), texts)) {
                kept.add(new Sent(s.path("text").asText(""), refs));
            }
        }
        return kept.isEmpty() ? none : new Ans(mode, kept, null);
    }

    // ── 예시 질문 ──────────────────────────────────────────────────────────

    /** 이 사용자에게 인용이 모두 보이는 예시 질문만(L-4) — 못 보는 항목은 목록에서 아예 빠진다. 기능이 꺼져 있으면 빈 목록. */
    public Map<String, Object> presets(SysUser me, Actor actor, BoardUiIds.Ui ui) {
        throttle(actor, ui, lastPresets, "PRESETS");   // 풀 전체를 훑는 읽기라 검색처럼 사번별 최소 간격을 둔다(F8)
        List<Object> items = new ArrayList<Object>();
        if (demo.available()) {
            Pool pool = buildPool(new Ctx(me, minutesOk(actor)), new Filters());
            for (ArchiveDemoAnswers.Item it : demo.items()) {
                if (demoAnswer(it, pool.recs) != null) {
                    items.add(map("preset_id", it.presetId, "question", it.question));
                }
            }
        }
        recorder.act(null, null, null, "PRESETS", "OK", actor, ui);
        return map("items", items);
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }
}
