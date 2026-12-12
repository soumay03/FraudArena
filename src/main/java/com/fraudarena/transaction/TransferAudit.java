package com.fraudarena.transaction;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
class TransferAudit {

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;

    void record(Transfer transfer, TransferStatus from, String action, String actor, Instant at, String detail) {
        jdbc.sql("""
                insert into fraud_arena.transfer_audit
                    (transfer_id, from_status, to_status, action, actor, occurred_at, detail)
                values (:transfer, :from, :to, :action, :actor, :at, :detail)
                """)
                .param("transfer", transfer.getId()).param("from", from == null ? null : from.name())
                .param("to", transfer.getStatus().name()).param("action", action).param("actor", actor)
                .param("at", at.atOffset(ZoneOffset.UTC)).param("detail", detail).update();
        events.publishEvent(new Recorded(transfer.getId(), transfer.getStatus(), action));
    }

    List<TransferReviewService.AuditEntry> history(long transferId) {
        return jdbc.sql("""
                select from_status, to_status, action, actor, occurred_at, detail
                from fraud_arena.transfer_audit where transfer_id = :id order by id
                """)
                .param("id", transferId)
                .query((row, index) -> new TransferReviewService.AuditEntry(
                        row.getString("from_status"), row.getString("to_status"),
                        row.getString("action"), row.getString("actor"), row.getTimestamp("occurred_at").toInstant(),
                        row.getString("detail")))
                .list();
    }

    @TransactionalEventListener
    void logCommittedTransition(Recorded event) {
        log.atDebug().addKeyValue("transferId", event.transferId()).addKeyValue("status", event.status())
                .addKeyValue("action", event.action()).log("Transfer audit event committed");
    }

    record Recorded(long transferId, TransferStatus status, String action) {
    }
}
