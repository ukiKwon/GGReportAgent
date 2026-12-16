package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.web.ApiException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 새 종류 값의 표준 목록. goal_team_precheck.sql의 7종이며 화면 필터는 지방공기업을 공공기관으로 접는다. */
final class InstitutionKinds {
    static final List<String> STANDARD = Collections.unmodifiableList(
            Arrays.asList("지자체", "교육청", "공공기관", "지방공기업", "대학", "법원", "병원"));
    private InstitutionKinds() { }

    static String require(String raw) {
        if (raw == null || raw.trim().isEmpty()) throw ApiException.badRequest("기관 종류는 필수입니다");
        if (raw.length() > 50) throw ApiException.badRequest("기관 유형은 50자 이내여야 합니다.");
        String kind = raw.trim();
        if (!STANDARD.contains(kind)) throw ApiException.badRequest("기관 종류는 지자체·교육청·공공기관·지방공기업·대학·법원·병원 중에서 선택하세요.");
        return kind;
    }
}
