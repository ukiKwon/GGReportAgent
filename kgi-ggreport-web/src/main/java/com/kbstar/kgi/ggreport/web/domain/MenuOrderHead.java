package com.kbstar.kgi.ggreport.web.domain;

/** 사이드바 메뉴 순서 묶음 머리({@code MENU_ORDER_HEAD}, 074) — 저장·되돌리기마다 오르는 판 번호(REV). 사번·시각은 읽어 오지 않는다(화면에 내보내지 않음). */
public class MenuOrderHead {

    private String groupId;
    private int rev;

    public String getGroupId() { return groupId; }
    public void setGroupId(String groupId) { this.groupId = groupId; }

    public int getRev() { return rev; }
    public void setRev(int rev) { this.rev = rev; }
}
