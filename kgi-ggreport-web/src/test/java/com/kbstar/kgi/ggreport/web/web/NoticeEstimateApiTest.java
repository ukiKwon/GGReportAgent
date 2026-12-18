package com.kbstar.kgi.ggreport.web.web;
import com.kbstar.kgi.ggreport.web.AppTest;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
@RunWith(SpringRunner.class) @AppTest
public class NoticeEstimateApiTest {
 @Autowired MockMvc mvc;@Autowired JdbcTemplate jdbc;
 @Test public void estimateGetIsAuthorizedReadOnlyNoStore() throws Exception {
  int before=jdbc.queryForObject("SELECT COUNT(*) FROM NOTICE_ESTIMATE_SNAPSHOT",Integer.class);
  assertEquals(401,mvc.perform(get("/notice-estimates")).andReturn().getResponse().getStatus());
  org.springframework.mock.web.MockHttpServletResponse response=mvc.perform(get("/notice-estimates").header("X-Emp-No","3918264")).andReturn().getResponse();
  assertEquals(200,response.getStatus());assertEquals("no-store",response.getHeader("Cache-Control"));
  assertEquals(before,(int)jdbc.queryForObject("SELECT COUNT(*) FROM NOTICE_ESTIMATE_SNAPSHOT",Integer.class));
 }
 @Test public void observationIngestRequiresAdmin() throws Exception {
  assertEquals(401,mvc.perform(post("/sysadmin/notice-observations").contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus());
  assertEquals(403,mvc.perform(post("/sysadmin/notice-observations").header("X-Emp-No","3918264").contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus());
 }
 private static final String FIXTURE="next206-api-fixture";
 private final com.fasterxml.jackson.databind.ObjectMapper json=new com.fasterxml.jackson.databind.ObjectMapper();
 private java.util.Set<String> snapshotKeys(){return new java.util.HashSet<>(jdbc.query("SELECT INSTITUTION_ID,ROUND_ANCHOR FROM NOTICE_ESTIMATE_SNAPSHOT",(rs,n)->rs.getString(1)+"|"+rs.getString(2)));}
 private void cleanup(java.util.Set<String> before){for(String key:snapshotKeys())if(!before.contains(key)){String[] pair=key.split("\\|",2);jdbc.update("DELETE FROM NOTICE_ESTIMATE_SNAPSHOT WHERE INSTITUTION_ID=? AND ROUND_ANCHOR=?",pair[0],pair[1]);}jdbc.update("DELETE FROM NOTICE_OBSERVATION WHERE INSTITUTION_ID=?",FIXTURE);jdbc.update("DELETE FROM INSTITUTIONS WHERE INSTITUTION_ID=?",FIXTURE);}
 private void fixture(String expiry){jdbc.update("INSERT INTO INSTITUTIONS(INSTITUTION_ID,NAME_KO,TYPE,TERM,LAST_BID,CONTRACT_EXPIRY,STAGE) VALUES(?,?,'COURT',4,'2022-07-01',?,1)",FIXTURE,FIXTURE,expiry);}
 private org.springframework.test.web.servlet.MvcResult ingest(String round,int lead)throws Exception{String expiry="one".equals(round)?"2021-12-31":"three".equals(round)?"2017-12-31":"2025-12-31";String posted=java.time.LocalDate.parse(expiry).minusDays(lead).toString();String body="{\"institution_id\":\""+FIXTURE+"\",\"actual_round\":\""+round+"\",\"institution_kind\":\"COURT\",\"cycle_years\":4,\"posted_at\":\""+posted+"\",\"expiring_end\":\""+expiry+"\",\"notice_type\":\"FIRST\",\"source_url\":\"https://example.org/notice\",\"bundle_id\":\"bundle\",\"review_status\":\"VERIFIED\",\"reviewed_by\":\"forged\",\"reviewed_at\":\"forged\",\"demo\":0}";return mvc.perform(post("/sysadmin/notice-observations").header("X-Emp-No","8203417").contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();}
 private com.fasterxml.jackson.databind.JsonNode item(String route,boolean refresh)throws Exception{org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req=refresh?post(route):get(route);org.springframework.mock.web.MockHttpServletResponse response=mvc.perform(req.header("X-Emp-No","3918264")).andReturn().getResponse();assertEquals(200,response.getStatus());for(com.fasterxml.jackson.databind.JsonNode n:json.readTree(response.getContentAsString()).path("items"))if(FIXTURE.equals(n.path("institution_id").asText()))return n;throw new AssertionError("fixture absent");}
 @Test public void realRefreshFreezesFirstAndLiveNextThenNewActualAnchorAdvances()throws Exception{
  java.util.Set<String> before=snapshotKeys();java.time.LocalDate today=java.time.LocalDate.parse(com.kbstar.kgi.ggreport.web.support.Times.todayKst());
  try{fixture(today.plusDays(100).toString());assertEquals(200,ingest("one",200).getResponse().getStatus());assertEquals(200,ingest("two",50).getResponse().getStatus());
   com.fasterxml.jackson.databind.JsonNode first=item("/notice-estimates/refresh",true);assertTrue(first.path("persisted").asBoolean());assertEquals(today.minusDays(25).toString(),first.path("first_date").asText());assertEquals(today.plusDays(50).toString(),first.path("next_date").asText());assertEquals(2,first.path("observation_count").asInt());
   jdbc.update("UPDATE INSTITUTIONS SET CONTRACT_EXPIRY=? WHERE INSTITUTION_ID=?",today.plusDays(110).toString(),FIXTURE);assertEquals(200,ingest("three",10).getResponse().getStatus());
   com.fasterxml.jackson.databind.JsonNode same=item("/notice-estimates/refresh",true);assertEquals(first.path("first_date"),same.path("first_date"));assertEquals(2,same.path("observation_count").asInt());assertEquals(today.plusDays(80).toString(),same.path("next_date").asText());assertEquals(3,same.path("next_observation_count").asInt());assertEquals(1,same.path("next_bundle_count").asInt());assertTrue(same.path("next_insufficient_reason").isNull());assertEquals(first.path("first_date"),item("/notice-estimates",false).path("first_date"));
   jdbc.update("UPDATE INSTITUTIONS SET LAST_BID=? WHERE INSTITUTION_ID=?",today.toString(),FIXTURE);com.fasterxml.jackson.databind.JsonNode next=item("/notice-estimates/refresh",true);assertEquals(today.toString(),next.path("round_anchor").asText());assertEquals(3,next.path("observation_count").asInt());assertEquals(today.plusDays(60).toString(),next.path("first_date").asText());
  }finally{cleanup(before);}
 }
 private void assertPeers(com.fasterxml.jackson.databind.JsonNode n,int size){com.fasterxml.jackson.databind.JsonNode peers=n.path("next_peers");assertTrue(peers.isArray());assertEquals(size,peers.size());assertEquals(n.path("next_observation_count").asInt(),peers.size());for(com.fasterxml.jackson.databind.JsonNode p:peers){java.util.Set<String> keys=new java.util.HashSet<>();p.fieldNames().forEachRemaining(keys::add);assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("institution_id","institution_name","posted_at")),keys);assertEquals(FIXTURE,p.path("institution_id").asText());assertEquals(FIXTURE,p.path("institution_name").asText());assertFalse(p.path("posted_at").asText().isEmpty());}assertFalse(n.toString().contains("8203417"));assertFalse(n.toString().contains("forged"));assertFalse(n.toString().contains("reviewed_by"));assertFalse(n.toString().contains("source_url"));}
 @Test public void nextPeersListsComparedObservationsWithNamesAndNoReviewerData()throws Exception{
  java.util.Set<String> before=snapshotKeys();java.time.LocalDate today=java.time.LocalDate.parse(com.kbstar.kgi.ggreport.web.support.Times.todayKst());
  try{fixture(today.plusDays(100).toString());assertEquals(200,ingest("one",200).getResponse().getStatus());assertEquals(200,ingest("two",50).getResponse().getStatus());
   com.fasterxml.jackson.databind.JsonNode two=item("/notice-estimates/refresh",true);assertEquals(2,two.path("observation_count").asInt());assertPeers(two,2);
   assertEquals(200,ingest("three",10).getResponse().getStatus());
   com.fasterxml.jackson.databind.JsonNode three=item("/notice-estimates",false);assertEquals(2,three.path("observation_count").asInt());assertEquals(3,three.path("next_observation_count").asInt());assertPeers(three,3);
  }finally{cleanup(before);}
 }
 @Test public void adminReviewedInsertUsesServerIdentityAndDuplicateIsImmutableConflict()throws Exception{
  java.util.Set<String> before=snapshotKeys();try{fixture("2027-12-31");assertEquals(200,ingest("one",100).getResponse().getStatus());assertEquals("8203417",jdbc.queryForObject("SELECT REVIEWED_BY FROM NOTICE_OBSERVATION WHERE INSTITUTION_ID=?",String.class,FIXTURE));assertNotEquals("forged",jdbc.queryForObject("SELECT REVIEWED_AT FROM NOTICE_OBSERVATION WHERE INSTITUTION_ID=?",String.class,FIXTURE));assertEquals(409,ingest("one",200).getResponse().getStatus());assertEquals(java.time.LocalDate.parse("2021-12-31").minusDays(100).toString(),jdbc.queryForObject("SELECT POSTED_AT FROM NOTICE_OBSERVATION WHERE INSTITUTION_ID=?",String.class,FIXTURE));}finally{cleanup(before);}
 }

}
