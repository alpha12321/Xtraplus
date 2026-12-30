"""Prints the centre of a view, from the activity's view tree on stdin."""
import re,sys
want=sys.argv[1]; stack=[]
for line in sys.stdin:
    m=re.match(r'( *)([\w.$]+)\{\w+ (\S)\S* \S+ (-?\d+),(-?\d+)-(-?\d+),(-?\d+)(.*)',line)
    if not m: continue
    d=len(m[1]); l,t,r,b=map(int,m.group(4,5,6,7))
    while stack and stack[-1][0]>=d: stack.pop()
    x,y,vis=(stack[-1][1],stack[-1][2],stack[-1][3]) if stack else (0,0,True)
    ax,ay,v=x+l,y+t,vis and m[3]=='V'; stack.append((d,ax,ay,v))
    if re.search(r'app:id/%s\}'%re.escape(want),m[8]) and want!='progressBar' or (want=='progressBar' and 'MutedTimeBar' in m[2]):
        if r>l and b>t: print(ax+(r-l)//2,ay+(b-t)//2,ax,ax+(r-l),int(v)); break
