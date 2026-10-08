def decode_varints(b):
    out, i, n = [], 0, len(b)
    while i < n:
        v = 0
        shift = 0
        while True:
            x = b[i]
            i += 1
            v |= (x & 0x7F) << shift
            if not (x & 0x80):
                break
            shift += 7
        out.append(v)
    return out


def parse(data):
    fields, pos, n = [], 0, len(data)
    while pos < n:
        v = 0
        shift = 0
        while True:
            x = data[pos]
            pos += 1
            v |= (x & 0x7F) << shift
            if not (x & 0x80):
                break
            shift += 7
        wire = v & 0x07
        num = v >> 3
        f = {"num": num, "wire": wire}
        if wire == 0:
            vv = 0
            shift = 0
            while True:
                x = data[pos]
                pos += 1
                vv |= (x & 0x7F) << shift
                if not (x & 0x80):
                    break
                shift += 7
            f["vint"] = vv
        elif wire == 2:
            ln = 0
            shift = 0
            while True:
                x = data[pos]
                pos += 1
                ln |= (x & 0x7F) << shift
                if not (x & 0x80):
                    break
                shift += 7
            f["bytes"] = data[pos:pos + ln]
            pos += ln
        elif wire == 5:
            f["fixed"] = int.from_bytes(data[pos:pos + 4], "little")
            pos += 4
        elif wire == 1:
            f["fixed"] = int.from_bytes(data[pos:pos + 8], "little")
            pos += 8
        else:
            raise SystemExit("unsupported wire %d" % wire)
        fields.append(f)
    return fields
