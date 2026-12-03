package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.AppTest;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 조직 개편 U3 — 관리자의 소속·열람 부서 저장(PUT /sysadmin/users/{emp}/org), 조직표 조회(GET /sysadmin/org-units),
 * 자기 소속(GET /me/org), 역할 변경 때 열람 부서 정리(L3), 형식 검사(L2), 이력(L1).
 * 준비: 가상 계정 시드 db-local/oracle/L01_org_users.sql 을 시험 트랜잭션 안에서 돌린다(롤백됨).
 * ⚠️ X-Emp-No 는 자기신고다 — 업무 규칙을 고정하는 시험이지 사칭 방지가 아니다.
 */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class OrgAdminApiTest {

    private static final String ADMIN = "8203417";
    private static final String EXEC = "1473958";     // 본부장(열람 부서 기관영업부 + 기관IT개발부)
    private static final String CEO = "1290574";
    private static final String HEAD_A = "2674805";   // 기관영업부 부장
    private static final String MEMBER_A = "3918264"; // 영업팀, 지자체팀(영업)

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    private final ObjectMapper om = new ObjectMapper();

    @Before
    public void 준비_시드() throws Exception {
        Connection c = DataSourceUtils.getConnection(dataSource);
        try {
            ScriptUtils.executeSqlScript(c, new EncodedResource(new ClassPathResource("db-local/oracle/L01_org_users.sql"), StandardCharsets.UTF_8));
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
        flushCache();
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    /** JdbcTemplate 으로 바꾼 뒤 MyBatis 1차 캐시를 비운다(MyBatis 쓰기 한 번). */
    private void flushCache() throws Exception {
        mockMvc.perform(post("/bidcases").contentType(MediaType.APPLICATION_JSON)
                .content("{\"institution_id\":\"dobong\"}").header("X-User-Id", "dave")).andReturn();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return om.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private MvcResult putOrg(String target, String actor, String body) throws Exception {
        return mockMvc.perform(put("/sysadmin/users/" + target + "/org").contentType(MediaType.APPLICATION_JSON)
                .content(body).header("X-Emp-No", actor)).andReturn();
    }

    private int logCount(String target, String item) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM PERM_CHANGE_LOG WHERE TARGET_EMP_NO=? AND ITEM=?", Integer.class, target, item).intValue();
    }

    private List<String> scopes(String emp) {
        return jdbc.queryForList("SELECT UNIT_CD FROM USER_ORG_SCOPE WHERE EMP_NO=? ORDER BY UNIT_CD", String.class, emp);
    }

    private String orgOf(String emp) {
        return jdbc.queryForObject("SELECT ORG_UNIT_CD FROM USERS WHERE EMP_NO=?", String.class, emp);
    }

    private void assert400(MvcResult r) throws Exception {
        assertEquals(r.getResponse().getContentAsString(), 400, r.getResponse().getStatus());
    }

    // ── 조직표 조회 ─────────────────────────────────────────────────

    @Test
    public void 조직표는_관리자만_보고_단위와_스위치_상태를_싣는다() throws Exception {
        MvcResult r = mockMvc.perform(get("/sysadmin/org-units").header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(200, r.getResponse().getStatus());
        JsonNode body = json(r);
        boolean sales = false, team = false;
        for (JsonNode u : body.path("units")) {
            sales |= "D_INST_SALES".equals(u.path("unit_cd").asText()) && "기관영업부".equals(u.path("label").asText());
            team |= "T_SALES_LOCAL".equals(u.path("unit_cd").asText()) && "기관영업부 지자체팀".equals(u.path("label").asText());
        }
        assertTrue(sales && team);
        assertEquals("OFF", body.path("mode").asText());
        assertEquals(false, body.path("enforce").asBoolean());
        assertEquals(403, mockMvc.perform(get("/sysadmin/org-units").header("X-Emp-No", MEMBER_A)).andReturn().getResponse().getStatus());
        assertEquals(401, mockMvc.perform(get("/sysadmin/org-units")).andReturn().getResponse().getStatus());
    }

    // ── 소속 저장 ───────────────────────────────────────────────────

    @Test
    public void 소속을_바꾸면_응답에_새_소속이_있고_이력이_남는다() throws Exception {
        MvcResult r = putOrg(MEMBER_A, ADMIN, "{\"org_unit_cd\":\"T_SALES_PUBLIC\"}");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        JsonNode user = json(r).path("user");
        assertEquals("T_SALES_PUBLIC", user.path("org_unit_cd").asText());
        assertEquals("기관영업부 공공기관팀", user.path("org_label").asText());
        assertEquals(0, json(r).path("warnings").size());
        assertEquals("T_SALES_PUBLIC", orgOf(MEMBER_A));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM PERM_CHANGE_LOG WHERE TARGET_EMP_NO=? AND ITEM='user:ORG_UNIT' AND BEFORE_VALUE='T_SALES_LOCAL' AND AFTER_VALUE='T_SALES_PUBLIC' AND ACTOR_EMP_NO=?",
                Integer.class, MEMBER_A, ADMIN).intValue());
        // 같은 값을 다시 저장하면 이력이 늘지 않는다
        assertEquals(200, putOrg(MEMBER_A, ADMIN, "{\"org_unit_cd\":\"T_SALES_PUBLIC\"}").getResponse().getStatus());
        assertEquals(1, logCount(MEMBER_A, "user:ORG_UNIT"));
    }

    @Test
    public void 소속을_비울_수_있다() throws Exception {
        MvcResult r = putOrg(MEMBER_A, ADMIN, "{\"org_unit_cd\":null}");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(null, orgOf(MEMBER_A));
        assertEquals("ORG_ROLE_MISMATCH", json(r).path("user").path("org_warning").asText());   // 영업팀 역할인데 소속 없음
        assertEquals(1, json(r).path("warnings").size());
    }

    @Test
    public void 관리자가_아니면_403_본인_소속은_400_없는_사용자는_404() throws Exception {
        assertEquals(403, putOrg(HEAD_A, MEMBER_A, "{\"org_unit_cd\":\"D_INST_SALES\"}").getResponse().getStatus());
        assertEquals("T_SALES_LOCAL", orgOf(MEMBER_A));
        assert400(putOrg(ADMIN, ADMIN, "{\"org_unit_cd\":\"T_SALES_LOCAL\"}"));
        assertEquals(404, putOrg("1111111", ADMIN, "{\"org_unit_cd\":\"T_SALES_LOCAL\"}").getResponse().getStatus());
        assertEquals(404, putOrg("abc", ADMIN, "{\"org_unit_cd\":\"T_SALES_LOCAL\"}").getResponse().getStatus());
    }

    @Test
    public void 코드_형식이_틀리거나_없는_코드면_400_DB_값은_그대로() throws Exception {
        for (String bad : new String[]{"t_sales_local", "T_SALES_LOCAL'; DROP TABLE USERS; --", "T SALES", "X1", "NO_SUCH_UNIT",
                "ABCDEFGHIJKLMNOPQRSTUVWXYZABCDE"}) {
            assert400(putOrg(MEMBER_A, ADMIN, "{\"org_unit_cd\":\"" + bad + "\"}"));
        }
        assertEquals("T_SALES_LOCAL", orgOf(MEMBER_A));
        assertEquals(0, logCount(MEMBER_A, "user:ORG_UNIT"));
    }

    @Test
    public void 역할과_맞지_않는_단위는_400() throws Exception {
        assert400(putOrg(MEMBER_A, ADMIN, "{\"org_unit_cd\":\"D_INST_SALES\"}"));   // 영업팀 = 영업 TEAM 만
        assert400(putOrg(MEMBER_A, ADMIN, "{\"org_unit_cd\":\"T_IT_LOCAL\"}"));     // IT 팀은 영업 역할에 안 맞음
        assert400(putOrg(MEMBER_A, ADMIN, "{\"org_unit_cd\":\"GRP_INST\"}"));
        assert400(putOrg(HEAD_A, ADMIN, "{\"org_unit_cd\":\"T_SALES_LOCAL\"}"));    // 영업부장 = 영업 DEPT
        assert400(putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"D_INST_SALES\"}"));       // 임원 = GROUP
        assert400(putOrg(CEO, ADMIN, "{\"org_unit_cd\":\"T_SALES_LOCAL\"}"));
        assertEquals(200, putOrg(HEAD_A, ADMIN, "{\"org_unit_cd\":\"D_INST_BIZ\"}").getResponse().getStatus());
    }

    // ── 열람 부서 ───────────────────────────────────────────────────

    @Test
    public void 본부장의_열람_부서를_바꾸면_부서마다_추가_삭제_이력이_남는다() throws Exception {
        assertEquals(java.util.Arrays.asList("D_INST_IT", "D_INST_SALES"), scopes(EXEC));
        MvcResult r = putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"GRP_INST\",\"scope_unit_cds\":[\"D_INST_SALES\",\"D_INST_BIZ\",\"D_INST_BIZ\"]}");
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(java.util.Arrays.asList("D_INST_BIZ", "D_INST_SALES"), scopes(EXEC));
        JsonNode scope = json(r).path("user").path("org_scope");
        assertEquals(2, scope.size());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM PERM_CHANGE_LOG WHERE TARGET_EMP_NO=? AND ITEM='user:ORG_SCOPE_ADD' AND AFTER_VALUE='D_INST_BIZ' AND BEFORE_VALUE IS NULL", Integer.class, EXEC).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM PERM_CHANGE_LOG WHERE TARGET_EMP_NO=? AND ITEM='user:ORG_SCOPE_DEL' AND BEFORE_VALUE='D_INST_IT' AND AFTER_VALUE IS NULL", Integer.class, EXEC).intValue());
        assertEquals(0, logCount(EXEC, "user:ORG_UNIT"));   // 소속은 그대로
        // 키를 생략하면 열람 부서는 그대로
        assertEquals(200, putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"GRP_INST\"}").getResponse().getStatus());
        assertEquals(java.util.Arrays.asList("D_INST_BIZ", "D_INST_SALES"), scopes(EXEC));
        // 빈 목록이면 모두 지우고 경고가 붙는다
        MvcResult empty = putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"GRP_INST\",\"scope_unit_cds\":[]}");
        assertEquals(200, empty.getResponse().getStatus());
        assertEquals(0, scopes(EXEC).size());
        assertEquals("EXEC_SCOPE_EMPTY", json(empty).path("user").path("org_warning").asText());
    }

    @Test
    public void 열람_부서는_본부장에게만_사용_중_DEPT_최대_10개() throws Exception {
        assert400(putOrg(HEAD_A, ADMIN, "{\"org_unit_cd\":\"D_INST_SALES\",\"scope_unit_cds\":[\"D_INST_BIZ\"]}"));   // 부장
        assert400(putOrg(CEO, ADMIN, "{\"org_unit_cd\":\"GRP_INST\",\"scope_unit_cds\":[\"D_INST_BIZ\"]}"));          // 대표는 행 없이 전부
        assert400(putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"GRP_INST\",\"scope_unit_cds\":[\"T_SALES_LOCAL\"]}"));      // TEAM 단위
        assert400(putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"GRP_INST\",\"scope_unit_cds\":[\"GRP_INST\"]}"));
        assert400(putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"GRP_INST\",\"scope_unit_cds\":[\"d_inst_biz\"]}"));         // 형식
        assert400(putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"GRP_INST\",\"scope_unit_cds\":[\"NO_SUCH_DEPT\"]}"));
        assert400(putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"GRP_INST\",\"scope_unit_cds\":[null]}"));
        List<String> many = new ArrayList<String>();
        for (int i = 0; i < 11; i++) {
            many.add("\"D_INST_SALES\"");
        }
        assert400(putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"GRP_INST\",\"scope_unit_cds\":[" + String.join(",", many) + "]}"));
        assertEquals(java.util.Arrays.asList("D_INST_IT", "D_INST_SALES"), scopes(EXEC));   // 어느 것도 반영되지 않았다
        assertEquals(0, logCount(EXEC, "user:ORG_SCOPE_ADD") + logCount(EXEC, "user:ORG_SCOPE_DEL"));
    }

    @Test
    public void 폐기된_부서는_열람_부서로_지정할_수_없다() throws Exception {
        jdbc.update("UPDATE ORG_UNIT SET ENABLED = 0 WHERE UNIT_CD = 'D_INST_BIZ'");
        flushCache();
        assert400(putOrg(EXEC, ADMIN, "{\"org_unit_cd\":\"GRP_INST\",\"scope_unit_cds\":[\"D_INST_BIZ\"]}"));
    }

    // ── 역할 변경(L3) ───────────────────────────────────────────────

    @Test
    public void 역할이_임원에서_바뀌면_열람_부서가_지워지고_부서마다_이력이_남는다() throws Exception {
        String name = jdbc.queryForObject("SELECT NAME FROM USERS WHERE EMP_NO=?", String.class, EXEC);
        MvcResult r = mockMvc.perform(put("/sysadmin/users/" + EXEC).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"role\":\"영업팀\",\"position_title\":\"\",\"approval_grade\":\"NONE\"}")
                .header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(0, scopes(EXEC).size());
        assertEquals(2, logCount(EXEC, "user:ORG_SCOPE_DEL"));
        // 소속(GRP_INST)과 새 역할(영업팀)은 어긋난다 — 사용자 목록의 org_warning 으로 드러난다
        JsonNode users = json(mockMvc.perform(get("/sysadmin/users").header("X-Emp-No", ADMIN)).andReturn()).path("users");
        for (JsonNode u : users) {
            if (EXEC.equals(u.path("emp_no").asText())) {
                assertEquals("ORG_ROLE_MISMATCH", u.path("org_warning").asText());
                assertEquals(0, u.path("org_scope").size());
            }
        }
    }

    @Test
    public void 본부장이_그대로면_열람_부서는_유지된다() throws Exception {
        String name = jdbc.queryForObject("SELECT NAME FROM USERS WHERE EMP_NO=?", String.class, EXEC);
        MvcResult r = mockMvc.perform(put("/sysadmin/users/" + EXEC).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"role\":\"임원\",\"position_title\":\"본부장\",\"approval_grade\":\"DEPT_HEAD\"}")
                .header("X-Emp-No", ADMIN)).andReturn();
        assertEquals(r.getResponse().getContentAsString(), 200, r.getResponse().getStatus());
        assertEquals(2, scopes(EXEC).size());
        assertEquals(0, logCount(EXEC, "user:ORG_SCOPE_DEL"));
    }

    // ── 내 소속 ─────────────────────────────────────────────────────

    @Test
    public void me_org_는_자기_것만_대표는_그룹_이름과_함께() throws Exception {
        JsonNode ceo = json(mockMvc.perform(get("/me/org").header("X-Emp-No", CEO)).andReturn());
        assertEquals(CEO, ceo.path("emp_no").asText());
        assertEquals("GRP_INST", ceo.path("org_unit_cd").asText());
        assertEquals("기관영업그룹", ceo.path("org_label").asText());
        assertEquals("기관영업그룹 김대표", ceo.path("display_name").asText());
        JsonNode m = json(mockMvc.perform(get("/me/org").header("X-Emp-No", MEMBER_A)).andReturn());
        assertEquals("기관영업부 지자체팀", m.path("org_label").asText());
        assertEquals(401, mockMvc.perform(get("/me/org")).andReturn().getResponse().getStatus());
        assertEquals(403, mockMvc.perform(get("/me/org").header("X-Emp-No", "1111111")).andReturn().getResponse().getStatus());
    }
}
