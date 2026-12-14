import sys
from pypdf import PdfReader

def outline_to_list(items, reader, depth=0, out=None):
    if out is None:
        out = []
    for it in items:
        if isinstance(it, list):
            outline_to_list(it, reader, depth + 1, out)
        else:
            try:
                page = reader.get_destination_page_number(it)
            except Exception:
                page = None
            out.append((depth, getattr(it, 'title', str(it)), page))
    return out

for path in sys.argv[1:]:
    print("=" * 70)
    print("FILE:", path.split("/")[-1])
    r = PdfReader(path)
    print("encrypted:", r.is_encrypted)
    print("pages:", len(r.pages))
    p0 = r.pages[0]
    print("page1 size(pt):", float(p0.mediabox.width), "x", float(p0.mediabox.height))
    try:
        ol = outline_to_list(r.outline, r)
        print("outline entries:", len(ol))
        for d, title, page in ol[:80]:
            print("  " * d + f"- {title}  -> p{page + 1 if page is not None else '?'}")
        if len(ol) > 80:
            print(f"  ... and {len(ol) - 80} more")
    except Exception as e:
        print("outline error:", repr(e))
