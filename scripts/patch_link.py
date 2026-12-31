#!/usr/bin/env python3
"""Append CP entries + rewrite hyperlinkUpdate Code in LegacySwingBrowser$1.class.
New behaviour: local (127.0.0.1) links load in the same pane via
LocalLinkHelper.open(pane, url); external links keep OperatingSystem.openLink."""
import zipfile, struct, os

JAR = "/home/user/work54/PatchedLauncher.jar"
CLS = "net/minecraft/launcher/ui/tabs/website/LegacySwingBrowser$1.class"

def u2(b, o): return struct.unpack(">H", b[o:o+2])[0]
def u4(b, o): return struct.unpack(">I", b[o:o+4])[0]
def p2(v): return struct.pack(">H", v)
def p4(v): return struct.pack(">I", v)

def parse_cp(data):
    cp_count = u2(data, 8)
    pos = 10; idx = 1; entries = {}; offsets = {}
    while idx < cp_count:
        offsets[idx] = pos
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
            entries[idx] = (tag, None); pos += 8; idx += 1
        elif tag == 15:
            entries[idx] = (tag, None); pos += 3
        else:
            raise Exception(f"tag {tag} at {idx}")
        idx += 1
    return cp_count, entries, offsets, pos  # pos = cp_end

def find_method_code_span(data, entries):
    """Walk fields/methods, return (attr_start, attr_name_idx, attr_len, max_stack, max_locals, code, exc_table_raw, nested_raw) for hyperlinkUpdate."""
    pos = parse_cp(data)[3]
    pos += 6  # access, this, super
    ic = u2(data, pos); pos += 2 + 2 * ic
    def skip_members(pos):
        cnt = u2(data, pos); pos += 2
        spans = []
        for _ in range(cnt):
            start = pos
            name_idx = u2(data, pos + 2); desc_idx = u2(data, pos + 4)
            ac = u2(data, pos + 6); p = pos + 8
            attrs = []
            for _ in range(ac):
                at = p; an = u2(data, p); al = u4(data, p + 2)
                attrs.append((at, an, al)); p += 6 + al
            spans.append((name_idx, desc_idx, attrs))
            pos = p
        return pos, spans
    pos, _fields = skip_members(pos)
    pos, methods = skip_members(pos)
    utf8 = {i: v[1] for i, v in entries.items() if v[0] == 1}
    for (name_idx, desc_idx, attrs) in methods:
        if utf8.get(name_idx) == "hyperlinkUpdate":
            for (at, an, al) in attrs:
                if utf8.get(an) == "Code":
                    body = at + 6
                    max_stack = u2(data, body); max_locals = u2(data, body + 2)
                    code_len = u4(data, body + 4)
                    code_start = body + 8
                    code = bytes(data[code_start:code_start + code_len])
                    exc_pos = code_start + code_len
                    exc_len = u2(data, exc_pos)
                    exc = []
                    q = exc_pos + 2
                    for _ in range(exc_len):
                        exc.append((u2(data, q), u2(data, q+2), u2(data, q+4), u2(data, q+6)))
                        q += 8
                    acount = u2(data, q)
                    nested = bytes(data[q + 2: at + 6 + al])
                    return (at, an, al, max_stack, max_locals, code, exc, acount, nested)
    raise Exception("hyperlinkUpdate/Code not found")

z = zipfile.ZipFile(JAR)
orig = z.read(CLS)
major = u2(orig, 6)
print("class major:", major)
assert major == 50, "expected major 50 (no StackMapTable needed)"

cp_count, entries, offsets, cp_end = parse_cp(orig)
utf8 = {i: v[1] for i, v in entries.items() if v[0] == 1}

# --- locate existing refs ---
def find_ref(tag, cls_name, member_name, desc=None):
    for i, (t, v) in entries.items():
        if t != tag: continue
        cls_idx, nt_idx = v
        ct = entries.get(cls_idx)
        if not ct or ct[0] != 7 or utf8.get(ct[1]) != cls_name: continue
        nt = entries.get(nt_idx)
        if not nt or nt[0] != 12: continue
        nm, ds = utf8.get(nt[1][0]), utf8.get(nt[1][1])
        if nm == member_name and (desc is None or ds == desc):
            return i
    return None

def find_class(name):
    for i, (t, v) in entries.items():
        if t == 7 and utf8.get(v) == name:
            return i
    return None

this0_ref = None
for _i, (_t, _v) in entries.items():
    if _t == 9:
        _nt = entries.get(_v[1])
        if _nt and _nt[0] == 12 and utf8.get(_nt[1][0]) == "this$0":
            this0_ref = _i
            break
geturl_ref = find_ref(10, "javax/swing/event/HyperlinkEvent", "getURL", "()Ljava/net/URL;")
lsb_class = find_class("net/minecraft/launcher/ui/tabs/website/LegacySwingBrowser")
print("this$0 ref:", this0_ref, "| getURL ref:", geturl_ref, "| LSB class:", lsb_class)
assert this0_ref and geturl_ref and lsb_class

# --- append new CP entries ---
new_bytes = bytearray()
next_idx = cp_count
added = {}
def add_entry(raw):
    global next_idx
    idx = next_idx; next_idx += 1
    new_bytes.extend(raw)
    return idx

def utf8_entry(s):
    for i, v in utf8.items():
        if v == s: return i
    b = s.encode("utf-8")
    i = add_entry(b"\x01" + p2(len(b)) + b)
    utf8[i] = s
    return i

def class_entry(name):
    found = find_class(name)
    if found: return found
    return add_entry(b"\x07" + p2(utf8_entry(name)))

def nt_entry(name, desc):
    ni, di = utf8_entry(name), utf8_entry(desc)
    for i, (t, v) in entries.items():
        if t == 12 and v == (ni, di): return i
    for i in added.get("nt", []):
        pass
    return add_entry(b"\x0c" + p2(ni) + p2(di))

def ref_entry(tag, cls_idx, nt_idx):
    for i, (t, v) in entries.items():
        if t == tag and v == (cls_idx, nt_idx): return i
    return add_entry(bytes([tag]) + p2(cls_idx) + p2(nt_idx))

pane_cls = class_entry("javax/swing/JTextPane")
browser_nt = nt_entry("browser", "Ljavax/swing/JTextPane;")
browser_ref = ref_entry(9, lsb_class, browser_nt)
helper_cls = class_entry("net/minecraft/launcher/ui/tabs/website/LocalLinkHelper")
open_nt = nt_entry("open", "(Ljavax/swing/JTextPane;Ljava/net/URL;)V")
helper_ref = ref_entry(10, helper_cls, open_nt)
print("new refs: browser", browser_ref, "helper.open", helper_ref, "| appended bytes:", len(new_bytes))

data = bytearray(orig)
data[cp_end:cp_end] = new_bytes
struct.pack_into(">H", data, 8, next_idx)  # new cp_count = next_idx (since next free index == old count, count = last+1)

# --- rewrite hyperlinkUpdate Code on the shifted bytes ---
cp_count2, entries2, _, _ = parse_cp(bytes(data))
(at, an, al, max_stack, max_locals, code, exc, acount, nested) = find_method_code_span(bytes(data), entries2)
print("orig code len:", len(code), "exc:", exc)
orig_handler_pc = exc[0][2]; catch_type = exc[0][3]
prefix = bytearray(code[:10])           # aload_1, getEventType, getstatic ACTIVATED, if_acmpne
try_seq = (b"\x2a" + b"\xb4" + p2(this0_ref) + b"\xb4" + p2(browser_ref) +
           b"\x2b" + b"\xb6" + p2(geturl_ref) + b"\xb8" + p2(helper_ref))
assert len(try_seq) == 14
handler = code[orig_handler_pc:]
goto_pc = 10 + len(try_seq)
handler_pc = goto_pc + 3
return_pc = handler_pc + len(handler) - 1
new_code = bytearray(prefix)
new_code[8:10] = p2(return_pc - 7)      # fix if_acmpne target
new_code += try_seq
new_code += b"\xa7" + p2(return_pc - goto_pc)
new_code += handler
exc_new = (10, goto_pc, handler_pc, catch_type)
attr_body = (p2(max_stack) + p2(max_locals) + p4(len(new_code)) + bytes(new_code) +
             p2(1) + p2(exc_new[0]) + p2(exc_new[1]) + p2(exc_new[2]) + p2(exc_new[3]) +
             p2(acount) + nested)
new_attr = p2(an) + p4(len(attr_body)) + attr_body
data[at:at + 6 + al] = new_attr
print("new code len:", len(new_code), "exc:", exc_new, "return_pc:", return_pc)

outdir = "/home/user/work54/patched-classes/net/minecraft/launcher/ui/tabs/website/"
os.makedirs(outdir, exist_ok=True)
open(outdir + "LegacySwingBrowser$1.class", "wb").write(bytes(data))
print("patched $1 written:", len(data), "bytes")
