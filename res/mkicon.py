import cairocffi as c, io, os
from PIL import Image
os.chdir(os.path.dirname(os.path.abspath(__file__)))
def draw(n):
    S=c.ImageSurface(c.FORMAT_ARGB32,n,n); x=c.Context(S); x.scale(n/64,n/64)
    for a in ((56,8,-1.571,0),(56,56,0,1.571),(8,56,1.571,3.1416),(8,8,3.1416,4.712)): x.arc(a[0],a[1],8,a[2],a[3])
    x.close_path(); x.set_source_rgb(.067,.082,.12); x.fill()
    x.set_line_width(5); x.move_to(9,33); x.line_to(32,12); x.line_to(55,33); x.set_source_rgb(.16,.88,.94); x.stroke()
    x.move_to(16,31); x.line_to(16,53); x.line_to(48,53); x.line_to(48,31); x.stroke()
    x.arc(32,38,8,0,7); x.set_source_rgb(1,.24,.66); x.fill(); x.arc(32,38,3.2,0,7); x.set_source_rgb(.067,.082,.12); x.fill(); return S
im={}
for n in (16,24,32,48,64,128,256):
    b=io.BytesIO(); draw(n).write_to_png(b); im[n]=Image.open(io.BytesIO(b.getvalue())).convert('RGBA')
im[256].save('app.ico',sizes=[(n,n) for n in im],append_images=[im[n] for n in im if n<256]); im[64].save('../ui/icon.png')
