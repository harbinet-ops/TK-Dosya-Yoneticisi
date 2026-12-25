package com.tk.dosyoneticisi

import android.graphics.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.tasks.await
import java.io.File
import kotlin.math.*

data class BrushMark(val x:Float,val y:Float,val radius:Float,val start:Boolean=false)
object GalleryEffects {
    fun decode(file:File):Bitmap?{
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeFile(file.path,bounds)
        var sample=1
        while(max(bounds.outWidth,bounds.outHeight)/sample>2048)sample*=2
        return BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888})
    }
    fun transform(src:Bitmap,angle:Float,mirror:Boolean):Bitmap{
        val matrix=Matrix().apply{postScale(if(mirror)-1f else 1f,1f);postRotate(angle)}
        return Bitmap.createBitmap(src,0,0,src.width,src.height,matrix,true)
    }
    fun crop(src:Bitmap,ratio:Float,offsetX:Float,offsetY:Float,zoom:Float):Bitmap{
        val w0=min(src.width.toFloat(),src.height*ratio)
        val h0=w0/ratio
        val w=(w0*zoom).roundToInt().coerceIn(1,src.width)
        val h=(h0*zoom).roundToInt().coerceIn(1,src.height)
        return Bitmap.createBitmap(src,((src.width-w)*offsetX).roundToInt(),((src.height-h)*offsetY).roundToInt(),w,h)
    }
    fun adjust(src:Bitmap,brightness:Float,contrast:Float,saturation:Float,warmth:Float):Bitmap{
        val sat=ColorMatrix().apply{setSaturation(saturation)}
        val bias=brightness*255f+(1-contrast)*128f
        val tune=ColorMatrix(floatArrayOf(contrast,0f,0f,0f,bias+warmth*30,0f,contrast,0f,0f,bias,0f,0f,contrast,0f,bias-warmth*30,0f,0f,0f,1f,0f))
        sat.postConcat(tune)
        val out=Bitmap.createBitmap(src.width,src.height,Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src,0f,0f,Paint(Paint.ANTI_ALIAS_FLAG).apply{colorFilter=ColorMatrixColorFilter(sat)})
        return out
    }
    fun mask(width:Int,height:Int,marks:List<BrushMark>):BooleanArray{
        val b=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        val c=Canvas(b);val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.WHITE;strokeCap=Paint.Cap.ROUND;style=Paint.Style.STROKE}
        var prev:BrushMark?=null
        for(mark in marks){
            p.strokeWidth=2*mark.radius*min(width,height)
            val old=prev
            if(old!=null&&!mark.start)c.drawLine(old.x*width,old.y*height,mark.x*width,mark.y*height,p)
            else{p.style=Paint.Style.FILL;c.drawCircle(mark.x*width,mark.y*height,p.strokeWidth/2,p);p.style=Paint.Style.STROKE}
            prev=mark
        }
        val pixels=IntArray(width*height);b.getPixels(pixels,0,width,0,0,width,height);b.recycle()
        return BooleanArray(pixels.size){Color.alpha(pixels[it])>24}
    }
    /** Boundary diffusion fills small marked areas; not a generative neural model. */
    fun erase(src:Bitmap,marks:List<BrushMark>):Bitmap{
        val w=src.width;val h=src.height;val n=w*h
        val marked=mask(w,h,marks)
        val count=marked.count{it}
        require(count>0){"Önce kaldırılacak nesneyi boyayın"}
        require(count<n*0.55){"Daha küçük bir alan seçin"}
        val pix=IntArray(n);src.getPixels(pix,0,w,0,0,w,h)
        val done=BooleanArray(n){!marked[it]}
        val queued=BooleanArray(n);val queue=IntArray(count);var head=0;var tail=0
        fun neighbors(i:Int,visit:(Int)->Unit){
            val x=i%w;val y=i/w
            for(dy in -1..1)for(dx in -1..1){
                if((dx!=0||dy!=0)&&x+dx in 0 until w&&y+dy in 0 until h)visit(i+dy*w+dx)
            }
        }
        for(i in 0 until n)if(marked[i]){
            var edge=false;neighbors(i){if(done[it])edge=true}
            if(edge){queued[i]=true;queue[tail++]=i}
        }
        while(head<tail){
            val i=queue[head++];var r=0;var g=0;var b=0;var a=0;var k=0
            neighbors(i){j->if(done[j]){val p=pix[j];r+=Color.red(p);g+=Color.green(p);b+=Color.blue(p);a+=Color.alpha(p);k++}}
            if(k==0)continue
            pix[i]=Color.argb(a/k,r/k,g/k,b/k);done[i]=true
            neighbors(i){j->if(marked[j]&&!queued[j]){queued[j]=true;queue[tail++]=j}}
        }
        repeat(2){
            val previous=pix.copyOf()
            for(i in 0 until n)if(marked[i]){
                var r=Color.red(previous[i]);var g=Color.green(previous[i]);var b=Color.blue(previous[i]);var k=1
                neighbors(i){j->r+=Color.red(previous[j]);g+=Color.green(previous[j]);b+=Color.blue(previous[j]);k++}
                pix[i]=Color.argb(Color.alpha(previous[i]),r/k,g/k,b/k)
            }
        }
        return Bitmap.createBitmap(pix,w,h,Bitmap.Config.ARGB_8888)
    }
    /** Bundled on-device portrait model, not a generic background segmentation model. */
    suspend fun removePortraitBackground(src:Bitmap):Bitmap{
        val client=Segmentation.getClient(SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build())
        try{
            val result=client.process(InputImage.fromBitmap(src,0)).await()
            val mw=result.width;val mh=result.height
            val scores=FloatArray(mw*mh);val buffer=result.buffer;buffer.rewind();buffer.order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer().get(scores)
            require(scores.any{it>.5f}){"Fotoğrafta insan algılanamadı"}
            val pix=IntArray(src.width*src.height);src.getPixels(pix,0,src.width,0,0,src.width,src.height)
            for(y in 0 until src.height)for(x in 0 until src.width){
                val p=y*src.width+x
                val fx=x*(mw-1f)/max(1,src.width-1);val fy=y*(mh-1f)/max(1,src.height-1)
                val x0=fx.toInt();val y0=fy.toInt();val x1=min(x0+1,mw-1);val y1=min(y0+1,mh-1)
                val a=(scores[y0*mw+x0]*(1-(fx-x0))+scores[y0*mw+x1]*(fx-x0))*(1-(fy-y0))+(scores[y1*mw+x0]*(1-(fx-x0))+scores[y1*mw+x1]*(fx-x0))*(fy-y0)
                val alpha=(Color.alpha(pix[p])*a.coerceIn(0f,1f)).roundToInt()
                pix[p]=(pix[p] and 0x00ffffff) or (alpha shl 24)
            }
            return Bitmap.createBitmap(pix,src.width,src.height,Bitmap.Config.ARGB_8888)
        }finally{client.close()}
    }
    val skyNames=listOf("Açık mavi","Beyaz bulut","Gün batımı","Fırtına","Pembe akşam","Yıldızlı gece")
    private fun blend(a:Int,b:Int,t:Float):Int{
        val k=t.coerceIn(0f,1f)
        return Color.rgb((Color.red(a)*(1-k)+Color.red(b)*k).roundToInt(),(Color.green(a)*(1-k)+Color.green(b)*k).roundToInt(),(Color.blue(a)*(1-k)+Color.blue(b)*k).roundToInt())
    }
    fun sky(src:Bitmap,style:Int,marks:List<BrushMark>,strength:Float):Bitmap{
        val w=src.width;val h=src.height;val p=IntArray(w*h);src.getPixels(p,0,w,0,0,w,h)
        val selected=if(marks.isNotEmpty())mask(w,h,marks)else{
            val yes=BooleanArray(p.size);val queue=IntArray(p.size);var head=0;var tail=0
            fun skyLike(i:Int):Boolean{
                val col=p[i];val r=Color.red(col);val g=Color.green(col);val b=Color.blue(col)
                val max=max(r,max(g,b));val min=min(r,min(g,b))
                return (b>r+12&&b>g-8)|| (min>145&&max-min<45)
            }
            fun add(i:Int){if(!yes[i]&&i/w<h*0.78&&skyLike(i)){yes[i]=true;queue[tail++]=i}}
            for(x in 0 until w)add(x)
            while(head<tail){val i=queue[head++];if(i%w>0)add(i-1);if(i%w<w-1)add(i+1);if(i>=w)add(i-w);if(i+w<p.size)add(i+w)}
            yes
        }
        require(selected.any{it}){"Gökyüzü otomatik bulunamadı. Fırçayla gökyüzünü boyayın."}
        val colors=listOf(Color.rgb(35,103,191) to Color.rgb(174,216,249), Color.rgb(48,125,209) to Color.rgb(193,223,246),
            Color.rgb(92,65,146) to Color.rgb(255,175,83),Color.rgb(45,55,73) to Color.rgb(135,146,159),Color.rgb(94,79,152) to Color.rgb(246,164,184),Color.rgb(7,14,41) to Color.rgb(44,60,99))
        val (top,bottom)=colors[style.coerceIn(colors.indices)]
        for(i in p.indices)if(selected[i]){
            val x=(i%w).toFloat()/w;val y=(i/w).toFloat()/h
            var sky=blend(top,bottom,(y*1.4f).coerceAtMost(1f))
            val cloud=sin(x*27+y*7)+sin(x*53-y*20)*0.4f+cos(x*12+y*29)*0.7f
            if(style==1||style==2||style==3||style==4)sky=blend(sky,if(style==3)Color.rgb(92,99,114)else Color.rgb(255,240,233),((cloud-0.65f)*0.36f).coerceIn(0f,0.7f))
            if(style==5 && ((i*1103515245L+12345L) ushr 16)%1709L==0L)sky=Color.rgb(220,230,255)
            var edge=0
            if(i%w>0&&selected[i-1])edge++
            if(i%w<w-1&&selected[i+1])edge++
            if(i>=w&&selected[i-w])edge++
            if(i+w<p.size&&selected[i+w])edge++
            p[i]=blend(p[i],sky,strength*(0.5f+edge*0.125f))
        }
        return Bitmap.createBitmap(p,w,h,Bitmap.Config.ARGB_8888)
    }
}
