#!/usr/bin/env python3
"""Patch window title in Main$2 + SwingUserInterface:
'Minecraft Launcher' literal -> 'Minecraft Launcher 1.6.44 (mc4129)',
and NOP-out the following getVersionName()+append sequence (6 bytes)."""
import zipfile, struct, os

JAR = "/home/user/work54/PatchedLauncher.jar"
FULL = "Minecraft Launcher 1.6.44 (mc4129)"
CLASSES = [
    "net/minecraft/launcher/Main$2.class",
    "net/minecraft/launcher/SwingUserInterface.class",
]

def u2(b, o): return struct.unpack(">H", b[o:o+2])[0]
def u4(b, o): return struct.unpack(">I", b[o:o+4])[0]
def p2(v): return struct.pack(">H", v)

def parse_cp(data):
    cp_count = u2(data, 8)
    pos = 10; idx = 1; entries = {}; spans = {}
    while idx < cp_count:
        start = pos
        tag = data[pos]; pos += 1
        if tag == 1:
            ln = u2(data, pos); pos += 2
            entries[idx] = (1, data[pos:pos+ln].decode("utf-8", "replace")); pos += ln
        elif tag in (7, 8, 16, 19, 20):
            entries[idx] = (tag, u2(data, pos)); pos += 2
        elif tag in (9, 10, 11, 12, 17, 18):
            entries[idx] = (tag, (u2(data, pos), u2(data, pos+2))); pos += 4
        elif tag in (3, 4):
            entries[idx] = (tag, None); pos += 4
        elif tag in (5, 6):
            entries[idx] = (tag, None); pos += 8; spans[idx] = (start, pos); idx += 2; continue
        elif tag == 15:
            entries[idx] = (tag, None); pos += 3
        else:
            raise Exception(f"tag {tag} at {idx}")
        spans[idx] = (start, pos)
        idx += 1
    return cp_count, entries, spans, pos

def code_spans(data, entries, cp_end):
    utf8 = {i: v[1] for i, v in entries.items() if v[0] == 1}
    pos = cp_end + 6
    ic = u2(data, pos); pos += 2 + 2*ic
    def skip(pos):
        cnt = u2(data, pos); pos += 2; out = []
        for _ in range(cnt):
            name_idx = u2(data, pos+2)
            ac = u2(data, pos+6); p = pos + 8
            for _ in range(ac):
                an = u2(data, p); al = u4(data, p+2)
                if utf8.get(an) == "Code":
                    body = p + 6
                    clen = u4(data, body+4)
                    out.append((utf8.get(name_idx), body+8, clen))
                p += 6 + al
            pos = p
        return pos, out
    pos, _ = skip(pos)
    _, methods = skip(pos)
    return methods

z = zipfile.ZipFile(JAR)
for cls in CLASSES:
    data = bytearray(z.read(cls))
    cp_count, entries, spans, cp_end = parse_cp(bytes(data))
    utf8 = {i: v[1] for i, v in entries.items() if v[0] == 1}
    def class_name(ci):
        e = entries.get(ci)
        return utf8.get(e[1]) if e and e[0] == 7 else None
    def find_ref(tag, cname, mname, desc):
        for i, (t, v) in entries.items():
            if t != tag: continue
            cn = class_name(v[0])
            nt = entries.get(v[1])
            if cn == cname and nt and nt[0] == 12 and utf8.get(nt[1][0]) == mname and utf8.get(nt[1][1]) == desc:
                return i
        return None
    ver_ref = find_ref(10, "net/minecraft/launcher/LauncherConstants", "getVersionName", "()Ljava/lang/String;")
    app_ref = find_ref(10, "java/lang/StringBuilder", "append", "(Ljava/lang/String;)Ljava/lang/StringBuilder;")
    title_strs = {}   # string idx -> utf8 idx
    title_utf8 = set()
    for i, (t, v) in entries.items():
        if t == 8 and utf8.get(v, "").startswith("Minecraft Launcher"):
            title_strs[i] = v; title_utf8.add(v)
    print(cls, "| getVersionName ref:", ver_ref, "| append ref:", app_ref, "| title strings:", title_strs)
    assert ver_ref and app_ref and title_strs
    pat = b"\xb8" + p2(ver_ref) + b"\xb6" + p2(app_ref)
    matches = []
    for (mname, cstart, clen) in code_spans(bytes(data), entries, cp_end):
        code = bytes(data[cstart:cstart+clen])
        at = 0
        while True:
            j = code.find(pat, at)
            if j < 0: break
            # sanity: a title ldc within previous 16 bytes
            ok = False
            for sidx in title_strs:
                if sidx < 256 and bytes([0x12, sidx]) in code[max(0, j-16):j]: ok = True
                if bytes([0x13]) + p2(sidx) in code[max(0, j-16):j]: ok = True
            print(f"   site in {mname} at code#{j} title_ldc_near={ok}")
            assert ok
            matches.append(cstart + j)
            at = j + 1
    print("   total sites:", len(matches))
    assert matches
    for posn in matches:
        data[posn:posn+6] = b"\x00" * 6
    # splice title utf8 entries (descending offsets)
    newutf8 = FULL.encode("utf-8")
    for uidx in sorted(title_utf8, key=lambda i: spans[i][0], reverse=True):
        st, en = spans[uidx]
        data[st:en] = b"\x01" + p2(len(newutf8)) + newutf8
        print(f"   utf8 #{uidx} -> {FULL!r}")
    outdir = "/home/user/work54/patched-classes/" + os.path.dirname(cls) + "/"
    os.makedirs(outdir, exist_ok=True)
    open(outdir + os.path.basename(cls), "wb").write(bytes(data))
    print("   written patched class:", len(data), "bytes (was", len(z.read(cls)), ")")
print("done")
