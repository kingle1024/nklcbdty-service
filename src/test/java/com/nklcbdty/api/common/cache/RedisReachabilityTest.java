package com.nklcbdty.api.common.cache;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;

class RedisReachabilityTest {

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final RedisReachability breaker = new RedisReachability(now::get);

    @Test
    void 처음에는_닫혀_있다() {
        assertThat(breaker.isOpen()).isFalse();
        assertThat(breaker.retryInSeconds()).isZero();
        assertThat(breaker.lastError()).isNull();
    }

    @Test
    void 실패하면_1분_동안_열리고_그_뒤엔_다시_시도한다() {
        breaker.markDown(new RedisConnectionFailureException("Unable to connect to Redis"));

        assertThat(breaker.isOpen()).isTrue();
        assertThat(breaker.retryInSeconds()).isEqualTo(60);

        now.addAndGet(RedisReachability.DOWN_MILLIS - 1);
        assertThat(breaker.isOpen()).isTrue();

        now.addAndGet(1);
        assertThat(breaker.isOpen()).isFalse();
    }

    @Test
    void 성공하면_바로_닫힌다() {
        breaker.markDown(new RedisConnectionFailureException("x"));
        breaker.markUp();

        assertThat(breaker.isOpen()).isFalse();
        assertThat(breaker.lastError()).isNull();
    }

    @Test
    void 실패_원인은_남기되_주소는_가린다() {
        RuntimeException e = new RedisConnectionFailureException("Unable to connect to Redis",
            new IllegalStateException("Unable to connect to 35.216.31.77:30175",
                new RuntimeException("WRONGPASS invalid username-password pair")));

        String text = RedisReachability.describe(e);

        assertThat(text).doesNotContain("35.216.31.77").doesNotContain("30175");
        assertThat(text).contains("RedisConnectionFailureException").contains("WRONGPASS");
    }
}
