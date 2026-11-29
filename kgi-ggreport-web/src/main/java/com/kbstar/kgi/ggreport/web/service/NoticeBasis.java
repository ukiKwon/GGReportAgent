package com.kbstar.kgi.ggreport.web.service;

import java.util.Collections;
import java.util.List;

/**
 * NoticeBasisSource 결과 — status 와(OK 일 때) 고른 줄. 화면·감사로 나가는 것은 status 코드·첨부 번호·(개인정보 검사를 지난) 파일 이름·갈래 코드뿐.
 * status: OK · OFF(구현 빈 없음) · NOT_ALLOWED · NO_FILE · PII_UNCHECKED(개인정보 검사 못 한 파일) · UNSUPPORTED · TOO_LARGE ·
 * FILE_MISSING · UNREADABLE · SCANNED(글자 층 없음) · TIMEOUT · BUSY(다른 파일을 읽는 중 — security 중-1) ·
 * NOTHING_FOUND(읽었으나 6갈래에 맞는 줄 없음) · ERROR.
 */
public final class NoticeBasis {

    public static final String OK = "OK";
    public static final String OFF = "OFF";
    public static final String NOT_ALLOWED = "NOT_ALLOWED";
    public static final String NO_FILE = "NO_FILE";
    public static final String PII_UNCHECKED = "PII_UNCHECKED";
    public static final String UNSUPPORTED = "UNSUPPORTED";
    public static final String TOO_LARGE = "TOO_LARGE";
    public static final String FILE_MISSING = "FILE_MISSING";
    public static final String UNREADABLE = "UNREADABLE";
    public static final String SCANNED = "SCANNED";
    public static final String TIMEOUT = "TIMEOUT";
    public static final String BUSY = "BUSY";
    public static final String NOTHING_FOUND = "NOTHING_FOUND";
    public static final String ERROR = "ERROR";

    private final String status;
    private final Long attachId;
    private final String fileName;
    private final String kind;
    private final List<String> lines;
    private final List<String> parts;
    private final boolean scoringFromFile;

    private NoticeBasis(String status, Long attachId, String fileName, String kind, List<String> lines,
                        List<String> parts, boolean scoringFromFile) {
        this.status = status;
        this.attachId = attachId;
        this.fileName = fileName;
        this.kind = kind;
        this.lines = Collections.unmodifiableList(lines);
        this.parts = Collections.unmodifiableList(parts);
        this.scoringFromFile = scoringFromFile;
    }

    public static NoticeBasis of(String status) {
        return new NoticeBasis(status, null, null, null, Collections.<String>emptyList(), Collections.<String>emptyList(), false);
    }

    static NoticeBasis found(Long attachId, String fileName, String kind, NoticePicker.Picked p) {
        return new NoticeBasis(OK, attachId, fileName, kind, p.lines, p.parts, p.scoringFromFile);
    }

    /** 시험·다른 구현용 — 고른 줄을 직접 담는다. */
    public static NoticeBasis ok(Long attachId, String fileName, String kind, List<String> lines, List<String> parts, boolean scoringFromFile) {
        return new NoticeBasis(OK, attachId, fileName, kind, lines, parts, scoringFromFile);
    }

    public String getStatus() { return status; }
    public Long getAttachId() { return attachId; }
    public String getFileName() { return fileName; }
    public String getKind() { return kind; }
    public List<String> getLines() { return lines; }
    public List<String> getParts() { return parts; }
    public boolean isScoringFromFile() { return scoringFromFile; }
}
