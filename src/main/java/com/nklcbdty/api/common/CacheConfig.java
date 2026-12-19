package com.nklcbdty.api.common;

import java.time.Duration;

import com.github.benmanes.caffeine.cache.Caffeine;

import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


import lombok.extern.slf4j.Slf4j;

/**
 * 목록 API 응답 캐시 설정.
 *
 * <p>{@code /api/list?company=ALL} 은 예열이 끝난 상태에서도 매 요청 1.5~3초가 걸린다.
 * 전건 조회 + annoId 중복제거 + 문자열 날짜 파싱 + 마감임박순 정렬 + 128KB 직렬화를
 * 요청마다 다시 하기 때문이다. 결과가 회사별로 하루 몇 번(크롤 시점)만 바뀌므로 캐싱한다.</p>
 *
 * <p>캐시에 넣는 값은 <b>완성된 응답 JSON 문자열</b>이다. 응답으로 다시 직렬화할 필요 없이
 * 그대로 내보낸다.</p>
 *
 * <p><b>저장소는 서비스 메모리(Caffeine)다.</b> 원래 Redis 였지만 2026-12-19 확인해 보니
 * CloudType 컨테이너 안에서 Redis 외부 포트(30175)로 가는 연결이 막혀 있었고(밖에서는 됨),
 * 무료 플랜에서는 포트를 새로 받을 수 없었다. 같은 프로젝트에 Redis 를 띄우면 batch 를 띄울
 * 메모리가 모자란다. 담기는 값이 전부 합쳐 2MB 안팎이라(목록 9개×약 90KB + 카테고리 + 캘린더 월별)
 * 메모리 캐시로 충분하다. 인스턴스가 하나뿐이라 인스턴스 간 불일치도 없다.</p>
 *
 * <p>재기동하면 비지만 원래 Redis 도 영속성이 꺼져 있었다. 아침 워밍업이 다시 채운다.
 * ({@code .github/workflows/cache-warmup.yml})</p>
 */
@Configuration
@Slf4j
public class CacheConfig implements CachingConfigurer {

    /** {@code /api/list} 응답. 키는 company 파라미터(ALL + CompanyEnums 8개 = 9개). */
    public static final String JOB_LIST = "jobList";

    /** {@code /api/category/list} 응답. 파라미터가 없어 키가 하나뿐이다. */
    public static final String CATEGORY_LIST = "categoryList";

    /**
     * {@code /api/calendar/deadlines} 응답. 키는 {@code company:yyyy-MM} 이다.
     *
     * <p>목록과 같은 전건 조회·중복제거·날짜 파싱을 매번 다시 하므로 같은 이유로 캐싱한다.
     * 달을 넘길 때마다 원본을 때리던 것이 캐시 히트로 끝난다. 응답에 "지금 기준 마감 여부" 같은
     * 시점 의존 값을 담지 않기 때문에(마감 판정은 프론트가 endDate 로 한다) 캐싱해도 안전하다.</p>
     */
    public static final String JOB_CALENDAR = "jobCalendar";

    /**
     * 무효화를 놓친 경우의 안전망. 크롤 후 @CacheEvict 가 정상 동작하면 여기까지 오지 않는다.
     * 아침에 한 번 채우고 하루 방치하면 그날 올라온 공고가 안 보이므로 짧게 잡는다.
     */
    private static final Duration TTL = Duration.ofHours(1);

    /** 키가 9 + 1 + (회사×월) 개라 넉넉히 잡아도 수백 개다. 메모리가 새지 않게 상한만 둔다. */
    private static final int MAX_ENTRIES = 500;

    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager(JOB_LIST, CATEGORY_LIST, JOB_CALENDAR);
        manager.setCaffeine(Caffeine.newBuilder()
            .expireAfterWrite(TTL)
            .maximumSize(MAX_ENTRIES));
        // null 을 담지 않는다(Redis 때의 disableCachingNullValues 와 같게).
        manager.setAllowNullValues(false);
        return manager;
    }

    /**
     * 캐시 연산이 실패해도 목록 API 는 살아 있어야 한다.
     *
     * <p>메모리 캐시라 실패할 일은 거의 없지만(값이 null 이면 거부하는 정도), 스프링의 기본 동작은
     * 캐시 예외를 그대로 올려보내는 것이라 남겨 둔다. 예외를 삼키면 원래 메서드(DB 조회)로 폴백한다.</p>
     */
    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {

            @Override
            public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
                log.warn("캐시 조회 실패 — DB 조회로 폴백한다. cache={}, key={}, error={}",
                    cache.getName(), key, exception.getMessage());
            }

            @Override
            public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
                log.warn("캐시 저장 실패 — 응답은 정상 반환한다. cache={}, key={}, error={}",
                    cache.getName(), key, exception.getMessage());
            }

            @Override
            public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
                // 무효화 실패는 stale 을 남기지만 TTL 이 걷어간다.
                log.warn("캐시 무효화 실패 — TTL({}분) 만료까지 stale 이 남는다. cache={}, key={}, error={}",
                    TTL.toMinutes(), cache.getName(), key, exception.getMessage());
            }

            @Override
            public void handleCacheClearError(RuntimeException exception, Cache cache) {
                log.warn("캐시 전체 삭제 실패 — TTL({}분) 만료까지 stale 이 남는다. cache={}, error={}",
                    TTL.toMinutes(), cache.getName(), exception.getMessage());
            }
        };
    }
}
