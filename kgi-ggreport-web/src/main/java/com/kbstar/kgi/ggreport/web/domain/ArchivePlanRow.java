package com.kbstar.kgi.ggreport.web.domain;

import java.math.BigDecimal;

/** 기관 아카이브 검색(121)이 읽는 사업계획(034) 항목 한 줄 — 기관별 최신 반입분만. */
public class ArchivePlanRow {
    private Long itemId;
    private Long docId;
    private String institutionId;
    private String institutionName;
    private Integer rowNo;
    private String itemNo;
    private String itemName;
    private String content;
    private String budgetStateCd;
    private BigDecimal budgetAmount;
    private String budgetUnitName;
    private String budgetYears;
    private String note;
    private String docTitle;
    private Integer docSeq;
    private Integer periodFrom;
    private Integer periodTo;
    private String checkedOn;

    public Long getItemId() { return itemId; }
    public void setItemId(Long v) { itemId = v; }
    public Long getDocId() { return docId; }
    public void setDocId(Long v) { docId = v; }
    public String getInstitutionId() { return institutionId; }
    public void setInstitutionId(String v) { institutionId = v; }
    public String getInstitutionName() { return institutionName; }
    public void setInstitutionName(String v) { institutionName = v; }
    public Integer getRowNo() { return rowNo; }
    public void setRowNo(Integer v) { rowNo = v; }
    public String getItemNo() { return itemNo; }
    public void setItemNo(String v) { itemNo = v; }
    public String getItemName() { return itemName; }
    public void setItemName(String v) { itemName = v; }
    public String getContent() { return content; }
    public void setContent(String v) { content = v; }
    public String getBudgetStateCd() { return budgetStateCd; }
    public void setBudgetStateCd(String v) { budgetStateCd = v; }
    public BigDecimal getBudgetAmount() { return budgetAmount; }
    public void setBudgetAmount(BigDecimal v) { budgetAmount = v; }
    public String getBudgetUnitName() { return budgetUnitName; }
    public void setBudgetUnitName(String v) { budgetUnitName = v; }
    public String getBudgetYears() { return budgetYears; }
    public void setBudgetYears(String v) { budgetYears = v; }
    public String getNote() { return note; }
    public void setNote(String v) { note = v; }
    public String getDocTitle() { return docTitle; }
    public void setDocTitle(String v) { docTitle = v; }
    public Integer getDocSeq() { return docSeq; }
    public void setDocSeq(Integer v) { docSeq = v; }
    public Integer getPeriodFrom() { return periodFrom; }
    public void setPeriodFrom(Integer v) { periodFrom = v; }
    public Integer getPeriodTo() { return periodTo; }
    public void setPeriodTo(Integer v) { periodTo = v; }
    public String getCheckedOn() { return checkedOn; }
    public void setCheckedOn(String v) { checkedOn = v; }
}
