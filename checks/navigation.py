from pathlib import Path
from xml.etree import ElementTree as ET
root = Path(__file__).resolve().parents[1] / 'app/src/main/res'
attr = '{http://schemas.android.com/apk/res/android}'
app = '{http://schemas.android.com/apk/res-auto}'
actions = [a for graph in (root/'navigation').glob('*.xml') for a in ET.parse(graph).iter('action')]
assert actions
for a in actions:
    for role, name in zip(('enterAnim','exitAnim','popEnterAnim','popExitAnim'),('forward','leave','returning','backward')):
        assert a.get(app+role) == '@animator/axis_'+name
for p in list((root/'animator').glob('axis*.xml')) + list((root/'animator').glob('nav_default*.xml')):
    incoming = 'enter' in p.stem or p.stem in ('axis_forward','axis_returning')
    props = {obj.get(attr+'propertyName'):obj for obj in ET.parse(p).getroot()}
    for name,obj in props.items():
        assert 0 < int(obj.get(attr+'duration')) <= 155
        assert (root/(obj.get(attr+'interpolator')[1:]+'.xml')).exists()
        resting = obj.get(attr+('valueTo' if incoming else 'valueFrom'))
        assert float(resting.removesuffix('dp')) == (0 if name=='translationX' else 1)
    assert int(props['alpha'].get(attr+'duration')) <= 110
for p in (root/'anim').glob('page*.xml'):
    assert max(int(obj.get(attr+'duration')) for obj in ET.parse(p).getroot()) <= 155
print(len(actions),'navigation actions checked; animation endpoints and timing checks passed')
