"""Renders the Dumbify ripple wallpaper. Usage: python3 wallpaper.py OUTPUT_FOLDER [theme]

Themes: ripple, ember, moss, ink."""
import sys
# base colour ramp as red, green and blue stops (dark to light), warm light, its glint, cool light, floor
THEMES = {
    'ripple': (([2,3,7,20,70],[14,34,72,128,190],[24,48,92,146,196]), (238,108,76), (255,196,120), (60,110,210), (5,34,45)),
    'ember': (([20,44,92,150,214],[8,14,30,62,122],[10,18,32,48,84]), (255,170,96), (255,214,150), (60,96,150), (36,14,16)),
    'moss': (([4,10,28,72,136],[18,38,74,124,176],[14,28,48,80,120]), (226,178,96), (255,226,160), (30,120,140), (8,28,20)),
    'ink': (([8,18,40,86,150],[10,20,43,90,154],[12,23,47,96,160]), (196,204,214), (240,244,250), (70,84,104), (14,16,20)),
}
name = sys.argv[2] if len(sys.argv) > 2 else 'ripple'
ramp, warm_light, glint, cool, floor = THEMES[name]
import numpy as np
from PIL import Image, ImageFilter
W,H,S=572,1075,2
y,x=np.mgrid[0:H*S,0:W*S]/S
u=x+34*np.sin(y/160+.6)+16*np.sin(y/83+x/190); w=y+40*np.sin(x/180+1.1)
d=np.hypot(x-352+10*np.sin(y/90),(y-545)*1.2)
h=20*np.sin(u/120+w/210)+16*np.sin(w/110-u/260+1.7)+16.5*np.sin(d/21.5)*np.exp(-d/330)*np.clip(d/60,0,1)**1.5
gy,gx=np.gradient(h,1/S)
def ss(a,b,t): t=np.clip((t-a)/(b-a),0,1); return t*t*(3-2*t)
a=np.tanh((gx*.35-gy*.9)*1.1); b=np.tanh((gx*.95+gy*.45)*1.25); c=np.tanh((-gx*.8+gy*.7)*1.2)
base=np.stack([np.interp(a,[-1,-.45,0,.5,1],k) for k in ramp],-1)
def add(im,col,m): return 255-(255-im)*(1-np.array(col)/255*m[...,None])
warm=ss(.12,.95,b)*(.45+.75*y/H)
im=base*(1-.55*warm[...,None]); im=add(im,warm_light,np.clip(warm,0,1)*.92)
im=add(im,glint,ss(.6,1,b)*.2)
im=add(im,cool,ss(.2,1,c)*.25)
im=add(im,(230,255,250),ss(.72,1,a)*.12)
im*= (1-.35*ss(330,0,y))[...,None]
im=im*.94+np.array(floor)*.06
im+=np.random.default_rng(1).normal(0,1.5,im.shape)
Image.fromarray(np.clip(im,0,255).astype('uint8')).save(sys.argv[1]+'/wall_'+name+'.jpg',quality=90)
# A blurred copy, sampled by the glass shader so the phone never blurs live.
wall = Image.open(sys.argv[1] + '/wall_' + name + '.jpg')
wall.filter(ImageFilter.GaussianBlur(26)).resize((W, H), Image.LANCZOS).save(sys.argv[1] + '/wall_' + name + '_soft.jpg', quality=92)
