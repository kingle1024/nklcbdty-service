package com.nklcbdty.api.ai.rag;

import javax.sql.DataSource;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.nklcbdty.api.common.db.DatabaseReachability;

import lombok.extern.slf4j.Slf4j;

/**
 * {@link JobEmbeddingIndexer#indexBatch()} 를 주기적으로 부른다.
 *
 * <p>indexBatch 는 {@code @Transactional} 이라 DB 가 죽어 있으면 메서드 안에 들어가기도 전에
 * 트랜잭션 시작에서 터지고, 스케줄러가 매 분 스택트레이스 전체를 남겼다. 여기서 먼저 DB 에 붙는지
 * 보고, 안 되면 한 줄만 남기고 건너뛴다.</p>
 */
@Slf4j
@Component
public class JobEmbeddingSchedule {

    private final JobEmbeddingIndexer indexer;
    private final DataSource dataSource;

    public JobEmbeddingSchedule(JobEmbeddingIndexer indexer, DataSource dataSource) {
        this.indexer = indexer;
        this.dataSource = dataSource;
    }

    @Scheduled(fixedDelay = 60_000L, initialDelay = 30_000L)
    public void run() {
        if (!DatabaseReachability.isReachable(dataSource)) return;
        try {
            indexer.indexBatch();
        } catch (Exception e) {
            log.warn("임베딩 배치 실패: {}", e.getMessage());
        }
    }
}
