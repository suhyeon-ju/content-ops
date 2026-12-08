package com.contentops.content.domain;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 콘텐츠 상태와 허용된 전이표.
 *
 * <pre>
 * DRAFT ──generate──▶ GENERATING ──success──▶ REVIEW_REQUESTED ──approve──▶ APPROVED ──publish──▶ PUBLISHED
 *                          │                          │
 *                          └──fail(3회 초과)──▶ FAILED  └──reject──▶ REJECTED ──generate──▶ GENERATING
 * </pre>
 *
 * 전이 규칙을 enum 안에 두는 이유: 상태와 규칙이 한 곳에 있어야 새 상태를 추가할 때
 * 규칙을 빠뜨리지 않고, 서비스 계층은 "허용되나?"만 물으면 된다.
 * 허용되지 않은 전이는 서비스에서 400 INVALID_STATUS_TRANSITION 으로 변환한다.
 */
public enum ContentStatus {

    /** 초안. 아직 생성 요청 전. */
    DRAFT,

    /** 생성 진행 중. 재시도 중에도 이 상태를 유지한다(재시도 여부는 generation_job 이 갖는다). */
    GENERATING,

    /** 생성 완료 후 검수 대기. */
    REVIEW_REQUESTED,

    /** 검수 승인. 발행 전. */
    APPROVED,

    /** 발행 완료. 종료 상태. */
    PUBLISHED,

    /** 재시도 횟수를 모두 쓴 실패. 종료 상태. */
    FAILED,

    /** 검수 반려. 다시 생성 요청할 수 있다. */
    REJECTED;

    private static final Map<ContentStatus, Set<ContentStatus>> ALLOWED_TRANSITIONS = buildTransitions();

    private static Map<ContentStatus, Set<ContentStatus>> buildTransitions() {
        Map<ContentStatus, Set<ContentStatus>> transitions = new EnumMap<>(ContentStatus.class);
        transitions.put(DRAFT, EnumSet.of(GENERATING));
        transitions.put(GENERATING, EnumSet.of(REVIEW_REQUESTED, FAILED));
        transitions.put(REVIEW_REQUESTED, EnumSet.of(APPROVED, REJECTED));
        transitions.put(APPROVED, EnumSet.of(PUBLISHED));
        transitions.put(PUBLISHED, EnumSet.noneOf(ContentStatus.class));
        transitions.put(FAILED, EnumSet.noneOf(ContentStatus.class));
        transitions.put(REJECTED, EnumSet.of(GENERATING));

        Map<ContentStatus, Set<ContentStatus>> immutable = new EnumMap<>(ContentStatus.class);
        transitions.forEach((from, to) -> immutable.put(from, Collections.unmodifiableSet(to)));
        return Collections.unmodifiableMap(immutable);
    }

    /**
     * 이 상태에서 {@code next} 로 바꿀 수 있는지.
     *
     * @throws NullPointerException next 가 null 이면
     */
    public boolean canTransitionTo(ContentStatus next) {
        Objects.requireNonNull(next, "next status must not be null");
        return ALLOWED_TRANSITIONS.get(this).contains(next);
    }

    /** 이 상태에서 갈 수 있는 상태들(수정 불가). 서비스·테스트·문서가 같은 근거를 본다. */
    public Set<ContentStatus> allowedNext() {
        return ALLOWED_TRANSITIONS.get(this);
    }
}
