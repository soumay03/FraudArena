package com.fraudarena.transaction;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
class ChallengeExpiry {

    private final TransferReviewService reviews;

    @Scheduled(fixedDelayString = "${arena.review.sweep-delay:5s}")
    void expirePendingChallenges() {
        for (long id : reviews.due()) {
            try {
                reviews.expire(id);
            } catch (RuntimeException exception) {
                log.atWarn().addKeyValue("transferId", id).setCause(exception).log("Challenge expiration failed");
            }
        }
    }
}
