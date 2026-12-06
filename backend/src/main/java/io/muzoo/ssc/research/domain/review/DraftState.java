package io.muzoo.ssc.research.domain.review;

import io.muzoo.ssc.research.domain.ReviewAction;
import io.muzoo.ssc.research.domain.ReviewState;
import io.muzoo.ssc.research.web.exception.ConflictException;

public final class DraftState implements ReviewStateBehavior {

    @Override
    public ReviewState transition(ReviewAction action, TransitionContext ctx) {
        if (action != ReviewAction.SUBMIT) {
            throw new ConflictException("Only SUBMIT is allowed from DRAFT");
        }
        if (!ctx.isAuthor() && !ctx.isLeader()) {
            throw new ConflictException("Only the author or leader can submit a draft");
        }
        return ReviewState.SUBMITTED;
    }
}
