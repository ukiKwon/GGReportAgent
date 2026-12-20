package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.kbstar.kgi.ggreport.web.llm.LlmJsonSchema;

import java.util.List;

/** 기관 아카이브 AI 답의 응답 모양 — {"sentences":[{"text":"…","sources":["S1"]}]}. 근거가 없으면 sentences 는 빈 배열. */
@LlmJsonSchema("{\"type\":\"object\",\"properties\":{\"sentences\":{\"type\":\"array\",\"items\":{\"type\":\"object\","
        + "\"properties\":{\"text\":{\"type\":\"string\"},\"sources\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}}},"
        + "\"required\":[\"text\",\"sources\"]}}},\"required\":[\"sentences\"]}")
public class ArchiveLlmOut {
    @JsonProperty("sentences") public List<Sentence> sentences;

    /** 문장 하나 — text 와 근거 기록 번호(S1 형식). */
    public static class Sentence {
        @JsonProperty("text") public String text;
        @JsonProperty("sources") public List<String> sources;
    }
}
