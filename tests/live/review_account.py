"""Signs in once as Google Play's reviewer (+91 90000 00001), as the app from the store does: that makes the
sample people on the server (backend/foundwith/service.py, prepare_review), and shows what the reviewer will
find. Before the app is sent for review, never while Google is looking.

    python3 tests/live/review_account.py config.json
"""

from __future__ import annotations

import json
import sys
import urllib.error
import urllib.request

import e2e

REVIEWER, SAMPLE_CALLER = "+919000000001", "+919000000050"


def call(base: str, token: str, method: str, path: str, body: object = None) -> tuple[int, dict]:
    """Without the tests' own X-Test-Run header (e2e.Http sends it): the store's app doesn't have it either."""
    request = urllib.request.Request(base.rstrip("/") + path, method=method,
                                     data=json.dumps(body).encode() if body is not None else None,
                                     headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json", "X-App-Version": "9999"})
    try:
        with urllib.request.urlopen(request, timeout=30) as r:
            return r.status, json.loads(r.read() or b"{}")
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b"{}")


def main() -> int:
    config = json.load(open(sys.argv[1]))
    base = config["api_url"]
    token = e2e.firebase_sign_in(config["web_api_key"], REVIEWER, config["test_numbers"][REVIEWER])
    status, me = call(base, token, "GET", "/v1/me")
    print("the reviewer's account:", "there already" if status == 200 else "new")
    if status == 404:
        status, me = call(base, token, "POST", "/v1/me", {})
    status, cards = call(base, token, "GET", "/v1/cards")
    mine = cards.get("mine") or {}
    status, found = call(base, token, "POST", "/v1/lookup", {"number": SAMPLE_CALLER, "context": "search"})
    checks = {
        f"{mine.get('total')} people have the reviewer's number (at least 5)": (mine.get("total") or 0) >= 5,
        f"{found.get('total')} people have {SAMPLE_CALLER} (4)": found.get("total") == 4,
        f"it belongs to {found.get('name')}, so his page has Block and Report": found.get("name") == "Ravi Sample" and bool(found.get("owner_id")),
    }
    for line, ok in checks.items():
        print("  ok   " if ok else "  FAIL ", line)
    if not all(checks.values()):
        print("::error::Google Play's reviewer wouldn't find what the instructions promise")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
