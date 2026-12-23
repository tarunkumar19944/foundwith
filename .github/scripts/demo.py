"""The people in the video for Google's review and in the store pictures (23 Dec 2026): test accounts only,
seen by nobody but other test accounts (X-Test-Run, tests/live/e2e.py).

    python3 demo.py live.json prep|clean

prep: 03 to 06 are on WhoHas. All four have 66 (the unknown caller) and the phone's own number; three
have 67 (Raju Plumber); 03 and 04, who are Kiran and Meena in the phone's contacts, have 05, who calls
at the end and named himself Ravi Kumar. The phone's own account (09) starts afresh.
"""
import json
import sys

sys.path.insert(0, "tests/live")
import e2e  # noqa: E402

PHONE, CALLER, PLUMBER, RAVI = "+919000000009", "+919000000066", "+919000000067", "+919000000005"
HAS = {3: [CALLER, PLUMBER, RAVI, PHONE], 4: [CALLER, PLUMBER, RAVI, PHONE], 5: [CALLER, PHONE], 6: [CALLER, PLUMBER, PHONE]}


def person(config: dict, n: int) -> "e2e.User":
    phone = f"+9190000000{n:02d}"
    token = e2e.firebase_sign_in(config["web_api_key"], phone, config["test_numbers"][phone])
    return e2e.User(n, phone, token, e2e.Http(config["api_url"]))


def main() -> None:
    config = json.load(open(sys.argv[1]))
    token = e2e.firebase_sign_in(config["web_api_key"], PHONE, config["test_numbers"][PHONE])
    status, _ = e2e.Http(config["api_url"]).call("DELETE", "/v1/me", token)
    print("the phone's own account deleted:", status)
    for n, numbers in HAS.items():
        u = person(config, n)
        u.clean_up()
        if sys.argv[2] == "prep":
            if n == 5:
                u.name = "Ravi Kumar"
            u.join(numbers)
            print(f"{u.phone} is on WhoHas with {len(numbers)} contacts")


if __name__ == "__main__":
    main()
