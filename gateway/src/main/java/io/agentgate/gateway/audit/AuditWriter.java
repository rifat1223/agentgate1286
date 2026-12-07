package io.agentgate.gateway.audit;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.Json;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Writes audit entries off the request thread (QA2) with a single writer, which keeps the hash
 * chain strictly ordered. If the database is down, entries are kept in memory and appended to a
 * local spool file, then written (and chained) when the database comes back (QA4), so no call
 * goes unrecorded.
 */
@Component
public class AuditWriter implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(AuditWriter.class);

    private final AuditRepository repository;
    private final Json json;
    private final Path spoolFile;
    private final int batchSize;
    private final BlockingQueue<AuditEntry> queue = new LinkedBlockingQueue<>(200_000);
    private final List<AuditEntry> pending = new ArrayList<>(); // failed batch(es), oldest first; writer thread only
    private volatile boolean running;
    private volatile boolean idle = true;
    private Thread worker;
    private AuditRepository.Head head; // writer thread only
    private final io.micrometer.core.instrument.Counter dropped;

    public AuditWriter(AuditRepository repository, Json json, AgentGateProperties props, MeterRegistry meters) {
        this.repository = repository;
        this.json = json;
        this.spoolFile = Path.of(props.audit().spoolFile());
        this.batchSize = props.audit().batchSize();
        Gauge.builder("agentgate.audit.queue", queue, BlockingQueue::size).register(meters);
        this.dropped = meters.counter("agentgate.audit.dropped");
    }

    @EventListener
    public void onEntry(AuditEntry entry) {
        try {
            // The queue only fills if the database has been down for a long time (200,000 entries).
            if (!queue.offer(entry, 1, TimeUnit.SECONDS)) {
                dropped.increment();
                log.error("AUDIT ENTRY DROPPED (queue full): call={} agent={} tool={}", entry.callId(),
                        entry.agentId(), entry.toolName());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void start() {
        loadSpool();
        running = true;
        worker = Thread.ofPlatform().daemon().name("audit-writer").start(this::loop);
    }

    @Override
    public void stop() {
        running = false;
        if (worker != null) {
            try {
                worker.join(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        List<AuditEntry> rest = new ArrayList<>(); // entries in `pending` are already in the spool file
        queue.drainTo(rest);
        if (!rest.isEmpty()) {
            log.warn("Spooling {} unwritten audit entries at shutdown", rest.size());
            spool(rest);
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Waits until everything queued so far is in the database (tests and the verify command use this). */
    public boolean flush(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (queue.isEmpty() && idle) return true;
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    private void loop() {
        long backoffMs = 0;
        while (running || !queue.isEmpty()) {
            try {
                if (backoffMs > 0) Thread.sleep(backoffMs);
                List<AuditEntry> batch = new ArrayList<>(pending);
                if (batch.size() < batchSize) {
                    AuditEntry first = pending.isEmpty() ? queue.poll(200, TimeUnit.MILLISECONDS) : queue.poll();
                    if (first != null) {
                        idle = false;
                        batch.add(first);
                        queue.drainTo(batch, batchSize - batch.size());
                    }
                }
                if (batch.isEmpty()) {
                    idle = true;
                    continue;
                }
                idle = false; // includes retrying a failed batch, so flush() does not report done too early
                // The spool file always holds exactly the entries in `pending` (loaded at startup or
                // added after a failed write), so once they are written the file can go.
                boolean hadPending = !pending.isEmpty();
                List<AuditEntry> fresh = batch.subList(pending.size(), batch.size());
                try {
                    write(batch);
                    pending.clear();
                    backoffMs = 0;
                    if (hadPending) deleteSpool();
                    if (queue.isEmpty()) idle = true;
                } catch (RuntimeException e) {
                    head = null; // re-read the chain head once the database is back
                    if (!fresh.isEmpty()) spool(new ArrayList<>(fresh));
                    pending.clear();
                    pending.addAll(batch);
                    backoffMs = Math.min(5000, backoffMs == 0 ? 500 : backoffMs * 2);
                    log.warn("Audit write failed ({} entries waiting): {}", pending.size(), e.getMessage());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void write(List<AuditEntry> entries) {
        if (head == null) {
            Optional<AuditRepository.Head> h = repository.head();
            head = h.orElse(new AuditRepository.Head(0, AuditHasher.GENESIS));
        }
        long seq = head.seq();
        String prev = head.hash();
        List<AuditRecord> records = new ArrayList<>(entries.size());
        for (AuditEntry e : entries) {
            seq++;
            AuditRecord unsigned = new AuditRecord(seq, e.timestamp().truncatedTo(ChronoUnit.MILLIS), clean(e.callId()),
                    clean(e.agentId()), clean(e.userId()), clean(e.toolName()), clean(json.write(e.arguments())),
                    clean(e.decision()), clean(e.ruleId()), e.policyVersion(), clean(e.dryRun()), clean(e.approvalId()),
                    clean(e.approver()), clean(e.outcome()), clean(e.reasonCode()), clean(e.message()), e.latencyMs(),
                    e.overheadMs(), clean(e.traceId()), prev, null);
            String hash = AuditHasher.hash(unsigned);
            records.add(new AuditRecord(unsigned.seq(), unsigned.timestamp(), unsigned.callId(), unsigned.agentId(),
                    unsigned.userId(), unsigned.toolName(), unsigned.arguments(), unsigned.decision(), unsigned.ruleId(),
                    unsigned.policyVersion(), unsigned.dryRun(), unsigned.approvalId(), unsigned.approver(),
                    unsigned.outcome(), unsigned.reasonCode(), unsigned.message(), unsigned.latencyMs(),
                    unsigned.overheadMs(), unsigned.traceId(), prev, hash));
            prev = hash;
        }
        repository.insertBatch(records);
        head = new AuditRepository.Head(seq, prev);
    }

    private static String clean(String s) {
        if (s == null) return null;
        String noSep = s.indexOf('\u001F') >= 0 ? s.replace("\u001F", "") : s;
        return noSep.length() > 4000 ? noSep.substring(0, 4000) : noSep;
    }

    private synchronized void spool(List<AuditEntry> entries) {
        try {
            Path parent = spoolFile.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            try (BufferedWriter w = Files.newBufferedWriter(spoolFile, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                for (AuditEntry e : entries) {
                    w.write(json.write(e));
                    w.newLine();
                }
            }
        } catch (IOException e) {
            log.error("Could not write audit spool file {}: {}", spoolFile, e.getMessage());
        }
    }

    private void loadSpool() {
        if (!Files.exists(spoolFile)) return;
        try {
            for (String line : Files.readAllLines(spoolFile, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) pending.add(json.read(line, AuditEntry.class));
            }
            log.info("Loaded {} audit entries from spool file {}", pending.size(), spoolFile);
        } catch (IOException | RuntimeException e) {
            log.error("Could not read audit spool file {}: {}", spoolFile, e.getMessage());
        }
    }

    private synchronized void deleteSpool() {
        try {
            Files.deleteIfExists(spoolFile);
        } catch (IOException e) {
            log.warn("Could not delete audit spool file: {}", e.getMessage());
        }
    }

    /** Logs the chain head periodically; copies of these lines elsewhere make a full rewrite detectable. */
    @Scheduled(fixedDelayString = "${agentgate.audit.checkpoint-interval-ms:300000}")
    public void checkpoint() {
        try {
            repository.head().ifPresent(h -> log.info("AUDIT CHECKPOINT seq={} hash={}", h.seq(), h.hash()));
        } catch (RuntimeException e) {
            log.debug("Audit checkpoint skipped: {}", e.getMessage());
        }
    }
}
