package io.agentgate.gateway.admin;

import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import io.agentgate.gateway.audit.AuditQueryService;
import io.agentgate.gateway.audit.AuditRecord;
import io.agentgate.gateway.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Search, explain, export and verify the audit trail (FR7, QA3). Auditor or admin role. */
@RestController
@RequestMapping("/api/admin/audit")
@Tag(name = "Audit", description = "Tamper-evident record of every tool call")
public class AuditController {

    private final AuditQueryService audit;

    public AuditController(AuditQueryService audit) {
        this.audit = audit;
    }

    @Operation(summary = "Search audit records (newest first)")
    @GetMapping
    public PageResponse<AuditRecord> search(@RequestParam(required = false) String agentId,
                                            @RequestParam(required = false) String userId,
                                            @RequestParam(required = false) String tool,
                                            @RequestParam(required = false) String decision,
                                            @RequestParam(required = false) String outcome,
                                            @RequestParam(required = false) String callId,
                                            @RequestParam(required = false) String approvalId,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int size) {
        return audit.search(new AuditQueryService.AuditFilter(agentId, userId, tool, decision, outcome, callId,
                approvalId, from, to), page, size, true);
    }

    @Operation(summary = "One audit record")
    @GetMapping("/{seq}")
    public AuditRecord get(@PathVariable long seq) {
        return audit.get(seq);
    }

    @Operation(summary = "Who made the call, for whom, what it did and which rule allowed it, in plain words")
    @GetMapping("/{seq}/explain")
    public Map<String, Object> explain(@PathVariable long seq) {
        return audit.explain(seq);
    }

    @Operation(summary = "Recompute the whole hash chain; reports the first altered, missing or reordered row")
    @GetMapping("/verify")
    public AuditQueryService.VerifyReport verify() {
        return audit.verify();
    }

    @Operation(summary = "Export matching records as CSV or NDJSON (streamed)")
    @GetMapping("/export")
    public ResponseEntity<StreamingResponseBody> export(@RequestParam(defaultValue = "csv") String format,
                                                        @RequestParam(required = false) String agentId,
                                                        @RequestParam(required = false) String userId,
                                                        @RequestParam(required = false) String tool,
                                                        @RequestParam(required = false) String outcome,
                                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        AuditQueryService.AuditFilter filter = new AuditQueryService.AuditFilter(agentId, userId, tool, null, outcome,
                null, null, from, to);
        boolean csv = !"ndjson".equalsIgnoreCase(format);
        StreamingResponseBody body = out -> {
            Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            audit.export(filter, csv ? "csv" : "ndjson", writer);
            writer.flush();
        };
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=audit." + (csv ? "csv" : "ndjson"))
                .contentType(csv ? MediaType.parseMediaType("text/csv") : MediaType.parseMediaType("application/x-ndjson"))
                .body(body);
    }
}
