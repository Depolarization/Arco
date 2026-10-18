import re, sys

FILES = [r".agent_work\ladder-v2.sql", r".agent_work\ladder-init.sql"]

for f in FILES:
    src = open(f, encoding="utf-8").read()
    lines = src.split("\n")
    print("=" * 60)
    print(f, "lines:", len(lines))

    # strip line comments and string literals for structural checks
    stripped = []
    in_block = False
    for i, ln in enumerate(lines, 1):
        s = ln
        out = []
        j = 0
        while j < len(s):
            if not in_block and s.startswith("--", j):
                break
            if not in_block and s[j] == "'":
                # single-quoted literal
                out.append(" ")
                j += 1
                while j < len(s):
                    if s[j] == "'":
                        if j + 1 < len(s) and s[j + 1] == "'":
                            j += 2
                            continue
                        j += 1
                        break
                    j += 1
                continue
            if s.startswith("/*", j):
                in_block = True
                j += 2
                continue
            if in_block and s.startswith("*/", j):
                in_block = False
                j += 2
                continue
            out.append(s[j] if not in_block else " ")
            j += 1
        stripped.append("".join(out))

    code = "\n".join(stripped)

    # dollar-quote tags
    tags = re.findall(r"\$[A-Za-z_]*\$", code)
    pairs = {}
    for t in tags:
        pairs[t] = pairs.get(t, 0) + 1
    print("dollar tags:", {k: v for k, v in pairs.items()})

    bal = {"(": 0, "[": 0}
    for ch in code:
        if ch == "(":
            bal["("] += 1
        elif ch == ")":
            bal["("] -= 1
        elif ch == "[":
            bal["["] += 1
        elif ch == "]":
            bal["["] -= 1
        if bal["("] < 0 or bal["["] < 0:
            break
    print("paren balance:", bal)

    # statement terminator check on non-comment lines
    bad = []
    for i, s in enumerate(stripped, 1):
        t = s.strip()
        if not t:
            continue
        if t.endswith(";") or t.endswith("$$;") or t.endswith("$t$;") or t.endswith("$mig$;") \
           or t.endswith("$init$;") or t.endswith("$verify$;") or t.endswith("END;"):
            continue
        bad.append((i, lines[i - 1].strip()[:90]))
    print("lines without ';' terminator (review manually, continuation lines expected):", len(bad))
    for b in bad[:200]:
        print("   ", b)

    # bare visible predicate check (non-comment code only)
    viol = []
    for i, s in enumerate(stripped, 1):
        for m in re.finditer(r"visible", s):
            seg = s[m.start():m.start() + 30]
            if not re.match(r"visible\s*(=|<>|!=|>|<)\s*1\b", seg) \
               and not re.match(r"visible\s*\)?\s*(=|IN|,)", seg) \
               and not re.match(r"visible\)?\s*$", seg) \
               and not re.match(r"visible\s*,", seg) \
               and not re.match(r"visible\)\s*\(", seg) \
               and not re.match(r"visible\s*=\s*\$", seg):
                viol.append((i, lines[i - 1].strip()[:110]))
                break
    print("possible bare-visible usages (review):", len(viol))
    for v in viol:
        print("   ", v)
