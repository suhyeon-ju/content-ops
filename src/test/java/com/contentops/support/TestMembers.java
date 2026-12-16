package com.contentops.support;

import com.contentops.auth.domain.MemberRole;
import com.contentops.auth.service.AuthService;
import com.contentops.auth.service.MemberService;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 통합 테스트용 회원·토큰 준비와 정리. 실제 로그인 성공 경로(upsert → 토큰 발급)를 그대로 쓴다.
 * 테스트가 만든 회원과 그 회원의 콘텐츠·job·감사 로그만 지워서 다른 데이터에 영향을 주지 않는다.
 */
public class TestMembers {

    public record LoggedIn(Long id, String bearer) {
    }

    private final MemberService memberService;
    private final AuthService authService;
    private final JdbcTemplate jdbc;
    private final List<Long> created = new ArrayList<>();

    public TestMembers(MemberService memberService, AuthService authService, JdbcTemplate jdbc) {
        this.memberService = memberService;
        this.authService = authService;
        this.jdbc = jdbc;
    }

    public LoggedIn login(MemberRole role) {
        String sub = "test-" + UUID.randomUUID();
        Long id = memberService.upsertGoogleMember(sub, sub + "@example.com", "tester").getId();
        created.add(id);
        jdbc.update("update member set role = ? where id = ?", role.name(), id);
        String access = authService.issueTokens(memberService.getById(id)).accessToken();
        return new LoggedIn(id, "Bearer " + access);
    }

    public void cleanUp() {
        for (Long id : created) {
            authService.logout(id);
            jdbc.update("delete from audit_log where actor_id = ?", id);
            // 워커(actor null)·다른 회원이 이 회원의 콘텐츠에 남긴 기록도 지운다
            jdbc.update("delete from audit_log where target_type = 'CONTENT' and target_id in "
                    + "(select id from content where creator_id = ?)", id);
            jdbc.update("delete from review where reviewer_id = ? or content_id in "
                    + "(select id from content where creator_id = ?)", id, id);
            jdbc.update("delete from asset where content_id in (select id from content where creator_id = ?)", id);
            jdbc.update("delete from generation_job where content_id in (select id from content where creator_id = ?)", id);
            jdbc.update("delete from content where creator_id = ?", id);
            jdbc.update("delete from member where id = ?", id);
        }
        created.clear();
    }
}
