"""从歌页 PDF 切出几首完整歌曲做识别测试。"""
import sys
import pymupdf as fitz

pdf = sys.argv[1]
out = sys.argv[2]
doc = fitz.open(pdf)
# (名称, 起始页, 结束页 1-based, 估算页数)
songs = [
    ("我愿意", 21, 22),
    ("爱的真谛", 25, 27),
    ("耶稣我爱你", 27, 28),
]
for name, start, end in songs:
    nd = fitz.open()
    for p in range(start - 1, end):
        if p < len(doc):
            nd.insert_pdf(doc, from_page=p, to_page=p)
    path = out.rstrip('/') + '/' + name + '.pdf'
    nd.save(path)
    nd.close()
    print("created", path)
