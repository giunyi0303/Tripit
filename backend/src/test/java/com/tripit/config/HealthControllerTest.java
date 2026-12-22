package com.tripit.config;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class HealthControllerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final HealthController controller = new HealthController(jdbc);

    @Test
    void connectedDatabaseIsHealthyAndNotCached() {
        when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);
        var result = controller.health();
        assertThat(result.getStatusCode().value()).isEqualTo(200);
        assertThat(result.getBody()).containsEntry("status", "UP");
        assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
    }

    @Test
    void disconnectedDatabaseReturnsUnavailableWithoutConnectionDetails() {
        when(jdbc.queryForObject("SELECT 1", Integer.class))
                .thenThrow(new DataAccessResourceFailureException("private database connection details"));
        var result = controller.health();
        assertThat(result.getStatusCode().value()).isEqualTo(503);
        assertThat(result.getBody()).containsOnlyKeys("status").containsEntry("status", "DOWN");
    }
}
