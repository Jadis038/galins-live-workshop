# -*- coding: utf-8 -*-
"""探测实况照片样本：JPEG 型与 HEIC/ISOBMFF 型。"""
import sys, struct, re, io

def kind(d):
    if d[:3] == b'\xff\xd8\xff':
        return 'JPEG'
    if d[4:8] == b'ftyp':
        brand = d[8:12]
        return 'ISOBMFF(' + brand.decode('latin1') + ')'
    return 'UNKNOWN'

def jpeg_scan(d):
    pos = 2
    segs = []
    xmp = exif = mpf = None
    eoi = None
    while pos + 4 <= len(d):
        if d[pos] != 0xFF:
            break
        m = (d[pos] << 8) | d[pos + 1]
        if m == 0xFFD9:
            eoi = pos
            break
        ln = (d[pos + 2] << 8) | d[pos + 3]
        body = d[pos + 4: pos + 2 + ln]
        segs.append((m, ln))
        if m == 0xFFE1 and body.startswith(b'Exif\x00\x00'):
            exif = body[6:]
        if m == 0xFFE1 and body.startswith(b'http://ns.adobe.com/xap/1.0/\x00'):
            xmp = body[29:]
        if m == 0xFFE2 and body.startswith(b'MPF\x00'):
            mpf = body[4:]
        pos += 2 + ln
        if m == 0xFFDA:
            while pos + 1 < len(d):
                if d[pos] == 0xFF and d[pos + 1] != 0 and not (0xD0 <= d[pos + 1] <= 0xD7):
                    break
                pos += 1
    return segs, xmp, exif, mpf, eoi

def boxes(buf, start, end, depth=0, out=None, maxdepth=6):
    if out is None:
        out = []
    pos = start
    while pos + 8 <= end:
        size = struct.unpack('>I', buf[pos:pos + 4])[0]
        typ = buf[pos + 4:pos + 8]
        if size == 1:
            size = struct.unpack('>Q', buf[pos + 8:pos + 16])[0]
            hdr = 16
        else:
            hdr = 8
        if size < hdr:
            break
        if pos + size > end:
            size = end - pos
        out.append((typ.decode('latin1'), pos, size, depth))
        if typ in (b'moov', b'trak', b'mdia', b'minf', b'stbl', b'udta', b'meta', b'ilst', b'iprp', b'ipco') and depth < maxdepth:
            inner = pos + hdr + (4 if typ == b'meta' else 0)
            boxes(buf, inner, pos + size, depth + 1, out, maxdepth)
        pos += size
    return out

for path in sys.argv[1:]:
    d = open(path, 'rb').read()
    print('=' * 70)
    print(path.split('\\')[-1], ' 大小', len(d), ' 类型', kind(d))
    k = kind(d)
    if k == 'JPEG':
        segs, xmp, exif, mpf, eoi = jpeg_scan(d)
        print('  段数', len(segs), ' EOI@', eoi, '=> JPEG 长度', (eoi + 2) if eoi else None)
        if xmp:
            t = xmp.decode('utf-8', 'replace')
            for key in ('MotionPhoto=', 'MicroVideoOffset', 'MotionPhotoOwner', 'VMotionPhotoVersion',
                        'Item:Length', 'Semantic="MotionPhoto"', 'OLivePhotoVersion', 'hdrgm'):
                hits = re.findall(key + r'[^>\n]{0,40}', t)
                if hits:
                    print('   XMP', key, '->', hits[:3])
        if exif:
            print('  EXIF len', len(exif), 'MM' if exif[:2] == b'MM' else 'II',
                  'Oplus' if b'Oplus_8388608' in exif else '')
        print('  MPF:', 'yes' if mpf else 'no')
        tail = d[-80:]
        print('  尾部 ascii:', ''.join(chr(b) if 32 <= b < 127 else '.' for b in tail))
        # 找 ftyp 位置（视频起点候选）
        i = d.find(b'ftyp', (eoi or 0))
        print('  EOI 之后第一个 ftyp@', i, ' 距 EOI', (i - eoi - 2) if (eoi and i > 0) else '?')
    else:
        tree = boxes(d, 0, len(d))
        for typ, p, s, dep in tree:
            if dep <= 1 or typ in ('mpvd', 'mdat', 'iloc', 'iinf', 'idat', 'meta'):
                print('  ' * dep + '%s @%d size=%d' % (typ, p, s))
