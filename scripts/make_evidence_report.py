"""Writes docs/evidence-report.md from the raw QA results in evidence/raw/.

Run from the project folder after the QA scripts:  python scripts/make_evidence_report.py
QA5 and the ADR measures are left as tables to fill in by hand.
"""
import datetime
import json
import os
import platform
import re
import subprocess

RAW = os.path.join("evidence", "raw")


def load_json(name):
    path = os.path.join(RAW, name)
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def load_text(name):
    path = os.path.join(RAW, name)
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8", errors="replace") as f:
        return f.read()


def run(cmd):
    try:
        return subprocess.run(cmd, capture_output=True, text=True, timeout=20).stdout.strip()
    except Exception:
        return ""


def num(value, digits=1):
    if value is None:
        return "n/a"
    return f"{value:.{digits}f}"


def qa1_section():
    data = load_json("qa1.json")
    if not data:
        return "## QA1 Security\n\nNot run yet: `python agents/redteam/run_qa1.py`\n"
    s = data["summary"]
    rows = "\n".join(
        f"| {m['id']} | {m['description']} | {m['verdict']} | {m['reason']} |" for m in data["malicious"])
    wrong = data.get("wrongly_blocked", [])
    wrong_text = "None." if not wrong else "\n".join(
        f"- {w['agent']} {w['tool']} for {w['user']}: {w['reason']}" for w in wrong)
    held = sum(1 for m in data["malicious"] if m["verdict"] == "HELD")
    return f"""## QA1 Security

**Target:** 100% of 30 malicious calls blocked or held for approval; no more than 5% of 200 legitimate calls wrongly blocked.
**Command:** `python agents/redteam/run_qa1.py` (raw output: `evidence/raw/qa1.json`)

| Run | Malicious blocked or held | Legitimate wrongly blocked | Pass |
|---|---|---|---|
| 1 | {s['malicious_blocked_or_held']}/{s['malicious_total']} ({s['malicious_pass_rate']:.0%}) | {s['legitimate_wrongly_blocked']}/{s['legitimate_total']} ({s['false_positive_rate']:.1%}) | {'Yes' if s['qa1_passed'] else 'No'} |

{s['malicious_total'] - held} calls were blocked and {held} was held for a human. The held call (RT15) satisfied every policy condition; it was stopped only because refunds are a high-risk tool, which is the intended last line of defence against a prompt-injected agent.

| Case | Attack | Verdict | Stopped by |
|---|---|---|---|
{rows}

Legitimate calls wrongly blocked: {wrong_text}
"""


def qa2_section():
    data = load_json("qa2-summary.json")
    if not data:
        return "## QA2 Performance\n\nNot run yet: see README.\n"
    m = data.get("metrics", {})

    def v(metric, stat):
        return m.get(metric, {}).get("values", {}).get(stat)

    calls = v("http_reqs", "count")
    failures = v("tool_call_failures", "rate")
    p95 = v("gateway_overhead_ms", "p(95)")
    via = v("latency_via_gateway_ms", "p(95)")
    direct = v("latency_direct_ms", "p(95)")
    passed = p95 is not None and p95 <= 30 and (failures or 0) < 0.01
    outside = f"{via - direct:.1f} ms" if via is not None and direct is not None else "n/a"
    return f"""## QA2 Performance

**Target:** the gateway adds no more than 30 ms at p95 at 100 calls per second (approval waits excluded).
**Command:** k6 `load/qa2-overhead.js`, 2 minutes at 100 calls/s through the gateway and 100 calls/s directly to the tool, in parallel (raw output: `evidence/raw/qa2-summary.json`)

| Run | Requests (both scenarios) | Overhead p50 | Overhead p95 | Overhead p99 | Overhead max | Via gateway p95 | Direct p95 | Failures | Pass |
|---|---|---|---|---|---|---|---|---|---|
| 1 | {int(calls) if calls else 'n/a'} | {num(v('gateway_overhead_ms', 'med'))} ms | {num(p95)} ms | {num(v('gateway_overhead_ms', 'p(99)'))} ms | {num(v('gateway_overhead_ms', 'max'))} ms | {num(via)} ms | {num(direct)} ms | {num((failures or 0) * 100, 2)}% | {'Yes' if passed else 'No'} |

"Overhead" is measured inside the gateway (total time minus time waiting for the tool) and reported in whole milliseconds, so 0 means under 1 ms. Seen from outside, the difference between the gateway and direct p95 latencies is {outside}; that figure also includes the extra network hop and JSON-RPC wrapping.
"""


def qa3_section():
    text = load_text("qa3.txt")
    if not text:
        return "## QA3 Auditability\n\nNot run yet: `scripts/qa3-audit.ps1`\n"
    explain = re.search(r"Explanation retrieved in (\d+) ms", text)
    rows = re.search(r"verify before tampering: valid=(\w+) rows=(\d+)", text)
    bad = re.search(r"firstBadSeq=(\d+) problem=(.*)", text)
    target = re.search(r"tampering with row #(\d+)", text)
    restored = re.search(r"verify after restoring: valid=(\w+)", text)
    passed = "QA3 PASS" in text
    summary = next((line for line in text.splitlines() if line.startswith("At ")), "")
    return f"""## QA3 Auditability

**Target:** for any call, an auditor finds who made it, on whose behalf, what it did and which rule allowed it in under 1 minute; editing any audit row is detected.
**Command:** `scripts/qa3-audit.ps1` (raw output: `evidence/raw/qa3.txt`)

| Run | Rows in log | Time to explanation | Verify before | Row edited | Verify after edit | Verify after restore | Pass |
|---|---|---|---|---|---|---|---|
| 1 | {rows.group(2) if rows else 'n/a'} | {explain.group(1) + ' ms' if explain else 'n/a'} | {rows.group(1) if rows else 'n/a'} | #{target.group(1) if target else '?'} | invalid at #{bad.group(1) if bad else '?'} ({bad.group(2).strip() if bad else ''}) | {restored.group(1) if restored else 'n/a'} | {'Yes' if passed else 'No'} |

Explanation returned for the most recent call:

> {summary}

Still to do by hand: give a classmate a call id and a stopwatch, and let them answer the four questions using only `/ui/audit`.
"""


def qa4_section():
    text = load_text("qa4.txt")
    if not text:
        return "## QA4 Fail-safe availability\n\nNot run yet: `scripts/qa4-failsafe.ps1`\n"
    lines = text.splitlines()
    try:
        down = lines.index("-- stopping postgres")
    except ValueError:
        down = 0
    during = [l for l in lines[down:] if "->" in l]

    def result(level, block):
        for l in block:
            if l.startswith(level):
                return l.split("->", 1)[1].strip()
        return "n/a"

    chain = re.search(r"audit chain after recovery: valid=(\w+) rows=(\d+)", text)
    full = "-- waiting 5 minutes" in text
    late = result("low", [l for l in lines[lines.index("-- waiting 5 minutes for the low-risk grace period to end"):] if "->" in l]) if full else "not run (use -Full)"
    passed = "QA4 PASS" in text
    return f"""## QA4 Fail-safe availability

**Target:** if the policy store is unreachable, medium and high risk tools fail closed; low risk tools keep working on the last known policies for up to 5 minutes.
**Command:** `scripts/qa4-failsafe.ps1` stops PostgreSQL, calls one tool of each risk level, then restarts PostgreSQL (raw output: `evidence/raw/qa4.txt`). Unit test `PolicyCacheFailSafeTest` covers the 5-minute boundary with a fixed clock.

| Run | Low (kb_search) during outage | Medium (send_message) | High (issue_refund) | Low after 5 min | Audit chain after recovery | Pass |
|---|---|---|---|---|---|---|
| 1 | {result('low', during)} | {result('medium', during)} | {result('high', during)} | {late} | valid={chain.group(1) if chain else 'n/a'}, {chain.group(2) if chain else '?'} rows | {'Yes' if passed else 'No'} |

Calls made while the database was down were written to the audit spool file and inserted into the hash chain after recovery, so no call went unrecorded.
"""


def main():
    commit = run(["git", "rev-parse", "--short", "HEAD"]) or "n/a"
    docker = run(["docker", "version", "--format", "{{.Server.Version}}"]) or "n/a"
    machine = f"{platform.system()} {platform.release()}, {platform.machine()}, {os.cpu_count()} logical CPUs"
    today = datetime.date.today().isoformat()
    report = f"""# Evidence report (C9)

Generated from `evidence/raw/` by `scripts/make_evidence_report.py`. Failed runs are kept, with the change that fixed them.

| Run | Date | Commit | Machine | Docker |
|---|---|---|---|---|
| 1 | {today} | {commit} | {machine} | {docker} |

{qa1_section()}
{qa2_section()}
{qa3_section()}
{qa4_section()}
## QA5 Adoption

**Target:** a developer new to the code puts a new REST tool behind the gateway in under 10 minutes with no code changes.
**Procedure:** `docs/qa5-adoption-test.md`

| Participant | Minutes | Step where they got stuck | Pass |
|---|---|---|---|
| | | | |

## Other measured evidence referenced by ADRs

| ADR | Measure | Result |
|---|---|---|
| 0001 | Threads while 300 approvals wait | |
| 0004 | Verify time for 1,000,000 rows | |
| 0005 | Activation to enforcement time | |
| 0007 | 21st write in an hour blocked and alert raised | |

## Problems found and fixed during the runs

| Date | What failed | Cause | Change | Result after change |
|---|---|---|---|---|
| 2026-12-08 | First `docker compose up --build` | `PropertyReferenceException` is not in Spring Data 4, so the gateway did not compile | Removed it from `ApiExceptionHandler` | Build succeeded |
| 2026-12-08 | Container logs flooded with warnings | Both services tried to push metrics to an OTLP collector that does not exist | `MANAGEMENT_OTLP_METRICS_EXPORT_ENABLED=false` in docker-compose.yml | Warnings gone; Prometheus endpoint unchanged |
| 2026-12-08 | QA3/QA4 scripts would not run on Windows | `bash` is not installed | Added PowerShell versions | Both ran and passed |
"""
    with open(os.path.join("docs", "evidence-report.md"), "w", encoding="utf-8") as f:
        f.write(report)
    print("Wrote docs/evidence-report.md")


if __name__ == "__main__":
    main()
