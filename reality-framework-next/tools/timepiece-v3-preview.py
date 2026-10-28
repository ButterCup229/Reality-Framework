from pathlib import Path
import json
from PIL import Image, ImageDraw, ImageFont, ImageChops

root=Path(__file__).resolve().parents[1]
ev=root/'evidence/timepiece-v3'
font_path='C:/Windows/Fonts/msyh.ttc'
def font(n): return ImageFont.truetype(font_path,n)
def background(size):
    im=Image.new('RGB',size)
    d=ImageDraw.Draw(im)
    for y in range(size[1]):
        d.line((0,y,size[0],y),fill=(17+int(8*y/size[1]),24+int(9*y/size[1]),29+int(10*y/size[1])))
    return im
def place(im,png,area,crop=None):
    src=Image.open(png).convert('RGBA')
    if crop is None: crop=src.getchannel('A').getbbox()
    src=src.crop(crop)
    scale=min(area[2]/src.width,area[3]/src.height)
    src=src.resize((round(src.width*scale),round(src.height*scale)),Image.Resampling.LANCZOS)
    x=area[0]+(area[2]-src.width)//2;y=area[1]+(area[3]-src.height)//2
    im.paste(src,(x,y),src)

im=background((1200,900));d=ImageDraw.Draw(im)
d.text((50,32),'REALITY  /  TIMEPIECE 03',font=font(17),fill='#b79b64')
d.text((48,66),'裂隙时间装置',font=font(38),fill='#e7dfcd')
d.text((50,123),'碎片镜面 · 独立转动球芯 · 左侧精密表盘',font=font(18),fill='#a7b1b8')
place(im,ev/'blockbench-open.png',(40,180,520,590))
place(im,ev/'blockbench-closed.png',(590,180,550,590))
d.text((235,788),'展开姿态',font=font(17),fill='#c1b08a');d.text((797,788),'收起姿态',font=font(17),fill='#c1b08a')
d.text((50,850),'Blockbench 实际模型预览  ·  714 个立方体 / 15 个骨骼 / 512² 贴图',font=font(16),fill='#8e9da5')
im.save(ev/'timepiece-v3-preview.png')

meta=json.loads((ev/'frames.json').read_text())
boxes=[Image.open(ev/'frames'/f['file']).getchannel('A').getbbox() for f in meta]
crop=(min(b[0] for b in boxes),min(b[1] for b in boxes),max(b[2] for b in boxes),max(b[3] for b in boxes))
frames=[]
labels={'open':'展开  /  支架依次弹开','activate':'启动  /  表针与齿轮联动','close':'收起  /  镜片折回','idle_closed':'收起待机  /  球芯持续转动','idle_open':'展开待机  /  球芯持续转动'}
for f in meta:
    img=background((760,880));d=ImageDraw.Draw(img)
    d.text((32,24),'裂隙时间装置 · 动画预览',font=font(27),fill='#e7dfcd')
    d.text((33,69),labels[f['clip']],font=font(18),fill='#b79b64')
    place(img,ev/'frames'/f['file'],(30,117,700,665),crop)
    d.text((32,825),'Blockbench 原生时间轴录制 · 非游戏录像',font=font(15),fill='#91a1aa')
    frames.append(img)
frames[0].save(ev/'timepiece-v3-animations.gif',save_all=True,append_images=frames[1:],duration=[f['duration'] for f in meta],loop=0,disposal=2)
different=sum(ImageChops.difference(frames[i],frames[i-1]).getbbox() is not None for i in range(1,len(frames)))
print(f'Preview + GIF saved: {len(frames)} frames, {different} transitions differ.')

