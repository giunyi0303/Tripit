package com.tripit.config;

import com.tripit.purchase.PurchaseIssueAccess;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, PurchaseIssueAccess purchaseIssueAccess)
            throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/products",
                                "/api/products/{productId}",
                                "/api/posts",
                                "/api/csrf",
                                "/api/members/{memberId}/profile"
                        ).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/members", "/api/login")
                        .permitAll()
                        // 코스 추천은 로그인 없이도 쓸 수 있다. 코스 저장과 저장한 코스는 로그인이 필요하다
                        .requestMatchers(HttpMethod.POST, "/api/courses/parse", "/api/courses/recommend",
                                "/api/courses/replace", "/api/courses/reasons", "/api/courses/tradeoffs",
                                "/api/courses/edit", "/api/courses/anchor")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/admin/purchase-issues/access").authenticated()
                        .requestMatchers("/api/admin/purchase-issues", "/api/admin/purchase-issues/**")
                        .access((authentication, context) ->
                                new AuthorizationDecision(purchaseIssueAccess.canManage(authentication.get())))
                        .anyRequest().authenticated()
                )
                .formLogin(login -> login
                        .loginProcessingUrl("/api/login")
                        .usernameParameter("loginId")
                        .successHandler((request, response, authentication) ->
                                response.setStatus(HttpServletResponse.SC_NO_CONTENT))
                        .failureHandler((request, response, exception) ->
                                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED))
                )
                .logout(logout -> logout
                        .logoutUrl("/api/logout")
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpServletResponse.SC_NO_CONTENT))
                )
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) ->
                                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED))
                );

        return http.build();
    }
}