package com.kbstar.kgi.ggreport.web.support;

import com.kbstar.kgi.ggreport.web.config.AppProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * 문서 서버 → 이 앱 요청(파일 내려받기·저장 콜백)용 서명 링크 토큰. X-Emp-No 가 없는 요청을 '그 첨부 1개 · 그 용도 · 만료 전'으로만 통과시킨다.
 * 모양: base64url("v1|용도|건|첨부|사번|만료초") + "." + base64url(HMAC-SHA256("coedit." + 앞부분)) — 'coedit.' 접두로 JWT 서명과 섞이지 않게 한다.
 * 비밀: link-secret → jwt-secret → 기동마다 새 임의 값(재기동하면 옛 링크 무효). 토큰·비밀은 로그·응답 오류에 싣지 않는다.
 */
@Component
public class CoeditTokens {
    public static final String FILE = "F";
    public static final String CALLBACK = "C";
    private static final Pattern BID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();

    private final AppProperties props;
    private final String fallback;

    public CoeditTokens(AppProperties props) {
        this.props = props;
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        this.fallback = ENC.encodeToString(b);
    }

    public static final class Claims {
        public final String bid;
        public final long attachId;
        public final String emp;   // 링크를 받은(편집기를 연) 사람 — X-Emp-No 자기신고에서 왔다

        Claims(String bid, long attachId, String emp) {
            this.bid = bid;
            this.attachId = attachId;
            this.emp = emp;
        }
    }

    public String issue(String purpose, String bid, long attachId, String emp, long ttlSeconds) {
        return issueUntil(purpose, bid, attachId, emp, System.currentTimeMillis() / 1000L + ttlSeconds);
    }

    /** 만료 시각(초)을 직접 준다 — 시험(만료 토큰)에서도 쓴다. */
    public String issueUntil(String purpose, String bid, long attachId, String emp, long expEpochSec) {
        String payload = "v1|" + purpose + "|" + bid + "|" + attachId + "|" + (emp == null ? "" : emp) + "|" + expEpochSec;
        String p = ENC.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return p + "." + ENC.encodeToString(OnlyOfficeJwt.hmac(secret(), "coedit." + p));
    }

    /** 맞으면 Claims, 위조·만료·용도/첨부 불일치면 null. */
    public Claims verify(String token, String purpose, Long pathAttachId) {
        if (token == null || token.length() > 512 || pathAttachId == null) {
            return null;
        }
        int dot = token.indexOf('.');
        if (dot <= 0 || dot != token.lastIndexOf('.')) {
            return null;
        }
        String p = token.substring(0, dot);
        try {
            if (!MessageDigest.isEqual(DEC.decode(token.substring(dot + 1)), OnlyOfficeJwt.hmac(secret(), "coedit." + p))) {
                return null;
            }
            String[] f = new String(DEC.decode(p), StandardCharsets.UTF_8).split("\\|", -1);
            if (f.length != 6 || !"v1".equals(f[0]) || !purpose.equals(f[1]) || !BID.matcher(f[2]).matches()) {
                return null;
            }
            if (!f[3].matches("[0-9]{1,18}") || Long.parseLong(f[3]) != pathAttachId.longValue()) {
                return null;
            }
            if (!f[5].matches("[0-9]{1,12}") || Long.parseLong(f[5]) < System.currentTimeMillis() / 1000L) {
                return null;
            }
            String emp = f[4].isEmpty() ? null : f[4];
            if (emp != null && !MenuPerms.isEmpNo(emp)) {
                return null;
            }
            return new Claims(f[2], pathAttachId, emp);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String secret() {
        AppProperties.OnlyOffice o = props.getOnlyoffice();
        if (o.getLinkSecret() != null && !o.getLinkSecret().trim().isEmpty()) {
            return o.getLinkSecret().trim();
        }
        if (o.getJwtSecret() != null && !o.getJwtSecret().trim().isEmpty()) {
            return o.getJwtSecret().trim();
        }
        return fallback;
    }
}
