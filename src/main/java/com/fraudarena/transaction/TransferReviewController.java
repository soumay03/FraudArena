package com.fraudarena.transaction;

import com.fraudarena.security.Caller;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/transfers")
@RequiredArgsConstructor
class TransferReviewController {

    private final TransferReviewService reviews;

    @GetMapping
    TransferHistoryResponse queue(
            @RequestParam(defaultValue = "PENDING") TransferStatus status,
            @RequestParam(defaultValue = "0") @PositiveOrZero @Max(1_000_000) int page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) int size, Authentication actor) {
        return reviews.queue(status, page, size, Caller.from(actor));
    }

    @PostMapping(value = "/{id}/verify", consumes = "application/json")
    TransferResponse verify(@PathVariable @Positive long id,
                            @Valid @RequestBody TransferReviewService.Verification request, Authentication actor) {
        return reviews.verify(id, null, request, Caller.from(actor));
    }

    @PostMapping(value = "/{id}/review", consumes = "application/json")
    TransferResponse review(@PathVariable @Positive long id,
                            @Valid @RequestBody TransferReviewService.Review request, Authentication actor) {
        return reviews.review(id, null, request, Caller.from(actor));
    }

    @GetMapping("/{id}/audit")
    List<TransferReviewService.AuditEntry> audit(@PathVariable @Positive long id, Authentication actor) {
        return reviews.audit(id, null, Caller.from(actor));
    }
}
