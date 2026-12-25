package com.tk.dosyoneticisi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryViewer(file:File,favorite:Boolean,onClose:()->Unit,onEdit:()->Unit,onShare:()->Unit,
                  onFavorite:()->Unit,onDelete:()->Unit,onExternal:()->Unit,
                  onPrevious:(()->Unit)?=null,onNext:(()->Unit)?=null){
    var bitmap by remember(file.path){mutableStateOf<Bitmap?>(null)}
    var loading by remember(file.path){mutableStateOf(true)}
    var resolution by remember(file.path){mutableStateOf("")}
    var zoom by remember(file.path){mutableFloatStateOf(1f)}
    var pan by remember(file.path){mutableStateOf(Offset.Zero)}
    var more by remember{mutableStateOf(false)}
    var details by remember{mutableStateOf(false)}
    var confirmDelete by remember{mutableStateOf(false)}
    LaunchedEffect(file.path){
        try{
            val result=withContext(Dispatchers.IO){
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeFile(file.path,bounds)
                GalleryEffects.decode(file) to if(bounds.outWidth>0&&bounds.outHeight>0)"${bounds.outWidth} × ${bounds.outHeight}" else ""
            }
            bitmap=result.first;resolution=result.second
        }catch(e:CancellationException){throw e}
        catch(_:Exception){bitmap=null}
        finally{loading=false}
    }
    val previous by rememberUpdatedState(onPrevious)
    val next by rememberUpdatedState(onNext)
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxSize()){
                TopAppBar(title={Column{Text(file.name,maxLines=1,overflow=TextOverflow.Ellipsis);if(resolution.isNotEmpty())Text(resolution,style=MaterialTheme.typography.labelSmall)}},navigationIcon={IconButton(onClick=onClose){Icon(Icons.Default.ArrowBack,"Galeriye dön")}})
                Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF111820)).clipToBounds(),contentAlignment=Alignment.Center){
                    val b=bitmap
                    if(b!=null){
                        Box(Modifier.fillMaxSize()
                            .pointerInput(file.path){detectTapGestures(onDoubleTap={zoom=if(zoom>1f)1f else 2.5f;pan=Offset.Zero})}
                            .pointerInput(file.path){
                                awaitEachGesture{
                                    awaitFirstDown(requireUnconsumed=false)
                                    var drag=0f
                                    var pinched=zoom>1f
                                    do{
                                        val event=awaitPointerEvent()
                                        val pressed=event.changes.count{it.pressed}
                                        val delta=event.calculatePan()
                                        if(pressed>1){pinched=true;zoom=(zoom*event.calculateZoom()).coerceIn(1f,5f)}
                                        if(zoom==1f){pan=Offset.Zero;if(!pinched)drag+=delta.x}
                                        else{
                                            val limitX=size.width*(zoom-1f)/2
                                            val limitY=size.height*(zoom-1f)/2
                                            pan=Offset((pan.x+delta.x).coerceIn(-limitX,limitX),(pan.y+delta.y).coerceIn(-limitY,limitY))
                                        }
                                        if(pressed>1||zoom>1f||kotlin.math.abs(drag)>viewConfiguration.touchSlop)
                                            event.changes.forEach{if(it.position!=it.previousPosition)it.consume()}
                                    }while(event.changes.any{it.pressed})
                                    if(!pinched){if(drag>size.width*.18f)previous?.invoke() else if(drag < -size.width*.18f)next?.invoke()}
                                }
                            },contentAlignment=Alignment.Center){
                            Image(b.asImageBitmap(),file.name,Modifier.fillMaxSize().graphicsLayer{scaleX=zoom;scaleY=zoom;translationX=pan.x;translationY=pan.y},contentScale=ContentScale.Fit)
                        }
                        if(zoom==1f){
                            if(onPrevious!=null)IconButton(onClick=onPrevious,modifier=Modifier.align(Alignment.CenterStart)){Icon(Icons.Default.ChevronLeft,"Önceki resim",tint=Color.White)}
                            if(onNext!=null)IconButton(onClick=onNext,modifier=Modifier.align(Alignment.CenterEnd)){Icon(Icons.Default.ChevronRight,"Sonraki resim",tint=Color.White)}
                        }
                    }else if(loading)CircularProgressIndicator() else Text("Fotoğraf önizlenemedi",color=Color.White)
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=12.dp),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                    ViewerAction(Icons.Outlined.Share,"Paylaş",onShare)
                    ViewerAction(Icons.Default.Edit,"Düzenle",onEdit,enabled=bitmap!=null)
                    ViewerAction(if(favorite)Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,if(favorite)"Favorilerden çıkar" else "Favorilere ekle",onFavorite,tint=if(favorite)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    ViewerAction(Icons.Outlined.DeleteOutline,"Geri dönüşüm kutusuna taşı",{confirmDelete=true})
                    Box{
                        ViewerAction(Icons.Default.MoreHoriz,"Diğer işlemler",{more=true})
                        DropdownMenu(expanded=more,onDismissRequest={more=false}){
                            DropdownMenuItem(text={Text("Fotoğraf bilgileri")},leadingIcon={Icon(Icons.Default.Info,null)},onClick={more=false;details=true})
                            DropdownMenuItem(text={Text("Başka uygulamada aç")},leadingIcon={Icon(Icons.Default.OpenInNew,null)},onClick={more=false;onExternal()})
                        }
                    }
                }
            }
        }
    }
    if(details)AlertDialog(onDismissRequest={details=false},title={Text("Fotoğraf bilgileri")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text(file.name);Text(file.path,style=MaterialTheme.typography.bodySmall)
        if(resolution.isNotEmpty())Text("Çözünürlük: "+resolution)
        Text("Boyut: "+file.length()+" bayt")
    }},confirmButton={TextButton(onClick={details=false}){Text("Kapat")}})
    if(confirmDelete)AlertDialog(onDismissRequest={confirmDelete=false},title={Text("Fotoğraf silinsin mi?")},text={Text("Fotoğraf geri dönüşüm kutusuna taşınacak. İsterseniz daha sonra geri yükleyebilirsiniz.")},confirmButton={Button(onClick={confirmDelete=false;onDelete()}){Text("Geri dönüşüme taşı")}},dismissButton={TextButton(onClick={confirmDelete=false}){Text("Vazgeç")}})
}

@Composable
private fun ViewerAction(icon:ImageVector,label:String,action:()->Unit,enabled:Boolean=true,tint:Color=MaterialTheme.colorScheme.onSurface){
    IconButton(onClick=action,enabled=enabled,modifier=Modifier.size(52.dp)){
        Icon(icon,label,modifier=Modifier.size(28.dp),tint=if(enabled)tint else tint.copy(alpha=.35f))
    }
}
