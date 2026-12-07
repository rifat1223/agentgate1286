package io.agentgate.gateway.audit;

import java.io.IOException;
import java.io.Writer;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import io.agentgate.gateway.common.BadRequestException;
import io.agentgate.gateway.common.Json;
import io.agentgate.gateway.common.NotFoundException;
import io.agentgate.gateway.common.PageResponse;

/** Search, explain, export and verify the audit trail (FR7, QA3). */
@Service
public class AuditQueryService {

    public record AuditFilter(String agentId, String userId, String toolName, String decision, String outcome,
                              String callId, String approvalId, Instant from, Instant to) {
    }

    public record VerifyReport(boolean valid, long rowsChecked, Long firstBadSeq, String problem, long headSeq,
                               String headHash) {
    }

    private static final int PAGE = 5000;

    private final AuditRepository repository;
    private final AuditWriter writer;
    private final Json json;

    public AuditQueryService(AuditRepository repository, AuditWriter writer, Json json) {
        this.repository = repository;
        this.writer = writer;
        this.json = json;
    }

    public PageResponse<AuditRecord> search(AuditFilter f, int page, int size, boolean newestFirst) {
        if (size < 1 || size > 500) throw new BadRequestException("size must be between 1 and 500");
        if (page < 0) throw new BadRequestException("page must be >= 0");
        List<Object> params = new ArrayList<>();
        String where = where(f, params);
        long total = repository.count(where, params);
        List<AuditRecord> rows = repository.query(where, params,
                newestFirst ? " order by seq desc" : " order by seq asc", size, (long) page * size);
        int pages = (int) Math.ceil(total / (double) size);
        return new PageResponse<>(rows, page, size, total, pages);
    }

    public AuditRecord get(long seq) {
        return repository.findBySeq(seq).orElseThrow(() -> new NotFoundException("No audit record " + seq));
    }

    /** A plain-language answer to "who did what, for whom, and which rule allowed it" (QA3). */
    public Map<String, Object> explain(long seq) {
        AuditRecord r = get(seq);
        StringBuilder s = new StringBuilder();
        s.append("At ").append(r.timestamp()).append(", agent '").append(r.agentId()).append("'");
        s.append(r.userId() == null || r.userId().isBlank() ? " (no end user given)" : " acting for user '" + r.userId() + "'");
        s.append(" called tool '").append(r.toolName()).append("' with arguments ").append(r.arguments()).append(". ");
        switch (r.decision() == null ? "" : r.decision()) {
            case "ALLOWED" -> s.append("Policy version ").append(r.policyVersion()).append(" allowed it by rule '")
                    .append(r.ruleId()).append("'. ");
            case "HELD" -> s.append("Policy version ").append(r.policyVersion()).append(" allowed it by rule '")
                    .append(r.ruleId()).append("', and because the tool is high-risk it was held for approval ")
                    .append(r.approvalId()).append(r.approver() == null ? ". " : ", decided by " + r.approver() + ". ");
            case "DENIED" -> s.append("It was denied (rule '").append(r.ruleId()).append("', policy version ")
                    .append(r.policyVersion()).append("). ");
            default -> s.append("It was stopped before the policy check (").append(r.reasonCode()).append("). ");
        }
        s.append("Outcome: ").append(r.outcome());
        if (r.message() != null && !r.message().isBlank()) s.append(" - ").append(r.message());
        s.append(". Took ").append(r.latencyMs()).append(" ms, of which the gateway added ").append(r.overheadMs())
                .append(" ms.");
        if (r.dryRun() != null && !r.dryRun().isBlank()) s.append(" Dry-run note: ").append(r.dryRun()).append('.');

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("seq", r.seq());
        out.put("summary", s.toString());
        out.put("who", Map.of("agent", nz(r.agentId()), "onBehalfOf", nz(r.userId())));
        out.put("what", Map.of("tool", nz(r.toolName()), "arguments", json.readAny(r.arguments() == null ? "{}" : r.arguments())));
        out.put("decidedBy", Map.of("decision", nz(r.decision()), "rule", nz(r.ruleId()),
                "policyVersion", r.policyVersion() == null ? "" : r.policyVersion(),
                "approvalId", nz(r.approvalId()), "approver", nz(r.approver())));
        out.put("result", Map.of("outcome", nz(r.outcome()), "reasonCode", nz(r.reasonCode()), "message", nz(r.message())));
        out.put("traceId", nz(r.traceId()));
        out.put("record", r);
        return out;
    }

    /**
     * Walks the whole log in order and recomputes every hash. Detects an edited row (hash mismatch),
     * a deleted or inserted row (seq gap or broken prev link) and a reordered row.
     */
    public VerifyReport verify() {
        writer.flush(5000);
        long expectedSeq = 1;
        String prev = AuditHasher.GENESIS;
        long checked = 0;
        long after = 0;
        while (true) {
            List<AuditRecord> page = repository.pageAfter(after, PAGE);
            if (page.isEmpty()) break;
            for (AuditRecord r : page) {
                checked++;
                if (r.seq() != expectedSeq) {
                    return new VerifyReport(false, checked, r.seq(), "Sequence gap: expected " + expectedSeq
                            + " but found " + r.seq() + " (a row was deleted or inserted)", 0, null);
                }
                if (!prev.equals(r.prevHash())) {
                    return new VerifyReport(false, checked, r.seq(), "prev_hash does not match the previous row's hash", 0, null);
                }
                String recomputed = AuditHasher.hash(r);
                if (!recomputed.equals(r.hash())) {
                    return new VerifyReport(false, checked, r.seq(), "Row content does not match its hash (row was edited)", 0, null);
                }
                prev = r.hash();
                expectedSeq++;
                after = r.seq();
            }
        }
        return new VerifyReport(true, checked, null, null, expectedSeq - 1, prev);
    }

    /** Streams matching rows as CSV or NDJSON without loading them all into memory. */
    public void export(AuditFilter f, String format, Writer out) throws IOException {
        boolean csv = "csv".equalsIgnoreCase(format);
        if (!csv && !"ndjson".equalsIgnoreCase(format)) throw new BadRequestException("format must be csv or ndjson");
        if (csv) {
            out.write(AuditRepository.COLUMNS.replace(" ", ""));
            out.write('\n');
        }
        List<Object> base = new ArrayList<>();
        String where = where(f, base);
        long after = 0;
        while (true) {
            List<Object> params = new ArrayList<>(base);
            params.add(after);
            String keyset = (where.isEmpty() ? " where " : where + " and ") + "seq > ?";
            List<AuditRecord> rows = repository.query(keyset, params, " order by seq asc", PAGE, 0);
            if (rows.isEmpty()) break;
            for (AuditRecord r : rows) {
                out.write(csv ? csvLine(r) : json.write(r));
                out.write('\n');
                after = r.seq();
            }
            out.flush();
        }
    }

    private static String where(AuditFilter f, List<Object> params) {
        List<String> clauses = new ArrayList<>();
        add(clauses, params, "agent_id = ?", f.agentId());
        add(clauses, params, "user_id = ?", f.userId());
        add(clauses, params, "tool_name = ?", f.toolName());
        add(clauses, params, "decision = ?", f.decision());
        add(clauses, params, "outcome = ?", f.outcome());
        add(clauses, params, "call_id = ?", f.callId());
        add(clauses, params, "approval_id = ?", f.approvalId());
        if (f.from() != null) {
            clauses.add("ts >= ?");
            params.add(Timestamp.from(f.from()));
        }
        if (f.to() != null) {
            clauses.add("ts < ?");
            params.add(Timestamp.from(f.to()));
        }
        return clauses.isEmpty() ? "" : " where " + String.join(" and ", clauses);
    }

    private static void add(List<String> clauses, List<Object> params, String clause, String value) {
        if (value != null && !value.isBlank()) {
            clauses.add(clause);
            params.add(value);
        }
    }

    private static String csvLine(AuditRecord r) {
        Object[] values = {r.seq(), r.timestamp(), r.callId(), r.agentId(), r.userId(), r.toolName(), r.arguments(),
                r.decision(), r.ruleId(), r.policyVersion(), r.dryRun(), r.approvalId(), r.approver(), r.outcome(),
                r.reasonCode(), r.message(), r.latencyMs(), r.overheadMs(), r.traceId(), r.prevHash(), r.hash()};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) sb.append(',');
            String v = values[i] == null ? "" : values[i].toString();
            if (v.contains(",") || v.contains("\"") || v.contains("\n")) {
                sb.append('"').append(v.replace("\"", "\"\"")).append('"');
            } else {
                sb.append(v);
            }
        }
        return sb.toString();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
