package com.tk.dosyoneticisi

import android.graphics.Bitmap
import android.media.MediaScannerConnection
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.UUID
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryEditor(file:File,onClose:()->Unit,onSaved:()->Unit,onShare:()->Unit,onPrevious:(()->Unit)?=null,onNext:(()->Unit)?=null){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var bitmap by remember(file.path){mutableStateOf<Bitmap?>(null)}
    var original by remember(file.path){mutableStateOf<Bitmap?>(null)}
    var history by remember(file.path){mutableStateOf(emptyList<Bitmap>())}
    var tool by remember{mutableStateOf("Görüntüle")}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf<String?>(null)}
    var brightness by remember{mutableFloatStateOf(0f)}
    var contrast by remember{mutableFloatStateOf(1f)}
    var saturation by remember{mutableFloatStateOf(1f)}
    var warmth by remember{mutableFloatStateOf(0f)}
    var radius by remember{mutableFloatStateOf(.035f)}
    var cropRatio by remember{mutableFloatStateOf(1f)}
    var cropX by remember{mutableFloatStateOf(.5f)}
    var cropY by remember{mutableFloatStateOf(.5f)}
    var cropZoom by remember{mutableFloatStateOf(1f)}
    var skyStyle by remember{mutableIntStateOf(1)}
    var strength by remember{mutableFloatStateOf(.9f)}
    var png by remember{mutableStateOf(false)}
    val marks=remember{mutableStateListOf<BrushMark>()}
    LaunchedEffect(file.path){
        try{val decoded=withContext(Dispatchers.IO){GalleryEffects.decode(file)};bitmap=decoded;original=decoded;if(decoded==null)message="Resim açılamadı"}
        catch(e:Exception){message=e.message?:"Resim açılamadı"}
    }
    fun edit(work:suspend (Bitmap)->Bitmap){
        val source=bitmap?:return
        if(busy)return
        busy=true;message=null
        scope.launch{
            try{
                val result=withContext(Dispatchers.Default){work(source)}
                history=(history+source).takeLast(3)
                bitmap=result;marks.clear()
            }catch(e:CancellationException){throw e}
            catch(e:Throwable){message=if(e is OutOfMemoryError)"Telefon belleği bu resim için yetersiz." else e.message?:"Düzenleme başarısız"}
            finally{busy=false}
        }
    }
    fun save(){
        val source=bitmap?:return;if(busy)return
        val asPng=png;busy=true;message=null
        scope.launch{
            try{
                val fileSaved=withContext(Dispatchers.IO){
                    val dir=file.parentFile?:error("Klasör bulunamadı")
                    val destination=DeviceStorage.engine(context,file).safe(File(dir,file.nameWithoutExtension+"_TK_"+System.currentTimeMillis()+if(asPng)".png" else ".jpg"))
                    val temp=File(dir,".tk-edit-"+UUID.randomUUID())
                    try{
                        FileOutputStream(temp).use{check(source.compress(if(asPng)Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,95,it))}
                        Files.move(temp.toPath(),destination.toPath());destination
                    }finally{if(temp.exists())temp.delete()}
                }
                MediaScannerConnection.scanFile(context,arrayOf(fileSaved.path),null,null)
                onSaved();onClose()
            }catch(e:Exception){message=e.message?:"Kaydetme başarısız"}
            finally{busy=false}
        }
    }
    Dialog(onDismissRequest={if(!busy)onClose()},properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize()){
            Column(Modifier.fillMaxSize()){
                TopAppBar(title={Text(if(tool=="Görüntüle")file.name else "TK Fotoğraf Düzenleyici",maxLines=1)},navigationIcon={IconButton(onClick=onClose,enabled=!busy){Icon(Icons.Default.Close,"Kapat")}},actions={
                    IconButton(enabled=history.isNotEmpty()&&!busy,onClick={bitmap=history.last();history=history.dropLast(1);marks.clear()}){Icon(Icons.Default.Undo,"Geri al")}
                    IconButton(enabled=!busy,onClick=onShare){Icon(Icons.Default.Share,"Orijinali paylaş")}
                })
                Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF171B23)),contentAlignment=Alignment.Center){
                    val b=bitmap
                    if(b==null)Text(message?:"Fotoğraf yükleniyor…",color=Color.White)
                    else BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                        val ratio=b.width.toFloat()/b.height
                        val w=if(maxWidth.value/maxHeight.value>ratio)maxHeight*ratio else maxWidth
                        val h=w/ratio
                        Box(Modifier.size(w,h)){
                            Image(b.asImageBitmap(),file.name,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                            if(tool=="Nesne kaldır"||tool=="Gökyüzü"){
                                val brush=radius
                                Canvas(Modifier.fillMaxSize()
                                    .pointerInput(tool,brush,b){detectDragGestures(onDragStart={p->
                                        marks.add(BrushMark((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f),brush,true))
                                    }){change,_->
                                        change.consume()
                                        val p=change.position
                                        marks.add(BrushMark((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f),brush,false))
                                    }}
                                    .pointerInput(tool,brush,b){detectTapGestures{p->marks.add(BrushMark((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f),brush,true))}}){
                                    var last:BrushMark?=null
                                    for(mark in marks){
                                        val pos=Offset(mark.x*size.width,mark.y*size.height);val r=mark.radius*min(size.width,size.height)
                                        val prev=last
                                        if(prev!=null&&!mark.start)drawLine(Color(0x88FF4848),Offset(prev.x*size.width,prev.y*size.height),pos,2*r,StrokeCap.Round)
                                        else drawCircle(Color(0x88FF4848),r,pos)
                                        last=mark
                                    }
                                }
                            }else if(tool=="Kırp"){
                                Canvas(Modifier.fillMaxSize()){
                                    val cw=min(size.width,size.height*cropRatio)*cropZoom
                                    val ch=cw/cropRatio;val left=(size.width-cw)*cropX;val top=(size.height-ch)*cropY
                                    drawRect(Color.Black.copy(alpha=.45f),size=androidx.compose.ui.geometry.Size(size.width,top))
                                    drawRect(Color.Black.copy(alpha=.45f),topLeft=Offset(0f,top+ch),size=androidx.compose.ui.geometry.Size(size.width,size.height-top-ch))
                                    drawRect(Color.Black.copy(alpha=.45f),topLeft=Offset(0f,top),size=androidx.compose.ui.geometry.Size(left,ch))
                                    drawRect(Color.Black.copy(alpha=.45f),topLeft=Offset(left+cw,top),size=androidx.compose.ui.geometry.Size(size.width-left-cw,ch))
                                    drawRect(Color.White,topLeft=Offset(left,top),size=androidx.compose.ui.geometry.Size(cw,ch),style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                                }
                            }
                        }
                    }
                    if(busy) CircularProgressIndicator()
                }
                if(message!=null)Text(message!!,color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(8.dp))
                Column(Modifier.fillMaxWidth().heightIn(max=280.dp).verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        listOf("Görüntüle","Döndür","Kırp","Renk","Filtreler","Nesne kaldır","AI Arka plan","Gökyüzü").forEach{t->
                            FilterChip(selected=tool==t,enabled=!busy,onClick={tool=t;marks.clear();message=null},label={Text(t)})
                        }
                    }
                    when(tool){
                        "Döndür"->Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Button(enabled=!busy,onClick={edit{GalleryEffects.transform(it,90f,false)}}){Text("90°")}
                            OutlinedButton(enabled=!busy,onClick={edit{GalleryEffects.transform(it,-90f,false)}}){Text("-90°")}
                            OutlinedButton(enabled=!busy,onClick={edit{GalleryEffects.transform(it,0f,true)}}){Text("Aynala")}
                        }
                        "Kırp"->{
                            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                listOf("1:1" to 1f,"4:3" to 4f/3f,"16:9" to 16f/9f).forEach{(label,r)->FilterChip(selected=cropRatio==r,onClick={cropRatio=r},label={Text(label)})}
                            }
                            Text("Kırpma alanı");Slider(cropZoom,{cropZoom=it},valueRange=.2f..1f,enabled=!busy)
                            Text("Yatay konum");Slider(cropX,{cropX=it},enabled=!busy)
                            Text("Dikey konum");Slider(cropY,{cropY=it},enabled=!busy)
                            Button(enabled=!busy,onClick={val r=cropRatio;val x=cropX;val y=cropY;val z=cropZoom;edit{GalleryEffects.crop(it,r,x,y,z)}}){Text("Kırp")}
                        }
                        "Renk"->{
                            Text("Parlaklık");Slider(brightness,{brightness=it},valueRange=-.5f.. .5f,enabled=!busy)
                            Text("Kontrast");Slider(contrast,{contrast=it},valueRange=.5f..1.7f,enabled=!busy)
                            Text("Doygunluk");Slider(saturation,{saturation=it},valueRange=0f..2f,enabled=!busy)
                            Text("Sıcaklık");Slider(warmth,{warmth=it},valueRange=-1f..1f,enabled=!busy)
                            Button(enabled=!busy,onClick={val b=brightness;val c=contrast;val s=saturation;val w=warmth;edit{GalleryEffects.adjust(it,b,c,s,w)}}){Text("Renkleri uygula")}
                        }
                        "Filtreler"->{
                            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("Siyah beyaz" to 0f,"Canlı" to 1.5f,"Pastel" to .65f).forEach{(label,s)->OutlinedButton(enabled=!busy,onClick={edit{GalleryEffects.adjust(it,.02f,1.05f,s,0f)}}){Text(label)}}}
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(enabled=!busy,onClick={edit{GalleryEffects.adjust(it,.02f,1.05f,.95f,.7f)}}){Text("Sıcak")};OutlinedButton(enabled=!busy,onClick={edit{GalleryEffects.adjust(it,.02f,1.1f,1f,-.65f)}}){Text("Soğuk")}}
                        }
                        "Nesne kaldır"->{
                            Text("Kaldırılacak nesneyi fırçayla boyayın. Yerel komşu piksel doldurma, küçük nesneler için deneysel; üretken AI değildir.")
                            Text("Fırça boyutu");Slider(radius,{radius=it},valueRange=.008f.. .14f,enabled=!busy)
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button(enabled=marks.isNotEmpty()&&!busy,onClick={val selection=marks.toList();edit{GalleryEffects.erase(it,selection)}}){Text("Nesne kaldır")};OutlinedButton(enabled=!busy,onClick={marks.clear()}){Text("Maskeyi temizle")}}
                        }
                        "AI Arka plan"->{
                            Text("Cihaz içi portre modeli insanı arka plandan ayırır. İnsan olmayan fotoğraflarda sonuç güvenilir değildir. Şeffaf PNG kaydedilir.")
                            Button(enabled=!busy,onClick={png=true;edit{GalleryEffects.removePortraitBackground(it)}}){Text("Arka planı kaldır (AI)")}
                        }
                        "Gökyüzü"->{
                            Text("Otomatik renk seçimi veya fırçayla işaretlenen gökyüzüne yerel bulut/renk efekti. Üretken AI modeli değildir.")
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){GalleryEffects.skyNames.forEachIndexed{i,label->FilterChip(selected=skyStyle==i,onClick={skyStyle=i},label={Text(label)})}}
                            Text("Efekt yoğunluğu");Slider(strength,{strength=it},valueRange=.1f..1f,enabled=!busy)
                            Text("Fırça boyutu");Slider(radius,{radius=it},valueRange=.008f.. .14f,enabled=!busy)
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Button(enabled=!busy,onClick={val s=skyStyle;val m=marks.toList();val t=strength;edit{GalleryEffects.sky(it,s,m,t)}}){Text("Gökyüzünü uygula")};OutlinedButton(enabled=!busy,onClick={marks.clear()}){Text("Maskeyi temizle")}}
                        }
                        else->{
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                IconButton(enabled=onPrevious!=null&&history.isEmpty()&&!busy,onClick={onPrevious?.invoke()}){Icon(Icons.Default.ChevronLeft,"Önceki resim")}
                                Text("Tüm resimler / albüm",Modifier.align(Alignment.CenterVertically))
                                IconButton(enabled=onNext!=null&&history.isEmpty()&&!busy,onClick={onNext?.invoke()}){Icon(Icons.Default.ChevronRight,"Sonraki resim")}
                            }
                            Text("Düzenleme aracı seçin. Orijinal dosya değiştirilmez.")
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(enabled=!busy&&original!=null,onClick={bitmap=original;history=emptyList();marks.clear();png=false}){Text("Sıfırla")}
                    FilterChip(selected=png,onClick={png=!png},enabled=!busy,label={Text(if(png)"PNG" else "JPG")})
                    Button(enabled=bitmap!=null&&!busy,onClick={save()},modifier=Modifier.weight(1f)){Text("Kopya kaydet")}
                }
                Text("En fazla 2048 piksel örneklenmiş görüntü üzerinde düzenleme yapılır.",Modifier.padding(horizontal=12.dp,vertical=4.dp),style=MaterialTheme.typography.labelSmall)
            }
        }
    }
}
