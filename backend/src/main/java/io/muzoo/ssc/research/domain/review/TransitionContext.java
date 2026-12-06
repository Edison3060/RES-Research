package io.muzoo.ssc.research.domain.review;

public record TransitionContext(boolean isAuthor, boolean isLeader, String comment) {
}
