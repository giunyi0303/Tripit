package com.tripit.common.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * "오늘" 기준일을 테스트에서 고정할 수 있도록 Clock을 빈으로 둔다.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock(@Value("${tripit.zone:Asia/Seoul}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }
}
