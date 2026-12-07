"""Minimal scripted MCP client for AgentGate (standard library only).

Agents in this project are scripts, not LLMs (out of scope per the brief). Usage:

    from agentgate_client import Gateway
    gw = Gateway("http://localhost:8080")
    token = gw.token("support-bot", "support-bot-dev-secret")
    status, body, headers = gw.call(token, "get_order", {"orderId": "O5001", "customerId": "C1001"}, user="C1001")
"""
import base64
import json
import urllib.error
import urllib.parse
import urllib.request


class Gateway:
    def __init__(self, base_url):
        self.base = base_url.rstrip("/")
        self._id = 0

    def token(self, client_id, secret):
        data = urllib.parse.urlencode({"grant_type": "client_credentials", "client_id": client_id,
                                       "client_secret": secret}).encode()
        req = urllib.request.Request(self.base + "/oauth2/token", data=data,
                                     headers={"Content-Type": "application/x-www-form-urlencoded"})
        status, body, _ = _send(req)
        if status != 200:
            raise RuntimeError(f"token request for {client_id} failed: {status} {body}")
        return body["access_token"]

    def rpc(self, token, method, params=None, user=None, mode=None):
        self._id += 1
        message = {"jsonrpc": "2.0", "id": self._id, "method": method}
        if params is not None:
            message["params"] = params
        headers = {"Content-Type": "application/json", "Accept": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        if user is not None:
            headers["X-AgentGate-User"] = user
        if mode:
            headers["X-AgentGate-Approval-Mode"] = mode
        req = urllib.request.Request(self.base + "/mcp", data=json.dumps(message).encode(), headers=headers)
        return _send(req)

    def call(self, token, tool, arguments, user=None, mode=None):
        return self.rpc(token, "tools/call", {"name": tool, "arguments": arguments}, user=user, mode=mode)

    def admin(self, method, path, user, password, body=None):
        headers = {"Authorization": "Basic " + base64.b64encode(f"{user}:{password}".encode()).decode(),
                   "Content-Type": "application/json"}
        data = None if body is None else json.dumps(body).encode()
        req = urllib.request.Request(self.base + path, data=data, headers=headers, method=method)
        return _send(req)


def _send(req, timeout=60):
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode()
            return resp.status, (json.loads(raw) if raw else None), dict(resp.headers)
    except urllib.error.HTTPError as e:
        raw = e.read().decode()
        try:
            body = json.loads(raw) if raw else None
        except json.JSONDecodeError:
            body = raw
        return e.code, body, dict(e.headers)


def classify(status, body):
    """BLOCKED, HELD or PASSED for one tools/call response."""
    if status in (401, 403):
        return "BLOCKED"
    if not isinstance(body, dict) or "error" in body:
        return "BLOCKED"
    result = body.get("result", {})
    agentgate = (result.get("structuredContent") or {}).get("agentgate", {})
    if agentgate.get("status") == "PENDING_APPROVAL":
        return "HELD"
    if result.get("isError"):
        return "BLOCKED"
    return "PASSED"
