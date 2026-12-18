package com.kbstar.kgi.ggreport.web.service;
import com.kbstar.kgi.ggreport.web.domain.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
/** Verified expiring-round pairs only. Current master context never promotes an observation. */
public final class NoticeEstimateRules {
 private NoticeEstimateRules() {}
 static boolean eligible(NoticeObservation o) {
  return o.getInstitutionId()!=null && !o.getInstitutionId().trim().isEmpty() && "VERIFIED".equals(o.getReviewStatus()) && "FIRST".equals(o.getNoticeType()) && Integer.valueOf(0).equals(o.getDemo())
   && o.getReviewedBy()!=null && !o.getReviewedBy().trim().isEmpty() && o.getReviewedAt()!=null && !o.getReviewedAt().trim().isEmpty() && o.getSourceUrl()!=null && o.getSourceUrl().matches("https?://[^\\s]+") && o.getActualRound()!=null && !o.getActualRound().trim().isEmpty()
   && o.getCycleYears()!=null && o.getCycleYears()>0 && o.getCycleYears()<=20 && o.getInstitutionKind()!=null && !o.getInstitutionKind().trim().isEmpty()
   && NoticeDueRules.ymd(o.getPostedAt())!=null && o.getPostedAt().length()==10 && NoticeDueRules.ymd(o.getExpiringEnd())!=null && o.getExpiringEnd().length()==10
   && o.getPostedAt().compareTo(o.getExpiringEnd())<=0 && o.getPostedAt().compareTo(com.kbstar.kgi.ggreport.web.support.Times.todayKst())<=0
   && ChronoUnit.DAYS.between(LocalDate.parse(o.getPostedAt()),LocalDate.parse(o.getExpiringEnd())) <= o.getCycleYears()*366L;
 }
 static int institutions(List<NoticeObservation> rows) { Set<String>s=new HashSet<>(); for(NoticeObservation o:rows)s.add(o.getInstitutionId()); return s.size(); }
 static List<NoticeObservation> unique(List<NoticeObservation> rows) {
  List<NoticeObservation> sorted=new ArrayList<>(rows);
  Collections.sort(sorted,Comparator.comparing(NoticeObservation::getPostedAt).thenComparing(NoticeObservation::getActualRound));
  Set<String> rounds=new HashSet<>(),expiries=new HashSet<>();List<NoticeObservation> out=new ArrayList<>();
  for(NoticeObservation o:sorted){String round=o.getInstitutionId()+"|"+o.getActualRound(),expiry=o.getInstitutionId()+"|"+o.getExpiringEnd();if(!rounds.contains(round) && !expiries.contains(expiry)){rounds.add(round);expiries.add(expiry);out.add(o);}}
  return out;
 }
 public static NoticeEstimate predict(Institution i,Integer cycle,String anchor,List<NoticeObservation> all) {
  NoticeEstimate e=new NoticeEstimate();e.setInstitutionId(i.getInstitutionId());e.setRoundAnchor(anchor);e.setAlgorithmVersion("206-v1");e.setSource("VERIFIED_HISTORY");
  List<NoticeObservation> self=new ArrayList<>(),peer=new ArrayList<>();
  for(NoticeObservation o:all) if(eligible(o)) { if(i.getInstitutionId().equals(o.getInstitutionId()))self.add(o); else if(Objects.equals(i.getType(),o.getInstitutionKind()))peer.add(o); }
  self=unique(self);peer=unique(peer);Map<String,NoticeObservation> latestPeer=new TreeMap<>();for(NoticeObservation o:peer){NoticeObservation prev=latestPeer.get(o.getInstitutionId());if(prev==null || o.getPostedAt().compareTo(prev.getPostedAt())>0)latestPeer.put(o.getInstitutionId(),o);}peer=new ArrayList<>(latestPeer.values());List<NoticeObservation> chosen=new ArrayList<>();
  if(self.size()>=2) { chosen=self;e.setMethod("SELF"); }
  else if(institutions(peer)>=5) {
   chosen=peer;e.setMethod("PEER_KIND");List<NoticeObservation> narrow=new ArrayList<>();
   for(NoticeObservation o:chosen)if(Objects.equals(cycle,o.getCycleYears()))narrow.add(o);
   if(institutions(narrow)>=5){chosen=narrow;e.setMethod("PEER_CYCLE");}
   narrow=new ArrayList<>();String expiry=NoticeDueRules.ymd(i.getContractExpiry());
   if(expiry!=null)for(NoticeObservation o:chosen)if(expiry.substring(5,7).equals(o.getExpiringEnd().substring(5,7)))narrow.add(o);
   if(institutions(narrow)>=5){chosen=narrow;e.setMethod(e.getMethod()+"_MONTH");}
  }
  e.setPeers(new ArrayList<>(chosen));e.setObservationCount(chosen.size());e.setInstitutionCount(institutions(chosen));Set<String>bundles=new HashSet<>();List<Long> leads=new ArrayList<>();
  for(NoticeObservation o:chosen){bundles.add(o.getBundleId()==null?o.getInstitutionId()+"|"+o.getActualRound():o.getBundleId());leads.add(ChronoUnit.DAYS.between(LocalDate.parse(o.getPostedAt()),LocalDate.parse(o.getExpiringEnd())));}
  e.setBundleCount(bundles.size());Collections.sort(leads);e.setLeadDays(join(leads));
  String expiry=NoticeDueRules.ymd(i.getContractExpiry());
  if(!leads.isEmpty() && expiry!=null){LocalDate end=LocalDate.parse(expiry);e.setFirstDate(end.minusDays(median(leads)).toString());e.setRangeStart(end.minusDays(leads.get(leads.size()-1)).toString());e.setRangeEnd(end.minusDays(leads.get(0)).toString());}
  else {e.setInsufficientReason(expiry==null?"CURRENT_EXPIRY_MISSING":"SELF_ROUNDS_LT_2_AND_PEER_INSTITUTIONS_LT_5");e.setMethod("FALLBACK");e.setSource("MASTER_CONTEXT");String a=null,b=null;String lb=NoticeDueRules.ymd(i.getLastBid());if(lb!=null && cycle!=null && cycle>0 && cycle<=20)a=LocalDate.parse(lb).plusYears(cycle).toString();if(expiry!=null){String mapped=LocalDate.parse(expiry).minusMonths(6).toString();if(lb==null || mapped.compareTo(lb)>0)b=mapped;}e.setFirstDate(a==null?b:b==null?a:a.compareTo(b)<=0?a:b);}
  return e;
 }
 static long median(List<Long> a){int n=a.size();return n%2==1?a.get(n/2):(a.get(n/2-1)+a.get(n/2))/2;}
 static String join(List<Long>a){StringBuilder s=new StringBuilder();for(Long v:a){if(s.length()>0)s.append(',');s.append(v);}return s.toString();}
 static String next(NoticeEstimate e,String expiry,String today){if(NoticeDueRules.ymd(expiry)==null || e.getLeadDays()==null || e.getLeadDays().isEmpty())return null;List<Long>a=new ArrayList<>();for(String v:e.getLeadDays().split(",")){long lead=Long.parseLong(v);if(LocalDate.parse(expiry).minusDays(lead).toString().compareTo(today)>0)a.add(lead);}return a.isEmpty()?null:LocalDate.parse(expiry).minusDays(median(a)).toString();}
}
