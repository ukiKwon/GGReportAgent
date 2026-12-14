package com.kbstar.kgi.ggreport.web.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.kbstar.kgi.ggreport.web.AppTest;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.Assert.*;

/** 경력 기간 모름(period_unknown, 189) — 경력만, 시작·끝·현직과 함께 못 보내고, 수집 줄(IMPORT)로 남는다. 가상 값만. */
@RunWith(SpringRunner.class)
@AppTest
@Transactional
public class InstitutionHeadCareerPeriodUnknownApiTest extends HeadApiTestBase {

    private static String items() { return headPath(INST) + "/items"; }

    private static String career(long head, String value, String extra) {
        return "{\"head_id\":" + head + ",\"field_cd\":\"CAREER\",\"value\":\"" + value + "\"" + extra + ",\"source\":" + source() + "}";
    }

    private JsonNode careerOf(long itemId) throws Exception {
        for (JsonNode c : json(getAs(headPath(INST), L1)).path("head").path("career")) {
            if (c.path("item_id").asLong() == itemId) {
                return c;
            }
        }
        fail("career 에 없음: " + itemId);
        return null;
    }

    private int careerRows(long head) {
        return count("SELECT COUNT(*) FROM INST_HEAD_ITEM WHERE HEAD_ID=? AND FIELD_CD='CAREER'", head);
    }

    @Test
    public void 기간_모름이면_201이고_시작_끝_현직이_비고_origin이_IMPORT() throws Exception {
        long head = addHeadOk(INST, L1, "홍길동", "구청장");
        long id = addItemOk(INST, L1, career(head, "가람구의회 의원", ",\"period_unknown\":true"), 201);
        JsonNode c = careerOf(id);
        assertTrue(c.get("from").isNull());
        assertTrue(c.get("to").isNull());
        assertFalse(c.path("current").asBoolean());
        assertEquals("IMPORT", c.path("origin").asText());
        assertEquals("IMPORT", jdbc.queryForObject("SELECT ORIGIN_CD FROM INST_HEAD_ITEM WHERE ITEM_ID=?", String.class, id));
    }

    @Test
    public void 기간_모름에_시작이_있으면_400_INVALID_DATE_행이_안_생긴다() throws Exception {
        long head = addHeadOk(INST, L1, "홍길동", "구청장");
        int before = careerRows(head);
        MvcResult r = postJson(items(), L1, career(head, "가람구의회 의원", ",\"period_unknown\":true,\"from\":\"2018\""));
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("INVALID_DATE", code(json(r)));
        assertEquals(before, careerRows(head));
    }

    @Test
    public void 기간_모름에_현직이면_400_INVALID_DATE() throws Exception {
        long head = addHeadOk(INST, L1, "홍길동", "구청장");
        int before = careerRows(head);
        MvcResult r = postJson(items(), L1, career(head, "가람구의회 의원", ",\"period_unknown\":true,\"current\":true"));
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("INVALID_DATE", code(json(r)));
        assertEquals(before, careerRows(head));
    }

    @Test
    public void 기간_모름_없이_시작이_없으면_여전히_400_INVALID_DATE() throws Exception {
        long head = addHeadOk(INST, L1, "홍길동", "구청장");
        MvcResult r = postJson(items(), L1, career(head, "가람구의회 의원", ""));
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("INVALID_DATE", code(json(r)));
    }

    @Test
    public void 학력에_기간_모름이면_400_BAD_VALUE() throws Exception {
        long head = addHeadOk(INST, L1, "홍길동", "구청장");
        MvcResult r = postJson(items(), L1, "{\"head_id\":" + head + ",\"field_cd\":\"EDU\",\"value\":\"가람대학교 졸업\",\"period_unknown\":true,\"source\":" + source() + "}");
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertEquals("BAD_VALUE", code(json(r)));
        assertEquals(0, count("SELECT COUNT(*) FROM INST_HEAD_ITEM WHERE HEAD_ID=? AND FIELD_CD='EDU'", head));
    }

    @Test
    public void 기간_없는_줄과_있는_줄이_상세에_모두_나온다() throws Exception {
        long head = addHeadOk(INST, L1, "홍길동", "구청장");
        long a = addItemOk(INST, L1, career(head, "가람구의회 의원", ",\"period_unknown\":true"), 201);
        long b = addItemOk(INST, L1, career(head, "가람시 기획관", ",\"from\":\"2018\",\"to\":\"2020\""), 201);
        long c = addItemOk(INST, L1, career(head, "가람시 총무과장", ",\"from\":\"2015\""), 201);
        assertTrue(careerOf(a).get("from").isNull());
        assertEquals("2018", careerOf(b).path("from").asText());
        assertEquals("2015", careerOf(c).path("from").asText());
        assertEquals(3, careerRows(head));
    }

    @Test
    public void 오류_응답에_입력한_글자가_실리지_않는다() throws Exception {
        long head = addHeadOk(INST, L1, "홍길동", "구청장");
        MvcResult r = postJson(items(), L1, career(head, "가람구의회 특이문자열", ",\"period_unknown\":true,\"from\":\"2018\""));
        assertEquals(text(r), 400, r.getResponse().getStatus());
        assertFalse(text(r).contains("특이문자열"));
    }
}
