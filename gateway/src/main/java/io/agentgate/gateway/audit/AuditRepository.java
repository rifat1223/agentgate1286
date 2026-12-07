package io.agentgate.gateway.audit;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * Plain JDBC for the audit log: inserts are batched and append-only, and verification reads the
 * table in key order, which JPA would only make slower.
 */
@Repository
public class AuditRepository {

    static final String COLUMNS = "seq, ts, call_id, agent_id, user_id, tool_name, arguments, decision, rule_id, "
            + "policy_version, dry_run, approval_id, approver, outcome, reason_code, message, latency_ms, overhead_ms, "
            + "trace_id, prev_hash, hash";

    static final RowMapper<AuditRecord> MAPPER = AuditRepository::map;

    private final JdbcTemplate jdbc;

    public AuditRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Head(long seq, String hash) {
    }

    public Optional<Head> head() {
        List<Head> rows = jdbc.query("select seq, hash from audit_log order by seq desc limit 1",
                (rs, i) -> new Head(rs.getLong(1), rs.getString(2)));
        return rows.stream().findFirst();
    }

    public void insertBatch(List<AuditRecord> records) {
        String sql = "insert into audit_log (" + COLUMNS + ") values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        List<Object[]> args = new ArrayList<>(records.size());
        for (AuditRecord r : records) {
            args.add(new Object[] {r.seq(), Timestamp.from(r.timestamp()), r.callId(), r.agentId(), r.userId(),
                    r.toolName(), r.arguments(), r.decision(), r.ruleId(), r.policyVersion(), r.dryRun(),
                    r.approvalId(), r.approver(), r.outcome(), r.reasonCode(), r.message(), r.latencyMs(),
                    r.overheadMs(), r.traceId(), r.prevHash(), r.hash()});
        }
        jdbc.batchUpdate(sql, args);
    }

    /** Keyset page in seq order, used by verify and export so memory stays flat for millions of rows. */
    public List<AuditRecord> pageAfter(long afterSeq, int limit) {
        return jdbc.query("select " + COLUMNS + " from audit_log where seq > ? order by seq limit ?", MAPPER,
                afterSeq, limit);
    }

    public List<AuditRecord> query(String whereSql, List<Object> params, String orderSql, int limit, long offset) {
        List<Object> all = new ArrayList<>(params);
        all.add(limit);
        all.add(offset);
        return jdbc.query("select " + COLUMNS + " from audit_log" + whereSql + orderSql + " limit ? offset ?", MAPPER,
                all.toArray());
    }

    public long count(String whereSql, List<Object> params) {
        Long n = jdbc.queryForObject("select count(*) from audit_log" + whereSql, Long.class, params.toArray());
        return n == null ? 0 : n;
    }

    public Optional<AuditRecord> findBySeq(long seq) {
        return jdbc.query("select " + COLUMNS + " from audit_log where seq = ?", MAPPER, seq).stream().findFirst();
    }

    private static AuditRecord map(ResultSet rs, int row) throws SQLException {
        Timestamp ts = rs.getTimestamp("ts");
        int pv = rs.getInt("policy_version");
        Integer policyVersion = rs.wasNull() ? null : pv;
        return new AuditRecord(rs.getLong("seq"), ts == null ? Instant.EPOCH : ts.toInstant(), rs.getString("call_id"),
                rs.getString("agent_id"), rs.getString("user_id"), rs.getString("tool_name"),
                rs.getString("arguments"), rs.getString("decision"), rs.getString("rule_id"), policyVersion,
                rs.getString("dry_run"), rs.getString("approval_id"), rs.getString("approver"),
                rs.getString("outcome"), rs.getString("reason_code"), rs.getString("message"),
                rs.getLong("latency_ms"), rs.getLong("overhead_ms"), rs.getString("trace_id"),
                rs.getString("prev_hash"), rs.getString("hash"));
    }
}
