package com.kbstar.kgi.ggreport.web.web;

import com.kbstar.kgi.ggreport.web.AppTest;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@RunWith(SpringRunner.class) @AppTest @Transactional
public class InstitutionKindsApiTest {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Test public void 새_기관의_표준_밖_종류는_400이고_저장하지_않는다() throws Exception {
        mvc.perform(post("/institutions").header(Actor.HEADER, "3918264").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name_ko\":\"가상 종류 밖 기관\",\"type\":\"공기업\"}")).andExpect(status().isBadRequest());
        assertEquals(Integer.valueOf(0), jdbc.queryForObject("SELECT COUNT(*) FROM INSTITUTIONS WHERE NAME_KO=?", Integer.class, "가상 종류 밖 기관"));
    }
    @Test public void 잘못된_CSV_새_행은_앞_행도_저장하지_않는다() throws Exception {
        String csv = "기관명,기관구분\n가상 첫 기관,지자체\n가상 둘 기관,기타\n";
        mvc.perform(multipart("/institutions/import").file(new MockMultipartFile("file", "test.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)))
                .header(Actor.HEADER, "3918264")).andExpect(status().isBadRequest());
        assertEquals(Integer.valueOf(0), jdbc.queryForObject("SELECT COUNT(*) FROM INSTITUTIONS WHERE NAME_KO IN ('가상 첫 기관','가상 둘 기관')", Integer.class));
    }
    @Test public void 관리자의_유형_변경도_표준_밖이면_400이다() throws Exception {
        mvc.perform(put("/institutions/nowon").header(Actor.HEADER, "8203417").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"기타\"}")).andExpect(status().isBadRequest());
    }
    @Test public void 기존_별칭을_보내도_그대로면_다른_정보는_고칠_수_있다() throws Exception {
        jdbc.update("UPDATE INSTITUTIONS SET TYPE='대학병원' WHERE INSTITUTION_ID='nowon'");
        mvc.perform(put("/institutions/nowon").header(Actor.HEADER, "3918264").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"대학병원\",\"region_code\":\"11999\"}")).andExpect(status().isOk());
        assertEquals("대학병원", jdbc.queryForObject("SELECT TYPE FROM INSTITUTIONS WHERE INSTITUTION_ID='nowon'", String.class));
    }
    @Test public void 종류가_없는_기존_기관은_관리자만_채운다() throws Exception {
        jdbc.update("UPDATE INSTITUTIONS SET TYPE=NULL WHERE INSTITUTION_ID='nowon'");
        mvc.perform(put("/institutions/nowon").header(Actor.HEADER, "3918264").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"법원\"}")).andExpect(status().isForbidden());
        assertNull(jdbc.queryForObject("SELECT TYPE FROM INSTITUTIONS WHERE INSTITUTION_ID='nowon'", String.class));
        mvc.perform(put("/institutions/nowon").header(Actor.HEADER, "8203417").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"법원\"}")).andExpect(status().isOk());
        assertEquals("법원", jdbc.queryForObject("SELECT TYPE FROM INSTITUTIONS WHERE INSTITUTION_ID='nowon'", String.class));
    }
}
