package com.kbstar.kgi.ggreport.web.web;

import org.junit.Test;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.Assert.assertEquals;

/** NEXT 172 C — 이사회 자료 컨트롤러의 잠금 경합 패자도 500 이 아니라 409 RETRY 다(전역 처리기와 같은 code). */
public class BoardWriteLockLoserTest {

    @Test
    public void 교착_패자는_409_RETRY() {
        ResponseEntity<Map<String, Object>> r =
                new BoardWriteExceptionHandler().handleLockLoser(new DeadlockLoserDataAccessException("x", null));
        assertEquals(409, r.getStatusCodeValue());
        Object detail = r.getBody().get("detail");
        assertEquals("RETRY", ((Map<?, ?>) detail).get("code"));
    }
}
