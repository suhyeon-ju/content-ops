-- V3: 로그인할 때마다 (provider, provider_id) 로 회원을 찾는다(MemberService.upsertGoogleMember).
-- V1 에는 email unique 만 있어 이 조회가 전체 스캔이 되고, 같은 구글 계정의 첫 로그인이 동시에 두 번 오면
-- 회원이 두 줄 생길 수 있었다. 유니크 제약으로 조회 인덱스와 중복 방지를 한 번에 해결한다.
alter table member
    add constraint uk_member_provider unique (provider, provider_id);
