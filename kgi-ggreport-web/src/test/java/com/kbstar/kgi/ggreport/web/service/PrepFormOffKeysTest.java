package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.dto.PrepFormIn;
import com.kbstar.kgi.ggreport.web.service.InstSummaryPrefill.Fact;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 12-14 요약 칸 빼기(off_keys) — 저장 입력 검사·낡음 판정 제외 단위 시험(DB·스프링 없음). */
public class PrepFormOffKeysTest {

    private static final ObjectMapper OM = new ObjectMapper();

    private static JsonNode json(String single) {
        try {
            return OM.readTree(single.replace('\'', '"'));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static PrepFormIn.Draft draftOff(String offJson) {
        PrepFormIn.Draft d = new PrepFormIn.Draft();
        d.setBaseVer(0);
        d.setOffKeys(offJson == null ? null : json(offJson));
        return d;
    }

    private static void expect(String offJson, int status, String code) {
        try {
            PrepFormService.buildDraft(PrepFormService.emptyContent(), draftOff(offJson));
            fail("거부돼야 한다: " + offJson);
        } catch (ApiException e) {
            assertEquals(status, e.getStatus());
            assertEquals(code, ((Map<?, ?>) e.getDetailObject()).get("code"));
        }
    }

    @Test
    public void off_keys는_칸_지도_순서로_중복_없이_저장_맵에_들어간다() {
        Map<String, Object> m = PrepFormService.buildDraft(PrepFormService.emptyContent(), draftOff("['staff','budget','staff']"));
        assertEquals(Arrays.asList("budget", "staff"), PrepFormService.offList(m));
    }

    @Test
    public void off_keys가_없거나_null이면_이전_판을_유지하고_빈_배열이면_모두_되넣는다() {
        Map<String, Object> prev = PrepFormService.buildDraft(PrepFormService.emptyContent(), draftOff("['biz']"));
        assertEquals(Collections.singletonList("biz"), PrepFormService.offList(PrepFormService.buildDraft(prev, draftOff(null))));
        assertEquals(Collections.singletonList("biz"), PrepFormService.offList(PrepFormService.buildDraft(prev, draftOff("null"))));
        Map<String, Object> cleared = PrepFormService.buildDraft(prev, draftOff("[]"));
        assertTrue(PrepFormService.offList(cleared).isEmpty());
        assertFalse(cleared.containsKey("off_keys"));
    }

    @Test
    public void 고정_칸은_OFF_FIXED_모르는_키는_UNKNOWN_KEY_모양이_틀리면_BAD_TYPE이다() {
        expect("['inst_name']", 400, "OFF_FIXED");
        expect("['bid_kind']", 400, "OFF_FIXED");
        expect("['head_name']", 400, "OFF_FIXED");
        expect("['head_title']", 400, "OFF_FIXED");
        expect("['overview']", 400, "OFF_FIXED");
        expect("['nope']", 400, "UNKNOWN_KEY");
        expect("'budget'", 400, "BAD_TYPE");
        expect("[1]", 400, "BAD_TYPE");
        expect("[null]", 400, "BAD_TYPE");
        expect("['budget',null]", 400, "BAD_TYPE");
    }

    @Test
    public void 뺀_사실_칸은_원본이_달라도_낡음과_누락_안내에서_빠진다() {
        JsonNode c = json("{'off_keys':['inst_type','current_bank'],'fields':{'inst_name':{'val':'가','src':{'ref':'INST:x'}},"
                + "'inst_type':{'val':'자치구','src':{'ref':'INST:x'}},'head_name':{'val':'나','src':{'ref':'HEAD_ITEM:5'}},"
                + "'current_bank':{'val':null,'src':null}}}");
        Map<String, Fact> now = new HashMap<String, Fact>();
        now.put("inst_name", new Fact("가", Collections.<String, Object>singletonMap("ref", "INST:x")));
        now.put("inst_type", new Fact("특별시", Collections.<String, Object>singletonMap("ref", "INST:x")));
        now.put("head_name", new Fact("나", Collections.<String, Object>singletonMap("ref", "HEAD_ITEM:5")));
        List<String> stale = PrepFormService.staleKeys(c, now);
        assertTrue(stale.toString(), stale.isEmpty());
        assertFalse(PrepFormService.missingSources(c, now).contains("current_bank"));
    }
}
