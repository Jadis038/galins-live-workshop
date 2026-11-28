# -*- coding: utf-8 -*-
"""拆解一个“OPPO 相册生成的、微信可识别”的实况照片，输出完整结构。"""
import sys, struct

path = sys.argv[1]
data = open(path, 'rb').read()
print("== 基本信息 ==")
print("大小:", len(data))

# 遍历 JPEG 段
pos = 2
segs = []
xmp = None
exif = None
mpf = None
eoi_at = None
while pos + 4 <= len(data):
    if data[pos] != 0xFF:
        print("  [非标记] pos=", pos, "byte=", hex(data[pos]))
        break
    marker = (data[pos] << 8) | data[pos + 1]
    if marker == 0xFFD9:
        eoi_at = pos
        break
    if marker in (0xFFD8,):
        pos += 2
        continue
    seglen = (data[pos + 2] << 8) | data[pos + 3]
    body = data[pos + 4: pos + 2 + seglen]
    segs.append((marker, seglen, pos))
    if marker == 0xFFE1 and body.startswith(b'Exif\x00\x00'):
        exif = body[6:]
    if marker == 0xFFE1 and body.startswith(b'http://ns.adobe.com/xap/1.0/\x00'):
        xmp = body[29:]
    if marker == 0xFFE2 and body.startswith(b'MPF\x00'):
        mpf = body[4:]
    pos += 2 + seglen
    if marker == 0xFFDA:
        while pos + 1 < len(data):
            if data[pos] == 0xFF and data[pos + 1] != 0x00 and not (0xD0 <= data[pos + 1] <= 0xD7):
                break
            pos += 1

print("\n== 段列表 ==")
for m, l, p in segs:
    print("  %04X  len=%-6d @%d" % (m, l, p))
print("EOI @", eoi_at, " 之后剩余字节:", len(data) - (eoi_at + 2) if eoi_at else "无 EOI")

print("\n== XMP ==")
if xmp:
    print(xmp.decode('utf-8', 'replace'))
else:
    print("  (无)")

print("\n== EXIF ==")
if exif:
    print("  TIFF 长度:", len(exif), " 头部:", exif[:8].hex())
    import io
    from PIL import Image
    img = Image.open(io.BytesIO(data))
    ex = img.getexif()
    names = {0x010F:'Make',0x0110:'Model',0x0112:'Orientation',0x011A:'XResolution',0x011B:'YResolution',
             0x0128:'ResolutionUnit',0x0131:'Software',0x0132:'DateTime',0x8769:'ExifIFD',
             0x9000:'ExifVersion',0x9003:'DateTimeOriginal',0x9004:'DateTimeDigitized',
             0x9286:'UserComment',0xA002:'PixelXDimension',0xA003:'PixelYDimension',
             0x8827:'ISO',0x829A:'ExposureTime',0x829D:'FNumber',0x920A:'FocalLength'}
    for k, v in ex.items():
        print("  %-18s %r" % (names.get(k, hex(k)), v))
    sub = ex.get_ifd(0x8769)
    for k, v in sub.items():
        print("  [Exif] %-12s %r" % (names.get(k, hex(k)), v))
else:
    print("  (无)")

print("\n== MPF ==")
if mpf:
    print("  长度:", len(mpf), " MM头:", mpf[:2])
    ifd = struct.unpack(">I", mpf[4:8])[0]
    n = struct.unpack(">H", mpf[ifd:ifd+2])[0]
    for i in range(n):
        e = ifd + 2 + i*12
        tag, typ, cnt = struct.unpack(">HHI", mpf[e:e+8])
        raw = mpf[e+8:e+12]
        print("  tag=0x%04X type=%d count=%d raw=%s" % (tag, typ, cnt, raw.hex()))
        if tag == 0xB002:
            off = struct.unpack(">I", raw)[0]
            print("    MPEntry:", mpf[off:off+16].hex())
else:
    print("  (无)")
