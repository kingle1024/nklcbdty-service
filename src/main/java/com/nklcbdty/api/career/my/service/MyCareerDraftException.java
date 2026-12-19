package com.nklcbdty.api.career.my.service;

import org.springframework.http.HttpStatus;

/**
 * AI 초안을 못 만든 이유. 메시지는 그대로 사용자에게 보인다.
 *
 * <p>상태는 언제나 4xx 다 — 5xx 는 CloudType 게이트웨이가 본문과 CORS 헤더를 지워서
 * 화면에 사유가 닿지 않는다.
 */
public class MyCareerDraftException extends RuntimeException {

    private final HttpStatus status;

    private MyCareerDraftException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    /** 사용자별 사용 한도를 넘었다 → 429 */
    public static MyCareerDraftException tooMany(String message) {
        return new MyCareerDraftException(HttpStatus.TOO_MANY_REQUESTS, message);
    }

    /** AI 가 답을 못 줬다. 잠시 뒤 다시 하면 된다 → 409 (첨삭과 같다) */
    public static MyCareerDraftException unavailable(String message) {
        return new MyCareerDraftException(HttpStatus.CONFLICT, message);
    }

    public HttpStatus getStatus() {
        return status;
    }
}
