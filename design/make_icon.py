"""產生小工具箱 App 圖示：深色圓角方塊 + 金屬玻璃質感打勾（原創繪製）。"""
import numpy as np
from PIL import Image, ImageFilter

SS = 4  # supersample

def seg_dist(px, py, a, b):
    ax, ay = a; bx, by = b
    vx, vy = bx - ax, by - ay
    t = ((px - ax) * vx + (py - ay) * vy) / (vx * vx + vy * vy)
    t = np.clip(t, 0, 1)
    dx, dy = px - (ax + t * vx), py - (ay + t * vy)
    return np.sqrt(dx * dx + dy * dy)

def check_layer(size, scale=1.0, cx=0.5, cy=0.52):
    """回傳 RGBA 打勾（透明背景）。座標以 0..1 表示。"""
    N = size * SS
    y, x = np.mgrid[0:N, 0:N].astype(np.float32) / N
    # 打勾三個點（相對中心縮放）
    pts = [(0.26, 0.53), (0.42, 0.68), (0.74, 0.33)]
    pts = [(cx + (px - 0.5) * scale, cy + (py - 0.52) * scale) for px, py in pts]
    r = 0.062 * scale
    d1 = seg_dist(x, y, pts[0], pts[1]); d2 = seg_dist(x, y, pts[1], pts[2])
    k = 0.03 * scale  # smooth-min：讓轉角圓滑、沒有折痕
    hk = np.clip(0.5 + 0.5 * (d2 - d1) / k, 0, 1)
    d = d2 * (1 - hk) + d1 * hk - k * hk * (1 - hk)
    inside = d < r
    # 管狀高度場
    u = np.clip(d / r, 0, 1)
    h = np.sqrt(np.clip(1 - u * u, 0, 1))
    # 用高度場梯度算法線
    gy, gx = np.gradient(h * r * N * 0.9)
    nz = np.ones_like(h)
    nx, ny = -gx, -gy
    ln = np.sqrt(nx * nx + ny * ny + nz * nz)
    nx, ny, nz = nx / ln, ny / ln, nz / ln
    # 光源（左上前方）
    L = np.array([-0.45, -0.6, 0.66]); L /= np.linalg.norm(L)
    ndl = np.clip(nx * L[0] + ny * L[1] + nz * L[2], 0, 1)
    V = np.array([0, 0, 1.0])
    Hh = L + V; Hh /= np.linalg.norm(Hh)
    ndh = np.clip(nx * Hh[0] + ny * Hh[1] + nz * Hh[2], 0, 1)
    spec = ndh ** 60 * 1.6
    L2 = np.array([0.5, -0.55, 0.67]); L2 /= np.linalg.norm(L2)
    H2 = L2 + V; H2 /= np.linalg.norm(H2)
    spec = spec + np.clip(nx * H2[0] + ny * H2[1] + nz * H2[2], 0, 1) ** 70 * 1.1
    spec2 = ndh ** 8 * 0.25
    fres = (1 - nz) ** 2.2  # 邊緣反光
    # 環境反射：上亮下暗（鉻金屬感）
    env = 0.5 + 0.5 * (-ny)
    base = np.stack([0.07, 0.075, 0.10])[:, None, None] * np.ones((3, N, N))
    col = base * (0.35 + 0.65 * ndl)
    col = col + np.array([0.55, 0.57, 0.66])[:, None, None] * (fres * (0.35 + 0.65 * env))
    col = col + np.array([0.20, 0.21, 0.26])[:, None, None] * spec2
    col = col + spec
    # 內緣細亮線（玻璃邊）
    edge = np.exp(-((u - 0.93) / 0.035) ** 2) * 0.35
    col = col + edge
    col = np.clip(col, 0, 1)
    a = np.clip((r - d) * N / 1.5, 0, 1)  # 抗鋸齒
    rgba = np.concatenate([col, a[None]], 0).transpose(1, 2, 0)
    img = Image.fromarray((rgba * 255).astype(np.uint8), "RGBA")
    # 柔和陰影
    sh = Image.fromarray((a * 180).astype(np.uint8)).filter(ImageFilter.GaussianBlur(N * 0.02))
    shadow = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    shadow.putalpha(sh)
    out = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    out.alpha_composite(shadow, (0, int(N * 0.018)))
    out.alpha_composite(img)
    return out.resize((size, size), Image.LANCZOS)

def bg_layer(size, shape="full", rim=True):
    N = size * SS
    y, x = np.mgrid[0:N, 0:N].astype(np.float32) / N
    # 深藍黑漸層 + 左上微光
    top = np.array([0.13, 0.135, 0.19]); bot = np.array([0.045, 0.047, 0.07])
    t = np.clip(y * 0.9 + x * 0.1, 0, 1)[None]
    col = top[:, None, None] * (1 - t) + bot[:, None, None] * t
    glow = np.exp(-(((x - 0.3) ** 2 + (y - 0.15) ** 2) / 0.12))[None] * 0.05
    col = np.clip(col + glow, 0, 1)
    if shape == "full":
        a = np.ones((N, N), np.float32); dist_edge = None
    else:
        m = 0.04
        if shape == "round":
            d = np.sqrt((x - 0.5) ** 2 + (y - 0.5) ** 2); sd = d - (0.5 - m)
        else:  # squircle-ish rounded square
            rr = 0.2
            qx = np.abs(x - 0.5) - (0.5 - m - rr); qy = np.abs(y - 0.5) - (0.5 - m - rr)
            sd = np.sqrt(np.maximum(qx, 0) ** 2 + np.maximum(qy, 0) ** 2) + np.minimum(np.maximum(qx, qy), 0) - rr
        a = np.clip(-sd * N / 1.5, 0, 1)
        if rim:
            rimv = np.exp(-((sd + 0.006) / 0.004) ** 2) * (0.35 + 0.45 * (1 - y))
            col = np.clip(col + rimv[None] * np.array([0.75, 0.78, 0.9])[:, None, None], 0, 1)
    rgba = np.concatenate([col, a[None]], 0).transpose(1, 2, 0)
    return Image.fromarray((rgba * 255).astype(np.uint8), "RGBA").resize((size, size), Image.LANCZOS)

def full_icon(size, shape="square", check_scale=1.0):
    bg = bg_layer(size, shape)
    bg.alpha_composite(check_layer(size, check_scale))
    return bg

if __name__ == "__main__":
    import os, sys
    root = sys.argv[1]
    res = os.path.join(root, "app/src/main/res")
    dens = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
    for name, f in dens.items():
        d = os.path.join(res, f"mipmap-{name}"); os.makedirs(d, exist_ok=True)
        s48 = int(48 * f); s108 = int(108 * f)
        full_icon(s48, "square").save(os.path.join(d, "ic_launcher.png"))
        full_icon(s48, "round", 0.92).save(os.path.join(d, "ic_launcher_round.png"))
        # 自適應圖示：前景放在安全區（66/108）內
        check_layer(s108, 0.72).save(os.path.join(d, "ic_launcher_foreground.png"))
        bg_layer(s108, "full").convert("RGB").save(os.path.join(d, "ic_launcher_background.png"))
    full_icon(512, "square").save(os.path.join(root, "design/icon-preview.png"))
    full_icon(512, "round", 0.92).save(os.path.join(root, "design/icon-preview-round.png"))
    print("ok")
