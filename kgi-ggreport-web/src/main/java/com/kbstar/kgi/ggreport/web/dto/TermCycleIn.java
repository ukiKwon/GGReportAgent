package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

/** 협약 주기 직접 고침·되돌리기 본문. 수정자 칸은 일부러 없다(서버가 Actor 로 채움). 되돌리기는 term_years 를 무시한다. */
public class TermCycleIn {
    /** 원본 JSON 노드로 받는다 — 3.9·"5" 가 조용히 3·5 로 깎이지 않게 TermCycleRules.years 가 정수 여부를 판정한다. */
    @JsonProperty("term_years") private JsonNode termYears;
    private String reason;
    @JsonProperty("base_rev_no") private Integer baseRevNo;   // 화면이 본 최신 REV(없으면 0)
    public JsonNode getTermYears() { return termYears; } public void setTermYears(JsonNode v) { termYears = v; }
    public String getReason() { return reason; } public void setReason(String v) { reason = v; }
    public Integer getBaseRevNo() { return baseRevNo; } public void setBaseRevNo(Integer v) { baseRevNo = v; }
}
