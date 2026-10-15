# -*- coding: utf-8 -*-
"""段位徽章重制：源=官方 270×270 大卡图，按档位归一化留白，输出 144×144 写回 rank_badge_*.png。

为什么这么做（2026-10-15）：
  · 官方小徽章只有 54×54，36dp 显示在 440dpi 上需要 ≈99px ⇒ 放大 1.83 倍 ⇒ 模糊（用户反馈）。
  · 同图案的大卡图 270×270 ⇒ 降采样即清晰。
  · 但两套素材的**留白不同**（填充率差 −16%…+11%）⇒ 直接换图会改变视觉大小。
    故按「对齐原小徽章的有效填充率」归一化，保证换图后观感尺寸不变。
"""
import glob
import os

from PIL import Image
import numpy as np

SRC = r"D:\Agent\session\rank-capture-20261009\段位图标_原始资源\七档徽章"
DST = r"D:\AndroidStudioProjects\Arco\app\src\main\res\drawable-nodpi"
OUT_SIZE = 144  # 覆盖 36dp × 4x 密度；36dp@2.75x 需 99px ⇒ 仍为降采样

TIERS = [
    ("0", "初程", "rookie"),
    ("1", "新星", "nova"),
    ("2", "中坚", "backbone"),
    ("3", "菁英", "elite"),
    ("4", "宗师", "grandmaster"),
    ("5", "巨匠", "master"),
    ("6", "传奇", "legend"),
]


def bbox_and_fill(im: Image.Image):
    alpha = np.array(im)[:, :, 3]
    ys, xs = np.where(alpha > 8)
    x0, x1, y0, y1 = xs.min(), xs.max() + 1, ys.min(), ys.max() + 1
    fill = ((x1 - x0) * (y1 - y0)) / (im.size[0] * im.size[1])
    return (x0, y0, x1, y1), fill


def main():
    for k, cn, key in TIERS:
        small_path = [p for p in glob.glob(os.path.join(SRC, f"{k}_{cn}_*.png")) if "大卡图" not in p][0]
        card_path = [p for p in glob.glob(os.path.join(SRC, f"{k}_{cn}_*.png")) if "大卡图" in p][0]

        small = Image.open(small_path).convert("RGBA")
        card = Image.open(card_path).convert("RGBA")

        _, fill_small = bbox_and_fill(small)
        (x0, y0, x1, y1), _ = bbox_and_fill(card)
        crop = card.crop((x0, y0, x1, y1))

        bw, bh = crop.size
        scale = (fill_small * OUT_SIZE * OUT_SIZE / (bw * bh)) ** 0.5
        nw, nh = max(1, round(bw * scale)), max(1, round(bh * scale))
        art = crop.resize((nw, nh), Image.LANCZOS)

        canvas = Image.new("RGBA", (OUT_SIZE, OUT_SIZE), (0, 0, 0, 0))
        canvas.paste(art, ((OUT_SIZE - nw) // 2, (OUT_SIZE - nh) // 2), art)

        out = os.path.join(DST, f"rank_badge_{key}.png")
        canvas.save(out)
        _, fill_new = bbox_and_fill(canvas)
        print(f"{cn:4s} -> rank_badge_{key:12s} {nw}x{nh} 填充率 {fill_small:.3f} -> {fill_new:.3f}  {os.path.getsize(out)//1024}KB")


if __name__ == "__main__":
    main()
