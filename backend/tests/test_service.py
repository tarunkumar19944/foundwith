"""Product rules, run against a real Postgres."""

import time

import pytest

from foundwith.auth import Identity
from foundwith.errors import (AccountExists, AccountSuspended, ApiError, ConsentRequired, InvalidNumber, LimitReached,
                              NameChangeTooSoon, NameNotAllowed, NotFound, NotRegistered, QuotaExceeded,
                              RateLimited, ReauthRequired, SyncRequired)
from foundwith.numbers import NumberHasher, normalise, to_ref
from foundwith.repo import Calls
from foundwith.service import Service, retry_sign_in_deletions
from tests.conftest import People, make_settings

pytestmark = pytest.mark.anyio

ARJUN, RAVI, PRIYA, MEENA, KARTHIK = "+919845031207", "+919900148823", "+919741266019", "+919886120457", "+919008073314"
PLUMBER = "98451 72046"          # how people actually save numbers
PLUMBER_E164 = "+919845172046"
UNKNOWN = "7619155380"           # a caller nobody saved except Priya
CLINIC = "99860 31412"
LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"


def card_for(cards, ref):
    return next((c for c in cards["cards"] if c["ref"] == ref), None)


def names(holders):
    return [h["name"] for h in holders]


def service_with(db, identity, **overrides) -> Service:
    settings = make_settings(**overrides)
    return Service(db, NumberHasher(settings.number_pepper), settings, identity)


def one(db, sql):
    return db.conn.run(sql)[0][0]


# ---------------------------------------------------------------- matching

async def test_card_lists_everyone_who_saved_the_number(people, service):
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, RAVI], call_log=[UNKNOWN])
    await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER, ARJUN])
    await people.add(PRIYA, "Priya Sharma", contacts=[PLUMBER, UNKNOWN])        # no link to Arjun at all
    await people.add(MEENA, "Meena Iyer", contacts=[PLUMBER], sync=False)       # never turned on sync

    cards = await service.cards(arjun, None, None)
    plumber = card_for(cards, sync["refs"][PLUMBER_E164])
    assert plumber["in_contacts"] and not plumber["in_call_log"]
    assert plumber["total"] == 2 and plumber["more"] == 0
    assert names(plumber["known"]) == ["Ravi Kumar"]          # Arjun has Ravi saved
    assert names(plumber["others"]) == ["Priya Sharma"]       # a stranger, still shown by name
    assert plumber["known"][0]["contact_ref"] == sync["refs"][RAVI]

    unknown = card_for(cards, sync["refs"]["+917619155380"])
    assert unknown["in_call_log"] and not unknown["in_contacts"]
    assert names(unknown["others"]) == ["Priya Sharma"]

    # Ravi's number: nobody except Arjun has it, so no card
    assert card_for(cards, sync["refs"][RAVI]) is None
    assert cards["cards"][0]["ref"] == plumber["ref"]           # cards with people you know come first


async def test_a_call_log_never_counts_or_shows_for_anyone_else(db, identity):
    """23 Dec 2026, Google Play's rule: a call log is only for the person whose phone it is. Ravi
    only got a call from the plumber, so nobody can learn that from WhoHas, in any place or with
    either visibility. Ravi himself still sees who has the plumber's number."""
    for visibility in ("known", "everyone"):
        db.conn.run("TRUNCATE users CASCADE; TRUNCATE number_stats")
        service = service_with(db, identity, visibility=visibility)
        people = People(service)
        ravi, _, ravi_sync = await people.add(RAVI, "Ravi Kumar", call_log=[PLUMBER, ARJUN])
        arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, RAVI])            # knows Ravi
        priya, _, _ = await people.add(PRIYA, "Priya Sharma", contacts=[PLUMBER])

        plumber = card_for(await service.cards(arjun, None, None), sync["refs"][PLUMBER_E164])
        assert plumber["total"] == 1 and plumber["known"] == []                                    # Priya, not Ravi
        assert "Ravi Kumar" not in names(plumber["others"])
        listed = await service.holders(arjun, plumber["ref"], None, None)
        assert "Ravi Kumar" not in names(listed["holders"])
        for kind in ("search", "call"):
            found = await service.lookup(arjun, PLUMBER, kind)
            assert found["total"] == 1 and "Ravi Kumar" not in names(found["known"] + found["others"])

        # Arjun's own number is in Ravi's calls: Arjun isn't told that Ravi has it.
        mine = (await service.cards(arjun, None, None))["mine"]
        assert mine["total"] == 0 and mine["known"] == []

        # Ravi's own screens: his calls still show how many have each number, and he isn't one of them.
        # Arjun only called him, so Arjun is counted, not named (24 Dec 2026).
        own = card_for(await service.cards(ravi, None, None), ravi_sync["refs"][PLUMBER_E164])
        assert own["in_call_log"] and own["total"] == 2 and own["known"] == []

        # Blocking someone who has the number takes one off; blocking Ravi changes nothing.
        await service.block(arjun, str(ravi["public_id"]))
        assert (await service.lookup(arjun, PLUMBER, "call"))["total"] == 1
        await service.block(arjun, str(priya["public_id"]))
        assert (await service.lookup(arjun, PLUMBER, "call"))["total"] == 0


async def test_calls_count_between_people_who_said_yes(db, identity):
    """2 Jan 2027, the full version: Ravi and Arjun said yes on its card, so a number Ravi only had a call
    with counts for Arjun, with Ravi's name, in every place. Priya has the version from Google Play."""
    for visibility in ("known", "everyone"):
        db.conn.run("TRUNCATE users CASCADE; TRUNCATE number_stats")
        service = service_with(db, identity, visibility=visibility)
        people = People(service)
        ravi, _, _ = await people.add(RAVI, "Ravi Kumar", sync=True)
        await service.sync_numbers(ravi, [], [PLUMBER, ARJUN], True)
        arjun, arjun_id, _ = await people.add(ARJUN, "Arjun Rao")
        sync = await service.sync_numbers(arjun, [PLUMBER, RAVI], [UNKNOWN], True)
        priya, _, priya_sync = await people.add(PRIYA, "Priya Sharma", contacts=[PLUMBER, RAVI, ARJUN], call_log=[UNKNOWN])

        plumber = card_for(await service.cards(arjun, None, None, True), sync["refs"][PLUMBER_E164])
        assert plumber["total"] == 2 and names(plumber["known"]) == ["Ravi Kumar"]                 # and Priya, whom he doesn't know
        assert plumber["known"][0]["saved"] is False                                               # only a call: not "Known to you"
        assert names((await service.holders(arjun, plumber["ref"], None, None, True))["holders"])[0] == "Ravi Kumar"
        for kind in ("search", "call"):
            found = await service.lookup(arjun, PLUMBER, kind, True)
            assert found["total"] == 2 and names(found["known"]) == ["Ravi Kumar"]
        # Arjun's own number: Ravi had a call with him, and Priya saved it.
        mine = (await service.cards(arjun, None, None, True))["mine"]
        assert mine["total"] == 2 and names(mine["known"]) == ["Ravi Kumar"]
        # Priya's calls never count: she wasn't asked, and her version promises it.
        assert card_for(await service.cards(arjun, None, None, True), sync["refs"]["+91" + UNKNOWN]) is None

        # The version from Google Play shows contacts only, to Priya and also to Arjun on another phone.
        seen = card_for(await service.cards(priya, None, None), priya_sync["refs"][PLUMBER_E164])
        assert seen["total"] == 1 and names(seen["known"]) == ["Arjun Rao"]
        assert (await service.lookup(arjun, PLUMBER, "call"))["total"] == 1

        # Blocking Ravi takes him out of it.
        await service.block(arjun, str(ravi["public_id"]))
        found = await service.lookup(arjun, PLUMBER, "call", True)
        assert found["total"] == 1 and "Ravi Kumar" not in names(found["known"] + found["others"])


async def test_people_in_the_call_log_are_named_too(db, identity):
    """2 Jan 2027, the full version (Y: "It's not showing with call log person"): someone in your call log is
    someone you know, when their calls count too. Never someone who has the version from Google Play."""
    for visibility in ("known", "everyone"):
        db.conn.run("TRUNCATE users CASCADE; TRUNCATE number_stats")
        service = service_with(db, identity, visibility=visibility, call_daily_limit=200)
        people = People(service)
        ravi, ravi_id, _ = await people.add(RAVI, "Ravi Kumar", sync=True)
        await service.sync_numbers(ravi, [CLINIC], [PLUMBER, ARJUN], True)                         # the clinic saved, a call with the plumber
        await people.add(PRIYA, "Priya Sharma", contacts=[PLUMBER, CLINIC, ARJUN])                  # Google Play's version
        arjun, arjun_id, _ = await people.add(ARJUN, "Arjun Rao")
        sync = await service.sync_numbers(arjun, [], [RAVI, PRIYA, PLUMBER, CLINIC], True)          # Arjun saved nobody
        for number, saved in ((PLUMBER, False), (CLINIC, True)):
            found = await service.lookup(arjun, number, "call", Calls.NAMED)
            assert found["total"] == 2 and names(found["known"]) == ["Ravi Kumar"] and found["known_count"] == 1
            assert found["known"][0]["saved"] is saved
            # The app's versions that didn't say so on their cards, and the one on Google Play: only how many.
            assert names((await service.lookup(arjun, number, "call", Calls.COUNTED))["known"]) == []
            assert names((await service.lookup(arjun, number, "call"))["known"]) == []
            # Priya is in Arjun's call log too, and was promised that this never makes her someone he knows.
            listed = (await service.holders(arjun, sync["refs"][normalise(number)], None, None, Calls.NAMED))["holders"]
            assert [h["name"] for h in listed if h["known"]] == ["Ravi Kumar"]
        mine = (await service.cards(arjun, None, None, Calls.NAMED))["mine"]
        assert mine["total"] == 2 and names(mine["known"]) == ["Ravi Kumar"]
        # Ravi never saved Arjun either: he had a call with him, and sees him by name in the same way.
        ravi = await service.current_user(ravi_id)
        await service.sync_numbers(arjun, [CLINIC], [RAVI], True)
        assert names((await service.lookup(ravi, CLINIC, "call", Calls.NAMED))["known"]) == ["Arjun Rao"]
        # Ravi turns it off: no longer named through a call, nor counted for one.
        await service.apply_changes(ravi, [], [], [], [], False)
        found = await service.lookup(arjun, CLINIC, "call", Calls.NAMED)
        assert found["total"] == 2 and names(found["known"]) == []
        assert (await service.lookup(arjun, PLUMBER, "call", Calls.NAMED))["total"] == 1
        # Blocked people stay out of it, also through a call.
        await service.apply_changes(ravi, [], [], [], [], True)
        await service.sync_numbers(ravi, [CLINIC], [PLUMBER, ARJUN], True)
        await service.block(arjun, str(ravi["public_id"]))
        assert names((await service.lookup(arjun, CLINIC, "call", Calls.NAMED))["known"]) == []


async def test_saying_no_to_calls_takes_them_back_at_once(db, identity):
    service = service_with(db, identity, call_daily_limit=200)
    people = People(service)
    ravi, ravi_id, _ = await people.add(RAVI, "Ravi Kumar")
    arjun, arjun_id, _ = await people.add(ARJUN, "Arjun Rao")
    await service.sync_numbers(arjun, [RAVI], [], True)
    await service.sync_numbers(ravi, [ARJUN], [PLUMBER, MEENA], True)
    ravi = await service.current_user(ravi_id)
    assert ravi["calls_shared_at"] is not None and (await service.profile(ravi, ravi_id))["calls_count"] is True
    assert (await service.my_data(ravi, ravi_id))["calls_count_since"] is not None
    total = lambda number: service.lookup(arjun, number, "call", True)                            # noqa: E731
    assert (await total(PLUMBER))["total"] == 1 and (await total(MEENA))["total"] == 1

    # A call more, and one gone from the call log.
    await service.apply_changes(ravi, [], [], [UNKNOWN], [MEENA], True)
    assert (await total(UNKNOWN))["total"] == 1 and (await total(MEENA))["total"] == 0
    # Saved as a contact too: still one person. Then only the call is left: still there for Arjun, as a call.
    await service.apply_changes(ravi, [PLUMBER], [], [], [], True)
    assert (await total(PLUMBER))["total"] == 1 and (await total(PLUMBER))["known"][0]["saved"] is True
    await service.apply_changes(ravi, [], [PLUMBER], [], [], True)
    assert (await total(PLUMBER))["total"] == 1 and (await total(PLUMBER))["known"][0]["saved"] is False

    # The account on a phone with the version from Google Play: those calls never count, and the answer given stays.
    await service.sync_numbers(ravi, [ARJUN], [PLUMBER, UNKNOWN])
    assert (await total(PLUMBER))["total"] == 0 and (await service.current_user(ravi_id))["calls_shared_at"] is not None
    await service.sync_numbers(ravi, [ARJUN], [PLUMBER, UNKNOWN], True)
    assert (await total(PLUMBER))["total"] == 1

    # "No" in Settings: gone at once, also when only a small change is sent.
    await service.apply_changes(ravi, [], [], [], [], False)
    assert (await total(PLUMBER))["total"] == 0 and (await total(UNKNOWN))["total"] == 0
    assert (await service.profile(await service.current_user(ravi_id), ravi_id))["calls_count"] is False
    # Turned on again, and then sync off altogether: nothing is left to count, and nothing agreed.
    await service.sync_numbers(ravi, [ARJUN], [PLUMBER], True)
    assert (await total(PLUMBER))["total"] == 1
    await service.set_sync(ravi, False, None)
    assert (await total(PLUMBER))["total"] == 0 and (await service.current_user(ravi_id))["calls_shared_at"] is None


async def test_a_hidden_or_taken_out_number_never_counts_through_calls(people, service):
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar")
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao")
    await service.sync_numbers(arjun, [RAVI], [], True)
    sync = await service.sync_numbers(ravi, [], [PLUMBER, MEENA], True)
    await service.hide(ravi, sync["refs"][PLUMBER_E164])
    assert (await service.lookup(arjun, PLUMBER, "call", True))["total"] == 0
    await service.sync_numbers(ravi, [], [PLUMBER, MEENA], True)                                    # a later sync keeps the choice
    assert (await service.lookup(arjun, PLUMBER, "call", True))["total"] == 0
    meena, meena_id, _ = await people.add(MEENA, "Meena Iyer")
    assert (await service.lookup(arjun, MEENA, "call", True))["total"] == 1
    await service.opt_out(meena_id, True)                                                          # her number out of WhoHas
    assert (await service.lookup(arjun, MEENA, "call", True))["total"] == 0
    await service.sync_numbers(ravi, [], [PLUMBER, MEENA], True)
    assert (await service.lookup(arjun, MEENA, "call", True))["total"] == 0


async def test_saving_a_caller_makes_them_count(people, service):
    """The call log alone says nothing to others; saving the number to contacts does."""
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar", contacts=[ARJUN], call_log=[PLUMBER])
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, RAVI])
    assert (await service.lookup(arjun, PLUMBER, "call"))["total"] == 0
    await service.apply_changes(ravi, [PLUMBER], [], [], [])                   # saved, and still in the call log
    assert names((await service.lookup(arjun, PLUMBER, "call"))["known"]) == ["Ravi Kumar"]
    await service.apply_changes(ravi, [], [PLUMBER], [], [])                   # deleted again: only the call stays
    assert (await service.lookup(arjun, PLUMBER, "call"))["total"] == 0


async def test_with_visibility_known_holders_are_named_only_to_people_who_know_them(db, identity):
    service = service_with(db, identity, visibility="known")
    people = People(service)
    await people.add(RAVI, "Ravi Kumar", contacts=[ARJUN, PLUMBER, CLINIC])
    await people.add(PRIYA, "Priya Sharma", contacts=[CLINIC])
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[RAVI, PLUMBER, CLINIC])   # knows Ravi
    karthik, _, _ = await people.add(KARTHIK, "Karthik Reddy", contacts=[CLINIC])            # knows nobody

    cards = await service.cards(arjun, None, None)
    plumber = card_for(cards, sync["refs"][PLUMBER_E164])
    assert plumber["total"] == 1 and names(plumber["known"]) == ["Ravi Kumar"] and plumber["others"] == []
    clinic = card_for(cards, sync["refs"]["+919986031412"])
    assert clinic["total"] == 3 and names(clinic["known"]) == ["Ravi Kumar"] and clinic["more"] == 2
    found = await service.lookup(karthik, CLINIC, "search")
    assert found["total"] == 3 and found["known"] == [] and found["others"] == [] and found["more"] == 3


async def test_numbers_saved_in_indian_scripts_match(people, service):
    """A contact saved with Devanagari or Kannada digits made the whole sync fail in v0.1."""
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=["९८४५१ ७२०४६", "Mom", None, "*121#"])
    assert sync["stats"]["numbers"] == 1 and PLUMBER_E164 in sync["refs"]
    await people.add(RAVI, "Ravi Kumar", contacts=["೯೮೪೫೧೭೨೦೪೬"])
    cards = await service.cards(arjun, None, None)
    assert names(cards["cards"][0]["others"]) == ["Ravi Kumar"]


async def test_stranger_can_search_any_number(people, service):
    await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    karthik, _, _ = await people.add(KARTHIK, "Karthik Reddy", contacts=[])
    result = await service.lookup(karthik, "+91 98451-72046", "search")
    assert result["number"] == PLUMBER_E164
    assert sorted(names(result["others"])) == ["Arjun Rao", "Ravi Kumar"]
    assert result["quota"] == {"limit": 5, "left": 4}


async def test_lookup_of_your_own_number_shows_who_has_it(people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[RAVI])
    await people.add(RAVI, "Ravi Kumar", contacts=[ARJUN])
    await people.add(PRIYA, "Priya Sharma", contacts=[ARJUN])
    result = await service.lookup(arjun, ARJUN, "search")
    assert names(result["known"]) == ["Ravi Kumar"]
    assert names(result["others"]) == ["Priya Sharma"]


async def test_total_is_capped_for_very_popular_numbers(db, identity):
    service = service_with(db, identity, count_cap=3, card_sample_size=2)
    people = People(service)
    for i in range(5):
        await people.add(f"+9198000000{i:02d}", f"Holder {LETTERS[i]}", contacts=[CLINIC])
    viewer, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[CLINIC])
    card = (await service.cards(viewer, None, None))["cards"][0]
    assert card["total"] == 3 and card["total_is_lower_bound"] is True
    assert len(card["others"]) == 2 and card["more"] == 1


async def test_sample_skips_people_you_know_and_holders_page(people, service):
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[CLINIC, RAVI])
    await people.add(RAVI, "Ravi Kumar", contacts=[CLINIC])
    for i in range(6):
        await people.add(f"+9197000000{i:02d}", f"Person {LETTERS[i]}", contacts=[CLINIC])
    card = (await service.cards(arjun, None, None))["cards"][0]
    assert names(card["known"]) == ["Ravi Kumar"]
    assert "Ravi Kumar" not in names(card["others"]) and len(card["others"]) == 3
    assert card["total"] == 7 and card["more"] == 3

    seen, cursor, pages = [], None, 0
    while True:
        page = await service.holders(arjun, card["ref"], cursor, 3)
        assert page["list_capped"] is False
        seen += page["holders"]
        pages += 1
        cursor = page["next"]
        if cursor is None:
            break
    assert pages == 3 and len(seen) == 7
    assert [h for h in seen if h["known"]] == [{"id": card["known"][0]["id"], "name": "Ravi Kumar",
                                               "known": True, "contact_ref": sync["refs"][RAVI]}]


async def test_a_card_says_which_known_people_have_the_number_saved(people, service):
    """The Ask photo says "Known to you" only to someone who saved the number (23 Dec 2026).
    Priya only got a call from it, so she isn't on the card at all."""
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[RAVI, PRIYA], call_log=[UNKNOWN])
    await people.add(RAVI, "Ravi Kumar", contacts=[UNKNOWN])
    await people.add(PRIYA, "Priya Sharma", call_log=[UNKNOWN])
    await people.add(MEENA, "Meena Iyer", contacts=[UNKNOWN])                    # not known to Arjun

    card = card_for(await service.cards(arjun, None, None), sync["refs"]["+917619155380"])
    assert {h["name"]: h["saved"] for h in card["known"]} == {"Ravi Kumar": True} and card["total"] == 2
    assert names(card["others"]) == ["Meena Iyer"] and "saved" not in card["others"][0]

    looked = await service.lookup(arjun, "+917619155380", "search")
    assert {h["name"]: h["saved"] for h in looked["known"]} == {"Ravi Kumar": True}


async def test_cards_page_in_a_stable_order(db, identity):
    service = service_with(db, identity, cards_page_default=2)
    people = People(service)
    numbers = [f"98450000{i:02d}" for i in range(7)]
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=numbers + [RAVI])
    await people.add(RAVI, "Ravi Kumar", contacts=numbers[:2])            # known to Arjun: these two come first
    await people.add(PRIYA, "Priya Sharma", contacts=numbers)
    await people.add(MEENA, "Meena Iyer", contacts=numbers[2:4])

    everything = (await service.cards(arjun, None, 100))["cards"]
    assert len(everything) == 7 and [len(c["known"]) for c in everything][:3] == [1, 1, 0]
    assert [c["total"] for c in everything] == [2, 2, 2, 2, 1, 1, 1]

    paged, cursor, pages = [], None, 0
    while True:
        page = await service.cards(arjun, cursor, None)
        assert page["total_cards"] == 7
        paged += page["cards"]
        pages += 1
        cursor = page["next"]
        if cursor is None:
            break
    assert pages == 4 and [c["ref"] for c in paged] == [c["ref"] for c in everything]
    for bad in ["x", "e30", "WzEsMiwzXQ"]:                               # junk, {}, [1,2,3]
        with pytest.raises(ApiError):
            await service.cards(arjun, bad, None)


# ---------------------------------------------------------------- who may see what

async def test_a_reference_alone_does_not_open_the_holder_list(people, service, db):
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    ref = sync["refs"][PLUMBER_E164]
    karthik, _, _ = await people.add(KARTHIK, "Karthik Reddy", contacts=[])

    with pytest.raises(NotFound):                                # a reference handed over by someone else
        await service.holders(karthik, ref, None, None)
    await service.lookup(karthik, PLUMBER, "call")               # a claimed incoming call is not enough either
    with pytest.raises(NotFound):
        await service.holders(karthik, ref, None, None)
    await service.lookup(karthik, PLUMBER, "search")             # a metered search is
    assert sorted(names((await service.holders(karthik, ref, None, None))["holders"])) == ["Arjun Rao", "Ravi Kumar"]

    db.conn.run("UPDATE lookup_log SET created_at = created_at - interval '25 hours'")
    with pytest.raises(NotFound):                                # and only for a day
        await service.holders(karthik, ref, None, None)
    assert (await service.holders(arjun, ref, None, None))["holders"]   # your own card always works

    log = db.conn.run("SELECT kind, holders_found FROM lookup_log ORDER BY id")[0]
    assert [(r["kind"], r["holders_found"]) for r in log] == [("call", 2), ("search", 2)]


async def test_only_the_first_names_of_a_very_popular_number_can_be_listed(db, identity):
    service = service_with(db, identity, holders_list_cap=4)
    people = People(service)
    for i in range(6):
        await people.add(f"+9198000000{i:02d}", f"Holder {LETTERS[i]}", contacts=[CLINIC])
    viewer, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[CLINIC])
    ref = sync["refs"]["+919986031412"]
    seen, cursor = [], None
    while True:
        page = await service.holders(viewer, ref, cursor, 3)
        assert page["list_capped"] is True
        seen += names(page["holders"])
        cursor = page["next"]
        if cursor is None:
            break
    assert seen == ["Holder A", "Holder B", "Holder C", "Holder D"]
    assert (await service.cards(viewer, None, None))["cards"][0]["total"] == 6   # the count is still honest


async def test_known_only_visibility_names_nobody_you_have_not_saved(db, identity):
    service = service_with(db, identity, visibility="known")
    people = People(service)
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, RAVI])
    await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    await people.add(PRIYA, "Priya Sharma", contacts=[PLUMBER])
    card = (await service.cards(arjun, None, None))["cards"][0]
    assert names(card["known"]) == ["Ravi Kumar"] and card["others"] == []
    assert card["total"] == 2 and card["more"] == 1
    listed = await service.holders(arjun, card["ref"], None, None)
    assert names(listed["holders"]) == ["Ravi Kumar"] and listed["next"] is None

    karthik, _, _ = await people.add(KARTHIK, "Karthik Reddy", contacts=[])
    found = await service.lookup(karthik, PLUMBER, "search")
    assert found["total"] == 3 and found["known"] == [] and found["others"] == [] and found["more"] == 3
    assert (await service.holders(karthik, found["ref"], None, None))["holders"] == []


async def test_you_know_the_people_in_your_contacts_never_your_callers(db, identity):
    """24 Dec 2026: Google Play doesn't allow the call log for working out who knows whom."""
    from foundwith.config import Settings
    assert Settings.visibility == "known"
    service = service_with(db, identity, visibility="known")
    people = People(service)
    # Arjun never saved Ravi, but Ravi called him once. Priya is a stranger to Arjun, Meena a contact.
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, MEENA], call_log=[RAVI])
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER, ARJUN])
    await people.add(PRIYA, "Priya Sharma", contacts=[PLUMBER, RAVI])
    await people.add(MEENA, "Meena Iyer", contacts=[PLUMBER])
    cards = await service.cards(arjun, None, None)
    plumber = card_for(cards, sync["refs"][PLUMBER_E164])
    assert names(plumber["known"]) == ["Meena Iyer"] and plumber["others"] == []
    assert plumber["total"] == 3 and plumber["more"] == 2          # Ravi and Priya are only counted
    assert cards["mine"]["total"] == 1 and cards["mine"]["known"] == []      # Ravi has Arjun's number: a count

    # Who called: Ravi's own number has its card, with the name he chose. That is what the calls are for.
    ravi_card = next(c for c in cards["cards"] if c["name"] == "Ravi Kumar")
    assert ravi_card["total"] == 1 and ravi_card["known"] == [] and ravi_card["more"] == 1

    # The same in every other place, and the other way round: Arjun's call with Ravi tells Ravi nothing.
    looked = await service.lookup(arjun, PLUMBER, "call")
    assert names(looked["known"]) == ["Meena Iyer"] and looked["total"] == 3
    assert "Ravi Kumar" not in names((await service.holders(arjun, plumber["ref"], None, None))["holders"])
    assert names((await service.lookup(ravi, PLUMBER, "search"))["known"]) == ["Arjun Rao"]
    # Saved: now Arjun knows him.
    await service.apply_changes(arjun, [RAVI], [], [], [])
    assert sorted(names((await service.lookup(arjun, PLUMBER, "call"))["known"])) == ["Meena Iyer", "Ravi Kumar"]


async def test_every_number_looks_the_same_everywhere(people, service):
    """v0.4: the owner's own name shows on calls, search and cards alike."""
    meena, _, _ = await people.add(MEENA, "Meena Iyer", contacts=[])
    await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    call = await service.lookup(meena, RAVI, "call")
    assert call["name"] == "Ravi Kumar" and call["total"] == 0     # nobody else has Ravi's number
    assert call["on_found_with"] is True and call["owner_id"]
    search = await service.lookup(meena, RAVI, "search")
    assert search["name"] == "Ravi Kumar" and search["owner_id"] == call["owner_id"]
    plumber = await service.lookup(meena, PLUMBER, "call")
    assert plumber["name"] is None and plumber["on_found_with"] is False and plumber["owner_id"] is None


async def test_someone_without_a_name_yet_is_on_found_with_but_unnamed(people, service):
    meena, _, _ = await people.add(MEENA, "Meena Iyer", contacts=[])
    await people.add(RAVI, None, contacts=[PLUMBER])
    found = await service.lookup(meena, RAVI, "search")
    assert found["name"] is None and found["on_found_with"] is True


async def test_owner_name_left_out_when_blocked_opted_out_or_not_taking_part(people, service):
    meena, meena_ident, _ = await people.add(MEENA, "Meena Iyer", contacts=[])
    ravi, ravi_ident, _ = await people.add(RAVI, "Ravi Kumar", contacts=[])
    await people.add(PRIYA, "Priya Sharma", contacts=[], sync=False)
    assert (await service.lookup(meena, PRIYA, "call"))["name"] is None     # sync off: never agreed

    await service.block(ravi, str(meena["public_id"]))                     # blocked either way
    assert (await service.lookup(meena, RAVI, "call"))["name"] is None
    await service.unblock(ravi, (await service.blocks(ravi))[0]["id"])
    assert (await service.lookup(meena, RAVI, "call"))["name"] == "Ravi Kumar"

    await service.opt_out(ravi_ident, delete_account=True)                  # Ravi took his number out
    after = await service.lookup(meena, RAVI, "call")
    assert after["name"] is None and after["on_found_with"] is False


async def test_people_on_old_terms_are_counted_but_not_named(db, identity):
    service = service_with(db, identity, visibility="known")
    people = People(service)
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, RAVI])
    await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    db.conn.run("UPDATE users SET consent_version = '2000-01-01' WHERE display_name = 'Ravi Kumar'")
    plumber = (await service.cards(arjun, None, None))["cards"][0]
    assert plumber["total"] == 1 and plumber["known"] == []          # still counted, no longer named
    assert (await service.lookup(arjun, RAVI, "call"))["name"] is None


# ---------------------------------------------------------------- your number, circle and invites

async def test_your_own_number_card_names_the_people_you_know(people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[RAVI, PRIYA], call_log=[KARTHIK])
    await people.add(RAVI, "Ravi Kumar", contacts=[ARJUN])
    await people.add(PRIYA, "Priya Sharma", contacts=[ARJUN])
    await people.add(MEENA, "Meena Iyer", contacts=[ARJUN])                 # a stranger to Arjun
    cards = await service.cards(arjun, None, None)
    mine = cards["mine"]
    assert mine["total"] == 3
    assert sorted(names(mine["known"])) == ["Priya Sharma", "Ravi Kumar"]
    listed = await service.holders(arjun, mine["ref"], None, None)          # and the list opens
    assert "Ravi Kumar" in names(listed["holders"])
    assert (await service.cards(arjun, cards["next"], None) if cards["next"] else {"mine": None})["mine"] is None


async def test_circle_counts_contacts_on_found_with(people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[RAVI, PRIYA, PLUMBER], call_log=[MEENA])
    await people.add(RAVI, "Ravi Kumar", contacts=[])
    await people.add(PRIYA, "Priya Sharma", contacts=[], sync=False)        # not taking part
    await people.add(MEENA, "Meena Iyer", contacts=[])
    circle = await service.circle(arjun, "https://api.example/")
    assert circle["members"] == 1 and len(circle["member_refs"]) == 1       # Ravi; Meena only called
    assert set(circle["member_since"]) == set(circle["member_refs"])        # with when each joined
    assert circle["goal"] == 20
    code = circle["invite"]["code"]
    assert len(code) == 8 and circle["invite"]["link"] == f"https://api.example/i/{code}"
    assert (await service.circle(arjun, "https://api.example"))["invite"]["code"] == code   # stable


async def test_invite_is_recorded_once_per_number(db, people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[])
    code = (await service.circle(arjun, "https://x"))["invite"]["code"]
    ravi, ravi_ident, _ = await people.add(RAVI, "Ravi Kumar", contacts=[])
    base = service.settings.search_daily_limit

    with pytest.raises(ApiError) as bad:
        await service.redeem_invite(ravi, "ZZZZZZZZ")
    assert bad.value.code == "invite_not_found"
    done = await service.redeem_invite(ravi, code.lower())                  # codes ignore case
    assert done == {"redeemed": True}
    invite = (await service.circle(arjun, "https://x"))["invite"]
    assert invite["joined"] == 1 and invite["joined_refs"] == [to_ref(service.hasher.digest(RAVI))]
    # No reward: limits stay as they are.
    assert (await service.profile(ravi, ravi_ident))["quota"]["search"]["limit"] == base
    assert (await service.lookup(arjun, PLUMBER, "search"))["quota"]["limit"] == base

    with pytest.raises(ApiError) as again:
        await service.redeem_invite(ravi, code)
    assert again.value.code == "invite_rejected" and again.value.details["reason"] == "already_used"
    with pytest.raises(ApiError) as own:
        await service.redeem_invite(arjun, code)
    assert own.value.details["reason"] == "own_invite"

    # Deleting and re-creating the account doesn't earn it again: it's kept by number.
    await service.delete_account(ravi)
    assert (await service.circle(arjun, "https://x"))["invite"]["joined"] == 0    # gone from the inviter's list
    ravi2 = await service.register(People.ident(RAVI, "uid-ravi-2"), "Ravi Kumar")
    with pytest.raises(ApiError) as recreated:
        await service.redeem_invite(ravi2, code)
    assert recreated.value.details["reason"] == "already_used"


async def test_invite_only_counts_in_the_first_week(db, people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[])
    code = (await service.circle(arjun, "https://x"))["invite"]["code"]
    await people.add(MEENA, "Meena Iyer", contacts=[])
    db.conn.run("UPDATE users SET created_at = now() - interval '8 days' WHERE display_name = 'Meena Iyer'")
    meena = await service.current_user(People.ident(MEENA))
    with pytest.raises(ApiError) as late:
        await service.redeem_invite(meena, code)
    assert late.value.details["reason"] == "too_late"


async def test_inviter_sees_everyone_who_joined(db, people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[])
    code = (await service.circle(arjun, "https://x"))["invite"]["code"]
    for i in range(7):
        friend = await service.register(People.ident(f"+91900000{i:04d}"), f"Friend {LETTERS[i]}")
        await service.redeem_invite(friend, code)
    invite = (await service.circle(arjun, "https://x"))["invite"]
    assert invite["joined"] == 7 and len(set(invite["joined_refs"])) == 7


# ---------------------------------------------------------------- hiding, sync on and off

async def test_hidden_number_is_out_of_found_with_both_ways(people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    ravi, ravi_id, ravi_sync = await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    ref = ravi_sync["refs"][PLUMBER_E164]

    await service.hide(ravi, ref)
    assert (await service.cards(arjun, None, None))["cards"] == []   # Ravi no longer counts as a holder
    assert (await service.cards(ravi, None, None))["cards"] == []    # and Ravi gets no card for it
    assert await service.hidden(ravi) == [ref]
    with pytest.raises(NotFound):
        await service.holders(ravi, ref, None, None)

    await service.sync_numbers(ravi, [PLUMBER], [])                   # the choice survives a re-sync
    assert (await service.cards(arjun, None, None))["cards"] == []
    call = await service.lookup(ravi, PLUMBER, "call")
    assert call["hidden"] is True and call["total"] == 0

    await service.unhide(ravi, ref)
    assert names((await service.cards(arjun, None, None))["cards"][0]["others"]) == ["Ravi Kumar"]
    assert await service.hidden(ravi) == []


async def test_hidden_choice_kept_after_number_leaves_the_phone(people, service):
    ravi, _, sync = await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    ref = sync["refs"][PLUMBER_E164]
    await service.hide(ravi, ref)
    await service.sync_numbers(ravi, [], [])
    assert await service.hidden(ravi) == [ref]
    await service.sync_numbers(ravi, [PLUMBER], [])
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    assert (await service.cards(arjun, None, None))["cards"] == []


async def test_hidden_numbers_are_capped(db, identity):
    service = service_with(db, identity, max_hidden_numbers=2)
    people = People(service)
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, CLINIC, UNKNOWN])
    refs = list(sync["refs"].values())
    await service.hide(arjun, refs[0])
    await service.hide(arjun, refs[1])
    await service.hide(arjun, refs[1])                                # hiding again is fine
    with pytest.raises(LimitReached):
        await service.hide(arjun, refs[2])


async def test_turning_sync_off_removes_you_from_matching(people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    ravi, ravi_id, _ = await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER, CLINIC])
    ravi = await service.set_sync(ravi, False, None)
    assert (await service.cards(arjun, None, None))["cards"] == []
    # Ravi can still use the app, by counts: his own number, and search.
    page = await service.cards(ravi, None, None)
    assert page["cards"] == [] and page["taking_part"] is False and page["mine"]["ref"]
    assert (await service.lookup(ravi, PLUMBER, "search"))["total"] == 1
    with pytest.raises(SyncRequired):
        await service.sync_numbers(ravi, [PLUMBER], [])


async def test_before_allowing_anything_you_see_your_own_count(people, service):
    """The first Home screen: "Your number · Found with 2 people", before any contact is sent."""
    arjun, _, _ = await people.add(ARJUN, None, sync=False)
    await people.add(RAVI, "Ravi Kumar", contacts=[ARJUN])
    await people.add(PRIYA, "Priya Sharma", contacts=[ARJUN])
    await people.add(MEENA, "Meena Iyer", call_log=[ARJUN])                 # a call from Arjun: hers alone to know
    page = await service.cards(arjun, None, None)
    assert page["taking_part"] is False and page["cards"] == []
    assert page["mine"]["total"] == 2 and page["mine"]["known"] == []     # counts only: Arjun has sent nothing
    found = await service.lookup(arjun, RAVI, "search")
    assert found["total"] == 0 and found["name"] == "Ravi Kumar"


async def test_consent_is_required_to_turn_on_sync(people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", sync=False)
    with pytest.raises(ConsentRequired):
        await service.set_sync(arjun, True, None)
    with pytest.raises(ConsentRequired):
        await service.set_sync(arjun, True, "2020-01-01")
    user = await service.set_sync(arjun, True, service.settings.consent_version)
    assert user["sync_enabled"] and user["consent_at"] is not None


async def test_changed_terms_must_be_accepted_before_the_next_sync(db, identity):
    old = service_with(db, identity)
    arjun, ident, _ = await People(old).add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    new = service_with(db, identity, consent_version="2027-01-01")
    with pytest.raises(ConsentRequired) as err:
        await new.sync_numbers(arjun, [PLUMBER, CLINIC], [])
    assert err.value.details == {"current_consent_version": "2027-01-01"}
    assert (await new.profile(arjun, ident))["sync"]["consent_current"] is False
    arjun = await new.set_sync(arjun, True, "2027-01-01")
    assert (await new.sync_numbers(arjun, [PLUMBER, CLINIC], []))["stats"]["added"] == 1


# ---------------------------------------------------------------- the address book and its allowance

async def test_each_sync_replaces_the_previous_snapshot(people, service):
    arjun, ident, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, CLINIC])
    await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER, CLINIC])
    assert (await service.cards(arjun, None, None))["total_cards"] == 2
    result = await service.sync_numbers(arjun, [PLUMBER], [])
    assert result["stats"]["removed"] == 1
    assert (await service.cards(arjun, None, None))["total_cards"] == 1


async def test_sync_skips_unmatchable_entries_and_own_number(people, service):
    arjun, _, result = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, "*121#", "Mom", ARJUN, "0" + PLUMBER])
    assert result["stats"] == {"numbers": 1, "added": 1, "removed": 0, "skipped": 2, "deferred": 0}
    assert set(result["refs"]) == {PLUMBER_E164}


async def test_every_kind_of_number_matches(people, service):
    """Y, 23 Nov 2026: short and service numbers, landlines and other countries' numbers too."""
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=["121", "+971 50 123 4567", "080 4123 5566"])
    assert set(sync["refs"]) == {"+91121", "+971501234567", "+918041235566"}
    await people.add(RAVI, "Ravi Kumar", contacts=["121", "00971501234567"])
    cards = {c["ref"]: c for c in (await service.cards(arjun, None, None))["cards"]}
    assert names(cards[sync["refs"]["+91121"]]["others"]) == ["Ravi Kumar"]
    assert names(cards[sync["refs"]["+971501234567"]]["others"]) == ["Ravi Kumar"]


async def test_new_numbers_come_out_of_an_allowance_that_refills(db, identity):
    """Putting numbers into contacts reveals who else has them, so it can't be unlimited.
    Here: 100 at once, then 24 a day (one an hour), 150 stored at most."""
    service = service_with(db, identity, new_numbers_burst=100, new_numbers_per_day=24, max_numbers_per_user=150)
    people = People(service)
    book = [f"9{n:09d}" for n in range(1, 201)]

    arjun, _, first = await people.add(ARJUN, "Arjun Rao", contacts=book[:120])
    assert first["stats"] == {"numbers": 100, "added": 100, "removed": 0, "skipped": 0, "deferred": 20}
    assert len(first["refs"]) == 100 and "+91" + book[0] in first["refs"]
    assert "+91" + book[119] not in first["refs"]                      # deferred numbers get no reference

    again = await service.sync_numbers(arjun, book[:120], [])          # retrying changes nothing and costs nothing
    assert again["stats"] == {"numbers": 100, "added": 0, "removed": 0, "skipped": 0, "deferred": 20}

    db.conn.run("UPDATE users SET admit_tokens_at = admit_tokens_at - interval '12 hours'")
    later = await service.sync_numbers(arjun, book[:120], [])          # half a day refills 12
    assert later["stats"]["added"] == 12 and later["stats"]["deferred"] == 8

    db.conn.run("UPDATE users SET admit_tokens = 100")
    full = await service.sync_numbers(arjun, book, [])                 # 112 kept, room for 38 more
    assert full["stats"]["numbers"] == 150 and full["stats"]["added"] == 38 and full["stats"]["deferred"] == 50

    db.conn.run("UPDATE users SET admit_tokens = 0, admit_tokens_at = now()")
    kept = await service.sync_numbers(arjun, book[:150], [])           # numbers already stored are free
    assert kept["stats"]["numbers"] == 150 and kept["stats"]["removed"] == 0 and kept["stats"]["added"] == 0

    db.conn.run("UPDATE users SET admit_tokens_at = now() - interval '400 days'")
    refilled = await service.sync_numbers(arjun, [], [])               # the allowance never exceeds its size
    assert refilled["stats"]["removed"] == 150
    assert one(db, "SELECT admit_tokens FROM users")["admit_tokens"] == 100


async def test_switching_sync_off_and_on_does_not_reset_the_allowance(db, identity):
    service = service_with(db, identity, new_numbers_burst=10, new_numbers_per_day=24)
    people = People(service)
    arjun, _, first = await people.add(ARJUN, "Arjun Rao", contacts=[f"9{n:09d}" for n in range(1, 11)])
    assert first["stats"]["added"] == 10
    arjun = await service.set_sync(arjun, False, None)
    arjun = await service.set_sync(arjun, True, service.settings.consent_version)
    fresh = await service.sync_numbers(arjun, [f"8{n:09d}" for n in range(1, 11)], [])
    assert fresh["stats"] == {"numbers": 0, "added": 0, "removed": 0, "skipped": 0, "deferred": 10}


async def test_test_numbers_are_not_held_back_by_the_allowance(db, identity):
    """Test numbers (QUOTA_EXEMPT_NUMBERS) are deleted and made again many times a day, and the
    allowance carries over a deletion: they're never held back (3 Dec 2026)."""
    service = service_with(db, identity, new_numbers_burst=10, new_numbers_per_day=24,
                           quota_exempt_numbers=(ARJUN,))
    people = People(service)
    arjun, _, first = await people.add(ARJUN, "Arjun Rao", contacts=[f"9{n:09d}" for n in range(1, 31)])
    assert first["stats"]["added"] == 30 and first["stats"]["deferred"] == 0
    db.conn.run("UPDATE users SET admit_tokens = 0, admit_tokens_at = now()")
    more = await service.sync_numbers(arjun, [f"9{n:09d}" for n in range(1, 61)], [])
    assert more["stats"]["added"] == 30 and more["stats"]["deferred"] == 0
    ravi, _, other = await people.add(RAVI, "Ravi Kumar", contacts=[f"8{n:09d}" for n in range(1, 31)])
    assert other["stats"]["added"] == 10 and other["stats"]["deferred"] == 20     # everyone else is


# ---------------------------------------------------------------- quotas

async def test_search_takes_any_number_and_has_a_daily_quota(people, service, db):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    with pytest.raises(InvalidNumber):
        await service.lookup(arjun, "call me", "search")
    # Every kind of number can be searched (Y, 23 Nov 2026): a landline, a short number, abroad.
    assert (await service.lookup(arjun, "011 2345 6789", "search"))["number"] == "+911123456789"
    assert (await service.lookup(arjun, "121", "search"))["number"] == "+91121"
    assert (await service.lookup(arjun, "+971 50 123 4567", "search"))["number"] == "+971501234567"
    db.conn.run("UPDATE lookup_quota SET day = day - 1")                          # start the day afresh

    for left in range(4, -1, -1):
        assert (await service.lookup(arjun, PLUMBER, "search"))["quota"]["left"] == left
    with pytest.raises(QuotaExceeded):
        await service.lookup(arjun, PLUMBER, "search")
    assert (await service.lookup(arjun, PLUMBER, "call"))["quota"]["left"] == 9   # separate quota

    db.conn.run("UPDATE lookup_quota SET day = day - 1")                          # a new day
    assert (await service.lookup(arjun, PLUMBER, "search"))["quota"]["left"] == 4


# ---------------------------------------------------------------- opt-out

async def test_anyone_can_take_their_own_number_out_of_found_with(people, service, db):
    """The plumber never installed the app. He verifies his number once and is gone for everybody."""
    arjun, _, sync = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, CLINIC])
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER, CLINIC])
    priya, _, _ = await people.add(PRIYA, "Priya Sharma", call_log=[PLUMBER])    # only ever called him
    ref = sync["refs"][PLUMBER_E164]
    plumber = People.ident(PLUMBER_E164)
    stored = f"SELECT count(*) AS n FROM user_numbers WHERE number_hmac = decode('{_hex(service, PLUMBER_E164)}', 'hex')"
    assert one(db, stored)["n"] == 3

    assert await service.opt_out_status(plumber) == {"opted_out": False, "has_account": False}
    assert await service.opt_out(plumber) == {"opted_out": True, "account_deleted": False}
    assert await service.opt_out(plumber) == {"opted_out": True, "account_deleted": False}   # twice is fine
    assert one(db, stored)["n"] == 0                                         # every copy, call logs too

    cards = await service.cards(arjun, None, None)
    assert [c["ref"] for c in cards["cards"]] == [sync["refs"]["+919986031412"]]   # only the clinic is left
    assert (await service.cards(priya, None, None))["cards"] == []
    found = await service.lookup(ravi, PLUMBER, "search")
    assert found["total"] == 0 and found["known"] == [] and found["others"] == []
    assert (await service.holders(ravi, found["ref"], None, None))["holders"] == []
    assert (await service.lookup(arjun, PLUMBER, "call"))["total"] == 0
    with pytest.raises(NotFound):
        await service.holders(arjun, ref, None, None)

    resync = await service.sync_numbers(arjun, [PLUMBER, CLINIC], [])         # the next sync can't bring it back
    assert PLUMBER_E164 not in resync["refs"]
    assert resync["stats"] == {"numbers": 1, "added": 0, "removed": 0, "skipped": 1, "deferred": 0}
    again = await service.sync_numbers(priya, [], [PLUMBER])                  # nor a call log
    assert again["stats"] == {"numbers": 0, "added": 0, "removed": 0, "skipped": 1, "deferred": 0}
    assert one(db, stored)["n"] == 0

    assert await service.opt_in(plumber) == {"opted_out": False}              # he can change his mind
    await service.sync_numbers(arjun, [PLUMBER, CLINIC], [])
    await service.sync_numbers(ravi, [PLUMBER, CLINIC], [])
    assert (await service.cards(arjun, None, None))["total_cards"] == 2


def _hex(service, e164):
    return service.hasher.digest(e164).hex()


async def test_taking_out_a_members_number_deletes_the_account_after_a_warning(people, service, identity):
    arjun, arjun_ident, _ = await people.add(ARJUN, "Arjun Rao", contacts=[RAVI])
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar", contacts=[ARJUN])
    await people.add(PRIYA, "Priya Sharma", contacts=[ARJUN])
    assert (await service.lookup(ravi, ARJUN, "search"))["total"] == 1
    assert (await service.opt_out_status(arjun_ident))["has_account"] is True
    with pytest.raises(AccountExists):
        await service.opt_out(arjun_ident)                                   # the page must warn first
    assert await service.opt_out(arjun_ident, delete_account=True) == {"opted_out": True, "account_deleted": True}
    with pytest.raises(NotRegistered):
        await service.current_user(arjun_ident)
    assert identity.deleted == [arjun["auth_uid"]]
    assert (await service.lookup(ravi, ARJUN, "search"))["total"] == 0


# ---------------------------------------------------------------- accounts

async def test_registering_twice_changes_nothing(people, service):
    arjun, ident, _ = await people.add(ARJUN, "Arjun Rao", sync=False)
    again = await service.register(ident, "Somebody Else")
    assert again["id"] == arjun["id"] and again["display_name"] == "Arjun Rao"


async def test_names_must_look_like_names(people, service):
    for bad in ["A", "SBI Bank KYC", "Customer Care", "Police Inspector Rao", "Arjun 9845", "Arjun 😀",
                "s.b.i", "www.loans.in", "cheaploans.com", "Found With Team", "x" * 41, "पुलिस अधिकारी"]:
        with pytest.raises(NameNotAllowed):
            await service.register(People.ident(ARJUN), bad)
    fine_names = ["Arjun Rao", "D'Souza", "Bankim Chandra", "Dr. Kavitha S.", "K.S.Rao", "S.Kumar",
                  "ಅರ್ಜುನ್ ರಾವ್", "अर्जुन राव", "Anne-Marie"]
    for i, fine in enumerate(fine_names):
        ident = People.ident(f"+91980000{i:04d}")
        assert (await service.register(ident, f"  {fine} "))["display_name"] == fine


async def test_name_changes_are_spaced_out(people, service, db):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", sync=False)
    arjun = await service.rename(arjun, "Arjun Rao")                          # no change, no clock
    arjun = await service.rename(arjun, "Arjun R Rao")                        # the first change is free
    assert arjun["display_name"] == "Arjun R Rao"
    with pytest.raises(NameChangeTooSoon) as err:
        await service.rename(arjun, "Someone Else")
    assert err.value.details == {"days_left": 14}
    with pytest.raises(NameNotAllowed):
        await service.rename(arjun, "Bank Manager")
    db.conn.run("UPDATE users SET name_changed_at = now() - interval '15 days'")
    assert (await service.rename(arjun, "Arjun Rao"))["display_name"] == "Arjun Rao"


async def test_recycled_number_replaces_the_old_account(people, service):
    old, old_ident, _ = await people.add(ARJUN, "Old Owner", contacts=[PLUMBER], uid="old-uid")
    new_ident = Identity(uid="new-uid", phone=ARJUN, auth_time=time.time() - 5)
    await service.register(new_ident, "New Owner")
    with pytest.raises(NotRegistered):
        await service.current_user(old_ident)
    priya, _, _ = await people.add(PRIYA, "Priya Sharma", contacts=[])
    assert (await service.lookup(priya, PLUMBER, "search"))["total"] == 0  # the old address book is gone


async def test_deleting_an_account_removes_it_everywhere(people, service, identity, db):
    arjun, arjun_ident, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    identity.fail = True
    result = await service.delete_account(ravi)
    assert result == {"deleted": True, "sign_in_account_deleted": False}
    assert (await service.cards(arjun, None, None))["cards"] == []
    pending = db.conn.run("SELECT auth_uid, attempts, done_at FROM auth_deletions")[0]
    assert pending[0]["attempts"] == 1 and pending[0]["done_at"] is None

    identity.fail = False
    assert await retry_sign_in_deletions(db, identity) == (1, 0)
    assert identity.deleted == ["uid-919900148823"]
    assert one(db, "SELECT count(*) AS n FROM user_numbers")["n"] == 1   # only Arjun's row left


async def test_deleting_and_signing_up_again_does_not_reset_limits(db, identity):
    service = service_with(db, identity, new_numbers_burst=10, new_numbers_per_day=24)
    people = People(service)
    await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    arjun, ident, _ = await people.add(ARJUN, "Arjun Rao", contacts=[f"9{n:09d}" for n in range(1, 11)])
    for _ in range(3):
        await service.lookup(arjun, PLUMBER, "search")
    await service.delete_account(arjun)
    assert one(db, "SELECT count(*) AS n FROM users")["n"] == 1

    with pytest.raises(ReauthRequired):                       # the old sign-in can't re-create the account
        await service.register(ident, "Arjun Rao")
    assert one(db, "SELECT count(*) AS n FROM users")["n"] == 1

    fresh = Identity(uid="uid-after-new-otp", phone=ARJUN, auth_time=time.time() + 2)
    arjun = await service.register(fresh, "Arjun Rao")
    assert (await service.profile(arjun, fresh))["quota"]["search"] == {"limit": 5, "left": 2}
    arjun = await service.set_sync(arjun, True, service.settings.consent_version)
    again = await service.sync_numbers(arjun, [f"8{n:09d}" for n in range(1, 11)], [])
    assert again["stats"]["added"] == 0 and again["stats"]["deferred"] == 10
    assert one(db, "SELECT count(*) AS n FROM account_tombstones")["n"] == 0


async def test_signing_in_again_cancels_a_pending_sign_in_deletion(people, service, identity, db):
    """If deleting the sign-in account failed and the person comes back with the same sign-in account,
    the nightly retry must not delete it from under them."""
    arjun, ident, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    identity.fail = True
    await service.delete_account(arjun)
    back = Identity(uid=ident.uid, phone=ARJUN, auth_time=time.time() + 2)
    await service.register(back, "Arjun Rao")
    identity.fail = False
    assert await retry_sign_in_deletions(db, identity) == (0, 0)
    assert identity.deleted == []
    assert (await service.current_user(back))["display_name"] == "Arjun Rao"


async def test_last_seen_is_refreshed_by_use(people, service, db):
    arjun, ident, _ = await people.add(ARJUN, "Arjun Rao", sync=False)
    db.conn.run("UPDATE users SET last_seen_at = now() - interval '40 days'")
    await service.current_user(ident)
    assert one(db, "SELECT now() - last_seen_at < interval '1 minute' AS fresh FROM users")["fresh"] is True


# ---------------------------------------------------------------- reports, blocks, suspension

async def test_reporting_a_name(people, service, db):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    await service.report(arjun, ravi["public_id"], "impersonation", "  Says he is from my bank ")
    row = one(db, "SELECT reporter_id, reported_id, reported_name, reason, note FROM reports")
    assert row == {"reporter_id": arjun["id"], "reported_id": ravi["id"], "reported_name": "Ravi Kumar",
                   "reason": "impersonation", "note": "Says he is from my bank"}
    for missing in [arjun["public_id"], "00000000-0000-4000-8000-000000000000", "not-an-id"]:
        with pytest.raises(NotFound):
            await service.report(arjun, missing, "other", None)
    await service.delete_account(ravi)                                   # the report outlives the account
    assert one(db, "SELECT reported_id, reported_name FROM reports") == {"reported_id": None, "reported_name": "Ravi Kumar"}


async def test_a_test_accounts_reports_go_with_it(people, service, db):
    """The phone tests press Report on the live server; those must not wait among the real complaints."""
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao")
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar")
    arjun = await service.mark_test_run(arjun, True)
    await service.report(arjun, ravi["public_id"], "other", None)
    await service.report(ravi, arjun["public_id"], "offensive", None)
    await service.delete_account(arjun)
    assert one(db, "SELECT reported_name, reason FROM reports") == {"reported_name": "Arjun Rao", "reason": "offensive"}


async def test_reports_are_rate_limited(db, identity):
    service = service_with(db, identity, reports_daily_limit=2)
    people = People(service)
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao")
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar")
    await service.report(arjun, ravi["public_id"], "other", None)
    await service.report(arjun, ravi["public_id"], "other", None)
    with pytest.raises(RateLimited):
        await service.report(arjun, ravi["public_id"], "other", None)


async def test_blocking_hides_two_people_from_each_other(people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER, RAVI])
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER, ARJUN])
    priya, _, _ = await people.add(PRIYA, "Priya Sharma", contacts=[PLUMBER])
    assert (await service.cards(arjun, None, None))["cards"][0]["total"] == 2

    block = await service.block(arjun, ravi["public_id"])
    assert block["name"] == "Ravi Kumar"
    assert await service.block(arjun, ravi["public_id"]) == block            # blocking twice is one block
    mine = (await service.cards(arjun, None, None))["cards"][0]
    assert mine["total"] == 1 and mine["known"] == [] and names(mine["others"]) == ["Priya Sharma"]
    theirs = (await service.cards(ravi, None, None))["cards"][0]              # and Ravi no longer sees Arjun
    assert theirs["total"] == 1 and names(theirs["others"]) == ["Priya Sharma"]
    found = await service.lookup(ravi, PLUMBER, "search")
    assert names(found["known"]) + names(found["others"]) == ["Priya Sharma"]
    assert names((await service.holders(ravi, found["ref"], None, None))["holders"]) == ["Priya Sharma"]
    assert (await service.cards(priya, None, None))["cards"][0]["total"] == 2  # nobody else is affected

    assert await service.blocks(arjun) == [{"id": block["id"], "name": "Ravi Kumar", "ref": to_ref(ravi["phone_hmac"])}]
    with pytest.raises(NotFound):
        await service.unblock(ravi, block["id"])                             # only the blocker can undo it
    await service.unblock(arjun, block["id"])
    assert (await service.cards(arjun, None, None))["cards"][0]["total"] == 2


async def test_a_block_survives_the_other_person_starting_over(people, service):
    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    await service.block(arjun, ravi["public_id"])
    await service.delete_account(ravi)
    assert [(b["id"], b["name"]) for b in await service.blocks(arjun)] == [(1, None)]
    back = Identity(uid="ravi-again", phone=RAVI, auth_time=time.time() + 2)
    ravi = await service.register(back, "Ravi K")
    ravi = await service.set_sync(ravi, True, service.settings.consent_version)
    await service.sync_numbers(ravi, [PLUMBER], [])
    assert (await service.cards(arjun, None, None))["cards"] == []
    assert (await service.cards(ravi, None, None))["cards"] == []


async def test_suspension(people, service, db):
    from foundwith import admin

    arjun, _, _ = await people.add(ARJUN, "Arjun Rao", contacts=[PLUMBER])
    ravi, ravi_ident, _ = await people.add(RAVI, "Ravi Kumar", contacts=[PLUMBER])
    await service.report(arjun, ravi["public_id"], "impersonation", None)
    reports = await admin.list_reports(db)
    assert len(reports) == 1 and reports[0]["user_id"] == ravi["public_id"] and reports[0]["name_now"] == "Ravi Kumar"

    done = await admin.run(db, ["suspend-report", str(reports[0]["report_id"]), "pretending", "to", "be", "a", "bank"])
    assert done == {"suspended_from_report": reports[0]["report_id"], "account_existed": True, "reports_closed": 1}
    assert await admin.list_reports(db) == []
    assert (await service.cards(arjun, None, None))["cards"] == []        # gone from every card at once
    with pytest.raises(AccountSuspended):
        await service.current_user(ravi_ident)
    suspended = await service.current_user(ravi_ident, allow_suspended=True)   # can still see status and delete
    assert (await service.profile(suspended, ravi_ident))["suspended"] is True

    await service.delete_account(suspended)                               # starting over doesn't clear it
    back = Identity(uid="ravi-again", phone=RAVI, auth_time=time.time() + 2)
    again = await service.register(back, "Ravi Kumar")
    assert again["suspended_at"] is not None
    with pytest.raises(AccountSuspended):
        await service.current_user(back)

    await admin.run(db, ["unsuspend", again["public_id"]])
    assert (await service.current_user(back))["suspended_at"] is None
    with pytest.raises(admin.AdminError):
        await admin.run(db, ["suspend", "not-an-id", "x"])
    with pytest.raises(admin.AdminError):
        await admin.run(db, ["frobnicate"])


async def test_suspending_from_a_report_after_the_account_was_deleted(people, service, db):
    from foundwith import admin

    arjun, _, _ = await people.add(ARJUN, "Arjun Rao")
    ravi, _, _ = await people.add(RAVI, "Ravi Kumar")
    await service.report(arjun, ravi["public_id"], "harassment", None)
    await service.delete_account(ravi)
    report_id = one(db, "SELECT id FROM reports")["id"]
    done = await admin.suspend_from_report(db, report_id, "harassment")
    assert done["account_existed"] is False and done["reports_closed"] == 1
    back = Identity(uid="ravi-again", phone=RAVI, auth_time=time.time() + 2)
    assert (await service.register(back, "Ravi Kumar"))["suspended_at"] is not None
