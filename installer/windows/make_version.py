"""Stamp a release version into the app (lumentv/_version.py) and the Windows .exe (version_info.txt).

Usage: python windows/make_version.py 1.2.3     (run from installer/)
"""
import os
import sys

v = sys.argv[1].lstrip("v")
major, minor, patch = (int(x) for x in v.split(".")[:3])
here = os.path.dirname(os.path.abspath(__file__))

with open(os.path.join(here, "..", "lumentv", "_version.py"), "w", encoding="utf-8") as f:
    f.write(f'__version__ = "{v}"\n')

with open(os.path.join(here, "version_info.txt"), "w", encoding="utf-8") as f:
    f.write(f"""VSVersionInfo(
  ffi=FixedFileInfo(filevers=({major}, {minor}, {patch}, 0), prodvers=({major}, {minor}, {patch}, 0),
                    mask=0x3f, flags=0x0, OS=0x40004, fileType=0x1, subtype=0x0, date=(0, 0)),
  kids=[
    StringFileInfo([StringTable('040A04B0', [
      StringStruct('CompanyName', 'LINXKLAWYT'),
      StringStruct('FileDescription', 'Lumen TV'),
      StringStruct('FileVersion', '{v}'),
      StringStruct('InternalName', 'LumenTV'),
      StringStruct('LegalCopyright', 'MIT License. (c) 2026 LINXKLAWYT'),
      StringStruct('OriginalFilename', 'LumenTV.exe'),
      StringStruct('ProductName', 'Lumen TV'),
      StringStruct('ProductVersion', '{v}')])]),
    VarFileInfo([VarStruct('Translation', [0x040A, 1200])])
  ]
)
""")
print("version", v)
