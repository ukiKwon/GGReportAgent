package com.kbstar.kgi.ggreport.web.config;

import com.kbstar.kgi.ggreport.web.service.AccessLogService;
import com.kbstar.kgi.ggreport.web.service.HeadPhotoService;
import com.kbstar.kgi.ggreport.web.service.PrepAttachService;
import com.kbstar.kgi.ggreport.web.support.CsvLimits;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import javax.servlet.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;
import javax.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * 작성 경로 전용 본문 크기 사전 차단 — multipart 해석(전역 50MB)·JSON 파싱 <b>전에</b> Content-Length 로 413.
 * 엑셀: 한도(5MB)+여유 1MB, 초안 JSON: 256KB, 양식 저장 PUT /board-forms/{id}: 512KB, 양식 복제 POST /board-forms/copy: 16KB.
 * 사전준비 양식(049): 저장 PUT …/prep/forms/{form}/draft 128KB, 그 밖 양식 POST(prefill·confirm·unconfirm) 16KB.
 * 길이가 없으면(chunked) 411 LENGTH_REQUIRED. JSON 경로는 헤더만 믿지 않고 <b>실제로 읽은 바이트</b>도 센다({@link CountingRequest}).
 * 경로는 MVC 가 매칭하는 모양으로 정규화해서 본다({@link #normalize}) — 세그먼트마다 ';' 뒤(경로 매개변수)를 버리고
 * %XX 를 한 번 푼다. 끝 '/'·중간 빈 세그먼트·대소문자 차이·앞의 context path 는 모두 같은 경로로 친다
 * (넓게 잡는 쪽이 안전하다 — 넓게 잡혀도 크기 한도만 걸릴 뿐 기능은 같다).
 * ⚠️ 이미 해석된 MultipartHttpServletRequest(MockMvc 전용 — 실제 컨테이너에선 이 시점에 없다)는 통과시킨다.
 * ⚠️ getParameter 를 부르지 않는다(부르면 컨테이너가 본문을 해석한다). 응답에 Connection: close 를 붙여 남은 본문을 읽지 않는다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class BoardWriteLimitFilter implements Filter {

    static final long MB = 1024L * 1024;
    static final long SLACK = MB;
    static final long DRAFT_MAX = 256L * 1024;
    private static final Pattern EXCEL = Pattern.compile("(?:^|/)board-forms/.+/excel/*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DRAFT = Pattern.compile("(?:^|/)board-forms/.+/draft-docx/*$", Pattern.CASE_INSENSITIVE);
    /** POST /board-forms/copy — 이름·원본 번호뿐이라 16KB 면 넉넉하다. */
    static final long COPY_MAX = 16L * 1024;
    /** PUT /board-forms/{id} — 양식 저장(구조 편집 포함)의 정상 상한은 수십 KB. 512KB 초과는 비정상. 중간 빈 세그먼트('//')도 같은 경로로 친다. */
    static final long SAVE_MAX = 512L * 1024;
    private static final Pattern COPY = Pattern.compile("(?:^|/)board-forms/+copy/*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SAVE = Pattern.compile("(?:^|/)board-forms/+[^/]+/*$", Pattern.CASE_INSENSITIVE);
    /** POST /board-materials/{id}/snapshots — 저장 JSON 상한 256KB + 요청 껍데기 여유 32KB. */
    static final long SNAP_MAX = 288L * 1024;
    private static final Pattern SNAP = Pattern.compile("(?:^|/)board-materials/+[^/]+/+snapshots/*$", Pattern.CASE_INSENSITIVE);
    /** 그 밖의 board-materials 쓰기(만들기·제출·회수·재작성·결과) — 본문이 작다. 16KB. */
    private static final Pattern MAT_SMALL = Pattern.compile(
            "(?:^|/)board-materials(?:/+[^/]+/+(?:submit|withdraw|rework|result))?/*$", Pattern.CASE_INSENSITIVE);
    /** POST /bidcases/{id}/prep/attachments — 사전준비 첨부 원본 업로드(NEXT 71). 파일 한도(30MB)+여유 1MB, 엑셀과 같은 방식(래퍼 없이 통과). */
    private static final Pattern ATTACH = Pattern.compile(
            "(?:^|/)bidcases/+[^/]+/+prep/+attachments/*$", Pattern.CASE_INSENSITIVE);
    /**
     * POST·PUT /bidcases/{id}/prep/submit-docs/(items|items/{id}|items/{id}/delete|items/{id}/check|import) — 제출서류 JSON(NEXT 133, security C4). 줄 8,000자 × 한글 3바이트 + 이스케이프 여유 → 64KB.
     * 1차에 있던 items/{id}/files·links 는 끝점을 없앴지만(사용자 11-29) 여기 남겨 둔다 — 큰 본문이 404 전에 multipart 로 풀리지 않게 64KB 로 끊는다.
     */
    static final long SUBMIT_DOC_MAX = 64L * 1024;
    private static final Pattern SUBMIT_DOC = Pattern.compile(
            "(?:^|/)bidcases/+[^/]+/+prep/+submit-docs/+(?:items(?:/+[^/]+(?:/+(?:delete|check|files|unuse|restore))?)?|links|import)/*$", Pattern.CASE_INSENSITIVE);
    /** POST /institutions/{id}/head/photos — 기관장 사진(026). 5MB + 여유 1MB, 래퍼 없이 통과(multipart). */
    private static final Pattern HEAD_PHOTO = Pattern.compile("(?:^|/)institutions/+[^/]+/+head/+photos/*$", Pattern.CASE_INSENSITIVE);
    /** POST /institutions/{id}/(plans|news)/import — 기관 사업계획 CSV(034)·기관 뉴스 CSV(060). 5MB + 여유 1MB, 래퍼 없이 통과(multipart). */
    private static final Pattern PLAN_IMPORT = Pattern.compile("(?:^|/)institutions/+[^/]+/+(?:plans|news)/+import/*$", Pattern.CASE_INSENSITIVE);
    /** POST /institution-plans/missing.csv — 기관 id 최대 1,000개 JSON. 64KB. */
    static final long PLAN_LIST_MAX = 64L * 1024;
    private static final Pattern PLAN_MISSING = Pattern.compile("(?:^|/)institution-plans/+missing\\.csv/*$", Pattern.CASE_INSENSITIVE);
    /** POST /plan-collect/{run|mark-running|exclude|fail|export.csv|batch|inbox/import} — 요청 키·기관 id 최대 50개 + 사유 100자, 폴더 반입 파일 이름 최대 100개(약 9KB) JSON. 16KB. */
    private static final Pattern PLAN_COLLECT = Pattern.compile(
            "(?:^|/)plan-collect/+(?:run|mark-running|exclude|fail|export\\.csv|batch|inbox/+import)/*$", Pattern.CASE_INSENSITIVE);
    /** 그 밖의 기관장 쓰기(JSON) — 16KB. */
    private static final Pattern HEAD_SMALL = Pattern.compile(
            "(?:^|/)(?:institutions/+[^/]+/+heads?(?:/+[^/]+)*|institution-heads(?:/+[^/]+)+)/*$", Pattern.CASE_INSENSITIVE);
    /** PUT /bidcases/{id}/prep/forms/{form}/draft — 기관 정보 요약 저장(049, NEXT 100 S2). 내용 상한 120KB + 요청 껍데기 8KB = 128KB. */
    static final long FORM_DRAFT_MAX = 128L * 1024;
    private static final Pattern FORM_DRAFT = Pattern.compile("(?:^|/)bidcases/+[^/]+/+prep/+forms/+[^/]+/+draft/*$", Pattern.CASE_INSENSITIVE);
    /** POST /bidcases/{id}/prep/forms/{form}/(prefill|confirm|unconfirm) — 본문이 작다(판 번호·칸 키 목록·사유). 16KB. */
    private static final Pattern FORM_SMALL = Pattern.compile(
            "(?:^|/)bidcases/+[^/]+/+prep/+forms/+[^/]+/+(?:prefill|confirm|unconfirm)/*$", Pattern.CASE_INSENSITIVE);
    /** 목표·관심 쓰기(043·044)와 목표 변경 일괄(NEXT 105, 최대 20건)·이월·협약 개시일 — 32KB. */
    static final long TARGET_MAX = 32L * 1024;
    private static final Pattern TARGET_WRITE = Pattern.compile(
            "(?:^|/)(?:bid-targets/+(?:changes|carry)|institutions/+[^/]+/+bid-(?:targets(?:/+[^/]+/+(?:cancel|move))?|terms))/*$", Pattern.CASE_INSENSITIVE);

    /** POST /tasks/{id}/files/{name}/doc-check(/ack) — 재검사(본문 없음)·의도적 언급 표시(최대 200줄 JSON). 32KB(NEXT 106, security S14). 이름에 %2F 가 풀려도 걸리게 .+ */
    static final long DOC_ACK_MAX = 32L * 1024;
    private static final Pattern DOC_CHECK = Pattern.compile(
            "(?:^|/)tasks/+[^/]+/+files/+.+/+doc-check(?:/+ack)?/*$", Pattern.CASE_INSENSITIVE);

    /** POST /bidcases/{id}/prep/board-script-docx — 발표 대본 손 입력 칸(NEXT 113 ⑤). 여러 줄 칸 4개 × 1,000자(한글 3바이트) + 짧은 칸 → 32KB. */
    private static final Pattern SCRIPT = Pattern.compile("(?:^|/)bidcases/+[^/]+/+prep/+board-script-docx/*$", Pattern.CASE_INSENSITIVE);

    /** PUT /menu-order/{group_id} — 사이드바 순서 저장(074, security C2). 항목 최대 20개 id 뿐이라 16KB 면 넉넉하다. */
    private static final Pattern MENU_ORDER = Pattern.compile("(?:^|/)menu-order/+[^/]+/*$", Pattern.CASE_INSENSITIVE);

    /**
     * PUT /bidcases/{id}/prep/stages/{step}(/hold|/approved-on|/done …) — 5·6·7단계 개최 여부(NEXT 143 단계 3a)·금리 승인(승인일 12-06). 본문이 작다(고른 값·개정 번호). 16KB(security P1-2:
     * 패턴과 맞지 않는 경로는 상한 없이 통과하므로 후속 끝점도 미리 넣는다. 없앤 /approval 도 큰 본문을 끊으려고 남긴다). 중간 빈 세그먼트('//')·끝 '/'도 같은 경로로 친다.
     */
    private static final Pattern STAGES = Pattern.compile(
            "(?:^|/)bidcases/+[^/]+/+prep/+stages/+[^/]+(?:/+approval|/+approved-on|/+hold|/+mat-check|/+result|/+done|/+consultation)?/*$", Pattern.CASE_INSENSITIVE);
    /** POST·PUT …/stages/{step}/sheets(/{no}(/delete|/memos)) — 위원회 승인안(091). 행 50개 × 글 칸이라 64KB. STAGES 에 안 맞으면 상한 없이 통과하므로 따로 둔다. */
    static final long SHEET_MAX = 64L * 1024;
    private static final Pattern SHEETS = Pattern.compile(
            "(?:^|/)bidcases/+[^/]+/+prep/+stages/+[^/]+/+sheets(?:/+[^/]+(?:/+(?:delete|memos))?)?/*$", Pattern.CASE_INSENSITIVE);

    /** POST /coedit/callback/{id} — OnlyOffice 저장 콜백 JSON(키·url·users·history·본문 token). 256KB. 패턴 밖이면 상한 없이 통과하므로 따로 둔다. */
    static final long COEDIT_CB_MAX = 256L * 1024;
    private static final Pattern COEDIT_CB = Pattern.compile("(?:^|/)coedit/+callback/+[^/]+/*$", Pattern.CASE_INSENSITIVE);

    private final AccessLogService accessLog;
    private final int maxMb;

    public BoardWriteLimitFilter(AccessLogService accessLog, @Value("${ggreport.board-write.max-mb:5}") int maxMb) {
        this.accessLog = accessLog;
        this.maxMb = maxMb;
    }

    /** 엑셀 업로드 경로인가 — 전역 413 처리기가 작성 모드 한도로 문구를 맞추는 데 쓴다. */
    public static boolean isExcelUpload(HttpServletRequest req) {
        return "POST".equalsIgnoreCase(req.getMethod()) && EXCEL.matcher(normalize(req.getRequestURI())).find();
    }

    @Override
    public void init(FilterConfig filterConfig) {
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!(request instanceof HttpServletRequest) || request instanceof MultipartHttpServletRequest) {
            chain.doFilter(request, response);
            return;
        }
        HttpServletRequest req = (HttpServletRequest) request;
        boolean post = "POST".equalsIgnoreCase(req.getMethod());
        boolean put = "PUT".equalsIgnoreCase(req.getMethod());
        if (!post && !put) {
            chain.doFilter(request, response);
            return;
        }
        String path = normalize(req.getRequestURI());
        boolean excel = post && EXCEL.matcher(path).find();
        boolean attach = post && ATTACH.matcher(path).find();
        boolean photo = post && HEAD_PHOTO.matcher(path).find();
        boolean plan = post && PLAN_IMPORT.matcher(path).find();
        boolean file = excel || attach || photo || plan;   // 파일 올리기 — 본문을 읽는 래퍼 없이 헤더 길이만 본다(multipart 해석은 컨테이너)
        long fileMb = excel ? maxMb : photo ? HeadPhotoService.MAX_FILE_BYTES / MB
                : plan ? CsvLimits.MAX_FILE_BYTES / MB : PrepAttachService.MAX_FILE_BYTES / MB;
        long limit = excel ? maxMb * MB + SLACK
                : attach ? PrepAttachService.MAX_FILE_BYTES + SLACK
                : photo ? HeadPhotoService.MAX_FILE_BYTES + SLACK
                : plan ? CsvLimits.MAX_FILE_BYTES + SLACK
                : post && PLAN_MISSING.matcher(path).find() ? PLAN_LIST_MAX
                : post && PLAN_COLLECT.matcher(path).find() ? COPY_MAX
                : post && HEAD_SMALL.matcher(path).find() ? COPY_MAX
                : post && DRAFT.matcher(path).find() ? DRAFT_MAX
                : post && COPY.matcher(path).find() ? COPY_MAX
                : post && SNAP.matcher(path).find() ? SNAP_MAX
                : post && MAT_SMALL.matcher(path).find() ? COPY_MAX
                : post && FORM_SMALL.matcher(path).find() ? COPY_MAX
                : post && TARGET_WRITE.matcher(path).find() ? TARGET_MAX
                : post && DOC_CHECK.matcher(path).find() ? DOC_ACK_MAX
                : post && SCRIPT.matcher(path).find() ? TARGET_MAX
                : post && COEDIT_CB.matcher(path).find() ? COEDIT_CB_MAX
                : SUBMIT_DOC.matcher(path).find() ? SUBMIT_DOC_MAX   // post 또는 put(위에서 그 밖의 메서드는 통과)
                : put && FORM_DRAFT.matcher(path).find() ? FORM_DRAFT_MAX
                : put && MENU_ORDER.matcher(path).find() ? COPY_MAX
                : (put || post) && SHEETS.matcher(path).find() ? SHEET_MAX
                : (put || post) && STAGES.matcher(path).find() ? COPY_MAX
                : put && SAVE.matcher(path).find() ? SAVE_MAX : -1;
        long len = req.getContentLengthLong();
        if (limit < 0 || (len >= 0 && len <= limit)) {
            // JSON 경로는 헤더 값을 믿지 않고 실제로 읽은 바이트도 센다(거짓 Content-Length·chunked 우회 방지).
            chain.doFilter(limit < 0 || file ? request : new CountingRequest(req, limit), response);
            return;
        }
        int status = len < 0 ? 411 : 413;
        String code = len < 0 ? "LENGTH_REQUIRED" : file ? "FILE_TOO_LARGE" : "BODY_TOO_LARGE";
        String extra = file ? ",\"max_mb\":" + fileMb : ",\"max_kb\":" + (limit / 1024);
        // message 는 고정 문구 + 설정 숫자뿐 — 따옴표·역슬래시를 넣지 않는다(이스케이프 없이 직접 조립한다).
        String message = len < 0 ? "요청 본문의 길이를 알 수 없어 처리하지 않았습니다. 다시 시도해 주세요."
                : file ? "파일이 너무 큽니다. " + fileMb + "MB 이하만 올릴 수 있습니다."
                : "요청 내용이 너무 큽니다. " + (limit / 1024) + "KB 이하로 줄여 주세요.";
        HttpServletResponse res = (HttpServletResponse) response;
        res.setStatus(status);
        res.setHeader("Connection", "close");
        res.setContentType("application/json;charset=UTF-8");
        res.getOutputStream().write(("{\"detail\":{\"code\":\"" + code + "\",\"message\":\"" + message + "\""
                + extra + "}}")
                .getBytes(StandardCharsets.UTF_8));
        accessLog.record(Actor.of(req), "API", req.getMethod(),
                StaticCacheFilter.stripContext(req.getRequestURI(), req.getContextPath()), status,
                req.getRemoteAddr(), req.getHeader("User-Agent"), null,
                "board-write code=" + code + " size=" + len);
    }

    /**
     * 실제로 읽은 바이트를 세는 요청 래퍼. 한도를 넘는 순간 413({@code BODY_TOO_LARGE}) ApiException 을 던져 읽기를 끊는다 —
     * Content-Length 가 없거나 거짓인 요청(chunked 포함)이 헤더 검사를 우회하지 못하게 한다.
     * 예외는 RuntimeException 이라 Jackson 을 그대로 통과해 전역/작성 오류 처리기가 같은 413 객체로 응답한다.
     */
    static final class CountingRequest extends HttpServletRequestWrapper {
        private final long limit;
        private ServletInputStream counted;

        CountingRequest(HttpServletRequest req, long limit) {
            super(req);
            this.limit = limit;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (counted == null) {
                counted = new CountingStream(super.getInputStream(), limit);
            }
            return counted;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String enc = getCharacterEncoding();
            return new BufferedReader(new InputStreamReader(getInputStream(),
                    enc == null ? StandardCharsets.UTF_8.name() : enc));
        }
    }

    private static final class CountingStream extends ServletInputStream {
        private final ServletInputStream in;
        private final long limit;
        private long count;

        CountingStream(ServletInputStream in, long limit) {
            this.in = in;
            this.limit = limit;
        }

        private void add(long n) {
            if (n > 0) {
                count += n;
                if (count > limit) {
                    java.util.Map<String, Object> d = new java.util.LinkedHashMap<>();
                    d.put("code", "BODY_TOO_LARGE");
                    d.put("message", "요청 내용이 너무 큽니다. " + (limit / 1024) + "KB 이하로 줄여 주세요.");
                    d.put("max_kb", limit / 1024);
                    throw ApiException.withDetail(413, d);
                }
            }
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0) {
                add(1);
            }
            return b;
        }

        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            int n = in.read(buf, off, len);
            add(n);
            return n;
        }

        @Override
        public boolean isFinished() { return in.isFinished(); }

        @Override
        public boolean isReady() { return in.isReady(); }

        @Override
        public void setReadListener(ReadListener listener) { in.setReadListener(listener); }
    }

    /**
     * 원시 요청 URI → 비교용 경로. 세그먼트마다 ';' 이후를 버리고(MVC 의 경로 매개변수 제거와 같은 순서) %XX 를 한 번 푼다.
     * 잘못된 %XX 는 글자 그대로 둔다(예외 없음). 결과는 비교에만 쓰고 응답·이력에는 싣지 않는다.
     */
    static String normalize(String rawUri) {
        if (rawUri == null) {
            return "";
        }
        String[] segs = rawUri.split("/", -1);
        StringBuilder out = new StringBuilder(rawUri.length());
        for (int i = 0; i < segs.length; i++) {
            String s = segs[i];
            int semi = s.indexOf(';');
            if (semi >= 0) {
                s = s.substring(0, semi);
            }
            if (i > 0) {
                out.append('/');
            }
            out.append(decode(s));
        }
        return out.toString();
    }

    private static String decode(String s) {
        if (s.indexOf('%') < 0) {
            return s;
        }
        ByteArrayOutputStream b = new ByteArrayOutputStream(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int hi = c == '%' && i + 2 < s.length() ? Character.digit(s.charAt(i + 1), 16) : -1;
            int lo = hi >= 0 ? Character.digit(s.charAt(i + 2), 16) : -1;
            if (lo >= 0) {
                b.write((hi << 4) | lo);
                i += 2;
            } else {
                byte[] raw = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                b.write(raw, 0, raw.length);
            }
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    @Override
    public void destroy() {
    }
}
