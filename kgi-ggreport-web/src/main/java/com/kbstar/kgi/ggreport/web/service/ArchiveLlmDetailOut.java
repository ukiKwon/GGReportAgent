package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.kbstar.kgi.ggreport.web.llm.LlmJsonSchema;

import java.util.List;

/** 회의록 답의 '2. 상세 내용' AI 정리 응답 모양 — {"details":[{"topic":"…","who":"…","text":"…","sources":["S1"]}]}. 근거가 없으면 details 는 빈 배열. */
@LlmJsonSchema("{\"type\":\"object\",\"properties\":{\"details\":{\"type\":\"array\",\"items\":{\"type\":\"object\","
        + "\"properties\":{\"topic\":{\"type\":\"string\"},\"who\":{\"type\":\"string\"},\"text\":{\"type\":\"string\"},"
        + "\"sources\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}}},"
        + "\"required\":[\"topic\",\"who\",\"text\",\"sources\"]}}},\"required\":[\"details\"]}")
public class ArchiveLlmDetailOut {
    @JsonProperty("details") public List<Item> details;

    /** 항목 하나 — 주제 이름, 발언자 이름표, 정리한 문장, 근거 기록 번호(S1 형식). */
    public static class Item {
        @JsonProperty("topic") public String topic;
        @JsonProperty("who") public String who;
        @JsonProperty("text") public String text;
        @JsonProperty("sources") public List<String> sources;
    }
}
