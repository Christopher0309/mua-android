import struct, sys, xxhash
d = open(sys.argv[1], 'rb').read()
magic, ver = struct.unpack_from('<II', d, 0)
print('size', len(d), 'magic', hex(magic), 'version', hex(ver))
at, n = 8, 0
while at + 12 <= len(d):
    h, cw = struct.unpack_from('<QI', d, at)
    count = cw & 0x7FFFFFFF
    end = at + 12 + count * 4
    if end > len(d):
        print('record', n, 'at', at, 'truncated: needs', end, 'have', len(d)); break
    ok = xxhash.xxh3_64_intdigest(d[at+12:end]) == h
    if not ok:
        print('record', n, 'at', at, 'BAD hash, dwords', count); break
    at, n = end, n + 1
print('valid records', n, 'valid bytes', at)
