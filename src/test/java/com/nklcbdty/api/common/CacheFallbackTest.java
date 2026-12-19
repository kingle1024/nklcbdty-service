package com.nklcbdty.api.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 응답 캐시는 Redis 없이 서비스 메모리에서 동작해야 한다.
 *
 * <p>2026-12-19 운영에서 Redis 외부 포트가 컨테이너 안에서 막혀 캐시가 통째로 죽어 있었다.
 * {@link CacheConfig} 가 Redis 연결 없이도 캐시를 채우고 비우는지 고정한다.
 * (이름은 예전 Redis 폴백 테스트에서 그대로 이어 받았다.)</p>
 */
class CacheFallbackTest {

    @Test
    void 레디스_없이도_두번째_호출은_캐시에서_나온다() {
        try (AnnotationConfigApplicationContext ctx =
                 new AnnotationConfigApplicationContext(TestConfig.class, CacheConfig.class)) {

            CountingService service = ctx.getBean(CountingService.class);

            assertThat(service.value("A")).isEqualTo("v-A");
            assertThat(service.value("A")).isEqualTo("v-A");
            assertThat(service.value("B")).isEqualTo("v-B");

            // A 는 한 번만 실제로 계산됐다 = 캐시가 먹었다
            // 필드가 아니라 메서드로 읽는다. service 는 CGLIB 프록시라 필드를 직접 보면 프록시 쪽 빈 값이 나온다.
            assertThat(service.callCount()).isEqualTo(2);
        }
    }

    @Test
    void 크롤_후_무효화하면_다시_계산한다() {
        try (AnnotationConfigApplicationContext ctx =
                 new AnnotationConfigApplicationContext(TestConfig.class, CacheConfig.class)) {

            CountingService service = ctx.getBean(CountingService.class);
            service.value("A");
            service.evictAll();
            service.value("A");

            assertThat(service.callCount()).isEqualTo(2);
        }
    }

    @Test
    void 세_캐시가_모두_준비돼_있다() {
        try (AnnotationConfigApplicationContext ctx =
                 new AnnotationConfigApplicationContext(TestConfig.class, CacheConfig.class)) {

            CacheManager manager = ctx.getBean(CacheManager.class);

            assertThat(manager.getCacheNames())
                .contains(CacheConfig.JOB_LIST, CacheConfig.CATEGORY_LIST, CacheConfig.JOB_CALENDAR);
        }
    }

    @Configuration
    @EnableCaching
    static class TestConfig {

        @Bean
        CountingService countingService() {
            return new CountingService();
        }
    }

    static class CountingService {

        private final AtomicInteger calls = new AtomicInteger();

        @Cacheable(cacheNames = CacheConfig.JOB_LIST, key = "#key")
        public String value(String key) {
            calls.incrementAndGet();
            return "v-" + key;
        }

        @CacheEvict(cacheNames = CacheConfig.JOB_LIST, allEntries = true)
        public void evictAll() {
        }

        public int callCount() {
            return calls.get();
        }
    }
}
