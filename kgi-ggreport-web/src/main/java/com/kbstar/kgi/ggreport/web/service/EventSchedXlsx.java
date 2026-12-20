package com.kbstar.kgi.ggreport.web.service;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PaperSize;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 12-12 주요일정 엑셀(xlsx) 내려받기 — 보고용 일정표(디자인 A안, handoff/agents/design-reviewer/2026-12-12_1935_ad8289e4.md).
 * 줄·순서는 화면(eventsched.js es.filterRows·eh.groupEvents)과 같다: 숨김 행사(RATE_PRE) 제외 → 종류 → 지난 행사 제외 → 참석 행사만 → 같은 날 묶음(정렬 방향), 날짜 없는 줄은 맨 아래.
 * 모든 값은 문자열 셀(수식 없음 — '=' 로 시작하는 장소도 실행되지 않는다). 메모·보는 범위·D-day·둘째 시트 없음. 글꼴은 이름만 지정한다(파일에 담지 않음).
 * 입력 rows 는 ExecHomeService.manageEvents 의 응답 행 그대로(사번·메모는 쓰지 않는다).
 */
public final class EventSchedXlsx {

    public static final String SHEET = "주요일정";
    public static final String FONT_TITLE = "KB금융 제목체 Bold";
    public static final String FONT_BODY = "KB금융 본문체 Light";
    public static final String FONT_BOLD = "KB금융 본문체 Bold";
    public static final String MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    public static final String DASH = "—";
    /** 행사 코드 → 이름(화면 eh.EVENT_LABEL 과 같다). 순서 = 화면 행사 종류 단추. */
    static final Map<String, String> LABEL = new LinkedHashMap<String, String>();
    static {
        LABEL.put("FIN_COMMITTEE", "금리승인");
        LABEL.put("BIZ_COMMITTEE", "출연금심의위원회");
        LABEL.put("BOARD", "이사회");
        LABEL.put("PT", "제안발표(PT)");
        LABEL.put("CEREMONY", "협약식");
    }
    private static final String HIDDEN = "RATE_PRE";
    private static final String WD = "월화수목금토일";
    /** 열 폭(문자 수). A 날짜 · B 시간 · C 행사 · D 기관 · E 담당 · F 장소 · G 대표 · H 본부장 · I 부장 · J 수정일자 · K 비고(12-20 PT 담당자). */
    static final int[] WIDTH = {15, 7, 18, 24, 14, 26, 7, 7, 20, 12, 16};
    private static final int COLS = WIDTH.length;
    private static final int HEAD1 = 3, HEAD2 = 4, FIRST = 5;   // 0 기준 행 번호 = 엑셀 4·5행(머리), 6행부터 몸통
    private static final int E_L = 1, E_R = 2, E_T = 4, E_B = 8;   // 굵은 바깥 선 방향

    /** 거르기 조건 — 화면의 행사 종류·지난 행사 제외·참석 행사만·정렬 방향. */
    public static final class Opt {
        public String kind = "all";
        public boolean pastEx;
        public boolean mine;
        public boolean desc;
    }

    private EventSchedXlsx() {
    }

    public static boolean validKind(String k) {
        return "all".equals(k) || LABEL.containsKey(k);
    }

    /** 화면과 같은 거르기. today = yyyy-MM-dd. */
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> filter(Object rowsObj, Opt o, String today) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        if (!(rowsObj instanceof List)) { return out; }
        for (Object x : (List<Object>) rowsObj) {
            if (!(x instanceof Map)) { continue; }
            Map<String, Object> e = (Map<String, Object>) x;
            String cd = str(e.get("event_cd"));
            if (HIDDEN.equals(cd)) { continue; }
            if (o.kind != null && !"all".equals(o.kind) && !o.kind.equals(cd)) { continue; }
            String d = ymd(e.get("plan_date"));
            if (o.pastEx && !d.isEmpty() && d.compareTo(today) < 0) { continue; }
            if (o.mine && !"ATTEND".equals(str(e.get("my_attend")))) { continue; }
            out.add(e);
        }
        return out;
    }

    /** 같은 날 묶음(날짜 순, 방향 적용). 날짜 없는 줄은 키 "" 로 맨 아래. 묶음 안은 들어온 순서(서버 정렬)를 지킨다. */
    static LinkedHashMap<String, List<Map<String, Object>>> group(List<Map<String, Object>> list, boolean desc) {
        Map<String, List<Map<String, Object>>> by = new HashMap<String, List<Map<String, Object>>>();
        List<Map<String, Object>> undated = new ArrayList<Map<String, Object>>();
        TreeSet<String> keys = new TreeSet<String>();
        for (Map<String, Object> e : list) {
            String d = ymd(e.get("plan_date"));
            if (d.isEmpty()) { undated.add(e); continue; }
            List<Map<String, Object>> g = by.get(d);
            if (g == null) { g = new ArrayList<Map<String, Object>>(); by.put(d, g); keys.add(d); }
            g.add(e);
        }
        LinkedHashMap<String, List<Map<String, Object>>> out = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (String k : desc ? keys.descendingSet() : keys) { out.put(k, by.get(k)); }
        if (!undated.isEmpty()) { out.put("", undated); }
        return out;
    }

    public static byte[] build(Map<String, Object> body, Opt o) throws IOException {
        String today = ymd(body.get("today"));
        String from = ymd(body.get("from")), to = ymd(body.get("to"));
        List<Map<String, Object>> list = filter(body.get("rows"), o, today);
        LinkedHashMap<String, List<Map<String, Object>>> groups = group(list, o.desc);

        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Styles st = new Styles(wb);
            XSSFSheet sh = wb.createSheet(SHEET);
            sh.setDisplayGridlines(false);
            for (int c = 0; c < COLS; c++) { sh.setColumnWidth(c, WIDTH[c] * 256); }

            // 1행 제목 · 2행 메타(조회 기간·건수 / 기준일) · 3행 6pt 빈 줄
            XSSFRow r0 = sh.createRow(0);
            r0.setHeightInPoints(30f);
            for (int c = 0; c < COLS; c++) { r0.createCell(c).setCellStyle(st.get('T', false, false, 'L', false, false, 0)); }
            r0.getCell(0).setCellValue("주요 일정");
            sh.addMergedRegion(new CellRangeAddress(0, 0, 0, COLS - 1));
            XSSFRow r1 = sh.createRow(1);
            r1.setHeightInPoints(20f);
            for (int c = 0; c < COLS; c++) { r1.createCell(c).setCellStyle(st.get('L', false, false, c < 7 ? 'L' : 'R', false, false, 0)); }
            r1.getCell(0).setCellValue("조회 기간 " + (from.isEmpty() ? DASH : from) + " ~ " + (to.isEmpty() ? DASH : to) + "   행사 " + list.size() + "건");
            r1.getCell(7).setCellValue(today + " 기준");
            sh.addMergedRegion(new CellRangeAddress(1, 1, 0, 6));
            sh.addMergedRegion(new CellRangeAddress(1, 1, 7, COLS - 1));
            sh.createRow(2).setHeightInPoints(6f);

            // 4–5행 2단 머리
            XSSFRow h1 = sh.createRow(HEAD1), h2 = sh.createRow(HEAD2);
            h1.setHeightInPoints(20f);
            h2.setHeightInPoints(20f);
            String[] names = {"날짜", "시간", "행사", "기관", "담당", "장소", "참석", "", "", "수정일자", "비고"};
            for (int c = 0; c < COLS; c++) {
                int side = (c == 0 ? E_L : 0) | (c == COLS - 1 ? E_R : 0);
                XSSFCell a = h1.createCell(c);
                a.setCellStyle(st.get('B', false, true, 'C', false, true, side | E_T));
                XSSFCell b = h2.createCell(c);
                b.setCellStyle(st.get('B', false, true, 'C', false, true, side | E_B));
                if (!names[c].isEmpty()) { a.setCellValue(names[c]); }
            }
            h2.getCell(6).setCellValue("대표");
            h2.getCell(7).setCellValue("본부장");
            h2.getCell(8).setCellValue("부장");
            for (int c = 0; c < COLS; c++) {
                if (c < 6 || c >= 9) { sh.addMergedRegion(new CellRangeAddress(HEAD1, HEAD2, c, c)); }
            }
            sh.addMergedRegion(new CellRangeAddress(HEAD1, HEAD1, 6, 8));

            int rn = FIRST;
            if (list.isEmpty()) {
                XSSFRow r = sh.createRow(rn);
                r.setHeightInPoints(20f);
                for (int c = 0; c < COLS; c++) { r.createCell(c).setCellStyle(st.get('L', false, false, 'C', false, true, edge(c) | E_B)); }
                rn++;
            } else {
                // 월 묶음 건수(날짜 있는 묶음을 월별로 합침)
                Map<String, Integer> monthCount = new LinkedHashMap<String, Integer>();
                for (Map.Entry<String, List<Map<String, Object>>> g : groups.entrySet()) {
                    if (g.getKey().isEmpty()) { continue; }
                    String m = g.getKey().substring(0, 7);
                    Integer n = monthCount.get(m);
                    monthCount.put(m, (n == null ? 0 : n.intValue()) + g.getValue().size());
                }
                int total = list.size();
                int done = 0;
                String curMonth = null;
                boolean undatedHead = false;
                for (Map.Entry<String, List<Map<String, Object>>> g : groups.entrySet()) {
                    String date = g.getKey();
                    List<Map<String, Object>> items = g.getValue();
                    if (date.isEmpty()) {
                        if (!undatedHead) {
                            rn = groupRow(sh, st, rn, "날짜 확인 필요 (" + items.size() + "건)");
                            undatedHead = true;
                        }
                    } else {
                        String m = date.substring(0, 7);
                        if (!m.equals(curMonth)) {
                            curMonth = m;
                            rn = groupRow(sh, st, rn, Integer.parseInt(m.substring(0, 4)) + "년 " + Integer.parseInt(m.substring(5, 7)) + "월 (" + monthCount.get(m) + "건)");
                        }
                    }
                    int start = rn;
                    boolean firstOfDay = true;
                    for (Map<String, Object> e : items) {
                        done++;
                        rn = dataRow(sh, st, rn, date, e, done == total, firstOfDay || date.isEmpty());
                        firstOfDay = false;
                    }
                    if (!date.isEmpty() && items.size() > 1) { sh.addMergedRegion(new CellRangeAddress(start, rn - 1, 0, 0)); }
                }
            }

            // 틀 고정 5행, 인쇄: A4 가로·폭 1쪽·반복 행 4–5·바닥글
            sh.createFreezePane(0, FIRST);
            sh.setRepeatingRows(CellRangeAddress.valueOf("4:5"));
            sh.setFitToPage(true);
            sh.getPrintSetup().setPaperSize(PaperSize.A4_PAPER);
            sh.getPrintSetup().setLandscape(true);
            sh.getPrintSetup().setFitWidth((short) 1);
            sh.getPrintSetup().setFitHeight((short) 0);
            sh.setHorizontallyCenter(true);
            sh.setMargin(PageMargin.LEFT, 1.0 / 2.54);
            sh.setMargin(PageMargin.RIGHT, 1.0 / 2.54);
            sh.setMargin(PageMargin.TOP, 1.5 / 2.54);
            sh.setMargin(PageMargin.BOTTOM, 1.5 / 2.54);
            sh.getFooter().setLeft("주요 일정 (" + today + " 기준)");
            sh.getFooter().setCenter("&P / &N");   // 쪽 / 전체(엑셀 코드)

            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            wb.write(bos);
            return bos.toByteArray();
        }
    }

    private static int edge(int c) {
        return (c == 0 ? E_L : 0) | (c == COLS - 1 ? E_R : 0);
    }

    private static int groupRow(XSSFSheet sh, Styles st, int rn, String text) {
        XSSFRow r = sh.createRow(rn);
        r.setHeightInPoints(20f);
        for (int c = 0; c < COLS; c++) { r.createCell(c).setCellStyle(st.get('B', false, true, 'L', false, true, edge(c))); }
        r.getCell(0).setCellValue(text);
        sh.addMergedRegion(new CellRangeAddress(rn, rn, 0, COLS - 1));
        return rn + 1;
    }

    private static int dataRow(XSSFSheet sh, Styles st, int rn, String date, Map<String, Object> e, boolean last, boolean firstOfDay) {
        XSSFRow r = sh.createRow(rn);
        String cd = str(e.get("event_cd"));
        boolean cx = "CANCELLED".equals(str(e.get("event_status")));
        boolean dated = !date.isEmpty();
        String time = str(e.get("start_time")).trim();
        String place = str(e.get("place")).trim();
        String ev = (LABEL.containsKey(cd) ? LABEL.get(cd) : cd) + (cx ? " (취소)" : "");
        String who = join(e.get("assignee_names"));
        String ceo = attend(str(e.get("attend_ceo"))), exec = attend(str(e.get("attend_exec_head")));
        String deptCode = str(e.get("attend_dept_head"));
        String dept;
        if ("ATTEND".equals(deptCode)) {
            String n = join(e.get("attend_dept_names"));
            dept = n.isEmpty() ? "참석" : n;   // 참석 부서 이름 전부(줄이지 않는다)
        } else {
            dept = attend(deptCode);
        }
        String mod = ymd(e.get("modified_on"));
        String remark = "PT".equals(cd) ? join(e.get("pt_owner_names")) : "";   // 12-20 K열 '비고' — PT 줄만 PT 담당자 이름(빈 값은 빈 칸)
        String[] v = new String[COLS];
        boolean[] red = new boolean[COLS];
        boolean[] bold = new boolean[COLS];
        v[0] = dated ? date + " (" + weekday(date) + ")" : "확인 필요";
        red[0] = !dated;
        v[1] = !time.isEmpty() ? time : dated ? "미기입" : DASH;
        red[1] = time.isEmpty() && dated;
        v[2] = ev;
        red[2] = cx;
        v[3] = str(e.get("institution_name"));
        v[4] = who.isEmpty() ? DASH : who;
        v[5] = !place.isEmpty() ? place : dated ? "미기입" : DASH;
        red[5] = place.isEmpty() && dated;
        v[6] = ceo;
        v[7] = exec;
        v[8] = dept;
        v[9] = mod.isEmpty() ? DASH : mod;
        v[10] = remark;
        bold[6] = "참석".equals(ceo);
        bold[7] = "참석".equals(exec);
        bold[8] = "ATTEND".equals(deptCode);
        int lines = 1;
        for (int c = 0; c < COLS; c++) {
            boolean wrap = c == 2 || c == 3 || c == 4 || c == 5 || c == 8 || c == 10;
            int side = edge(c) | (last ? E_B : 0);
            char h = c == 3 ? 'L' : 'C';
            XSSFCell cell = r.createCell(c);
            cell.setCellStyle(st.get(bold[c] ? 'B' : 'L', red[c], false, h, wrap, true, side));
            if ((c > 0 || firstOfDay) && !v[c].isEmpty()) { cell.setCellValue(v[c]); }   // 빈 값(비고)은 빈 칸   // 같은 날 병합 칸은 첫 줄에만 값
            if (wrap) { lines = Math.max(lines, lineCount(v[c], WIDTH[c])); }
        }
        r.setHeightInPoints(lines <= 1 ? 20f : 20f + 14f * (lines - 1));
        return rn + 1;
    }

    private static String attend(String code) {
        if ("ATTEND".equals(code)) { return "참석"; }
        if ("ABSENT".equals(code)) { return "불참"; }
        if ("PENDING".equals(code)) { return "대기"; }
        return DASH;
    }

    @SuppressWarnings("unchecked")
    private static String join(Object arr) {
        if (!(arr instanceof List)) { return ""; }
        StringBuilder sb = new StringBuilder();
        for (Object o : (List<Object>) arr) {
            String s = str(o).trim();
            if (s.isEmpty()) { continue; }
            if (sb.length() > 0) { sb.append(", "); }
            sb.append(s);
        }
        return sb.toString();
    }

    static String weekday(String ymd) {
        try {
            return String.valueOf(WD.charAt(LocalDate.parse(ymd).getDayOfWeek().getValue() - 1));
        } catch (DateTimeException ex) {
            return "";
        }
    }

    /** 글자 폭(한글 등 넓은 글자 2, 그 밖 1). */
    private static int textWidth(String s) {
        int w = 0;
        for (int i = 0; i < s.length(); i++) { w += s.charAt(i) >= 0x1100 ? 2 : 1; }
        return w;
    }

    /** 칸 폭 안에서 공백 단위로 줄바꿈될 때의 줄 수(어림). */
    static int lineCount(String text, int widthChars) {
        int avail = Math.max(4, widthChars - 1);
        int lines = 1, cur = 0;
        for (String t : text.split(" ")) {
            int tw = textWidth(t);
            if (cur == 0) {
                cur = tw;
            } else if (cur + 1 + tw <= avail) {
                cur += 1 + tw;
            } else {
                lines++;
                cur = tw;
            }
            while (cur > avail) { lines++; cur -= avail; }
        }
        return lines;
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    private static String ymd(Object v) {
        String s = str(v);
        return s.matches("^\\d{4}-\\d{2}-\\d{2}.*") ? s.substring(0, 10) : "";
    }

    /** 셀 서식 묶음 — 종류별로 한 번만 만들어 재사용한다. 색 4개: 잉크·회색 바탕·선·붉은 글자. */
    private static final class Styles {
        private final XSSFWorkbook wb;
        private final Map<String, XSSFCellStyle> cache = new HashMap<String, XSSFCellStyle>();
        private final Map<String, XSSFFont> fonts = new HashMap<String, XSSFFont>();
        private final XSSFColor ink = rgb(0x1E, 0x21, 0x24), fill = rgb(0xEE, 0xF1, 0xF5), line = rgb(0x9A, 0xA3, 0xAD), red = rgb(0xBD, 0x2C, 0x0F);

        Styles(XSSFWorkbook wb) {
            this.wb = wb;
        }

        private static XSSFColor rgb(int r, int g, int b) {
            return new XSSFColor(new byte[]{(byte) r, (byte) g, (byte) b}, null);
        }

        /** font T 제목체 16pt · L 본문체 Light · B 본문체 Bold(글꼴 이름만, 굵게 속성은 쓰지 않는다). h L·C·R. grid = 표 선. edges = 굵은 바깥 선. */
        XSSFCellStyle get(char font, boolean isRed, boolean isFill, char h, boolean wrap, boolean grid, int edges) {
            String key = "" + font + isRed + isFill + h + wrap + grid + edges;
            XSSFCellStyle s = cache.get(key);
            if (s != null) { return s; }
            s = wb.createCellStyle();
            s.setFont(fontOf(font, isRed));
            s.setAlignment(h == 'L' ? HorizontalAlignment.LEFT : h == 'R' ? HorizontalAlignment.RIGHT : HorizontalAlignment.CENTER);
            s.setVerticalAlignment(VerticalAlignment.CENTER);
            s.setWrapText(wrap);
            if (isFill) {
                s.setFillForegroundColor(fill);
                s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            if (grid) {
                s.setBorderLeft((edges & E_L) != 0 ? BorderStyle.MEDIUM : BorderStyle.THIN);
                s.setBorderRight((edges & E_R) != 0 ? BorderStyle.MEDIUM : BorderStyle.THIN);
                s.setBorderTop((edges & E_T) != 0 ? BorderStyle.MEDIUM : BorderStyle.THIN);
                s.setBorderBottom((edges & E_B) != 0 ? BorderStyle.MEDIUM : BorderStyle.THIN);
                s.setLeftBorderColor((edges & E_L) != 0 ? ink : line);
                s.setRightBorderColor((edges & E_R) != 0 ? ink : line);
                s.setTopBorderColor((edges & E_T) != 0 ? ink : line);
                s.setBottomBorderColor((edges & E_B) != 0 ? ink : line);
            }
            cache.put(key, s);
            return s;
        }

        private XSSFFont fontOf(char kind, boolean isRed) {
            String key = kind + "" + isRed;
            XSSFFont f = fonts.get(key);
            if (f != null) { return f; }
            f = wb.createFont();
            f.setFontName(kind == 'T' ? FONT_TITLE : kind == 'B' ? FONT_BOLD : FONT_BODY);
            f.setFontHeightInPoints(kind == 'T' ? (short) 16 : (short) 10);
            f.setColor(isRed ? red : ink);
            fonts.put(key, f);
            return f;
        }
    }
}
