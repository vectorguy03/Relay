# Run on a server with a public address:  python3 relay.py
import asyncio
waiting = {}
async def pipe(r, w):
    try:
        while d := await r.read(65536):
            w.write(d); await w.drain()
    finally:
        w.close()
async def handle(r, w):
    try:
        role, room = (await asyncio.wait_for(r.readline(), 10)).decode().split()
    except Exception:
        return w.close()
    if role == "H":
        old = waiting.pop(room, None)
        if old: old[1].close()
        if len(waiting) < 20: waiting[room] = (r, w)
        else: w.close()
        return
    host = waiting.pop(room, None)
    if not host: return w.close()
    host[1].write(b"+"); w.write(b"+")
    await asyncio.gather(pipe(host[0], w), pipe(r, host[1]), return_exceptions=True)
async def main():
    await (await asyncio.start_server(handle, None, 8765)).serve_forever()
asyncio.run(main())
