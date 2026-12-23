package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.config.ArchiveSettings;
import com.kbstar.kgi.ggreport.web.config.MinutesSettings;
import com.kbstar.kgi.ggreport.web.domain.ArchiveContractRow;
import com.kbstar.kgi.ggreport.web.domain.ArchiveMemoRow;
import com.kbstar.kgi.ggreport.web.domain.ArchivePlanRow;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 기관 아카이브 검색(121) — 담당자 메모(091)·이사회 회의록(047)·금고 약정(039)·사업계획(034)을 <b>권한을 먼저 거른 조각</b>에서만 찾는다.
 * 금고 약정·사업계획은 기관 상세와 같은 {@code map} 메뉴 판정이다(없으면 풀·인용 패널·옛 질의·예시 질문 어디에도 나오지 않는다).
 * 질문 문장에서 기관·종류·기간을 읽는다({@link ArchiveQueryIntent}) — 해석은 편의이지 권한이 아니다. 메서드 전체에 트랜잭션을 걸지 않는다
 * (AI 호출이 생겨도 DB 커넥션을 잡지 않기 위해) — 읽기는 각 서비스·매퍼 호출이, 기록은 {@link ArchiveRecorder} 가 따로 커밋한다.
 *
 * <p>규칙(security 12-18 반영):
 * <ul>
 *   <li>권한 밖 기록은 개수·점수·예시 답·옛 질의 어디에도 들어가지 않는다. 메모는 {@code PrepService.canSeeCase}(건 단위), 회의록은
 *       {@code BoardMinutesAccess.decide(...).view} + 회의록 기능 스위치. 지운 승인안의 메모는 SQL 이 읽지 않는다(H-1).</li>
 *   <li>어떤 답이든 ANSWER_JSON 에 문장 글을 저장하지 않는다 — 인용 ref·순서만(규칙집 '답 문장 원문을 남기지 않는다', security P0-4). 다시 열 때 그때의 권한으로 발췌를 새로 만든다(M-1).
 *       질문은 저장 전 주민번호·전화·카드·계좌 형태를 가린다.</li>
 *   <li>발췌가 응답에 실린 모든 기록은 응답 전에 같은 트랜잭션으로 ARCHIVE_QUERY_CITE·ARCHIVE_ACT(회의록이면 BOARD_MINUTES_ACT)에 남긴다(M-2·M-3).</li>
 *   <li>숫자 검사는 숫자 집합 비교({@link ArchiveText#grounded}, M-5). 회의록 머리는 SQL 로 먼저 거르고 상한은 권한 통과 뒤 적용(L-1).</li>
 *   <li>검색은 사번별 최소 간격(기본 2초) 안에 다시 오면 429(L-2). id 는 안전 파싱(L-3). 응답 fallback_cd 의 DEMO_HIDDEN 은 null 로 낸다(L-4).</li>
 * </ul>
 * ⚠️ 사번·화면·버튼은 자기신고다 — 업무 규칙(실수 방지)이지 사칭 방지가 아니다.
 */
@Service
public class ArchiveSearchService {

    private static final Logger LOG = LoggerFactory.getLogger(ArchiveSearchService.class);

    static final int QUESTION_MAX = 300;
    static final int RANK_TOP = 8;
    static final int EXTRACT_N = 3;
    /** 날짜·기관만으로 '그 기록 전부'를 보는 질문(browse)은 8건까지 — 결정·할 일·발언이 같이 나오게. */
    static final int BROWSE_N = RANK_TOP;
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
    public static final String CLARIFY_MESSAGE = "어느 기관인가요?";
    static final int CLARIFY_TOP = 5;
    /** 되묻기 후보 정렬에서 제안 건 보유를 조회하는 후보 수 상한(조회마다 제안 준비이력 판정 — 비용 상한). */
    static final int CASE_CHECK_MAX = 8;
    /** 이력 없음 문구 꼬리 — 기관 이름 뒤에 붙인다. 이력이 없음·권한 밖·이력 탭을 못 보는 역할 모두 같은 문장 '○○에서 답할 기록을 찾지 못했습니다.'(사용자 12-21, 회의록 질문에도 어색하지 않게). */
    public static final String NO_HISTORY_TAIL = "에서 답할 기록을 찾지 못했습니다.";
    static final String R_NO_INST = "NO_INSTITUTION";
    static final String R_MULTI = "MULTI_INSTITUTION";
    static final String R_UNMATCHED = "UNMATCHED_INSTITUTION";
    private static final Set<String> NEED_INST = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList("SELECTION", "PLAN")));

    private static final Pattern PRESET = Pattern.compile("Q[0-9]{1,2}");
    private static final Pattern INST = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern QID = Pattern.compile("aq-[0-9a-f]{8,32}");
    private static final Pattern REF_MEMO = Pattern.compile("MEMO~([A-Za-z0-9_-]{1,64})~([A-Z_]{1,20})~([0-9]{1,9})~([0-9]{1,9})");
    private static final Pattern REF_MIN = Pattern.compile("(MINU|MINI)~([0-9]{1,9})~([0-9]{1,9})");
    private static final Pattern REF_SELC = Pattern.compile("SELC~([A-Za-z0-9_-]{1,64})~([0-9]{1,9})~([0-9]{1,9})");
    private static final Pattern REF_PLAN = Pattern.compile("PLAN~([0-9]{1,12})");
    /** 주요 일정·참석(NEXT 233 1-b) — 건~행사~예정일(yyyyMMdd, 날짜 없음 0)~일정 개정. 예정일·개정이 바뀌면 옛 인용은 숨는다(SELC 와 같은 규칙). */
    private static final Pattern REF_ATTN = Pattern.compile("ATTN~([A-Za-z0-9_-]{1,64})~([A-Z_]{1,20})~([0-9]{8}|0)~([0-9]{1,9})");
    static final String ATTEND = ArchiveQueryIntent.ATTEND;
    /** 한 질문의 일정 줄 상한(권한 통과 뒤 센다, L-1)·기간 창 수 상한(창 하나 = 행사별 일정 목록 최대 366일). 설정 키 아님. */
    static final int ATTEND_CAP = 500;
    static final int ATTEND_WINDOWS = 6;
    private static final Map<String, String> ATTEND_WORD = new HashMap<String, String>();
    private static final Map<String, String> EVENT_STATUS_WORD = new HashMap<String, String>();
    static {
        ATTEND_WORD.put(EventSchedules.ATTEND, "참석");
        ATTEND_WORD.put(EventSchedules.ABSENT, "불참");
        ATTEND_WORD.put(EventSchedules.PENDING, "대기");
        ATTEND_WORD.put(EventSchedules.ATTEND_UNSET, "미정");
        EVENT_STATUS_WORD.put(EventSchedules.ST_SCHEDULED, "예정");
        EVENT_STATUS_WORD.put(EventSchedules.ST_PAST, "지난 일정");
        EVENT_STATUS_WORD.put(EventSchedules.ST_TBD, "날짜 미정");
        EVENT_STATUS_WORD.put(EventSchedules.ST_UNSET, "날짜 미입력");
        EVENT_STATUS_WORD.put(EventSchedules.ST_CANCELLED, "취소");
    }
    private static final Set<String> MEMO_STEPS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            PrepSteps.FIN_COMMITTEE, PrepSteps.BIZ_COMMITTEE, PrepSteps.RATE_PRE)));
    /** 기관 정보 열람 메뉴 — BankContractController·InstitutionPlanController 와 같은 키(금고 약정·사업계획 열람 판정). */
    static final String MAP_MENU = "map";
    static final int CONTRACT_CAP = 2000;

    private final ArchiveMapper mapper;
    private final BoardMinutesMapper minutesMapper;
    private final BoardMinutesAccess minutesAccess;
    private final PrepService prep;
    private final ArchiveRecorder recorder;
    private final ArchiveDemoAnswers demo;
    private final ArchiveSettings settings;
    private final MinutesSettings minutesSettings;
    private final PermissionService perms;
    private final ArchiveQueryIntent intent;
    private final CaseHistoryService history;
    private final ArchiveAiJobs aiJobs;
    private final ExecHomeService events;
    private ArchiveLlm llm;  // final 이 아닌 것은 시험이 가짜 클라이언트를 낀 ArchiveLlm 으로 바꿔 끼우기 위해서다(@MockBean 은 컨텍스트를 쪼갠다)
    private final ObjectMapper om = new ObjectMapper();
    private final Map<String, Long> lastSearch = new ConcurrentHashMap<String, Long>();
    private final Map<String, Long> lastPresets = new ConcurrentHashMap<String, Long>();
    private final Map<String, Long> lastBlockedLog = new ConcurrentHashMap<String, Long>();
    private static final long BLOCKED_LOG_GAP_MS = 10_000L;

    public ArchiveSearchService(ArchiveMapper mapper, BoardMinutesMapper minutesMapper, BoardMinutesAccess minutesAccess,
                          PrepService prep, ArchiveRecorder recorder, ArchiveDemoAnswers demo,
                          ArchiveSettings settings, MinutesSettings minutesSettings,
                          PermissionService perms, ArchiveQueryIntent intent, ArchiveLlm llm, CaseHistoryService history,
                          ArchiveAiJobs aiJobs, ExecHomeService events) {
        this.events = events;
        this.aiJobs = aiJobs;
        this.llm = llm;
        this.history = history;
        this.mapper = mapper;
        this.minutesMapper = minutesMapper;
        this.minutesAccess = minutesAccess;
        this.prep = prep;
        this.recorder = recorder;
        this.demo = demo;
        this.settings = settings;
        this.minutesSettings = minutesSettings;
        this.perms = perms;
        this.intent = intent;
    }

    // ── 내부 모양 ─────────────────────────────────────────────────────────

    /** 권한을 통과한 기록 한 조각(메모 한 건 · 회의록 발언 하나 · 회의록 요약 항목 하나 · 금고 약정 한 줄 · 사업계획 항목 하나). */
    static final class Rec {
        String id;
        String kind;       // MEMO / MINUTES / SELECTION / PLAN
        boolean aiEstimate;   // [AI 추정] — 언론 보도 근거이거나 비고에 [AI 추정] 표시가 있는 금고 약정 줄
        String sourceUrl;     // 금고 약정의 출처 주소(http·https 일 때만)
        Integer contractNo;
        Integer revNo;
        Long itemId;
        Long docId;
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
        String bank;       // 금고 약정 줄의 은행 이름(AI 답의 은행 이름 대조용, security F-1)
        String free;       // AI 답 검증용 '값 글' — 서버 틀 낱말·기관 이름을 뺀 값만(금고 약정·사업계획). null 이면 본문 전체(메모·회의록)
        int score;
        double wscore;     // 희귀어 가중 합 — score 가 같을 때만 비교(233 1d)
        String termFrom;   // 금고 약정 시작일(yyyy-MM-dd, 모르면 null)
        String termTo;     // 금고 약정 종료일
        String currency;   // 금고 약정 통화 구분(원화·외화, 모르면 null) — AI 답 머리·검증용
        String rankCd;     // 금고 약정 등급 코드(FIRST=1금고 …) — 답 첫 문장은 1금고만 쓴다
    }

    /** follow_of 로 이은 앞 질의 — 값은 모두 서버 기록(ARCHIVE_QUERY)에서 읽는다. 요청에서 온 것은 질의 번호·단추 기관 id(후보 안 검사)뿐. */
    static final class Follow {
        String parentId;
        boolean expired;        // 30분 지남 — 새 질문으로, 화면에 알린다
        boolean pick;           // 되물음(CLARIFY)에 기관 하나로 답함
        String instId;          // pick 만
        String effective;       // pick 만: "<기관 정식 이름> <직전 질문>"
        JsonNode parentIntent;  // 앞 질의의 저장 해석(ANSWER_JSON.intent)
        List<String> parentTerms = new ArrayList<String>();   // 앞 질의의 핵심 낱말(rank_idx 로 되찾음)
    }

    /** 되물음의 후보 기관 — 권한을 통과한 조각에서만 만든다. */
    static final class Cand {
        final String id;
        final String name;
        String last = "";
        int recent = -1;
        boolean mine;
        boolean hasCase;    // 이 사번이 볼 수 있는 메모·회의록 또는 제안 건(진행·끝난)이 있는 기관 — 후보 순서 ②
        boolean named;     // 질문 낱말이 정식 이름의 일부(줄임말)
        boolean topical;    // 질문 내용어가 이 기관 기록에 든다

        Cand(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** 옛 요청 본문의 거르기(검증 끝난 값). 화면은 더는 보내지 않지만 서버는 계속 받는다 — 있으면 질문 해석보다 먼저다. kinds 가 null 이면 '본문에 없음'. */
    static final class Filters {
        String instId;
        Set<String> kinds;
        String from;
        String to;
    }

    static final class Parsed {
        String question;      // 가린 글
        String presetId;
        Filters f = new Filters();
        String followOf;      // 직전 되물음 질의 id(형식만 검사 — 내 것·CLARIFY 여부는 follow() 가 본다)
        String followInst;    // 후보 단추로 고른 기관 id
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
        String reopenedFrom;   // 옛 LLM 답을 다시 열어 발췌로 만든 경우 'LLM'
        String model;              // LLM 답일 때 모델 이름
        boolean aiEstimateInputs;  // LLM 답의 입력에 [AI 추정] 기록이 하나라도 있었다(security N-4)
        boolean aiSummary;         // 변경 이유 답의 요약 줄을 모델이 썼다(검증 통과분만) — mode 는 EXTRACT 그대로, 응답 ai_generated·model 만 켠다
        ArchiveChangeAnswer.Chg chg;   // 변경 이유 질문의 2단 답(CHANGE_REASON) — 있으면 mode 는 EXTRACT, sents 는 같은 내용을 평면으로 펼친 것

        Ans(String mode, List<Sent> sents, String presetId) {
            this.mode = mode;
            this.sents = sents;
            this.presetId = presetId;
        }
    }

    static final class Ref {
        String type;       // MEMO / MINU / MINI / SELC / PLAN
        String bid;
        String step;
        int setNo;
        int no;
        long minutesId;
        String instId;     // SELC
        int contractNo;    // SELC
        int revNo;         // SELC
        long itemId;       // PLAN
        String ymd;        // ATTN — 예정일 yyyyMMdd 또는 "0"(bid·step=행사·no=일정 개정을 함께 쓴다)

        boolean isMinutes() {
            return "MINU".equals(type) || "MINI".equals(type);
        }

        String id() {
            if ("MEMO".equals(type)) {
                return "MEMO~" + bid + "~" + step + "~" + setNo + "~" + no;
            }
            if ("SELC".equals(type)) {
                return "SELC~" + instId + "~" + contractNo + "~" + revNo;
            }
            if ("ATTN".equals(type)) {
                return "ATTN~" + bid + "~" + step + "~" + ymd + "~" + no;
            }
            if ("PLAN".equals(type)) {
                return "PLAN~" + itemId;
            }
            return type + "~" + minutesId + "~" + no;
        }

        String kind() {
            return "MEMO".equals(type) ? "MEMO" : "SELC".equals(type) ? "SELECTION" : "PLAN".equals(type) ? "PLAN" : "ATTN".equals(type) ? ATTEND : "MINUTES";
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
        /** 메모·회의록을 읽지 않는 사람 — 전산·디자이너 + 재무·관리자·그 밖(제안 준비이력 탭을 못 보는 역할, NEXT 226). 검색 풀·기록 열기·다시 열기·예시 질문 모두 이 값을 지난다(security M-1·M-2, 사용자 12-21). */
        final boolean ext;
        private Boolean attendOk;
        private final Map<String, List<Rec>> attendRuns = new HashMap<String, List<Rec>>();
        boolean attendTruncated;
        private final Map<String, Boolean> see = new HashMap<String, Boolean>();
        private final Map<Long, MinutesDoc> docs = new HashMap<Long, MinutesDoc>();
        private final Map<Long, BoardMinutes> heads = new HashMap<Long, BoardMinutes>();
        private final Map<String, List<Rec>> sets = new HashMap<String, List<Rec>>();

        private Boolean mapOk;
        private final Map<String, List<Rec>> contractSets = new HashMap<String, List<Rec>>();
        private final Map<Long, List<Rec>> planSets = new HashMap<Long, List<Rec>>();

        Ctx(SysUser me, boolean minutesOk) {
            this.me = me;
            this.minutesOk = minutesOk;
            this.ext = CaseHistoryService.noPrepRecords(me);
        }

        /** 기관 정보 열람(map 메뉴) — 금고 약정·사업계획 열람 판정. 한 요청에 한 번만 묻는다. */
        boolean mapOk() {
            if (mapOk == null) {
                mapOk = Boolean.valueOf(perms.canView(me.getEmpNo(), MAP_MENU));
            }
            return mapOk.booleanValue();
        }

        /** 행사별 일정 목록을 볼 수 있는가 — 원 화면과 같은 판정(EventSchedules.manageViewer). 한 요청에 한 번. */
        boolean attendOk() {
            if (attendOk == null) {
                attendOk = Boolean.valueOf(EventSchedules.manageViewer(me));
            }
            return attendOk.booleanValue();
        }

        /**
         * 한 기간(≤366일)의 일정 줄 — 원 화면 목록(ExecHomeService.manageEvents)을 그대로 불러 판정·보는 범위·관심 건 제외를 다시 쓰지 않는다.
         * 칸 제한 줄(in_scope=false)은 넣지 않는다(원 화면보다 넓어지지 않게). 실패는 빈 목록 — '없음'과 같은 모양, 로그는 예외 종류만.
         * 같은 요청 안에서는 기간별로 캐시한다(다시 열기·패널이 원 화면 목록을 여러 번 만들지 않게 — security 12-23).
         */
        List<Rec> attendRows(String from, String to) {
            String key = from + "~" + to;
            List<Rec> l = attendRuns.get(key);
            if (l != null) {
                return l;
            }
            l = new ArrayList<Rec>();
            if (attendOk()) {
                try {
                    ExecHomeService.Result res = events.manageEvents(me, from, to);
                    if (Boolean.TRUE.equals(res.body.get("truncated"))) {
                        attendTruncated = true;
                    }
                    Object rows = res.body.get("rows");
                    if (rows instanceof List) {
                        for (Object o : (List<?>) rows) {
                            Rec x = o instanceof Map ? attendRec((Map<?, ?>) o) : null;
                            if (x != null) {
                                l.add(x);
                            }
                        }
                    }
                } catch (RuntimeException e) {
                    LOG.warn("archive attend read fail {}", e.getClass().getSimpleName());
                    l = new ArrayList<Rec>();
                }
            }
            attendRuns.put(key, l);
            return l;
        }

        /** 한 기관의 살아 있는 금고 약정 줄(TERM_TO 내림차순). map 권한이 없으면 빈 목록. */
        List<Rec> contracts(String instId) {
            List<Rec> l = contractSets.get(instId);
            if (l == null) {
                l = new ArrayList<Rec>();
                if (mapOk()) {
                    for (ArchiveContractRow r : mapper.selectContracts(instId, null, new RowBounds(0, CONTRACT_CAP))) {
                        l.add(contractRec(r));
                    }
                }
                contractSets.put(instId, l);
            }
            return l;
        }

        /** 한 사업계획 문서의 최신 반입분 항목(행 번호 순). map 권한이 없으면 빈 목록. */
        List<Rec> planDoc(long docId) {
            List<Rec> l = planSets.get(Long.valueOf(docId));
            if (l == null) {
                l = new ArrayList<Rec>();
                if (mapOk()) {
                    for (ArchivePlanRow r : mapper.selectPlanItems(null, null, Long.valueOf(docId), new RowBounds(0, 5000))) {
                        l.add(planRec(r));
                    }
                }
                planSets.put(Long.valueOf(docId), l);
            }
            return l;
        }

        boolean canSee(String bid) {
            Boolean b = see.get(bid);
            if (b == null) {
                b = Boolean.valueOf(!ext && prep.canSeeCase(me, bid));   // 전산·디자이너는 메모를 보지 않는다 — 검색 풀·기록 열기·다시 열기 모두 이 판정을 지난다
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
            if (h != null && minutesOk && !ext) {   // 전산·디자이너는 회의록을 보지 않는다(기록 열기·다시 열기도 같은 길)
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
            if ("ATTN".equals(r.type)) {   // 지금 권한으로 원 화면 목록을 다시 불러 같은 키(예정일·개정 포함)만 — 바뀐 줄은 숨는다
                // 예정일이 든 키는 그 해 창(≤366일)으로 — 같은 요청의 attendRuns 캐시로 호출 수가 연도 수 이하가 된다(security 12-23). 날짜 없는 키는 기본 창.
                String[] w = "0".equals(r.ymd) ? attendUndatedWindow(Times.todayKst())
                        : new String[]{r.ymd.substring(0, 4) + "-01-01", r.ymd.substring(0, 4) + "-12-31"};
                String want = r.id();
                for (Rec x : attendRows(w[0], w[1])) {
                    if (want.equals(x.id)) {
                        return x;
                    }
                }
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
            if ("SELC".equals(r.type)) {
                // 바뀐 줄·취소된 줄의 옛 인용은 숨는다 — 목록에 없거나 개정 번호가 다르면 null
                for (Rec x : contracts(r.instId)) {
                    if (x.contractNo != null && x.contractNo.intValue() == r.contractNo
                            && x.revNo != null && x.revNo.intValue() == r.revNo) {
                        return x;
                    }
                }
                return null;
            }
            if ("PLAN".equals(r.type)) {
                if (!mapOk()) {
                    return null;
                }
                List<ArchivePlanRow> one = mapper.selectPlanItems(null, Long.valueOf(r.itemId), null, new RowBounds(0, 1));
                if (one.isEmpty() || one.get(0).getDocId() == null) {
                    return null;   // 최신 반입분이 아니거나 없음
                }
                for (Rec x : planDoc(one.get(0).getDocId().longValue())) {
                    if (x.itemId != null && x.itemId.longValue() == r.itemId) {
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
            if ("ATTN".equals(r.type)) {
                Rec t = find(r);   // 같은 요청 캐시라 같은 객체 — indexOf 가 맞는다. 앞뒤 기록은 없다
                return t == null ? null : Collections.singletonList(t);
            }
            if ("MEMO".equals(r.type)) {
                return set(r.bid, r.step, r.setNo);
            }
            if ("SELC".equals(r.type)) {
                return contracts(r.instId);
            }
            if ("PLAN".equals(r.type)) {
                if (!mapOk()) {
                    return null;
                }
                List<ArchivePlanRow> one = mapper.selectPlanItems(null, Long.valueOf(r.itemId), null, new RowBounds(0, 1));
                return one.isEmpty() || one.get(0).getDocId() == null ? null : planDoc(one.get(0).getDocId().longValue());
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
            Set<String> ks = new LinkedHashSet<String>();
            for (String k : in.getKinds()) {
                String v = k == null ? "" : k.trim().toUpperCase(java.util.Locale.ROOT);
                if (!ArchiveQueryIntent.KINDS.contains(v)) {
                    throw bad("BAD_FILTER", badFilterMessage());
                }
                ks.add(v);
            }
            p.f.kinds = ks;   // kinds:[](빈 목록)은 '주지 않음'으로 본다 — null 로 남는다
        }
        LocalDate from = strictDate(in.getDateFrom());
        LocalDate to = strictDate(in.getDateTo());
        if (from != null && to != null && (from.isAfter(to) || to.isAfter(from.plusYears(5)))) {
            throw bad("BAD_FILTER", badFilterMessage());
        }
        p.f.from = from == null ? null : from.toString();
        p.f.to = to == null ? null : to.toString();
        String fo = blankToNull(in.getFollowOf());
        if (fo != null && validQid(fo) == null) {
            throw bad("BAD_FILTER", badFilterMessage());
        }
        p.followOf = fo;
        String fi = blankToNull(in.getFollowInstitutionId());
        if (fi != null && !INST.matcher(fi).matches()) {
            throw bad("BAD_FILTER", badFilterMessage());
        }
        p.followInst = fo == null ? null : fi;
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
        m = REF_SELC.matcher(id);
        if (m.matches()) {
            Ref r = new Ref();
            r.type = "SELC";
            r.instId = m.group(1);
            r.contractNo = Integer.parseInt(m.group(2));
            r.revNo = Integer.parseInt(m.group(3));
            return r;
        }
        m = REF_PLAN.matcher(id);
        if (m.matches()) {
            Ref r = new Ref();
            r.type = "PLAN";
            r.itemId = Long.parseLong(m.group(1));
            return r;
        }
        m = REF_ATTN.matcher(id);
        if (m.matches()) {
            if (!EventSchedules.EVENTS.contains(m.group(2)) || (!"0".equals(m.group(3)) && ymdIso(m.group(3)) == null)) {
                return null;
            }
            Ref r = new Ref();
            r.type = "ATTN";
            r.bid = m.group(1);
            r.step = m.group(2);
            r.ymd = m.group(3);
            r.no = Integer.parseInt(m.group(4));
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
        x.text = r.getMemoText() == null ? "" : r.getMemoText();
        // 이야기 날짜 — 본문 첫머리 '(yyyy-MM-dd)'가 있으면 그 날, 없으면 저장한 날(KST). '작년' 같은 기간 해석의 기준이다.
        String story = ArchiveText.storyDate(x.text);
        x.date = story != null ? story : ArchiveText.kstDate(r.getSavedAt());
        x.label = r.getSetName();
        return x;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** 값 글 — 빈 조각을 빼고 공백으로 잇는다(AI 답 검증의 '자유 글' 칸). */
    private static String joinFree(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (p != null && !p.isEmpty()) {
                b.append(b.length() == 0 ? "" : " ").append(p);
            }
        }
        return b.toString();
    }

    /** 옛 표기([뉴스 검색]·[뉴스 기사]·[검색 추정]·[AI 추측])도 [AI 추정] 으로 본다(00_공통 — 화면 이름은 [AI 추정] 하나). */
    static boolean aiTag(String note) {
        return note != null && (note.contains("[AI 추정]") || note.contains("[뉴스 검색]") || note.contains("[뉴스 기사]")
                || note.contains("[검색 추정]") || note.contains("[AI 추측]"));
    }

    /** 출처 주소는 http(s)만 — 그 밖(javascript: 등)·너무 긴 값·따옴표·꺾쇠·공백이 든 값은 내지 않는다. */
    static String httpOnly(String u) {
        return u != null && u.length() <= 500 && u.matches("(?i)https?://[^\\s<>\"']+") ? u : null;
    }

    /** 금고 약정 한 줄 → 조각. 편집자 정보는 없다. 언론 보도(PRESS) 근거이거나 비고에 [AI 추정] 표시가 있으면 aiEstimate. */
    private Rec contractRec(ArchiveContractRow r) {
        Rec x = new Rec();
        x.kind = "SELECTION";
        x.instId = r.getInstitutionId();
        x.instName = r.getInstitutionName();
        x.contractNo = r.getContractNo();
        x.revNo = r.getRevNo();
        x.id = "SELC~" + x.instId + "~" + x.contractNo + "~" + x.revNo;
        String term = (r.getTermFrom() == null ? "?" : r.getTermFrom()) + "~" + r.getTermTo();
        x.label = nz(r.getBankName()) + " " + term;
        x.text = nz(x.instName) + " 금고 약정 — " + nz(r.getBankName()) + "(" + nz(r.getRankName()) + "), 기간 " + term
                + ". 출처: " + nz(r.getSrcKindName()) + (r.getSrcNo() == null ? "" : " " + r.getSrcNo())
                + ". 확인일 " + nz(r.getCheckedDate()) + (r.getNote() == null ? "" : ". 비고: " + r.getNote());
        x.date = r.getTermFrom() != null && r.getTermFrom().length() >= 10 ? r.getTermFrom() : r.getCheckedDate();
        x.at = r.getSavedAt();
        x.author = r.getSrcKindName();
        x.team = null;
        x.stage = null;
        x.aiEstimate = "PRESS".equals(r.getSrcKind()) || aiTag(r.getNote());
        x.sourceUrl = httpOnly(r.getSrcUrl());
        x.bank = r.getBankName();
        x.termFrom = r.getTermFrom() != null && r.getTermFrom().length() >= 10 ? r.getTermFrom().substring(0, 10) : null;
        x.termTo = r.getTermTo() != null && r.getTermTo().length() >= 10 ? r.getTermTo().substring(0, 10) : null;
        x.currency = currencyOf(r.getNote());
        x.rankCd = r.getRankCd();
        // 출처 종류·등급 코드명(공고·1금고 …)은 모든 줄에 흔해 쉬운 일치가 되므로 값 글에서 뺀다(security F-1)
        x.free = joinFree(r.getBankName(), r.getTermFrom(), r.getTermTo(), r.getSrcNo(), r.getCheckedDate(), r.getNote());
        return x;
    }

    /** 비고의 통화 구분 — '[외화]'(또는 '외화 금고')·'[원화]'. 둘 다이거나 없으면 null. 비고 형식은 데이터 확인 대기. */
    static String currencyOf(String note) {
        String n = note == null ? "" : note;
        boolean fx = n.contains("[외화]") || n.contains("외화 금고");
        boolean krw = n.contains("[원화]");
        return fx == krw ? null : fx ? "외화" : "원화";
    }

    /** 12-22 사용자 1번안 — '작년 선정 은행' 류 답의 첫 문장. 서버가 약정 기록으로만 만든다. */
    static final class Lead {
        final String text;
        final List<String> refs;

        Lead(String text, List<String> refs) {
            this.text = text;
            this.refs = refs;
        }
    }

    static Lead selectionLead(List<Rec> rows, String from, String to, String label, String today) {
        if (from == null || to == null || today == null || label == null || label.contains("·")) {
            return null;
        }
        String asked = label.replaceAll("\\(.*?\\)", "").trim();     // '작년(2025)' → '작년'
        if (asked.isEmpty()) {
            return null;
        }
        LinkedHashSet<String> pastBanks = new LinkedHashSet<String>();
        LinkedHashSet<String> nowBanks = new LinkedHashSet<String>();
        LinkedHashSet<String> refs = new LinkedHashSet<String>();
        for (Rec r : rows) {
            if (!"SELECTION".equals(r.kind) || r.termFrom == null || r.bank == null || r.bank.trim().isEmpty()
                    || !"FIRST".equals(r.rankCd) || "외화".equals(r.currency)) {
                continue;
            }
            String hi = r.termTo == null ? "9999-12-31" : r.termTo;
            if (r.termFrom.compareTo(to) <= 0 && hi.compareTo(from) >= 0) {      // 질문 기간과 약정 기간이 겹침
                pastBanks.add(r.bank.trim());
                refs.add(r.id);
            }
            if (r.termFrom.compareTo(today) <= 0 && hi.compareTo(today) >= 0) {  // 오늘 유효
                nowBanks.add(r.bank.trim());
                refs.add(r.id);
            }
        }
        if (pastBanks.size() != 1 || nowBanks.size() != 1) {
            return null;     // 기록이 없거나 둘 이상이면 단정 문장을 만들지 않는다
        }
        String a = pastBanks.iterator().next();
        String b = nowBanks.iterator().next();
        String selResult = ArchiveCatalog.term("sel_result");
        String operating = ArchiveCatalog.term("operating");
        String text = a.equals(b)
                ? asked + " " + selResult + " " + a + iMyeo(a) + " " + ArchiveCatalog.term("now_also") + " " + a + iGa(a) + " " + operating + "."
                : asked + " " + selResult + " " + a + iMyeo(a) + " " + ArchiveCatalog.term("now_is") + " " + b + iGa(b) + " " + operating + ".";
        return new Lead(text, new ArrayList<String>(refs));
    }

    private static boolean hasBatchim(String s) {
        char c = s.charAt(s.length() - 1);
        return c >= 0xAC00 && c <= 0xD7A3 && (c - 0xAC00) % 28 != 0;
    }

    private static String iMyeo(String s) {
        return hasBatchim(s) ? "이며" : "며";
    }

    private static String iGa(String s) {
        return hasBatchim(s) ? "이" : "가";
    }

    /** 사업계획 항목 → 조각. */
    private Rec planRec(ArchivePlanRow r) {
        Rec x = new Rec();
        x.kind = "PLAN";
        x.itemId = r.getItemId();
        x.docId = r.getDocId();
        x.id = "PLAN~" + r.getItemId();
        x.instId = r.getInstitutionId();
        x.instName = r.getInstitutionName();
        String amt = r.getBudgetAmount() == null ? null : r.getBudgetAmount().stripTrailingZeros().toPlainString();
        x.label = r.getItemName();
        String docT = nz(r.getDocTitle());
        boolean titleHasInst = x.instName != null && !x.instName.isEmpty() && docT.startsWith(x.instName);   // 문서명이 기관명으로 시작하면 앞 기관명은 생략
        x.text = (titleHasInst ? "" : nz(x.instName) + " ") + docT + "("+ r.getPeriodFrom() + "~" + r.getPeriodTo() + ") — "
                + nz(r.getItemName()) + (r.getContent() == null ? "" : ": " + r.getContent())
                + (amt == null ? "" : ". 예산 " + amt + nz(r.getBudgetUnitName()))
                + (r.getBudgetYears() == null ? "" : ". 연도 " + r.getBudgetYears())
                + (r.getNote() == null ? "" : ". 비고: " + r.getNote());
        x.date = r.getCheckedOn();
        x.at = null;
        x.author = null;
        x.team = null;
        x.stage = null;
        x.no = r.getRowNo() == null ? 0 : r.getRowNo().intValue();
        x.free = joinFree(r.getItemName(), r.getContent(), amt == null ? null : amt + nz(r.getBudgetUnitName()),
                r.getBudgetYears() == null ? null : String.valueOf(r.getBudgetYears()), r.getNote());
        return x;
    }

    static String ymdIso(String ymd) {
        if (ymd == null || ymd.length() != 8) {
            return null;
        }
        try {
            return LocalDate.parse(ymd.substring(0, 4) + "-" + ymd.substring(4, 6) + "-" + ymd.substring(6, 8)).toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String attStr(Object o) {
        return o instanceof String && !((String) o).trim().isEmpty() ? ((String) o).trim() : null;
    }

    private static String word(Map<String, String> w, Object code) {
        String v = code instanceof String ? w.get(code) : null;
        return v == null ? "미정" : v;
    }

    /** 행사별 일정 한 줄 → 조각. 서버 값만(시각·장소·참석 코드·부서 이름). 일정 메모·담당자 이름·저장자는 싣지 않는다. 칸 제한 줄은 null. */
    static Rec attendRec(Map<?, ?> m) {
        if (!Boolean.TRUE.equals(m.get("in_scope"))) {
            return null;
        }
        String bid = attStr(m.get("bid_case_id"));
        String ev = attStr(m.get("event_cd"));
        String inst = attStr(m.get("institution_id"));
        if (bid == null || inst == null || ev == null || !EventSchedules.EVENTS.contains(ev)) {
            return null;
        }
        String date = attStr(m.get("plan_date"));
        String day = date != null && date.length() >= 10 ? date.substring(0, 10) : null;
        Object br = m.get("base_rev");
        int rev = br instanceof Number ? ((Number) br).intValue() : 0;
        String time = attStr(m.get("start_time"));
        String place = attStr(m.get("place"));
        List<String> depts = new ArrayList<String>();
        Object dn = m.get("attend_dept_names");
        if (dn instanceof List) {
            for (Object o : (List<?>) dn) {
                if (attStr(o) != null) {
                    depts.add(attStr(o));
                }
            }
        }
        Rec x = new Rec();
        x.kind = ATTEND;
        x.bid = bid;
        x.step = ev;
        x.stage = ev;
        x.no = rev;
        x.instId = inst;
        x.instName = attStr(m.get("institution_name"));
        x.id = "ATTN~" + bid + "~" + ev + "~" + (day == null ? "0" : day.replace("-", "")) + "~" + rev;
        String label = EventSchedules.LABEL.get(ev);
        x.label = label;
        x.date = day;
        x.text = nz(x.instName) + " " + label + " 일정 — 날짜 " + (day != null ? day : Boolean.TRUE.equals(m.get("tbd")) ? "미정" : "미입력")
                + ", 시각 " + (time == null ? "미입력" : time) + ", 장소 " + (place == null ? "미입력" : place)
                + ". 우리 은행 참석자: 대표 " + word(ATTEND_WORD, m.get("attend_ceo")) + ", 본부장 " + word(ATTEND_WORD, m.get("attend_exec_head"))
                + ", 부장 " + word(ATTEND_WORD, m.get("attend_dept_head")) + (depts.isEmpty() ? "" : "(" + String.join("·", depts) + ")")
                + ". 상태: " + word(EVENT_STATUS_WORD, m.get("event_status")) + ".";
        x.free = joinFree(day, time, place, String.join(" ", depts));
        return x;
    }

    /** 질문 기간 → 목록 API 창(각 ≤366일, 최신부터, 최대 ATTEND_WINDOWS). 기간이 없으면 오늘-245 ~ 오늘+120 한 창. */
    static List<String[]> attendWindows(String from, String to, String today) {
        int span = EventSchedules.MAX_RANGE_DAYS - 1;
        LocalDate hi;
        LocalDate lo;
        if (from == null && to == null) {
            hi = LocalDate.parse(today).plusDays(EventSchedules.DEFAULT_AHEAD_DAYS);
            lo = hi.minusDays(span);
        } else {
            hi = to != null ? LocalDate.parse(to) : LocalDate.parse(from).plusDays(span);
            lo = from != null ? LocalDate.parse(from) : hi.minusDays(span);
        }
        List<String[]> out = new ArrayList<String[]>();
        LocalDate b = hi;
        while (!b.isBefore(lo) && out.size() < ATTEND_WINDOWS) {
            LocalDate a = b.minusDays(span);
            if (a.isBefore(lo)) {
                a = lo;
            }
            out.add(new String[]{a.toString(), b.toString()});
            b = a.minusDays(1);
        }
        return out;
    }

    /** 예정일 없는('~0~') 일정을 다시 열 때의 창 — 검색(buildPool)이 질문 기간 없이 쓴 첫 창과 같아야 같은 줄 집합이고, 같은 요청 안 attendRuns 캐시에도 맞는다(security 12-23 후속). */
    static String[] attendUndatedWindow(String today) {
        return attendWindows(null, null, today).get(0);   // from·to 가 없으면 항상 창이 1개 이상
    }

    /** 변경 이유 틀은 메모·회의록용 — 일정 조각은 넣지 않는다(ArchiveChangeAnswer 369·515행이 비메모를 '이사회 회의록'으로 이름 붙인다). */
    private static List<Rec> withoutAttend(List<Rec> recs) {
        List<Rec> out = new ArrayList<Rec>();
        for (Rec r : recs) {
            if (!ATTEND.equals(r.kind)) {
                out.add(r);
            }
        }
        return out;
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

    /**
     * 권한을 먼저 거른 조각 모음. 본문(옛 요청)이 종류를 정했으면(FILTER) 그 밖의 종류는 읽지 않는다. 질문에서 읽은 종류(QUESTION)는 '넓히기'를 위해
     * 모든 종류를 모아 두고 순위 단계에서 거른다. 기관·기간은 읽은 뒤 거른다(메모 상한은 이 거르기를 지난 기록만 센다).
     * 금고 약정·사업계획은 {@code map} 권한이 없으면 아예 읽지 않는다.
     */
    private Pool buildPool(Ctx c, ArchiveQueryIntent.Intent it) {
        Pool pool = new Pool();
        boolean strict = ArchiveQueryIntent.FILTER.equals(it.kindSource);
        if ((!strict || it.kindOk("MEMO")) && !c.ext) {   // 전산·디자이너는 메모 행을 읽지도 않는다(security M-1)
            int cap = settings.getMemoCap();
            int offset = 0;
            int scanned = 0;
            int kept = 0;
            boolean stop = false;
            while (!stop) {
                List<ArchiveMemoRow> page = mapper.selectMemos(it.singleInst(), null, null, new RowBounds(offset, MEMO_PAGE));
                boolean full = page.size() >= MEMO_PAGE;
                for (ArchiveMemoRow r : page) {
                    scanned++;
                    if (c.canSee(r.getBidCaseId())) {   // 권한 먼저 — 건마다 한 번만 판정한다
                        Rec rec = memoRec(r);
                        if (it.instOk(rec.instId) && it.inPeriod(rec.date)) {   // 기관·기간(이야기 날짜 기준)은 권한 뒤에 거른다
                            if (kept >= cap) {          // 상한은 권한을 통과한 기록만 센다 — 권한 밖 기록은 상한·truncated 에 영향이 없다
                                pool.truncated = true;
                                stop = true;
                                break;
                            }
                            pool.recs.add(rec);
                            kept++;
                        }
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
        if ((!strict || it.kindOk("MINUTES")) && c.minutesOk && !c.ext) {
            boolean viewAll = minutesAccess.isHeadGrade(c.me);   // BoardMinutesService.list 와 같다 — SQL 전체는 부장급만
            List<String> team = viewAll ? null : minutesAccess.listTeamOf(c.me);
            String since = minutesAccess.uploaderSince();
            String today = Times.todayKst();
            int offset = 0;
            int scanned = 0;
            int accepted = 0;
            while (true) {
                List<BoardMinutes> page = mapper.selectMinutesHeads(c.me.getEmpNo(), viewAll, team, since, today, it.singleInst(),
                        it.from, it.to, new RowBounds(offset, MINUTES_PAGE));
                boolean full = page.size() >= MINUTES_PAGE;
                boolean stop = false;
                for (BoardMinutes h : page) {
                    scanned++;
                    if (!it.instOk(h.getInstitutionId())) {
                        if (scanned >= MINUTES_SCAN_MAX) {
                            pool.truncated = true;
                            stop = true;
                            break;
                        }
                        continue;
                    }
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
        if ((!strict || it.kindOk("SELECTION")) && c.mapOk()) {
            List<ArchiveContractRow> rows = mapper.selectContracts(it.singleInst(), null, new RowBounds(0, CONTRACT_CAP + 1));
            int n = 0;
            for (ArchiveContractRow r : rows) {
                if (n >= CONTRACT_CAP) {
                    pool.truncated = true;
                    break;
                }
                n++;
                if (it.instOk(r.getInstitutionId()) && (it.overlaps(r.getTermFrom(), r.getTermTo()) || it.inPeriod(r.getCheckedDate()))) {
                    pool.recs.add(contractRec(r));
                }
            }
        }
        if ((!strict || it.kindOk("PLAN")) && c.mapOk()) {
            int cap = settings.getPlanCap();
            List<ArchivePlanRow> rows = mapper.selectPlanItems(it.singleInst(), null, null, new RowBounds(0, cap + 1));
            int n = 0;
            for (ArchivePlanRow r : rows) {
                if (n >= cap) {
                    pool.truncated = true;   // 권한이 메뉴 하나로 전부 열리거나 전부 막히므로 권한 전 자르기 신호 문제(L-1)가 없다
                    break;
                }
                n++;
                String a = r.getPeriodFrom() == null ? null : r.getPeriodFrom() + "-01-01";
                String b = r.getPeriodTo() == null ? null : r.getPeriodTo() + "-12-31";
                if (it.instOk(r.getInstitutionId()) && it.overlaps(a, b)) {
                    pool.recs.add(planRec(r));
                }
            }
        }
        // NEXT 233 1-b — 질문에 일정·참석 낱말이 있을 때만(전 종류·넓히기·예시 질문에는 들지 않는다 — 기존 질문의 답이 바뀌지 않게). 판정은 원 화면 함수가 한다.
        if (it.kinds.contains(ATTEND) && c.attendOk()) {
            Set<String> seen = new HashSet<String>();
            int n = 0;
            outer:
            for (String[] w : attendWindows(it.from, it.to, Times.todayKst())) {
                for (Rec r : c.attendRows(w[0], w[1])) {
                    if (!seen.add(r.id) || !it.instOk(r.instId)) {
                        continue;
                    }
                    boolean inP = r.date == null ? it.from == null && it.to == null : it.inPeriod(r.date);
                    if (!inP) {
                        continue;
                    }
                    if (n >= ATTEND_CAP) {
                        pool.truncated = true;
                        break outer;
                    }
                    pool.recs.add(r);
                    n++;
                }
            }
            if (c.attendTruncated) {
                pool.truncated = true;
            }
        }
        return pool;
    }

    /** 이 종류들만 남긴다(종류 거르기가 없으면 전부). */
    private static List<Rec> ofKinds(List<Rec> recs, ArchiveQueryIntent.Intent it) {
        List<Rec> out = new ArrayList<Rec>();
        for (Rec r : recs) {
            if (it.kindOk(r.kind)) {
                out.add(r);
            }
        }
        return out;
    }

    private static final Comparator<Rec> BY_DATE_DESC = new Comparator<Rec>() {
        @Override
        public int compare(Rec a, Rec b) {
            String da = a.date == null ? "" : a.date;
            String db = b.date == null ? "" : b.date;
            int c = db.compareTo(da);
            return c != 0 ? c : a.id.compareTo(b.id);
        }
    };

    /**
     * 순위 — 남은 낱말로 매긴다. 0건이고 질문에서 기관·종류를 읽었으면 '최근 순 보기'(browse)로 그 범위 전부를 날짜 내림차순으로.
     * 해석이 없으면(또는 본문 거르기뿐이면) 예전과 같다.
     */
    private static List<Rec> matchedOf(List<Rec> recs, List<String> toks, ArchiveQueryIntent.Intent it) {
        List<Rec> r = toks.isEmpty() ? new ArrayList<Rec>() : rank(recs, toks);
        // 최근 순 보기는 남은 내용어가 하나도 없을 때만 — 내용어가 있는데 안 맞으면 '찾지 못함'이다(사용자 12-20, qa P1-2)
        if (r.isEmpty() && toks.isEmpty() && it.fromQuestion() && !recs.isEmpty()) {
            r = new ArrayList<Rec>(recs);
            Collections.sort(r, BY_DATE_DESC);
            it.browse = true;
        }
        return r;
    }

    static List<Rec> rank(List<Rec> recs, List<String> toks) {
        List<Rec> out = new ArrayList<Rec>();
        List<String> lows = new ArrayList<String>(recs.size());
        for (Rec r : recs) {
            lows.add(r.text == null ? "" : r.text.toLowerCase(java.util.Locale.ROOT));
        }
        Map<String, Double> w = ArchiveText.idfWeights(toks, lows);
        for (int i = 0; i < recs.size(); i++) {
            Rec r = recs.get(i);
            r.score = ArchiveText.score(toks, r.text);
            if (r.score > 0) {
                r.wscore = ArchiveText.weightedScore(toks, w, lows.get(i));
                out.add(r);
            }
        }
        Collections.sort(out, new Comparator<Rec>() {
            @Override
            public int compare(Rec a, Rec b) {
                if (a.score != b.score) {
                    return b.score - a.score;
                }
                if (Math.abs(a.wscore - b.wscore) > 1e-9) {
                    return a.wscore < b.wscore ? 1 : -1;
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

    /**
     * 발췌 문장 — 금고 약정·사업계획은 한 줄이 짧은 구조라 SOURCE_MAX 안이면 통째로 싣는다(비고의 [AI 추정] 태그 바로 뒤에서 잘리지 않게).
     * 넘치면 비고 앞에서 끊는다. 메모·회의록은 예전처럼 낱말 둘레 발췌.
     */
    private static String extractText(Rec r, List<String> toks) {
        if (!"SELECTION".equals(r.kind) && !"PLAN".equals(r.kind) && !ATTEND.equals(r.kind)) {
            return ArchiveText.snippet(r.text, toks);
        }
        String s = r.text == null ? "" : r.text.replaceAll("\\s+", " ").trim();
        if (s.length() <= ArchiveLlm.SOURCE_MAX) {
            return s;
        }
        int note = s.indexOf(". 비고: ");
        if (note > 0 && note <= ArchiveLlm.SOURCE_MAX) {
            return s.substring(0, note) + "…";
        }
        return ArchiveText.snippet(r.text, toks);
    }

    private static Ans extract(List<Rec> matched, List<String> toks, String from, String to, String label, int limit) {
        List<Sent> sents = new ArrayList<Sent>();
        for (int i = 0; i < matched.size() && i < limit; i++) {
            Rec r = matched.get(i);
            sents.add(new Sent(selectionLead(r, from, to, label) + extractText(r, toks), Collections.singletonList(r.id)));
        }
        return new Ans("EXTRACT", sents, null);
    }

    /**
     * 금고 약정 발췌의 머리말 — 질문에 기간이 있을 때만. 약정 시작 연도를 밝혀 '그 해에 선정됐다'로 읽히지 않게 한다(사용자 12-21).
     * 서버가 만든 글이다(기록 값은 시작 연도뿐). 약정 기간이 질문 기간과 겹칠 때만 '에도 유효'를 붙인다(확인일만 기간에 든 줄에는 붙이지 않는다).
     */
    static String selectionLead(Rec r, String from, String to, String label) {
        if (r == null || !"SELECTION".equals(r.kind) || (from == null && to == null)) {
            return "";
        }
        String asked = label != null && !label.isEmpty() ? label : nz(from) + "~" + nz(to);
        String lo = r.termFrom == null ? "0000-00-00" : r.termFrom;
        String hi = r.termTo == null ? "9999-12-31" : r.termTo;
        boolean overlap = (to == null || lo.compareTo(to) <= 0) && (from == null || hi.compareTo(from) >= 0);
        if (r.termFrom == null) {
            String unknown = ArchiveCatalog.term("unknown_start");
            return overlap ? unknown + " · " + asked + ArchiveCatalog.term("valid_in") + " — " : unknown + " — ";
        }
        String y = r.termFrom.substring(0, 4);
        boolean startsInside = (from == null || r.termFrom.compareTo(from) >= 0) && (to == null || r.termFrom.compareTo(to) <= 0);
        String started = ArchiveCatalog.term("started_contract");
        return startsInside || !overlap ? y + started + " — " : y + started + " · " + asked + ArchiveCatalog.term("also_valid_in") + " — ";
    }

    /** 예시 답을 쓰는가 — 예시 답 파일이 있고 AI 답(llm)이 꺼져 있을 때만(security A-2). 검색·다시 열기·예시 질문 목록이 같은 조건이다. */
    private boolean demoOn() {
        return demo.available() && !settings.isLlm();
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
        // 질문 해석 — '작년' 은 묻는 날(KST) 기준 전년(사용자 12-20). 본문 거르기가 있으면 그 값이 먼저다. 해석은 편의이지 권한이 아니다(권한은 buildPool 이 먼저 건다).
        LocalDate today = LocalDate.parse(Times.todayKst());
        Follow fw = follow(me, p, today, actor, ui);      // null = 새 질문. 남의·없는 질의면 follow 가 404
        ArchiveQueryIntent.Intent ix = null;
        List<String> inherited = new ArrayList<String>();
        if (fw != null && fw.pick) {
            ix = intent.readWithInstitution(fw.effective, today, fw.instId);
            if (ix == null) {
                fw.pick = false;                          // 사전에서 사라진 기관 — 일반 이어받기로
            } else {
                p.question = fw.effective;                // 이 질의의 질문 = 기관 이름 + 직전 질문(저장·순위·AI 모두 이 글)
                p.presetId = null;
            }
        }
        if (ix == null) {
            ix = intent.read(p.question, today, p.f);
        }
        if (fw != null && !fw.pick && !fw.expired && settings.isFollowContext()) {
            List<String> own = ArchiveQueryIntent.residual(ArchiveText.tokens(p.question), ix);
            if (ix.unmatchedInstitution != null) {
                own.remove(ix.unmatchedInstitution);
            }
            inherited = intent.inherit(ix, fw.parentIntent, fw.parentTerms, own.isEmpty());
            if (!inherited.isEmpty()) {
                p.question = effectiveQuestion(ix, inherited, fw.parentTerms, p.question);   // 저장·다시 열기·AI 가 이어받은 기관·핵심 낱말을 알도록
                p.presetId = null;
            }
        }
        boolean linked = fw != null && (fw.pick || !inherited.isEmpty());
        Ctx c = new Ctx(me, minutesOk(actor));
        List<String> toks = ArchiveText.tokens(p.question);
        List<String> rankToks = ArchiveQueryIntent.residual(toks, ix);
        if (ix.unmatchedInstitution != null) {
            rankToks.remove(ix.unmatchedInstitution);   // 못 찾은 기관 낱말은 intent.unmatched_institution 에만 — terms 에 '(찾지 못함)'으로 또 나오지 않게
        }
        String reason = fw != null && fw.pick ? null : clarifyReason(ix, rankToks);
        boolean blockSearch = reason != null && settings.isClarifyAll();   // 기관을 못 정하면 다른 기관 기록으로 넓혀 답하지 않는다(사용자 12-21 ④⑤)
        // 사용자 12-21 ④ — 기관이 하나로 정해지고 메모·회의록(또는 종류 없음)을 물으면 '제안 준비 이력'을 먼저 본다(제안 준비이력 화면과 같은 판정·범위).
        // 끝난 건 있음 → 답 / 끝난 건 없고 진행 중 목표 건만 보임 → 답 + notice / 둘 다 없음 → NO_HISTORY
        String hist = reason == null && gateApplies(ix) ? history.prepHistory(me, ix.singleInst()) : null;
        boolean noHistory = CaseHistoryService.HIST_NONE.equals(hist);
        boolean inProgress = CaseHistoryService.HIST_IN_PROGRESS.equals(hist);
        Pool pool = noHistory ? new Pool() : buildPool(c, ix);
        List<String> snipToks = rankToks.isEmpty() ? toks : rankToks;
        List<Rec> inKinds = ofKinds(pool.recs, ix);
        List<Cand> cands = clarifyCandidates(me, ix, reason, rankToks, inKinds, pool.recs);
        List<Rec> matched = ix.unmatchedInstitution != null || blockSearch ? new ArrayList<Rec>() : matchedOf(inKinds, rankToks, ix);   // 기관처럼 보이는 낱말이 어느 기관과도 안 맞으면 다른 기관 기록으로 답하지 않는다
        if (ix.unmatchedInstitution == null && !blockSearch && matched.isEmpty() && ArchiveQueryIntent.read(ix.kindSource)) {   // 질문에서 읽은 종류로 0건이면 한 번만 넓힌다
            ix.browse = false;
            // 넓힌 뒤에는 순위로만 찾는다 — browse 로 아무 기록이나 답하지 않는다
            // 종류를 정한 낱말(유찰·선정…)은 순위 낱말에 되돌려 넣고, 그 낱말이 하나도 본문에 없는 기록은 버린다 — '이유' 같은 일반 낱말만으로 무관한 기록이 답이 되지 않게
            List<String> kt = ArchiveQueryIntent.kindTokens(toks, ix);
            List<String> relaxToks = new ArrayList<String>();
            for (String t : toks) {
                if (rankToks.contains(t) || kt.contains(t)) {
                    relaxToks.add(t);
                }
            }
            List<Rec> all = relaxToks.isEmpty() ? new ArrayList<Rec>() : rank(pool.recs, relaxToks);
            if (!kt.isEmpty()) {
                List<Rec> kept = new ArrayList<Rec>();
                for (Rec r : all) {
                    String lt = r.text == null ? "" : r.text.toLowerCase(java.util.Locale.ROOT);
                    for (String k : kt) {
                        if (lt.contains(k.toLowerCase(java.util.Locale.ROOT))) {
                            kept.add(r);
                            break;
                        }
                    }
                }
                all = kept;
            }
            if (!all.isEmpty()) {
                matched = all;
                inKinds = pool.recs;
                ix.kindsRelaxed = true;
                rankToks = relaxToks;
                snipToks = rankToks;
            }
        }
        Map<String, Rec> byId = new HashMap<String, Rec>();
        for (Rec r : pool.recs) {
            byId.put(r.id, r);
        }

        String fallback = null;
        Ans ans = null;
        boolean summaryPending = false;   // 12-22 — 변경 이유 틀의 요약 한 줄 AI 를 폴링 작업으로 보낼 것인가(llm-async)
        if (noHistory) {
            ans = new Ans("NO_HISTORY", new ArrayList<Sent>(), null);   // 인용·AI 호출 없음 — 예시 답보다 먼저
        }
        if (ans == null && demoOn()) {   // AI 답이 켜져 있으면 예시 답(DEMO)은 쓰지 않는다 — 시연도 실제 AI(security A-2)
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
        List<Rec> fed = Collections.emptyList();
        if (ans == null && !cands.isEmpty()) {
            // 되묻기 — 검색 답·AI 호출 없이 '어느 기관인가요?'. 기록 발췌는 하나도 나가지 않는다(인용 0건). 후보는 권한을 통과한 조각의 기관뿐이다.
            ans = new Ans("CLARIFY", new ArrayList<Sent>(), null);
            ix.browse = false;
            matched = new ArrayList<Rec>();
            inKinds = new ArrayList<Rec>();               // 건수(records·matched)도 내지 않는다
        }
        if (ans == null && settings.isChangeFormat() && !blockSearch && ix.unmatchedInstitution == null && ix.singleInst() != null) {
            // 사용자 12-21 — '바뀐 이유' 질문(변경 낱말 + 대상 낱말)은 서버 규칙으로 '1. 바뀐 이유 / 2. 근거' 틀을 낸다(AI 켜짐이어도 이 틀은 서버가 만든다).
            // 그 기관·대상 기록은 EXTRACT_N 으로 자르지 않고 표 상한(ROWS_MAX)만 둔다. 쓸 기록이 없으면 null — 아래 기존 흐름으로 간다.
            List<String> targets = ArchiveChangeAnswer.targetsOf(p.question);
            if (!targets.isEmpty()) {
                Ans ch = ArchiveChangeAnswer.build(withoutAttend(ofKinds(pool.recs, ix)), targets, ArchiveChangeAnswer.labelOf(p.question, targets), p.question);
                if (ch != null) {
                    ans = ch;
                    matched = new ArrayList<Rec>(ch.chg.used);
                    ix.browse = false;
                    if (settings.isLlm() && ArchiveChangeAnswer.hasSummary(ch) && settings.isLlmAsync()) {
                        // 사용자 12-22 — 틀 답(서버 요약 포함)을 먼저 내고 AI 요약 한 줄은 작업으로 보낸다. 모델을 부를 수 없으면 사유를 첫 응답에 바로 싣는다.
                        String sumGate = llm.gateReason();
                        if (sumGate != null) {
                            fallback = sumGate;
                        } else {
                            summaryPending = true;
                        }
                    } else if (settings.isLlm() && ArchiveChangeAnswer.hasSummary(ch)) {
                        // 사용자 12-21 최종 — 틀·인용·표는 서버, '1. 바뀐 이유' 요약 한 줄만 모델. 입력은 표에 든(권한 통과) 기록뿐이다.
                        // 기존 검증(출처·숫자·시점·부정·은행 이름)을 통과해야 채택하고, 아니면 서버 문장을 두고 사유만 남긴다(틀 전체는 그대로).
                        ArchiveLlm.Out so = llm.summarize(me.getEmpNo(), p.question, llmExcluded(toks, ix), sourcesOf(matched), bankNames(), today);
                        fed = recsOf(so.fed, byId);
                        if (so.lines != null && !so.lines.isEmpty()) {
                            StringBuilder sb = new StringBuilder();
                            LinkedHashSet<String> sr = new LinkedHashSet<String>();
                            for (ArchiveLlm.Line l : so.lines) {
                                sb.append(sb.length() == 0 ? "" : " ").append(l.text);
                                sr.addAll(l.refs);
                            }
                            if (ArchiveChangeAnswer.applySummary(ch, sb.toString(), new ArrayList<String>(sr))) {
                                ch.model = so.model;
                                ch.aiSummary = true;
                                ch.aiEstimateInputs = so.aiEstimateInputs;
                            } else {
                                fallback = "UNGROUNDED";
                            }
                        } else {
                            fallback = so.reason == null ? "LLM_ERROR" : so.reason;
                        }
                    }
                }
            }
        }
        boolean aiPending = false;
        if (ans == null && settings.isLlm() && !matched.isEmpty() && settings.isLlmAsync()) {
            // 사용자 12-22 — 발췌 먼저, AI 문장은 나중에. 모델을 부를 수 없으면 사유를 첫 응답에 바로 알리고, 부를 수 있으면 발췌로 저장·응답한 뒤 AI 는 작업으로 보낸다.
            String gate = llm.gateReason();
            if (gate != null) {
                fallback = gate;
            } else {
                aiPending = true;
            }
        } else if (ans == null && settings.isLlm() && !matched.isEmpty()) {
            // AI 답(이 PC Ollama). 조건: 설정 켜짐(내부망 신호면 ArchiveSettings 가 이미 껐다)·후보 1건 이상·예시 답 아님.
            // 예시 답이 숨겨진 경우(DEMO_HIDDEN)도 일반 질문처럼 이 분기를 탄다 — 응답 모양으로 예시 답의 존재가 드러나지 않게(security F-2). 권한을 통과한 조각만 간다.
            // 권한을 통과하고 순위에 든 조각만 보낸다. 작성자·화자 이름은 보내지 않는다. DB 트랜잭션 밖이다. 실패하면 사유만 남기고 발췌 답으로 대체한다.
            ArchiveLlm.Out o = llm.answer(me.getEmpNo(), p.question, llmExcluded(toks, ix), sourcesOf(matched), bankNames(),
                    today, ix.from, ix.to);
            fed = recsOf(o.fed, byId);
            if (o.lines != null && !o.lines.isEmpty()) {
                List<Sent> ss = new ArrayList<Sent>();
                for (ArchiveLlm.Line l : o.lines) {
                    ss.add(new Sent(l.text, l.refs));
                }
                ans = new Ans("LLM", ss, null);
                ans.model = o.model;
                ans.aiEstimateInputs = o.aiEstimateInputs;
            } else {
                fallback = o.reason == null ? "LLM_ERROR" : o.reason;   // LLM_OFF·LLM_BUSY·LLM_TIMEOUT·LLM_ERROR·UNGROUNDED·LLM_UNREACHABLE·LLM_MODEL_MISSING·LLM_MODEL_DENIED
            }
        }
        if (ans == null && !matched.isEmpty()) {
            ans = extract(matched, snipToks, ix.from, ix.to, ix.periodLabel, ix.browse ? BROWSE_N : EXTRACT_N);
        }
        if (ans == null) {
            ans = new Ans("NOT_FOUND", new ArrayList<Sent>(), null);
        }
        if ("EXTRACT".equals(ans.mode) && !settings.isLlm() && fallback == null) {
            fallback = "LLM_OFF";   // 사용자 12-21 — 설정으로 AI 가 꺼져 있으면 화면이 '꺼짐' 띠를 보이게(꺼진 줄 모르고 시연하는 일 방지). 기록 없음·되묻기·이력 없음 답에는 붙이지 않는다
        }

        // 12-22 사용자 1번안 — 금고 선정만 묻고 기간이 있으면 답 첫 문장을 서버가 약정 기록으로 쓴다. 권한(map 메뉴)이 있을 때만.
        if (("EXTRACT".equals(ans.mode) || "LLM".equals(ans.mode)) && ans.chg == null && !ans.sents.isEmpty()
                && !ix.kindsRelaxed && ix.singleInst() != null && ix.kinds.size() == 1 && ix.kinds.contains("SELECTION")
                && ix.from != null && ix.to != null && p.question.contains("선정") && c.mapOk()) {
            List<Rec> rows = new ArrayList<Rec>();
            for (ArchiveContractRow r : mapper.selectContracts(ix.singleInst(), null, new RowBounds(0, CONTRACT_CAP))) {
                rows.add(contractRec(r));      // 질문 기간 밖 현재 약정도 있어야 '현재' 은행을 안다 — 풀은 기간으로 걸러져 있다
            }
            Lead lead = selectionLead(rows, ix.from, ix.to, ix.periodLabel, today.toString());
            if (lead != null) {
                for (Rec r : rows) {
                    if (lead.refs.contains(r.id)) {
                        byId.put(r.id, r);     // 인용 칩·접근 기록(CITE)이 이 줄도 잡도록
                    }
                }
                ans.sents.add(0, new Sent(lead.text, lead.refs));
            }
        }

        List<Rec> cited = citedOf(ans, byId);
        ArchiveQuery q = new ArchiveQuery();
        q.setQueryId(Ids.archiveQuery());
        q.setEmpNo(me.getEmpNo());
        q.setEmpVerified(actor.isVerified() ? 1 : 0);
        q.setQuestion(p.question);
        q.setInstFilter(ix.singleInst());
        q.setKindsFilter(ix.kinds.isEmpty() ? null : ix.kindsCsv());   // 종류를 정하지 않은 질의는 null(거르기 없음) — 넓혔어도 원래 읽은 값을 저장하고 넓힘은 answerJson 의 kinds_relaxed
        q.setFromFilter(ix.from);
        q.setToFilter(ix.to);
        q.setAnswerMode(ans.mode);
        q.setFallbackCd(fallback);
        List<Boolean> hits = termHits(rankToks, matched, ans);
        q.setAnswerJson(answerJson(ans, ix, toks, rankToks, hits, inKinds.size(), matched.size(), cited.size(),
                candIds(cands, ans), linked ? fw.parentId : null, "CLARIFY".equals(ans.mode) ? reason : null, inherited));
        q.setCiteCnt(cited.size());
        q.setModelName(ans.model == null ? null : ans.model.length() > 100 ? ans.model.substring(0, 100) : ans.model);
        q.setElapsedMs((int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - t0) / 1_000_000L));
        q.setScreenId(ui.getScreen());
        q.setButtonId(ui.getButton());
        q.setUiValid(ui.isValid() ? 1 : 0);
        q.setCreatedAt(Times.nowIso());
        List<ArchiveRecorder.Shown> shown = shownOf(cited);
        List<ArchiveRecorder.Shown> fedShown = shownOf(fed);   // 모델에 보낸 기록(답이 버려져 발췌로 대체됐어도 남긴다 — security N-3)
        String followId = linked ? fw.parentId : null;   // ARCHIVE_ACT FOLLOW OK 는 실제로 이었을 때만
        try {
            recorder.saveSearch(q, shown, fedShown, followId, actor, ui);
        } catch (DuplicateKeyException e) {   // 16자리 hex 충돌 — 한 번만 새 id 로 다시(L-6)
            q.setQueryId(Ids.archiveQuery());
            recorder.saveSearch(q, shown, fedShown, followId, actor, ui);
        }
        aiPending = (aiPending || summaryPending) && "EXTRACT".equals(ans.mode) && !cited.isEmpty();
        if (aiPending) {
            // Actor·Ui 는 값만 든 불변 객체(요청 객체 참조 없음) — 그대로 넘겨도 요청이 끝난 뒤 안전하다.
            // 변경 이유 틀이면 모델 입력은 표에 든 기록(matched = chg.used), 일반 답이면 인용한 기록(cited). 인용 번호(cite_id)는 어느 쪽이든 cited 순서다.
            // 사용자 12-22 — 회의록만 인용한 일반 답은 요약 뒤에 '2. 상세 내용' 주제별 정리(2단계)를 이어 부른다(llm-detail 설정 뒤, 기본 꺼짐).
            boolean detail = !summaryPending && settings.isLlmDetail() && allMinutes(cited);
            submitAi(q.getQueryId(), me.getEmpNo(), p.question, llmExcluded(toks, ix), cited, summaryPending ? matched : cited,
                    summaryPending, detail, today, ix.from, ix.to, actor, ui);
        }

        String interp = "CLARIFY".equals(ans.mode) ? null : ArchiveQueryIntent.interpretation(ix.shownNames(), ix.instIds.size(), ix.kinds,
                ix.from, ix.to, ix.periodLabel, rankToks, ix.kindsRelaxed, ix.browse, ix.prevRound);
        if (ans.chg != null && ans.chg.interp != null) {
            interp = ans.chg.interp;   // 12-21 — 변경 이유 틀이면 기존 칩 문장 대신 '○○ 가산금리가 바뀐 이유로 이해하고 찾았습니다.'
        }
        Map<String, Object> out = view(q.getQueryId(), ans, cited, snipToks, fallback, interp, noHistoryMessage(ix.shownNames(), ans));
        // 사용자 12-21 Q1 — 진행 중인 제안이 있는 기관이면 답 위에 알림(해석 한 줄과 따로). 문구 끝 조사는 해석 문장과 같은 방식.
        String notice = null;
        if (inProgress && !ix.shownNames().isEmpty() && !"CLARIFY".equals(ans.mode)) {
            String nm = ix.shownNames().get(0);
            notice = nm + ArchiveQueryIntent.eunNeun(nm) + " 진행 중인 제안이 있습니다.";
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> answerView = (Map<String, Object>) out.get("answer");
        answerView.put("notice", notice);
        answerView.put("ai_pending", Boolean.valueOf(aiPending));
        answerView.put("ai_poll", aiPending ? "/archive/answers/" + q.getQueryId() + "/ai" : null);
        Map<String, Object> ixView = ix.view();
        ixView.put("terms", termsView(rankToks, hits));
        out.put("intent", ixView);
        // matched = 조건(기관·종류·기간)에 든 수(browse 면 조건에 든 전부), shown = 답에 보인(인용한) 수
        out.put("counts", map("records", Integer.valueOf(inKinds.size()), "matched", Integer.valueOf(matched.size()),
                "shown", Integer.valueOf(cited.size())));
        out.put("truncated", Boolean.valueOf(pool.truncated));
        if ("CLARIFY".equals(ans.mode)) {
            List<Object> cv = new ArrayList<Object>();
            for (Cand x : cands) {
                cv.add(map("institution_id", x.id, "institution_name", x.name));
            }
            out.put("clarify", map("need", "INSTITUTION", "candidates", cv, "reason", reason, "reason_text", reasonText(reason, ix)));
        }
        if (fw != null) {
            out.put("follow_status", fw.expired ? "EXPIRED" : linked ? "INHERITED" : "NONE");
        }
        if (linked) {
            out.put("follow_of", fw.parentId);
            out.put("question", p.question);              // 실제로 찾은 질문(다시 열기 응답의 question 과 같은 키)
            out.put("inherited", map("kind", fw.pick ? "CLARIFY_PICK" : "CONTEXT", "dims", inherited,
                    "message", fw.pick ? "앞 질문을 " + ix.shownNames().get(0) + " 기준으로 이어서 찾았습니다." : inheritedMessage(ix, inherited, fw.parentTerms)));
        }
        return out;
    }

    /** 첫 응답에 보인 기록만 모델 입력으로 보내는 AI 작업. 결과 문장은 메모리 보관소에만, 감사(보낸 기록·결과)는 DB 에.
     *  summary=true 면 변경 이유 틀의 요약 한 줄(llm.summarize) — 질의 모드는 EXTRACT 그대로, 결과 kind=SUMMARY. */
    private void submitAi(final String qid, final String empNo, final String question, final List<String> excluded,
                          final List<Rec> cited, final List<Rec> input, final boolean summary, final boolean detail,
                          final LocalDate today, final String from, final String to,
                          final Actor actor, final BoardUiIds.Ui ui) {
        final List<ArchiveLlm.Source> src = sourcesOf(input);
        final List<String> banks = bankNames();
        final Map<String, Rec> byId = new HashMap<String, Rec>();
        final Map<String, String> citeIds = new LinkedHashMap<String, String>();
        final Set<String> estimate = new HashSet<String>();
        for (Rec r : cited) {
            byId.put(r.id, r);
            citeIds.put(r.id, "c" + (citeIds.size() + 1));   // view() 의 cite_id 번호와 같은 순서
            if (r.aiEstimate) {
                estimate.add(r.id);
            }
        }
        for (Rec r : input) {
            byId.put(r.id, r);   // 감사(LLM_FEED)용 — cited 밖 입력이 있어도 보낸 기록은 남긴다
        }
        final java.util.concurrent.atomic.AtomicBoolean audited = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.concurrent.atomic.AtomicReference<List<ArchiveRecorder.Shown>> fedSeen =
                new java.util.concurrent.atomic.AtomicReference<List<ArchiveRecorder.Shown>>(Collections.<ArchiveRecorder.Shown>emptyList());
        aiJobs.submitStaged(qid, empNo, new ArchiveAiJobs.Staged() {
            @Override
            public ArchiveAiJobs.Result call(java.util.function.Consumer<ArchiveAiJobs.Result> publish) {
                ArchiveLlm.Out o = summary
                        ? llm.summarize(empNo, question, excluded, src, banks, today)             // 쿨다운·동시 1건·검증은 기존 그대로
                        : llm.answer(empNo, question, excluded, src, banks, today, from, to);
                List<ArchiveRecorder.Shown> fedShown = shownOf(recsOf(o.fed, byId));
                fedSeen.set(fedShown);   // 이 뒤에서 예외가 나도 실패 감사가 보낸 기록을 남기게(security N-3)
                boolean ok = o.lines != null && !o.lines.isEmpty();
                String reason = ok ? null : o.reason == null ? "LLM_ERROR" : o.reason;
                List<Object> ss = new ArrayList<Object>();
                if (ok) {
                    if (summary) {
                        // 동기 경로와 같은 모양 — 문장 이음·인용 합집합. 인용 번호가 하나도 없으면 applySummary 처럼 채택하지 않는다.
                        StringBuilder sb = new StringBuilder();
                        LinkedHashSet<String> refs = new LinkedHashSet<String>();
                        for (ArchiveLlm.Line l : o.lines) {
                            sb.append(sb.length() == 0 ? "" : " ").append(l.text);
                            refs.addAll(l.refs);
                        }
                        ss.add(sentenceOf(sb.toString(), refs, citeIds, estimate));
                        if (((List<?>) ((Map<?, ?>) ss.get(0)).get("cite_ids")).isEmpty()) {
                            ok = false;
                            reason = "UNGROUNDED";
                            ss.clear();
                        }
                    } else {
                        for (ArchiveLlm.Line l : o.lines) {
                            ss.add(sentenceOf(l.text, l.refs, citeIds, estimate));
                        }
                    }
                }
                audited.set(true);   // 결과 감사는 한 번만 — 아래가 실패해도 실패 감사로 다시 쓰지 않는다(같은 DB 오류 되풀이 방지)
                try {
                    recorder.saveAiOutcome(qid, fedShown, ok, summary || !ok ? "EXTRACT" : "LLM", reason, ok ? o.model : null, actor, ui);
                } catch (RuntimeException e) {
                    return ArchiveAiJobs.Result.fail("LLM_ERROR");   // 감사를 못 남기면 AI 문장을 내보내지 않는다
                }
                if (!ok) {
                    return ArchiveAiJobs.Result.fail(reason);
                }
                ArchiveAiJobs.Result first = new ArchiveAiJobs.Result("DONE", null, o.model, ss, o.aiEstimateInputs, summary ? "SUMMARY" : "SENTENCES");
                if (!detail) {
                    return first;
                }
                first = first.withDetail("PENDING", null, null);
                publish.accept(first);   // 폴링이 요약을 먼저 받는다
                return detailStage(first, qid, empNo, question, excluded, src, banks, today, byId, citeIds, estimate, actor, ui);
            }
        }, why -> {
            // 풀 거부(LLM_BUSY)·작업 예외(LLM_ERROR) — 동기 경로처럼 질의 행 사유와 AI_ANSWER FAIL 을 남긴다. 예외는 ArchiveAiJobs 가 삼킨다.
            if (!audited.getAndSet(true)) {
                recorder.saveAiOutcome(qid, fedSeen.get(), false, "EXTRACT", why, null, actor, ui);
            }
        });
    }

    /** 인용이 비어 있지 않고 모두 회의록(MINUTES)인가 — 상세 정리(2단계)의 적용 조건. */
    private static boolean allMinutes(List<Rec> cited) {
        if (cited == null || cited.isEmpty()) {
            return false;
        }
        for (Rec r : cited) {
            if (!"MINUTES".equals(r.kind)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 2단계 — 요약(first)은 이미 폴링에 나갔다. 상세 정리를 부르고 성공하면 DONE+details, 실패·근거 없음이면 FAILED(요약은 그대로).
     * 상세 호출의 예외는 여기서 삼킨다(요약을 잃지 않게). 감사(보낸 기록·AI_DETAIL)를 못 남기면 상세를 내보내지 않는다.
     */
    private ArchiveAiJobs.Result detailStage(ArchiveAiJobs.Result first, String qid, String empNo, String question, List<String> excluded,
                                             List<ArchiveLlm.Source> src, List<String> banks, LocalDate today, Map<String, Rec> byId,
                                             Map<String, String> citeIds, Set<String> estimate, Actor actor, BoardUiIds.Ui ui) {
        List<ArchiveRecorder.Shown> fed = Collections.emptyList();
        List<Object> dv = new ArrayList<Object>();
        ArchiveLlm.Out d = null;
        try {
            d = llm.detail(empNo, question, excluded, src, banks, today);
        } catch (RuntimeException e) {
            LOG.warn("archive-ai detail failed: cause={}", e.getClass().getSimpleName());
        } catch (Error e) {   // 모델 호출 중 Error 여도 AI_DETAIL 행은 남긴다(security F-4)
            LOG.warn("archive-ai detail failed: cause={}", e.getClass().getSimpleName());
        }
        if (d != null) {
            // 보낸 기록(fed) 계산은 상세 항목 조립과 따로 — 항목 조립이 실패해도 LLM_FEED 는 남는다. fed 를 못 구하면 상세를 내지 않고 AI_DETAIL FAIL 만 남긴다.
            boolean fedOk = true;
            try {
                fed = shownOf(recsOf(d.fed, byId));
            } catch (RuntimeException e) {
                LOG.warn("archive-ai detail fed failed: cause={}", e.getClass().getSimpleName());
                fedOk = false;
            }
            if (fedOk) {
                try {
                    for (ArchiveLlm.Detail x : d.details == null ? Collections.<ArchiveLlm.Detail>emptyList() : d.details) {
                        Map<String, Object> m = sentenceOf(x.text, x.refs, citeIds, estimate);
                        if (((List<?>) m.get("cite_ids")).isEmpty()) {
                            continue;   // 첫 응답 칩과 이을 수 없는 줄은 내지 않는다
                        }
                        m.put("topic", x.topic);
                        m.put("who", x.who);
                        dv.add(m);
                    }
                } catch (RuntimeException e) {
                    LOG.warn("archive-ai detail build failed: cause={}", e.getClass().getSimpleName());
                    dv.clear();
                }
            }
        }
        try {
            recorder.saveAiDetail(qid, fed, !dv.isEmpty(), actor, ui);
        } catch (RuntimeException e) {
            return first.withDetail("FAILED", null, "LLM_ERROR");   // 감사를 못 남기면 내보내지 않는다
        }
        return dv.isEmpty() ? first.withDetail("FAILED", null, "UNGROUNDED") : first.withDetail("DONE", dv, null);
    }

    /** 폴링 응답의 문장 한 줄(text·cite_ids·ai_estimate) — cite_ids 는 첫 응답 citations 의 번호. */
    private static Map<String, Object> sentenceOf(String text, Collection<String> refs, Map<String, String> citeIds, Set<String> estimate) {
        List<String> ids = new ArrayList<String>();
        boolean est = false;
        for (String ref : refs) {
            String cid = citeIds.get(ref);
            if (cid != null && !ids.contains(cid)) {
                ids.add(cid);
            }
            est = est || estimate.contains(ref);
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("text", text);
        m.put("cite_ids", ids);
        m.put("ai_estimate", Boolean.valueOf(est));
        return m;
    }

    /** GET /archive/answers/{queryId}/ai — 내 질의의 AI 문장 상태. 없음·남의 것·만료는 모두 같은 404(존재를 드러내지 않는다). */
    public Map<String, Object> aiResult(SysUser me, Actor actor, BoardUiIds.Ui ui, String rawQid) {
        String qid = validQid(rawQid);
        ArchiveAiJobs.Job job = qid == null ? null : aiJobs.get(qid);
        if (job == null || !me.getEmpNo().equals(job.empNo)) {
            throw notFound();
        }
        ArchiveAiJobs.Result r = job.result;
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("query_id", qid);
        out.put("status", r == null ? "PENDING" : r.status);
        out.put("elapsed_ms", Long.valueOf(System.currentTimeMillis() - job.createdMs));
        out.put("fallback_cd", r == null ? null : r.reason);
        if (r != null && r.detailStatus != null) {
            out.put("detail_status", r.detailStatus);   // PENDING|DONE|FAILED — 상세 정리를 쓰지 않는 답에는 키 자체가 없다(기존 응답 그대로)
        }
        Map<String, Object> ai = null;
        if (r != null && "DONE".equals(r.status)) {
            ai = new LinkedHashMap<String, Object>();
            ai.put("kind", r.kind);                       // SENTENCES | SUMMARY (additive)
            ai.put("sentences", r.sentences);
            if ("SUMMARY".equals(r.kind)) {
                ai.put("summary", r.sentences.get(0));    // {text, cite_ids, ai_estimate} — 틀 답의 SUMMARY 줄 자리에 끼운다
            }
            if (r.details != null) {
                ai.put("details", r.details);
            }
            ai.put("model", r.model);
            ai.put("ai_estimate_inputs", Boolean.valueOf(r.aiEstimateInputs));
        }
        out.put("ai", ai);
        return out;
    }

    /**
     * 후속 답 판정 — 직전 질의가 내 것이고 CLARIFY 였으며 이번 글이 '기관 하나만' 가리킬 때만 직전 질문에 기관을 채운다.
     * 그 밖(남의·없는 질의, CLARIFY 아님, 단추 값이 그때 후보 밖, 기관을 못 정함, 다른 내용이 든 새 질문)은 null — 이번 글을 새 질문으로 다룬다.
     * 오류로 알리지 않는다(남의 질의 존재를 드러내지 않게). ⚠️ 사번은 자기신고다 — '내 것' 확인은 실수 방지이지 사칭 방지가 아니다.
     */
    private Follow follow(SysUser me, Parsed p, LocalDate today, Actor actor, BoardUiIds.Ui ui) {
        if (p.followOf == null) {
            return null;
        }
        ArchiveQuery parent = mapper.selectQuery(p.followOf);
        if (parent == null || !me.getEmpNo().equals(parent.getEmpNo()) || parent.getQuestion() == null) {
            recorder.act(null, "QUERY", null, "FOLLOW", "HIDDEN", actor, ui);   // 거절 흔적 — REF_KEY 없음. 남의·없는 질의는 같은 404
            throw notFound();
        }
        Follow f = new Follow();
        f.parentId = parent.getQueryId();
        if (isStale(parent.getCreatedAt())) {
            f.expired = true;
            recorder.act(null, "QUERY", parent.getQueryId(), "FOLLOW", "STALE", actor, ui);   // 내 질의 번호만 — 질문 글 없음
            return f;
        }
        boolean clarify = "CLARIFY".equals(parent.getAnswerMode());
        if (p.followInst != null && (!clarify || !storedCandidates(parent).contains(p.followInst))) {
            recorder.act(null, "QUERY", null, "FOLLOW", "HIDDEN", actor, ui);
            return null;                                  // 단추 값은 그때 보여 준 후보 안에서만
        }
        if (clarify) {
            String instId = p.followInst != null ? p.followInst : intent.resolveReply(p.question, today, storedCandidates(parent));
            String name = instId == null ? null : intent.nameOf(instId);
            int room = name == null ? 0 : QUESTION_MAX - name.length() - 1;
            if (room >= 1) {
                String base = parent.getQuestion();
                f.pick = true;
                f.instId = instId;
                f.effective = ArchiveText.maskPii(name + " " + (base.length() > room ? base.substring(0, room) : base));   // security L-3 — 이름+앞 질문을 이은 뒤 다시 가림(가림은 길이를 늘리지 않는다)
            }
        }
        f.parentIntent = storedIntent(parent);
        f.parentTerms = storedRankTerms(parent, ArchiveText.tokens(parent.getQuestion()));
        return f;
    }

    /** 이어받은 기관 이름·핵심 낱말을 앞에 붙인 질문(저장·다시 열기·AI 용). 기간·종류는 해석(intent)으로 저장되므로 글에 넣지 않는다. */
    private static String effectiveQuestion(ArchiveQueryIntent.Intent ix, List<String> dims, List<String> terms, String own) {
        StringBuilder b = new StringBuilder();
        if (dims.contains("institution") && !ix.instNames.isEmpty()) {
            b.append(ix.instNames.get(0)).append(' ');
        }
        if (dims.contains("terms") && terms != null && !terms.isEmpty()) {
            b.append(String.join(" ", terms)).append(' ');
        }
        b.append(own);
        String s = ArchiveText.maskPii(b.toString());   // 두 턴에 나눠 적은 숫자가 붙어 전화·계좌 꼴이 되어도 저장 전에 다시 가린다(security L-3)
        return s.length() > QUESTION_MAX ? s.substring(0, QUESTION_MAX) : s;
    }

    static String inheritedMessage(ArchiveQueryIntent.Intent ix, List<String> dims, List<String> terms) {
        List<String> v = new ArrayList<String>();
        if (dims.contains("institution") && !ix.instNames.isEmpty()) {
            v.add(ix.instNames.get(0));
        }
        if (dims.contains("period")) {
            String t = ArchiveQueryIntent.periodText(ix.from, ix.to, ix.periodLabel);
            if (t != null) {
                v.add(t);
            }
        }
        if (dims.contains("kinds")) {
            v.add(ArchiveQueryIntent.kindsText(ix.kinds));
        }
        if (dims.contains("terms") && terms != null && !terms.isEmpty()) {
            v.add("'" + String.join("·", terms) + "'");
        }
        if (v.isEmpty()) {
            return null;
        }
        String s = String.join("·", v);
        return "앞 질문의 " + s + ArchiveQueryIntent.eulReul(s) + " 이어서 찾았습니다.";
    }

    /** 되물을 사유(null = 되묻지 않음). clarify-all 이 꺼지면 옛 조건(기관 없음 + 금고 약정·사업계획만 + 내용어 없음)만. */
    private String clarifyReason(ArchiveQueryIntent.Intent ix, List<String> rankToks) {
        if (!settings.isClarify() || ArchiveQueryIntent.FILTER.equals(ix.instSource)) {
            return null;
        }
        if (settings.isClarifyAll()) {
            if (ix.instIds.size() >= 2) {
                return R_MULTI;
            }
            if (!ix.instIds.isEmpty()) {
                return null;
            }
            return ix.unmatchedInstitution != null ? R_UNMATCHED : R_NO_INST;
        }
        boolean old = ix.instIds.isEmpty() && ix.unmatchedInstitution == null && ArchiveQueryIntent.QUESTION.equals(ix.kindSource)
                && !ix.kinds.isEmpty() && NEED_INST.containsAll(ix.kinds) && rankToks.isEmpty();
        return old ? R_NO_INST : null;
    }

    /** 제안 준비 기록(메모·회의록)을 묻는가 — 종류를 정하지 않은 질문 포함. 금고 협약·사업계획만 묻는 정보성 질문은 아니다(사용자 12-21 ②). */
    private static boolean gateKinds(ArchiveQueryIntent.Intent ix) {
        return ix.kinds.isEmpty() || ix.kinds.contains("MEMO") || ix.kinds.contains("MINUTES");
    }

    private boolean gateApplies(ArchiveQueryIntent.Intent ix) {
        return settings.isHistoryGate() && ix.singleInst() != null && gateKinds(ix);
    }

    private static String noHistoryMessage(List<String> names, Ans ans) {
        if (!"NO_HISTORY".equals(ans.mode)) {
            return null;
        }
        return (names == null || names.isEmpty() ? "이 기관" : names.get(0)) + NO_HISTORY_TAIL;
    }

    private static String reasonText(String reason, ArchiveQueryIntent.Intent ix) {
        if (R_MULTI.equals(reason)) {
            return "질문에 기관이 여럿(" + String.join(", ", ix.shownNames()) + ") 나와 어느 쪽인지 정하지 못했습니다.";
        }
        if (R_UNMATCHED.equals(reason)) {
            return "'" + ix.unmatchedInstitution + "'" + com.kbstar.kgi.ggreport.web.docout.KoreanJosa.waGwa(ix.unmatchedInstitution) + " 같은 이름의 기관을 찾지 못했습니다.";
        }
        return R_NO_INST.equals(reason) ? "질문에 기관이 없어 어느 기관 기록을 찾을지 정하지 못했습니다." : null;
    }

    /** 되물음 질의가 이어 붙일 수 있는 시간(분) — 지나면 새 질문으로 다룬다. */
    static final int FOLLOW_WINDOW_MINUTES = 30;

    /** CREATED_AT(ISO, 오프셋 포함)이 창을 넘었거나 읽을 수 없으면 true. */
    private static boolean isStale(String createdAt) {
        if (createdAt == null) {
            return true;
        }
        try {
            java.time.Instant at = java.time.OffsetDateTime.parse(createdAt).toInstant();
            return at.plus(java.time.Duration.ofMinutes(FOLLOW_WINDOW_MINUTES)).isBefore(java.time.Instant.now());
        } catch (DateTimeParseException e) {
            return true;
        }
    }

    /** 저장된 되물음 후보(ANSWER_JSON.candidate_ids) — id 만. 없거나 읽을 수 없으면 빈 목록. */
    private List<String> storedCandidates(ArchiveQuery q) {
        List<String> out = new ArrayList<String>();
        try {
            JsonNode n = q.getAnswerJson() == null ? null : om.readTree(q.getAnswerJson()).path("candidate_ids");
            if (n != null && n.isArray()) {
                for (JsonNode x : n) {
                    if (x.isTextual() && INST.matcher(x.asText()).matches()) {
                        out.add(x.asText());
                    }
                }
            }
        } catch (Exception e) {
            return new ArrayList<String>();
        }
        return out;
    }

    private static List<String> candIds(List<Cand> cands, Ans ans) {
        List<String> out = new ArrayList<String>();
        if ("CLARIFY".equals(ans.mode)) {
            for (Cand x : cands) {
                out.add(x.id);
            }
        }
        return out;
    }

    /**
     * 되물을 후보 기관 — 빈 목록이면 되묻지 않는다. 조건: 기능 켜짐 · 기관을 못 읽음(못 찾은 기관 낱말도 없음) · 종류를 질문에서 읽었고 전부 금고 약정·사업계획 ·
     * 남은 내용어 없음 · 후보 2곳 이상. 후보는 권한을 통과한 조각(inKinds)의 기관뿐이다 — 기관 사전에서 뽑지 않는다(권한 밖 기관·기록의 존재를 드러내지 않게).
     * 순서(사용자 12-21): 질문 낱말이 이름 일부인 기관·내용어가 기록에 든 기관 → ① 내 최근 질문의 기관 → ② 내가 볼 수 있는 메모·회의록·제안 건(진행·끝난)이 있는 기관 → ③ 이름.
     */
    private List<Cand> clarifyCandidates(SysUser me, ArchiveQueryIntent.Intent ix, String reason, List<String> rankToks, List<Rec> inKinds, List<Rec> all) {
        List<Cand> none = new ArrayList<Cand>();
        if (reason == null) {
            return none;
        }
        if (R_MULTI.equals(reason)) {   // 질문에 적힌 기관만 — 사용자가 쓴 이름이라 권한 밖 존재를 새로 알리지 않는다. 고르면 이력 확인이 다시 걸린다
            for (int i = 0; i < ix.instIds.size() && i < ix.instNames.size(); i++) {
                if (ix.instNames.get(i) != null) {
                    none.add(new Cand(ix.instIds.get(i), ix.instNames.get(i)));
                }
            }
            return none;
        }
        boolean all12 = settings.isClarifyAll();
        boolean prepOnly = all12 && gateKinds(ix);   // 메모·회의록·종류 없음 → 내가 볼 수 있는 메모·회의록이 있는 기관만
        final Map<String, Cand> by = new LinkedHashMap<String, Cand>();
        for (Rec r : inKinds) {
            if (r.instId == null || r.instName == null || r.instName.isEmpty()) {
                continue;
            }
            if (prepOnly && !"MEMO".equals(r.kind) && !"MINUTES".equals(r.kind)) {
                continue;
            }
            Cand x = by.get(r.instId);
            if (x == null) {
                x = new Cand(r.instId, r.instName);
                by.put(r.instId, x);
            }
            if (r.date != null && r.date.compareTo(x.last) > 0) {
                x.last = r.date;
            }
            if (all12 && !rankToks.isEmpty() && ArchiveText.score(rankToks, r.text) > 0) {
                x.topical = true;
            }
        }
        if (by.isEmpty() || (!all12 && by.size() < 2)) {
            return none;
        }
        if (all12) {
            List<String> hint = new ArrayList<String>(rankToks);
            if (ix.unmatchedInstitution != null) {
                hint.add(ix.unmatchedInstitution);
            }
            for (String id : intent.partialNameHits(hint, by.keySet())) {
                by.get(id).named = true;
            }
        }
        int rank = 0;
        for (String id : mapper.selectMyRecentInstIds(me.getEmpNo(), new RowBounds(0, HISTORY_CAP))) {
            Cand x = id == null ? null : by.get(id);
            if (x != null && x.recent < 0) {
                x.recent = rank++;
            }
        }
        for (Rec r : all) {
            if (("MEMO".equals(r.kind) || "MINUTES".equals(r.kind)) && r.instId != null && by.containsKey(r.instId)) {
                by.get(r.instId).mine = true;
            }
        }
        // ② 내가 볼 수 있는 제안 건(진행·끝난)이 있는 기관 — 열람 판정은 history.prepHistory(= 제안 준비이력·canSeeCase 와 같은 규칙)를 그대로 쓴다. 후보는 이미 권한 통과 조각의 기관이라 새로 드러나는 것은 없다.
        int caseChecked = 0;
        for (Cand x : by.values()) {
            x.hasCase = x.mine;
            // 이미 '최근 물은 기관'(recent>=0)이면 정렬에서 hasCase 가 쓰이지 않는다 — 이력 확인(DB 조회)을 건너뛴다.
            if (!x.hasCase && x.recent < 0 && caseChecked < CASE_CHECK_MAX) {
                caseChecked++;
                x.hasCase = !CaseHistoryService.HIST_NONE.equals(history.prepHistory(me, x.id));
            }
        }
        List<Cand> out = new ArrayList<Cand>(by.values());
        Collections.sort(out, new Comparator<Cand>() {
            @Override
            public int compare(Cand a, Cand b) {
                if (a.named != b.named) {
                    return a.named ? -1 : 1;
                }
                if (a.topical != b.topical) {
                    return a.topical ? -1 : 1;
                }
                if ((a.recent >= 0) != (b.recent >= 0)) {
                    return a.recent >= 0 ? -1 : 1;
                }
                if (a.recent != b.recent) {
                    return a.recent - b.recent;
                }
                if (a.hasCase != b.hasCase) {
                    return a.hasCase ? -1 : 1;
                }
                return a.name.compareTo(b.name);   // ③ 그 외 이름순(사용자 12-21)
            }
        });
        return out.size() > CLARIFY_TOP ? new ArrayList<Cand>(out.subList(0, CLARIFY_TOP)) : out;
    }

    /**
     * 질문의 남은 내용어(순위 낱말)마다 조건에 든 후보 전체(matched, 권한 통과분) 본문에 들어 있는지 — 찾지 못함이면 전부 false. 검색 의미(하나라도 맞으면 후보)는 그대로이고
     * 화면이 '이 낱말은 기록에 없었다'를 알릴 수 있게 하는 표시일 뿐이다.
     */
    private static List<Object> termsView(List<String> words, List<Boolean> hits) {
        List<Object> out = new ArrayList<Object>();
        List<String> ws = words == null ? Collections.<String>emptyList() : words;
        for (int i = 0; i < ws.size(); i++) {
            out.add(map("word", ws.get(i), "hit", Boolean.valueOf(hits != null && i < hits.size() && Boolean.TRUE.equals(hits.get(i)))));
        }
        return out;
    }

    /**
     * 낱말마다 '조건에 든 후보 전체(matched) 본문'에 들어 있는지(security F-3 — 인용된 기록만 보면 순위에 든 다른 기록에 있어도 '찾지 못함'으로 나온다).
     * 찾지 못함(NOT_FOUND)이면 전부 false. matched 는 권한을 통과한 조각뿐이므로 권한 밖 기록의 존재는 드러나지 않는다.
     */
    private static List<Boolean> termHits(List<String> words, List<Rec> recs, Ans ans) {
        List<Boolean> out = new ArrayList<Boolean>();
        boolean none = ans == null || "NOT_FOUND".equals(ans.mode);
        for (String w : words == null ? Collections.<String>emptyList() : words) {
            boolean hit = false;
            if (!none) {
                String lw = w.toLowerCase(java.util.Locale.ROOT);
                for (Rec r : recs) {
                    if (r.text != null && r.text.toLowerCase(java.util.Locale.ROOT).contains(lw)) {
                        hit = true;
                        break;
                    }
                }
            }
            out.add(Boolean.valueOf(hit));
        }
        return out;
    }

    /** 저장된 낱말 표시(ANSWER_JSON.term_hits) — 낱말 수와 같을 때만, 아니면 null. 불리언만 담긴다(낱말 글 없음). */
    private List<Boolean> storedTermHits(ArchiveQuery q, int wordCount) {
        try {
            JsonNode h = q.getAnswerJson() == null ? null : om.readTree(q.getAnswerJson()).path("term_hits");
            if (h == null || !h.isArray() || h.size() != wordCount) {
                return null;
            }
            List<Boolean> out = new ArrayList<Boolean>();
            for (JsonNode n : h) {
                out.add(Boolean.valueOf(n.asBoolean(false)));
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** 은행 코드 표의 이름 사전(AI 답의 은행 이름 대조용, security F-1). 읽지 못하면 빈 목록 — 'OO은행'·'OO뱅크' 꼴 대조는 사전 없이도 한다. */
    private List<String> bankNames() {
        try {
            List<String> n = mapper.selectBankNames();
            return n == null ? new ArrayList<String>() : n;
        } catch (RuntimeException e) {
            return new ArrayList<String>();
        }
    }

    /** 모델에 보낼 후보 — 순위 앞 RANK_TOP 개(ArchiveLlm 이 llm-top·글자 예산으로 더 줄인다). 머리는 기관·이름표뿐, 작성자는 싣지 않는다. */
    private static List<ArchiveLlm.Source> sourcesOf(List<Rec> matched) {
        List<ArchiveLlm.Source> out = new ArrayList<ArchiveLlm.Source>();
        for (int i = 0; i < matched.size() && i < RANK_TOP; i++) {
            Rec r = matched.get(i);
            String head = nz(r.instName) + (r.label == null || r.label.isEmpty() ? "" : " " + r.label);
            ArchiveLlm.Source s = new ArchiveLlm.Source(r.id, r.kind, r.date, head, r.text, r.free, r.aiEstimate, r.bank, r.termFrom, r.currency);
            if ("MINUTES".equals(r.kind) && r.id != null) {
                // 회의록 화자 이름표(SpeakerLabels 어휘 또는 '참석자 N')만 — 상세 정리(withWho)에서만 프롬프트에 실린다. 메모 작성자 실명은 싣지 않는다.
                s.who = r.id.startsWith("MINU~") ? r.author : "회의 정리";
            }
            out.add(s);
        }
        return out;
    }

    /** 내용어 검사에서 빼는 낱말 — 질문 낱말 전부 + 해석한 기관 이름(security N-2). 틀 낱말은 ArchiveLlm 이 더한다. */
    private static List<String> llmExcluded(List<String> toks, ArchiveQueryIntent.Intent ix) {
        LinkedHashSet<String> ex = new LinkedHashSet<String>(toks);
        for (String n : ix.instNames) {
            if (n != null) {
                ex.addAll(ArchiveText.tokens(n));
            }
        }
        for (String n : ix.instNorms) {
            if (n != null) {
                ex.add(n.toLowerCase(java.util.Locale.ROOT));
            }
        }
        return new ArrayList<String>(ex);
    }

    private static List<Rec> recsOf(List<String> refs, Map<String, Rec> byId) {
        List<Rec> out = new ArrayList<Rec>();
        for (String ref : refs == null ? Collections.<String>emptyList() : refs) {
            Rec r = byId.get(ref);
            if (r != null) {
                out.add(r);
            }
        }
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

    /**
     * ANSWER_JSON — 어떤 답이든 인용 ref 와 순서만 담는다(규칙집: 답 문장 원문을 질의 기록에 남기지 않는다 — LLM 답도 마찬가지). 다시 열면 그때의 권한으로 발췌를
     * 새로 만든다. 질문 해석 결과(기관 id·종류·기간·출처 표시)는 기록 내용이 아니므로 함께 저장한다(이름·질문 글 없음).
     */
    private String answerJson(Ans ans, ArchiveQueryIntent.Intent ix, List<String> toks, List<String> rankTerms, List<Boolean> hits,
                              int records, int matched, int shown, List<String> candidateIds, String followOf,
                              String clarifyReason, List<String> inherited) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        // 순위 낱말은 글이 아니라 '질문 낱말 목록에서의 자리 번호'로만 저장한다(낱말 글을 또 남기지 않는다) + 숫자 세 개. 다시 열 때 같은 질문에서 낱말을 되찾아 낱말 표시·발췌·개수를 복원한다.
        List<Object> idx = new ArrayList<Object>();
        for (String w : rankTerms) {
            int i = toks.indexOf(w);
            if (i >= 0) {
                idx.add(Integer.valueOf(i));
            }
        }
        m.put("rank_idx", idx);
        m.put("term_hits", new ArrayList<Object>(hits));   // 낱말 표시(true/false)만 — 낱말 글은 없다. 다시 열 때 인용 수가 같으면 그대로 쓴다
        m.put("counts", map("records", Integer.valueOf(records), "matched", Integer.valueOf(matched), "shown", Integer.valueOf(shown)));
        m.put("mode", ans.mode);
        m.put("preset_id", ans.presetId);
        List<Object> ss = new ArrayList<Object>();
        for (Sent s : ans.sents) {
            Map<String, Object> e = new LinkedHashMap<String, Object>();
            e.put("refs", s.refs);
            ss.add(e);
        }
        m.put("sentences", ss);
        if (ans.chg != null) {
            m.put("format", ArchiveChangeAnswer.FORMAT);   // 틀 이름만 — 문장은 없다. 다시 열면 지금 권한으로 절·표를 다시 만든다
        }
        m.put("intent", ix == null ? null : ix.storeView());
        if (candidateIds != null && !candidateIds.isEmpty()) {
            m.put("candidate_ids", candidateIds);   // 기관 id 만 — 이름·기록 글 없음
        }
        if (followOf != null) {
            m.put("follow_of", followOf);
        }
        if (clarifyReason != null) {
            m.put("clarify_reason", clarifyReason);   // 사유 코드만(이름·글 없음)
        }
        if (inherited != null && !inherited.isEmpty()) {
            m.put("inherited", inherited);            // 차원 이름만(institution·kinds·period·terms)
        }
        try {
            return om.writeValueAsString(m);
        } catch (Exception e) {
            throw new IllegalStateException("answer json");
        }
    }

    private Map<String, Object> view(String queryId, Ans ans, List<Rec> cited, List<String> toks, String fallbackDb, String interpretation, String message) {
        Map<String, String> citeIds = new LinkedHashMap<String, String>();
        Map<String, Rec> citedById = new HashMap<String, Rec>();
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
            c.put("label", r.label);
            c.put("ai_estimate", Boolean.valueOf(r.aiEstimate));
            c.put("source_url", r.sourceUrl);
            c.put("term_from", r.termFrom);
            c.put("term_to", r.termTo);
            citations.add(c);
            citedById.put(r.id, r);
        }
        List<Object> sentences = new ArrayList<Object>();
        for (Sent s : ans.sents) {
            List<String> ids = new ArrayList<String>();
            boolean ai = false;
            for (String ref : s.refs) {
                String cid = citeIds.get(ref);
                if (cid != null) {
                    ids.add(cid);
                }
                Rec cr = citedById.get(ref);
                ai = ai || (cr != null && cr.aiEstimate);   // 서버가 정한다 — 인용한 기록 중 하나라도 [AI 추정]이면 문장도 [AI 추정]
            }
            sentences.add(map("text", s.text, "cite_ids", ids, "ai_estimate", Boolean.valueOf(ai)));
        }
        Map<String, Object> answer = new LinkedHashMap<String, Object>();
        answer.put("mode", ans.mode);
        boolean aiAny = "LLM".equals(ans.mode) || ans.aiSummary;   // 변경 이유 답은 요약 줄만 모델이어도 true(줄별 표시는 sections 의 ai_generated)
        answer.put("ai_generated", Boolean.valueOf(aiAny));
        answer.put("reopened_from", ans.reopenedFrom);
        answer.put("sentences", sentences);
        answer.put("format", ans.chg != null ? ArchiveChangeAnswer.FORMAT : null);
        answer.put("sections", ans.chg != null ? sectionsView(ans.chg, citeIds, citedById) : null);
        answer.put("message", message != null ? message : "NOT_FOUND".equals(ans.mode) ? NOT_FOUND_MESSAGE : "CLARIFY".equals(ans.mode) ? CLARIFY_MESSAGE : null);
        answer.put("interpretation", interpretation);   // 사용자 12-21 ① 서버 규칙 해석 한 줄(AI 아님). 되물음이면 null
        answer.put("fallback_cd", "DEMO_HIDDEN".equals(fallbackDb) ? null : fallbackDb);   // L-4 — 거부 이유로 예시 답의 존재를 알리지 않는다
        answer.put("model", aiAny ? ans.model : null);
        answer.put("ai_estimate_inputs", Boolean.valueOf(aiAny && ans.aiEstimateInputs));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("query_id", queryId);
        out.put("demo", Boolean.valueOf("DEMO".equals(ans.mode)));
        out.put("answer", answer);
        out.put("citations", citations);
        return out;
    }

    /** 변경 이유 답의 절(1. 바뀐 이유 / 2. 근거) — 출처 칩 번호(cite_ids)는 이 응답의 citations 와 같은 번호다. 서버가 만든 글(요약 줄만 AI 가 켜져 검증을 통과하면 모델 문장 — 줄의 ai_generated 로 구분). */
    private static List<Object> sectionsView(ArchiveChangeAnswer.Chg chg, Map<String, String> citeIds, Map<String, Rec> citedById) {
        List<Object> lines = new ArrayList<Object>();
        for (ArchiveChangeAnswer.Line l : chg.lines) {
            boolean ai = false;
            List<String> ids = citeIdsOf(l.refs, citeIds);
            for (String ref : l.refs) {
                Rec cr = citedById.get(ref);
                ai = ai || (cr != null && cr.aiEstimate);
            }
            lines.add(map("type", l.type, "text", l.text, "cite_ids", ids, "ai_generated", Boolean.valueOf(l.aiGenerated), "ai_estimate", Boolean.valueOf(ai)));
        }
        List<Object> columns = new ArrayList<Object>();
        columns.add(map("key", "date", "label", "날짜"));
        columns.add(map("key", "src", "label", "출처"));
        columns.add(map("key", "value", "label", "값"));
        columns.add(map("key", "excerpt", "label", "내용"));
        List<Object> rows = new ArrayList<Object>();
        for (ArchiveChangeAnswer.Row r : chg.rows) {
            rows.add(map("cells", new LinkedHashMap<String, String>(r.cells), "cite_ids", citeIdsOf(r.refs, citeIds), "changed", Boolean.valueOf(r.changed),
                    "change_label", r.changed ? ArchiveChangeAnswer.CHANGE_LABEL : null));
        }
        List<Object> sections = new ArrayList<Object>();
        sections.add(map("key", "REASON", "title", "1. 바뀐 이유", "lines", lines));
        sections.add(map("key", "EVIDENCE", "title", "2. 근거", "table", map("columns", columns, "rows", rows, "caption", chg.caption, "empty_text", chg.emptyText)));
        return sections;
    }

    private static List<String> citeIdsOf(List<String> refs, Map<String, String> citeIds) {
        List<String> ids = new ArrayList<String>();
        for (String ref : refs) {
            String cid = citeIds.get(ref);
            if (cid != null) {
                ids.add(cid);
            }
        }
        return ids;
    }

    // ── 인용 패널 ──────────────────────────────────────────────────────────

    private Map<String, Object> recView(Rec r) {
        String t = r.text.length() > PANEL_TEXT_MAX ? r.text.substring(0, PANEL_TEXT_MAX) + "…" : r.text;
        return map("id", r.id, "text", t, "date", r.date, "at", r.at, "author", r.author, "team", r.team,
                "ai_estimate", Boolean.valueOf(r.aiEstimate), "source_url", r.sourceUrl);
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
            if (ref.isMinutes()) {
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
        boolean minutes = "MINUTES".equals(target.kind);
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
        out.put("confidential", Boolean.valueOf(minutes));   // 회의록만 대외비 — 금고 약정·사업계획은 기관 상세와 같은 열람 범위(map)
        out.put("ai_estimate", Boolean.valueOf(target.aiEstimate));
        out.put("source_url", target.sourceUrl);
        out.put("record", recView(target));
        out.put("before", b);
        out.put("after", a);
        Map<String, Object> link;
        if (memo) {
            link = map("screen", "prep_detail", "bid_case_id", target.bid, "step_cd", target.step);
        } else if (minutes) {
            link = map("screen", "board_minutes", "minutes_id", target.minutesId);
        } else if (ATTEND.equals(target.kind)) {
            link = map("screen", "event_schedule", "bid_case_id", target.bid, "event_cd", target.step);   // 행사별 일정(주요 일정) 화면
        } else {
            link = map("screen", "inst_detail", "institution_id", target.instId,
                    "section", "SELECTION".equals(target.kind) ? "bank_contract" : "plan");
        }
        out.put("detail_link", link);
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

    /**
     * 내 목록에서 숨김 — 지우지 않는다(앱 계정 DELETE 없음, 121). 감사 행 HIDE·OK 가 표시다. 이미 숨긴 것은 200(행을 더 쌓지 않음).
     * 진행 중 AI 작업은 그대로 끝나게 둔다(질의 행이 남아 updateQueryAi 와 충돌 없음). 이어 묻기(follow)는 바꾸지 않는다.
     */
    public Map<String, Object> hide(SysUser me, Actor actor, BoardUiIds.Ui ui, String rawQid) {
        String qid = validQid(rawQid);
        ArchiveQuery q = qid == null ? null : mapper.selectQuery(qid);
        boolean sameActor = actor != null && actor.isKnown() && me.getEmpNo().equals(actor.getEmpNo());
        if (q == null || !me.getEmpNo().equals(q.getEmpNo()) || !sameActor) {
            recorder.act(null, "QUERY", null, "HIDE", "HIDDEN", actor, ui);   // 남의·없는 것 — 질의 id 를 남기지 않는다
            throw notFound();
        }
        if (mapper.countMyHidden(qid, me.getEmpNo()) == 0) {
            recorder.act(qid, "QUERY", null, "HIDE", "OK", actor, ui);         // 질문 글 없음 — 누가(사번)·언제·어느 단추만
        }
        return map("query_id", qid, "hidden", Boolean.TRUE);
    }

    /** 내 옛 질문을 다시 연다 — 저장된 ref 를 <b>지금 권한으로</b> 다시 판정해 발췌를 새로 만든다(권한을 잃은 문장은 빠진다). */
    public Map<String, Object> query(SysUser me, Actor actor, BoardUiIds.Ui ui, String rawQid) {
        String qid = validQid(rawQid);
        ArchiveQuery q = qid == null ? null : mapper.selectQuery(qid);
        if (q == null || !me.getEmpNo().equals(q.getEmpNo()) || mapper.countMyHidden(qid, me.getEmpNo()) > 0) {
            recorder.act(qid, null, null, "HISTORY_OPEN", "HIDDEN", actor, ui);
            throw notFound();
        }
        Ctx c = new Ctx(me, minutesOk(actor));
        List<String> toks = ArchiveText.tokens(q.getQuestion());
        // 처음 답과 같은 방식 — 저장해 둔 자리 번호로 순위 낱말을 되찾아 발췌·낱말 표시에 쓴다(옛 기록은 자리 번호가 없어 전체 낱말, 낱말 표시 없음)
        List<String> rankToks = storedRankTerms(q, toks);
        List<String> snipToks = rankToks.isEmpty() ? toks : rankToks;
        Map<String, Rec> byId = new LinkedHashMap<String, Rec>();
        Ans ans = rebuild(c, q, snipToks, byId);
        List<Rec> cited = citedOf(ans, byId);
        recorder.saveHistoryOpen(qid, shownOf(cited), actor, ui);

        Map<String, Object> ixView = intent.reopenView(storedIntent(q));
        List<String> rNames = namesOf(ixView);
        String rInterp = "CLARIFY".equals(ans.mode) ? null : ArchiveQueryIntent.interpretation(rNames, sizeOf(ixView.get("institutions")),
                kindsOf(ixView), (String) ixView.get("date_from"), (String) ixView.get("date_to"), (String) ixView.get("period_label"),
                rankToks, Boolean.TRUE.equals(ixView.get("kinds_relaxed")), Boolean.TRUE.equals(ixView.get("browse")),
                Boolean.TRUE.equals(ixView.get("prev_round")));
        if (ans.chg != null && ans.chg.interp != null) {
            rInterp = ans.chg.interp;
        }
        Map<String, Object> out = view(qid, ans, cited, snipToks, q.getFallbackCd(), rInterp, noHistoryMessage(rNames, ans));
        out.put("question", q.getQuestion());
        // 낱말 표시 — 처음 답에서 '조건에 든 후보 전체' 기준으로 저장한 값을, 지금 보이는 인용 수가 그때와 같을 때만 쓴다(권한을 잃어 인용이 줄었으면 지금 보이는 인용 본문 기준으로
        // 다시 계산 — 잃은 권한의 기록 때문에 낱말이 '있음'으로 나오지 않게). 풀을 다시 만들지 않는 다시 열기의 한계다.
        JsonNode sc0 = storedCounts(q);
        boolean sameCited = sc0 != null && sc0.path("shown").isInt() && sc0.path("shown").asInt() == cited.size();
        List<Boolean> stHits = sameCited ? storedTermHits(q, rankToks.size()) : null;
        boolean notFound = "NOT_FOUND".equals(ans.mode);
        List<Boolean> reHits = stHits != null && !notFound ? stHits : termHits(rankToks, cited, ans);
        ixView.put("terms", termsView(rankToks, reHits));
        out.put("intent", ixView);
        List<String> kinds = q.getKindsFilter() == null || q.getKindsFilter().isEmpty()
                ? new ArrayList<String>() : Arrays.asList(q.getKindsFilter().split(","));
        out.put("filters", map("institution_id", q.getInstFilter(), "kinds", kinds, "date_from", q.getFromFilter(),
                "date_to", q.getToFilter()));
        // 다시 열기는 검색 풀을 만들지 않는다. 처음 답에서 저장한 숫자(records·matched)가 있고 지금 보이는 인용 수가 그때와 같으면 그대로 복원한다.
        // 권한을 잃어 인용이 줄었거나 옛 기록(숫자 없음)이면 전체 기록 수(records)는 null, matched 는 지금 권한으로 다시 보이는 인용 수다(F6) — 잃은 권한의 건수를 흘리지 않는다.
        JsonNode sc = storedCounts(q);
        if (sc != null && sc.path("shown").isInt() && sc.path("shown").asInt() == cited.size()
                && sc.path("records").isInt() && sc.path("matched").isInt()) {
            out.put("counts", map("records", Integer.valueOf(sc.path("records").asInt()), "matched", Integer.valueOf(sc.path("matched").asInt()),
                    "shown", Integer.valueOf(cited.size())));
        } else {
            out.put("counts", map("records", null, "matched", Integer.valueOf(cited.size()), "shown", Integer.valueOf(cited.size())));
        }
        if ("CLARIFY".equals(ans.mode)) {
            out.put("clarify", map("need", "INSTITUTION", "candidates", new ArrayList<Object>(), "reason", storedText(q, "clarify_reason"), "reason_text", null));
        }
        return out;
    }

    private static List<String> namesOf(Map<String, Object> v) {
        List<String> out = new ArrayList<String>();
        Object l = v.get("institutions");
        if (l instanceof List) {
            for (Object o : (List<?>) l) {
                Object n = o instanceof Map ? ((Map<?, ?>) o).get("institution_name") : null;
                if (n instanceof String) {
                    out.add((String) n);
                }
            }
        }
        return out;
    }

    private static List<String> kindsOf(Map<String, Object> v) {
        List<String> out = new ArrayList<String>();
        Object l = v.get("kinds");
        if (l instanceof List) {
            for (Object o : (List<?>) l) {
                if (o instanceof String) {
                    out.add((String) o);
                }
            }
        }
        return out;
    }

    private static int sizeOf(Object l) {
        return l instanceof List ? ((List<?>) l).size() : 0;
    }

    private String storedText(ArchiveQuery q, String key) {
        try {
            JsonNode n = q.getAnswerJson() == null ? null : om.readTree(q.getAnswerJson()).path(key);
            return n != null && n.isTextual() && n.asText().matches("[A-Z_]{1,30}") ? n.asText() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 저장된 순위 낱말 자리 번호(ANSWER_JSON.rank_idx) → 질문 낱말. 없거나 읽을 수 없으면 빈 목록. */
    private List<String> storedRankTerms(ArchiveQuery q, List<String> toks) {
        List<String> out = new ArrayList<String>();
        try {
            JsonNode idx = q.getAnswerJson() == null ? null : om.readTree(q.getAnswerJson()).path("rank_idx");
            if (idx != null && idx.isArray()) {
                for (JsonNode n : idx) {
                    int i = n.asInt(-1);
                    if (i >= 0 && i < toks.size()) {
                        out.add(toks.get(i));
                    }
                }
            }
        } catch (Exception e) {
            return new ArrayList<String>();
        }
        return out;
    }

    private JsonNode storedCounts(ArchiveQuery q) {
        try {
            JsonNode n = q.getAnswerJson() == null ? null : om.readTree(q.getAnswerJson()).path("counts");
            return n != null && n.isObject() ? n : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 저장된 질문 해석(ANSWER_JSON.intent) — 없거나 읽을 수 없으면 null(옛 기록). */
    private JsonNode storedIntent(ArchiveQuery q) {
        try {
            return q.getAnswerJson() == null ? null : om.readTree(q.getAnswerJson()).path("intent");
        } catch (Exception e) {
            return null;
        }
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
        if ("CLARIFY".equals(mode)) {
            return new Ans("CLARIFY", new ArrayList<Sent>(), null);   // 되물음을 다시 열면 문구만 — 후보는 다시 내지 않는다
        }
        if ("NO_HISTORY".equals(mode)) {
            return new Ans("NO_HISTORY", new ArrayList<Sent>(), null);   // 그때의 판정을 보인다(인용 없음)
        }
        JsonNode si = a.path("intent");
        String sFrom = si.path("date_from").isTextual() ? si.path("date_from").asText() : null;
        String sTo = si.path("date_to").isTextual() ? si.path("date_to").asText() : null;
        String sLabel = si.path("period_label").isTextual() ? si.path("period_label").asText() : null;
        List<Sent> kept = new ArrayList<Sent>();
        if ("DEMO".equals(mode)) {
            ArchiveDemoAnswers.Item item = demoOn() ? demo.byPreset(a.path("preset_id").asText(null)) : null;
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
        if ("EXTRACT".equals(mode) && ArchiveChangeAnswer.FORMAT.equals(a.path("format").asText("")) && settings.isChangeFormat()) {
            // 변경 이유 답 — 저장된 인용 번호를 지금 권한으로 다시 판정하고, 보이는 기록만으로 절·표를 새로 만든다(저장한 문장은 없다). 못 만들면 아래 일반 발췌로.
            Ans re = rebuildChange(c, q, a);
            if (re != null) {
                for (ArchiveChangeAnswer.Row r : re.chg.rows) {
                    for (String id : r.refs) {
                        Rec rr = c.find(parseRef(id));
                        if (rr != null) {
                            byId.put(rr.id, rr);
                        }
                    }
                }
                return re;
            }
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
            // LLM 답 문장은 저장하지 않으므로(옛 기록에 text 가 있어도 쓰지 않는다) EXTRACT 와 같이 지금 권한으로 발췌를 새로 만든다.
            // 금고 약정·사업계획은 처음 답과 같은 extractText(짧은 한 줄이라 통째로)를 쓴다.
            Rec first = byId.get(refs.get(0));
            kept.add(new Sent(selectionLead(first, sFrom, sTo, sLabel) + extractText(first, toks), refs));
        }
        if (kept.isEmpty()) {
            return none;
        }
        Ans reopened = new Ans("EXTRACT", kept, null);
        if ("LLM".equals(mode)) {
            reopened.reopenedFrom = "LLM";
        }
        return reopened;
    }

    /** 변경 이유 답 다시 열기 — 저장된 인용 번호(중복 없이) → 지금 권한으로 보이는 기록 → 같은 조립. 질문 글에서 대상 낱말을 다시 읽는다. */
    private Ans rebuildChange(Ctx c, ArchiveQuery q, JsonNode a) {
        List<String> targets = ArchiveChangeAnswer.targetsOf(q.getQuestion());
        if (targets.isEmpty()) {
            return null;
        }
        LinkedHashMap<String, Rec> seen = new LinkedHashMap<String, Rec>();
        for (JsonNode s : a.path("sentences")) {
            for (JsonNode rn : s.path("refs")) {
                Ref ref = parseRef(rn.asText(""));
                Rec r = ref == null ? null : c.find(ref);
                if (r != null) {
                    seen.put(r.id, r);
                }
            }
        }
        List<Rec> recs = withoutAttend(new ArrayList<Rec>(seen.values()));
        if (recs.isEmpty()) {
            return null;
        }
        return ArchiveChangeAnswer.build(recs, targets, ArchiveChangeAnswer.labelOf(q.getQuestion(), targets), q.getQuestion());
    }

    // ── 예시 질문 ──────────────────────────────────────────────────────────

    /** 이 사용자에게 인용이 모두 보이는 예시 질문만(L-4) — 못 보는 항목은 목록에서 아예 빠진다. 기능이 꺼져 있으면 빈 목록. */
    public Map<String, Object> presets(SysUser me, Actor actor, BoardUiIds.Ui ui) {
        throttle(actor, ui, lastPresets, "PRESETS");   // 풀 전체를 훑는 읽기라 검색처럼 사번별 최소 간격을 둔다(F8)
        List<Object> items = new ArrayList<Object>();
        if (demoOn()) {
            Pool pool = buildPool(new Ctx(me, minutesOk(actor)), ArchiveQueryIntent.Intent.none());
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
