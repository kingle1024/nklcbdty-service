package com.nklcbdty.api.common.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DatabaseReachabilityTest {

    @Test
    @DisplayName("연결되면 true")
    void reachable() throws Exception {
        DataSource ds = mock(DataSource.class);
        when(ds.getConnection()).thenReturn(mock(Connection.class));

        assertThat(DatabaseReachability.isReachable(ds)).isTrue();
    }

    @Test
    @DisplayName("한 번 실패하면 잠시 동안은 다시 연결을 시도하지 않는다 — 타임아웃을 매번 기다리지 않게")
    void remembersFailure() throws Exception {
        DataSource ds = mock(DataSource.class);
        when(ds.getConnection()).thenThrow(new SQLException("Connect timed out"));

        assertThat(DatabaseReachability.isReachable(ds)).isFalse();
        assertThat(DatabaseReachability.isReachable(ds)).isFalse();
        assertThat(DatabaseReachability.isReachable(ds)).isFalse();

        verify(ds, times(1)).getConnection();
    }

    @Test
    @DisplayName("DataSource 별로 상태를 따로 둔다")
    void perDataSource() throws Exception {
        DataSource down = mock(DataSource.class);
        when(down.getConnection()).thenThrow(new SQLException("down"));
        DataSource up = mock(DataSource.class);
        when(up.getConnection()).thenReturn(mock(Connection.class));

        assertThat(DatabaseReachability.isReachable(down)).isFalse();
        assertThat(DatabaseReachability.isReachable(up)).isTrue();
    }
}
