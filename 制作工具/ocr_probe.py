from rapidocr_onnxruntime import RapidOCR
from PIL import Image
import numpy as np, sys, os
ocr = RapidOCR()
BASE='App源代码/app/src/main/assets/scores'
def probe(prefix, page, crop_h=320):
    f='%s/%s/%s_%04d.webp'%(BASE,prefix,prefix,page)
    im=Image.open(f).convert('RGB')
    w,h=im.size
    top=im.crop((0,0,w,min(crop_h,h)))
    res,_=ocr(np.array(top))
    items=[(r[1], round(float(r[2]),2)) for r in (res or [])]
    print('%s p%d size=%s:'%(prefix,page,im.size))
    for t,s in items[:14]: print('   ',repr(t),s)
for a in sys.argv[1:]:
    p,pn=a.split(':'); probe(p,int(pn))
