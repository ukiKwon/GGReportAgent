package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.Institution;
import com.kbstar.kgi.ggreport.web.domain.InstitutionUpdateIn;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Test;
import static org.junit.Assert.*;

public class InstitutionKindsTest {
    @Test public void 표준_일곱_종류와_앞뒤_공백을_처리한다() {
        for (String kind : InstitutionKinds.STANDARD) assertEquals(kind, InstitutionKinds.require(" " + kind + " "));
        assertEquals(7, InstitutionKinds.STANDARD.size());
    }
    @Test public void 새_별칭과_빈값과_긴값은_거절한다() {
        for (String kind : new String[]{null, "", "공기업", "대학병원", "기타", String.join("", java.util.Collections.nCopies(51, "가"))}) {
            try { InstitutionKinds.require(kind); fail("400 expected"); }
            catch (ApiException e) { assertEquals(400, e.getStatus()); }
        }
    }
    @Test public void 기존_별칭은_종류를_바꿀_때만_검사한다() {
        Institution cur = new Institution(); cur.setType("대학병원");
        InstitutionUpdateIn same = new InstitutionUpdateIn(); same.setType("대학병원");
        assertTrue(InstitutionEditRules.resolve(cur, same, (g, c) -> true).isEmpty());
        InstitutionUpdateIn changed = new InstitutionUpdateIn(); changed.setType("공기업");
        try { InstitutionEditRules.resolve(cur, changed, (g, c) -> true); fail("400 expected"); }
        catch (ApiException e) { assertEquals(400, e.getStatus()); }
    }
}
