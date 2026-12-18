package com.fraudarena.simulation;

import com.fraudarena.account.AccountResponse;
import com.fraudarena.account.AccountService;
import com.fraudarena.fraud.FraudDecision;
import com.fraudarena.fraud.RiskPolicy;
import com.fraudarena.security.Caller;
import com.fraudarena.transaction.TransferHistoryResponse;
import com.fraudarena.transaction.TransferResponse;
import com.fraudarena.transaction.TransferReviewService;
import com.fraudarena.transaction.TransferService;
import com.fraudarena.transaction.TransferStatus;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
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

import java.io.IOException;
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
    private final SimulationExport export;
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

    @PostMapping(value = "/{id}/delete", consumes = "application/json")
    ResponseEntity<Void> delete(@PathVariable UUID id, Authentication actor) {
        simulations.delete(id, Caller.from(actor));
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/{id}/commands", consumes = "application/json")
    ResponseEntity<Session> command(@PathVariable UUID id, @Valid @RequestBody Command command, Authentication actor) {
        var session = simulations.command(id, command, Caller.from(actor));
        return command.action() == Action.RESET ? ResponseEntity.created(location(session)).body(session)
                : ResponseEntity.ok(session);
    }

    @GetMapping("/{id}/settings")
    SimulationService.Settings settings(@PathVariable UUID id, Authentication actor) {
        return simulations.settings(id, Caller.from(actor));
    }

    @PostMapping(value = "/{id}/settings/risk", consumes = "application/json")
    ResponseEntity<Void> policy(@PathVariable UUID id, @Valid @RequestBody RiskPolicy policy, Authentication actor) {
        simulations.changePolicy(id, policy, Caller.from(actor));
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/{id}/settings/bots/{slot}", consumes = "application/json")
    ResponseEntity<Void> bot(@PathVariable UUID id, @PathVariable @PositiveOrZero int slot,
                             @Valid @RequestBody BotUpdate update, Authentication actor) {
        simulations.changeBot(id, slot, update, Caller.from(actor));
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/{id}/settings/bots", consumes = "application/json")
    ResponseEntity<Void> bots(@PathVariable UUID id, @Valid @RequestBody BotChanges changes, Authentication actor) {
        simulations.changeBots(id, changes, Caller.from(actor));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/accounts")
    List<AccountResponse> accounts(@PathVariable UUID id, Authentication actor) {
        simulations.get(id, Caller.from(actor));
        return accounts.simulationAccounts(id);
    }

    @GetMapping("/{id}/transfers")
    TransferHistoryResponse transfers(@PathVariable UUID id, @RequestParam(required = false) TransferStatus status,
                                      @RequestParam(required = false) FraudDecision.Outcome decision,
                                      @RequestParam(defaultValue = "false") boolean flagged,
                                      @RequestParam(defaultValue = "false") boolean resolved,
                                      @RequestParam(required = false) @Size(max = 100) String search,
                                      @RequestParam(required = false) @Positive Long accountId,
                                      @RequestParam(required = false) @Positive Long relatedTo,
                                      @RequestParam(defaultValue = "0") @PositiveOrZero @Max(1_000_000) int page,
                                      @RequestParam(defaultValue = "20") @Positive @Max(100) int size,
                                      Authentication actor) {
        simulations.get(id, Caller.from(actor));
        return transfers.simulationHistory(id, status, decision, flagged, resolved, search, accountId, relatedTo, page, size);
    }

    @GetMapping("/{id}/transfers/{transferId}")
    TransferResponse transfer(@PathVariable UUID id, @PathVariable @Positive long transferId, Authentication actor) {
        simulations.get(id, Caller.from(actor));
        return transfers.inSimulation(id, transferId);
    }

    @GetMapping("/{id}/transfers/{transferId}/label")
    SimulationReportService.Label label(@PathVariable UUID id, @PathVariable @Positive long transferId, Authentication actor) {
        return reports.label(id, transferId, Caller.from(actor));
    }

    @GetMapping(value = "/{id}/report.csv", produces = "text/csv")
    void csv(@PathVariable UUID id, Authentication actor, HttpServletResponse response) throws IOException {
        simulations.requireReportAccess(id, Caller.from(actor));
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"fraud-arena-" + id + ".csv\"");
        export.write(id, response.getWriter());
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
