import numpy as n,subprocess
for j in range(2):
 d=[.32,.26][j]
 t=n.arange(int(44100*d*64))/44100
 a=t*0
 for i in range(64):
  x=t-i*d
  root= [48,45,41,43][(i//8+j)%4]+j*5
  for note,vol in [(root-12,.3 if i%4==0 else 0),(root+[12,19,24,19,15 if root==45 else 16,19,26,24][(i+j*3)%8],.18)]:
   a+=vol*n.sin(x*2*n.pi*440*2**((note-69)/12))*n.exp(-abs(x)*4)*n.clip(x*150,0,1)
 a*=n.clip(t[-1]-t,0,1)
 subprocess.run(['ffmpeg','-loglevel','error','-f','f32le','-ar','44100','-i','-','assets/'+str(j)+'.mp3'],input=a.astype('f').tobytes())
