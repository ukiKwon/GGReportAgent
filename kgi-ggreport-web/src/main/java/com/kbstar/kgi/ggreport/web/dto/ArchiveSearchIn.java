package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 기관 아카이브 검색(121) 입력 — POST /archive/search. 키는 snake_case(JacksonConfig 전역 설정). 모르는 키는 무시한다.
 * {question, preset_id, institution_id, kinds:["MEMO","MINUTES"], date_from, date_to, follow_of, follow_institution_id}.
 * follow_of = 직전 '어느 기관인가요?'(CLARIFY) 응답의 query_id, follow_institution_id = 후보 단추로 고른 기관 id. 사번·시각은 받지 않는다(서버가 Actor 로 정한다).
 * 검증(길이·형식·기간)은 서비스가 한다 — 어기면 400 BAD_QUESTION / BAD_FILTER(입력값을 되풀이하지 않는다).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ArchiveSearchIn {
    private String question;
    private String presetId;
    private String institutionId;
    private List<String> kinds;
    private String dateFrom;
    private String dateTo;
    private String followOf;
    private String followInstitutionId;

    public String getFollowOf() { return followOf; }
    public void setFollowOf(String v) { this.followOf = v; }
    public String getFollowInstitutionId() { return followInstitutionId; }
    public void setFollowInstitutionId(String v) { this.followInstitutionId = v; }
    public String getQuestion() { return question; }
    public void setQuestion(String v) { this.question = v; }
    public String getPresetId() { return presetId; }
    public void setPresetId(String v) { this.presetId = v; }
    public String getInstitutionId() { return institutionId; }
    public void setInstitutionId(String v) { this.institutionId = v; }
    public List<String> getKinds() { return kinds; }
    public void setKinds(List<String> v) { this.kinds = v; }
    public String getDateFrom() { return dateFrom; }
    public void setDateFrom(String v) { this.dateFrom = v; }
    public String getDateTo() { return dateTo; }
    public void setDateTo(String v) { this.dateTo = v; }
}
