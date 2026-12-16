package com.contentops.content;

import com.contentops.auth.domain.MemberRole;
import com.contentops.auth.service.AuthService;
import com.contentops.auth.service.MemberService;
import com.contentops.support.TestMembers;
import com.contentops.support.TestMembers.LoggedIn;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 콘텐츠 CRUD·권한·캐시·낙관적 락. docker compose up -d postgres redis 상태에서 돈다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("콘텐츠 API (CRUD·캐시·낙관적 락)")
class ContentApiIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired MemberService memberService;
    @Autowired AuthService authService;

    TestMembers members;

    @BeforeEach
    void setUp() {
        members = new TestMembers(memberService, authService, jdbc);
    }

    @AfterEach
    void cleanUp() {
        members.cleanUp();
    }

    @Test
    @DisplayName("CREATOR 가 초안을 만들면 201 + DRAFT + Location")
    void 초안_생성() throws Exception {
        LoggedIn creator = members.login(MemberRole.CREATOR);

        mvc.perform(post("/api/contents").header("Authorization", creator.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"첫 글\",\"body\":\"본문\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.creatorId").value(creator.id()))
                .andExpect(jsonPath("$.version").value(0));
    }

    @Test
    @DisplayName("REVIEWER 는 초안을 만들 수 없다 → 403")
    void 리뷰어_초안_생성_403() throws Exception {
        LoggedIn reviewer = members.login(MemberRole.REVIEWER);

        mvc.perform(post("/api/contents").header("Authorization", reviewer.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"t\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("제목이 비면 400 VALIDATION_FAILED")
    void 제목_누락_400() throws Exception {
        LoggedIn creator = members.login(MemberRole.CREATOR);

        mvc.perform(post("/api/contents").header("Authorization", creator.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("목록: 상태 필터가 적용되고 페이지 정보가 온다")
    void 목록_상태_필터() throws Exception {
        LoggedIn creator = members.login(MemberRole.CREATOR);
        long draftId = createContent(creator, "draft");
        long reviewId = createContent(creator, "review");
        jdbc.update("update content set status = 'REVIEW_REQUESTED' where id = ?", reviewId);

        String body = mvc.perform(get("/api/contents").header("Authorization", creator.bearer())
                        .param("status", "REVIEW_REQUESTED").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(100))
                .andReturn().getResponse().getContentAsString();

        JsonNode items = objectMapper.readTree(body).get("items");
        assertThat(items.findValuesAsText("status")).containsOnly("REVIEW_REQUESTED");
        assertThat(items.findValues("id").stream().map(JsonNode::asLong))
                .contains(reviewId)
                .doesNotContain(draftId);
    }

    @Test
    @DisplayName("목록: 없는 상태값·size 상한 초과는 400 VALIDATION_FAILED")
    void 목록_잘못된_파라미터() throws Exception {
        LoggedIn creator = members.login(MemberRole.CREATOR);

        mvc.perform(get("/api/contents").header("Authorization", creator.bearer()).param("status", "NOPE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(get("/api/contents").header("Authorization", creator.bearer()).param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("상세 2회 조회: 두 번째는 캐시에서 응답한다(DB 를 직접 바꿔도 옛 값)")
    void 상세_캐시() throws Exception {
        LoggedIn creator = members.login(MemberRole.CREATOR);
        long id = createContent(creator, "원래 제목");

        detail(creator, id).andExpect(jsonPath("$.title").value("원래 제목"));
        assertThat(redis.hasKey("contentDetail::" + id)).isTrue();

        // 앱을 거치지 않고 DB 만 바꾼다. 두 번째 조회가 DB 를 봤다면 새 제목이 나와야 한다.
        jdbc.update("update content set title = 'DB 직접 수정' where id = ?", id);

        detail(creator, id).andExpect(jsonPath("$.title").value("원래 제목"));
    }

    @Test
    @DisplayName("수정하면 캐시가 비워져 다음 조회는 새 값, version 이 1 오른다")
    void 수정_후_캐시_evict() throws Exception {
        LoggedIn creator = members.login(MemberRole.CREATOR);
        long id = createContent(creator, "before");
        detail(creator, id).andExpect(jsonPath("$.title").value("before"));

        update(creator, id, "after", 0)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("after"))
                .andExpect(jsonPath("$.version").value(1));

        detail(creator, id)
                .andExpect(jsonPath("$.title").value("after"))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    @DisplayName("남의 콘텐츠 수정은 403 FORBIDDEN")
    void 남의_콘텐츠_수정_403() throws Exception {
        LoggedIn owner = members.login(MemberRole.CREATOR);
        LoggedIn other = members.login(MemberRole.CREATOR);
        long id = createContent(owner, "mine");

        update(other, id, "hacked", 0)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("옛 version 으로 수정하면 409 CONCURRENT_MODIFICATION")
    void 옛_버전_수정_409() throws Exception {
        LoggedIn creator = members.login(MemberRole.CREATOR);
        long id = createContent(creator, "v0");
        update(creator, id, "v1", 0).andExpect(status().isOk());

        // 다른 탭에서 version 0 을 보고 있던 사용자가 저장하는 상황
        update(creator, id, "stale", 0)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    @DisplayName("GENERATING 상태 콘텐츠 수정은 400 INVALID_STATUS_TRANSITION")
    void 생성중_수정_400() throws Exception {
        LoggedIn creator = members.login(MemberRole.CREATOR);
        long id = createContent(creator, "t");
        jdbc.update("update content set status = 'GENERATING' where id = ?", id);

        update(creator, id, "x", 0)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    }

    @Test
    @DisplayName("없는 콘텐츠는 404 NOT_FOUND, 토큰 없으면 401")
    void 없는_콘텐츠_404() throws Exception {
        LoggedIn creator = members.login(MemberRole.CREATOR);

        detail(creator, Long.MAX_VALUE)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get("/api/contents/1")).andExpect(status().isUnauthorized());
    }

    // --- helpers ---

    private long createContent(LoggedIn who, String title) throws Exception {
        String body = mvc.perform(post("/api/contents").header("Authorization", who.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", title, "body", "b"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }

    private org.springframework.test.web.servlet.ResultActions detail(LoggedIn who, long id) throws Exception {
        return mvc.perform(get("/api/contents/{id}", id).header("Authorization", who.bearer()));
    }

    private org.springframework.test.web.servlet.ResultActions update(LoggedIn who, long id, String title, long version)
            throws Exception {
        Map<String, Object> req = new HashMap<>();
        req.put("title", title);
        req.put("version", version);
        return mvc.perform(patch("/api/contents/{id}", id).header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)));
    }
}
