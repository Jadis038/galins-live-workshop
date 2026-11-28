# -*- coding: utf-8 -*-
"""校验实况照片（MotionPhoto）文件结构：
   JPEG 有效性 / EXIF 的 Oplus_8388608 标记 / XMP 的 GCamera+OpCamera+Container / MPF 段 / 尾部 MP4
"""
import io
import struct
import sys
import xml.etree.ElementTree as ET
from PIL import Image

path = sys.argv[1]
payload_path = sys.argv[2]
mode = sys.argv[3] if len(sys.argv) > 3 else "universal"

data = open(path, 'rb').read()
payload = open(payload_path, 'rb').read()

results = []


def check(name, ok, detail=""):
    results.append(ok)
    print(("  [OK]   " if ok else "  [FAIL] ") + name + (("  (" + detail + ")") if detail else ""))


print("== 文件 ==")
print("大小:", len(data), " 视频载荷:", len(payload), " 模式:", mode)

# 1) JPEG 能否解码
try:
    img = Image.open(io.BytesIO(data))
    img.load()
    print("JPEG 解码成功:", img.size, img.mode)
    check("JPEG 可正常解码", True, "%dx%d" % img.size)
except Exception as e:
    check("JPEG 可正常解码", False, str(e))
    img = None

# 2) 遍历 JPEG 段
segs = []
pos = 2
eoi_at = None
xmp = None
exif_body = None
mpf_body = None
while pos + 4 <= len(data):
    if data[pos] != 0xFF:
        break
    marker = (data[pos] << 8) | data[pos + 1]
    if marker == 0xFFD9:
        eoi_at = pos
        break
    seglen = (data[pos + 2] << 8) | data[pos + 3]
    body = data[pos + 4: pos + 2 + seglen]
    segs.append((marker, seglen))
    if marker == 0xFFE1 and body.startswith(b'Exif\x00\x00'):
        exif_body = body[6:]
    if marker == 0xFFE1 and body.startswith(b'http://ns.adobe.com/xap/1.0/\x00'):
        xmp = body[29:]
    if marker == 0xFFE2 and body.startswith(b'MPF\x00'):
        mpf_body = body[4:]
    pos += 2 + seglen
    if marker == 0xFFDA:
        while pos + 1 < len(data):
            if data[pos] == 0xFF and data[pos + 1] != 0x00 and not (0xD0 <= data[pos + 1] <= 0xD7):
                break
            pos += 1

print("\n== JPEG 段顺序 ==")
print("  ".join("%02X(len=%d)" % (m & 0xFF, l) for m, l in segs[:8]))
print("EOI 位置:", eoi_at, "-> JPEG 长度:", eoi_at + 2)
check("元数据段顺序为 EXIF -> XMP -> MPF",
      [m for m, _ in segs[:4]] == [0xFFE1, 0xFFE1, 0xFFE2] or
      [m for m, _ in segs[:3]] == [0xFFE0, 0xFFE1, 0xFFE1])

# 3) EXIF 检查
print("\n== EXIF ==")
if exif_body is None:
    check("存在 EXIF APP1", False)
else:
    check("存在 EXIF APP1", True, "%d 字节" % len(exif_body))
    bo = "<" if exif_body[:2] == b'II' else ">"
    tiff = exif_body
    ifd0 = struct.unpack(bo + "I", tiff[4:8])[0]
    n = struct.unpack(bo + "H", tiff[ifd0:ifd0 + 2])[0]
    exif_ifd_off = None
    for i in range(n):
        e = ifd0 + 2 + i * 12
        tag, typ, cnt = struct.unpack(bo + "HHI", tiff[e:e + 8])
        val = struct.unpack(bo + "I", tiff[e + 8:e + 12])[0]
        if tag == 0x8769:
            exif_ifd_off = val
    print("IFD0 条目数:", n, " ExifIFD 偏移:", exif_ifd_off)
    check("IFD0 指向 ExifIFD", exif_ifd_off is not None)
    uc = None
    if exif_ifd_off is not None:
        n2 = struct.unpack(bo + "H", tiff[exif_ifd_off:exif_ifd_off + 2])[0]
        for i in range(n2):
            e = exif_ifd_off + 2 + i * 12
            tag, typ, cnt = struct.unpack(bo + "HHI", tiff[e:e + 8])
            if tag == 0x9286:
                off = struct.unpack(bo + "I", tiff[e + 8:e + 12])[0]
                uc = tiff[off:off + cnt]
    print("UserComment 原始字节:", uc)
    has_token = uc is not None and b"Oplus_8388608" in uc
    check("UserComment 含 Oplus_8388608（ColorOS 识别标记）", has_token)
    if img is not None:
        try:
            ex = img.getexif()
            sub = ex.get_ifd(0x8769)
            got = sub.get(0x9286)
            if isinstance(got, bytes):
                got = got.split(b"\x00", 3)[-1] if b"\x00" in got else got
            print("Pillow 读取 UserComment:", got)
            check("Pillow 能独立读到 UserComment", got is not None)
        except Exception as e:
            print("Pillow EXIF 读取异常（不致命）:", e)

# 4) XMP 检查
print("\n== XMP ==")
check("存在 XMP APP1", xmp is not None)
fields = {}
item_lengths = []
if xmp is not None:
    text = xmp.decode("utf-8", "replace")
    start = text.index('<x:xmpmeta')
    end = text.rindex('</x:xmpmeta>') + len('</x:xmpmeta>')
    root = ET.fromstring(text[start:end])
    d = root.find('.//{http://www.w3.org/1999/02/22-rdf-syntax-ns#}Description')
    G = '{http://ns.google.com/photos/1.0/camera/}'
    O = '{http://ns.oplus.com/photos/1.0/camera/}'
    I = '{http://ns.google.com/photos/1.0/container/item/}'
    fields['MotionPhoto'] = d.get(G + 'MotionPhoto')
    fields['MotionPhotoVersion'] = d.get(G + 'MotionPhotoVersion')
    fields['ts'] = d.get(G + 'MotionPhotoPresentationTimestampUs')
    fields['Owner'] = d.get(O + 'MotionPhotoOwner')
    fields['OLivePhotoVersion'] = d.get(O + 'OLivePhotoVersion')
    fields['OpVideoLength'] = d.get(O + 'VideoLength')
    fields['OpFeatureFlag'] = d.get(O + 'MotionPhotoFeatureFlag')
    fields['MicroVideoOffset'] = d.get(G + 'MicroVideoOffset')
    fields['MicroVideo'] = d.get(G + 'MicroVideo')
    V = '{http://ns.vivo.com/photos/1.0/camera/}'
    fields['VVer'] = d.get(V + 'VMotionPhotoVersion')
    fields['VKit'] = d.get(V + 'VMediaKitVersion')
    for k, v in fields.items():
        if v is not None:
            print("  %-18s = %s" % (k, v))
    for e in root.iter():
        if e.tag == '{http://ns.google.com/photos/1.0/container/}Item':
            mime = e.get(I + 'Mime')
            if mime is None:
                for c in e:
                    if c.tag == I + 'Mime':
                        mime = (c.text or "").strip()
            ln = e.get(I + 'Length')
            if ln is None:
                for c in e:
                    if c.tag == I + 'Length':
                        ln = (c.text or "").strip()
            item_lengths.append((mime, int(ln)))
    print("  Items:", item_lengths)

    check("GCamera:MotionPhoto=1", fields['MotionPhoto'] == '1')
    check("GCamera:MotionPhotoVersion=1", fields['MotionPhotoVersion'] == '1')
    if mode in ("oppo", "universal"):
        check("OpCamera:MotionPhotoOwner=oplus", (fields['Owner'] or '').lower() == 'oplus')
        check("OpCamera:OLivePhotoVersion=2", fields['OLivePhotoVersion'] == '2')
        check("OpCamera:VideoLength == 视频字节数", fields['OpVideoLength'] == str(len(payload)),
              "%s vs %d" % (fields['OpVideoLength'], len(payload)))
        check("Primary Item 长度为 0（ColorOS 要求）", item_lengths[0][1] == 0)
    if mode == "universal":
        check("VCamera:VMotionPhotoVersion=1", fields['VVer'] == '1')
        check("GCamera:MicroVideo=1 同时存在", fields['MicroVideo'] == '1')
    if mode == "oppo":
        check("OPPO 模式不写 MicroVideo（保持最小结构）", fields['MicroVideo'] is None)
        check("OPPO 模式不写 VCamera", fields['VVer'] is None)
    if mode == "google":
        check("Google 模式不写 OpCamera", fields['Owner'] is None)
        check("Google 模式写 MicroVideo", fields['MicroVideo'] == '1')
    check("存在 image/jpeg + video/mp4 两个 Item",
          [m for m, _ in item_lengths] == ['image/jpeg', 'video/mp4'], str(item_lengths))
    if mode == "google":
        check("视频 Item 长度 == 载荷长度", item_lengths[1][1] == len(payload))
        check("图片 Item 长度 == JPEG 长度", item_lengths[0][1] == eoi_at + 2,
              "%d vs %d" % (item_lengths[0][1], eoi_at + 2))
        check("存在 MicroVideoOffset", fields['MicroVideoOffset'] == str(len(payload)))
    else:
        check("OPPO 模式 Primary 长度为 0", item_lengths[0][1] == 0)

# 5) MPF 检查
print("\n== MPF ==")
check("存在 MPF APP2", mpf_body is not None)
if mpf_body is not None:
    check("MPF 头为 MM (big-endian)", mpf_body[:2] == b'MM')
    ifd = struct.unpack(">I", mpf_body[4:8])[0]
    n = struct.unpack(">H", mpf_body[ifd:ifd + 2])[0]
    vals = {}
    for i in range(n):
        e = ifd + 2 + i * 12
        tag, typ, cnt = struct.unpack(">HHI", mpf_body[e:e + 8])
        raw = mpf_body[e + 8:e + 12]
        vals[tag] = (typ, cnt, raw)
    ver = vals.get(0xB000)
    num = vals.get(0xB001)
    ent = vals.get(0xB002)
    print("  MPFVersion:", ver[2] if ver else None, " NumberOfImages:", struct.unpack(">I", num[2])[0] if num else None)
    check("NumberOfImages == 1", num is not None and struct.unpack(">I", num[2])[0] == 1)
    if ent is not None:
        off = struct.unpack(">I", ent[2])[0]
        attr, size = struct.unpack(">II", mpf_body[off:off + 8])
        print("  MPEntry attr=0x%08X size=%d" % (attr, size))
        check("MPEntry 属性 = Baseline MP Primary", attr == 0x00030000)
        check("MPEntry 图片尺寸 == JPEG 长度", size == eoi_at + 2, "%d vs %d" % (size, eoi_at + 2))

# 6) 尾部视频
print("\n== 尾部视频 ==")
appended = data[eoi_at + 2:]
check("EOI 之后字节 == 原始 MP4", appended == payload, "%d vs %d" % (len(appended), len(payload)))
check("末尾载荷以 ftyp 开头", appended[4:8] == b'ftyp', str(appended[4:12]))

print("\n结论:", "全部通过" if all(results) else "存在失败项")
sys.exit(0 if all(results) else 1)
