package com.kbstar.kgi.ggreport.web.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepAttach;
import com.kbstar.kgi.ggreport.web.domain.BidPrepTask;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import com.kbstar.kgi.ggreport.web.mapper.SysUserMapper;
import com.kbstar.kgi.ggreport.web.support.CoeditTokens;
import com.kbstar.kgi.ggreport.web.support.MenuPerms;
import com.kbstar.kgi.ggreport.web.support.OnlyOfficeJwt;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 웹에서 함께 고치기(OnlyOffice Docs, 사용자 12-22) — 편집기 설정·파일 제공·저장 콜백. 저장은 {@link PrepAttachService#saveCoedit}(uploadCore 흐름)로 새 판.
 * 권한: 설정은 열람 규칙(requireViewer, 못 보면 404) — 활성 담당자 + 잠김 아님 + 확정본 아님 + 진행 중이면 edit, 그 밖은 view.
 * 파일·콜백은 X-Emp-No 가 없다 — {@link CoeditTokens} 서명 링크(그 첨부 1개·용도·만료)와, jwt-secret 이 있으면 OnlyOffice JWT 로만 통과한다.
 * ⚠️ 편집기 user.id 는 편집기를 연 사람의 X-Emp-No(자기신고)에서 왔다 — 저장한 판의 UPLOADED_VERIFIED 는 0 이다. 업무 규칙이지 사칭 방지가 아니다.
 * 토큰·비밀·url·본문은 로그에 남기지 않는다.
 */
@Service
public class CoeditService {
    private static final ObjectMapper OM = new ObjectMapper();
    static final Set<String> EXTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("docx", "xlsx")));

    /** 문서 서버 캐시에서 고친 파일을 받는다 — 시험이 바꿔 끼운다. */
    public interface Fetcher {
        byte[] fetch(URI uri, long maxBytes) throws IOException;
    }

    static final class TooLarge extends IOException {
        private static final long serialVersionUID = 1L;
    }

    /** 파일 제공 결과 — 감사용 건·사번·종류와 본문. */
    public static final class FileOut {
        public final String bid; public final String emp; public final String task; public final long attachId;
        public final String name; public final byte[] bytes;
        FileOut(String bid, String emp, String task, long attachId, String name, byte[] bytes) {
            this.bid = bid; this.emp = emp; this.task = task; this.attachId = attachId; this.name = name; this.bytes = bytes;
        }
    }

    /** 콜백 결과 — 토큰을 통과한 뒤의 실패는 error 에 담아 돌려준다(컨트롤러가 감사하고 {"error":1}). */
    public static final class CbOut {
        public final String bid; public final long attachId;
        public int status = -1; public String emp; public String task; public Long newAttachId; public boolean forced; public boolean duplicate;
        public ApiException error;
        CbOut(String bid, long attachId) { this.bid = bid; this.attachId = attachId; }
    }

    private final PrepMapper mapper;
    private final PrepAttachService attach;
    private final BidAssignmentService assignments;
    private final PrepLeadLock leadLock;
    private final SysUserMapper users;
    private final AppProperties props;
    private final CoeditTokens tokens;
    private final CoeditHealth health;
    private volatile Fetcher fetcher = CoeditService::httpFetch;

    public CoeditService(PrepMapper mapper, PrepAttachService attach, BidAssignmentService assignments, PrepLeadLock leadLock,
                         SysUserMapper users, AppProperties props, CoeditTokens tokens, CoeditHealth health) {
        this.mapper = mapper; this.attach = attach; this.assignments = assignments; this.leadLock = leadLock;
        this.users = users; this.props = props; this.tokens = tokens; this.health = health;
    }

    /** 시험용 — null 이면 실제 HTTP 내려받기로 되돌린다. */
    public void setFetcher(Fetcher f) {
        fetcher = f == null ? CoeditService::httpFetch : f;
    }

    // ── 판정 ─────────────────────────────────────────────────────────

    /** 기능 켜짐 = 판 이력 스위치 + onlyoffice.enabled + 두 주소가 http(s). */
    public static boolean configured(AppProperties p) {
        AppProperties.OnlyOffice o = p.getOnlyoffice();
        return p.isPrepRevEnabled() && o.isEnabled() && trimUrl(o.getDocServerUrl()) != null && trimUrl(o.getAppBaseUrl()) != null
                && (o.isAllowNoJwt() || (o.getJwtSecret() != null && !o.getJwtSecret().trim().isEmpty()));   // JWT 비밀이 없으면 꺼짐(allow-no-jwt 예외)
    }

    /** 웹에서 열 수 있는 첨부 — 판 종류·docx/xlsx·유효·최신 판. */
    static boolean eligible(BidPrepAttach a) {
        return a != null && a.getValidYn() == 1 && a.getSupersededYn() != 1 && PrepAttachService.REV_KINDS.contains(a.getTaskCd())
                && a.getExtCd() != null && EXTS.contains(a.getExtCd().toLowerCase(Locale.ROOT));
    }

    /** http(s)://호스트[:포트][/경로] 만, 끝 '/' 를 뗀다. 아니면 null. */
    static String trimUrl(String raw) {
        String s = raw == null ? "" : raw.trim();
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s.matches("(?i)https?://[^\\s/?#@]+(/[^\\s?#]*)?") ? s : null;
    }

    /** 같은 판을 여는 모두에게 같은 키, 새 판이면 바뀐다: 접두-뿌리-판-sha 앞 12자. 허용 문자 [0-9A-Za-z-]. */
    String keyOf(BidPrepAttach a) {
        String pre = props.getOnlyoffice().getKeyPrefix();
        pre = pre != null && pre.matches("[A-Za-z0-9]{1,16}") ? pre : "gg";
        long root = a.getRootAttachId() == null ? a.getAttachId() : a.getRootAttachId();
        String sha = a.getSha256() == null ? "0" : a.getSha256().substring(0, Math.min(12, a.getSha256().length()));
        return pre + "-" + root + "-" + a.getRevNo() + "-" + sha;
    }

    // ── 편집기 설정 ───────────────────────────────────────────────────

    /**
     * 순서: 스위치(404 FEATURE_OFF) → 열람(404) → 첨부(404)·대상(409 ATTACH_NOT_ELIGIBLE) → 문서 서버(503 COEDIT_UNAVAILABLE) → edit/view 판정.
     * 트랜잭션을 열지 않는다 — 헬스체크(최대 2초) 동안 DB 연결을 잡지 않게. 응답 키는 snake_case, config 아래만 OnlyOffice 규격(camelCase) 그대로.
     */
    public Map<String, Object> config(SysUser me, String bid, String attachIdRaw) {
        requireOn();
        boolean historyOnly = attach.requireViewer(me, bid);
        Long id = PrepAttachService.parseId(attachIdRaw);
        BidPrepAttach a = id == null ? null : mapper.selectAttachRev(bid, id);
        if (a == null) {
            throw ApiException.notFound("attachment not found");
        }
        if (!eligible(a)) {
            throw coded(409, "ATTACH_NOT_ELIGIBLE", "웹에서 열 수 없는 파일입니다(최신 판의 docx·xlsx만).");
        }
        if (!health.isUp()) {
            throw coded(503, "COEDIT_UNAVAILABLE", "문서 편집 서버에 연결할 수 없습니다. [고친 파일 올리기]를 쓰세요.");
        }
        BidPrep p = mapper.selectPrep(bid);
        boolean edit = !historyOnly && assignments.isActiveAssignee(bid, me.getEmpNo())
                && a.getConfirmedYn() != 1 && !t3Confirmed(bid, a.getAttachId())
                && p != null && PrepService.TASK_STATES.contains(p.getStateCd())
                && leadLock.reasonOfView(bid) == null;
        AppProperties.OnlyOffice o = props.getOnlyoffice();
        String app = trimUrl(o.getAppBaseUrl());
        long fileTtl = Math.max(600, Math.min(3600, o.getFileTtlSeconds()));
        String ext = a.getExtCd().toLowerCase(Locale.ROOT);

        Map<String, Object> perms = new LinkedHashMap<>();
        perms.put("edit", edit);
        perms.put("comment", edit);
        perms.put("review", false);
        perms.put("download", true);
        perms.put("print", true);
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("fileType", ext);
        doc.put("key", keyOf(a));
        doc.put("title", a.getOrigName());
        doc.put("url", app + "/coedit/file/" + a.getAttachId() + "?t="
                + tokens.issue(CoeditTokens.FILE, bid, a.getAttachId(), me.getEmpNo(), fileTtl));
        doc.put("permissions", perms);
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("id", me.getEmpNo());
        user.put("name", me.getName());
        Map<String, Object> custom = new LinkedHashMap<>();
        custom.put("forcesave", false);   // 저장 = 모두 닫은 뒤 status 2 한 번(같은 세션 안에서 판이 갈라지지 않게)
        custom.put("autosave", true);
        Map<String, Object> ec = new LinkedHashMap<>();
        ec.put("lang", "ko");
        ec.put("mode", edit ? "edit" : "view");
        ec.put("user", user);
        ec.put("customization", custom);
        if (edit) {
            long cbTtl = Math.max(1, Math.min(72, o.getCallbackTtlHours())) * 3600L;
            ec.put("callbackUrl", app + "/coedit/callback/" + a.getAttachId() + "?t="
                    + tokens.issue(CoeditTokens.CALLBACK, bid, a.getAttachId(), me.getEmpNo(), cbTtl));
        }
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("document", doc);
        cfg.put("documentType", "xlsx".equals(ext) ? "cell" : "word");
        cfg.put("editorConfig", ec);
        cfg.put("type", "desktop");
        cfg.put("width", "100%");
        cfg.put("height", "100%");
        String jwt = jwtSecret();
        if (jwt != null) {
            Map<String, Object> claims = new LinkedHashMap<>(cfg);
            claims.put("exp", System.currentTimeMillis() / 1000L + Math.max(1, Math.min(72, o.getCallbackTtlHours())) * 3600L);   // 서명값에만 만료를 넣는다
            cfg.put("token", OnlyOfficeJwt.sign(claims, jwt));   // 서명값(비밀 아님) — 브라우저가 mode·권한을 바꾸면 문서 서버가 거부한다
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("doc_server_url", trimUrl(o.getDocServerUrl()));
        out.put("mode", edit ? "edit" : "view");
        out.put("attach_id", a.getAttachId());
        out.put("rev_no", a.getRevNo());
        out.put("config", cfg);
        return out;
    }

    // ── 파일 제공(문서 서버 → 앱) ─────────────────────────────────────

    @Transactional(readOnly = true)
    public FileOut file(String attachIdRaw, String t) {
        requireOn();
        Long id = PrepAttachService.parseId(attachIdRaw);
        CoeditTokens.Claims c = tokens.verify(t, CoeditTokens.FILE, id);
        if (c == null) {
            throw linkInvalid();
        }
        BidPrepAttach a = mapper.selectAttachRev(c.bid, id);
        if (a == null || a.getValidYn() != 1) {
            throw ApiException.notFound("attachment not found");
        }
        byte[] b = attach.readVerified(a);
        if (b == null) {
            throw coded(404, "FILE_MISSING", "첨부 파일이 서버에 없습니다.");
        }
        return new FileOut(c.bid, c.emp, a.getTaskCd(), a.getAttachId(), a.getOrigName(), b);
    }

    // ── 저장 콜백(문서 서버 → 앱) ─────────────────────────────────────

    /**
     * 토큰 전(스위치 404·토큰 403)은 예외로 던진다. 토큰 뒤 실패는 CbOut.error 로 돌려준다.
     * status 2(모두 닫음·저장 준비)·6(강제 저장)만 저장하고, 1·3·4·7 은 할 일 없음({"error":0}).
     * 저장 검사: JWT(켜졌으면, 본문 token 또는 Authorization: Bearer) → key 일치 → filetype → url 출처 = doc-server-url → 편집자(활성 담당자) → 내려받기(30MB) → 같은 내용 중복이면 건너뜀 → saveCoedit.
     */
    public CbOut callback(String attachIdRaw, String t, String authHeader, String rawBody) {
        requireOn();
        Long id = PrepAttachService.parseId(attachIdRaw);
        CoeditTokens.Claims c = tokens.verify(t, CoeditTokens.CALLBACK, id);
        if (c == null) {
            throw linkInvalid();
        }
        CbOut out = new CbOut(c.bid, id);
        JsonNode body;
        try {
            body = OM.readTree(rawBody == null ? "" : rawBody);
        } catch (IOException e) {
            body = null;
        }
        if (body == null || !body.isObject()) {
            out.error = coded(400, "BAD_VALUE", "콜백 본문이 올바르지 않습니다.");
            return out;
        }
        JsonNode tr = trusted(authHeader, body);   // JWT 실패는 403 으로 던진다(건 감사 없음 — 서명 안 된 본문의 값은 믿지 않는다)
        try {
            out.status = tr.path("status").asInt(-1);
            if (out.status != 2 && out.status != 6) {
                return out;
            }
            BidPrepAttach a = mapper.selectAttachRev(c.bid, id);   // 연 판 — 그 사이 새 판이 생겼어도(옛 판) 받는다. 낡았으면 force 로 저장·COEDIT_FORCED
            if (a == null || !PrepAttachService.REV_KINDS.contains(a.getTaskCd()) || a.getExtCd() == null
                    || !EXTS.contains(a.getExtCd().toLowerCase(Locale.ROOT))) {
                throw coded(409, "ATTACH_NOT_ELIGIBLE", "웹 저장 대상이 아닙니다.");
            }
            out.task = a.getTaskCd();
            if (!keyOf(a).equals(tr.path("key").asText(""))) {
                throw coded(400, "COEDIT_KEY_MISMATCH", "문서 키가 맞지 않습니다.");
            }
            String ft = tr.path("filetype").asText("");
            if (!ft.isEmpty() && !ft.equalsIgnoreCase(a.getExtCd())) {
                throw coded(400, "COEDIT_FORMAT", "저장 형식이 원래 파일과 다릅니다.");
            }
            URI u = allowedUrl(tr.path("url").asText(null));
            SysUser saver = pickEditor(c.bid, tr.path("users"));
            out.emp = saver.getEmpNo();
            byte[] data;
            try {
                data = fetcher.fetch(u, PrepAttachService.MAX_FILE_BYTES);
            } catch (TooLarge e) {
                throw coded(413, "FILE_TOO_LARGE", "파일이 너무 큽니다.");
            } catch (IOException e) {
                throw coded(502, "COEDIT_FETCH_FAILED", "문서 서버에서 파일을 받지 못했습니다.");
            }
            String sha = sha256(data);
            long root = a.getRootAttachId() == null ? a.getAttachId() : a.getRootAttachId();
            for (BidPrepAttach r : mapper.selectRevisions(c.bid, root)) {   // 재전송 — 최신 판과 같은 내용이면 새 판을 만들지 않는다
                if (r.getValidYn() == 1 && r.getSupersededYn() != 1 && sha.equals(r.getSha256())) {
                    out.newAttachId = r.getAttachId();
                    out.duplicate = true;
                    return out;
                }
            }
            Map<String, Object> m = attach.saveCoedit(saver, c.bid, id, a.getRevNo(), a.getOrigName(), data);
            Object nid = m.get("attach_id");
            out.newAttachId = nid instanceof Long ? (Long) nid : null;
            out.forced = Boolean.TRUE.equals(m.get("forced"));
            return out;
        } catch (ApiException e) {
            out.error = e;
            return out;
        }
    }

    // ── 도우미 ───────────────────────────────────────────────────────

    private JsonNode trusted(String auth, JsonNode body) {
        String secret = jwtSecret();
        if (secret == null) {
            return body;   // JWT 꺼짐(시연 한정) — 링크 토큰만으로 통과
        }
        JsonNode bt = body.get("token");
        if (bt != null && bt.isTextual()) {
            JsonNode p = OnlyOfficeJwt.verify(bt.asText(), secret);
            if (p != null && shaped(p)) {
                return p;   // 본문 token 의 내용이 곧 콜백 본문 — 서명된 값만 쓴다
            }
        }
        if (auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            JsonNode p = OnlyOfficeJwt.verify(auth.substring(7).trim(), secret);
            if (p != null) {
                JsonNode in = p.get("payload");
                JsonNode use = in != null && in.isObject() ? in : p;
                if (shaped(use)) {
                    return use;
                }
            }
        }
        throw coded(403, "COEDIT_JWT_INVALID", "문서 서버 서명이 맞지 않습니다.");
    }

    /** 풀어낸 본문이 콜백 모양인가 — key(문자열)·status(숫자)가 없으면(예: 편집기 설정 토큰을 되쓴 경우) 거부. */
    private static boolean shaped(JsonNode p) {
        return p != null && p.path("key").isTextual() && p.path("status").isNumber();
    }

    /** SSRF 방지 —스킴·호스트·포트가 doc-server-url 과 같은 http(s) 만, 사용자 정보 없음, 2048자 이하. */
    URI allowedUrl(String raw) {
        URI base;
        URI u;
        try {
            base = new URI(trimUrl(props.getOnlyoffice().getDocServerUrl()));
            u = raw == null || raw.length() > 2048 ? null : new URI(raw);
        } catch (Exception e) {
            u = null;
            base = null;
        }
        if (u == null || base == null || u.getHost() == null || u.getRawUserInfo() != null
                || u.getScheme() == null || !u.getScheme().equalsIgnoreCase(base.getScheme())
                || !u.getHost().equalsIgnoreCase(base.getHost()) || port(u) != port(base)) {
            throw coded(400, "COEDIT_URL_DENIED", "허용하지 않은 주소입니다.");
        }
        return u;
    }

    private static int port(URI u) {
        return u.getPort() >= 0 ? u.getPort() : "https".equalsIgnoreCase(u.getScheme()) ? 443 : 80;
    }

    /** 콜백 users(마지막 편집자가 맨 앞) 중 처음으로 ACTIVE·활성 담당자인 사람. 없으면 403 COEDIT_NO_EDITOR. 최대 20명만 본다. */
    private SysUser pickEditor(String bid, JsonNode list) {
        if (list != null && list.isArray()) {
            for (int i = 0; i < list.size() && i < 20; i++) {
                String emp = list.get(i).asText("");
                if (!MenuPerms.isEmpNo(emp)) {
                    continue;
                }
                SysUser u = users.selectByEmpNo(emp);
                if (u != null && "ACTIVE".equals(u.getStatus()) && assignments.isActiveAssignee(bid, emp)) {
                    return u;
                }
            }
        }
        throw coded(403, "COEDIT_NO_EDITOR", "저장할 수 있는 담당자가 없습니다.");
    }

    private boolean t3Confirmed(String bid, Long attachId) {
        for (BidPrepTask t : mapper.selectTasks(bid)) {
            if ("T3".equals(t.getTaskCd()) && attachId.equals(t.getRefAttachId())) {
                return true;
            }
        }
        return false;
    }

    private String jwtSecret() {
        String s = props.getOnlyoffice().getJwtSecret();
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    private void requireOn() {
        if (!configured(props)) {
            throw coded(404, "FEATURE_OFF", "아직 쓸 수 없는 기능입니다.");
        }
    }

    private static ApiException linkInvalid() {
        return coded(403, "COEDIT_LINK_INVALID", "링크가 만료됐거나 올바르지 않습니다.");
    }

    static ApiException coded(int status, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", code);
        d.put("message", message);
        return ApiException.withDetail(status, d);
    }

    private static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 리다이렉트 안 따름·시스템 프록시 안 씀·연결 3초/읽기 60초·크기 상한. url 은 로그에 남기지 않는다. */
    static byte[] httpFetch(URI uri, long max) throws IOException {
        HttpURLConnection c = (HttpURLConnection) uri.toURL().openConnection(Proxy.NO_PROXY);
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(3000);
        c.setReadTimeout(60000);
        c.setUseCaches(false);
        try {
            if (c.getResponseCode() != 200) {
                throw new IOException("status");
            }
            if (c.getContentLengthLong() > max) {
                throw new TooLarge();
            }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                long n = 0;
                int r;
                while ((r = in.read(buf)) > 0) {
                    n += r;
                    if (n > max) {
                        throw new TooLarge();
                    }
                    out.write(buf, 0, r);
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}
