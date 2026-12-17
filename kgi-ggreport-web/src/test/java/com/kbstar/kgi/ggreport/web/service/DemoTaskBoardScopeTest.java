package com.kbstar.kgi.ggreport.web.service;
import com.kbstar.kgi.ggreport.web.config.DemoTaskBoardSettings;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.dto.TaskBoardFacts;
import org.junit.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.junit.Assert.*;
public class DemoTaskBoardScopeTest {
 private DemoTaskBoardSettings settings;private PrepBoardService prep;private DemoTaskBoardScope scope;private SysUser me;
 @Before public void setup(){settings=new DemoTaskBoardSettings();settings.setEnabled(true);settings.setEmpNo("1655734");prep=mock(PrepBoardService.class);scope=new DemoTaskBoardScope(settings,prep);me=new SysUser();me.setEmpNo("1655734");me.setRole("영업팀");me.setStatus("ACTIVE");}
 private TaskBoardFacts.Row row(String bid,String type){TaskBoardFacts.Row r=new TaskBoardFacts.Row();r.setBidCaseId(bid);r.setInstitutionId("inst-"+bid);r.setInstitutionType(type);return r;}
 private Map<String,String> prepRow(String bid){Map<String,String> r=new HashMap<>();r.put("bid_case_id",bid);r.put("institution_id","inst-"+bid);return r;}
 @Test public void 기존_보이는_행과_준비현황_내건과_공공소관을_교집합한다(){
  when(prep.list(me,false,"mine")).thenReturn(Collections.singletonMap("rows",Arrays.asList(prepRow("a"),prepRow("b"),prepRow("c"),prepRow("d"),prepRow("missing-task"))));
  List<TaskBoardFacts.Row> visible=Arrays.asList(row("a","공공기관"),row("b","교육청"),row("c","지방공기업"),row("d","지자체"),row("unassigned","공공기관"));
  List<TaskBoardFacts.Row> result=scope.filter(me,visible);assertEquals(3,result.size());assertEquals("a",result.get(0).getBidCaseId());assertEquals(5,visible.size());
 }
 @Test public void 다른계정과_꺼짐과_읽기전용은_원본그대로다(){
  List<TaskBoardFacts.Row> rows=Collections.singletonList(row("a","지자체"));me.setEmpNo("3918264");assertSame(rows,scope.filter(me,rows));me.setEmpNo("1655734");me.setRole("영업부장");assertSame(rows,scope.filter(me,rows));me.setRole("영업팀");settings.setEnabled(false);assertSame(rows,scope.filter(me,rows));verifyNoInteractions(prep);
 }
 @Test public void 건번호가_같아도_기관이_다르거나_기관이_없으면_제외한다(){
  Map<String,String> wrong=prepRow("a");wrong.put("institution_id","different");
  Map<String,String> missing=prepRow("b");missing.remove("institution_id");
  when(prep.list(me,false,"mine")).thenReturn(Collections.singletonMap("rows",Arrays.asList(wrong,missing)));
  assertTrue(scope.filter(me,Arrays.asList(row("a","공공기관"),row("b","공공기관"))).isEmpty());
 }
 @Test public void 준비현황_없는_행은_추가하지_않는다(){when(prep.list(me,false,"mine")).thenReturn(Collections.singletonMap("rows",Collections.emptyList()));assertTrue(scope.filter(me,Collections.singletonList(row("a","공공기관"))).isEmpty());}
}
