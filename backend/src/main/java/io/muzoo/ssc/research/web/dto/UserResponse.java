package io.muzoo.ssc.research.web.dto;

import io.muzoo.ssc.research.domain.User;

public record UserResponse(
    Long id,
    String email,
    String displayName
) {
    public static UserResponse from(User user) {
        return new UserResponse(
            user.getId(),
            user.getEmail(),
            user.getDisplayName()
        );
    }
}
