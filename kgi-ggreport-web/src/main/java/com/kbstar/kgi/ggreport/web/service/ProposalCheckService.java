package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.dto.TaskContext;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.TaskMapper;
import com.kbstar.kgi.ggreport.web.support.BoardUiIds;
import com.kbstar.kgi.ggreport.web.support.TaskFiles;
import com.kbstar.kgi.ggreport.web.support.Teams;
import com.kbstar.kgi.ggreport.web.web.Actor;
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

@Service
@Transactional(readOnly = true)
public class ProposalCheckService {

    private static final String BID_PATTERN = "[A-Za-z0-9._-]{1,64}";

    private final PrepService prep;
    private final PrepSubmitService submits;
    private final PrepSubmitLedger ledger;
    private final PrepMapper preps;
    private final ItAssignMapper assignments;
    private final ProposalAccess access;
    private final TaskMapper tasks;
    private final SysUserMapper users;
    private final AppProperties properties;
    private final PrepAudit audit;

    public ProposalCheckService(PrepService prep, PrepSubmitService submits, PrepSubmitLedger ledger,
                                PrepMapper preps, ItAssignMapper assignments, ProposalAccess access,
                                TaskMapper tasks, SysUserMapper users, AppProperties properties, PrepAudit audit) {
        this.prep = prep;
        this.submits = submits;
        this.ledger = ledger;
        this.preps = preps;
        this.assignments = assignments;
        this.access = access;
        this.tasks = tasks;
        this.users = users;
        this.properties = properties;
        this.audit = audit;
    }

    public Map<String, Object> list(SysUser me) {
        List<Map<String, Object>> items = new ArrayList<>();
        if (PrepService.isSalesOrHead(me)) {
            for (Map<String, Object> row : prep.list(me)) {
                // PrepService.list has already applied the GOAL, organizational and canSee rules.
                if (!Boolean.TRUE.equals(row.get("can_view"))) {
                    continue;
                }
                String bid = (String) row.get("bid_case_id");
                Map<?, ?> marks = (Map<?, ?>) row.get("marks");
                Map<?, ?> submit = marks == null ? null : (Map<?, ?>) marks.get("submit");
                String status = submit == null ? PrepSubmitService.S_NONE : (String) submit.get("submit_status");
                if (!pertinent(bid, (String) row.get("state_cd"), status)) {
                    continue;
                }
                Map<String, Object> item = identity(bid, row.get("institution_name"), row.get("bid_title"), row.get("state_name"));
                item.put("institution_id", row.get("institution_id"));   // 이미 can_view 를 통과한 건만 여기까지 온다
                item.put("submit_status", status);
                item.put("final_files", finalFiles(bid, tasks.selectByBidCase(bid), false));
                items.add(item);
            }
        } else if (ProposalAccess.isProposalRole(me)) {
            for (String bid : assignments.selectActiveCasesOfAny(me.getEmpNo())) {
                BidPrep head = assignments.selectCaseHead(bid);
                if (head != null && WatchGate.isGoal(head) && access.proposalAssignee(me, head)) {
                    Map<String, Object> item = identity(head);
                    item.put("final_files", finalFiles(bid, tasks.selectByBidCase(bid), false));
                    items.add(item);
                }
            }
        } else {
            throw new ApiException(403, "이 기능을 쓸 권한이 없습니다.");
        }
        return Collections.singletonMap("items", items);
    }

    @Transactional
    public Map<String, Object> detail(SysUser me, String bid, Actor actor) {
        boolean sales = PrepService.isSalesOrHead(me);
        BidPrep head = sales ? requireSalesCase(me, bid) : requireAssignment(me, bid);
        List<Task> caseTasks = tasks.selectByBidCase(bid);
        List<Map<String, Object>> finalFiles = finalFiles(bid, caseTasks, sales && actor.isVerified());
        Map<String, Object> out = identity(head);
        Map<String, Object> submission = sales ? submission(me, head) : Collections.emptyMap();
        out.put("read_only", !sales || "NOT_ASSIGNEE".equals(submission.get("submit_block")));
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
            view.put("files", design
                    ? (finalDesign(task) ? finalFiles : Collections.emptyList())
                    : files(bid, task, false));
            teams.add(view);
        }
        out.put("teams", teams);
        out.put("final_files", finalFiles);
        if (sales) {
            out.put("submission", submission);
        }
        audit.record(bid, "PROPOSAL_CHECK_VIEW", "OK", head.getStateCd(), null, actor, BoardUiIds.unknown());
        return out;
    }

    @Transactional
    public Path download(SysUser me, String bid, String name, Actor actor) {
        // File bytes require the authenticated employee principal supplied by the deployment.
        if (!actor.isVerified() || !Objects.equals(me.getEmpNo(), actor.getEmpNo())) {
            throw notFound();
        }
        BidPrep head = requireSalesCase(me, bid);
        if (!eligibleName(name)) {
            throw ApiException.notFound("proposal file not found");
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
                Path file;
                try (Stream<Path> paths = Files.list(directory)) {
                    file = paths.filter(path -> name.equals(path.getFileName().toString()))
                            .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                            .findFirst().orElse(null);
                }
                if (file != null) {
                    audit.record(bid, "PROPOSAL_CHECK_DOWNLOAD", "OK", head.getStateCd(), null, actor, BoardUiIds.unknown());
                    return file;
                }
            } catch (NoSuchFileException e) {
                continue;
            } catch (IOException e) {
                throw new ApiException(500, "proposal files unavailable");
            }
        }
        throw ApiException.notFound("proposal file not found");
    }

    private BidPrep requireSalesCase(SysUser me, String bid) {
        if (!PrepService.isSalesOrHead(me) || !validBid(bid)) {
            throw notFound();
        }
        BidPrep visible = prep.requireVisible(me, bid);
        if (visible == null || !WatchGate.isGoal(visible)) {
            throw notFound();
        }
        String mark = PrepService.writeOpen(visible.getStateCd()) ? null : PrepSubmitLedger.markOf(ledger.current(bid));
        if (!pertinent(bid, visible.getStateCd(), PrepSubmitService.status(mark, false))) {
            throw notFound();
        }
        BidPrep head = assignments.selectCaseHead(bid);
        if (head == null || !WatchGate.isGoal(head)) {
            throw notFound();
        }
        return head;
    }

    private BidPrep requireAssignment(SysUser me, String bid) {
        BidPrep head = ProposalAccess.isProposalRole(me) && validBid(bid) ? assignments.selectCaseHead(bid) : null;
        if (head == null || !WatchGate.isGoal(head) || !access.proposalAssignee(me, head)) {
            throw notFound();
        }
        return head;
    }

    private boolean pertinent(String bid, String state, String status) {
        return PrepService.writeOpen(state) || PrepSubmitService.S_SUBMITTED.equals(status)
                || PrepSubmitService.R_PENDING.equals(status)
                || preps.selectLog(bid).stream().anyMatch(log -> PrepSubmitService.EV_APPROVE.equals(log.getEventCd()));
    }

    private Map<String, Object> submission(SysUser me, BidPrep head) {
        Map<String, Object> view = new LinkedHashMap<>(submits.viewOf(me, head));
        boolean canSubmit = Boolean.TRUE.equals(view.get("can_submit"));
        if (canSubmit) {
            List<Map<String, Object>> missing = submits.missing(head.getBidCaseId(), head.getStateCd());
            if (!missing.isEmpty()) {
                view.put("missing", missing);
                if (canSubmit) {
                    view.put("can_submit", false);
                    view.put("submit_block", "SUBMIT_INCOMPLETE");
                    view.put("approval_skip_available", false);
                }
            }
        }
        return view;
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

    private List<Map<String, Object>> finalFiles(String bid, List<Task> caseTasks, boolean links) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Task task : caseTasks) {
            if (finalDesign(task)) {
                out.addAll(files(bid, task, links));
            }
        }
        return out;
    }

    private List<Map<String, Object>> files(String bid, Task task, boolean links) {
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
                            if (links) {
                                file.put("download_url", UriComponentsBuilder
                                        .fromPath("/proposal-check/{bid}/download").queryParam("name", "{name}")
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

    private static Map<String, Object> identity(BidPrep head) {
        Map<String, Object> out = identity(head.getBidCaseId(), head.getInstitutionName(), head.getBidTitle(), PrepService.boardStateName(head));
        out.put("institution_id", head.getInstitutionId());   // 호출부가 이미 범위 검사를 통과한 건이다
        return out;
    }

    private static Map<String, Object> identity(String bid, Object institution, Object title, Object state) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("bid_case_id", bid);
        out.put("institution_name", institution);
        out.put("bid_title", title);
        out.put("state_name", state);
        return out;
    }

    private static boolean finalDesign(Task task) {
        return Teams.DESIGNER_TEAM.equals(task.getTeam()) && Teams.FINAL_STATUS.equals(task.getStatus());
    }

    private static boolean validBid(String bid) {
        return bid != null && bid.matches(BID_PATTERN);
    }

    private static ApiException notFound() {
        return ApiException.notFound("bid case not found");
    }
}
