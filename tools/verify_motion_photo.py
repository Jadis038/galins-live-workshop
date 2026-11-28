# -*- coding: utf-8 -*-
"""校验 Motion Photo 文件结构：JPEG 有效性、XMP 元数据、追加的 MP4 字节。"""
import io
import sys
import xml.etree.ElementTree as ET
from PIL import Image

path = sys.argv[1]
payload_path = sys.argv[2]
data = open(path, 'rb').read()

print("== 文件 ==")
print("大小:", len(data))

# 1) JPEG 能否解码
img = Image.open(io.BytesIO(data))
img.load()
print("JPEG 解码成功:", img.size, img.mode)

# 2) 解析 JPEG 段
assert data[0] == 0xFF and data[1] == 0xD8, "缺少 SOI"
pos = 2
xmp = None
eoi_at = None
segs = []
while pos + 4 <= len(data):
    if data[pos] != 0xFF:
        break
    marker = (data[pos] << 8) | data[pos + 1]
    if marker == 0xFFD9:
        eoi_at = pos
        break
    seglen = (data[pos + 2] << 8) | data[pos + 3]
    body = data[pos + 4: pos + 2 + seglen]
    segs.append((hex(marker), seglen))
    if marker == 0xFFE1 and body.startswith(b'http://ns.adobe.com/xap/1.0/\x00'):
        xmp = body[29:]
    pos += 2 + seglen
    if marker == 0xFFDA:
        # 跳过熵编码数据，直到下一个真正的标记
        while pos + 1 < len(data):
            if data[pos] == 0xFF and data[pos + 1] != 0x00 and not (0xD0 <= data[pos + 1] <= 0xD7):
                break
            pos += 1

print("\n== JPEG 段 ==")
for m, l in segs:
    print(f"  {m} len={l}")
print("EOI 位置:", eoi_at, "-> 图片部分长度:", eoi_at + 2)

assert xmp is not None, "没有找到 XMP APP1"
text = xmp.decode('utf-8')
print("\n== XMP ==")
print(text.replace('\ufeff', '[BOM]')[:1600])

# 3) 解析 XML（去掉 xpacket 包装）
start = text.index('<x:xmpmeta')
end = text.rindex('</x:xmpmeta>') + len('</x:xmpmeta>')
root = ET.fromstring(text[start:end])
NS = {
    'rdf': 'http://www.w3.org/1999/02/22-rdf-syntax-ns#',
    'GCamera': 'http://ns.google.com/photos/1.0/camera/',
    'Container': 'http://ns.google.com/photos/1.0/container/',
    'Item': 'http://ns.google.com/photos/1.0/container/item/',
}
desc = root.find('.//rdf:Description', NS)
micro_offset = int(desc.get('{http://ns.google.com/photos/1.0/camera/}MicroVideoOffset'))
motion = desc.get('{http://ns.google.com/photos/1.0/camera/}MotionPhoto')
mpv = desc.get('{http://ns.google.com/photos/1.0/camera/}MotionPhotoVersion')
ts = desc.get('{http://ns.google.com/photos/1.0/camera/}MotionPhotoPresentationTimestampUs')
items = [e for e in root.iter() if e.tag == '{http://ns.google.com/photos/1.0/container/}Item']
lengths = [(i.get('{http://ns.google.com/photos/1.0/container/item/}Mime'),
            int(i.get('{http://ns.google.com/photos/1.0/container/item/}Length')))
           for i in items]

print("\n== 元数据 ==")
print("MotionPhoto:", motion, "Version:", mpv, "ts(us):", ts)
print("MicroVideoOffset:", micro_offset)
print("Items:", lengths)

payload = open(payload_path, 'rb').read()
print("\n== 一致性 ==")
checks = []
checks.append(("图片项长度 == EOI+2", lengths[0][1] == eoi_at + 2, f"{lengths[0][1]} vs {eoi_at + 2}"))
checks.append(("视频项长度 == 载荷长度", lengths[1][1] == len(payload), f"{lengths[1][1]} vs {len(payload)}"))
checks.append(("MicroVideoOffset == 载荷长度", micro_offset == len(payload), f"{micro_offset} vs {len(payload)}"))
checks.append(("两项长度之和 == 文件大小", lengths[0][1] + lengths[1][1] == len(data),
               f"{lengths[0][1] + lengths[1][1]} vs {len(data)}"))
appended = data[eoi_at + 2:]
checks.append(("EOI 之后字节 == 原始 MP4", appended == payload, f"{len(appended)} vs {len(payload)}"))
checks.append(("末尾载荷是 ftyp 开头", appended[4:8] == b'ftyp', str(appended[4:8])))
ok = True
for name, passed, detail in checks:
    print(("  [OK]   " if passed else "  [FAIL] ") + name + f"  ({detail})")
    ok = ok and passed

# 4) 反向解析：按 MicroVideoOffset 取出视频
vid = data[len(data) - micro_offset:]
print("\n== 反向解析 ==")
print("按 MicroVideoOffset 取出的视频长度:", len(vid), "头部:", vid[4:12])
checks2 = vid == payload
print(("  [OK]   " if checks2 else "  [FAIL] ") + "反向解析得到的视频与原始一致")

print("\n结论:", "全部通过" if (ok and checks2) else "存在问题")
sys.exit(0 if (ok and checks2) else 1)
