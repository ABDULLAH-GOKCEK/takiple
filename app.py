# -*- coding: utf-8 -*-
"""
EvlatGüvende — Hugging Face Spaces Python başlatıcı köprüsü.

Bu dosya HF Spaces (sdk: gradio, app_port: 7860) ortamında Node.js tabanlı
EvlatGüvende Relay Sunucusunu (server/server.js) PORT=7860 ile çalıştırır.

Çalışma mantığı:
  1. Konteynerde `node` executables'ı arar; yoksa net hata yazdırır.
  2. `PORT=7860` ortam değişkeniyle `node server/server.js` başlatır.
  3. Node süreci herhangi bir nedenle kapanırsa otomatik yeniden başlatır.
"""

import os
import sys
import time
import shutil
import subprocess
from pathlib import Path

# Kök dizin (bu dosyanın bulunduğu yer)
ROOT = Path(__file__).resolve().parent
SERVER_ENTRY = ROOT / "server" / "server.js"
PORT = os.environ.get("PORT", "7860")
RESTART_DELAY_SEC = 3


def node_available() -> bool:
    """Konteynerde node executable'ı var mı?"""
    return shutil.which("node") is not None


def ensure_node() -> bool:
    """
    Node'ı kontrol eder. Yoksa derleme ortamında kurulum denemesi yapar
    (HF Spaces'de genellikle zaten yoktur -> False döner, ana akış hata basar).
    """
    if node_available():
        return True
    print("[HF-BRIDGE] HATA: 'node' executable'ı konteynerde bulunamadı.", file=sys.stderr)
    print(
        "[HF-BRIDGE] Hugging Face Spaces sdk: gradio imajında Node.js varsayılan olarak "
        "kurulu değildir. Lütfen Space SDK'sını 'docker' yapın veya Dockerfile içine "
        "Node.js kurulumu ekleyin.",
        file=sys.stderr,
    )
    return False


def run_node_server() -> int:
    """
    PORT=7860 ile `node server/server.js` sürecini başlatır ve çıkış kodunu döndürür.
    Çevre değişkenlerinden PORT miras alınır (varsayılan 7860).
    """
    env = os.environ.copy()
    env["PORT"] = PORT
    # HF Spaces'te 0.0.0.0 bind yapmak dışarıdan erişimi sağlar.
    env["HOST"] = env.get("HOST", "0.0.0.0")

    print(f"[HF-BRIDGE] Node sunucu başlatılıyor: node server/server.js (PORT={PORT})")
    proc = subprocess.Popen(
        ["node", str(SERVER_ENTRY)],
        cwd=str(ROOT),
        env=env,
        stdout=sys.stdout,
        stderr=sys.stderr,
    )
    return proc.wait()


def main() -> int:
    if not SERVER_ENTRY.exists():
        print(f"[HF-BRIDGE] HATA: Sunucu girişi bulunamadı: {SERVER_ENTRY}", file=sys.stderr)
        return 2

    if not ensure_node():
        return 1

    print(f"[HF-BRIDGE] Başlatıldı. Node süreci kapanırsa {RESTART_DELAY_SEC} sn içinde yeniden başlatılacak.")
    while True:
        exit_code = run_node_server()
        print(
            f"[HF-BRIDGE] Node süreci çıktı (kod={exit_code}). "
            f"{RESTART_DELAY_SEC} sn içinde yeniden başlatılacak...",
            file=sys.stderr,
        )
        time.sleep(RESTART_DELAY_SEC)

    return 0  # Buraya asla ulaşılmaz


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        print("[HF-BRIDGE] Kullanıcı tarafından durduruldu.")
        sys.exit(0)
