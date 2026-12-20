package com.kbstar.kgi.ggreport.web.service;

import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * 12-12 주요일정 엑셀 — 만든 파일을 POI 로 다시 읽어 제목·메타(보는 범위 없음)·머리·글꼴 이름·병합·인쇄 설정·0건·거르기를 확인한다.
 * Spring 없이 순수 JUnit(가상 데이터만).
 */
public class EventSchedXlsxTest {

    private static final String TODAY = "2026-12-12";

    private static Map<String, Object> ev(String cd, String date, String time, String place, String inst, String ceo, String exec, String dept,
                                          List<String> deptNames, String status, String my) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("event_cd", cd);
        m.put("plan_date", date);
        m.put("start_time", time);
        m.put("place", place);
        m.put("institution_name", inst);
        m.put("assignee_names", Arrays.asList("A대리", "B과장"));
        m.put("attend_ceo", ceo);
        m.put("attend_exec_head", exec);
        m.put("attend_dept_head", dept);
        m.put("attend_dept_names", deptNames);
        m.put("modified_on", date == null ? null : "2026-12-10");
        m.put("event_status", status);
        m.put("my_attend", my);
        m.put("memo", "가상 메모");
        return m;
    }

    private static Map<String, Object> body() {
        List<Object> rows = new ArrayList<Object>();
        List<String> two = Arrays.asList("기관영업부", "기관사업부");
        rows.add(ev("FIN_COMMITTEE", "2026-12-03", "10:00", "본점 12층 회의실", "동작구청", "ATTEND", "ATTEND", "ATTEND", Arrays.asList("기관영업부"), "SCHEDULED", "ATTEND"));
        rows.add(ev("BIZ_COMMITTEE", "2026-12-15", "14:00", "본점 12층 회의실", "노원구청", "ATTEND", "ATTEND", "ATTEND", two, "SCHEDULED", "ATTEND"));
        rows.add(ev("BOARD", "2026-12-15", "16:30", "=SUM(A1)", "노원구청", "ATTEND", "ABSENT", "UNSET", Arrays.<String>asList(), "CANCELLED", "UNSET"));
        rows.add(ev("PT", "2026-12-18", null, null, "도봉구청", "PENDING", "ATTEND", "ATTEND", Arrays.<String>asList(), "SCHEDULED", "PENDING"));
        ((Map<String, Object>) rows.get(3)).put("pt_owner_names", Arrays.asList("C사원", "D대리"));   // 12-20 K열 '비고' — PT 줄만 이 값을 쓴다
        ((Map<String, Object>) rows.get(2)).put("pt_owner_names", Arrays.asList("E주임"));            // PT 가 아닌 줄의 값은 엑셀에 나가지 않는다
        rows.add(ev("CEREMONY", "2027-01-08", "15:00", "교육청 본관", "서울특별시교육청", "UNSET", "UNSET", "UNSET", Arrays.<String>asList(), "SCHEDULED", "UNSET"));
        rows.add(ev("BIZ_COMMITTEE", null, null, null, "광진구청", "UNSET", "UNSET", "UNSET", Arrays.<String>asList(), "SCHEDULED", "UNSET"));
        rows.add(ev("RATE_PRE", "2026-12-20", "09:00", "숨김", "숨김기관", "UNSET", "UNSET", "UNSET", Arrays.<String>asList(), "SCHEDULED", "UNSET"));
        Map<String, Object> b = new LinkedHashMap<String, Object>();
        b.put("today", TODAY);
        b.put("from", "2026-12-01");
        b.put("to", "2027-02-28");
        b.put("rows", rows);
        return b;
    }

    private static XSSFSheet read(byte[] bytes) throws Exception {
        XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes));
        assertEquals(1, wb.getNumberOfSheets());
        assertEquals("주요일정", wb.getSheetName(0));
        return wb.getSheetAt(0);
    }

    private static String txt(XSSFSheet sh, int r, int c) {
        Row row = sh.getRow(r);
        Cell cell = row == null ? null : row.getCell(c);
        return cell == null || cell.getCellType() == CellType.BLANK ? "" : cell.getStringCellValue();
    }

    private static boolean merged(XSSFSheet sh, String ref) {
        for (CellRangeAddress a : sh.getMergedRegions()) { if (ref.equals(a.formatAsString())) { return true; } }
        return false;
    }

    private static String font(XSSFSheet sh, int r, int c) {
        return sh.getRow(r).getCell(c).getCellStyle().getFont().getFontName();
    }

    @Test
    public void 제목_메타_머리_묶음_병합_모양() throws Exception {
        XSSFSheet sh = read(EventSchedXlsx.build(body(), new EventSchedXlsx.Opt()));
        assertEquals("주요 일정", txt(sh, 0, 0));
        assertEquals("조회 기간 2026-12-01 ~ 2027-02-28   행사 6건", txt(sh, 1, 0));   // 숨김 행사(RATE_PRE) 제외
        assertFalse("보는 범위는 넣지 않는다", txt(sh, 1, 0).contains("보는 범위"));
        assertEquals("2026-12-12 기준", txt(sh, 1, 7));
        assertTrue(merged(sh, "A1:K1") && merged(sh, "A2:G2") && merged(sh, "H2:K2"));
        assertEquals(30f, sh.getRow(0).getHeightInPoints(), 0.01f);
        assertEquals(6f, sh.getRow(2).getHeightInPoints(), 0.01f);
        // 2단 머리 4–5행
        assertEquals("날짜", txt(sh, 3, 0));
        assertEquals("참석", txt(sh, 3, 6));
        assertEquals("대표", txt(sh, 4, 6));
        assertEquals("본부장", txt(sh, 4, 7));
        assertEquals("부장", txt(sh, 4, 8));
        assertEquals("수정일자", txt(sh, 3, 9));
        assertEquals("비고", txt(sh, 3, 10));
        assertTrue(merged(sh, "A4:A5") && merged(sh, "F4:F5") && merged(sh, "J4:J5") && merged(sh, "K4:K5") && merged(sh, "G4:I4"));
        // 몸통: 월 묶음 → 날짜 → 행
        assertEquals("2026년 12월 (4건)", txt(sh, 5, 0));
        assertEquals("2026-12-03 (목)", txt(sh, 6, 0));
        assertEquals("2026-12-15 (화)", txt(sh, 7, 0));
        assertEquals("", txt(sh, 8, 0));
        assertTrue("같은 날 날짜 칸 세로 병합", merged(sh, "A8:A9"));
        assertTrue(merged(sh, "A6:K6"));
        assertEquals("2027년 1월 (1건)", txt(sh, 10, 0));
        assertEquals("날짜 확인 필요 (1건)", txt(sh, 12, 0));
        assertEquals("확인 필요", txt(sh, 13, 0));
        assertEquals(13, sh.getLastRowNum());
    }

    @Test
    public void 값_표기_빈값_붉은글자_굵게_수식없음() throws Exception {
        XSSFSheet sh = read(EventSchedXlsx.build(body(), new EventSchedXlsx.Opt()));
        // 12-15 첫 줄(출연금심의위원회) — 부장 칸 부서 이름 전부, 담당 이름 전부
        assertEquals("출연금심의위원회", txt(sh, 7, 2));
        assertEquals("A대리, B과장", txt(sh, 7, 4));
        assertEquals("기관영업부, 기관사업부", txt(sh, 7, 8));
        assertEquals("2026-12-10", txt(sh, 7, 9));
        // 12-20 K열 '비고' — PT 줄만 이름, 나머지는 '—' 가 아니라 빈 칸
        assertEquals("C사원, D대리", txt(sh, 9, 10));
        assertEquals("", txt(sh, 7, 10));
        assertEquals("PT 가 아닌 줄의 값은 나가지 않는다", "", txt(sh, 8, 10));
        assertEquals("", txt(sh, 13, 10));
        // 취소 + 장소가 '=' 로 시작해도 글자 그대로
        assertEquals("이사회 (취소)", txt(sh, 8, 2));
        assertEquals("=SUM(A1)", txt(sh, 8, 5));
        assertEquals("불참", txt(sh, 8, 7));
        assertEquals("—", txt(sh, 8, 8));
        // 날짜는 있는데 시간·장소 없음 → 미기입(붉은 글자)
        assertEquals("미기입", txt(sh, 9, 1));
        assertEquals("미기입", txt(sh, 9, 5));
        assertTrue(redOf(sh, 9, 1) && redOf(sh, 9, 5) && redOf(sh, 8, 2));
        assertFalse(redOf(sh, 8, 7));   // 불참은 붉게 하지 않는다
        // 날짜 없는 줄: 확인 필요(붉은 글자)·시간·장소·수정일자 —
        assertTrue(redOf(sh, 13, 0));
        assertEquals("—", txt(sh, 13, 1));
        assertEquals("—", txt(sh, 13, 5));
        assertEquals("—", txt(sh, 13, 9));
        // 모든 값은 문자열 셀(수식 없음)
        for (Row r : sh) {
            for (Cell c : r) { assertTrue(c.getCellType() == CellType.STRING || c.getCellType() == CellType.BLANK); }
        }
        // 메모는 파일 어디에도 없다
        for (Row r : sh) { for (Cell c : r) { assertFalse(c.toString().contains("가상 메모")); } }
    }

    private static boolean redOf(XSSFSheet sh, int r, int c) {
        XSSFFont f = (XSSFFont) sh.getRow(r).getCell(c).getCellStyle().getFont();
        return f.getXSSFColor() != null && f.getXSSFColor().getARGBHex().endsWith("BD2C0F");
    }

    @Test
    public void 글꼴_이름과_열폭_행높이() throws Exception {
        XSSFSheet sh = read(EventSchedXlsx.build(body(), new EventSchedXlsx.Opt()));
        assertEquals("KB금융 제목체 Bold", font(sh, 0, 0));                 // 제목(1행)
        assertEquals("KB금융 본문체 Light", font(sh, 1, 0));                // 메타
        assertEquals("KB금융 본문체 Bold", font(sh, 3, 0));                 // 머리
        assertEquals("KB금융 본문체 Bold", font(sh, 4, 6));
        assertEquals("KB금융 본문체 Bold", font(sh, 5, 0));                 // 묶음 줄
        assertEquals("KB금융 본문체 Light", font(sh, 6, 2));                // 본문
        assertEquals("KB금융 본문체 Bold", font(sh, 6, 6));                 // 참석(굵게)
        assertEquals("KB금융 본문체 Light", font(sh, 8, 7));                // 불참은 보통
        assertEquals(16, ((XSSFFont) sh.getRow(0).getCell(0).getCellStyle().getFont()).getFontHeightInPoints());
        int[] w = {15, 7, 18, 24, 14, 26, 7, 7, 20, 12};
        for (int c = 0; c < w.length; c++) { assertEquals(w[c] * 256, sh.getColumnWidth(c)); }
        assertEquals(20f, sh.getRow(6).getHeightInPoints(), 0.01f);
        assertEquals("부서 둘이 한 줄에 안 들어가면 2줄 높이", 34f, sh.getRow(7).getHeightInPoints(), 0.01f);
        assertEquals(2, EventSchedXlsx.lineCount("기관영업부, 기관사업부", 20));
        assertEquals(1, EventSchedXlsx.lineCount("기관영업부", 20));
    }

    @Test
    public void 인쇄_틀고정_눈금선() throws Exception {
        XSSFSheet sh = read(EventSchedXlsx.build(body(), new EventSchedXlsx.Opt()));
        assertFalse(sh.isDisplayGridlines());
        assertEquals(5, sh.getPaneInformation().getHorizontalSplitTopRow());
        assertTrue(sh.getPrintSetup().getLandscape());
        assertEquals(9, sh.getPrintSetup().getPaperSize());   // A4
        assertTrue(sh.getFitToPage());
        assertEquals(1, sh.getPrintSetup().getFitWidth());
        assertEquals(0, sh.getPrintSetup().getFitHeight());
        assertTrue(sh.getHorizontallyCenter());
        CellRangeAddress rep = sh.getRepeatingRows();
        assertEquals(3, rep.getFirstRow());
        assertEquals(4, rep.getLastRow());
        assertEquals("주요 일정 (2026-12-12 기준)", sh.getFooter().getLeft());
        assertTrue(sh.getFooter().getCenter().contains("&P") && sh.getFooter().getCenter().contains("&N"));
        assertEquals("", sh.getFooter().getRight());
    }

    @Test
    public void 영건이면_머리와_빈_행_한_줄() throws Exception {
        EventSchedXlsx.Opt o = new EventSchedXlsx.Opt();
        o.kind = "PT";
        o.mine = true;   // PT 중 참석 행사만 → 없음
        XSSFSheet sh = read(EventSchedXlsx.build(body(), o));
        assertEquals("조회 기간 2026-12-01 ~ 2027-02-28   행사 0건", txt(sh, 1, 0));
        assertEquals("날짜", txt(sh, 3, 0));
        assertEquals(5, sh.getLastRowNum());
        assertEquals("", txt(sh, 5, 0));
        assertEquals("", txt(sh, 5, 2));
        assertEquals(5, sh.getRow(5).getFirstCellNum() + 5);   // 빈 행도 칸(서식)은 있다
        assertNotEquals(null, sh.getRow(5).getCell(9));
    }

    @Test
    public void 거르기_종류_지난행사제외_참석만_정렬방향() throws Exception {
        EventSchedXlsx.Opt kind = new EventSchedXlsx.Opt();
        kind.kind = "BIZ_COMMITTEE";
        XSSFSheet a = read(EventSchedXlsx.build(body(), kind));
        assertEquals("조회 기간 2026-12-01 ~ 2027-02-28   행사 2건", txt(a, 1, 0));

        EventSchedXlsx.Opt past = new EventSchedXlsx.Opt();
        past.pastEx = true;   // 오늘(12-12) 앞 날짜(12-03) 제외, 날짜 없는 줄은 남는다
        XSSFSheet b = read(EventSchedXlsx.build(body(), past));
        assertEquals("조회 기간 2026-12-01 ~ 2027-02-28   행사 5건", txt(b, 1, 0));
        assertEquals("2026년 12월 (3건)", txt(b, 5, 0));
        assertEquals("2026-12-15 (화)", txt(b, 6, 0));

        EventSchedXlsx.Opt mine = new EventSchedXlsx.Opt();
        mine.mine = true;   // my_attend == ATTEND 인 줄만
        XSSFSheet c = read(EventSchedXlsx.build(body(), mine));
        assertEquals("조회 기간 2026-12-01 ~ 2027-02-28   행사 2건", txt(c, 1, 0));

        EventSchedXlsx.Opt desc = new EventSchedXlsx.Opt();
        desc.desc = true;   // 먼 날짜 먼저, 날짜 없는 줄은 맨 아래
        XSSFSheet d = read(EventSchedXlsx.build(body(), desc));
        assertEquals("2027년 1월 (1건)", txt(d, 5, 0));
        assertEquals("2027-01-08 (금)", txt(d, 6, 0));
        assertEquals("2026년 12월 (4건)", txt(d, 7, 0));
        assertEquals("2026-12-18 (금)", txt(d, 8, 0));
        assertEquals("날짜 확인 필요 (1건)", txt(d, 12, 0));
        assertEquals("확인 필요", txt(d, 13, 0));
    }

    @Test
    public void 종류_값_검사() {
        assertTrue(EventSchedXlsx.validKind("all") && EventSchedXlsx.validKind("PT") && EventSchedXlsx.validKind("CEREMONY"));
        assertFalse(EventSchedXlsx.validKind("RATE_PRE") || EventSchedXlsx.validKind("x") || EventSchedXlsx.validKind(""));
    }
}
