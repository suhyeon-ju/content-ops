package com.contentops.content.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 부분 수정(null = 바꾸지 않음).
 * version 은 필수다. 클라이언트가 "내가 읽은 버전"을 보내야 화면을 띄워 둔 사이 남이 고친 내용을
 * 모르고 덮어쓰는 것(lost update)을 막을 수 있다. @Version 만으로는 동시에 커밋되는 경우만 잡힌다.
 */
public record ContentUpdateRequest(
        @Size(max = 200) String title,
        @Size(max = 50_000) String body,
        @NotNull Long version) {
}
