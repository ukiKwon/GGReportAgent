package com.kbstar.kgi.ggreport.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 위원회 승인안(091) 요청 — 저장(set_name·rows·base_rev·seen_memo_no)·삭제(base_rev·seen_memo_no)·메모(text). 사람·화면·시각은 서버가 정한다.
 * 모르는 키는 무시. 전역 SNAKE_CASE 에 의존. 숫자는 문자열로 받는다(부동소수 없이).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrepCmtSheetIn {
    private String setName;    // set_name
    private List<Row> rows;    // rows — 행 전체(전체 교체)
    private Integer baseRev;   // base_rev — 화면이 본 세트 개정
    private String text;       // text — 메모
    /** seen_memo_no — 저장·삭제 때 화면이 본 그 항목의 최대 memo_no(사용자 12-06). Object 로 받아 서버가 정수만 거른다(문자열·소수 400). */
    private Object seenMemoNo;

    public Object getSeenMemoNo() { return seenMemoNo; }
    public void setSeenMemoNo(Object v) { this.seenMemoNo = v; }

    public String getSetName() { return setName; }
    public void setSetName(String v) { this.setName = v; }
    public List<Row> getRows() { return rows; }
    public void setRows(List<Row> v) { this.rows = v; }
    public Integer getBaseRev() { return baseRev; }
    public void setBaseRev(Integer v) { this.baseRev = v; }
    public String getText() { return text; }
    public void setText(String v) { this.text = v; }

    /** 행 — FIN: kind·base_rate·add_rate·note / BIZ: kind·amount(y1~y4 는 옛 화면 감지용). 그 단계에 없는 키는 서버가 읽지 않는다. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Row {
        private String kind;
        private String baseRate;
        private String addRate;
        private String note;
        private String y1;
        private String y2;
        private String y3;
        private String y4;
        private String amount;   // 금액(약정 기간 총액, 100). y1~y4 는 옛 화면 감지용

        public String getAmount() { return amount; }
        public void setAmount(String v) { this.amount = v; }
        public String getKind() { return kind; }
        public void setKind(String v) { this.kind = v; }
        public String getBaseRate() { return baseRate; }
        public void setBaseRate(String v) { this.baseRate = v; }
        public String getAddRate() { return addRate; }
        public void setAddRate(String v) { this.addRate = v; }
        public String getNote() { return note; }
        public void setNote(String v) { this.note = v; }
        /** y1~y4 키가 한 번이라도 왔는가(값이 null 이어도 setter 가 불린다 — 옛 화면 감지, qa 12-12). */
        private boolean legacyKeySeen;

        public boolean legacyKeySeen() { return legacyKeySeen; }
        public String getY1() { return y1; }
        public void setY1(String v) { this.y1 = v; this.legacyKeySeen = true; }
        public String getY2() { return y2; }
        public void setY2(String v) { this.y2 = v; this.legacyKeySeen = true; }
        public String getY3() { return y3; }
        public void setY3(String v) { this.y3 = v; this.legacyKeySeen = true; }
        public String getY4() { return y4; }
        public void setY4(String v) { this.y4 = v; this.legacyKeySeen = true; }
    }
}
