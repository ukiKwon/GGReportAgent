package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * 150 3단계 — 사용자 12-07: 전산·디자이너 제안서 담당자는 '제안서 작성' 구간을 읽기만 한다.
 * 쓰기 허용 상수가 비어 있다는 사실을 고정한다 — 넓힐 때는 이 시험·관문 코드·security 검토를 함께 새로 만든다.
 */
public class ProposalWriteScopeTest {

    @Test
    public void 담당자_쓰기_상수는_비어_있다() {
        assertTrue(ProposalAccess.PROPOSAL_WRITE_COLS.isEmpty());
        assertTrue(ProposalAccess.PROPOSAL_PLAN_STEPS.isEmpty());
    }
}
