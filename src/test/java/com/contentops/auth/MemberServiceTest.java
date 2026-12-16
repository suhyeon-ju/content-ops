package com.contentops.auth;

import com.contentops.auth.domain.Member;
import com.contentops.auth.domain.MemberRole;
import com.contentops.auth.service.MemberService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
@DisplayName("구글 로그인 회원 upsert")
class MemberServiceTest {

    @Autowired MemberService memberService;
    @Autowired JdbcTemplate jdbc;

    @Test
    @DisplayName("처음 로그인하면 CREATOR 로 가입되고, 같은 구글 sub 로 다시 로그인하면 같은 회원의 프로필만 갱신된다")
    void 같은_sub_는_같은_회원() {
        Member first = memberService.upsertGoogleMember("sub-upsert-test", "old@example.com", "옛이름");
        Member second = memberService.upsertGoogleMember("sub-upsert-test", "new@example.com", "새이름");

        assertThat(first.getRole()).isEqualTo(MemberRole.CREATOR);
        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(second.getEmail()).isEqualTo("new@example.com");
        assertThat(jdbc.queryForObject(
                "select count(*) from member where provider_id = 'sub-upsert-test'", Integer.class)).isEqualTo(1);
    }
}
