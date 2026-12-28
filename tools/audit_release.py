"""Fail closed on private files, developer paths, unsafe flags and unexpected bundled assets."""
from pathlib import Path
import hashlib
import json
import re
import subprocess
import sys
import zipfile

root=Path(__file__).resolve().parents[1]
apk=Path(sys.argv[1])
report_path=Path(sys.argv[2])
aapt=root/'.tools/sdk/build-tools/34.0.0/aapt.exe'
issues=[]
private_patterns=[rb'C:[/\\]Users[/\\]',rb'/Users/',rb'/home/',rb'0123456789ABCDEF',
    rb'BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY',rb'AIza[0-9A-Za-z_-]{35}',rb'AKIA[A-Z0-9]{16}']
assets=[]
with zipfile.ZipFile(apk) as archive:
    for info in archive.infolist():
        name=info.filename
        if info.is_dir(): continue
        data=archive.read(name)
        if re.search(r'(?i)(?:^|/)(?:shared_prefs|databases|logs|lyrics-lab|dist|\.tools|\.git)(?:/|$)|\.(?:jks|keystore|mp3|flac|lrc|wav|log|properties\.private)$',name):
            issues.append('Private or test file: '+name)
        for pattern in private_patterns:
            if re.search(pattern,data,re.I): issues.append('Private path/identifier/secret pattern in '+name)
        if name.startswith('assets/'):
            assets.append(name)
            if name!='assets/privacy.txt' and not re.fullmatch(r'assets/stock/(flux|prism|tape|orbit)/[0-8]\.jpg',name):
                issues.append('Unexpected asset: '+name)
            if name.endswith('.jpg') and (b'Exif\x00\x00' in data or b'http://ns.adobe.com/xap/' in data):
                issues.append('Image metadata requires review: '+name)
    if len([a for a in assets if a.endswith('.jpg')])!=36: issues.append('Expected 36 stock images')

manifest=subprocess.check_output([str(aapt),'dump','xmltree',str(apk),'AndroidManifest.xml'],text=True,encoding='utf-8')
def manifest_bool(name):
    m=re.search(r'android:'+name+r'\([^\n]*?\)=\(type 0x12\)(0x[0-9a-f]+)',manifest)
    return None if not m else int(m.group(1),16)!=0
if manifest_bool('debuggable') is True: issues.append('APK is debuggable')
if manifest_bool('allowBackup') is not False: issues.append('Backup must be disabled')
if manifest_bool('usesCleartextTraffic') is not False: issues.append('Cleartext must be disabled')
permissions=subprocess.check_output([str(aapt),'dump','permissions',str(apk)],text=True,encoding='utf-8')
allowed={'READ_EXTERNAL_STORAGE','READ_MEDIA_AUDIO','FOREGROUND_SERVICE','FOREGROUND_SERVICE_MEDIA_PLAYBACK','WAKE_LOCK','INTERNET'}
found=set(re.findall(r"name='android.permission.([^']+)'",permissions))
if found!=allowed: issues.append('Unexpected or missing permissions')
badging=subprocess.check_output([str(aapt),'dump','badging',str(apk)],text=True,encoding='utf-8')
if "name='app.luma.player'" not in badging: issues.append('Unexpected application ID')
expected_version=sys.argv[3] if len(sys.argv)>3 else apk.stem.removeprefix('CMP-')
if "versionName='"+expected_version+"'" not in badging: issues.append('Unexpected release version')
if 'application-debuggable' in badging: issues.append('Debuggable badging')
report={'artifact':apk.name,'bytes':apk.stat().st_size,'sha256':hashlib.sha256(apk.read_bytes()).hexdigest(),
    'bundled_stock_images':36,'bundled_assets':len(assets),'permissions':sorted(found),
    'debuggable':manifest_bool('debuggable') or False,'backup':manifest_bool('allowBackup'),
    'cleartext':manifest_bool('usesCleartextTraffic'),'private_data_findings':issues,
    'scope':'APK content, image metadata, manifest flags and permissions; not a complete security certification.'}
report_path.write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
print(json.dumps(report,ensure_ascii=False,indent=2))
if issues: sys.exit(1)
