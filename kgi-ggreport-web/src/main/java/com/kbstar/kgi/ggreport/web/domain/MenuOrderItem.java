package com.kbstar.kgi.ggreport.web.domain;

/** 사이드바 메뉴 순서 1행({@code MENU_ORDER}, 074) — 묶음 안에서 사용자가 정한 항목 순번. */
public class MenuOrderItem {

    private String groupId;
    private String itemId;
    private int sortNo;

    public String getGroupId() { return groupId; }
    public void setGroupId(String groupId) { this.groupId = groupId; }

    public String getItemId() { return itemId; }
    public void setItemId(String itemId) { this.itemId = itemId; }

    public int getSortNo() { return sortNo; }
    public void setSortNo(int sortNo) { this.sortNo = sortNo; }
}
