package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.*;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.support.TestGoals;
import org.junit.*;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.*;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import javax.sql.DataSource;
import java.sql.Connection;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** 진행 중인 목표 건을 시작점으로 실제 API로 배정·파일·결재·제출 이력을 만든다. DB 직접 TASKS/결재 상태 생성 없음. */
@RunWith(SpringRunner.class) @AppTest @Transactional
public class DemoHistoryWorkflowApiTest {
 @Autowired private com.kbstar.kgi.ggreport.web.config.AppProperties props;
 @Autowired private MockMvc mvc; @Autowired private JdbcTemplate jdbc; @Autowired private DataSource ds;
 private final ObjectMapper json=new ObjectMapper();
 private String bid; private static final String SALES="3918264",LEAD="5047192",HEAD="2674805",IT="4482971",ITLEAD="6295038";
 private JsonNode call(MockHttpServletRequestBuilder b,String emp,String body,int expected)throws Exception{
  if(body!=null)b.contentType(MediaType.APPLICATION_JSON).content(body);
  MvcResult r=mvc.perform(b.header("X-Emp-No",emp).header("X-User-Id","demo-test")).andReturn();
  String text=r.getResponse().getContentAsString(StandardCharsets.UTF_8);assertEquals(text,expected,r.getResponse().getStatus());return text.isEmpty()?json.nullNode():json.readTree(text);
 }
 @After public void cleanupFiles()throws Exception{
  if(bid==null)return;
  String name=jdbc.queryForObject("SELECT NAME_KO FROM INSTITUTIONS WHERE INSTITUTION_ID='nowon'",String.class);
  for(String id:jdbc.queryForList("SELECT TASK_ID FROM TASKS WHERE BID_CASE_ID=?",String.class,bid)) {
   Path folder=com.kbstar.kgi.ggreport.web.support.TaskFiles.taskDir(props.getOutputRoot(),name,id).toPath();
   if(Files.exists(folder))try(java.util.stream.Stream<Path> paths=Files.walk(folder)){for(Path p:(Iterable<Path>)paths.sorted(java.util.Comparator.reverseOrder())::iterator)Files.deleteIfExists(p);}
  }
  Path root=Paths.get(props.getPrepAttachDir()).toAbsolutePath().normalize();
  for(String key:jdbc.queryForList("SELECT STORE_KEY FROM BID_PREP_ATTACH WHERE BID_CASE_ID=?",String.class,bid)){Path file=root.resolve(key).normalize();if(root.equals(file.getParent()))Files.deleteIfExists(file);}
 }
 @Before public void ongoing()throws Exception{
  TestGoals.seedThisYear(jdbc,"nowon");Connection c=DataSourceUtils.getConnection(ds);
  try{ScriptUtils.executeSqlScript(c,new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"),StandardCharsets.UTF_8));}finally{DataSourceUtils.releaseConnection(c,ds);}
  jdbc.update("UPDATE COMMON_CODE SET ENABLED=1 WHERE CODE_GROUP='ORG_MODE' AND CODE='ENFORCE'");
  bid=call(post("/preps"),SALES,"{\"institution_id\":\"nowon\"}",201).path("bid_case_id").asText();
  jdbc.update("UPDATE BID_PREP SET STATE_CD='IN_PROGRESS' WHERE BID_CASE_ID=?",bid);
  jdbc.update("INSERT INTO BID_ASSIGN_CASE (BID_CASE_ID,GROUP_VER,CREATED_BY,CREATED_AT,UPDATED_BY,UPDATED_AT) VALUES (?,1,?,'2026-12-17T00:00:00+09:00',?,'2026-12-17T00:00:00+09:00')",bid,SALES,SALES);
  jdbc.update("INSERT INTO BID_ASSIGNMENT (BID_CASE_ID,EMP_NO,ACTIVE_YN,ASSIGNED_BY,ASSIGNED_AT) VALUES (?,?,1,?,'2026-12-17T00:00:00+09:00')",bid,SALES,SALES);
 }
 private void uploadTask(String id,String emp,String sample)throws Exception{
  byte[] bytes=Files.readAllBytes(Paths.get("../docs/samples/senario/"+sample));assertTrue(bytes.length>100);
  call(multipart("/tasks/"+id+"/files").file(new MockMultipartFile("file","demo-workflow.pdf","application/pdf",bytes)),emp,null,201);
 }
 private String prep(){return "/bidcases/"+bid+"/prep";}
 private void decide(long req,String emp)throws Exception{call(post("/approval-requests/"+req+"/decide"),emp,"{\"decision\":\"APPROVE\",\"comment\":\"시연 자료 검토\"}",200);}
 @Test public void 실제배정부터_파일최종결재와_기관제출일까지_API로_이어진다()throws Exception{
  assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM TASKS WHERE BID_CASE_ID=?",Integer.class,bid).intValue());
  long req=call(post("/bidcases/"+bid+"/proposal-assignees/requests"),SALES,"{\"emp_no\":\""+IT+"\"}",201).path("req_id").asLong();decide(req,ITLEAD);
  String sales=jdbc.queryForObject("SELECT TASK_ID FROM TASKS WHERE BID_CASE_ID=? AND TEAM='영업'",String.class,bid),it=jdbc.queryForObject("SELECT TASK_ID FROM TASKS WHERE BID_CASE_ID=? AND TEAM='전산'",String.class,bid);
  uploadTask(it,IT,"09_작업함_전산_제안서자료/전산파트_제안서자료.pdf");
  call(post("/tasks/"+it+"/submit"),IT,"{}",200);call(post("/tasks/"+it+"/approve"),ITLEAD,"{\"approved\":true}",200);
  uploadTask(sales,SALES,"08_작업함_영업_제안서자료/영업파트_제안서자료.pdf");
  call(post("/tasks/"+sales+"/submit"),SALES,"{}",200);call(post("/tasks/"+sales+"/approve"),LEAD,"{\"approved\":true}",200);call(post("/tasks/"+sales+"/approve"),HEAD,"{\"approved\":true}",200);
  assertEquals("최종완료",jdbc.queryForObject("SELECT STATUS FROM TASKS WHERE TASK_ID=?",String.class,sales));
  for(String step:new String[]{"PROPOSAL","FINAL_SUBMIT_DUE"})call(put(prep()+"/plan-dates/"+step),SALES,"{\"plan_date\":\""+LocalDate.parse(com.kbstar.kgi.ggreport.web.support.Times.todayKst()).plusDays(10)+"\",\"base_rev\":0}",200);
  JsonNode docs=call(post(prep()+"/submit-docs/items"),SALES,"{\"lines\":\"시연 제출서류\",\"kind_cd\":\"REQ\"}",201);
  long item=jdbc.queryForObject("SELECT ITEM_ID FROM BID_PREP_DOC_ITEM WHERE BID_CASE_ID=?",Long.class,bid);
  call(put(prep()+"/submit-docs/items/"+item+"/check"),SALES,"{\"base_rev\":1,\"checked\":true}",200);
  byte[] sample=Files.readAllBytes(Paths.get("../docs/samples/senario/07_제안서품의/제안서_품의서.docx"));
  call(multipart(prep()+"/attachments").file(new MockMultipartFile("file","demo-proposal.docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document",sample)).param("task_cd","PROP_APPR"),SALES,null,201);
  req=call(post(prep()+"/proposal-submit").header("X-Screen-Id","prep_detail").header("X-Button-Id","proposal_submit"),SALES,"{}",201).path("req_id").asLong();decide(req,LEAD);
  call(put(prep()+"/proposal-submit/submitted-on").header("X-Screen-Id","prep_detail").header("X-Button-Id","submitted_on_set"),SALES,"{\"submitted_on\":\""+LocalDate.parse(com.kbstar.kgi.ggreport.web.support.Times.todayKst())+"\",\"base_rev\":0}",200);
  JsonNode history=call(get(prep()+"/history"),SALES,null,200);
  assertTrue(history.toString(),history.toString().contains("SUBMIT_DATE_SET"));
  call(post(prep()+"/cancel"),LEAD,"{\"reason\":\"시연 제안 철회 종료\",\"stop_kind\":\"SUBMIT_END\",\"end_reason_cd\":\"WITHDRAW\"}",200);
  JsonNode archived=call(get("/case-history/work/"+bid),SALES,null,200);
  assertTrue(archived.toString(),archived.toString().contains(bid));
  assertTrue(archived.toString(),archived.toString().contains("demo-workflow.pdf"));
 }
}
