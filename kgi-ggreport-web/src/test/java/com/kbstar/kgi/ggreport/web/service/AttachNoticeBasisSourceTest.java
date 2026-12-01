package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.AppProperties;
import com.kbstar.kgi.ggreport.web.domain.BidPrep;
import com.kbstar.kgi.ggreport.web.domain.BidPrepAttach;
import com.kbstar.kgi.ggreport.web.domain.SysUser;
import com.kbstar.kgi.ggreport.web.mapper.PrepMapper;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * NEXT 129 ⑤ — 올린 공고 파일 읽기(AttachNoticeBasisSource). 스프링·DB 없이 Mockito 로 첨부 목록을 주고 임시 폴더에 가상 파일을 둔다.
 * 후보 순서(NOTICE 최신 → 다음 → T4, 많아야 3개), SUBMIT 제외, 개인정보 검사 못 한 파일 건너뛰기, 읽기 자리(BUSY).
 */
public class AttachNoticeBasisSourceTest {

    private static final String BID = "b-notice-1";
    private static final String EMP = "3361829";

    private static boolean noticeCondition(String value) {
        org.springframework.core.env.StandardEnvironment env = new org.springframework.core.env.StandardEnvironment();
        if (value != null) {
            java.util.Map<String, Object> m = new java.util.HashMap<String, Object>();
            m.put("ggreport.llm.ollama.notice-enabled", value);
            env.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("t", m));
        }
        org.springframework.context.annotation.ConditionContext ctx = mock(org.springframework.context.annotation.ConditionContext.class);
        when(ctx.getEnvironment()).thenReturn(env);
        return new AttachNoticeBasisSource.NoticeEnabledCondition().matches(ctx, null);
    }

    @Test
    public void 조건_공백탭_대소문자가_섞인_true도_켜진다() {
        assertTrue(noticeCondition("true"));
        assertTrue(noticeCondition("true "));
        assertTrue(noticeCondition("true\t"));
        assertTrue(noticeCondition(" TRUE "));
    }

    @Test
    public void 조건_false_빈값_없음은_꺼진다() {
        assertFalse(noticeCondition("false"));
        assertFalse(noticeCondition(""));
        assertFalse(noticeCondition("  "));
        assertFalse(noticeCondition(null));
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private PrepMapper mapper;
    private BoardAccess boardAccess;
    private AttachNoticeBasisSource src;
    private SysUser me;
    private BidPrep bid;
    private final List<BidPrepAttach> attaches = new ArrayList<BidPrepAttach>();
    private long nextId = 1;
    private int keySeq = 1;

    @Before
    public void 준비() throws IOException {
        mapper = mock(PrepMapper.class);
        boardAccess = mock(BoardAccess.class);
        AppProperties props = new AppProperties();
        props.setPrepAttachDir(tmp.newFolder("attach").getAbsolutePath());
        when(boardAccess.canViewCase(EMP, BID)).thenReturn(true);
        when(mapper.selectAttachList(BID)).thenReturn(attaches);
        src = new AttachNoticeBasisSource(mapper, boardAccess, props);
        me = new SysUser();
        me.setEmpNo(EMP);
        bid = new BidPrep();
        bid.setBidCaseId(BID);
    }

    // ── 가상 파일 만들기 ──────────────────────────────────────

    private static byte[] hwpx(String... paragraphs) throws IOException {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><hp:sec xmlns:hp=\"http://www.hancom.co.kr/hwpml/2011/paragraph\">");
        for (String t : paragraphs) sb.append("<hp:p><hp:run><hp:t>").append(t).append("</hp:t></hp:run></hp:p>");
        sb.append("</hp:sec>");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("Contents/section0.xml"));
            z.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return out.toByteArray();
    }

    private static byte[] blankPdf() throws IOException {
        try (PDDocument doc = new PDDocument()) {
            for (int i = 0; i < 3; i++) doc.addPage(new PDPage());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] goodHwpx() throws IOException {
        return hwpx("1. 공고 개요", "약정기간은 삼 년 설명입니다");
    }

    private static String sha(byte[] d) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(d)) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    private File dir() {
        return new File(tmp.getRoot(), "attach");
    }

    /** 첨부 한 건을 목록·디스크에 둔다. */
    private BidPrepAttach add(String kind, String ext, byte[] data, String pii, int valid) throws Exception {
        BidPrepAttach a = new BidPrepAttach();
        a.setAttachId(nextId++);
        a.setBidCaseId(BID);
        a.setTaskCd(kind);
        a.setOrigName("공고문" + a.getAttachId() + "." + ext);
        a.setExtCd(ext);
        a.setSizeBytes(data.length);
        a.setSha256(sha(data));
        String key = String.format("%032x", keySeq++);
        a.setStoreKey(key);
        a.setPiiState(pii);
        a.setValidYn(valid);
        Files.write(new File(dir(), key).toPath(), data);
        attaches.add(a);
        return a;
    }

    private BidPrepAttach add(String kind, byte[] data) throws Exception {
        return add(kind, "hwpx", data, "CHECKED", 1);
    }

    private NoticeBasis read() {
        return src.read(me, bid, false);
    }

    // ── 시험 ──────────────────────────────────────────────────

    @Test
    public void 첨부가_없으면_NO_FILE() {
        assertEquals(NoticeBasis.NO_FILE, read().getStatus());
    }

    @Test
    public void NOTICE_hwpx를_읽으면_OK이고_첨부_번호_종류_이름_꼬리표가_맞다() throws Exception {
        BidPrepAttach a = add("NOTICE", goodHwpx());
        NoticeBasis nb = read();
        assertEquals(NoticeBasis.OK, nb.getStatus());
        assertEquals(a.getAttachId(), nb.getAttachId());
        assertEquals("NOTICE", nb.getKind());
        assertEquals("공고문1.hwpx", nb.getFileName());
        assertEquals(Arrays.asList("[개요] 약정기간은 삼 년 설명입니다"), nb.getLines());
        assertEquals(Arrays.asList(NoticePicker.OVERVIEW), nb.getParts());
    }

    @Test
    public void NOTICE_최신_다음_T4_순서이고_NOTICE가_있으면_더_큰_번호의_T4보다_먼저다() throws Exception {
        BidPrepAttach oldNotice = add("NOTICE", hwpx("1. 공고 개요", "오래된 공고의 약정기간은 이 년"));
        BidPrepAttach newNotice = add("NOTICE", hwpx("1. 공고 개요", "최신 공고의 약정기간은 삼 년"));
        add("T4", hwpx("1. 공고 개요", "붙임 서류의 약정기간은 사 년"));
        NoticeBasis nb = read();
        assertEquals(newNotice.getAttachId(), nb.getAttachId());
        assertEquals("NOTICE", nb.getKind());

        // 최신이 못 읽히면 다음 NOTICE
        newNotice.setSha256("0000");   // 해시가 안 맞는다 — 읽지 못함(캐시 키도 달라진다)
        NoticeBasis next = read();
        assertEquals(oldNotice.getAttachId(), next.getAttachId());
    }

    @Test
    public void NOTICE를_다_못_읽으면_T4를_읽는다() throws Exception {
        add("NOTICE", "pdf", blankPdf(), "CHECKED", 1);          // 글자 층이 없는 스캔본 흉내
        BidPrepAttach t4 = add("T4", goodHwpx());
        NoticeBasis nb = read();
        assertEquals(NoticeBasis.OK, nb.getStatus());
        assertEquals(t4.getAttachId(), nb.getAttachId());
        assertEquals("T4", nb.getKind());
    }

    @Test
    public void 후보는_많아야_3개_네_번째_T4는_읽지_않는다() throws Exception {
        for (int i = 0; i < 4; i++) add("NOTICE", "깨진 파일".getBytes(StandardCharsets.UTF_8));
        add("T4", goodHwpx());
        NoticeBasis nb = read();
        assertEquals("앞 3개(NOTICE 4개 중 최신 3개)만 시도하고 T4 까지 가지 않는다", NoticeBasis.UNREADABLE, nb.getStatus());
        assertNull(nb.getAttachId());
    }

    @Test
    public void NOTICE가_3개_미만이면_남은_자리로_T4까지_간다() throws Exception {
        add("NOTICE", "깨진 파일".getBytes(StandardCharsets.UTF_8));
        add("NOTICE", "깨진 파일 둘".getBytes(StandardCharsets.UTF_8));
        BidPrepAttach t4 = add("T4", goodHwpx());
        assertEquals(t4.getAttachId(), read().getAttachId());
    }

    @Test
    public void 제출서류_SUBMIT은_읽지_않는다() throws Exception {
        add("SUBMIT", goodHwpx());
        assertEquals("SUBMIT 만 있으면 공고 파일 없음", NoticeBasis.NO_FILE, read().getStatus());

        BidPrepAttach notice = add("NOTICE", hwpx("1. 공고 개요", "정식 공고의 약정기간은 삼 년"));
        add("SUBMIT", hwpx("1. 공고 개요", "제출서류의 약정기간은 오 년"));   // 번호가 더 커도
        NoticeBasis nb = read();
        assertEquals(notice.getAttachId(), nb.getAttachId());
        assertEquals("NOTICE", nb.getKind());

        for (BidPrepAttach a : attaches) {
            if ("NOTICE".equals(a.getTaskCd())) a.setValidYn(0);
        }
        assertEquals("NOTICE 가 무효이면 SUBMIT 으로 대신하지 않는다", NoticeBasis.NO_FILE, read().getStatus());
    }

    @Test
    public void 무효_처리한_첨부는_없는_것과_같다() throws Exception {
        add("NOTICE", "hwpx", goodHwpx(), "CHECKED", 0);
        assertEquals(NoticeBasis.NO_FILE, read().getStatus());
    }

    @Test
    public void 개인정보_검사를_못_한_파일은_건너뛴다() throws Exception {
        add("NOTICE", "hwpx", goodHwpx(), "UNCHECKED", 1);
        assertEquals(NoticeBasis.PII_UNCHECKED, read().getStatus());

        BidPrepAttach t4 = add("T4", goodHwpx());
        NoticeBasis nb = read();
        assertEquals("UNCHECKED NOTICE 는 건너뛰고 CHECKED T4 를 읽는다", t4.getAttachId(), nb.getAttachId());
    }

    @Test
    public void 읽을_수_없는_형식은_UNSUPPORTED() throws Exception {
        add("NOTICE", "xlsx", new byte[]{1, 2, 3}, "CHECKED", 1);
        assertEquals(NoticeBasis.UNSUPPORTED, read().getStatus());
    }

    @Test
    public void 스캔본_pdf만_있으면_SCANNED() throws Exception {
        add("NOTICE", "pdf", blankPdf(), "CHECKED", 1);
        assertEquals(NoticeBasis.SCANNED, read().getStatus());
    }

    @Test
    public void 디스크_파일이_바뀌면_UNREADABLE_없으면_FILE_MISSING() throws Exception {
        BidPrepAttach a = add("NOTICE", goodHwpx());
        File f = new File(dir(), a.getStoreKey());
        byte[] data = Files.readAllBytes(f.toPath());
        data[data.length - 1] ^= 1;
        Files.write(f.toPath(), data);
        assertEquals(NoticeBasis.UNREADABLE, read().getStatus());

        assertTrue(f.delete());
        assertEquals(NoticeBasis.FILE_MISSING, read().getStatus());
    }

    @Test
    public void 키_형식이_아니거나_루트_밖이면_FILE_MISSING() throws Exception {
        BidPrepAttach a = add("NOTICE", goodHwpx());
        a.setStoreKey("../" + a.getStoreKey());
        assertEquals(NoticeBasis.FILE_MISSING, read().getStatus());
        a.setStoreKey(null);
        assertEquals(NoticeBasis.FILE_MISSING, read().getStatus());
    }

    @Test
    public void 같은_파일을_두_번_읽으면_기억된_결과를_돌려준다() throws Exception {
        BidPrepAttach a = add("NOTICE", goodHwpx());
        NoticeBasis first = read();
        assertTrue(new File(dir(), a.getStoreKey()).delete());   // 디스크에서 사라져도 기억된 결과
        NoticeBasis second = read();
        assertSame(first, second);
        assertEquals(NoticeBasis.OK, second.getStatus());
    }

    @Test
    public void 담당_영업이나_부장이_아니면_NOT_ALLOWED이고_파일을_읽지_않는다() throws Exception {
        add("NOTICE", goodHwpx());
        when(boardAccess.canViewCase(EMP, BID)).thenReturn(false);
        assertEquals(NoticeBasis.NOT_ALLOWED, read().getStatus());
    }

    @Test
    public void 읽기_자리가_차_있으면_파일을_읽지_않고_BUSY() throws Exception {
        BidPrepAttach a = add("NOTICE", goodHwpx());
        assertTrue(src.gate().tryAcquire());
        try {
            assertTrue(new File(dir(), a.getStoreKey()).delete());   // 읽었다면 FILE_MISSING 이 나왔을 것
            assertEquals(NoticeBasis.BUSY, read().getStatus());
        } finally {
            src.gate().release();
        }
        assertEquals("자리가 풀리면 다시 읽는다", NoticeBasis.FILE_MISSING, read().getStatus());
    }

    @Test
    public void 일꾼이_시작하기_전에_취소돼도_자리를_돌려주어_다음_요청은_BUSY가_아니다() throws Exception {
        add("NOTICE", goodHwpx());
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        src.pool().submit(() -> {                       // 일꾼을 막아 둔다 — 읽기 작업은 대기열에서 시작 못 한다
            started.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
        src.limits(200, 0);
        assertEquals(NoticeBasis.TIMEOUT, read().getStatus());
        assertEquals("시작 전 취소 — 요청 쪽이 자리를 풀었다", 1, src.gate().availablePermits());

        release.countDown();
        src.limits(15_000, 0);
        NoticeBasis next = read();
        assertEquals(NoticeBasis.OK, next.getStatus());
    }

    @Test
    public void 읽기가_끝나면_자리를_돌려준다() throws Exception {
        add("NOTICE", goodHwpx());
        assertEquals(NoticeBasis.OK, read().getStatus());
        assertTrue("일꾼이 자리를 푼 뒤여야 한다", waitFree());
    }

    private boolean waitFree() throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            if (src.gate().availablePermits() == 1) return true;
            Thread.sleep(20);
        }
        return false;
    }
}
