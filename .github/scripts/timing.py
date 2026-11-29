"""Changes made by another test account (Bala, +91 90000 00003) for TimingTest (30 Nov 2026).
Prints the time the server took each change, in ms since 1970.

    python3 timing.py live.json prep|save|remove|rejoin|clean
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


def main() -> None:
    config = json.load(open(sys.argv[1]))
    what = sys.argv[2]
    u = user(config)
    if what == "prep":          # Bala is on WhoHas, without the shop saved
        u.clean_up()
        u = user(config)
        u.join([])
    elif what == "save":
        numbers(u, [{"number": SHOP, "name": "Timing Shop"}])
    elif what == "remove":
        numbers(u, [])
    elif what == "rejoin":      # Bala leaves and joins again: the phone has him saved
        u.clean_up()
        time.sleep(3)
        u = user(config)
        u.join([{"number": "+919000000096", "name": "Timing Friend"}])   # joining means sharing contacts
    elif what == "clean":
        u.clean_up()
        return
    print(int(time.time() * 1000))


if __name__ == "__main__":
    main()
