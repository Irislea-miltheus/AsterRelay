"""Magic BL01. Python 3 + shapely, gerbonara. Geometry in mm, front view Y down."""
from pathlib import Path
from zipfile import ZipFile
from shapely.geometry import Point,box,LineString
from shapely.ops import unary_union
from gerbonara import GerberFile,ExcellonFile
import math
root=Path(__file__).resolve().parent
out=root/'fab';out.mkdir(exist_ok=True)
# ref, pin, net, x, y, width, height
pads=[]
def pad(ref,pin,n,x,y,w=1.8,h=1.8):pads.append((ref,str(pin),n,x,y,w,h))
for i,n in enumerate(['VL','PWM','GND']):pad('J1',i+1,n,2,3+i*2.54)
pad('J2',1,'A',20,3);pad('J2',2,'K',20,5.54)
pad('R1',1,'VL',9,3,1.5,1.8);pad('R1',2,'A',12.2,3,1.5,1.8)
pad('R2',1,'PWM',6,5.54,1.1,1.35);pad('R2',2,'G',8,5.54,1.1,1.35)
pad('R3',1,'G',10,10.1,1.1,1.35);pad('R3',2,'GND',10,12.1,1.1,1.35)
pad('Q1',1,'G',13.05,10.1,.85,1.45);pad('Q1',2,'GND',14.95,10.1,.85,1.45);pad('Q1',3,'K',14,7.9,.85,1.45)
tracks=[
('VL',[(2,3),(9,3)]),('A',[(12.2,3),(20,3)]),
('PWM',[(2,5.54),(6,5.54)]),('G',[(8,5.54),(10,7.54),(10,10.1),(13.05,10.1)]),
('K',[(20,5.54),(16.36,5.54),(14,7.9)]),
('GND',[(2,8.08),(4,8.08),(8.02,12.1),(10,12.1),(14.95,12.1),(14.95,10.1)])]
nets=['VL','A','K','G','GND','PWM']
geos={n:[] for n in nets}
for r,p,n,x,y,w,h in pads:geos[n].append(Point(x,y).buffer(w/2) if r[0]=='J' else box(x-w/2,y-h/2,x+w/2,y+h/2))
for n,t in tracks:geos[n].append(LineString(t).buffer(.2))
u=[unary_union(g) for g in geos.values()]
assert all(g.geom_type=='Polygon' and box(.35,.35,21.65,15.65).contains(g) for g in u)
gap=min(a.distance(b) for i,a in enumerate(u) for b in u[i+1:])
assert gap>.25
print('nets',len(u),'min gap',round(gap,3))
# Minimal stroke legend
font={'V':'006F CF'.replace(' ',''),'L':'000FCC','P':'0F0000C0C707','W':'000F68CF C0'.replace(' ',''),'M':'0F0067C0CF','G':'C0000FCFC767','N':'0F00CFC0','D':'0F0080C4CB8F0F','A':'0F60CF/373797','K':'000F/C007CF','R':'0F00C0C707/67CF','1':'03606F','2':'00C0C7070FCF','3':'00C0CF0F/07C7','Q':'000FCFC000/78DF','B':'000FAFCCC9A707/A7C5C2A000','0':'000FCFC000','X':'00CF/C00F','T':'00C0/606F','S':'C00007C7CF0F','I':'606F','E':'C0000FCF/07A7'}
font['V']='006FC0';font['L']='000FCF';font['A']='0F60CF/3898'
legend=[('VL',3.4,1.5),('PWM',3.3,6.6),('GND',3.2,9.85),('A',18,1.5),('K',18,7),('R1',9.9,1),('R2',6.35,7.3),('R3',7.2,10),('Q1',15.6,8.6),('BL01 TEST',6,14)]
def strokes():
 for s,x,y in legend:
  for j,c in enumerate(s):
   if c==' ':continue
   for z in font[c].split('/'):
    yield [(x+j*1.06+int(a,16)*.055,y+int(b,16)*.065) for a,b in zip(z[::2],z[1::2])]
silk=list(strokes())
assert all(LineString(t).distance(g)>.14 for t in silk for r,p,n,x,y,w,h in pads for g in [box(x-w/2,y-h/2,x+w/2,y+h/2)])
def pt(x,y):return 'X%dY%d'%(round(x*1e6),round((16-y)*1e6))
def layer(ext,flashes,lines):
 ap={};body=[]
 def select(key):
  if key not in ap:ap[key]=10+len(ap)
  body.append('D%d*'%ap[key])
 for x,y,w,h,c in flashes:
  select('C,%.4f'%w if c else 'R,%.4fX%.4f'%(w,h));body.append(pt(x,y)+'D03*')
 for w,t in lines:
  select('C,%.4f'%w)
  for i,v in enumerate(t):body.append(pt(*v)+('D01*' if i else 'D02*'))
 data=['%FSLAX46Y46*%','%MOMM*%','%LPD*%']+['%%ADD%d%s*%%'%(v,k) for k,v in ap.items()]+['G01*']+body+['M02*']
 f=out/('BL01.'+ext);f.write_text('\n'.join(data)+'\n',encoding='ascii')
 gf=GerberFile.open(f);assert len(gf.objects)==len(flashes)+sum(len(t)-1 for w,t in lines)
for ext in ['GTL','GBL','GTS','GBS','GTP']:
 d=.1 if ext in ['GTS','GBS'] else 0
 flashes=[(x,y,w+d,h+d,r.startswith('J')) for r,p,n,x,y,w,h in pads if (r[0]=='J' if ext.startswith('GB') else r[0]!='J' if ext=='GTP' else True)]
 layer(ext,flashes,[(.4,t) for n,t in tracks] if ext=='GTL' else [])
layer('GTO',[],[(.15,t) for t in silk])
layer('GKO',[],[(.05,[(0,0),(22,0),(22,16),(0,16),(0,0)])])
f=out/'BL01-PTH.DRL';f.write_text('M48\nMETRIC,TZ\nT01C1.000\nG90\n%\nT01\n'+''.join('X%.3fY%.3f\n'%(x,16-y) for r,p,n,x,y,w,h in pads if r[0]=='J')+'M30\n',encoding='ascii')
assert len(ExcellonFile.open(f).objects)==5
zipname=root/'BL01-TEST-Gerber.zip'
with ZipFile(zipname,'w',8) as z:
 for f in sorted(out.glob('BL01*')):z.write(f,f.name)
with ZipFile(zipname) as z:assert len(z.namelist())==8 and z.testzip() is None
svg=['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 22 16" width="880" height="640"><rect width="22" height="16" fill="#093b39"/>']
for n,t in tracks:
 svg.append('<polyline fill="none" stroke="#409e88" stroke-width=".4" points="'+' '.join('%g,%g'%v for v in t)+'"/>')
for r,p,n,x,y,w,h in pads:
 svg.append(f'<rect x="{x-w/2}" y="{y-h/2}" width="{w}" height="{h}" rx="{.9 if r[0]=="J" else 0}" fill="#edd197"/>')
 if r[0]=='J':svg.append(f'<circle cx="{x}" cy="{y}" r=".5" fill="#081417"/>')
for t in silk:svg.append('<polyline fill="none" stroke="white" stroke-width=".15" points="'+' '.join('%g,%g'%v for v in t)+'"/>')
(root/'BL01.svg').write_text(''.join(svg)+'</svg>')



# Editable KiCad 2021 board, self-contained footprints
pcb=['(kicad_pcb (version 20211014) (generator pcbnew) (general (thickness 1.6)) (paper "A4")',
'(layers (0 "F.Cu" signal) (31 "B.Cu" signal) (35 "F.Paste" user "F.Paste") (37 "F.SilkS" user "F.Silkscreen") (38 "B.Mask" user "B.Mask") (39 "F.Mask" user "F.Mask") (44 "Edge.Cuts" user)) (setup (pad_to_mask_clearance 0.05))']
def net(n):return f'(net {nets.index(n)+1} "{n}")'
pcb.extend(map(net,nets))
for ref,part in [('J1','IN_1x03'),('J2','LED_1x02'),('R1','DNP_1206'),('R2','330R_0805'),('R3','100k_0805'),('Q1','AO3400A_SOT23')]:
 pp=[p for p in pads if p[0]==ref];x0,y0=pp[0][3:5]
 pcb.append(f'(footprint "Magic:{part}" (layer "F.Cu") (at {x0} {y0})')
 for tag,val in [('reference',ref),('value',part)]:
  pcb.append(f'(fp_text {tag} "{val}" (at 0 0) (layer "F.SilkS") hide (effects (font (size 1 1) (thickness 0.15))))')
 for r,p,n,x,y,w,h in pp:
  th=r[0]=='J'
  kind='thru_hole circle' if th else 'smd rect'
  layers='(drill 1) (layers "*.Cu" "*.Mask")' if th else '(layers "F.Cu" "F.Paste" "F.Mask")'
  pcb.append(f'(pad "{p}" {kind} (at {x-x0:.4f} {y-y0:.4f}) (size {w} {h}) {layers} {net(n)})')
 pcb.append(')')
for n,t in tracks:
 for (x,y),(a,b) in zip(t,t[1:]):pcb.append(f'(segment (start {x} {y}) (end {a} {b}) (width 0.4) (layer "F.Cu") (net {nets.index(n)+1}))')
for t in silk:
 for (x,y),(a,b) in zip(t,t[1:]):
  if (x,y)!=(a,b):pcb.append(f'(gr_line (start {x:.4f} {y:.4f}) (end {a:.4f} {b:.4f}) (layer "F.SilkS") (width 0.15))')
pcb.append('(gr_rect (start 0 0) (end 22 16) (layer "Edge.Cuts") (width 0.05) (fill none)))')
data='\n'.join(pcb);assert data.count('(')==data.count(')')
(root/'BL01.kicad_pcb').write_text(data)
