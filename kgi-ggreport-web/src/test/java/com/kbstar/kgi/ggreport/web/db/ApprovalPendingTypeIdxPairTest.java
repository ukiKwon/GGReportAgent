package com.kbstar.kgi.ggreport.web.db;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertTrue;

/** 102 결재 대기 요청 인덱스 쌍(NEXT 172) — 두 파일이 같은 CREATE INDEX 를 담는다. 파일만 읽는다(NobidAckDdlPairTest 방식). */
public class ApprovalPendingTypeIdxPairTest {

    private static final Path DB = Paths.get("src/main/resources/db");
    private static final String FILE = "102_approval_pending_type_idx.sql";
    private static final String DDL = "CREATE INDEX IDX_AR_STATUS_TYPE ON APPROVAL_REQUEST (STATUS, REQ_TYPE, REQ_ID);";

    private static String read(String d) throws IOException {
        Path f = DB.resolve(d).resolve(FILE);
        assertTrue(f + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.exists(f));
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8).replaceAll("--[^\\r\\n]*", "");
    }

    @Test
    public void 두_파일이_같은_인덱스를_만든다() throws IOException {
        assertTrue(read("mysql").contains(DDL));
        assertTrue(read("oracle").contains(DDL));
    }
}
