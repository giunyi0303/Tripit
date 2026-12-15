package com.tripit.common.config;

import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Slf4j
@Configuration
@EnableAsync
public class AsyncConfig {

    public static final String AI_LOG_EXECUTOR = "aiLogExecutor";
    public static final String COURSE_ALERT_EXECUTOR = "courseAlertExecutor";

    /**
     * ai_call_logs 기록 전용 풀. 큐가 가득 차면 요청 스레드를 막지 않고 로그를 버린다.
     */
    @Bean(name = AI_LOG_EXECUTOR)
    public Executor aiLogExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(1000);
        executor.setThreadNamePrefix("ai-log-");
        executor.setRejectedExecutionHandler((task, pool) -> log.warn("ai_call_logs 큐가 가득 차서 로그 1건을 버림"));
        executor.initialize();
        return executor;
    }

    /**
     * 새 매물로 코스 알림을 확인하는 스레드. 한 번에 하나씩 확인하고, 큐가 가득 차도 다음 매물 등록 때 밀린 매물까지 함께 확인한다.
     */
    @Bean(name = COURSE_ALERT_EXECUTOR)
    public Executor courseAlertExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("course-alert-");
        executor.setRejectedExecutionHandler((task, pool) -> log.warn("코스 알림 큐가 가득 차서 이번 확인을 다음으로 미룸"));
        executor.initialize();
        return executor;
    }
}
