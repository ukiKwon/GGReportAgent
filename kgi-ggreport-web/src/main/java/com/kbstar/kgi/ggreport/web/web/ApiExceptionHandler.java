package com.kbstar.kgi.ggreport.web.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.Map;

/**
 * 오류 응답을 FastAPI 와 같은 모양({@code {"detail": …}})으로 맞춘다.
 *
 * <p>이게 없으면 Spring 기본 본문({@code timestamp/status/error/path})이 나가서
 * ⓐ 골든 {@code 02} 가 깨지고 ⓑ 화면이 읽는 {@code detail} 키가 없어 오류 문구가
 * 빈칸이 된다. <b>상태 코드만 같다고 되는 게 아니다.</b>
 *
 * <p><b>운영 문구 일반화(조치 D).</b> 4xx {@link ApiException} 은 화면이 그대로 보여 주는 한글 문구라
 * <b>그대로 둔다.</b> 다음 둘만 일반 문구로 바꾼다 — ⓐ 5xx {@code ApiException}(일부가 IOException 메시지·서버 경로를
 * 이어 붙인다) ⓑ 처리되지 않은 내부 예외(상태 500). 실제 원인은 서버 로그에만 남긴다.
 * {@code ggreport.errors.detail=true}(개발축)이면 원문을 싣는다. 코드 기본값은 false(일반화).
 *
 * <p>⚠️ 처리 대상 예외를 <b>종류로 한정</b>했다. {@code Exception}/{@code RuntimeException} 전체를 잡으면 깨진 JSON(400)·
 * 필수 파라미터 누락(400) 같은 스프링 MVC 오류가 500 으로 둔갑한다.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    static final String GENERIC_500 = "서버에서 요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.";

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final boolean verbose;

    static final String MSG_BAD_MULTIPART = "업로드한 내용을 읽을 수 없습니다. 파일을 다시 선택해 올려 주세요.";

    private final long maxUploadMb;

    private final long boardMaxMb;

    public ApiExceptionHandler(boolean verbose) {
        this(verbose, "50MB");
    }

    public ApiExceptionHandler(boolean verbose, String maxFile) {
        this(verbose, maxFile, 5);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ApiExceptionHandler(@Value("${ggreport.errors.detail:false}") boolean verbose,
                               @Value("${spring.servlet.multipart.max-file-size:1MB}") String maxFile,
                               @Value("${ggreport.board-write.max-mb:5}") long boardMaxMb) {
        this.verbose = verbose;
        this.maxUploadMb = org.springframework.util.unit.DataSize.parse(maxFile).toMegabytes();
        this.boardMaxMb = boardMaxMb;
    }

    public ResponseEntity<Map<String, Object>> handleUploadTooLarge(Exception e) {
        return handleUploadTooLarge(e, null);
    }

    /** 전역 multipart 한도 초과 — 500/기본 본문 대신 413 객체. 작성 모드 엑셀 경로는 실제 적용되는 더 작은 한도로 안내한다. */
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> handleUploadTooLarge(Exception e,
                                                                     javax.servlet.http.HttpServletRequest req) {
        log.warn("업로드 크기 초과(전역 한도)");
        long mb = req != null && com.kbstar.kgi.ggreport.web.config.BoardWriteLimitFilter.isExcelUpload(req)
                ? Math.min(maxUploadMb, boardMaxMb) : maxUploadMb;
        Map<String, Object> d = new java.util.LinkedHashMap<>();
        d.put("code", "FILE_TOO_LARGE");
        d.put("message", "파일이 너무 큽니다. " + mb + "MB 이하만 올릴 수 있습니다.");
        d.put("max_mb", mb);
        return ResponseEntity.status(413).body(detail(d));
    }

    /** 그 밖의 multipart 해석 실패(끊긴 본문·경계 오류·파트 수 초과 등) — 기본 500 대신 400. 원인 클래스만 로그에 남긴다. */
    @ExceptionHandler(org.springframework.web.multipart.MultipartException.class)
    public ResponseEntity<Map<String, Object>> handleBadMultipart(org.springframework.web.multipart.MultipartException e,
                                                                  javax.servlet.http.HttpServletRequest req) {
        log.warn("multipart 해석 실패 {}", BoardWriteExceptionHandler.describe(e));
        if (com.kbstar.kgi.ggreport.web.config.BoardWriteLimitFilter.isExcelUpload(req)) {   // 작성 모드 화면은 detail 객체를 읽는다
            Map<String, Object> d = new java.util.LinkedHashMap<>();
            d.put("code", "BAD_REQUEST");
            d.put("message", MSG_BAD_MULTIPART);
            return ResponseEntity.status(400).body(detail(d));
        }
        return ResponseEntity.status(400).body(detail(MSG_BAD_MULTIPART));
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> handle(ApiException e) {
        Object detail = e.getDetailObject() != null ? e.getDetailObject() : e.getMessage();
        if (e.getStatus() >= 500 && e.getDetailObject() == null && !verbose) {
            log.warn("ApiException {}: {}", e.getStatus(), e.getMessage());
            detail = GENERIC_500;
        }
        return ResponseEntity.status(e.getStatus()).body(detail(detail));
    }

    /** 140 C3'-2 — 잠금 경합 패자(MySQL 1213/1205 등 PessimisticLockingFailureException) → 409 RETRY. ERROR 로그·X-Error-Ref 유지. 메시지·원인은 로그에만(본문 없음). */
    @ExceptionHandler(org.springframework.dao.PessimisticLockingFailureException.class)
    public ResponseEntity<Map<String, Object>> handleLockLoser(Exception e) {
        String ref = java.util.UUID.randomUUID().toString().substring(0, 8);
        log.error("잠금 경합 패자 ref={} {}", ref, oneLine(e));
        log.debug("잠금 경합 패자 상세 ref={}", ref, e);
        Map<String, Object> d = new java.util.LinkedHashMap<>();
        d.put("code", "RETRY");
        d.put("message", com.kbstar.kgi.ggreport.web.service.PrepOriginService.RETRY_MSG);
        return ResponseEntity.status(409).header("X-Error-Ref", ref).body(detail(d));
    }

    /** 처리되지 않은 내부 예외 — 스택트레이스는 로그에만, 응답은 {@code {"detail": …}} 로 통일. */
    @ExceptionHandler({IllegalStateException.class, IllegalArgumentException.class,
            DataAccessException.class, UncheckedIOException.class,
            org.apache.ibatis.exceptions.PersistenceException.class, java.sql.SQLException.class})   // NEXT 123 B1 — 번역 안 된 DB 예외도 500 일반 문구로
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception e) {
        // 로그는 한 줄(클래스·우리 코드 첫 프레임·뿌리 원인 클래스) + 상관 ID — ERROR 줄에는 메시지·스택을 싣지 않는다(84② 11-16). 스택은 DEBUG 때만 — DEBUG 줄은 예외 메시지(값 원문이 섞일 수 있음)를 포함한다 — dev 전용 진단.
        String ref = java.util.UUID.randomUUID().toString().substring(0, 8);
        log.error("처리되지 않은 예외 ref={} {}", ref, oneLine(e));
        log.debug("처리되지 않은 예외 상세 ref={}", ref, e);
        String detail = verbose ? e.getClass().getSimpleName() + ": " + e.getMessage() : GENERIC_500;
        return ResponseEntity.status(500).header("X-Error-Ref", ref).body(detail(detail));
    }

    /** 로그용 한 줄 — 예외 클래스 + com.kbstar 첫 프레임 + 뿌리 원인 클래스. 메시지는 쓰지 않는다. */
    static String oneLine(Throwable e) {
        StringBuilder sb = new StringBuilder(e.getClass().getName());
        for (StackTraceElement f : e.getStackTrace()) {
            if (f.getClassName().startsWith("com.kbstar.")) {
                sb.append(" at ").append(f);
                break;
            }
        }
        Throwable root = e;
        for (int i = 0; i < 10 && root.getCause() != null && root.getCause() != root; i++) {
            root = root.getCause();
        }
        if (root != e) {
            sb.append(" root=").append(root.getClass().getName());
        }
        return sb.toString();
    }

    /**
     * {@code detail} 은 문자열일 수도 객체일 수도 있다 — FastAPI 와 같다.
     * 감싸는 키({@code "detail"})는 어느 쪽이든 동일하므로 화면의 읽는 코드는 하나다.
     */
    private static Map<String, Object> detail(Object detail) {
        return Collections.singletonMap("detail", detail);
    }
}
