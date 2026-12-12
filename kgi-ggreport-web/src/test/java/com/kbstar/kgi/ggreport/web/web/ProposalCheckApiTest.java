package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepLogView;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.domain.Task;
import com.kbstar.kgi.ggreport.web.dto.TaskContext;
import com.kbstar.kgi.ggreport.web.mapper.ItAssignMapper;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.mapper.TaskMapper;
import com.kbstar.kgi.ggreport.web.service.PrepAudit;
import com.kbstar.kgi.ggreport.web.service.PrepService;
import com.kbstar.kgi.ggreport.web.service.PrepSubmitLedger;
import com.kbstar.kgi.ggreport.web.service.PrepSubmitService;
import com.kbstar.kgi.ggreport.web.service.ProposalAccess;
import com.kbstar.kgi.ggreport.web.service.ProposalCheckService;
import com.kbstar.kgi.ggreport.web.support.TaskFiles;
import com.kbstar.kgi.ggreport.web.support.Teams;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class ProposalCheckApiTest {

    private static final String BID = "goal-1";
    private static final String OTHER = "goal-2";
    private static final String BASE = "/proposal-check";
    private static final String DETAIL = BASE + "/" + BID;
    private static final String DOWNLOAD = DETAIL + "/download";
    private static final String FINAL_FILE = "최종 +본.pdf";
    private static final byte[] FILE_BYTES = "final file".getBytes(StandardCharsets.UTF_8);

    @Rule public TemporaryFolder storage = new TemporaryFolder();
    private final SysUser sales = user("3918264", "영업팀");
    private final SysUser it = user("4482971", "전산팀");
    private final SysUser designer = user("7345678", Teams.DESIGNER_TEAM);
    private final BidPrep head = head(BID, "GOAL");
    private final PrepService prep = mock(PrepService.class);
    private final PrepSubmitService submits = mock(PrepSubmitService.class);
    private final PrepMapper preps = mock(PrepMapper.class);
    private final ItAssignMapper assignments = mock(ItAssignMapper.class);
    private final ProposalAccess access = mock(ProposalAccess.class);
    private final TaskMapper tasks = mock(TaskMapper.class);
    private final PrepAudit audit = mock(PrepAudit.class);
    private final Map<String, Object> submission = new HashMap<>();
    private MockMvc mvc;

    @Before
    public void setup() {
        MenuGuard guard = mock(MenuGuard.class);
        when(guard.requireActiveUser(any(HttpServletRequest.class))).thenAnswer(invocation -> {
            String emp = Actor.of(invocation.getArgument(0)).getEmpNo();
            for (SysUser user : Arrays.asList(sales, it, designer)) {
                if (user.getEmpNo().equals(emp)) {
                    return user;
                }
            }
            throw new ApiException(401, "login required");
        });
        AppProperties properties = new AppProperties();
        properties.setOutputRoot(storage.getRoot().getAbsolutePath());
        SysUserMapper users = mock(SysUserMapper.class);
        when(users.selectByEmpNo(sales.getEmpNo())).thenReturn(sales);
        ProposalCheckService service = new ProposalCheckService(prep, submits, mock(PrepSubmitLedger.class),
                preps, assignments, access, tasks, users, properties, audit);
        mvc = MockMvcBuilders.standaloneSetup(new ProposalCheckController(service, guard))
                .setControllerAdvice(new ApiExceptionHandler(false)).build();
        when(prep.requireVisible(sales, BID)).thenReturn(head);
        when(assignments.selectCaseHead(BID)).thenReturn(head);
        submission.put("status", "NONE");
        submission.put("can_submit", true);
        submission.put("submit_block", null);
        submission.put("submitted_on", null);
        when(submits.viewOf(sales, head)).thenReturn(submission);
    }

    @Test
    public void salesListKeepsVisibleWritingAndPreviouslySubmittedCases() throws Exception {
        Task design = task(BID, "final-task", Teams.DESIGNER_TEAM, Teams.FINAL_STATUS, FINAL_FILE);
        when(tasks.selectByBidCase(BID)).thenReturn(Collections.singletonList(design));
        BidPrepLogView approved = new BidPrepLogView();
        approved.setEventCd(PrepSubmitService.EV_APPROVE);
        when(preps.selectLog("reopened")).thenReturn(Collections.singletonList(approved));
        when(prep.list(sales)).thenReturn(Arrays.asList(
                row(BID, "WRITING", true), row("hidden", "WRITING", false), row("prep", "IN_PROGRESS", true),   // 12-11 병행 — 사전준비 중도 나온다
                row("unsubmitted", "CANCELLED", true), row("reopened", "CANCELLED", true)));

        mvc.perform(as(sales, BASE))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[0].institution_id").value("INST-" + BID))
                .andExpect(jsonPath("$.items[0].final_files[0].name").value(FINAL_FILE))
                .andExpect(jsonPath("$.items[0].final_files[0].download_url").doesNotExist())
                .andExpect(jsonPath("$.items[1].bid_case_id").value("prep"))
                .andExpect(jsonPath("$.items[2].bid_case_id").value("reopened"));
    }

    @Test
    public void salesDetailShowsTeamFilesAndSharedSubmissionBlock() throws Exception {
        setTeams(Teams.FINAL_STATUS);
        submission.put("can_submit", false);
        submission.put("submit_block", "SUBMIT_PENDING");
        mvc.perform(as(sales, DETAIL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.institution_id").value("INST-" + BID))
                .andExpect(jsonPath("$.teams", hasSize(3)))
                .andExpect(jsonPath("$.teams[0].files[0].name").value("sales.pdf"))
                .andExpect(jsonPath("$.teams[0].files[0].status").value(Teams.APPROVED_STATUS))
                .andExpect(jsonPath("$.teams[0].files[0].download_url").doesNotExist())
                .andExpect(jsonPath("$.teams[0].assignee_name").value(sales.getName()))
                .andExpect(jsonPath("$.teams[1].files[0].name").value("it.pdf"))
                .andExpect(jsonPath("$.final_files[0].download_url",
                        endsWith("/download?name=%EC%B5%9C%EC%A2%85%20%2B%EB%B3%B8.pdf")))
                .andExpect(jsonPath("$.submission.submit_block").value("SUBMIT_PENDING"))
                .andExpect(jsonPath("$.submission.can_submit").value(false));
        verify(audit).record(eq(BID), eq("PROPOSAL_CHECK_VIEW"), eq("OK"), eq("WRITING"), isNull(), any(), any());
    }

    @Test
    public void assignedItAndDesignSeeMetadataAndNonfinalFilesStayHidden() throws Exception {
        setTeams(Teams.SUBMITTED_STATUS);
        for (SysUser user : Arrays.asList(it, designer)) {
            when(assignments.selectActiveCasesOfAny(user.getEmpNo())).thenReturn(Arrays.asList(BID, OTHER, "watch", "missing"));
            when(assignments.selectCaseHead(OTHER)).thenReturn(head(OTHER, "GOAL"));
            when(assignments.selectCaseHead("watch")).thenReturn(head("watch", "WATCH"));
            when(access.proposalAssignee(user, head)).thenReturn(true);
            mvc.perform(as(user, BASE))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(1)))
                    .andExpect(jsonPath("$.items[0].submit_status").doesNotExist());
            mvc.perform(as(user, DETAIL))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.read_only").value(true))
                    .andExpect(jsonPath("$.teams", hasSize(3)))
                    .andExpect(jsonPath("$.teams[1].files[0].name").value("it.pdf"))
                    .andExpect(jsonPath("$.teams[1].files[0].download_url").doesNotExist())
                    .andExpect(jsonPath("$.teams[0].assignee_name").doesNotExist())
                    .andExpect(jsonPath("$.teams[0].approver_name").doesNotExist())
                    .andExpect(jsonPath("$.teams[2].files", hasSize(0)))
                    .andExpect(jsonPath("$.final_files", hasSize(0)))
                    .andExpect(jsonPath("$.submission").doesNotExist());
            mvc.perform(as(user, BASE + "/" + OTHER)).andExpect(status().isNotFound());
            mvc.perform(as(user, BASE + "/watch")).andExpect(status().isNotFound());
            mvc.perform(as(user, DOWNLOAD).param("name", FINAL_FILE)).andExpect(status().isNotFound());
        }
        verifyNoInteractions(submits);
    }

    @Test
    public void downloadRequiresVerifiedScopedSalesAndCurrentFinalFile() throws Exception {
        setTeams(Teams.FINAL_STATUS);
        mvc.perform(get(DOWNLOAD).header(Actor.HEADER, sales.getEmpNo()).param("name", FINAL_FILE))
                .andExpect(status().isNotFound());
        mvc.perform(as(sales, DOWNLOAD).param("name", "sales.pdf")).andExpect(status().isNotFound());
        mvc.perform(as(sales, DOWNLOAD).param("name", "../" + FINAL_FILE)).andExpect(status().isNotFound());
        when(prep.requireVisible(sales, OTHER)).thenThrow(ApiException.notFound("prep not found"));
        mvc.perform(as(sales, BASE + "/" + OTHER + "/download").param("name", FINAL_FILE))
                .andExpect(status().isNotFound());
        mvc.perform(as(sales, DOWNLOAD).param("name", FINAL_FILE))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().bytes(FILE_BYTES));
        verify(audit).record(eq(BID), eq("PROPOSAL_CHECK_DOWNLOAD"), eq("OK"), eq("WRITING"), isNull(), any(), any());
        setTeams(Teams.SUBMITTED_STATUS);
        mvc.perform(as(sales, DOWNLOAD).param("name", FINAL_FILE)).andExpect(status().isNotFound());
    }

    private void setTeams(String designStatus) throws IOException {
        List<Task> teams = Arrays.asList(
                task(BID, "team-sales", "영업", Teams.APPROVED_STATUS, "sales.pdf"),
                task(BID, "team-it", "전산", Teams.SUBMITTED_STATUS, "it.pdf"),
                task(BID, "team-finance", Teams.RETIRED_TASK_TEAM, Teams.APPROVED_STATUS, "finance.pdf"),
                task(BID, "final-task", Teams.DESIGNER_TEAM, designStatus, FINAL_FILE));
        when(tasks.selectByBidCase(BID)).thenReturn(teams);
    }

    private Task task(String bid, String id, String team, String status, String name) throws IOException {
        Task task = new Task();
        task.setBidCaseId(bid);
        task.setTaskId(id);
        task.setTeam(team);
        task.setStatus(status);
        task.setAssignee(sales.getEmpNo());
        task.setApprover(sales.getEmpNo());
        TaskContext context = new TaskContext();
        context.setBidCaseId(bid);
        context.setTeam(team);
        context.setStatus(status);
        context.setInstitutionName(head.getInstitutionName());
        when(tasks.selectContext(id)).thenReturn(context);
        Path directory = TaskFiles.taskDir(storage.getRoot().getAbsolutePath(), context.getInstitutionName(), id).toPath();
        Files.createDirectories(directory);
        Files.write(directory.resolve(name), FILE_BYTES);
        return task;
    }

    private static BidPrep head(String bid, String origin) {
        BidPrep head = new BidPrep();
        head.setBidCaseId(bid);
        head.setOriginCd(origin);
        head.setStateCd("WRITING");
        head.setInstitutionId("INST-" + bid);
        head.setInstitutionName("기관");
        head.setBidTitle("공고");
        return head;
    }

    private static SysUser user(String emp, String role) {
        SysUser user = new SysUser();
        user.setEmpNo(emp);
        user.setRole(role);
        user.setName(role + " 담당자");
        user.setStatus("ACTIVE");
        return user;
    }

    private static Map<String, Object> row(String bid, String state, boolean visible) {
        Map<String, Object> row = new HashMap<>();
        row.put("bid_case_id", bid);
        row.put("state_cd", state);
        row.put("institution_id", "INST-" + bid);
        row.put("can_view", visible);
        return row;
    }

    private static MockHttpServletRequestBuilder as(SysUser user, String url) {
        return get(url).with(request -> {
            request.setRemoteUser(user.getEmpNo());
            return request;
        });
    }
}
