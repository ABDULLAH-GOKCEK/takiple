import spaces
import asyncio
import os
import shutil
import socket
import subprocess
import threading
import time
from pathlib import Path

import gradio as gr
import httpx
import uvicorn
import websockets
from fastapi import FastAPI, Request, Response, WebSocket, WebSocketDisconnect

ROOT = Path(__file__).resolve().parent
NODE_HOST = "127.0.0.1"
NODE_PORT = 8765
PUBLIC_PORT = int(os.environ.get("PORT", "7860"))
GRADIO_PORT = 7861


@spaces.GPU
def zero_gpu_probe(status_note: str = "EvlatGuvende") -> str:
    """ZeroGPU baslangic denetimi icin modul seviyesinde @spaces.GPU isleyicisi."""
    return f"Aktif: {status_note}"


with gr.Blocks(title="EvlatGüvende Sunucu") as demo:
    gr.Markdown("# EvlatGüvende WebSocket & OTA Sunucusu")
    inp = gr.Textbox(value="EvlatGuvende", label="Durum")
    out = gr.Textbox(label="Sonuç")
    btn = gr.Button("Kontrol Et")
    btn.click(fn=zero_gpu_probe, inputs=inp, outputs=out)


def resolve_server_entry() -> Path:
    candidates = [
        ROOT / "server" / "server.js",
        ROOT / "server_deploy" / "server.js",
        ROOT / "server.js",
    ]
    for p in candidates:
        if p.exists():
            return p
    return candidates[0]


def start_node_server() -> None:
    env = os.environ.copy()
    env["PORT"] = str(NODE_PORT)
    env["HOST"] = NODE_HOST
    while True:
        server_path = resolve_server_entry()
        if not shutil.which("node"):
            print("[HF-BRIDGE] HATA: 'node' executable bulunamadi.", flush=True)
            time.sleep(5)
            continue
        if not server_path.exists():
            print(f"[HF-BRIDGE] HATA: Sunucu dosyasi bulunamadi: {server_path}", flush=True)
            time.sleep(5)
            continue
        print(f"[HF-BRIDGE] Starting Node server from {server_path} on {NODE_HOST}:{NODE_PORT}", flush=True)
        proc = subprocess.run(["node", str(server_path)], cwd=str(server_path.parent), env=env)
        print(f"[HF-BRIDGE] Node exited with code {proc.returncode}, restarting in 2s...", flush=True)
        time.sleep(2)


def wait_for_node(timeout_s: float = 10.0) -> None:
    deadline = time.time() + timeout_s
    while time.time() < deadline:
        try:
            with socket.create_connection((NODE_HOST, NODE_PORT), timeout=0.5):
                return
        except OSError:
            time.sleep(0.2)


proxy_app = FastAPI()
http_client = httpx.AsyncClient(base_url=f"http://{NODE_HOST}:{NODE_PORT}", timeout=60.0)


@proxy_app.websocket("/{ws_path:path}")
@proxy_app.websocket("/")
async def websocket_proxy(websocket: WebSocket, ws_path: str = "") -> None:
    await websocket.accept()
    query = websocket.url.query
    target_path = f"/{ws_path}" if ws_path else "/"
    target_url = f"ws://{NODE_HOST}:{NODE_PORT}{target_path}" + (f"?{query}" if query else "")
    try:
        async with websockets.connect(target_url, max_size=None, ping_interval=None) as backend_ws:
            async def client_to_backend() -> None:
                while True:
                    msg = await websocket.receive()
                    mtype = msg.get("type")
                    if mtype == "websocket.disconnect":
                        break
                    if msg.get("text") is not None:
                        await backend_ws.send(msg["text"])
                    elif msg.get("bytes") is not None:
                        await backend_ws.send(msg["bytes"])

            async def backend_to_client() -> None:
                async for data in backend_ws:
                    if isinstance(data, (bytes, bytearray)):
                        await websocket.send_bytes(bytes(data))
                    else:
                        await websocket.send_text(str(data))

            t1 = asyncio.create_task(client_to_backend())
            t2 = asyncio.create_task(backend_to_client())
            _, pending = await asyncio.wait({t1, t2}, return_when=asyncio.FIRST_COMPLETED)
            for t in pending:
                t.cancel()
    except WebSocketDisconnect:
        pass
    except Exception as exc:
        print(f"[HF-BRIDGE] WS proxy error: {exc}", flush=True)
    finally:
        try:
            await websocket.close()
        except Exception:
            pass


@proxy_app.api_route("/", methods=["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD"])
@proxy_app.api_route("/{full_path:path}", methods=["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD"])
async def http_proxy(request: Request, full_path: str = "") -> Response:
    target = f"/{full_path}"
    if request.url.query:
        target = f"{target}?{request.url.query}"
    headers = {
        k: v
        for k, v in request.headers.items()
        if k.lower() not in {"host", "content-length", "connection"}
    }
    body = await request.body()
    clean_path = full_path.strip("/")
    if clean_path in {"api/shopier/webhook", "webhook/shopier"}:
        ct_in = request.headers.get("content-type", "")
        ua_in = request.headers.get("user-agent", "")
        print(
            f"[HF-BRIDGE-SHOPIER] {request.method} /{clean_path} q={request.url.query!r} "
            f"ct={ct_in!r} ua={ua_in!r} body={body[:1500]!r}",
            flush=True,
        )
    try:
        upstream = await http_client.request(
            method=request.method,
            url=target,
            headers=headers,
            content=body,
        )
        raw_ct = upstream.headers.get("content-type") or "application/octet-stream"
        resp_headers = {
            k: v
            for k, v in upstream.headers.items()
            if k.lower() not in {"content-encoding", "transfer-encoding", "content-length", "content-type", "connection"}
        }
        if clean_path in {"api/shopier/webhook", "webhook/shopier"} and (
            "text/plain" in raw_ct.lower() or upstream.content.strip() == b"success"
        ):
            return Response(
                content=upstream.content,
                status_code=upstream.status_code,
                headers=resp_headers,
                media_type="text/plain",
            )
        return Response(
            content=upstream.content,
            status_code=upstream.status_code,
            headers=resp_headers,
            media_type=raw_ct,
        )
    except Exception as exc:
        return Response(content=f"Upstream unavailable: {exc}", status_code=503)


if __name__ == "__main__":
    threading.Thread(target=start_node_server, daemon=True).start()
    wait_for_node(10.0)
    demo.launch(server_name="127.0.0.1", server_port=GRADIO_PORT, prevent_thread_lock=True, quiet=True)
    uvicorn.run(proxy_app, host="0.0.0.0", port=PUBLIC_PORT, ws="websockets")
