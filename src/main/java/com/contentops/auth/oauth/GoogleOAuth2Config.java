package com.contentops.auth.oauth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.util.StringUtils;

/**
 * 구글 OAuth2 클라이언트 등록. GOOGLE_CLIENT_ID 와 GOOGLE_CLIENT_SECRET 이 둘 다 있을 때만 켠다.
 * 키가 없는 로컬·CI 에서도 나머지 기능(JWT 인증 API)은 그대로 돌아야 하기 때문이다.
 *
 * @ConditionalOnProperty 대신 직접 조건을 만든 이유: @ConditionalOnProperty 는 값이 빈 문자열("GOOGLE_CLIENT_ID=")이어도
 * "있음"으로 판단해 켜 버리고, 그러면 빈 client-id 로 기동이 실패한다. 빈 값도 "없음"으로 봐야 한다.
 */
@Configuration
@Conditional(GoogleOAuth2Config.CredentialsPresent.class)
public class GoogleOAuth2Config {

    static final String CLIENT_ID = "GOOGLE_CLIENT_ID";
    static final String CLIENT_SECRET = "GOOGLE_CLIENT_SECRET";

    @Bean
    public ClientRegistrationRepository clientRegistrationRepository(
            @Value("${" + CLIENT_ID + "}") String clientId,
            @Value("${" + CLIENT_SECRET + "}") String clientSecret) {
        // CommonOAuth2Provider.GOOGLE: 구글 엔드포인트·scope(openid, profile, email)·redirect URI
        // ({baseUrl}/login/oauth2/code/google)가 미리 채워진 빌더.
        return new InMemoryClientRegistrationRepository(
                CommonOAuth2Provider.GOOGLE.getBuilder("google")
                        .clientId(clientId)
                        .clientSecret(clientSecret)
                        .build());
    }

    static class CredentialsPresent extends SpringBootCondition {
        @Override
        public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
            boolean present = StringUtils.hasText(context.getEnvironment().getProperty(CLIENT_ID))
                    && StringUtils.hasText(context.getEnvironment().getProperty(CLIENT_SECRET));
            return present
                    ? ConditionOutcome.match("google oauth2 credentials present")
                    : ConditionOutcome.noMatch("GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET not set");
        }
    }
}
