package com.kbstar.kgi.ggreport.web.service;
import com.kbstar.kgi.ggreport.web.domain.*;
import com.kbstar.kgi.ggreport.web.mapper.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class NoticeEstimateServiceTest {
 InstitutionMapper institutions=mock(InstitutionMapper.class);NoticeEstimateMapper mapper=mock(NoticeEstimateMapper.class);NoticeEstimateWriter writer=mock(NoticeEstimateWriter.class);TermCycleService terms=mock(TermCycleService.class);
 NoticeEstimateService service(){when(terms.bulk()).thenReturn(new TermCycleService.Bulk());when(mapper.selectObservations()).thenReturn(Collections.emptyList());return new NoticeEstimateService(institutions,mapper,writer,terms);}
 Institution inst(){Institution i=new Institution();i.setInstitutionId("self");i.setType("COURT");return i;}
 @Test void noContextDoesNotFreezeNullAndLaterContextCanInitialize(){Institution i=inst();when(institutions.selectAll()).thenReturn(Arrays.asList(i));when(mapper.selectEstimates()).thenReturn(Collections.emptyList());NoticeEstimateService s=service();assertTrue(s.bulk(true).isEmpty());verify(writer,never()).insert(any());i.setContractExpiry("2027-12-31");NoticeEstimate e=s.bulk(true).get("self");assertEquals("2027-06-30",e.getFirstDate());verify(writer).insert(e);}
 @Test void getIsReadOnlyAndReportsRefreshRequired(){Institution i=inst();i.setContractExpiry("2027-12-31");when(institutions.selectAll()).thenReturn(Arrays.asList(i));when(mapper.selectEstimates()).thenReturn(Collections.emptyList());Map<String,Object> summary=service().summary(false);Map<?,?> item=(Map<?,?>)((List<?>)summary.get("items")).get(0);assertEquals(false,item.get("persisted"));assertNull(item.get("first_date"));assertEquals("REFRESH_REQUIRED",item.get("insufficient_reason"));verifyNoInteractions(writer);}
 @Test void duplicateRaceReturnsCommittedWinner(){Institution i=inst();i.setContractExpiry("2027-12-31");when(institutions.selectAll()).thenReturn(Arrays.asList(i));NoticeEstimate winner=new NoticeEstimate();winner.setInstitutionId("self");winner.setRoundAnchor("0000-00-00");winner.setFirstDate("2027-01-01");when(mapper.selectEstimates()).thenReturn(Collections.emptyList(),Arrays.asList(winner));doThrow(new DuplicateKeyException("race")).when(writer).insert(any());assertSame(winner,service().bulk(true).get("self"));}
 @Test void reviewedIngestUsesServerActorAndRejectsUnreviewedOrUnsafeSource(){Institution i=inst();when(institutions.selectById("self")).thenReturn(i);NoticeObservation o=new NoticeEstimateRulesTest().obs("self","one",100);o.setReviewedBy("forged");NoticeEstimateService s=service();s.observe(o,"real-admin");assertEquals("real-admin",o.getReviewedBy());verify(mapper).insertObservation(o);o.setReviewStatus("UNVERIFIED");assertThrows(com.kbstar.kgi.ggreport.web.web.ApiException.class,()->s.observe(o,"real-admin"));o.setReviewStatus("VERIFIED");o.setSourceUrl("https://user@example.org/doc");assertThrows(com.kbstar.kgi.ggreport.web.web.ApiException.class,()->s.observe(o,"real-admin"));}

}
