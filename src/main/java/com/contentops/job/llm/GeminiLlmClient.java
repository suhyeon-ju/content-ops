package com.contentops.job.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Gemini generateContent REST 호출. app.llm.provider=gemini 일 때만 빈이 된다.
 * SDK 대신 RestClient 를 쓴 이유: 의존성을 늘리지 않고(CLAUDE.md 2장), 타임아웃·에러 분류를 직접 통제한다.
 * 키는 URL 쿼리(?key=)가 아니라 헤더로 보낸다 — URL 은 접근 로그·프록시 로그에 남기 쉽다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.llm.provider", havingValue = "gemini")
public class GeminiLlmClient implements LlmClient {

    private static final String BASE_URL = "https://generativelanguage.googleapis.com";
    // 연결은 빨리 포기하고, 생성은 긴 응답을 감안해 넉넉히. 무한 대기하면 워커 스레드가 묶여 큐 전체가 멈춘다.
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    private final RestClient restClient;
    private final String model;

    public GeminiLlmClient(LlmProperties properties,
                           @Value("${GEMINI_API_KEY:}") String apiKey,
                           RestClient.Builder builder) {
        // 키나 모델이 없으면 첫 job 에서 실패하는 대신 기동 시점에 실패시킨다.
        if (!StringUtils.hasText(apiKey)) {
            throw new IllegalStateException("app.llm.provider=gemini 인데 GEMINI_API_KEY 가 비어 있습니다.");
        }
        if (!StringUtils.hasText(properties.model())) {
            throw new IllegalStateException("app.llm.provider=gemini 인데 app.llm.model(LLM_MODEL) 이 비어 있습니다.");
        }
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
        requestFactory.setReadTimeout(READ_TIMEOUT);
        this.restClient = builder
                .baseUrl(BASE_URL)
                .requestFactory(requestFactory)
                .defaultHeader("x-goog-api-key", apiKey)
                .build();
        this.model = properties.model();
    }

    @Override
    public LlmResult generate(String prompt) {
        GenerateResponse response;
        try {
            response = restClient.post()
                    .uri("/v1beta/models/{model}:generateContent", model)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("contents", List.of(Map.of("parts", List.of(Map.of("text", prompt))))))
                    .retrieve()
                    .body(GenerateResponse.class);
        } catch (HttpClientErrorException.TooManyRequests e) {
            throw new LlmException("LLM_RATE_LIMITED", true, "rate limited", e);
        } catch (HttpClientErrorException e) {
            // 400(요청 형식)·401/403(키)·404(모델명)는 다시 보내도 같은 결과다.
            throw new LlmException("LLM_CLIENT_ERROR_" + e.getStatusCode().value(), false, "client error", e);
        } catch (HttpServerErrorException e) {
            throw new LlmException("LLM_SERVER_ERROR", true, "server error " + e.getStatusCode().value(), e);
        } catch (ResourceAccessException e) {
            // 연결 실패·읽기 타임아웃 등 I/O 오류
            throw new LlmException("LLM_TIMEOUT", true, "I/O error", e);
        }
        return toResult(response);
    }

    private static LlmResult toResult(GenerateResponse response) {
        String text = (response == null || response.candidates() == null) ? null
                : response.candidates().stream()
                .filter(c -> c.content() != null && c.content().parts() != null)
                .flatMap(c -> c.content().parts().stream())
                .map(Part::text)
                .filter(StringUtils::hasText)
                .findFirst()
                .orElse(null);
        if (text == null) {
            // 안전 필터 차단 등. 같은 프롬프트를 다시 보내도 같은 결과일 가능성이 높아 재시도하지 않는다.
            throw new LlmException("LLM_EMPTY_RESPONSE", false, "no text in response");
        }
        Usage usage = response.usageMetadata();
        int promptTokens = (usage == null || usage.promptTokenCount() == null) ? 0 : usage.promptTokenCount();
        int completionTokens = (usage == null || usage.candidatesTokenCount() == null) ? 0 : usage.candidatesTokenCount();
        return new LlmResult(text, promptTokens, completionTokens);
    }

    // --- 응답 중 쓰는 필드만 매핑한다 ---

    @JsonIgnoreProperties(ignoreUnknown = true)
    record GenerateResponse(List<Candidate> candidates, Usage usageMetadata) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Candidate(CandidateContent content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record CandidateContent(List<Part> parts) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Part(String text) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Usage(Integer promptTokenCount, Integer candidatesTokenCount) {
    }
}
