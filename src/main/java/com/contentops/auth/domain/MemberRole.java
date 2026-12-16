package com.contentops.auth.domain;

/**
 * RBAC 역할. 위계(ADMIN ⊃ REVIEWER ⊃ CREATOR)를 두지 않고 역할별 권한을 분리했다.
 * 이유: 검수자가 자기 글을 생성·승인하는 "셀프 승인"을 구조적으로 막기 위해서다.
 */
public enum MemberRole {

    /** 초안 생성·수정, 생성 요청, 자산 업로드. 가입 시 기본 역할. */
    CREATOR,

    /** 검수(승인·반려). */
    REVIEWER,

    /** 발행, 비용 집계, 전체 조회. */
    ADMIN
}
