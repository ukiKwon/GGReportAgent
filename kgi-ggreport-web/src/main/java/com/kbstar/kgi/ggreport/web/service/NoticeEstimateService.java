package com.kbstar.kgi.ggreport.web.service;
import com.kbstar.kgi.ggreport.web.domain.*;
import com.kbstar.kgi.ggreport.web.mapper.*;
import com.kbstar.kgi.ggreport.web.support.Times;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.dao.DuplicateKeyException;
import java.util.*;
@Service public class NoticeEstimateService {
 private final InstitutionMapper institutions;private final NoticeEstimateMapper mapper;private final NoticeEstimateWriter writer;private final TermCycleService terms;
 public NoticeEstimateService(InstitutionMapper institutions,NoticeEstimateMapper mapper,NoticeEstimateWriter writer,TermCycleService terms){this.institutions=institutions;this.mapper=mapper;this.writer=writer;this.terms=terms;}
 /** Monotonic actual anchor: correcting a date backwards must not silently open a new round. */
 static NoticeEstimate frozen(Institution i,List<NoticeEstimate> rows){NoticeEstimate latest=null;for(NoticeEstimate e:rows)if(i.getInstitutionId().equals(e.getInstitutionId()) && (latest==null || e.getRoundAnchor().compareTo(latest.getRoundAnchor())>0))latest=e;String actual=NoticeDueRules.ymd(i.getLastBid());return latest!=null && (actual==null || actual.compareTo(latest.getRoundAnchor())<=0)?latest:null;}
 public Map<String,NoticeEstimate> bulk(boolean refresh){List<NoticeEstimate> saved=mapper.selectEstimates();List<NoticeObservation> observations=mapper.selectObservations();TermCycleService.Bulk cycles=terms.bulk();Map<String,NoticeEstimate> out=new LinkedHashMap<>();
  for(Institution i:institutions.selectAll()){NoticeEstimate e=frozen(i,saved);if(e==null && refresh){String anchor=NoticeDueRules.ymd(i.getLastBid());if(anchor==null)anchor="0000-00-00";e=NoticeEstimateRules.predict(i,TermCycleService.effective(cycles,i.getInstitutionId(),i.getTerm()).years,anchor,observations);e.setCreatedAt(Times.nowIso());if(e.getFirstDate()==null)continue;try{writer.insert(e);}catch(DuplicateKeyException race){e=frozen(i,mapper.selectEstimates());if(e==null)throw race;}}if(e!=null)out.put(i.getInstitutionId(),e);}
  return out;
 }
 /** next_peers: only id, name and posted date (no reviewed_by, review_status or source_url). */
 static List<Map<String,Object>> peerList(List<NoticeObservation> peers,Map<String,String> names){
  List<Map<String,Object>> out=new ArrayList<>();
  for(NoticeObservation o:peers){
   Map<String,Object> p=new LinkedHashMap<>();
   p.put("institution_id",o.getInstitutionId());
   String name=names.get(o.getInstitutionId());
   p.put("institution_name",name==null?o.getInstitutionId():name);
   p.put("posted_at",o.getPostedAt());
   out.add(p);
  }
  return out;
 }
 public Map<String,Object> summary(boolean refresh){
  Map<String,NoticeEstimate> saved=bulk(refresh);List<NoticeObservation> observations=mapper.selectObservations();TermCycleService.Bulk cycles=terms.bulk();List<Map<String,Object>> items=new ArrayList<>();String today=Times.todayKst();
  List<Institution> all=institutions.selectAll();Map<String,String> names=new HashMap<>();for(Institution n:all)names.put(n.getInstitutionId(),n.getNameKo());
  for(Institution i:all){
   NoticeEstimate e=saved.get(i.getInstitutionId());Map<String,Object> m=new LinkedHashMap<>();
   m.put("institution_id",i.getInstitutionId());
   m.put("persisted",e!=null);
   if(e==null){
    NoticeEstimate candidate=NoticeEstimateRules.predict(i,TermCycleService.effective(cycles,i.getInstitutionId(),i.getTerm()).years,"",observations);
    m.put("first_date",null);
    m.put("next_date",null);
    m.put("insufficient_reason",candidate.getFirstDate()==null?candidate.getInsufficientReason():"REFRESH_REQUIRED");
    m.put("algorithm_version",candidate.getAlgorithmVersion());
    m.put("method",candidate.getMethod());
   }
   if(e!=null){
    m.put("round_anchor",e.getRoundAnchor());
    m.put("first_date",e.getFirstDate());
    NoticeEstimate live=NoticeEstimateRules.predict(i,TermCycleService.effective(cycles,i.getInstitutionId(),i.getTerm()).years,e.getRoundAnchor(),observations);
    m.put("next_date",e.getFirstDate()!=null && e.getFirstDate().compareTo(today)<0?NoticeEstimateRules.next(live,i.getContractExpiry(),today):null);
    m.put("next_method",live.getMethod());
    m.put("next_observation_count",live.getObservationCount());
    m.put("next_bundle_count",live.getBundleCount());
    m.put("next_insufficient_reason",live.getInsufficientReason());
    m.put("next_institution_count",live.getInstitutionCount());
    m.put("next_range_start",live.getRangeStart());
    m.put("next_range_end",live.getRangeEnd());
    m.put("next_peers",peerList(live.getPeers(),names));
    m.put("method",e.getMethod());
    m.put("range_start",e.getRangeStart());
    m.put("range_end",e.getRangeEnd());
    m.put("observation_count",e.getObservationCount());
    m.put("institution_count",e.getInstitutionCount());
    m.put("bundle_count",e.getBundleCount());
    m.put("insufficient_reason",e.getInsufficientReason());
    m.put("algorithm_version",e.getAlgorithmVersion());
    m.put("source",e.getSource());
   }
   items.add(m);
  }
  Map<String,Object> out=new LinkedHashMap<>();out.put("today",today);out.put("items",items);return out;
 }
 /** Manual start/TBD/confirmed and existing explicit expected-date rules precede frozen AI. */
 public static String[] expected(Map<String,Object> rec,String today,BidCase latest,String end,Integer confirmed,NoticeEstimate e){String kind=NoticePeriod.startKind(rec,today);if(kind!=null)return NoticePeriod.EXPECTED.equals(kind)?new String[]{NoticePeriod.startDate(rec),NoticeDueRules.BASIS_RECORD}:null;if(latest!=null){if(NoticeDueRules.ymd(latest.getConfirmedDate())!=null)return null;String date=NoticeDueRules.ymd(latest.getExpectedDate());if(date!=null)return new String[]{date,NoticeDueRules.BASIS_BID_CASE};}if(Integer.valueOf(1).equals(confirmed) && NoticeDueRules.ymd(end)!=null)return null;if(NoticeDueRules.ymd(end)!=null)return new String[]{NoticeDueRules.ymd(end),NoticeDueRules.BASIS_INSTITUTION};return e==null || e.getFirstDate()==null?null:new String[]{e.getFirstDate(),"estimate"};}
 public void observe(NoticeObservation o,String actor){if(o==null || institutions.selectById(o.getInstitutionId())==null)throw new ApiException(400,"기관을 확인하세요.");o.setReviewedBy(actor);o.setReviewedAt(Times.nowIso());if(o.getReviewStatus()==null)o.setReviewStatus("UNVERIFIED");
  if(!"VERIFIED".equals(o.getReviewStatus()) || !"FIRST".equals(o.getNoticeType()) || !Integer.valueOf(0).equals(o.getDemo()) || o.getCycleYears()==null || o.getCycleYears()<1 || o.getCycleYears()>20 || o.getActualRound()==null || o.getActualRound().trim().isEmpty() || o.getActualRound().length()>80 || o.getInstitutionKind()==null || o.getInstitutionKind().length()>80 || !o.getInstitutionKind().equals(institutions.selectById(o.getInstitutionId()).getType()) || o.getBundleId()!=null && o.getBundleId().length()>80 || NoticeDueRules.ymd(o.getPostedAt())==null || NoticeDueRules.ymd(o.getExpiringEnd())==null || o.getPostedAt().length()!=10 || o.getExpiringEnd().length()!=10 || o.getSourceUrl()==null || o.getSourceUrl().length()>1000 || !o.getSourceUrl().matches("https?://[^\\s]+") || o.getPostedAt().compareTo(o.getExpiringEnd())>0)throw new ApiException(400,"관찰 회차·날짜·출처·검토 정보를 확인하세요.");if(!NoticeEstimateRules.eligible(o))throw new ApiException(400,"검증된 과거 최초 공고와 만료 회차 연결을 확인하세요.");try{java.net.URI uri=java.net.URI.create(o.getSourceUrl());if(uri.getHost()==null || uri.getUserInfo()!=null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())))throw new IllegalArgumentException();}catch(RuntimeException bad){throw new ApiException(400,"출처 URL을 확인하세요.");}try{mapper.insertObservation(o);}catch(DuplicateKeyException e){throw new ApiException(409,"이미 등록된 기관 회차입니다.");}}
}
