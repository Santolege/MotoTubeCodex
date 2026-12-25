import ctypes as c
from pathlib import Path
dll=c.CDLL(str(Path(__file__).resolve().parent / 'build' / 'native' / 'moto.dll'))
n=0
def test(name,args,want):
 global n
 f=getattr(dll,'Java_com_mototube_app_ui_MotoCore_'+name)
 f.argtypes=[c.c_void_p,c.c_void_p]+[c.c_int]*len(args)
 if name in ['milestone','reactions']:f.argtypes=[c.c_void_p,c.c_void_p,c.c_longlong]+[c.c_int]*(len(args)-1)
 assert f(None,None,*args)==want
 n+=1
for l in [0,1,4,5,6,49,50,51,10000000000]:
 test('reactions',[l],min(l,5))
 for flag in (0,1):test('milestone',[l,flag],int(l>=50 and not flag))
for a,b in [((0,1),66),((0,22),83),((2,10),125),((3,1),200),((0,75),200)]:test('budget',a,b)
for a,b in [((0,0,0,-2),0),((1,0,0,3),2),((0,1,0,1),1),((0,0,1,2),2),((0,0,0,2),1)]:test('voice',a,b)
print(n,'passed')
