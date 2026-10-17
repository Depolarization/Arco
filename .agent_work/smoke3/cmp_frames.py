import hashlib

hs = []
for i in range(1, 9):
    p = f".task/progress/WT-SMOKE-shots/agent-tick-{i}.bmp"
    hs.append(hashlib.md5(open(p, "rb").read()).hexdigest()[:8])
print("帧序:", hs)
pairs = [(hs[i], hs[i + 1]) for i in range(len(hs) - 1)]
diff_pairs = sum(1 for a, b in pairs if a != b)
verdict = "PASS: UI 帧在动 = 主线程存活（IO 修复生效）" if diff_pairs > 0 else "FAIL: 全部相同（仍冻结或无动画）"
print(f"相邻对差异 {diff_pairs}/{len(pairs)} => {verdict}")
