import sys
from PIL import Image
i=Image.open(sys.argv[1]).convert('RGB'); w,h=i.size; i=i.crop((0,0,w,h*2//5)); print(sum(1 for r,g,b in i.getdata() if r>235 and 45<g<75 and 45<b<75))
