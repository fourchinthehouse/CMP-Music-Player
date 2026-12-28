"""Inspect actual DEX references after D8/R8, including Java method backports."""
from pathlib import Path
import json
import struct
import zipfile
import sys

ROOT = Path(__file__).resolve().parents[1]
apk = Path(sys.argv[1]) if len(sys.argv)>1 else ROOT/'app/build/outputs/apk/debug/app-debug.apk'

def methods(data):
    def u2(p): return struct.unpack_from('<H',data,p)[0]
    def u4(p): return struct.unpack_from('<I',data,p)[0]
    def string(p):
        while data[p]&128: p+=1
        p+=1
        return data[p:data.index(b'\0',p)].decode('utf-8','replace')
    strings=[string(u4(u4(60)+i*4)) for i in range(u4(56))]
    types=[strings[u4(u4(68)+i*4)] for i in range(u4(64))]
    protos=[]
    for i in range(u4(72)):
        p=u4(76)+i*12; args=u4(p+8)
        parameters='' if args==0 else ''.join(types[u2(args+4+k*2)] for k in range(u4(args)))
        protos.append('('+parameters+')'+types[u4(p+4)])
    for i in range(u4(88)):
        p=u4(92)+i*8
        yield types[u2(p)],strings[u4(p+4)],protos[u2(p+2)]

with zipfile.ZipFile(apk) as z:
    references=set()
    for name in z.namelist():
        if name.endswith('.dex'): references.update(methods(z.read(name)))
    # These Kotlin data-class calls need D8 backports below Android 7.
    forbidden={('Ljava/lang/Boolean;','hashCode','(Z)I'),('Ljava/lang/Integer;','hashCode','(I)I'),
               ('Ljava/lang/Double;','hashCode','(D)I'),
               ('Ljava/lang/Float;','hashCode','(F)I'),('Ljava/lang/Long;','hashCode','(J)I'),
               ('Landroid/widget/Switch;','setThumbTintList','(Landroid/content/res/ColorStateList;)V'),
               ('Landroid/widget/Switch;','setTrackTintList','(Landroid/content/res/ColorStateList;)V')}
    found=sorted(references&forbidden)
    report={'apk':apk.name,'bytes':apk.stat().st_size,'dex_method_references':len(references),
            'unguarded_incompatible_calls':found,'java_hashcode_backports_verified':not any(x[0].startswith('Ljava') for x in found)}
    (ROOT/'dist/apk-inspection.json').write_text(json.dumps(report,indent=2),encoding='utf-8')
    print(json.dumps(report,indent=2))
    assert not found,'Incompatible references remain in the APK'
