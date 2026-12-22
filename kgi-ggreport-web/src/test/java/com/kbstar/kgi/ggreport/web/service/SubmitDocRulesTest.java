package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 공고 원문 줄 → 제출서류 규칙(NEXT 133 2차, 순수 함수). 시험 자료는 모양만 본뜬 합성 글이다 — 기관명·사람·번호·견본 원문 없음.
 * 개인정보 모양(전화번호)은 가상 값이다. 저장 직전 검사(screen)는 줄 단위 검사를 지나가는 세 경로(묶음 이름 다음 줄·제목 괄호·합친 글)를 고정한다(security 12-01).
 */
public class SubmitDocRulesTest {

    private static long dl() {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    }

    private static List<SubmitDocRules.Line> lines(String... t) {
        List<SubmitDocRules.Line> out = new ArrayList<SubmitDocRules.Line>();
        for (String s : t) {
            out.add(new SubmitDocRules.Line(s, 0));
        }
        return out;
    }

    private static List<SubmitDocRules.Doc> live(SubmitDocRules.Parsed p) {
        List<SubmitDocRules.Doc> out = new ArrayList<SubmitDocRules.Doc>();
        for (SubmitDocRules.Doc d : p.docs) {
            if (!d.dropped) {
                out.add(d);
            }
        }
        return out;
    }

    private static SubmitDocRules.Doc byName(SubmitDocRules.Parsed p, String name) {
        for (SubmitDocRules.Doc d : live(p)) {
            if (name.equals(d.name)) {
                return d;
            }
        }
        throw new AssertionError("서류가 없다: " + name);
    }

    private static int count(List<SubmitDocRules.Note> notes, String kind) {
        int n = 0;
        for (SubmitDocRules.Note x : notes) {
            if (kind.equals(x.kind)) {
                n++;
            }
        }
        return n;
    }

    // ── 모양별 규칙 ──

    @Test
    public void 동그라미_줄_구역에서_서류_아홉_개와_부수_서식_비고_안내를_뽑는다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "□ 제출서류(입찰공고문 참조)",
                "○ 사업자등록증 사본 1부",
                "○ 법인등기부등본 1부(법인인 경우)",
                "○ 제안서 및 PT자료: 전체본 및 요약본 각 12부, USB 1부",
                "○ 인감증명서 1부 [서식 3호]",
                "○ 위임장 1부",
                "○ 서약서 1부",
                "○ 신용평가보고서 1부",
                "○ 납세증명서 1부",
                "○ 입찰참가신청서 1부",
                "※ 서류는 모두 원본 대조필",
                "□ 기타 사항",
                "○ 구역 밖 줄"), dl());
        assertTrue(p.found);
        assertEquals(9, live(p).size());
        assertEquals("1부", byName(p, "사업자등록증 사본").copies);
        assertEquals("법인인 경우", byName(p, "법인등기부등본").memo);
        assertEquals("전체본 및 요약본 각 12부, USB 1부", byName(p, "제안서 및 PT자료").copies);
        assertEquals("[서식 3호]", byName(p, "인감증명서").form);
        assertEquals(2, p.notes.size());
        assertEquals(1, count(p.notes, SubmitDocRules.REF));
        assertEquals(1, count(p.notes, SubmitDocRules.CAUTION));
    }

    @Test
    public void 번호_머리_구역에서_하위_줄은_부모와_합치고_부모_줄은_PARENT가_된다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "가. 제출서류",
                "1) 입찰참가신청서 1부",
                "2) 주거래은행 지정 제안서",
                "- 예금 및 대출금리 (붙임 4호)",
                "3) 위임장 1부(대리인 접수 시)"), dl());
        assertEquals(3, live(p).size());
        SubmitDocRules.Doc child = byName(p, "주거래은행 지정 제안서 - 예금 및 대출금리");
        assertEquals("붙임 4호", child.form);
        assertEquals("대리인 접수 시", byName(p, "위임장").memo);
        int parents = 0;
        for (SubmitDocRules.Src s : p.src) {
            if (SubmitDocRules.PARENT.equals(s.role)) {
                parents++;
            }
        }
        assertEquals(1, parents);
    }

    @Test
    public void 머리_없는_짧은_줄은_묶음_이름이고_같은_이름도_다른_묶음이면_둘_다_남는다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "□ 제출서류",
                "제안서류",
                "○ 제안서 1부",
                "○ 신분증 사본 1부",
                "당일서류",
                "○ 신분증 사본 1부"), dl());
        List<SubmitDocRules.Doc> docs = live(p);
        assertEquals(3, docs.size());
        assertEquals("제안서류", docs.get(0).group);
        assertEquals("제안서류", docs.get(1).group);
        assertEquals("당일서류", docs.get(2).group);
        assertEquals("신분증 사본", docs.get(2).name);
    }

    @Test
    public void 같은_급_머리를_만나면_구역이_끝난다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "□ 제출서류",
                "○ 서류가",
                "○ 서류나",
                "□ 다음 항목",
                "○ 서류다"), dl());
        assertEquals(2, live(p).size());
        assertEquals("서류가", live(p).get(0).name);
        assertEquals("서류나", live(p).get(1).name);
    }

    @Test
    public void 본문_문장에_든_제출서류는_제목이_아니고_진짜_제목이_이긴다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "제출서류가 미비한 경우에는 입찰이 무효 처리되며 이에 대하여 이의를 제기할 수 없다",
                "□ 제출서류",
                "○ 서류가 1부"), dl());
        assertEquals(1, live(p).size());
        assertEquals("서류가", live(p).get(0).name);
    }

    @Test
    public void 쉼표로만_나누고_및은_나누지_않으며_일_점_오배는_머리가_아니다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "□ 제출서류",
                "○ 국세 및 지방세 납세증명서 1부",
                "○ 서류가, 서류나"), dl());
        assertEquals(3, live(p).size());
        assertEquals("국세 및 지방세 납세증명서", live(p).get(0).name);
        assertNull(SubmitDocRules.head("1.5배 이행보증서"));
    }

    @Test
    public void 제출서류_구역이_없으면_찾지_못한다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines("□ 일반 사항", "○ 서류가"), dl());
        assertFalse(p.found);
        assertEquals(0, live(p).size());
    }

    @Test
    public void 같은_입력은_같은_결과이고_마감이_지나면_Late다() {
        List<SubmitDocRules.Line> in = lines("□ 제출서류", "○ 서류가 1부", "○ 서류나 2부(비고)");
        SubmitDocRules.Parsed a = SubmitDocRules.parse(in, dl());
        SubmitDocRules.Parsed b = SubmitDocRules.parse(in, dl());
        assertEquals(render(a), render(b));
        try {
            SubmitDocRules.parse(in, System.nanoTime() - 1_000_000L);
            throw new AssertionError("마감이 지났는데 결과를 냈다");
        } catch (SubmitDocRules.Late expected) {
            // 일부 결과를 내지 않는다
        }
    }

    private static String render(SubmitDocRules.Parsed p) {
        StringBuilder sb = new StringBuilder();
        for (SubmitDocRules.Doc d : live(p)) {
            sb.append(d.group).append('|').append(d.name).append('|').append(d.copies).append('|').append(d.memo).append('|').append(d.form).append(';');
        }
        return sb.toString();
    }

    @Test
    public void 줄_단위로_개인정보가_보인_줄은_서류도_글도_남기지_않는다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "□ 제출서류",
                "○ 서류가 1부",
                "○ 담당 010-1234-5678 확인서 1부"), dl());
        assertEquals(1, live(p).size());
        boolean pii = false;
        for (SubmitDocRules.Src s : p.src) {
            if (SubmitDocRules.PII.equals(s.role)) {
                pii = true;
                assertNull(s.text);
            }
        }
        assertTrue(pii);
    }

    // ── 저장 직전 검사(fail-closed, security 12-01) ──

    @Test
    public void 묶음_이름으로_합친_다음_줄의_전화번호는_저장_직전에_걸러진다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "□ 제출서류",
                "제안서류",
                "010-1234-5678",
                "○ 제안서 1부"), dl());
        // 파서는 합친 다음 줄을 줄 단위로 검사하지 않으므로 묶음 이름에 번호가 들어간다 — 그래서 저장 직전 검사가 필요하다
        assertEquals(1, live(p).size());
        assertTrue(live(p).get(0).group.contains("010-1234-5678"));
        SubmitDocRules.Screened s = SubmitDocRules.screen(p, dl());
        assertTrue(s.docs.isEmpty());
        assertEquals(1, s.piiSkipped);
        int piiRows = 0;
        for (SubmitDocRules.Src r : s.src) {
            if (SubmitDocRules.PII.equals(r.role)) {
                piiRows++;
                assertNull(r.text);
            } else {
                assertFalse(String.valueOf(r.text), r.text != null && r.text.contains("010-1234-5678"));
            }
        }
        assertTrue(piiRows >= 1);
        // 원래 목록은 고치지 않는다(읽기 결과는 기억장치에 공유된다)
        assertEquals(1, live(p).size());
        boolean raw = false;
        for (SubmitDocRules.Src r : p.src) {
            raw |= r.text != null && r.text.contains("010-1234-5678");
        }
        assertTrue(raw);
    }

    @Test
    public void 제목_줄과_제목_괄호_안의_전화번호는_글이_지워지고_PII가_된다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "□ 제출서류(담당 010-1234-5678)",
                "○ 서류가 1부"), dl());
        assertEquals(1, live(p).size());
        SubmitDocRules.Screened s = SubmitDocRules.screen(p, dl());
        assertEquals(1, s.docs.size());   // 서류 칸에는 번호가 없으므로 서류는 남는다
        assertEquals(0, s.piiSkipped);
        SubmitDocRules.Src title = s.src.get(0);
        assertEquals(SubmitDocRules.PII, title.role);
        assertNull(title.text);
        assertEquals(1, s.notes.size());
        assertEquals(SubmitDocRules.PII, s.notes.get(0).kind);
        assertNull(s.notes.get(0).text);
        assertEquals(0, s.liveNotes());
    }

    @Test
    public void 줄_경계에서_이어지는_번호는_합친_글에서_걸리고_이어진_줄_모두가_가려진다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "□ 제출서류",
                "○ 서류가 1부",
                "※ 문의 010-1234",
                "5678"), dl());
        assertEquals(1, live(p).size());
        assertEquals(1, p.notes.size());
        assertEquals("문의 010-1234 5678", p.notes.get(0).text);   // 줄마다는 번호가 아니지만 합치면 번호 모양이다
        SubmitDocRules.Screened s = SubmitDocRules.screen(p, dl());
        assertEquals(1, s.docs.size());
        assertEquals(SubmitDocRules.PII, s.notes.get(0).kind);
        assertNull(s.notes.get(0).text);
        int cautionLeft = 0;
        for (SubmitDocRules.Src r : s.src) {
            if (SubmitDocRules.CAUTION.equals(r.role)) {
                cautionLeft++;   // 걸린 줄은 역할이 PII 로 바뀌므로 CAUTION 으로 남은 줄이 없어야 한다
            }
        }
        assertEquals(0, cautionLeft);
    }

    @Test
    public void 서류_칸_어디서든_걸리면_그_서류는_넣지_않는다() {
        String[] fields = {"name", "copies", "memo", "form", "group", "raw"};
        for (String f : fields) {
            SubmitDocRules.Parsed p = new SubmitDocRules.Parsed();
            SubmitDocRules.Doc ok = doc("정상 서류", "1부", null, null, null, "정상 서류 1부");
            SubmitDocRules.Doc bad = doc("서류", "1부", null, null, null, "서류 1부");
            String phone = "02-1234-5678";
            if ("name".equals(f)) bad.name = "서류 " + phone;
            if ("copies".equals(f)) bad.copies = phone;
            if ("memo".equals(f)) bad.memo = phone;
            if ("form".equals(f)) bad.form = phone;
            if ("group".equals(f)) bad.group = phone;
            if ("raw".equals(f)) bad.raw = "○ 서류 " + phone;
            p.docs.add(bad);
            p.docs.add(ok);
            SubmitDocRules.Screened s = SubmitDocRules.screen(p, dl());
            assertEquals(f, 1, s.docs.size());
            assertEquals(f, "정상 서류", s.docs.get(0).name);
            assertEquals(f, 1, s.piiSkipped);
        }
    }

    @Test
    public void 검사가_마감을_넘기면_걸린_것으로_보고_넣지_않는다() {
        assertTrue(SubmitDocRules.hit("서류", System.nanoTime() - 1_000_000L));
        SubmitDocRules.Parsed p = new SubmitDocRules.Parsed();
        p.docs.add(doc("서류", null, null, null, null, "서류"));
        SubmitDocRules.Screened s = SubmitDocRules.screen(p, System.nanoTime() - 1_000_000L);
        assertTrue(s.docs.isEmpty());
        assertEquals(1, s.piiSkipped);
        assertFalse(SubmitDocRules.hit(null, dl()));
        assertFalse(SubmitDocRules.hit("", dl()));
        assertFalse(SubmitDocRules.hit("사업자등록증 사본 1부", dl()));
    }

    @Test
    public void 버려진_서류는_저장_직전_검사에서_다시_살아나지_않는다() {
        SubmitDocRules.Parsed p = new SubmitDocRules.Parsed();
        SubmitDocRules.Doc d = doc("서류", null, null, null, null, "서류");
        d.dropped = true;
        p.docs.add(d);
        SubmitDocRules.Screened s = SubmitDocRules.screen(p, dl());
        assertTrue(s.docs.isEmpty());
        assertEquals(0, s.piiSkipped);
    }

    // ── 12-11 샘플 7건 보강(가상 문구) ──

    @Test
    public void 대시_제목_아래_다른_글머리를_자식으로_받고_쉼표_줄을_잇는다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "(2) 신청서 접수",
                "- 접수방법 : 방문접수",
                "- 제출서류 (※ 공문제출)",
                "․ 신청서 1부(원본 1부)",
                "․ 제안서 및 증빙서류 각 12부(원본 1부, 사본 11부)",
                "․ 부속서류 각 1부(원본 1부)",
                ": 각서 1부, 사용인감확인서 1부,",
                "법인정관 1부, 손익계산서 1부",
                "(부속서류는 별도 지참)",
                "※ 확인자료는 별도 제출",
                "▶ 별도 제출 항목",
                "○ 평가 세부항목 가",
                "(3) 다음 절"), dl());
        assertTrue(p.found);
        assertEquals(6, live(p).size());
        assertEquals("1부(원본 1부)", byName(p, "신청서").copies);
        assertEquals("각 12부(원본 1부, 사본 11부)", byName(p, "제안서 및 증빙서류").copies);
        assertEquals("부속서류", byName(p, "각서").group);
        assertEquals("부속서류", byName(p, "손익계산서").group);
        for (SubmitDocRules.Doc d : live(p)) {
            assertFalse(d.name.contains("평가"));
        }
    }

    @Test
    public void 대시_제목은_같은_대시에서_끝난다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "- 제출서류",
                "․ 서류가 1부",
                "- 접수장소 : 별관",
                "․ 서류나 1부"), dl());
        assertEquals(1, live(p).size());
        assertEquals("서류가", live(p).get(0).name);
    }

    @Test
    public void 동그라미_제목_다음_첫_삼각은_자식이다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "○ 제출서류",
                "▶ 서류가 1부",
                "▶ 서류나 1부",
                "○ 다음 항목",
                "▶ 서류다 1부"), dl());
        assertEquals(2, live(p).size());
    }

    @Test
    public void 표_칸_줄_목록을_서류로_본다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "1. 제출서류 목록",
                "구 분",
                "서 식",
                "비 고",
                "평가",
                "자료",
                "제안서",
                "제안서 9부 (원본1부, 사본8부)",
                "제2호",
                "발표 자료",
                "제안서와 별도로 편철",
                "신용평가등급확인서",
                "수행인력 현황",
                "제3-4호",
                "참가 신청서 1부",
                "제1호",
                "서약서 1부",
                "※ 참가 자격 관련 서류는 별도 봉투",
                "2. 서류접수 및 제출",
                "◦ 제출일정 : 공고문 참조"), dl());
        assertTrue(p.found);
        assertEquals(5, live(p).size());
        assertEquals("9부(원본1부, 사본8부)", byName(p, "제안서").copies);
        assertEquals("제2호", byName(p, "제안서").form);
        assertEquals("제1호", byName(p, "참가 신청서").form);
        assertEquals(1, count(p.notes, SubmitDocRules.CAUTION));
    }

    @Test
    public void 표_칸_모드도_개인정보_줄은_남기지_않는다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "1. 제출서류 목록",
                "서약서 1부",
                "담당 010-1234-5678 확인서 1부",
                "위임장 1부",
                "2. 다음"), dl());
        assertEquals(2, live(p).size());
        int pii = 0;
        for (SubmitDocRules.Src s : p.src) {
            if (SubmitDocRules.PII.equals(s.role)) {
                pii++;
                assertNull(s.text);
            }
        }
        assertEquals(1, pii);
    }

    @Test
    public void 표_칸_모드는_두_건_미만이면_버린다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "1. 제출서류 목록",
                "서약서 1부",
                "2. 다음"), dl());
        assertFalse(p.found);
    }

    @Test
    public void 장_제목_안의_구비서류_제목을_고른다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "Ⅳ 제안서 작성 및 구비서류",
                "1. 제안서 작성지침",
                "가. 제안서는 A4 종 방향으로 작성",
                "나. 제안서는 한글로 작성하며, 약어표를 붙임",
                "다. 숫자는 소수점 둘째 자리까지",
                "2. 제안서 작성 및 제출방법",
                "가. 제안서 구비서류(붙임참조)",
                "1) 지정신청서(붙임 1호)",
                "2) 서약서(붙임 2호)",
                "3) 지정 제안서",
                "-예금 및 대출금리(붙임 4호)",
                "-법인카드 포인트 적립률(붙임 5호)",
                "4) 위임장(대리인 접수 시), 신분증 사본(붙임 6호)",
                "나. 제출방법",
                "1) 전자제출"), dl());
        assertTrue(p.found);
        assertEquals(6, live(p).size());
        for (SubmitDocRules.Doc d : live(p)) {
            assertFalse(d.name.contains("A4"));
        }
        assertEquals("붙임 1호", byName(p, "지정신청서").form);
        byName(p, "지정 제안서 - 예금 및 대출금리");
        assertEquals("대리인 접수 시", byName(p, "위임장").memo);
    }

    @Test
    public void 목차_줄과_주의_줄은_제목이_아니다() {
        assertFalse(SubmitDocRules.isTitle("Ⅳ. 제안서 작성 및 구비서류 ---------- 10"));
        assertFalse(SubmitDocRules.isTitle("3. 제출서류 15p"));
        assertFalse(SubmitDocRules.isTitle("※ 제출서류 밀봉 작업용 인감 지참"));
        assertTrue(SubmitDocRules.isTitle("□ 금고지정 신청서류"));
        assertTrue(SubmitDocRules.isTitle("1. 제출서류 목록"));
        assertTrue(SubmitDocRules.isTitle("□ 제출서류(입찰공고문 참조)"));
    }

    @Test
    public void 새_글머리_기호를_머리로_안다() {
        assertEquals(6, SubmitDocRules.head("ㅇ 서류가").rank);
        assertEquals(6, SubmitDocRules.head("․ 서류가").rank);
        assertEquals(6, SubmitDocRules.head("･ 서류가").rank);
        assertEquals(2, SubmitDocRules.head("❏ 항목").rank);
    }

    private static SubmitDocRules.Doc doc(String name, String copies, String memo, String form, String group, String raw) {
        SubmitDocRules.Doc d = new SubmitDocRules.Doc();
        d.name = name;
        d.copies = copies;
        d.memo = memo;
        d.form = form;
        d.group = group;
        d.raw = raw;
        return d;
    }

    // ── 표 칸이 한 줄로 붙은 줄('앞 글자○ 항목') ──

    @Test
    public void 표칸이_붙은_줄은_앞_글자를_묶음_이름표로_떼고_뒤를_서류로_본다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "제출서류",
                "제안서○ 제안서 및 발표자료 각1부."), dl());
        assertEquals(1, live(p).size());
        SubmitDocRules.Doc d = byName(p, "제안서 및 발표자료");
        assertEquals("제안서", d.group);
        assertEquals("각1부", d.copies);
    }

    @Test
    public void 주의_문장_뒤_괄호_묶음이름이_붙은_줄도_주의_이어짐이_아니라_새_항목이다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "제출서류",
                "※ 제출 서류 겉면에 업체명 표시를 금지",
                "(입찰참가서류)○ 입찰참가 신청서 1부. [서식 1]"), dl());
        SubmitDocRules.Doc d = byName(p, "입찰참가 신청서");
        assertEquals("입찰참가서류", d.group);
        assertEquals("1부", d.copies);
    }

    @Test
    public void 제목_글자가_앞에_붙은_줄도_나눈다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "제출서류",
                "제출 서류○ 제안서 원본 1부.(50P 이내)"), dl());
        assertEquals(1, live(p).size());
        assertEquals("1부", byName(p, "제안서 원본").copies);
    }

    // ── NEXT 229 P1 규칙 보강(12-22): ①약한 제목 ②대시 줄·쪽번호 ③서식 안 제목 ④붙은 쪽번호 목차 ⑤표 칸 조건 ──

    @Test
    public void 입찰서류_제출_제목은_약한_제목으로_구역을_연다() {
        assertFalse(SubmitDocRules.isTitle("4. 제안서 및 입찰서류 제출 (접수마감일 14:00까지 도착 必)"));
        assertTrue(SubmitDocRules.isWeakTitle("4. 제안서 및 입찰서류 제출 (접수마감일 14:00까지 도착 必)"));
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "4. 제안서 및 입찰서류 제출 (접수마감일 14:00까지 도착 必)",
                "1) 제안서", "· 제안서 원본 1부",
                "2) 계량평가 증빙자료", "3) 입찰참가신청서 1부", "5. 기타 사항"), dl());
        assertTrue(p.found);
        assertEquals(4, live(p).size());
        assertEquals("계량평가 증빙자료", live(p).get(2).name);
    }

    @Test
    public void 첨부서류_제목은_약한_제목이고_핵심_제목이_서류를_내면_쓰지_않는다() {
        SubmitDocRules.Parsed w = SubmitDocRules.parse(lines(
                "4. 첨부서류", "1) 정관 1부", "2) 법인등기부등본 1부", "5. 기타"), dl());
        assertEquals(2, live(w).size());
        SubmitDocRules.Parsed c = SubmitDocRules.parse(lines(
                "□ 제출서류", "○ 서류가 1부",
                "4. 첨부서류", "1) 정관 1부", "2) 등기부등본 1부", "3) 인감증명서 1부"), dl());
        assertEquals(1, live(c).size());
        assertEquals("서류가", live(c).get(0).name);
        assertFalse(SubmitDocRules.isWeakTitle("부속서류 및 첨부서류 각 1부"));   // 부수가 있으면 서류 줄
        assertFalse(SubmitDocRules.isWeakTitle("붙임 1. 첨부서류"));
    }

    @Test
    public void 쪽번호_줄은_부모_서류를_지우지_않는다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "가. 제출서류", "1) 업무제안서 15부", "- 2 -", "2) 입찰 참여 신청서 1부"), dl());
        assertEquals(2, live(p).size());
        assertEquals("15부", byName(p, "업무제안서").copies);
    }

    @Test
    public void 부수_있는_번호_서류_아래_형제_묶음_머리는_묶음이름이고_부모는_남는다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "2. 제출서류", "⑦ 선택 확인서 1부",
                "- 사업부서 제안서 평가 관련 서류 (⑧~⑩)",
                "⑧ 제안서 10부", "⑨ 제안서 PDF 파일이 담긴 USB 1개", "3. 기타"), dl());
        assertEquals(3, live(p).size());
        assertNull(byName(p, "선택 확인서").group);
        assertEquals("사업부서 제안서 평가 관련 서류", byName(p, "제안서").group);
    }

    @Test
    public void 부수_있는_서류_아래_USB_줄은_독립_서류이고_지참_문장은_안내다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "2. 제출서류",
                "2) 제안서 10부(원본1·사본9) 및 증빙서류·부속서류 일체",
                "- 제안서 원본의 전자파일이 저장된 USB 1개를 보관용으로 별도 제출",
                "- 접수 시 사용 인감 확인서 및 사용인감(도장)을 지참",
                "3) 서약서 1부"), dl());
        assertEquals(3, live(p).size());
        for (SubmitDocRules.Doc d : live(p)) assertFalse(d.name.contains("지참"));
        assertEquals(1, count(p.notes, SubmitDocRules.CAUTION));
    }

    @Test
    public void 부수가_붙은_줄과_문장_줄과_붙임_머리는_제목이_아니다() {
        assertFalse(SubmitDocRules.isTitle("2. 제안공고에서 정한 제출서류 각 1부"));
        assertFalse(SubmitDocRules.isTitle("두 승낙하고 구비서류를 첨부하여 입찰참가를 신청합니다."));
        assertFalse(SubmitDocRules.isTitle("붙임 1. 제출서류"));
        assertTrue(SubmitDocRules.isTitle("4. 제출서류 (원본 1부)"));
    }

    @Test
    public void 서식_안_붙임_제출서류_줄이_서류_수로_진짜_구역을_이기지_못한다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "라. 제출서류", "1) 참가신청서 1부", "2) 서약서 1부", "3) 위임장 1부",
                "마. 기타", "별지 2 참가신청서", "붙임 1. 사업자등록증 사본 1부",
                "2. 제안공고에서 정한 제출서류 각 1부",
                "1) 신용평가 등급", "2) 재무지표", "3) 금리", "4) 영업소", "5) 운영계획"), dl());
        assertEquals(3, live(p).size());
        assertEquals("참가신청서", live(p).get(0).name);
    }

    @Test
    public void 쪽번호가_글자에_붙은_목차_줄은_제목이_아니다() {
        assertFalse(SubmitDocRules.isTitle("Ⅵ. 제출서류 및 제출방법18"));
        assertTrue(SubmitDocRules.isTitle("Ⅵ 제출서류 및 입찰일정"));
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "목 차", "Ⅵ. 제출서류 및 제출방법18", "Ⅶ. 입찰일정 및 서류제출19",
                "Ⅵ 제출서류 및 입찰일정", "1. 입찰참가신청서 1부", "2. 사업자등록증 사본 1부", "Ⅶ 유의사항"), dl());
        assertEquals(2, live(p).size());
    }

    @Test
    public void 표_칸_목록의_조건_칸은_앞_서류의_비고이고_구분_칸_조건은_뒤_서류에_건다() {
        SubmitDocRules.Parsed p = SubmitDocRules.parse(lines(
                "1. 제출서류 목록", "구 분", "서 식", "비 고", "참가자격 관련 서류",
                "사업자등록증 사본 1부",
                "사용인감계 1부", "제8호", "해당 시",
                "제3자 제공 동의서 1부", "제13호", "해당시",
                "대리인", "제출시",
                "위임장 1부", "제14호",
                "재직증명서 및 4대보험가입증명원 각 1부",
                "2. 다음"), dl());
        assertEquals(5, live(p).size());
        assertNull(byName(p, "사업자등록증 사본").memo);
        assertEquals("해당 시", byName(p, "사용인감계").memo);
        assertEquals("제8호", byName(p, "사용인감계").form);
        assertEquals("해당시", byName(p, "제3자 제공 동의서").memo);
        assertEquals("대리인 제출시", byName(p, "위임장").memo);
        assertEquals("대리인 제출시", byName(p, "재직증명서 및 4대보험가입증명원").memo);
    }
}
