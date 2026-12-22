package com.kbstar.kgi.ggreport.web.support;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** PDF 평가표(LINES)의 머리 줄 고르기와 합계 읽기(12-11 샘플 7건 보강). 순수 함수 — 가상 문구. */
public class ScoringTablePdfLinesTest {

    private static List<List<String>> rows(String... lines) {
        List<List<String>> out = new ArrayList<List<String>>();
        for (String s : lines) {
            out.add(new ArrayList<String>(Collections.singletonList(s)));
        }
        return out;
    }

    @Test
    public void 문장_줄은_표_머리가_아니다() {
        String[] lines = {
                "ㅇ 정량평가 부문은 주관부서에서 제안서 배점기준표에 따라서 평가",
                "평가부문 평가항목 세부 평가 내용 배점 평가방법"};
        assertEquals(1, ScoringTable.headAt(lines));
    }

    @Test
    public void 제목_줄_다음의_머리_줄을_고른다() {
        String[] lines = {"7. 평가항목 및 배점기준", "평 가 항 목 배 점"};
        assertEquals(0, ScoringTable.headAt(lines));
    }

    @Test
    public void 머리_줄이_없으면_마이너스_일() {
        assertEquals(-1, ScoringTable.headAt(new String[]{"일반 문장입니다", "다른 줄"}));
    }

    @Test
    public void 합계_줄의_첫_숫자를_읽는다() {
        assertEquals(Integer.valueOf(100), ScoringTable.totalOfLines(
                rows("7. 평가항목 및 배점기준", "계 100", "1. 신용도 25")));
        assertEquals(Integer.valueOf(100), ScoringTable.totalOfLines(rows("합   계 | 100 | 100")));
    }

    private static List<String[]> page(String... lines) {
        List<String[]> pages = new ArrayList<String[]>();
        pages.add(lines);
        return pages;
    }

    @Test
    public void 문장형_배점한도_줄이_앞에_있어도_머리줄_표를_잡는다() {
        ScoringTable.Result r = ScoringTable.fromPageLines(page(
                "ㅇ 심사 결과 배점한도(100점)의 80% 이상인 자 중에서 협상",
                "ㅇ 아래 표에 따른다",
                "가. 평가항목별 기준(정량 30점 + 정성 70점)",
                "평가부문 평가항목 세부 내용 배점 평가",
                "신뢰 o 가상 지표 하나 30 정량①",
                "서비스 o 가상 지표 둘 40 정성❶",
                "지원 o 가상 지표 셋 30 정성❷",
                "합계 100",
                "다. 다른 장 제목"));
        assertEquals("LINES", r.getKind());
        assertEquals("평가부문 평가항목 세부 내용 배점 평가", r.getRows().get(0).get(0));
        assertEquals(5, r.getRows().size());   // 머리 + 3행 + 합계, 새 장 제목은 뺀다
        assertEquals(Integer.valueOf(100), r.getTotal());
    }

    @Test
    public void 목차_줄은_시작점이_아니고_본문_표를_잡는다() {
        ScoringTable.Result r = ScoringTable.fromPageLines(page(
                "1. 평가항목 및 배점기준 ------ 10",
                "2. 기타 안내 ------ 12",
                "Ⅲ 평가 기준",
                "평가항목 세부 배점 비고",
                "가. 항목 가상 하나 50 정량",
                "나. 항목 가상 둘 50 정성",
                "계 100"));
        assertEquals("평가항목 세부 배점 비고", r.getRows().get(0).get(0));
        assertEquals(Integer.valueOf(100), r.getTotal());
        assertEquals(-1, ScoringTable.headAt(new String[]{"1. 평가항목 및 배점기준 …… 12"}));
    }

    @Test
    public void 부문_소계의_합이_백이면_합계로_쓴다() {
        ScoringTable.Result r = ScoringTable.fromPageLines(page(
                "평가부문 평가항목 배점 비고",
                "1. 가상 부문 하나 소 계 40",
                "- 지표 갑 20 정량",
                "- 지표 을 20 정량",
                "2. 가상 부문 둘 소 계 60",
                "- 지표 병 60 정성"));
        assertEquals(Integer.valueOf(100), r.getTotal());
    }

    @Test
    public void 머리_제목의_정량_정성_합과_소계_합이_같으면_합계() {
        List<List<String>> rows = rows("재무 (30점)", "o 지표 15 정량", "서비스 (20점)", "o 지표 10 정성");
        assertEquals(Integer.valueOf(50), ScoringTable.totalOfLines(rows, "(정량 30점 + 정성 20점)"));
        assertNull(ScoringTable.totalOfLines(rows, "(정량 30점 + 정성 30점)"));
    }

    @Test
    public void 열이름_머리가_없으면_정량_정성_줄이_연달은_곳을_잡는다() {
        ScoringTable.Result r = ScoringTable.fromPageLines(page(
                "일반 안내 문장",
                "o 지표 갑 10 정량①",
                "o 지표 을 20 정량②",
                "o 지표 병 30 정성❶",
                "o 지표 정 40 정성❷"));
        assertEquals("o 지표 갑 10 정량①", r.getRows().get(0).get(0));
    }

    @Test
    public void 배점_줄이_없는_안내문은_결과가_없다() {
        assertNull(ScoringTable.fromPageLines(page(
                "※ 평가항목의 식별이 용이하도록 표시한다",
                "배점 및 평가항목 안내",
                "ㅇ 가상 안내 문장 하나",
                "ㅇ 가상 안내 문장 둘",
                "ㅇ 가상 안내 문장 셋")));
    }

    @Test
    public void 배점_줄이_모자란_목차_후보는_버리고_본문_표를_잡는다() {
        List<String[]> pages = new ArrayList<String[]>();
        pages.add(new String[]{
                "1. 평가항목 및 배점기준 | 2. 세부 평가항목 및 방법",
                "---- 10",
                "ㅇ 가상 사업개요 문장 하나",
                "ㅇ 가상 사업개요 문장 둘"});
        pages.add(new String[]{
                "1. 평가항목 및 배점기준",
                "평가항목 세부 배점 비고",
                "(단위: 점)",
                "가. 항목 가상 하나 50 정량",
                "나. 항목 가상 둘 50 정성",
                "합 계 100"});
        ScoringTable.Result r = ScoringTable.fromPageLines(pages);
        assertEquals(2, r.getPage());
        assertEquals(Integer.valueOf(100), r.getTotal());
    }

    @Test
    public void 쪽을_넘는_표는_다음_쪽까지_이어_붙여_합계를_읽는다() {
        List<String[]> pages = new ArrayList<String[]>();
        pages.add(new String[]{
                "평가부문 평가항목 세부 배점 비고",
                "가. 항목 가상 하나 30 정량",
                "나. 항목 가상 둘 30 정량",
                "다. 항목 가상 셋 20 정성"});
        pages.add(new String[]{
                "라. 항목 가상 넷 10 정성",
                "마. 항목 가상 다섯 10 정성",
                "합 계 100"});
        ScoringTable.Result r = ScoringTable.fromPageLines(pages);
        assertEquals(1, r.getPage());
        assertEquals(Integer.valueOf(100), r.getTotal());
    }

    @Test
    public void 칸_꼴_부문_소계의_합이_백이면_합계이고_글자에_붙은_세부_배점은_뺀다() {
        List<List<String>> rows = rows(
                "일반현황 | (16점)",
                "(34점) - 가상 정기예금(2점) | - 가상 예금(2점)",
                "결과(3점)",
                "관리 | (20점)",
                "(10점) 시스템",
                "(20점)");
        assertEquals(Integer.valueOf(100), ScoringTable.totalOfLines(rows));
    }

    @Test
    public void 계로_시작하는_다른_낱말은_합계가_아니다() {
        assertNull(ScoringTable.totalOfLines(rows("계획 수립 10", "소 계 20")));
        assertNull(ScoringTable.totalOfLines(Arrays.asList(Collections.<String>emptyList())));
    }

    @Test
    public void 점선_없는_목차_줄은_표_머리가_아니다() {
        ScoringTable.Result r = ScoringTable.fromPageLines(page(
                "목 차", "5. 비용 부담 11", "6. 제안서 평가항목 및 세부 평가기준 12", "Ⅳ. 별지 서식 17",
                "구분 항목 세부 평가 요소 배점 부문",
                "· 지표 갑 3 정량", "· 지표 을 3 정량", "· 지표 병 5 정량", "합계 100"));
        assertEquals("구분 항목 세부 평가 요소 배점 부문", r.getRows().get(0).get(0));
        assertEquals(Integer.valueOf(100), r.getTotal());
    }

    @Test
    public void 괄호_배점_줄에서_표가_끊기지_않는다() {
        ScoringTable.Result r = ScoringTable.fromPageLines(page(
                "평가부문 평가항목 세부 배점 비고",
                "가. 지표 갑 30 정량", "나. 지표 을 30 정량", "다. 지표 병 20 정성",
                "라. 지표 정 (10)", "마. 지표 무 (10)", "합계 100", "5. 다른 장 제목"));
        assertEquals(7, r.getRows().size());
        assertEquals(Integer.valueOf(100), r.getTotal());
    }

    @Test
    public void 번호만_있는_큰_제목도_다음_번호이고_배점이_이어지면_표_안이다() {
        ScoringTable.Result r = ScoringTable.fromPageLines(page(
                "평가항목 세부 배점 비고",
                "1. 가상 부문 하나", "가. 지표 갑 (8)", "나. 지표 을 (7)", "다. 지표 병 (5)", "소 계 20",
                "2. 가상 부문 둘", "가. 지표 정 (6)", "나. 지표 무 (4)", "소 계 10", "합계 30",
                "다. 다른 장 제목"));
        assertEquals(11, r.getRows().size());
        assertEquals("2. 가상 부문 둘", r.getRows().get(6).get(0));
        assertEquals(Integer.valueOf(30), r.getTotal());
    }

    @Test
    public void 참고와_평가기준_상자_제목에서_표가_끝난다() {
        String[] head = {"평가부문 평가항목 세부 배점 비고", "가. 지표 갑 40 정량", "나. 지표 을 30 정량", "다. 지표 병 30 정성", "합계 100"};
        ScoringTable.Result a = ScoringTable.fromPageLines(page(cat(head, "참고1 계량지표 평가 기준", "BIS기준 4", "AAA 5")));
        assertEquals(5, a.getRows().size());
        ScoringTable.Result b = ScoringTable.fromPageLines(page(cat(head, "□ 계량지표 평가기준", "BIS기준 4", "AAA 5")));
        assertEquals(5, b.getRows().size());
        ScoringTable.Result c = ScoringTable.fromPageLines(page(
                "평가부문 평가항목 세부 배점 비고", "가. 지표 갑 40 정량", "나. 지표 을 30 정량", "다. 지표 병 30 정성",
                "□ 참고 안내 사항", "합계 100"));
        assertEquals(6, c.getRows().size());   // 키워드 없는 '□' 줄은 끊지 않는다
    }

    private static String[] cat(String[] a, String... b) {
        String[] out = new String[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    @Test
    public void 줄_끝_총점_칸은_합계이고_줄_중간_부문_합계는_아니다() {
        assertEquals(Integer.valueOf(100), ScoringTable.totalOfLines(rows("· 외화 수수료 계량 5 | 총점 100")));
        assertNull(ScoringTable.totalOfLines(rows("신용도 합계 25", "소 계 20")));
    }

    /** NEXT 164 — PDF 한 줄이 아주 길고 공백이 많아도(ReDoS 모양) 줄 길이 상한·공백 접기 뒤에 짧게 끝난다. */
    @Test(timeout = 10000)
    public void 긴_공백_줄은_공백을_접고_상한으로_자른_뒤_정규식에_넘긴다() {
        StringBuilder sb = new StringBuilder("배점 ");
        for (int i = 0; i < 20000; i++) {
            sb.append("1").append("           　   ");   // 숫자 + 긴 공백 반복
        }
        sb.append("x");
        String[] out = ScoringTable.bounded(new String[]{sb.toString(), "", "  가상 항목   30  정량  "});
        assertEquals(3, out.length);
        assertEquals(true, out[0].length() <= ScoringTable.MAX_PDF_LINE);
        assertEquals(false, out[0].contains("  "));
        assertEquals("", out[1]);
        assertEquals("가상 항목 30 정량", out[2]);
        ScoringTable.fromPageLines(page(out));   // 시간 제한 안에 끝나기만 하면 된다
    }
}
