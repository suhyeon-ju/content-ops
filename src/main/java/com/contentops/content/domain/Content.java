package com.contentops.content.domain;

import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * 콘텐츠. 상태는 {@link #changeStatus} 한 곳에서만 바뀐다(CLAUDE.md 5장 ①).
 * setter 를 두지 않아 서비스가 status 필드를 직접 덮어쓸 길이 없다.
 */
@Entity
@Table(name = "content")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Content {

    /**
     * 본문을 고칠 수 있는 상태. 생성 중·검수 중·승인·발행된 글을 고치면 사람이 검수한 내용과
     * 실제 발행 내용이 달라진다. 그래서 초안과 반려된 글만 수정할 수 있다.
     */
    private static final Set<ContentStatus> EDITABLE = EnumSet.of(ContentStatus.DRAFT, ContentStatus.REJECTED);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(columnDefinition = "text")
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ContentStatus status;

    // Member 연관관계 대신 id 만 둔다. 소유권 비교에는 id 면 충분하고, 지연 로딩·N+1 을 신경 쓸 일이 없다.
    @Column(name = "creator_id", nullable = false, updatable = false)
    private Long creatorId;

    @Column(name = "published_at")
    private Instant publishedAt;

    // 낙관적 락. 두 요청이 같은 버전을 읽고 동시에 고치면 늦게 커밋한 쪽이 실패한다(409).
    @Version
    @Column(nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    private Content(Long creatorId, String title, String body) {
        this.creatorId = Objects.requireNonNull(creatorId);
        this.title = title;
        this.body = body;
        this.status = ContentStatus.DRAFT;
    }

    public static Content draft(Long creatorId, String title, String body) {
        return new Content(creatorId, title, body);
    }

    /**
     * 유일한 상태 변경 경로. 허용 여부는 전이표에만 묻는다(여기에 상태별 if 를 늘리지 않는다).
     *
     * @return 바뀌기 전 상태(감사 로그의 from 에 쓴다)
     */
    public ContentStatus changeStatus(ContentStatus next) {
        if (!status.canTransitionTo(next)) {
            throw new InvalidStatusTransitionException(status, next);
        }
        ContentStatus previous = status;
        status = next;
        return previous;
    }

    /** 제목·본문 수정. null 인 값은 바꾸지 않는다(PATCH 의미). */
    public void edit(String newTitle, String newBody) {
        assertEditable();
        if (newTitle != null) {
            if (newTitle.isBlank()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED, "title: 비어 있을 수 없습니다.");
            }
            this.title = newTitle;
        }
        if (newBody != null) {
            this.body = newBody;
        }
    }

    /**
     * 생성 결과를 본문으로 받는다. 생성 중일 때만 가능하다 — 그 외 상태에서 덮어쓰면 검수·발행된 글이 바뀐다.
     * 원래 본문(작성자의 메모)은 job.prompt 스냅샷에 남는다.
     */
    public void applyGeneratedBody(String generated) {
        if (status != ContentStatus.GENERATING) {
            throw new InvalidStatusTransitionException(status, ContentStatus.REVIEW_REQUESTED);
        }
        this.body = generated;
    }

    /** 발행. 승인(APPROVED)된 글만 전이표를 통과한다. 발행 시각은 이 전이와 함께만 기록된다. */
    public ContentStatus publish(Instant now) {
        ContentStatus previous = changeStatus(ContentStatus.PUBLISHED);
        this.publishedAt = now;
        return previous;
    }

    /** 본문·첨부를 바꿀 수 있는 상태인지. 수정과 자산 업로드가 같은 규칙을 쓴다. */
    public void assertEditable() {
        if (!EDITABLE.contains(status)) {
            // 전이는 아니지만 "상태 규칙 위반"이라 같은 코드를 쓴다. 클라이언트는 code 하나로 "상태 때문에 거부"를 판단한다.
            throw new BusinessException(ErrorCode.INVALID_STATUS_TRANSITION,
                    status + " 상태에서는 수정할 수 없습니다. 수정은 " + EDITABLE + " 상태에서만 가능합니다.");
        }
    }

    public boolean isOwnedBy(Long memberId) {
        return creatorId.equals(memberId);
    }
}
