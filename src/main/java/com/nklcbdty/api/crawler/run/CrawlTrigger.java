package com.nklcbdty.api.crawler.run;

/** 크롤을 누가 시켰는지. */
public enum CrawlTrigger {
    /** batch 저장소의 정기 크롤(/api/crawler 호출). */
    SCHEDULE,
    /** 관리자 화면의 버튼. */
    ADMIN
}
