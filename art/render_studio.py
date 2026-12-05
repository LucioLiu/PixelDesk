from PIL import Image, ImageDraw
from pathlib import Path
import random
import math

import argparse

parser = argparse.ArgumentParser(description='Render the PixelDesk studio background')
parser.add_argument('output', type=Path)
output = parser.parse_args().output
randomizer = random.Random(19)

def canvas(height, fill=(0, 0, 0, 0)):
    return Image.new('RGBA', (320, height), fill)

def shadow(sprite, shapes):
    layer = canvas(sprite.height)
    brush = ImageDraw.Draw(layer)
    for bounds, opacity in shapes:
        brush.ellipse(bounds, fill=(31, 17, 22, opacity))
    sprite.alpha_composite(layer)

room = canvas(420, '#302a37')
draw = ImageDraw.Draw(room)
for y in range(110):
    for x in range(320):
        light = max(0, 1 - math.hypot((x - 66) / 122, (y - 86) / 106))
        grain = randomizer.choices([-1, 0, 1], [1, 8, 1])[0]
        room.putpixel((x, y), (int(43 + 47 * light) + grain, int(38 + 25 * light) + grain, int(53 + 11 * light) + grain, 255))
draw.polygon([(282, 0), (319, 0), (319, 122), (283, 104)], fill='#302733')
draw.line([(283, 0), (283, 105), (319, 122)], fill='#42323e')
draw.polygon([(0, 99), (283, 99), (319, 116), (319, 128), (280, 110), (0, 110)], fill='#46313a')
draw.line([(0, 100), (283, 100), (319, 117)], fill='#765042', width=2)

# Recessed sash, low skyline and a small moon.
draw.rectangle((116, 8, 270, 88), fill='#302331')
draw.rectangle((119, 7, 269, 84), fill='#724a43')
draw.line([(120, 84), (120, 8), (268, 8)], fill='#a37656', width=2)
draw.rectangle((125, 13, 263, 79), fill='#322e43')
sky = ['#222a46', '#272f50', '#303957', '#3a415f', '#474964', '#544d65']
for index, color in enumerate(sky):
    draw.rectangle((128, 16 + 10 * index, 260, 25 + 10 * index), fill=color)
draw.ellipse((211, 25, 221, 35), fill='#dcc9aa')
draw.ellipse((215, 23, 223, 31), fill='#303957')
for x, y in [(135, 29), (146, 24), (155, 39), (174, 30), (186, 21), (199, 41), (231, 21), (243, 33), (253, 24), (142, 47), (232, 43)]:
    draw.point((x, y), fill='#a4a0ae')
for x, y, size in [(135, 45, 25), (177, 37, 12), (230, 53, 27)]:
    draw.line((x, y, x + size, y), fill='#666078')
    draw.line((x + 4, y + 1, x + size - 4, y + 1), fill='#585770')
for y, silhouette, color in [
    (75, [(128, 72), (144, 58), (159, 63), (179, 53), (208, 65), (227, 57), (260, 64)], '#3c455f'),
    (77, [(128, 73), (151, 66), (173, 70), (188, 62), (211, 71), (238, 65), (260, 70)], '#30364e'),
]:
    draw.polygon(silhouette + [(260, y), (128, y)], fill=color)
for x, width, top in [(129, 9, 68), (142, 13, 64), (157, 10, 70), (170, 7, 63), (179, 11, 65), (198, 13, 67), (213, 8, 60), (224, 13, 67), (239, 9, 63), (250, 11, 69)]:
    draw.rectangle((x, top, x + width - 1, 77), fill='#252b43')
    for window_x in range(x + 2, x + width - 1, 4):
        for y in range(top + 3, 77, 4):
            if randomizer.randrange(3) == 0:
                draw.line((window_x, y, window_x + 1, y), fill=randomizer.choice(['#ba8d66', '#776677', '#9b7a6d']))
draw.rectangle((191, 14, 195, 78), fill='#4e393e')
draw.line((192, 14, 192, 78), fill='#8a5d4e')
draw.rectangle((126, 58, 263, 60), fill='#503b44')
draw.line((126, 58, 263, 58), fill='#81584b')
draw.polygon([(116, 81), (266, 81), (276, 86), (275, 90), (111, 90), (111, 85)], fill='#6d483e')
draw.line((113, 85, 273, 85), fill='#a77755', width=2)
draw.line((112, 90, 275, 90), fill='#443040')

# Planks taper toward the back of the desk, with low-contrast grain.
planks = [(110, 136), (137, 170), (171, 211), (212, 259), (260, 313), (314, 373), (374, 419)]
for index, (top, bottom) in enumerate(planks):
    for y in range(top, bottom + 1):
        for x in range(320):
            radius = math.hypot((x - 55) / 205, (y - 128) / 205)
            light = round(8 * max(0, 1 - radius) + 8 * max(0, 1 - radius * 2))
            fade = round(14 * (y - 110) / 310)
            grain = (x + y * 19) % 11 == 0
            edge = -12 if y == bottom else 3 if y == top else 0
            shift = [0, -4, 2, -4, 1, -3, 1][index]
            change = light - fade + edge + shift
            room.putpixel((x, y), (99 + change * 2 + grain, 64 + change + grain, 52 + change // 2 + grain, 255))
    for i in range(31):
        x = randomizer.randrange(-50, 316)
        y = randomizer.randrange(top + 3, bottom)
        length = randomizer.randrange(7, 80)
        r, g, b, _ = room.getpixel((max(0, x), y))
        diff = randomizer.choice([-7, -5, -3, 3, 5])
        draw.line((x, y, x + length, y), fill=(r + diff, g + diff // 2, b + diff // 3))
    joint = [227, 61, 261, 104, 231, 50, 279][index]
    r, g, b, _ = room.getpixel((joint, bottom))
    draw.line((joint, top + 2, joint + (joint - 160) // 12, bottom), fill=(r + 7, g + 3, b + 3))
for x, y in [(25, 221), (285, 274), (61, 332), (248, 390)]:
    r, g, b, _ = room.getpixel((x, y))
    draw.line([(x - 13, y + 2), (x - 5, y), (x + 4, y), (x + 9, y + 1), (x + 17, y + 1)], fill=(r - 10, g - 5, b - 3))
    draw.line((x - 5, y + 2, x + 5, y + 2), fill=(r - 13, g - 6, b - 4))
draw.polygon([(283, 105), (319, 118), (319, 129), (279, 110)], fill='#5b3b39')

# Plug and cord along the desk's back edge.
draw.rectangle((285, 82, 297, 93), fill='#362936')
draw.line((286, 82, 295, 82), fill='#8a6251')
draw.rectangle((288, 85, 294, 89), fill='#251f2a')
draw.line([(291, 89), (291, 109), (288, 115), (274, 116), (267, 121), (267, 125), (284, 130), (305, 130), (314, 136), (319, 136)], fill='#372b2e', width=2)
draw.line([(294, 109), (289, 115), (274, 115)], fill='#83604d')

# Desk lamp.
shadow(room, [((14, 121, 91, 143), 30), ((29, 123, 78, 140), 46)])
draw.ellipse((26, 121, 68, 135), fill='#3b3334')
draw.ellipse((26, 119, 66, 132), fill='#665549')
draw.arc((27, 120, 65, 132), 200, 321, fill='#af8962')
draw.ellipse((39, 122, 54, 129), fill='#4d4038')
# Fixed amber housing. The Android scene rotates the reflector inside it.
for x,y,w,h,color in [
    (-12,-4,24,5,'#443b39'),(-10,-5,20,3,'#a78562'),(-4,-18,8,14,'#5c4941'),
    (-3,-18,2,13,'#c7996a'),(-12,-20,24,4,'#4b3b39'),(-11,-44,22,24,'#66493f'),
    (-13,-41,26,19,'#7f5c4e'),(-10,-42,20,21,'#9b7055'),(-7,-44,14,2,'#c3a47c'),
    (-12,-23,24,2,'#d5aa78'),(-6,-39,12,14,'#d39a64'),(-2,-38,4,14,'#f7cc84'),
    (-10,-39,1,11,'#ead2ad')]:
    draw.rectangle((46+x,124+y,46+x+w-1,124+y+h-1),fill=color)
draw.line([(33, 131), (21, 139), (10, 139), (3, 134), (0, 134)], fill='#453236', width=2)

# Plant in a fluted terracotta planter.
shadow(room, [((242, 132, 294, 148), 36), ((246, 135, 280, 146), 40)])
draw.polygon([(247, 119), (276, 119), (272, 141), (268, 145), (253, 145), (249, 141)], fill='#573b3c')
draw.polygon([(248, 121), (273, 121), (269, 142), (255, 143), (252, 139)], fill='#9c5e4d')
draw.polygon([(249, 122), (259, 122), (259, 143), (255, 142), (252, 139)], fill='#bc7c59')
for x in (255, 260, 265, 269):
    draw.line((x, 126, x, 140), fill='#955748' if x < 259 else '#754941')
draw.ellipse((245, 113, 277, 125), fill='#c78560')
draw.ellipse((248, 114, 274, 121), fill='#493835')
for coords in [[(262, 119), (262, 93), (252, 79)], [(262, 108), (273, 96), (279, 83)], [(259, 105), (249, 98), (237, 96)], [(264, 112), (278, 106), (290, 106)], [(262, 100), (268, 81), (263, 73)]]:
    draw.line(coords, fill='#7d8258', width=2)
for points, color, vein in [
    ([(254, 86), (248, 85), (241, 77), (241, 69), (247, 71), (254, 77)], '#52644d', [(243, 72), (254, 86)]),
    ([(268, 87), (262, 80), (261, 70), (265, 66), (270, 72), (272, 80)], '#738057', [(265, 71), (268, 87)]),
    ([(272, 97), (273, 86), (280, 79), (287, 78), (284, 87), (279, 94)], '#536b54', [(284, 81), (273, 96)]),
    ([(251, 99), (242, 101), (234, 96), (231, 92), (241, 91), (248, 94)], '#687752', [(234, 94), (251, 99)]),
    ([(277, 107), (282, 101), (290, 100), (297, 104), (291, 109), (283, 110)], '#566d52', [(280, 106), (294, 104)]),
    ([(261, 111), (254, 109), (251, 104), (252, 100), (258, 103)], '#819060', [(254, 104), (261, 111)]),
]:
    draw.polygon(points, fill=color)
    draw.line(vein, fill='#929462')
room.save(output)

# Four matching panes share identical mullions, branches and skyline.
pane = room.crop((128, 16, 261, 78))
strip = Image.new('RGBA', (pane.width * 4, pane.height))
strip.paste(pane, (0, 0))
from PIL import ImageColor
for index, (bands, sun, mountains, building) in enumerate([
    (['#827998','#a8879c','#ca99a2','#e4ad9e','#efc6a2','#f6dcb2'],(26,31),'#817688','#685e70'),
    (['#659dbe','#75afcb','#85bdd4','#97ccdc','#aad8e1','#bfe3e3'],(72,12),'#7695a2','#536e80'),
    (['#67648a','#907292','#b77b8e','#db8c86','#eea078','#f6b775'],(106,36),'#76647c','#554b67')
],1):
    layer = pane.copy()
    sky_pixels = {ImageColor.getrgb(col) for col in sky + ['#dcc9aa','#a4a0ae','#666078','#585770']}
    for y in range(layer.height):
        for x in range(layer.width):
            rgb = pane.getpixel((x,y))[:3]
            if rgb in sky_pixels:
                color = bands[min(5,y//10)]
                if (x-sun[0])**2+(y-sun[1])**2<26: color='#ffdfaa'
                elif (9<x<29 and y==24) or (88<x<106 and y==18): color='#eee1ce'
            elif rgb in [(60,69,95),(48,54,78)]: color=mountains
            elif rgb in [(37,43,67),(186,141,102),(119,102,119),(155,122,109)]: color=building
            else: continue
            layer.putpixel((x,y),ImageColor.getrgb(color)+(255,))
    strip.paste(layer,(index*pane.width,0))
strip.save(output.with_name('studio-window.png'))
