package com.fraudarena.simulation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.UUID;

@Service
@RequiredArgsConstructor
class SimulationExport {

    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public void write(UUID id, Writer out) throws IOException {
        out.write("transaction_id,virtual_time,sender_id,recipient_id,amount,initial_decision,risk_score,synthetic_fraud,settlement,verified_at,decision_latency_nanos,triggered_rules\r\n");
        jdbc.query(connection -> {
            var statement = connection.prepareStatement("""
                    select t.id, t.created_at, t.sender_id, t.receiver_id, t.amount, t.fraud_outcome, t.fraud_score,
                           a.synthetic_fraud, t.status, t.verified_at, t.decision_latency_nanos,
                           (select string_agg(h.rule_id, ', ' order by h.rule_id)
                            from fraud_arena.transfer_rule_hits h where h.transfer_id = t.id) as hits
                    from fraud_arena.simulation_attempts a join fraud_arena.transfers t on t.id = a.transfer_id
                    where a.simulation_id = ? order by a.ordinal
                    """);
            statement.setObject(1, id);
            statement.setFetchSize(256);
            return statement;
        }, (RowCallbackHandler) row -> {
            try {
                for (int i = 1; i <= 12; i++) {
                    if (i > 1) out.write(',');
                    String value = row.getString(i);
                    if (value != null) {
                        if (i == 2 || i == 10) value = row.getTimestamp(i).toInstant().toString();
                        if (i == 8) value = Boolean.toString(row.getBoolean(i));
                        out.write("\"" + value.replace("\"", "\"\"") + "\"");
                    }
                }
                out.write("\r\n");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }
}
