"""Draw the studio tabby: eight walk frames, four resting frames, four paw taps."""
import math
from pathlib import Path
from PIL import Image, ImageDraw

W, H = 104, 56
ink, shade, fur, sun, milk = '#593e38', '#b86a43', '#df9456', '#f4b974', '#ffdfaa'
stripe, pink = '#a76043', '#db9992'


def frame(index):
    phase = index * math.pi / 4
    walk = index < 8
    tap = index >= 12
    bounce = round(abs(math.sin(phase))) if walk else 0
    im = Image.new('RGBA', (W, H))
    d = ImageDraw.Draw(im)
    def leg(x, offset, back=False, reaching=0):
        swing = round(5 * math.sin(phase + offset)) if walk else 0
        lift = round(3 * max(0, math.cos(phase + offset))) if walk else 0
        foot = (x + swing + reaching, 51 - lift - reaching)
        knee = (x + swing//2 - (3 if back else 0), 44 - lift//2)
        points = [(x, 34+bounce), knee, foot, (foot[0]+3, foot[1])]
        d.line(points, fill=ink, width=7, joint='curve')
        d.line(points, fill=shade if back else fur, width=5, joint='curve')
        d.line([foot,(foot[0]+3,foot[1])], fill=milk if not back else sun, width=3)
    leg(46, math.pi, True)
    leg(67, 0, True)
    # Raised, hooked tail swings at its tip while the rump stays anchored.
    tail=[]
    sway=math.sin(phase)
    for j in range(29):
        t=j/28
        tail.append((round(40-31*t-6*math.sin(math.pi*t)+5*sway*t*t),
                     round(32-24*t+5*math.sin(2*math.pi*t)-5*math.sin(math.pi*t))))
    for width,color in [(7,ink),(5,fur)]:
        d.line(tail,fill=color,width=width,joint='curve')
    for j in [10,17,24]:
        d.line(tail[j:j+3], fill=stripe,width=4)
    d.ellipse((tail[-1][0]-2,tail[-1][1]-2,tail[-1][0]+2,tail[-1][1]+2),fill=sun)
    body=Image.new('RGBA',(W,H)); b=ImageDraw.Draw(body)
    b.polygon([(33,30),(36,25),(44,22),(58,23),(65,22),(70,18),(80,20),(83,28),(79,36),(73,40),(60,42),(50,40),(42,42),(36,39),(32,35)],fill=fur,outline=ink)
    b.polygon([(38,26),(46,24),(61,25),(66,23),(61,28),(45,27),(34,32)],fill=sun)
    b.polygon([(43,37),(57,38),(70,33),(78,29),(74,38),(61,41),(49,39)],fill=milk)
    for x in (44,51,59):
        b.polygon([(x,24),(x+3,24),(x+2,29),(x-1,32),(x,28)],fill=stripe)
    # Face in three-quarter view with two ears, amber cheeks and whisker pads.
    b.polygon([(69,19),(68,6),(71,5),(78,12),(84,11),(91,4),(93,6),(92,17),(96,22),(95,28),(89,32),(81,34),(73,31),(68,26)],fill=sun,outline=ink)
    for pts in [[(70,8),(76,13),(71,15)],[(86,13),(91,7),(90,15)]]:
        b.polygon(pts,fill=pink)
    for x in (78,82,86):
        b.polygon([(x,13),(x+2,13),(x,18)],fill=stripe)
    b.polygon([(70,22),(76,24),(71,25)],fill=stripe)
    b.ellipse((77,24,88,31),fill=milk); b.ellipse((85,23,95,29),fill=milk)
    for x in (79,90):
        if index==10: b.line((x-1,21,x+2,21),fill=ink)
        else:
            b.rectangle((x,19,x+2,22),fill=ink);b.point((x,19),fill='#fff0c9')
    b.line([(85,24),(89,24),(87,26),(85,24)],fill='#985f56')
    b.line([(87,26),(87,27),(85,28)],fill=ink)
    for x,y,dx in [(78,26,-8),(78,28,-7),(93,25,7),(93,27,6)]:
        b.line((x,y,x+dx,y+(1 if y%2==0 else -1)),fill='#886b56')
    im.alpha_composite(body,(0,bounce))
    leg(39,0)
    leg(73,math.pi,reaching=([0,5,10,4][index-12] if tap else 0))
    return im


if __name__=='__main__':
    sheet=Image.new('RGBA',(W*16,H))
    for i in range(16):
        sheet.paste(frame(i),(W*i,0))
    sheet.save(Path(__file__).resolve().parents[1]/'android/assets/skins/studio-tabby.png')
