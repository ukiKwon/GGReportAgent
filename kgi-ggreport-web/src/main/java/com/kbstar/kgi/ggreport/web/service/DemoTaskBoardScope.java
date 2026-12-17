package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.DemoTaskBoardSettings;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.TaskBoardFacts;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 로컬 시연 한 계정의 우리 팀 작업 목록만 준비 현황 내 건과 교집합으로 줄인다. 쓰기 권한은 바꾸지 않는다. */
@Service
public class DemoTaskBoardScope {
    private final DemoTaskBoardSettings settings;
    private final PrepBoardService prep;

    public DemoTaskBoardScope(DemoTaskBoardSettings settings, PrepBoardService prep) {
        this.settings = settings;
        this.prep = prep;
    }

    public boolean applies(SysUser me) {
        return settings.isEnabled() && me != null && "ACTIVE".equals(me.getStatus())
                && settings.getEmpNo() != null && settings.getEmpNo().equals(me.getEmpNo())
                && ("영업팀".equals(me.getRole()) || "영업팀장".equals(me.getRole()));
    }

    public List<TaskBoardFacts.Row> filter(SysUser me, List<TaskBoardFacts.Row> visible) {
        if (!applies(me)) return visible;
        Map<String, String> institutions = new HashMap<String, String>();
        Object raw = prep.list(me, false, PrepBoardService.SCOPE_MINE).get("rows");
        if (raw instanceof List) {
            for (Object o : (List<?>) raw) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> row = (Map<?, ?>) o;
                Object id = row.get("bid_case_id"), inst = row.get("institution_id");
                if (id instanceof String && inst instanceof String && !((String) id).isEmpty() && !((String) inst).isEmpty()) {
                    institutions.put((String) id, (String) inst);
                }
            }
        }
        List<TaskBoardFacts.Row> out = new ArrayList<TaskBoardFacts.Row>();
        for (TaskBoardFacts.Row row : visible) {
            String inst = institutions.get(row.getBidCaseId());
            if (inst != null && inst.equals(row.getInstitutionId())
                    && "T_SALES_PUBLIC".equals(GoalTeamScope.ownerTeam(row.getInstitutionType()))) {
                out.add(row);
            }
        }
        return out;
    }
}
