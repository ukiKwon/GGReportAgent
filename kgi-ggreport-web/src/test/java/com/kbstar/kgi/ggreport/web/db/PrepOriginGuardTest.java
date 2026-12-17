package com.kbstar.kgi.ggreport.web.db;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 078 정적 관문 — "관심 기관(WATCH) 제안 준비 건은 목표 통계에 절대 안 잡힌다"를 화면이 아니라 SQL 로 굳힌다
 * (사용자 12-01 Q-2026-12-01-06, 설계 handoff/agents/backend-dev/2026-12-01_1238_aba84045.md 3-4).
 *
 * 규칙: mapper/*.xml 의 &lt;select&gt;·&lt;sql&gt; 중 BID_PREP 또는 BID_CASES 를 FROM·JOIN 하는 문장은 ORIGIN_CD 를 걸러야 한다.
 * 걸러내지 않는 문장은 아래 {@link #ALLOWED} 에 '이유'와 함께 이름을 올려야 한다(이유 없는 통과 금지).
 * 나중에 누가 새 집계 문장을 더하면 이 시험이 먼저 깨진다. 허용 목록에 있는데 사라졌거나 필터를 갖게 된 항목도 깨진다(목록이 낡지 않게).
 * 파일만 읽는다. 작업 디렉터리는 kgi-ggreport-web/ 여야 한다.
 */
public class PrepOriginGuardTest {

    private static final Path MAPPER = Paths.get("src/main/resources/mapper");

    /** BID_PREP·BID_CASES 를 읽는다(FROM·JOIN·콤마). BID_PREP_TASK 같은 다른 표는 \b 로 걸러진다. */
    private static final Pattern READS = Pattern.compile("(?:\\bFROM|\\bJOIN|,)\\s*(BID_PREP|BID_CASES)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern BLOCK = Pattern.compile("<(select|sql)\\b([^>]*)>(.*?)</\\1>", Pattern.DOTALL);
    /** 통계 조건 — [별칭.]ORIGIN_CD = 'GOAL' 또는 &lt;&gt; 'GOAL'(XML 은 &amp;lt;&amp;gt; 로 쓴다, 그대로 <> 도 허용). */
    private static final Pattern GOAL_COND = Pattern.compile("(?:\\b\\w+\\.)?\\bORIGIN_CD\\s*(?:=|<>|&lt;&gt;)\\s*'GOAL'");
    private static final Pattern ID =Pattern.compile("\\bid=\"([^\"]+)\"");

    /** 파일명#id → 필터를 걸지 않아도 되는 이유. 목록 밖 문장이 BID_PREP·BID_CASES 를 읽는데 ORIGIN_CD 가 없으면 실패. */
    private static final Map<String, String> ALLOWED = new HashMap<String, String>();

    static {
        // 건 하나(건 번호로 찾는 단건 조회·쓰기 검사) — 통계가 아니다. 열람 권한은 서비스(PrepService.canSee)가 맡는다.
        ALLOWED.put("BidAssignmentMapper.xml#countBidCase", "건 하나 존재 확인(건 번호)");
        ALLOWED.put("BidAssignmentMapper.xml#selectInstitutionName", "건 하나의 기관명(건 번호)");
        ALLOWED.put("BidCaseMapper.xml#selectById", "건 하나 읽기(건 번호)");
        ALLOWED.put("BidCaseMapper.xml#selectIdByNotice", "공고(출처·번호)로 건 하나 찾기 — 반입 중복 방지, 통계 아님");
        ALLOWED.put("BoardMaterialMapper.xml#selectCaseInstitution", "건 하나의 기관 id(건 번호)");
        ALLOWED.put("PrepMapper.xml#countActivePrepByCase", "건 하나의 진행 여부(건 번호) — 쓰기 검사");
        ALLOWED.put("PrepMapper.xml#selectInstitutionNameByBid", "건 하나의 기관명(건 번호)");
        ALLOWED.put("PrepMapper.xml#selectBidSubject", "건 하나의 입찰 대상·공고명(건 번호)");
        ALLOWED.put("PrepMapper.xml#selectStateForUpdate", "건 하나 잠금(건 번호)");
        // 건 키 맵 — 이미 걸러진 목록의 줄을 그린 뒤 건 번호로 찾아 쓴다. 이 문장이 건을 늘리거나 세지 않는다(설계 3-4 #14).
        ALLOWED.put("PrepBoardMapper.xml#selectEndedEverAssignees", "건 키 맵(옛 담당) — 걸러진 /prep-board 줄에서 건 번호로만 찾아 씀");
        ALLOWED.put("PrepBoardMapper.xml#selectConfirmers", "건 키 맵(확정자) — 걸러진 /prep-board 줄에서 건 번호로만 찾아 씀");
        // 오케스트레이터(TASKS) 쪽 — 건 번호로 작업 행을 따라가는 조인.
        // ⚠️ startWriting·참여확정(createTasksForBidCase)·코퍼스 반입(selectPendingActivation)이 TASKS 를 만든다 — C2 전 필터 또는 생성 차단 필요.
        final String tasksWhy = "TASKS 행은 관심(비GOAL) 건에 만들지 않는다 — createTasksForBidCase 가 countNonGoalPrep 로 건너뛰고, 디자이너 자리는 세 팀 완료가 전제, 전환(PrepOriginService.promote) 때 만든다(140 C2 F1)";
        ALLOWED.put("BidCaseMapper.xml#selectForAssignee", tasksWhy + " (mysql·oracle 두 문장이 같은 id)");
        ALLOWED.put("DesignReviewMapper.xml#selectReady", tasksWhy);
        ALLOWED.put("MessageMapper.xml#selectTimeline", tasksWhy);
        ALLOWED.put("TaskMapper.xml#selectApprovalQueue", tasksWhy);
        ALLOWED.put("TaskMapper.xml#selectStatusTasks", tasksWhy);
        ALLOWED.put("TaskMapper.xml#selectContext", tasksWhy);
        ALLOWED.put("TaskMapper.xml#selectListForTeam", tasksWhy);
        // 140 C2 F6 — selectPendingActivation·selectLatestIdByInstitution 은 이제 비GOAL 건을 거른다(ALLOWED 에서 뺐다 — 통계 문장 목록으로 옮김).
        ALLOWED.put("ConsistencyMapper.xml#selectRows", "운영 점검 전용(화면 통계 아님) — 관심 건이 최신이면 점검 결과만 달라진다(security F6 하)");
        // 140 C2 F3 — 아래 둘은 ORIGIN_CD 칸을 읽을 뿐 목표 통계 조건이 아니다(건 하나 읽기·잠금). 열람 권한은 WatchGate 가 모든 열람 판정의 맨 앞에서 정한다.
        ALLOWED.put("PrepMapper.xml#selectPrep", "건 하나 읽기(건 번호) — ORIGIN_CD 는 읽는 칸일 뿐, 열람은 WatchGate(140 C2)");
        ALLOWED.put("PrepMapper.xml#lockPrep", "건 하나 잠금 읽기(건 번호) — ORIGIN_CD 는 읽는 칸일 뿐");
        ALLOWED.put("PrepMapper.xml#selectWatchList", "관심 전용 목록 — ORIGIN_CD='WATCH' + 주인·활성 담당 SQL 조건(140 C2)");
        ALLOWED.put("PrepMapper.xml#countLiveWatchCases", "관심 전용 건수(요청자의 진행 중 관심 건) — ORIGIN_CD='WATCH' 가 SQL 조건, 스위치 꺼짐 가드용 일반 읽기(140 C3'-2 S1)");
        ALLOWED.put("PrepMapper.xml#lockCasesOfInstitution", "그 기관의 모든 건 잠금 읽기 — 출처 판정은 자바에서(관심=요청자 건·목표=그 밖, NULL=목표), 통계 아님(140 C3'-2 S3)");
        // <sql> 조각 — 목표 기록(INST_BID_TARGET) 한 행마다 연결 건의 대상·순위·제목 칸만 읽는다. 건을 세거나 늘리지 않는다.
        ALLOWED.put("BidTargetMapper.xml#from", "목표 행에 연결된 건의 칸 조인(LEFT JOIN) — 행을 늘리지 않음");
        ALLOWED.put("BidTargetMapper.xml#itemFrom", "결재 항목 행에 연결된 건의 칸 조인(LEFT JOIN) — 행을 늘리지 않음");
        ALLOWED.put("NoticeRoundMapper.xml#selectActiveMainStatesByInstitution", "기관 공고 마감의 영향 범위 — 공식 마감이 적용되는 목표·관심 금고 건 모두 확인, 목표 통계 아님");
        ALLOWED.put("NoticeRoundMapper.xml#selectActiveMainAssigneeEmpNos", "기관 공고 마감 변경 권한·알림 — 목표·관심의 실제 담당자 모두 포함, 목표 통계 아님");
    }

    private static String stripComments(String s) {
        return s.replaceAll("(?s)<!--.*?-->", "");
    }

    /** 파일명#id → 본문. 같은 id(방언별 두 문장)는 본문을 이어 붙인다. */
    private static Map<String, String> blocks() throws IOException {
        Map<String, String> out = new HashMap<String, String>();
        List<Path> files = new ArrayList<Path>();
        assertTrue(MAPPER + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.isDirectory(MAPPER));
        try (java.util.stream.Stream<Path> s = Files.list(MAPPER)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (p.getFileName().toString().endsWith(".xml")) {
                    files.add(p);
                }
            }
        }
        for (Path f : files) {
            String xml = stripComments(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
            Matcher m = BLOCK.matcher(xml);
            while (m.find()) {
                Matcher idm = ID.matcher(m.group(2));
                if (!idm.find()) {
                    continue;
                }
                String key = f.getFileName().toString() + "#" + idm.group(1);
                String prev = out.get(key);
                out.put(key, (prev == null ? "" : prev + "\n") + m.group(3));
            }
        }
        return out;
    }

    @Test
    public void BID_PREP_BID_CASES를_읽는_문장은_ORIGIN_CD를_걸거나_허용_목록에_이유가_있다() throws IOException {
        List<String> bad = new ArrayList<String>();
        for (Map.Entry<String, String> e : blocks().entrySet()) {
            String body = e.getValue();
            if (READS.matcher(body).find() && !GOAL_COND.matcher(body).find() && !ALLOWED.containsKey(e.getKey())) {   // 140 C2 F3 — 칸 이름만 있는 것은 통과시키지 않는다(조건이 있어야)
                bad.add(e.getKey());
            }
        }
        assertTrue("ORIGIN_CD 필터도 허용 목록 이유도 없는 문장(관심 기관 건이 통계에 샐 수 있다 — 필터를 걸거나, 통계가 아니면 이유와 함께 ALLOWED 에 올린다): " + bad,
                bad.isEmpty());
    }

    @Test
    public void 허용_목록이_낡지_않았다() throws IOException {
        Map<String, String> blocks = blocks();
        List<String> stale = new ArrayList<String>();
        for (String key : ALLOWED.keySet()) {
            String body = blocks.get(key);
            if (body == null || !READS.matcher(body).find() || GOAL_COND.matcher(body).find()) {
                stale.add(key);   // 사라졌거나, 더는 BID_PREP·BID_CASES 를 읽지 않거나, 이미 필터가 있다 → 목록에서 뺀다
            }
        }
        assertTrue("허용 목록에서 빼야 할 항목: " + stale, stale.isEmpty());
        for (Map.Entry<String, String> e : ALLOWED.entrySet()) {
            assertTrue("이유가 비었다: " + e.getKey(), e.getValue() != null && e.getValue().trim().length() >= 5);
        }
    }

    @Test
    public void 통계_문장_열다섯_곳은_ORIGIN_CD_필터를_가졌다() throws IOException {
        Map<String, String> blocks = blocks();
        Set<String> need = new HashSet<String>();
        need.add("PrepMapper.xml#selectList");
        need.add("PrepMapper.xml#countActiveByInstitution");
        need.add("PrepMapper.xml#selectActiveStatesByInstitution");
        need.add("PrepMapper.xml#selectActiveCaseIdsByInstitution");
        need.add("PrepMapper.xml#selectActiveMainStatesByInstitution");
        need.add("PrepMapper.xml#selectRevivable");
        need.add("BidTargetMapper.xml#selectCasesForYear");
        need.add("BidTargetMapper.xml#selectCasesOfInst");
        need.add("TargetResultMapper.xml#selectPrepsForYear");
        need.add("NoticeDueMapper.xml#selectCandidates");
        need.add("WorkflowOverviewMapper.xml#selectBidCounts");
        need.add("WorkflowOverviewMapper.xml#selectLatestBidStatuses");
        need.add("WorkflowOverviewMapper.xml#selectAssignees");
        need.add("BidCaseMapper.xml#selectLatestPerInstitution");
        need.add("BidCaseMapper.xml#countActiveAssigneeByInstitution");
        need.add("BidCaseMapper.xml#selectPendingActivation");        // 140 C2 F6 — 반입 흐름에 관심 건이 섞이지 않게
        need.add("BidCaseMapper.xml#selectLatestIdByInstitution");    // 140 C2 F6 — 관심 건이 '최신 건'으로 보관·제출완료되지 않게
        need.add("BidCaseMapper.xml#countNonGoalPrep");               // 140 C2 F1 — 세 팀 작업 생성 차단의 근거
        for (String k : need) {
            String body = blocks.get(k);
            assertTrue(k + " 문장이 없다", body != null);
            assertTrue(k + " 에 ORIGIN_CD = 'GOAL' 또는 ORIGIN_CD <> 'GOAL' 조건이 없다(이름만 있고 조건이 없거나 'WATCH' 만 거르면 모르는 값이 샌다)",
                    GOAL_COND.matcher(body).find());
        }
    }

    @Test
    public void 관심_기관_목록_전용_문장만_WATCH를_고른다() throws IOException {
        Map<String, String> blocks = blocks();
        String w = blocks.get("PrepMapper.xml#selectWatchList");
        assertTrue(w != null && w.contains("ORIGIN_CD = 'WATCH'"));
        String l = blocks.get("PrepMapper.xml#selectList");
        assertTrue(l.contains("ORIGIN_CD = 'GOAL'") && !l.contains("'WATCH'"));
    }

    /**
     * 140 C2 F4·F5 — 건 번호 자식 표(BOARD_MATERIAL·BID_PREP_PLAN)와 관심 전용 목록의 '여러 건' 문장이 관심 건을 거른다.
     * 자식 표 전체를 훑는 일반 규칙(허용 목록 방식)은 시험을 돌려 목록을 확정해야 해서 여기서는 알려진 목록 문장만 못박는다(보고서 참조).
     */
    @Test
    public void 건_번호_자식_표의_여러_건_목록_문장은_관심_건을_거른다() throws IOException {
        Map<String, String> blocks = blocks();
        String[] filtered = {"BoardMaterialMapper.xml#selectList", "PrepPlanMapper.xml#selectCurrentAll", "PrepPlanMapper.xml#selectBoardMeetings"};
        for (String k : filtered) {
            String body = blocks.get(k);
            assertTrue(k + " 문장이 없다", body != null);
            assertTrue(k + " 에 ORIGIN_CD 조건('GOAL' 비교)이 없다 — 관심 건이 여러 건 목록에 샌다", GOAL_COND.matcher(body).find());
        }
        String mat = blocks.get("BoardMaterialMapper.xml#selectList");
        assertTrue("이사회 자료 목록은 주인·활성 담당 예외를 가져야 한다", mat.contains("ORIGIN_EMP_NO = #{empNo}") && mat.contains("BID_ASSIGNMENT wa"));
        String w = blocks.get("PrepMapper.xml#selectWatchList");
        assertTrue("관심 전용 목록은 주인·활성 담당 조건을 SQL 에 가져야 한다",
                w != null && w.contains("p.ORIGIN_EMP_NO = #{empNo}") && w.contains("BID_ASSIGNMENT wa") && w.contains("ACTIVE_YN = 1"));
    }

    /** 140 C2 F1 — 세 팀 작업(TASKS)을 만드는 코드는 이 셋뿐이다. 새 생성 지점이 생기면 관심 건 차단을 다시 보도록 이 시험이 먼저 깨진다. */
    @Test
    public void TASKS를_만드는_곳은_셋뿐이다() throws IOException {
        Path root = Paths.get("src/main/java");
        assertTrue(root + " 가 없다 — 작업 디렉터리가 kgi-ggreport-web/ 인지 확인", Files.isDirectory(root));
        Pattern insert = Pattern.compile("\\.insert\\(\\s*\\w+\\s*,\\s*bidCaseId\\s*,");
        Set<String> found = new HashSet<String>();
        try (java.util.stream.Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (p.getFileName().toString().endsWith(".java")
                        && insert.matcher(new String(Files.readAllBytes(p), StandardCharsets.UTF_8)).find()) {
                    found.add(p.getFileName().toString());
                }
            }
        }
        Set<String> expect = new HashSet<String>(java.util.Arrays.asList("BidCaseCommandService.java", "DesignReviewService.java", "DbRecorder.java"));
        assertEquals("TASKS INSERT 지점이 바뀌었다 — 관심 건에 세 팀 작업이 생기지 않는지(createTasksForBidCase 의 countNonGoalPrep 차단) 확인하고 이 목록을 고친다", expect, found);
    }

    @Test
    public void insertPrep은_출처를_늘_명시한다() throws IOException {
        String body = null;
        String xml = stripComments(new String(Files.readAllBytes(MAPPER.resolve("PrepMapper.xml")), StandardCharsets.UTF_8));
        Matcher m = Pattern.compile("<insert\\s+id=\"insertPrep\"[^>]*>(.*?)</insert>", Pattern.DOTALL).matcher(xml);
        if (m.find()) {
            body = m.group(1);
        }
        assertTrue("insertPrep 이 없다", body != null);
        assertTrue("컬럼 목록에 ORIGIN_CD 가 없다(칸 기본값 'GOAL' 에 기대면 안 된다)", body.contains("ORIGIN_CD"));
        assertTrue("컬럼 목록에 ORIGIN_EMP_NO 가 없다", body.contains("ORIGIN_EMP_NO"));
        assertTrue("값에 #{originCd} 가 없다", body.contains("#{originCd}"));
        assertEquals("BID_PREP INSERT 는 서버에서 insertPrep 하나뿐이어야 한다", 1, countInserts(xml));
    }

    private static int countInserts(String xml) {
        int n = 0;
        Matcher m = Pattern.compile("INSERT\\s+INTO\\s+BID_PREP\\s*\\(", Pattern.CASE_INSENSITIVE).matcher(xml);
        while (m.find()) {
            n++;
        }
        return n;
    }
}
