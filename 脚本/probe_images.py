import sys
from pypdf import PdfReader
from pypdf.generic import IndirectObject

for path in sys.argv[1:]:
    r = PdfReader(path)
    imgs = {}
    n = min(15, len(r.pages))
    for pg in r.pages[:n]:
        res = pg.get('/Resources')
        if not res: continue
        xo = res.get_object().get('/XObject')
        if not xo: continue
        for name, ref in xo.get_object().items():
            o = ref.get_object() if isinstance(ref, IndirectObject) else ref
            if o.get('/Subtype') == '/Image':
                filt = str(o.get('/Filter', ''))
                w, h = o.get('/Width'), o.get('/Height')
                key = (filt, w, h)
                imgs[key] = imgs.get(key, 0) + 1
    print('===', path.split('/')[-1], '| pages sampled:', n, '===')
    for key, cnt in list(imgs.items())[:10]:
        print('  filter=%s  size=%sx%s  count=%d' % (key[0], key[1], key[2], cnt))
