package com.kbstar.kgi.ggreport.web.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 사이드바 순서 카탈로그 — {@code menu-order-catalog.json} 을 시작할 때 한 번 읽는다(정본, git 이력이 판 이력).
 * 묶음 id(ASCII 고정) → 코드 기본 순서({@code default_ids})와 항목별 등급(IMPL 구현·SOON 준비중).
 * 항목 id 는 frontend/js/nav.js 의 실제 항목 id 와 같아야 한다(고정 id 상수 값·'soon:라벨'·key[:view]).
 * 대상 밖: sys, headOnly(시작화면·결재함), 항목이 1개뿐인 소제목.
 *
 * <p>⚠️ 카탈로그가 잘못됐으면(id 중복·등급 값·기본 순서가 구현→준비중이 아님 등) 서버를 멈추지 않고 이 기능만 끈다:
 * {@link #isEnabled()} = false, 조회는 빈 묶음, 저장·되돌리기는 503(security R2). 사유는 로그에 고정 문구로만 남긴다.
 */
@Component
public class MenuOrderCatalog {

    private static final Logger LOG = LoggerFactory.getLogger(MenuOrderCatalog.class);
    public static final String RESOURCE = "menu-order-catalog.json";
    public static final int MAX_ITEMS = 20;
    public static final String IMPL = "IMPL";
    public static final String SOON = "SOON";

    /** 묶음 하나. */
    public static final class Group {
        private final String id;
        private final String title;
        private final List<String> defaultIds;
        private final Map<String, String> tier;

        Group(String id, String title, List<String> defaultIds, Map<String, String> tier) {
            this.id = id;
            this.title = title;
            this.defaultIds = Collections.unmodifiableList(defaultIds);
            this.tier = Collections.unmodifiableMap(tier);
        }

        public String getId() { return id; }
        public String getTitle() { return title; }
        public List<String> getDefaultIds() { return defaultIds; }

        public boolean contains(String itemId) { return tier.containsKey(itemId); }
        public boolean isImpl(String itemId) { return IMPL.equals(tier.get(itemId)); }
    }

    private final int version;
    private final boolean enabled;
    private final Map<String, Group> groups;

    /** Spring 이 쓰는 생성자 — 클래스패스의 정본을 읽는다. */
    public MenuOrderCatalog() {
        this(load());
    }

    private MenuOrderCatalog(String json) {
        int v = 0;
        Map<String, Group> g = new LinkedHashMap<String, Group>();
        boolean ok = false;
        try {
            if (json == null) {
                throw new IllegalArgumentException("resource missing");
            }
            JsonNode root = new ObjectMapper().readTree(json);
            v = root.path("version").asInt(0);
            if (v < 1) {
                throw new IllegalArgumentException("version");
            }
            JsonNode arr = root.path("groups");
            if (!arr.isArray() || arr.size() == 0) {
                throw new IllegalArgumentException("groups");
            }
            for (JsonNode n : arr) {
                Group grp = parseGroup(n);
                if (g.put(grp.getId(), grp) != null) {
                    throw new IllegalArgumentException("duplicate group id");
                }
            }
            ok = true;
        } catch (Exception e) {
            // 입력 원문·경로를 싣지 않는다 — 예외 종류와 고정 사유만.
            LOG.error("menu-order catalog disabled: {}", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        this.version = ok ? v : 0;
        this.enabled = ok;
        this.groups = ok ? Collections.unmodifiableMap(g) : Collections.<String, Group>emptyMap();
    }

    /** 시험용 — JSON 문자열에서 만든다(잘못되면 isEnabled()=false). */
    public static MenuOrderCatalog fromJson(String json) {
        return new MenuOrderCatalog(json);
    }

    private static String load() {
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static Group parseGroup(JsonNode n) {
        String id = n.path("id").asText("");
        if (id.isEmpty() || id.length() > 30) {
            throw new IllegalArgumentException("group id");
        }
        JsonNode ids = n.path("default_ids");
        JsonNode tiers = n.path("tier");
        if (!ids.isArray() || ids.size() == 0 || ids.size() > MAX_ITEMS || !tiers.isObject()) {
            throw new IllegalArgumentException("group shape");
        }
        List<String> list = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        for (JsonNode x : ids) {
            String s = x.isTextual() ? x.asText() : "";
            if (s.isEmpty() || s.length() > 100 || !seen.add(s)) {
                throw new IllegalArgumentException("item id");
            }
            list.add(s);
        }
        Map<String, String> tier = new LinkedHashMap<String, String>();
        Iterator<Map.Entry<String, JsonNode>> it = tiers.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            String t = e.getValue().asText("");
            if (!IMPL.equals(t) && !SOON.equals(t)) {
                throw new IllegalArgumentException("tier value");
            }
            tier.put(e.getKey(), t);
        }
        if (!tier.keySet().equals(seen)) {
            throw new IllegalArgumentException("tier keys");
        }
        boolean soonSeen = false;
        for (String s : list) {   // 기본 순서 자체가 구현 → 준비중이어야 한다(아니면 그 묶음은 영원히 저장할 수 없다)
            if (IMPL.equals(tier.get(s))) {
                if (soonSeen) {
                    throw new IllegalArgumentException("default order");
                }
            } else {
                soonSeen = true;
            }
        }
        return new Group(id, n.path("title").asText(""), list, tier);
    }

    public boolean isEnabled() { return enabled; }

    /** 카탈로그 판 번호 — 감사 이력 값의 접두('v1:'). 판이 바뀌면 이 번호를 올린다. */
    public int getVersion() { return version; }

    public String versionTag() { return "v" + version + ":"; }

    /** 정확히 같은 id 만 찾는다(대소문자·공백 보정 없음). 없으면 null. */
    public Group group(String id) { return id == null ? null : groups.get(id); }

    public List<Group> groups() { return new ArrayList<Group>(groups.values()); }
}
