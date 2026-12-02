"""Changes made by another test account (Bala, +91 90000 00003) for TimingTest (30 Nov 2026).
Prints the time the server took each change, in ms since 1970.

    python3 timing.py live.json prep|join|remove|save|clean
"""
import json
import sys
import time

sys.path.insert(0, "tests/live")
import e2e  # noqa: E402

SHOP = "+919000000095"
BALA = "+919000000003"


def user(config: dict) -> "e2e.User":
    token = e2e.firebase_sign_in(config["web_api_key"], BALA, config["test_numbers"][BALA])
    return e2e.User(3, BALA, token, e2e.Http(config["api_url"]))


def numbers(u: "e2e.User", contacts: list) -> None:
    status, body = u.call("PUT", "/v1/me/numbers", {"contacts": contacts, "call_log": []})
    if status != 200:
        raise SystemExit(f"sync failed: {status} {body}")


def change(u: "e2e.User", body: dict) -> None:
    """A small edit, sent the way phones send one (2 Dec 2026)."""
    status, out = u.call("POST", "/v1/me/numbers/changes", body)
    if status != 200:
        raise SystemExit(f"change failed: {status} {out}")


def main() -> None:
    config = json.load(open(sys.argv[1]))
    what = sys.argv[2]
    u = user(config)
    if what == "prep":          # Bala isn't on WhoHas
        u.clean_up()
        return
    if what == "join":          # Bala joins, with the shop saved: a join and a new holder at once
        u.join([{"number": SHOP, "name": "Timing Shop"}])
    elif what == "remove":      # seconds after the join: inside the 5-second gap between pushes
        # The clock starts as the edit is sent, so time the server waits counts (2 Dec 2026).
        at = int(time.time() * 1000)
        change(u, {"contacts_removed": [SHOP]})
        print(at)
        return
    elif what == "save":        # straight after the removal
        at = int(time.time() * 1000)
        change(u, {"contacts_added": [{"number": SHOP, "name": "Timing Shop"}]})
        print(at)
        return
    elif what == "clean":
        u.clean_up()
        return
    print(int(time.time() * 1000))


if __name__ == "__main__":
    main()
