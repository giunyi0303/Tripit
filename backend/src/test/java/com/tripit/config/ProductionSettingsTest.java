package com.tripit.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class ProductionSettingsTest {
    @Test
    void bootstrapIsAnExplicitOptInProfile() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.profiles.active=prod,bootstrap")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var env = context.getEnvironment();
                    assertThat(env.getProperty("spring.sql.init.mode")).isEqualTo("always");
                    assertThat(env.getProperty("spring.sql.init.schema-locations")).isEqualTo("classpath:db/railway-schema.sql");
                    assertThat(context.getResource("classpath:db/railway-schema.sql").exists()).isTrue();
                });
    }

    @Test
    void productionUsesRailwayPortAndSecureFirstPartySessionCookies() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.profiles.active=prod", "PORT=9080",
                        "TRIPIT_DB_URL=jdbc:mysql://mysql.railway.internal:3306/railway",
                        "TRIPIT_DB_USERNAME=test", "TRIPIT_DB_PASSWORD=test",
                        "TRIPIT_FRONTEND_BASE_URL=https://demo.example.com",
                        "KAKAO_LOGIN_REDIRECT_URI=https://demo.example.com/login/oauth2/code/kakao")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var env = context.getEnvironment();
                    assertThat(env.getActiveProfiles()).containsExactly("prod");
                    assertThat(env.getProperty("server.port")).isEqualTo("9080");
                    assertThat(env.getProperty("spring.datasource.url")).isEqualTo("jdbc:mysql://mysql.railway.internal:3306/railway");
                    assertThat(env.getProperty("server.servlet.session.cookie.secure")).isEqualTo("true");
                    assertThat(env.getProperty("server.servlet.session.cookie.same-site")).isEqualTo("lax");
                    assertThat(env.getProperty("tripit.auth.frontend-base-url")).isEqualTo("https://demo.example.com");
                    assertThat(env.getProperty("spring.config.import")).isNull();
                    assertThat(env.getProperty("spring.sql.init.mode")).isEqualTo("never");
                });
    }
}
