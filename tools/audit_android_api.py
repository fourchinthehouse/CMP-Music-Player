"""List references newer than API 21 for manual guard review. This is NOT Android Lint."""
from pathlib import Path
import json
import struct
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
API = ROOT / '.tools/sdk/platforms/android-35/data/api-versions.xml'
CLASSES = ROOT / 'app/build/tmp/kotlin-classes/debug'

def read_class(path):
    data = path.read_bytes()
    p = 8
    def u2():
        nonlocal p
        n = struct.unpack_from('>H', data, p)[0]; p += 2
        return n
    def u4():
        nonlocal p
        n = struct.unpack_from('>I', data, p)[0]; p += 4
        return n
    count = u2(); cp = [None] * count; i = 1
    while i < count:
        tag = data[p]; p += 1
        if tag == 1:
            n = u2(); cp[i] = data[p:p+n].decode('utf-8', 'replace'); p += n
        elif tag in (7, 8, 16, 19, 20): cp[i] = (tag, u2())
        elif tag in (9, 10, 11, 12, 17, 18): cp[i] = (tag, u2(), u2())
        elif tag in (3, 4): p += 4
        elif tag in (5, 6): p += 8; i += 1
        elif tag == 15: p += 3
        else: raise ValueError(f'{path}: constant pool tag {tag}')
        i += 1
    def cname(index): return cp[cp[index][1]] if index else None
    u2(); name = cname(u2()); parent = cname(u2())
    for _ in range(u2()): u2()
    members = set()
    for kind in ('field', 'method'):
        for _ in range(u2()):
            u2(); n = cp[u2()]; descriptor = cp[u2()]
            members.add((kind, n + descriptor if kind == 'method' else n))
            for _ in range(u2()): u2(); size = u4(); p += size
    refs = []
    for item in cp:
        if isinstance(item, tuple) and item[0] in (9, 10, 11):
            nt = cp[item[2]]; kind = 'field' if item[0] == 9 else 'method'
            member = cp[nt[1]] + (cp[nt[2]] if kind == 'method' else '')
            refs.append((cname(item[1]), kind, member))
    return name, parent, members, refs

def main():
    api = {n.attrib['name']: n for n in ET.parse(API).getroot().findall('class')}
    local = {}
    for path in CLASSES.rglob('*.class'):
        name, parent, members, refs = read_class(path)
        local[name] = (parent, members, refs)
    def since(owner, kind, member, seen=None):
        seen = set() if seen is None else seen
        if owner in seen: return None
        seen.add(owner)
        if owner in local:
            parent, members, _ = local[owner]
            return None if (kind, member) in members else since(parent, kind, member, seen)
        node = api.get(owner)
        if node is None: return None
        baseline = int(node.attrib.get('since', '1'))
        for child in node.findall(kind):
            if child.attrib['name'] == member: return max(baseline, int(child.attrib.get('since', str(baseline))))
        for parent in list(node.findall('extends')) + list(node.findall('implements')):
            found = since(parent.attrib['name'], kind, member, seen)
            if found is not None: return max(baseline, found)
        return baseline if baseline > 21 else None
    findings = {}
    for caller, (_, _, refs) in local.items():
        for owner, kind, member in refs:
            level = since(owner, kind, member)
            if level and level > 21:
                key = (level, owner, kind, member)
                findings.setdefault(key, set()).add(caller)
    report = [dict(since=k[0], owner=k[1], kind=k[2], member=k[3], callers=sorted(v)) for k,v in sorted(findings.items())]
    output = ROOT / 'dist/android-api-review.json'
    output.parent.mkdir(exist_ok=True)
    output.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
    print(f'{len(local)} classes inspected; {len(report)} post-21 references require manual guard review.')
    for item in report: print(f"API {item['since']}: {item['owner']}.{item['member']}")

if __name__ == '__main__': main()
