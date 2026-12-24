"""Generate local 20 px monochrome glyphs, mapped by Unicode code point."""
from PIL import Image, ImageDraw, ImageFont
import struct, pathlib
root=pathlib.Path(__file__).resolve().parent
font=ImageFont.truetype('C:/Windows/Fonts/simsun.ttc',20)
chars=set(chr(i) for i in range(32,127))
for a in range(161,248):
    for b in range(161,255):
        chars.update(bytes([a,b]).decode('gb2312','ignore'))
chars.update('“”‘’…—·')
chars=sorted(chars)
with (root/'glyphs.bin').open('wb') as out:
    out.write(struct.pack('<H',len(chars)))
    for ch in chars:out.write(struct.pack('<H',ord(ch)))
    im=Image.new('1',(24,20))
    pen=ImageDraw.Draw(im)
    for ch in chars:
        pen.rectangle((0,0,23,19),fill=0)
        pen.text((5 if ord(ch)<128 else 0,0),ch,font=font,fill=1)
        out.write(im.tobytes())
print(len(chars),'glyphs')
