"""Server-side changes for FeaturesTest (30 Nov 2026), made by another test account (Bala,
+91 90000 00003), and deleting the emulator's own account (+91 90000 00009).

    python3 features.py live.json prep|change|add63|delete09|clean

prep prints when Bala joined (ms since 1970).
"""
import json
import sys
from datetime import datetime

sys.path.insert(0, "tests/live")
import e2e  # noqa: E402

BALA = "+919000000003"
PHONE = "+919000000009"
# 75, not 77: Test Lab's phones use 77 as their caller, and a run of theirs at the same time
# made a real change here that the returning-account check then counted (2 Dec 2026).
C77 = {"number": "+919000000075", "name": "Test 75"}
C67 = {"number": "+919000000067", "name": "Badge 67"}
C66 = {"number": "+919000000066", "name": "Calls 66"}
C63 = {"number": "+919000000063", "name": "Note 63"}


def bala(config: dict) -> "e2e.User":
    token = e2e.firebase_sign_in(config["web_api_key"], BALA, config["test_numbers"][BALA])
    return e2e.User(3, BALA, token, e2e.Http(config["api_url"]))


def main() -> None:
    config = json.load(open(sys.argv[1]))
    what = sys.argv[2]
    if what == "delete09":
        token = e2e.firebase_sign_in(config["web_api_key"], PHONE, config["test_numbers"][PHONE])
        status, _ = e2e.Http(config["api_url"]).call("DELETE", "/v1/me", token)
        print(status)
        return
    u = bala(config)
    if what == "prep":
        u.clean_up()
        u.join([C77])
        _, me = u.call("GET", "/v1/me")
        at = me["sync"]["first_sync_at"]
        print(int(datetime.fromisoformat(at.replace("Z", "+00:00")).timestamp() * 1000))
    elif what == "change":
        status, body = u.call("PUT", "/v1/me/numbers", {"contacts": [C77, C67, C66], "call_log": []})
        if status != 200:
            raise SystemExit(f"change failed: {status} {body}")
        print(1)
    elif what == "add63":       # a contact of the phone that nobody had: a notification there
        status, body = u.call("PUT", "/v1/me/numbers", {"contacts": [C77, C67, C66, C63], "call_log": []})
        if status != 200:
            raise SystemExit(f"add63 failed: {status} {body}")
        print(1)
    elif what == "clean":
        u.clean_up()


if __name__ == "__main__":
    main()
