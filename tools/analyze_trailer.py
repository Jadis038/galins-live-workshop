# -*- coding: utf-8 -*-
"""解析实况照片尾部的 MP4 与 OLive 私有尾巴。"""
import sys, struct

path = sys.argv[1]
video_off = int(sys.argv[2])       # 视频起点
data = open(path, 'rb').read()
blob = data[video_off:]
print("== 尾部数据 ==")
print("总长:", len(blob), " 头部12B:", blob[:12])
print("ftyp:", blob[4:8], " brand:", blob[8:12])

def boxes(buf, start, end, depth=0, want=None):
    pos = start
    out = []
    while pos + 8 <= end:
        size = struct.unpack(">I", buf[pos:pos+4])[0]
        typ = buf[pos+4:pos+8]
        if size < 8:
            break
        if size > end - pos:
            size = end - pos
        out.append((typ, pos, size, depth))
        if typ in (b'moov', b'trak', b'mdia', b'minf', b'stbl', b'udta', b'edts'):
            out += boxes(buf, pos+8, pos+size, depth+1)
        pos += size
    return out

tree = boxes(blob, 0, len(blob))
print("\n== box 树 ==")
for typ, p, size, d in tree:
    print("  " * d + "%s @%d size=%d" % (typ.decode('latin1'), p, size))

def find(t):
    return [(p, s) for typ, p, s, d in tree if typ == t]

print("\n== mvhd ==")
for p, s in find(b'mvhd'):
    ver = blob[p+8]
    if ver == 0:
        ts, dur = struct.unpack(">II", blob[p+20:p+28])
    else:
        ts, dur = struct.unpack(">IQ", blob[p+28:p+40])
    print("  timescale=%d duration=%d -> %.3f 秒" % (ts, dur, dur/ts if ts else 0))

print("\n== 轨道 ==")
for p, s in find(b'trak'):
    # 找 track 里的 mdia/hdlr 与 stsd
    sub = boxes(blob, p+8, p+s)
    handler = None
    codecs = []
    wh = None
    for typ, q, qs, d in sub:
        if typ == b'mdia':
            deeper = boxes(blob, q+8, q+qs)
            for t2, r, rs, d2 in deeper:
                if t2 == b'hdlr':
                    handler = blob[r+16:r+20]
                if t2 == b'minf':
                    d3 = boxes(blob, r+8, r+rs)
                    for t3, k, ks, d3b in d3:
                        if t3 == b'stbl':
                            d4 = boxes(blob, k+8, k+ks)
                            for t4, m, ms, d4b in d4:
                                if t4 == b'stsd':
                                    # stsd: version/flags(4) + entry_count(4) + entry
                                    esz = struct.unpack(">I", blob[m+16:m+20])[0]
                                    fourcc = blob[m+20:m+24]
                                    codecs.append(fourcc)
                                    if fourcc in (b'avc1', b'hev1', b'hvc1', b'av01', b'mp4v'):
                                        w, h = struct.unpack(">HH", blob[m+56:m+60])
                                        wh = (w, h)
    print("  handler=%s codec=%s 尺寸=%s" % (handler, codecs, wh))

print("\n== mdat 大小 ==")
for p, s in find(b'mdat'):
    print("  mdat @%d size=%d" % (p, s))

print("\n== 视频起点后的私有尾巴（最后 400 字节）==")
print(data[len(data)-400:].decode('utf-8', 'replace'))
