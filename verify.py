"""Read traces from the standalone uninstrumented APK. Select the library by APK, not by trial label."""
from pathlib import Path
from collections import Counter
import re,sys,csv
def fields(s): return dict(re.findall(r'(\w+)=([^ ]+)',s))
def analyze(path):
    lines=path.read_text().splitlines()
    assert sum(' suite=done' in s for s in lines)==1, path
    assert not any(re.search(' invalid=| error=| audioError=|FATAL EXCEPTION',s) for s in lines),path
    assert sum(' end=' in s for s in lines)==12
    for l in lines:
        if 'I/CutLab' not in l: continue
        m=fields(l)
        if 'seek' in m:
            k=m['id']
            flag,block,step=k.split('-')[1:]
            target,marker,pts=(3500,120,3500000) if step=='cross' else (3966,134,3966666)
            assert int(m['seek'])==target
            ready=start=None
            samples=[]
        if 'ready' in m: ready=m
        if 'start' in m: start=m
        if ' samples=' in l:
            samples.extend(tuple(map(int,s.split(','))) for s in l.split(' samples=')[1].split())
        if 'end' not in m:continue
        assert start['id']==ready['id']==k==m['id']
        assert int(ready['actual'])==int(ready['expected'])==marker
        assert int(start['start'])==target and int(start['base'])==pts
        assert m['requested']=='true' and int(m['end'])>=2490
        tail=[s for s in samples if s[0]>=int(m['end'])-1000]
        tail.append(tuple(int(m[f]) for f in ('end','pos','state','audio')))
        span=tail[-1][0]-tail[0][0]
        gap=max((b[0]-a[0] for a,b in zip(tail,tail[1:])),default=1000)
        flat=len(set(r[1] for r in tail))==1
        status='insufficient sampling' if span<800 or gap>200 else 'stalled' if flat and all(r[2]==2 for r in tail) else 'advanced' if not flat and int(m['pos'])>4500 and m['state']=='3' else 'other'
        yield [path.stem,flag,block,step,target,m['pos'],m['state'],span,gap,status]
with open('comparison.csv','w',newline='') as f:
    w=csv.writer(f)
    w.writerow('run perStream block step startMs endMs endState tailSpanMs maxGapMs result'.split())
    for a in sys.argv[1:]:
        rows=list(analyze(Path(a)))
        assert len(rows)==len(set((r[2],r[3]) for r in rows))==12
        print(a,dict(Counter(r[-1] for r in rows)), 'returns',dict(Counter(r[-1] for r in rows if r[3]=='return')))
        w.writerows(rows)
