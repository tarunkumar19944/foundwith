"""The video for Google Play's call log review: how WhoHas asks for the call log, and what it is used for.

    python3 infra/play/video/film.py look|render <demo-out of the Demo video run> <folder for the result> [scenes]

The recordings (private Test Lab bucket) show a test sign-in code between "code-typed" and "signed-in" in
marks.txt: never use that part. The times below fit the run of 23 December 2026. Needs OpenCV, Pillow, ffmpeg.
"""
import cv2, os, subprocess, sys, numpy as np
from PIL import Image, ImageDraw, ImageFont
F=os.path.join(os.path.dirname(os.path.abspath(__file__)),'../../../android/app/src/main/res/font/atkinson_hyperlegible_next_')
font=lambda w,s: ImageFont.truetype(F+w+'.ttf',s)
W,H,FPS=1920,1080,30
INK,BLUE,GREY,PAGE=(5,5,5),(8,98,245),(62,65,71),(240,242,245)
PX,PY,PW,PH=208,40,462,1000; TOP=62; SC=PW/1080                 # the phone's screen on the page; its status bar is cut
D=os.path.join(sys.argv[2],'part-%d.mp4'); OUT=os.path.join(sys.argv[3],'out')
def wrap(d,text,f,width):
    out=[]
    for part in text.split('\n'):
        line=''
        for w in part.split(' '):
            t=(line+' '+w).strip()
            if d.textlength(t,font=f)<=width or not line: line=t
            else: out.append(line); line=w
        out.append(line)
    return out
def page(step,title,body,phone=True):
    im=Image.new('RGB',(W,H),PAGE); d=ImageDraw.Draw(im)
    if phone: d.rounded_rectangle((PX-14,PY-14,PX+PW+13,PY+PH+13),50,fill=(17,17,17))
    x,w=(830,960) if phone else (200,1520)
    ft,fb,fs=font('bold',70 if phone else 96),font('regular',40),font('bold',36)
    tl=wrap(d,title,ft,w); bl=wrap(d,body,fb,w) if body else []
    th,bh=int(ft.size*1.1),int(fb.size*1.42)
    total=(64 if step else 0)+th*len(tl)+(34+bh*len(bl) if bl else 0); y=(H-total)//2
    if step: d.text((x,y),step,font=fs,fill=BLUE); y+=64
    for l in tl: d.text((x,y),l,font=ft,fill=INK); y+=th
    y+=34
    for l in bl: d.text((x,y),l,font=fb,fill=GREY); y+=bh
    if not phone: d.text((x,96),'Who',font=font('bold',52),fill=INK); d.text((x+d.textlength('Who',font=font('bold',52)),96),'Has',font=font('bold',52),fill=BLUE)
    return cv2.cvtColor(np.array(im),cv2.COLOR_RGB2BGR)
R=36; yy,xx=np.mgrid[0:R,0:R]; corner=(((xx-R+.5)**2+(yy-R+.5)**2)>R*R)
def put(bg,scr,tap=None,k=0.0):
    out=bg.copy(); s=cv2.resize(scr[TOP:],(PW,PH),interpolation=cv2.INTER_AREA)
    if tap:                                       # where the finger is, just before the screen answers
        ov=s.copy(); c=(int(tap[0]*SC),int((tap[1]-TOP)*SC)); r=int(34-8*k); a=0.45*min(1,k*5+.2)
        cv2.circle(ov,c,r,(245,98,8),-1,cv2.LINE_AA); s=cv2.addWeighted(ov,a,s,1-a,0); cv2.circle(s,c,r,(255,255,255),3,cv2.LINE_AA)
    for fy in (0,1):
        for fx in (0,1):
            m=corner[::-1] if fy else corner; m=m[:,::-1] if fx else m
            y=PH-R if fy else 0; x=PW-R if fx else 0; s[y:y+R,x:x+R][m]=17
    out[PY:PY+PH,PX:PX+PW]=s; return out
# The recording used another test number: hidden, so nobody types it instead of the one in App access.
HIDE={1:[(0,15.58,(300,464,616,528)),(15.58,99,(372,350,782,410))],2:[(0,23.0,(645,545,995,606))],3:[]}
def cover(scr,t,n):
    for a,b,(x0,y0,x1,y1) in HIDE[n]:
        if a<=t<b:
            scr=scr.copy(); r=scr[y0:y1,x0:x1]; small=cv2.resize(r,((x1-x0)//26,3),interpolation=cv2.INTER_AREA)
            scr[y0:y1,x0:x1]=cv2.GaussianBlur(cv2.resize(small,(x1-x0,y1-y0),interpolation=cv2.INTER_LINEAR),(0,0),6)
    return scr
class Clip:
    """The picture on the phone's screen at a moment (the recordings only hold changes)."""
    def __init__(s,n):
        c=cv2.VideoCapture(D%n); s.t=[]; s.f=[]; s.n=n
        while True:
            ok,f=c.read()
            if not ok: break
            s.t.append(c.get(0)/1000); s.f.append(f)
    def at(s,t): return max(0,int(np.searchsorted(s.t,t+1e-6))-1)
SCENES=[ # name, small label, title, body, part, [(from,to)] or seconds, {time the screen answers: (x,y)}, hold (s)
 ('00',None,'How WhoHas asks for the call log, and why','WhoHas is a caller ID app. It shows who has the number of an unknown caller.\nAndroid app: com.foundinn.paladres',None,4.6,{},0),
 ('01','Step 1 of 4','Sign in with the test number','Type the test number and the code given in App access. No SMS comes for a test number.',1,[(11.2,17.9)],{15.55:(540,674)},0),
 ('02','Step 2 of 4','The card says what is sent and who sees it. Then Android asks.','Tap Allow contacts, then Allow.',2,[(5.0,20.0)],{15.22:(540,1983),20.0:(540,1304)},0),
 ('03','Step 3 of 4','On the Call log tab, tap Allow call log','WhoHas first says what is sent, and that only the user sees it.',2,[(23.2,33.36)],{33.36:(540,1148)},0),
 ('04','Step 4 of 4','Android asks: “Allow WhoHas to access your phone call logs?”','Tap Allow. WhoHas can’t read the call log before this.',2,[(33.62,40.32)],{40.32:(540,1304)},0),
 ('05','What the call log is for','Each call shows who has the number','4 people on WhoHas have the number of the missed call. The user knows two of them.',2,[(40.5,52.6)],{52.6:(393,627)},0),
 ('06','What the call log is for','The user can ask someone they know','Ask opens WhatsApp with the question typed in. Nothing is sent by itself.',2,[(52.75,59.2)],{},0),
 ('07','WhoHas is a caller ID app','The answer comes while the phone rings','An unknown number calls. WhoHas shows who the user knows that has it.',3,[(1.5,9.0)],{},0),
 ('08','What the call log is for','A note after a missed call','The call log gives the number of the missed call, so the note can say who has it.',3,[(13.2,19.0)],{},0),
 ('09','WhoHas is a caller ID app','A caller who is on WhoHas is shown by name','It is the name the caller typed in WhoHas.',3,[(25.2,31.5)],{},0),
 ('10',None,'How WhoHas uses the call log','WhoHas looks up the user’s call numbers on its server, to show this user who called.\nOnly this user sees it. Calls never count for other people.\nCall lengths and recordings are never sent. Nothing is sold.\nPrivacy policy: whohas-app.web.app/privacy',None,7.5,{},0),
]
def frames(sc,clips):
    name,step,title,body,n,parts,taps,hold=sc; bg=page(step,title,body,n is not None)
    if n is None:
        for _ in range(int(parts*FPS)): yield bg
        return
    c=clips[n]; last=None; key=None
    for a,b in parts:
        for i in range(int(round((b-a)*FPS))):
            t=a+i/FPS; tap=None; k=0
            for at,p in taps.items():
                if at-0.8<=t<at: tap,k=p,1-(at-t)/0.8
            j=c.at(t); now=(j,tap,round(k,3))
            if now!=key: last=put(bg,cover(c.f[j],t,n),tap,k); key=now
            yield last
    for _ in range(int(hold*FPS)): yield last
if __name__=='__main__':
    os.makedirs(OUT,exist_ok=True); only=sys.argv[4:]; clips={n:Clip(n) for n in {s[4] for s in SCENES if s[4]}}
    if sys.argv[1]=='look':                       # each scene's first, middle and last picture
        rows=[]
        for sc in SCENES:
            fs=list(frames(sc,clips)); rows.append(np.hstack([cv2.resize(fs[i],(800,450),interpolation=cv2.INTER_AREA) for i in (0,len(fs)//2,len(fs)-3)]))
        cv2.imwrite(sys.argv[3]+'/look-a.png',np.vstack(rows[:6])); cv2.imwrite(sys.argv[3]+'/look-b.png',np.vstack(rows[6:])); print(sum(len(list(frames(s,clips))) for s in SCENES)/FPS,'s'); sys.exit()
    total=0
    for sc in SCENES:
        if only and sc[0] not in only: continue
        tmp=f'{OUT}/tmp-{sc[0]}.mp4'; p=subprocess.Popen(['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','rgb24','-s',f'{W}x{H}','-r',str(FPS),'-i','-','-c:v','libx264','-crf','18','-preset','veryfast','-pix_fmt','yuv420p',tmp],stdin=subprocess.PIPE)
        n=0; prev=None; raw=None
        for f in frames(sc,clips):
            if f is not prev: raw=cv2.cvtColor(f,cv2.COLOR_BGR2RGB).tobytes(); prev=f
            p.stdin.write(raw); n+=1
        p.stdin.close(); assert p.wait()==0; os.replace(tmp,f'{OUT}/s{sc[0]}.mp4'); total+=n; print(sc[0],'%.1f s'%(n/FPS),flush=True)
    open(OUT+'/list.txt','w').write(''.join(f"file 's{sc[0]}.mp4'\n" for sc in SCENES))
    subprocess.run(['ffmpeg','-v','error','-y','-f','concat','-i',OUT+'/list.txt','-c','copy','-movflags','+faststart',OUT+'/tmp-all.mp4'],check=True)
    os.replace(OUT+'/tmp-all.mp4',sys.argv[3]+'/WhoHas-call-log-permission-demo.mp4'); print('all','%.1f s'%(total/FPS))
