package com.tripit.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;

import static org.assertj.core.api.Assertions.assertThat;

class KakaoOAuth2ClientConfigTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(KakaoOAuth2ClientConfig.class)
            .withInitializer(context -> {
                try {
                    context.getEnvironment().getPropertySources()
                            .addLast(new ResourcePropertySource("classpath:application.properties"));
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });

    @Test
    void registersKakaoUsingEnvironmentValuesAndNicknameOnly() {
        runner.withPropertyValues("KAKAO_LOGIN_CLIENT_ID=test-client", "KAKAO_LOGIN_CLIENT_SECRET=test-secret",
                "KAKAO_LOGIN_REDIRECT_URI=http://localhost:8080/login/oauth2/code/kakao")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var kakao = context.getBean(ClientRegistrationRepository.class).findByRegistrationId("kakao");
                    assertThat(kakao.getClientId()).isEqualTo("test-client");
                    assertThat(kakao.getClientSecret()).isEqualTo("test-secret");
                    assertThat(kakao.getRedirectUri()).isEqualTo("http://localhost:8080/login/oauth2/code/kakao");
                    assertThat(kakao.getClientAuthenticationMethod()).isEqualTo(ClientAuthenticationMethod.CLIENT_SECRET_POST);
                    assertThat(kakao.getScopes()).containsExactly("profile_nickname");
                    assertThat(kakao.getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName()).isEqualTo("id");
                });
    }

    @Test
    void leavesExistingLoginAvailableWithoutKakaoCredentials() {
        runner.withPropertyValues("KAKAO_LOGIN_CLIENT_ID=", "KAKAO_LOGIN_CLIENT_SECRET=")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(ClientRegistrationRepository.class);
                });
    }

    @Test
    void rejectsMissingSecretWithoutDisclosingCredentials() {
        runner.withPropertyValues("KAKAO_LOGIN_CLIENT_ID=test-client", "KAKAO_LOGIN_CLIENT_SECRET=")
                .run(context -> assertThat(context).hasFailed());
    }
}
