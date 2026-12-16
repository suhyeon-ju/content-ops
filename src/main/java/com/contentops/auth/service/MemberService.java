package com.contentops.auth.service;

import com.contentops.auth.domain.Member;
import com.contentops.auth.domain.MemberRepository;
import com.contentops.common.error.BusinessException;
import com.contentops.common.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MemberService {

    private final MemberRepository memberRepository;

    /**
     * 구글 로그인 성공 시 회원을 찾거나 만든다.
     * 이메일이 아니라 구글 sub(불변 ID)로 찾는다 — 이메일은 사용자가 바꿀 수 있어서 식별자로 쓰면 계정이 둘로 갈린다.
     */
    @Transactional
    public Member upsertGoogleMember(String googleSub, String email, String name) {
        return memberRepository.findByProviderAndProviderId(Member.PROVIDER_GOOGLE, googleSub)
                .map(member -> {
                    member.syncProfile(email, name);
                    return member;
                })
                .orElseGet(() -> memberRepository.save(Member.newGoogleMember(googleSub, email, name)));
    }

    @Transactional(readOnly = true)
    public Member getById(Long memberId) {
        return memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "회원을 찾을 수 없습니다."));
    }
}
