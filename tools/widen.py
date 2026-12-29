"""Rewrites a resource table's newer, tighter layouts (16-bit offsets, compact and sparse entries) in the plain old one, which
Ubuntu's aapt can read. Used on Android's own table, and only to compile against: python3 widen.py in.arsc out.arsc"""
import struct, sys

NONE = 0xffffffff
def chunk(b, at): return struct.unpack_from('<HHI', b, at)

def entry(b, at):
    first, flags = struct.unpack_from('<HH', b, at)
    if flags & 8:  # compact: the key where the size was, and the value right after
        data, = struct.unpack_from('<I', b, at + 4)
        return struct.pack('<HHIHBBI', 8, flags & 0xff & ~8, first, 8, 0, flags >> 8, data)
    if flags & 1: return b[at:at + first + struct.unpack_from('<I', b, at + 12)[0] * 12]
    return b[at:at + 16]

def types(b, at, counts):
    _, head, size = chunk(b, at); n, start = struct.unpack_from('<II', b, at + 12); flags = b[at + 9]
    if flags & 1:
        off = [NONE] * counts[b[at + 8]]
        for i in range(n): k, o = struct.unpack_from('<HH', b, at + head + i * 4); off[k] = o * 4
    elif flags & 2: off = [NONE if s == 0xffff else s * 4 for s in struct.unpack_from('<%dH' % n, b, at + head)]
    else: off = list(struct.unpack_from('<%dI' % n, b, at + head))
    body = bytearray(); put = {}
    for i, o in enumerate(off):
        if o == NONE: continue
        if o not in put: put[o] = len(body); body += entry(b, at + start + o); body += b'\0' * (-len(body) % 4)
        off[i] = put[o]
    out = bytearray(b[at:at + head]); out[9] &= ~3; out += struct.pack('<%dI' % len(off), *off) + body
    struct.pack_into('<I', out, 4, len(out)); struct.pack_into('<II', out, 12, len(off), head + len(off) * 4)
    return bytes(out)

def package(b, at):
    _, head, size = chunk(b, at); out = bytearray(b[at:at + head]); p = at + head; moved = {}; counts = {}
    while p < at + size:
        k, _, s = chunk(b, p); moved[p - at] = len(out)
        if k == 0x0202: counts[b[p + 8]] = struct.unpack_from('<I', b, p + 12)[0]
        out += types(b, p, counts) if k == 0x0201 else b[p:p + s]; p += s
    for f in (268, 276):  # where the names of types and entries begin
        v, = struct.unpack_from('<I', out, f); struct.pack_into('<I', out, f, moved.get(v, v))
    struct.pack_into('<I', out, 4, len(out)); return bytes(out)

b = open(sys.argv[1], 'rb').read(); _, head, size = chunk(b, 0); out = bytearray(b[:head]); p = head
while p < size:
    k, _, s = chunk(b, p); out += package(b, p) if k == 0x0200 else b[p:p + s]; p += s
struct.pack_into('<I', out, 4, len(out)); open(sys.argv[2], 'wb').write(out)
