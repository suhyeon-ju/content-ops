package com.contentops.auth;

import com.contentops.auth.domain.MemberRole;
import com.contentops.auth.jwt.JwtConfig;
import com.contentops.auth.service.AuthService;
import com.contentops.auth.service.MemberService;
import com.contentops.auth.web.dto.TokenResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Day 2 완료 기준을 고정한다: 401 / 200 / 403 / refresh 재발급.
 * docker compose up -d postgres redis 상태에서 돈다. 만든 회원은 테스트마다 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("인증·인가 (JWT + RBAC)")
class AuthIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberService memberService;
    @Autowired AuthService authService;

    private final List<Long> createdMemberIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        createdMemberIds.forEach(id -> {
            authService.logout(id);
            jdbc.update("delete from member where id = ?", id);
        });
    }

    @Test
    @DisplayName("토큰 없이 보호 API 를 부르면 401 UNAUTHORIZED + traceId")
    void 토큰_없으면_401() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(header().exists("X-Trace-Id"));
    }

    @Test
    @DisplayName("CREATOR 토큰으로 /api/me 를 부르면 200 과 내 역할이 온다")
    void 내_정보_조회() throws Exception {
        TokenResponse tokens = login(MemberRole.CREATOR);

        mvc.perform(get("/api/me").header("Authorization", bearer(tokens.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("CREATOR"))
                .andExpect(jsonPath("$.providerId").doesNotExist());
    }

    @Test
    @DisplayName("CREATOR 전용 API: CREATOR 는 200")
    void CREATOR_전용_API_CREATOR_는_200() throws Exception {
        TokenResponse tokens = login(MemberRole.CREATOR);

        mvc.perform(get("/test/creator-only").header("Authorization", bearer(tokens.accessToken())))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("CREATOR 전용 API: REVIEWER 는 403 FORBIDDEN")
    void CREATOR_전용_API_REVIEWER_는_403() throws Exception {
        TokenResponse tokens = login(MemberRole.REVIEWER);

        mvc.perform(get("/test/creator-only").header("Authorization", bearer(tokens.accessToken())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("다른 키로 서명한(위조) 토큰은 401")
    void 위조_토큰은_401() throws Exception {
        String forged = signWithOtherKey(Map.of(
                JwtConfig.CLAIM_TYPE, JwtConfig.TYPE_ACCESS,
                JwtConfig.CLAIM_ROLES, List.of("ADMIN")));

        mvc.perform(get("/api/me").header("Authorization", bearer(forged)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("refresh 토큰을 access 대신 Bearer 로 보내면 401")
    void refresh_토큰으로_API_호출은_401() throws Exception {
        TokenResponse tokens = login(MemberRole.CREATOR);

        mvc.perform(get("/api/me").header("Authorization", bearer(tokens.refreshToken())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("refresh 로 access 재발급 성공, 같은 refresh 재사용은 401(회전)")
    void refresh_재발급과_재사용_차단() throws Exception {
        TokenResponse tokens = login(MemberRole.CREATOR);

        String body = refresh(tokens.refreshToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn().getResponse().getContentAsString();
        TokenResponse renewed = objectMapper.readValue(body, TokenResponse.class);

        // 새 access 로 보호 API 호출 가능
        mvc.perform(get("/api/me").header("Authorization", bearer(renewed.accessToken())))
                .andExpect(status().isOk());
        // 이미 쓴 refresh 는 거부
        refresh(tokens.refreshToken())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        assertThat(renewed.refreshToken()).isNotEqualTo(tokens.refreshToken());
    }

    @Test
    @DisplayName("로그아웃하면 그 refresh 로는 재발급할 수 없다")
    void 로그아웃_후_refresh_는_401() throws Exception {
        TokenResponse tokens = login(MemberRole.CREATOR);

        mvc.perform(post("/api/auth/logout").header("Authorization", bearer(tokens.accessToken())))
                .andExpect(status().isNoContent());
        refresh(tokens.refreshToken())
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("refresh 요청 본문이 비면 400 VALIDATION_FAILED")
    void refresh_본문_누락은_400() throws Exception {
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("health 는 토큰 없이 200 이고 상세 정보는 노출하지 않는다")
    void health_는_공개() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    // --- helpers ---

    /** 구글 로그인 성공 직후와 같은 경로(회원 upsert → 토큰 발급)로 토큰을 얻는다. 역할은 DB 에서 직접 부여한다. */
    private TokenResponse login(MemberRole role) {
        String sub = "test-" + UUID.randomUUID();
        Long id = memberService.upsertGoogleMember(sub, sub + "@example.com", "tester").getId();
        createdMemberIds.add(id);
        jdbc.update("update member set role = ? where id = ?", role.name(), id);
        return authService.issueTokens(memberService.getById(id));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mvc.perform(post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshToken))));
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String signWithOtherKey(Map<String, Object> extraClaims) {
        byte[] otherKey = "attacker-key-attacker-key-attacker-key-0000".getBytes(StandardCharsets.UTF_8);
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(new SecretKeySpec(otherKey, "HmacSHA256")));
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER).subject("1").issuedAt(now).expiresAt(now.plusSeconds(600));
        extraClaims.forEach(claims::claim);
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
                .getTokenValue();
    }

    /** 역할 검사 확인용 엔드포인트. 운영 코드에 임시 엔드포인트를 남기지 않으려고 테스트 쪽에만 둔다. */
    @TestConfiguration
    static class RoleProbeConfig {
        @Bean
        RoleProbeController roleProbeController() {
            return new RoleProbeController();
        }
    }

    @RestController
    static class RoleProbeController {
        @GetMapping("/test/creator-only")
        @PreAuthorize("hasRole('CREATOR')")
        String creatorOnly() {
            return "ok";
        }
    }
}
