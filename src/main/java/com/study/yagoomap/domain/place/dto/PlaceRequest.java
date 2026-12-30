package com.study.yagoomap.domain.place.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record PlaceRequest(
        @Size(max = 255, message = "카카오 장소 ID는 255자 이하여야 합니다.")
        String kakaoPlaceId,
        @Size(max = 255, message = "장소명은 255자 이하여야 합니다.")
        String name,
        @Size(max = 255, message = "주소는 255자 이하여야 합니다.")
        String address,
        double latitude,
        double longitude,
        long teamId,
        @Size(max = 255, message = "팀명은 255자 이하여야 합니다.")
        String team,
        @Size(max = 255, message = "카테고리는 255자 이하여야 합니다.")
        String category,
        @Size(max = 255, message = "카테고리명은 255자 이하여야 합니다.")
        String categoryName,
        @Size(max = 255, message = "카테고리 그룹 코드는 255자 이하여야 합니다.")
        String categoryGroupCode,
        @Size(max = 255, message = "전화번호는 255자 이하여야 합니다.")
        String phone,
        @Size(max = 255, message = "카카오 장소 URL은 255자 이하여야 합니다.")
        @Pattern(regexp = "(https?://\\S+)?", flags = Pattern.Flag.CASE_INSENSITIVE, message = "카카오 장소 URL은 http:// 또는 https://로 시작해야 합니다.")
        String kakaoPlaceUrl,
        @Size(max = 255, message = "메모는 255자 이하여야 합니다.")
        String note,
        List<@Size(max = 255, message = "태그는 255자 이하여야 합니다.") String> tags,
        @Size(max = 255, message = "상태는 255자 이하여야 합니다.")
        String status
) {
    public PlaceRequest(String name, String address, double latitude, double longitude, long teamId, String team, String category, String phone, String note, List<String> tags, String status) {
        this(null, name, address, latitude, longitude, teamId, team, category, null, null, phone, null, note, tags, status);
    }

    public String roadAddress() {
        return null;
    }
}
