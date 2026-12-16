package com.contentops.auth.config;

import com.contentops.auth.jwt.JwtConfig;
import com.contentops.auth.oauth.OAuth2LoginSuccessHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 인증 구조: 구글 OAuth2 는 "최초 로그인" 한 번에만 쓰고, 이후 모든 API 는 우리가 발급한 JWT(Bearer)로 인증한다.
 * 서버 세션을 두지 않아(stateless) api 파드를 여러 개 띄워도 세션 공유가 필요 없다.
 */
@Slf4j
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Qualifier("accessTokenDecoder") JwtDecoder accessTokenDecoder,
            SecurityErrorHandlers errorHandlers,
            ObjectProvider<ClientRegistrationRepository> clientRegistrations,
            OAuth2LoginSuccessHandler oauth2SuccessHandler) throws Exception {

        http
                // 쿠키가 아니라 Authorization 헤더로 인증하므로 CSRF 공격 대상이 아니다.
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/oauth2/**", "/login/oauth2/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/refresh").permitAll()
                        .requestMatchers("/error").permitAll()
                        // 기본은 거부가 아니라 "로그인 필요". 역할 검사는 각 엔드포인트의 @PreAuthorize 로 한다.
                        .anyRequest().authenticated())
                .oauth2ResourceServer(rs -> rs
                        .jwt(jwt -> jwt
                                .decoder(accessTokenDecoder)
                                .jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(errorHandlers.authenticationEntryPoint())
                        .accessDeniedHandler(errorHandlers.accessDeniedHandler()))
                .exceptionHandling(e -> e
                        // 미인증 요청을 구글 로그인 페이지로 302 리다이렉트하지 않고 401 JSON 으로 답한다.
                        .authenticationEntryPoint(errorHandlers.authenticationEntryPoint())
                        .accessDeniedHandler(errorHandlers.accessDeniedHandler()));

        if (clientRegistrations.getIfAvailable() != null) {
            http.oauth2Login(o -> o.successHandler(oauth2SuccessHandler));
        } else {
            log.info("구글 OAuth2 로그인 비활성: GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET 을 설정하면 켜집니다. "
                    + "JWT 인증 API 는 그대로 동작합니다.");
        }
        return http.build();
    }

    /** JWT 의 roles 클레임(["CREATOR"]) → 권한 ROLE_CREATOR. @PreAuthorize("hasRole('CREATOR')") 가 이것을 본다. */
    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(JwtConfig.CLAIM_ROLES);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }
}
