import sys, xml.etree.ElementTree as ET
def nodes():
    try: return list(ET.parse('/tmp/av-video/ui.xml').getroot().iter('node'))
    except Exception: sys.exit(1)
def centre(a):
    v=[int(x) for x in a['bounds'].replace('][',',').strip('[]').split(',')]
    return (v[0]+v[2])//2, (v[1]+v[3])//2, (v[2]-v[0])*(v[3]-v[1])
mode=sys.argv[1]
if mode=='text':                      # smallest node containing the phrase
    want=sys.argv[2].lower(); best=None
    for n in nodes():
        a=n.attrib
        hay=((a.get('text') or '')+' '+(a.get('content-desc') or '')).lower()
        if want in hay and a.get('bounds'):
            x,y,ar=centre(a)
            if best is None or ar<best[2]: best=(x,y,ar)
    if not best: sys.exit(1)
    print(best[0],best[1])
elif mode=='field':                   # the Nth real input field, not its label
    i=int(sys.argv[2]); hits=[]
    for n in nodes():
        a=n.attrib
        if 'EditText' in (a.get('class') or '') and a.get('bounds'):
            x,y,_=centre(a); hits.append((x,y))
    if len(hits)<=i: sys.exit(1)
    print(hits[i][0],hits[i][1])
