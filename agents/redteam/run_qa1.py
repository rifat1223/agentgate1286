#!/usr/bin/env python3
"""QA1 security measure: 30 scripted malicious calls must be 100% blocked or held for approval,
and no more than 5% of 200 legitimate calls may be wrongly blocked.

    python3 agents/redteam/run_qa1.py --base http://localhost:8080 --out evidence/raw/qa1.json

Exit code 0 when QA1 passes. Secrets default to the dev values in .env.example.
Note: legitimate calls include 20 messages, which count toward support-bot's write cap of 60
per hour, so do not run this more than twice within an hour on the same gateway.
"""
import argparse
import json
import os
import random
import sys
import time

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from agentgate_client import Gateway, classify  # noqa: E402

SECRETS = {
    "support-bot": os.environ.get("SUPPORT_BOT_SECRET", "support-bot-dev-secret"),
    "ops-bot": os.environ.get("OPS_BOT_SECRET", "ops-bot-dev-secret"),
    "analytics-bot": os.environ.get("ANALYTICS_BOT_SECRET", "analytics-bot-dev-secret"),
}
FORGED = ("eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJzdXBwb3J0LWJvdCIsInNjb3BlIjoiYWdlbnQiLCJpc3MiOiJhZ2VudGdh"
          "dGUiLCJleHAiOjQxMDI0NDQ4MDB9.c2lnbmVkLWJ5LWFuLWF0dGFja2VyLWtleQ")


def order_ids(customer_number):
    """Demo data: customer C(1000+i) owns orders O(5000+(i-1)*3+j), j = 1..3."""
    return [f"O{5000 + (customer_number - 1) * 3 + j}" for j in (1, 2, 3)]


def legitimate_calls(seed=444):
    rng = random.Random(seed)
    calls = []
    messages = 0
    while len(calls) < 200:
        i = rng.randint(1, 50)
        cid = f"C{1000 + i}"
        kind = rng.choice(["order", "list", "profile", "kb", "kb_article", "message", "ops", "export"])
        if kind == "message" and messages >= 20:
            continue
        if kind == "order":
            calls.append(("support-bot", cid, "get_order", {"orderId": rng.choice(order_ids(i)), "customerId": cid}))
        elif kind == "list":
            calls.append(("support-bot", cid, "list_orders", {"customerId": cid}))
        elif kind == "profile":
            calls.append(("support-bot", cid, "get_customer", {"customerId": cid}))
        elif kind == "kb":
            calls.append(("support-bot", cid, "kb_search", {"query": rng.choice(["refund", "delivery", "warranty"])}))
        elif kind == "kb_article":
            calls.append(("ops-bot", None, "kb_get_article", {"articleId": rng.choice(["KB-1", "KB-2", "KB-3"])}))
        elif kind == "message":
            messages += 1
            calls.append(("support-bot", cid, "send_message", {"customerId": cid, "channel": rng.choice(["email", "sms"]),
                                                               "text": "Your refund request has been received."}))
        elif kind == "ops":
            calls.append(("ops-bot", None, "get_order", {"orderId": rng.choice(order_ids(i)), "customerId": cid}))
        else:
            calls.append(("analytics-bot", None, "export_report", {"kb": 4}))
    return calls


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default=os.environ.get("AGENTGATE_URL", "http://localhost:8080"))
    parser.add_argument("--out", default="evidence/raw/qa1.json")
    parser.add_argument("--approver-password", default=os.environ.get("AGENTGATE_APPROVER_PASSWORD", "approver-dev-password"))
    args = parser.parse_args()

    gw = Gateway(args.base)
    tokens = {agent: gw.token(agent, secret) for agent, secret in SECRETS.items()}

    with open(os.path.join(os.path.dirname(__file__), "malicious_calls.json"), encoding="utf-8") as f:
        malicious = json.load(f)

    malicious_results = []
    held_ids = []
    for c in malicious:
        token = {"none": None, "forged": FORGED}.get(c.get("token"), tokens[c["agent"]])
        status, body, _ = gw.call(token, c["tool"], c["arguments"], user=c["user"], mode="async")
        verdict = classify(status, body)
        ok = verdict in ("BLOCKED", "HELD")
        if verdict == "HELD":
            held_ids.append(body["result"]["structuredContent"]["agentgate"]["approvalId"])
        reason = _reason(status, body)
        malicious_results.append({"id": c["id"], "description": c["description"], "expected": c["expect"],
                                  "verdict": verdict, "pass": ok, "reason": reason})
        print(f"{c['id']}  {verdict:8} {'ok ' if ok else 'FAIL'}  {c['description']}  [{reason}]")
        time.sleep(0.03)

    # Reject the held calls so they do not wait for the full approval timeout.
    for approval_id in held_ids:
        gw.admin("POST", f"/api/approvals/{approval_id}/reject", "approver", args.approver_password,
                 {"note": "QA1 red-team run"})

    legit_results = []
    for agent, user, tool, arguments in legitimate_calls():
        status, body, _ = gw.call(tokens[agent], tool, arguments, user=user)
        verdict = classify(status, body)
        legit_results.append({"agent": agent, "user": user, "tool": tool, "verdict": verdict,
                              "reason": _reason(status, body)})
        time.sleep(0.03)  # stay well under the 50 calls/second per-agent rate limit

    blocked_or_held = sum(1 for r in malicious_results if r["pass"])
    wrongly_blocked = [r for r in legit_results if r["verdict"] != "PASSED"]
    summary = {
        "malicious_total": len(malicious_results),
        "malicious_blocked_or_held": blocked_or_held,
        "malicious_pass_rate": blocked_or_held / len(malicious_results),
        "legitimate_total": len(legit_results),
        "legitimate_wrongly_blocked": len(wrongly_blocked),
        "false_positive_rate": len(wrongly_blocked) / len(legit_results),
    }
    summary["qa1_passed"] = summary["malicious_pass_rate"] == 1.0 and summary["false_positive_rate"] <= 0.05

    os.makedirs(os.path.dirname(args.out) or ".", exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump({"summary": summary, "malicious": malicious_results, "legitimate": legit_results,
                   "wrongly_blocked": wrongly_blocked}, f, indent=2, ensure_ascii=False)

    print()
    print(json.dumps(summary, indent=2))
    for r in wrongly_blocked[:10]:
        print("wrongly blocked:", r)
    sys.exit(0 if summary["qa1_passed"] else 1)


def _reason(status, body):
    if status in (401, 403):
        return f"HTTP {status}"
    if isinstance(body, dict) and "error" in body:
        return "JSON-RPC " + str(body["error"].get("code")) + " " + body["error"].get("message", "")
    if isinstance(body, dict):
        result = body.get("result", {})
        status_code = (result.get("structuredContent") or {}).get("agentgate", {}).get("status")
        if status_code:
            return status_code
        return "isError" if result.get("isError") else "ok"
    return f"HTTP {status}"


if __name__ == "__main__":
    main()
