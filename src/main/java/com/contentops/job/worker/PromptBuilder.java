package com.contentops.job.worker;

/** 콘텐츠 제목·메모 → LLM 프롬프트. 프롬프트 문구를 바꿀 때 한 곳만 보면 되도록 분리했다. */
final class PromptBuilder {

    private PromptBuilder() {
    }

    static String build(String title, String memo) {
        StringBuilder sb = new StringBuilder()
                .append("다음 제목으로 사내 게시용 글의 본문을 한국어로 작성하세요.\n")
                .append("제목: ").append(title).append('\n');
        if (memo != null && !memo.isBlank()) {
            sb.append("작성자 메모(반영할 것): ").append(memo).append('\n');
        }
        return sb.toString();
    }
}
