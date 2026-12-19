package com.nklcbdty.api.admin.crawl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import com.nklcbdty.api.crawler.run.CompanyCrawlRunner;
import com.nklcbdty.api.crawler.run.CrawlRunRecorder;

/**
 * 스프링이 이 빈을 실제로 만들 수 있는지.
 *
 * <p>생성자가 둘인데 어느 쪽에도 @Autowired 가 없으면 스프링은 기본 생성자를 찾다가
 * "No default constructor found" 로 기동을 죽인다. 나머지 테스트는 Mockito 로 직접 new 해서
 * 이걸 못 잡았고, 운영에서 새 컨테이너가 startup probe 에 계속 실패했다(2026-12-19).</p>
 */
class AdminCrawlServiceWiringTest {

    @Test
    void 스프링이_생성자를_골라_빈을_만든다() {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.registerBean(CompanyCrawlRunner.class, () -> mock(CompanyCrawlRunner.class));
            ctx.registerBean(CrawlRunRecorder.class, () -> mock(CrawlRunRecorder.class));
            ctx.registerBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class));
            ctx.register(AdminCrawlService.class);
            ctx.refresh();

            assertThat(ctx.getBean(AdminCrawlService.class)).isNotNull();
        }
    }
}
