package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.SysUser;

/**
 * 발표 대본 AI 초안의 '공고 자료'(NEXT 129 ⑤, 사용자 11-27). 구현: AttachNoticeBasisSource(올린 공고 파일을 누를 때 읽음, 기본 꺼짐).
 * ScriptDraftService.prepare 가 <b>트랜잭션 밖</b>에서 부른다. 예외를 던져도 초안은 공고 자료 없이 만든다(ERROR).
 * 줄 규칙: 그 건의 값만 · 한 줄 = 사실 하나 · 앞에 갈래 꼬리표 · 연락처·URL·파일명 없음. 리더가 clean·상한을 다시 적용한다(구현을 믿지 않는다).
 * skipScoring = 요약서에 배점표(tables.scoring)가 있어 파일의 배점은 읽지 않아도 된다.
 */
public interface NoticeBasisSource {
    NoticeBasis read(SysUser me, BidPrep p, boolean skipScoring);
}
