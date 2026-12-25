package com.tk.dosyoneticisi

import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import rikka.shizuku.Shizuku
import java.io.File
import java.util.UUID

private data class ProtectedEntry(val name:String,val folder:Boolean)
private fun listResult(output:String):List<ProtectedEntry>{
    val lines=output.split('\u0000').filter{it.isNotEmpty()}
    check(lines.lastOrNull()==ProtectedCommands.OK){"Klasöre erişilemedi veya bağlantı kesildi"}
    return lines.dropLast(1).mapNotNull{line->
        if(line.length<3||line[1]!=':'||line[0] !in "DF")null else {
            val n=line.substring(2)
            if(n.contains('/')||n.contains('\n')||n.contains('\r')||n=="."||n=="..")null else ProtectedEntry(n,line[0]=='D')
        }
    }.distinctBy{it.name}.sortedWith(compareBy<ProtectedEntry>{!it.folder}.thenBy{it.name.lowercase()})
}
private fun checkCopy(output:String){check(output.split('\u0000').lastOrNull{it.isNotEmpty()}==ProtectedCommands.OK){"Aktarım tamamlanamadı; kaynak ve mevcut hedef korunur"}}

@Composable
fun AdvancedAccessScreen(initial:String,onClose:()->Unit) {
    val context=LocalContext.current
    val root=remember{Environment.getExternalStorageDirectory().canonicalPath}
    val scope=rememberCoroutineScope()
    val adb=remember{TkAdb(context.applicationContext)}
    val args=remember{Shizuku.UserServiceArgs(ComponentName(context.packageName,ProtectedStorageService::class.java.name))
        .daemon(false).processNameSuffix("tk_storage").version(3)}
    var service by remember{mutableStateOf<IProtectedStorage?>(null)}
    var shizukuAlive by remember{mutableStateOf(runCatching{Shizuku.pingBinder()}.getOrDefault(false))}
    var shizukuUser by remember{mutableStateOf("")}
    var adbConnected by remember{mutableStateOf(false)}
    var rootGranted by remember{mutableStateOf(false)}
    var mode by remember{mutableStateOf("Normal")}
    var path by remember(initial){mutableStateOf(if(initial.startsWith(root+"/Android/obb")||initial.startsWith(root+"/Android/data"))initial else root+"/Android/obb")}
    var entries by remember{mutableStateOf(emptyList<ProtectedEntry>())}
    var message by remember{mutableStateOf("Erişim yöntemini seçip klasörü açın.")}
    var busy by remember{mutableStateOf(false)}
    var pairPort by remember{mutableStateOf("")}
    var code by remember{mutableStateOf("")}
    var port by remember{mutableStateOf("")}
    var pending by remember{mutableStateOf<ProtectedEntry?>(null)}
    var askRoot by remember{mutableStateOf(false)}
    val connection=remember{
        object:ServiceConnection{
            override fun onServiceConnected(name:ComponentName?,binder:IBinder?){
                service=IProtectedStorage.Stub.asInterface(binder)
                shizukuUser=runCatching{if(Shizuku.getUid()==0)"Root" else "ADB"}.getOrDefault("Bilinmiyor")
                message="Shizuku bağlı; klasörü açabilirsiniz."
            }
            override fun onServiceDisconnected(name:ComponentName?){service=null;message="Shizuku bağlantısı kesildi";entries=emptyList()}
        }
    }
    fun bind(){
        runCatching{Shizuku.bindUserService(args,connection)}.onFailure{message=it.message?:"Shizuku bağlantısı kurulamadı"}
    }
    DisposableEffect(Unit){
        val received=Shizuku.OnBinderReceivedListener{shizukuAlive=true}
        val dead=Shizuku.OnBinderDeadListener{shizukuAlive=false;service=null;entries=emptyList();message="Shizuku durdu"}
        val permission=Shizuku.OnRequestPermissionResultListener{req,grant->if(req==4931){if(grant==PackageManager.PERMISSION_GRANTED)bind()else message="Shizuku izni reddedildi"}}
        Shizuku.addBinderReceivedListenerSticky(received)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addRequestPermissionResultListener(permission)
        onDispose{
            Shizuku.removeBinderReceivedListener(received);Shizuku.removeBinderDeadListener(dead);Shizuku.removeRequestPermissionResultListener(permission)
            runCatching{if(Shizuku.pingBinder())Shizuku.unbindUserService(args,connection,true)}
            Thread{adb.disconnect()}.start()
        }
    }
    fun execute(op:String,target:String,other:String=""):String{
        val cmd=ProtectedCommands.command(op,root,target,other)
        return when(mode){
            "Shizuku" -> (service?:error("Önce Shizuku'ya bağlanın")).runOperation(op,root,target,other)
            "Kablosuz ADB" -> {check(adbConnected){"Önce ADB bağlantısını kurun"};adb.execute(cmd)}
            "Root" -> {check(rootGranted){"Önce root yetkisini doğrulayın"};ProtectedCommands.local(cmd,true)}
            else -> ProtectedCommands.local(cmd,false)
        }
    }
    fun operation(block:suspend ()->Unit){
        if(busy)return
        busy=true
        scope.launch{
            try{block()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){message=e.message?:"İşlem başarısız"}
            finally{busy=false}
        }
    }
    fun load(target:String){
        entries=emptyList();path=target
        operation{val result=withContext(Dispatchers.IO){listResult(execute("list",target))};entries=result;message="${result.size} öğe • $mode"}
    }
    fun download(entry:ProtectedEntry){
        val src=path+"/"+entry.name
        operation{
            check(DeviceStorage.permitted(context)){"Önce standart depolama izni verin"}
            withContext(Dispatchers.IO){
                val target=File(root+"/Download",entry.name)
                check(!target.exists()){"İndirilenler'de aynı adlı dosya var"}
                checkCopy(execute("export",src,target.path))
            }
            message="Dosya İndirilenler klasörüne kopyalandı."
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null){
            val targetDir=path
            operation {
                check(DeviceStorage.permitted(context)){"Önce standart depolama izni verin"}
                withContext(Dispatchers.IO){
                    val raw=context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null} ?: error("Dosya adı bulunamadı")
                    check(raw.length in 1..240 && raw!="."&&raw!=".."&&raw.none{it=='/'||it=='\\'||it=='\u0000'||it=='\n'||it=='\r'}){"Geçersiz dosya adı"}
                    val temp=File(root+"/Download",".tk-upload-"+UUID.randomUUID())
                    try{
                        context.contentResolver.openInputStream(uri)?.use{input->temp.outputStream().use{input.copyTo(it)}} ?: error("Dosya okunamadı")
                        checkCopy(execute("import",targetDir+"/"+raw,temp.path))
                    }finally{temp.delete()}
                }
                entries=withContext(Dispatchers.IO){listResult(execute("list",targetDir))}
                message="Dosya seçili klasöre kopyalandı."
            }
        }
    }
    LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        item{
            Text("TK Gelişmiş Erişim",style=MaterialTheme.typography.headlineSmall)
            Text("Yalnız bu cihazın ortak Android/obb ve Android/data alanları. Sistem ve özel uygulama dizinlerine erişim yok. Hiçbir yöntem zorunlu değil.")
            listOf(listOf("Normal","Shizuku"),listOf("Kablosuz ADB","Root")).forEach{group->
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){group.forEach{m->
                    FilterChip(selected=mode==m,enabled=!busy,onClick={mode=m;entries=emptyList();message="Yöntem: $m"},label={Text(m)})
                }}
            }
        }
        item{
            when(mode){
                "Shizuku"->{
                    Text("Shizuku: "+if(service!=null)"Bağlı ($shizukuUser)" else if(shizukuAlive)"Çalışıyor, izin bekleniyor" else "Çalışmıyor")
                    Text("Shizuku'yu kurup başlatın, sonra yalnız bu uygulamaya izin verin.")
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Button(enabled=shizukuAlive&&!busy,onClick={
                            runCatching{if(Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED)bind() else Shizuku.requestPermission(4931)}
                                .onFailure{message=it.message?:"İzin istenemedi"}
                        }){Text("Shizuku'ya bağlan")}
                        OutlinedButton(onClick={runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://shizuku.rikka.app/download/")))}}){Text("Kurulum")}
                    }
                }
                "Kablosuz ADB"->{
                    Text("Ek uygulama gerekmez • Android 11 ve üzeri")
                    Text("Ayarlar > Geliştirici seçenekleri > Kablosuz hata ayıklama. Eşleştirme kodu ekranındaki portu ve kodu girin; sonra ana ekrandaki bağlantı portunu girin. Sadece 127.0.0.1 kullanılır. İşiniz bitince bağlantıyı ve hata ayıklamayı kapatın.")
                    OutlinedButton(onClick={runCatching{context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))}}){Text("Geliştirici ayarları")}
                    OutlinedTextField(pairPort,{pairPort=it.filter(Char::isDigit).take(5)},label={Text("Eşleştirme portu")},singleLine=true,enabled=!busy)
                    OutlinedTextField(code,{code=it.filter(Char::isDigit).take(6)},label={Text("6 haneli eşleştirme kodu")},singleLine=true,visualTransformation=PasswordVisualTransformation(),enabled=!busy)
                    Button(enabled=!busy&&Build.VERSION.SDK_INT>=30&&code.length==6&&pairPort.isNotBlank(),onClick={
                        val pp=pairPort.toIntOrNull()?:0;val pin=code;code=""
                        operation{withContext(Dispatchers.IO){adb.pair(pp,pin)};message="Eşleştirme tamamlandı. Bağlantı portunu girin."}
                    }){Text("Eşleştir")}
                    OutlinedTextField(port,{port=it.filter(Char::isDigit).take(5)},label={Text("Kablosuz ADB bağlantı portu")},singleLine=true,enabled=!busy)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Button(enabled=!busy&&Build.VERSION.SDK_INT>=30&&port.isNotBlank(),onClick={operation{
                            adbConnected=false;withContext(Dispatchers.IO){adb.connect(port.toIntOrNull()?:0)};adbConnected=true;message="ADB shell yetkisi doğrulandı."
                        }}){Text("Bağlan")}
                        OutlinedButton(enabled=!busy&&adbConnected,onClick={operation{withContext(Dispatchers.IO){adb.disconnect()};adbConnected=false;entries=emptyList();message="Bağlantı kapatıldı."}}){Text("Bağlantıyı kes")}
                    }
                    Text(if(adbConnected)"ADB bağlı" else "ADB bağlı değil")
                }
                "Root"->{
                    Text("Yalnız önceden rootlanmış telefonlarda çalışır. Telefonu rootlamaz; root yöneticisinin açık onayı gerekir.")
                    Button(enabled=!busy,onClick={askRoot=true}){Text(if(rootGranted)"Yetkiyi tekrar doğrula" else "Root yetkisi iste")}
                }
                else->Text("İlk olarak Android'in verdiği normal dosya yetkileri kullanılır. Erişim reddedilirse isteğe bağlı yöntem seçebilirsiniz.")
            }
        }
        item{
            HorizontalDivider()
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Button(enabled=!busy,onClick={load(root+"/Android/obb")}){Text("OBB")}
                Button(enabled=!busy,onClick={load(root+"/Android/data")}){Text("Data")}
                OutlinedButton(enabled=!busy,onClick={load(path)}){Text("Yenile")}
            }
            Text(path,style=MaterialTheme.typography.labelMedium)
            if(path!=root+"/Android/obb"&&path!=root+"/Android/data")
                TextButton(enabled=!busy,onClick={load(path.substringBeforeLast('/'))}){Text("Üst klasör")}
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(message)
            OutlinedButton(enabled=!busy,onClick={picker.launch(arrayOf("*/*"))}){Text("Bu klasöre dosya kopyala")}
        }
        items(entries,key={it.name}){entry->
            Card(onClick={if(!busy){if(entry.folder)load(path+"/"+entry.name)else pending=entry}},enabled=!busy){
                ListItem(headlineContent={Text(entry.name)},leadingContent={Icon(if(entry.folder)Icons.Default.Folder else Icons.Default.InsertDriveFile,null)},trailingContent={Icon(if(entry.folder)Icons.Default.ChevronRight else Icons.Default.Download,null)})
            }
        }
        item{Text("Dosya kopyalama çakışmada durur. Bu önizlemede gelişmiş alanda silme, taşıma ve klasör aktarımı desteklenmez.",style=MaterialTheme.typography.bodySmall);TextButton(enabled=!busy,onClick=onClose){Text("Kapat")}}
    }
    if(askRoot)AlertDialog(onDismissRequest={askRoot=false},title={Text("Root yetkisini kullan")},text={Text("Bu işlem telefonunuzu rootlamaz. Sadece mevcut root yöneticiniz izin verirse seçili ortak klasörlere erişir.")},confirmButton={Button(onClick={askRoot=false;operation{
        rootGranted=false;rootGranted=withContext(Dispatchers.IO){ProtectedCommands.local("id -u",true).trim()=="0"}
        message=if(rootGranted)"Root doğrulandı." else "Root yetkisi yok."
    }}){Text("İzin iste")}},dismissButton={TextButton(onClick={askRoot=false}){Text("Vazgeç")}})
    pending?.let{entry->AlertDialog(onDismissRequest={pending=null},title={Text(entry.name)},text={Text("Bu dosyayı İndirilenler klasörüne kopyalayalım mı? Orijinal korunur.")},confirmButton={Button(onClick={pending=null;download(entry)}){Text("Kopyala")}},dismissButton={TextButton(onClick={pending=null}){Text("Vazgeç")}})}
}
