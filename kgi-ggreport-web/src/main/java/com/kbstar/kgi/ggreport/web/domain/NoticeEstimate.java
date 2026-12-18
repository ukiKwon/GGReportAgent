package com.kbstar.kgi.ggreport.web.domain;
public class NoticeEstimate {
 private String institutionId;
 public String getInstitutionId() { return institutionId; }
 public void setInstitutionId(String v) { institutionId=v; }
 private String roundAnchor;
 public String getRoundAnchor() { return roundAnchor; }
 public void setRoundAnchor(String v) { roundAnchor=v; }
 private String firstDate;
 public String getFirstDate() { return firstDate; }
 public void setFirstDate(String v) { firstDate=v; }
 private String method;
 public String getMethod() { return method; }
 public void setMethod(String v) { method=v; }
 private String rangeStart;
 public String getRangeStart() { return rangeStart; }
 public void setRangeStart(String v) { rangeStart=v; }
 private String rangeEnd;
 public String getRangeEnd() { return rangeEnd; }
 public void setRangeEnd(String v) { rangeEnd=v; }
 private Integer observationCount;
 public Integer getObservationCount() { return observationCount; }
 public void setObservationCount(Integer v) { observationCount=v; }
 private Integer institutionCount;
 public Integer getInstitutionCount() { return institutionCount; }
 public void setInstitutionCount(Integer v) { institutionCount=v; }
 private Integer bundleCount;
 public Integer getBundleCount() { return bundleCount; }
 public void setBundleCount(Integer v) { bundleCount=v; }
 private String insufficientReason;
 public String getInsufficientReason() { return insufficientReason; }
 public void setInsufficientReason(String v) { insufficientReason=v; }
 private String algorithmVersion;
 public String getAlgorithmVersion() { return algorithmVersion; }
 public void setAlgorithmVersion(String v) { algorithmVersion=v; }
 private String source;
 public String getSource() { return source; }
 public void setSource(String v) { source=v; }
 private String leadDays;
 public String getLeadDays() { return leadDays; }
 public void setLeadDays(String v) { leadDays=v; }
 private String createdAt;
 public String getCreatedAt() { return createdAt; }
 public void setCreatedAt(String v) { createdAt=v; }
 /** Non-persisted: final comparison observations (latest one per institution for PEER). Never serialized directly; summary() maps it to next_peers. */
 private java.util.List<NoticeObservation> peers=new java.util.ArrayList<>();
 @com.fasterxml.jackson.annotation.JsonIgnore
 public java.util.List<NoticeObservation> getPeers() { return peers; }
 @com.fasterxml.jackson.annotation.JsonIgnore
 public void setPeers(java.util.List<NoticeObservation> v) { peers=v==null?new java.util.ArrayList<NoticeObservation>():v; }
}
