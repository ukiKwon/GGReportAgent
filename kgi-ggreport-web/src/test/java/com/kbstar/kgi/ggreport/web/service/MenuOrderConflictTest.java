package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.domain.PermChange;
import com.kbstar.kgi.ggreport.web.mapper.MenuOrderMapper;
import com.kbstar.kgi.ggreport.web.mapper.PermChangeLogMapper;
import com.kbstar.kgi.ggreport.web.support.MenuOrderCatalog;
import com.kbstar.kgi.ggreport.web.web.Actor;
import com.kbstar.kgi.ggreport.web.web.ApiException;
import org.junit.Before;
import org.junit.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 동시 저장 경합 → 409 (MySQL REPEATABLE READ 첫 저장의 PK 중복·교착·잠금 대기 초과). 스프링·DB 없이 mapper 를 Mockito 로 바꾼다.
 * 서비스는 409 를 트랜잭션 밖으로 던져 감사 행까지 함께 되돌린다 — 여기서는 (1) 409 + 고정 문구, (2) 감사 insert 가 불리기 전에 끊김,
 * (3) 메서드가 RuntimeException 롤백 대상 {@code @Transactional} 임을 확인한다.
 * GET→PUT→GET 통합 흐름은 {@code @Transactional} 없는 시험이 공유 H2 에 rev·감사 행을 남겨 MenuOrderApiTest(rev 0 시작 가정)를 깨뜨리므로 만들지 않았다.
 */
public class MenuOrderConflictTest {

    private static final String MSG = "다른 관리자가 먼저 바꿨습니다. 다시 불러온 뒤 하세요.";
    private static final String JSON = "{\"version\":1,\"groups\":[{\"id\":\"g\",\"title\":\"t\","
            + "\"default_ids\":[\"a\",\"b\",\"c\"],\"tier\":{\"a\":\"IMPL\",\"b\":\"IMPL\",\"c\":\"SOON\"}}]}";

    private MenuOrderMapper mapper;
    private PermChangeLogMapper log;
    private MenuOrderService service;
    private final Actor actor = Actor.claimed("8203417");
    private final List<String> swapped = Arrays.asList("b", "a", "c");

    @Before
    public void setUp() {
        mapper = mock(MenuOrderMapper.class);
        log = mock(PermChangeLogMapper.class);
        service = new MenuOrderService(mapper, log, MenuOrderCatalog.fromJson(JSON));
        when(mapper.selectItemIds("g")).thenReturn(Collections.<String>emptyList());
    }

    private void expect409(Runnable r) {
        try {
            r.run();
            fail("409 가 나와야 한다");
        } catch (ApiException e) {
            assertEquals(409, e.getStatus());
            assertEquals(MSG, e.getMessage());
        }
        verify(log, never()).insert(any(PermChange.class));
    }

    private void putFirst() {
        service.put("g", swapped, 0, actor, null);
    }

    private void resetStored() {
        when(mapper.lockRev("g")).thenReturn(1);
        when(mapper.selectItemIds("g")).thenReturn(swapped);
        service.reset("g", 1, actor, null);
    }

    @Test
    public void 첫_저장_머리_삽입이_PK중복이면_409이고_감사행이_없다() {
        when(mapper.insertHead(anyString(), anyInt(), anyString(), anyString())).thenThrow(new DuplicateKeyException("dup"));
        expect409(new Runnable() { public void run() { putFirst(); } });
    }

    @Test
    public void 첫_저장_머리_삽입이_교착이면_같은_409() {
        when(mapper.insertHead(anyString(), anyInt(), anyString(), anyString())).thenThrow(new DeadlockLoserDataAccessException("dl", null));
        expect409(new Runnable() { public void run() { putFirst(); } });
    }

    @Test
    public void 첫_저장_머리_삽입이_잠금_대기_초과면_같은_409() {
        when(mapper.insertHead(anyString(), anyInt(), anyString(), anyString())).thenThrow(new CannotAcquireLockException("lock"));
        expect409(new Runnable() { public void run() { putFirst(); } });
    }

    @Test
    public void PUT_잠금_조회가_교착이면_409() {
        when(mapper.lockRev("g")).thenThrow(new DeadlockLoserDataAccessException("dl", null));
        expect409(new Runnable() { public void run() { putFirst(); } });
    }

    @Test
    public void PUT_항목_삽입이_잠금_대기_초과면_409() {
        when(mapper.insertItem(anyString(), anyString(), anyInt())).thenThrow(new CannotAcquireLockException("lock"));
        expect409(new Runnable() { public void run() { putFirst(); } });
    }

    @Test
    public void DELETE_판_올림이_교착이면_409() {
        when(mapper.bumpHead(anyString(), anyString(), anyString())).thenThrow(new DeadlockLoserDataAccessException("dl", null));
        expect409(new Runnable() { public void run() { resetStored(); } });
    }

    @Test
    public void DELETE_잠금_조회가_잠금_대기_초과면_409() {
        when(mapper.lockRev("g")).thenThrow(new CannotAcquireLockException("lock"));
        expect409(new Runnable() { public void run() { service.reset("g", 1, actor, null); } });
    }

    @Test
    public void DELETE_항목_삭제가_PK중복이어도_409() {
        when(mapper.deleteItems("g")).thenThrow(new DuplicateKeyException("dup"));
        expect409(new Runnable() { public void run() { resetStored(); } });
    }

    @Test
    public void 쓰기_메서드는_트랜잭션이라_예외가_나가면_감사행까지_되돌아간다() throws Exception {
        assertNotNull(MenuOrderService.class.getMethod("put", String.class, List.class, Integer.class, Actor.class,
                com.kbstar.kgi.ggreport.web.support.BoardUiIds.Ui.class).getAnnotation(Transactional.class));
        assertNotNull(MenuOrderService.class.getMethod("reset", String.class, Integer.class, Actor.class,
                com.kbstar.kgi.ggreport.web.support.BoardUiIds.Ui.class).getAnnotation(Transactional.class));
    }
}
