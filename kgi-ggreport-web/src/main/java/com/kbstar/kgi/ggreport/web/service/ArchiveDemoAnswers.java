package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.config.ArchiveSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 시연 예시 답(기관 아카이브 검색, 121) — 시작할 때 한 번 읽는다({@code MenuOrderCatalog} 처럼). 형식이 틀리면 이 기능만 끄고 고정 문구 로그만 남긴다.
 * 문안은 데이터·기획 몫이다. 정본 {@code archive-demo-answers.json} 은 비어 있다({@code {"version":1,"items":[]}}).
 *
 * <p>인용은 기록 번호가 아니라 '문구 포함'({@code contains}, 8자 이상)으로 찾는다 — 회의록 번호는 자동 증가라서 시연 데이터를 다시 넣으면 바뀐다.
 * 답이 사실을 흘리지 않게, 서비스는 한 문장이라도 인용을 못 찾거나 숫자 검사에 걸리면 예시 답 전체를 버린다.
 *
 * <pre>{"version":1,"items":[{"preset_id":"Q1","question":"…",
 *   "sentences":[{"text":"…","cites":[{"kind":"MEMO","institution_id":"…","contains":"8자 이상 고유 문구"}]}]}]}</pre>
 */
@Component
public class ArchiveDemoAnswers {

    private static final Logger log = LoggerFactory.getLogger(ArchiveDemoAnswers.class);

    static final int MIN_CONTAINS = 8;
    static final int MAX_ITEMS = 20;
    static final int MAX_SENTENCES = 5;
    static final int MAX_CITES = 3;
    private static final Pattern PRESET = Pattern.compile("Q[0-9]{1,2}");
    private static final Pattern INST = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Set<String> KINDS = Collections.unmodifiableSet(new HashSet<String>(java.util.Arrays.asList("MEMO", "MINUTES", "SELECTION", "PLAN")));

    public static final class Cite {
        public final String kind;
        public final String institutionId;   // null = 기관 무관
        public final String contains;

        Cite(String kind, String institutionId, String contains) {
            this.kind = kind;
            this.institutionId = institutionId;
            this.contains = contains;
        }
    }

    public static final class Sentence {
        public final String text;
        public final List<Cite> cites;

        Sentence(String text, List<Cite> cites) {
            this.text = text;
            this.cites = cites;
        }
    }

    public static final class Item {
        public final String presetId;
        public final String question;
        public final List<Sentence> sentences;

        Item(String presetId, String question, List<Sentence> sentences) {
            this.presetId = presetId;
            this.question = question;
            this.sentences = sentences;
        }
    }

    private final ArchiveSettings settings;
    private final ResourceLoader loader;
    private volatile List<Item> items = Collections.emptyList();

    public ArchiveDemoAnswers(ArchiveSettings settings, ResourceLoader loader) {
        this.settings = settings;
        this.loader = loader;
    }

    @PostConstruct
    void load() {
        if (!settings.isDemoAnswers()) {
            return;
        }
        try {
            Resource r = loader.getResource(settings.getDemoFile());
            InputStream in = r.getInputStream();
            try {
                java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[4096];
                int n;
                while ((n = in.read(b)) > 0) {
                    buf.write(b, 0, n);
                    if (buf.size() > 512 * 1024) {
                        throw new IllegalArgumentException("too large");
                    }
                }
                items = Collections.unmodifiableList(parse(new String(buf.toByteArray(), StandardCharsets.UTF_8)));
            } finally {
                in.close();
            }
        } catch (Exception e) {   // 파일 없음·형식 오류 — 내용·경로는 로그에 싣지 않는다
            items = Collections.emptyList();
            log.warn("archive demo-answers disabled: unreadable or invalid file ({})", e.getClass().getSimpleName());
        }
    }

    public boolean available() {
        return settings.isDemoAnswers() && !items.isEmpty();
    }

    public List<Item> items() {
        return items;
    }

    public Item byPreset(String presetId) {
        if (presetId == null) {
            return null;
        }
        for (Item it : items) {
            if (it.presetId.equals(presetId)) {
                return it;
            }
        }
        return null;
    }

    public Item byQuestion(String question) {
        String n = ArchiveText.normalizeQuestion(question);
        if (n.isEmpty()) {
            return null;
        }
        for (Item it : items) {
            if (ArchiveText.normalizeQuestion(it.question).equals(n)) {
                return it;
            }
        }
        return null;
    }

    /** 형식 검사 + 읽기. 어기면 IllegalArgumentException(고정 문구 — 입력을 되풀이하지 않는다). */
    static List<Item> parse(String json) {
        try {
            JsonNode root = new ObjectMapper().readTree(json);
            if (root == null || !root.isObject() || root.path("version").asInt(0) != 1 || !root.path("items").isArray()) {
                throw new IllegalArgumentException("format");
            }
            if (root.path("items").size() > MAX_ITEMS) {
                throw new IllegalArgumentException("items");
            }
            List<Item> out = new ArrayList<Item>();
            Set<String> seen = new HashSet<String>();
            for (JsonNode n : root.path("items")) {
                String preset = text(n, "preset_id");
                String q = text(n, "question");
                if (preset == null || !PRESET.matcher(preset).matches() || !seen.add(preset)
                        || q == null || q.isEmpty() || q.length() > ArchiveText.SENTENCE_MAX || !n.path("sentences").isArray()
                        || n.path("sentences").size() == 0 || n.path("sentences").size() > MAX_SENTENCES) {
                    throw new IllegalArgumentException("item");
                }
                List<Sentence> ss = new ArrayList<Sentence>();
                for (JsonNode s : n.path("sentences")) {
                    String t = text(s, "text");
                    if (t == null || t.isEmpty() || t.length() > ArchiveText.SENTENCE_MAX || !s.path("cites").isArray()
                            || s.path("cites").size() == 0 || s.path("cites").size() > MAX_CITES) {
                        throw new IllegalArgumentException("sentence");
                    }
                    List<Cite> cs = new ArrayList<Cite>();
                    for (JsonNode c : s.path("cites")) {
                        String kind = text(c, "kind");
                        String inst = text(c, "institution_id");
                        String has = text(c, "contains");
                        if (kind == null || !KINDS.contains(kind) || has == null || has.length() < MIN_CONTAINS || has.length() > 100
                                || (inst != null && !INST.matcher(inst).matches())) {
                            throw new IllegalArgumentException("cite");
                        }
                        cs.add(new Cite(kind, inst, has));
                    }
                    ss.add(new Sentence(t, Collections.unmodifiableList(cs)));
                }
                out.add(new Item(preset, q, Collections.unmodifiableList(ss)));
            }
            return out;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("parse");
        }
    }

    private static String text(JsonNode n, String key) {
        JsonNode v = n.get(key);
        if (v == null || v.isNull() || !v.isTextual()) {
            return null;
        }
        String s = v.asText().trim();
        return s.isEmpty() ? null : s;
    }
}
