package com.fraudarena.simulation;

import com.fraudarena.account.AccountResponse;
import com.fraudarena.account.AccountService;
import com.fraudarena.security.Caller;
import com.fraudarena.transaction.TransferHistoryResponse;
import com.fraudarena.transaction.TransferResponse;
import com.fraudarena.transaction.TransferReviewService;
import com.fraudarena.transaction.TransferService;
import com.fraudarena.transaction.TransferStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import static com.fraudarena.simulation.SimulationSettings.*;

@RestController
@RequestMapping("/api/simulations")
@RequiredArgsConstructor
class SimulationController {

    private final SimulationService simulations;
    private final SimulationReportService reports;
    private final AccountService accounts;
    private final TransferService transfers;
    private final TransferReviewService reviews;

    @PostMapping(consumes = "application/json")
    ResponseEntity<Session> create(@Valid @RequestBody Create request, Authentication actor) {
        var session = simulations.create(request, Caller.from(actor));
        return ResponseEntity.created(location(session)).body(session);
    }

    @GetMapping
    SessionHistory history(@RequestParam(required = false) Status status,
                           @RequestParam(defaultValue = "0") @PositiveOrZero @Max(1_000_000) int page,
                           @RequestParam(defaultValue = "20") @Positive @Max(100) int size, Authentication actor) {
        var result = simulations.history(status, page, size, Caller.from(actor));
        return new SessionHistory(result.getContent(), page, size, result.getTotalElements(), result.getTotalPages());
    }

    @GetMapping("/{id}")
    Session session(@PathVariable UUID id, Authentication actor) {
        return simulations.get(id, Caller.from(actor));
    }

    @PostMapping(value = "/{id}/commands", consumes = "application/json")
    ResponseEntity<Session> command(@PathVariable UUID id, @Valid @RequestBody Command command, Authentication actor) {
        var session = simulations.command(id, command, Caller.from(actor));
        return command.action() == Action.RESET ? ResponseEntity.created(location(session)).body(session)
                : ResponseEntity.ok(session);
    }

    @GetMapping("/{id}/accounts")
    List<AccountResponse> accounts(@PathVariable UUID id, Authentication actor) {
        simulations.get(id, Caller.from(actor));
        return accounts.simulationAccounts(id);
    }

    @GetMapping("/{id}/transfers")
    TransferHistoryResponse transfers(@PathVariable UUID id, @RequestParam(required = false) TransferStatus status,
                                      @RequestParam(defaultValue = "0") @PositiveOrZero @Max(1_000_000) int page,
                                      @RequestParam(defaultValue = "20") @Positive @Max(100) int size,
                                      Authentication actor) {
        simulations.get(id, Caller.from(actor));
        return transfers.scopeHistory(id, status, page, size);
    }

    @GetMapping("/{id}/report")
    SimulationReportService.Report report(@PathVariable UUID id, Authentication actor) {
        return reports.report(id, Caller.from(actor));
    }

    @PostMapping(value = "/{id}/transfers/{transferId}/verify", consumes = "application/json")
    TransferResponse verify(@PathVariable UUID id, @PathVariable @Positive long transferId,
                            @Valid @RequestBody TransferReviewService.Verification request, Authentication actor) {
        var caller = Caller.from(actor);
        simulations.get(id, caller);
        return reviews.verify(transferId, id, request, caller);
    }

    @PostMapping(value = "/{id}/transfers/{transferId}/review", consumes = "application/json")
    TransferResponse review(@PathVariable UUID id, @PathVariable @Positive long transferId,
                            @Valid @RequestBody TransferReviewService.Review request, Authentication actor) {
        var caller = Caller.from(actor);
        simulations.get(id, caller);
        return reviews.review(transferId, id, request, caller);
    }

    @GetMapping("/{id}/transfers/{transferId}/audit")
    List<TransferReviewService.AuditEntry> audit(@PathVariable UUID id, @PathVariable @Positive long transferId,
                                                Authentication actor) {
        var caller = Caller.from(actor);
        simulations.get(id, caller);
        return reviews.audit(transferId, id, caller);
    }

    private static URI location(Session session) {
        return URI.create("/api/simulations/" + session.id());
    }

    record SessionHistory(List<Session> simulations, int page, int size, long totalElements, int totalPages) {
    }
}
