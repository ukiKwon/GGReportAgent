package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.*;
import com.kbstar.kgi.ggreport.web.mapper.*;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import java.time.*;
import java.time.temporal.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** NEXT207. WAS 스레드를 만들지 않는다. 월요일 시작 주간의 첫 요청 때 보낸다(현 주만 따라잡기).
 * 개별 건 쪽지 설정과 독립이며 기본 꺼짐. 쪽지에는 의견·제안서·첨부를 싣지 않는다.
 */
@Service
public class NoticeDigestService {
    @org.springframework.beans.factory.annotation.Autowired private NoticeEstimateService estimates;

    private static final Logger LOG=LoggerFactory.getLogger(NoticeDigestService.class);
    private final InstitutionMapper institutions;
    private final BidCaseMapper cases;
    private final NoticeRoundService rounds;
    private final TermCycleService terms;
    private final SysUserMapper users;
    private final NoticeDigestSender sender;
    private final AtomicLong lastSweep=new AtomicLong();
    @Value("${ggreport.notice-digest.notify.enabled:false}") private boolean enabled;
    @Value("${ggreport.notice-digest.sweep-gap-seconds:600}") private long gapSeconds;
    public NoticeDigestService(InstitutionMapper institutions,BidCaseMapper cases,NoticeRoundService rounds,
            TermCycleService terms,SysUserMapper users,NoticeDigestSender sender) {
        this.institutions=institutions;this.cases=cases;this.rounds=rounds;this.terms=terms;this.users=users;this.sender=sender;
    }
    public int sweepIfDue() {
        if(!enabled) return 0;
        long now=System.currentTimeMillis(),last=lastSweep.get();
        return now-last>=Math.max(1,gapSeconds)*1000L && lastSweep.compareAndSet(last,now) ? sweep(Times.todayKst()) : 0;
    }
    static final class Item {
        String id,name,team,status,date,handler,handled; long days; Long checkedDays;
    }
    List<Item> evaluate(String today) {
        Map<String,Map<String,Object>> records=new HashMap<String,Map<String,Object>>();
        for(Map<String,Object> r:rounds.currentItems()) records.put(String.valueOf(r.get("institution_id")),r);
        Map<String,BidCase> latest=new HashMap<String,BidCase>();
        for(BidCase c:cases.selectLatestPerInstitution()) latest.put(c.getInstitutionId(),c);
        TermCycleService.Bulk cycles=terms.bulk();
        Map<String,NoticeEstimate> frozen=estimates==null?Collections.emptyMap():estimates.bulk(true);
        List<Item> out=new ArrayList<Item>();
        for(Institution i:institutions.selectAll()) {
            Map<String,Object> rec=records.get(i.getInstitutionId());
            boolean delayed=rec!=null && "DELAYED".equals(rec.get("status_cd"));
            TermCycleRules.Effective cycle=TermCycleService.effective(cycles,i.getInstitutionId(),i.getTerm());
            String[] ex=estimates==null?NoticeDueRules.expected(rec,today,latest.get(i.getInstitutionId()),i.getContractEnd(),i.isContractEndConfirmed()?1:0,i.getLastBid(),cycle.years)
                    :NoticeEstimateService.expected(rec,today,latest.get(i.getInstitutionId()),i.getContractEnd(),i.isContractEndConfirmed()?1:0,frozen.get(i.getInstitutionId()));
            boolean pending=ex!=null && ex[0].compareTo(today)<0 && !NoticeDueRules.recordSettles(rec,today);
            if(!delayed && !pending) continue;
            Item item=new Item(); item.id=i.getInstitutionId(); item.name=i.getNameKo();
            item.team=GoalTeamScope.ownerTeam(i.getType()); item.status=pending?"미처리":"미정(지연·재공고 대기)";
            item.date=ex==null?null:ex[0]; item.days=item.date==null?0:Math.max(0,ChronoUnit.DAYS.between(LocalDate.parse(item.date),LocalDate.parse(today)));
            item.handler=rec==null?null:(String)rec.get("handler_name"); item.handled=rec==null?null:(String)rec.get("handled_at");
            String checkedDate=NoticeDueRules.ymd(item.handled);
            if(checkedDate!=null) item.checkedDays=Math.max(0,ChronoUnit.DAYS.between(LocalDate.parse(checkedDate),LocalDate.parse(today)));
            out.add(item);
        }
        Collections.sort(out,new Comparator<Item>() { public int compare(Item a,Item b) { int n=Long.compare(b.days,a.days); return n!=0?n:String.valueOf(a.id).compareTo(String.valueOf(b.id)); }});
        return out;
    }
    /** 외부 날짜·범위를 받는 API는 없다. 시험에서만 직접 호출한다. */
    int sweep(String today) {
        List<Item> items=evaluate(today);
        Map<String,List<String>> recipients=new TreeMap<String,List<String>>();
        recipients.put("HEAD:ALL",new ArrayList<String>());
        for(SysUser u:users.selectAll()) {
            if(!"ACTIVE".equals(u.getStatus())) continue;
            String scope=null;
            if(HeadRules.ROLE_HEAD.equals(u.getRole()) && "DEPT".equals(u.getOrgLevel()) && u.getOrgDeptCd()!=null) scope="HEAD:ALL";
            else if(HeadRules.ROLE_MEMBER.equals(u.getRole()) || HeadRules.ROLE_LEAD.equals(u.getRole())) {
                String team=GoalTeamScope.validTeam(u);
                if(team!=null && GoalTeamScope.TEAM_TYPES.containsKey(team)) scope="TEAM:"+team;
            }
            if(scope!=null) { if(!recipients.containsKey(scope)) recipients.put(scope,new ArrayList<String>()); recipients.get(scope).add(u.getEmpNo()); }
        }
        String week=LocalDate.parse(today).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString();
        int sent=0;
        for(Map.Entry<String,List<String>> group:recipients.entrySet()) {
            String scope=group.getKey(); List<Item> selected=new ArrayList<Item>();
            for(Item i:items) if("HEAD:ALL".equals(scope) || scope.equals("TEAM:"+i.team)) selected.add(i);
            if(selected.isEmpty() || group.getValue().isEmpty()) continue;
            Collections.sort(group.getValue());
            try { sent+=sender.send(scope,week,group.getValue(),selected.size(),body(scope,week,selected)); }
            catch(DuplicateKeyException e) { /* 다른 WAS를 포함해 이미 완료됨. 트랜잭션 밖에서 받는다. */ }
            catch(RuntimeException e) { LOG.warn("notice-digest group fail {}",e.getClass().getSimpleName()); }
        }
        return sent;
    }
    static String body(String scope,String week,List<Item> items) {
        StringBuilder b=new StringBuilder("공고 주간 안내 · ").append(week).append(" 주\n");
        b.append("HEAD:ALL".equals(scope)?"영업부장 전체 요약":"소관 팀 안내").append(" · ").append(items.size()).append("곳\n");
        int cap=Math.min(50,items.size());
        for(Item i:items.subList(0,cap)) {
            b.append(clean(i.name)).append(" · ").append(i.status).append(" · 처음 예정일 ").append(i.date==null?"미정":i.date);
            if(i.days>0) b.append(" · ").append(i.days).append("일 지남");
            b.append(" · 마지막 확인 ").append(i.handler==null?"없음":clean(i.handler));
            if(i.handled!=null) b.append(" ").append(clean(i.handled));
            if(i.checkedDays!=null) b.append(" (").append(i.checkedDays).append("일 전)");
            b.append('\n');
        }
        if(items.size()>cap) b.append("외 ").append(items.size()-cap).append("곳 — 전체 목록에서 확인하세요.\n");
        return b.append("입찰 공고 현황 › 미정·미처리에서 확인하세요.").toString();
    }
    private static String clean(String s) { if(s==null) return "이름 없음"; String t=s.replace('\n',' ').replace('\r',' ').replace('\t',' '); return t.substring(0,Math.min(100,t.length())); }
}
