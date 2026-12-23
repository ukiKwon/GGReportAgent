package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 기관 아카이브의 낱말 사전(NEXT 233 1단계 a) — 클래스패스 리소스 archive/fields.json 을 JVM 당 1번 읽는다.
 * 설정 키·DB 없음. 서버가 고정한 낱말이라 프롬프트에 실어도 안전하다(사용자 입력이 아님).
 * 읽기·검증에 실패하면 즉시 실패한다(내장 사전을 따로 두면 낱말이 두 곳에 남는다) — 메시지에 파일 내용을 싣지 않는다.
 * 지시문 틀은 Java 에 두고 낱말만 {이름} 자리에 채운다({@link #fill}).
 */
final class ArchiveCatalog {

    static final String RESOURCE = "/archive/fields.json";
    private static final int VERSION = 1;
    private static final Pattern SLOT = Pattern.compile("\\{([a-z_]+)\\}");
    private static final String[] REQUIRED_TERMS = {
            "safe_contract", "contract", "term_start", "selected_concluded", "valid_period", "fx", "krw",
            "safe_agreement", "bank_name", "term_period", "selected", "dropped",
            "sel_result", "now_also", "now_is", "operating",
            "unknown_start", "valid_in", "also_valid_in", "started_contract"};

    private static final ArchiveCatalog INSTANCE = load();

    private final List<String> changeTargets;
    private final List<String> frameWords;
    private final Map<String, String> terms;

    private ArchiveCatalog(List<String> changeTargets, List<String> frameWords, Map<String, String> terms) {
        this.changeTargets = changeTargets;
        this.frameWords = frameWords;
        this.terms = terms;
    }

    /** 변경 이유 질문의 대상 낱말(원래 순서 그대로). 호출마다 복사본. */
    static String[] changeTargets() {
        return INSTANCE.changeTargets.toArray(new String[0]);
    }

    /** 본문 틀 고정 낱말(수정 불가 집합). */
    static Set<String> frameWords() {
        return Collections.unmodifiableSet(new HashSet<String>(INSTANCE.frameWords));
    }

    /** 이름표로 낱말 하나. 없으면 IllegalStateException(코드 오타). */
    static String term(String key) {
        String v = INSTANCE.terms.get(key);
        if (v == null) {
            throw new IllegalStateException("archive catalog: unknown term " + key);
        }
        return v;
    }

    /** 틀 안의 {이름} 자리를 낱말로 바꾼다. 모르는 이름이면 IllegalStateException. 그 밖의 글자는 그대로. */
    static String fill(String template) {
        Matcher m = SLOT.matcher(template);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(term(m.group(1))));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static ArchiveCatalog load() {
        try (InputStream in = ArchiveCatalog.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("archive catalog: resource missing");
            }
            JsonNode root = new ObjectMapper().readTree(in);
            if (root == null || root.path("version").asInt(-1) != VERSION) {
                throw new IllegalStateException("archive catalog: bad version");
            }
            List<String> targets = words(root.path("change_targets"), "change_targets");
            List<String> frame = words(root.path("frame_words"), "frame_words");
            Map<String, String> terms = new LinkedHashMap<String, String>();
            JsonNode t = root.path("terms");
            if (!t.isObject()) {
                throw new IllegalStateException("archive catalog: terms must be an object");
            }
            java.util.Iterator<Map.Entry<String, JsonNode>> it = t.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                String v = e.getValue().isTextual() ? e.getValue().asText() : null;
                if (v == null || v.isEmpty()) {
                    throw new IllegalStateException("archive catalog: empty term " + e.getKey());
                }
                terms.put(e.getKey(), v);
            }
            for (String k : REQUIRED_TERMS) {
                if (!terms.containsKey(k)) {
                    throw new IllegalStateException("archive catalog: missing term " + k);
                }
            }
            return new ArchiveCatalog(Collections.unmodifiableList(targets), Collections.unmodifiableList(frame),
                    Collections.unmodifiableMap(terms));
        } catch (IOException e) {
            throw new IllegalStateException("archive catalog: unreadable", e);
        }
    }

    private static List<String> words(JsonNode arr, String name) {
        if (!arr.isArray() || arr.size() == 0) {
            throw new IllegalStateException("archive catalog: " + name + " must be a non-empty array");
        }
        List<String> out = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        for (JsonNode n : arr) {
            String w = n.isTextual() ? n.asText() : null;
            if (w == null || w.trim().isEmpty() || !seen.add(w)) {
                throw new IllegalStateException("archive catalog: " + name + " has blank or duplicate word");
            }
            out.add(w);
        }
        return out;
    }
}
