# -*- coding: utf-8 -*-
"""模拟真机渲染对比：旧 54px 徽章 vs 新 144px 徽章，都缩放到 36dp@2.75x ≈ 99px 显示。"""
import glob
import os

from PIL import Image

NEW = r"D:\AndroidStudioProjects\Arco\app\src\main\res\drawable-nodpi"
OLD = r"D:\AndroidStudioProjects\Arco\.agent_work\db_fix\badge_old"
OUT = r"D:\AndroidStudioProjects\Arco\.agent_work\promo_shots\badge_fix_compare.png"
KEYS = ["rookie", "nova", "backbone", "elite", "grandmaster", "master", "legend"]
TARGET = 99  # 36dp @ 2.75x

canvas = Image.new("RGB", (7 * 130 + 20, 2 * 130 + 40), (18, 18, 22))
for i, k in enumerate(KEYS):
    old = Image.open(os.path.join(OLD, f"rank_badge_{k}.png")).convert("RGBA").resize((TARGET, TARGET), Image.BILINEAR)
    new = Image.open(os.path.join(NEW, f"rank_badge_{k}.png")).convert("RGBA").resize((TARGET, TARGET), Image.LANCZOS)
    canvas.paste(old, (20 + i * 130, 15), old)
    canvas.paste(new, (20 + i * 130, 150), new)
canvas.save(OUT)
print("saved", OUT, "| 上行=旧54px放大  下行=新144px缩小")
