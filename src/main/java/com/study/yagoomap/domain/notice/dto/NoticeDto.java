package com.study.yagoomap.domain.notice.dto;

import jakarta.validation.constraints.Size;

/**
 * GET /api/notice  — 공개 응답
 * PUT /api/admin/notice — 관리자 업데이트 요청/응답 공용
 */
public record NoticeDto(
        @Size(max = 500, message = "공지 내용은 500자 이하여야 합니다.")
        String content,
        boolean active
) {}
