package com.contentops.content.domain;

import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Content 도메인 규칙 (DB 없음)")
class ContentTest {

    @Test
    @DisplayName("새 초안은 DRAFT 다")
    void 새_초안은_DRAFT() {
        assertThat(Content.draft(1L, "t", "b").getStatus()).isEqualTo(ContentStatus.DRAFT);
    }

    @Test
    @DisplayName("허용된 전이는 상태를 바꾸고 이전 상태를 돌려준다")
    void 허용된_전이() {
        Content content = Content.draft(1L, "t", "b");

        ContentStatus previous = content.changeStatus(ContentStatus.GENERATING);

        assertThat(previous).isEqualTo(ContentStatus.DRAFT);
        assertThat(content.getStatus()).isEqualTo(ContentStatus.GENERATING);
    }

    @Test
    @DisplayName("잘못된 전이(DRAFT → PUBLISHED)는 INVALID_STATUS_TRANSITION 이고 상태는 그대로다")
    void 잘못된_전이() {
        Content content = Content.draft(1L, "t", "b");

        assertThatThrownBy(() -> content.changeStatus(ContentStatus.PUBLISHED))
                .isInstanceOf(InvalidStatusTransitionException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.INVALID_STATUS_TRANSITION);
        assertThat(content.getStatus()).isEqualTo(ContentStatus.DRAFT);
    }

    @Test
    @DisplayName("GENERATING 상태에서는 수정할 수 없다")
    void 생성중_수정_불가() {
        Content content = Content.draft(1L, "t", "b");
        content.changeStatus(ContentStatus.GENERATING);

        assertThatThrownBy(() -> content.edit("new", null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.INVALID_STATUS_TRANSITION);
        assertThat(content.getTitle()).isEqualTo("t");
    }

    @Test
    @DisplayName("수정 시 null 은 유지, 값은 변경, 공백 제목은 VALIDATION_FAILED")
    void 부분_수정() {
        Content content = Content.draft(1L, "t", "b");

        content.edit(null, "new body");
        assertThat(content.getTitle()).isEqualTo("t");
        assertThat(content.getBody()).isEqualTo("new body");

        assertThatThrownBy(() -> content.edit("   ", null))
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    @DisplayName("소유자 판별")
    void 소유자() {
        Content content = Content.draft(7L, "t", null);

        assertThat(content.isOwnedBy(7L)).isTrue();
        assertThat(content.isOwnedBy(8L)).isFalse();
    }
}
