package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.mapper.TaskMapper;
import com.kbstar.kgi.ggreport.web.service.TaskReadAccess;
import org.springframework.stereotype.Component;

import javax.servlet.http.HttpServletRequest;

/**
 * 팀 작업 읽기 문지기(security F2 12-11) — 없는 작업 404(신원보다 먼저, TeamTaskGate·예전 계약과 같음) → 사번 없음 401·미등록 403(MenuGuard, DENIED)
 * → 범위 밖 403(DENIED, 고정 문구). 범위는 TaskReadAccess. ⚠️ X-Emp-No 자기신고 위의 업무 규칙 — 사칭 방지가 아니다.
 */
@Component
public class TaskReadGate {

    static final String NOT_READER = "이 작업을 볼 수 있는 사람이 아닙니다.";

    private final TaskMapper tasks;
    private final MenuGuard guard;
    private final TaskReadAccess access;

    public TaskReadGate(TaskMapper tasks, MenuGuard guard, TaskReadAccess access) {
        this.tasks = tasks;
        this.guard = guard;
        this.access = access;
    }

    public void require(HttpServletRequest req, String taskId, boolean wholeCase) {
        Task t = tasks.selectById(taskId);
        if (t == null) {
            throw ApiException.notFound("task not found");
        }
        SysUser me = guard.requireActiveUser(req);
        if (!TaskReadAccess.allows(access.level(me, t), t, wholeCase)) {
            throw guard.denied(req, new ApiException(403, NOT_READER));
        }
    }
}
