package com.kbstar.kgi.ggreport.web.mapper;

import com.kbstar.kgi.ggreport.web.domain.ApprovalRequest;
import com.kbstar.kgi.ggreport.web.domain.ApprovalStep;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** {@code APPROVAL_REQUEST} · {@code APPROVAL_STEP}. 지우는 문장은 없다. */
@Mapper
public interface ApprovalRequestMapper {

    int insert(ApprovalRequest r);

    int insertStep(ApprovalStep s);

    ApprovalRequest selectById(@Param("id") Long id);

    List<ApprovalStep> selectSteps(@Param("reqId") Long reqId);

    /** 상신자 기준(최신순). */
    List<ApprovalRequest> selectByRequester(@Param("emp") String emp);

    /** 진행 중인 것 전부(받은 결재 후보 — 자격 판정은 서비스가 한다). */
    List<ApprovalRequest> selectPending();

    /** 그 유형의 진행 중 요청(REQ_ID 순). 캐시를 비우는 읽기 — 같은 트랜잭션의 앞선 쓰기 뒤에도 최신. */
    List<ApprovalRequest> selectPendingByType(@Param("type") String type);

    /** 위와 같되 FOR UPDATE 잠금 읽기 — 담당 해제 자동 취소가 스냅샷 뒤에 커밋된 대기 요청을 놓치지 않게 한다. */
    List<ApprovalRequest> selectPendingByTypeForUpdate(@Param("type") String type);

    /** 전체(최신순). 서비스가 상한을 건다. */
    List<ApprovalRequest> selectAll();

    int updateRequest(@Param("id") Long id, @Param("status") String status, @Param("currentStep") int currentStep,
                      @Param("note") String note, @Param("decidedAt") String decidedAt);

    int updateStep(@Param("stepId") Long stepId, @Param("status") String status, @Param("actedBy") String actedBy,
                   @Param("deputy") int deputy, @Param("comment") String comment, @Param("at") String at);
}
