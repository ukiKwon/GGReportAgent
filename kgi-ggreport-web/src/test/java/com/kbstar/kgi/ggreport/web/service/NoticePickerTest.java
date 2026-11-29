package com.kbstar.kgi.ggreport.web.service;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** NEXT 129 ⑤ — 공고 줄 6갈래 고르기(규칙·결정적). 사람·기관·번호는 모두 가상. */
public class NoticePickerTest {

    private static long far() {
        return System.nanoTime() + 30_000_000_000L;
    }

    private static NoticePicker.Picked pick(String... raw) {
        return NoticePicker.pick(Arrays.asList(raw), Collections.<String>emptyList(), false, far());
    }

    @Test
    public void 제목이_갈래를_정하고_본문_줄에_꼬리표를_붙인다() {
        NoticePicker.Picked p = pick("1. 공고 개요", "약정기간은 2027년 1월부터 2030년 12월까지");
        assertEquals(Arrays.asList("[개요] 약정기간은 2027년 1월부터 2030년 12월까지"), p.lines);
        assertEquals(Arrays.asList(NoticePicker.OVERVIEW), p.parts);
    }

    @Test
    public void 제목이_없으면_줄의_키워드로_여섯_갈래를_나눈다() {
        assertEquals(Arrays.asList("[사업 형태] 일반회계 및 특별회계 금고업무"), pick("가. 일반회계 및 특별회계 금고업무").lines);
        assertEquals(Arrays.asList("[거래 조건] 협력사업비 출연 방식은 매년 균등 분할"), pick("협력사업비 출연 방식은 매년 균등 분할").lines);
        assertEquals(Arrays.asList("[제약 요건] 참가자격: 은행법에 따른 은행"), pick("참가자격: 은행법에 따른 은행").lines);
        assertEquals(Arrays.asList("[평가 배점] 지역사회 기여 배점은 이십 점"), pick("지역사회 기여 배점은 이십 점").lines);
        assertEquals(Arrays.asList("[요구 금융 서비스] 전자금융 시스템 구축 지원"), pick("전자금융 시스템 구축 지원").lines);
        assertEquals(Arrays.asList("[개요] 약정기간은 삼 년"), pick("약정기간은 삼 년").lines);
    }

    @Test
    public void 연락처_서명_이메일_줄은_버린다() {
        NoticePicker.Picked p = pick("1. 공고 개요", "담당자: 김가상 주무관", "☎ 02-123-4567", "문의처 02)123-4567",
                "가상구청장 홍가상", "abc@example.com", "금고 지정 목적은 안정적 재정 운영");
        assertEquals(Arrays.asList("[개요] 금고 지정 목적은 안정적 재정 운영"), p.lines);
    }

    @Test
    public void 글자_사이가_벌어진_유선번호_줄도_버린다() {
        NoticePicker.Picked p = pick("1. 공고 개요", "접수 안내 0 1 0 1 2 3 4 5 6 7 8 입니다", "금고 지정 목적은 안정적 재정 운영");
        assertEquals(Arrays.asList("[개요] 금고 지정 목적은 안정적 재정 운영"), p.lines);
    }

    @Test
    public void 서식_별지_구역은_통째로_건너뛴다() {
        NoticePicker.Picked p = pick("[별지 제1호서식] 입찰참가신청서", "대표자 금고 협력사업비 출연 방식", "참가자격: 은행법에 따른 은행");
        assertTrue(p.lines.toString(), p.lines.isEmpty());
    }

    @Test
    public void 위원_명단_구역과_이름_행은_버린다() {
        NoticePicker.Picked a = pick("5. 심사위원회 구성", "위원장 | 홍길동 | 부구청장", "교수 | 김가상 | 가상대학교");
        assertTrue(a.lines.toString(), a.lines.isEmpty());

        // 명단 제목이 아니어도(평가 구역이 물려줘도) 이름 행은 버리고 숫자 있는 배점 행만 남는다
        NoticePicker.Picked b = pick("5. 평가위원 현황", "위원장 | 홍길동 | 부구청장", "배점 기준 | 30점");
        assertEquals(Arrays.asList("[평가 배점] 배점 기준 | 30점"), b.lines);

        assertTrue(NoticePicker.rosterRow("위원장 | 홍길동 | 부구청장"));
        assertTrue(NoticePicker.rosterRow("홍길동"));
        assertFalse(NoticePicker.rosterRow("금고 관리 능력 | 30"));
        assertFalse(NoticePicker.rosterRow("배점 | 평가위원"));
        assertFalse(NoticePicker.rosterRow("평가항목 | 배점"));
    }

    @Test
    public void 구역이_물려준_문장도_키워드나_숫자가_없으면_버린다_이름이_든_평가위원_줄() {
        NoticePicker.Picked p = pick("3. 평가 방법", "평가위원 홍길동(○○대 교수)");
        assertTrue(p.lines.toString(), p.lines.isEmpty());
        NoticePicker.Picked q = pick("3. 평가 방법", "지역사회 기여 배점은 이십 점");
        assertEquals(Arrays.asList("[평가 배점] 지역사회 기여 배점은 이십 점"), q.lines);
    }

    @Test
    public void 구역이_물려준_표_행은_키워드나_숫자가_있을_때만_받는다() {
        NoticePicker.Picked p = pick("3. 평가 항목 및 배점", "구분 | 내용 설명", "금고 관리 능력 | 30");
        assertEquals(Arrays.asList("[평가 배점] 금고 관리 능력 | 30"), p.lines);
    }

    @Test
    public void 개요_줄이_많아도_갈래_상한_4줄이고_같은_줄은_한_번만() {
        List<String> raw = new ArrayList<String>();
        raw.add("1. 공고 개요");
        for (String w : new String[]{"하나", "둘", "셋", "넷", "다섯", "여섯", "일곱", "여덟", "아홉", "열"}) raw.add("개요 설명 줄 " + w);
        NoticePicker.Picked p = NoticePicker.pick(raw, Collections.<String>emptyList(), false, far());
        assertEquals(4, p.lines.size());

        NoticePicker.Picked d = pick("1. 공고 개요", "약정기간 삼 년 설명", "약정기간 삼 년 설명");
        assertEquals(1, d.lines.size());
    }

    @Test
    public void 글자_상한_갈래별_꼬리표_포함() {
        List<String> raw = new ArrayList<String>();
        raw.add("1. 공고 개요");
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 20; i++) body.append("가나다라마바사아자차");   // 200자
        for (int i = 0; i < 6; i++) raw.add("줄" + i + body);
        NoticePicker.Picked p = NoticePicker.pick(raw, Collections.<String>emptyList(), false, far());
        assertEquals("개요 600자: 205자짜리 2줄까지", 2, p.lines.size());
    }

    @Test
    public void 여섯_갈래를_다_채워도_합계는_27줄_3600자_이하() {
        String[] heads = {"1. 공고 개요", "2. 업무범위", "3. 평가 항목 및 배점", "4. 요구사항", "5. 금리 및 협력사업", "6. 참가 자격 요건"};
        List<String> raw = new ArrayList<String>();
        for (String h : heads) {
            raw.add(h);
            for (int i = 0; i < 30; i++) {
                raw.add("항목 설명 문장 " + h.charAt(0) + "번 갈래 " + i + "번째 내용을 길게 풀어서 적은 가상의 줄이며 길이를 늘리기 위해 반복합니다 반복합니다");
            }
        }
        NoticePicker.Picked p = NoticePicker.pick(raw, Collections.<String>emptyList(), false, far());
        assertNotNull(p);
        int chars = 0;
        for (String s : p.lines) chars += s.length();
        assertTrue("줄 " + p.lines.size(), p.lines.size() <= NoticePicker.MAX_LINES);
        assertTrue("글자 " + chars, chars <= NoticePicker.MAX_CHARS);
        assertEquals("여섯 갈래 모두", NoticePicker.PARTS, p.parts);
    }

    @Test
    public void 요약서_배점이_있으면_배점_줄은_읽지_않고_파일_배점_행이_있으면_그것이_먼저다() {
        List<String> raw = Arrays.asList("3. 평가 항목 및 배점", "지역사회 기여 배점은 이십 점");
        NoticePicker.Picked skip = NoticePicker.pick(raw, Collections.<String>emptyList(), true, far());
        assertTrue(skip.lines.toString(), skip.lines.isEmpty());

        List<String> rows = Arrays.asList("평가항목 | 배점", "금고 관리 능력 | 30");
        NoticePicker.Picked file = NoticePicker.pick(raw, rows, false, far());
        assertEquals(Arrays.asList("[평가 배점] 평가항목 | 배점", "[평가 배점] 금고 관리 능력 | 30"), file.lines);
        assertTrue(file.scoringFromFile);

        NoticePicker.Picked ignored = NoticePicker.pick(raw, rows, true, far());
        assertTrue(ignored.lines.isEmpty());
        assertFalse(ignored.scoringFromFile);
    }

    @Test
    public void 같은_입력이면_같은_출력이고_마감이_지났으면_null() {
        List<String> raw = Arrays.asList("1. 공고 개요", "약정기간은 삼 년", "참가자격: 은행법에 따른 은행");
        NoticePicker.Picked a = NoticePicker.pick(raw, Collections.<String>emptyList(), false, far());
        NoticePicker.Picked b = NoticePicker.pick(raw, Collections.<String>emptyList(), false, far());
        assertEquals(a.lines, b.lines);
        assertNull(NoticePicker.pick(raw, Collections.<String>emptyList(), false, System.nanoTime() - 1));
    }
}
