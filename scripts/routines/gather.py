"""Get a number of something out of the world, going to look for it if need be, and put it in the store."""
from gtnh import Failed


async def run(body, what, count, want=None, near=None, radius=64, scout=0, store=None, y=None):
    got, gained, looked = 0, {}, 0
    if store and not near:
        near = (await body.state())["pos"]
    try:
        while got < count:
            body.say(f"gathering {want or what}: {got} of {count}")
            # (By the half hundred, so that full hands are emptied in time.)
            a = await body.attempt("gather", what=what, count=min(count - got, 48), want=want, near=near, radius=radius, y=y)
            got += a.get("got", 0)
            for k, n in a.get("gained", {}).items():
                gained[k] = gained.get(k, 0) + n
            body.got(got=got, gained=gained)
            if a.get("ok"):
                if store and got < count and await body.free_slots() < 6:
                    await body.stow(store, gained)
                continue
            if a["kind"] == "unseen" and scout and looked < 6:
                looked += 1
                body.say(f"looking for {what}")
                near = (await body.order("explore", what=what, far=scout, y=y))["nearest"][0]["at"]
                continue
            if a["kind"] == "time" and a.get("got"):
                continue
            raise Failed(a["error"], a["kind"], answer=a)
    finally:
        body.say("done gathering")
    if store:
        body.say("putting it in the store")
        await body.stow(store, gained)
    return {"got": got}
