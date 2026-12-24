"""Stand by plants that grow and pick each when it is ripe, till there is enough."""
from gtnh import Failed


async def run(body, at, ripe, want, count, store=None, every=5):
    places, got, gained = [list(p) for p in at], 0, {}
    kinds = {k.strip().partition("@")[0] for k in ripe.split("|")}
    while got < count and places:
        for p in list(places):
            await body.come_to(p)
            if (await body.block(p)).get("id") not in kinds:
                places.remove(p)  # (Gone: eaten, trodden, or picked for good.)
                continue
            a = await body.attempt("gather", what=ripe, want=want, count=count - got, near=p, radius=2)
            got += a.get("got", 0)
            for k, n in a.get("gained", {}).items():
                gained[k] = gained.get(k, 0) + n
            body.got(got=got, gained=gained)
            if got >= count:
                break
            if a.get("ok") is False and a["kind"] not in ("unseen", "unreachable"):
                raise Failed(a["error"], a["kind"], answer=a)
        else:
            if places:
                await body.sleep(every, f"{ripe} to ripen")
    if store and gained:
        await body.stow(store, gained)
    if got < count:
        raise Failed("the plants are gone", "unseen")
    return {"got": got}
