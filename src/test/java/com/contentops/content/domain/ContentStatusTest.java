package com.contentops.content.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static com.contentops.content.domain.ContentStatus.APPROVED;
import static com.contentops.content.domain.ContentStatus.DRAFT;
import static com.contentops.content.domain.ContentStatus.FAILED;
import static com.contentops.content.domain.ContentStatus.GENERATING;
import static com.contentops.content.domain.ContentStatus.PUBLISHED;
import static com.contentops.content.domain.ContentStatus.REJECTED;
import static com.contentops.content.domain.ContentStatus.REVIEW_REQUESTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("콘텐츠 상태 전이표")
class ContentStatusTest {

    /** 테스트가 기대하는 전이표를 따로 적어 둔다. 운영 코드와 어긋나면 여기서 깨진다. */
    private static final Map<ContentStatus, Set<ContentStatus>> EXPECTED = new EnumMap<>(ContentStatus.class);

    static {
        EXPECTED.put(DRAFT, EnumSet.of(GENERATING));
        EXPECTED.put(GENERATING, EnumSet.of(REVIEW_REQUESTED, FAILED));
        EXPECTED.put(REVIEW_REQUESTED, EnumSet.of(APPROVED, REJECTED));
        EXPECTED.put(APPROVED, EnumSet.of(PUBLISHED));
        EXPECTED.put(PUBLISHED, EnumSet.noneOf(ContentStatus.class));
        EXPECTED.put(FAILED, EnumSet.noneOf(ContentStatus.class));
        EXPECTED.put(REJECTED, EnumSet.of(GENERATING));
    }

    @Test
    @DisplayName("7개 상태 × 7개 상태 전부가 기대한 전이표와 일치한다")
    void 모든_전이_조합이_기대표와_일치한다() {
        for (ContentStatus from : ContentStatus.values()) {
            Set<ContentStatus> expectedNext = EXPECTED.get(from);
            assertThat(expectedNext)
                    .as("%s 의 기대 전이표가 테스트에 정의돼 있어야 한다", from)
                    .isNotNull();

            for (ContentStatus to : ContentStatus.values()) {
                assertThat(from.canTransitionTo(to))
                        .as("%s → %s 는 %s 여야 한다", from, to, expectedNext.contains(to) ? "허용" : "거부")
                        .isEqualTo(expectedNext.contains(to));
            }
        }
    }

    @Test
    @DisplayName("정상 흐름: 초안 → 생성중 → 검수요청 → 승인 → 발행")
    void 정상_흐름을_따라간다() {
        ContentStatus status = DRAFT;
        for (ContentStatus next : new ContentStatus[]{GENERATING, REVIEW_REQUESTED, APPROVED, PUBLISHED}) {
            assertThat(status.canTransitionTo(next))
                    .as("%s → %s", status, next)
                    .isTrue();
            status = next;
        }
        assertThat(status).isEqualTo(PUBLISHED);
    }

    @Test
    @DisplayName("생성이 3회 실패하면 FAILED 로 가고 거기서 끝난다")
    void 실패는_종료_상태다() {
        assertThat(GENERATING.canTransitionTo(FAILED)).isTrue();
        assertThat(FAILED.allowedNext()).isEmpty();
        assertThat(FAILED.canTransitionTo(GENERATING)).isFalse();
    }

    @Test
    @DisplayName("반려된 콘텐츠는 다시 생성 요청할 수 있다")
    void 반려_뒤_재생성이_가능하다() {
        assertThat(REVIEW_REQUESTED.canTransitionTo(REJECTED)).isTrue();
        assertThat(REJECTED.canTransitionTo(GENERATING)).isTrue();
    }

    @Test
    @DisplayName("검수를 건너뛰거나 같은 상태로 되돌리는 전이는 거부한다")
    void 건너뛰기와_자기_전이는_거부한다() {
        assertThat(DRAFT.canTransitionTo(APPROVED)).isFalse();
        assertThat(DRAFT.canTransitionTo(PUBLISHED)).isFalse();
        assertThat(GENERATING.canTransitionTo(DRAFT)).isFalse();
        assertThat(APPROVED.canTransitionTo(REVIEW_REQUESTED)).isFalse();
        assertThat(APPROVED.canTransitionTo(APPROVED)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(ContentStatus.class)
    @DisplayName("모든 상태는 다음 상태 목록을 갖는다(null 이 아니다)")
    void 모든_상태가_전이_목록을_갖는다(ContentStatus status) {
        assertThat(status.allowedNext()).isNotNull();
    }

    @ParameterizedTest
    @EnumSource(ContentStatus.class)
    @DisplayName("allowedNext 는 수정할 수 없다")
    void 전이_목록은_불변이다(ContentStatus status) {
        assertThatThrownBy(() -> status.allowedNext().add(DRAFT))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("null 로의 전이는 NPE 로 막는다")
    void null_전이는_거부한다() {
        assertThatThrownBy(() -> DRAFT.canTransitionTo(null))
                .isInstanceOf(NullPointerException.class);
    }
}
