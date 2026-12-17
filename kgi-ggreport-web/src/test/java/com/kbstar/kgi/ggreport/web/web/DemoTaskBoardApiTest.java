package com.kbstar.kgi.ggreport.web.web;
import com.fasterxml.jackson.databind.*;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.DemoTaskBoardSettings;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
@RunWith(SpringRunner.class) @AppTest @Transactional
public class DemoTaskBoardApiTest {
 @Autowired private MockMvc mvc; @Autowired private JdbcTemplate jdbc; @Autowired private DemoTaskBoardSettings settings;
 private final String emp="3918264";
 @After public void reset(){settings.setEnabled(false);settings.setEmpNo("");}
 private void fixture(String suffix,String type,boolean task,boolean assigned){
  String inst="demo-inst-"+suffix,bid="demo-bid-"+suffix;
  jdbc.update("INSERT INTO INSTITUTIONS (INSTITUTION_ID,NAME_KO,TYPE,STAGE) VALUES (?,?,?,1)",inst,"시연 기관 "+suffix,type);
  jdbc.update("INSERT INTO BID_CASES (BID_CASE_ID,INSTITUTION_ID,CONFIRMED_DATE) VALUES (?,?,'2027-03-09')",bid,inst);
  jdbc.update("INSERT INTO BID_PREP (BID_CASE_ID,INSTITUTION_ID,STATE_CD,CONFIRMED_BY,CONFIRMED_AT,UPDATED_BY,UPDATED_AT) VALUES (?,?,'IN_PROGRESS',?,'2026-12-16T00:00:00+09:00',?,'2026-12-16T00:00:00+09:00')",bid,inst,emp,emp);
  if(task)jdbc.update("INSERT INTO TASKS (TASK_ID,BID_CASE_ID,TEAM,STATUS) VALUES (?,?,'영업','작성중')","demo-task-"+suffix,bid);
  if(assigned)jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID,EMP_NO,ACTIVE_YN,ASSIGNED_BY,ASSIGNED_AT) VALUES (?,?,1,?,'2026-12-16T00:00:00+09:00')",bid,emp,emp);
 }
 private JsonNode board(String who,String scope)throws Exception{
  org.springframework.test.web.servlet.MvcResult r=mvc.perform(get("/tasks/board").param("scope",scope).header("X-Emp-No",who)).andReturn();assertEquals(200,r.getResponse().getStatus());return new ObjectMapper().readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
 }
 private boolean has(JsonNode n,String suffix){for(JsonNode r:n.path("items"))if(("demo-bid-"+suffix).equals(r.path("bid_case_id").asText()))return true;return false;}
 @Test public void 지정계정_팀목록만_공공소관과_실제준비현황으로_줄인다()throws Exception{
  fixture("public","공공기관",true,true);fixture("education","교육청",true,true);fixture("enterprise","지방공기업",true,true);fixture("local","지자체",true,true);fixture("notmine","공공기관",true,false);fixture("taskless","공공기관",false,true);
  JsonNode mineBefore=board(emp,"mine"),otherBefore=board("5047192","team");int taskCount=jdbc.queryForObject("SELECT COUNT(*) FROM TASKS",Integer.class);
  settings.setEmpNo(emp);settings.setEnabled(true);
  JsonNode team=board(emp,"team"),mineAfter=board(emp,"mine");
  assertTrue(team.path("demo_scope").asBoolean());assertTrue(has(team,"public"));assertTrue(has(team,"education"));assertTrue(has(team,"enterprise"));assertFalse(has(team,"local"));assertFalse(has(team,"notmine"));assertFalse(has(team,"taskless"));
  assertEquals(mineBefore.path("items"),mineAfter.path("items"));assertEquals(mineBefore.path("counts").path("mine"),mineAfter.path("counts").path("mine"));assertEquals(team.path("counts").path("team"),mineAfter.path("counts").path("team"));assertEquals(otherBefore.path("items"),board("5047192","team").path("items"));assertEquals(taskCount,jdbc.queryForObject("SELECT COUNT(*) FROM TASKS",Integer.class).intValue());
 }
}
