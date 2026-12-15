package com.tripit.course.engine;

import com.tripit.course.CourseProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EngineConfig {

    @Bean
    public CourseScorer courseScorer(CourseProperties props) {
        return new CourseScorer(props.score());
    }

    @Bean
    public CombinationEngine combinationEngine(CourseProperties props, CourseScorer scorer) {
        return new CombinationEngine(props, scorer);
    }

    @Bean
    public CourseSelector courseSelector(CourseProperties props) {
        return new CourseSelector(props.score().diversityPenalty());
    }
}
