# -*- coding: utf-8 -*-
"""并列对比：官方小徽章(54px) vs 官方大卡图(270px)，判断是否为同一构图。"""
import glob
import os

from PIL import Image

BASE = r"D:\Agent\session\rank-capture-20261009\段位图标_原始资源\七档徽章"
OUT = r"D:\AndroidStudioProjects\Arco\.agent_work\promo_shots\badge_compare2.png"


def find(kind: str, cn: str) -> str:
    hits = sorted(glob.glob(os.path.join(BASE, f"{kind}_{cn}_*.png")))
    return hits[0]


def main():
    canvas = Image.new("RGB", (880, 300), (26, 26, 30))
    x = 20
    for k, cn in [("6", "传奇"), ("2", "中坚")]:
        small = Image.open(find(k, cn)).convert("RGBA").resize((200, 200), Image.LANCZOS)
        big = Image.open(find(k, cn.replace(cn, cn) + "")).convert("RGBA") if False else None
        # 大卡图：文件名里含「大卡图」
        card_path = [p for p in glob.glob(os.path.join(BASE, f"{k}_{cn}_*.png")) if "大卡图" in p][0]
        card = Image.open(card_path).convert("RGBA").resize((200, 200), Image.LANCZOS)
        canvas.paste(small, (x, 50), small)
        canvas.paste(card, (x + 220, 50), card)
        x += 440
    canvas.save(OUT)
    print("saved", OUT, "| 每对：左=小徽章54px 右=大卡图270px")


if __name__ == "__main__":
    main()
