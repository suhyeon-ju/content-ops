package com.contentops.content.asset;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * 자산 메타(V1 asset). 파일 바이트는 저장소에, DB 에는 위치(s3_key)·타입·크기만 둔다.
 * URL 발급 시점에 만든다(계약에 업로드 완료 콜백이 없으므로). bytes 는 클라이언트가 신고한 크기다.
 */
@Entity
@Table(name = "asset")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Asset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "content_id", nullable = false, updatable = false)
    private Long contentId;

    @Column(name = "s3_key", nullable = false, unique = true, length = 500, updatable = false)
    private String s3Key;

    @Column(name = "content_type", nullable = false, length = 100, updatable = false)
    private String contentType;

    private Long bytes;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    Asset(Long contentId, String s3Key, String contentType, Long bytes) {
        this.contentId = contentId;
        this.s3Key = s3Key;
        this.contentType = contentType;
        this.bytes = bytes;
    }
}
