package io.muzoo.ssc.research.domain.review;

import io.muzoo.ssc.research.domain.ReviewAction;
import io.muzoo.ssc.research.domain.ReviewState;

public interface ReviewStateBehavior {

    ReviewState transition(ReviewAction action, TransitionContext ctx);
}
