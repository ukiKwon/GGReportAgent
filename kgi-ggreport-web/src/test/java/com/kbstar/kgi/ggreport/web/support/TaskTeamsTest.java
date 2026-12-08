package com.kbstar.kgi.ggreport.web.support;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 12-08 — 작업을 만드는 팀(영업·전산)과 역할 목록(예산팀 포함)은 따로 간다. */
public class TaskTeamsTest {

    @Test
    public void 작업_팀은_영업과_전산이고_옛_예산은_빠진다() {
        assertEquals(Arrays.asList("영업", "전산"), Teams.TASK_TEAMS);
        assertFalse(Teams.TASK_TEAMS.contains(Teams.RETIRED_TASK_TEAM));
        assertTrue(Teams.AUTHORING_TEAMS.containsAll(Teams.TASK_TEAMS));
    }

    @Test
    public void 예산팀_역할은_그대로다() {
        assertTrue(Teams.ROLES.contains("예산팀"));
        assertTrue(Teams.ROLES.contains("예산팀장"));
    }
}
