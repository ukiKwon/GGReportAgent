package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.domain.Institution;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.domain.InstitutionImportRow;
import com.kbstar.kgi.ggreport.web.domain.InstitutionUpdateIn;
import com.kbstar.kgi.ggreport.web.dto.ArtifactsResponse;
import com.kbstar.kgi.ggreport.web.dto.CheckpointIn;
import com.kbstar.kgi.ggreport.web.dto.CompleteResponse;
import com.kbstar.kgi.ggreport.web.dto.CorpusPathIn;
import com.kbstar.kgi.ggreport.web.dto.CorpusRegisterResponse;
import com.kbstar.kgi.ggreport.web.dto.CorpusValidateResponse;
import com.kbstar.kgi.ggreport.web.dto.CoverageMapResponse;
import com.kbstar.kgi.ggreport.web.dto.ImportResponse;
import com.kbstar.kgi.ggreport.web.dto.TimelineResponse;
import com.kbstar.kgi.ggreport.web.dto.WorkflowStatusResponse;
import com.kbstar.kgi.ggreport.web.support.InstUiIds;
import com.kbstar.kgi.ggreport.web.support.InstitutionCsv;
import com.kbstar.kgi.ggreport.web.service.BidCaseQueryService;
import com.kbstar.kgi.ggreport.web.service.CorpusService;
import com.kbstar.kgi.ggreport.web.service.CoverageMapService;
import com.kbstar.kgi.ggreport.web.service.InstitutionCommandService;
import com.kbstar.kgi.ggreport.web.service.InstitutionService;
import com.kbstar.kgi.ggreport.web.service.OrchestratorService;
import com.kbstar.kgi.ggreport.web.service.PermissionService;
import com.kbstar.kgi.ggreport.web.service.WorkflowStatusService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 기관 조회 — 골든 {@code 00}·{@code 01}·{@code 02}·{@code 08}·{@code 09}.
 *
 * <p>⚠️ <b>경로에 후행 슬래시를 두지 않는다.</b> 원본은
 * {@code APIRouter(prefix="/institutions")} + {@code @router.get("")} 라 정확히
 * {@code /institutions} 이고, 화면과 골든이 그 주소로 부른다.
 *
 * <p>워크플로 탭이 읽는 두 가지({@code /status}·{@code /timeline})도 여기 있다 —
 * 원본은 {@code routers/workflow.py} 에 있지만 URL 접두사가 같아서 한 컨트롤러로 모았다.
 * 나누면 같은 {@code @RequestMapping} 이 둘이 되어 어디에 붙일지가 매번 판단거리가 된다.
 *
 * <p>실행({@code /run})과 게이트 결재({@code /checkpoint})도 여기 있다 — 단계 4.
 * 쓰기 다섯(POST · PUT · {@code /import} · {@code /corpus{,/validate}})은 Task 5B.5,
 * {@code /complete} 는 Task 5B.6 이다 — 이것으로 단계 5-B 의 기관 쪽은 다 찼다.
 *
 * <p>기관 <b>레코드 쓰기 셋</b>(POST · PUT · {@code /import})은 map 의 <b>수정</b> 권한이 필요하다
 * ({@link MenuGuard#requireInstitutionEdit}, 영업 계열은 역할 기본으로 가짐). 실행 계열({@code /run} 등)은 이번 범위 밖이다.
 */
@RestController
@RequestMapping("/institutions")
public class InstitutionController {

    private final InstitutionService institutions;
    private final InstitutionCommandService institutionCommands;
    private final CorpusService corpus;
    private final CoverageMapService coverageMap;
    private final WorkflowStatusService workflow;
    private final OrchestratorService orchestrator;
    private final MenuGuard guard;
    private final BidCaseQueryService bidCases;
    private final AdminGuard adminGuard;
    private final PermissionService permissions;

    public InstitutionController(InstitutionService institutions,
                                 InstitutionCommandService institutionCommands,
                                 CorpusService corpus,
                                 CoverageMapService coverageMap,
                                 WorkflowStatusService workflow,
                                 OrchestratorService orchestrator,
                                 MenuGuard guard,
                                 BidCaseQueryService bidCases,
                                 AdminGuard adminGuard,
                                 PermissionService permissions) {
        this.permissions = permissions;
        this.guard = guard;
        this.adminGuard = adminGuard;
        this.bidCases = bidCases;
        this.institutions = institutions;
        this.institutionCommands = institutionCommands;
        this.corpus = corpus;
        this.coverageMap = coverageMap;
        this.workflow = workflow;
        this.orchestrator = orchestrator;
    }

    @GetMapping
    public List<Institution> list() {
        return institutions.list();
    }

    /**
     * 기관 추가 — 원본 {@code POST /institutions}. <b>201</b> 이다.
     *
     * <p>같은 이름이면 <b>409</b>({@code 이미 있는 기관명입니다 (…)}) —
     * CSV 반입의 upsert 와 일부러 다르다
     * ({@link InstitutionCommandService#create} 주석).
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Institution create(@RequestBody InstitutionImportRow body, HttpServletRequest req) {
        guard.requireInstitutionEditSales(req);
        return institutionCommands.create(body);
    }

    /**
     * 기관 편집 — 원본 {@code PUT /institutions/{id}} (부분 갱신).
     *
     * <p>보내지 않은 필드는 보존, {@code null} 로 보낸 필드는 지움.
     * 없는 기관이면 <b>404</b>. 확정/추정·운영 상태 규칙은 {@code InstitutionEditRules}(위반 400, 고정 문구),
     * 바뀐 칸은 INST_EDIT_LOG 에 칸별로 남는다(사번·{@code X-Screen-Id}·{@code X-Button-Id} 자기신고).
     */
    @PutMapping("/{institutionId}")
    public Institution update(@PathVariable String institutionId,
                              @RequestBody InstitutionUpdateIn body, HttpServletRequest req) {
        // 12-16 — 관리자는 영업 계열이 아니어도 '종류만' 고칠 수 있다(AdminGuard 가 401/403 DENIED). 다른 칸이 섞이면 기존 영업 가드.
        Actor actor = typeOnlyByAdmin(body, req) ? adminGuard.require(req) : guard.requireInstitutionEditSales(req);
        try {
            return institutionCommands.update(institutionId, body, actor, InstUiIds.of(req));
        } catch (ApiException e) {
            throw typeDenied(req, e);
        }
    }

    /**
     * CSV 반입 — 원본 {@code POST /institutions/import}. {@code multipart} 다.
     *
     * <p>이름으로 찾아 <b>upsert</b> 한다(같은 표를 다시 올리는 것이 정상 경로).
     * 표 전체가 한 트랜잭션이라 <b>한 행이 깨지면 아무것도 들어가지 않는다.</b>
     * 형식 오류는 <b>400</b> 이고 사유에 행 번호가 들어 있다.
     */
    @PostMapping("/import")
    public ImportResponse importCsv(@RequestParam("file") MultipartFile file, HttpServletRequest req) throws IOException {
        Actor actor = guard.requireInstitutionEditSales(req);
        List<String> ids;
        try {
            ids = institutionCommands.importCsv(file.getBytes(), actor);
        } catch (InstitutionCsv.CsvFormatException exc) {
            throw ApiException.badRequest(exc.getMessage());
        } catch (ApiException e) {
            throw typeDenied(req, e);
        }
        return new ImportResponse(ids);
    }

    @GetMapping("/{institutionId}")
    public Institution detail(@PathVariable String institutionId) {
        return institutions.require(institutionId);
    }

    @GetMapping("/{institutionId}/artifacts")
    public ArtifactsResponse artifacts(@PathVariable String institutionId) {
        return new ArtifactsResponse(institutions.require(institutionId));
    }

    /**
     * 워크플로 탭 폴링 — 골든 {@code 30}. 단계·작업 상태·안 읽은 쪽지 수.
     *
     * <p>⚠️ {@code running}·{@code pending_gate}·{@code failed} 는 아직 고정값이다
     * (오케스트레이터 이관 전 — {@link WorkflowStatusService} 주석).
     */
    @GetMapping("/{institutionId}/status")
    public WorkflowStatusResponse status(@PathVariable String institutionId) {
        return workflow.status(institutionId);
    }

    /** 단계별 수행 내용 — 메시지와 쪽지를 한 줄기로. 골든 {@code 29}. */
    @GetMapping("/{institutionId}/timeline")
    public TimelineResponse timeline(@PathVariable String institutionId) {
        return workflow.timeline(institutionId);
    }

    /**
     * 오케스트레이터 실행 시작 — 원본 {@code POST /institutions/{id}/run}.
     *
     * <p><b>202 다.</b> 실행은 게이트까지 가서 멈추고, 진행 상황은 {@code /status} 를
     * 폴링해 본다.
     */
    @PostMapping("/{institutionId}/run")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, String> run(@PathVariable String institutionId, HttpServletRequest req) {
        // B4(NEXT 70, 사용자 11-10): 영업팀장 또는 그 기관 입찰 건의 활성 담당자만. 영업부장 제외. 그 밖은 403(DENIED).
        // '진행 이상' 상태 조건은 사전준비 표(024) 뒤에 더한다.
        SysUser me = guard.requireActiveUser(req);
        String role = me.getRole() == null ? null : me.getRole().trim();
        if (!Teams.leadOf(Teams.DESIGNER_HOME_TEAM).equals(role)
                && !bidCases.isActiveAssigneeOfInstitution(institutionId, me.getEmpNo())) {
            throw guard.denied(req, new ApiException(403,
                    "분석 실행은 영업팀장 또는 이 기관 입찰 건의 담당자만 할 수 있습니다."));
        }
        orchestrator.start(institutions.require(institutionId));
        return Collections.singletonMap("status", "started");
    }

    /**
     * 게이트 결재 — 원본 {@code POST /institutions/{id}/checkpoint}.
     *
     * <p>기다리는 게이트가 없으면 <b>409</b>({@code no pending gate}), 아직 도는 중이면
     * <b>409</b>({@code graph still running}).
     */
    @PostMapping("/{institutionId}/checkpoint")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, String> checkpoint(@PathVariable String institutionId,
                                          @RequestBody CheckpointIn body,
                                          HttpServletRequest req) {
        // 결재자는 X-Emp-No → USERS 로 정한다. body.by·X-User-Id 는 쓰지 않는다(위조 금지).
        // 게이트는 영업부장 결재함에만 뜨므로(ApprovalsService.gatesFor) 같은 역할로 맞춘다.
        SysUser approver = guard.requireLegacyHead(req, "approvals",
                "게이트 결재는 영업부장만 할 수 있습니다.");   // 켜짐이면 옛 기관 워크플로 담당 부서의 부장만(조직 개편 U2)
        orchestrator.resume(institutionId, body.isApproved(), approver.getName(), body.getComment());
        return Collections.singletonMap("status", "resumed");
    }

    /**
     * 코퍼스 규격 검사 — 원본 {@code POST /institutions/{id}/corpus/validate}.
     *
     * <p>⚠️ <b>DB 도 파일도 건드리지 않고, 오류가 있어도 200 이다.</b> 사람이 고칠
     * 목록을 받아 보는 화면이 소비한다 — 거절은 등록 쪽에서만 일어난다.
     */
    @PostMapping("/{institutionId}/corpus/validate")
    public CorpusValidateResponse corpusValidate(@PathVariable String institutionId,
                                                 @RequestBody CorpusPathIn body, HttpServletRequest req) {
        adminGuard.require(req);   // 서버 폴더 존재·구조를 알려 주는 운영 도구 — 등록과 같이 관리자 전용(security 하-6)
        return new CorpusValidateResponse(corpus.validate(institutionId, body.getPath()));
    }

    /**
     * 코퍼스 연결 — 원본 {@code POST /institutions/{id}/corpus}.
     *
     * <p>규격 <b>오류가 있으면 422</b>({@code {"detail": {"errors": […]}}}), 경고는
     * 막지 않고 응답에 실어 보낸다.
     *
     * <p>⚠️ <b>부수효과가 요점이다</b> — 코퍼스가 없어 밀려 있던 입찰건이 여기서
     * 풀리고 팀별 작업이 만들어진다({@code activated_bid_cases}).
     */
    @PostMapping("/{institutionId}/corpus")
    public CorpusRegisterResponse corpusRegister(@PathVariable String institutionId,
                                                 @RequestBody CorpusPathIn body, HttpServletRequest req) {
        // 관리자 전용(서버 경로를 다루는 운영 작업, 밀린 건 활성화가 따라온다 — security 11-16 S7). 401/403 은 AdminGuard 가 DENIED 로 남긴다.
        Actor actor = adminGuard.require(req);
        return corpus.register(institutionId, body.getPath(), actor, InstUiIds.corpusRegister());
    }

    /**
     * 완료 처리 — 원본 {@code POST /institutions/{id}/complete}. Task 5B.6.
     *
     * <p><b>단계 9(제출 대기)에서만</b> 가능하다(아니면 <b>409</b>). 산출물을
     * 아카이브하고 최신 공고를 {@code 제출완료} 로 바꾼다.
     */
    @PostMapping("/{institutionId}/complete")
    public CompleteResponse complete(@PathVariable String institutionId, HttpServletRequest req) {
        // 외부 호출 차단 — 제출 완료는 '최종 제출 확정' 결재의 승인 후처리에서만(NEXT 59·021).
        // InstitutionCommandService.complete 는 그때 쓸 내부 메서드로 그대로 둔다.
        throw guard.denied(req, new ApiException(403, "제출 완료는 결재 절차로만 처리할 수 있습니다."));
    }

    /** 배점표 항목 ↔ 팀 작성물 커버리지 — 배점표 매핑 뷰의 데이터원. */
    @GetMapping("/{institutionId}/coverage-map")
    public CoverageMapResponse coverageMap(@PathVariable String institutionId) {
        return coverageMap.coverageMap(institutions.require(institutionId));
    }

    private boolean typeOnlyByAdmin(InstitutionUpdateIn body, HttpServletRequest req) {
        Actor a = Actor.of(req);
        return body != null && body.onlyPresent("type") && a.isKnown() && permissions.canAdmin(a.getEmpNo());
    }

    /** 종류 403 은 접근 이력 DENIED(고정 영문 사유, 값·본문 없음) 뒤 원래 예외(code·message)를 그대로 돌려준다. */
    private ApiException typeDenied(HttpServletRequest req, ApiException e) {
        Object d = e.getDetailObject();
        if (e.getStatus() == 403 && d instanceof Map
                && InstitutionCommandService.TYPE_ADMIN_CODE.equals(((Map<?, ?>) d).get("code"))) {
            guard.denied(req, new ApiException(403, "institution type change: admin only"));
        }
        return e;
    }
}
