import sys
import zipfile

src, dst, dex = sys.argv[1], sys.argv[2], sys.argv[3]

with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w") as zout:
    for item in zin.infolist():
        name = item.filename.replace("\\", "/")
        data = zin.read(item.filename)
        zi = zipfile.ZipInfo(name, item.date_time)
        zi.compress_type = item.compress_type
        zi.external_attr = item.external_attr
        zi.internal_attr = item.internal_attr
        zi.create_system = item.create_system
        zi.flag_bits = item.flag_bits & ~0x08
        zout.writestr(zi, data)
    zout.write(dex, "classes.dex")
print("rewrote", dst)
