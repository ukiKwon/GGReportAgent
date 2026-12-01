package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 화면 pt.stepState 와 서버 PrepSteps.states 가 같은 규칙인지 공용 사례(prep-step-parity.json)로 고정한다(NEXT 129 ①).
 * 이 파일의 화면 쪽 짝(frontend/test)은 프런트 담당이 같은 json 으로 붙인다 — 사례를 바꾸면 양쪽을 같이 돌린다.
 */
public class PrepStepsParityTest {

    @Test
    public void 공용_사례가_서버_규칙과_같다() throws Exception {
        JsonNode cases;
        try (InputStream in = getClass().getResourceAsStream("/prep-step-parity.json")) {
            assertTrue("prep-step-parity.json 이 없다", in != null);
            cases = new ObjectMapper().readTree(in);
        }
        assertTrue(cases.size() > 0);
        for (JsonNode c : cases) {
            Map<String, String> marks = new HashMap<String, String>();
            Iterator<Map.Entry<String, JsonNode>> it = c.path("cells").fields();
            while (it.hasNext()) { Map.Entry<String, JsonNode> e = it.next(); marks.put(e.getKey(), e.getValue().asText()); }
            Map<String, PrepSteps.Task> tasks = new HashMap<String, PrepSteps.Task>();
            for (JsonNode t : c.path("tasks")) {
                tasks.put(t.path("task_cd").asText(), new PrepSteps.Task(t.path("kind_cd").asText(), t.path("state").asText()));
            }
            Map<String, String> got = PrepSteps.states(c.path("case_state").asText(), marks, tasks);
            Iterator<Map.Entry<String, JsonNode>> ex = c.path("expect").fields();
            while (ex.hasNext()) {
                Map.Entry<String, JsonNode> e = ex.next();
                assertEquals(c.path("name").asText() + " / " + e.getKey(), e.getValue().asText(), got.get(e.getKey()));
            }
        }
    }
}
