package com.kbstar.kgi.ggreport.web.domain;

import java.math.BigDecimal;

/** BID_PREP_CMT_ROW(091) — 세트 개정에 딸린 행. FIN 은 baseRate·addRate·noteText, BIZ 는 amtTotal(100 부터; amtY1~Y4 는 옛 개정 읽기용) (다른 종류 칸은 null). */
public class PrepCmtRow {
    private String bidCaseId;
    private String stepCd;
    private int setNo;
    private int revNo;
    private int rowNo;
    private String kindText;
    private BigDecimal baseRate;
    private BigDecimal addRate;
    private String noteText;
    private BigDecimal amtY1;
    private BigDecimal amtY2;
    private BigDecimal amtY3;
    private BigDecimal amtY4;
    private BigDecimal amtTotal;   // 금액(약정 기간 총액, 100). amtY1~Y4 는 옛 개정 읽기용

    public BigDecimal getAmtTotal() { return amtTotal; }
    public void setAmtTotal(BigDecimal v) { this.amtTotal = v; }
    public String getBidCaseId() { return bidCaseId; }
    public void setBidCaseId(String v) { this.bidCaseId = v; }
    public String getStepCd() { return stepCd; }
    public void setStepCd(String v) { this.stepCd = v; }
    public int getSetNo() { return setNo; }
    public void setSetNo(int v) { this.setNo = v; }
    public int getRevNo() { return revNo; }
    public void setRevNo(int v) { this.revNo = v; }
    public int getRowNo() { return rowNo; }
    public void setRowNo(int v) { this.rowNo = v; }
    public String getKindText() { return kindText; }
    public void setKindText(String v) { this.kindText = v; }
    public BigDecimal getBaseRate() { return baseRate; }
    public void setBaseRate(BigDecimal v) { this.baseRate = v; }
    public BigDecimal getAddRate() { return addRate; }
    public void setAddRate(BigDecimal v) { this.addRate = v; }
    public String getNoteText() { return noteText; }
    public void setNoteText(String v) { this.noteText = v; }
    public BigDecimal getAmtY1() { return amtY1; }
    public void setAmtY1(BigDecimal v) { this.amtY1 = v; }
    public BigDecimal getAmtY2() { return amtY2; }
    public void setAmtY2(BigDecimal v) { this.amtY2 = v; }
    public BigDecimal getAmtY3() { return amtY3; }
    public void setAmtY3(BigDecimal v) { this.amtY3 = v; }
    public BigDecimal getAmtY4() { return amtY4; }
    public void setAmtY4(BigDecimal v) { this.amtY4 = v; }
}
