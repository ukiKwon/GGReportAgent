package com.kbstar.kgi.ggreport.web.service;
import com.kbstar.kgi.ggreport.web.mapper.NoticeDigestMapper;
import com.kbstar.kgi.ggreport.web.support.Times;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.List;
/** 팀·주 claim과 전체 수신자 쪽지를 한 트랜잭션에 넣는다. 실패하면 claim도 남지 않는다. */
@Service
public class NoticeDigestSender {
    private final NoticeDigestMapper mapper;
    private final NotificationCommandService notes;
    public NoticeDigestSender(NoticeDigestMapper mapper, NotificationCommandService notes) { this.mapper=mapper; this.notes=notes; }
    @Transactional
    public int send(String scope, String week, List<String> recipients, int items, String body) {
        if (recipients.isEmpty() || items==0) return 0;
        mapper.insertClaim(scope,week,Times.nowIso(),recipients.size(),items);
        for (String emp:recipients) notes.createFixed(noteId(scope,week,emp),emp,"공고주간안내",body);
        return recipients.size();
    }
    static String noteId(String scope,String week,String emp) {
        try {
            byte[] h=MessageDigest.getInstance("SHA-256").digest((scope+"|"+week+"|"+emp).getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder("ntf-digest-");
            for(int i=0;i<20;i++) out.append(String.format("%02x",h[i]&255));
            return out.toString();
        } catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
