"""Changes made by another test account (Bala, +91 90000 00003) for TimingTest (30 Nov 2026) and
CallerIdTest. Prints the time the server took each change, in ms since 1970.

    python3 timing.py live.json prep|join|second|remove|save|clean
    python3 timing.py live.json caller      (Bala is on WhoHas, with his name; prints it)
"""
import json
import sys
import time

sys.path.insert(0, "tests/live")
import e2e  # noqa: E402

SHOP = "+919000000095"
BALA = "+919000000003"
CHITRA = "+919000000004"
PHONE = "+919000000009"      # the emulator's own account


def user(config: dict, n: int = 3) -> "e2e.User":
    phone = {3: BALA, 4: CHITRA}[n]
    token = e2e.firebase_sign_in(config["web_api_key"], phone, config["test_numbers"][phone])
    return e2e.User(n, phone, token, e2e.Http(config["api_url"]))


def caller(u: "e2e.User") -> str:
    """Bala is on WhoHas with a name, taking part. Three emulators can ask at the same moment."""
    for _ in range(15):
        status, me = u.call("GET", "/v1/me")
        if status == 200 and me.get("name") and me["sync"]["enabled"] and me["sync"]["consent_current"]:
            return me["name"]
        try:
            u.join([])
        except e2e.Failed:       # another emulator was just doing it
            pass
        time.sleep(1)
    raise SystemExit(f"Bala isn't ready: {status} {me}")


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
    if what in ("prep", "clean"):          # Bala and Chitra aren't on WhoHas
        u.clean_up()
        user(config, 4).clean_up()
        return
    if what == "caller":
        print(caller(u))
        return
    if what == "join":          # Bala joins, with the shop and the phone's own number saved, all at once
        u.join([{"number": SHOP, "name": "Timing Shop"}, {"number": PHONE, "name": "Test Phone"}])
    elif what == "second":      # moments later someone else has Bala's number: what Y's phone got on 9 Dec 2026
        user(config, 4).join([{"number": BALA, "name": "Bala"}])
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
    print(int(time.time() * 1000))


if __name__ == "__main__":
    main()
