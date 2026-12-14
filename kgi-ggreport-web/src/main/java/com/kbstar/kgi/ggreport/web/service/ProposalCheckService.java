package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.dto.TaskContext;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.TaskMapper;
import com.kbstar.kgi.ggreport.web.support.TaskFiles;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * 제안서 파일 규칙(디자이너 최종본·팀별 파일 이름·상태). 옛 /proposal-check 화면의 GET 끝점 3개는 12-14 NEXT 184 로 제거했다(이력 화면이 대신한다).
 * 이 클래스는 이력 화면(CaseHistoryService)이 재사용하는 파일 규칙만 남겼다 — 권한·감사는 호출한 쪽이 먼저 판정한다(여기서는 판정하지 않는다).
 */
@Service
@Transactional(readOnly = true)
public class ProposalCheckService {

    static final String HISTORY_LINK = "/case-history/work/{bid}/download";

    private final TaskMapper tasks;
    private final SysUserMapper users;
    private final AppProperties properties;

    public ProposalCheckService(TaskMapper tasks, SysUserMapper users, AppProperties properties) {
        this.tasks = tasks;
        this.users = users;
        this.properties = properties;
    }

    /** 디자이너 최종본 파일 이름·상태. links = 이력 내려받기 주소(영업 + 검증된 신원일 때만 호출자가 true). */
    List<Map<String, Object>> historyFinalFiles(String bid, boolean links) {
        return finalFiles(bid, tasks.selectByBidCase(bid), links ? HISTORY_LINK : null);
    }

    /** 팀별(영업·전산·디자이너) 상태·파일. 디자이너 파일은 최종본일 때만, 다른 팀 파일은 이름·상태만(링크 없음, 규칙 34행). 사람 이름은 sales 일 때만. */
    List<Map<String, Object>> historyTeams(String bid, boolean sales, boolean links) {
        List<Task> caseTasks = tasks.selectByBidCase(bid);
        List<Map<String, Object>> fin = finalFiles(bid, caseTasks, links ? HISTORY_LINK : null);
        List<Map<String, Object>> teams = new ArrayList<>();
        for (Task task : caseTasks) {
            String team = task.getTeam();
            boolean design = Teams.DESIGNER_TEAM.equals(team);
            if (!design && !ProposalTeamTaskSync.SALES_TEAM.equals(team) && !ProposalTeamTaskSync.IT_TEAM.equals(team)) {
                continue;
            }
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("team", team);
            view.put("status", task.getStatus());
            if (sales) {
                putDisplayName(view, "assignee_name", task.getAssignee());
                putDisplayName(view, "approver_name", task.getApprover());
            }
            view.put("files", design ? (finalDesign(task) ? fin : Collections.<Map<String, Object>>emptyList()) : files(bid, task, null));
            teams.add(view);
        }
        return teams;
    }

    /**
     * 이력 상세 — 팀 작업 하나의 파일 이름·상태(링크 없음). 호출자가 열람 판정을 끝낸 뒤에만 부른다.
     * 반환 null = 작업 폴더를 쓸 수 없음(작업·폴더 없음·경로 검사 실패) → 호출자는 파일 빈 목록·점검 null 로 둔다.
     * own=false 인 디자이너 팀은 최종본일 때만 파일을 싣는다(지금 팝업과 같은 규칙). 메모(DRAFT_CONTENT)는 읽지 않는다(작업 번호·상태만 쓴다).
     */
    List<Map<String, Object>> historyTaskFiles(String bid, String team, String taskId, String status, boolean own) {
        if (taskId == null) {
            return null;
        }
        Task task = new Task();
        task.setTaskId(taskId);
        task.setBidCaseId(bid);
        task.setTeam(team);
        task.setStatus(status);
        if (Teams.DESIGNER_TEAM.equals(team) && !own && !finalDesign(task)) {
            return Collections.emptyList();
        }
        try {
            if (taskDirectory(bid, task) == null) {
                return null;
            }
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException e) {
            throw new ApiException(500, "proposal files unavailable");
        }
        return files(bid, task, null);
    }

    /** 이력 상세 — 한 작업의 작업 메모(TASKS.DRAFT_CONTENT). 보이는 팀에만 부른다(다른 팀 메모는 읽지 않는다). 건이 다르거나 없으면 null. */
    String historyMemo(String bid, String taskId) {
        Task t = taskId == null ? null : tasks.selectById(taskId);
        return t == null || !bid.equals(t.getBidCaseId()) ? null : t.getDraftContent();
    }

    /** 디자이너 최종본 중 이름이 정확히 같은 일반 파일(없거나 이름 형식이 틀리면 null). */
    Path historyFinalFile(String bid, String name) {
        if (!eligibleName(name)) {
            return null;
        }
        for (Task task : tasks.selectByBidCase(bid)) {
            if (!finalDesign(task)) {
                continue;
            }
            try {
                Path directory = taskDirectory(bid, task);
                if (directory == null) {
                    continue;
                }
                try (Stream<Path> paths = Files.list(directory)) {
                    Path file = paths.filter(path -> name.equals(path.getFileName().toString()))
                            .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                            .findFirst().orElse(null);
                    if (file != null) {
                        return file;
                    }
                }
            } catch (NoSuchFileException e) {
                continue;
            } catch (IOException e) {
                throw new ApiException(500, "proposal files unavailable");
            }
        }
        return null;
    }

    private void putDisplayName(Map<String, Object> view, String key, String stored) {
        if (stored == null || stored.trim().isEmpty()) {
            return;
        }
        SysUser user = users.selectByEmpNo(stored);
        if (user != null && user.getName() != null) {
            view.put(key, user.getName());
        } else if (!users.selectByName(stored).isEmpty()) {
            view.put(key, stored);
        }
    }

    private List<Map<String, Object>> finalFiles(String bid, List<Task> caseTasks, String linkPath) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Task task : caseTasks) {
            if (finalDesign(task)) {
                out.addAll(files(bid, task, linkPath));
            }
        }
        return out;
    }

    /** linkPath 가 null 이면 내려받기 주소를 싣지 않는다. */
    private List<Map<String, Object>> files(String bid, Task task, String linkPath) {
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            Path directory = taskDirectory(bid, task);
            if (directory == null) {
                return out;
            }
            try (Stream<Path> paths = Files.list(directory)) {
                paths.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                        .map(path -> path.getFileName().toString())
                        .filter(ProposalCheckService::eligibleName)
                        .sorted()
                        .forEach(name -> {
                            Map<String, Object> file = new LinkedHashMap<>();
                            file.put("name", name);
                            file.put("status", task.getStatus());
                            if (linkPath != null) {
                                file.put("download_url", UriComponentsBuilder
                                        .fromPath(linkPath).queryParam("name", "{name}")
                                        .encode().buildAndExpand(bid, name).toUriString());
                            }
                            out.add(file);
                        });
            }
        } catch (NoSuchFileException e) {
            return Collections.emptyList();
        } catch (IOException e) {
            throw new ApiException(500, "proposal files unavailable");
        }
        return out;
    }

    private Path taskDirectory(String bid, Task task) throws IOException {
        TaskContext context = tasks.selectContext(task.getTaskId());
        if (context == null || !bid.equals(context.getBidCaseId()) || !task.getTeam().equals(context.getTeam())
                || !Objects.equals(task.getStatus(), context.getStatus())) {
            return null;
        }
        Path root = Paths.get(properties.getOutputRoot()).toRealPath();
        Path directory;
        try {
            directory = TaskFiles.taskDir(root.toString(), context.getInstitutionName(), task.getTaskId()).toPath();
        } catch (IllegalArgumentException e) {
            return null;
        }
        // Reject redirected case directories as well as symbolic links at the file level.
        return directory.equals(directory.toRealPath()) && Files.isDirectory(directory) ? directory : null;
    }

    private static boolean eligibleName(String name) {
        try {
            return TaskFiles.safeName(name).equals(name) && name.indexOf(':') < 0
                    && name.codePoints().noneMatch(Character::isISOControl);
        } catch (TaskFiles.FileRejected e) {
            return false;
        }
    }

    private static boolean finalDesign(Task task) {
        return ProposalFinals.isFinalTask(task.getTeam(), task.getStatus());   // NEXT 196 — 확정본(디자이너 또는 영업 최종본)
    }
}
