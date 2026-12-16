package com.contentops.auth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * 회원. 구글 OAuth2 로 처음 로그인할 때 만들어진다(V1 member 테이블).
 * 역할 변경 API 는 계약(6장)에 없으므로 만들지 않았다 — 운영자는 DB 에서 직접 바꾼다.
 */
@Entity
@Table(name = "member")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Member {

    public static final String PROVIDER_GOOGLE = "GOOGLE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MemberRole role;

    @Column(nullable = false, length = 20)
    private String provider;

    @Column(name = "provider_id", length = 100)
    private String providerId;

    // timestamptz 와 맞추려고 LocalDateTime 대신 Instant(시간대 없는 절대 시각)를 쓴다.
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // DB 트리거가 없으므로 수정 시각은 JPA 가 갱신한다.
    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    private Member(String email, String name, MemberRole role, String provider, String providerId) {
        this.email = email;
        this.name = name;
        this.role = role;
        this.provider = provider;
        this.providerId = providerId;
    }

    /** 신규 가입자는 항상 CREATOR. 더 높은 권한은 사람이 부여해야 한다(자동 승격 금지). */
    public static Member newGoogleMember(String googleSub, String email, String name) {
        return new Member(email, name, MemberRole.CREATOR, PROVIDER_GOOGLE, googleSub);
    }

    /** 재로그인 시 구글 쪽 프로필 변경을 따라간다. 역할은 건드리지 않는다. */
    public void syncProfile(String email, String name) {
        this.email = email;
        this.name = name;
    }
}
