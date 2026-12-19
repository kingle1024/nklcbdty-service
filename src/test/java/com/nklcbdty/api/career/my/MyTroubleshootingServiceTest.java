package com.nklcbdty.api.career.my;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import com.nklcbdty.api.career.my.repository.MyTroubleshootingNoteRepository;
import com.nklcbdty.api.career.my.service.MyTroubleshootingService;
import com.nklcbdty.api.troubleshooting.dto.TroubleshootingNoteDetailDto;
import com.nklcbdty.api.troubleshooting.dto.TroubleshootingNoteRequest;
import com.querydsl.jpa.impl.JPAQueryFactory;

import jakarta.persistence.EntityManager;

/** 사용자 구분과 정렬을 실제 DB(H2)로 검증한다. 남의 기록이 보이거나 고쳐지는 것이 가장 큰 사고다 */
@DataJpaTest
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:myts;DB_CLOSE_DELAY=-1;MODE=MySQL",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
    "spring.autoconfigure.exclude="
        + "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,"
        + "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration,"
        + "org.springframework.boot.autoconfigure.elasticsearch.ElasticsearchRestClientAutoConfiguration,"
        + "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchDataAutoConfiguration,"
        + "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchRepositoriesAutoConfiguration"
})
@Import(MyTroubleshootingServiceTest.QuerydslTestConfig.class)
class MyTroubleshootingServiceTest {

    @TestConfiguration
    static class QuerydslTestConfig {
        @Bean
        JPAQueryFactory jpaQueryFactory(EntityManager em) {
            return new JPAQueryFactory(em);
        }
    }

    private static final String ME = "local@1";
    private static final String OTHER = "kakao@2";

    @Autowired
    private MyTroubleshootingNoteRepository repository;

    private MyTroubleshootingService service;

    @BeforeEach
    void setUp() {
        service = new MyTroubleshootingService(repository);
    }

    private static TroubleshootingNoteRequest request(String title, String occurredOn) {
        TroubleshootingNoteRequest r = new TroubleshootingNoteRequest();
        r.setOccurredOn(LocalDate.parse(occurredOn));
        r.setProject("결제");
        r.setTitle(title);
        r.setSymptom("  500 이 났다  ");
        r.setRootCause("커넥션 풀 고갈");
        r.setResolution("타임아웃 조정");
        r.setTags(List.of("Connection Pool", "db"));
        r.setReferenceLinks(List.of("PR: https://example.com/1"));
        return r;
    }

    @Test
    void 내_것만_최근_발생일부터_본문까지_보인다() {
        service.create(ME, request("옛 장애", "2025-01-01"));
        service.create(ME, request("새 장애", "2026-03-01"));
        service.create(OTHER, request("남의 장애", "2026-12-01"));

        List<TroubleshootingNoteDetailDto> mine = service.findAll(ME);

        assertEquals(List.of("새 장애", "옛 장애"), mine.stream().map(TroubleshootingNoteDetailDto::getTitle).toList());
        TroubleshootingNoteDetailDto first = mine.get(0);
        assertEquals("500 이 났다", first.getSymptom());
        assertEquals(List.of("connection-pool", "db"), first.getTags());
        assertEquals("https://example.com/1", first.getReferenceLinks().get(0).url());
        assertNull(first.getSlug());
    }

    @Test
    void 남의_기록은_고치지도_지우지도_못한다() {
        Long othersId = service.create(OTHER, request("남의 장애", "2026-01-01")).getId();

        assertThrows(NoSuchElementException.class, () -> service.update(ME, othersId, request("가로채기", "2026-01-01")));
        assertThrows(NoSuchElementException.class, () -> service.delete(ME, othersId));
        assertEquals("남의 장애", service.findAll(OTHER).get(0).getTitle());
    }

    @Test
    void 수정과_삭제() {
        Long id = service.create(ME, request("처음", "2026-01-01")).getId();

        assertEquals("고침", service.update(ME, id, request("고침", "2026-01-02")).getTitle());
        service.delete(ME, id);
        assertTrue(service.findAll(ME).isEmpty());
    }

    @Test
    void 필수칸과_본문_길이를_검사한다() {
        TroubleshootingNoteRequest noCause = request("원인 없음", "2026-01-01");
        noCause.setRootCause(" ");
        assertThrows(IllegalArgumentException.class, () -> service.create(ME, noCause));

        TroubleshootingNoteRequest tooLong = request("긴 글", "2026-01-01");
        tooLong.setSymptom("가".repeat(10_001));
        assertThrows(IllegalArgumentException.class, () -> service.create(ME, tooLong));
        assertTrue(service.findAll(ME).isEmpty());
    }
}
