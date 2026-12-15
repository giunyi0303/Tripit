package com.tripit.external;

import tools.jackson.databind.ObjectMapper;
import com.tripit.external.place.PlaceClient;
import com.tripit.external.place.TourApiClient;
import com.tripit.external.route.KakaoMobilityClient;
import com.tripit.external.route.RouteClient;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;

@Slf4j
@Configuration
public class ExternalApiConfig {

    public static final String EXTERNAL_CALL_EXECUTOR = "externalCallExecutor";

    @Bean
    public RouteClient routeClient(ExternalApiProperties props) {
        log.info("카카오모빌리티 {}", props.kakaoMobility().enabled() ? "사용" : "키 없음: 직선거리로 이동시간 추정");
        return KakaoMobilityClient.create(props.kakaoMobility());
    }

    @Bean
    public PlaceClient placeClient(ExternalApiProperties props, ObjectMapper objectMapper) {
        log.info("TourAPI {}", props.tourApi().enabled() ? "사용" : "키 없음: 빈 일정 채우기 생략");
        return TourApiClient.create(props.tourApi(), objectMapper);
    }

    /**
     * 외부 API 병렬 호출용 (이동시간 검증, 빈 일정 채우기, 추천 이유 생성).
     * 대기 시간이 대부분인 I/O 호출이라 필요할 때 스레드를 늘리고, 상한을 넘으면 요청 스레드가 직접 실행한다.
     */
    @Bean(name = EXTERNAL_CALL_EXECUTOR, destroyMethod = "shutdown")
    public ExecutorService externalCallExecutor() {
        return new ThreadPoolExecutor(0, 64, 30, TimeUnit.SECONDS, new SynchronousQueue<>(),
                new CustomizableThreadFactory("external-"), new ThreadPoolExecutor.CallerRunsPolicy());
    }
}
