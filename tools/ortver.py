"""ortver.py LIB OLD NEW : makes a library ask for another patch release of the same runtime.

ONNX Runtime's Java half on Maven Central is 1.28.0, and sherpa-onnx brings the runtime itself as 1.28.2. The two speak
the same interface, but the phone's linker also compares the version's name and would refuse. Only that name is
changed, and the number the linker makes of it."""
import struct, sys
lib, old, new = sys.argv[1], sys.argv[2].encode(), sys.argv[3].encode(); assert len(old) == len(new)
def elf(s):
    h = 0
    for c in s: h = (h << 4) + c; g = h & 0xf0000000; h = (h ^ (g >> 24)) & ~g & 0xffffffff
    return h
b = bytearray(open(lib, "rb").read()); assert b[:5] == b"\x7fELF\x02"
if new + b"\0" in b and old + b"\0" not in b: print("already", new.decode()); sys.exit()
assert b.count(old + b"\0") == 1, "the name is not there just once"
shoff, = struct.unpack_from("<Q", b, 40); size, count = struct.unpack_from("<HH", b, 58); done = 0
for i in range(count):
    kind, = struct.unpack_from("<I", b, shoff + i * size + 4); off, length = struct.unpack_from("<QQ", b, shoff + i * size + 24)
    if kind == 0x6ffffffe:
        for p in range(off, off + length, 4):
            if struct.unpack_from("<I", b, p)[0] == elf(old): struct.pack_into("<I", b, p, elf(new)); done += 1
assert done == 1, "the number is not there just once"
i = b.index(old + b"\0"); b[i:i + len(new)] = new; open(lib, "wb").write(b); print(lib, old.decode(), "->", new.decode())
