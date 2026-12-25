package com.tk.dosyoneticisi

import android.content.Context
import android.graphics.Bitmap
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.*

/** Actual neural inference, bundled models only. No photo or prompt is transmitted. */
object NeuralObjectTools {
    private const val SIDE=512
    private fun asset(context:Context,name:String):MappedByteBuffer =
        context.assets.openFd("models/$name").use{fd->
            FileInputStream(fd.fileDescriptor).channel.use{ch->
                ch.map(FileChannel.MapMode.READ_ONLY,fd.startOffset,fd.declaredLength)
            }
        }
    private fun threads()=Runtime.getRuntime().availableProcessors().coerceIn(1,3)

    fun select(context:Context,source:Bitmap,normalizedX:Float,normalizedY:Float):BooleanArray{
        val w=source.width;val h=source.height
        // Fit the complete frame without deforming the object, pad with edge colors.
        val scale=min(SIDE.toFloat()/w,SIDE.toFloat()/h)
        val sw=(w*scale).roundToInt().coerceIn(1,SIDE);val sh=(h*scale).roundToInt().coerceIn(1,SIDE)
        val ox=(SIDE-sw)/2;val oy=(SIDE-sh)/2
        val scaled=Bitmap.createScaledBitmap(source,sw,sh,true)
        val pixels=IntArray(sw*sh)
        scaled.getPixels(pixels,0,sw,0,0,sw,sh)
        if(scaled!==source)scaled.recycle()
        val px=(ox+normalizedX.coerceIn(0f,1f)*(sw-1)).roundToInt()
        val py=(oy+normalizedY.coerceIn(0f,1f)*(sh-1)).roundToInt()
        val input=ByteBuffer.allocateDirect(SIDE*SIDE*4*4).order(ByteOrder.nativeOrder())
        for(y in 0 until SIDE)for(x in 0 until SIDE){
            val p=pixels[(y-oy).coerceIn(0,sh-1)*sw+(x-ox).coerceIn(0,sw-1)]
            input.putFloat(((p shr 16) and 255)/255f)
            input.putFloat(((p shr 8) and 255)/255f)
            input.putFloat((p and 255)/255f)
            input.putFloat(if(x==px&&y==py)1f else 0f)
        }
        input.rewind()
        val candidates=BooleanArray(SIDE*SIDE)
        Interpreter(asset(context,"magic_touch.tflite"),Interpreter.Options().setNumThreads(threads())).use{interpreter->
            val inputTensor=interpreter.getInputTensor(0)
            val outputTensor=interpreter.getOutputTensor(0)
            check(inputTensor.dataType()==DataType.FLOAT32&&inputTensor.shape().contentEquals(intArrayOf(1,SIDE,SIDE,4))){"Otomatik seçim modeli uyumsuz."}
            val channels=outputTensor.shape().last()
            check(channels in 1..2&&outputTensor.dataType()==DataType.FLOAT32&&outputTensor.shape().contentEquals(intArrayOf(1,SIDE,SIDE,channels))){"Otomatik seçim çıktısı uyumsuz."}
            val result=ByteBuffer.allocateDirect(SIDE*SIDE*channels*4).order(ByteOrder.nativeOrder())
            interpreter.run(input,result)
            result.rewind()
            // The distributed MagicTouch graph returns a single confidence channel.
            // Also accept the two-logit shape described in the model card.
            val scores=FloatArray(SIDE*SIDE)
            for(i in scores.indices){
                val first=result.float
                scores[i]=if(channels==2)result.float-first else first
            }
            val probability=channels==1&&scores.all{it.isFinite()&&it>=-0.001f&&it<=1.001f}
            val threshold=if(probability).5f else 0f
            for(y in 0 until SIDE)for(x in 0 until SIDE){
                val i=y*SIDE+x
                candidates[i]=x in ox until ox+sw&&y in oy until oy+sh&&scores[i].isFinite()&&scores[i]>threshold
            }
        }
        val component=SelectionMask.component(candidates,SIDE,SIDE,px,py,7)
        val crop=BooleanArray(sw*sh){i->component[(i/sw+oy)*SIDE+i%sw+ox]}
        val selected=SelectionMask.count(crop)
        require(selected>=8){"Nesne algılanamadı. Nesnenin ortasına dokunun veya fırçayı kullanın."}
        require(selected<crop.size*.75){"Çok geniş alan seçildi. Başka bir noktaya dokunun veya fırçayla sınırlandırın."}
        return SelectionMask.resize(crop,sw,sh,w,h)
    }

    /** MI-GAN reconstructs masked pixels from context. Composite only the expanded mask. */
    fun remove(context:Context,source:Bitmap,selection:BooleanArray,edgeMargin:Int):Bitmap{
        val w=source.width;val h=source.height
        require(selection.size==w*h)
        val selected=SelectionMask.count(selection)
        require(selected>0){"Önce kaldırmak istediğiniz nesneyi seçin."}
        require(selected<w.toLong()*h*.67){"Daha küçük bir bölge seçin. Büyük alanları ayrı ayrı onarın."}
        val mask=SelectionMask.dilate(selection,w,h,edgeMargin.coerceIn(0,30))
        val bounds=SelectionMask.bounds(mask,w,h)?:error("Maske boş")
        val bw=bounds[2]-bounds[0];val bh=bounds[3]-bounds[1]
        // Keep meaningful surrounding context. The official graph itself crops/resizes to its 512px generator.
        val pad=max(72,max(bw,bh)/2)
        val l=(bounds[0]-pad).coerceAtLeast(0);val t=(bounds[1]-pad).coerceAtLeast(0)
        val r=(bounds[2]+pad).coerceAtMost(w);val b=(bounds[3]+pad).coerceAtMost(h)
        val pw=r-l;val ph=b-t;val n=pw*ph
        val pixels=IntArray(n)
        source.getPixels(pixels,0,pw,l,t,pw,ph)
        val rgb=ByteBuffer.allocateDirect(n*3)
        val known=ByteBuffer.allocateDirect(n)
        for(i in 0 until n){
            val p=pixels[i]
            rgb.put(i,((p shr 16) and 255).toByte());rgb.put(i+n,((p shr 8) and 255).toByte());rgb.put(i+2*n,(p and 255).toByte())
            known.put(i,if(mask[(t+i/pw)*w+l+i%pw])0.toByte() else 255.toByte())
        }
        val env=OrtEnvironment.getEnvironment()
        val shape=longArrayOf(1,3,ph.toLong(),pw.toLong())
        val maskShape=longArrayOf(1,1,ph.toLong(),pw.toLong())
        OrtSession.SessionOptions().use{options->
            options.setIntraOpNumThreads(threads())
            options.setInterOpNumThreads(1)
            env.createSession(asset(context,"migan_pipeline_v2.onnx"),options).use{session->
                check(session.inputNames==setOf("image","mask")){"Nesne kaldırma modeli uyumsuz."}
                OnnxTensor.createTensor(env,rgb,shape,OnnxJavaType.UINT8).use{imageTensor->
                    OnnxTensor.createTensor(env,known,maskShape,OnnxJavaType.UINT8).use{maskTensor->
                        session.run(mapOf("image" to imageTensor,"mask" to maskTensor)).use{results->
                            val tensor=results.get(0) as? OnnxTensor?:error("Yapay zekâ çıktısı geçersiz.")
                            val info=tensor.info as TensorInfo
                            check(info.shape.contentEquals(shape)&&info.type==OnnxJavaType.UINT8){"Yapay zekâ çıktısı beklenenden farklı."}
                            val out=tensor.byteBuffer?:error("Yapay zekâ görüntüsü alınamadı.")
                            for(i in 0 until n)if(mask[(t+i/pw)*w+l+i%pw]){
                                val rr=out.get(i).toInt() and 255;val gg=out.get(n+i).toInt() and 255;val bb=out.get(2*n+i).toInt() and 255
                                pixels[i]=(pixels[i] and -0x1000000) or (rr shl 16) or (gg shl 8) or bb
                            }
                        }
                    }
                }
            }
        }
        return source.copy(Bitmap.Config.ARGB_8888,true).apply{setPixels(pixels,0,pw,l,t,pw,ph)}
    }

    fun overlay(mask:BooleanArray,w:Int,h:Int):Bitmap?{
        if(SelectionMask.count(mask)==0)return null
        val pixels=IntArray(mask.size){i->if(mask[i])0x8879AEFF.toInt() else 0}
        return Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)
    }
}
