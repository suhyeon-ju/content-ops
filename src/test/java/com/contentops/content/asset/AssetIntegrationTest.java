package com.contentops.content.asset;

import com.contentops.auth.domain.MemberRole;
import com.contentops.auth.service.AuthService;
import com.contentops.auth.service.MemberService;
import com.contentops.support.TestMembers;
import com.contentops.support.TestMembers.LoggedIn;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 자산 presigned URL. URL 발급·권한·검증은 저장소 없이 돈다(서명은 로컬 계산).
 * 실제 업로드 테스트만 MinIO(localhost:9000)가 떠 있어야 하며, 없으면 건너뛴다(결과에 skipped 로 보인다).
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("자산 presigned URL")
class AssetIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberService memberService;
    @Autowired AuthService authService;
    @Autowired AssetStorage storage;

    TestMembers members;
    LoggedIn creator;

    @BeforeEach
    void setUp() {
        members = new TestMembers(memberService, authService, jdbc);
        creator = members.login(MemberRole.CREATOR);
    }

    @AfterEach
    void cleanUp() {
        members.cleanUp();
    }

    @Test
    @DisplayName("본인 초안에 URL 발급: 서명된 PUT URL(10분) + asset 메타 1건")
    void URL_발급() throws Exception {
        long id = contentIn("DRAFT", creator);

        JsonNode res = json(presign(creator, id, "image/png", 1234)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.method").value("PUT")));

        String url = res.get("uploadUrl").asText();
        assertThat(url).contains("/contentops-assets/contents/" + id + "/")
                .contains("X-Amz-Signature=")
                .contains("X-Amz-Expires=600");
        assertThat(res.get("s3Key").asText()).startsWith("contents/" + id + "/").endsWith(".png");
        Long count = jdbc.queryForObject(
                "select count(*) from asset where content_id = ? and bytes = 1234 and content_type = 'image/png'",
                Long.class, id);
        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("남의 콘텐츠·REVIEWER 는 403, asset 은 생기지 않는다")
    void 권한_403() throws Exception {
        long id = contentIn("DRAFT", creator);
        LoggedIn other = members.login(MemberRole.CREATOR);
        LoggedIn reviewer = members.login(MemberRole.REVIEWER);

        presign(other, id, "image/png", 10).andExpect(status().isForbidden());
        presign(reviewer, id, "image/png", 10).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from asset where content_id = ?", Long.class, id)).isZero();
    }

    @Test
    @DisplayName("허용되지 않은 형식(text/html)·10MB 초과는 400, 생성 중 콘텐츠는 400 INVALID_STATUS_TRANSITION")
    void 입력_검증() throws Exception {
        long id = contentIn("DRAFT", creator);
        long generating = contentIn("GENERATING", creator);

        presign(creator, id, "text/html", 10)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        presign(creator, id, "image/png", AssetService.MAX_BYTES + 1)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        presign(creator, generating, "image/png", 10)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    }

    @Test
    @DisplayName("실제 업로드(MinIO 필요): 발급 URL 로 PUT 성공, 신고와 다른 크기는 거부")
    void 실제_업로드() throws Exception {
        Assumptions.assumeTrue(minioReachable(), "MinIO(localhost:9000) 미기동 — 실제 업로드 검증 건너뜀");
        long id = contentIn("DRAFT", creator);
        byte[] file = "fake png bytes for upload test".getBytes();

        JsonNode res = json(presign(creator, id, "image/png", file.length).andExpect(status().isOk()));
        HttpClient http = HttpClient.newHttpClient();
        HttpResponse<String> ok = http.send(HttpRequest.newBuilder(URI.create(res.get("uploadUrl").asText()))
                .header("Content-Type", "image/png")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(file)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(ok.statusCode()).isEqualTo(200);
        assertThat(storage.objectSize(res.get("s3Key").asText())).isEqualTo(file.length);

        JsonNode second = json(presign(creator, id, "image/png", file.length).andExpect(status().isOk()));
        HttpResponse<String> tooBig = http.send(HttpRequest.newBuilder(URI.create(second.get("uploadUrl").asText()))
                .header("Content-Type", "image/png")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(new byte[file.length + 100])).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(tooBig.statusCode()).isEqualTo(403); // SignatureDoesNotMatch
    }

    // --- helpers ---

    private long contentIn(String status, LoggedIn owner) {
        return jdbc.queryForObject("insert into content (title, status, creator_id) values ('a', ?, ?) returning id",
                Long.class, status, owner.id());
    }

    private ResultActions presign(LoggedIn who, long id, String type, long bytes) throws Exception {
        return mvc.perform(post("/api/contents/{id}/assets/presigned-url", id)
                .header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"contentType\":\"" + type + "\",\"bytes\":" + bytes + "}"));
    }

    private JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static boolean minioReachable() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("localhost", 9000), 500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
