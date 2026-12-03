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
}
