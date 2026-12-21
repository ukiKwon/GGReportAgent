package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepAttach;
import com.kbstar.kgi.ggreport.web.domain.BidPrepTask;
import com.kbstar.kgi.ggreport.web.domain.PrepBoardCheck;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.PrepIn;
import com.kbstar.kgi.ggreport.web.mapper.PrepBoardMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import com.kbstar.kgi.ggreport.web.support.ScoringCache;
import com.kbstar.kgi.ggreport.web.support.ScoringTable;

/**
 * 사전준비 첨부 원본 보관(NEXT 71, 025) — 올리기·목록·내려받기·무효 처리. T3 확정본 지정은 {@link PrepService} 가 한다.
 *
 * <p>규칙(사용자 결정 2026-11-10): 형식은 xlsx·docx·pdf·hwpx 만(HWP 거부), 주민·외국인등록·카드번호는 차단(422), 이메일·전화는 경고 후 저장,
 * 열람·내려받기는 <b>그 건의 활성 담당자와 영업부장</b>만(그 밖은 없는 건과 같은 404), 올리기·무효 처리는 활성 담당자만,
 * 원본 보관 — 물리 삭제는 없고 무효 처리(VALID_YN=0)만 있다. 확정본으로 지정된 첨부는 무효 처리할 수 없다(409 ATTACH_IN_USE).
 *
 * <p>저장: 파일 이름은 서버가 만든 32자리 키뿐이다(원래 이름은 DB 에만). 임시 파일에 쓴 뒤 이동하고 정규 경로가 저장 루트 아래인지 확인한다.
 * DB 저장이 실패하거나 트랜잭션이 되돌아가면 파일을 지운다. 건당 50개·300MB 한도는 무효 처리한 것도 센다(파일이 남으므로).
 * 같은 건 안의 올리기·무효 처리·확정본 지정은 BID_PREP 행 FOR UPDATE 로 직렬화한다 — 잠금은 느린 검사(파일 열기) 뒤에 잡는다.
 *
 * <p>⚠️ 사번은 X-Emp-No 자기신고일 수 있다 — 이 담당자·영업부장 검사는 업무 규칙이지 사칭 방지가 아니다(UPLOADED_VERIFIED 가 사실만 적는다).
 * 오류 문구·접근 이력에 파일 이름·값을 싣지 않는다.
 */
@Service
public class PrepAttachService {

    private static final Logger LOG = LoggerFactory.getLogger(PrepAttachService.class);

    /** 파일 하나 상한(D4). BoardWriteLimitFilter 가 같은 값으로 본문 상한을 건다. */
    public static final long MAX_FILE_BYTES = 30L * 1024 * 1024;
    static final long MAX_TOTAL_BYTES = 300L * 1024 * 1024;
    static final int MAX_COUNT = 50;
    static final int MAX_NAME = 200;

    private static final String TASK_T3 = "T3";
    private static final String TASK_T4 = "T4";
    /** 과제가 아닌 단계 자료(사용자 2026-11-25): 입찰공고 원본 · 이사회 추가 자료 · 이사회 결과 문서. 보관·검사·권한은 과제 첨부와 같다. */
    /**
     * 선정 평가표 읽기 상한(security 11-25 F3·NEXT 121 하-2) — 최근 5개, 파일당 30MB,
     * 결과 기억 200건·무게 800만(글자 수 + 문자열마다 24, Java 8 문자열 기준 약 16MB + 객체 부담, 가장 오래 안 쓴 것부터 버린다 — 한 건 무게가 100만을 넘으면 기억하지 않는다).
     */
    static final int SCORING_MAX_FILES = 5;
    static final long SCORING_MAX_BYTES = 30L * 1024 * 1024;
    static final int SCORING_CACHE_ENTRIES = 200;
    static final long SCORING_CACHE_CHARS = 8_000_000L;
    private static final ScoringCache SCORING_CACHE = new ScoringCache(SCORING_CACHE_ENTRIES, SCORING_CACHE_CHARS);
    static final String KIND_NOTICE = "NOTICE";
    static final String KIND_BOARD_ADD = "BOARD_ADD";
    static final String KIND_BOARD_RES = "BOARD_RES";
    /** 11단계 제출서류 파일 종류(NEXT 133 1차에 쓰던 값) — 사용자 11-29 로 새로 받지 않는다(UPLOAD_KINDS 에서 뺌). 이미 있는 행은 일반 목록·내려받기·삭제 규칙 그대로. */
    static final String KIND_SUBMIT = "SUBMIT";
    /** 위원회 자료·결과 문서(NEXT 143 단계 4) — 재무(FIN)·사업(BIZ) 위원회 단계 자료. 업로드는 이 단계가 명시 '대상 아님'이면 409 STAGE_NON_TARGET. */
    static final String KIND_FIN_DOC = "FIN_DOC", KIND_FIN_RES = "FIN_RES", KIND_BIZ_DOC = "BIZ_DOC", KIND_BIZ_RES = "BIZ_RES";
    /** 제시 금리 승인 문서(NEXT 145 3b, 12-06 부터 구획 4 '승인 결과 확인'·선택) — 명시 '대상 아님'이면 409 STAGE_NON_TARGET, 끝난 건이면 409 CASE_CLOSED. 개인정보 관문(NEXT 137)은 아직 경고만(차단 없음). */
    static final String KIND_RATE_PRE = "RATE_PRE";
    /** 금리 승인 구획 3 담당자 파일(12-06, 위원회 FIN_DOC 과 같은 규칙) — 명시 '대상 아님'이면 409 STAGE_NON_TARGET. 완료·대상 아님 막기에는 쓰지 않고, 추정 판정(ratePreInferred)에만 문서 수로 더한다. */
    static final String KIND_RATE_DOC = "RATE_DOC";
    /** 제안서 작성 구간 4단계 재편(12-07) — 3단계 '제안서 품의 자료'. 공고(NOTICE·T4)와 별개 종류라 공고 추출·평가표에 읽히지 않는다. 업로드 권한·상태는 다른 종류와 같고, 끝난 건은 409 CASE_CLOSED. (2단계는 자동 연계라 올리는 종류 없음) */
    static final String KIND_PROP_APPR = "PROP_APPR";
    /**
     * 제안서 작성 4단계 제안발표(PT)(12-11) — PT_DOC '발표용 제안서'·PT_SCRIPT '발표 스크립트'. 둘 다 선택 자료(완료 조건 아님), 여러 파일(교체 없음 — 올리기·삭제만).
     * 확장자는 pptx·pdf·docx 만(PrepAttachInspector.PT_EXTS). 올리기는 활성 담당 영업만(다른 종류와 같음). 끝난 건 409 CASE_CLOSED, 현황표 PT 대상 아님 409 STAGE_NON_TARGET.
     */
    static final String KIND_PT_DOC = "PT_DOC", KIND_PT_SCRIPT = "PT_SCRIPT";
    /**
     * 12-11 협약 '협약 자료(선택)' — 완료 조건 아님. 확장자는 기본(PrepAttachInspector.EXTS), 올리기는 활성 담당 영업만.
     * 팀장 확인 잠금의 예외(PrepLeadLock.OPEN_ATTACH_KINDS)이고, 협약식 완료 뒤(끝난 건)에도 올릴 수 있게 CASE_CLOSED 로 막지 않는다.
     */
    static final String KIND_AGREE_DOC = "AGREE_DOC";
    private static final java.util.Set<String> UPLOAD_KINDS = java.util.Collections.unmodifiableSet(new java.util.HashSet<>(
            java.util.Arrays.asList(TASK_T3, TASK_T4, KIND_NOTICE, KIND_BOARD_ADD, KIND_BOARD_RES,
                    KIND_FIN_DOC, KIND_FIN_RES, KIND_BIZ_DOC, KIND_BIZ_RES, KIND_RATE_PRE, KIND_RATE_DOC,
                    KIND_PROP_APPR, KIND_PT_DOC, KIND_PT_SCRIPT, KIND_AGREE_DOC)));
    private static final Pattern STORE_KEY = Pattern.compile("[0-9a-f]{32}");
    /** 판(版)을 올릴 수 있는 종류 — 4단계 T3 · 5단계 FIN_DOC · 6단계 BIZ_DOC · 7단계 BOARD_ADD(사용자 12-22). 결과 문서(*_RES)는 넣지 않는다. */
    static final java.util.Set<String> REV_KINDS = java.util.Collections.unmodifiableSet(new java.util.HashSet<>(
            java.util.Arrays.asList(TASK_T3, KIND_FIN_DOC, KIND_BIZ_DOC, KIND_BOARD_ADD)));
    /** 첨부 행의 CONFIRMED_YN 으로 확정본을 표시하는 종류 — T3 는 기존 BID_PREP_TASK.REF_ATTACH_ID 를 그대로 쓴다. */
    static final java.util.Set<String> CONFIRM_KINDS = java.util.Collections.unmodifiableSet(new java.util.HashSet<>(
            java.util.Arrays.asList(KIND_FIN_DOC, KIND_BIZ_DOC, KIND_BOARD_ADD)));

    private final PrepMapper mapper;
    private final BidAssignmentService assignments;
    private final SysUserMapper users;
    private final AppProperties props;
    private final PrepMeetingDates meetings;   // NEXT 143 단계 4 — 단계 '대상 아님' 읽기(업로드 막기)
    private final PrepBoardMapper board;       // 12-11 PT 대상 아님(현황표 PT 칸) 읽기
    private final PrepLeadLock leadLock;       // 12-11 ⑬ⓑ — [제안 준비완료] 결재 뒤 올리기·삭제 잠금(발표 자료 제외)
    /** 12-12 — 검사를 통과한 공고를 올리면 알린다(커밋 뒤 제출서류 후보 미리 읽기). 없으면(시험 구성 등) 알리지 않는다. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher events;
    /** 웹 공동편집 문서 서버 확인(12-22) — 없으면(시험 구성 등) 신호 false. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CoeditHealth coeditHealth;

    public PrepAttachService(PrepMapper mapper, BidAssignmentService assignments, SysUserMapper users,
                             AppProperties props, PrepMeetingDates meetings, PrepBoardMapper board, PrepLeadLock leadLock) {
        this.leadLock = leadLock;
        this.meetings = meetings;
        this.board = board;
        this.mapper = mapper;
        this.assignments = assignments;
        this.users = users;
        this.props = props;
    }

    /** 내려받기 결과 — 원래 이름(헤더 인코딩용)과 본문. */
    public static final class Download {
        private final String name;
        private final byte[] bytes;

        Download(String name, byte[] bytes) {
            this.name = name;
            this.bytes = bytes;
        }

        public String getName() { return name; }
        public byte[] getBytes() { return bytes; }
    }

    // ── 올리기(9) ────────────────────────────────────────────────────────

    /**
     * 순서: 담당자(403) → 건(404)·상태(409) → 과제 코드·파일 있음(400) → 크기(413) → 이름(400)·확장자(400)·머리말(400) → 한도(409 ATTACH_LIMIT) →
     * 내용 검사(400·422) → 건 잠금·상태·한도 재확인 → (위원회·이사회 단계 자료) 해당 단계가 명시 대상 아님이면 409 STAGE_NON_TARGET → 저장·DB 기록.
     * 개인정보 관문(NEXT 137)은 아직 경고만 남기고 차단하지 않는 기존 검사 그대로를 첨부 4종(FIN·BIZ 자료·결과)에도 똑같이 적용한다 — 따로 더 막지 않는다.
     */
    @Transactional
    public Map<String, Object> upload(SysUser me, Actor actor, String bidCaseId, String taskCdRaw, MultipartFile file) {
        return uploadCore(me, actor, bidCaseId, taskCdRaw, file, null);
    }

    /** 새 판 올리기 요청(rev_of·base_rev·force) — 건 잠금 뒤에 checkRevision 이 판정한다. */
    static final class RevReq {
        final Long priorId; final int baseRev; final boolean force; final boolean coedit;
        RevReq(Long priorId, int baseRev, boolean force) { this(priorId, baseRev, force, false); }
        RevReq(Long priorId, int baseRev, boolean force, boolean coedit) { this.priorId = priorId; this.baseRev = baseRev; this.force = force; this.coedit = coedit; }
    }

    /**
     * 새 판 올리기 — 기존 upload 검사 흐름(형식·크기·개인정보·건 잠금·단계 대상 아님·결재 잠금)을 그대로 탄다.
     * 순서: 스위치(404 FEATURE_OFF) → 담당자(403) → rev_of(409 ATTACH_NOT_ELIGIBLE: 판 종류가 아님/없음) → base_rev(400) → 기존 흐름 → [건 잠금 뒤] 확정본이면 409 ATTACH_IN_USE → 더 새 판이 있으면 409 REV_STALE(force=true 면 통과).
     */
    @Transactional
    public Map<String, Object> uploadRevision(SysUser me, Actor actor, String bidCaseId, String revOfRaw,
                                               String baseRevRaw, String forceRaw, MultipartFile file) {
        requireRevEnabled();
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 첨부를 올릴 수 있습니다.");
        }
        Long of = parseId(revOfRaw);
        BidPrepAttach prior = of == null ? null : mapper.selectAttachRev(bidCaseId, of);
        if (prior == null || !REV_KINDS.contains(prior.getTaskCd())) {
            throw coded(409, "ATTACH_NOT_ELIGIBLE", "새 판을 올릴 수 없는 첨부입니다.");
        }
        if (baseRevRaw == null || !baseRevRaw.trim().matches("[0-9]{1,5}") || Integer.parseInt(baseRevRaw.trim()) < 1) {
            throw coded(400, "BAD_VALUE", "base_rev(내가 받은 판 번호)가 필요합니다.");
        }
        boolean force = forceRaw != null && "true".equalsIgnoreCase(forceRaw.trim());
        return uploadCore(me, actor, bidCaseId, prior.getTaskCd(), file,
                new RevReq(of, Integer.parseInt(baseRevRaw.trim()), force));
    }

    /**
     * 웹에서 함께 고치기(OnlyOffice) 저장 — 콜백이 받은 파일을 새 판으로. uploadCore 흐름(담당자 403·형식·크기·개인정보 422·건 잠금·결재 잠금 409·확정본 409) 그대로.
     * 더 새 판이 있으면 force 로 저장하고 이력 사유를 COEDIT_FORCED, 아니면 COEDIT 로 남긴다. me = 문서 서버가 알려 준 마지막 편집자(자기신고 사번 → UPLOADED_VERIFIED 0).
     */
    @Transactional
    public Map<String, Object> saveCoedit(SysUser me, String bidCaseId, long openedAttachId, int baseRev, String name, byte[] data) {
        requireRevEnabled();
        BidPrepAttach prior = mapper.selectAttachRev(bidCaseId, openedAttachId);
        if (prior == null || !REV_KINDS.contains(prior.getTaskCd())) {
            throw coded(409, "ATTACH_NOT_ELIGIBLE", "새 판을 올릴 수 없는 첨부입니다.");
        }
        return uploadCore(me, Actor.claimed(me.getEmpNo()), bidCaseId, prior.getTaskCd(), new BytesFile(name, data),
                new RevReq(openedAttachId, baseRev, true, true));
    }

    /** 메모리 바이트를 MultipartFile 로 — uploadCore 를 그대로 태우려는 것. */
    static final class BytesFile implements MultipartFile {
        private final String name;
        private final byte[] data;
        BytesFile(String name, byte[] data) { this.name = name; this.data = data == null ? new byte[0] : data; }
        @Override public String getName() { return "file"; }
        @Override public String getOriginalFilename() { return name; }
        @Override public String getContentType() { return "application/octet-stream"; }
        @Override public boolean isEmpty() { return data.length == 0; }
        @Override public long getSize() { return data.length; }
        @Override public byte[] getBytes() { return data; }
        @Override public java.io.InputStream getInputStream() { return new java.io.ByteArrayInputStream(data); }
        @Override public void transferTo(java.io.File dest) throws IOException { Files.write(dest.toPath(), data); }
    }

    private Map<String, Object> uploadCore(SysUser me, Actor actor, String bidCaseId, String taskCdRaw, MultipartFile file, RevReq rev) {
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 첨부를 올릴 수 있습니다.");
        }
        BidPrep p = requirePrep(bidCaseId);
        if (!PrepService.TASK_STATES.contains(p.getStateCd())) {
            throw stateChanged();
        }
        String task = taskCdRaw == null ? "" : taskCdRaw.trim();
        if (!UPLOAD_KINDS.contains(task)) {
            throw coded(400, "BAD_VALUE", "첨부할 과제를 고르세요.");
        }
        if (file == null || file.isEmpty()) {
            throw coded(400, "BAD_VALUE", "파일을 선택하세요.");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw tooLarge();
        }
        String name = cleanName(file.getOriginalFilename());
        String ext = PrepAttachInspector.extOf(name);
        PrepAttachInspector.requireAllowedExt(ext, task);   // task 는 UPLOAD_KINDS 통과 뒤 — PT 종류만 pptx 를 받는다
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw coded(400, "BAD_VALUE", "파일을 읽을 수 없습니다.");
        }
        if (data.length > MAX_FILE_BYTES) {
            throw tooLarge();
        }
        PrepAttachInspector.checkMagic(ext, data);
        requireRoom(bidCaseId, data.length);
        PrepAttachInspector.rejectBlockedText(name);
        PrepAttachInspector.Result scan = PrepAttachInspector.inspect(ext, data, isPtKind(task));   // 느린 검사 — 건 잠금 밖에서
        String sha = sha256(data);

        String state = mapper.selectStateForUpdate(bidCaseId);   // 이 뒤부터 같은 건의 올리기·무효·지정이 줄을 선다
        if (state == null) {
            throw ApiException.notFound("prep not found");
        }
        if (!PrepService.TASK_STATES.contains(state)) {
            throw stateChanged();
        }
        requireRoom(bidCaseId, data.length);
        if (!PrepLeadLock.OPEN_ATTACH_KINDS.contains(task)) {   // 12-11 ⑬ⓑ — 발표 자료·협약 자료만 열림
            leadLock.require(bidCaseId);
        }
        if (KIND_RATE_PRE.equals(task)) {   // 건 잠금 뒤 — 끝난 건(탈락·협약 완료)에 문서를 올려 금리 승인 상태가 바뀌지 않게(security P2). 다른 종류는 기존 동작 그대로
            requireRateCaseOpen(bidCaseId, "끝난 건에는 금리 승인 문서를 올릴 수 없습니다.");
        } else if (KIND_PROP_APPR.equals(task)) {   // 12-07 — 끝난 건에 제안서 서류를 올려 2·3단계 판정이 바뀌지 않게
            requireRateCaseOpen(bidCaseId, "끝난 건에는 제안서 서류를 올릴 수 없습니다.");
        } else if (isPtKind(task)) {   // 12-11 — 끝난 건·대상 아님(현황표 PT)이면 발표 자료를 올리지 못한다(행사 일정 저장과 같은 판정)
            requireRateCaseOpen(bidCaseId, "끝난 건에는 발표 자료를 올릴 수 없습니다.");
            PrepBoardCheck pt = board.selectCurrentOne(bidCaseId, EventSchedules.PT);
            if (pt != null && EventSchedules.nonTargetMark(EventSchedules.PT, pt.getMarkCd())) {
                throw coded(409, "STAGE_NON_TARGET", "대상 아님으로 정한 단계에는 자료를 올릴 수 없습니다.");
            }
        }
        if (KIND_AGREE_DOC.equals(task)) {   // NEXT 172 P2 — 결과발표 '탈락'이면 협약 자료를 올리지 못한다(비대상·미선택·협약 완료 뒤는 허용)
            requireNotLost(bidCaseId, "탈락으로 기록된 건이라 협약 자료를 올릴 수 없습니다. 결과가 바뀌었으면 결과발표에서 다시 고르세요.");
        }
        String stageStep = stageStepOf(task);   // 건 잠금 뒤 — 해당 단계의 '명시' 개정이 NON_TARGET 이면 막는다(추정 NA 는 막지 않음, 개정 없으면 기존 동작)
        if (stageStep != null && meetings.isNonTarget(bidCaseId, stageStep, true)) {
            throw coded(409, "STAGE_NON_TARGET", "대상 아님으로 정한 단계에는 자료를 올릴 수 없습니다.");
        }

        BidPrepAttach prevRev = rev == null ? null : checkRevision(bidCaseId, rev);   // 건 잠금 뒤 — 확정본 409·낡은 판 409(force 면 통과)

        String key = UUID.randomUUID().toString().replace("-", "");
        Path stored = store(data, key);
        deleteOnRollback(stored);
        String now = Times.nowIso();
        int verified = BoardMaterialService.verified(actor);
        BidPrepAttach a = new BidPrepAttach();
        a.setBidCaseId(bidCaseId);
        a.setTaskCd(task);
        a.setOrigName(name);
        a.setExtCd(ext);
        a.setSizeBytes(data.length);
        a.setSha256(sha);
        a.setStoreKey(key);
        a.setPiiState(scan.checked ? "CHECKED" : "UNCHECKED");
        a.setPiiNote(PrepAttachInspector.note(scan.warnings));
        a.setUploadedBy(me.getEmpNo());
        a.setUploadedAt(now);
        a.setUploadedVerified(verified);
        boolean forced = prevRev != null && rev.baseRev < prevRev.getRevNo();
        try {
            if (prevRev != null) {
                a.setRootAttachId(prevRev.getRootAttachId() == null ? prevRev.getAttachId() : prevRev.getRootAttachId());
                a.setRevNo(prevRev.getRevNo() + 1);
                mapper.insertAttachRev(a);
                if (mapper.supersedeAttach(bidCaseId, prevRev.getAttachId()) != 1) {
                    throw stateChanged();   // 그 사이 다른 판이 올라감 — 롤백되고 파일도 지운다
                }
                String why = rev.coedit ? (forced ? "COEDIT_FORCED" : "COEDIT") : (forced ? "FORCED" : null);   // 웹 공동편집 저장은 고정 표식 COEDIT
                mapper.insertLogAttach(bidCaseId, "REV_UPLOAD", state, state, task, a.getAttachId(), prevRev.getAttachId(), why,
                        me.getEmpNo(), verified, now);   // 첨부 번호만 — 파일 이름·내용 없음. force 로 덮어쓴 경우 사유 칸에 고정 표식 FORCED
            } else {
                mapper.insertAttach(a);
                mapper.insertLogAttach(bidCaseId, "ATTACH_ADD", state, state, task, a.getAttachId(), null, null,
                        me.getEmpNo(), verified, now);
            }
        } catch (RuntimeException e) {
            deleteQuietly(stored);   // DB 가 실패하면 파일을 남기지 않는다
            throw e;
        }
        if (events != null && KIND_NOTICE.equals(task) && scan.checked) {
            events.publishEvent(new NoticeStored(bidCaseId, a.getAttachId()));   // 커밋 뒤에만 처리된다(@TransactionalEventListener) — 올리기 응답을 막지 않는다
        }
        Map<String, Object> m = row(a, null, new HashMap<String, String>());
        Map<String, Object> pii = new LinkedHashMap<>();
        pii.put("blocked", false);
        pii.put("warnings", PrepAttachInspector.warningList(scan.warnings));
        pii.put("checked", scan.checked);
        m.put("pii", pii);
        if (prevRev != null) {
            m.put("superseded_attach_id", prevRev.getAttachId());
            m.put("forced", forced);   // true = 더 새 판이 있는데 force 로 올림
        }
        return m;
    }

    // ── 목록(10)·내려받기(11) ────────────────────────────────────────────

    /** 목록 — 활성 담당자·자기 팀 영업팀장·영업부장.그 밖은 404(건이 없는 것과 같은 응답). 메타만(파일 본체 없음). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(SysUser me, String bidCaseId) {
        boolean historyOnly = requireViewer(me, bidCaseId);
        Long confirmed = confirmedId(bidCaseId);
        Map<String, String> names = new HashMap<>();
        List<Map<String, Object>> out = new ArrayList<>();
        for (BidPrepAttach a : (props.isPrepRevEnabled() ? mapper.selectAttachListRev(bidCaseId) : mapper.selectAttachList(bidCaseId))) {
            out.add(row(a, confirmed, names));
        }
        if (historyOnly) {
            PrepService.scrubEmpNos(out);   // 184 N1 — uploaded_by·voided_by 의 emp_no 를 가린다(이름은 둔다, 상세 S5 와 같은 방식)
        }
        return out;
    }

    /**
     * 내려받기 — 목록과 같은 열람 규칙. 번호는 숫자만 받는다(그 밖은 404). 디스크 파일의 해시를 다시 계산해 기록과 다르면 500(내용을 내보내지 않는다).
     * 무효 처리된 첨부도 내려받을 수 있다(원본 보관). 감사 기록은 컨트롤러가 성공·실패 모두 남긴다.
     */
    @Transactional(readOnly = true)
    public Download download(SysUser me, String bidCaseId, String attachIdRaw) {
        requireViewer(me, bidCaseId);
        Long id = parseId(attachIdRaw);
        BidPrepAttach a = id == null ? null : mapper.selectAttach(bidCaseId, id);
        if (a == null) {
            throw ApiException.notFound("attachment not found");
        }
        Path path = pathOf(a.getStoreKey());
        byte[] bytes;
        try {
            if (path == null || !Files.isRegularFile(path)) {
                throw coded(404, "FILE_MISSING", "첨부 파일이 서버에 없습니다. 관리자에게 알려 주세요.");
            }
            bytes = Files.readAllBytes(path);
        } catch (IOException e) {
            LOG.error("prep attach read failed id={}", a.getAttachId(), e);
            throw new ApiException(500, "첨부 파일을 읽지 못했습니다.");
        }
        if (!a.getSha256().equals(sha256(bytes))) {
            LOG.error("prep attach hash mismatch id={}", a.getAttachId());
            throw new ApiException(500, "첨부 파일 무결성 검사에 실패했습니다. 관리자에게 알려 주세요.");
        }
        return new Download(a.getOrigName(), bytes);
    }

    /**
     * 보관 파일을 읽어 해시가 맞으면 바이트, 없거나 다르면 null(로그는 첨부 번호만). 제출서류 가져오기용(NEXT 133 2차) —
     * 열람 검사는 부르는 쪽(PrepSubmitDocService.guardWrite)이 이미 했다. 파일 이름·본문을 로그에 싣지 않는다.
     */
    public byte[] readVerified(BidPrepAttach a) {
        Path path = pathOf(a.getStoreKey());
        try {
            if (path == null || !Files.isRegularFile(path) || Files.size(path) > MAX_FILE_BYTES) {
                return null;
            }
            byte[] b = Files.readAllBytes(path);
            if (a.getSha256() == null || !a.getSha256().equals(sha256(b))) {
                LOG.warn("prep attach hash mismatch id={}", a.getAttachId());
                return null;
            }
            return b;
        } catch (IOException e) {
            LOG.warn("prep attach read failed id={}", a.getAttachId());
            return null;
        }
    }

    // ── 선정 평가표 옮겨 오기(사용자 2026-11-25) ─────────────────────────

    /**
     * 올려 둔 공고 원본(NOTICE)·RFP 붙임서류(T4)에서 '선정 평가표'(배점 표)를 글자 그대로 옮겨 온다 — LLM 없이 {@link ScoringTable}.
     * 열람 규칙은 첨부 목록과 같다(담당자·자기 팀 영업팀장·영업부장, 그 밖은 404). 최근에 올린 파일부터 보고 처음 찾은 표를 돌려준다.
     * 응답: found, reason(NO_FILE 올린 파일 없음 · NOT_FOUND 읽을 수 있는 파일에 표가 없음), files(살펴본 파일 수),
     * 찾았으면 attach_id·file·kind(TABLE 행·칸 그대로 / LINES 줄 단위)·rows·total('계' 줄의 숫자)·page(PDF 쪽).
     * 값은 고치지 않는다 — 화면이 '원문 대조 필요'로 보인다. 파일을 읽지 못하면(없음·무결성) 그 파일은 건너뛴다.
     *
     * <p>부하 상한(security 11-25 F3): 최근 {@link #SCORING_MAX_FILES}개·파일당 {@link #SCORING_MAX_BYTES} 이하만 읽고, 파싱은
     * {@link ScoringTable#extractTimed} 의 시간 상한 안에서 한다. 결과는 첨부 번호+해시로 기억해 같은 파일을 다시 파싱하지 않는다
     * (첨부는 바뀌지 않는다 — 무효 처리된 파일은 후보에서 빠진다). 트랜잭션을 열지 않는다 — 파일 읽기·파싱 동안 DB 연결을 잡지 않는다.</p>
     */
    public Map<String, Object> scoring(SysUser me, String bidCaseId) {
        return scoring(me, bidCaseId, null);
    }

    /**
     * 후보 표 고르기 — tableRaw(?table=n)는 머리에 '배점'이 든 후보 표 중 번호(0부터 정수). 정수가 아니거나 음수, 또는 후보 수 이상이면 400.
     * 응답에는 병합을 복원한 cells[{r,c,rs,cs,text}]·row_count·col_count·table(고른 번호)·candidate_count·candidate_heads 가 더해진다(TABLE 만).
     */
    public Map<String, Object> scoring(SysUser me, String bidCaseId, String tableRaw) {
        requireViewer(me, bidCaseId);
        int table = 0;
        if (tableRaw != null && !tableRaw.trim().isEmpty()) {
            try {
                table = Integer.parseInt(tableRaw.trim());
            } catch (NumberFormatException e) {
                throw new ApiException(400, "표 번호는 0 이상의 정수여야 합니다.");
            }
            if (table < 0 || table >= ScoringTable.MAX_CANDIDATES) {
                throw new ApiException(400, "표 번호가 범위를 벗어났습니다.");
            }
        }
        List<BidPrepAttach> cands = new ArrayList<>();
        for (BidPrepAttach a : mapper.selectAttachList(bidCaseId)) {
            boolean kind = KIND_NOTICE.equals(a.getTaskCd()) || TASK_T4.equals(a.getTaskCd());
            boolean ext = "hwpx".equals(a.getExtCd()) || "pdf".equals(a.getExtCd());
            if (a.getValidYn() == 1 && kind && ext) {
                cands.add(a);
            }
        }
        cands.sort((x, y) -> Long.compare(y.getAttachId(), x.getAttachId()));   // 최근에 올린 것부터
        if (cands.size() > SCORING_MAX_FILES) {
            cands = new ArrayList<>(cands.subList(0, SCORING_MAX_FILES));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("files", cands.size());
        for (BidPrepAttach a : cands) {
            if (a.getSizeBytes() > SCORING_MAX_BYTES) {
                continue;
            }
            String cacheKey = a.getAttachId() + ":" + a.getSha256() + ":" + table;
            ScoringCache.Hit known = SCORING_CACHE.get(cacheKey);
            if (known != null) {
                if (known.getResult() != null) {
                    return scoringFound(out, a, known.getResult());
                }
                continue;
            }
            Path path = pathOf(a.getStoreKey());
            byte[] bytes;
            try {
                if (path == null || !Files.isRegularFile(path)) {
                    continue;
                }
                bytes = Files.readAllBytes(path);
            } catch (IOException e) {
                LOG.error("prep attach read failed id={}", a.getAttachId(), e);
                continue;
            }
            if (!a.getSha256().equals(sha256(bytes))) {
                LOG.error("prep attach hash mismatch id={}", a.getAttachId());
                continue;
            }
            ScoringTable.Timed timed = ScoringTable.extractTimed(a.getExtCd(), bytes, table);
            if (timed.isTimedOut()) {
                continue;   // 시간 안에 못 읽은 파일은 기억하지 않는다(다음에 다시 시도)
            }
            ScoringTable.Result t = timed.getResult();
            SCORING_CACHE.put(cacheKey, t);   // 너무 큰 결과는 기억하지 않는다(ScoringCache — NEXT 121 하-2)
            if (t != null) {
                return scoringFound(out, a, t);
            }
        }
        out.put("found", false);
        out.put("reason", cands.isEmpty() ? "NO_FILE" : "NOT_FOUND");
        return out;
    }

    private static Map<String, Object> scoringFound(Map<String, Object> out, BidPrepAttach a, ScoringTable.Result t) {
        out.put("found", true);
        out.put("attach_id", a.getAttachId());
        out.put("file", a.getOrigName());
        out.put("kind", t.getKind());
        out.put("rows", t.getRows());
        out.put("total", t.getTotal());
        out.put("page", t.getPage());
        if (t.getCells() != null) {   // HWPX 병합 복원(추가 필드)
            if (t.isOutOfRange()) {
                throw new ApiException(400, "표 번호가 범위를 벗어났습니다.");
            }
            List<Map<String, Object>> cells = new ArrayList<>();
            for (ScoringTable.Cell c : t.getCells()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("r", c.getR());
                m.put("c", c.getC());
                m.put("rs", c.getRs());
                m.put("cs", c.getCs());
                m.put("text", c.getText());
                cells.add(m);
            }
            out.put("cells", cells);
            out.put("row_count", t.getRowCount());
            out.put("col_count", t.getColCount());
            out.put("table", t.getTableIndex());
            out.put("candidate_count", t.getCandidateCount());
            out.put("candidate_heads", t.getCandidateHeads());
        }
        return out;
    }

    // ── 무효 처리(12) ────────────────────────────────────────────────────

    /**
     * 무효 처리(논리 삭제) — 올린 사람이면서 지금 활성 담당자이거나 이 건 팀의 영업팀장일 때만(사용자 결정 2026-11-11, 11-27). 이미 무효면 409 STATE_CHANGED, 확정본이면 409 ATTACH_IN_USE.
     * 사유는 선택(비면 이력에 '(사유 없음)', 있으면 1~200자·개인정보 422). 파일은 지우지 않는다. 화면 문구는 '삭제'.
     */
    @Transactional
    public Map<String, Object> voidAttach(SysUser me, Actor actor, String bidCaseId, String attachIdRaw, PrepIn.Reason in) {
        boolean leadRole = BidAssignmentService.LEAD_ROLE.equals(me.getRole() == null ? "" : me.getRole().trim());
        boolean assignee = assignments.isActiveAssignee(bidCaseId, me.getEmpNo());
        if (!leadRole && !assignee) {
            throw new ApiException(403, "첨부를 올린 담당자 또는 이 건 팀의 영업팀장만 삭제할 수 있습니다.");
        }
        BidPrep prepRow = requirePrep(bidCaseId);
        boolean lead = leadRole && WatchGate.isGoal(prepRow) && assignments.leadsCaseTeam(me, prepRow);   // 팀장 자격은 자기 팀 건만(사용자 11-27). 관심 건에는 '그 건 팀장' 자격이 없다(140 C2b D5)
        if (leadRole && !lead && !assignee) {
            throw ApiException.notFound("prep not found");   // 다른 팀 팀장 — 열람과 같은 404(존재 은닉, security 11-27 하-3)
        }
        String state = mapper.selectStateForUpdate(bidCaseId);
        if (state == null) {
            throw ApiException.notFound("prep not found");
        }
        if (!PrepService.TASK_STATES.contains(state)) {
            throw stateChanged();
        }
        Long id = parseId(attachIdRaw);
        BidPrepAttach a = id == null ? null : mapper.selectAttach(bidCaseId, id);
        if (a == null) {
            throw ApiException.notFound("attachment not found");
        }
        if (!lead && !me.getEmpNo().equals(a.getUploadedBy())) {
            throw new ApiException(403, "첨부를 올린 담당자 또는 이 건 팀의 영업팀장만 삭제할 수 있습니다.");
        }
        if (a.getValidYn() != 1) {
            throw stateChanged();
        }
        if (!PrepLeadLock.OPEN_ATTACH_KINDS.contains(a.getTaskCd())) {   // 12-11 ⑬ⓑ
            leadLock.require(bidCaseId);
        }
        if (KIND_RATE_PRE.equals(a.getTaskCd())) {   // 건 잠금 뒤 — 끝난 건의 금리 승인 문서를 무효로 해 승인 상태가 바뀌지 않게(업로드와 같은 판정, security 하)
            requireRateCaseOpen(bidCaseId, "끝난 건의 금리 승인 문서는 삭제할 수 없습니다.");
        }
        if (KIND_PROP_APPR.equals(a.getTaskCd())) {
            requireRateCaseOpen(bidCaseId, "끝난 건의 제안서 서류는 삭제할 수 없습니다.");
        }
        if (isPtKind(a.getTaskCd())) {
            requireRateCaseOpen(bidCaseId, "끝난 건의 발표 자료는 삭제할 수 없습니다.");
        }
        if (KIND_AGREE_DOC.equals(a.getTaskCd())) {   // NEXT 172 P2 — 탈락 건만 막는다(협약 완료 뒤에는 그대로 삭제 가능)
            requireNotLost(bidCaseId, "탈락으로 기록된 건이라 협약 자료를 지울 수 없습니다. 결과가 바뀌었으면 결과발표에서 다시 고르세요.");
        }
        if (mapper.selectRefUseForUpdate(bidCaseId, id).size() > 0) {   // 건 잠금 뒤 — 잠금 읽기(최신 커밋 값)
            throw coded(409, "ATTACH_IN_USE", "확정본으로 지정된 첨부는 삭제할 수 없습니다. 먼저 확정본 지정을 해제하세요.");
        }
        if (props.isPrepRevEnabled()) {   // 123 — 확정 문서는 삭제 불가, 옛 판은 직접 삭제 불가
            BidPrepAttach r = mapper.selectAttachRevForUpdate(bidCaseId, id);
            if (r != null && r.getSupersededYn() == 1) { throw stateChanged(); }
            if (r != null && r.getConfirmedYn() == 1) {
                throw coded(409, "ATTACH_IN_USE", "확정본으로 지정된 첨부는 삭제할 수 없습니다. 먼저 확정본 지정을 해제하세요.");
            }
        }
        // 사유는 선택 — 비었거나 공백뿐이면 이력에 '(사유 없음)'. 있으면 길이 1~200·개인정보 검사 그대로(checkedText 는 빈 값이면 null).
        String reasonIn = BoardMaterialService.checkedText(in == null ? null : in.getReason(), 200, "사유", false);
        String reason = reasonIn == null ? "(사유 없음)" : reasonIn;
        String now = Times.nowIso();
        if (mapper.voidAttach(bidCaseId, id, me.getEmpNo(), now) != 1) {
            throw stateChanged();
        }
        mapper.insertLogAttach(bidCaseId, "ATTACH_VOID", state, state, a.getTaskCd(), id, null, reason,
                me.getEmpNo(), BoardMaterialService.verified(actor), now);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("attach_id", id);
        m.put("valid", false);
        return m;
    }

    // ── 판 이력 · 문서 확정본(123, 사용자 12-22) ──────────────────────────

    /** 판 이력 — 열람 규칙은 목록과 같다(담당자·팀장·부장, 그 밖은 404). 새 판 먼저. 옛 판 내려받기는 기존 …/{attachId}/content 를 그대로 쓴다. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> revisions(SysUser me, String bidCaseId, String attachIdRaw) {
        requireRevEnabled();
        boolean historyOnly = requireViewer(me, bidCaseId);
        Long id = parseId(attachIdRaw);
        BidPrepAttach a = id == null ? null : mapper.selectAttachRev(bidCaseId, id);
        if (a == null || !REV_KINDS.contains(a.getTaskCd())) {
            throw ApiException.notFound("attachment not found");
        }
        Long root = a.getRootAttachId() == null ? a.getAttachId() : a.getRootAttachId();
        Long confirmed = confirmedId(bidCaseId);
        Map<String, String> names = new HashMap<>();
        List<Map<String, Object>> out = new ArrayList<>();
        for (BidPrepAttach r : mapper.selectRevisions(bidCaseId, root)) {
            out.add(row(r, confirmed, names));
        }
        if (historyOnly) {
            PrepService.scrubEmpNos(out);
        }
        return out;
    }

    /**
     * 5·6·7단계 문서 [확정본으로 지정] — 활성 담당자. 최신 판만(옛 판·무효·종류 밖은 409 ATTACH_NOT_ELIGIBLE). 같은 종류의 기존 확정은 풀린다.
     * 이미 그 문서가 확정이면 아무것도 바꾸지 않고 200. 이력 ATTACH_CONFIRM(이후·이전 첨부 번호). T3 는 기존 끝점을 쓴다.
     */
    @Transactional
    public Map<String, Object> setDocConfirmed(SysUser me, Actor actor, String bidCaseId, String attachIdRaw) {
        requireRevEnabled();
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 확정본을 지정할 수 있습니다.");
        }
        requirePrep(bidCaseId);
        String state = lockedState(bidCaseId);
        leadLock.require(bidCaseId);
        Long id = parseId(attachIdRaw);
        BidPrepAttach a = id == null ? null : mapper.selectAttachRevForUpdate(bidCaseId, id);   // 건 잠금 뒤 잠금 읽기
        if (a == null) {
            throw ApiException.notFound("attachment not found");
        }
        if (!CONFIRM_KINDS.contains(a.getTaskCd()) || a.getValidYn() != 1 || a.getSupersededYn() == 1) {
            throw coded(409, "ATTACH_NOT_ELIGIBLE", "확정본으로 지정할 수 없는 첨부입니다(최신 판이면서 무효가 아니어야 합니다).");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("attach_id", id);
        out.put("confirmed", true);
        if (a.getConfirmedYn() == 1) {
            return out;
        }
        BidPrepAttach prev = mapper.selectConfirmedDoc(bidCaseId, a.getTaskCd());
        String now = Times.nowIso();
        Long prevId = null;
        if (prev != null) {
            prevId = prev.getAttachId();
            mapper.clearDocConfirmed(bidCaseId, prevId);
        }
        if (mapper.setDocConfirmed(bidCaseId, id, me.getEmpNo(), now) != 1) {
            throw stateChanged();
        }
        mapper.insertLogAttach(bidCaseId, "ATTACH_CONFIRM", state, state, a.getTaskCd(), id, prevId, null,
                me.getEmpNo(), BoardMaterialService.verified(actor), now);
        return out;
    }

    /** 문서 [확정본 해제] — 활성 담당자. 지정돼 있지 않으면 409 STATE_CHANGED. 이력 ATTACH_UNCONFIRM(해제한 첨부 번호). */
    @Transactional
    public Map<String, Object> clearDocConfirmed(SysUser me, Actor actor, String bidCaseId, String attachIdRaw) {
        requireRevEnabled();
        if (!assignments.isActiveAssignee(bidCaseId, me.getEmpNo())) {
            throw new ApiException(403, "이 입찰 건의 담당자만 확정본 지정을 해제할 수 있습니다.");
        }
        requirePrep(bidCaseId);
        String state = lockedState(bidCaseId);
        leadLock.require(bidCaseId);
        Long id = parseId(attachIdRaw);
        BidPrepAttach a = id == null ? null : mapper.selectAttachRevForUpdate(bidCaseId, id);   // 건 잠금 뒤 잠금 읽기
        if (a == null) {
            throw ApiException.notFound("attachment not found");
        }
        if (!CONFIRM_KINDS.contains(a.getTaskCd()) || a.getConfirmedYn() != 1
                || mapper.clearDocConfirmed(bidCaseId, id) != 1) {
            throw stateChanged();
        }
        mapper.insertLogAttach(bidCaseId, "ATTACH_UNCONFIRM", state, state, a.getTaskCd(), id, null, null,
                me.getEmpNo(), BoardMaterialService.verified(actor), Times.nowIso());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("attach_id", id);
        out.put("confirmed", false);
        return out;
    }

    // ── 도우미 ───────────────────────────────────────────────────────────

    private void requireRevEnabled() {
        if (!props.isPrepRevEnabled()) {
            throw coded(404, "FEATURE_OFF", "아직 쓸 수 없는 기능입니다.");
        }
    }

    /** 건 행을 FOR UPDATE 로 잠그고 첨부를 다루는 상태인지 확인한다(아니면 404·409). 상태를 돌려준다. */
    private String lockedState(String bidCaseId) {
        String state = mapper.selectStateForUpdate(bidCaseId);
        if (state == null) {
            throw ApiException.notFound("prep not found");
        }
        if (!PrepService.TASK_STATES.contains(state)) {
            throw stateChanged();
        }
        return state;
    }

    /**
     * 건 잠금 뒤에만 부른다. 순서: 최신 판 읽기(FOR UPDATE) → 없거나 무효면 409 STATE_CHANGED →
     * 확정본(문서 확정 또는 T3 REF)이면 409 ATTACH_IN_USE → base_rev 가 최신보다 낮고 force 가 아니면 409 REV_STALE {latest_rev, uploaded_by_name, uploaded_at}.
     * 이름은 올린 사람 이름만(사번 없음). 반환 = 직전(최신) 판.
     */
    private BidPrepAttach checkRevision(String bidCaseId, RevReq rev) {
        BidPrepAttach prior = mapper.selectAttachRevForUpdate(bidCaseId, rev.priorId);   // 건 잠금 뒤 재확인 — 잠금 읽기
        if (prior == null || !REV_KINDS.contains(prior.getTaskCd())) {
            throw coded(409, "ATTACH_NOT_ELIGIBLE", "새 판을 올릴 수 없는 첨부입니다.");
        }
        Long root = prior.getRootAttachId() == null ? prior.getAttachId() : prior.getRootAttachId();
        BidPrepAttach latest = mapper.selectLatestRev(bidCaseId, root);
        if (latest == null || latest.getValidYn() != 1) {
            throw stateChanged();
        }
        if (rev.baseRev > latest.getRevNo()) {   // 받은 판 번호가 최신보다 클 수는 없다(보안 1)
            throw coded(400, "BAD_VALUE", "base_rev(내가 받은 판 번호)가 올바르지 않습니다.");
        }
        if (latest.getConfirmedYn() == 1 || mapper.selectRefUseForUpdate(bidCaseId, latest.getAttachId()).size() > 0) {
            throw coded(409, "ATTACH_IN_USE", "확정본으로 지정된 문서에는 새 판을 올릴 수 없습니다. 먼저 확정본 지정을 해제하세요.");
        }
        if (rev.baseRev < latest.getRevNo() && !rev.force) {
            SysUser u = users.selectByEmpNo(latest.getUploadedBy());
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("code", "REV_STALE");
            d.put("message", "내가 받은 판보다 더 새 판이 올라와 있습니다.");
            d.put("latest_rev", latest.getRevNo());
            d.put("uploaded_by_name", u == null ? null : u.getName());
            d.put("uploaded_at", latest.getUploadedAt());
            throw ApiException.withDetail(409, d);
        }
        return latest;
    }

    /** 건 잠금 뒤에만 부른다 — 끝난 건(탈락·협약 완료)이면 409 CASE_CLOSED. 4칸 mark 는 잠금 읽기. */
    private void requireRateCaseOpen(String bidCaseId, String message) {
        Map<String, String> fm = new HashMap<String, String>();
        for (PrepBoardCheck k : mapper.selectStageMarksOfForUpdate(bidCaseId)) { fm.put(k.getColCd(), k.getMarkCd()); }
        if (PrepStage5.isFinal(fm)) { throw coded(409, "CASE_CLOSED", message); }
    }

    /** 건 잠금 뒤에만 부른다 — 결과발표(RESULT)가 '탈락'(LOST)이면 409 CASE_CLOSED. 비대상(NA)·미선택·선정은 통과. */
    private void requireNotLost(String bidCaseId, String message) {
        for (PrepBoardCheck k : mapper.selectStageMarksOfForUpdate(bidCaseId)) {
            if ("RESULT".equals(k.getColCd()) && PrepStage5.R_LOST.equals(k.getMarkCd())) { throw coded(409, "CASE_CLOSED", message); }
        }
    }

    /** 제안발표(PT) 자료 종류인가(PT_DOC·PT_SCRIPT). null 이면 false. */
    static boolean isPtKind(String task) {
        return KIND_PT_DOC.equals(task) || KIND_PT_SCRIPT.equals(task);
    }

    /** 단계 자료 종류 → 단계 코드(그 밖은 null). */
    private static String stageStepOf(String task) {
        if (KIND_BOARD_ADD.equals(task) || KIND_BOARD_RES.equals(task)) { return PrepSteps.BOARD; }
        if (KIND_FIN_DOC.equals(task) || KIND_FIN_RES.equals(task)) { return PrepSteps.FIN_COMMITTEE; }
        if (KIND_BIZ_DOC.equals(task) || KIND_BIZ_RES.equals(task)) { return PrepSteps.BIZ_COMMITTEE; }
        if (KIND_RATE_PRE.equals(task) || KIND_RATE_DOC.equals(task)) { return PrepSteps.RATE_PRE; }
        return null;
    }

    /** 감사용 — 숫자 번호면 Long, 아니면 null. */
    public static Long parseId(String raw) {
        if (raw == null || !raw.matches("[0-9]{1,18}")) {
            return null;
        }
        return Long.valueOf(raw);
    }

    /**
     * 열람 규칙 — 활성 담당자·자기 팀 영업팀장·영업부장, 그 밖은 404(제출서류 서비스도 쓴다: 같은 패키지).
     * 반환 true = 끝난 건 이력 열람(historyReadable)으로만 통과 — 부르는 쪽이 사번을 가린다(184 N1).
     */
    boolean requireViewer(SysUser me, String bidCaseId) {
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.selectPrep(bidCaseId);
        Boolean w = p == null ? null : assignments.watchDecide(me.getEmpNo(), p);   // 140 C2 F5 — 관심 건은 ♥ 주인·활성 담당만(부장·팀장 분기보다 먼저)
        if (w != null) {
            if (!w.booleanValue()) {
                throw ApiException.notFound("prep not found");
            }
            return false;
        }
        String role = me.getRole() == null ? "" : me.getRole().trim();
        boolean ok = p != null
                && ((BidAssignmentService.HEAD_ROLE.equals(role) && assignments.reachesCase(me, bidCaseId))   // 켜짐 부장 = 자기 부서 건(U2)
                || assignments.isActiveAssignee(bidCaseId, me.getEmpNo())
                || (BidAssignmentService.LEAD_ROLE.equals(role) && assignments.leadsCaseTeam(me, p)
                    && assignments.inReach(p, assignments.reach(me))));   // 자기 팀 영업팀장만 열람(사용자 11-27, 11-11 '전 팀'을 좁힘)
        if (ok) {
            return false;
        }
        if (p != null && assignments.historyReadable(me, p)) {
            return true;   // 184 — 끝난 건 이력 열람자(같은 팀 영업·조직 켜짐 팀장은 부서) 읽기만. 호출처 6곳은 모두 읽기이거나 guardWrite(뒤따르는 활성 담당 403)·업로드·무효의 활성 담당 검사가 따로 막는다
        }
        throw ApiException.notFound("prep not found");   // 없는 건과 열람 불가는 같은 응답
    }

    private BidPrep requirePrep(String bidCaseId) {
        BidPrep p = bidCaseId == null || bidCaseId.isEmpty() || bidCaseId.length() > 64 ? null : mapper.selectPrep(bidCaseId);
        if (p == null) {
            throw ApiException.notFound("prep not found");
        }
        return p;
    }

    private Long confirmedId(String bidCaseId) {
        for (BidPrepTask t : mapper.selectTasks(bidCaseId)) {
            if (TASK_T3.equals(t.getTaskCd())) {
                return t.getRefAttachId();
            }
        }
        return null;
    }

    private void requireRoom(String bidCaseId, long add) {
        if (mapper.countAttach(bidCaseId) >= MAX_COUNT || mapper.sumAttachBytes(bidCaseId) + add > MAX_TOTAL_BYTES) {
            throw coded(409, "ATTACH_LIMIT", "이 입찰 건에 올릴 수 있는 첨부는 " + MAX_COUNT + "개·"
                    + (MAX_TOTAL_BYTES / (1024 * 1024)) + "MB까지입니다.");
        }
    }

    Map<String, Object> row(BidPrepAttach a, Long confirmedId, Map<String, String> nameCache) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("attach_id", a.getAttachId());
        m.put("bid_case_id", a.getBidCaseId());
        m.put("task_cd", a.getTaskCd());
        m.put("name", a.getOrigName());
        m.put("ext", a.getExtCd());
        m.put("size_bytes", a.getSizeBytes());
        m.put("sha256", a.getSha256());
        m.put("pii_state", a.getPiiState());   // CHECKED | UNCHECKED(검사 못 함 — 화면이 배지로 보인다)
        m.put("pii_note", a.getPiiNote());     // 종류·건수만("이메일 2") — 경고 배지용
        m.put("valid", a.getValidYn() == 1);
        m.put("confirmed", (confirmedId != null && confirmedId.equals(a.getAttachId())) || a.getConfirmedYn() == 1);
        if (props.isPrepRevEnabled()) {   // 스위치 꺼짐이면 판 키를 넣지 않는다 — 화면은 rev_no 키 유무로 단추를 판단한다
            m.put("rev_no", a.getRevNo());
            m.put("root_attach_id", a.getRootAttachId() == null ? a.getAttachId() : a.getRootAttachId());
            m.put("superseded", a.getSupersededYn() == 1);
            if (CoeditService.configured(props)) {   // 공동편집 스위치가 켜졌을 때만 키를 넣는다. 문서 서버가 안 닿으면 false(단추 숨김 — [고친 파일 올리기]는 그대로)
                m.put("coedit", CoeditService.eligible(a) && coeditHealth != null && coeditHealth.isUp());
            }
        }
        m.put("uploaded_by", person(a.getUploadedBy(), nameCache));
        m.put("uploaded_at", a.getUploadedAt());
        m.put("emp_verified", a.getUploadedVerified() == 1);   // false = 올린 사람 사번은 자기신고
        m.put("voided_by", a.getVoidedBy() == null ? null : person(a.getVoidedBy(), nameCache));
        m.put("voided_at", a.getVoidedAt());
        return m;
    }

    private Map<String, Object> person(String emp, Map<String, String> nameCache) {
        String name;
        if (nameCache.containsKey(emp)) {
            name = nameCache.get(emp);
        } else {
            SysUser u = users.selectByEmpNo(emp);
            name = u == null ? null : u.getName();
            nameCache.put(emp, name);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("emp_no", emp);
        m.put("name", name);
        return m;
    }

    /**
     * 올라온 이름 → 저장할 원래 이름. 경로 부분을 떼고, 빈 이름·'.' 로 시작·제어/서식 문자·200자 초과는 400.
     * (이 이름은 DB 에만 남는다 — 디스크 파일 이름·URL 에는 쓰지 않는다.)
     */
    static String cleanName(String filename) {
        String raw = filename == null ? "" : filename.replace('\\', '/');
        raw = raw.substring(raw.lastIndexOf('/') + 1).trim();
        if (raw.isEmpty() || raw.startsWith(".")) {
            throw coded(400, "BAD_VALUE", "파일 이름이 올바르지 않습니다.");
        }
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            int ty = Character.getType(cp);
            if (ty == Character.CONTROL || ty == Character.FORMAT || ty == Character.SURROGATE
                    || ty == Character.LINE_SEPARATOR || ty == Character.PARAGRAPH_SEPARATOR
                    || (cp >= 0x2066 && cp <= 0x2069) || cp == 0x061C) {
                throw coded(400, "BAD_VALUE", "파일 이름에 쓸 수 없는 문자가 있습니다.");
            }
        }
        if (raw.length() > MAX_NAME) {
            throw coded(400, "BAD_VALUE", "파일 이름은 " + MAX_NAME + "자 이하여야 합니다.");
        }
        return raw;
    }

    // ── 디스크 ───────────────────────────────────────────────────────────

    private Path root() {
        return Paths.get(props.getPrepAttachDir()).toAbsolutePath().normalize();
    }

    /** 키 이름의 파일 경로 — 키 형식이 아니거나 루트 밖이면 null. */
    private Path pathOf(String key) {
        if (key == null || !STORE_KEY.matcher(key).matches()) {
            return null;
        }
        Path root = root();
        Path p = root.resolve(key).normalize();
        return root.equals(p.getParent()) ? p : null;
    }

    /** 임시 파일에 쓰고 키 이름으로 옮긴다(덮어쓰지 않는다). 정규 경로가 저장 루트 아래가 아니면 지우고 500. */
    private Path store(byte[] data, String key) {
        Path target = pathOf(key);
        if (target == null) {
            throw new ApiException(500, "첨부 파일을 저장하지 못했습니다.");
        }
        Path root = root();
        Path tmp = null;
        try {
            Files.createDirectories(root);
            if (Files.exists(target)) {
                throw new IOException("target exists");
            }
            tmp = Files.createTempFile(root, "up-", ".tmp");
            Files.write(tmp, data);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target);
            }
            if (!target.toRealPath().startsWith(root.toRealPath())) {
                Files.deleteIfExists(target);
                throw new IOException("outside root");
            }
            return target;
        } catch (IOException e) {
            LOG.error("prep attach store failed", e);
            if (tmp != null) {
                deleteQuietly(tmp);
            }
            throw new ApiException(500, "첨부 파일을 저장하지 못했습니다.");
        }
    }

    /** 트랜잭션이 되돌아가면(커밋 실패 포함) 방금 쓴 파일을 지운다. */
    private static void deleteOnRollback(final Path file) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    deleteQuietly(file);
                }
            }
        });
    }

    private static void deleteQuietly(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException e) {
            LOG.warn("prep attach cleanup failed: {}", e.getClass().getSimpleName());
        }
    }

    private static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // SHA-256 은 모든 JRE 에 있다
        }
    }

    private static ApiException tooLarge() {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", "FILE_TOO_LARGE");
        d.put("message", "파일이 너무 큽니다. " + (MAX_FILE_BYTES / (1024 * 1024)) + "MB 이하만 올릴 수 있습니다.");
        d.put("max_mb", MAX_FILE_BYTES / (1024 * 1024));
        return ApiException.withDetail(413, d);
    }

    private static ApiException stateChanged() {
        return coded(409, "STATE_CHANGED", "그 사이 상태가 바뀌었습니다. 새로 고친 뒤 다시 시도하세요.");
    }

    private static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }
}
