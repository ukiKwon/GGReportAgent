package com.kbstar.kgi.ggreport.web.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;

/**
 * OnlyOffice 표준 JWT(HS256) 서명·검증 — 라이브러리 없이 Mac + Jackson. alg 는 HS256 만 받는다(none·RS 거부).
 * 실패 이유·토큰·비밀은 어디에도 남기지 않는다. 평범한 ObjectMapper 를 쓴다 — Map 키는 이름 전략과 무관하다(OnlyOffice 규격은 camelCase).
 */
public final class OnlyOfficeJwt {
    private static final ObjectMapper OM = new ObjectMapper();
    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();
    static final int MAX_LEN = 256 * 1024;

    private OnlyOfficeJwt() {
    }

    public static String sign(Map<String, Object> claims, String secret) {
        try {
            String h = ENC.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
            String p = ENC.encodeToString(OM.writeValueAsBytes(claims));
            return h + "." + p + "." + ENC.encodeToString(hmac(secret, h + "." + p));
        } catch (IOException e) {
            throw new IllegalStateException("jwt sign failed");
        }
    }

    /** 서명·alg·exp(있으면)가 맞으면 payload 객체, 아니면 null. */
    public static JsonNode verify(String token, String secret) {
        if (token == null || secret == null || secret.isEmpty() || token.length() > MAX_LEN) {
            return null;
        }
        String[] p = token.trim().split("\\.", -1);
        if (p.length != 3) {
            return null;
        }
        try {
            JsonNode h = OM.readTree(DEC.decode(p[0]));
            if (h == null || !"HS256".equals(h.path("alg").asText())) {
                return null;
            }
            if (!MessageDigest.isEqual(DEC.decode(p[2]), hmac(secret, p[0] + "." + p[1]))) {
                return null;
            }
            JsonNode body = OM.readTree(DEC.decode(p[1]));
            if (body == null || !body.isObject()) {
                return null;
            }
            JsonNode exp = body.get("exp");
            if (exp != null && exp.isNumber() && exp.asLong() < System.currentTimeMillis() / 1000L) {
                return null;
            }
            return body;
        } catch (IllegalArgumentException | IOException e) {
            return null;
        }
    }

    public static byte[] hmac(String secret, String data) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return m.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("hmac unavailable");
        }
    }
}
