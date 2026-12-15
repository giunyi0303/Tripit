package com.tripit.common.config;

import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Configuration;

/** application.properties의 tripit.* 값을 읽는 설정 클래스를 찾아 등록한다. */
@Configuration
@ConfigurationPropertiesScan("com.tripit")
public class PropertiesConfig {
}
