package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.Institution;
import com.kbstar.kgi.ggreport.web.domain.InstitutionImportRow;
import com.kbstar.kgi.ggreport.web.domain.InstitutionUpdateIn;
import com.kbstar.kgi.ggreport.web.dto.CompleteResponse;
import com.kbstar.kgi.ggreport.web.mapper.BidCaseMapper;
import com.kbstar.kgi.ggreport.web.mapper.InstitutionMapper;
import com.kbstar.kgi.ggreport.web.support.Ids;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.InstUiIds;
import com.kbstar.kgi.ggreport.web.support.InstitutionCsv;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.List;
import java.util.Map;

/**
 * 기관 쓰기 — Task 5B.5. Python {@code repository.create_institution} ·
 * {@code update_institution} + {@code routers/institutions.py} 의 상태코드 판정.
 *
 * <p>조회는 {@link InstitutionService} 에 있다. 이 저장소의 다른 짝들과 같은 이유로
 * 갈라 뒀다({@code BidCaseQuery/Command}, {@code TaskQuery/Command}) — 쓰기는
 * 트랜잭션 경계를 가지고 조회는 갖지 않는다.
 */
@Service
public class InstitutionCommandService {

    /** 제출 대기 단계. 이 단계에서만 완료할 수 있다. */
    private static final int STAGE_READY_TO_SUBMIT = 9;

    private final InstitutionMapper mapper;
    private final BidCaseMapper bidCases;
    private final ArchiveService archive;
    private final InstitutionEditLogger editLogger;
    private final PermissionService permissions;

    /** 12-16 — 403 코드(컨트롤러가 접근 이력 DENIED 로 남길 때 구분). */
    public static final String TYPE_ADMIN_CODE = "INST_TYPE_ADMIN_ONLY";
    static final String TYPE_ADMIN_MSG = "기관 종류는 관리자만 바꿀 수 있습니다. 관리자에게 요청하세요.";

    public InstitutionCommandService(InstitutionMapper mapper, BidCaseMapper bidCases,
                                     ArchiveService archive, InstitutionEditLogger editLogger,
                                     PermissionService permissions) {
        this.permissions = permissions;
        this.mapper = mapper;
        this.bidCases = bidCases;
        this.archive = archive;
        this.editLogger = editLogger;
    }

    /**
     * 화면의 '기관 추가' — 원본 {@code POST /institutions} (201).
     *
     * <p>⚠️ <b>같은 이름이면 409 다. CSV 반입({@code POST /import})의 upsert 와
     * 일부러 다르다.</b> 표를 다시 올리는 것은 정상이지만, 사람이 같은 이름을 다시
     * 누르는 것은 거의 언제나 오타나 중복 등록이다. 이 비대칭을 "일관성"이라는
     * 이유로 없애지 말 것 — 두 경로의 사용자 의도가 다르다.
     *
     * <p>id 는 서버가 발급한다({@code new-<hex8>}). 이름을 그대로 id 로 쓰면
     * 한글·공백·개명 문제를 전부 떠안는다.
     *
     * <p>⚠️ 중복 검사와 INSERT 사이에는 경합 구간이 있다. 같은 이름을 두 사람이
     * 동시에 누르면 둘 다 통과할 수 있다 — <b>원본도 같다</b>. 최종 방어는
     * {@code NAME_KO} 유니크 제약이어야 하는데 현재 스키마에 없으므로, 여기서
     * 막지 못한 중복은 DB 까지 들어간다. 제약 추가는 이관 범위 밖이라 사실만 남긴다.
     */
    @Transactional
    public Institution create(InstitutionImportRow row) {
        String name = row.getNameKo() == null ? "" : row.getNameKo().trim();
        if (name.isEmpty()) {
            throw ApiException.badRequest("기관명이 비어 있습니다");
        }
        row.setNameKo(name);
        requireType(row);   // 사용자 12-16 — 새 기관은 종류(분류) 필수

        if (mapper.selectIdByName(name) != null) {
            throw new ApiException(409, "이미 있는 기관명입니다 (" + name + ")");
        }

        String institutionId = Ids.institution();
        mapper.insert(institutionId, row);
        return InstitutionRules.decorate(mapper.selectById(institutionId), LocalDate.now(InstitutionRules.SEOUL));
    }

    /**
     * 화면 편집 반영 — 원본 {@code PUT /institutions/{id}} (부분 갱신).
     *
     * <p><b>보내지 않은 필드는 보존하고, {@code null} 로 보낸 필드는 지운다.</b>
     * 이 구분이 요점이다 — 예전 원본은 {@code COALESCE} 라 둘을 같게 취급해서
     * {@code term}(숫자)을 한 번 넣으면 <b>비울 방법이 없었다</b>. 그 결함을 고친
     * 뒤의 의미론을 옮긴 것이므로 {@code COALESCE} 로 되돌리지 말 것
     * (그 규칙은 {@code updateFromImport} 쪽에만 있다).
     *
     * <p>⚠️ 아무 필드도 안 보냈으면 <b>UPDATE 를 돌리지 않고</b> 현재 값을 돌려준다.
     * 원본이 그렇고, {@code <set>} 이 비면 SQL 문법 오류가 난다.
     *
     * <p>{@code stage} 같은 워크플로 필드는 {@link InstitutionUpdateIn} 에 아예 없어
     * 자동으로 무시된다 — 화면 편집이 진행 단계를 되돌릴 수 없어야 한다.
     */
    @Transactional
    public Institution update(String institutionId, InstitutionUpdateIn upd, Actor actor, BoardUiIds.Ui ui) {
        Institution existing = mapper.selectByIdForUpdate(institutionId);   // 동시 저장 줄 세우기 — 이력 OLD_VAL 정합(security 11-15 L3)
        if (existing == null) {
            throw ApiException.notFound("institution not found");
        }
        if (upd.nothingSet()) {
            return InstitutionRules.decorate(existing, LocalDate.now(InstitutionRules.SEOUL));
        }
        // 위반이면 400 — 아직 아무것도 쓰지 않았다. 묶음 칸(날짜·확정·출처)은 resolve 가 한꺼번에 upd 에 써 넣는다.
        List<InstitutionEditRules.Change> changes = InstitutionEditRules.resolve(existing, upd,
                (g, c) -> mapper.countEnabledCode(g, c) > 0);
        requireTypeAdmin(changes, actor);   // 12-16 — 종류가 실제로 바뀔 때만(값이 같으면 resolve 가 Change 를 만들지 않는다)
        mapper.updateFields(institutionId, upd);
        // 같은 트랜잭션 — 화면 저장은 이력 없이 값만 바뀌지 않는다(CSV·inbox 반입도 같은 기록기로 남긴다).
        editLogger.log(institutionId, changes, actor, ui);
        return InstitutionRules.decorate(mapper.selectById(institutionId), LocalDate.now(InstitutionRules.SEOUL));
    }

    /**
     * CSV 반입 — 원본 {@code POST /institutions/import}.
     *
     * <p><b>이름으로 찾아 upsert 한다</b> — 같은 표를 다시 올리는 것이 정상 경로이기
     * 때문이다. 그래서 빈 칸은 기존 값을 <b>덮지 않는다</b>({@code updateFromImport}
     * 의 {@code COALESCE}). 사람이 누르는 '기관 추가'가 409 인 것과 일부러 다르다.
     *
     * <p>⚠️ <b>표 전체가 한 트랜잭션이다.</b> 한 행이 깨지면 앞 행도 들어가지 않는다 —
     * 원본이 {@code commit=False} 로 모아 두고 마지막에 한 번 커밋하며, 중간 실패 시
     * {@code rollback()} 한다. 반쯤 반입된 표는 무엇이 들어갔는지 사람이 알 수 없어
     * 다시 올리는 것 말고는 복구 방법이 없다.
     *
     * <p>파싱 실패는 {@link InstitutionCsv.CsvFormatException} 으로 올라와 컨트롤러가
     * 400 으로 바꾼다 — 행 번호가 사유에 들어 있다.
     *
     * @return 반입된 기관 id 목록(표의 행 순서 그대로, 기존 행이면 그 id)
     */
    @Transactional
    public List<String> importCsv(byte[] raw, Actor actor) {
        List<InstitutionImportRow> rows = InstitutionCsv.parse(raw);
        // NEXT205 — 새 기관의 종류를 쓰기 전에 선검사한다(표준7종·50자, 행 번호와 함께400). 앞 행도 쓰지 않는다.
        Set<String> willExist = new HashSet<>();   // 앞 행이 새로 만들 이름(같은 표의 뒤 행은 기존 기관으로 갱신된다)
        int no = 0;
        for (InstitutionImportRow row : rows) {
            no++;
            String nm = row.getNameKo();
            if (nm == null || willExist.contains(nm) || mapper.selectIdByName(nm) != null) continue;
            try { requireType(row); }
            catch (ApiException e) { throw ApiException.badRequest(e.getMessage() + " (row " + no + ")"); }
            willExist.add(nm);
        }
        List<String> ids = new ArrayList<>(rows.size());
        for (InstitutionImportRow row : rows) {
            ids.add(upsert(row, actor));
        }
        return ids;
    }

    /** {@code repository.upsert_institution} — 이름이 키다. 기존 행이 바뀌면 칸별 이력(csv_import)을 남긴다(보안 검토 B3). */
    private String upsert(InstitutionImportRow row, Actor actor) {
        String existingId = mapper.selectIdByName(row.getNameKo());
        if (existingId != null) {
            Institution before = mapper.selectByIdForUpdate(existingId);   // 바뀌기 전 값 — 같은 트랜잭션, 같은 행 잠금(updateFromImport 가 어차피 잠그는 행)
            List<InstitutionEditRules.Change> diff = before == null ? null : InstitutionEditRules.diffImport(before, row);
            if (diff != null) {
                for (InstitutionEditRules.Change c : diff) if ("TYPE".equals(c.field)) row.setType(InstitutionKinds.require(row.getType()));
                diff = InstitutionEditRules.diffImport(before, row);
                requireTypeAdmin(diff, actor);   // 표 전체가 한 트랜잭션이라 앞 행까지 롤백
            }
            mapper.updateFromImport(existingId, row, InstitutionEditRules.importDateChanged(before, row));
            if (diff != null) {
                editLogger.log(existingId, diff, actor, InstUiIds.csvImport());
            }
            return existingId;
        }
        requireType(row);   // 사용자 12-16 — CSV 의 새 행도 종류 필수(기존 기관 행의 빈 칸은 위에서 기존 값 유지). 400 이면 표 전체 롤백
        String institutionId = Ids.institution();
        mapper.insert(institutionId, row);
        return institutionId;
    }

    static final String TYPE_REQUIRED_MSG = "기관 종류는 필수입니다";

    /** 새 기관(화면 등록·CSV 새 행)은 표준7종·50자를 검사한다. inbox 반입(InboxDbApplier)은 종전 경로를 유지한다. */
    private static void requireType(InstitutionImportRow row) {
        row.setType(InstitutionKinds.require(row.getType()));
    }

    /** 바뀐 칸에 TYPE 이 있으면 관리자(PermissionService.canAdmin — AdminGuard 와 같은 판정)만. ⚠️ X-Emp-No 자기신고 위의 업무 규칙. */
    private void requireTypeAdmin(List<InstitutionEditRules.Change> changes, Actor actor) {
        for (InstitutionEditRules.Change c : changes) {
            if ("TYPE".equals(c.field) && (actor == null || !permissions.canAdmin(actor.getEmpNo()))) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("code", TYPE_ADMIN_CODE);
                d.put("message", TYPE_ADMIN_MSG);
                throw ApiException.withDetail(403, d);
            }
        }
    }

    /**
     * 완료 처리 — 원본 {@code POST /institutions/{id}/complete}. Task 5B.6.
     *
     * <p><b>단계 9(제출 대기)에서만</b> 할 수 있다(아니면 409). 산출물을 아카이브하고
     * 최신 공고를 {@code 제출완료} 로 바꾼다.
     *
     * <p>⚠️ <b>최신 공고 1건에만 스코프한다.</b> 기관은 1:N 으로 공고를 가지므로,
     * 과거 건(예: 유찰 후 재입찰)의 상태와 작업을 덮어쓰거나 아카이브에 섞으면 안 된다.
     *
     * <p>⚠️ <b>원본의 후속 색인(reindex)은 아직 없다.</b> 파이썬은 완료 뒤 아카이브
     * 산출물을 지식 탭에서 검색할 수 있게 백그라운드로 색인한다. 자바에는 <b>검색
     * 계층 자체가 없어서</b>(단계 3 — 문의 3 회신 대기) 넣을 자리가 없다. 단계 3 이
     * 붙을 때 <b>여기에 후속 작업을 다시 달아야 한다.</b> 그때도 원본 규칙은 그대로다 —
     * 백그라운드로 돌리고(임베딩이 청크당 1초대라 응답을 붙잡으면 완료 버튼이 멈춘
     * 것처럼 보인다), <b>실패해도 완료는 200</b> 이다(부수 작업이 결재를 되돌리면 안 된다).
     */
    @Transactional
    public CompleteResponse complete(String institutionId, String userId) {
        Institution institution = mapper.selectById(institutionId);
        if (institution == null) {
            throw ApiException.notFound("institution not found");
        }
        if (institution.getStage() != STAGE_READY_TO_SUBMIT) {
            throw new ApiException(409, "stage 9(제출 대기)에서만 완료할 수 있다");
        }

        String bidCaseId = bidCases.selectLatestIdByInstitution(institutionId);
        String dest = archive.archive(institution, bidCaseId);
        if (bidCaseId != null) {
            bidCases.updateParticipationStatus(bidCaseId, "제출완료");
        }
        return new CompleteResponse(dest, userId);
    }
}
