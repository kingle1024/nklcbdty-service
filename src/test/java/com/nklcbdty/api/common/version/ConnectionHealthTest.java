package com.nklcbdty.api.common.version;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import com.nklcbdty.api.common.cache.RedisReachability;

class ConnectionHealthTest {

    @Test
    void redis_가_죽어_있으면_DOWN_이고_다음_조회는_다시_접속하지_않는다() {
        // 아무도 듣고 있지 않은 포트.
        LettuceConnectionFactory factory = new LettuceConnectionFactory(
            new RedisStandaloneConfiguration("127.0.0.1", 63999),
            LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(200)).build());
        factory.afterPropertiesSet();
        RedisReachability breaker = new RedisReachability();

        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("redisConnectionFactory", factory);
        beans.addBean("redisReachability", breaker);
        ConnectionHealth health = new ConnectionHealth(
            beans.getBeanProvider(RedisConnectionFactory.class),
            beans.getBeanProvider(RedisReachability.class),
            beans.getBeanProvider(javax.sql.DataSource.class));

        try {
            Map<String, Object> first = health.redis();
            assertThat(first.get("status")).isEqualTo("DOWN");
            assertThat(first).containsKey("ms");
            // 인증 없이 열린 엔드포인트라 주소가 새면 안 된다.
            assertThat(String.valueOf(first.get("error"))).doesNotContain("63999");
            assertThat(breaker.isOpen()).isTrue();

            Map<String, Object> second = health.redis();
            assertThat(second.get("status")).isEqualTo("DOWN");
            assertThat(second.get("skipped")).isEqualTo(true);
            assertThat((Long) second.get("retryInSeconds")).isPositive();

            // DataSource 가 없으면 NONE
            assertThat(health.db().get("status")).isEqualTo("NONE");
        } finally {
            factory.destroy();
        }
    }
}
