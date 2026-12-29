import json, struct, sys, unicodedata, re
from pathlib import Path
data=json.load(open(sys.argv[1]))
v=data['model']['vocab']
b=list(range(33,127))+list(range(161,173))+list(range(174,256))
b+=[i for i in range(256) if i not in b]
assert all(v[chr(i)]==k for k,i in enumerate(b[:188]))
assert v['user']==872 and v['assistant']==77091
with open('phone/src/main/assets/qwen/bpe.bin','wb') as f:
    for i in range(256): f.write(struct.pack('>i',b.index(i)))
    for merge in data['model']['merges']:
        a,c=merge.split(' ') if isinstance(merge,str) else merge
        f.write(struct.pack('>iii',v[a],v[c],v[a+c]))
