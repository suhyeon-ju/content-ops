package com.contentops.auth.web.dto;

import com.contentops.auth.domain.Member;
import com.contentops.auth.domain.MemberRole;

/** 엔티티를 그대로 내보내지 않는다 — provider_id 같은 내부 값이 응답에 새지 않게 필요한 필드만 고른다. */
public record MeResponse(Long id, String email, String name, MemberRole role) {

    public static MeResponse from(Member member) {
        return new MeResponse(member.getId(), member.getEmail(), member.getName(), member.getRole());
    }
}
