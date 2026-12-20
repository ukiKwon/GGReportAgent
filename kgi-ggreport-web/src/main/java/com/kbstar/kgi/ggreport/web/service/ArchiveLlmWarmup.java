package com.kbstar.kgi.ggreport.web.service;

import com.kbstar.kgi.ggreport.web.config.ArchiveSettings;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 서버 기동 직후 아카이브 AI 모델을 한 번 불러 둔다(ggreport.archive.llm=true·llm-warmup=true 일 때만). 기동을 막지 않게 따로 돈다. */
@Component
public class ArchiveLlmWarmup {

    private final ArchiveLlm llm;
    private final ArchiveSettings settings;

    public ArchiveLlmWarmup(ArchiveLlm llm, ArchiveSettings settings) {
        this.llm = llm;
        this.settings = settings;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!settings.isLlmWarmup()) {
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                llm.warmUp();
            }
        }, "archive-llm-warmup");
        t.setDaemon(true);
        t.start();
    }
}
