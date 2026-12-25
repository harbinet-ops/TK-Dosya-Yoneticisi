package com.tk.dosyoneticisi

import android.graphics.Bitmap
import android.media.MediaScannerConnection
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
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
fun GalleryEditor(file:File,onClose:()->Unit,onSaved:()->Unit){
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
    var overlayText by remember{mutableStateOf("")}
    var textX by remember{mutableFloatStateOf(.5f)}
    var textY by remember{mutableFloatStateOf(.5f)}
    var textSize by remember{mutableFloatStateOf(.08f)}
    var textWhite by remember{mutableStateOf(true)}
    var showOriginalSky by remember{mutableStateOf(false)}
    var marking by remember{mutableStateOf(false)}
    var skyPreview by remember{mutableStateOf<Pair<SkyRequest,Bitmap>?>(null)}
    var skyError by remember{mutableStateOf<String?>(null)}
    val marks=remember{mutableStateListOf<BrushMark>()}
    var selectionMode by remember{mutableStateOf("Otomatik")}
    var objectSelection by remember(file.path){mutableStateOf<BooleanArray?>(null)}
    var selectionOverlay by remember(file.path){mutableStateOf<Bitmap?>(null)}
    var selectionCount by remember{mutableIntStateOf(0)}
    var edgeMargin by remember{mutableIntStateOf(8)}
    var showEdge by remember{mutableStateOf(false)}
    var objectBefore by remember(file.path){mutableStateOf<Bitmap?>(null)}
    var showObjectBefore by remember{mutableStateOf(false)}
    var jobLabel by remember{mutableStateOf("")}
    val objectMarks=remember{mutableStateListOf<BrushMark>()}
    val skyRequest=if(tool=="Gökyüzü")bitmap?.let{SkyRequest(it,skyStyle,strength,marks.toList())}else null
    val preview=skyPreview?.takeIf{it.first==skyRequest}?.second
    LaunchedEffect(skyRequest){
        skyPreview=null;skyError=null
        val request=skyRequest?:return@LaunchedEffect
        delay(180)
        try{
            val result=withContext(Dispatchers.Default){GalleryEffects.sky(request.source,request.style,request.marks,request.strength)}
            skyPreview=request to result
        }catch(e:CancellationException){throw e}
        catch(e:Exception){skyError=e.message?:"Gökyüzü önizlenemedi"}
    }
    LaunchedEffect(file.path){
        try{val decoded=withContext(Dispatchers.IO){GalleryEffects.decode(file)};bitmap=decoded;original=decoded;if(decoded==null)message="Resim açılamadı"}
        catch(e:Exception){message=e.message?:"Resim açılamadı"}
    }
    fun clearObjectSelection(){
        objectSelection=null;selectionOverlay=null;selectionCount=0;objectMarks.clear();showObjectBefore=false
    }
    fun updateSelection(label:String,work:(Bitmap,BooleanArray?)->BooleanArray){
        val source=bitmap?:return
        if(busy)return
        val before=objectSelection
        busy=true;jobLabel=label;message=null;showObjectBefore=false
        scope.launch{
            try{
                val result=withContext(Dispatchers.Default){
                    val mask=work(source,before)
                    val count=SelectionMask.count(mask)
                    Triple(mask,count,NeuralObjectTools.overlay(mask,source.width,source.height))
                }
                objectSelection=if(result.second>0)result.first else null
                selectionCount=result.second;selectionOverlay=result.third
            }catch(e:CancellationException){throw e}
            catch(e:Throwable){message=when(e){
                is OutOfMemoryError->"Telefon belleği otomatik seçim için yetersiz. Daha küçük bir fotoğraf deneyin."
                is LinkageError->"Otomatik seçim motoru bu cihazda yüklenemedi. Fırçayla seçim yapabilirsiniz."
                else->e.message?:"Otomatik seçim tamamlanamadı."
            }}
            finally{objectMarks.clear();marking=false;busy=false;jobLabel=""}
        }
    }
    fun autoSelect(x:Float,y:Float){
        updateSelection("Nesne seçiliyor…"){source,before->
            SelectionMask.merge(before,NeuralObjectTools.select(context,source,x,y),false)
        }
    }
    fun finishBrush(){
        if(objectMarks.isEmpty()||busy)return
        val stroke=objectMarks.toList()
        val erase=selectionMode=="Silgi"
        updateSelection("Seçim güncelleniyor…"){source,before->
            SelectionMask.merge(before,GalleryEffects.mask(source.width,source.height,stroke),erase)
        }
    }
    fun removeObject(){
        val source=bitmap?:return
        val target=objectSelection?:return
        if(busy)return
        val margin=edgeMargin
        busy=true;jobLabel="Yapay zekâ arka planı yeniden oluşturuyor…";message=null;showObjectBefore=false
        scope.launch{
            try{
                val result=withContext(Dispatchers.Default){NeuralObjectTools.remove(context,source,target,margin)}
                history=(history+source).takeLast(3);objectBefore=source
                bitmap=result;clearObjectSelection()
            }catch(e:CancellationException){throw e}
            catch(e:Throwable){message=when(e){
                is OutOfMemoryError->"Yeterli bellek yok. Nesneyi daha küçük parçalar halinde seçin."
                is LinkageError->"Yapay zekâ motoru bu cihazda yüklenemedi."
                else->e.message?:"Yapay zekâ işlemi başarısız."
            }}
            finally{busy=false;jobLabel=""}
        }
    }
    fun edit(work:suspend (Bitmap)->Bitmap){
        val source=bitmap?:return
        if(busy)return
        busy=true;message=null
        scope.launch{
            try{
                val result=withContext(Dispatchers.Default){work(source)}
                history=(history+source).takeLast(3)
                bitmap=result;marks.clear();clearObjectSelection();objectBefore=null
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
                TopAppBar(title={Text("TK Fotoğraf Düzenleyici",maxLines=1)},navigationIcon={IconButton(onClick=onClose,enabled=!busy){Icon(Icons.Default.ArrowBack,"Fotoğrafa dön")}},actions={
                    IconButton(enabled=history.isNotEmpty()&&!busy,onClick={bitmap=history.last();history=history.dropLast(1);marks.clear();clearObjectSelection();objectBefore=null}){Icon(Icons.Default.Undo,"Geri al")}
                })
                Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF171B23)),contentAlignment=Alignment.Center){
                    val b=when {tool=="Nesne kaldır"&&showObjectBefore->objectBefore?:bitmap;tool=="Gökyüzü"&&!showOriginalSky&&!marking->preview?:bitmap;else->bitmap}
                    if(b==null)Text(message?:"Fotoğraf yükleniyor…",color=Color.White)
                    else BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                        val ratio=b.width.toFloat()/b.height
                        val w=if(maxWidth.value/maxHeight.value>ratio)maxHeight*ratio else maxWidth
                        val h=w/ratio
                        Box(Modifier.size(w,h)){
                            Image(b.asImageBitmap(),file.name,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                            if(tool=="Nesne kaldır"){
                                if(!showObjectBefore)selectionOverlay?.let{overlay->
                                    Image(overlay.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
                                }
                                Canvas(Modifier.fillMaxSize()
                                    .pointerInput(selectionMode,radius,bitmap,busy){
                                        if(!busy&&selectionMode!="Otomatik")detectDragGestures(onDragStart={p->
                                            showObjectBefore=false;marking=true;objectMarks.clear()
                                            objectMarks.add(BrushMark((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f),radius,true))
                                        },onDragEnd={marking=false;finishBrush()},onDragCancel={marking=false;if(!busy)objectMarks.clear()}){change,_->
                                            change.consume();val p=change.position
                                            objectMarks.add(BrushMark((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f),radius,false))
                                        }
                                    }
                                    .pointerInput(selectionMode,radius,bitmap,busy){
                                        if(!busy)detectTapGestures{p->
                                            val x=(p.x/size.width).coerceIn(0f,1f);val y=(p.y/size.height).coerceIn(0f,1f)
                                            if(selectionMode=="Otomatik")autoSelect(x,y)
                                            else{showObjectBefore=false;objectMarks.clear();objectMarks.add(BrushMark(x,y,radius,true));finishBrush()}
                                        }
                                    }){
                                    val color=if(selectionMode=="Silgi")Color(0xBBFFC56D) else Color(0x9979AEFF)
                                    var last:BrushMark?=null
                                    for(mark in objectMarks){
                                        val pos=Offset(mark.x*size.width,mark.y*size.height);val r=mark.radius*min(size.width,size.height)
                                        val prev=last
                                        if(prev!=null&&!mark.start)drawLine(color,Offset(prev.x*size.width,prev.y*size.height),pos,2*r,StrokeCap.Round)
                                        else drawCircle(color,r,pos)
                                        last=mark
                                    }
                                }
                            }else if(tool=="Gökyüzü"){
                                val brush=radius
                                Canvas(Modifier.fillMaxSize()
                                    .pointerInput(tool,brush,bitmap){detectDragGestures(onDragStart={p->
                                        marking=true
                                        marks.add(BrushMark((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f),brush,true))
                                    },onDragEnd={marking=false},onDragCancel={marking=false}){change,_->
                                        change.consume()
                                        val p=change.position
                                        marks.add(BrushMark((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f),brush,false))
                                    }}
                                    .pointerInput(tool,brush,bitmap){detectTapGestures{p->marks.add(BrushMark((p.x/size.width).coerceIn(0f,1f),(p.y/size.height).coerceIn(0f,1f),brush,true))}}){
                                    var last:BrushMark?=null
                                    for(mark in if(tool=="Gökyüzü"&&!marking&&preview!=null)emptyList() else marks){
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
                    if(busy) Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xD9212C3C)).padding(16.dp)){
                        CircularProgressIndicator(color=Color(0xFF91C5FF))
                        if(jobLabel.isNotEmpty())Text(jobLabel,color=Color.White,modifier=Modifier.padding(top=12.dp),textAlign=TextAlign.Center)
                    }
                }
                if(message!=null)Text(message!!,color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(8.dp))
                Column(Modifier.fillMaxWidth().heightIn(max=280.dp).verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        listOf("Kırp" to Icons.Default.Crop,"Döndür" to Icons.Default.RotateRight,"Renk" to Icons.Default.Tune,
                            "Filtreler" to Icons.Default.Palette,"Nesne kaldır" to Icons.Default.AutoFixHigh,"AI Arka plan" to Icons.Default.Person,
                            "Gökyüzü" to Icons.Default.Cloud,"Yazı" to Icons.Default.Title).forEach{(t,icon)->
                            val active=tool==t
                            Column(Modifier.width(76.dp).clip(RoundedCornerShape(14.dp))
                                .background(if(active)MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable(enabled=!busy){tool=if(active)"Görüntüle" else t;marks.clear();clearObjectSelection();objectBefore=null;marking=false;message=null;showOriginalSky=false}
                                .padding(vertical=9.dp,horizontal=3.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                Icon(icon,t,tint=if(active)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,modifier=Modifier.size(25.dp))
                                Text(t,style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center,maxLines=2)
                            }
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
                            Text("Yapay zekâ ile nesne kaldır",style=MaterialTheme.typography.titleMedium)
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                listOf("Otomatik" to Icons.Default.TouchApp,"Fırça" to Icons.Default.Brush,"Silgi" to Icons.Default.Backspace).forEach{(label,icon)->
                                    FilterChip(selected=selectionMode==label,enabled=!busy,onClick={selectionMode=label;showObjectBefore=false;message=null},label={Text(label)},leadingIcon={Icon(icon,null,Modifier.size(18.dp))})
                                }
                            }
                            Text(when(selectionMode){
                                "Otomatik"->"Nesnenin ortasına dokunun. Birden fazla nesne de seçebilirsiniz."
                                "Fırça"->"Eksik kalan yerleri boyayıp seçime ekleyin."
                                else->"Fazla seçilen yerlerin üzerinden geçin."
                            },style=MaterialTheme.typography.bodySmall)
                            if(selectionMode!="Otomatik"){
                                Text("Fırça boyutu",style=MaterialTheme.typography.labelSmall)
                                Slider(radius,{radius=it},valueRange=.004f.. .14f,enabled=!busy)
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                                Button(enabled=selectionCount>0&&!busy,onClick={removeObject()},modifier=Modifier.weight(1f)){
                                    Icon(Icons.Default.AutoFixHigh,null);Spacer(Modifier.width(6.dp));Text("AI ile kaldır")
                                }
                                IconButton(enabled=selectionCount>0&&!busy,onClick={clearObjectSelection();message=null}){Icon(Icons.Default.Close,"Seçimi temizle")}
                                IconButton(enabled=!busy,onClick={showEdge=!showEdge}){Icon(Icons.Default.Tune,"Kenar payı")}
                            }
                            if(showEdge){
                                Text("Kenar payı: $edgeMargin px",style=MaterialTheme.typography.labelSmall)
                                Slider(edgeMargin.toFloat(),{edgeMargin=it.toInt()},valueRange=0f..24f,steps=23,enabled=!busy)
                            }
                            if(objectBefore!=null)FilterChip(selected=showObjectBefore,enabled=!busy,onClick={showObjectBefore=!showObjectBefore},label={Text(if(showObjectBefore)"Önce (orijinal)" else "Sonra (AI sonucu)")})
                            if(selectionCount>0)Text("Mavi alan kaldırılacak. Gerekirse fırça veya silgiyle düzeltin.",style=MaterialTheme.typography.labelSmall)
                        }
                        "AI Arka plan"->{
                            Text("Cihaz içi portre modeli insanı arka plandan ayırır. İnsan olmayan fotoğraflarda sonuç güvenilir değildir. Şeffaf PNG kaydedilir.")
                            Button(enabled=!busy,onClick={png=true;edit{GalleryEffects.removePortraitBackground(it)}}){Text("Arka planı kaldır (AI)")}
                        }
                        "Gökyüzü"->{
                            Text("Efekt seçildiğinde fotoğrafta canlı önizlenir. Gerekirse gökyüzünü fırçayla işaretleyin.")
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){GalleryEffects.skyNames.forEachIndexed{i,label->FilterChip(selected=skyStyle==i,onClick={skyStyle=i;showOriginalSky=false},label={Text(label)})}}
                            if(skyRequest!=null&&preview==null&&skyError==null)LinearProgressIndicator(Modifier.fillMaxWidth())
                            skyError?.let{Text(it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)}
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                FilterChip(selected=showOriginalSky,onClick={showOriginalSky=!showOriginalSky},label={Text(if(showOriginalSky)"Önce (orijinal)" else "Sonra (önizleme)")})
                                TextButton(enabled=!busy&&marks.isNotEmpty(),onClick={marks.clear()}){Text("Maskeyi temizle")}
                            }
                            Text("Efekt yoğunluğu");Slider(strength,{strength=it;showOriginalSky=false},valueRange=.1f..1f,enabled=!busy)
                            Text("Fırça boyutu");Slider(radius,{radius=it},valueRange=.008f.. .14f,enabled=!busy)
                            Button(enabled=!busy&&preview!=null,onClick={val result=preview?:return@Button;tool="Görüntüle";edit{result}}){Text("Gökyüzünü uygula")}
                            Text("Yerel renk ve bulut efektidir; üretken yapay zekâ değildir.",style=MaterialTheme.typography.labelSmall)
                        }
                        "Yazı"->{
                            OutlinedTextField(value=overlayText,onValueChange={overlayText=it.take(180)},label={Text("Yazı")},modifier=Modifier.fillMaxWidth())
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(selected=textWhite,onClick={textWhite=true},label={Text("Beyaz")});FilterChip(selected=!textWhite,onClick={textWhite=false},label={Text("Siyah")})}
                            Text("Boyut");Slider(textSize,{textSize=it},valueRange=.02f.. .15f)
                            Text("Yatay");Slider(textX,{textX=it},valueRange=.05f.. .95f)
                            Text("Dikey");Slider(textY,{textY=it},valueRange=.05f.. .95f)
                            Button(enabled=!busy&&overlayText.isNotBlank(),onClick={val t=overlayText;val x=textX;val y=textY;val z=textSize;val white=textWhite;edit{GalleryEffects.addText(it,t,x,y,z,white)}}){Text("Yazıyı ekle")}
                        }
                        else->Text("Bir araç seçin. Orijinal fotoğraf korunur.",style=MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(enabled=!busy&&original!=null,onClick={bitmap=original;history=emptyList();marks.clear();clearObjectSelection();objectBefore=null;png=false}){Text("Sıfırla")}
                    FilterChip(selected=png,onClick={png=!png},enabled=!busy,label={Text(if(png)"PNG" else "JPG")})
                    Button(enabled=bitmap!=null&&!busy,onClick={save()},modifier=Modifier.weight(1f)){Text("Kopya kaydet")}
                }
                Text("En fazla 2048 piksel örneklenmiş görüntü üzerinde düzenleme yapılır.",Modifier.padding(horizontal=12.dp,vertical=4.dp),style=MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private data class SkyRequest(val source:Bitmap,val style:Int,val strength:Float,val marks:List<BrushMark>)
