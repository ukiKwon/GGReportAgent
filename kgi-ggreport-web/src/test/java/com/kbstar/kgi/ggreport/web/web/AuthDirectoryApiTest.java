package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import com.kbstar.kgi.ggreport.web.config.LoginDirectorySettings;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 로그인 화면 사용자 목록 {@code GET /auth/directory} — 기본 꺼짐, 켜면 ACTIVE 만 정해진 6개 키로. */
@RunWith(SpringRunner.class)
@AppTest
public class AuthDirectoryApiTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private LoginDirectorySettings settings;
    @Autowired
    private SysUserMapper users;

    @After
    public void restore() {
        settings.setEnabled(false);
    }

    @Test
    public void 기본은_꺼져_404이고_본문에_사람_정보가_없다() throws Exception {
        settings.setEnabled(false);
        MvcResult r = mockMvc.perform(get("/auth/directory")).andExpect(status().isNotFound()).andReturn();
        String body = r.getResponse().getContentAsString();
        assertFalse(body.contains("emp_no"));
        assertFalse(body.contains("items"));
    }

    @Test
    public void 켜면_ACTIVE만_정해진_키로_내고_캐시하지_않는다() throws Exception {
        settings.setEnabled(true);
        MvcResult r = mockMvc.perform(get("/auth/directory"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
        JsonNode items = new ObjectMapper().readTree(r.getResponse().getContentAsString()).get("items");
        assertTrue(items.isArray() && items.size() > 0);
        Set<String> want = new HashSet<String>(Arrays.asList(
                "emp_no", "name", "role", "position_title", "org_unit_cd", "org_label"));
        for (JsonNode it : items) {
            Set<String> keys = new HashSet<String>();
            Iterator<String> f = it.fieldNames();
            while (f.hasNext()) {
                keys.add(f.next());
            }
            assertEquals(want, keys);
        }
        int active = 0;
        for (SysUser u : users.selectAll()) {
            if ("ACTIVE".equals(u.getStatus())) {
                active++;
            }
        }
        assertEquals(Math.min(active, 2000), items.size());
    }

    @Test
    public void 내부망_신호면_켜도_강제로_꺼진다() {
        assertTrue(forced(true, "jdbc:oracle:thin:@//db:1521/x", ""));
        assertTrue(forced(true, "jdbc:mysql://localhost/x", "java:/comp/env/jdbc/x"));
    }

    @Test
    public void MySQL이면_켠_채로_유지된다() {
        LoginDirectorySettings s = make(true, "jdbc:mysql://localhost:3306/x", "");
        assertTrue(s.isEnabled());
    }

    private boolean forced(boolean on, String url, String jndi) {
        return !make(on, url, jndi).isEnabled();
    }

    private LoginDirectorySettings make(boolean on, String url, String jndi) {
        LoginDirectorySettings s = new LoginDirectorySettings();
        ReflectionTestUtils.setField(s, "enabled", on);
        ReflectionTestUtils.setField(s, "datasourceUrl", url);
        ReflectionTestUtils.setField(s, "jndiName", jndi);
        ReflectionTestUtils.invokeMethod(s, "check");
        return s;
    }
}
