"""Exercise the exact delivered neural graphs with synthetic photograph-like pixels."""
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw
from collections import deque
import onnxruntime as ort
from tflite_runtime.interpreter import Interpreter

models = Path("app/src/main/assets/models")
side = 512
y,x = np.mgrid[:side,:side]
background = np.stack([100+35*np.sin(x/21), 155+25*np.cos(y/34), 185+20*np.sin((x+y)/60)],axis=-1).clip(0,255).astype(np.uint8)
object_mask = ((x-260)/65)**2+((y-260)/88)**2 <= 1
rgb = background.copy()
rgb[object_mask] = [222,42,34]
seg = Interpreter(model_path=str(models/"magic_touch.tflite"),num_threads=2)
seg.allocate_tensors()
inp, out = seg.get_input_details()[0], seg.get_output_details()[0]
assert tuple(inp["shape"]) == (1,512,512,4) and inp["dtype"] == np.float32, inp
assert tuple(out["shape"]) in ((1,512,512,1),(1,512,512,2)) and out["dtype"] == np.float32, out
data = np.zeros((1,side,side,4),dtype=np.float32)
data[0,:,:,:3]=rgb.astype(np.float32)/255
data[0,260,260,3]=1
seg.set_tensor(inp["index"],data)
seg.invoke()
logits=seg.get_tensor(out["index"])
assert np.isfinite(logits).all() and float(logits.std())>0
def get_foreground(logits):
    scores=logits[0,:,:,1]-logits[0,:,:,0] if logits.shape[-1]==2 else logits[0,:,:,0]
    probability=logits.shape[-1]==1 and scores.min()>=-.001 and scores.max()<=1.001
    threshold=.5 if probability else 0
    print("MagicTouch actual confidence range",float(scores.min()),float(scores.max()),"threshold",threshold,flush=True)
    return scores>threshold
positive=get_foreground(logits)
print("PASS: MagicTouch exact graph CPU inference; foreground pixels",int(positive.sum()),"tap selected",bool(positive[260,260]),flush=True)
options=ort.SessionOptions()
options.intra_op_num_threads=2
options.inter_op_num_threads=1
session=ort.InferenceSession(str(models/"migan_pipeline_v2.onnx"),sess_options=options,providers=["CPUExecutionProvider"])
assert {i.name for i in session.get_inputs()}=={"image","mask"}
image=np.ascontiguousarray(rgb.transpose(2,0,1)[None,:,:,:])
mask=np.where(object_mask,0,255).astype(np.uint8)[None,None]
result=session.run(None,{"image":image,"mask":mask})[0]
assert result.shape==image.shape and result.dtype==np.uint8, (result.shape,result.dtype)
changed=np.any(result[0].transpose(1,2,0)!=rgb,axis=-1)
assert changed[object_mask].mean()>.8,"The neural graph did not change the selected pixels"
assert np.isfinite(result).all()
print("PASS: MI-GAN exact graph CPU inference; pixels changed inside mask",int(changed[object_mask].sum()),flush=True)


# CC0 photo: Rachel Michetti / Pikolo Espresso Bar, skimage.data.coffee().
# The same letterbox and one-hot point preprocessing used by Android.
photo=np.asarray(Image.open("/tmp/tk-ai-coffee.png").convert("RGB"))
h,w=photo.shape[:2]
sw,sh=round(w*min(512/w,512/h)),round(h*min(512/w,512/h))
ox,oy=(512-sw)//2,(512-sh)//2
fit=np.asarray(Image.fromarray(photo).resize((sw,sh),Image.Resampling.BILINEAR))
fit=np.pad(fit,((oy,512-sh-oy),(ox,512-sw-ox),(0,0)),mode="edge")
tapx,tapy=ox+round(.53*(sw-1)),oy+round(.48*(sh-1))
data.fill(0)
data[0,:,:,:3]=fit/255.0
data[0,tapy,tapx,3]=1.0
seg.set_tensor(inp["index"],data)
seg.invoke()
logits=seg.get_tensor(out["index"])
foreground=get_foreground(logits)
foreground[:oy,:]=False;foreground[oy+sh:,:]=False
foreground[:,:ox]=False;foreground[:,ox+sw:]=False
ys,xs=np.nonzero(foreground)
assert len(xs)>0,"No object predicted on real photograph"
distance=(xs-tapx)**2+(ys-tapy)**2
nearest=int(distance.argmin())
print("Real-photo selection tap distance",int(distance[nearest]),"foreground pixels",len(xs),"tap confidence",logits[0,tapy,tapx].tolist(),flush=True)
assert distance[nearest]<=49,"No foreground near the tapped point"
q=deque([(int(ys[nearest]),int(xs[nearest]))])
selected=np.zeros_like(foreground)
selected[q[0]]=True
while q:
    yy,xx=q.popleft()
    for Y in range(max(0,yy-1),min(512,yy+2)):
        for X in range(max(0,xx-1),min(512,xx+2)):
            if foreground[Y,X] and not selected[Y,X]:
                selected[Y,X]=True;q.append((Y,X))
assert 8<=selected.sum()<sw*sh*.75,"Unexpected real-photo selection size"
selected=np.asarray(Image.fromarray((selected[oy:oy+sh,ox:ox+sw]*255).astype(np.uint8)).resize((w,h),Image.Resampling.NEAREST))>0
# Eight-pixel square dilation matching the default editor's edge margin.
from PIL import ImageFilter
expanded=np.asarray(Image.fromarray((selected*255).astype(np.uint8)).filter(ImageFilter.MaxFilter(17)))>0
photoin=np.ascontiguousarray(photo.transpose(2,0,1)[None])
photomask=np.where(expanded,0,255).astype(np.uint8)[None,None]
output=session.run(None,{"image":photoin,"mask":photomask})[0][0].transpose(1,2,0)
processed=photo.copy()
processed[expanded]=output[expanded]
assert np.array_equal(processed[~expanded],photo[~expanded])
assert np.any(processed[expanded]!=photo[expanded])
overlay=photo.copy()
overlay[selected]=(overlay[selected]*.46+np.array([121,174,255])*.54).astype(np.uint8)
comparison=Image.new("RGB",(w*3,h+38),(24,35,50))
draw=ImageDraw.Draw(comparison)
for i,(title,frame) in enumerate([("Original",photo),("Automatic selection",overlay),("MI-GAN result",processed)]):
    draw.text((i*w+10,10),title,fill="white")
    comparison.paste(Image.fromarray(frame),(i*w,38))
comparison.save("/tmp/tk-ai-comparison.png")
print("PASS: actual CC0 photograph automatic selection and MI-GAN reconstruction; selection pixels",int(selected.sum()),flush=True)
