package com.tk.dosyoneticisi

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZipExtractDialog(archive:File, roots:List<File>, hidden:Boolean, onDismiss:()->Unit,
                     onExtract:(File,String?,FileEngine.Conflict)->Unit) {
    val context=LocalContext.current
    val parent=archive.parentFile ?: roots.first()
    var mode by remember(archive.path){mutableIntStateOf(1)}
    var destination by remember(archive.path){mutableStateOf(parent)}
    var folderName by remember(archive.path){mutableStateOf(archive.nameWithoutExtension.ifBlank{"Arşiv"})}
    var customFolder by remember{mutableStateOf(false)}
    var conflict by remember{mutableStateOf(FileEngine.Conflict.RENAME)}
    var browsing by remember{mutableStateOf(false)}
    var browseDir by remember{mutableStateOf(parent)}
    var folders by remember{mutableStateOf(emptyList<File>())}
    var browseError by remember{mutableStateOf<String?>(null)}
    var loading by remember{mutableStateOf(false)}
    val needsName=mode==1||(mode==2&&customFolder)
    val target=if(mode==2)destination else parent
    val name=if(needsName)folderName.trim() else null
    val validName=name==null||(name.isNotEmpty()&&name!="."&&name!=".."&&name!=".tk_trash"&&!name.contains('/')&&!name.contains('\\')&&!name.contains('\u0000'))
    LaunchedEffect(browsing,browseDir){
        if(browsing){
            loading=true; folders=emptyList(); browseError=null
            try{
                folders=withContext(Dispatchers.IO){
                    DeviceStorage.engine(context,browseDir).list(browseDir,hidden)
                        .filter{it.isDirectory&&!(it.parentFile?.name=="Android"&&it.name in listOf("data","obb"))}
                        .sortedBy{it.name.lowercase()}
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){browseError=e.message?:"Klasöre erişilemiyor"}
            finally{loading=false}
        }
    }
    Dialog(onDismissRequest={if(browsing)browsing=false else onDismiss()},properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxWidth().padding(12.dp).heightIn(max=720.dp),shape=MaterialTheme.shapes.extraLarge){
            if(browsing){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        IconButton(onClick={browsing=false}){Icon(Icons.Default.Close,"Konum seçmeyi kapat")}
                        Text("Çıkartma konumu",style=MaterialTheme.typography.titleLarge)
                    }
                    Text(browseDir.path,style=MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        TextButton(enabled=browseDir !in roots,onClick={browseDir=browseDir.parentFile?:parent}){
                            Icon(Icons.Default.ArrowUpward,null);Text("Üst klasör")
                        }
                        var volumes by remember{mutableStateOf(false)}
                        Box{
                            TextButton(onClick={volumes=true}){Text("Depolama");Icon(Icons.Default.ArrowDropDown,null)}
                            DropdownMenu(expanded=volumes,onDismissRequest={volumes=false}){
                                roots.forEachIndexed{i,r->DropdownMenuItem(text={Text(if(i==0)"Dahili depolama" else r.name)},onClick={browseDir=r;volumes=false})}
                            }
                        }
                    }
                    if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
                    browseError?.let{Text(it,color=MaterialTheme.colorScheme.error)}
                    LazyColumn(Modifier.weight(1f,fill=false).heightIn(min=112.dp,max=360.dp)){
                        items(folders,key={it.path}){f->
                            ListItem(headlineContent={Text(f.name,maxLines=1,overflow=TextOverflow.Ellipsis)},leadingContent={Icon(Icons.Default.Folder,null,tint=MaterialTheme.colorScheme.primary)},trailingContent={Icon(Icons.Default.ChevronRight,null)},modifier=Modifier.clickable{browseDir=f})
                        }
                        if(!loading&&browseError==null&&folders.isEmpty())item{Text("Alt klasör yok.",Modifier.padding(12.dp))}
                    }
                    Button(enabled=!loading&&browseError==null,onClick={destination=browseDir;browsing=false},modifier=Modifier.fillMaxWidth()){
                        Text("Bu klasörü seç")
                    }
                }
            }else{
                Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Icon(Icons.Default.FolderZip,null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(32.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)){Text("ZIP çıkart",style=MaterialTheme.typography.titleLarge);Text(archive.name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)}
                    }
                    Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text("Nereye çıkartılsın?",style=MaterialTheme.typography.titleSmall)
                        listOf("Buraya çıkart" to "Arşivin bulunduğu klasöre", "Arşiv adında klasöre çıkart" to "Yeni bir klasör içine", "Farklı konum seç" to "Dahili depolama veya erişilebilir SD kart").forEachIndexed{i,(label,desc)->
                            Row(Modifier.fillMaxWidth().clickable{mode=i;if(i==2){browseDir=destination;browsing=true}},verticalAlignment=Alignment.CenterVertically){
                                RadioButton(selected=mode==i,onClick={mode=i;if(i==2){browseDir=destination;browsing=true}})
                                Column(Modifier.weight(1f)){Text(label);Text(desc,style=MaterialTheme.typography.bodySmall)}
                            }
                        }
                        if(mode==2){
                            OutlinedButton(onClick={browseDir=destination;browsing=true},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.FolderOpen,null);Spacer(Modifier.width(8.dp));Text("Konumu değiştir")}
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Checkbox(checked=customFolder,onCheckedChange={customFolder=it})
                                Text("Yeni alt klasör oluştur")
                            }
                        }
                        if(needsName)OutlinedTextField(folderName,{folderName=it},label={Text("Klasör adı")},singleLine=true,isError=!validName,modifier=Modifier.fillMaxWidth())
                        Text("Hedef: "+(if(name==null)target else File(target,name)).path,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
                        HorizontalDivider(Modifier.padding(vertical=4.dp))
                        Text("Aynı isimli öğeler",style=MaterialTheme.typography.titleSmall)
                        listOf(FileEngine.Conflict.RENAME to "Yeni ad ver (önerilen)",FileEngine.Conflict.SKIP to "Atla",FileEngine.Conflict.REPLACE to "Değiştir (eskisini çöp kutusuna taşı)").forEach{(policy,label)->
                            Row(Modifier.fillMaxWidth().clickable{conflict=policy},verticalAlignment=Alignment.CenterVertically){
                                RadioButton(selected=conflict==policy,onClick={conflict=policy});Text(label,modifier=Modifier.weight(1f))
                            }
                        }
                        if(conflict==FileEngine.Conflict.REPLACE)Text("Aynı adlı dosya veya yeni klasör hedefindeki eski öğe geri dönüşüm kutusuna taşınır. Mevcut klasörler doğrudan çıkartmada birleştirilir.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically){
                        TextButton(onClick=onDismiss){Text("Vazgeç")}
                        Spacer(Modifier.width(8.dp))
                        Button(enabled=validName,onClick={onExtract(target,name,conflict)}){Icon(Icons.Default.Unarchive,null);Spacer(Modifier.width(6.dp));Text("Çıkart")}
                    }
                }
            }
        }
    }
}
